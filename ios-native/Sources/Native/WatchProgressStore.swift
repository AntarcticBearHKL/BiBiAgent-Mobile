import Foundation

/// Small local watch-position ledger. Bilibili history only lists the last
/// page a video was opened on; this keeps a resume point for every video,
/// including ones opened from recommendations, related lists and share links.
final class WatchProgressStore {
  static let shared = WatchProgressStore()

  private struct Entry: Codable {
    var seconds: Double
    var duration: Double
    var updated: TimeInterval
  }

  private let lock = NSLock()
  private let saveQueue = DispatchQueue(
    label: "biibiagent.watch-progress.save", qos: .utility)
  private let storageKey = "biibiagent_watch_progress_v1"
  private let maxEntries = 500
  private var entries: [String: Entry] = [:]

  private init() {
    if let data = UserDefaults.standard.data(forKey: storageKey),
       let decoded = try? JSONDecoder().decode([String: Entry].self, from: data) {
      entries = decoded
    }
  }

  func position(for bvid: String) -> Double {
    guard !bvid.isEmpty else { return 0 }
    lock.lock()
    let entry = entries[bvid]
    lock.unlock()
    guard let entry = entry, entry.seconds >= 3 else { return 0 }
    if entry.duration > 0, entry.seconds >= entry.duration - 3 {
      return 0
    }
    return entry.seconds
  }

  /// Any video in the ledger, including finished ones. Finished entries are
  /// kept with their full duration as a marker; `position` still returns 0 for
  /// them, so resume playback is unchanged.
  func hasWatched(_ bvid: String) -> Bool {
    guard !bvid.isEmpty else { return false }
    lock.lock()
    defer { lock.unlock() }
    return entries[bvid] != nil
  }

  func update(bvid: String, seconds: Double, duration: Double) {
    guard !bvid.isEmpty, seconds.isFinite, seconds >= 3 else { return }
    let finished = duration > 0 && seconds >= duration - 3
    lock.lock()
    let durationValue = max(0, duration)
    entries[bvid] = Entry(
      seconds: finished ? durationValue : max(0, seconds),
      duration: durationValue,
      updated: Date().timeIntervalSince1970)
    if entries.count > maxEntries {
      let overflow = entries.count - maxEntries
      let oldest = entries.sorted { $0.value.updated < $1.value.updated }
        .prefix(overflow)
        .map { $0.key }
      for key in oldest { entries.removeValue(forKey: key) }
    }
    let snapshot = entries
    lock.unlock()
    save(snapshot)
  }

  /// Merge server history rows only when this device has no newer local point.
  /// History items carry a server-side progress in seconds. Completed items are
  /// recorded as watched markers so feed filtering can remove them too.
  func mergeHistory(_ items: [VideoItem]) {
    var changed = false
    let now = Date().timeIntervalSince1970
    lock.lock()
    for item in items {
      guard !item.bvid.isEmpty, item.progress >= 3 else { continue }
      if entries[item.bvid] != nil { continue }
      let duration = Double(item.durationSec)
      let finished = duration > 0 && Double(item.progress) >= duration - 3
      entries[item.bvid] = Entry(
        seconds: finished ? duration : Double(item.progress),
        duration: duration,
        updated: now)
      changed = true
    }
    let snapshot = entries
    lock.unlock()
    guard changed else { return }
    save(snapshot)
  }

  /// Encoding the whole ledger and writing UserDefaults can take a few
  /// milliseconds; doing it on the main thread dropped a frame every time a
  /// feed page was appended during the 120 Hz frictionless cruise.
  private func save(_ snapshot: [String: Entry]) {
    saveQueue.async {
      guard let data = try? JSONEncoder().encode(snapshot) else { return }
      UserDefaults.standard.set(data, forKey: self.storageKey)
    }
  }
}
