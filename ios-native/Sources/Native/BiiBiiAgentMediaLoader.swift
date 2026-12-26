import Foundation
import AVFoundation
import QuartzCore

/// Streams Bilibili DASH media through AVAssetResourceLoader so every request
/// carries the account's Referer/User-Agent/Cookie headers. AVURLAsset's
/// private header option is not applied to all DASH segment requests on newer
/// iOS builds, which makes the CDN answer 403; the resource loader path always
/// adds them. Bytes are forwarded as they arrive, not buffered in full.
final class BiiBiiAgentMediaLoader: NSObject, AVAssetResourceLoaderDelegate, URLSessionDataDelegate {

  static let shared = BiiBiiAgentMediaLoader()
  /// The player gets its own loader instance, session and serial callback
  /// queue. Sharing them with the feed previews let a storm of small preview
  /// callbacks delay the first player range by several seconds.
  static let priority = BiiBiiAgentMediaLoader()

  private final class AssetInfo {
    let url: URL
    let headers: [String: String]
    let uti: String
    var loggedStatus = false
    let lock = NSLock()
    var total: Int64 = 0
    var cacheStart: Int64 = -1
    var cache = Data()
    var bytesPerSecond: Double = 0
    var lastBytesAt: CFTimeInterval = 0
    var receivedBytes: Double = 0

    init(url: URL, headers: [String: String], contentType: String) {
      self.url = url
      self.headers = headers
      // AVAssetResourceLoadingContentInformationRequest.contentType is a UTI,
      // not a MIME type. Supplying "video/mp4" here makes AVPlayer reject the
      // whole asset on device.
      self.uti = contentType.hasPrefix("audio")
        ? "public.mpeg-4-audio" : "public.mpeg-4"
    }

    func record(bytes: Int) {
      guard bytes > 0 else { return }
      lock.lock()
      let now = CACurrentMediaTime()
      if lastBytesAt > 0 {
        let elapsed = now - lastBytesAt
        if elapsed > 0.04 {
          let instant = Double(bytes) / elapsed
          bytesPerSecond = bytesPerSecond > 0
            ? bytesPerSecond * 0.6 + instant * 0.4 : instant
        }
      }
      lastBytesAt = now
      receivedBytes += Double(bytes)
      lock.unlock()
    }
  }

  private final class RequestContext {
    let request: AVAssetResourceLoadingRequest
    let asset: AssetInfo
    var task: URLSessionDataTask?
    var range: String?
    var logged = false
    var finished = false
    var startedAt = CACurrentMediaTime()
    var firstDataLogged = false
    var windowStart: Int64 = -1
    var windowRequestedOffset: Int64 = 0
    var windowRequestedLength: Int64 = 0
    var buffer = Data()

    init(request: AVAssetResourceLoadingRequest, asset: AssetInfo) {
      self.request = request
      self.asset = asset
    }
  }

  private let callbackQueue = DispatchQueue(label: "biibiagent.media.loader")
  private let lock = NSLock()
  private var assets: [String: AssetInfo] = [:]
  private var contexts: [Int: RequestContext] = [:]

  private lazy var delegateQueue: OperationQueue = {
    let queue = OperationQueue()
    queue.name = "biibiagent.media.loader.session"
    queue.maxConcurrentOperationCount = 1
    queue.underlyingQueue = callbackQueue
    return queue
  }()

  private lazy var session: URLSession = {
    let config = URLSessionConfiguration.default
    config.timeoutIntervalForRequest = 30
    config.timeoutIntervalForResource = 3600
    config.requestCachePolicy = .reloadIgnoringLocalCacheData
    config.httpMaximumConnectionsPerHost = 6
    return URLSession(configuration: config, delegate: self, delegateQueue: delegateQueue)
  }()

  /// The player must never queue behind feed-preview and preload media
  /// requests. A separate loader instance gives the active video its own
  /// connections and callback queue.

  func asset(
    for url: URL,
    headers: [String: String],
    contentType: String,
    priority: Int = 0
  ) -> AVURLAsset {
    let token = UUID().uuidString.replacingOccurrences(of: "-", with: "")
    lock.lock()
    assets[token] = AssetInfo(url: url, headers: headers,
                              contentType: contentType)
    lock.unlock()
    var components = URLComponents()
    components.scheme = "biibiagentmedia"
    components.host = "asset"
    let ext = contentType.hasPrefix("audio") ? "m4a" : "mp4"
    components.path = "/\(token).\(ext)"
    guard let customURL = components.url else {
      return AVURLAsset(url: url)
    }
    let asset = AVURLAsset(url: customURL, options: [
      "AVURLAssetOutOfBandMIMETypeKey": contentType,
    ])
    asset.resourceLoader.setDelegate(self, queue: callbackQueue)
    return asset
  }

  private func assetInfo(for url: URL?) -> AssetInfo? {
    guard let url = url, url.scheme == "biibiagentmedia" else { return nil }
    let token = url.deletingPathExtension().lastPathComponent
    guard !token.isEmpty else { return nil }
    lock.lock()
    defer { lock.unlock() }
    return assets[token]
  }

  /// Live download rate for the original media URL, used by the loading HUD
  /// while AVPlayer has not produced an access log entry yet.
  func speed(for url: String) -> Double? {
    guard !url.isEmpty else { return nil }
    lock.lock()
    let infos = assets.values.filter { $0.url.absoluteString == url }
    lock.unlock()
    var best: Double = 0
    for info in infos {
      info.lock.lock()
      best = max(best, info.bytesPerSecond)
      info.lock.unlock()
    }
    return best > 0 ? best : nil
  }

  func bytes(for url: String) -> Double {
    guard !url.isEmpty else { return 0 }
    lock.lock()
    let infos = assets.values.filter { $0.url.absoluteString == url }
    lock.unlock()
    var total: Double = 0
    for info in infos {
      info.lock.lock()
      total += info.receivedBytes
      info.lock.unlock()
    }
    return total
  }

  func resourceLoader(
    _ resourceLoader: AVAssetResourceLoader,
    shouldWaitForLoadingOfRequestedResource loadingRequest: AVAssetResourceLoadingRequest
  ) -> Bool {
    guard let assetInfo = assetInfo(for: loadingRequest.request.url) else { return false }
    var request = URLRequest(url: assetInfo.url)
    for (key, value) in assetInfo.headers {
      request.setValue(value, forHTTPHeaderField: key)
    }
    let windowSize: Int64 = 1024 * 1024
    var range = "bytes=0-\(windowSize - 1)"
    var windowStart: Int64 = 0
    var windowRequestedOffset: Int64 = 0
    var windowRequestedLength: Int64 = 0
    if let dataRequest = loadingRequest.dataRequest {
      let offset = max(0, dataRequest.requestedOffset)
      let length = Int64(max(0, dataRequest.requestedLength))
      windowRequestedOffset = offset
      windowRequestedLength = length
      if !dataRequest.requestsAllDataToEndOfResource, length > 0 {
        if assetInfo.cacheStart >= 0, offset >= assetInfo.cacheStart,
           offset + length <= assetInfo.cacheStart + Int64(assetInfo.cache.count) {
          let start = Int(offset - assetInfo.cacheStart)
          let slice = assetInfo.cache.subdata(in: start..<start + Int(length))
          dataRequest.respond(with: slice)
          loadingRequest.finishLoading()
          BiiBiiAgentTrace.mark(
            "loader",
            "cache hit range=bytes=\(offset)-\(offset + length - 1)")
          return true
        }
        if length <= windowSize {
          windowStart = offset
          var end = offset + max(length, windowSize) - 1
          if assetInfo.total > 0 {
            end = min(end, assetInfo.total - 1)
          }
          range = "bytes=\(windowStart)-\(end)"
        } else {
          windowStart = -1
          range = "bytes=\(offset)-\(offset + length - 1)"
        }
      } else {
        windowStart = -1
        range = "bytes=\(offset)-"
      }
    } else {
      windowStart = 0
      var end = windowSize - 1
      if assetInfo.total > 0 {
        end = min(end, assetInfo.total - 1)
      }
      range = "bytes=0-\(end)"
    }
    request.setValue(range, forHTTPHeaderField: "Range")
    let task = session.dataTask(with: request)
    let context = RequestContext(request: loadingRequest, asset: assetInfo)
    context.task = task
    context.range = range
    context.windowStart = windowStart
    context.windowRequestedOffset = windowRequestedOffset
    context.windowRequestedLength = windowRequestedLength
    contexts[task.taskIdentifier] = context
    BiiBiiAgentTrace.mark(
      "loader", "req host=\(assetInfo.url.host ?? "?") range=\(range)")
    task.resume()
    return true
  }

  func resourceLoader(
    _ resourceLoader: AVAssetResourceLoader,
    didCancel loadingRequest: AVAssetResourceLoadingRequest
  ) {
    guard let entry = contexts.first(where: { $0.value.request === loadingRequest }) else { return }
    entry.value.task?.cancel()
    contexts.removeValue(forKey: entry.key)
  }

  func urlSession(
    _ session: URLSession,
    dataTask: URLSessionDataTask,
    didReceive response: URLResponse,
    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
  ) {
    guard let context = contexts[dataTask.taskIdentifier] else {
      completionHandler(.cancel)
      return
    }
    let http = response as? HTTPURLResponse
    let status = http?.statusCode ?? 0
    let elapsed = Int((CACurrentMediaTime() - context.startedAt) * 1000)
    BiiBiiAgentTrace.mark(
      "loader",
      "resp host=\(context.asset.url.host ?? "?") range=\(context.range ?? "-") " +
      "status=\(status) total=\(response.expectedContentLength) \(elapsed)ms")
    if !context.asset.loggedStatus {
      context.asset.loggedStatus = true
      NSLog("[BiiBiiAgent] media %@ status=%d range=%@ total=%lld",
            context.asset.url.host ?? "?", status, context.range ?? "-",
            response.expectedContentLength)
    }
    if status >= 400 {
      completionHandler(.cancel)
      finish(context, error: NSError(
        domain: "BiiBiiAgentMediaLoader",
        code: status,
        userInfo: [NSLocalizedDescriptionKey: "media HTTP \(status)"]
      ))
      return
    }
    if status == 200, let dataRequest = context.request.dataRequest,
       dataRequest.requestedOffset > 0, !dataRequest.requestsAllDataToEndOfResource {
      completionHandler(.cancel)
      finish(context, error: NSError(
        domain: "BiiBiiAgentMediaLoader",
        code: 200,
        userInfo: [NSLocalizedDescriptionKey: "server ignored byte range"]
      ))
      return
    }
    if let info = context.request.contentInformationRequest {
      info.contentType = context.asset.uti
      var total = response.expectedContentLength
      if let http = http,
         let value = http.value(forHTTPHeaderField: "Content-Range")?
           .split(separator: "/").last,
         let parsed = Int64(value) {
        total = parsed
      }
      if total > 0 {
        context.asset.total = total
        info.contentLength = total
      }
      let acceptsRanges = (http?.value(forHTTPHeaderField: "Accept-Ranges")?
        .lowercased().contains("bytes") ?? false) || status == 206
      info.isByteRangeAccessSupported = acceptsRanges
    }
    completionHandler(.allow)
  }

  func urlSession(
    _ session: URLSession,
    dataTask: URLSessionDataTask,
    didReceive data: Data
  ) {
    guard let context = contexts[dataTask.taskIdentifier] else { return }
    context.asset.record(bytes: data.count)
    if !context.firstDataLogged {
      context.firstDataLogged = true
      BiiBiiAgentTrace.mark(
        "loader",
        "first data range=\(context.range ?? "-") bytes=\(data.count) " +
        "\(Int((CACurrentMediaTime() - context.startedAt) * 1000))ms")
    }
    if context.windowStart >= 0 {
      context.buffer.append(data)
    } else if let dataRequest = context.request.dataRequest {
      dataRequest.respond(with: data)
    }
  }

  func urlSession(
    _ session: URLSession,
    task: URLSessionTask,
    didCompleteWithError error: Error?
  ) {
    guard let context = contexts[task.taskIdentifier] else { return }
    finish(context, error: error)
  }

  func urlSession(
    _ session: URLSession,
    task: URLSessionTask,
    willPerformHTTPRedirection response: HTTPURLResponse,
    newRequest request: URLRequest,
    completionHandler: @escaping (URLRequest?) -> Void
  ) {
    guard let context = contexts[task.taskIdentifier] else {
      completionHandler(request)
      return
    }
    var updated = request
    for (key, value) in context.asset.headers {
      updated.setValue(value, forHTTPHeaderField: key)
    }
    if let range = context.range {
      updated.setValue(range, forHTTPHeaderField: "Range")
    }
    completionHandler(updated)
  }

  private func finish(_ context: RequestContext, error: Error? = nil) {
    guard !context.finished else { return }
    context.finished = true
    if let task = context.task {
      contexts.removeValue(forKey: task.taskIdentifier)
    }
    BiiBiiAgentTrace.mark(
      "loader",
      "done range=\(context.range ?? "-") " +
      "\(Int((CACurrentMediaTime() - context.startedAt) * 1000))ms " +
      "err=\(error?.localizedDescription ?? "-")")
    if let error = error {
      NSLog("[BiiBiiAgent] media failed %@ %@", context.asset.url.host ?? "?", error.localizedDescription)
      context.request.finishLoading(with: error)
    } else {
      if context.windowStart >= 0, !context.buffer.isEmpty {
        context.asset.cacheStart = context.windowStart
        context.asset.cache = context.buffer
        if let dataRequest = context.request.dataRequest,
           context.windowRequestedLength > 0 {
          let start = Int(max(0, context.windowRequestedOffset - context.windowStart))
          let count = min(Int(context.windowRequestedLength),
                          context.buffer.count - start)
          if start >= 0, count > 0 {
            dataRequest.respond(with: context.buffer.subdata(in: start..<start + count))
          }
        }
      }
      context.request.finishLoading()
    }
  }
}
