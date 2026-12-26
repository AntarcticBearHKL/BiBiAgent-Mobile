import Foundation
import UIKit

enum DanmakuSettings {
  static let areaPercentKey = "danmaku_area_percent"
  static let legacyAreaKey = "danmaku_area"
  static let defaultAreaPercent: Float = 80
  static let areaStep: Float = 5
  static let areaMinimum: Float = 5
  static let areaMaximum: Float = 100
  /// Base size at 100%: the old 13pt default scaled by 120% is the new baseline.
  static let baseTextSize: CGFloat = 15.6
  static let weightKey = "danmaku_weight"
  static let weightLabels = ["细体", "常规", "粗体"]
  static let defaultWeight = 1

  static func weight(defaults: UserDefaults = .standard) -> Int {
    let value = defaults.object(forKey: weightKey) == nil
      ? defaultWeight : defaults.integer(forKey: weightKey)
    return max(0, min(weightLabels.count - 1, value))
  }

  static func setWeight(_ value: Int, defaults: UserDefaults = .standard) {
    defaults.set(max(0, min(weightLabels.count - 1, value)), forKey: weightKey)
  }

  static func fontWeight(_ weight: Int) -> UIFont.Weight {
    switch weight {
    case 0: return .regular
    case 2: return .bold
    default: return .medium
    }
  }

  /// Percentage of the usable screen height, measured from the top, that may
  /// carry scrolling danmaku. Values are kept on a 5% grid.
  static func areaPercent(defaults: UserDefaults = .standard) -> Float {
    if defaults.object(forKey: areaPercentKey) != nil {
      return snapArea(defaults.float(forKey: areaPercentKey))
    }
    let legacy = defaults.string(forKey: legacyAreaKey)
    let mapped: Float
    switch legacy {
    case "1/3 屏": mapped = 35
    case "1/2 屏": mapped = 50
    default: mapped = defaultAreaPercent
    }
    return snapArea(mapped)
  }

  static func setAreaPercent(_ value: Float, defaults: UserDefaults = .standard) {
    defaults.set(snapArea(value), forKey: areaPercentKey)
    defaults.removeObject(forKey: legacyAreaKey)
  }

  static func snapArea(_ value: Float) -> Float {
    let clamped = max(areaMinimum, min(areaMaximum, value))
    return (clamped / areaStep).rounded() * areaStep
  }
}
