import AVFoundation
import UIKit

/// Full-page home feed: one video per screen, autoplay and a right-side rail.
final class ImmersiveFeedView: UIView, UIScrollViewDelegate {
  var onOpen: ((VideoItem, UIView, PreviewHandoff?) -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onNeedMore: (() -> Void)?
  var onToolbarHidden: ((Bool) -> Void)?

  private let scroll = UIScrollView()
  private let stack = UIStackView()
  private var items: [VideoItem] = []
  private var pages: [ImmersivePageView] = []
  private var pageHeightConstraints: [NSLayoutConstraint] = []
  private var currentIndex = -1
  private var engine = VideoEngine(name: "immersive")
  private lazy var playerView = PlayerLayerView(playerLayer: engine.playerLayer)
  private let danmakuOverlay = DanmakuOverlayView()
  private let backdropHost = UIView()
  private lazy var backdropLayer: AVPlayerLayer = {
    let layer = AVPlayerLayer(player: engine.player)
    layer.videoGravity = .resizeAspectFill
    return layer
  }()
  private lazy var backdropView = PlayerLayerView(playerLayer: backdropLayer)
  private let backdropBlur = UIVisualEffectView(
    effect: UIBlurEffect(style: .systemUltraThinMaterialDark))
  private let backdropDim = UIView()
  private var lastSource: PlaySource?
  private struct PreloadedVideo {
    let engine: VideoEngine
    let source: PlaySource
  }
  private var preloadedVideos: [String: PreloadedVideo] = [:]
  private var preloadQueue: [(item: VideoItem, source: PlaySource, key: String)] = []
  private var preloadInFlight = false
  private var preloadInFlightKey: String?
  private var preloadToken = 0
  private var didPrefetchCurrent = false
  private var activeReady = false
  private var prefetchWork: DispatchWorkItem?
  private let mediaPreloadAhead = 10
  private var handoffTaken = false
  private var lastProgressSave: CFTimeInterval = 0
  private var token = 0
  private var loadFeedbackTimer: Timer?
  private var feedFirstFrameAt: CFTimeInterval?
  private var active = false
  private var suspended = false
  private var moreRequested = false
  private var autoAdvance = false
  private var autoAdvanceToken = 0

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .black
    clipsToBounds = true

    scroll.backgroundColor = .black
    scroll.isPagingEnabled = true
    scroll.showsVerticalScrollIndicator = false
    scroll.contentInsetAdjustmentBehavior = .never
    scroll.alwaysBounceVertical = false
    scroll.delegate = self
    addSubview(scroll)
    scroll.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      scroll.leadingAnchor.constraint(equalTo: leadingAnchor),
      scroll.trailingAnchor.constraint(equalTo: trailingAnchor),
      scroll.topAnchor.constraint(equalTo: topAnchor),
      scroll.bottomAnchor.constraint(equalTo: bottomAnchor),
    ])

    stack.axis = .vertical
    stack.spacing = 0
    stack.alignment = .fill
    scroll.addSubview(stack)
    stack.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      stack.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
      stack.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor),
      stack.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
      stack.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
      stack.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
    ])

    engine.playerLayer.videoGravity = .resizeAspect
    playerView.isUserInteractionEnabled = false
    playerView.alpha = 0
    backdropHost.isUserInteractionEnabled = false
    backdropHost.backgroundColor = .clear
    backdropView.isUserInteractionEnabled = false
    backdropBlur.isUserInteractionEnabled = false
    backdropDim.isUserInteractionEnabled = false
    backdropDim.backgroundColor = UIColor.black.withAlphaComponent(0.42)
    backdropHost.addSubview(backdropView)
    backdropHost.addSubview(backdropBlur)
    backdropHost.addSubview(backdropDim)
    backdropHost.alpha = 0
    configureEngine()
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    // The feed has no top control bar: let comments use the space just below
    // the status bar instead of the player's taller inset.
    danmakuOverlay.setTopInset(max(8, safeAreaInsets.top), animated: false)
  }

  func setItems(_ values: [VideoItem]) {
    let next = values
    let oldCount = items.count
    // A refresh can replace the stream while the player is open. Remember the
    // page the viewer was on so returning from the player never snaps back to
    // the first video.
    let preservedIndex = currentIndex
    let preservedBvid = currentItem?.bvid ?? ""
    let reset = oldCount == 0 || next.count < oldCount ||
      (!next.isEmpty && !items.isEmpty && next[0].bvid != items[0].bvid)
    items = next
    moreRequested = false

    if reset {
      token += 1
      releasePreloads()
      if !handoffTaken {
        engine.pause()
        playerView.removeFromSuperview()
      }
      detachBackdrop()
      danmakuOverlay.removeFromSuperview()
      danmakuOverlay.setPlaybackActive(false, at: 0)
      danmakuOverlay.load(cid: 0)
      lastSource = nil
      NSLayoutConstraint.deactivate(pageHeightConstraints)
      pageHeightConstraints.removeAll()
      pages.forEach { $0.removeFromSuperview() }
      pages.removeAll()
      currentIndex = -1
      for item in items {
        pages.append(makePage(item))
      }
      let restored: Int
      if !preservedBvid.isEmpty,
         let index = items.firstIndex(where: { $0.bvid == preservedBvid }) {
        restored = index
      } else if preservedIndex >= 0, !items.isEmpty {
        restored = min(preservedIndex, items.count - 1)
      } else {
        restored = 0
      }
      currentIndex = restored
      scroll.setContentOffset(.zero, animated: false)
      DispatchQueue.main.async { [weak self] in
        guard let self = self, self.scroll.bounds.height > 1,
              self.currentIndex == restored else { return }
        self.scroll.setContentOffset(
          CGPoint(x: 0, y: CGFloat(restored) * self.scroll.bounds.height),
          animated: false)
      }
    } else if items.count > oldCount {
      for item in items[oldCount...] {
        pages.append(makePage(item))
      }
    } else {
      for index in 0..<min(oldCount, items.count) {
        pages[index].configure(items[index])
      }
    }

    if reset {
      BiiBiiAgentTrace.mark(
        "feed",
        "immersive setItems reset from=\(preservedIndex) to=\(currentIndex) count=\(items.count) handoff=\(handoffTaken)")
    } else if items.count > oldCount {
      BiiBiiAgentTrace.mark(
        "feed", "immersive setItems append count=\(items.count)")
    }
    if reset && active && !items.isEmpty && !handoffTaken {
      DispatchQueue.main.async { [weak self] in
        self?.activate(self?.currentIndex ?? 0)
      }
    }
    updateMoreIfNeeded()
  }

  func start() {
    active = true
    suspended = false
    if !items.isEmpty {
      activate(currentIndex >= 0 ? currentIndex : 0)
    }
  }

  func pause() {
    suspended = true
    saveCurrentProgress()
    if !handoffTaken {
      engine.pause()
      danmakuOverlay.setPlaybackActive(false, at: engine.currentTime)
    }
  }

  func resume() {
    guard active else { return }
    suspended = false
    if handoffTaken {
      rebuildEngine()
      if !items.isEmpty {
        activate(currentIndex >= 0 ? currentIndex : 0)
      }
      return
    }
    if currentIndex >= 0, engine.player.currentItem != nil,
       playerView.superview != nil {
      if engine.player.currentItem?.status == .readyToPlay {
        playerView.alpha = 1
        backdropHost.alpha = 1
        page(at: currentIndex)?.hideLoading()
      }
      engine.play()
      danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
    } else if !items.isEmpty {
      activate(currentIndex >= 0 ? currentIndex : 0)
    }
  }

  func stop() {
    BiiBiiAgentTrace.mark("feed", "immersive stop")
    stopLoadFeedbackTimer()
    saveCurrentProgress()
    suspended = true
    active = false
    currentIndex = -1
    token += 1
    releasePreloads()
    if !handoffTaken {
      engine.pause()
      playerView.removeFromSuperview()
      detachBackdrop()
    }
    danmakuOverlay.removeFromSuperview()
    danmakuOverlay.setPlaybackActive(false, at: 0)
    danmakuOverlay.load(cid: 0)
    scroll.setContentOffset(.zero, animated: false)
  }

  func destroy() {
    saveCurrentProgress()
    token += 1
    releasePreloads()
    if !handoffTaken {
      engine.stop()
      playerView.removeFromSuperview()
      detachBackdrop()
    }
    danmakuOverlay.removeFromSuperview()
    danmakuOverlay.setPlaybackActive(false, at: 0)
    danmakuOverlay.load(cid: 0)
  }

  /// Hand the currently playing page to the full player so the same video keeps
  /// rendering while its container morphs from full screen into the top half.
  func takeHandoff() -> PreviewHandoff? {
    stopLoadFeedbackTimer()
    prefetchWork?.cancel()
    prefetchWork = nil
    preloadQueue.removeAll()
    preloadToken += 1
    preloadInFlight = false
    preloadInFlightKey = nil
    activeReady = false
    guard active, !handoffTaken, pages.indices.contains(currentIndex),
          let source = lastSource, playerView.superview != nil else {
      return nil
    }
    let engineReady = engine.player.currentItem != nil
    saveCurrentProgress()
    handoffTaken = true
    token += 1
    engine.onReady = nil
    engine.onError = nil
    engine.onTime = nil
    engine.onPlaying = nil
    engine.onLoadStatus = nil
    engine.onLoadInfo = nil
    danmakuOverlay.setPlaybackActive(false, at: engine.currentTime)
    danmakuOverlay.removeFromSuperview()
    playerView.removeFromSuperview()
    detachBackdrop()
    // Stopping five preload engines synchronously here stalls the very first
    // frame of the half-screen player. Release them after the handoff.
    DispatchQueue.main.async { [weak self] in
      self?.releasePreloads()
    }
    if pages.indices.contains(currentIndex) {
      pages[currentIndex].setPaused(false)
    }
    if !engineReady {
      // The feed has the signed HLS source but is still preparing it. Do not
      // make the player resolve playQuality again (the earlier API call could
      // take 15s); hand over the source URL and let the same engine build it.
      engine.stop()
    }
    return PreviewHandoff(
      url: source.url,
      backup: source.backup,
      backups: source.backups,
      audio: source.audio,
      audioBackup: source.audioBackup,
      audioBackups: source.audioBackups,
      seconds: engine.currentTime,
      duration: engine.duration,
      quality: source.quality,
      qualityLabel: source.qualityLabel,
      bitrate: source.bitrate,
      engine: engineReady ? engine : nil,
      cid: source.cid > 0 ? source.cid : (currentItem?.cid ?? 0),
      fromImmersive: true,
      availableQn: source.availableQn)
  }

  func cancelHandoff() {
    guard handoffTaken else { return }
    engine.pause()
    rebuildEngine()
  }

  /// Take the player's still-running engine back so closing the player can
  /// expand the same picture into the feed instead of reloading the video.
  func adoptPlayerHandback(engine: VideoEngine, bvid: String, cid: Int64) {
    guard active, pages.indices.contains(currentIndex),
          currentItem?.bvid == bvid else {
      engine.stop()
      return
    }
    handoffTaken = false
    suspended = false
    // The player can close while its video item has failed or already been
    // torn down; its audio player may still be running. Taking that engine
    // over showed a black stage with sound only, so rebuild the current page
    // instead of adopting a dead video track.
    guard let videoItem = engine.player.currentItem,
          videoItem.status != .failed else {
      BiiBiiAgentTrace.mark(
        "media",
        "immersive handback dead video; reload page \(currentIndex)")
      engine.stop()
      if self.engine !== engine {
        self.engine.stop()
      }
      rebuildEngine()
      activate(currentIndex)
      return
    }
    BiiBiiAgentTrace.mark(
      "media",
      "immersive handback status=\(videoItem.status.rawValue) tcs=\(engine.player.timeControlStatus.rawValue) layer=\(engine.playerLayer.player != nil)")
    self.engine = engine
    engine.promoteToCurrent()
    engine.playerLayer.videoGravity = .resizeAspect
    engine.playerLayer.isHidden = false
    engine.setLoop(false)
    engine.onEnd = nil
    engine.onLoadStatus = nil
    engine.onLoadInfo = nil
    engine.onPipStart = nil
    engine.onPipClose = nil
    engine.onPipRestore = nil
    configureEngine()

    playerView.removeFromSuperview()
    playerView = PlayerLayerView(playerLayer: engine.playerLayer)
    playerView.isUserInteractionEnabled = false
    playerView.alpha = 1
    let page = pages[currentIndex]
    attachBackdrop(to: page, visible: true)
    playerView.frame = page.mediaHost.bounds
    playerView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    page.mediaHost.addSubview(playerView)
    page.mediaHost.bringSubviewToFront(playerView)

    danmakuOverlay.removeFromSuperview()
    danmakuOverlay.frame = page.mediaHost.bounds
    danmakuOverlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    danmakuOverlay.setPlaybackActive(false, at: 0)
    page.mediaHost.addSubview(danmakuOverlay)
    page.mediaHost.bringSubviewToFront(danmakuOverlay)

    if let item = currentItem {
      let resolvedCid = cid > 0 ? cid : (lastSource?.cid ?? item.cid)
      if resolvedCid > 0 {
        items[currentIndex].cid = resolvedCid
      }
      loadFeedDanmaku(cid: resolvedCid, item: item, token: token)
    }
    danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
    engine.play(forceStart: true)
    lastProgressSave = CACurrentMediaTime()
    page.setPaused(false)
    page.hideLoading()
    page.prepareActions()
    activeReady = true
    didPrefetchCurrent = true
    schedulePrefetch(after: 0.3)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self, weak engine] in
      guard let self = self, let engine = engine,
            self.engine === engine else { return }
      BiiBiiAgentTrace.mark(
        "media",
        "immersive handback +0.6s tcs=\(engine.player.timeControlStatus.rawValue) rate=\(String(format: "%.2f", engine.player.rate)) ready=\(engine.playerLayer.isReadyForDisplay)")
    }
  }

  private func rebuildEngine() {
    handoffTaken = false
    playerView.removeFromSuperview()
    detachBackdrop()
    engine = VideoEngine(name: "immersive")
    engine.playerLayer.videoGravity = .resizeAspect
    playerView = PlayerLayerView(playerLayer: engine.playerLayer)
    playerView.isUserInteractionEnabled = false
    playerView.alpha = 0
    configureEngine()
  }

  var isScrolling: Bool {
    return scroll.isDragging || scroll.isDecelerating
  }

  private func togglePlayback() {
    guard active, !handoffTaken, engine.player.currentItem != nil else { return }
    let page = page(at: currentIndex)
    if engine.isPlaying {
      engine.pause()
      danmakuOverlay.setPlaybackActive(false, at: engine.currentTime)
      page?.setPaused(true)
    } else {
      engine.play()
      danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
      page?.setPaused(false)
    }
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
  }

  private func makePage(_ item: VideoItem) -> ImmersivePageView {
    let page = ImmersivePageView()
    page.configure(item)
    page.onOpen = { [weak self, weak page] in
      guard let self = self, let page = page else { return }
      self.onOpen?(item, page, self.takeHandoff())
    }
    page.onProfile = { [weak self] mid in
      self?.onProfile?(mid)
    }
    page.onTogglePlayback = { [weak self] in
      self?.togglePlayback()
    }
    stack.addArrangedSubview(page)
    let height = page.heightAnchor.constraint(equalTo: scroll.frameLayoutGuide.heightAnchor)
    height.isActive = true
    pageHeightConstraints.append(height)
    return page
  }

  private func configureEngine() {
    engine.setLoop(false)
    engine.onEnd = { [weak self] in self?.handleVideoEnded() }
    engine.onReady = { [weak self] in
      guard let self = self, self.active, !self.handoffTaken else { return }
      self.activeReady = true
      self.playerView.alpha = 1
      self.backdropHost.alpha = 1
      // Keep the detailed HUD through the first frame. AVPlayer can report
      // ready a moment before the layer actually draws, and the cover image
      // must not be left alone under a blank loading box.
      if self.suspended {
        self.page(at: self.currentIndex)?.hideLoading()
        return
      }
      self.feedFirstFrameAt = nil
      self.page(at: self.currentIndex)?.cancelPendingLoading()
      self.startLoadFeedbackTimer()
      self.engine.play()
      self.danmakuOverlay.setPlaybackActive(true, at: self.engine.currentTime)
      // Warm the next five only after the current picture is playing. Loading
      // five DASH engines during the first frame was stealing the active
      // video's CDN bandwidth and turning a 19MB start into 11 seconds.
      if !self.didPrefetchCurrent {
        self.didPrefetchCurrent = true
        // Warm the next ten only after the current picture is playing. Start
        // the immediate next almost at once so a quick swipe cannot outrun
        // the queue; the rest follow one at a time.
        self.schedulePrefetch(after: 0.3)
      }
    }
    engine.onError = { [weak self] _ in
      guard let self = self else { return }
      self.feedFirstFrameAt = nil
      self.playerView.alpha = 0
      self.backdropHost.alpha = 0
      self.danmakuOverlay.setPlaybackActive(false, at: self.engine.currentTime)
      self.page(at: self.currentIndex)?.hideLoading()
    }
    engine.onPlaying = { [weak self] playing in
      guard let self = self, self.active, !self.handoffTaken else { return }
      if playing {
        self.page(at: self.currentIndex)?.hideLoading()
      }
      self.danmakuOverlay.setPlaybackActive(playing, at: self.engine.currentTime)
    }
    engine.onLoadStatus = { [weak self] status in
      guard let self = self, self.active, !self.handoffTaken else { return }
      guard let page = self.page(at: self.currentIndex) else { return }
      if status.isActive {
        page.showLoading()
        self.startLoadFeedbackTimer()
      } else if status.phase == .playing {
        // The picture is running: drop the spinner immediately.
        page.hideLoading()
        self.startLoadFeedbackTimer()
      } else {
        page.hideLoading()
        self.stopLoadFeedbackTimer()
      }
    }
    engine.onLoadInfo = nil
    engine.onTime = { [weak self] seconds, duration in
      guard let self = self, self.active, !self.handoffTaken,
            seconds.isFinite else { return }
      self.danmakuOverlay.setTime(seconds)
      let now = CACurrentMediaTime()
      if now - self.lastProgressSave >= 5, let item = self.currentItem {
        self.lastProgressSave = now
        WatchProgressStore.shared.update(
          bvid: item.bvid, seconds: seconds, duration: duration)
      }
    }
  }

  private func attachBackdrop(to page: ImmersivePageView, visible: Bool) {
    backdropLayer.player = engine.player
    backdropHost.removeFromSuperview()
    backdropHost.frame = page.mediaHost.bounds
    backdropHost.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    backdropView.frame = backdropHost.bounds
    backdropView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    backdropBlur.frame = backdropHost.bounds
    backdropBlur.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    backdropDim.frame = backdropHost.bounds
    backdropDim.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    page.mediaHost.insertSubview(backdropHost, at: 0)
    backdropHost.alpha = visible ? 1 : 0
  }

  private func detachBackdrop() {
    backdropHost.removeFromSuperview()
    backdropLayer.player = nil
  }

  private func page(at index: Int) -> ImmersivePageView? {
    return pages.indices.contains(index) ? pages[index] : nil
  }

  private var currentItem: VideoItem? {
    return items.indices.contains(currentIndex) ? items[currentIndex] : nil
  }

  private func resumeSeconds(for item: VideoItem) -> Double {
    let saved = max(
      WatchProgressStore.shared.position(for: item.bvid),
      Double(max(0, item.progress)))
    guard saved >= 3 else { return 0 }
    if item.durationSec > 0, saved >= Double(item.durationSec) - 3 {
      return 0
    }
    return saved
  }

  private func saveCurrentProgress() {
    guard !handoffTaken, active, let item = currentItem,
          !item.bvid.isEmpty else { return }
    let seconds = engine.currentTime
    guard seconds.isFinite, seconds >= 3 else { return }
    WatchProgressStore.shared.update(
      bvid: item.bvid, seconds: seconds, duration: engine.duration)
  }

  private func loadFeedDanmaku(cid: Int64, item: VideoItem, token: Int) {
    if cid > 0 {
      danmakuOverlay.load(cid: cid)
      return
    }
    guard !item.bvid.isEmpty else { return }
    BiliAPI.shared.videoInfo(item.bvid) { [weak self] result in
      guard let self = self, self.token == token, !self.handoffTaken,
            self.currentItem?.bvid == item.bvid else { return }
      guard case .success(let info) = result else { return }
      let direct = biibiagentInt64(info["cid"])
      let pages = info["pages"] as? [[String: Any]] ?? []
      let pageCid = pages.first.map { biibiagentInt64($0["cid"]) } ?? 0
      let resolved = direct > 0 ? direct : pageCid
      if resolved > 0 {
        if self.items.indices.contains(self.currentIndex) {
          self.items[self.currentIndex].cid = resolved
        }
        self.danmakuOverlay.load(cid: resolved)
      }
    }
  }

  private func indexForOffset() -> Int {
    guard !pages.isEmpty, scroll.bounds.height > 1 else { return 0 }
    let raw = Int((scroll.contentOffset.y / scroll.bounds.height).rounded())
    return max(0, min(pages.count - 1, raw))
  }

  private func activate(_ index: Int) {
    guard BiliAPI.shared.isLoggedIn else { return }
    guard active, !suspended, !handoffTaken,
          pages.indices.contains(index) else { return }
    if autoAdvance {
      autoAdvance = false
      autoAdvanceToken += 1
      scroll.isUserInteractionEnabled = true
    }
    if index == currentIndex, let current = engine.player.currentItem,
       current.status != .failed {
      // A tiny scroll settle or the player handback must not tear down a
      // healthy stream. Rebuilding it used to remove the picture while the
      // separate audio track kept playing.
      page(at: index)?.hideLoading()
      if !engine.isPlaying {
        engine.play()
        page(at: index)?.setPaused(false)
      }
      return
    }
    saveCurrentProgress()
    currentIndex = index
    token += 1
    let requestToken = token
    activeReady = false
    let item = items[index]
    let page = pages[index]
    // If the destination is the preload currently in flight, keep it. The old
    // code canceled it here and then started the same video again from zero.
    let targetBvid = item.bvid
    let inFlightBvid = preloadInFlightKey?
      .split(separator: ":").first.map(String.init) ?? ""
    if inFlightBvid != targetBvid {
      suspendPreloads()
    }
    engine.pause()
    playerView.removeFromSuperview()
    detachBackdrop()
    danmakuOverlay.removeFromSuperview()
    danmakuOverlay.setPlaybackActive(false, at: 0)
    danmakuOverlay.load(cid: 0)

    feedFirstFrameAt = nil
    didPrefetchCurrent = false
    page.setPaused(false)
    page.showLoading()
    page.prepareActions()
    if let preloaded = takePreload(item) {
      adoptPreloaded(preloaded, page: page, item: item)
      return
    }
    // DASH 1080P standard track. The 1080P+ HEVC/HDR track can be 250MB for
    // a short clip and is what made the feed wait; 1080P is ~19MB and still
    // full resolution. The player upgrades to 1080P+ after handoff.
    BiliAPI.shared.playQuality(
      item, qn: min(80, PlaybackSettings.previewQuality)
    ) { [weak self] result in
      guard let self = self, requestToken == self.token,
            self.active, !self.suspended else { return }
      guard case .success(let source) = result, !source.url.isEmpty else {
        page.hideLoading()
        return
      }
      self.lastSource = source
      if source.cid > 0, self.items.indices.contains(index) {
        self.items[index].cid = source.cid
      }
      PlaybackSettings.effectiveQuality = source.quality
      self.playerView.removeFromSuperview()
      self.playerView.frame = page.mediaHost.bounds
      self.playerView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
      self.playerView.alpha = 0
      self.attachBackdrop(to: page, visible: false)
      page.mediaHost.addSubview(self.playerView)
      self.danmakuOverlay.removeFromSuperview()
      self.danmakuOverlay.frame = page.mediaHost.bounds
      self.danmakuOverlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
      self.danmakuOverlay.setPlaybackActive(false, at: 0)
      page.mediaHost.addSubview(self.danmakuOverlay)
      page.mediaHost.bringSubviewToFront(self.danmakuOverlay)
      self.loadFeedDanmaku(
        cid: source.cid > 0 ? source.cid : item.cid,
        item: item, token: requestToken)
      self.engine.load(
        url: source.url, backup: source.backup, backups: source.backups,
        audio: source.audio, audioBackup: source.audioBackup,
        audioBackups: source.audioBackups,
        headers: BiliAPI.shared.mediaHeaders,
        autoplay: true, muted: false, loop: false,
        startAt: self.resumeSeconds(for: item),
        bitrate: source.bitrate,
        qualityLabel: source.qualityLabel)
    }
  }

  private func startLoadFeedbackTimer() {
    guard loadFeedbackTimer == nil else { return }
    let timer = Timer(timeInterval: 0.2, repeats: true) { [weak self] _ in
      guard let self = self, self.active, !self.handoffTaken,
            let page = self.page(at: self.currentIndex) else { return }
      let feedback = self.engine.loadFeedback()
      if self.engine.isPlaying, self.engine.playerLayer.isReadyForDisplay {
        if self.feedFirstFrameAt == nil {
          self.feedFirstFrameAt = CACurrentMediaTime()
        }
        let shown = CACurrentMediaTime() - (self.feedFirstFrameAt ?? 0)
        if shown >= 0.5 {
          self.stopLoadFeedbackTimer()
          page.hideLoading()
        }
        return
      }
      if self.engine.isPlaying {
        // Keep the plain spinner until the layer actually draws.
        return
      }
      if !feedback.active {
        self.stopLoadFeedbackTimer()
        page.hideLoading()
      }
    }
    RunLoop.main.add(timer, forMode: .common)
    loadFeedbackTimer = timer
  }

  private func stopLoadFeedbackTimer() {
    loadFeedbackTimer?.invalidate()
    loadFeedbackTimer = nil
  }

  private func adoptPreloaded(
    _ preloaded: PreloadedVideo,
    page: ImmersivePageView,
    item: VideoItem
  ) {
    BiiBiiAgentTrace.mark("media", "immersive adopt preloaded \(item.bvid)")
    let old = engine
    old.onReady = nil
    old.onError = nil
    old.onTime = nil
    old.onPlaying = nil
    old.onEnd = nil
    old.onLoadStatus = nil
    old.onLoadInfo = nil
    old.onPipStart = nil
    old.onPipClose = nil
    old.onPipRestore = nil
    old.pause()
    playerView.removeFromSuperview()
    detachBackdrop()

    engine = preloaded.engine
    engine.promoteToCurrent()
    engine.playerLayer.videoGravity = .resizeAspect
    engine.setMuted(false)
    playerView = PlayerLayerView(playerLayer: engine.playerLayer)
    playerView.isUserInteractionEnabled = false
    playerView.alpha = 0
    configureEngine()

    let source = preloaded.source
    lastSource = source
    if source.cid > 0, items.indices.contains(currentIndex) {
      items[currentIndex].cid = source.cid
    }
    PlaybackSettings.effectiveQuality = source.quality
    attachBackdrop(to: page, visible: false)
    playerView.frame = page.mediaHost.bounds
    playerView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    page.mediaHost.addSubview(playerView)
    danmakuOverlay.removeFromSuperview()
    danmakuOverlay.frame = page.mediaHost.bounds
    danmakuOverlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    danmakuOverlay.setPlaybackActive(false, at: 0)
    page.mediaHost.addSubview(danmakuOverlay)
    page.mediaHost.bringSubviewToFront(danmakuOverlay)
    loadFeedDanmaku(
      cid: source.cid > 0 ? source.cid : item.cid,
      item: item, token: token)

    if engine.player.currentItem?.status == .readyToPlay {
      playerView.alpha = 1
      backdropHost.alpha = 1
      page.hideLoading()
    }
    engine.play(forceStart: true)
    danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
    old.stop()
    // A preloaded video can be ready the moment it is adopted; still let the
    // picture settle before warming the next five, for the same bandwidth
    // reason as the normal path.
    activeReady = engine.player.currentItem?.status == .readyToPlay
    didPrefetchCurrent = activeReady
    if activeReady {
      schedulePrefetch(after: 0.3)
    }
  }

  /// Only warm the queue after the current picture is actually running and
  /// the viewer has stopped swiping. Starting speculative loads during a swipe
  /// delayed the video that had just become active to 5s+.
  private func schedulePrefetch(after delay: TimeInterval) {
    prefetchWork?.cancel()
    let work = DispatchWorkItem { [weak self] in
      guard let self = self, self.active, !self.suspended,
            !self.handoffTaken, self.activeReady,
            !self.isScrolling else { return }
      self.prefetch(after: self.currentIndex, count: self.mediaPreloadAhead)
      self.startNextPreload()
    }
    prefetchWork = work
    DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
  }

  /// Drop every speculative load and hold the queue. Called when the active
  /// page changes or the viewer starts dragging.
  private func suspendPreloads() {
    prefetchWork?.cancel()
    prefetchWork = nil
    preloadQueue.removeAll()
    preloadToken += 1
    preloadInFlight = false
    if let key = preloadInFlightKey {
      preloadedVideos.removeValue(forKey: key)?.engine.stop()
    }
    preloadInFlightKey = nil
  }

  private func prefetch(after index: Int, count: Int) {
    guard !items.isEmpty else { return }
    let start = index + 1
    guard start < items.count else { return }
    let end = min(items.count, start + count)
    let pixel = max(900, UIScreen.main.bounds.width * UIScreen.main.scale * 1.25)
    for (offset, item) in items[start..<end].enumerated() {
      if !item.pic.isEmpty {
        ImageLoader.shared.prefetch(item.pic, maxPixelSize: pixel)
      }
      let key = feedKey(item)
      if offset < mediaPreloadAhead, preloadedVideos[key] == nil {
        BiliAPI.shared.playQuality(
          item, qn: min(80, PlaybackSettings.previewQuality)
        ) {
          [weak self] result in
          guard let self = self, self.active, !self.suspended,
                !self.handoffTaken,
                case .success(let source) = result,
                !source.url.isEmpty,
                self.preloadedVideos[key] == nil else { return }
          self.enqueuePreload(item: item, source: source, key: key)
        }
      } else if offset >= mediaPreloadAhead {
        BiliAPI.shared.prefetchPlayQuality(
          item, qn: PlaybackSettings.previewQuality)
      }
    }
    trimPreloads()
  }

  private func feedKey(_ item: VideoItem) -> String {
    // CID can be filled in after the play URL resolves; keying by CID made a
    // ready preload look like a miss. One preload per video is enough.
    return "\(item.bvid):\(PlaybackSettings.previewQuality)"
  }

  private func enqueuePreload(
    item: VideoItem, source: PlaySource, key: String
  ) {
    guard active, !suspended, !handoffTaken,
          preloadedVideos[key] == nil,
          !preloadQueue.contains(where: { $0.key == key }) else { return }
    preloadQueue.append((item, source, key))
    startNextPreload()
  }

  /// Warm the next five videos one at a time. Starting all five DASH engines
  /// together made them fight the playing video for the same CDN connections.
  private func startNextPreload() {
    guard !preloadInFlight, !preloadQueue.isEmpty else { return }
    // Never let a speculative stream touch the network while the active video
    // is still starting or the viewer is between pages.
    guard activeReady, !isScrolling else { return }
    // Always warm the closest upcoming page first. API responses can arrive
    // out of order; FIFO used to start the third video before the next one.
    var chosenOffset: Int?
    var chosenIndex = Int.max
    for (offset, entry) in preloadQueue.enumerated() {
      guard let index = items.firstIndex(where: {
        $0.bvid == entry.item.bvid && $0.cid == entry.item.cid
      }), index > currentIndex,
            index <= currentIndex + mediaPreloadAhead else { continue }
      if index < chosenIndex {
        chosenIndex = index
        chosenOffset = offset
      }
    }
    guard let offset = chosenOffset else {
      preloadQueue.removeAll()
      return
    }
    let next = preloadQueue.remove(at: offset)
    guard active, !suspended, !handoffTaken,
          preloadedVideos[next.key] == nil,
          let index = items.firstIndex(where: {
            $0.bvid == next.item.bvid && $0.cid == next.item.cid
          }),
          index > currentIndex,
          index <= currentIndex + mediaPreloadAhead else {
      startNextPreload()
      return
    }
    preloadInFlight = true
    preloadInFlightKey = next.key
    preloadToken += 1
    let token = preloadToken
    let finish: () -> Void = { [weak self] in
      guard let self = self, token == self.preloadToken else { return }
      self.preloadToken += 1
      self.preloadInFlight = false
      self.preloadInFlightKey = nil
      self.startNextPreload()
    }
    preloadVideo(
      item: next.item, source: next.source, key: next.key,
      completion: finish)
    // DASH can spend a long time finding its index. Do not let a slow preload
    // block the other four forever, and do not let two preloads run together.
    DispatchQueue.main.asyncAfter(deadline: .now() + 12) {
      [weak self, key = next.key] in
      guard let self = self, token == self.preloadToken else { return }
      if let slow = self.preloadedVideos.removeValue(forKey: key) {
        slow.engine.stop()
      }
      if self.preloadInFlightKey == key {
        self.preloadInFlightKey = nil
      }
      self.preloadToken += 1
      self.preloadInFlight = false
      self.startNextPreload()
    }
  }

  private func preloadVideo(
    item: VideoItem, source: PlaySource, key: String,
    completion: @escaping () -> Void
  ) {
    guard active, !suspended, !handoffTaken,
          preloadedVideos[key] == nil,
          let index = items.firstIndex(where: {
            $0.bvid == item.bvid && $0.cid == item.cid
          }),
          index > currentIndex,
          index <= currentIndex + mediaPreloadAhead else {
      completion()
      return
    }
    let preload = VideoEngine(name: "immersive-preload")
    preload.playerLayer.videoGravity = .resizeAspect
    preload.onReady = { completion() }
    preload.onError = { [weak self, weak preload] _ in
      guard let self = self, let preload = preload else {
        completion()
        return
      }
      if self.preloadedVideos[key]?.engine === preload {
        self.preloadedVideos.removeValue(forKey: key)?.engine.stop()
      }
      completion()
    }
    preload.load(
      url: source.url,
      backup: source.backup,
      backups: source.backups,
      audio: source.audio,
      audioBackup: source.audioBackup,
      audioBackups: source.audioBackups,
      headers: BiliAPI.shared.mediaHeaders,
      autoplay: false,
      muted: true,
      loop: false,
      startAt: resumeSeconds(for: item),
      isPreload: true,
      bitrate: source.bitrate,
      qualityLabel: source.qualityLabel)
    preloadedVideos[key] = PreloadedVideo(engine: preload, source: source)
    trimPreloads()
  }

  private func trimPreloads() {
    guard preloadedVideos.count > mediaPreloadAhead else { return }
    var keep = Set<String>()
    if currentIndex >= 0 {
      for i in (currentIndex + 1)...(currentIndex + mediaPreloadAhead)
      where items.indices.contains(i) {
        keep.insert(feedKey(items[i]))
      }
    }
    let stale = preloadedVideos.keys.filter { !keep.contains($0) }
    for key in stale {
      preloadedVideos.removeValue(forKey: key)?.engine.stop()
    }
  }

  private func releasePreloads() {
    prefetchWork?.cancel()
    prefetchWork = nil
    preloadQueue.removeAll()
    preloadToken += 1
    preloadInFlight = false
    preloadInFlightKey = nil
    for value in preloadedVideos.values {
      value.engine.stop()
    }
    preloadedVideos.removeAll()
  }

  private func takePreload(_ item: VideoItem) -> PreloadedVideo? {
    let key = feedKey(item)
    guard let preload = preloadedVideos.removeValue(forKey: key) else {
      return nil
    }
    BiiBiiAgentTrace.mark("media", "immersive preload hit \(item.bvid)")
    guard let current = preload.engine.player.currentItem,
          current.status != .failed else {
      preload.engine.stop()
      return nil
    }
    return preload
  }

  private func updateMoreIfNeeded() {
    guard !moreRequested, !items.isEmpty else { return }
    if currentIndex >= items.count - 3 {
      moreRequested = true
      onNeedMore?()
    }
  }

  /// Douyin behaviour: when a clip finishes, slide the feed up to the next
  /// video instead of silently looping the same one.
  private func handleVideoEnded() {
    guard active, !suspended, !handoffTaken, !isScrolling,
          !autoAdvance else { return }
    let next = currentIndex + 1
    guard items.indices.contains(next) else {
      // No next page yet: replay this one and ask for more in the background.
      engine.seek(to: 0, resume: true)
      engine.play()
      updateMoreIfNeeded()
      return
    }
    autoAdvance = true
    autoAdvanceToken += 1
    let token = autoAdvanceToken
    scroll.isUserInteractionEnabled = false
    BiiBiiAgentTrace.mark("feed", "auto advance \(currentIndex) -> \(next)")
    let target = CGPoint(x: 0, y: CGFloat(next) * scroll.bounds.height)
    scroll.setContentOffset(target, animated: true)
    // The scroll delegate normally finishes this. The fallback covers an
    // interrupted animation so touches are always restored.
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self] in
      guard let self = self, self.autoAdvance,
            token == self.autoAdvanceToken else { return }
      self.finishAutoAdvance(next)
    }
  }

  private func finishAutoAdvance(_ index: Int) {
    guard autoAdvance else { return }
    autoAdvance = false
    scroll.isUserInteractionEnabled = true
    activate(items.indices.contains(index) ? index : indexForOffset())
  }

  func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
    guard scrollView === scroll, active, !suspended, !handoffTaken else { return }
    // Do not cancel the in-flight preload here: the next page is almost always
    // the swipe destination, and canceling it forced a cold start on every
    // swipe.
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
  }

  func scrollViewDidScroll(_ scrollView: UIScrollView) {
    guard scrollView === scroll else { return }
    let index = indexForOffset()
    if !autoAdvance, index != currentIndex,
       !scrollView.isDragging, !scrollView.isDecelerating {
      activate(index)
    }
    updateMoreIfNeeded()
  }

  func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
    activate(indexForOffset())
  }

  func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
    if autoAdvance {
      finishAutoAdvance(indexForOffset())
    } else {
      activate(indexForOffset())
    }
  }

  func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
    if !decelerate { activate(indexForOffset()) }
  }
}

private final class ImmersivePageView: UIView {
  var onOpen: (() -> Void)?
  var onTogglePlayback: (() -> Void)?
  var onProfile: ((Int64) -> Void)?

  let mediaHost = UIView()
  private let cover = UIImageView()
  private let loading = UIActivityIndicatorView(style: .medium)
  private var loadingShowWork: DispatchWorkItem?
  private let title = UILabel()
  private let playLabel = UILabel()
  private let pauseGlyph = FrostedGlyphView()
  private let rail = ImmersiveRailView()
  private let avatar = UIImageView()
  private let owner = UILabel()
  private let likeLabel = UILabel()
  private let coinLabel = UILabel()
  private let favoriteLabel = UILabel()
  private let likeIcon = UIImageView()
  private let coinIcon = CoinStateView()
  private let favoriteIcon = UIImageView()
  private var likeGroup: UIView?
  private var coinGroup: UIView?
  private var favoriteGroup: UIView?
  private var mid: Int64 = 0
  private var currentBvid = ""
  private var actionAid: Int64 = 0
  private var liked = false
  private var faved = false
  private var userCoins = 0
  private var likeCount: Int64 = 0
  private var coinCount: Int64 = 0
  private var favoriteCount: Int64 = 0
  private var likeRequesting = false
  private var coinRequesting = false
  private var actionStateLoading = false
  private var actionStateLoaded = false
  private var actionRevision = 0
  private var favoriteFolders: [FavoriteFolder] = []

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .black
    clipsToBounds = true

    cover.contentMode = .scaleAspectFit
    cover.clipsToBounds = true
    cover.backgroundColor = .black
    addSubview(cover)
    cover.translatesAutoresizingMaskIntoConstraints = false

    mediaHost.backgroundColor = .clear
    addSubview(mediaHost)
    mediaHost.translatesAutoresizingMaskIntoConstraints = false

    let topShade = ImmersiveGradientView(
      colors: [UIColor.black.withAlphaComponent(0.42).cgColor,
               UIColor.clear.cgColor])
    addSubview(topShade)
    topShade.translatesAutoresizingMaskIntoConstraints = false

    let bottomShade = ImmersiveGradientView(
      colors: [UIColor.clear.cgColor,
               UIColor.black.withAlphaComponent(0.88).cgColor])
    addSubview(bottomShade)
    bottomShade.translatesAutoresizingMaskIntoConstraints = false

    loading.color = .white
    loading.hidesWhenStopped = true
    loading.isHidden = true
    addSubview(loading)
    loading.translatesAutoresizingMaskIntoConstraints = false

    title.font = NativeTheme.font(18, weight: .bold)
    title.textColor = .white
    title.numberOfLines = 2
    title.lineBreakMode = .byTruncatingTail
    title.layer.shadowColor = UIColor.black.cgColor
    title.layer.shadowOpacity = 0.45
    title.layer.shadowRadius = 4
    title.layer.shadowOffset = CGSize(width: 0, height: 1)
    addSubview(title)
    title.translatesAutoresizingMaskIntoConstraints = false

    playLabel.font = NativeTheme.numberFont(11.5)
    playLabel.textColor = UIColor.white.withAlphaComponent(0.9)
    playLabel.layer.shadowColor = UIColor.black.cgColor
    playLabel.layer.shadowOpacity = 0.45
    playLabel.layer.shadowRadius = 4
    playLabel.layer.shadowOffset = CGSize(width: 0, height: 1)
    addSubview(playLabel)
    playLabel.translatesAutoresizingMaskIntoConstraints = false

    rail.translatesAutoresizingMaskIntoConstraints = false
    addSubview(rail)

    pauseGlyph.setSymbol("pause.fill", pointSize: 38)
    pauseGlyph.isHidden = true
    addSubview(pauseGlyph)
    pauseGlyph.translatesAutoresizingMaskIntoConstraints = false

    avatar.contentMode = .scaleAspectFill
    avatar.clipsToBounds = true
    avatar.layer.cornerRadius = 24
    avatar.layer.cornerCurve = .continuous
    avatar.layer.borderWidth = 1.5
    avatar.layer.borderColor = UIColor.white.withAlphaComponent(0.9).cgColor
    avatar.backgroundColor = UIColor.white.withAlphaComponent(0.18)
    avatar.isUserInteractionEnabled = true
    avatar.addGestureRecognizer(
      UITapGestureRecognizer(target: self, action: #selector(avatarTapped)))
    rail.addSubview(avatar)

    owner.font = NativeTheme.font(11.5, weight: .semibold)
    owner.textColor = .white
    owner.textAlignment = .left
    owner.numberOfLines = 1
    owner.lineBreakMode = .byTruncatingTail
    owner.layer.shadowColor = UIColor.black.cgColor
    owner.layer.shadowOpacity = 0.5
    owner.layer.shadowRadius = 3
    owner.layer.shadowOffset = CGSize(width: 0, height: 1)
    addSubview(owner)
    owner.translatesAutoresizingMaskIntoConstraints = false
    owner.isHidden = true

    let like = makeStat(icon: likeIcon, label: likeLabel)
    let coin = makeStat(icon: coinIcon, label: coinLabel, side: 24)
    let favorite = makeStat(icon: favoriteIcon, label: favoriteLabel)
    likeGroup = like
    coinGroup = coin
    favoriteGroup = favorite
    let likeTap = UITapGestureRecognizer(target: self, action: #selector(likeTapped))
    let coinTap = UITapGestureRecognizer(target: self, action: #selector(coinTapped))
    let favTap = UITapGestureRecognizer(target: self, action: #selector(favoriteTapped))
    like.isUserInteractionEnabled = true
    coin.isUserInteractionEnabled = true
    favorite.isUserInteractionEnabled = true
    like.addGestureRecognizer(likeTap)
    coin.addGestureRecognizer(coinTap)
    favorite.addGestureRecognizer(favTap)
    rail.addSubview(like)
    rail.addSubview(coin)
    rail.addSubview(favorite)

    NSLayoutConstraint.activate([
      cover.leadingAnchor.constraint(equalTo: leadingAnchor),
      cover.trailingAnchor.constraint(equalTo: trailingAnchor),
      cover.topAnchor.constraint(equalTo: topAnchor),
      cover.bottomAnchor.constraint(equalTo: bottomAnchor),

      mediaHost.leadingAnchor.constraint(equalTo: leadingAnchor),
      mediaHost.trailingAnchor.constraint(equalTo: trailingAnchor),
      mediaHost.topAnchor.constraint(equalTo: topAnchor),
      mediaHost.bottomAnchor.constraint(equalTo: bottomAnchor),

      topShade.leadingAnchor.constraint(equalTo: leadingAnchor),
      topShade.trailingAnchor.constraint(equalTo: trailingAnchor),
      topShade.topAnchor.constraint(equalTo: topAnchor),
      topShade.heightAnchor.constraint(equalToConstant: 160),

      bottomShade.leadingAnchor.constraint(equalTo: leadingAnchor),
      bottomShade.trailingAnchor.constraint(equalTo: trailingAnchor),
      bottomShade.bottomAnchor.constraint(equalTo: bottomAnchor),
      bottomShade.heightAnchor.constraint(equalToConstant: 360),

      loading.centerXAnchor.constraint(equalTo: centerXAnchor),
      loading.centerYAnchor.constraint(equalTo: centerYAnchor),

      title.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 16),
      title.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -16),
      title.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -146),

      owner.leadingAnchor.constraint(equalTo: title.leadingAnchor),
      owner.trailingAnchor.constraint(
        lessThanOrEqualTo: trailingAnchor, constant: -94),
      owner.bottomAnchor.constraint(equalTo: title.topAnchor, constant: -4),

      playLabel.leadingAnchor.constraint(equalTo: title.leadingAnchor),
      playLabel.trailingAnchor.constraint(lessThanOrEqualTo: title.trailingAnchor),
      playLabel.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -122),

      rail.widthAnchor.constraint(equalToConstant: 52),
      rail.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -4),
      rail.topAnchor.constraint(equalTo: topAnchor),
      rail.bottomAnchor.constraint(equalTo: bottomAnchor),

      pauseGlyph.centerXAnchor.constraint(equalTo: centerXAnchor),
      pauseGlyph.centerYAnchor.constraint(equalTo: centerYAnchor),
      pauseGlyph.widthAnchor.constraint(equalToConstant: 68),
      pauseGlyph.heightAnchor.constraint(equalToConstant: 68),
    ])

    // A single tap must open the player at once. Requiring the double-tap to
    // fail held the haptic and the player handoff for the whole double-tap
    // interval (~0.4s), which is what made the tap feel late.
    let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
    tap.cancelsTouchesInView = false
    mediaHost.addGestureRecognizer(tap)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    guard bounds.height > 1, rail.bounds.height > 1 else { return }
    let centerX = rail.bounds.midX
    let lift = bounds.height * 0.06
    // Spread the rail a little more while keeping the favorite button
    // anchored above the title. Moving only the avatar up increases all
    // three gaps evenly instead of stretching the whole column.
    let spacingBoost = bounds.height * 0.03
    let avatarCenterY = bounds.height * 0.5 - lift - spacingBoost

    var sizes: [CGSize] = []
    for group in [likeGroup, coinGroup, favoriteGroup] {
      guard let group = group else {
        sizes.append(.zero)
        continue
      }
      sizes.append(group.systemLayoutSizeFitting(UIView.layoutFittingCompressedSize))
    }

    // The rail sits above the full-width title instead of covering its right
    // edge. The whole column is lifted together and every element shares the
    // same horizontal center.
    let favoriteCenterY = title.frame.minY - 10 - sizes[2].height / 2 - lift
    let gap = max(0, (favoriteCenterY - avatarCenterY) / 3)

    avatar.frame = CGRect(x: centerX - 24, y: avatarCenterY - 24,
                          width: 48, height: 48)

    let centers = [avatarCenterY + gap, avatarCenterY + gap * 2, favoriteCenterY]
    for (index, group) in [likeGroup, coinGroup, favoriteGroup].enumerated() {
      guard let group = group else { continue }
      let size = sizes[index]
      group.frame = CGRect(x: centerX - size.width / 2,
                           y: centers[index] - size.height / 2,
                           width: size.width, height: size.height)
    }
  }

  func setPaused(_ paused: Bool) {
    pauseGlyph.isHidden = !paused
  }

  func configure(_ item: VideoItem) {
    let changed = currentBvid != item.bvid
    mid = item.mid
    title.text = item.title
    playLabel.text = "\(item.playText) 播放"
    owner.text = item.owner
    owner.isHidden = item.owner.isEmpty
    if changed {
      currentBvid = item.bvid
      actionAid = item.aid
      liked = false
      faved = false
      userCoins = 0
      likeCount = item.like
      coinCount = item.coin
      favoriteCount = item.favorite
      favoriteFolders = []
      actionStateLoaded = false
      actionStateLoading = false
      actionRevision += 1
      likeRequesting = false
      coinRequesting = false
    } else if !actionStateLoaded {
      likeCount = item.like
      coinCount = item.coin
      favoriteCount = item.favorite
    }
    updateActionUI()
    cover.image = nil
    if !item.pic.isEmpty {
      ImageLoader.shared.load(item.pic, into: cover, placeholder: nil,
                              maxPixelSize: 1200)
    }
    avatar.image = nil
    if !item.ownerFace.isEmpty {
      ImageLoader.shared.load(item.ownerFace, into: avatar, placeholder: nil,
                              maxPixelSize: 120)
    }
  }

  func showLoading() {
    loadingShowWork?.cancel()
    loadingShowWork = nil
    loading.isHidden = false
    loading.startAnimating()
    bringSubviewToFront(loading)
  }

  func hideLoading() {
    loadingShowWork?.cancel()
    loadingShowWork = nil
    loading.stopAnimating()
    loading.isHidden = true
  }

  /// Playback began before the one-second mark: never flash the spinner.
  func cancelPendingLoading() {
    loadingShowWork?.cancel()
    loadingShowWork = nil
  }

  private func makeStat(icon: UIView, label: UILabel,
                        side: CGFloat = 30) -> UIView {
    if let image = icon as? UIImageView {
      image.contentMode = .scaleAspectFit
    }
    icon.layer.shadowColor = UIColor.black.cgColor
    icon.layer.shadowOpacity = 0.45
    icon.layer.shadowRadius = 3
    icon.layer.shadowOffset = CGSize(width: 0, height: 1)
    icon.widthAnchor.constraint(equalToConstant: side).isActive = true
    icon.heightAnchor.constraint(equalToConstant: side).isActive = true

    label.font = NativeTheme.numberFont(11.5)
    label.textColor = .white
    label.textAlignment = .center
    label.layer.shadowColor = UIColor.black.cgColor
    label.layer.shadowOpacity = 0.45
    label.layer.shadowRadius = 3
    label.layer.shadowOffset = CGSize(width: 0, height: 1)

    let group = UIStackView(arrangedSubviews: [icon, label])
    group.axis = .vertical
    group.alignment = .center
    group.spacing = 3
    return group
  }

  func prepareActions() {
    loadActionStateIfNeeded()
  }

  private func loadActionStateIfNeeded() {
    guard !actionStateLoaded, !actionStateLoading,
          !currentBvid.isEmpty else { return }
    actionStateLoading = true
    let bvid = currentBvid
    let revision = actionRevision
    BiliAPI.shared.videoInfo(bvid) { [weak self] result in
      guard let self = self else { return }
      self.actionStateLoading = false
      guard self.currentBvid == bvid,
            self.actionRevision == revision,
            case .success(let info) = result else { return }
      let resolvedAid = biibiagentInt64(info["aid"])
      if resolvedAid > 0 {
        self.actionAid = resolvedAid
      }
      if let stat = info["stat"] as? [String: Any] {
        self.likeCount = biibiagentInt64(stat["like"])
        self.favoriteCount = biibiagentInt64(stat["favorite"])
        self.coinCount = biibiagentInt64(stat["coin"])
      }
      self.liked = biibiagentBool(info["liked"])
      self.faved = biibiagentBool(info["faved"])
      self.userCoins = max(0, min(2, biibiagentInt(info["coined"])))
      if let rows = info["favoriteFolders"] as? [[String: Any]] {
        self.favoriteFolders = rows.map { row in
          FavoriteFolder(id: biibiagentInt64(row["id"]),
                         title: biibiagentString(row["title"]),
                         count: biibiagentInt(row["count"]),
                         faved: biibiagentBool(row["faved"]))
        }
        if self.favoriteFolders.contains(where: { $0.faved }) {
          self.faved = true
        }
      }
      self.actionStateLoaded = true
      self.updateActionUI()
    }
  }

  private func updateActionUI(animatedCoin: Bool = false) {
    let config = UIImage.SymbolConfiguration(pointSize: 22, weight: .semibold)
    likeIcon.image = UIImage(
      systemName: liked ? "hand.thumbsup.fill" : "hand.thumbsup",
      withConfiguration: config)
    likeIcon.tintColor = liked
      ? NativeTheme.likePastelActive : NativeTheme.likePastel
    likeLabel.text = biibiagentCount(likeCount)

    coinIcon.setCoins(userCoins, animated: animatedCoin)
    coinLabel.text = biibiagentCount(coinCount)

    favoriteIcon.image = UIImage(
      systemName: faved ? "star.fill" : "star",
      withConfiguration: config)
    favoriteIcon.tintColor = faved
      ? NativeTheme.favoritePastelActive : NativeTheme.favoritePastel
    favoriteLabel.text = biibiagentCount(favoriteCount)
  }

  private var hostViewController: UIViewController? {
    var view: UIView? = self
    while let current = view {
      if let controller = current.next as? UIViewController {
        return controller
      }
      view = current.superview
    }
    return nil
  }

  private func withActionAid(_ completion: @escaping (Int64) -> Void) {
    if actionAid > 0 {
      completion(actionAid)
      return
    }
    let bvid = currentBvid
    guard !bvid.isEmpty else { return }
    BiliAPI.shared.videoInfo(bvid) { [weak self] result in
      guard let self = self, self.currentBvid == bvid,
            case .success(let info) = result else { return }
      let aid = biibiagentInt64(info["aid"])
      if aid > 0 {
        self.actionAid = aid
        completion(aid)
      }
    }
  }

  private func invalidateInfoCache() {
    BiliAPI.shared.invalidateVideoInfo(aid: actionAid, bvid: currentBvid)
  }

  @objc private func likeTapped() {
    guard !likeRequesting else { return }
    withActionAid { [weak self] aid in
      guard let self = self, aid > 0 else { return }
      let next = !self.liked
      self.likeRequesting = true
      BiliAPI.shared.like(aid: aid, on: next) { [weak self] ok in
        guard let self = self else { return }
        self.likeRequesting = false
        guard ok else { return }
        self.liked = next
        self.likeCount = max(0, self.likeCount + (next ? 1 : -1))
        self.actionRevision += 1
        self.updateActionUI()
        self.animateLike(next)
        self.invalidateInfoCache()
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
      }
    }
  }

  @objc private func coinTapped() {
    guard !coinRequesting else { return }
    if userCoins >= 2 {
      UINotificationFeedbackGenerator().notificationOccurred(.warning)
      shake(coinIcon)
      return
    }
    withActionAid { [weak self] aid in
      guard let self = self, aid > 0 else { return }
      self.coinRequesting = true
      BiliAPI.shared.coin(aid: aid, count: 1, likeAlso: false) { [weak self] ok in
        guard let self = self else { return }
        self.coinRequesting = false
        guard ok else { return }
        self.userCoins = min(2, self.userCoins + 1)
        self.coinCount += 1
        self.actionRevision += 1
        self.updateActionUI(animatedCoin: true)
        self.playCoinAnimation()
        self.invalidateInfoCache()
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
      }
    }
  }

  @objc private func favoriteTapped() {
    withActionAid { [weak self] aid in
      guard let self = self, aid > 0,
            let host = self.hostViewController else { return }
      let sheet = FavoriteFolderSheetViewController()
      sheet.aid = aid
      sheet.initialFolders = self.favoriteFolders
      sheet.modalPresentationStyle = .overFullScreen
      sheet.onToggle = { [weak self] folder, on, done in
        guard let self = self else { done(false); return }
        BiliAPI.shared.favorite(aid: aid, folderId: folder.id, on: on) {
          [weak self] ok in
          guard let self = self else { done(ok); return }
          if ok {
            let wasFaved = self.faved
            self.applyFolder(folder, faved: on)
            self.faved = self.favoriteFolders.contains { $0.faved }
            if self.faved != wasFaved {
              self.favoriteCount = max(
                0, self.favoriteCount + (self.faved ? 1 : -1))
            }
            self.actionRevision += 1
            self.updateActionUI()
            self.animateFavorite()
            self.invalidateInfoCache()
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
          }
          done(ok)
        }
      }
      host.present(sheet, animated: false)
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  private func applyFolder(_ folder: FavoriteFolder, faved: Bool) {
    if let index = favoriteFolders.firstIndex(where: { $0.id == folder.id }) {
      favoriteFolders[index].faved = faved
      favoriteFolders[index].count = max(
        0, favoriteFolders[index].count + (faved ? 1 : -1))
    } else {
      var created = folder
      created.faved = faved
      if faved { created.count = max(1, created.count) }
      favoriteFolders.append(created)
    }
  }

  private func animateLike(_ on: Bool) {
    likeIcon.layer.removeAllAnimations()
    let bounce = CASpringAnimation(keyPath: "transform.scale")
    bounce.fromValue = on ? 0.7 : 1.18
    bounce.toValue = 1.0
    bounce.mass = 0.5
    bounce.stiffness = 320
    bounce.damping = 12
    bounce.duration = bounce.settlingDuration
    likeIcon.layer.add(bounce, forKey: "likeBounce")
    if on {
      let iconRect = likeIcon.convert(likeIcon.bounds, to: self)
      let side = max(24, min(iconRect.width, iconRect.height) + 6)
      let ring = UIView(frame: CGRect(
        x: iconRect.midX - side / 2, y: iconRect.midY - side / 2,
        width: side, height: side))
      ring.backgroundColor = .clear
      ring.isUserInteractionEnabled = false
      ring.layer.cornerRadius = side / 2
      ring.layer.borderWidth = 1.5
      ring.layer.borderColor = NativeTheme.likePastelActive.cgColor
      addSubview(ring)
      UIView.animate(withDuration: 0.42, animations: {
        ring.transform = CGAffineTransform(scaleX: 1.9, y: 1.9)
        ring.alpha = 0
      }, completion: { _ in ring.removeFromSuperview() })
    }
  }

  private func playCoinAnimation() {
    coinLabel.layer.removeAllAnimations()
    let pop = CASpringAnimation(keyPath: "transform.scale")
    pop.fromValue = 0.72
    pop.toValue = 1.0
    pop.mass = 0.4
    pop.stiffness = 420
    pop.damping = 14
    pop.duration = pop.settlingDuration
    coinLabel.layer.add(pop, forKey: "coinValuePop")
  }

  private func animateFavorite() {
    favoriteIcon.layer.removeAllAnimations()
    let bounce = CASpringAnimation(keyPath: "transform.scale")
    bounce.fromValue = 0.72
    bounce.toValue = 1.0
    bounce.mass = 0.5
    bounce.stiffness = 300
    bounce.damping = 11
    bounce.duration = bounce.settlingDuration
    favoriteIcon.layer.add(bounce, forKey: "favoriteBounce")
  }

  private func shake(_ view: UIView) {
    let shake = CAKeyframeAnimation(keyPath: "transform.translation.x")
    shake.values = [0, -4, 4, -3, 3, 0]
    shake.duration = 0.25
    view.layer.add(shake, forKey: "limitShake")
  }

  @objc private func tapped() {
    // Deliver the haptic before constructing the player. Doing the handoff
    // and the player's viewDidLoad synchronously here blocks the main thread
    // long enough that the vibration used to arrive after the wait.
    Haptics.tap()
    DispatchQueue.main.async { [weak self] in
      self?.onOpen?()
    }
  }

  @objc private func avatarTapped() {
    guard mid > 0 else { return }
    onProfile?(mid)
  }
}

private final class ImmersiveRailView: UIView {
  /// The rail spans the full page height for exact placement, but only its
  /// buttons may take touches; taps on the empty column must reach the video.
  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
    let hit = super.hitTest(point, with: event)
    return hit === self ? nil : hit
  }
}

private final class ImmersiveGradientView: UIView {
  override class var layerClass: AnyClass { CAGradientLayer.self }

  init(colors: [CGColor]) {
    super.init(frame: .zero)
    isUserInteractionEnabled = false
    guard let gradient = layer as? CAGradientLayer else { return }
    gradient.colors = colors as [Any]
    gradient.startPoint = CGPoint(x: 0.5, y: 0)
    gradient.endPoint = CGPoint(x: 0.5, y: 1)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }
}

// MARK: - Tutorial

extension ImmersiveFeedView {
  func tutorialSteps() -> [TutorialStep] {
    guard pages.indices.contains(currentIndex) else { return [] }
    let page = pages[currentIndex]
    var steps: [TutorialStep] = []
    steps.append(TutorialStep(
      title: "切换视频",
      message: "在画面上向上滑看下一条，向下滑回上一条。",
      gesture: .swipeVertical,
      target: { [weak page] in page?.tutorialMediaRect() }))
    steps.append(TutorialStep(
      title: "打开详情",
      message: "轻点画面进入视频详情和评论；视频会接着当前进度播放。",
      gesture: .tap,
      target: { [weak page] in page?.tutorialMediaRect() }))
    steps.append(TutorialStep(
      title: "播放 / 暂停",
      message: "双击画面播放或暂停，不会打开详情页。",
      gesture: .doubleTap,
      target: { [weak page] in page?.tutorialMediaRect() }))
    steps.append(TutorialStep(
      title: "右侧互动",
      message: "右侧可以点赞、投币、收藏；点 UP 主头像进入主页。",
      gesture: .tap,
      target: { [weak page] in page?.tutorialRailRect() }))
    return steps
  }
}

extension ImmersivePageView {
  func tutorialMediaRect() -> CGRect? {
    return mediaHost.convert(mediaHost.bounds, to: nil)
  }

  func tutorialRailRect() -> CGRect? {
    return rail.convert(rail.bounds, to: nil)
  }
}
