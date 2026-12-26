import UIKit

final class DanmakuOverlayView: UIView {
  var onStatusError: ((String) -> Void)?
  var onStatusRecover: (() -> Void)?
  var onStatusEmpty: (() -> Void)?
  var onTrace: ((String) -> Void)?
  /// Set by the player so a failure is only surfaced once the video is actually
  /// playing and visible, never while the player is still preparing or minimized.
  var errorEligible: (() -> Bool)?

  private var items: [DanmakuItem] = []
  private var index = 0
  private var lastTime: Double = -1
  private var cid: Int64 = 0
  private var loadedCid: Int64 = 0
  private var loadingCid: Int64 = 0
  private var loadToken = 0
  private var loadStartedAt: CFTimeInterval = 0
  private var failureCount = 0
  private var requestInFlight = false
  private var retryWork: DispatchWorkItem?
  private var loadWatchdog: DispatchWorkItem?
  private var errorShowing = false
  private var playbackActive = false
  private(set) var topInset: CGFloat = 76
  private(set) var enabled = true

  private var pending: [DanmakuItem] = []
  private var laneFreeAt: [CFTimeInterval] = []
  private var laneLayoutHeight: CGFloat = 0
  private var nextSpawnAt: CFTimeInterval = 0
  private var pumpTimer: Timer?
  private var loggedSpawn = false

  private let laneGap: CGFloat = 18
  private let spawnInterval: CFTimeInterval = 0.028
  private let pendingLifetime: Double = 2.5
  private let maxPending = 120

  private struct LaneLayout {
    let font: UIFont
    let alpha: CGFloat
    let laneHeight: CGFloat
    let lanes: Int
    let speedFactor: Double
  }

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
    isUserInteractionEnabled = false
    clipsToBounds = true
    if UserDefaults.standard.object(forKey: "danmaku_enabled") != nil {
      enabled = UserDefaults.standard.bool(forKey: "danmaku_enabled")
      isHidden = !enabled
    }
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  deinit {
    retryWork?.cancel()
    loadWatchdog?.cancel()
    pumpTimer?.invalidate()
  }

  func load(cid: Int64) {
    if cid <= 0 {
      retryWork?.cancel()
      retryWork = nil
      loadWatchdog?.cancel()
      loadWatchdog = nil
      requestInFlight = false
      self.cid = 0
      loadedCid = 0
      loadingCid = 0
      loadToken += 1
      failureCount = 0
      errorShowing = false
      playbackActive = false
      items.removeAll()
      resetPlayback(clearLabels: true)
      onStatusRecover?()
      BiiBiiAgentTrace.mark("danmaku", "load cleared (cid 0)")
      return
    }
    if cid == self.cid, loadedCid == cid { return }
    if cid == self.cid, loadingCid == cid { return }
    startLoad(cid: cid, changed: cid != self.cid)
  }

  func retry() {
    guard cid > 0 else { return }
    retryWork?.cancel()
    retryWork = nil
    loadedCid = 0
    loadingCid = 0
    startLoad(cid: cid, changed: false)
  }

  private func startLoad(cid: Int64, changed: Bool) {
    retryWork?.cancel()
    retryWork = nil
    self.cid = cid
    loadingCid = cid
    loadToken += 1
    requestInFlight = false
    failureCount = 0
    loadStartedAt = CACurrentMediaTime()
    errorShowing = false
    let token = loadToken
    if changed {
      // Never let the previous video's comments run on top of the new one.
      // Keep `playbackActive` untouched: a CID often arrives after playback
      // has already started, and clearing it here used to leave the freshly
      // loaded comments permanently disarmed until the user paused and played.
      items.removeAll()
      loadedCid = 0
      loggedSpawn = false
      resetPlayback(clearLabels: true)
    }
    onStatusRecover?()
    BiiBiiAgentTrace.mark(
      "danmaku", "load cid=\(cid) changed=\(changed) token=\(token)")
    onTrace?("开始加载弹幕 CID=\(cid)")
    loadWatchdog?.cancel()
    let watchdog = DispatchWorkItem { [weak self] in
      guard let self = self, self.loadToken == token,
            self.cid == cid, self.loadingCid == cid,
            self.loadedCid != cid, self.enabled else { return }
      self.errorShowing = true
      self.onTrace?("等待 12 秒仍无响应")
      self.onStatusError?("弹幕加载超时：12 秒内没有收到任何数据\n请检查网络后重试")
    }
    loadWatchdog = watchdog
    DispatchQueue.main.asyncAfter(deadline: .now() + 12, execute: watchdog)
    requestDanmaku(cid: cid, token: token, attempt: 0)
  }

  private func requestDanmaku(cid: Int64, token: Int, attempt: Int) {
    guard UIApplication.shared.applicationState == .active else {
      // The player calls resume() when the app becomes active again.
      requestInFlight = false
      return
    }
    requestInFlight = true
    onTrace?("发送弹幕请求（第 \(attempt + 1) 次）")
    BiliAPI.shared.danmaku(cid: cid) { [weak self] result in
      guard let self = self,
            self.loadToken == token,
            self.cid == cid,
            self.loadingCid == cid else {
        return
      }
      self.requestInFlight = false
      switch result {
      case .success(let values):
        let cleaned = values.filter {
          $0.time.isFinite && $0.time >= 0 && !$0.text.isEmpty
        }
        BiiBiiAgentTrace.mark(
          "danmaku", "ok cid=\(cid) raw=\(values.count) clean=\(cleaned.count) attempt=\(attempt)")
        self.onTrace?("服务器返回原始弹幕 \(values.count) 条")
        // An empty document can be a transient CDN stub. Check once more before
        // accepting it as a genuinely comment-free video.
        if cleaned.isEmpty, attempt == 0 {
          self.onTrace?("返回空数据，正在二次确认")
          self.loadingCid = cid
          self.scheduleRetry(cid: cid, token: token, attempt: 1)
          return
        }
        self.onTrace?("解析完成，可用弹幕 \(cleaned.count) 条")
        self.items = cleaned.sorted { $0.time < $1.time }
        self.index = 0
        self.lastTime = -1
        self.pending.removeAll()
        self.nextSpawnAt = 0
        self.stopPump()
        self.failureCount = 0
        self.loadedCid = cid
        self.loadingCid = 0
        self.retryWork?.cancel()
        self.retryWork = nil
        self.loadWatchdog?.cancel()
        self.loadWatchdog = nil
        if cleaned.isEmpty, values.isEmpty {
          // A successful, genuinely empty response means the video simply
          // has no danmaku. This is not a loading failure and must not offer
          // a retry or show the red error pill.
          self.errorShowing = false
          self.loadedCid = cid
          self.loadingCid = 0
          self.onTrace?("弹幕加载完成：该视频没有弹幕")
          self.onStatusRecover?()
          self.onStatusEmpty?()
        } else if cleaned.isEmpty {
          self.errorShowing = true
          self.onStatusError?(
            "弹幕未显示：弹幕数据解析失败（原始 \(values.count) 条，可用 0 条）\n轻点重试")
        } else {
          self.errorShowing = false
          self.onStatusRecover?()
        }
        BiiBiiAgentTrace.mark(
          "danmaku", "ready cid=\(cid) items=\(self.items.count)")
        self.onTrace?("弹幕加载完成，共 \(self.items.count) 条")
        if self.enabled, !self.items.isEmpty {
          if self.playbackActive {
            self.pump()
          } else {
            self.onTrace?("弹幕已就绪，等待视频播放")
          }
        }
      case .failure(let error):
        self.failureCount += 1
        BiiBiiAgentTrace.mark(
          "danmaku", "fail cid=\(cid) attempt=\(attempt) tries=\(self.failureCount) \(error.localizedDescription)")
        self.onTrace?("请求失败：\(error.localizedDescription)")
        let elapsed = CACurrentMediaTime() - self.loadStartedAt
        // Cold connections and CDN hiccups recover on their own. Only surface
        // the failure after several failed attempts, never on the first one.
        if self.enabled, !self.errorShowing, self.failureCount >= 2,
           elapsed >= 6,
           UIApplication.shared.applicationState == .active,
           self.errorEligible?() ?? true {
          self.errorShowing = true
          self.onStatusError?("弹幕加载失败：\(error.localizedDescription)\n轻点重试")
        }
        self.scheduleRetry(cid: cid, token: token, attempt: attempt + 1)
      }
    }
  }

  private func scheduleRetry(cid: Int64, token: Int, attempt: Int) {
    retryWork?.cancel()
    let delay = retryDelay(after: failureCount)
    onTrace?("等待 \(String(format: "%.1f", delay)) 秒后重试")
    let work = DispatchWorkItem { [weak self] in
      guard let self = self,
            self.loadToken == token,
            self.cid == cid,
            self.loadingCid == cid,
            self.enabled else {
        return
      }
      self.retryWork = nil
      guard UIApplication.shared.applicationState == .active else { return }
      self.requestDanmaku(cid: cid, token: token, attempt: attempt)
    }
    retryWork = work
    DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
  }

  private func retryDelay(after failures: Int) -> TimeInterval {
    switch failures {
    case 0...1: return 0.6
    case 2: return 1.2
    case 3: return 2.5
    case 4: return 4.0
    default: return 8.0
    }
  }

  func setTime(_ seconds: Double) {
    guard enabled, playbackActive, seconds.isFinite, seconds >= 0 else { return }
    if lastTime.isFinite, lastTime >= 0, seconds + 1.2 < lastTime {
      // Keep the labels that are already on screen; a transient backward time
      // sample must not blank the whole overlay. Real seeks are cleared through
      // setPlaybackActive(false) by the player.
      resetPlayback(clearLabels: false)
    }
    lastTime = seconds
    while index < items.count {
      let item = items[index]
      if item.time > seconds + 0.08 { break }
      index += 1
      if item.time < seconds - 1.5 { continue }
      if pending.count >= maxPending {
        pending.removeFirst(pending.count - maxPending + 1)
      }
      pending.append(item)
    }
    pump()
  }

  /// Ties the overlay to real video playback. While paused, loading or seeking
  /// nothing may be on screen; when playback starts again the overlay restarts
  /// exactly at the supplied playback time instead of racing ahead of the video.
  func setPlaybackActive(_ active: Bool, at seconds: Double) {
    guard active != playbackActive else { return }
    let target = seconds.isFinite ? max(0, seconds) : 0
    BiiBiiAgentTrace.mark(
      "danmaku", "playback active=\(active) at=\(String(format: "%.2f", target))")
    if active {
      playbackActive = true
      if loadedCid == cid {
        onTrace?(items.isEmpty
          ? "视频已开始播放；该视频没有弹幕"
          : "视频已开始播放，弹幕开始同步")
      } else {
        onTrace?("视频已开始播放，等待弹幕数据")
      }
      resetPlayback(clearLabels: true)
      lastTime = target
      guard enabled, cid > 0 else { return }
      if loadedCid != cid, !requestInFlight, retryWork == nil {
        // A load interrupted by backgrounding can lose its retry timer. Any
        // fresh playback activation is a safe point to ask for the data again.
        retry()
        return
      }
      setTime(target)
    } else {
      playbackActive = false
      pending.removeAll()
      nextSpawnAt = 0
      stopPump()
      subviews.forEach { $0.removeFromSuperview() }
      laneFreeAt.removeAll()
    }
  }

  func setEnabled(_ enabled: Bool) {
    self.enabled = enabled
    isHidden = !enabled
    if !enabled {
      retryWork?.cancel()
      retryWork = nil
      errorShowing = false
      pending.removeAll()
      laneFreeAt.removeAll()
      nextSpawnAt = 0
      stopPump()
      subviews.forEach { $0.removeFromSuperview() }
      onStatusRecover?()
    } else {
      alpha = 1
      nextSpawnAt = 0
      if cid > 0, loadedCid != cid {
        retry()
      } else {
        onStatusRecover?()
        pump()
      }
    }
  }

  /// Re-arm the overlay after returning from the background, mini-player or a
  /// layout transition. It never clears time state, so danmaku resume exactly
  /// where playback is.
  func resume() {
    guard enabled, playbackActive else { return }
    isHidden = false
    alpha = 1
    if cid > 0, loadedCid != cid {
      if !requestInFlight, retryWork == nil {
        retry()
      }
      return
    }
    pump()
  }

  /// Changes the empty band above the first lane and carries any danmaku that
  /// is already on screen to the new position. Portrait keeps a gap below the
  /// status bar; landscape uses the very top of the screen.
  func setTopInset(_ value: CGFloat, animated: Bool) {
    let old = topInset
    guard abs(value - old) > 0.5 else { return }
    topInset = value
    let delta = value - old
    let labels = subviews.compactMap { $0 as? UILabel }
    guard !labels.isEmpty else { return }
    let move = {
      for label in labels {
        label.transform = label.transform.translatedBy(x: 0, y: delta)
      }
    }
    if animated {
      UIView.animate(withDuration: 0.30, delay: 0,
                     options: [.curveEaseInOut, .allowUserInteraction,
                               .beginFromCurrentState],
                     animations: move)
    } else {
      move()
    }
  }

  func applyStoredSettings() {
    let defaults = UserDefaults.standard
    let isOn = defaults.object(forKey: "danmaku_enabled") == nil
      ? true : defaults.bool(forKey: "danmaku_enabled")
    setEnabled(isOn)
    guard isOn else { return }
    let layout = laneLayout()
    for case let label as UILabel in subviews {
      label.font = layout.font
      label.alpha = layout.alpha
      label.sizeToFit()
    }
    syncLaneCount(layout.lanes, laneHeight: layout.laneHeight)
    pump()
  }

  private func resetPlayback(clearLabels: Bool) {
    index = 0
    lastTime = -1
    pending.removeAll()
    nextSpawnAt = 0
    stopPump()
    if clearLabels {
      laneFreeAt.removeAll()
      subviews.forEach { $0.removeFromSuperview() }
    }
  }

  @discardableResult
  private func spawn(_ item: DanmakuItem, now: CFTimeInterval) -> Bool {
    guard bounds.width > 1, bounds.height > topInset else { return false }
    let layout = laneLayout()
    syncLaneCount(layout.lanes, laneHeight: layout.laneHeight)

    var chosen = -1
    // Prefer the highest lane that is free, so comments fill from the top of
    // the allowed area downward instead of scattering across it.
    for lane in 0..<layout.lanes where laneFreeAt[lane] <= now {
      chosen = lane
      break
    }
    guard chosen >= 0 else { return false }

    let label = UILabel()
    label.text = item.text
    label.font = layout.font
    label.textColor = item.color == 0 ? .white : UIColor(
      red: CGFloat((item.color >> 16) & 0xFF) / 255,
      green: CGFloat((item.color >> 8) & 0xFF) / 255,
      blue: CGFloat(item.color & 0xFF) / 255,
      alpha: 1
    )
    label.alpha = layout.alpha
    label.layer.shadowColor = UIColor.black.cgColor
    label.layer.shadowOpacity = 0.85
    label.layer.shadowRadius = 2
    label.layer.shadowOffset = CGSize(width: 1, height: 1)
    label.sizeToFit()

    let startX = bounds.width + 8
    let endX = -label.bounds.width - 8
    let y = topInset + CGFloat(chosen) * layout.laneHeight
    label.frame = CGRect(x: startX, y: y,
                         width: label.bounds.width, height: label.bounds.height)
    addSubview(label)
    if !loggedSpawn {
      loggedSpawn = true
      BiiBiiAgentTrace.mark(
        "danmaku", "spawn first cid=\(cid) at=\(String(format: "%.1f", item.time))")
      onTrace?("首条弹幕已显示（视频 \(String(format: "%.1f", item.time)) 秒）")
    }

    let pointsPerSecond = 105.0 * layout.speedFactor
    let distance = startX - endX
    let duration = max(3.5, Double(distance / 105.0) / layout.speedFactor)
    laneFreeAt[chosen] = now + Double(label.bounds.width + laneGap) /
      pointsPerSecond

    UIView.animate(withDuration: duration, delay: 0,
                   options: [.curveLinear]) {
      label.frame.origin.x = endX
    } completion: { _ in
      label.removeFromSuperview()
    }
    return true
  }

  private func laneLayout() -> LaneLayout {
    let defaults = UserDefaults.standard
    let sizePercent = defaults.object(forKey: "danmaku_size") == nil
      ? 100.0 : Double(defaults.float(forKey: "danmaku_size"))
    let opacityPercent = defaults.object(forKey: "danmaku_opacity") == nil
      ? 88.0 : Double(defaults.float(forKey: "danmaku_opacity"))
    let speedPercent = defaults.object(forKey: "danmaku_speed") == nil
      ? 100.0 : Double(defaults.float(forKey: "danmaku_speed"))
    let areaPercent = DanmakuSettings.areaPercent(defaults: defaults)

    let weight = DanmakuSettings.weight(defaults: defaults)
    let font = NativeTheme.font(
      max(8, DanmakuSettings.baseTextSize * CGFloat(sizePercent / 100)),
      weight: DanmakuSettings.fontWeight(weight))
    let alpha = CGFloat(max(0.1, min(1, opacityPercent / 100)))
    let laneHeight = max(24, ceil(font.lineHeight) + 6)
    let fraction = CGFloat(areaPercent / 100)
    let available = max(0, bounds.height - topInset)
    let lanes = max(1, Int(available * fraction / laneHeight))
    return LaneLayout(font: font, alpha: alpha, laneHeight: laneHeight,
                      lanes: lanes,
                      speedFactor: max(0.5, speedPercent / 100))
  }

  private func syncLaneCount(_ count: Int, laneHeight: CGFloat) {
    if laneHeight != laneLayoutHeight {
      laneLayoutHeight = laneHeight
      laneFreeAt = Array(repeating: 0, count: max(1, count))
      return
    }
    if count > laneFreeAt.count {
      laneFreeAt.append(
        contentsOf: [CFTimeInterval](
          repeating: 0, count: count - laneFreeAt.count))
    } else if count < laneFreeAt.count {
      let bottom = topInset + CGFloat(count) * laneHeight
      for case let label as UILabel in subviews
      where label.frame.minY >= bottom - 1 {
        label.removeFromSuperview()
      }
      laneFreeAt.removeLast(laneFreeAt.count - count)
    }
  }

  private func pump() {
    guard enabled, playbackActive else {
      stopPump()
      return
    }
    guard !pending.isEmpty else {
      stopPump()
      return
    }
    let now = CACurrentMediaTime()
    if lastTime > 0 {
      pending.removeAll { $0.time < lastTime - pendingLifetime }
    }
    guard !pending.isEmpty else {
      stopPump()
      return
    }
    if now >= nextSpawnAt {
      var spawned = false
      for position in pending.indices {
        if spawn(pending[position], now: now) {
          pending.remove(at: position)
          nextSpawnAt = now + spawnInterval
          spawned = true
          break
        }
      }
      if !spawned, subviews.isEmpty, !laneFreeAt.isEmpty {
        // A background/layout transition can leave lane reservations without
        // their labels. Recover instead of waiting forever for a free lane.
        laneFreeAt = Array(repeating: 0, count: laneFreeAt.count)
        for position in pending.indices {
          if spawn(pending[position], now: now) {
            pending.remove(at: position)
            nextSpawnAt = now + spawnInterval
            break
          }
        }
      }
    }
    if pending.isEmpty {
      stopPump()
    } else {
      startPump()
    }
  }

  private func startPump() {
    guard pumpTimer == nil else { return }
    let timer = Timer(timeInterval: 1.0 / 30.0, repeats: true) {
      [weak self] _ in self?.pump()
    }
    RunLoop.main.add(timer, forMode: .common)
    pumpTimer = timer
  }

  private func stopPump() {
    pumpTimer?.invalidate()
    pumpTimer = nil
  }
}
