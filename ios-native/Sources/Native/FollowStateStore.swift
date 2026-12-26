import Foundation

/// Shared follow-state ledger used by the UP hero, the video detail owner card
/// and the player top bar. Pages render this cache immediately, then refresh
/// from the relation endpoint and publish the result to every other page.
enum FollowStateStore {
  static let changed = Notification.Name("biibiagent.followState.changed")

  private static let storageKey = "biibiagent.followState.v1"
  private static let lock = NSLock()
  private static var states: [String: Bool] = load()
  /// Bumped by a local follow/unfollow, so an older network response cannot
  /// overwrite a newer action made on another page.
  private static var generation: [Int64: Int] = [:]
  /// Bumped on logout so requests started for the previous session cannot
  /// write their result into the next one.
  private static var epoch = 0

  static func cached(mid: Int64) -> Bool? {
    guard mid > 0 else { return nil }
    lock.lock()
    defer { lock.unlock() }
    return states["\(mid)"]
  }

  static func beginRefresh(mid: Int64) -> Int {
    guard mid > 0 else { return 0 }
    lock.lock()
    defer { lock.unlock() }
    return epoch &* 1_000_000 &+ generation[mid, default: 0]
  }

  @discardableResult
  static func applyRemote(mid: Int64, followed: Bool, token: Int) -> Bool {
    guard mid > 0 else { return false }
    var applied = false
    lock.lock()
    let current = epoch &* 1_000_000 &+ generation[mid, default: 0]
    if token == current {
      states["\(mid)"] = followed
      persistLocked()
      applied = true
    }
    lock.unlock()
    if applied {
      post(mid: mid, followed: followed)
    }
    return applied
  }

  static func set(mid: Int64, followed: Bool) {
    guard mid > 0 else { return }
    lock.lock()
    states["\(mid)"] = followed
    generation[mid, default: 0] += 1
    persistLocked()
    lock.unlock()
    post(mid: mid, followed: followed)
  }

  /// Logging out must not leave another account's follow states on screen.
  static func clear() {
    lock.lock()
    let oldMids = states.keys.compactMap { Int64($0) }
    states.removeAll()
    generation.removeAll()
    epoch += 1
    UserDefaults.standard.removeObject(forKey: storageKey)
    lock.unlock()
    for mid in oldMids {
      post(mid: mid, followed: false)
    }
  }

  private static func post(mid: Int64, followed: Bool) {
    DispatchQueue.main.async {
      NotificationCenter.default.post(
        name: changed, object: nil,
        userInfo: ["mid": mid, "followed": followed])
    }
  }

  private static func persistLocked() {
    if let data = try? JSONEncoder().encode(states) {
      UserDefaults.standard.set(data, forKey: storageKey)
    }
  }

  private static func load() -> [String: Bool] {
    guard let data = UserDefaults.standard.data(forKey: storageKey),
          let values = try? JSONDecoder().decode([String: Bool].self, from: data) else {
      return [:]
    }
    return values
  }
}
