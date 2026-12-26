import Foundation

enum HomeFeedLayout {
  enum Mode: Int, CaseIterable {
    case grid = 1
    case immersive = 2
  }

  static let changed = Notification.Name("BiiBiiAgentHomeFeedLayoutChanged")
  private static let modeKey = "home_feed_mode"
  private static let legacyGridKey = "home_feed_grid"

  static var mode: Mode {
    get {
      if let raw = UserDefaults.standard.object(forKey: modeKey) as? NSNumber,
         let value = Mode(rawValue: raw.intValue) {
        return value
      }
      return .grid
    }
    set {
      UserDefaults.standard.set(newValue.rawValue, forKey: modeKey)
      UserDefaults.standard.set(newValue == .grid, forKey: legacyGridKey)
    }
  }

  static var isGrid: Bool {
    get { mode == .grid }
    set { mode = newValue ? .grid : .immersive }
  }

  static var isImmersive: Bool {
    return mode == .immersive
  }

  static let displayOrder: [Mode] = [.immersive, .grid]

  static var displayTitles: [String] {
    return displayOrder.map { title(for: $0) }
  }

  static func title(for mode: Mode) -> String {
    switch mode {
    case .immersive: return "抖音"
    case .grid: return "Bilibili"
    }
  }

  static func displayIndex(for mode: Mode) -> Int {
    return displayOrder.firstIndex(of: mode) ?? 0
  }

  static func mode(atDisplayIndex index: Int) -> Mode {
    guard displayOrder.indices.contains(index) else { return .grid }
    return displayOrder[index]
  }
}
