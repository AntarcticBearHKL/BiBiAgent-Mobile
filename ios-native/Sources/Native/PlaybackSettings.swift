import Foundation
import CoreGraphics

enum PlaybackLoopMode: String, CaseIterable {
  case off
  case single
  case list

  var title: String {
    switch self {
    case .off: return "不循环"
    case .single: return "单个循环"
    case .list: return "列表循环"
    }
  }

  static var stored: PlaybackLoopMode {
    let raw = UserDefaults.standard.string(forKey: "biibiagent.loopMode") ?? ""
    return PlaybackLoopMode(rawValue: raw) ?? .off
  }

  func store() {
    UserDefaults.standard.set(rawValue, forKey: "biibiagent.loopMode")
  }

  static func from(title: String) -> PlaybackLoopMode {
    return allCases.first(where: { $0.title == title }) ?? .off
  }
}

enum PlaybackSettings {
  /// The phone screen is 2K-class; 4K tracks only waste bandwidth and make
  /// AVFoundation read much more data before the first frame. 116 (1080P60)
  /// is the highest track below 4K. The DASH picker also refuses any track
  /// taller than 1440 pixels.
  static let maxQuality = 116
  /// Ordered from the best picture down. A setting is a ceiling: playback
  /// always starts at the highest entry at or below it and only steps down
  /// when the server cannot return that track.
  static let qualityLadder = [116, 112, 80, 74, 64, 32, 16]

  /// The quality the last real playback actually used. Feed and Douyin
  /// previews follow this instead of requesting a different resolution than
  /// the video the viewer is already watching.
  static var effectiveQuality = 0

  static var previewQuality: Int {
    // The viewer's setting is the ceiling. Do not silently preview at a
    // lower quality just because an earlier video was downgraded.
    return clampQuality(ThemeManager.shared.quality)
  }

  static func clampQuality(_ qn: Int) -> Int {
    return min(max(qn, 16), maxQuality)
  }

  static func qualityCandidates(upTo ceiling: Int) -> [Int] {
    let cap = min(maxQuality, ceiling <= 0 ? 80 : ceiling)
    return qualityLadder.filter { $0 <= cap }
  }

  static func nextQualityBelow(_ qn: Int) -> Int? {
    qualityLadder.first { $0 < qn }
  }

  static let qualityOptions = [
    "最高", "1080P60", "1080P+", "1080P", "720P60", "720P", "480P", "360P",
  ]

  static func qualityName(_ qn: Int) -> String {
    switch qn {
    case 120: return "1080P60"
    case 116: return "1080P60"
    case 112: return "1080P+"
    case 80: return "1080P"
    case 74: return "720P60"
    case 64: return "720P"
    case 32: return "480P"
    case 16: return "360P"
    default: return "1080P"
    }
  }

  static func qualityValue(_ name: String) -> Int {
    switch name {
    case "4K": return maxQuality
    case "1080P60": return 116
    case "1080P+": return 112
    case "1080P": return 80
    case "720P60": return 74
    case "720P": return 64
    case "480P": return 32
    case "360P": return 16
    default: return ThemeManager.shared.quality
    }
  }

  static func defaultQualityName() -> String {
    if let saved = UserDefaults.standard.string(forKey: "biibiagent.defaultQuality"),
       !saved.isEmpty, saved != "4K" {
      return saved
    }
    return qualityName(ThemeManager.shared.quality)
  }

  static let loopOptions = PlaybackLoopMode.allCases.map { $0.title }
}

/// Inverts the player's automatic landscape/portrait decision so a phone held
/// sideways but viewed in portrait stays portrait, and a phone held upright but
/// viewed sideways turns landscape.
enum SideLyingMode {
  static let changed = Notification.Name("biibiagent.sideLying.changed")
  private static let key = "biibiagent.sideLying"

  static var enabled: Bool {
    get { UserDefaults.standard.bool(forKey: key) }
    set {
      UserDefaults.standard.set(newValue, forKey: key)
      NotificationCenter.default.post(name: changed, object: nil)
    }
  }
}

/// Optional constant-speed cruise after a fast upward feed flick.
enum FrictionlessSettings {
  static let changed = Notification.Name("biibiagent.frictionless.changed")
  private static let key = "biibiagent.frictionlessFeed"
  private static let speedKey = "biibiagent.frictionlessSpeed"
  /// The original 300 pt/s speed is now the 2x point, so 1x is 150 pt/s.
  static let baseCruiseSpeed: CGFloat = 150
  static let triggerVelocity: CGFloat = 900
  static let speedMin: CGFloat = 0.5
  static let speedMax: CGFloat = 3.0

  static var speedMultiplier: CGFloat {
    get {
      guard UserDefaults.standard.object(forKey: speedKey) != nil else { return 1 }
      let stored = CGFloat(UserDefaults.standard.double(forKey: speedKey))
      return min(speedMax, max(speedMin, stored))
    }
    set {
      let clamped = min(speedMax, max(speedMin, newValue))
      UserDefaults.standard.set(Double(clamped), forKey: speedKey)
      NotificationCenter.default.post(name: changed, object: nil)
    }
  }

  static var cruiseSpeed: CGFloat {
    return baseCruiseSpeed * speedMultiplier
  }

  static var enabled: Bool {
    get {
      if UserDefaults.standard.object(forKey: key) == nil { return false }
      return UserDefaults.standard.bool(forKey: key)
    }
    set {
      UserDefaults.standard.set(newValue, forKey: key)
      NotificationCenter.default.post(name: changed, object: nil)
    }
  }
}

enum FeedTimeFilter: String, CaseIterable {
  case off
  case threeDays
  case week
  case month
  case year

  var title: String {
    switch self {
    case .off: return "关闭"
    case .threeDays: return "三天内"
    case .week: return "本周"
    case .month: return "本月"
    case .year: return "本年"
    }
  }

  func startDate(now: Date = Date()) -> Date? {
    let calendar = Calendar.current
    switch self {
    case .off:
      return nil
    case .threeDays:
      return now.addingTimeInterval(-3 * 24 * 60 * 60)
    case .week:
      return calendar.dateInterval(of: .weekOfYear, for: now)?.start
    case .month:
      return calendar.dateInterval(of: .month, for: now)?.start
    case .year:
      return calendar.dateInterval(of: .year, for: now)?.start
    }
  }

  static func from(title: String) -> FeedTimeFilter {
    return allCases.first(where: { $0.title == title }) ?? .off
  }
}

enum FeedFilterSettings {
  static let changed = Notification.Name("biibiagent.feedFilter.changed")
  private static let watchedKey = "biibiagent.feedFilterWatched"
  private static let timeKey = "biibiagent.feedFilterTime"

  static var filterWatched: Bool {
    get { UserDefaults.standard.bool(forKey: watchedKey) }
    set {
      let defaults = UserDefaults.standard
      guard defaults.bool(forKey: watchedKey) != newValue else { return }
      defaults.set(newValue, forKey: watchedKey)
      NotificationCenter.default.post(name: changed, object: nil)
    }
  }

  static var timeFilter: FeedTimeFilter {
    get {
      let raw = UserDefaults.standard.string(forKey: timeKey) ?? ""
      return FeedTimeFilter(rawValue: raw) ?? .off
    }
    set {
      let defaults = UserDefaults.standard
      guard timeFilter != newValue else { return }
      defaults.set(newValue.rawValue, forKey: timeKey)
      NotificationCenter.default.post(name: changed, object: nil)
    }
  }

  static var isActive: Bool {
    return filterWatched || timeFilter != .off
  }

  static func allows(_ item: VideoItem, now: Date = Date()) -> Bool {
    if filterWatched, WatchProgressStore.shared.hasWatched(item.bvid) {
      return false
    }
    if let start = timeFilter.startDate(now: now) {
      guard item.pubdate > 0 else { return false }
      let seconds = item.pubdate > 100_000_000_000
        ? item.pubdate / 1000 : item.pubdate
      let published = Date(timeIntervalSince1970: TimeInterval(seconds))
      if published < start { return false }
    }
    return true
  }
}
