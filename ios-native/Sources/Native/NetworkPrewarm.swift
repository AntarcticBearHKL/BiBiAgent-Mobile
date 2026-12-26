import Foundation
import QuartzCore

/// Warm DNS + TLS for the hosts every session uses, before the first tap.
/// Media hosts are still discovered per video; this only removes the cold
/// handshake from the API, danmaku and the common CDN families.
enum NetworkPrewarm {
  private static var started = false

  static func start() {
    guard !started else { return }
    started = true
    let urls = [
      "https://api.bilibili.com/",
      "https://comment.bilibili.com/",
      "https://upos-sz-mirrorcosov.bilivideo.com/",
      "https://upos-hz-mirrorakam.akamaized.net/",
      "https://upos-sz-mirrorali.bilivideo.com/",
    ]
    DispatchQueue.global(qos: .utility).async {
      for raw in urls {
        guard let url = URL(string: raw) else { continue }
        var request = URLRequest(url: url)
        request.httpMethod = "HEAD"
        request.timeoutInterval = 5
        request.cachePolicy = .reloadIgnoringLocalCacheData
        let started = CACurrentMediaTime()
        URLSession.shared.dataTask(with: request) { _, response, error in
          let ms = Int((CACurrentMediaTime() - started) * 1000)
          let status = (response as? HTTPURLResponse)?.statusCode ?? 0
          BiiBiiAgentTrace.mark(
            "net",
            "prewarm \(url.host ?? "?") \(ms)ms status=\(status) err=\(error == nil ? "-" : "y")")
        }.resume()
      }
    }
  }
}
