import Foundation
import CommonCrypto
import WebKit

enum LoginWebData {
  static func clear() {
    DispatchQueue.main.async {
      let store = WKWebsiteDataStore.default()
      store.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(),
                       modifiedSince: .distantPast) {}
    }
  }
}

final class BiiBiiAgentCookieStore {
  private let defaults = UserDefaults.standard
  private let storageKey = "biibiagent_cookies"
  private var values: [String: String] = [:]
  private let lock = NSLock()

  init() {
    if let raw = defaults.string(forKey: storageKey), !raw.isEmpty {
      for piece in raw.split(separator: ";") {
        let parts = piece.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
        if parts.count == 2 {
          let name = String(parts[0]).trimmingCharacters(in: .whitespaces)
          let value = String(parts[1])
          if !name.isEmpty { values[name] = value }
        }
      }
    }
  }

  func header() -> String {
    lock.lock()
    defer { lock.unlock() }
    return values.map { "\($0.key)=\($0.value)" }.joined(separator: "; ")
  }

  func hasSession() -> Bool {
    lock.lock()
    defer { lock.unlock() }
    return !(values["SESSDATA"] ?? "").isEmpty
  }

  func get(_ name: String) -> String? {
    lock.lock()
    defer { lock.unlock() }
    return values[name]
  }

  func set(_ name: String, _ value: String) {
    guard !name.isEmpty else { return }
    lock.lock()
    values[name] = value
    persistLocked()
    lock.unlock()
  }

  func remove(_ name: String) {
    guard !name.isEmpty else { return }
    lock.lock()
    values.removeValue(forKey: name)
    persistLocked()
    lock.unlock()
  }

  func absorb(_ response: HTTPURLResponse) {
    guard let url = response.url else { return }
    var setCookies: [String] = []
    for (key, value) in response.allHeaderFields {
      if let key = key as? String,
         let value = value as? String,
         key.lowercased() == "set-cookie" {
        setCookies.append(value)
      }
    }
    for raw in setCookies {
      let parsed = HTTPCookie.cookies(withResponseHeaderFields: ["Set-Cookie": raw], for: url)
      for cookie in parsed {
        set(cookie.name, cookie.value)
      }
    }
  }

  func clear() {
    lock.lock()
    values.removeAll()
    defaults.removeObject(forKey: storageKey)
    lock.unlock()
  }

  private func persistLocked() {
    let raw = values.map { "\($0.key)=\($0.value)" }.joined(separator: "; ")
    defaults.set(raw, forKey: storageKey)
  }
}

final class BiiBiiAgentBiliClient {
  static let apiBase = "https://api.bilibili.com"
  private static let wbiMixinKey: [Int] = [
    46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
    27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
    37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
    22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
  ]
  static let userAgent = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
  static let desktopUserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

  /// The CDN answers 403 with the Android WebView UA above on DASH tracks.
  /// API calls keep that UA, but media byte ranges must use a browser UA the
  /// CDN accepts (verified on device: Android UA 403, desktop/iPhone 206).
  static let mediaUserAgent = desktopUserAgent

  private let cookies = BiiBiiAgentCookieStore()
  private let apiSession: URLSession
  private let buvidLock = NSLock()
  private var buvidBusy = false
  private let cidLock = NSLock()
  private var cidCache: [String: Int64] = [:]
  private var cachedMid: Int64 = 0
  private var cachedFolderId: Int64 = 0
  private var cachedWbiKey = ""
  private var cachedWbiAt: TimeInterval = 0
  private var wbiRetryAt: TimeInterval = 0

  var port: Int = 0

  init() {
    let apiConfig = URLSessionConfiguration.ephemeral
    apiConfig.httpCookieStorage = nil
    apiConfig.httpShouldSetCookies = false
    apiConfig.requestCachePolicy = .reloadIgnoringLocalCacheData
    apiConfig.timeoutIntervalForRequest = 20
    apiConfig.timeoutIntervalForResource = 45
    apiConfig.httpMaximumConnectionsPerHost = 10
    apiConfig.waitsForConnectivity = true
    apiConfig.networkServiceType = .responsiveData
    apiSession = URLSession(configuration: apiConfig)
  }

  /* ---------- transport ---------- */

  /// Warm DNS/TLS and the HTTP/2 connection while the first feed page is being
  /// prepared. These requests have no payload and failures are ignored.
  func prewarm() {
    for host in ["https://api.bilibili.com/", "https://i0.hdslb.com/"] {
      guard let url = URL(string: host) else { continue }
      var request = URLRequest(url: url)
      request.httpMethod = "HEAD"
      request.timeoutInterval = 5
      request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
      request.setValue("https://www.bilibili.com/", forHTTPHeaderField: "Referer")
      apiSession.dataTask(with: request).resume()
    }
  }

  private func perform(_ request: URLRequest, session: URLSession) -> (Data, HTTPURLResponse)? {
    let box = BiiBiiAgentBox<(Data, HTTPURLResponse)>()
    let semaphore = DispatchSemaphore(value: 0)
    let task = session.dataTask(with: request) { data, response, _ in
      if let response = response as? HTTPURLResponse {
        box.value = (data ?? Data(), response)
      }
      semaphore.signal()
    }
    task.resume()
    if semaphore.wait(timeout: .now() + 90) == .timedOut {
      task.cancel()
      return nil
    }
    return box.value
  }

  private func requestData(
    base: String,
    path: String,
    query: [String: String],
    withCookies: Bool,
    session: URLSession,
    timeout: TimeInterval = 20
  ) -> (Data, HTTPURLResponse)? {
    var components = URLComponents(string: base + path)
    if !query.isEmpty {
      components?.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) }
    }
    guard let url = components?.url else { return nil }
    var request = URLRequest(url: url)
    request.httpMethod = "GET"
    request.timeoutInterval = timeout
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://www.bilibili.com/", forHTTPHeaderField: "Referer")
    request.setValue("application/json, text/plain, */*", forHTTPHeaderField: "Accept")
    request.setValue("zh-CN,zh;q=0.9", forHTTPHeaderField: "Accept-Language")
    if withCookies {
      let header = cookies.header()
      if !header.isEmpty { request.setValue(header, forHTTPHeaderField: "Cookie") }
    }
    guard let result = perform(request, session: session) else { return nil }
    cookies.absorb(result.1)
    return result
  }

  private func json(
    base: String,
    path: String,
    query: [String: String] = [:],
    withCookies: Bool = true
  ) -> [String: Any]? {
    guard let result = requestData(
      base: base,
      path: path,
      query: query,
      withCookies: withCookies,
      session: apiSession
    ) else { return nil }
    guard result.1.statusCode < 400 else { return nil }
    return (try? JSONSerialization.jsonObject(with: result.0)) as? [String: Any]
  }

  private func ensureBuvid() {
    if cookies.get("buvid3") != nil { return }
    buvidLock.lock()
    if buvidBusy {
      buvidLock.unlock()
      return
    }
    buvidBusy = true
    buvidLock.unlock()
    defer {
      buvidLock.lock()
      buvidBusy = false
      buvidLock.unlock()
    }
    if let payload = json(base: Self.apiBase, path: "/x/frontend/finger/spi", withCookies: false),
       let data = payload["data"] as? [String: Any] {
      let b3 = biibiagentString(data["b_3"])
      let b4 = biibiagentString(data["b_4"])
      if !b3.isEmpty { cookies.set("buvid3", b3) }
      if !b4.isEmpty { cookies.set("buvid4", b4) }
      print("[BiiBiiAgent] buvid ready")
    } else {
      cookies.set("buvid3", UUID().uuidString.replacingOccurrences(of: "-", with: "") + "infoc")
      print("[BiiBiiAgent] buvid fallback")
    }
  }

  /* ---------- feeds ---------- */

  func popular(page: Int, ps: Int) -> Data {
    ensureBuvid()
    let pageNumber = max(1, page)
    let pageSize = max(1, ps)
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/web-interface/popular",
      query: ["ps": "\(pageSize)", "pn": "\(pageNumber)"]
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any],
      let list = data["list"] as? [[String: Any]] else {
      return biibiagentError("popular unavailable")
    }
    var items: [[String: Any]] = []
    for item in list { items.append(video(item, search: false)) }
    print("[BiiBiiAgent] popular page=\(pageNumber) items=\(items.count)")
    return biibiagentData(["ok": true, "items": items, "page": pageNumber])
  }

  func recommend(page: Int, ps: Int, fresh: Int, fetchRow: Int) -> Data {
    ensureBuvid()
    let pageNumber = max(1, page)
    let pageSize = max(1, ps)
    let freshIndex = max(1, fresh)
    let rowCursor = max(1, fetchRow)
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/web-interface/index/top/feed/rcmd",
      query: [
        "ps": "\(pageSize)",
        "fresh_type": "4",
        "fresh_idx": "\(freshIndex)",
        "fresh_idx_1h": "\(freshIndex)",
        "fetch_row": "\(rowCursor)",
        "y_num": "4",
        "last_y_num": "5",
        "feed_version": "V8",
        "homepage_ver": "1",
        "brush": "\(freshIndex)",
        "web_location": "1430650",
        "screen": "1920-1080",
        "platform": "web"
      ]
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any],
      let list = data["item"] as? [[String: Any]] else {
      return popular(page: page, ps: ps)
    }
    var items: [[String: Any]] = []
    for item in list {
      let gotoType = biibiagentString(item["goto"])
      if !gotoType.isEmpty && gotoType != "av" { continue }
      if biibiagentString(item["bvid"]).isEmpty { continue }
      items.append(video(item, search: false))
    }
    if items.isEmpty { return popular(page: page, ps: ps) }
    print("[BiiBiiAgent] recommend page=\(pageNumber) fresh=\(freshIndex) row=\(rowCursor) items=\(items.count)")
    return biibiagentData(["ok": true, "items": items, "page": pageNumber, "fresh": freshIndex])
  }

  func search(keyword: String, page: Int) -> Data {
    return search(keyword: keyword, page: page, type: "video")
  }

  func search(keyword: String, page: Int, type: String) -> Data {
    let trimmed = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty { return popular(page: page, ps: 20) }
    ensureBuvid()
    let pageNumber = max(1, page)
    let searchType = type.isEmpty ? "video" : type
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/web-interface/search/type",
      query: ["search_type": searchType, "keyword": trimmed, "page": "\(pageNumber)"]
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any] else {
      return biibiagentError("search unavailable")
    }
    let result = data["result"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in result {
      let resultType = biibiagentString(item["type"])
      if !resultType.isEmpty && resultType != searchType { continue }
      switch searchType {
      case "bili_user":
        let name = biibiagentStripHTML(biibiagentString(item["uname"]))
        let mid = biibiagentInt64(item["mid"])
        guard mid > 0, !name.isEmpty else { continue }
        let fans = biibiagentInt64(item["fans"])
        items.append([
          "kind": "user",
          "mid": mid,
          "title": name,
          "cover": biibiagentHTTPS(biibiagentString(item["upic"])),
          "subtitle": "\(biibiagentCount(fans)) 粉丝",
        ])
      case "media_bangumi":
        let title = biibiagentStripHTML(biibiagentString(item["title"]))
        guard !title.isEmpty else { continue }
        let seasonId = biibiagentInt64(item["season_id"]) != 0
          ? biibiagentInt64(item["season_id"]) : biibiagentInt64(item["media_id"])
        let subtitle = biibiagentStripHTML(biibiagentString(item["styles"]).isEmpty
          ? biibiagentString(item["desc"]) : biibiagentString(item["styles"]))
        items.append([
          "kind": "bangumi",
          "seasonId": seasonId,
          "title": title,
          "cover": biibiagentHTTPS(biibiagentString(item["cover"])),
          "subtitle": subtitle,
        ])
      default:
        var row = video(item, search: true)
        row["kind"] = "video"
        items.append(row)
      }
    }
    return biibiagentData(["ok": true, "items": items, "page": pageNumber])
  }

  func suggest(term: String) -> Data {
    let trimmed = term.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !trimmed.isEmpty else { return biibiagentData(["ok": true, "items": []]) }
    guard let payload = json(
      base: "https://s.search.bilibili.com",
      path: "/main/suggest",
      query: ["term": trimmed, "main_ver": "v1", "highlight": ""],
      withCookies: false
    ), let result = payload["result"] as? [String: Any] else {
      return biibiagentError("suggest unavailable")
    }
    let tags = result["tag"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    var seen = Set<String>()
    for tag in tags {
      var value = biibiagentStripHTML(biibiagentString(tag["value"]))
      if value.isEmpty { value = biibiagentStripHTML(biibiagentString(tag["term"])) }
      if value.isEmpty { value = biibiagentStripHTML(biibiagentString(tag["name"])) }
      guard !value.isEmpty, seen.insert(value).inserted else { continue }
      var name = biibiagentStripHTML(biibiagentString(tag["name"]))
      if name.isEmpty { name = value }
      items.append(["value": value, "term": value, "name": name])
      if items.count >= 10 { break }
    }
    return biibiagentData(["ok": true, "items": items])
  }

  private func video(_ item: [String: Any], search: Bool) -> [String: Any] {
    var title = biibiagentStripHTML(biibiagentString(item["title"]))
    if title.isEmpty { title = "视频" }
    let rawPic = biibiagentString(item["pic"]).isEmpty
      ? (biibiagentString(item["pic_url"]).isEmpty ? biibiagentString(item["cover"]) : biibiagentString(item["pic_url"]))
      : biibiagentString(item["pic"])
    let pic = biibiagentHTTPS(rawPic)
    var owner = "UP 主"
    var ownerMid: Int64 = 0
    var ownerFace = ""
    if let ownerObject = item["owner"] as? [String: Any] {
      let name = biibiagentStripHTML(biibiagentString(ownerObject["name"]))
      if !name.isEmpty { owner = name }
      ownerMid = biibiagentInt64(ownerObject["mid"])
      ownerFace = biibiagentHTTPS(biibiagentString(ownerObject["face"]))
    } else {
      let name = biibiagentStripHTML(biibiagentString(item["author"]))
      if !name.isEmpty { owner = name }
      ownerMid = biibiagentInt64(item["uid"])
      ownerFace = biibiagentHTTPS(biibiagentString(item["upic"]))
    }
    let durationSeconds = search
      ? biibiagentDurationSeconds(biibiagentString(item["duration"]))
      : biibiagentInt(item["duration"])
    var duration = search ? biibiagentString(item["duration"]) : biibiagentDuration(durationSeconds)
    if duration.isEmpty { duration = "00:00" }
    var plays: Int64 = 0
    var likes: Int64 = 0
    var coins: Int64 = 0
    var favorites: Int64 = 0
    if search {
      plays = Int64(biibiagentString(item["play"])) ?? 0
      likes = biibiagentInt64(item["like"])
    } else if let stat = item["stat"] as? [String: Any] {
      plays = biibiagentInt64(stat["view"])
      likes = biibiagentInt64(stat["like"])
      coins = biibiagentInt64(stat["coin"])
      favorites = biibiagentInt64(stat["favorite"])
    }
    let playText = biibiagentCount(plays)
    let aid = biibiagentInt64(item["aid"]) != 0 ? biibiagentInt64(item["aid"]) : biibiagentInt64(item["id"])
    let rawDescription = biibiagentString(item["desc"]).isEmpty
      ? biibiagentString(item["description"])
      : biibiagentString(item["desc"])
    let description = biibiagentStripHTML(rawDescription)
    return [
      "bvid": biibiagentString(item["bvid"]),
      "aid": aid,
      "cid": biibiagentInt64(item["cid"]),
      "mid": ownerMid,
      "title": title,
      "pic": pic,
      "owner": owner,
      "ownerFace": ownerFace,
      "duration": duration,
      "durationSec": durationSeconds,
      "pubdate": biibiagentInt64(item["pubdate"]) != 0 ? biibiagentInt64(item["pubdate"]) : biibiagentInt64(item["ctime"]),
      "progress": biibiagentInt64(item["progress"]),
      "play": plays,
      "playText": playText,
      "like": likes,
      "coin": coins,
      "favorite": favorites,
      "desc": description,
      "meta": "\(owner) · \(playText) 播放"
    ]
  }

  /* ---------- playback ---------- */

  private func firstCid(_ bvid: String) -> Int64 {
    cidLock.lock()
    if let cached = cidCache[bvid] {
      cidLock.unlock()
      return cached
    }
    cidLock.unlock()
    guard let payload = json(base: Self.apiBase, path: "/x/player/pagelist", query: ["bvid": bvid]),
          let data = payload["data"] as? [[String: Any]],
          let first = data.first else { return 0 }
    let cid = biibiagentInt64(first["cid"])
    if cid > 0 {
      cidLock.lock()
      cidCache[bvid] = cid
      cidLock.unlock()
    }
    return cid
  }

  private struct PlayAttempt {
    let qn: Int
    let signed: Bool
    let platform: String
    let tryLook: Bool
  }

  private struct PlayResolution {
    let output: [String: Any]?
    let code: Int
    let message: String
    let dashOnly: Bool
  }

  private func playLadder(_ requested: [Int]) -> [Int] {
    var ladder: [Int] = []
    func push(_ value: Int) {
      guard value > 0, !ladder.contains(value) else { return }
      ladder.append(value)
    }
    let ceiling = requested.filter { $0 > 0 }.max() ?? 80
    for value in requested { push(value) }
    for value in PlaybackSettings.qualityLadder where value <= ceiling {
      push(value)
    }
    return Array(ladder.prefix(8))
  }

  /// Ordered progressive fallback. The default web endpoint is tried before
  /// the html5 one at every quality, so a 720P html5 response can never
  /// short-circuit the higher-quality request.
  private func playAttempts(_ requested: [Int]) -> [PlayAttempt] {
    let ladder = playLadder(requested)
    var attempts: [PlayAttempt] = []
    for qn in ladder {
      attempts.append(PlayAttempt(qn: qn, signed: true, platform: "", tryLook: false))
      attempts.append(PlayAttempt(qn: qn, signed: true, platform: "html5", tryLook: false))
      if qn == 64 || qn == 16 {
        attempts.append(PlayAttempt(qn: qn, signed: true, platform: "html5", tryLook: true))
      }
    }
    for qn in ladder {
      attempts.append(PlayAttempt(qn: qn, signed: false, platform: "", tryLook: false))
      attempts.append(PlayAttempt(qn: qn, signed: false, platform: "html5", tryLook: false))
    }
    return attempts
  }

  private func dashPlayPayload(
    bvid: String,
    cid: Int64,
    signed: Bool
  ) -> [String: Any]? {
    let params: [String: String] = [
      "bvid": bvid,
      "cid": "\(cid)",
      "qn": "\(PlaybackSettings.maxQuality)",
      "fnval": "4048",
      "fnver": "0",
      "fourk": "1",
      "otype": "json"
    ]
    if signed {
      let key = wbiKey()
      if !key.isEmpty {
        return signedJSON(
          path: "/x/player/wbi/playurl",
          query: wbiSign(params, key: key),
          referer: "https://www.bilibili.com/",
          origin: "https://www.bilibili.com"
        )
      }
    }
    return json(base: Self.apiBase, path: "/x/player/playurl", query: params)
  }

  /// Bilibili's legacy MP4 endpoint (fnval=1) tops out at 720P. 1080P,
  /// 1080P+, 1080P60 and 4K only exist as separate DASH video/audio tracks.
  private func resolveDash(
    bvid: String,
    cid: Int64,
    ceiling: Int
  ) -> [String: Any]? {
    var payload = dashPlayPayload(bvid: bvid, cid: cid, signed: true)
    var code = payload.map { biibiagentInt($0["code"]) } ?? -1
    if code == -403 {
      invalidateWbiKey()
      payload = dashPlayPayload(bvid: bvid, cid: cid, signed: true)
      code = payload.map { biibiagentInt($0["code"]) } ?? -1
    }
    if payload == nil || code != 0 {
      payload = dashPlayPayload(bvid: bvid, cid: cid, signed: false)
      code = payload.map { biibiagentInt($0["code"]) } ?? -1
    }
    if code == -352 || code == -412 {
      refreshBuvid()
      payload = dashPlayPayload(bvid: bvid, cid: cid, signed: false)
      code = payload.map { biibiagentInt($0["code"]) } ?? -1
    }
    guard code == 0,
          let data = payload?["data"] as? [String: Any] else {
      BiiBiiAgentTrace.mark("bili", "dash play unavailable code=\(code)")
      return nil
    }
    return dashOutput(data: data, cid: cid, ceiling: ceiling)
  }

  private func resolvePgcDash(
    epId: Int64,
    cid: Int64,
    ceiling: Int
  ) -> [String: Any]? {
    guard epId > 0 else { return nil }
    let params: [String: String] = [
      "ep_id": "\(epId)",
      "qn": "\(PlaybackSettings.maxQuality)",
      "fnval": "4048",
      "fnver": "0",
      "fourk": "1",
      "otype": "json"
    ]
    guard let payload = json(
      base: Self.apiBase,
      path: "/pgc/player/web/playurl",
      query: params
    ), biibiagentInt(payload["code"]) == 0 else { return nil }
    let data = (payload["result"] as? [String: Any])
      ?? (payload["data"] as? [String: Any])
    guard let data = data else { return nil }
    return dashOutput(data: data, cid: cid, ceiling: ceiling, pgc: true)
  }

  private func dashOutput(
    data: [String: Any],
    cid: Int64,
    ceiling: Int,
    pgc: Bool = false
  ) -> [String: Any]? {
    guard let dash = data["dash"] as? [String: Any],
          let videos = dash["video"] as? [[String: Any]],
          let selected = pickDashVideo(videos, ceiling: ceiling),
          let videoURLs = dashTrackURLs(selected),
          let primary = videoURLs.first else { return nil }
    let quality = biibiagentInt(selected["id"])
    guard quality > 0 else { return nil }
    BiiBiiAgentTrace.mark(
      "bili",
      "dash pick qn=\(quality) codecid=\(biibiagentInt(selected["codecid"])) " +
      "bandwidth=\(biibiagentInt(selected["bandwidth"])) " +
      "height=\(biibiagentInt(selected["height"]))")
    var output: [String: Any] = [
      "ok": true,
      "cid": cid,
      "url": primary,
      "remote": primary,
      "quality": quality,
      "qualityLabel": biibiagentQualityLabel(quality),
      "bitrate": biibiagentInt(selected["bandwidth"]),
      "format": "dash"
    ]
    if pgc { output["pgc"] = true }
    if videoURLs.count > 1 {
      output["backup"] = videoURLs[1]
      output["backupRemote"] = videoURLs[1]
      if videoURLs.count > 2 {
        output["backups"] = Array(videoURLs.dropFirst())
      }
    }
    if let audios = dash["audio"] as? [[String: Any]],
       let audio = pickDashAudio(audios),
       let audioURLs = dashTrackURLs(audio),
       let primaryAudio = audioURLs.first {
      output["audio"] = primaryAudio
      if audioURLs.count > 1 {
        output["audioBackup"] = audioURLs[1]
        if audioURLs.count > 2 {
          output["audioBackups"] = Array(audioURLs.dropFirst())
        }
      }
    }
    var seen = Set<Int>()
    var codes: [Int] = []
    for track in videos {
      let value = biibiagentInt(track["id"])
      let codecid = biibiagentInt(track["codecid"])
      guard value > 0,
            codecid == 7 || codecid == 12,
            !seen.contains(value) else { continue }
      seen.insert(value)
      codes.append(value)
    }
    codes.sort(by: >)
    if codes.isEmpty { codes = [quality] }
    output["availableQn"] = codes
    output["available"] = codes.map { biibiagentQualityLabel($0) }
    let duration = biibiagentInt(data["timelength"])
    if duration > 0 {
      output["durationMs"] = duration
    } else if let seconds = dash["duration"] as? NSNumber,
              seconds.doubleValue > 0 {
      output["durationMs"] = Int(seconds.doubleValue * 1000)
    }
    return output
  }

  private func pickDashVideo(
    _ videos: [[String: Any]],
    ceiling: Int
  ) -> [String: Any]? {
    let limit = max(16, min(ceiling, PlaybackSettings.maxQuality))
    let usable = videos.filter { track in
      let qn = biibiagentInt(track["id"])
      let codecid = biibiagentInt(track["codecid"])
      let height = biibiagentInt(track["height"])
      return qn > 0 && qn <= limit && (height == 0 || height <= 1440)
        && (codecid == 7 || codecid == 12)
    }
    guard let best = usable.map({ biibiagentInt($0["id"]) }).max() else {
      return nil
    }
    let same = usable.filter { biibiagentInt($0["id"]) == best }
    // AVC 4K tracks are three times the bitrate of the HEVC track and make
    // AVFoundation read 100MB+ before it can start. iPhone decodes HEVC in
    // hardware, so use it for 1080P+ and above.
    if best >= 112,
       let hevc = same.first(where: { biibiagentInt($0["codecid"]) == 12 }) {
      return hevc
    }
    return same.first { biibiagentInt($0["codecid"]) == 7 }
      ?? same.first { biibiagentInt($0["codecid"]) == 12 }
      ?? same.first
  }

  private func pickDashAudio(_ audios: [[String: Any]]) -> [String: Any]? {
    for id in [30280, 30232, 30216] {
      if let track = audios.first(where: { biibiagentInt($0["id"]) == id }) {
        return track
      }
    }
    return audios.first {
      biibiagentString($0["codecs"]).lowercased().contains("mp4a")
    }
  }

  private func dashTrackURLs(_ track: [String: Any]) -> [String]? {
    let base = biibiagentString(track["baseUrl"]).isEmpty
      ? biibiagentString(track["base_url"])
      : biibiagentString(track["baseUrl"])
    guard !base.isEmpty else { return nil }
    var raw = [base]
    if let backups = track["backupUrl"] as? [String] {
      raw.append(contentsOf: backups)
    }
    if let backups = track["backup_url"] as? [String] {
      raw.append(contentsOf: backups)
    }
    let ranked = rankMediaURLs(raw)
    return ranked.isEmpty ? nil : ranked
  }

  private func playPayload(bvid: String, cid: Int64, attempt: PlayAttempt) -> [String: Any]? {
    var params: [String: String] = [
      "bvid": bvid,
      "cid": "\(cid)",
      "qn": "\(attempt.qn)",
      "fnval": "1",
      "fnver": "0",
      "fourk": "1",
      "otype": "json"
    ]
    if !attempt.platform.isEmpty {
      params["platform"] = attempt.platform
      params["high_quality"] = "1"
    }
    if attempt.tryLook { params["try_look"] = "1" }
    if attempt.signed {
      let key = wbiKey()
      if !key.isEmpty {
        return signedJSON(
          path: "/x/player/wbi/playurl",
          query: wbiSign(params, key: key),
          referer: "https://www.bilibili.com/",
          origin: "https://www.bilibili.com"
        )
      }
    }
    return json(base: Self.apiBase, path: "/x/player/playurl", query: params)
  }

  private func requestPlayPayload(
    bvid: String,
    cid: Int64,
    attempt: PlayAttempt
  ) -> [String: Any]? {
    var payload = playPayload(bvid: bvid, cid: cid, attempt: attempt)
    if payload == nil {
      Thread.sleep(forTimeInterval: 0.25)
      payload = playPayload(bvid: bvid, cid: cid, attempt: attempt)
    }
    let code = payload.map { biibiagentInt($0["code"]) } ?? 0
    if code == -352 || code == -412 {
      BiiBiiAgentTrace.mark("bili", "play risk code=\(code), refreshing buvid")
      refreshBuvid()
      Thread.sleep(forTimeInterval: 0.4)
      payload = playPayload(bvid: bvid, cid: cid, attempt: attempt) ?? payload
    }
    return payload
  }

  private func refreshBuvid() {
    cookies.remove("buvid3")
    cookies.remove("buvid4")
    ensureBuvid()
  }

  private func invalidateWbiKey() {
    cachedWbiKey = ""
    cachedWbiAt = 0
    wbiRetryAt = 0
  }

  func play(bvid: String, cid: Int64, qns: [Int]) -> Data {
    return play(bvid: bvid, cid: cid, qns: qns, allowDash: true)
  }

  private func play(
    bvid: String,
    cid: Int64,
    qns: [Int],
    allowDash: Bool
  ) -> Data {
    guard cookies.hasSession() else { return biibiagentError("请先登录") }
    guard !bvid.isEmpty else { return biibiagentError("缺少视频 BV 号") }
    ensureBuvid()
    var resolvedCid = cid
    if resolvedCid <= 0 { resolvedCid = firstCid(bvid) }
    if resolvedCid <= 0 {
      Thread.sleep(forTimeInterval: 0.3)
      resolvedCid = firstCid(bvid)
    }
    guard resolvedCid > 0 else { return biibiagentError("找不到视频分P，请稍后重试") }
    BiiBiiAgentTrace.mark("bili", "play begin bvid=\(bvid) cid=\(resolvedCid) qns=\(qns)")

    func resolve(cidValue: Int64) -> PlayResolution {
      let ceiling = qns.filter { $0 > 0 }.max() ?? 120
      if allowDash,
         let dash = resolveDash(bvid: bvid, cid: cidValue, ceiling: ceiling) {
        BiiBiiAgentTrace.mark(
          "bili",
          "play DASH OK cid=\(cidValue) quality=\(biibiagentInt(dash["quality"]))")
        return PlayResolution(
          output: dash, code: 0, message: "", dashOnly: false)
      }
      var lastCode = 0
      var lastMessage = ""
      var sawDashOnly = false
      var signedBlocked = false
      var wbiRetryUsed = false
      var bestOutput: [String: Any]?
      var bestQuality = 0
      let plan = playAttempts(qns)
      var index = 0
      var budget = 24
      while index < plan.count, budget > 0 {
        let attempt = plan[index]
        index += 1
        if attempt.signed && signedBlocked { continue }
        budget -= 1
        let attemptStarted = BiiBiiAgentTrace.now
        guard let payload = requestPlayPayload(
          bvid: bvid, cid: cidValue, attempt: attempt
        ) else {
          lastCode = -1
          lastMessage = "网络请求失败"
          BiiBiiAgentTrace.mark(
            "bili",
            "play try qn=\(attempt.qn) platform=\(attempt.platform.isEmpty ? "default" : attempt.platform) signed=\(attempt.signed) network \(BiiBiiAgentTrace.since(attemptStarted))")
          continue
        }
        let code = biibiagentInt(payload["code"])
        if code == 0, let data = payload["data"] as? [String: Any] {
          let durl = data["durl"] as? [[String: Any]] ?? []
          if !durl.isEmpty,
             let output = makePlayOutput(data: data, durl: durl, cid: cidValue) {
            let actual = biibiagentInt(data["quality"])
            if actual > bestQuality {
              bestOutput = output
              bestQuality = actual
            }
            if actual >= attempt.qn {
              if actual >= bestQuality {
                BiiBiiAgentTrace.mark(
                  "bili",
                  "play OK qn=\(attempt.qn) platform=\(attempt.platform.isEmpty ? "default" : attempt.platform) signed=\(attempt.signed) quality=\(actual) \(BiiBiiAgentTrace.since(attemptStarted))")
                return PlayResolution(output: output, code: 0, message: "", dashOnly: false)
              }
              // A higher track was already seen from a higher request; do not
              // replace it with this lower match.
              break
            }
            BiiBiiAgentTrace.mark(
              "bili",
              "play downgraded qn=\(attempt.qn) actual=\(actual); keep trying")
            continue
          }
          if data["dash"] is [String: Any] { sawDashOnly = true }
          lastCode = 0
          lastMessage = "该视频暂时没有可用的 MP4 播放源"
          BiiBiiAgentTrace.mark(
            "bili",
            "play no durl qn=\(attempt.qn) platform=\(attempt.platform.isEmpty ? "default" : attempt.platform) \(BiiBiiAgentTrace.since(attemptStarted))")
          continue
        }
        lastCode = code
        lastMessage = biibiagentString(payload["message"])
        BiiBiiAgentTrace.mark(
          "bili",
          "play try qn=\(attempt.qn) platform=\(attempt.platform.isEmpty ? "default" : attempt.platform) signed=\(attempt.signed) code=\(code) \(BiiBiiAgentTrace.since(attemptStarted))")
        // These codes mean the video itself is unavailable, so other quality
        // or platform variants cannot help.
        if code == -404 || code == -101 || code == -400 || code == -10403 {
          break
        }
        // A rejected WBI signature would fail every signed variant. Refresh
        // the key and give the signed ladder one more chance before falling
        // back to the unsigned endpoint (which tops out lower).
        if code == -403 {
          invalidateWbiKey()
          if wbiRetryUsed {
            signedBlocked = true
          }
          wbiRetryUsed = true
        }
      }
      if let bestOutput {
        BiiBiiAgentTrace.mark(
          "bili", "play best progressive quality=\(bestQuality) after ladder")
        return PlayResolution(
          output: bestOutput, code: 0, message: "", dashOnly: false)
      }
      return PlayResolution(
        output: nil, code: lastCode, message: lastMessage, dashOnly: sawDashOnly)
    }

    var resolution = resolve(cidValue: resolvedCid)
    if resolution.output == nil, resolution.code == -404, cid > 0 {
      let canonical = firstCid(bvid)
      if canonical > 0, canonical != resolvedCid {
        BiiBiiAgentTrace.mark("bili", "play retry canonical cid=\(canonical)")
        resolvedCid = canonical
        resolution = resolve(cidValue: canonical)
      }
    }
    if let output = resolution.output {
      return biibiagentData(output)
    }
    if resolution.code == -10403 {
      return biibiagentError("该视频在当前地区不可播放")
    }
    if resolution.code == -404 {
      return biibiagentError("视频不可用或当前地区受限")
    }
    if resolution.code == -101 || resolution.code == -400 {
      return biibiagentError("登录已过期，请重新登录")
    }
    if resolution.code == 87008 || resolution.code == 87007 {
      return biibiagentError("该视频需要大会员或付费观看")
    }
    if resolution.code == -352 || resolution.code == -412 || resolution.code == -1 {
      return biibiagentError("播放请求被拦截，请稍后再试")
    }
    if resolution.dashOnly {
      return biibiagentError("该视频只有 DASH 源，暂时无法播放")
    }
    if !resolution.message.isEmpty {
      return biibiagentError("无法获取播放地址：\(resolution.message)")
    }
    return biibiagentError("无法获取播放地址，请稍后再试")
  }

  private func makePlayOutput(
    data: [String: Any],
    durl: [[String: Any]],
    cid: Int64
  ) -> [String: Any]? {
    guard let first = durl.first,
          let remote = first["url"] as? String,
          !remote.isEmpty else { return nil }
    var rawURLs = [remote]
    if let backups = first["backup_url"] as? [String] {
      rawURLs.append(contentsOf: backups)
    }
    if let backups = first["backupUrl"] as? [String] {
      rawURLs.append(contentsOf: backups)
    }
    let ranked = rankMediaURLs(rawURLs)
    guard let primary = ranked.first else { return nil }
    let quality = biibiagentInt(data["quality"])
    var output: [String: Any] = [
      "ok": true,
      "cid": cid,
      "url": primary,
      "remote": primary,
      "quality": quality,
      "qualityLabel": biibiagentQualityLabel(quality),
      "format": biibiagentString(data["format"])
    ]
    if ranked.count > 1 {
      output["backup"] = ranked[1]
      output["backupRemote"] = ranked[1]
      output["backups"] = Array(ranked.dropFirst())
    }
    if let accept = data["accept_quality"] as? [Any] {
      let codes = accept.map { biibiagentInt($0) }.filter { $0 > 0 }
      let labels = accept.map { biibiagentQualityLabel(biibiagentInt($0)) }.filter { !$0.isEmpty && $0 != "0P" }
      if !labels.isEmpty { output["available"] = labels }
      if !codes.isEmpty { output["availableQn"] = codes }
    }
    if output["available"] == nil { output["available"] = [biibiagentQualityLabel(quality)] }
    if output["availableQn"] == nil { output["availableQn"] = [quality] }
    return output
  }

  /// Prefer domestic bilivideo edges over Akamai/mcdn mirrors. The API does
  /// not always put the fastest CDN first, and a dead first URL used to mean a
  /// failed playback even when a perfectly good mirror was in `backup_url`.
  private func rankMediaURLs(_ raw: [String]) -> [String] {
    var seen = Set<String>()
    var values: [String] = []
    for item in raw {
      let url = biibiagentHTTPS(item.trimmingCharacters(in: .whitespacesAndNewlines))
      guard !url.isEmpty, seen.insert(url).inserted else { continue }
      values.append(url)
    }
    return values.enumerated().sorted { lhs, rhs in
      let left = mediaHostScore(lhs.element)
      let right = mediaHostScore(rhs.element)
      if left != right { return left > right }
      return lhs.offset < rhs.offset
    }.map { $0.element }
  }

  private func mediaHostScore(_ raw: String) -> Int {
    guard let host = URL(string: raw)?.host?.lowercased() else { return 0 }
    var score = 0
    if host.contains("bilivideo.com") { score += 40 }
    if host.contains("hdslb.com") { score += 20 }
    if host.contains("akamaized.net") { score -= 30 }
    if host.contains("mcdn.bilivideo.cn") { score -= 35 }
    if host.hasPrefix("upos-sz-mirror") { score += 8 }
    if raw.hasPrefix("https://") { score += 4 }
    return score
  }

  func playLow(bvid: String, cid: Int64) -> Data {
    return play(bvid: bvid, cid: cid, qns: [16])
  }

  func playQuality(bvid: String, cid: Int64, qn: Int) -> Data {
    /* The selected quality is a ceiling. Try it first, then every lower
       track, so an account/video that cannot serve 4K still lands on the
       best progressive stream it does have instead of falling to 360P. */
    let target = qn <= 0 ? 80 : qn
    let qns = PlaybackSettings.qualityCandidates(upTo: target)
    return play(bvid: bvid, cid: cid, qns: qns)
  }

  /// Last-resort stream when the DASH tracks cannot be played by AVPlayer.
  /// Single-file MP4 tops out at 720P, but a playing picture is better than
  /// leaving the player on an error screen.
  func playProgressiveQuality(bvid: String, cid: Int64, qn: Int) -> Data {
    let target = min(80, qn <= 0 ? 80 : qn)
    let qns = PlaybackSettings.qualityCandidates(upTo: target)
    return play(bvid: bvid, cid: cid, qns: qns, allowDash: false)
  }

  func playRemote(bvid: String, cid: Int64, qn: Int) -> Data {
    guard cookies.hasSession() else { return biibiagentError("请先登录") }
    guard !bvid.isEmpty else { return biibiagentError("bvid missing") }
    ensureBuvid()
    var resolvedCid = cid
    if resolvedCid <= 0 { resolvedCid = firstCid(bvid) }
    guard resolvedCid > 0 else { return biibiagentError("cid not found") }
    let qns = qn <= 0
      ? PlaybackSettings.qualityCandidates(upTo: 80)
      : PlaybackSettings.qualityCandidates(upTo: qn)
    var selected: [String: Any]?
    var seen = Set<Int>()
    for candidate in qns {
      if seen.contains(candidate) { continue }
      seen.insert(candidate)
      guard let payload = json(
        base: Self.apiBase,
        path: "/x/player/playurl",
        query: ["bvid": bvid, "cid": "\(resolvedCid)", "qn": "\(candidate)", "fnval": "1", "fourk": "1"]
      ), biibiagentInt(payload["code"]) == 0,
        let data = payload["data"] as? [String: Any],
        let durl = data["durl"] as? [[String: Any]], !durl.isEmpty else { continue }
      selected = data
      break
    }
    guard let data = selected,
          let durl = data["durl"] as? [[String: Any]],
          let first = durl.first,
          let remote = first["url"] as? String, !remote.isEmpty else {
      return biibiagentError("playurl unavailable")
    }
    let quality = biibiagentInt(data["quality"])
    var output: [String: Any] = [
      "ok": true,
      "cid": resolvedCid,
      "url": remote,
      "quality": quality,
      "qualityLabel": biibiagentQualityLabel(quality),
      "format": biibiagentString(data["format"])
    ]
    if let backups = first["backup_url"] as? [String], let backup = backups.first, !backup.isEmpty {
      output["backup"] = backup
    }
    return biibiagentData(output)
  }

  func cookieHeader() -> String {
    return cookies.header()
  }

  func importCookieHeader(_ header: String) {
    for piece in header.split(separator: ";") {
      let parts = piece.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
      if parts.count == 2 {
        let name = String(parts[0]).trimmingCharacters(in: .whitespaces)
        let value = String(parts[1]).trimmingCharacters(in: .whitespaces)
        if !name.isEmpty { cookies.set(name, value) }
      }
    }
  }

  /* ---------- comments and danmaku ---------- */

  func comments(aid: Int64, page: Int) -> Data {
    return comments(aid: aid, page: page, sort: 1)
  }

  func comments(aid: Int64, page: Int, sort: Int, commentType: Int = 1) -> Data {
    guard aid > 0 else { return biibiagentError("aid missing") }
    ensureBuvid()
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/v2/reply",
      query: ["type": "\(commentType)", "oid": "\(aid)", "pn": "\(max(1, page))",
              "ps": "20", "sort": "\(sort == 0 ? 0 : 1)"]
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any] else {
      return biibiagentError("comments unavailable")
    }
    let replies = data["replies"] as? [[String: Any]] ?? []
    let items = replies.map { replyRow($0) }
    let pageInfo = data["page"] as? [String: Any]
    let count = pageInfo == nil ? items.count : biibiagentInt(pageInfo?["count"])
    return biibiagentData([
      "ok": true, "items": items, "count": count,
      "page": max(1, page), "hasMore": replies.count >= 20
    ])
  }

  func commentsReplies(aid: Int64, root: Int64, page: Int,
                       commentType: Int = 1) -> Data {
    guard aid > 0, root > 0 else { return biibiagentError("reply root missing") }
    ensureBuvid()
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/v2/reply/reply",
      query: ["type": "\(commentType)", "oid": "\(aid)", "root": "\(root)", "pn": "\(max(1, page))", "ps": "20"]
    ), biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any] else {
      return biibiagentError("replies unavailable")
    }
    let replies = data["replies"] as? [[String: Any]] ?? []
    let items = replies.map { replyRow($0) }
    let pageInfo = data["page"] as? [String: Any]
    let count = pageInfo == nil ? items.count : biibiagentInt(pageInfo?["count"])
    return biibiagentData([
      "ok": true, "items": items, "count": count,
      "page": max(1, page), "hasMore": replies.count >= 20
    ])
  }

  private func pictureRatio(_ picture: [String: Any]) -> Double {
    var width = Double(biibiagentInt(picture["img_width"]))
    var height = Double(biibiagentInt(picture["img_height"]))
    if width <= 0 || height <= 0 {
      width = Double(biibiagentInt(picture["width"]))
      height = Double(biibiagentInt(picture["height"]))
    }
    guard width > 0, height > 0 else { return 4.0 / 3.0 }
    return max(0.2, min(5.0, width / height))
  }

  private func replyRow(_ reply: [String: Any]) -> [String: Any] {
    let member = reply["member"] as? [String: Any]
    let content = reply["content"] as? [String: Any]
    let control = reply["reply_control"] as? [String: Any]
    let user = biibiagentString(member?["uname"])
    var location = biibiagentString(control?["location"])
    if location.isEmpty { location = biibiagentString(member?["location"]) }
    var emotes: [String: String] = [:]
    if let map = content?["emote"] as? [String: Any] {
      for (key, value) in map {
        guard let value = value as? [String: Any],
              let url = value["url"] as? String, !url.isEmpty else { continue }
        emotes[key] = biibiagentHTTPS(url)
      }
    }
    var pictures: [String] = []
    var pictureRatios: [Double] = []
    if let rows = content?["pictures"] as? [[String: Any]] {
      for row in rows {
        let raw = biibiagentString(row["img_src"]).isEmpty
          ? (biibiagentString(row["img_url"]).isEmpty
            ? biibiagentString(row["url"]) : biibiagentString(row["img_url"]))
          : biibiagentString(row["img_src"])
        if !raw.isEmpty {
          pictures.append(biibiagentHTTPS(raw))
          pictureRatios.append(pictureRatio(row))
        }
      }
    }
    if let single = content?["picture"] as? [String: Any] {
      let raw = biibiagentString(single["img_src"]).isEmpty
        ? biibiagentString(single["img_url"]) : biibiagentString(single["img_src"])
      if !raw.isEmpty {
        pictures.append(biibiagentHTTPS(raw))
        pictureRatios.append(pictureRatio(single))
      }
    }
    return [
      "rpid": biibiagentInt64(reply["rpid"]),
      "root": biibiagentInt64(reply["root"]),
      "parent": biibiagentInt64(reply["parent"]),
      "rcount": biibiagentInt(reply["rcount"]),
      "user": user.isEmpty ? "用户" : user,
      "avatar": biibiagentHTTPS(biibiagentString(member?["avatar"])),
      "message": biibiagentDecodeEntities(biibiagentString(content?["message"])),
      "emotes": emotes,
      "images": pictures,
      "imageRatios": pictureRatios,
      "location": location,
      "like": biibiagentInt(reply["like"]),
      "time": biibiagentInt64(reply["ctime"])
    ]
  }

  func danmaku(cid: Int64) -> Data {
    guard cid > 0 else { return biibiagentError("cid missing") }
    guard let xml = danmakuXML(cid: cid) else {
      return biibiagentError("danmaku unavailable")
    }
    guard let regex = try? NSRegularExpression(
      pattern: "(?s)<d p=\"([^\"]+)\"[^>]*>(.*?)</d>",
      options: []
    ) else { return biibiagentError("danmaku regex") }
    let source = xml as NSString
    let matches = regex.matches(in: xml, options: [], range: NSRange(location: 0, length: source.length))
    var items: [[String: Any]] = []
    for match in matches {
      if items.count >= 1600 { break }
      guard match.numberOfRanges >= 3 else { continue }
      let parameter = source.substring(with: match.range(at: 1))
      let rawText = source.substring(with: match.range(at: 2))
      let parts = parameter.split(separator: ",").map { String($0) }
      guard parts.count >= 4,
            let time = Double(parts[0]),
            let mode = Int(parts[1]),
            let color = Int(parts[3]) else { continue }
      let plain = rawText.replacingOccurrences(
        of: "<[^>]+>",
        with: "",
        options: .regularExpression
      )
      let message = biibiagentDecodeEntities(plain)
      items.append(["t": time, "mode": mode, "color": color, "text": message])
    }
    BiiBiiAgentTrace.mark(
      "danmaku",
      "parsed cid=\(cid) xml=\(xml.count) matches=\(matches.count) items=\(items.count)")
    return biibiagentData(["ok": true, "items": items])
  }

  /// The classic comment CDN does not sit behind the API risk-control gate and
  /// answers without account cookies, so it is the primary source. The regular
  /// API endpoint stays as a fallback for networks where the CDN is blocked.
  /// An empty but well-formed document is a valid answer for videos without
  /// comments and must not be treated as a failure.
  private func danmakuXML(cid: Int64) -> String? {
    if let xml = requestDanmakuXML(
      cid: cid,
      base: "https://comment.bilibili.com",
      path: "/\(cid).xml",
      withCookies: false,
      timeout: 7
    ) {
      return xml
    }
    ensureBuvid()
    return requestDanmakuXML(
      cid: cid,
      base: Self.apiBase,
      path: "/x/v1/dm/list.so",
      query: ["oid": "\(cid)"],
      withCookies: true,
      timeout: 7
    )
  }

  private func requestDanmakuXML(
    cid: Int64,
    base: String,
    path: String,
    query: [String: String] = [:],
    withCookies: Bool,
    timeout: TimeInterval
  ) -> String? {
    guard let result = requestData(
      base: base,
      path: path,
      query: query,
      withCookies: withCookies,
      session: apiSession,
      timeout: timeout
    ) else {
      BiiBiiAgentTrace.mark("danmaku", "source=\(base) cid=\(cid) no response")
      return nil
    }
    BiiBiiAgentTrace.mark(
      "danmaku",
      "source=\(base) cid=\(cid) status=\(result.1.statusCode) enc=\(result.1.value(forHTTPHeaderField: "Content-Encoding") ?? "-") bytes=\(result.0.count)")
    guard result.1.statusCode < 400 else { return nil }
    return normalizedDanmakuXML(result.0)
  }

  private func normalizedDanmakuXML(_ data: Data) -> String? {
    var body = data
    var text = String(decoding: body, as: UTF8.self)
    if !looksLikeDanmakuXML(text), let inflated = biibiagentInflate(body) {
      body = inflated
      text = String(decoding: body, as: UTF8.self)
    }
    let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
    guard looksLikeDanmakuXML(trimmed) else {
      BiiBiiAgentTrace.mark(
        "danmaku",
        "decode FAIL bytes=\(data.count) head=\(data.prefix(24).map { String(format: "%02x", $0) }.joined())")
      return nil
    }
    return trimmed
  }

  private func looksLikeDanmakuXML(_ text: String) -> Bool {
    text.contains("<chatserver>") || text.contains("<chatid>")
      || text.contains("<d p=\"")
  }

  /* ---------- login ---------- */

  func session() -> Data {
    ensureBuvid()
    let payload = json(base: Self.apiBase, path: "/x/web-interface/nav")
    let data = payload?["data"] as? [String: Any]
    let loggedIn = biibiagentBool(data?["isLogin"]) || cookies.hasSession()
    return biibiagentData([
      "ok": true,
      "loggedIn": loggedIn,
      "name": biibiagentString(data?["uname"]),
      "mid": biibiagentInt64(data?["mid"]),
      "hasSession": cookies.hasSession()
    ])
  }

  func logout() -> Data {
    cookies.clear()
    return biibiagentData(["ok": true])
  }

  func loginCaptcha() -> [String: Any] {
    ensureBuvid()
    guard let payload = json(
      base: "https://passport.bilibili.com",
      path: "/x/passport-login/captcha",
      query: ["source": "main_web"]
    ), biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any],
      let gee = data["geetest"] as? [String: Any] else {
      return ["ok": false, "error": "验证码初始化失败"]
    }
    return [
      "ok": true,
      "type": biibiagentString(data["type"]),
      "token": biibiagentString(data["token"]),
      "gt": biibiagentString(gee["gt"]),
      "challenge": biibiagentString(gee["challenge"])
    ]
  }

  func smsSend(tel: String, cid: String, token: String, challenge: String,
               validate: String, seccode: String) -> [String: Any] {
    guard let payload = postPassport(
      path: "/x/passport-login/web/sms/send",
      fields: [
        "cid": cid,
        "tel": tel,
        "source": "main_web",
        "token": token,
        "challenge": challenge,
        "validate": validate,
        "seccode": seccode
      ]
    ) else {
      return ["ok": false, "error": "短信发送失败"]
    }
    let code = biibiagentInt(payload["code"])
    let data = payload["data"] as? [String: Any]
    return [
      "ok": code == 0,
      "code": code,
      "message": biibiagentString(payload["message"]),
      "captchaKey": data == nil ? "" : biibiagentString(data?["captcha_key"])
    ]
  }

  func smsLogin(tel: String, cid: String, code: String, captchaKey: String) -> Data {
    guard let payload = postPassport(
      path: "/x/passport-login/web/login/sms",
      fields: [
        "cid": cid,
        "tel": tel,
        "code": code,
        "source": "main_web",
        "captcha_key": captchaKey
      ]
    ) else {
      return biibiagentError("短信登录失败")
    }
    let result = biibiagentInt(payload["code"])
    if result != 0 {
      return biibiagentError(biibiagentString(payload["message"]).isEmpty ? "短信登录失败" : biibiagentString(payload["message"]))
    }
    var out = session()
    out = out.isEmpty ? biibiagentData(["ok": true, "loggedIn": true]) : out
    return out
  }

  private func postPassport(path: String, fields: [String: String]) -> [String: Any]? {
    guard let url = URL(string: "https://passport.bilibili.com" + path) else { return nil }
    var request = URLRequest(url: url)
    request.httpMethod = "POST"
    request.timeoutInterval = 20
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://passport.bilibili.com/login", forHTTPHeaderField: "Referer")
    request.setValue("https://passport.bilibili.com", forHTTPHeaderField: "Origin")
    request.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
    let cookie = cookies.header()
    if !cookie.isEmpty { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
    request.httpBody = formEncode(fields).data(using: .utf8)
    guard let (data, response) = perform(request, session: apiSession) else { return nil }
    cookies.absorb(response)
    return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
  }

  /* ---------- account / community / discovery ---------- */

  func qrGenerate() -> Data {
    ensureBuvid()
    guard let payload = json(
      base: "https://passport.bilibili.com",
      path: "/x/passport-login/web/qrcode/generate"
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any] else {
      return biibiagentError("二维码生成失败")
    }
    return biibiagentData([
      "ok": true,
      "url": biibiagentString(data["url"]),
      "key": biibiagentString(data["qrcode_key"])
    ])
  }

  func qrPoll(key: String) -> Data {
    guard !key.isEmpty else { return biibiagentError("二维码已失效") }
    guard let payload = json(
      base: "https://passport.bilibili.com",
      path: "/x/passport-login/web/qrcode/poll",
      query: ["qrcode_key": key]
    ) else { return biibiagentError("登录状态查询失败") }
    let data = payload["data"] as? [String: Any] ?? [:]
    let state = biibiagentInt(data["code"])
    if state == 0 {
      if let raw = data["url"] as? String, !raw.isEmpty,
         let components = URLComponents(string: raw),
         let items = components.queryItems {
        let header = items.map { "\($0.name)=\($0.value ?? "")" }.joined(separator: "; ")
        if !header.isEmpty { importCookieHeader(header) }
      }
      return biibiagentData([
        "ok": true,
        "state": 0,
        "loggedIn": true,
        "url": biibiagentString(data["url"])
      ])
    }
    return biibiagentData([
      "ok": true,
      "state": state,
      "message": biibiagentString(data["message"])
    ])
  }

  func account() -> Data {
    let data = navData()
    let level = data?["level_info"] as? [String: Any]
    let vip = data?["vip"] as? [String: Any]
    let mid = biibiagentInt64(data?["mid"])
    var output: [String: Any] = [
      "ok": true,
      "loggedIn": biibiagentBool(data?["isLogin"]) || cookies.hasSession(),
      "hasSession": cookies.hasSession(),
      "name": biibiagentString(data?["uname"]),
      "face": biibiagentHTTPS(biibiagentString(data?["face"])),
      "mid": mid,
      "level": level == nil ? 0 : biibiagentInt(level?["current_level"]),
      "vip": vip != nil && biibiagentInt(vip?["status"]) == 1,
      "vipLabel": biibiagentString(vip?["label"]),
      "coins": data == nil ? 0 : biibiagentInt(data?["coins"]),
      "sign": biibiagentString(data?["sign"])
    ]
    if mid > 0, let relation = json(base: Self.apiBase, path: "/x/relation/stat", query: ["mid": "\(mid)"]),
       let relationData = relation["data"] as? [String: Any] {
      output["follower"] = biibiagentInt64(relationData["follower"])
      output["following"] = biibiagentInt64(relationData["following"])
    }
    return biibiagentData(output)
  }

  func favorites(page: Int) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看收藏") }
    let folder = defaultFolderId()
    guard folder > 0 else {
      return biibiagentData(["ok": true, "loggedIn": true, "items": [], "count": 0, "page": page, "title": "收藏夹", "note": "收藏夹为空"])
    }
    guard let payload = json(base: Self.apiBase, path: "/x/v3/fav/resource/list", query: [
      "media_id": "\(folder)", "pn": "\(max(1, page))", "ps": "20", "platform": "web"
    ]), let data = payload["data"] as? [String: Any] else {
      return biibiagentError("收藏接口不可用")
    }
    let medias = data["medias"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for media in medias { items.append(mediaVideo(media)) }
    return biibiagentData([
      "ok": true,
      "loggedIn": true,
      "items": items,
      "count": biibiagentInt(data["info"]),
      "page": max(1, page),
      "title": "收藏夹",
      "hasMore": medias.count >= 20,
      "note": items.isEmpty ? "收藏夹为空" : ""
    ])
  }

  func watchLater(page: Int) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看稍后再看") }
    guard let payload = json(base: Self.apiBase, path: "/x/v2/history/toview") else {
      return biibiagentError("稍后再看接口不可用")
    }
    let code = biibiagentInt(payload["code"])
    if code == -101 { return needLogin("登录后查看稍后再看") }
    if code != 0 {
      return apiFailure(code, biibiagentString(payload["message"]))
    }
    let data = payload["data"] as? [String: Any]
    let list = data?["list"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      let owner = item["owner"] as? [String: Any]
      let stat = item["stat"] as? [String: Any]
      let durationSec = biibiagentInt(item["duration"])
      let progress = biibiagentInt(item["progress"])
      let ownerName = biibiagentStripHTML(biibiagentString(owner?["name"]))
      let meta: String
      if durationSec > 0 {
        meta = progress > 0
          ? "\(ownerName) · 看到 \(biibiagentDuration(progress)) / \(biibiagentDuration(durationSec))"
          : "\(ownerName) · 时长 \(biibiagentDuration(durationSec))"
      } else {
        meta = ownerName
      }
      items.append([
        "bvid": biibiagentString(item["bvid"]),
        "aid": biibiagentInt64(item["aid"]),
        "cid": biibiagentInt64(item["cid"]),
        "mid": biibiagentInt64(owner?["mid"]),
        "title": biibiagentStripHTML(biibiagentString(item["title"])),
        "pic": biibiagentHTTPS(biibiagentString(item["pic"])),
        "owner": ownerName,
        "duration": biibiagentDuration(durationSec),
        "durationSec": durationSec,
        "progress": progress,
        "play": biibiagentInt64(stat?["view"]),
        "playText": "",
        "meta": meta
      ])
    }
    return biibiagentData([
      "ok": true,
      "loggedIn": true,
      "items": items,
      "page": max(1, page),
      "title": "稍后再看",
      "hasMore": false,
      "note": items.isEmpty ? "暂无稍后再看" : ""
    ])
  }

  func history(page: Int, cursor: String) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看历史") }
    var query: [String: String] = ["ps": "20", "type": "archive"]
    if cursor.contains("|") {
      let parts = cursor.split(separator: "|", maxSplits: 1, omittingEmptySubsequences: false)
      if parts.count == 2 {
        query["max"] = String(parts[0])
        query["view_at"] = String(parts[1])
      }
    }
    guard let payload = json(base: Self.apiBase, path: "/x/web-interface/history/cursor", query: query),
          let data = payload["data"] as? [String: Any] else {
      return biibiagentError("历史接口不可用")
    }
    let list = data["list"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      let history = item["history"] as? [String: Any]
      let durationSec = biibiagentInt(item["duration"])
      let progress = biibiagentInt(item["progress"])
      let bvid = history == nil ? biibiagentString(item["bvid"]) : biibiagentString(history?["bvid"])
      let aid = history == nil ? biibiagentInt64(item["oid"]) : biibiagentInt64(history?["oid"])
      let cid = history == nil ? 0 : biibiagentInt64(history?["cid"])
      let mid = history == nil ? 0 : biibiagentInt64(history?["mid"])
      let owner = biibiagentStripHTML(biibiagentString(item["author_name"]))
      let meta: String
      if durationSec > 0 {
        meta = "\(owner) · 看到 \(biibiagentDuration(progress)) / \(biibiagentDuration(durationSec))"
      } else {
        meta = owner
      }
      items.append([
        "bvid": bvid,
        "aid": aid,
        "cid": cid,
        "mid": mid,
        "title": biibiagentStripHTML(biibiagentString(item["title"])),
        "pic": biibiagentHTTPS(biibiagentString(item["cover"])),
        "owner": owner,
        "duration": biibiagentDuration(durationSec),
        "durationSec": durationSec,
        "progress": progress,
        "play": 0,
        "playText": "",
        "meta": meta
      ])
    }
    let cursorObject = data["cursor"] as? [String: Any]
    let maxCursor = cursorObject == nil ? 0 : biibiagentInt64(cursorObject?["max"])
    let viewAt = cursorObject == nil ? 0 : biibiagentInt64(cursorObject?["view_at"])
    return biibiagentData([
      "ok": true,
      "loggedIn": true,
      "items": items,
      "page": max(1, page),
      "next": maxCursor > 0 ? "\(maxCursor)|\(viewAt)" : "",
      "title": "历史",
      "hasMore": !items.isEmpty,
      "note": items.isEmpty ? "暂无历史" : ""
    ])
  }

  func following(page: Int) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看关注动态") }
    guard let payload = json(base: Self.apiBase, path: "/x/polymer/web-dynamic/v1/feed/all", query: [
      "type": "video", "page": "\(max(1, page))", "features": "itemOpusStyle"
    ]) else { return biibiagentError("关注接口不可用") }
    let code = biibiagentInt(payload["code"])
    if code == -101 { return needLogin("登录后查看关注动态") }
    if code != 0 { return apiFailure(code, biibiagentString(payload["message"])) }
    let data = payload["data"] as? [String: Any]
    let list = data?["items"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      let modules = item["modules"] as? [String: Any]
      let dynamic = modules?["module_dynamic"] as? [String: Any]
      let major = dynamic?["major"] as? [String: Any]
      if let archive = major?["archive"] as? [String: Any] {
        items.append(dynamicVideo(item, archive: archive))
      }
    }
    return biibiagentData(["ok": true, "loggedIn": true, "items": items, "page": max(1, page), "hasMore": list.count >= 20])
  }

  func dynamicFeed(page: Int, filter: String) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看动态") }
    guard let payload = json(base: Self.apiBase, path: "/x/polymer/web-dynamic/v1/feed/all", query: [
      "type": "all", "page": "\(max(1, page))", "features": "itemOpusStyle"
    ]) else { return biibiagentError("动态接口不可用") }
    let code = biibiagentInt(payload["code"])
    if code == -101 { return needLogin("登录后查看动态") }
    if code != 0 { return apiFailure(code, biibiagentString(payload["message"])) }
    let data = payload["data"] as? [String: Any]
    let list = data?["items"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      guard let row = dynamicRow(item) else { continue }
      let kind = biibiagentString(row["kind"])
      if filter == "video" && kind != "video" { continue }
      if filter == "image" && kind == "video" { continue }
      items.append(row)
    }
    return biibiagentData(["ok": true, "loggedIn": true, "items": items, "page": max(1, page), "hasMore": list.count >= 20])
  }

  func dynamicFeed(offset: String, filter: String) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看动态") }
    var query = ["type": "all", "features": "itemOpusStyle"]
    if !offset.isEmpty { query["offset"] = offset }
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/polymer/web-dynamic/v1/feed/all",
      query: query
    ) else { return biibiagentError("动态接口不可用") }
    let code = biibiagentInt(payload["code"])
    if code == -101 { return needLogin("登录后查看动态") }
    if code != 0 { return apiFailure(code, biibiagentString(payload["message"])) }
    let data = payload["data"] as? [String: Any]
    let list = data?["items"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      guard let row = dynamicRow(item) else { continue }
      let kind = biibiagentString(row["kind"])
      if filter == "video" && kind != "video" { continue }
      if filter == "image" && kind == "video" { continue }
      items.append(row)
    }
    let next = biibiagentString(data?["offset"])
    let more = (data?["has_more"] as? Bool) ?? (list.count >= 20)
    return biibiagentData([
      "ok": true, "loggedIn": true, "items": items,
      "offset": next, "hasMore": more
    ])
  }

  func messages(page: Int, filter: String) -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看消息") }
    let kind = filter == "at" ? "at" : (filter == "like" ? "like" : "reply")
    guard let payload = json(base: Self.apiBase, path: "/x/msgfeed/\(kind)", query: [
      "pn": "\(max(1, page))", "ps": "20"
    ]) else { return biibiagentError("消息接口不可用") }
    let code = biibiagentInt(payload["code"])
    if code == -101 { return needLogin("登录后查看消息") }
    if code != 0 { return apiFailure(code, biibiagentString(payload["message"])) }
    let data = payload["data"] as? [String: Any]
    let list = data?["items"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      var user = item["user"] as? [String: Any]
      if user == nil, let users = item["users"] as? [[String: Any]], let first = users.first { user = first }
      let source = item["item"] as? [String: Any]
      var text = biibiagentString(source?["source_content"])
      if text.isEmpty { text = biibiagentString(source?["target_reply_content"]) }
      if text.isEmpty { text = biibiagentString(source?["title"]) }
      if kind == "like" {
        let count = biibiagentInt(item["count"])
        let name = user == nil ? "有人" : biibiagentString(user?["uname"])
        text = "\(name)\(count > 1 ? " 等 \(count) 人" : "") 赞了你的评论"
      }
      let timestamp = biibiagentInt64(item["reply_time"]) != 0
        ? biibiagentInt64(item["reply_time"])
        : (biibiagentInt64(item["at_time"]) != 0 ? biibiagentInt64(item["at_time"]) : biibiagentInt64(item["like_time"]))
      items.append([
        "user": user == nil ? "用户" : biibiagentString(user?["uname"]),
        "avatar": biibiagentHTTPS(biibiagentString(user?["avatar"])),
        "mid": user == nil ? 0 : biibiagentInt64(user?["mid"]),
        "text": biibiagentStripHTML(text),
        "kind": kind,
        "unread": biibiagentInt(item["is_read"]) == 0,
        "time": timestamp
      ])
    }
    return biibiagentData(["ok": true, "loggedIn": true, "items": items, "page": max(1, page), "kind": kind, "hasMore": list.count >= 20])
  }

  func ranking(page: Int) -> Data {
    guard let payload = json(base: Self.apiBase, path: "/x/web-interface/ranking/v2", query: ["rid": "0", "type": "all"]),
          let data = payload["data"] as? [String: Any] else {
      return biibiagentError("排行榜不可用")
    }
    let list = data["list"] as? [[String: Any]] ?? []
    let start = (max(1, page) - 1) * 20
    var items: [[String: Any]] = []
    if start < list.count {
      for index in start..<min(list.count, start + 20) {
        items.append(video(list[index], search: false))
      }
    }
    return biibiagentData(["ok": true, "items": items, "page": max(1, page), "total": list.count, "hasMore": start + 20 < list.count])
  }

  /* ---------- UP space ---------- */

  func space(mid: Int64, page: Int, order: String, withProfile: Bool = true) -> Data {
    if mid <= 0 { return biibiagentError("缺少 UP 主 UID") }
    ensureBuvid()
    let pageNumber = max(1, page)
    let pageSize = 20
    let sort = order == "click" ? "click" : "pubdate"
    let referer = "https://space.bilibili.com/\(mid)/video"

    var payload = json(
      base: Self.apiBase,
      path: "/x/space/arc/search",
      query: [
        "mid": "\(mid)", "pn": "\(pageNumber)", "ps": "\(pageSize)",
        "tid": "0", "keyword": "", "order": sort,
        "order_avoided": "true", "jsonp": "jsonp"
      ]
    )
    var data = payload?["data"] as? [String: Any]
    var list = data?["list"] as? [String: Any]
    var videos = list?["vlist"] as? [[String: Any]]
    let oldPageInfo = data?["page"] as? [String: Any]
    let oldTotal = biibiagentInt(oldPageInfo?["count"])
    let usable = biibiagentInt(payload?["code"]) == 0
      && data != nil
      && (oldTotal == 0 || !(videos?.isEmpty ?? true))

    if !usable {
      let key = wbiKey()
      if !key.isEmpty {
        let params: [String: String] = [
          "mid": "\(mid)", "pn": "\(pageNumber)", "ps": "\(pageSize)",
          "tid": "0", "keyword": "", "order": sort, "platform": "web",
          "web_location": "1550101", "order_avoided": "true",
          "space_login_group": "2", "dm_img_list": "[]",
          "dm_img_str": "V2ViR0wgMS",
          "dm_cover_img_str": "SW50ZWwoUikgSEQgR3JhcGhpY3NJbnRlbA",
          "dm_img_inter": "{\"ds\":[],\"wh\":[0,0,0],\"of\":[0,0,0]}"
        ]
        payload = signedJSON(
          path: "/x/space/wbi/arc/search",
          query: wbiSign(params, key: key),
          referer: referer
        )
        data = payload?["data"] as? [String: Any]
        list = data?["list"] as? [String: Any]
        videos = list?["vlist"] as? [[String: Any]]
      }
    }

    let code = biibiagentInt(payload?["code"])
    guard code == 0, let spaceData = data, let rows = videos else {
      let message = biibiagentString(payload?["message"])
      return biibiagentError(message.isEmpty ? "UP 主空间加载失败" : message)
    }
    let pageInfo = spaceData["page"] as? [String: Any]
    let total = biibiagentInt(pageInfo?["count"])
    var items: [[String: Any]] = []
    for row in rows {
      let owner = biibiagentStripHTML(biibiagentString(row["author"]))
      let plays = biibiagentInt64(row["play"])
      let duration = biibiagentString(row["duration"])
      items.append([
        "bvid": biibiagentString(row["bvid"]),
        "aid": biibiagentInt64(row["aid"]),
        "cid": biibiagentInt64(row["cid"]),
        "title": biibiagentStripHTML(biibiagentString(row["title"])),
        "pic": biibiagentHTTPS(biibiagentString(row["pic"])),
        "owner": owner,
        "ownerFace": biibiagentHTTPS(biibiagentString(row["face"])),
        "mid": biibiagentInt64(row["mid"]) != 0 ? biibiagentInt64(row["mid"]) : mid,
        "duration": duration,
        "durationSec": biibiagentDurationSeconds(duration),
        "pubdate": biibiagentInt64(row["pubdate"]) != 0
          ? biibiagentInt64(row["pubdate"]) : biibiagentInt64(row["created"]),
        "play": plays,
        "playText": biibiagentCount(plays),
        "like": biibiagentInt64(row["like"]),
        "desc": biibiagentStripHTML(biibiagentString(row["description"])),
        "meta": "\(owner) · \(biibiagentCount(plays)) 播放"
      ])
    }

    var output: [String: Any] = [
      "ok": true,
      "items": items,
      "total": total,
      "page": pageNumber,
      "hasMore": total > pageNumber * pageSize || (total == 0 && items.count >= pageSize)
    ]

    if withProfile {
      if let cardPayload = json(
        base: Self.apiBase,
        path: "/x/web-interface/card",
        query: ["mid": "\(mid)", "photo": "true"]
      ), let cardData = cardPayload["data"] as? [String: Any],
         let card = cardData["card"] as? [String: Any] {
        output["name"] = biibiagentStripHTML(biibiagentString(card["name"]))
        output["face"] = biibiagentHTTPS(biibiagentString(card["face"]))
        output["sign"] = biibiagentStripHTML(biibiagentString(card["sign"]))
        output["follower"] = biibiagentInt64(card["fans"])
      }
      if let statePayload = json(
        base: Self.apiBase,
        path: "/x/relation",
        query: ["fid": "\(mid)"]
      ), let state = statePayload["data"] as? [String: Any] {
        let attribute = biibiagentInt(state["attribute"])
        output["followed"] = attribute == 1 || attribute == 2 || attribute == 6
      }
      if let relationPayload = json(
        base: Self.apiBase,
        path: "/x/relation/stat",
        query: ["mid": "\(mid)"]
      ), let stats = relationPayload["data"] as? [String: Any] {
        output["follower"] = biibiagentInt64(stats["follower"])
        output["following"] = biibiagentInt64(stats["following"])
      }
    }
    return biibiagentData(output)
  }

  func bangumi(page: Int, seasonType: Int) -> Data {
    let type = seasonType <= 0 ? 1 : seasonType
    guard let payload = json(base: Self.apiBase, path: "/pgc/season/index/result", query: [
      "season_type": "\(type)", "page": "\(max(1, page))", "pagesize": "20",
      "order": "3", "st": "1", "sort": "0", "type": "1"
    ]), let data = payload["data"] as? [String: Any] else {
      return biibiagentError("番剧索引不可用")
    }
    let list = data["list"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for item in list {
      var meta = biibiagentStripHTML(biibiagentString(item["index_show"]))
      let rating = biibiagentInt(item["rating"])
      if rating > 0 { meta += (meta.isEmpty ? "" : " · ") + "\(rating) 分" }
      items.append([
        "kind": "season",
        "seasonId": biibiagentInt64(item["season_id"]),
        "title": biibiagentStripHTML(biibiagentString(item["title"])),
        "pic": biibiagentHTTPS(biibiagentString(item["cover"])),
        "owner": "番剧",
        "duration": "",
        "bvid": "",
        "aid": 0,
        "cid": 0,
        "meta": meta,
        "badge": biibiagentString(item["badge"])
      ])
    }
    return biibiagentData(["ok": true, "items": items, "page": max(1, page), "hasMore": list.count >= 20])
  }

  func season(seasonId: Int64) -> Data {
    guard let payload = json(base: Self.apiBase, path: "/pgc/view/web/season", query: ["season_id": "\(seasonId)"]),
          let result = payload["result"] as? [String: Any] else {
      return biibiagentError("番剧详情不可用")
    }
    let episodes = result["episodes"] as? [[String: Any]] ?? []
    var items: [[String: Any]] = []
    for (index, episode) in episodes.enumerated() {
      let epId = biibiagentInt64(episode["id"]) != 0 ? biibiagentInt64(episode["id"]) : biibiagentInt64(episode["ep_id"])
      let title = biibiagentString(episode["long_title"]).isEmpty
        ? biibiagentString(episode["title"])
        : biibiagentString(episode["long_title"])
      items.append([
        "epId": epId,
        "bvid": biibiagentString(episode["bvid"]),
        "cid": biibiagentInt64(episode["cid"]),
        "aid": biibiagentInt64(episode["aid"]),
        "title": biibiagentStripHTML(title.isEmpty ? "第 \(index + 1) 集" : title),
        "duration": biibiagentString(episode["duration"]),
        "pic": biibiagentHTTPS(biibiagentString(episode["cover"]))
      ])
    }
    return biibiagentData([
      "ok": true,
      "seasonId": seasonId,
      "title": biibiagentStripHTML(biibiagentString(result["title"])),
      "cover": biibiagentHTTPS(biibiagentString(result["cover"])),
      "evaluate": biibiagentStripHTML(biibiagentString(result["evaluate"])),
      "episodes": items
    ])
  }

  func playPgc(epId: Int64, bvid: String, cid: Int64, qn: Int) -> Data {
    return playPgc(
      epId: epId, bvid: bvid, cid: cid, qn: qn, allowDash: true)
  }

  func playPgcProgressive(epId: Int64, bvid: String, cid: Int64, qn: Int) -> Data {
    return playPgc(
      epId: epId, bvid: bvid, cid: cid, qn: min(qn, 80), allowDash: false)
  }

  private func playPgc(
    epId: Int64,
    bvid: String,
    cid: Int64,
    qn: Int,
    allowDash: Bool
  ) -> Data {
    guard cookies.hasSession() else { return biibiagentError("请先登录") }
    let target = qn <= 0 ? 80 : qn
    ensureBuvid()
    if allowDash,
       let dash = resolvePgcDash(epId: epId, cid: cid, ceiling: target) {
      BiiBiiAgentTrace.mark(
        "bili",
        "pgc DASH OK ep=\(epId) quality=\(biibiagentInt(dash["quality"]))")
      return biibiagentData(dash)
    }
    var plan: [(qn: Int, extra: [String: String])] = []
    for value in PlaybackSettings.qualityCandidates(upTo: target) {
      plan.append((value, ["fnval": "1", "fnver": "0", "fourk": "1"]))
    }
    if target >= 64 {
      plan.append((64, ["fnval": "1", "platform": "html5", "high_quality": "1"]))
    }
    if target >= 16 {
      plan.append((16, ["fnval": "1", "try_look": "1"]))
      plan.append((16, ["fnval": "1", "platform": "html5", "try_look": "1"]))
    }
    var lastCode = 0
    var lastMessage = ""
    var sawDashOnly = false
    var bestOutput: [String: Any]?
    var bestQuality = 0
    for attempt in plan {
      var query = ["ep_id": "\(epId)", "qn": "\(attempt.qn)"]
      query.merge(attempt.extra) { _, new in new }
      guard let payload = json(
        base: Self.apiBase,
        path: "/pgc/player/web/playurl",
        query: query
      ) else { continue }
      let code = biibiagentInt(payload["code"])
      let result = (payload["result"] as? [String: Any])
        ?? (payload["data"] as? [String: Any])
      if code == 0, let result = result,
         let durl = result["durl"] as? [[String: Any]], !durl.isEmpty,
         var output = makePlayOutput(data: result, durl: durl, cid: cid) {
        output["pgc"] = true
        let actual = biibiagentInt(result["quality"])
        if actual > bestQuality {
          bestOutput = output
          bestQuality = actual
        }
        if actual >= attempt.qn {
          if actual >= bestQuality { return biibiagentData(output) }
          break
        }
        continue
      }
      if let result = result, result["dash"] is [String: Any] { sawDashOnly = true }
      lastCode = code
      lastMessage = biibiagentString(payload["message"])
      if code == -404 || code == -101 || code == -400 || code == -10403 {
        break
      }
    }
    if let bestOutput { return biibiagentData(bestOutput) }
    if lastCode == -10403 {
      return biibiagentError("该番剧在当前地区不可播放")
    }
    if lastCode == 87008 || lastCode == 87007 {
      return biibiagentError("该番剧需要大会员或付费观看")
    }
    if sawDashOnly {
      return biibiagentError("该番剧只有 DASH 源，暂时无法播放")
    }
    if !lastMessage.isEmpty {
      return biibiagentError("番剧播放地址获取失败：\(lastMessage)")
    }
    return biibiagentError("番剧播放地址获取失败，请稍后再试")
  }

  func live(page: Int) -> Data {
    guard let payload = json(base: "https://api.live.bilibili.com", path: "/room/v1/room/get_user_recommend",
                             query: ["page": "\(max(1, page))", "page_size": "20"]),
          let list = payload["data"] as? [[String: Any]] else {
      return biibiagentError("直播推荐不可用")
    }
    var items: [[String: Any]] = []
    for item in list {
      let roomId = biibiagentInt64(item["roomid"])
      if roomId <= 0 { continue }
      let owner = biibiagentStripHTML(biibiagentString(item["uname"]))
      let online = biibiagentInt64(item["online"])
      items.append([
        "kind": "live",
        "live": true,
        "roomId": roomId,
        "title": biibiagentStripHTML(biibiagentString(item["title"])),
        "pic": biibiagentHTTPS(biibiagentString(item["user_cover"]).isEmpty
          ? (biibiagentString(item["system_cover"]).isEmpty ? biibiagentString(item["keyframe"]) : biibiagentString(item["system_cover"]))
          : biibiagentString(item["user_cover"])),
        "owner": owner,
        "mid": biibiagentInt64(item["uid"]),
        "duration": "LIVE",
        "online": online,
        "meta": "\(owner) · \(biibiagentCount(online)) 人气",
        "area": biibiagentStripHTML(biibiagentString(item["areaName"]))
      ])
    }
    return biibiagentData(["ok": true, "items": items, "page": max(1, page), "hasMore": list.count >= 20])
  }

  func liveDanmuInfo(roomId: Int64) -> Data {
    let params = ["id": "\(roomId)", "type": "0", "web_location": "444.8"]
    let key = wbiKey()
    let query = key.isEmpty
      ? "id=\(roomId)&type=0&web_location=444.8"
      : wbiSign(params, key: key)
    guard roomId > 0,
          let url = URL(string: "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?" + query) else {
      return biibiagentError("直播弹幕信息不可用")
    }
    var request = URLRequest(url: url)
    request.timeoutInterval = 15
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://live.bilibili.com/\(roomId)", forHTTPHeaderField: "Referer")
    request.setValue("https://live.bilibili.com", forHTTPHeaderField: "Origin")
    let cookie = cookies.header()
    if !cookie.isEmpty { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
    guard let (data, http) = perform(request, session: apiSession) else {
      return biibiagentError("直播弹幕信息不可用")
    }
    cookies.absorb(http)
    guard let payload = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
      return biibiagentError("直播弹幕信息不可用")
    }
    let code = biibiagentInt(payload["code"])
    guard code == 0, let info = payload["data"] as? [String: Any] else {
      return apiFailure(code, biibiagentString(payload["message"]))
    }
    let hosts = info["host_list"] as? [[String: Any]] ?? []
    let first = hosts.first
    return biibiagentData([
      "ok": true,
      "token": biibiagentString(info["token"]),
      "host": first == nil ? "broadcastlv.chat.bilibili.com" : biibiagentString(first?["host"]),
      "wssPort": first == nil ? 443 : biibiagentInt(first?["wss_port"])
    ])
  }

  func liveRoom(roomId: Int64) -> Data {
    guard let url = URL(string: "https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo?room_id=\(roomId)&protocol=0,1&format=0,1,2&codec=0,1&qn=10000&platform=web&ptype=8") else {
      return biibiagentError("直播地址错误")
    }
    var request = URLRequest(url: url)
    request.timeoutInterval = 15
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://live.bilibili.com/\(roomId)", forHTTPHeaderField: "Referer")
    request.setValue("https://live.bilibili.com", forHTTPHeaderField: "Origin")
    let cookie = cookies.header()
    if !cookie.isEmpty { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
    guard let (data, http) = perform(request, session: apiSession) else { return biibiagentError("直播接口不可用") }
    cookies.absorb(http)
    guard let payload = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
          let result = payload["data"] as? [String: Any] else {
      return biibiagentError("直播接口不可用")
    }
    let playInfo = result["playurl_info"] as? [String: Any]
    let playurl = playInfo?["playurl"] as? [String: Any]
    let streams = playurl?["stream"] as? [[String: Any]] ?? []
    var hls = ""
    var flv = ""
    for stream in streams {
      let protocolName = biibiagentString(stream["protocol_name"])
      let formats = stream["format"] as? [[String: Any]] ?? []
      for format in formats {
        let codecs = format["codec"] as? [[String: Any]] ?? []
        for codec in codecs where biibiagentString(codec["codec_name"]) == "avc" {
          guard let built = liveURL(codec), !built.isEmpty else { continue }
          if protocolName == "http_hls" { hls = built }
          if protocolName == "http_stream" && biibiagentString(format["format_name"]) == "flv" { flv = built }
        }
      }
    }
    return biibiagentData([
      "ok": true,
      "roomId": roomId,
      "liveStatus": biibiagentInt(result["live_status"]),
      "url": hls.isEmpty ? flv : hls,
      "format": hls.isEmpty ? "flv" : "hls",
      "title": biibiagentStripHTML(biibiagentString(result["title"])),
      "owner": biibiagentStripHTML(biibiagentString(result["uname"]))
    ])
  }

  func liveHistory(roomId: Int64) -> Data {
    guard roomId > 0,
          let url = URL(string: "https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid=\(roomId)&room_type=0") else {
      return biibiagentError("直播弹幕不可用")
    }
    var request = URLRequest(url: url)
    request.timeoutInterval = 12
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://live.bilibili.com/\(roomId)", forHTTPHeaderField: "Referer")
    request.setValue("https://live.bilibili.com", forHTTPHeaderField: "Origin")
    let cookie = cookies.header()
    if !cookie.isEmpty { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
    guard let (data, http) = perform(request, session: apiSession) else {
      return biibiagentError("直播弹幕不可用")
    }
    cookies.absorb(http)
    guard let payload = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
          let room = (payload["data"] as? [String: Any])?["room"] as? [[String: Any]] else {
      return biibiagentError("直播弹幕不可用")
    }
    let rows: [[String: Any]] = room.suffix(20).compactMap { row in
      let text = biibiagentString(row["text"])
      if text.isEmpty { return nil }
      let base = (row["user"] as? [String: Any])?["base"] as? [String: Any]
      var name = biibiagentString(row["nickname"])
      if name.isEmpty { name = biibiagentString(base?["name"]) }
      return [
        "user": name.isEmpty ? "观众" : name,
        "text": text,
        "time": biibiagentString(row["timeline"])
      ]
    }
    return biibiagentData(["ok": true, "items": rows])
  }

  func searchHot() -> Data {
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/web-interface/search/square",
      query: ["limit": "10"]
    ),
      biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any],
      let trending = data["trending"] as? [String: Any],
      let list = trending["list"] as? [[String: Any]] else {
      return biibiagentError("热搜不可用")
    }
    let rows: [[String: Any]] = list.compactMap { row in
      let keyword = biibiagentString(row["keyword"])
      if keyword.isEmpty { return nil }
      let show = biibiagentString(row["show_name"])
      return ["keyword": keyword, "show": show.isEmpty ? keyword : show]
    }
    return biibiagentData(["ok": true, "items": rows])
  }

  private func liveURL(_ codec: [String: Any]) -> String? {
    let base = biibiagentString(codec["base_url"])
    guard !base.isEmpty, let infos = codec["url_info"] as? [[String: Any]], let info = infos.first else { return nil }
    let host = biibiagentString(info["host"])
    let extra = biibiagentString(info["extra"])
    guard !host.isEmpty else { return nil }
    let separator = (base.hasSuffix("?") || base.hasSuffix("&") || extra.isEmpty) ? "" : "&"
    return "\(host)\(base)\(separator)\(extra)"
  }

  func zone(rid: Int, page: Int) -> Data {
    let area = rid <= 0 ? 1 : rid
    guard let payload = json(base: Self.apiBase, path: "/x/web-interface/newlist", query: [
      "rid": "\(area)", "pn": "\(max(1, page))", "ps": "20"
    ]), let data = payload["data"] as? [String: Any] else {
      return biibiagentError("分区不可用")
    }
    let archives = data["archives"] as? [[String: Any]] ?? []
    return biibiagentData([
      "ok": true,
      "items": archives.map { video($0, search: false) },
      "page": max(1, page),
      "rid": area,
      "title": biibiagentStripHTML(biibiagentString(data["name"])),
      "hasMore": archives.count >= 20
    ])
  }

  func videoInfo(bvid: String) -> Data {
    videoInfo(query: ["bvid": bvid])
  }

  func videoInfo(aid: Int64) -> Data {
    videoInfo(query: ["aid": "\(aid)"])
  }

  private func videoInfo(query: [String: String]) -> Data {
    guard let payload = json(base: Self.apiBase, path: "/x/web-interface/view", query: query),
          let data = payload["data"] as? [String: Any] else {
      return biibiagentError("视频信息不可用")
    }
    let owner = data["owner"] as? [String: Any]
    let stat = data["stat"] as? [String: Any]
    let pages = data["pages"] as? [[String: Any]] ?? []
    let bvid = biibiagentString(data["bvid"])
    var output: [String: Any] = [
      "ok": true,
      "bvid": bvid,
      "aid": biibiagentInt64(data["aid"]),
      "cid": biibiagentInt64(data["cid"]),
      "mid": owner == nil ? 0 : biibiagentInt64(owner?["mid"]),
      "owner": biibiagentStripHTML(biibiagentString(owner?["name"])),
      "ownerFace": biibiagentHTTPS(biibiagentString(owner?["face"])),
      "title": biibiagentStripHTML(biibiagentString(data["title"])),
      "desc": biibiagentStripHTML(biibiagentString(data["desc"])),
      "pic": biibiagentHTTPS(biibiagentString(data["pic"])),
      "pubdate": biibiagentInt64(data["pubdate"]),
      "duration": biibiagentDuration(biibiagentInt(data["duration"])),
      "durationSec": biibiagentInt(data["duration"]),
      "seasonId": biibiagentInt64(data["season_id"])
    ]
    if let stat = stat {
      output["stat"] = [
        "view": biibiagentInt64(stat["view"]),
        "danmaku": biibiagentInt64(stat["danmaku"]),
        "reply": biibiagentInt64(stat["reply"]),
        "favorite": biibiagentInt64(stat["favorite"]),
        "coin": biibiagentInt64(stat["coin"]),
        "share": biibiagentInt64(stat["share"]),
        "like": biibiagentInt64(stat["like"])
      ]
    }
    var ownerList: [[String: Any]] = []
    if let owner = owner, biibiagentInt64(owner["mid"]) > 0 {
      ownerList.append([
        "mid": biibiagentInt64(owner["mid"]),
        "name": biibiagentStripHTML(biibiagentString(owner["name"])),
        "face": biibiagentHTTPS(biibiagentString(owner["face"])),
        "role": ""
      ])
    }
    if let staff = data["staff"] as? [[String: Any]] {
      for member in staff {
        let mid = biibiagentInt64(member["mid"])
        guard mid > 0 else { continue }
        let name = biibiagentStripHTML(biibiagentString(member["name"]))
        let face = biibiagentHTTPS(biibiagentString(member["face"]))
        let role = biibiagentString(member["title"])
        if let index = ownerList.firstIndex(where: {
          biibiagentInt64($0["mid"]) == mid
        }) {
          if biibiagentString(ownerList[index]["role"]).isEmpty, !role.isEmpty {
            ownerList[index]["role"] = role
          }
          if biibiagentString(ownerList[index]["face"]).isEmpty, !face.isEmpty {
            ownerList[index]["face"] = face
          }
        } else {
          ownerList.append([
            "mid": mid, "name": name, "face": face, "role": role
          ])
        }
      }
    }
    output["owners"] = ownerList
    output["pages"] = pages.enumerated().map { pair -> [String: Any] in
      let index = pair.offset
      let page = pair.element
      return [
        "cid": biibiagentInt64(page["cid"]),
        "page": biibiagentInt(page["page"]) == 0 ? index + 1 : biibiagentInt(page["page"]),
        "title": biibiagentStripHTML(biibiagentString(page["part"])),
        "duration": biibiagentInt(page["duration"])
      ]
    }
    if cookies.hasSession(), !bvid.isEmpty,
       let relationPayload = json(base: Self.apiBase, path: "/x/web-interface/archive/relation", query: ["bvid": bvid]),
       var relation = relationPayload["data"] as? [String: Any] {
      if let nested = relation["relation"] as? [String: Any] { relation = nested }
      output["liked"] = biibiagentBool(relation["like"])
      output["coined"] = biibiagentInt(relation["coin"])
      output["faved"] = biibiagentBool(relation["favorite"])
      output["followed"] = biibiagentBool(relation["attention"])
    }
    if cookies.hasSession(), biibiagentInt64(output["aid"]) > 0 {
      let account = accountMid()
      if account > 0,
         let folderPayload = json(
           base: Self.apiBase,
           path: "/x/v3/fav/folder/created/list-all",
           query: ["up_mid": "\(account)", "type": "2",
                   "rid": "\(biibiagentInt64(output["aid"]))"]),
         biibiagentInt(folderPayload["code"]) == 0,
         let folderData = folderPayload["data"] as? [String: Any] {
        let list = folderData["list"] as? [[String: Any]] ?? []
        let folders: [[String: Any]] = list.map { folder in
          [
            "id": biibiagentInt64(folder["id"]),
            "title": biibiagentString(folder["title"]),
            "count": biibiagentInt(folder["media_count"]),
            "faved": biibiagentInt(folder["fav_state"]) == 1,
          ]
        }
        output["favoriteFolders"] = folders
        if folders.contains(where: { biibiagentBool($0["faved"]) }) {
          output["faved"] = true
        }
      }
    }
    return biibiagentData(output)
  }

  func related(bvid: String) -> Data {
    let id = bvid.trimmingCharacters(in: .whitespacesAndNewlines)
    if id.isEmpty { return biibiagentError("缺少视频编号") }
    ensureBuvid()
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/web-interface/archive/related",
      query: ["bvid": id]
    ),
      biibiagentInt(payload["code"]) == 0,
      let list = payload["data"] as? [[String: Any]] else {
      return biibiagentError("相关推荐不可用")
    }
    let items = list.map { video($0, search: false) }
    return biibiagentData(["ok": true, "bvid": id, "items": items])
  }

  func like(aid: Int64, on: Bool) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm("https://api.bilibili.com/x/web-interface/archive/like", fields: [
      "aid": "\(aid)", "like": on ? "1" : "2", "csrf": csrfToken()
    ]) else { return biibiagentError("点赞失败") }
    return writeResult(payload, key: "liked", value: on)
  }

  /// Bilibili's official share text: a bracketed video title followed by a
  /// b23.tv short link. The endpoint needs the aid, so callers without one
  /// should use their own title + long-link fallback.
  func shareContent(aid: Int64, title: String) -> Data {
    guard aid > 0 else { return biibiagentError("缺少视频信息") }
    ensureBuvid()
    let buvid = cookies.get("buvid3") ?? "biibiagent"
    guard let payload = postForm(
      "https://api.bilibili.com/x/share/click",
      fields: [
        "platform": "unix",
        "share_channel": "COPY",
        "share_id": "main.ugc-video-detail.0.0.pv",
        "share_mode": "4",
        "oid": "\(aid)",
        "buvid": buvid,
        "build": "7710300",
        "share_title": title,
        "ts": "\(Int(Date().timeIntervalSince1970))",
      ]) else {
      return biibiagentError("生成分享链接失败")
    }
    let code = biibiagentInt(payload["code"])
    let data = payload["data"] as? [String: Any]
    let content = biibiagentString(data?["content"])
      .trimmingCharacters(in: .whitespacesAndNewlines)
    guard code == 0, !content.isEmpty else {
      return apiFailure(code, biibiagentString(payload["message"]))
    }
    return biibiagentData(["ok": true, "content": content])
  }

  func coin(aid: Int64, count: Int, likeAlso: Bool) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm("https://api.bilibili.com/x/web-interface/coin/add", fields: [
      "aid": "\(aid)", "multiply": "\(min(2, max(1, count)))",
      "select_like": likeAlso ? "1" : "0", "csrf": csrfToken()
    ]) else { return biibiagentError("投币失败") }
    var result = writeResultObject(payload, key: "coined", value: true)
    let data = payload["data"] as? [String: Any]
    result["liked"] = biibiagentBool(data?["like"])
    return biibiagentData(result)
  }

  func favorite(aid: Int64, on: Bool) -> Data {
    return favorite(aid: aid, folderId: 0, on: on)
  }

  func favorite(aid: Int64, folderId: Int64, on: Bool) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    var folder = folderId
    if folder <= 0 { folder = defaultFolderId() }
    guard folder > 0 else { return apiFailure(-1, "没有可用的收藏夹") }
    guard let payload = postForm("https://api.bilibili.com/x/v3/fav/resource/deal", fields: [
      "rid": "\(aid)", "type": "2",
      "add_media_ids": on ? "\(folder)" : "",
      "del_media_ids": on ? "" : "\(folder)",
      "csrf": csrfToken()
    ]) else { return biibiagentError("收藏失败") }
    return writeResult(payload, key: "faved", value: on)
  }

  func favoriteFolders(aid: Int64 = 0) -> Data {
    guard cookies.hasSession() else { return needLogin("请先登录") }
    let mid = accountMid()
    guard mid > 0 else { return needLogin("请先登录") }
    var query = ["up_mid": "\(mid)", "type": "2"]
    if aid > 0 { query["rid"] = "\(aid)" }
    guard let payload = json(
      base: Self.apiBase,
      path: "/x/v3/fav/folder/created/list-all",
      query: query
    ), biibiagentInt(payload["code"]) == 0,
      let data = payload["data"] as? [String: Any] else {
      return biibiagentError("收藏夹加载失败")
    }
    let list = data["list"] as? [[String: Any]] ?? []
    let folders: [[String: Any]] = list.map { folder in
      [
        "id": biibiagentInt64(folder["id"]),
        "title": biibiagentString(folder["title"]),
        "count": biibiagentInt(folder["media_count"]),
        "faved": biibiagentInt(folder["fav_state"]) == 1,
      ]
    }
    return biibiagentData(["ok": true, "folders": folders])
  }

  func createFavoriteFolder(title: String) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    let name = title.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !name.isEmpty else { return biibiagentError("收藏夹名称不能为空") }
    guard let payload = postForm("https://api.bilibili.com/x/v3/fav/folder/add", fields: [
      "title": name, "privacy": "0", "csrf": csrfToken()
    ]) else { return biibiagentError("新建收藏夹失败") }
    let code = biibiagentInt(payload["code"])
    guard code == 0, let data = payload["data"] as? [String: Any] else {
      return apiFailure(code, biibiagentString(payload["message"]))
    }
    return biibiagentData([
      "ok": true, "id": biibiagentInt64(data["id"]),
      "title": name, "count": 0,
    ])
  }

  func relationState(mid: Int64) -> Data {
    guard mid > 0 else { return biibiagentError("缺少用户 UID") }
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = json(base: Self.apiBase, path: "/x/relation",
                             query: ["fid": "\(mid)"]) else {
      return biibiagentError("关注状态获取失败")
    }
    let code = biibiagentInt(payload["code"])
    guard code == 0, let data = payload["data"] as? [String: Any] else {
      return apiFailure(code == 0 ? -1 : code, biibiagentString(payload["message"]))
    }
    let attribute = biibiagentInt(data["attribute"])
    let followed = attribute == 1 || attribute == 2 || attribute == 6
    return biibiagentData(["ok": true, "followed": followed, "attribute": attribute])
  }

  func follow(mid: Int64, on: Bool) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm("https://api.bilibili.com/x/relation/modify", fields: [
      "fid": "\(mid)", "act": on ? "1" : "2", "re_src": "11", "csrf": csrfToken()
    ]) else { return biibiagentError("关注失败") }
    return writeResult(payload, key: "followed", value: on)
  }

  func sendComment(aid: Int64, message: String) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm("https://api.bilibili.com/x/v2/reply/add", fields: [
      "oid": "\(aid)", "type": "1", "message": message, "csrf": csrfToken()
    ]) else { return biibiagentError("评论发送失败") }
    var result = writeResultObject(payload, key: "sent", value: true)
    if biibiagentBool(result["ok"]) {
      let data = payload["data"] as? [String: Any]
      result["rpid"] = data == nil ? 0 : biibiagentInt64(data?["rpid"])
    }
    return biibiagentData(result)
  }

  func reportHistory(aid: Int64, cid: Int64, progress: Int) -> Data {
    guard aid > 0, cid > 0 else { return biibiagentError("缺少视频信息") }
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm(
      "https://api.bilibili.com/x/v2/history/report",
      fields: [
        "aid": "\(aid)",
        "cid": "\(cid)",
        "progress": "\(max(0, progress))",
        "platform": "android",
        "csrf": csrfToken(),
      ]) else {
      return biibiagentError("历史记录上报失败")
    }
    return writeResult(payload, key: "reported", value: true)
  }

  func sendDanmaku(cid: Int64, message: String, progressMs: Int64) -> Data {
    guard canWrite() else { return needLogin("请先登录") }
    guard let payload = postForm("https://api.bilibili.com/x/v2/dm/post", fields: [
      "type": "1", "oid": "\(cid)", "msg": message, "progress": "\(max(0, progressMs))",
      "color": "16777215", "fontsize": "25", "pool": "0", "mode": "1", "plat": "1",
      "csrf": csrfToken()
    ]) else { return biibiagentError("弹幕发送失败") }
    return writeResult(payload, key: "sent", value: true)
  }

  /* ---------- helpers for community APIs ---------- */

  private func wbiKey() -> String {
    let now = Date().timeIntervalSince1970
    if !cachedWbiKey.isEmpty && now - cachedWbiAt < 6 * 60 * 60 {
      return cachedWbiKey
    }
    // If the nav request is being rate limited, do not fire one for every
    // playurl variant; wait out the risk-control window.
    if now < wbiRetryAt { return "" }
    guard let data = navData(), let wbi = data["wbi_img"] as? [String: Any] else {
      wbiRetryAt = now + 60
      return ""
    }
    let img = wbiFileKey(biibiagentString(wbi["img_url"]))
    let sub = wbiFileKey(biibiagentString(wbi["sub_url"]))
    if img.isEmpty || sub.isEmpty {
      wbiRetryAt = now + 60
      return ""
    }
    let raw = Array(img + sub)
    var mixed = ""
    for index in Self.wbiMixinKey where index < raw.count {
      mixed.append(raw[index])
    }
    cachedWbiKey = String(mixed.prefix(32))
    cachedWbiAt = now
    wbiRetryAt = 0
    return cachedWbiKey
  }

  private func wbiSign(_ params: [String: String], key: String) -> String {
    let query = params
      .sorted { $0.key < $1.key }
      .map { "\(wbiEncode($0.key))=\(wbiEncode($0.value))" }
      .joined(separator: "&")
    let signed = query + "&wts=\(Int(Date().timeIntervalSince1970))"
    return signed + "&w_rid=" + md5(signed + key)
  }

  private func wbiEncode(_ value: String) -> String {
    var allowed = CharacterSet.alphanumerics
    allowed.insert(charactersIn: "-_.~")
    return value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value
  }

  private func wbiFileKey(_ url: String) -> String {
    guard let last = url.split(separator: "/").last else { return "" }
    let name = String(last)
    if let dot = name.firstIndex(of: ".") {
      return String(name[..<dot])
    }
    return name
  }

  private func md5(_ text: String) -> String {
    let data = Data(text.utf8)
    var digest = [UInt8](repeating: 0, count: Int(CC_MD5_DIGEST_LENGTH))
    data.withUnsafeBytes { buffer in
      _ = CC_MD5(buffer.baseAddress, CC_LONG(data.count), &digest)
    }
    return digest.map { String(format: "%02x", $0) }.joined()
  }

  private func signedJSON(
    path: String,
    query: String,
    referer: String,
    origin: String = "https://space.bilibili.com"
  ) -> [String: Any]? {
    guard let url = URL(string: Self.apiBase + path + "?" + query) else { return nil }
    var request = URLRequest(url: url)
    request.httpMethod = "GET"
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue(referer, forHTTPHeaderField: "Referer")
    request.setValue(origin, forHTTPHeaderField: "Origin")
    request.setValue("application/json, text/plain, */*", forHTTPHeaderField: "Accept")
    request.setValue("zh-CN,zh;q=0.9,en;q=0.8", forHTTPHeaderField: "Accept-Language")
    let header = cookies.header()
    if !header.isEmpty { request.setValue(header, forHTTPHeaderField: "Cookie") }
    guard let result = perform(request, session: apiSession), result.1.statusCode < 400 else { return nil }
    cookies.absorb(result.1)
    return (try? JSONSerialization.jsonObject(with: result.0)) as? [String: Any]
  }

  private func navData() -> [String: Any]? {
    json(base: Self.apiBase, path: "/x/web-interface/nav")?["data"] as? [String: Any]
  }

  private func accountMid() -> Int64 {
    if cachedMid > 0 { return cachedMid }
    if let data = navData() { cachedMid = biibiagentInt64(data["mid"]) }
    if cachedMid <= 0, let value = cookies.get("DedeUserID"), let parsed = Int64(value) { cachedMid = parsed }
    return cachedMid
  }

  private func defaultFolderId() -> Int64 {
    if cachedFolderId > 0 { return cachedFolderId }
    let mid = accountMid()
    guard mid > 0 else { return 0 }
    guard let payload = json(base: Self.apiBase, path: "/x/v3/fav/folder/created/list-all", query: ["up_mid": "\(mid)"]),
          let data = payload["data"] as? [String: Any],
          let list = data["list"] as? [[String: Any]] else { return 0 }
    var first: Int64 = 0
    for folder in list {
      let id = biibiagentInt64(folder["id"])
      if id <= 0 { continue }
      if first == 0 { first = id }
      if biibiagentInt(folder["media_count"]) > 0 { first = id; break }
    }
    cachedFolderId = first
    return first
  }

  private func csrfToken() -> String {
    cookies.get("bili_jct") ?? ""
  }

  private func canWrite() -> Bool {
    cookies.hasSession() && !csrfToken().isEmpty
  }

  private func needLogin(_ message: String) -> Data {
    biibiagentData(["ok": false, "needLogin": true, "error": message])
  }

  private func apiFailure(_ code: Int, _ message: String) -> Data {
    biibiagentData([
      "ok": false,
      "code": code,
      "error": message.isEmpty ? "操作失败" : message,
      "needLogin": code == -101 || code == -400
    ])
  }

  private func writeResultObject(_ payload: [String: Any], key: String, value: Bool) -> [String: Any] {
    let code = biibiagentInt(payload["code"])
    var output: [String: Any] = [
      "ok": code == 0,
      "code": code,
      "error": code == 0 ? "" : biibiagentString(payload["message"]),
      key: value
    ]
    if code == -101 || code == -400 { output["needLogin"] = true }
    return output
  }

  private func writeResult(_ payload: [String: Any], key: String, value: Bool) -> Data {
    biibiagentData(writeResultObject(payload, key: key, value: value))
  }

  private func postForm(_ url: String, fields: [String: String]) -> [String: Any]? {
    guard let parsed = URL(string: url) else { return nil }
    var request = URLRequest(url: parsed)
    request.httpMethod = "POST"
    request.timeoutInterval = 20
    request.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent")
    request.setValue("https://www.bilibili.com/", forHTTPHeaderField: "Referer")
    request.setValue("https://www.bilibili.com/", forHTTPHeaderField: "Origin")
    request.setValue("application/x-www-form-urlencoded; charset=UTF-8", forHTTPHeaderField: "Content-Type")
    let cookie = cookies.header()
    if !cookie.isEmpty { request.setValue(cookie, forHTTPHeaderField: "Cookie") }
    request.httpBody = formEncode(fields).data(using: .utf8)
    guard let (data, response) = perform(request, session: apiSession) else { return nil }
    cookies.absorb(response)
    return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
  }

  private func formEncode(_ fields: [String: String]) -> String {
    fields.map { pair -> String in
      let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~")
      let name = pair.key.addingPercentEncoding(withAllowedCharacters: allowed) ?? pair.key
      let text = pair.value.addingPercentEncoding(withAllowedCharacters: allowed) ?? pair.value
      return "\(name)=\(text)"
    }.joined(separator: "&")
  }

  private func mediaVideo(_ media: [String: Any]) -> [String: Any] {
    let owner = media["upper"] as? [String: Any]
    let stats = media["cnt_info"] as? [String: Any]
    let name = biibiagentStripHTML(biibiagentString(owner?["name"]))
    let plays = stats == nil ? 0 : biibiagentInt64(stats?["play"])
    let durationSec = biibiagentInt(media["duration"])
    return [
      "bvid": biibiagentString(media["bvid"]),
      "aid": biibiagentInt64(media["id"]),
      "cid": biibiagentInt64(media["cid"]),
      "mid": owner == nil ? 0 : biibiagentInt64(owner?["mid"]),
      "title": biibiagentStripHTML(biibiagentString(media["title"])),
      "pic": biibiagentHTTPS(biibiagentString(media["cover"])),
      "owner": name.isEmpty ? "UP 主" : name,
      "duration": biibiagentDuration(durationSec),
      "durationSec": durationSec,
      "play": plays,
      "playText": biibiagentCount(plays),
      "desc": biibiagentStripHTML(biibiagentString(media["intro"])),
      "meta": "\(name.isEmpty ? "UP 主" : name) · \(biibiagentCount(plays)) 播放"
    ]
  }

  private func dynamicVideo(_ item: [String: Any], archive: [String: Any]) -> [String: Any] {
    let modules = item["modules"] as? [String: Any]
    let author = modules?["module_author"] as? [String: Any]
    let stats = archive["stat"] as? [String: Any]
    let name = author == nil ? "UP 主" : biibiagentStripHTML(biibiagentString(author?["name"]))
    let plays = stats == nil ? 0 : biibiagentInt64(stats?["play"])
    let durationText = biibiagentString(archive["duration_text"])
    let archiveDate = biibiagentInt64(archive["pubdate"])
    let authorDate: Int64 = author == nil ? 0 : biibiagentInt64(author?["pub_ts"])
    return [
      "bvid": biibiagentString(archive["bvid"]),
      "aid": biibiagentInt64(archive["aid"]),
      "cid": biibiagentInt64(archive["cid"]),
      "mid": author == nil ? 0 : biibiagentInt64(author?["mid"]),
      "title": biibiagentStripHTML(biibiagentString(archive["title"])),
      "pic": biibiagentHTTPS(biibiagentString(archive["cover"])),
      "owner": name.isEmpty ? "UP 主" : name,
      "duration": durationText.isEmpty ? "00:00" : durationText,
      "durationSec": biibiagentDurationSeconds(durationText),
      "play": plays,
      "playText": biibiagentCount(plays),
      "pubdate": archiveDate > 0 ? archiveDate : authorDate,
      "meta": "\(name.isEmpty ? "UP 主" : name) · \(biibiagentCount(plays)) 播放"
    ]
  }

  private func dynamicUGCVideo(_ item: [String: Any],
                               ugc: [String: Any]) -> [String: Any] {
    let modules = item["modules"] as? [String: Any]
    let author = modules?["module_author"] as? [String: Any]
    let name = author == nil ? "UP 主" : biibiagentStripHTML(biibiagentString(author?["name"]))
    let jump = biibiagentString(ugc["jump_url"])
    var bvid = ""
    if let range = jump.range(of: "BV") {
      bvid = String(jump[range.lowerBound...].prefix {
        $0.isLetter || $0.isNumber
      })
    }
    let duration = biibiagentString(ugc["duration"])
    return [
      "bvid": bvid,
      "aid": biibiagentInt64(ugc["id_str"]),
      "cid": 0,
      "mid": author == nil ? 0 : biibiagentInt64(author?["mid"]),
      "title": biibiagentStripHTML(biibiagentString(ugc["title"])),
      "pic": biibiagentHTTPS(biibiagentString(ugc["cover"])),
      "owner": name.isEmpty ? "UP 主" : name,
      "duration": duration.isEmpty ? "00:00" : duration,
      "durationSec": biibiagentDurationSeconds(duration),
      "play": 0,
      "playText": "",
      "pubdate": author == nil ? 0 : biibiagentInt64(author?["pub_ts"]),
      "meta": name
    ]
  }

  private func dynamicCommon(_ common: [String: Any]) -> [String: Any] {
    let head = biibiagentStripHTML(biibiagentString(common["head_text"]))
    let desc = biibiagentStripHTML(biibiagentString(common["desc1"]))
    let title = biibiagentStripHTML(biibiagentString(common["title"]))
    return [
      "title": title.isEmpty ? desc : title,
      "cover": biibiagentHTTPS(biibiagentString(common["cover"])),
      "label": head.isEmpty ? "相关动态" : head,
      "url": biibiagentHTTPS(biibiagentString(common["jump_url"]))
    ]
  }

  private func dynamicCommonVideo(_ item: [String: Any],
                                  common: [String: Any]) -> [String: Any]? {
    let jump = biibiagentString(common["jump_url"])
    var bvid = ""
    if let range = jump.range(of: "BV") {
      bvid = String(jump[range.lowerBound...].prefix {
        $0.isLetter || $0.isNumber
      })
    }
    var aid: Int64 = 0
    if let range = jump.range(of: "/av") {
      aid = Int64(jump[range.upperBound...].prefix { $0.isNumber }) ?? 0
    }
    if bvid.isEmpty && aid <= 0 { return nil }
    var title = biibiagentStripHTML(biibiagentString(common["title"]))
    if title.isEmpty { title = biibiagentStripHTML(biibiagentString(common["desc1"])) }
    let archive: [String: Any] = [
      "bvid": bvid,
      "aid": aid,
      "title": title.isEmpty ? "视频" : title,
      "cover": biibiagentString(common["cover"]),
      "duration_text": ""
    ]
    return dynamicVideo(item, archive: archive)
  }

  private func dynamicArticle(_ article: [String: Any]) -> [String: Any] {
    var cvid = biibiagentInt64(article["id"])
    let jump = biibiagentString(article["jump_url"])
    if cvid <= 0, let cv = jump.range(of: "cv", options: .backwards) {
      cvid = Int64(jump[cv.upperBound...].prefix(while: { $0.isNumber })) ?? 0
    }
    let covers = article["covers"] as? [String] ?? []
    let cover = covers.first ?? biibiagentString(article["cover"])
    return [
      "id": cvid,
      "title": biibiagentStripHTML(biibiagentString(article["title"])),
      "summary": biibiagentStripHTML(biibiagentString(article["desc"])),
      "cover": biibiagentHTTPS(cover),
      "jumpUrl": biibiagentHTTPS(jump)
    ]
  }

  private func dynamicRow(_ item: [String: Any], depth: Int = 0) -> [String: Any]? {
    let modules = item["modules"] as? [String: Any]
    guard let modules = modules else { return nil }
    let basic = item["basic"] as? [String: Any]
    let author = modules["module_author"] as? [String: Any]
    let dynamic = modules["module_dynamic"] as? [String: Any]
    let desc = dynamic?["desc"] as? [String: Any]
    let major = dynamic?["major"] as? [String: Any]
    let additional = dynamic?["additional"] as? [String: Any]
    var text = biibiagentStripHTML(biibiagentString(desc?["text"]))
    var images: [String] = []
    var output: [String: Any] = [
      "id": biibiagentString(item["id_str"]),
      "commentId": biibiagentString(basic?["comment_id_str"]),
      "commentType": biibiagentInt(basic?["comment_type"]),
      "type": biibiagentString(item["type"]),
      "author": author == nil ? "用户" : biibiagentStripHTML(biibiagentString(author?["name"])),
      "avatar": biibiagentHTTPS(biibiagentString(author?["face"])),
      "mid": author == nil ? 0 : biibiagentInt64(author?["mid"]),
      "time": author == nil ? 0 : biibiagentInt64(author?["pub_ts"]),
      "text": text,
      "images": images,
      "likes": 0,
      "comments": 0
    ]
    let hasMajorCard = (major?["archive"] as? [String: Any]) != nil ||
      (major?["article"] as? [String: Any]) != nil ||
      (additional?["ugc"] as? [String: Any]) != nil
    if let common = additional?["common"] as? [String: Any] {
      if !hasMajorCard, let video = dynamicCommonVideo(item, common: common) {
        output["kind"] = "video"
        output["video"] = video
      } else {
        output["link"] = dynamicCommon(common)
      }
    } else if let majorCommon = major?["common"] as? [String: Any], !hasMajorCard {
      if let video = dynamicCommonVideo(item, common: majorCommon) {
        output["kind"] = "video"
        output["video"] = video
      } else {
        output["link"] = dynamicCommon(majorCommon)
      }
    }
    if let archive = major?["archive"] as? [String: Any] {
      output["kind"] = "video"
      output["video"] = dynamicVideo(item, archive: archive)
    } else if let article = major?["article"] as? [String: Any] {
      output["kind"] = "article"
      output["article"] = dynamicArticle(article)
    } else if let ugc = additional?["ugc"] as? [String: Any] {
      output["kind"] = "video"
      output["video"] = dynamicUGCVideo(item, ugc: ugc)
    } else {
      if let draw = major?["draw"] as? [String: Any], let pictures = draw["items"] as? [[String: Any]] {
        for picture in pictures.prefix(9) { images.append(biibiagentHTTPS(biibiagentString(picture["src"]))) }
      }
      if let opus = major?["opus"] as? [String: Any] {
        if let pictures = opus["pics"] as? [[String: Any]] {
          for picture in pictures.prefix(9) { images.append(biibiagentHTTPS(biibiagentString(picture["url"]))) }
        }
        let summary = opus["summary"] as? [String: Any]
        if text.isEmpty, let summary = summary { text = biibiagentStripHTML(biibiagentString(summary["text"])) }
      }
      output["kind"] = images.isEmpty ? "text" : "image"
      output["images"] = images
      output["text"] = text
    }
    if let stats = modules["module_stat"] as? [String: Any] {
      output["likes"] = biibiagentInt((stats["like"] as? [String: Any])?["count"])
      output["comments"] = biibiagentInt((stats["comment"] as? [String: Any])?["count"])
    }
    if depth < 1, let orig = item["orig"] as? [String: Any],
       let shared = dynamicRow(orig, depth: depth + 1) {
      output["shared"] = shared
    }
    if biibiagentString(item["type"]) == "DYNAMIC_TYPE_FORWARD" {
      let kind = biibiagentString(output["kind"])
      if kind.isEmpty || kind == "text" {
        output["kind"] = "forward"
      }
    }
    return output
  }

  /* ---------- member center / AI ---------- */

  func memberCenter() -> Data {
    guard cookies.hasSession() else { return needLogin("登录后查看会员中心") }
    guard let payload = json(base: Self.apiBase, path: "/x/member/web/exp/reward"),
          biibiagentInt(payload["code"]) == 0,
          let data = payload["data"] as? [String: Any] else {
      return needLogin("登录后查看会员中心")
    }
    let coinExp = biibiagentInt(data["coins"])
    let tasks: [[String: Any]] = [
      ["key": "login", "label": "每日登录", "done": biibiagentBool(data["login"]), "reward": 5],
      ["key": "watch", "label": "每日观看", "done": biibiagentBool(data["watch"]), "reward": 5],
      ["key": "share", "label": "每日分享", "done": biibiagentBool(data["share"]), "reward": 5],
      ["key": "coins", "label": "每日投币", "done": coinExp >= 50, "reward": 50, "detail": "已获得 \(coinExp) / 50 经验"]
    ]
    var output: [String: Any] = ["ok": true, "tasks": tasks]
    if let vipPayload = json(base: Self.apiBase, path: "/x/vip/web/user/info"),
       let vip = vipPayload["data"] as? [String: Any] {
      output["vip"] = biibiagentInt(vip["vip_status"]) == 1
      output["vipType"] = biibiagentInt(vip["vip_type"])
      output["vipDue"] = biibiagentInt64(vip["vip_due_date"])
    }
    if let logPayload = json(base: Self.apiBase, path: "/x/member/web/exp/log"),
       let logData = logPayload["data"] as? [String: Any],
       let list = logData["list"] as? [[String: Any]] {
      output["log"] = list.prefix(8).map { row in
        [
          "delta": biibiagentInt(row["delta"]),
          "reason": biibiagentStripHTML(biibiagentString(row["reason"])),
          "time": biibiagentString(row["time"])
        ] as [String: Any]
      }
    }
    return biibiagentData(output)
  }

  func aiChat(endpoint: String, apiKey: String, model: String, prompt: String) -> Data {
    if apiKey.isEmpty {
      return biibiagentData(["ok": false, "needKey": true, "error": "需要先填写 API Key"])
    }
    guard let url = URL(string: endpoint), !endpoint.isEmpty else {
      return biibiagentError("API 地址为空")
    }
    let body: [String: Any] = [
      "model": model.isEmpty ? "deepseek-chat" : model,
      "stream": false,
      "messages": [["role": "user", "content": prompt]]
    ]
    guard let payload = try? JSONSerialization.data(withJSONObject: body) else {
      return biibiagentError("请求体编码失败")
    }
    var request = URLRequest(url: url)
    request.httpMethod = "POST"
    request.timeoutInterval = 70
    request.setValue("application/json; charset=UTF-8", forHTTPHeaderField: "Content-Type")
    request.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
    request.httpBody = payload
    guard let (data, response) = perform(request, session: apiSession) else {
      return biibiagentError("AI 接口无响应")
    }
    let raw = String(data: data, encoding: .utf8) ?? ""
    guard (200..<300).contains(response.statusCode) else {
      return biibiagentError("HTTP \(response.statusCode) · \(String(raw.prefix(240)))")
    }
    guard let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
      return biibiagentError("AI 返回了非 JSON 内容")
    }
    var text = ""
    if let choices = json["choices"] as? [[String: Any]], let first = choices.first {
      if let message = first["message"] as? [String: Any] { text = biibiagentString(message["content"]) }
      if text.isEmpty { text = biibiagentString(first["text"]) }
    }
    if text.isEmpty, let error = json["error"] as? [String: Any] {
      return biibiagentError(biibiagentString(error["message"]))
    }
    return biibiagentData(["ok": true, "text": text, "model": biibiagentString(json["model"])])
  }

  func dash(bvid: String, cid: Int64, qn: Int) -> Data {
    guard !bvid.isEmpty else { return biibiagentError("bvid missing") }
    ensureBuvid()
    var resolvedCid = cid
    if resolvedCid <= 0 { resolvedCid = firstCid(bvid) }
    guard resolvedCid > 0 else { return biibiagentError("cid not found") }
    var selected: [String: Any]?
    var seen = Set<Int>()
    let candidates = [qn, 80]
    for candidate in candidates {
      if candidate <= 0 || seen.contains(candidate) { continue }
      seen.insert(candidate)
      guard let payload = json(
        base: Self.apiBase,
        path: "/x/player/playurl",
        query: [
          "bvid": bvid, "cid": "\(resolvedCid)", "qn": "\(candidate)",
          "fnval": "4048", "fourk": "1"
        ]
      ) else { continue }
      let code = biibiagentInt(payload["code"])
      guard code == 0, let data = payload["data"] as? [String: Any],
            data["dash"] is [String: Any] else { continue }
      selected = data
      break
    }
    guard let data = selected,
          let dash = data["dash"] as? [String: Any] else {
      return biibiagentError("当前账号没有可用的 DASH 清晰度")
    }
    let videos = dash["video"] as? [[String: Any]] ?? []
    let audios = dash["audio"] as? [[String: Any]] ?? []
    let videoRows: [[String: Any]] = videos.compactMap { track in
      let codecid = biibiagentInt(track["codecid"])
      if codecid != 7 && codecid != 12 && codecid != 13 { return nil }
      return dashRow(track, audio: false)
    }
    var audioRows: [[String: Any]] = []
    for track in audios {
      if let row = dashRow(track, audio: true) { audioRows.append(row) }
    }
    guard !videoRows.isEmpty, !audioRows.isEmpty else {
      return biibiagentError("当前清晰度没有可播放的 DASH 轨道")
    }
    let quality = biibiagentInt(data["quality"])
    var output: [String: Any] = [
      "ok": true,
      "cid": resolvedCid,
      "quality": quality,
      "qualityLabel": biibiagentQualityLabel(quality),
      "video": videoRows,
      "audio": audioRows
    ]
    if let accept = data["accept_quality"] { output["acceptQuality"] = accept }
    if let accept = data["accept_quality"] as? [Any] {
      let codes = accept.map { biibiagentInt($0) }.filter { $0 > 0 }
      let labels = accept.map { biibiagentQualityLabel(biibiagentInt($0)) }.filter { !$0.isEmpty }
      if !labels.isEmpty { output["available"] = labels }
      if !codes.isEmpty { output["availableQn"] = codes }
    }
    if output["available"] == nil { output["available"] = [biibiagentQualityLabel(quality)] }
    if output["availableQn"] == nil { output["availableQn"] = [quality] }
    let durationMs = biibiagentInt(data["timelength"])
    if durationMs > 0 {
      output["durationMs"] = durationMs
    } else if let seconds = dash["duration"] as? NSNumber, seconds.doubleValue > 0 {
      output["durationMs"] = Int(seconds.doubleValue * 1000)
    }
    return biibiagentData(output)
  }

  private func dashRow(_ track: [String: Any], audio: Bool) -> [String: Any]? {
    let base = biibiagentString(track["baseUrl"]).isEmpty
      ? biibiagentString(track["base_url"])
      : biibiagentString(track["baseUrl"])
    guard !base.isEmpty else { return nil }
    var mediaUrls = [base]
    var backup = ""
    if let backups = track["backupUrl"] as? [String], let value = backups.first, !value.isEmpty {
      backup = value
    } else if let backups = track["backup_url"] as? [String], let value = backups.first, !value.isEmpty {
      backup = value
    }
    if !backup.isEmpty { mediaUrls.append(backup) }
    var row: [String: Any] = [
      "qn": biibiagentInt(track["id"]),
      "codecid": biibiagentInt(track["codecid"]),
      "bandwidth": biibiagentInt64(track["bandwidth"]),
      "mime": biibiagentString(track["mimeType"]).isEmpty ? (audio ? "audio/mp4" : "video/mp4") : biibiagentString(track["mimeType"]),
      "codecs": biibiagentString(track["codecs"]),
      "width": biibiagentInt(track["width"]),
      "height": biibiagentInt(track["height"]),
      "url": base,
      "remote": base
    ]
    if !backup.isEmpty {
      row["backup"] = backup
      row["backupRemote"] = backup
    }
    return row
  }

  func proxyInfo() -> Data {
    return biibiagentData(["ok": true, "port": 0, "disabled": true])
  }

  func hasSession() -> Bool {
    return cookies.hasSession()
  }

  func mediaHeaders() -> [String: String] {
    var headers: [String: String] = [
      "User-Agent": Self.mediaUserAgent,
      "Referer": "https://www.bilibili.com/",
      "Origin": "https://www.bilibili.com",
      "Accept": "*/*",
    ]
    let cookie = cookies.header()
    if !cookie.isEmpty { headers["Cookie"] = cookie }
    return headers
  }
}
