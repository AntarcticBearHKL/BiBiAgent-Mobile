import Foundation

final class BiliAPI {
  static let shared = BiliAPI()
  static let accountChanged = Notification.Name("BiiBiiAgentAccountChanged")

  let client = BiiBiiAgentBiliClient()
  private let queue = DispatchQueue(label: "biibiagent.api", qos: .userInitiated, attributes: .concurrent)
  private let playCache = BiiBiiAgentTTLCache<String, PlaySource>(ttl: 1800, limit: 96)
  private let infoCache = BiiBiiAgentTTLCache<String, [String: Any]>(ttl: 600, limit: 64)
  private let relatedCache = BiiBiiAgentTTLCache<String, [VideoItem]>(ttl: 300, limit: 32)
  private let commentsCache = BiiBiiAgentTTLCache<String, [CommentItem]>(ttl: 120, limit: 24)
  private let feedCache = BiiBiiAgentTTLCache<String, FeedResult>(ttl: 180, limit: 16)
  private let prefetchLock = NSLock()
  private var prefetching = Set<String>()
  private var prefetchQueued = 0
  private let prefetchQueue = DispatchQueue(
    label: "biibiagent.play.prefetch", qos: .utility)
  private let flightLock = NSLock()
  private var inFlight: [String: [(Result<PlaySource, Error>) -> Void]] = [:]

  var isLoggedIn: Bool { client.hasSession() }
  var mediaHeaders: [String: String] { client.mediaHeaders() }

  func run(
    _ work: @escaping () -> Data,
    _ completion: @escaping (Result<[String: Any], Error>) -> Void
  ) {
    queue.async {
      let data = work()
      guard let json = nativeJSON(data) else {
        DispatchQueue.main.async {
        completion(.failure(NativeError.message("接口返回异常")))
        }
        return
      }
      let ok = (json["ok"] as? Bool) ?? ((json["ok"] as? NSNumber)?.boolValue ?? false)
      if !ok {
        let message = biibiagentString(json["error"])
        DispatchQueue.main.async {
          completion(.failure(NativeError.message(message.isEmpty ? "请求失败" : message)))
        }
        return
      }
      DispatchQueue.main.async { completion(.success(json)) }
    }
  }

  func recommend(page: Int, fresh: Int, fetchRow: Int = 1,
                 completion: @escaping (Result<FeedResult, Error>) -> Void) {
    let key = "recommend:\(page):\(fresh):\(fetchRow)"
    if let cached = feedCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.recommend(page: page, ps: 20, fresh: fresh,
                                fetchRow: fetchRow) }) { result in
      switch result {
      case .failure(let error):
        completion(.failure(error))
      case .success(let json):
        var feed = FeedResult()
        feed.items = nativeItems(json)
        feed.page = biibiagentInt(json["page"])
        feed.fresh = biibiagentInt(json["fresh"])
        self.feedCache.set(key, feed)
        completion(.success(feed))
      }
    }
  }

  func prefetchRecommend(page: Int, fresh: Int, fetchRow: Int = 1) {
    let key = "recommend:\(page):\(fresh):\(fetchRow)"
    if feedCache.get(key) != nil { return }
    prefetchLock.lock()
    if prefetching.contains(key) {
      prefetchLock.unlock()
      return
    }
    prefetching.insert(key)
    prefetchLock.unlock()
    recommend(page: page, fresh: fresh, fetchRow: fetchRow) { [weak self] _ in
      guard let self = self else { return }
      self.prefetchLock.lock()
      self.prefetching.remove(key)
      self.prefetchLock.unlock()
    }
  }

  func popular(page: Int, completion: @escaping (Result<FeedResult, Error>) -> Void) {
    run({ self.client.popular(page: page, ps: 20) }) { result in
      switch result {
      case .failure(let error):
        completion(.failure(error))
      case .success(let json):
        var feed = FeedResult()
        feed.items = nativeItems(json)
        feed.page = biibiagentInt(json["page"])
        completion(.success(feed))
      }
    }
  }

  func search(_ keyword: String, page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.search(keyword: keyword, page: page) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func searchEntries(_ keyword: String, page: Int, type: SearchType,
                     completion: @escaping (Result<[SearchEntry], Error>) -> Void) {
    run({ self.client.search(keyword: keyword, page: page, type: type.rawValue) }) {
      result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json):
        let rows = (json["items"] as? [[String: Any]]) ?? []
        var entries: [SearchEntry] = []
        for row in rows {
          switch biibiagentString(row["kind"]) {
          case "user":
            let mid = biibiagentInt64(row["mid"])
            guard mid > 0 else { continue }
            entries.append(.user(SearchUser(
              mid: mid,
              name: biibiagentString(row["title"]),
              face: biibiagentString(row["cover"]),
              fans: biibiagentString(row["subtitle"]))))
          case "bangumi":
            entries.append(.bangumi(SearchBangumi(
              seasonId: biibiagentInt64(row["seasonId"]),
              title: biibiagentString(row["title"]),
              cover: biibiagentString(row["cover"]),
              subtitle: biibiagentString(row["subtitle"]))))
          default:
            entries.append(.video(VideoItem(json: row)))
          }
        }
        completion(.success(entries))
      }
    }
  }

  func suggest(_ term: String, completion: @escaping ([String]) -> Void) {
    queue.async {
      let data = self.client.suggest(term: term)
      let json = nativeJSON(data) ?? [:]
      let rows = (json["items"] as? [[String: Any]]) ?? []
      let values = rows.compactMap { biibiagentString($0["value"]) }.filter { !$0.isEmpty }
      DispatchQueue.main.async { completion(values) }
    }
  }

  private func playKey(_ item: VideoItem, qn: Int) -> String {
    return "\(item.bvid):\(item.cid):\(qn)"
  }

  func playLow(_ item: VideoItem, completion: @escaping (Result<PlaySource, Error>) -> Void) {
    guard isLoggedIn else {
      DispatchQueue.main.async { completion(.failure(NativeError.message("请先登录"))) }
      return
    }
    let key = playKey(item, qn: 16)
    if let cached = playCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.playLow(bvid: item.bvid, cid: item.cid) }) { result in
      self.finishPlay(
        result, cacheKey: key, fallbackCid: item.cid, completion)
    }
  }

  func playQuality(_ item: VideoItem, qn: Int, completion: @escaping (Result<PlaySource, Error>) -> Void) {
    guard isLoggedIn else {
      DispatchQueue.main.async { completion(.failure(NativeError.message("请先登录"))) }
      return
    }
    let key = playKey(item, qn: qn)
    if let cached = playCache.get(key) {
      BiiBiiAgentTrace.mark("api", "playQuality HIT \(key) quality=\(cached.qualityLabel)")
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    // Coalesce identical resolutions. A tap while the feed is prefetching the
    // same card used to fire two playurl requests, doubling the chance of a
    // risk-control rejection. Now every caller waits on one request.
    flightLock.lock()
    if inFlight[key] != nil {
      inFlight[key]?.append(completion)
      flightLock.unlock()
      return
    }
    inFlight[key] = [completion]
    flightLock.unlock()
    let started = BiiBiiAgentTrace.now
    BiiBiiAgentTrace.mark("api", "playQuality START \(key)")
    run({ self.client.playQuality(bvid: item.bvid, cid: item.cid, qn: qn) }) { result in
      switch result {
      case .failure(let error):
        BiiBiiAgentTrace.mark("api", "playQuality FAIL \(key) \(BiiBiiAgentTrace.since(started)) \(error.localizedDescription)")
      case .success(let json):
        BiiBiiAgentTrace.mark("api", "playQuality OK \(key) \(BiiBiiAgentTrace.since(started)) quality=\(biibiagentString(json["qualityLabel"]))")
      }
      self.finishPlay(
        result, cacheKey: key, fallbackCid: item.cid
      ) { [weak self] finalResult in
        guard let self = self else {
          completion(finalResult)
          return
        }
        self.flightLock.lock()
        let waiters = self.inFlight.removeValue(forKey: key) ?? []
        self.flightLock.unlock()
        for waiter in waiters {
          waiter(finalResult)
        }
      }
    }
  }

  /// Warm a signed play URL in the background. The feed calls this for the
  /// rows just below the viewport, so both the next preview and the player's
  /// full-quality request can skip the playurl round-trip.
  ///
  /// Requests are queued on a serial lane and spaced out: a grid viewport used
  /// to fire a dozen playurl calls at once, which tripped Bilibili's rate
  /// limiting and made a later tap fail with "cannot get playback URL".
  func prefetchPlayQuality(_ item: VideoItem, qn: Int) {
    guard isLoggedIn, !item.bvid.isEmpty, item.roomId == 0 else { return }
    let key = playKey(item, qn: qn)
    if playCache.get(key) != nil { return }
    prefetchLock.lock()
    if prefetching.contains(key) || prefetchQueued >= 6 {
      prefetchLock.unlock()
      return
    }
    prefetching.insert(key)
    prefetchQueued += 1
    prefetchLock.unlock()
    prefetchQueue.asyncAfter(deadline: .now() + 0.06) { [weak self] in
      guard let self = self else { return }
      // Pace the lane so scrolling does not look like an API flood.
      Thread.sleep(forTimeInterval: 0.5)
      self.playQuality(item, qn: qn) { [weak self] _ in
        guard let self = self else { return }
        self.prefetchLock.lock()
        self.prefetching.remove(key)
        self.prefetchQueued = max(0, self.prefetchQueued - 1)
        self.prefetchLock.unlock()
      }
    }
  }

  func finishPlay(
    _ result: Result<[String: Any], Error>,
    cacheKey: String? = nil,
    fallbackCid: Int64 = 0,
    _ completion: @escaping (Result<PlaySource, Error>) -> Void
  ) {
    switch result {
    case .failure(let error):
      completion(.failure(error))
    case .success(let json):
      var source = PlaySource()
      source.url = biibiagentString(json["url"]).isEmpty ? biibiagentString(json["remote"]) : biibiagentString(json["url"])
      source.backup = biibiagentString(json["backup"]).isEmpty ? biibiagentString(json["backupRemote"]) : biibiagentString(json["backup"])
      source.backups = (json["backups"] as? [String]) ?? []
      source.audio = biibiagentString(json["audio"])
      source.audioBackup = biibiagentString(json["audioBackup"])
      source.audioBackups = (json["audioBackups"] as? [String]) ?? []
      source.quality = biibiagentInt(json["quality"])
      source.qualityLabel = biibiagentString(json["qualityLabel"])
      source.bitrate = Double(biibiagentInt(json["bitrate"]))
      let resolvedCid = biibiagentInt64(json["cid"])
      source.cid = resolvedCid > 0 ? resolvedCid : fallbackCid
      source.availableQn = (json["availableQn"] as? [Any])?
        .map { biibiagentInt($0) }
        .filter { $0 > 0 } ?? []
      if source.url.isEmpty {
        completion(.failure(NativeError.message("没有可播放地址")))
      } else {
        preferFastMirror(&source)
        let audioRanked = rankMirrors([source.audio, source.audioBackup] + source.audioBackups)
        source.audio = audioRanked.first ?? ""
        source.audioBackups = Array(audioRanked.dropFirst())
        source.audioBackup = source.audioBackups.first ?? ""
        if let cacheKey = cacheKey {
          playCache.set(cacheKey, source)
        }
        completion(.success(source))
      }
    }
  }

  /// Bilibili returns several CDN mirrors for the same media. The first one
  /// is not always reachable or fast, so rank every candidate and keep the
  /// rest as a retry chain. Akamai/mcdn edges are de-ranked for mainland
  /// networks; a dead primary URL then no longer fails the whole playback.
  private func preferFastMirror(_ source: inout PlaySource) {
    var candidates: [String] = []
    func add(_ raw: String) {
      let value = biibiagentHTTPS(raw.trimmingCharacters(in: .whitespacesAndNewlines))
      guard !value.isEmpty, !candidates.contains(value) else { return }
      candidates.append(value)
    }
    add(source.url)
    add(source.backup)
    source.backups.forEach(add)
    guard let first = candidates.first else { return }
    if candidates.count == 1 {
      source.url = first
      return
    }
    let ranked = candidates.enumerated().sorted { lhs, rhs in
      let left = mirrorScore(lhs.element)
      let right = mirrorScore(rhs.element)
      if left != right { return left > right }
      return lhs.offset < rhs.offset
    }.map { $0.element }
    let previousHost = URL(string: source.url)?.host?.lowercased() ?? ""
    source.url = ranked[0]
    source.backups = Array(ranked.dropFirst())
    source.backup = source.backups.first ?? ""
    let host = URL(string: ranked[0])?.host?.lowercased() ?? ""
    if previousHost != host || source.backups.count > 1 {
      BiiBiiAgentTrace.mark(
        "mirror",
        "primary=\(host) fallbacks=\(source.backups.count) from=\(previousHost)")
    }
  }

  private func mirrorScore(_ raw: String) -> Int {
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

  private func rankMirrors(_ raw: [String]) -> [String] {
    var candidates: [String] = []
    for value in raw {
      let url = biibiagentHTTPS(value.trimmingCharacters(in: .whitespacesAndNewlines))
      guard !url.isEmpty, !candidates.contains(url) else { continue }
      candidates.append(url)
    }
    return candidates.enumerated().sorted { lhs, rhs in
      let left = mirrorScore(lhs.element)
      let right = mirrorScore(rhs.element)
      if left != right { return left > right }
      return lhs.offset < rhs.offset
    }.map { $0.element }
  }

  /// Drop a possibly expired/blocked URL and resolve a fresh one. Used when
  /// AVPlayer fails on every mirror, so a cached 403 URL cannot wedge the
  /// player into a permanent "cannot play" state.
  func refreshPlay(
    _ item: VideoItem,
    qn: Int,
    completion: @escaping (Result<PlaySource, Error>) -> Void
  ) {
    playCache.remove(playKey(item, qn: qn))
    for quality in PlaybackSettings.qualityLadder {
      playCache.remove(playKey(item, qn: quality))
    }
    playQuality(item, qn: qn, completion: completion)
  }

  /// DASH tracks are separate fragmented MP4s. If AVPlayer rejects them,
  /// retry the same item through the legacy single-file stream instead of
  /// leaving the player on an error screen.
  func playProgressiveQuality(
    _ item: VideoItem,
    qn: Int,
    completion: @escaping (Result<PlaySource, Error>) -> Void
  ) {
    guard isLoggedIn else {
      DispatchQueue.main.async { completion(.failure(NativeError.message("请先登录"))) }
      return
    }
    BiiBiiAgentTrace.mark("api", "progressive fallback bvid=\(item.bvid) qn=\(qn)")
    run({
      self.client.playProgressiveQuality(
        bvid: item.bvid, cid: item.cid, qn: qn)
    }) { result in
      self.finishPlay(result, fallbackCid: item.cid, completion)
    }
  }

  func playPgcProgressive(
    epId: Int64,
    bvid: String,
    cid: Int64,
    qn: Int,
    completion: @escaping (Result<PlaySource, Error>) -> Void
  ) {
    guard isLoggedIn else {
      DispatchQueue.main.async { completion(.failure(NativeError.message("请先登录"))) }
      return
    }
    BiiBiiAgentTrace.mark("api", "pgc progressive fallback ep=\(epId) qn=\(qn)")
    run({
      self.client.playPgcProgressive(
        epId: epId, bvid: bvid, cid: cid, qn: qn)
    }) { result in
      self.finishPlay(result, fallbackCid: cid, completion)
    }
  }

  func qrGenerate(completion: @escaping (Result<(String, String), Error>) -> Void) {
    run({ self.client.qrGenerate() }) { result in
      switch result {
      case .failure(let error):
        completion(.failure(error))
      case .success(let json):
        let url = biibiagentString(json["url"])
        let key = biibiagentString(json["key"])
        if url.isEmpty || key.isEmpty {
          completion(.failure(NativeError.message("二维码生成失败")))
        } else {
          completion(.success((url, key)))
        }
      }
    }
  }

  func qrPoll(key: String, completion: @escaping (Result<[String: Any], Error>) -> Void) {
    run({ self.client.qrPoll(key: key) }, completion)
  }

  func importCookieHeader(_ header: String) {
    client.importCookieHeader(header)
  }

  func videoInfo(_ bvid: String, completion: @escaping (Result<[String: Any], Error>) -> Void) {
    let key = "bvid:\(bvid)"
    if let cached = infoCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.videoInfo(bvid: bvid) }) { result in
      if case .success(let json) = result {
        self.infoCache.set(key, json)
      }
      completion(result)
    }
  }

  func videoInfo(aid: Int64, completion: @escaping (Result<[String: Any], Error>) -> Void) {
    let key = "aid:\(aid)"
    if let cached = infoCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.videoInfo(aid: aid) }) { result in
      if case .success(let json) = result {
        self.infoCache.set(key, json)
      }
      completion(result)
    }
  }

  func invalidateVideoInfo(aid: Int64, bvid: String) {
    if aid > 0 { infoCache.remove("aid:\(aid)") }
    if !bvid.isEmpty { infoCache.remove("bvid:\(bvid)") }
  }

  func shareText(aid: Int64, bvid: String, title: String,
                 completion: @escaping (String) -> Void) {
    let link: String
    if !bvid.isEmpty {
      link = "https://www.bilibili.com/video/\(bvid)"
    } else if aid > 0 {
      link = "https://www.bilibili.com/video/av\(aid)"
    } else {
      link = ""
    }
    let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
    let fallback: String
    if cleanTitle.isEmpty {
      fallback = link
    } else if link.isEmpty {
      fallback = "【\(cleanTitle)】"
    } else {
      fallback = "【\(cleanTitle)】 \(link)"
    }
    guard aid > 0, !link.isEmpty else {
      completion(fallback)
      return
    }
    run({ self.client.shareContent(aid: aid, title: cleanTitle) }) { result in
      guard case .success(let json) = result else {
        completion(fallback)
        return
      }
      let content = biibiagentString(json["content"])
        .trimmingCharacters(in: .whitespacesAndNewlines)
      completion(content.isEmpty ? fallback : content)
    }
  }

  func prefetchVideoInfo(bvid: String) {
    guard !bvid.isEmpty else { return }
    let key = "bvid:\(bvid)"
    if infoCache.get(key) != nil { return }
    prefetchLock.lock()
    if prefetching.contains(key) {
      prefetchLock.unlock()
      return
    }
    prefetching.insert(key)
    prefetchLock.unlock()
    videoInfo(bvid) { [weak self] _ in
      guard let self = self else { return }
      self.prefetchLock.lock()
      self.prefetching.remove(key)
      self.prefetchLock.unlock()
    }
  }

  func related(_ bvid: String, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    let key = "related:\(bvid)"
    if let cached = relatedCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.related(bvid: bvid) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json):
        let items = nativeItems(json)
        self.relatedCache.set(key, items)
        completion(.success(items))
      }
    }
  }

  func prefetchRelated(_ bvid: String) {
    guard !bvid.isEmpty else { return }
    let key = "related:\(bvid)"
    if relatedCache.get(key) != nil { return }
    prefetchLock.lock()
    if prefetching.contains(key) {
      prefetchLock.unlock()
      return
    }
    prefetching.insert(key)
    prefetchLock.unlock()
    related(bvid) { [weak self] _ in
      guard let self = self else { return }
      self.prefetchLock.lock()
      self.prefetching.remove(key)
      self.prefetchLock.unlock()
    }
  }

  func account(completion: @escaping (AccountInfo) -> Void) {
    run({ self.client.account() }) { result in
      var info = AccountInfo()
      if case .success(let json) = result {
        info.loggedIn = (json["loggedIn"] as? Bool) ?? false
        info.name = biibiagentString(json["name"])
        info.face = biibiagentHTTPS(biibiagentString(json["face"]))
        info.mid = biibiagentInt64(json["mid"])
        info.level = biibiagentInt(json["level"])
        info.vip = (json["vip"] as? Bool) ?? false
        info.sign = biibiagentString(json["sign"])
        info.follower = biibiagentInt64(json["follower"])
      }
      completion(info)
    }
  }

  func following(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.following(page: page) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func dynamicFeed(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.dynamicFeed(page: page, filter: "all") }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func dynamicTimeline(
    offset: String,
    filter: String,
    completion: @escaping (Result<([DynamicItem], Bool, String), Error>) -> Void
  ) {
    run({ self.client.dynamicFeed(offset: offset, filter: filter) }) { result in
      switch result {
      case .failure(let error):
        completion(.failure(error))
      case .success(let json):
        let rows = (json["items"] as? [[String: Any]]) ?? []
        let nextOffset = biibiagentString(json["offset"])
        let hasMore = (json["hasMore"] as? Bool) ?? !nextOffset.isEmpty
        completion(.success((
          rows.map { DynamicItem(json: $0) }, hasMore, nextOffset)))
      }
    }
  }

  func favorites(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.favorites(page: page) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func watchLater(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.watchLater(page: page) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func history(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.history(page: page, cursor: "") }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func reportHistory(aid: Int64, cid: Int64, progress: Int) {
    guard aid > 0, cid > 0, isLoggedIn else { return }
    run({ self.client.reportHistory(aid: aid, cid: cid, progress: progress) }) { _ in }
  }

  func ranking(page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.ranking(page: page) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func space(mid: Int64, page: Int, completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.space(mid: mid, page: page, order: "pubdate") }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  struct UpProfilePage {
    var items: [VideoItem] = []
    var name = ""
    var face = ""
    var sign = ""
    var follower: Int64 = 0
    var followed = false
    var hasMore = false
    var page = 1
  }

  func upPage(mid: Int64, page: Int, order: String,
              completion: @escaping (Result<UpProfilePage, Error>) -> Void) {
    run({ self.client.space(mid: mid, page: page, order: order) }) { result in
      switch result {
      case .failure(let error):
        completion(.failure(error))
      case .success(let json):
        var up = UpProfilePage()
        up.items = nativeItems(json)
        up.name = biibiagentString(json["name"])
        up.face = biibiagentHTTPS(biibiagentString(json["face"]))
        up.sign = biibiagentString(json["sign"])
        up.follower = biibiagentInt64(json["follower"])
        up.followed = (json["followed"] as? Bool)
          ?? ((json["followed"] as? NSNumber)?.boolValue ?? false)
        up.hasMore = (json["hasMore"] as? Bool)
          ?? ((json["hasMore"] as? NSNumber)?.boolValue ?? false)
        up.page = biibiagentInt(json["page"])
        completion(.success(up))
      }
    }
  }

  /// Video list only; skips the profile/card requests used by the UP page.
  func spaceVideos(mid: Int64, page: Int, order: String,
                   completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    run({ self.client.space(mid: mid, page: page, order: order, withProfile: false) }) {
      result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(nativeItems(json)))
      }
    }
  }

  func comments(aid: Int64, page: Int, sort: Int = 1, commentType: Int = 1,
                completion: @escaping (Result<[CommentItem], Error>) -> Void) {
    let key = "comments:\(commentType):\(aid):\(page):\(sort)"
    if let cached = commentsCache.get(key) {
      DispatchQueue.main.async { completion(.success(cached)) }
      return
    }
    run({ self.client.comments(aid: aid, page: page, sort: sort,
                               commentType: commentType) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json):
        var items = self.commentItems(json)
        if sort != 0 {
          items.sort { $0.likes > $1.likes }
        }
        self.commentsCache.set(key, items)
        completion(.success(items))
      }
    }
  }

  func commentReplies(aid: Int64, root: Int64, page: Int, commentType: Int = 1,
                      completion: @escaping (Result<[CommentItem], Error>) -> Void) {
    run({ self.client.commentsReplies(aid: aid, root: root, page: page,
                                      commentType: commentType) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json): completion(.success(self.commentItems(json)))
      }
    }
  }

  private func commentItems(_ json: [String: Any]) -> [CommentItem] {
    let rows = (json["items"] as? [[String: Any]]) ?? []
    return rows.map { row -> CommentItem in
      var item = CommentItem()
      item.rpid = biibiagentInt64(row["rpid"])
      item.name = biibiagentString(row["user"])
      item.face = biibiagentHTTPS(biibiagentString(row["avatar"]))
      item.message = biibiagentString(row["message"])
      item.location = biibiagentString(row["location"])
      if let map = row["emotes"] as? [String: Any] {
        for (key, value) in map {
          if let url = value as? String, !url.isEmpty {
            item.emotes[key] = url
          }
        }
      }
      item.likes = biibiagentInt(row["like"])
      item.time = biibiagentInt(row["time"])
      item.replies = biibiagentInt(row["rcount"])
      if let images = row["images"] as? [String] {
        let ratios = row["imageRatios"] as? [Any] ?? []
        var validImages: [String] = []
        var validRatios: [Double] = []
        for (index, url) in images.enumerated() where !url.isEmpty {
          validImages.append(url)
          var value = 0.0
          if index < ratios.count {
            value = (ratios[index] as? NSNumber)?.doubleValue
              ?? Double(biibiagentString(ratios[index])) ?? 0
          }
          validRatios.append(value.isFinite && value > 0.05
            ? max(0.2, min(5.0, value)) : 4.0 / 3.0)
        }
        item.images = validImages
        item.imageRatios = validRatios
      }
      if item.name.isEmpty { item.name = "用户" }
      return item
    }
  }

  func like(aid: Int64, on: Bool, completion: ((Bool) -> Void)? = nil) {
    run({ self.client.like(aid: aid, on: on) }) { result in
      if case .failure = result { completion?(false) } else { completion?(true) }
    }
  }

  func coin(aid: Int64, count: Int = 1, likeAlso: Bool = true,
            completion: ((Bool) -> Void)? = nil) {
    run({ self.client.coin(aid: aid, count: count, likeAlso: likeAlso) }) { result in
      if case .failure = result { completion?(false) } else { completion?(true) }
    }
  }

  func favorite(aid: Int64, on: Bool, completion: ((Bool) -> Void)? = nil) {
    run({ self.client.favorite(aid: aid, on: on) }) { result in
      if case .failure = result { completion?(false) } else { completion?(true) }
    }
  }

  func favorite(aid: Int64, folderId: Int64, on: Bool,
                completion: ((Bool) -> Void)? = nil) {
    run({ self.client.favorite(aid: aid, folderId: folderId, on: on) }) { result in
      if case .failure = result { completion?(false) } else { completion?(true) }
    }
  }

  func favoriteFolders(aid: Int64 = 0,
                       completion: @escaping (Result<[FavoriteFolder], Error>) -> Void) {
    run({ self.client.favoriteFolders(aid: aid) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json):
        let rows = (json["folders"] as? [[String: Any]]) ?? []
        let folders = rows.map { row -> FavoriteFolder in
          FavoriteFolder(id: biibiagentInt64(row["id"]),
                         title: biibiagentString(row["title"]),
                         count: biibiagentInt(row["count"]),
                         faved: biibiagentBool(row["faved"]))
        }
        completion(.success(folders))
      }
    }
  }

  func createFavoriteFolder(title: String,
                            completion: @escaping (Result<FavoriteFolder, Error>) -> Void) {
    run({ self.client.createFavoriteFolder(title: title) }) { result in
      switch result {
      case .failure(let error): completion(.failure(error))
      case .success(let json):
        completion(.success(FavoriteFolder(
          id: biibiagentInt64(json["id"]),
          title: biibiagentString(json["title"]),
          count: biibiagentInt(json["count"]))))
      }
    }
  }

  func follow(mid: Int64, on: Bool, completion: ((Bool) -> Void)? = nil) {
    run({ self.client.follow(mid: mid, on: on) }) { result in
      if case .failure = result { completion?(false) } else { completion?(true) }
    }
  }

  /// Current relation to a UP. `nil` means the state could not be fetched
  /// (offline, logged out, risk control), so callers keep their cached value.
  func followState(mid: Int64, completion: @escaping (Bool?) -> Void) {
    guard mid > 0 else {
      DispatchQueue.main.async { completion(nil) }
      return
    }
    run({ self.client.relationState(mid: mid) }) { result in
      switch result {
      case .failure:
        completion(nil)
      case .success(let json):
        completion(biibiagentBool(json["followed"]))
      }
    }
  }

  func sendComment(aid: Int64, message: String, completion: ((Bool) -> Void)? = nil) {
    run({ self.client.sendComment(aid: aid, message: message) }) { result in
      if case .failure = result {
        completion?(false)
      } else {
        self.commentsCache.removeAll()
        completion?(true)
      }
    }
  }

  func logout() {
    FollowStateStore.clear()
    LoginWebData.clear()
    _ = client.logout()
    playCache.removeAll()
    infoCache.removeAll()
    relatedCache.removeAll()
    commentsCache.removeAll()
    feedCache.removeAll()
  }
}
