import Foundation
import Network
import QuartzCore

/// Local HTTP media proxy with a small range cache and parallel read-ahead.
///
/// AVPlayer cannot be told to download one track over several connections.
/// This proxy gives AVPlayer a normal `http://127.0.0.1` URL, fetches the
/// bytes it asks for, and prefetches the next window with two range requests.
/// The fastest CDN is chosen once per asset; a stalled CDN is dropped quickly.
final class BiiBiiAgentMediaProxy {

  enum Phase {
    case probing
    case downloading
    case idle
  }

  struct Metrics {
    let phase: Phase
    let bytesPerSecond: Double
    let host: String?
  }

  static let shared = BiiBiiAgentMediaProxy()

  private final class Asset {
    let token: String
    let urls: [String]
    let headers: [String: String]
    let contentType: String
    let hls: Bool
    var preload: Bool
    let isAudio: Bool
    let lock = NSLock()
    let probeGroup = DispatchGroup()

    var total: Int64 = 0
    var best: String
    var bad = Set<String>()
    var chunks: [Int64: Data] = [:]
    var lastRequestedChunk: Int64 = 0
    var prefetchCursor: Int64 = 0
    var lastPrefetchAt: CFTimeInterval = 0
    var lastAccess = Date()
    var cancelled = false
    var didWarm = false
    var prefetchAllStarted = false
    var hlsManifest: String?
    var initLength: Int64 = 0
    var preloadLimit: Int64?
    var phase: Phase
    var measuredSpeed: Double = 0
    var lastBytesAt: CFTimeInterval = 0

    init(token: String, urls: [String], headers: [String: String],
         contentType: String, preload: Bool, hls: Bool) {
      self.token = token
      self.urls = urls
      self.headers = headers
      self.contentType = contentType
      self.preload = preload
      self.hls = hls
      self.isAudio = contentType.hasPrefix("audio")
      self.phase = contentType.hasPrefix("audio") ? .downloading : .probing
      self.best = urls.first ?? ""
      // Audio should never fail a preload just because it is longer than a
      // few minutes. Video stays bounded so a speculative stream cannot pull
      // an entire huge file.
      self.preloadLimit = preload
        ? (contentType.hasPrefix("audio") ? nil : 48 * 1024 * 1024)
        : nil
      self.probeGroup.enter()
    }

    func record(bytes: Int) {
      guard bytes > 0 else { return }
      lock.lock()
      let now = CACurrentMediaTime()
      if lastBytesAt > 0 {
        let elapsed = now - lastBytesAt
        if elapsed > 0.03 {
          let instant = Double(bytes) / elapsed
          measuredSpeed = measuredSpeed > 0
            ? measuredSpeed * 0.55 + instant * 0.45 : instant
        }
      }
      lastBytesAt = now
      phase = .downloading
      lock.unlock()
    }
  }

  private let stateQueue = DispatchQueue(label: "biibiagent.media.proxy.state")
  private let workQueue = DispatchQueue(
    label: "biibiagent.media.proxy.work", qos: .userInitiated, attributes: .concurrent)
  // Smaller windows start faster: the first chunk is on screen sooner and a
  // slow mirror can be dropped after 4s instead of stalling the whole 1MB.
  private let chunkSize: Int64 = 256 * 1024
  private let maxResponseSize: Int64 = Int64.max
  // A full-range 206 with Content-Length makes AVPlayer wait for the whole
  // body before it reports ready. Chunked transfer keeps the range honest
  // while letting AVFoundation parse the moov/sidx as the bytes arrive.
  private let chunkedThreshold: Int64 = 2 * 1024 * 1024
  private let maxChunks = 512
  private let startSemaphore = DispatchSemaphore(value: 0)

  private var listener: NWListener?
  private var port: UInt16 = 0
  private var didStart = false
  private var assets: [String: Asset] = [:]
  private var cleanupTimer: DispatchSourceTimer?
  private let bufferingLock = NSLock()
  private var currentBuffering = false
  private var bestHosts: [String: (host: String, at: Date)] = [:]
  private let hostCacheTTL: TimeInterval = 300

  private let sessions: [URLSession]

  private init() {
    // One shared pool keeps DNS answers, TCP connections and TLS sessions
    // alive across every chunk, lane and video. Six independent sessions used
    // to re-handshake the same CDN host for each stream.
    let config = URLSessionConfiguration.ephemeral
    config.timeoutIntervalForRequest = 8
    config.timeoutIntervalForResource = 60
    config.requestCachePolicy = .reloadIgnoringLocalCacheData
    config.httpShouldSetCookies = false
    config.httpCookieStorage = nil
    config.httpMaximumConnectionsPerHost = 10
    let shared = URLSession(configuration: config)
    sessions = Array(repeating: shared, count: 6)
  }

  // MARK: - Public

  func start() {
    var shouldStart = false
    stateQueue.sync {
      if !didStart {
        didStart = true
        shouldStart = true
      }
    }
    guard shouldStart else { return }
    do {
      let parameters = NWParameters.tcp
      // Bind to loopback only: no local-network permission prompt and the
      // proxy is not reachable from the LAN.
      parameters.requiredLocalEndpoint = .hostPort(
        host: NWEndpoint.Host("127.0.0.1"),
        port: .any)
      let listener = try NWListener(using: parameters)
      listener.stateUpdateHandler = { [weak self] state in
        guard let self = self else { return }
        switch state {
        case .ready:
          let value = listener.port?.rawValue ?? 0
          self.stateQueue.sync { self.port = value }
          self.startSemaphore.signal()
        case .failed, .cancelled:
          self.startSemaphore.signal()
        default:
          break
        }
      }
      listener.newConnectionHandler = { [weak self] connection in
        self?.handle(connection)
      }
      listener.start(queue: workQueue)
      self.listener = listener
    } catch {
      startSemaphore.signal()
      return
    }
    let timer = DispatchSource.makeTimerSource(queue: stateQueue)
    timer.schedule(deadline: .now() + 60, repeating: 60)
    timer.setEventHandler { [weak self] in self?.cleanup() }
    timer.resume()
    cleanupTimer = timer
  }

  private func hostFamily(_ host: String?) -> String {
    guard let host = host?.lowercased(), !host.isEmpty else { return "" }
    let parts = host.split(separator: ".")
    return parts.suffix(2).joined(separator: ".")
  }

  private func preferredURL(for asset: Asset) -> String? {
    guard let first = asset.urls.first, let host = URL(string: first)?.host else {
      return nil
    }
    let family = hostFamily(host)
    let cached: String? = stateQueue.sync {
      guard let entry = bestHosts[family],
            Date().timeIntervalSince(entry.at) < hostCacheTTL else { return nil }
      return entry.host
    }
    guard let cachedHost = cached else { return nil }
    return asset.urls.first { URL(string: $0)?.host == cachedHost }
  }

  private func rememberHost(_ urlString: String) {
    guard let host = URL(string: urlString)?.host else { return }
    let family = hostFamily(host)
    stateQueue.sync { bestHosts[family] = (host, Date()) }
  }

  /// Returns a localhost URL for AVPlayer. Nil means "use the CDN directly".
  func localURL(
    for urls: [String],
    headers: [String: String],
    contentType: String,
    preload: Bool,
    hls: Bool = false
  ) -> URL? {
    let clean = unique(urls.filter { $0.hasPrefix("http://") || $0.hasPrefix("https://") })
    guard !clean.isEmpty else { return nil }
    start()
    var bound = stateQueue.sync { port }
    if bound == 0 {
      _ = startSemaphore.wait(timeout: .now() + 1.0)
      bound = stateQueue.sync { port }
    }
    guard bound != 0 else { return nil }
    let token = UUID().uuidString.replacingOccurrences(of: "-", with: "")
    let asset = Asset(
      token: token, urls: clean, headers: headers,
      contentType: contentType, preload: preload, hls: hls)
    if let preferred = preferredURL(for: asset) {
      asset.best = preferred
      BiiBiiAgentTrace.mark(
        "net", "host cache \(URL(string: preferred)?.host ?? "?")")
    }
    stateQueue.sync { assets[token] = asset }
    probe(asset)
    if !preload {
      prefetchAll(asset)
    }
    var components = URLComponents()
    components.scheme = "http"
    components.host = "127.0.0.1"
    components.port = Int(bound)
    let ext = hls ? "m3u8" : (contentType.hasPrefix("audio") ? "m4a" : "mp4")
    components.path = "/media/\(token).\(ext)"
    return components.url
  }

  func promote(token: String?) {
    guard let token = token else { return }
    stateQueue.sync {
      guard let asset = assets[token] else { return }
      asset.lock.lock()
      asset.preload = false
      asset.preloadLimit = nil
      asset.prefetchCursor = 0
      asset.lock.unlock()
    }
  }

  func release(token: String?) {
    guard let token = token else { return }
    stateQueue.sync {
      guard let asset = assets.removeValue(forKey: token) else { return }
      asset.lock.lock()
      asset.cancelled = true
      asset.chunks.removeAll()
      asset.lock.unlock()
    }
  }

  func setCurrentBuffering(_ value: Bool) {
    bufferingLock.lock()
    currentBuffering = value
    bufferingLock.unlock()
  }

  func metrics(token: String?) -> Metrics? {
    guard let token = token else { return nil }
    return stateQueue.sync {
      guard let asset = assets[token] else { return nil }
      asset.lock.lock()
      let phase = asset.phase
      let speed = asset.measuredSpeed
      let host = URL(string: asset.best)?.host
      asset.lock.unlock()
      return Metrics(phase: phase, bytesPerSecond: speed, host: host)
    }
  }

  // MARK: - HTTP

  private func handle(_ connection: NWConnection) {
    connection.start(queue: workQueue)
    receive(connection, buffer: Data())
  }

  private func receive(_ connection: NWConnection, buffer: Data) {
    connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) {
      [weak self] data, _, isComplete, _ in
      guard let self = self else { connection.cancel(); return }
      var merged = buffer
      if let data = data { merged.append(data) }
      let end = Data("\r\n\r\n".utf8)
      if let range = merged.range(of: end) {
        let headerData = merged.subdata(in: 0..<range.lowerBound)
        let header = String(decoding: headerData, as: UTF8.self)
        self.respond(connection, header: header)
      } else if isComplete || merged.count > 64 * 1024 {
        connection.cancel()
      } else {
        self.receive(connection, buffer: merged)
      }
    }
  }

  private func respond(_ connection: NWConnection, header: String) {
    let lines = header.components(separatedBy: "\r\n")
    guard let request = lines.first else {
      send(connection, status: 400, body: Data()); return
    }
    let parts = request.split(separator: " ", maxSplits: 2).map(String.init)
    guard parts.count >= 2 else {
      send(connection, status: 400, body: Data()); return
    }
    let method = parts[0].uppercased()
    let path = parts[1]
    guard method == "GET" || method == "HEAD" else {
      send(connection, status: 405, body: Data()); return
    }
    var headers: [String: String] = [:]
    for line in lines.dropFirst() {
      guard let colon = line.firstIndex(of: ":") else { continue }
      let key = String(line[..<colon])
        .trimmingCharacters(in: .whitespaces).lowercased()
      let value = String(line[line.index(after: colon)...])
        .trimmingCharacters(in: .whitespaces)
      if !key.isEmpty { headers[key] = value }
    }
    let name = path.split(separator: "/").last.map(String.init) ?? ""
    let isManifest = name.hasSuffix(".m3u8")
    let isInit = name.hasSuffix("-init.mp4")
    var token = (name as NSString).deletingPathExtension
    if token.hasSuffix("-init") {
      token = String(token.dropLast(5))
    }
    let asset: Asset? = stateQueue.sync { assets[token] }
    guard let asset = asset else {
      send(connection, status: 404, body: Data()); return
    }
    asset.lock.lock()
    asset.lastAccess = Date()
    asset.lock.unlock()
    if isManifest {
      serveManifest(connection, asset: asset)
      return
    }
    if isInit {
      serveInit(connection, asset: asset)
      return
    }
    serve(connection, asset: asset, method: method,
          range: headers["range"], isHead: method == "HEAD")
  }

  private func serveManifest(_ connection: NWConnection, asset: Asset) {
    guard let text = buildHLSManifest(asset) else {
      send(connection, status: 502, body: Data()); return
    }
    sendBody(connection, data: Data(text.utf8),
             contentType: "application/vnd.apple.mpegurl")
  }

  private func serveInit(_ connection: NWConnection, asset: Asset) {
    guard buildHLSManifest(asset) != nil else {
      send(connection, status: 502, body: Data()); return
    }
    asset.lock.lock()
    let length = asset.initLength
    asset.lock.unlock()
    guard length > 0 else {
      send(connection, status: 502, body: Data()); return
    }
    asset.lock.lock()
    let cached = asset.chunks[0]
    let best = asset.best
    let urls = asset.urls
    let bad = asset.bad
    asset.lock.unlock()
    if let cached = cached, cached.count >= Int(length) {
      sendBody(
        connection, data: cached.subdata(in: 0..<Int(length)),
        contentType: "video/mp4")
      return
    }
    var candidates = [best]
    for url in urls where url != best && !bad.contains(url) {
      candidates.append(url)
    }
    for url in candidates {
      let (status, data, _) = fetchRawSync(
        url: url, headers: asset.headers, start: 0, end: length - 1,
        timeout: 6, lane: 0)
      if status == 206 || status == 200, let data = data, !data.isEmpty {
        sendBody(connection, data: data, contentType: "video/mp4")
        return
      }
    }
    send(connection, status: 502, body: Data())
  }

  private func sendBody(
    _ connection: NWConnection, data: Data, contentType: String
  ) {
    let header = "HTTP/1.1 200 OK\r\nContent-Type: \(contentType)\r\n" +
      "Content-Length: \(data.count)\r\nConnection: close\r\n\r\n"
    var payload = Data(header.utf8)
    payload.append(data)
    connection.send(content: payload, completion: .contentProcessed { _ in
      connection.cancel()
    })
  }

  /// Turn the DASH fMP4's `sidx` into a VOD HLS playlist. The init segment is
  /// served separately; each media segment is one `moof`+`mdat` byte range.
  private func buildHLSManifest(_ asset: Asset) -> String? {
    asset.lock.lock()
    if let cached = asset.hlsManifest {
      asset.lock.unlock()
      return cached
    }
    asset.lock.unlock()

    let total = ensureTotal(asset)
    guard total > 0 else { return nil }
    asset.lock.lock()
    let best = asset.best
    let urls = asset.urls
    let bad = asset.bad
    asset.lock.unlock()
    var candidates = [best]
    for url in urls where url != best && !bad.contains(url) {
      candidates.append(url)
    }
    asset.lock.lock()
    var head = asset.chunks[0]
    asset.lock.unlock()
    if head == nil {
      for url in candidates {
        let (status, data, _) = fetchRawSync(
          url: url, headers: asset.headers, start: 0,
          end: min(total - 1, 8 * 1024 - 1), timeout: 5, lane: 0)
        if status == 206 || status == 200, let data = data, !data.isEmpty {
          head = data
          break
        }
      }
    }
    guard let data = head,
          let parsed = parseSIDX(data, total: total) else { return nil }
    let port = stateQueue.sync { self.port }
    guard port != 0 else { return nil }
    var text = "#EXTM3U\n"
    text += "#EXT-X-VERSION:7\n"
    let maxDuration = parsed.segments.map { $0.duration }.max() ?? 1
    text += "#EXT-X-TARGETDURATION:\(max(1, Int(ceil(maxDuration))))\n"
    text += "#EXT-X-MEDIA-SEQUENCE:0\n"
    text += "#EXT-X-PLAYLIST-TYPE:VOD\n"
    text += "#EXT-X-MAP:URI=\"http://127.0.0.1:\(port)/media/" +
      "\(asset.token)-init.mp4\"\n"
    for segment in parsed.segments {
      text += "#EXTINF:\(String(format: "%.3f", segment.duration)),\n"
      text += "#EXT-X-BYTERANGE:\(segment.size)@\(segment.offset)\n"
      text += "http://127.0.0.1:\(port)/media/\(asset.token).mp4\n"
    }
    text += "#EXT-X-ENDLIST\n"

    asset.lock.lock()
    asset.hlsManifest = text
    asset.initLength = parsed.initLength
    asset.lock.unlock()
    BiiBiiAgentTrace.mark(
      "media", "hls manifest segments=\(parsed.segments.count) " +
      "init=\(parsed.initLength)")
    return text
  }

  private func parseSIDX(
    _ data: Data, total: Int64
  ) -> (initLength: Int64, segments: [(offset: Int64, size: Int64, duration: Double)])? {
    var position = 0
    var sidxStart: Int64 = -1
    var sidxSize = 0
    while position + 8 <= data.count {
      let size = Int(data.be32(position))
      let type = String(data: data[(position + 4)..<(position + 8)],
                        encoding: .ascii) ?? ""
      if type == "sidx" {
        sidxStart = Int64(position)
        sidxSize = size
        break
      }
      guard size >= 8 else { break }
      position += size
    }
    guard sidxStart >= 0, sidxSize >= 12,
          sidxStart + Int64(sidxSize) <= Int64(data.count) else { return nil }
    let box = data.subdata(in: Int(sidxStart)..<(Int(sidxStart) + sidxSize))
    guard box.count >= 32 else { return nil }
    let version = box[8]
    let timescale = box.be32(16)
    guard timescale > 0 else { return nil }
    var cursor: Int
    var firstOffset: Int64
    if version == 0 {
      firstOffset = Int64(box.be32(24))
      cursor = 28
    } else {
      firstOffset = Int64(box.be64(28))
      cursor = 36
    }
    guard cursor + 4 <= box.count else { return nil }
    let count = Int(box.be16(cursor + 2))
    cursor += 4
    guard count > 0 else { return nil }
    var offset = sidxStart + Int64(sidxSize) + firstOffset
    var segments: [(Int64, Int64, Double)] = []
    for _ in 0..<count {
      guard cursor + 12 <= box.count else { return nil }
      let reference = box.be32(cursor)
      let size = Int64(reference & 0x7FFF_FFFF)
      let duration = box.be32(cursor + 4)
      cursor += 12
      guard size > 0 else { continue }
      let seconds = Double(duration) / Double(timescale)
      segments.append((offset, size, seconds))
      offset += size
    }
    guard !segments.isEmpty else { return nil }
    BiiBiiAgentTrace.mark(
      "media", "sidx parsed init=\(sidxStart) segments=\(segments.count)")
    return (sidxStart, segments)
  }

  private func serve(
    _ connection: NWConnection,
    asset: Asset,
    method: String,
    range: String?,
    isHead: Bool
  ) {
    // Never hold AVPlayer's first request behind the three-CDN probe. Use
    // whatever mirror is currently best and answer immediately.
    let total = ensureTotal(asset)
    guard total > 0 else {
      send(connection, status: 502, body: Data()); return
    }
    let parsed = parseRange(range, total: total)
    let start = parsed?.0 ?? 0
    let end = parsed?.1 ?? (total - 1)
    guard start >= 0, start < total, end >= start else {
      send(connection, status: 416, body: Data()); return
    }
    var clampedEnd = min(end, total - 1)
    asset.lock.lock()
    let preload = asset.preload
    let preloadLimit = asset.preloadLimit
    asset.lock.unlock()
    if preload, let limit = preloadLimit {
      if start >= limit {
        send(connection, status: 416, body: Data()); return
      }
      clampedEnd = min(clampedEnd, limit - 1)
    }
    // Keep the response bounded even when AVPlayer asks for the whole file.
    // The init/index is in the first few KB; the rest is requested on demand.
    if clampedEnd - start + 1 > maxResponseSize {
      clampedEnd = start + maxResponseSize - 1
    }
    let ranged = parsed != nil || clampedEnd < end
    let chunked = !isHead && clampedEnd - start + 1 > chunkedThreshold
    if isHead {
      sendHeaders(connection, asset: asset, start: start, end: clampedEnd,
                  total: total, ranged: ranged,
                  bodyLength: Int(clampedEnd - start + 1),
                  headOnly: true, chunked: false)
      return
    }
    BiiBiiAgentTrace.mark(
      "media", "proxy GET range=\(range ?? "none") total=\(total) " +
      "start=\(start) end=\(clampedEnd) preload=\(preload)")

    // AVPlayer's content-information probe asks for bytes=0-1. Fetching a
    // whole 1MB chunk for those two bytes used to add ~1.7s before the real
    // GET. Answer small ranges directly instead.
    if clampedEnd - start <= 64 * 1024 {
      asset.lock.lock()
      let best = asset.best
      let urls = asset.urls
      let bad = asset.bad
      asset.lock.unlock()
      var candidates = [best]
      for url in urls where url != best && !bad.contains(url) {
        candidates.append(url)
      }
      for url in candidates {
        let (status, data, _) = fetchRawSync(
          url: url, headers: asset.headers, start: start, end: clampedEnd,
          timeout: 4, lane: 0)
        if (status == 206 || (status == 200 && start == 0)),
           let data = data, !data.isEmpty {
          sendHeaders(connection, asset: asset, start: start, end: clampedEnd,
                      total: total, ranged: ranged,
                      bodyLength: data.count, headOnly: false, chunked: false)
          connection.send(content: data, completion: .contentProcessed { _ in
            connection.cancel()
          })
          BiiBiiAgentTrace.mark(
            "media", "proxy small range=\(start)-\(clampedEnd) \(data.count)B")
          return
        }
      }
    }
    // AVPlayer needs the init segment while the rest of the request is still
    // in flight. Buffering the whole range first meant a healthy 12 Mbps
    // download delivered zero bytes to the player until the range finished,
    // which tripped the 10s load watchdog. Send the headers, then stream each
    // chunk as it arrives.
    sendHeaders(connection, asset: asset, start: start, end: clampedEnd,
                total: total, ranged: ranged,
                bodyLength: Int(clampedEnd - start + 1),
                headOnly: false, chunked: chunked)
    let began = CACurrentMediaTime()
    let ok = streamData(
      connection, asset: asset, start: start, end: clampedEnd, chunked: chunked)
    if chunked, ok {
      _ = sendAndWait(connection, Data("0\r\n\r\n".utf8))
    }
    let ms = Int((CACurrentMediaTime() - began) * 1000)
    if ok {
      BiiBiiAgentTrace.mark(
        "media", "proxy stream done range=\(start)-\(clampedEnd) \(ms)ms")
      if !preload || preloadLimit == nil || clampedEnd + 1 < (preloadLimit ?? 0) {
        schedulePrefetch(asset, from: clampedEnd + 1)
      }
    } else {
      BiiBiiAgentTrace.mark(
        "media", "proxy stream stopped range=\(start)-\(clampedEnd) \(ms)ms")
    }
    connection.cancel()
  }

  private func sendHeaders(
    _ connection: NWConnection,
    asset: Asset,
    start: Int64,
    end: Int64,
    total: Int64,
    ranged: Bool,
    bodyLength: Int,
    headOnly: Bool,
    chunked: Bool
  ) {
    var head = ranged
      ? "HTTP/1.1 206 Partial Content\r\n"
      : "HTTP/1.1 200 OK\r\n"
    head += "Content-Type: \(asset.contentType)\r\n"
    if chunked {
      head += "Transfer-Encoding: chunked\r\n"
    } else {
      head += "Content-Length: \(bodyLength)\r\n"
    }
    if ranged {
      head += "Content-Range: bytes \(start)-\(end)/\(total)\r\n"
    }
    head += "Accept-Ranges: bytes\r\nConnection: close\r\n\r\n"
    connection.send(content: Data(head.utf8), completion: .contentProcessed { _ in
      if headOnly || (!chunked && bodyLength == 0) { connection.cancel() }
    })
  }

  private func send(_ connection: NWConnection, status: Int, body: Data) {
    let reason = status == 404 ? "Not Found"
      : status == 416 ? "Range Not Satisfiable"
      : status == 405 ? "Method Not Allowed" : "Bad Gateway"
    let head = "HTTP/1.1 \(status) \(reason)\r\nContent-Length: \(body.count)\r\nConnection: close\r\n\r\n"
    var data = Data(head.utf8)
    data.append(body)
    connection.send(content: data, completion: .contentProcessed { _ in
      connection.cancel()
    })
  }

  private func parseRange(_ value: String?, total: Int64) -> (Int64, Int64)? {
    guard let value = value, value.hasPrefix("bytes=") else { return nil }
    let spec = value.dropFirst(6).split(separator: ",").first.map(String.init) ?? ""
    let parts = spec.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
    guard parts.count == 2 else { return nil }
    if parts[0].isEmpty {
      guard let suffix = Int64(parts[1]), suffix > 0 else { return nil }
      return (max(0, total - suffix), total - 1)
    }
    guard let start = Int64(parts[0]), start >= 0 else { return nil }
    if parts[1].isEmpty { return (start, total - 1) }
    guard let end = Int64(parts[1]) else { return nil }
    return (start, min(end, total - 1))
  }

  // MARK: - Data / cache

  /// Feed the requested range to the player byte range by byte range instead
  /// of collecting it first. The first chunk is on the wire immediately, and
  /// the rest follows at the speed the client is willing to read.
  private func streamData(
    _ connection: NWConnection, asset: Asset, start: Int64, end: Int64,
    chunked: Bool
  ) -> Bool {
    var position = start
    asset.lock.lock()
    asset.lastRequestedChunk = start / chunkSize
    asset.lock.unlock()
    while position <= end {
      if assetIsCancelled(asset) { return false }
      let index = position / chunkSize
      asset.lock.lock()
      let cached = asset.chunks[index]
      asset.lock.unlock()
      let data: Data
      if let cached = cached {
        data = cached
      } else if let fetched = fetchChunk(asset, index: index) {
        data = fetched
      } else {
        return false
      }
      let chunkStart = index * chunkSize
      let from = Int(position - chunkStart)
      guard from >= 0, from < data.count else { return false }
      let availableEnd = chunkStart + Int64(data.count) - 1
      let toByte = min(end, availableEnd)
      let to = Int(toByte - chunkStart) + 1
      guard to > from, to <= data.count else { return false }
      asset.lock.lock()
      asset.lastRequestedChunk = index
      asset.lock.unlock()
      let slice = data.subdata(in: from..<to)
      let payload: Data
      if chunked {
        var framed = Data("\(String(slice.count, radix: 16))\r\n".utf8)
        framed.append(slice)
        framed.append(Data("\r\n".utf8))
        payload = framed
      } else {
        payload = slice
      }
      guard sendAndWait(connection, payload) else { return false }
      position = chunkStart + Int64(to)
      // Once the first chunk is on the wire, spend a spare connection on the
      // tail/index. DASH tracks keep their moov box there; warming it after
      // the first frame is requested avoids competing with the 0-1 probe.
      if index == 0, start == 0, !asset.isAudio {
        warm(asset)
      }
      if data.count < Int(chunkSize) && toByte < end { return true }
    }
    return true
  }

  /// Wait for the local socket to accept the bytes. This gives the player
  /// backpressure, so the proxy never races far ahead of what it is reading.
  private func sendAndWait(_ connection: NWConnection, _ data: Data) -> Bool {
    let semaphore = DispatchSemaphore(value: 0)
    var failed = false
    connection.send(content: data, completion: .contentProcessed { error in
      failed = error != nil
      semaphore.signal()
    })
    guard semaphore.wait(timeout: .now() + 20) == .success else {
      return false
    }
    return !failed
  }

  private func fetchChunk(_ asset: Asset, index: Int64, lane: Int = 0) -> Data? {
    let chunkStart = index * chunkSize
    asset.lock.lock()
    if let cached = asset.chunks[index] {
      asset.lock.unlock()
      return cached
    }
    let total = asset.total
    let best = asset.best
    let bad = asset.bad
    let urls = asset.urls
    asset.lock.unlock()
    if total > 0 && chunkStart >= total { return nil }
    let end = total > 0
      ? min(total - 1, chunkStart + chunkSize - 1)
      : chunkStart + chunkSize - 1
    var candidates = [best]
    for url in urls where url != best && !bad.contains(url) { candidates.append(url) }

    // The first chunk decides when the first frame appears. Fetch the same
    // small window from several mirrors at once and keep the fastest answer,
    // instead of waiting for a slow mirror to time out first.
    if index == 0, candidates.count > 1 {
      if let (winner, status, data, totalFrom) = fetchFirstChunkRace(
        asset, urls: candidates, end: end) {
        asset.lock.lock()
        if totalFrom > 0, asset.total == 0 { asset.total = totalFrom }
        if !winner.isEmpty { asset.best = winner }
        asset.chunks[index] = data
        asset.lastAccess = Date()
        evictLocked(asset)
        asset.lock.unlock()
        asset.record(bytes: data.count)
        BiiBiiAgentTrace.mark(
          "media", "proxy first chunk race host=\(URL(string: winner)?.host ?? "?") " +
          "status=\(status) \(data.count)B")
        return data
      }
    }

    for url in candidates {
      if assetIsCancelled(asset) { return nil }
      let (status, data, totalFrom) = fetchRawSync(
        url: url, headers: asset.headers, start: chunkStart, end: end,
        timeout: 4, lane: lane)
      if totalFrom > 0 {
        asset.lock.lock()
        if asset.total == 0 { asset.total = totalFrom }
        asset.lock.unlock()
      }
      if (status == 206 || (status == 200 && chunkStart == 0)),
         let data = data, !data.isEmpty {
        asset.lock.lock()
        asset.chunks[index] = data
        asset.lastAccess = Date()
        evictLocked(asset)
        asset.lock.unlock()
        asset.record(bytes: data.count)
        return data
      }
      asset.lock.lock()
      asset.bad.insert(url)
      asset.lock.unlock()
      BiiBiiAgentTrace.mark("media", "proxy chunk failed host=\(URL(string: url)?.host ?? "?") status=\(status)")
    }
    return nil
  }

  /// Pull the active asset through every available connection instead of
  /// waiting for AVPlayer's single sequential range request. The chunks land
  /// in the shared cache, so the player's range read is memory-speed once the
  /// parallel fetch is ahead of it.
  private func prefetchAll(_ asset: Asset) {
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      guard let self = self else { return }
      asset.lock.lock()
      if asset.prefetchAllStarted {
        asset.lock.unlock()
        return
      }
      asset.prefetchAllStarted = true
      asset.lock.unlock()
      let total = self.ensureTotal(asset)
      guard total > 0 else { return }
      // Never pull a whole progressive file at startup. A 504MB fallback
      // used to keep eight workers busy for minutes and starve the separate
      // audio track of the next videos. Warm only the first window here;
      // schedulePrefetch keeps the real playback window ahead afterwards.
      let warmCap: Int64 = asset.isAudio
        ? 4 * 1024 * 1024 : 32 * 1024 * 1024
      let count = (min(total, warmCap) + self.chunkSize - 1) / self.chunkSize
      // Audio needs only the first fragments to start; eight workers per
      // preloaded video were saturating the proxy and starving the feed.
      let workers = asset.isAudio ? 2 : 8
      for lane in 0..<workers {
        DispatchQueue.global(qos: .userInitiated).async {
          var index = Int64(lane)
          while index < count {
            if self.assetIsCancelled(asset) { break }
            _ = self.fetchChunk(asset, index: index, lane: lane)
            index += Int64(workers)
          }
        }
      }
    }
  }

  private func ensureTotal(_ asset: Asset) -> Int64 {
    asset.lock.lock()
    let known = asset.total
    let best = asset.best
    let urls = asset.urls
    let bad = asset.bad
    asset.lock.unlock()
    if known > 0 { return known }
    if asset.isAudio {
      // Do not wait for every mirror in the probe group: the first successful
      // response already set `total` and a usable `best` host above.
      let deadline = Date().addingTimeInterval(0.8)
      while Date() < deadline {
        asset.lock.lock()
        let raced = asset.total
        asset.lock.unlock()
        if raced > 0 { return raced }
        Thread.sleep(forTimeInterval: 0.02)
      }
    }
    var candidates = [best]
    for url in urls where url != best && !bad.contains(url) { candidates.append(url) }
    for url in candidates {
      let (status, _, total) = fetchRawSync(
        url: url, headers: asset.headers, start: 0, end: 0, timeout: 4)
      if total > 0, status == 206 || status == 200 {
        asset.lock.lock()
        asset.total = total
        asset.lock.unlock()
        return total
      }
      asset.lock.lock()
      asset.bad.insert(url)
      asset.lock.unlock()
    }
    return 0
  }

  private func evictLocked(_ asset: Asset) {
    guard asset.chunks.count > maxChunks else { return }
    let keepFrom = max(0, asset.lastRequestedChunk - 6)
    let behind = asset.chunks.keys.filter { $0 < keepFrom }.sorted()
    for key in behind {
      asset.chunks.removeValue(forKey: key)
      if asset.chunks.count <= maxChunks { break }
    }
    while asset.chunks.count > maxChunks {
      guard let oldest = asset.chunks.keys.min() else { break }
      asset.chunks.removeValue(forKey: oldest)
    }
  }

  private func assetIsCancelled(_ asset: Asset) -> Bool {
    asset.lock.lock()
    let value = asset.cancelled
    asset.lock.unlock()
    return value
  }

  // MARK: - CDN probe / prefetch

  private func probe(_ asset: Asset) {
    // Audio used to skip the mirror race entirely. Its first request then had
    // to wait on whichever CDN host happened to be listed first, which is why
    // the separate sound track lagged behind an already-playing picture.
    // Put the last winning CDN host first. Its TCP/TLS connection is already
    // alive in the shared session, so the probe usually wins immediately and
    // the other mirrors are only a fallback.
    var ordered = asset.urls
    if let preferred = preferredURL(for: asset),
       let index = ordered.firstIndex(of: preferred), index != 0 {
      ordered.remove(at: index)
      ordered.insert(preferred, at: 0)
    }
    let urls = Array(ordered.prefix(3))
    guard !urls.isEmpty else {
      asset.probeGroup.leave()
      return
    }
    BiiBiiAgentTrace.mark(
      "media", "proxy probe start hosts=\(urls.count) cached=\(asset.best != asset.urls.first)")
    let group = DispatchGroup()
    let lock = NSLock()
    var results: [(String, Double, Data?, Int64)] = []
    // Audio only needs one byte to learn the total and the fastest host. A
    // 256KB probe on a slow mirror was taking over a second before the audio
    // player could even learn how large its track was.
    let probeEnd: Int64 = asset.isAudio ? 0 : 256 * 1024 - 1
    let probeTimeout: TimeInterval = asset.isAudio ? 1.0 : 2
    for (index, url) in urls.enumerated() {
      group.enter()
      let started = CACurrentMediaTime()
      fetchRaw(url: url, headers: asset.headers, start: 0,
               end: probeEnd, timeout: probeTimeout, lane: index) { status, data, total in
        if status == 206 || status == 200 {
          lock.lock()
          results.append((url, CACurrentMediaTime() - started, data, total))
          lock.unlock()
          // Audio must not wait for all three mirrors before it can start
          // reading its first bytes. The first successful response provides
          // the total length and a working host immediately.
          if asset.isAudio {
            asset.lock.lock()
            if asset.total == 0, total > 0 { asset.total = total }
            if asset.best == asset.urls.first, url != asset.best {
              asset.best = url
            }
            let buildManifest = asset.hls && asset.hlsManifest == nil
            let hasTotal = asset.total > 0
            asset.lock.unlock()
            // Build the audio playlist as soon as the first mirror answers,
            // instead of making AVPlayer's m3u8 request wait for all three.
            if buildManifest, hasTotal {
              DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                _ = self?.buildHLSManifest(asset)
              }
            }
          }
        }
        group.leave()
      }
    }
    group.notify(queue: .global(qos: .utility)) {
      lock.lock()
      let winner = results.min(by: { $0.1 < $1.1 })
      lock.unlock()
      if let winner = winner {
        asset.lock.lock()
        asset.best = winner.0
        if asset.total == 0, winner.3 > 0 { asset.total = winner.3 }
        if !asset.isAudio,
           let data = winner.2, !data.isEmpty, asset.chunks[0] == nil {
          asset.chunks[0] = data
        }
        asset.phase = .downloading
        asset.lock.unlock()
        self.rememberHost(winner.0)
        BiiBiiAgentTrace.mark(
          "media", "proxy probe best host=\(URL(string: winner.0)?.host ?? "?") \(Int(winner.1 * 1000))ms")
        // Build the HLS playlist from the already-downloaded probe bytes
        // before AVPlayer asks for it. Otherwise the playlist request pays
        // another CDN round trip before the first segment can start.
        if asset.hls {
          _ = self.buildHLSManifest(asset)
        }
      }
      asset.probeGroup.leave()
    }
  }

  /// Fetch the two things AVPlayer needs first: the tail that carries the
  /// MP4 index and the first chunk that carries the track header. The spare
  /// bandwidth is spent here, before the player asks, instead of reading the
  /// file from byte zero.
  private func warm(_ asset: Asset) {
    asset.lock.lock()
    let already = asset.didWarm
    let total = asset.total
    let cancelled = asset.cancelled
    let preload = asset.preload
    if total > 0, !already, !cancelled, !preload { asset.didWarm = true }
    asset.lock.unlock()
    guard total > 0, !already, !cancelled, !preload else { return }
    let last = (total - 1) / chunkSize
    let lastEnd = min(total - 1, (last + 1) * chunkSize - 1)
    BiiBiiAgentTrace.mark(
      "media",
      "proxy warm total=\(total) tail=\(last * chunkSize)-\(lastEnd)")
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      _ = self?.fetchChunk(asset, index: last, lane: 0)
    }
  }

  private func schedulePrefetch(_ asset: Asset, from: Int64) {
    asset.lock.lock()
    if asset.cancelled {
      asset.lock.unlock()
      return
    }
    let now = CACurrentMediaTime()
    let preload = asset.preload
    let limit = asset.preloadLimit
    let total = asset.total
    if now - asset.lastPrefetchAt < 0.35 {
      asset.lock.unlock()
      return
    }
    if preload, let limit = limit, from >= limit {
      asset.lock.unlock()
      return
    }
    if from < asset.prefetchCursor - 16 * 1024 * 1024 {
      asset.prefetchCursor = from
    }
    var start = max(from, asset.prefetchCursor)
    if let limit = limit, preload { start = min(start, limit) }
    if total > 0, start >= total {
      asset.lock.unlock()
      return
    }
    asset.lastPrefetchAt = now
    asset.prefetchCursor = start + (asset.isAudio ? 2 * 1024 * 1024 : 8 * 1024 * 1024)
    asset.lock.unlock()
    let workers = asset.isAudio ? 1 : (preload ? 1 : 2)
    let span: Int64 = asset.isAudio ? 2 * 1024 * 1024 : 4 * 1024 * 1024
    for index in 0..<workers {
      let rangeStart = start + Int64(index) * span
      if let limit = limit, preload, rangeStart >= limit { break }
      if total > 0, rangeStart >= total { break }
      let rangeEnd = min(
        min(rangeStart + span - 1,
            total > 0 ? total - 1 : rangeStart + span - 1),
        limit ?? Int64.max)
      guard rangeEnd >= rangeStart else { continue }
      DispatchQueue.global(qos: .utility).async { [weak self] in
        self?.prefetchRange(asset, start: rangeStart, end: rangeEnd, lane: index + 1)
      }
    }
  }

  private func prefetchRange(_ asset: Asset, start: Int64, end: Int64, lane: Int) {
    if assetIsCancelled(asset) { return }
    asset.lock.lock()
    let preload = asset.preload
    asset.lock.unlock()
    if preload {
      for _ in 0..<40 {
        if !isCurrentBuffering() { break }
        Thread.sleep(forTimeInterval: 0.2)
      }
      if isCurrentBuffering() { return }
    }
    var position = start
    while position <= end {
      if assetIsCancelled(asset) { return }
      let index = position / chunkSize
      asset.lock.lock()
      let cached = asset.chunks[index] != nil
      asset.lock.unlock()
      if !cached {
        _ = fetchChunk(asset, index: index, lane: lane)
      }
      position = (index + 1) * chunkSize
    }
  }

  private func isCurrentBuffering() -> Bool {
    bufferingLock.lock()
    let value = currentBuffering
    bufferingLock.unlock()
    return value
  }

  private func cleanup() {
    let cutoff = Date().addingTimeInterval(-600)
    let stale = assets.filter { $0.value.lastAccess < cutoff }.map { $0.key }
    for key in stale {
      if let asset = assets.removeValue(forKey: key) {
        asset.lock.lock()
        asset.cancelled = true
        asset.chunks.removeAll()
        asset.lock.unlock()
      }
    }
  }

  // MARK: - Upstream

  private func fetchFirstChunkRace(
    _ asset: Asset, urls: [String], end: Int64
  ) -> (String, Int, Data, Int64)? {
    let lock = NSLock()
    var winner: (String, Int, Data, Int64)?
    var completed = 0
    let launched = min(3, urls.count)
    guard launched > 0 else { return nil }
    let semaphore = DispatchSemaphore(value: 0)
    for (offset, url) in urls.prefix(launched).enumerated() {
      fetchRaw(
        url: url, headers: asset.headers, start: 0, end: end,
        timeout: 3.5, lane: offset + 1
      ) { status, data, total in
        lock.lock()
        if winner == nil, status == 206 || status == 200,
           let data = data, !data.isEmpty {
          winner = (url, status, data, total)
        }
        completed += 1
        lock.unlock()
        semaphore.signal()
      }
    }
    let deadline = Date().addingTimeInterval(4.0)
    while Date() < deadline {
      lock.lock()
      let result = winner
      let done = completed >= launched
      lock.unlock()
      if let result { return result }
      if done { return nil }
      _ = semaphore.wait(timeout: .now() + 0.05)
    }
    lock.lock()
    let result = winner
    lock.unlock()
    return result
  }

  private func fetchRawSync(
    url: String, headers: [String: String], start: Int64, end: Int64,
    timeout: TimeInterval, lane: Int = 0
  ) -> (Int, Data?, Int64) {
    let semaphore = DispatchSemaphore(value: 0)
    var status = 0
    var body: Data?
    var total: Int64 = 0
    fetchRaw(url: url, headers: headers, start: start, end: end,
             timeout: timeout, lane: lane) {
      s, data, t in
      status = s
      body = data
      total = t
      semaphore.signal()
    }
    _ = semaphore.wait(timeout: .now() + timeout + 1.5)
    return (status, body, total)
  }

  private func fetchRaw(
    url: String, headers: [String: String], start: Int64, end: Int64,
    timeout: TimeInterval, lane: Int = 0,
    completion: @escaping (Int, Data?, Int64) -> Void
  ) {
    guard let parsed = URL(string: url) else {
      completion(0, nil, 0)
      return
    }
    var request = URLRequest(url: parsed)
    request.timeoutInterval = timeout
    for (key, value) in headers {
      request.setValue(value, forHTTPHeaderField: key)
    }
    request.setValue("bytes=\(start)-\(end)", forHTTPHeaderField: "Range")
    let session = sessions[min(max(0, lane), sessions.count - 1)]
    let task = session.dataTask(with: request) { data, response, error in
      let http = response as? HTTPURLResponse
      let status = http?.statusCode ?? 0
      var total: Int64 = 0
      if let value = http?.value(forHTTPHeaderField: "Content-Range"),
         let last = value.split(separator: "/").last,
         let parsed = Int64(last) {
        total = parsed
      }
      if error != nil || status >= 400 {
        completion(status, nil, total)
      } else {
        completion(status, data, total)
      }
    }
    task.resume()
  }

  private func unique(_ values: [String]) -> [String] {
    var seen = Set<String>()
    var output: [String] = []
    for value in values where !value.isEmpty {
      if seen.insert(value).inserted { output.append(value) }
    }
    return output
  }
}

private extension Data {
  func be16(_ offset: Int) -> UInt16 {
    guard offset >= 0, offset + 2 <= count else { return 0 }
    return UInt16(self[offset]) << 8 | UInt16(self[offset + 1])
  }

  func be32(_ offset: Int) -> UInt32 {
    guard offset >= 0, offset + 4 <= count else { return 0 }
    return UInt32(self[offset]) << 24 |
      UInt32(self[offset + 1]) << 16 |
      UInt32(self[offset + 2]) << 8 |
      UInt32(self[offset + 3])
  }

  func be64(_ offset: Int) -> UInt64 {
    UInt64(be32(offset)) << 32 | UInt64(be32(offset + 4))
  }
}
