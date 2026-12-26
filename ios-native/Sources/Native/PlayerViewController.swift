import AVKit
import MediaPlayer
import UIKit

final class PlayerViewController: UIViewController, UIGestureRecognizerDelegate {
  private enum LandscapeVerticalControl {
    case none
    case brightness
    case volume
  }

  var item: VideoItem
  var onClose: (() -> Void)?
  var onImmersiveReturn: ((VideoEngine, Int64) -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onMinimize: (() -> Void)?
  var onExpand: (() -> Void)?
  private(set) var isMiniWindow = false
  private(set) var isSystemPip = false

  private var engine = VideoEngine(name: "player")
  private lazy var playerView = PlayerLayerView(playerLayer: engine.playerLayer)
  private let speedFeedback = UIImpactFeedbackGenerator(style: .medium)
  private let backdrop = UIImageView()
  private let backdropHost = UIView()
  private let backdropVideo = UIView()
  private let loadingView = VideoLoadingView()
  private let danmakuErrorView = VideoLoadingView()
  private lazy var backdropLayer: AVPlayerLayer = {
    let layer = AVPlayerLayer(player: engine.player)
    layer.videoGravity = .resizeAspectFill
    return layer
  }()
  private let backdropBlur = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterialDark))
  private let backdropDim = UIView()
  private let videoContainer = UIView()
  private let poster = UIImageView()
  private let pausedVeil = UIView()
  private let pausedGradient = CAGradientLayer()
  private let dim = UIView()
  private let topBar = UIView()
  private let backButton = UIButton(type: .system)
  private let titleLabel = UILabel()
  private let playButton = UIButton(type: .custom)
  private let playGlyph = FrostedGlyphView()
  private let bottomPanel = UIView()
  private let bottomBlur = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterialDark))
  private let bottomTint = UIView()
  private let ownerLabel = UILabel()
  private let ownerButton = UIButton(type: .system)
  private let wheel = ProgressWheel()
  private let grid = GridProgressBar()
  private let seekBubble = FrostedSeekBubble()
  private let qualityLabel = UILabel()
  private let speedLabel = UILabel()
  private let commentsButton = UIButton(type: .system)
  private let likeButton = UIButton(type: .system)
  private let coinButton = UIButton(type: .system)
  private let favButton = UIButton(type: .system)
  private let followButton = UIButton(type: .system)
  private var following = false
  private let danmakuToggle = UIButton(type: .system)
  private let danmakuSend = UIButton(type: .system)
  private let danmakuOverlay = DanmakuOverlayView()
  private var danmakuAlertCid: Int64 = 0
  private var danmakuAlertAt: CFTimeInterval = 0
  private weak var danmakuAlert: UIAlertController?
  private var cidResolveInFlight = false
  private var cidResolveWork: DispatchWorkItem?
  private var missingCidReported = false
  private let danmakuLogPanel = UIView()
  private let danmakuLogText = UILabel()
  private let danmakuLogClose = UIButton(type: .system)
  private var danmakuLogLines: [String] = []
  private var danmakuLogStartAt: CFTimeInterval = 0
  private var danmakuLogHidden = false
  /// The danmaku diagnostics panel is a device-debug aid. Keep the status in
  /// the trace log, but do not draw it over the video.
  private let showsDanmakuLog = false
  private let liveChat = LiveChatView()
  private let liveSocket = LiveChatSocket()
  private var liveMessages: [LiveMessage] = []
  private var activeObserver: NSObjectProtocol?
  private var backgroundWatchObserver: NSObjectProtocol?
  private var lastProgressSave: CFTimeInterval = 0
  private var lastHistoryReport: CFTimeInterval = 0
  private var mediaLoadActive = false
  private var videoFrameReady = false
  private var initialSeekPending = false
  private var sourceFrame: CGRect = .zero
  private var panStartFrame: CGRect = .zero
  private var isScrubbing = false
  private var wasPlayingBeforeScrub = false
  private var scrubGeneration = 0
  private var scrubLoadingShown = false
  private var danmakuHoldWork: DispatchWorkItem?
  private var panProgress: CGFloat = 0
  private var closing = false
  private var currentQuality = ThemeManager.shared.quality
  private var availableQualities: [Int] = []
  private var userPaused = false
  private var lastAppliedPlaying = false
  private var loadToken = 0
  private var loadFeedbackTimer: Timer?
  private var firstFrameAt: CFTimeInterval?
  private var resolutionRetryUsed = false
  private var mediaRefreshCount = 0
  private var started = false
  private var speedIndex = 0
  private var closeSwipe = false
  private var horizontalCloseActive = false
  private var horizontalCloseProgress: CGFloat = 0
  private var horizontalSlideRight = false
  private var horizontalSlideLeft = false
  private var immersiveCloseStartFrame = CGRect.zero
  private var landscapeDrag = false
  private var landscapeControl: LandscapeVerticalControl = .none
  private var landscapeAdjusting = false
  private var landscapeStartValue: Float = 0
  private let volumeView = MPVolumeView()
  private var volumeSlider: UISlider?
  private var progressLink: CADisplayLink?
  private var contentClosePan: UIPanGestureRecognizer?
  private var contentCloseStartX: CGFloat = 0
  private var contentInteractionBeforeClose = true
  private var scrubPan: UIPanGestureRecognizer?
  private var scrubStartRatio: Double = 0
  private var scrubLastSeek: CFTimeInterval = 0
  private var longPressRecognizer: UILongPressGestureRecognizer?
  private var previewHandoff: PreviewHandoff?
  private var upgradeEngine: VideoEngine?
  private var upgradeView: PlayerLayerView?
  private var upgradePending = false
  private var upgradeAdopted = false
  private var pendingUpgradeLabel = ""
  private var pendingUpgradeSource: PlaySource?
  private var pendingFastUpgradeQn = 0
  private var handoffLowReady = true
  private var pendingHandoffStart: Double?
  private var upgradeGeneration = 0
  private var portraitUpDrag = false
  private var portraitRestoreDrag = false
  private var portraitDownClose = false
  private var portraitDragActive = false
  private var portraitSettling = false
  private var portraitShrinking = false
  private var openingTransition = false
  private var openingTimer: Timer?
  private var openingFrom: CGRect = .zero
  private var openingTo: CGRect = .zero
  private var openingStartedAt: CFTimeInterval = 0
  private var backdropCollapsed = false
  var pendingStartSeconds: Double = 0
  private var portraitTransition: CGFloat = 1
  private var portraitStageIsTop = true
  private var portraitSettleToken = 0
  private var portraitDragBase: CGFloat = 1
  private var miniDragStartFrame = CGRect.zero
  private var miniDragTargetFrame = CGRect.zero
  private var miniDragProgress: CGFloat = 0
  private var miniSavedTransition: CGFloat = 0
  private var miniSavedTop = true
  private var miniSavedAlphas: [CGFloat] = []
  private var forcePageStart = false
  private let miniCloseButton = UIButton(type: .system)
  private var contentReady = false
  private var suppressContentBuild = false
  private var panDirectionDecided = false
  private var contentController: PlayerContentViewController?
  private var isLandscapePlayer = false
  private var loopMode = PlaybackLoopMode.stored
  private var loopQueue: [VideoItem] = []
  private var loopIndex = 0
  private var loadingNextLoop = false
  private var advancingLoop = false
  private var controlsVisible = true
  private let panelSlideDistance: CGFloat = 28
  private let playerPanelHeight: CGFloat = 100
  private let focusedPanelLift: CGFloat = 60
  private let portraitPanelWidthRatio: CGFloat = 0.9
  private let landscapePanelWidthRatio: CGFloat = 0.5
  private let panelShowDuration: TimeInterval = 0.26
  private let panelHideDuration: TimeInterval = 0.28
  private let panelHideScale: Double = 1

  init(item: VideoItem, sourceView: UIView?, preview: PreviewHandoff? = nil) {
    self.item = item
    self.previewHandoff = preview
    if let adopted = preview?.engine {
      self.engine = adopted
    }
    super.init(nibName: nil, bundle: nil)
    modalPresentationStyle = .overFullScreen
    if let sourceView = sourceView, let window = sourceView.window {
      sourceFrame = sourceView.convert(sourceView.bounds, to: window)
    }
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override var supportedInterfaceOrientations: UIInterfaceOrientationMask {
    return .allButUpsideDown
  }

  override var prefersStatusBarHidden: Bool { false }
  override var preferredStatusBarStyle: UIStatusBarStyle {
    return .lightContent
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .clear
    view.clipsToBounds = true

    backdropHost.backgroundColor = .clear
    view.addSubview(backdropHost)

    backdrop.contentMode = .scaleAspectFill
    backdrop.clipsToBounds = true
    backdrop.backgroundColor = .clear
    ImageLoader.shared.load(item.pic, into: backdrop)
    backdropHost.addSubview(backdrop)

    backdropVideo.backgroundColor = .clear
    backdropVideo.alpha = 0
    backdropVideo.isUserInteractionEnabled = false
    backdropVideo.layer.addSublayer(backdropLayer)
    backdropHost.addSubview(backdropVideo)

    backdropBlur.isUserInteractionEnabled = false
    backdropHost.addSubview(backdropBlur)

    backdropDim.backgroundColor = UIColor.black.withAlphaComponent(0.42)
    backdropDim.isUserInteractionEnabled = false
    backdropHost.addSubview(backdropDim)

    videoContainer.backgroundColor = .clear
    videoContainer.clipsToBounds = true
    view.addSubview(videoContainer)

    poster.contentMode = .scaleAspectFit
    poster.clipsToBounds = true
    poster.backgroundColor = .clear
    ImageLoader.shared.load(item.pic, into: poster)
    videoContainer.addSubview(poster)

    playerView.backgroundColor = .clear
    videoContainer.addSubview(playerView)

    let upgrade = VideoEngine(name: "upgrade")
    let upgradeLayer = PlayerLayerView(playerLayer: upgrade.playerLayer)
    upgradeLayer.backgroundColor = .clear
    upgradeLayer.alpha = 0
    upgradeLayer.isUserInteractionEnabled = false
    videoContainer.addSubview(upgradeLayer)
    upgradeEngine = upgrade
    upgradeView = upgradeLayer
    upgrade.onReady = { [weak self] in self?.attemptUpgradeSwap() }
    upgrade.onTime = { [weak self] seconds, duration in
      guard let self = self, self.engine === self.upgradeEngine else { return }
      self.applyPlaybackTime(seconds: seconds, duration: duration)
    }
    upgrade.onPlaying = { [weak self] playing in
      guard let self = self, self.engine === self.upgradeEngine else { return }
      self.applyPlaying(playing)
    }
    upgrade.onError = { [weak self] message in
      guard let self = self, self.engine === self.upgradeEngine else { return }
      BiiBiiAgentTrace.mark("player", "upgrade failed \(message)")
    }
    upgrade.onPipClose = { [weak self] in self?.closeFromPip() }
    upgrade.onPipRestore = { [weak self] in
      self?.closing = false
      self?.videoContainer.isHidden = false
    }

    pausedVeil.isUserInteractionEnabled = false
    pausedVeil.isHidden = true

    loadingView.translatesAutoresizingMaskIntoConstraints = false
    videoContainer.addSubview(loadingView)
    loadingView.onRetry = { [weak self] in self?.retryPlayback() }
    NSLayoutConstraint.activate([
      loadingView.centerXAnchor.constraint(equalTo: videoContainer.centerXAnchor),
      loadingView.centerYAnchor.constraint(equalTo: videoContainer.centerYAnchor),
    ])

    danmakuErrorView.translatesAutoresizingMaskIntoConstraints = false
    danmakuErrorView.isHidden = true
    videoContainer.addSubview(danmakuErrorView)
    danmakuErrorView.onRetry = { [weak self] in self?.retryDanmaku() }
    NSLayoutConstraint.activate([
      danmakuErrorView.centerXAnchor.constraint(equalTo: videoContainer.centerXAnchor),
      danmakuErrorView.bottomAnchor.constraint(
        equalTo: videoContainer.bottomAnchor, constant: -72),
    ])
    danmakuOverlay.onStatusError = { [weak self] message in
      guard let self = self else { return }
      self.danmakuErrorView.showError(message)
      self.videoContainer.bringSubviewToFront(self.danmakuErrorView)
      self.presentDanmakuError(message)
    }
    danmakuOverlay.onStatusRecover = { [weak self] in
      self?.danmakuErrorView.hide()
      self?.dismissDanmakuAlert()
    }
    danmakuOverlay.onStatusEmpty = { [weak self] in
      guard let self = self else { return }
      self.danmakuErrorView.hide()
      self.dismissDanmakuAlert()
    }
    danmakuOverlay.errorEligible = { [weak self] in
      guard let self = self else { return false }
      return !self.isMiniWindow && !self.isSystemPip && self.engine.isPlaying
    }

    dim.backgroundColor = UIColor.black.withAlphaComponent(0.18)
    dim.isUserInteractionEnabled = false
    view.addSubview(dim)

    topBar.backgroundColor = .clear
    topBar.isHidden = true
    topBar.isUserInteractionEnabled = false
    view.addSubview(topBar)

    backButton.setImage(UIImage(systemName: "chevron.left"), for: .normal)
    backButton.tintColor = .white
    backButton.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)
    topBar.addSubview(backButton)

    titleLabel.text = item.title
    titleLabel.font = NativeTheme.titleFont(15)
    titleLabel.textColor = .white
    titleLabel.numberOfLines = 1
    titleLabel.lineBreakMode = .byTruncatingTail
    topBar.addSubview(titleLabel)

    followButton.setTitle("关注", for: .normal)
    followButton.setTitleColor(.white, for: .normal)
    followButton.titleLabel?.font = NativeTheme.bodyFont(12)
    followButton.backgroundColor = UIColor.white.withAlphaComponent(0.18)
    followButton.layer.cornerRadius = NativeTheme.cornerRadius
    followButton.layer.cornerCurve = .continuous
    followButton.addTarget(self, action: #selector(followTapped), for: .touchUpInside)
    topBar.addSubview(followButton)

    playButton.backgroundColor = .clear
    playButton.adjustsImageWhenHighlighted = false
    playButton.isUserInteractionEnabled = false
    playGlyph.isUserInteractionEnabled = false
    playGlyph.setSymbol("play.fill", pointSize: 38)
    playButton.addSubview(playGlyph)
    playGlyph.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      playGlyph.leadingAnchor.constraint(equalTo: playButton.leadingAnchor),
      playGlyph.trailingAnchor.constraint(equalTo: playButton.trailingAnchor),
      playGlyph.topAnchor.constraint(equalTo: playButton.topAnchor),
      playGlyph.bottomAnchor.constraint(equalTo: playButton.bottomAnchor),
    ])
    view.addSubview(playButton)

    bottomPanel.layer.cornerRadius = 8
    bottomPanel.layer.cornerCurve = .continuous
    bottomPanel.clipsToBounds = true
    bottomPanel.layer.borderWidth = 1
    view.addSubview(bottomPanel)

    seekBubble.isHidden = true
    view.addSubview(seekBubble)

    bottomBlur.translatesAutoresizingMaskIntoConstraints = false
    bottomBlur.isUserInteractionEnabled = false
    bottomBlur.alpha = 1
    bottomPanel.addSubview(bottomBlur)
    applyPlayerChrome()
    NSLayoutConstraint.activate([
      bottomBlur.leadingAnchor.constraint(equalTo: bottomPanel.leadingAnchor),
      bottomBlur.trailingAnchor.constraint(equalTo: bottomPanel.trailingAnchor),
      bottomBlur.topAnchor.constraint(equalTo: bottomPanel.topAnchor),
      bottomBlur.bottomAnchor.constraint(equalTo: bottomPanel.bottomAnchor),
    ])

    bottomTint.isUserInteractionEnabled = false
    bottomPanel.addSubview(bottomTint)
    bottomTint.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      bottomTint.leadingAnchor.constraint(equalTo: bottomPanel.leadingAnchor),
      bottomTint.trailingAnchor.constraint(equalTo: bottomPanel.trailingAnchor),
      bottomTint.topAnchor.constraint(equalTo: bottomPanel.topAnchor),
      bottomTint.bottomAnchor.constraint(equalTo: bottomPanel.bottomAnchor),
    ])

    let content = bottomPanel
    ownerLabel.text = item.owner
    ownerLabel.font = NativeTheme.bodyFont(13)
    ownerLabel.textColor = .white
    ownerLabel.numberOfLines = 1
    content.addSubview(ownerLabel)

    ownerButton.setTitle("UP 主页", for: .normal)
    ownerButton.setTitleColor(UIColor.white.withAlphaComponent(0.66), for: .normal)
    ownerButton.titleLabel?.font = NativeTheme.bodyFont(11)
    ownerButton.addTarget(self, action: #selector(openProfile), for: .touchUpInside)
    content.addSubview(ownerButton)

    wheel.onScrub = { [weak self] ratio, finished in
      guard let self = self else { return }
      self.showControls()
      self.scrub(ratio: ratio, finished: finished)
    }
    content.addSubview(wheel)

    grid.onScrub = { [weak self] ratio, finished in
      guard let self = self else { return }
      self.showControls()
      self.scrub(ratio: ratio, finished: finished)
    }
    content.addSubview(grid)

    qualityLabel.font = NativeTheme.numberFont(10)
    qualityLabel.textColor = UIColor.white.withAlphaComponent(0.70)
    qualityLabel.textAlignment = .right
    qualityLabel.text = "720P"
    qualityLabel.isUserInteractionEnabled = true
    qualityLabel.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(cycleQuality)))
    content.addSubview(qualityLabel)

    speedLabel.font = NativeTheme.numberFont(10)
    speedLabel.textColor = UIColor.white.withAlphaComponent(0.70)
    speedLabel.textAlignment = .right
    speedLabel.text = "1.0x"
    speedLabel.isUserInteractionEnabled = true
    speedLabel.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(cycleSpeed)))
    content.addSubview(speedLabel)

    danmakuToggle.setTitle("弹", for: .normal)
    danmakuToggle.setTitleColor(.white, for: .normal)
    danmakuToggle.titleLabel?.font = NativeTheme.numberFont(11)
    danmakuToggle.addTarget(self, action: #selector(toggleDanmaku), for: .touchUpInside)
    topBar.addSubview(danmakuToggle)

    danmakuSend.setTitle("＋弹", for: .normal)
    danmakuSend.setTitleColor(.white, for: .normal)
    danmakuSend.titleLabel?.font = NativeTheme.numberFont(10)
    danmakuSend.addTarget(self, action: #selector(sendDanmakuTapped), for: .touchUpInside)
    topBar.addSubview(danmakuSend)

    commentsButton.setImage(UIImage(systemName: "text.bubble"), for: .normal)
    commentsButton.tintColor = .white
    commentsButton.addTarget(self, action: #selector(openComments), for: .touchUpInside)
    content.addSubview(commentsButton)

    likeButton.setImage(UIImage(systemName: "hand.thumbsup"), for: .normal)
    likeButton.tintColor = .white
    likeButton.addTarget(self, action: #selector(like), for: .touchUpInside)
    content.addSubview(likeButton)

    coinButton.setImage(UIImage(systemName: "circle.grid.2x1"), for: .normal)
    coinButton.tintColor = .white
    coinButton.addTarget(self, action: #selector(coin), for: .touchUpInside)
    content.addSubview(coinButton)

    favButton.setImage(UIImage(systemName: "star"), for: .normal)
    favButton.tintColor = .white
    favButton.addTarget(self, action: #selector(favorite), for: .touchUpInside)
    content.addSubview(favButton)

    danmakuOverlay.backgroundColor = .clear
    danmakuOverlay.isUserInteractionEnabled = false
    danmakuOverlay.onTrace = { [weak self] message in
      self?.appendDanmakuLog(message)
    }
    view.addSubview(danmakuOverlay)
    configureDanmakuLogPanel()

    liveChat.isHidden = true
    videoContainer.addSubview(liveChat)
    liveChat.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      liveChat.leadingAnchor.constraint(equalTo: videoContainer.leadingAnchor, constant: 14),
      liveChat.widthAnchor.constraint(equalTo: videoContainer.widthAnchor, multiplier: 0.72),
      liveChat.bottomAnchor.constraint(equalTo: videoContainer.bottomAnchor, constant: -190),
      liveChat.heightAnchor.constraint(equalToConstant: 150),
    ])

    volumeView.frame = CGRect(x: -60, y: -60, width: 40, height: 40)
    volumeView.alpha = 0.01
    volumeView.showsRouteButton = false
    view.addSubview(volumeView)
    volumeView.layoutIfNeeded()
    volumeSlider = findVolumeSlider(in: volumeView)

    [backButton, titleLabel, playButton, ownerLabel, ownerButton, wheel, grid,
     qualityLabel, speedLabel, commentsButton, likeButton, coinButton, favButton,
     followButton, danmakuToggle, danmakuSend].forEach {
      $0.translatesAutoresizingMaskIntoConstraints = false
    }

    NSLayoutConstraint.activate([
      backButton.leadingAnchor.constraint(equalTo: topBar.leadingAnchor, constant: 8),
      backButton.topAnchor.constraint(equalTo: topBar.topAnchor, constant: 4),
      backButton.widthAnchor.constraint(equalToConstant: 44),
      backButton.heightAnchor.constraint(equalToConstant: 44),

      titleLabel.leadingAnchor.constraint(equalTo: backButton.trailingAnchor, constant: 4),
      titleLabel.trailingAnchor.constraint(equalTo: danmakuSend.leadingAnchor, constant: -4),
      titleLabel.centerYAnchor.constraint(equalTo: backButton.centerYAnchor),

      followButton.trailingAnchor.constraint(equalTo: topBar.trailingAnchor, constant: -12),
      followButton.centerYAnchor.constraint(equalTo: backButton.centerYAnchor),
      followButton.widthAnchor.constraint(equalToConstant: 54),
      followButton.heightAnchor.constraint(equalToConstant: 30),

      danmakuToggle.trailingAnchor.constraint(equalTo: followButton.leadingAnchor, constant: -8),
      danmakuToggle.centerYAnchor.constraint(equalTo: backButton.centerYAnchor),
      danmakuToggle.widthAnchor.constraint(equalToConstant: 28),
      danmakuToggle.heightAnchor.constraint(equalToConstant: 30),

      danmakuSend.trailingAnchor.constraint(equalTo: danmakuToggle.leadingAnchor, constant: -2),
      danmakuSend.centerYAnchor.constraint(equalTo: backButton.centerYAnchor),
      danmakuSend.widthAnchor.constraint(equalToConstant: 34),
      danmakuSend.heightAnchor.constraint(equalToConstant: 30),

      playButton.widthAnchor.constraint(equalToConstant: 68),
      playButton.heightAnchor.constraint(equalToConstant: 68),
      playButton.centerXAnchor.constraint(equalTo: videoContainer.centerXAnchor),
      playButton.centerYAnchor.constraint(equalTo: videoContainer.centerYAnchor),

      ownerLabel.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: 16),
      ownerLabel.topAnchor.constraint(equalTo: content.topAnchor, constant: 12),
      ownerLabel.trailingAnchor.constraint(lessThanOrEqualTo: ownerButton.leadingAnchor, constant: -8),

      ownerButton.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -14),
      ownerButton.centerYAnchor.constraint(equalTo: ownerLabel.centerYAnchor),

      wheel.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: 6),
      wheel.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -6),
      wheel.topAnchor.constraint(equalTo: content.topAnchor, constant: 38),
      wheel.bottomAnchor.constraint(equalTo: content.bottomAnchor, constant: -6),

      grid.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: 6),
      grid.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -6),
      grid.topAnchor.constraint(equalTo: content.topAnchor, constant: 6),
      grid.heightAnchor.constraint(equalToConstant: 28),

      qualityLabel.trailingAnchor.constraint(equalTo: content.trailingAnchor, constant: -16),
      qualityLabel.topAnchor.constraint(equalTo: wheel.bottomAnchor, constant: 2),
      qualityLabel.widthAnchor.constraint(equalToConstant: 56),

      speedLabel.trailingAnchor.constraint(equalTo: qualityLabel.leadingAnchor, constant: -8),
      speedLabel.topAnchor.constraint(equalTo: wheel.bottomAnchor, constant: 2),
      speedLabel.widthAnchor.constraint(equalToConstant: 40),

      commentsButton.leadingAnchor.constraint(equalTo: content.leadingAnchor, constant: 18),
      commentsButton.topAnchor.constraint(equalTo: wheel.bottomAnchor, constant: 4),
      commentsButton.widthAnchor.constraint(equalToConstant: 34),
      commentsButton.heightAnchor.constraint(equalToConstant: 34),

      likeButton.leadingAnchor.constraint(equalTo: commentsButton.trailingAnchor, constant: 18),
      likeButton.centerYAnchor.constraint(equalTo: commentsButton.centerYAnchor),
      likeButton.widthAnchor.constraint(equalToConstant: 34),
      likeButton.heightAnchor.constraint(equalToConstant: 34),

      coinButton.leadingAnchor.constraint(equalTo: likeButton.trailingAnchor, constant: 18),
      coinButton.centerYAnchor.constraint(equalTo: commentsButton.centerYAnchor),
      coinButton.widthAnchor.constraint(equalToConstant: 34),
      coinButton.heightAnchor.constraint(equalToConstant: 34),

      favButton.leadingAnchor.constraint(equalTo: coinButton.trailingAnchor, constant: 18),
      favButton.centerYAnchor.constraint(equalTo: commentsButton.centerYAnchor),
      favButton.widthAnchor.constraint(equalToConstant: 34),
      favButton.heightAnchor.constraint(equalToConstant: 34),
      favButton.bottomAnchor.constraint(equalTo: content.bottomAnchor, constant: -10),
    ])

    miniCloseButton.setImage(
      UIImage(systemName: "xmark",
              withConfiguration: UIImage.SymbolConfiguration(pointSize: 10, weight: .bold)),
      for: .normal)
    miniCloseButton.tintColor = .white
    miniCloseButton.backgroundColor = UIColor.black.withAlphaComponent(0.52)
    miniCloseButton.layer.cornerRadius = 11
    miniCloseButton.layer.cornerCurve = .continuous
    miniCloseButton.isHidden = true
    miniCloseButton.addTarget(self, action: #selector(closeTapped), for: .touchUpInside)
    view.addSubview(miniCloseButton)

    let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
    pan.delegate = self
    pan.maximumNumberOfTouches = 1
    view.addGestureRecognizer(pan)

    let scrub = UIPanGestureRecognizer(target: self, action: #selector(handleScrubPan(_:)))
    scrub.delegate = self
    scrub.maximumNumberOfTouches = 1
    scrub.cancelsTouchesInView = false
    view.addGestureRecognizer(scrub)
    scrubPan = scrub

    let closePan = UIPanGestureRecognizer(
      target: self, action: #selector(handleContentClosePan(_:)))
    closePan.delegate = self
    closePan.cancelsTouchesInView = true
    view.addGestureRecognizer(closePan)
    contentClosePan = closePan

    let longPress = UILongPressGestureRecognizer(target: self, action: #selector(longPress(_:)))
    longPress.minimumPressDuration = 0.35
    longPress.delegate = self
    longPress.cancelsTouchesInView = false
    view.addGestureRecognizer(longPress)
    longPressRecognizer = longPress

    let tap = UITapGestureRecognizer(target: self, action: #selector(handleSingleTap))
    tap.delegate = self
    tap.cancelsTouchesInView = false
    view.addGestureRecognizer(tap)
    tap.require(toFail: longPress)

    let doubleTap = UITapGestureRecognizer(target: self, action: #selector(handleDoubleTap))
    doubleTap.numberOfTapsRequired = 2
    doubleTap.delegate = self
    doubleTap.cancelsTouchesInView = false
    view.addGestureRecognizer(doubleTap)
    doubleTap.require(toFail: longPress)
    tap.require(toFail: doubleTap)

    engine.onTime = { [weak self] seconds, duration in
      self?.applyPlaybackTime(seconds: seconds, duration: duration)
    }
    engine.onPlaying = { [weak self] playing in
      self?.applyPlaying(playing)
    }
    engine.onReady = { [weak self] in
      guard let self = self else { return }
      BiiBiiAgentTrace.mark("player", "engine onReady handoff=\(self.pendingHandoffStart != nil)")
      if let start = self.pendingHandoffStart {
        self.pendingHandoffStart = nil
        self.engine.seek(to: start, resume: false) { [weak self] in
          DispatchQueue.main.async {
            guard let self = self else { return }
            self.handoffLowReady = true
            self.videoFrameReady = true
            self.initialSeekPending = false
            self.poster.isHidden = true
            self.loadingView.show("正在起播…")
            self.backdropVideo.alpha = 1
            if !self.userPaused {
              self.engine.play()
            }
            if self.engine.isPlaying, self.item.roomId == 0, !self.isMiniWindow {
              self.danmakuOverlay.setPlaybackActive(
                true, at: self.engine.currentTime)
            }
            self.view.setNeedsLayout()
            if let source = self.pendingUpgradeSource {
              self.pendingUpgradeSource = nil
              self.prepareQualityUpgrade(source)
            }
          }
        }
        return
      }
      self.handoffLowReady = true
      self.videoFrameReady = true
      self.forcePageStart = false
      let resumeSeconds = self.pendingStartSeconds
      let needsResumeSeek = resumeSeconds > 0
      self.initialSeekPending = needsResumeSeek
      self.poster.isHidden = true
      self.loadingView.show("正在起播…")
      self.backdropVideo.alpha = 1
      if !self.userPaused {
        self.engine.play()
      }
      if !needsResumeSeek, self.engine.isPlaying,
         self.item.roomId == 0, !self.isMiniWindow {
        self.danmakuOverlay.setPlaybackActive(true, at: self.engine.currentTime)
      }
      self.view.setNeedsLayout()
      if needsResumeSeek {
        self.pendingStartSeconds = 0
        self.engine.seek(to: resumeSeconds, resume: true) { [weak self] in
          DispatchQueue.main.async {
            guard let self = self, self.item.roomId == 0, !self.closing else {
              return
            }
            self.initialSeekPending = false
            if self.engine.isPlaying, self.videoFrameReady,
               !self.isMiniWindow, !self.isScrubbing {
              self.danmakuOverlay.setPlaybackActive(true, at: resumeSeconds)
            }
          }
        }
      }
      if let source = self.pendingUpgradeSource {
        self.pendingUpgradeSource = nil
        self.prepareQualityUpgrade(source)
      }
      if self.pendingFastUpgradeQn > 0 {
        let qn = self.pendingFastUpgradeQn
        self.pendingFastUpgradeQn = 0
        if qn > self.currentQuality {
          BiiBiiAgentTrace.mark(
            "player", "fast start ready, upgrade qn=\(qn)")
          self.loadQuality(qn, upgrade: true)
        }
      }
    }
    engine.onError = { [weak self] message in
      guard let self = self else { return }
      self.stopLoadFeedbackTimer()
      self.loadingView.hide()
      self.handoffLowReady = true
      if self.refreshMediaSource(resumeAt: self.engine.currentTime) { return }
      self.loadingView.showError(message + "\n轻点重试")
      if let source = self.pendingUpgradeSource {
        self.pendingUpgradeSource = nil
        self.prepareQualityUpgrade(source)
      }
    }
    engine.onLoadStatus = { [weak self] status in
      self?.applyLoadStatus(status)
    }
    engine.onLoadInfo = { [weak self] info in
      guard let self = self, !self.closing, self.mediaLoadActive else { return }
      self.loadingView.apply(info)
    }
    engine.refreshLoadStatus()
    applyLoopMode()
    engine.onPipStart = { [weak self] in
      self?.systemPipDidStart()
    }
    engine.onPipClose = { [weak self] in
      self?.closeFromPip()
    }
    engine.onPipRestore = { [weak self] in
      self?.closing = false
      self?.videoContainer.isHidden = false
      self?.restoreFromSystemPiP(stopPip: false)
    }
    activeObserver = NotificationCenter.default.addObserver(
      forName: UIApplication.didBecomeActiveNotification,
      object: nil,
      queue: .main
    ) { [weak self] _ in
      guard let self = self else { return }
      if self.engine.isPipActive {
        self.engine.stopPipForRestore()
      }
      // The video layer can be paused when the screen locks while the DASH
      // audio player keeps going. Re-sync the picture when the app returns.
      if !self.userPaused, self.engine.isAudiblePlaying {
        self.engine.play()
        self.applyPlaying(true)
      }
      if self.item.roomId == 0, !self.isMiniWindow {
        self.restartDanmakuPlayback()
      }
      NowPlayingController.shared.update(force: true)
    }
    backgroundWatchObserver = NotificationCenter.default.addObserver(
      forName: UIApplication.didEnterBackgroundNotification,
      object: nil,
      queue: .main
    ) { [weak self] _ in
      self?.saveWatchProgress()
    }
    NotificationCenter.default.addObserver(
      self, selector: #selector(followStateChanged(_:)),
      name: FollowStateStore.changed, object: nil)
    refreshFollowState()

    topBar.isHidden = true
    playButton.isHidden = true
    dim.isHidden = true
    controlsVisible = false
    bottomPanel.alpha = 0
    bottomPanel.transform = CGAffineTransform(translationX: 0, y: panelSlideDistance)
    bottomPanel.isUserInteractionEnabled = false
    [ownerLabel, ownerButton, qualityLabel, speedLabel, commentsButton,
     likeButton, coinButton, favButton].forEach { $0.removeFromSuperview() }
    // PlayerContentViewController is intentionally not built here. It is a
    // large view tree (comments, related, pages) and creating it in
    // viewDidLoad made the feed-to-half-screen handoff hitch. start() builds
    // it after the video is already laid out (or defers it for immersive).
    speedFeedback.prepare()
    beginDanmakuLog()
    BiiBiiAgentTrace.mark(
      "player",
      "handoff engine=\(previewHandoff?.engine != nil) source=\(!(previewHandoff?.url.isEmpty ?? true)) cid=\(previewHandoff?.cid ?? 0)")
    if previewHandoff?.engine != nil {
      appendDanmakuLog("已接续信息流播放引擎")
      if let cid = previewHandoff?.cid, cid > 0 {
        appendDanmakuLog("信息流提供 CID=\(cid)")
      }
    }
    if let handoff = previewHandoff, let adopted = handoff.engine {
      handoffLowReady = true
      adopted.playerLayer.videoGravity = .resizeAspect
      adopted.setLoop(loopMode == .single)
      adopted.onEnd = { [weak self] in self?.handlePlaybackEnded() }
      if handoff.quality > 0 {
        currentQuality = handoff.quality
      }
      if !handoff.qualityLabel.isEmpty {
        qualityLabel.text = handoff.qualityLabel
      }
      if !handoff.availableQn.isEmpty {
        availableQualities = handoff.availableQn
      }
      if handoff.cid > 0 {
        adoptPlaybackCid(handoff.cid)
      }
      let handoffDuration = handoff.duration > 0 ? handoff.duration : adopted.duration
      let presentHandoff = { [weak self, weak adopted] in
        guard let self = self, let adopted = adopted,
              self.engine === adopted else { return }
        self.handoffLowReady = true
        self.videoFrameReady = true
        self.initialSeekPending = false
        self.poster.isHidden = true
        self.pausedVeil.isHidden = true
        self.loadingView.show("正在起播…")
        // The adopted preview may already be playing, so no new .playing
        // status arrives to start the refresh timer. Arm it here or the HUD
        // would stay on screen forever after the first frame is visible.
        self.mediaLoadActive = true
        self.firstFrameAt = self.engine.playerLayer.isReadyForDisplay
          ? CACurrentMediaTime() : nil
        self.startLoadFeedbackTimer()
        self.backdropVideo.alpha = 1
        if handoffDuration > 0, adopted.currentTime >= handoffDuration - 3 {
          adopted.seek(to: 0, resume: false) { [weak self] in
            guard let self = self, self.engine === adopted else { return }
            self.applyPlaying(!self.userPaused)
            if self.userPaused {
              adopted.pause()
            } else {
              adopted.play()
            }
          }
        } else {
          self.applyPlaying(!self.userPaused)
          if self.userPaused {
            adopted.pause()
          } else {
            adopted.play()
          }
        }
      }
      // A preview can be adopted while its own saved-position seek is still
      // pending. Wait for that seek before showing/playing it so the first
      // visible frame is the history point, never 0:00. But never wait for a
      // preview item that is still loading or already dead: start the fast
      // progressive stream on this same engine instead.
      if adopted.player.currentItem == nil ||
           adopted.player.currentItem?.status != .readyToPlay {
        BiiBiiAgentTrace.mark("player", "handoff not ready; fast start")
        loadInitialQuality(max(
          handoff.quality, ThemeManager.shared.quality))
      } else {
        adopted.whenPrepared(presentHandoff)
      }
    } else if let handoff = previewHandoff, !handoff.url.isEmpty, item.roomId == 0 {
      handoffLowReady = false
      let local = WatchProgressStore.shared.position(for: item.bvid)
      let resume = handoff.seconds > 1 ? handoff.seconds : max(local, handoff.seconds)
      var start = handoff.duration > 0
        ? min(resume, max(0, handoff.duration - 0.5))
        : max(0, resume)
      if handoff.duration > 0, start >= handoff.duration - 3 {
        start = 0
      }
      engine.load(
        url: handoff.url,
        backup: handoff.backup,
        backups: handoff.backups,
        audio: handoff.audio,
        audioBackup: handoff.audioBackup,
        audioBackups: handoff.audioBackups,
        headers: BiliAPI.shared.mediaHeaders,
        autoplay: false,
        muted: false,
        loop: loopMode == .single,
        startAt: 0,
        bitrate: handoff.bitrate,
        qualityLabel: handoff.qualityLabel
      )
      if userPaused { engine.pause() }
      pendingHandoffStart = start
      if handoff.quality > 0 {
        currentQuality = handoff.quality
      }
      if !handoff.qualityLabel.isEmpty {
        qualityLabel.text = handoff.qualityLabel
      }
      if !handoff.availableQn.isEmpty {
        availableQualities = handoff.availableQn
      }
    } else {
      loadInitialQuality(ThemeManager.shared.quality)
    }
    if item.roomId == 0 {
      loadDanmaku(cid: item.cid)
    } else {
      appendDanmakuLog("直播模式，不加载视频弹幕")
      danmakuOverlay.isHidden = true
    }
  }

  private func configureDanmakuLogPanel() {
    danmakuLogPanel.backgroundColor = UIColor.black.withAlphaComponent(0.76)
    danmakuLogPanel.layer.cornerRadius = 10
    danmakuLogPanel.layer.cornerCurve = .continuous
    danmakuLogPanel.layer.borderWidth = 0.5
    danmakuLogPanel.layer.borderColor = UIColor.white.withAlphaComponent(0.16).cgColor
    danmakuLogPanel.isHidden = true
    danmakuLogPanel.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(danmakuLogPanel)

    let title = UILabel()
    title.text = "弹幕加载进度"
    title.font = NativeTheme.font(11, weight: .semibold)
    title.textColor = UIColor.white.withAlphaComponent(0.92)
    title.translatesAutoresizingMaskIntoConstraints = false
    danmakuLogPanel.addSubview(title)

    danmakuLogClose.setTitle("×", for: .normal)
    danmakuLogClose.setTitleColor(UIColor.white.withAlphaComponent(0.7), for: .normal)
    danmakuLogClose.titleLabel?.font = NativeTheme.font(16, weight: .regular)
    danmakuLogClose.addTarget(
      self, action: #selector(dismissDanmakuLogPanel), for: .touchUpInside)
    danmakuLogClose.translatesAutoresizingMaskIntoConstraints = false
    danmakuLogPanel.addSubview(danmakuLogClose)

    danmakuLogText.font = NativeTheme.numberFont(10, weight: .regular)
    danmakuLogText.textColor = UIColor.white.withAlphaComponent(0.86)
    danmakuLogText.numberOfLines = 0
    danmakuLogText.lineBreakMode = .byWordWrapping
    danmakuLogText.translatesAutoresizingMaskIntoConstraints = false
    danmakuLogPanel.addSubview(danmakuLogText)

    NSLayoutConstraint.activate([
      danmakuLogPanel.leadingAnchor.constraint(
        equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 12),
      danmakuLogPanel.trailingAnchor.constraint(
        equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -12),
      danmakuLogPanel.topAnchor.constraint(
        equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 56),
      title.leadingAnchor.constraint(
        equalTo: danmakuLogPanel.leadingAnchor, constant: 12),
      title.topAnchor.constraint(
        equalTo: danmakuLogPanel.topAnchor, constant: 9),
      danmakuLogClose.trailingAnchor.constraint(
        equalTo: danmakuLogPanel.trailingAnchor, constant: -8),
      danmakuLogClose.centerYAnchor.constraint(equalTo: title.centerYAnchor),
      danmakuLogClose.widthAnchor.constraint(equalToConstant: 24),
      danmakuLogClose.heightAnchor.constraint(equalToConstant: 24),
      danmakuLogText.leadingAnchor.constraint(
        equalTo: danmakuLogPanel.leadingAnchor, constant: 12),
      danmakuLogText.trailingAnchor.constraint(
        equalTo: danmakuLogPanel.trailingAnchor, constant: -12),
      danmakuLogText.topAnchor.constraint(equalTo: title.bottomAnchor, constant: 4),
      danmakuLogText.bottomAnchor.constraint(
        equalTo: danmakuLogPanel.bottomAnchor, constant: -10),
    ])
  }

  private func beginDanmakuLog() {
    guard showsDanmakuLog else {
      danmakuLogHidden = true
      danmakuLogPanel.isHidden = true
      return
    }
    danmakuLogLines.removeAll()
    danmakuLogHidden = false
    danmakuLogStartAt = CACurrentMediaTime()
    danmakuLogText.text = ""
    danmakuLogPanel.isHidden = false
    danmakuLogPanel.alpha = 1
    appendDanmakuLog("打开视频，准备加载弹幕")
  }

  private func appendDanmakuLog(_ message: String) {
    guard showsDanmakuLog, !danmakuLogHidden, !message.isEmpty else { return }
    let elapsed = max(0, CACurrentMediaTime() - danmakuLogStartAt)
    let line = String(format: "%5.1fs  %@", elapsed, message)
    if danmakuLogLines.last == line { return }
    danmakuLogLines.append(line)
    if danmakuLogLines.count > 8 {
      danmakuLogLines.removeFirst(danmakuLogLines.count - 8)
    }
    danmakuLogText.text = danmakuLogLines.joined(separator: "\n")
    if !isMiniWindow, !isSystemPip {
      danmakuLogPanel.isHidden = false
      view.bringSubviewToFront(danmakuLogPanel)
    }
  }

  @objc private func dismissDanmakuLogPanel() {
    danmakuLogHidden = true
    danmakuLogPanel.isHidden = true
  }

  private func retryDanmaku() {
    guard item.roomId == 0 else { return }
    appendDanmakuLog("手动重试弹幕加载")
    danmakuAlertCid = 0
    danmakuAlertAt = 0
    missingCidReported = false
    cidResolveWork?.cancel()
    cidResolveWork = nil
    danmakuErrorView.hide()
    if item.cid > 0 {
      danmakuOverlay.retry()
    } else {
      loadDanmaku(cid: 0)
    }
  }

  private func loadDanmaku(cid: Int64) {
    guard danmakuOverlay.enabled else {
      danmakuOverlay.isHidden = true
      return
    }
    if cid > 0 {
      appendDanmakuLog("使用 CID=\(cid) 加载弹幕")
      cidResolveWork?.cancel()
      cidResolveWork = nil
      missingCidReported = false
      danmakuOverlay.isHidden = false
      view.bringSubviewToFront(danmakuOverlay)
      danmakuOverlay.load(cid: cid)
      return
    }
    // The play response carries the authoritative CID. Until it arrives (or a
    // video-info fallback resolves it) never raise a missing-CID alert: doing
    // so used to race a perfectly good danmaku load and leave a stale dialog.
    appendDanmakuLog("播放器暂无 CID，开始解析")
    danmakuOverlay.isHidden = true
    resolveDanmakuCid(attempt: 0)
  }

  private func resolveDanmakuCid(attempt: Int) {
    guard item.roomId == 0, danmakuOverlay.enabled, !closing,
          !isMiniWindow else { return }
    if view.window == nil {
      // loadDanmaku runs from viewDidLoad, before the view is in a window.
      // Resolve as soon as the player actually appears instead of dropping the
      // request and leaving the overlay empty for the whole session.
      guard attempt < 25, !isMiniWindow else { return }
      let work = DispatchWorkItem { [weak self] in
        self?.resolveDanmakuCid(attempt: attempt + 1)
      }
      cidResolveWork?.cancel()
      cidResolveWork = work
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.2, execute: work)
      return
    }
    if item.cid > 0 {
      loadDanmaku(cid: item.cid)
      return
    }
    guard !cidResolveInFlight else { return }
    cidResolveInFlight = true
    appendDanmakuLog("第 \(attempt + 1) 次通过视频信息解析 CID…")
    let complete: (Int64) -> Void = { [weak self] cid in
      guard let self = self else { return }
      self.cidResolveInFlight = false
      guard self.item.roomId == 0, self.danmakuOverlay.enabled else { return }
      if cid > 0 {
        self.adoptPlaybackCid(cid)
        return
      }
      if self.item.cid > 0 {
        self.loadDanmaku(cid: self.item.cid)
        return
      }
      if attempt < 2 {
        self.appendDanmakuLog("CID 解析失败，0.9 秒后重试")
        let work = DispatchWorkItem { [weak self] in
          self?.resolveDanmakuCid(attempt: attempt + 1)
        }
        self.cidResolveWork?.cancel()
        self.cidResolveWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.9, execute: work)
      } else {
        self.appendDanmakuLog("CID 多次解析失败，6 秒后报告")
        self.scheduleMissingCidReport()
      }
    }
    let finishFromInfo: (Result<[String: Any], Error>) -> Void = { result in
      switch result {
      case .success(let info):
        let direct = biibiagentInt64(info["cid"])
        let pages = info["pages"] as? [[String: Any]] ?? []
        let pageCid = pages.first.map { biibiagentInt64($0["cid"]) } ?? 0
        complete(direct > 0 ? direct : pageCid)
      case .failure:
        complete(0)
      }
    }
    if !item.bvid.isEmpty {
      BiliAPI.shared.videoInfo(item.bvid, completion: finishFromInfo)
    } else if item.aid > 0 {
      BiliAPI.shared.videoInfo(aid: item.aid, completion: finishFromInfo)
    } else {
      complete(0)
    }
  }

  private func scheduleMissingCidReport() {
    guard item.cid <= 0, !missingCidReported else { return }
    let work = DispatchWorkItem { [weak self] in
      guard let self = self, self.item.roomId == 0,
            self.danmakuOverlay.enabled, self.item.cid <= 0,
            !self.closing, !self.isMiniWindow,
            self.view.window != nil else { return }
      self.missingCidReported = true
      let message = "弹幕未能加载：暂时无法解析视频 CID\n请检查网络后重试"
      self.danmakuErrorView.showError(message)
      self.videoContainer.bringSubviewToFront(self.danmakuErrorView)
      self.presentDanmakuError(message)
    }
    cidResolveWork?.cancel()
    cidResolveWork = work
    DispatchQueue.main.asyncAfter(deadline: .now() + 6.0, execute: work)
  }

  private func dismissDanmakuAlert() {
    danmakuAlert?.dismiss(animated: true)
    danmakuAlert = nil
    danmakuAlertCid = 0
    danmakuAlertAt = 0
  }

  private func presentDanmakuError(_ message: String) {
    appendDanmakuLog("错误：" + message.replacingOccurrences(of: "\n", with: " / "))
    guard !closing, !isMiniWindow, !isSystemPip, view.window != nil else { return }
    if danmakuAlert?.presentingViewController != nil { return }
    if presentedViewController is UIAlertController { return }
    let cid = item.cid
    let now = CACurrentMediaTime()
    if cid == danmakuAlertCid, now - danmakuAlertAt < 8 { return }
    danmakuAlertCid = cid
    danmakuAlertAt = now
    let alert = UIAlertController(
      title: "弹幕加载失败",
      message: message,
      preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: "重试", style: .default) { [weak self] _ in
      self?.retryDanmaku()
    })
    alert.addAction(UIAlertAction(title: "关闭", style: .cancel))
    danmakuAlert = alert
    (presentedViewController ?? self).present(alert, animated: true)
  }

  override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
    super.traitCollectionDidChange(previousTraitCollection)
    applyPlayerChrome()
  }

  private func applyPlayerChrome() {
    let light = traitCollection.userInterfaceStyle == .light
    bottomPanel.backgroundColor = .clear
    bottomTint.backgroundColor = light
      ? UIColor(white: 1, alpha: 0.55)
      : UIColor(white: 0, alpha: 0.38)
    bottomPanel.layer.borderColor = light
      ? UIColor(white: 0, alpha: 0.08).cgColor
      : UIColor(white: 1, alpha: 0.14).cgColor
    bottomBlur.effect = UIBlurEffect(
      style: light ? .systemUltraThinMaterialLight : .systemUltraThinMaterialDark)
    seekBubble.apply(light: light)
  }

  override func viewDidAppear(_ animated: Bool) {
    super.viewDidAppear(animated)
    start()
    NowPlayingController.shared.activate(self)
    if item.roomId == 0, !isMiniWindow {
      restartDanmakuPlayback()
      if item.cid <= 0, danmakuOverlay.enabled {
        resolveDanmakuCid(attempt: 0)
      }
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 1.1) { [weak self] in
      guard let self = self, self.view.window != nil,
            !self.isMiniWindow else { return }
      TutorialCoordinator.shared.presentIfNeeded(
        lesson: TutorialLesson(page: .player, steps: self.tutorialSteps()))
    }
  }

  func start() {
    guard !started else { return }
    started = true
    videoFrameReady = false
    initialSeekPending = false
    view.layoutIfNeeded()
    contentReady = true
    engine.enablePiP()
    if sourceFrame.width > 0 {
      let target = view.bounds.width > view.bounds.height
        ? view.bounds : portraitVideoRects().top
      let source = view.convert(sourceFrame, from: nil)
      if isImmersiveHandoff {
        // 0s handoff: place the still-playing picture directly in the
        // half-screen stage instead of running a 0.42s morph. Building the
        // comments panel synchronously here is what made the tap feel stuck.
        videoContainer.backgroundColor = .clear
        videoContainer.frame = target
        layoutVideoSubviews()
        danmakuOverlay.alpha = 1
        applyBackdrop(transform: .identity, alpha: 1)
        suppressContentBuild = true
        if !isLandscapePlayer {
          applyPortraitTransition(portraitTransition)
        }
        suppressContentBuild = false
        scheduleContentAfterHandoff()
      } else {
        videoContainer.backgroundColor = .black
        videoContainer.frame = source
        layoutVideoSubviews()
        danmakuOverlay.alpha = 0
        ensurePlayerContent().setReveal(0)
        applyBackdrop(transform: sourceBackdropTransform(source), alpha: 0.35)
        animateOpening(from: source, to: target)
      }
      sourceFrame = .zero
    } else if !isLandscapePlayer {
      applyPortraitTransition(portraitTransition)
    }
  }

  // MARK: - Lock screen / remote commands

  var nowPlayingTime: Double { engine.playbackTime }

  var nowPlayingDuration: Double {
    let duration = engine.duration
    return duration > 0 ? duration : Double(item.durationSec)
  }

  var nowPlayingIsPlaying: Bool { engine.isAudiblePlaying }

  func remotePlay() {
    userPaused = false
    engine.play()
    applyPlaying(true)
    NowPlayingController.shared.update(force: true)
  }

  func remotePause() {
    userPaused = true
    engine.pause()
    applyPlaying(false)
    NowPlayingController.shared.update(force: true)
  }

  func remoteToggle() {
    if engine.isPlaying {
      remotePause()
    } else {
      remotePlay()
    }
  }

  func remoteSeek(to seconds: Double) {
    let duration = nowPlayingDuration
    let target = duration > 0
      ? min(max(0, seconds), max(0, duration - 0.25))
      : max(0, seconds)
    engine.seek(to: target)
    NowPlayingController.shared.update(force: true)
  }

  /// Build the comments/related panel one runloop after the video handoff so
  /// its first layout cannot block the half-screen transition.
  private func scheduleContentAfterHandoff() {
    guard isImmersiveHandoff, contentController == nil else { return }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self] in
      guard let self = self, !self.closing else { return }
      self.applyPortraitTransition(self.portraitTransition)
    }
  }

  private var isImmersiveHandoff: Bool {
    return previewHandoff?.fromImmersive == true
  }

  private func sourceBackdropTransform(_ rect: CGRect) -> CGAffineTransform {
    let full = view.bounds
    let scaleX = max(0.05, rect.width / max(1, full.width))
    let scaleY = max(0.05, rect.height / max(1, full.height))
    return CGAffineTransform(
      translationX: rect.midX - full.midX,
      y: rect.midY - full.midY
    ).scaledBy(x: scaleX, y: scaleY)
  }

  /// Frame-driven morph: the container and every video subview are laid out on
  /// each tick, so the playing picture itself glides into the top stage instead
  /// of snapping to its final size while only the black box animates.
  private func animateOpening(from: CGRect, to: CGRect) {
    openingTimer?.invalidate()
    openingFrom = from
    openingTo = to
    openingStartedAt = CACurrentMediaTime()
    openingTransition = true
    let timer = Timer(timeInterval: 1.0 / 60.0, repeats: true) { [weak self] timer in
      guard let self = self else {
        timer.invalidate()
        return
      }
      let raw = min(1, max(0, (CACurrentMediaTime() - self.openingStartedAt) / 0.42))
      let eased = CGFloat(1 - pow(1 - raw, 3))
      let rect = self.lerpRect(self.openingFrom, self.openingTo, eased)
      self.videoContainer.frame = rect
      self.layoutVideoSubviews()
      self.ensurePlayerContent().setReveal(eased)
      self.applyBackdrop(
        transform: self.sourceBackdropTransform(rect),
        alpha: 0.35 + 0.65 * eased)
      if raw >= 1 {
        timer.invalidate()
        self.openingTimer = nil
        self.openingTransition = false
        self.danmakuOverlay.alpha = 1
        self.videoContainer.backgroundColor = .clear
        self.applyBackdrop(transform: .identity, alpha: 1)
        if !self.isLandscapePlayer {
          self.applyPortraitTransition(self.portraitTransition)
        }
      }
    }
    openingTimer = timer
    RunLoop.main.add(timer, forMode: .common)
  }

  /// Reverse the opening morph: expand the still-playing picture back over the
  /// whole screen, then hand the same engine to the feed underneath.
  private func animateImmersiveReturn() {
    openingTimer?.invalidate()
    openingTransition = true
    openingFrom = videoContainer.frame
    openingTo = view.bounds
    openingStartedAt = CACurrentMediaTime()
    view.transform = .identity
    view.alpha = 1
    videoContainer.isHidden = false
    videoContainer.backgroundColor = .clear
    videoContainer.layer.cornerRadius = 0
    danmakuLogPanel.isHidden = true
    danmakuOverlay.alpha = 0
    topBar.alpha = 0
    bottomPanel.alpha = 0
    playButton.alpha = 0
    dim.alpha = 0
    ensurePlayerContent().setReveal(0)
    engine.play()
    let timer = Timer(timeInterval: 1.0 / 60.0, repeats: true) { [weak self] timer in
      guard let self = self else {
        timer.invalidate()
        return
      }
      let raw = min(1, max(0, (CACurrentMediaTime() - self.openingStartedAt) / 0.4))
      let eased = CGFloat(1 - pow(1 - raw, 3))
      let rect = self.lerpRect(self.openingFrom, self.openingTo, eased)
      self.videoContainer.frame = rect
      self.layoutVideoSubviews()
      self.ensurePlayerContent().setReveal(0)
      self.applyBackdrop(transform: .identity, alpha: 1)
      if raw >= 1 {
        timer.invalidate()
        self.openingTimer = nil
        self.openingTransition = false
        self.videoContainer.backgroundColor = .clear
        self.onImmersiveReturn?(self.engine, self.item.cid)
        self.onClose?()
      }
    }
    openingTimer = timer
    RunLoop.main.add(timer, forMode: .common)
  }

  private func applyPlaybackTime(seconds: Double, duration: Double) {
    guard !isScrubbing else { return }
    danmakuOverlay.setTime(seconds)
    let safeDuration = duration > 0 ? duration : 1
    wheel.durationSeconds = duration
    wheel.progress = max(0, min(1, seconds / safeDuration))
    grid.progress = max(0, min(1, seconds / safeDuration))
    wheel.currentText = format(seconds)
    wheel.durationText = format(duration)
    guard item.roomId == 0, engine.isPlaying, seconds >= 1, duration > 0 else { return }
    let now = CACurrentMediaTime()
    if now - lastProgressSave >= 5 {
      lastProgressSave = now
      WatchProgressStore.shared.update(bvid: item.bvid, seconds: seconds,
                                       duration: duration)
      if now - lastHistoryReport >= 15 {
        lastHistoryReport = now
        reportWatchHistory(seconds: seconds)
      }
    }
  }

  private func saveWatchProgress() {
    guard item.roomId == 0, !item.bvid.isEmpty else { return }
    let seconds = engine.currentTime
    let duration = engine.duration
    guard seconds >= 1, duration > 0 else { return }
    WatchProgressStore.shared.update(bvid: item.bvid, seconds: seconds,
                                     duration: duration)
    reportWatchHistory(seconds: seconds)
  }

  private func reportWatchHistory(seconds: Double) {
    guard item.roomId == 0, item.aid > 0, item.cid > 0, seconds >= 1 else {
      return
    }
    BiliAPI.shared.reportHistory(
      aid: item.aid, cid: item.cid, progress: Int(seconds))
  }

  private func resumePosition() -> Double {
    if forcePageStart {
      return 0
    }
    if pendingStartSeconds > 0 { return initialResume(pendingStartSeconds) }
    if engine.player.currentItem?.status == .readyToPlay {
      return max(0, engine.currentTime)
    }
    let local = WatchProgressStore.shared.position(for: item.bvid)
    if local > 0 { return initialResume(local) }
    return initialResume(Double(max(0, item.progress)))
  }

  /// A saved point inside the final three seconds is treated as finished.
  private func initialResume(_ seconds: Double) -> Double {
    guard seconds.isFinite, seconds > 0 else { return 0 }
    let duration = engine.duration > 0 ? engine.duration : Double(item.durationSec)
    if duration > 0, seconds >= duration - 3 { return 0 }
    return seconds
  }

  private func applyPlaying(_ playing: Bool) {
    let wasPlaying = lastAppliedPlaying
    let becamePaused = wasPlaying && !playing
    lastAppliedPlaying = playing
    playGlyph.setSymbol("pause.fill", pointSize: 38)
    pausedVeil.isHidden = true
    videoContainer.backgroundColor = .clear
    if playing {
      cancelDanmakuHold()
      loadingView.hide()
      if scrubLoadingShown {
        loadingView.hide()
        scrubLoadingShown = false
      }
      startProgressLink()
      if item.roomId == 0, !isMiniWindow, !isScrubbing {
        // Re-arm on every playing sample, not only on the pause/play edge.
        // A danmaku load can start after playback began (CID resolved late);
        // setPlaybackActive is a no-op while already active, so this is cheap
        // and recovers an overlay that was disarmed by that load.
        if videoFrameReady, !initialSeekPending {
          danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
        } else {
          danmakuOverlay.setPlaybackActive(false, at: 0)
        }
      }
    } else {
      stopProgressLink()
      progressTick()
      if becamePaused, item.roomId == 0 {
        scheduleDanmakuHold()
      }
    }
    updatePauseButton()
    NowPlayingController.shared.update(force: true)
    if becamePaused {
      saveWatchProgress()
    }
  }

  private func restartDanmakuPlayback() {
    guard item.roomId == 0, !isMiniWindow else {
      danmakuOverlay.setPlaybackActive(false, at: 0)
      return
    }
    danmakuOverlay.setPlaybackActive(false, at: 0)
    guard videoFrameReady, !initialSeekPending, engine.isPlaying, !isScrubbing else {
      return
    }
    danmakuOverlay.setPlaybackActive(true, at: engine.currentTime)
  }

  private func scheduleDanmakuHold() {    danmakuHoldWork?.cancel()
    let work = DispatchWorkItem { [weak self] in
      guard let self = self, !self.closing, self.item.roomId == 0,
            !self.engine.isPlaying, !self.isScrubbing else { return }
      self.danmakuOverlay.setPlaybackActive(false, at: 0)
    }
    danmakuHoldWork = work
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35, execute: work)
  }

  private func cancelDanmakuHold() {
    danmakuHoldWork?.cancel()
    danmakuHoldWork = nil
  }

  private func updatePauseButton() {    let show = userPaused && !mediaLoadActive && !closing
      && !isMiniWindow && !isSystemPip
    let wasHidden = playButton.isHidden
    playButton.isHidden = !show
    playButton.alpha = show ? 1 : 0
    guard show else {
      playButton.transform = .identity
      return
    }
    view.bringSubviewToFront(playButton)
    if wasHidden {
      playButton.transform = CGAffineTransform(scaleX: 0.86, y: 0.86)
      UIView.animate(
        withDuration: 0.24, delay: 0,
        usingSpringWithDamping: 0.7, initialSpringVelocity: 0.4,
        options: [.allowUserInteraction, .beginFromCurrentState]) {
        self.playButton.transform = .identity
      }
    }
  }

  private func startLoadFeedbackTimer() {
    guard loadFeedbackTimer == nil else { return }
    let timer = Timer(timeInterval: 0.2, repeats: true) { [weak self] _ in
      guard let self = self, !self.closing, self.mediaLoadActive else {
        return
      }
      if self.userPaused {
        self.stopLoadFeedbackTimer()
        self.mediaLoadActive = false
        self.loadingView.hide()
        self.updatePauseButton()
        return
      }
      let feedback = self.engine.loadFeedback()
      if self.engine.isPlaying, self.engine.playerLayer.isReadyForDisplay {
        self.loadingView.hide()
        if self.firstFrameAt == nil {
          self.firstFrameAt = CACurrentMediaTime()
        }
        let shown = CACurrentMediaTime() - (self.firstFrameAt ?? 0)
        if shown >= 0.5 {
          self.stopLoadFeedbackTimer()
          self.mediaLoadActive = false
          self.loadingView.hide()
          return
        }
        return
      }
      if self.engine.isPlaying,
         !self.engine.playerLayer.isReadyForDisplay {
        self.loadingView.hide()
        return
      }
      guard feedback.active else { return }
      self.loadingView.show(feedback.stage, detail: feedback.detail)
    }
    RunLoop.main.add(timer, forMode: .common)
    loadFeedbackTimer = timer
  }

  private func stopLoadFeedbackTimer() {
    loadFeedbackTimer?.invalidate()
    loadFeedbackTimer = nil
  }

  private func applyLoadStatus(_ status: VideoLoadStatus) {
    if status.phase == .connecting || status.phase == .buffering {
      firstFrameAt = nil
    }
    // timeControlStatus can become .playing before AVPlayerLayer has a visible
    // frame. Keep the HUD through that gap instead of revealing a blank
    // player and starting the video a moment later.
    if status.phase == .playing, !closing {
      mediaLoadActive = false
      playButton.isHidden = true
      playButton.alpha = 0
      stopLoadFeedbackTimer()
      loadingView.hide()
      updatePauseButton()
      return
    }
    mediaLoadActive = status.isActive && !closing
    if mediaLoadActive {
      playButton.isHidden = true
      playButton.alpha = 0
      startLoadFeedbackTimer()
    } else {
      stopLoadFeedbackTimer()
    }
    guard mediaLoadActive else {
      loadingView.hide()
      updatePauseButton()
      return
    }
    loadingView.apply(status)
  }

  private func startProgressLink() {
    guard progressLink == nil else { return }
    let link = CADisplayLink(target: self, selector: #selector(progressTick))
    link.preferredFramesPerSecond = 60
    link.add(to: .main, forMode: .common)
    progressLink = link
  }

  private func stopProgressLink() {
    progressLink?.invalidate()
    progressLink = nil
  }

  @objc private func progressTick() {
    guard !isScrubbing else { return }
    let duration = engine.duration
    let seconds = engine.currentTime
    let safeDuration = duration > 0 ? duration : 1
    wheel.durationSeconds = duration
    wheel.progress = max(0, min(1, seconds / safeDuration))
    grid.progress = max(0, min(1, seconds / safeDuration))
    wheel.currentText = format(seconds)
    wheel.durationText = format(duration)
    if item.roomId == 0 {
      // Re-arm here as well as on the play/pause edge. A late CID, an
      // interrupted resume seek or a load that finishes before videoFrameReady
      // used to leave the overlay disarmed even though the picture was
      // already advancing.
      if videoFrameReady, !initialSeekPending, !isMiniWindow,
         !isSystemPip, !isScrubbing, engine.isPlaying {
        danmakuOverlay.setPlaybackActive(true, at: seconds)
      }
      danmakuOverlay.setTime(seconds)
    }
    NowPlayingController.shared.update()
  }

  private func findVolumeSlider(in view: UIView) -> UISlider? {
    if let slider = view as? UISlider { return slider }
    for subview in view.subviews {
      if let slider = findVolumeSlider(in: subview) { return slider }
    }
    return nil
  }

  private func applyVerticalControl(_ translation: CGPoint,
                                    control: LandscapeVerticalControl,
                                    base: Float) {
    guard control != .none else { return }
    let height = max(1, view.bounds.height)
    let delta = Float(-translation.y / height) * 1.15
    let value = max(0, min(1, base + delta))
    switch control {
    case .brightness:
      UIScreen.main.brightness = CGFloat(value)
    case .volume:
      if volumeSlider == nil {
        volumeView.layoutIfNeeded()
        volumeSlider = findVolumeSlider(in: volumeView)
      }
      volumeSlider?.value = value
    case .none:
      break
    }
  }

  private func applyBackdrop(transform: CGAffineTransform, alpha: CGFloat) {
    backdropHost.transform = transform
    backdropHost.alpha = alpha
    for view in [backdrop, backdropVideo, backdropBlur, backdropDim] {
      view.transform = .identity
    }
    backdrop.alpha = 1
    backdropBlur.alpha = 1
    backdropDim.alpha = 1
    backdropCollapsed = false
  }

  private func collapseBackdrop(animated: Bool = true) {
    guard !backdropCollapsed else { return }
    backdropCollapsed = true
    let full = view.bounds
    let fraction = max(0.05, min(1, videoContainer.bounds.height / max(1, full.height)))
    let delta = videoContainer.center.y - full.midY
    let target = CGAffineTransform(translationX: 0, y: delta)
      .scaledBy(x: 1, y: fraction)
    let changes = {
      for view in [self.backdrop, self.backdropVideo, self.backdropBlur, self.backdropDim] {
        view.transform = target
      }
    }
    if animated {
      UIView.animate(withDuration: 0.45, delay: 0,
                     options: [.curveEaseInOut, .beginFromCurrentState],
                     animations: changes)
    } else {
      changes()
    }
  }

  private func expandBackdrop(animated: Bool = true) {
    guard backdropCollapsed else { return }
    backdropCollapsed = false
    let changes = {
      for view in [self.backdrop, self.backdropVideo, self.backdropBlur, self.backdropDim] {
        view.transform = .identity
      }
    }
    if animated {
      UIView.animate(withDuration: 0.45, delay: 0,
                     options: [.curveEaseInOut, .beginFromCurrentState],
                     animations: changes)
    } else {
      changes()
    }
  }

  private func portraitVideoRects() -> (center: CGRect, top: CGRect) {
    let full = view.bounds
    let width = full.width
    let topHeight = width * 9.0 / 16.0
    let aspect = max(0.4, min(3.0, engine.videoAspect))
    let naturalHeight = width / aspect
    let safeTop = view.safeAreaInsets.top
    let safeBottom = view.safeAreaInsets.bottom
    let maxCenterHeight = max(topHeight, full.height - safeTop - safeBottom - 12)
    let centerHeight = min(naturalHeight, maxCenterHeight)
    let minY = safeTop + 6
    let maxY = full.height - safeBottom - centerHeight - 6
    let centerY = min(max(minY, full.midY - centerHeight / 2 + 2),
                      max(minY, maxY))
    let center = CGRect(x: 0, y: centerY, width: width, height: centerHeight)
    let top = CGRect(x: 0, y: safeTop, width: width, height: topHeight)
    return (center, top)
  }

  private func lerpRect(_ a: CGRect, _ b: CGRect, _ t: CGFloat) -> CGRect {
    let p = max(0, min(1, t))
    return CGRect(
      x: a.minX + (b.minX - a.minX) * p,
      y: a.minY + (b.minY - a.minY) * p,
      width: a.width + (b.width - a.width) * p,
      height: a.height + (b.height - a.height) * p
    )
  }

  private func layoutVideoSubviews() {
    playerView.frame = videoContainer.bounds
    upgradeView?.frame = videoContainer.bounds
    poster.frame = videoContainer.bounds
    pausedVeil.frame = videoContainer.bounds
    pausedGradient.frame = pausedVeil.bounds
  }

  private func applyPortraitTransition(_ value: CGFloat) {
    guard !isLandscapePlayer, !isMiniWindow else { return }
    let p = max(0, min(1, value))
    portraitTransition = p
    let full = view.bounds
    let rects = portraitVideoRects()
    let videoRect = lerpRect(rects.center, rects.top, p)
    videoContainer.frame = videoRect
    videoContainer.layer.cornerRadius = 0
    layoutVideoSubviews()
    danmakuOverlay.frame = lerpRect(full, videoRect, p)
    danmakuOverlay.setTopInset(
      max(76, view.safeAreaInsets.top + 52) * (1 - p), animated: false)

    let panelHeight: CGFloat = playerPanelHeight
    let panelWidth = max(1, full.width * portraitPanelWidthRatio)
    let centerPanelY = full.height - view.safeAreaInsets.bottom - panelHeight
      - 18 - focusedPanelLift
    let topPanelY = max(0, videoRect.maxY - panelHeight - 8)
    let panelY = centerPanelY + (topPanelY - centerPanelY) * p
    bottomPanel.bounds = CGRect(x: 0, y: 0, width: panelWidth, height: panelHeight)
    bottomPanel.center = CGPoint(x: full.midX, y: panelY + panelHeight / 2)
    seekBubble.frame = CGRect(x: full.midX - 40, y: panelY - 27,
                              width: 80, height: 21)

    let content: PlayerContentViewController? = suppressContentBuild
      ? contentController : ensurePlayerContent()
    content?.view.frame = CGRect(x: 0, y: videoRect.maxY,
                                 width: full.width,
                                 height: max(0, full.height - videoRect.maxY))
    let reveal = p * p * (3 - 2 * p)
    content?.setReveal(contentReady ? reveal : 0)
    view.bringSubviewToFront(danmakuOverlay)
    if let content = content {
      view.bringSubviewToFront(content.view)
    }
    view.bringSubviewToFront(bottomPanel)
    view.bringSubviewToFront(seekBubble)
    bottomPanel.layoutIfNeeded()
    grid.setNeedsDisplay()
  }

  private func settlePortrait(top: Bool, animated: Bool) {
    guard !isLandscapePlayer else { return }
    if top != portraitStageIsTop {
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
    portraitStageIsTop = top
    portraitDragActive = false
    portraitSettling = animated
    portraitSettleToken += 1
    let token = portraitSettleToken
    hideControls()
    let target: CGFloat = top ? 1 : 0
    if animated {
      UIView.animate(withDuration: 0.46, delay: 0,
                     usingSpringWithDamping: 0.92, initialSpringVelocity: 0.12,
                     options: [.allowUserInteraction, .beginFromCurrentState]) {
        self.applyPortraitTransition(target)
      } completion: { _ in
        guard token == self.portraitSettleToken,
              !self.portraitDragActive else { return }
        self.portraitSettling = false
        self.portraitTransition = target
        self.applyPortraitTransition(target)
      }
    } else {
      portraitSettling = false
      portraitTransition = target
      applyPortraitTransition(target)
    }
  }

  /// Leave full screen (including landscape) and land in the half-screen
  /// portrait stage with the same animated feel as the upward gesture.
  private func returnToHalfScreen() {
    guard !closing else { return }
    if !isLandscapePlayer {
      settlePortrait(top: true, animated: true)
      return
    }
    portraitDragActive = true
    portraitStageIsTop = true
    if #available(iOS 16.0, *) {
      view.window?.windowScene?.requestGeometryUpdate(
        .iOS(interfaceOrientations: .portrait))
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self] in
      guard let self = self, !self.closing else { return }
      self.portraitDragActive = false
      self.portraitSettling = false
      self.isLandscapePlayer = false
      self.settlePortrait(top: true, animated: true)
    }
  }

  private func startSystemPiPFromGesture() {    portraitDragActive = false
    if engine.startPipNow(requirePlaying: false) {
      return
    }
    // The system PiP needs a ready, visible player layer. Give it one short
    // retry, then keep the gesture useful with the in-app fallback.
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.28) { [weak self] in
      guard let self = self, !self.isSystemPip, !self.isMiniWindow else { return }
      if self.engine.startPipNow(requirePlaying: false) {
        return
      }
      self.portraitDragActive = true
      self.beginMiniDrag()
      self.updateMiniDrag(260)
      self.finishMiniDrag(velocity: 900)
    }
  }

  private func systemPipDidStart() {
    guard !isSystemPip else { return }
    isSystemPip = true
    closing = false
    portraitDragActive = false
    portraitSettling = false
    view.isHidden = true
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    onMinimize?()
    setNeedsStatusBarAppearanceUpdate()
  }

  func restoreFromSystemPiP(stopPip: Bool = true) {
    if stopPip, engine.isPipActive {
      engine.stopPipForRestore()
    }
    let wasHidden = view.isHidden || isSystemPip
    isSystemPip = false
    guard wasHidden else { return }
    view.isHidden = false
    view.alpha = 1
    if let parent = view.superview {
      view.frame = parent.bounds
    }
    view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.setNeedsLayout()
    applyPortraitTransition(portraitTransition)
    onExpand?()
    setNeedsStatusBarAppearanceUpdate()
  }

  private func miniFrameInParent() -> CGRect {
    let parent: UIView = view.superview ?? view
    let bounds = parent.bounds
    let width = min(212, max(156, bounds.width * 0.5))
    let height = width * 9.0 / 16.0
    let x = bounds.width - width - 14
    let y = bounds.height - 24 - 66 - 10 - height
    return CGRect(x: x, y: max(60, y), width: width, height: height)
  }

  private func beginMiniDrag() {
    guard !isMiniWindow, onMinimize != nil else { return }
    miniDragStartFrame = videoContainer.frame
    miniDragTargetFrame = miniFrameInParent()
    miniDragProgress = 0
    miniSavedAlphas = [backdropHost.alpha, topBar.alpha, bottomPanel.alpha,
                       dim.alpha, playButton.alpha, danmakuOverlay.alpha,
                       contentController?.view.alpha ?? 0]
    view.bringSubviewToFront(videoContainer)
    view.bringSubviewToFront(miniCloseButton)
    miniCloseButton.isHidden = true
  }

  private func updateMiniDrag(_ distance: CGFloat) {
    let p = max(0, min(1, distance / 220))
    miniDragProgress = p
    videoContainer.frame = lerpRect(miniDragStartFrame, miniDragTargetFrame, p)
    videoContainer.layer.cornerRadius = 12 * p
    videoContainer.clipsToBounds = true
    let fade = max(0, 1 - p * 1.7)
    backdropHost.alpha = fade
    topBar.alpha = fade
    bottomPanel.alpha = fade
    dim.alpha = fade
    danmakuOverlay.alpha = fade
    contentController?.view.alpha = fade
    playButton.alpha = 0
  }

  private func finishMiniDrag(velocity: CGFloat) {
    guard onMinimize != nil, miniDragProgress > 0 || velocity > 0 else {
      portraitDragActive = false
      return
    }
    let commit = miniDragProgress > 0.28 || velocity > 700
    if commit {
      UIView.animate(withDuration: 0.26, delay: 0,
                     options: [.curveEaseOut, .beginFromCurrentState]) {
        self.videoContainer.frame = self.miniDragTargetFrame
        self.videoContainer.layer.cornerRadius = 12
        self.backdropHost.alpha = 0
        self.topBar.alpha = 0
        self.bottomPanel.alpha = 0
        self.dim.alpha = 0
        self.danmakuOverlay.alpha = 0
        self.contentController?.view.alpha = 0
      } completion: { _ in
        self.commitMiniWindow()
      }
    } else {
      UIView.animate(withDuration: 0.34, delay: 0,
                     usingSpringWithDamping: 0.9,
                     initialSpringVelocity: 0.3,
                     options: [.beginFromCurrentState, .allowUserInteraction]) {
        self.videoContainer.frame = self.miniDragStartFrame
        self.videoContainer.layer.cornerRadius = 0
        if self.miniSavedAlphas.count == 7 {
          self.backdropHost.alpha = self.miniSavedAlphas[0]
          self.topBar.alpha = self.miniSavedAlphas[1]
          self.bottomPanel.alpha = self.miniSavedAlphas[2]
          self.dim.alpha = self.miniSavedAlphas[3]
          self.playButton.alpha = self.miniSavedAlphas[4]
          self.danmakuOverlay.alpha = self.miniSavedAlphas[5]
          self.contentController?.view.alpha = self.miniSavedAlphas[6]
        }
      } completion: { _ in
        self.portraitDragActive = false
        self.applyPortraitTransition(self.portraitTransition)
      }
    }
  }

  private func commitMiniWindow() {
    guard !isMiniWindow else { return }
    isMiniWindow = true
    danmakuErrorView.hide()
    portraitDragActive = false
    portraitSettling = false
    miniSavedTransition = portraitTransition
    miniSavedTop = portraitStageIsTop
    miniDragProgress = 0
    let target = miniDragTargetFrame
    view.transform = .identity
    view.frame = target
    view.autoresizingMask = []
    view.clipsToBounds = false
    view.backgroundColor = .clear
    view.layer.cornerRadius = 12
    view.layer.shadowColor = UIColor.black.cgColor
    view.layer.shadowOpacity = 0.28
    view.layer.shadowRadius = 16
    view.layer.shadowOffset = CGSize(width: 0, height: 6)
    videoContainer.frame = view.bounds
    videoContainer.backgroundColor = .black
    videoContainer.layer.cornerRadius = 12
    videoContainer.clipsToBounds = true
    videoContainer.transform = .identity
    videoContainer.alpha = 1
    backdropHost.isHidden = true
    backdropHost.alpha = 0
    topBar.isHidden = true
    bottomPanel.isHidden = true
    dim.isHidden = true
    contentController?.view.isHidden = true
    danmakuOverlay.isHidden = true
    playButton.isHidden = true
    loadingView.hide()
    seekBubble.isHidden = true
    miniCloseButton.isHidden = false
    miniCloseButton.frame = CGRect(x: max(4, view.bounds.width - 30), y: 6,
                                   width: 24, height: 24)
    view.bringSubviewToFront(videoContainer)
    view.bringSubviewToFront(miniCloseButton)
    hideControls()
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    onMinimize?()
    setNeedsStatusBarAppearanceUpdate()
  }

  func exitMiniWindow() {
    guard isMiniWindow else { return }
    isMiniWindow = false
    miniCloseButton.isHidden = true
    let parent: UIView = view.superview ?? view
    view.frame = parent.bounds
    view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.layer.cornerRadius = 0
    view.layer.shadowOpacity = 0
    view.clipsToBounds = true
    view.backgroundColor = .clear
    videoContainer.layer.cornerRadius = 0
    videoContainer.backgroundColor = .clear
    backdropHost.isHidden = false
    backdropHost.alpha = 1
    topBar.isHidden = true
    topBar.alpha = 0
    bottomPanel.isHidden = false
    dim.isHidden = false
    dim.alpha = 1
    contentController?.view.isHidden = false
    danmakuOverlay.isHidden = item.roomId > 0
    danmakuOverlay.alpha = 1
    if item.roomId == 0 {
      restartDanmakuPlayback()
    }
    playButton.isHidden = false
    playButton.alpha = engine.isPlaying ? 0 : 1
    miniDragProgress = 0
    portraitStageIsTop = miniSavedTop
    portraitTransition = miniSavedTransition
    applyPortraitTransition(miniSavedTransition)
    if miniSavedTransition < 0.5 {
      hideControls()
    } else {
      hideControls()
    }
    onExpand?()
    setNeedsStatusBarAppearanceUpdate()
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
  }

  private func layoutMiniWindow() {
    view.backgroundColor = .clear
    videoContainer.frame = view.bounds
    videoContainer.backgroundColor = .black
    videoContainer.layer.cornerRadius = 12
    videoContainer.clipsToBounds = true
    layoutVideoSubviews()
    miniCloseButton.frame = CGRect(x: max(4, view.bounds.width - 30), y: 6,
                                   width: 24, height: 24)
    view.bringSubviewToFront(videoContainer)
    view.bringSubviewToFront(miniCloseButton)
  }

  private func commentsPull(_ progress: CGFloat) {
    guard !isLandscapePlayer, !isMiniWindow, portraitStageIsTop else { return }
    if portraitSettling {
      videoContainer.layer.removeAllAnimations()
      bottomPanel.layer.removeAllAnimations()
      contentController?.view.layer.removeAllAnimations()
      danmakuOverlay.layer.removeAllAnimations()
    }
    portraitSettleToken += 1
    portraitSettling = false
    portraitDragActive = true
    applyPortraitTransition(1 - max(0, min(1, progress)))
  }

  private func commentsPullEnded(_ complete: Bool) {
    guard !isLandscapePlayer else { return }
    settlePortrait(top: !complete, animated: true)
  }

  private func ensurePlayerContent() -> PlayerContentViewController {
    if let content = contentController { return content }
    let content = PlayerContentViewController(item: item)
    content.initialQuality = currentQuality
    content.initialDanmakuOn = danmakuOverlay.enabled
    content.initialLoopOn = loopMode == .single
    content.onSelectRelated = { [weak self] value in self?.replace(with: value) }
    content.onSelectPage = { [weak self] page in self?.selectPage(page) }
    content.onProfile = { [weak self] mid in self?.onProfile?(mid) }
    content.onQuality = { [weak self] qn in
      guard let self = self else { return }
      self.currentQuality = qn
      ThemeManager.shared.quality = qn
      self.loadQuality(qn)
    }
    content.onDanmaku = { [weak self] on in
      guard let self = self else { return }
      self.danmakuOverlay.setEnabled(on)
      if on {
        self.loadDanmaku(cid: self.item.cid)
        self.restartDanmakuPlayback()
      }
      UserDefaults.standard.set(on, forKey: "danmaku_enabled")
      self.danmakuToggle.alpha = on ? 1 : 0.45
    }
    content.onDanmakuSettingsChanged = { [weak self] in
      guard let self = self else { return }
      self.danmakuOverlay.applyStoredSettings()
      self.danmakuToggle.alpha = self.danmakuOverlay.enabled ? 1 : 0.45
    }
    content.onLoop = { [weak self] on in
      self?.setLoopMode(on ? .single : .off)
    }
    content.onPullDown = { [weak self] progress in self?.commentsPull(progress) }
    content.onPullDownEnded = { [weak self] complete in
      self?.commentsPullEnded(complete)
    }
    content.requireClosePan(contentClosePan)
    addChild(content)
    content.view.frame = .zero
    content.view.autoresizingMask = []
    content.setReveal(0)
    view.addSubview(content.view)
    content.didMove(toParent: self)
    contentController = content
    return content
  }

  private var portraitCloseReady: Bool {
    if portraitStageIsTop { return portraitTransition > 0.98 }
    return portraitTransition < 0.02
  }

  private func beginHorizontalClose() {
    guard !closing, !portraitShrinking, !isLandscapePlayer,
          portraitCloseReady, !horizontalCloseActive else { return }
    horizontalCloseActive = true
    horizontalCloseProgress = 0
    portraitDragActive = true
    if let content = contentController?.view {
      contentInteractionBeforeClose = content.isUserInteractionEnabled
      content.isUserInteractionEnabled = false
    }
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    contentController?.cancelTabSwipe()
    hideControls()
    if isImmersiveHandoff {
      immersiveCloseStartFrame = videoContainer.frame
    } else if !horizontalSlideRight && !horizontalSlideLeft {
      collapseBackdrop(animated: true)
    }
  }

  private func updateHorizontalClose(_ progress: CGFloat) {
    guard horizontalCloseActive else { return }
    let p = max(0, min(1, progress))
    horizontalCloseProgress = p
    if isImmersiveHandoff {
      // Closing back into the Douyin feed grows the playing picture into the
      // feed's full-screen blurred stage instead of sliding the whole page.
      let rect = lerpRect(immersiveCloseStartFrame, view.bounds, p)
      videoContainer.frame = rect
      layoutVideoSubviews()
      danmakuOverlay.alpha = max(0, 1 - p * 2)
      contentController?.view.alpha = max(0, 1 - p * 1.5)
      topBar.alpha = 0
      bottomPanel.alpha = 0
      playButton.alpha = 0
      dim.alpha = max(0, 1 - p * 0.9)
      applyBackdrop(transform: .identity, alpha: 1)
      return
    }
    if horizontalSlideRight || horizontalSlideLeft {
      let width = max(1, view.bounds.width)
      let direction: CGFloat = horizontalSlideRight ? 1 : -1
      view.transform = CGAffineTransform(translationX: width * direction * p, y: 0)
      return
    }
    let height = max(1, view.bounds.height)
    let down = height * 0.58 * p
    view.bringSubviewToFront(videoContainer)
    videoContainer.transform = CGAffineTransform(translationX: 0, y: down)
    videoContainer.alpha = max(0, 1 - p * 0.9)
    backdropHost.transform = CGAffineTransform(translationX: 0, y: down)
    backdropHost.alpha = max(0, 1 - p * 0.7)
    contentController?.view.alpha = max(0, 1 - p * 1.5)
    topBar.alpha = 0
    bottomPanel.alpha = 0
    dim.alpha = max(0, 1 - p * 0.9)
    playButton.alpha = 0
  }

  private func finishHorizontalClose(_ shouldClose: Bool) {
    guard horizontalCloseActive else {
      if shouldClose { closeFromRightSwipe() }
      return
    }
    if isImmersiveHandoff {
      if shouldClose {
        horizontalCloseActive = false
        horizontalSlideLeft = false
        horizontalSlideRight = false
        portraitDragActive = false
        releaseContentAfterHorizontalClose()
        closePlayer(animated: false, feedback: false)
      } else {
        UIView.animate(withDuration: 0.34, delay: 0,
                       usingSpringWithDamping: 0.9,
                       initialSpringVelocity: 0.3,
                       options: [.beginFromCurrentState, .allowUserInteraction]) {
          self.danmakuOverlay.alpha = 1
          self.contentController?.view.alpha = 1
          self.dim.alpha = 1
          self.applyBackdrop(transform: .identity, alpha: 1)
          self.applyPortraitTransition(self.portraitTransition)
        } completion: { _ in
          self.horizontalCloseActive = false
          self.portraitDragActive = false
          self.horizontalSlideLeft = false
          self.horizontalSlideRight = false
          self.releaseContentAfterHorizontalClose()
          self.expandBackdrop(animated: false)
        }
      }
      return
    }
    if horizontalSlideRight || horizontalSlideLeft {
      let width = max(1, view.bounds.width)
      let direction: CGFloat = horizontalSlideRight ? 1 : -1
      if shouldClose {
        UIView.animate(withDuration: 0.24, delay: 0,
                       options: [.curveEaseIn, .beginFromCurrentState]) {
          self.view.transform = CGAffineTransform(
            translationX: width * direction, y: 0)
        } completion: { _ in
          self.horizontalCloseActive = false
          self.horizontalSlideRight = false
          self.horizontalSlideLeft = false
          self.closePlayer(animated: false, feedback: false)
        }
      } else {
        UIView.animate(withDuration: 0.36, delay: 0,
                       usingSpringWithDamping: 0.9,
                       initialSpringVelocity: 0.25,
                       options: [.beginFromCurrentState, .allowUserInteraction]) {
          self.view.transform = .identity
        } completion: { _ in
          self.horizontalCloseActive = false
          self.portraitDragActive = false
          self.horizontalSlideRight = false
          self.horizontalSlideLeft = false
          self.releaseContentAfterHorizontalClose()
          self.expandBackdrop(animated: true)
          self.applyPortraitTransition(self.portraitTransition)
        }
      }
      return
    }
    let height = max(1, view.bounds.height)
    if shouldClose {
      let finalDown = height * 0.58
      UIView.animate(withDuration: 0.30, delay: 0,
                     options: [.curveEaseIn, .beginFromCurrentState]) {
        self.videoContainer.transform = CGAffineTransform(
          translationX: 0, y: finalDown)
        self.videoContainer.alpha = 0
        self.backdropHost.transform = CGAffineTransform(
          translationX: 0, y: finalDown)
        self.backdropHost.alpha = 0
        self.contentController?.view.alpha = 0
        self.dim.alpha = 0
        self.topBar.alpha = 0
        self.bottomPanel.alpha = 0
        self.playButton.alpha = 0
      } completion: { _ in
        self.horizontalCloseActive = false
        self.closePlayer(animated: false, feedback: false)
      }
    } else {
      UIView.animate(withDuration: 0.42, delay: 0,
                     usingSpringWithDamping: 0.88,
                     initialSpringVelocity: 0.3,
                     options: [.beginFromCurrentState, .allowUserInteraction]) {
        self.videoContainer.transform = .identity
        self.videoContainer.alpha = 1
        self.backdropHost.transform = .identity
        self.backdropHost.alpha = 1
        self.contentController?.view.alpha = 1
        self.dim.alpha = 1
      } completion: { _ in
        self.horizontalCloseActive = false
        self.portraitDragActive = false
        self.releaseContentAfterHorizontalClose()
        self.expandBackdrop(animated: true)
        self.applyPortraitTransition(self.portraitTransition)
      }
    }
  }

  private func releaseContentAfterHorizontalClose() {
    guard let content = contentController?.view else { return }
    content.isUserInteractionEnabled = contentInteractionBeforeClose
  }

  private func closeFromRightSwipe() {
    guard !closing, !portraitShrinking, !isLandscapePlayer,
          portraitCloseReady else { return }
    horizontalSlideRight = true
    horizontalSlideLeft = false
    beginHorizontalClose()
    finishHorizontalClose(true)
  }

  override func viewWillTransition(to size: CGSize,
                                   with coordinator: UIViewControllerTransitionCoordinator) {
    super.viewWillTransition(to: size, with: coordinator)
    coordinator.animate(alongsideTransition: { _ in
      self.view.setNeedsLayout()
      self.view.layoutIfNeeded()
    })
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    if isMiniWindow {
      isLandscapePlayer = false
      layoutMiniWindow()
      return
    }
    let full = view.bounds
    let landscape = full.width > full.height
    let wasLandscape = isLandscapePlayer
    isLandscapePlayer = landscape
    wheel.spacingScale = landscape ? 1.0 : 1.5
    if landscape != wasLandscape {
      hideControls()
    }
    let danmakuInset: CGFloat = landscape
      ? 0 : max(76, view.safeAreaInsets.top + 52) * (1 - max(0, min(1, portraitTransition)))
    danmakuOverlay.setTopInset(danmakuInset, animated: true)
    view.backgroundColor = .clear
    let backdropBusy = openingTransition || portraitDragActive
      || portraitShrinking || horizontalCloseActive
    if !backdropBusy {
      backdropHost.frame = full
      backdrop.frame = backdropHost.bounds
      backdropVideo.frame = backdropHost.bounds
      backdropLayer.frame = backdropVideo.bounds
      backdropBlur.frame = backdropHost.bounds
      backdropDim.frame = backdropHost.bounds
    }
    backdrop.isHidden = false
    backdropVideo.isHidden = false
    backdropBlur.isHidden = false
    backdropDim.isHidden = false
    backdropDim.backgroundColor = UIColor.black.withAlphaComponent(landscape ? 0.30 : 0.42)
    dim.frame = full
    topBar.frame = CGRect(x: 0, y: view.safeAreaInsets.top, width: full.width, height: 52)

    if landscape {
      contentController?.setReveal(0)
      if !openingTransition && (panProgress <= 0.001 || closing) {
        videoContainer.frame = full
      }
      videoContainer.layer.cornerRadius = 0
      layoutVideoSubviews()
      danmakuOverlay.frame = full
      let panelHeight: CGFloat = playerPanelHeight
      let panelWidth = max(1, full.width * landscapePanelWidthRatio)
      let panelY = full.height - view.safeAreaInsets.bottom - panelHeight - 6
      bottomPanel.bounds = CGRect(x: 0, y: 0, width: panelWidth, height: panelHeight)
      bottomPanel.center = CGPoint(x: full.midX, y: panelY + panelHeight / 2)
      seekBubble.frame = CGRect(x: full.midX - 40, y: panelY - 27,
                                width: 80, height: 21)
    } else {
      if !portraitDragActive && !portraitSettling && !openingTransition
        && !portraitShrinking && !horizontalCloseActive {
        applyPortraitTransition(portraitTransition)
      } else {
        layoutVideoSubviews()
      }
    }

    bottomPanel.layoutIfNeeded()
    grid.setNeedsDisplay()
    if isMiniWindow || isSystemPip || !showsDanmakuLog {
      danmakuLogPanel.isHidden = true
    } else if !danmakuLogHidden {
      danmakuLogPanel.isHidden = false
      view.bringSubviewToFront(danmakuLogPanel)
    }
    if volumeSlider == nil {
      volumeSlider = findVolumeSlider(in: volumeView)
    }
  }

  private func loadQuality(_ qn: Int, upgrade: Bool = false) {
    let qn = PlaybackSettings.clampQuality(qn)
    currentQuality = qn
    loadToken += 1
    let token = loadToken
    let requestStarted = BiiBiiAgentTrace.now
    BiiBiiAgentTrace.mark(
      "player",
      "loadQuality qn=\(qn) upgrade=\(upgrade) bvid=\(item.bvid) cid=\(item.cid) ep=\(item.epId)")
    if !upgrade && !upgradeAdopted {
      upgradePending = false
      upgradeGeneration += 1
      upgradeEngine?.stop()
    }
    if !upgrade {
      firstFrameAt = nil
      engine.loadStageNote = "正在请求播放地址…"
      applyLoadStatus(VideoLoadStatus(phase: .connecting, bytesPerSecond: 0))
      loadingView.show("正在请求播放地址…", detail: "\(qn)P · \(item.bvid)")
      // Do not leave the previous track's audio playing underneath the
      // "switching quality" poster/spinner.
      engine.suspendAudio()
    }
    if item.roomId > 0 {
      qualityLabel.text = "LIVE"
      wheel.isHidden = true
      grid.isHidden = true
      bottomPanel.isHidden = true
      speedLabel.isHidden = true
      danmakuToggle.isHidden = true
      danmakuSend.isHidden = true
      danmakuOverlay.isHidden = true
      liveChat.isHidden = false
      startLiveChat()
      BiliAPI.shared.liveRoom(roomId: item.roomId) { [weak self] result in
        guard let self = self, token == self.loadToken else { return }
        switch result {
        case .success(let source):
          if !source.title.isEmpty { self.titleLabel.text = source.title }
          if !source.owner.isEmpty { self.ownerLabel.text = source.owner }
          self.engine.load(
            url: source.url,
            headers: BiliAPI.shared.mediaHeaders,
            autoplay: true,
            muted: false,
            loop: false
          )
        case .failure(let error):
          self.loadingView.showError(error.localizedDescription + "\n轻点重试")
        }
      }
      return
    }
    let completion: (Result<PlaySource, Error>) -> Void = { [weak self] result in
      guard let self = self, token == self.loadToken else { return }
      switch result {
      case .success(let source):
        // Compare the resolved upgrade against what is actually playing.
        // Setting currentQuality first made an upgrade from the 720P
        // progressive handoff to 1080P+ compare 112 <= 112 and skip itself.
        let playingQuality = self.currentQuality
        self.qualityLabel.text = source.qualityLabel.isEmpty ? "\(qn)P" : source.qualityLabel
        if source.quality > 0 {
          self.currentQuality = source.quality
          PlaybackSettings.effectiveQuality = source.quality
        }
        if !source.availableQn.isEmpty {
          self.availableQualities = source.availableQn
        }
        BiiBiiAgentTrace.mark(
          "player",
          "source qn=\(qn) upgrade=\(upgrade) label=\(source.qualityLabel) host=\(URL(string: source.url)?.host ?? "?") \(BiiBiiAgentTrace.since(requestStarted))")
        if upgrade {
          if source.quality > 0, source.quality <= playingQuality {
            BiiBiiAgentTrace.mark(
              "player",
              "skip upgrade quality=\(source.quality) current=\(playingQuality)")
          } else {
            self.prepareQualityUpgrade(source)
          }
        } else {
          let startAt = self.resumePosition()
          BiiBiiAgentTrace.mark("player", "startAt \(String(format: "%.1f", startAt))")
          self.resolutionRetryUsed = false
          self.engine.load(
            url: source.url,
            backup: source.backup,
            backups: source.backups,
            audio: source.audio,
            audioBackup: source.audioBackup,
            audioBackups: source.audioBackups,
            headers: BiliAPI.shared.mediaHeaders,
            autoplay: !self.userPaused,
            muted: false,
            loop: self.loopMode == .single,
            startAt: startAt,
            bitrate: source.bitrate,
            qualityLabel: source.qualityLabel
          )
          if self.userPaused { self.engine.pause() }
        }
        self.adoptPlaybackCid(source.cid)
      case .failure(let error):
        BiiBiiAgentTrace.mark(
          "player",
          "source FAIL qn=\(qn) upgrade=\(upgrade) \(BiiBiiAgentTrace.since(requestStarted)) \(error.localizedDescription)")
        if upgrade {
          if let next = PlaybackSettings.nextQualityBelow(qn) {
            self.loadQuality(next, upgrade: true)
          }
          return
        }
        let message = error.localizedDescription
        let transient = message.contains("网络") || message.contains("拦截")
          || message.contains("超时") || message.contains("接口")
          || message.contains("无法获取播放地址")
        if !self.resolutionRetryUsed && transient {
          // The resolver already walked its quality and platform ladder. Wait
          // briefly and retry once from the same ceiling instead of dropping
          // straight to 360P.
          self.resolutionRetryUsed = true
          self.loadingView.hide()
          self.loadingView.show("正在重试…")
          DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { [weak self] in
            guard let self = self, !self.closing, token == self.loadToken else { return }
            self.loadQuality(qn)
          }
        } else {
          self.loadingView.showError(message + "\n轻点重试")
        }
      }
    }
    if item.epId > 0 {
      BiliAPI.shared.playPgc(epId: item.epId, bvid: item.bvid, cid: item.cid, qn: qn, completion: completion)
    } else {
      BiliAPI.shared.playQuality(item, qn: qn, completion: completion)
    }
  }

  /// Start with the progressive MP4 so the first frame appears in a few
  /// seconds, then upgrade to the selected DASH track in the background.
  /// A full DASH track can spend 10s+ reading its index before ready, which
  /// leaves the viewer on "connecting CDN" with no picture.
  private func loadInitialQuality(_ qn: Int) {
    // One stream everywhere: the same DASH 1080P track as the feed. No 720P
    // fast-start track and no automatic upgrade, so playback cannot switch
    // resolution underneath the viewer.
    loadQuality(min(80, PlaybackSettings.clampQuality(qn)))
  }

  @objc private func retryPlayback() {
    guard !closing else { return }
    loadingView.hide()
    resolutionRetryUsed = false
    mediaRefreshCount = 0
    loadInitialQuality(item.roomId > 0 ? currentQuality : ThemeManager.shared.quality)
  }

  /// Called when every media URL handed to AVPlayer failed. Bust the cached
  /// signed URL, resolve a fresh one (with new mirrors), and resume at the
  /// same position. Returns false when a retry is not possible so the caller
  /// can show the original error.
  private func refreshMediaSource(resumeAt: Double) -> Bool {
    guard mediaRefreshCount < 2, item.roomId == 0, !item.bvid.isEmpty else {
      return false
    }
    mediaRefreshCount += 1
    let progressive = mediaRefreshCount >= 2
    BiiBiiAgentTrace.mark(
      "player",
      "media retry \(mediaRefreshCount) progressive=\(progressive) qn=\(currentQuality)")
    let completion: (Result<PlaySource, Error>) -> Void = { [weak self] result in
      guard let self = self, !self.closing else { return }
      switch result {
      case .success(let source):
        let at = resumeAt > 1 ? resumeAt : self.resumePosition()
        BiiBiiAgentTrace.mark(
          "player",
          "media retry got host=\(URL(string: source.url)?.host ?? "?") at=\(String(format: "%.1f", at))")
        self.loadingView.hide()
        self.engine.load(
          url: source.url,
          backup: source.backup,
          backups: source.backups,
          audio: source.audio,
          audioBackup: source.audioBackup,
          audioBackups: source.audioBackups,
          headers: BiliAPI.shared.mediaHeaders,
          autoplay: !self.userPaused,
          muted: false,
          loop: self.loopMode == .single,
          startAt: at,
          bitrate: source.bitrate,
          qualityLabel: source.qualityLabel
        )
        if self.userPaused { self.engine.pause() }
      case .failure(let error):
        self.loadingView.showError(error.localizedDescription + "\n轻点重试")
      }
    }
    if progressive {
      if item.epId > 0 {
        BiliAPI.shared.playPgcProgressive(
          epId: item.epId, bvid: item.bvid, cid: item.cid,
          qn: currentQuality, completion: completion)
      } else {
        BiliAPI.shared.playProgressiveQuality(
          item, qn: min(64, currentQuality), completion: completion)
      }
    } else {
      BiliAPI.shared.refreshPlay(
        item, qn: currentQuality, completion: completion)
    }
    return true
  }

  private func prepareQualityUpgrade(_ source: PlaySource) {
    guard !upgradeAdopted, let upgrade = upgradeEngine else { return }
    guard handoffLowReady else {
      pendingUpgradeSource = source
      return
    }
    pendingUpgradeLabel = qualityLabel.text ?? ""
    upgradePending = true
    upgradeGeneration += 1
    upgrade.load(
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
      startAt: 0,
      isPreload: true,
      bitrate: source.bitrate,
      qualityLabel: source.qualityLabel
    )
  }

  private func attemptUpgradeSwap() {
    guard upgradePending, !upgradeAdopted, !closing,
          let upgrade = upgradeEngine,
          upgrade.player.currentItem?.status == .readyToPlay else { return }
    if portraitDragActive || portraitShrinking || horizontalCloseActive {
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { [weak self] in
        self?.attemptUpgradeSwap()
      }
      return
    }
    upgradePending = false
    seekUpgrade(upgrade, attempts: 0, generation: upgradeGeneration)
  }

  private func seekUpgrade(_ upgrade: VideoEngine, attempts: Int, generation: Int) {
    guard !closing, !upgradeAdopted, generation == upgradeGeneration else { return }
    let target = engine.currentTime
    upgrade.seek(to: target, resume: false) { [weak self] in
      DispatchQueue.main.async {
        guard let self = self, !self.closing, !self.upgradeAdopted,
              generation == self.upgradeGeneration else { return }
        let live = self.engine.currentTime
        if attempts < 1, abs(live - upgrade.currentTime) > 0.28 {
          self.seekUpgrade(upgrade, attempts: attempts + 1, generation: generation)
          return
        }
        self.adoptUpgrade(upgrade)
      }
    }
  }

  private func adoptUpgrade(_ upgrade: VideoEngine) {
    guard !upgradeAdopted else { return }
    upgradeAdopted = true
    upgradePending = false
    let previous = engine
    let shouldPlay = previous.isPlaying
    previous.onTime = nil
    previous.onPlaying = nil
    previous.onReady = nil
    previous.onError = nil
    previous.onLoadStatus = nil
    previous.onPipStart = nil
    previous.onPipClose = nil
    previous.onPipRestore = nil
    previous.pause()
    previous.stopPip()
    previous.stop()
    engine = upgrade
    upgrade.promoteToCurrent()
    upgrade.setLoop(loopMode == .single)
    upgrade.onLoadStatus = { [weak self] status in
      self?.applyLoadStatus(status)
    }
    loadingView.hide()
    backdropLayer.player = upgrade.player
    poster.isHidden = true
    loadingView.hide()
    backdropVideo.alpha = 1
    upgrade.setMuted(false)
    playerView.alpha = 0
    upgradeView?.frame = videoContainer.bounds
    upgradeView?.alpha = 1
    if shouldPlay {
      upgrade.play()
      applyPlaying(true)
    } else {
      upgrade.pause()
      applyPlaying(false)
    }
    upgrade.enablePiP()
    upgrade.onPipStart = { [weak self] in self?.systemPipDidStart() }
    upgrade.onPipClose = { [weak self] in self?.closeFromPip() }
    upgrade.onPipRestore = { [weak self] in
      self?.closing = false
      self?.videoContainer.isHidden = false
      self?.restoreFromSystemPiP(stopPip: false)
    }
    qualityLabel.text = pendingUpgradeLabel
    applyLoopMode()
    view.setNeedsLayout()
  }

  @objc private func cycleQuality() {
    if item.roomId > 0 { return }
    let ladder = PlaybackSettings.qualityCandidates(
      upTo: ThemeManager.shared.quality)
    guard !ladder.isEmpty else { return }
    if let index = ladder.firstIndex(of: currentQuality),
       index + 1 < ladder.count {
      loadQuality(ladder[index + 1])
    } else if let best = ladder.first {
      loadQuality(best)
    }
  }

  private func startLiveChat() {
    guard item.roomId > 0 else { return }
    liveSocket.onMessage = { [weak self] user, text in
      guard let self = self else { return }
      var message = LiveMessage()
      message.user = user
      message.text = text
      self.liveMessages.append(message)
      if self.liveMessages.count > 7 {
        self.liveMessages.removeFirst(self.liveMessages.count - 7)
      }
      self.liveChat.setMessages(self.liveMessages)
    }
    BiliAPI.shared.liveDanmuInfo(roomId: item.roomId) { [weak self] result in
      guard let self = self else { return }
      switch result {
      case .success(let info):
        NSLog("[BiiBiiAgent] live token ok host=%@ port=%d", info.1, info.2)
        self.liveSocket.connect(roomId: self.item.roomId, token: info.0, host: info.1, port: info.2)
      case .failure(let error):
        NSLog("[BiiBiiAgent] live token failed %@", error.localizedDescription)
        var message = LiveMessage()
        message.user = "提示"
        message.text = "弹幕暂时不可用"
        self.liveMessages = [message]
        self.liveChat.setMessages(self.liveMessages)
      }
    }
  }

  private func stopLiveChat() {
    liveSocket.close()
    liveMessages.removeAll()
    liveChat.setMessages([])
  }

  func stopForLogout() {
    closing = true
    NowPlayingController.shared.deactivate(self)
    stopLoadFeedbackTimer()
    stopLiveChat()
    stopProgressLink()
    cancelUpgradePreload()
    loadingView.hide()
    danmakuErrorView.hide()
    cancelDanmakuHold()
    danmakuOverlay.load(cid: 0)
    engine.stop()
    engine.stopPip()
    view.layer.removeAllAnimations()
  }

  deinit {
    NowPlayingController.shared.deactivate(self)
    progressLink?.invalidate()
    openingTimer?.invalidate()
    cidResolveWork?.cancel()
    if let observer = activeObserver {
      NotificationCenter.default.removeObserver(observer)
    }
    if let observer = backgroundWatchObserver {
      NotificationCenter.default.removeObserver(observer)
    }
  }

  @objc private func cycleSpeed() {
    let values: [Float] = [1, 1.25, 1.5, 2]
    speedIndex = (speedIndex + 1) % values.count
    let value = values[speedIndex]
    engine.setRate(value)
    speedLabel.text = value == 1 ? "1.0x" : "\(value)x"
  }

  @objc private func followTapped() {
    let mid = item.mid
    guard mid > 0, followButton.isEnabled else { return }
    let next = !following
    followButton.isEnabled = false
    BiliAPI.shared.follow(mid: mid, on: next) { [weak self] ok in
      guard let self = self else { return }
      self.followButton.isEnabled = true
      guard ok else { return }
      FollowStateStore.set(mid: mid, followed: next)
      self.following = next
      self.updateFollowButton()
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  private func refreshFollowState() {
    let mid = item.mid
    guard mid > 0 else { return }
    if let cached = FollowStateStore.cached(mid: mid) {
      following = cached
      updateFollowButton()
    }
    let token = FollowStateStore.beginRefresh(mid: mid)
    BiliAPI.shared.followState(mid: mid) { [weak self] followed in
      guard let self = self, let followed = followed, self.item.mid == mid else {
        return
      }
      guard FollowStateStore.applyRemote(mid: mid, followed: followed,
                                         token: token) else { return }
      self.following = followed
      self.updateFollowButton()
    }
  }

  private func updateFollowButton() {
    followButton.setTitle(following ? "已关注" : "关注", for: .normal)
    followButton.alpha = following ? 0.6 : 1
  }

  @objc private func followStateChanged(_ note: Notification) {
    let changedMid = (note.userInfo?["mid"] as? Int64)
      ?? (note.userInfo?["mid"] as? NSNumber)?.int64Value ?? 0
    guard changedMid > 0, changedMid == item.mid,
          let raw = note.userInfo?["followed"] else { return }
    let followed = (raw as? Bool) ?? ((raw as? NSNumber)?.boolValue)
    guard let followed = followed else { return }
    following = followed
    updateFollowButton()
  }

  private func adoptPlaybackCid(_ cid: Int64) {
    guard item.roomId == 0, cid > 0 else { return }
    if item.cid != cid {
      BiiBiiAgentTrace.mark(
        "player", "cid \(item.cid) -> \(cid) bvid=\(item.bvid)")
      appendDanmakuLog("已确认 CID=\(cid)")
      item.cid = cid
      cidResolveWork?.cancel()
      cidResolveWork = nil
      missingCidReported = false
      dismissDanmakuAlert()
    }
    loadDanmaku(cid: cid)
  }

  @objc private func toggleDanmaku() {
    let enabled = !danmakuOverlay.enabled
    danmakuOverlay.setEnabled(enabled)
    if enabled {
      loadDanmaku(cid: item.cid)
      danmakuOverlay.setTime(engine.currentTime)
    }
    UserDefaults.standard.set(enabled, forKey: "danmaku_enabled")
    danmakuToggle.alpha = enabled ? 1 : 0.45
  }

  @objc private func sendDanmakuTapped() {
    guard item.cid > 0 else { return }
    let alert = UIAlertController(title: "发弹幕", message: nil, preferredStyle: .alert)
    alert.addTextField { field in
      field.placeholder = "发一条弹幕"
      field.clearButtonMode = .whileEditing
    }
    alert.addAction(UIAlertAction(title: "取消", style: .cancel))
    alert.addAction(UIAlertAction(title: "发送", style: .default) { [weak self, weak alert] _ in
      guard let self = self else { return }
      let text = alert?.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
      guard !text.isEmpty else { return }
      let progress = Int64(max(0, self.engine.currentTime) * 1000)
      BiliAPI.shared.sendDanmaku(cid: self.item.cid, message: text, progressMs: progress)
    })
    present(alert, animated: true)
  }

  @objc private func handleSingleTap() {
    if isMiniWindow {
      exitMiniWindow()
      return
    }
    if !isLandscapePlayer && portraitStageIsTop {
      if bottomPanel.alpha > 0.01 {
        hideControls()
      }
      if !closing, !portraitShrinking, !portraitSettling,
         !portraitDragActive, !openingTransition, !horizontalCloseActive {
        settlePortrait(top: false, animated: true)
      }
      return
    }
    let visible = bottomPanel.alpha > 0.5 && !bottomPanel.isHidden
    if visible {
      hideControls()
    } else {
      showControls()
    }
  }

  @objc private func handleDoubleTap() {
    if userPaused {
      userPaused = false
      engine.play()
      applyPlaying(true)
    } else if engine.isPlaying || mediaLoadActive {
      userPaused = true
      engine.pause()
      applyPlaying(false)
    } else {
      userPaused = false
      engine.play()
      applyPlaying(true)
    }
  }

  private func showControls() {
    guard !isMiniWindow, isLandscapePlayer || !portraitStageIsTop else { return }
    controlsVisible = true
    bottomPanel.isUserInteractionEnabled = true
    UIView.animate(withDuration: panelShowDuration, delay: 0,
                   options: [.curveEaseOut, .beginFromCurrentState, .allowUserInteraction]) {
      self.bottomPanel.alpha = 1
      self.bottomPanel.transform = .identity
    }
  }

  private func hideControls() {
    controlsVisible = false
    seekBubble.isHidden = true
    UIView.animate(withDuration: panelHideDuration * panelHideScale, delay: 0,
                   options: [.curveEaseInOut, .beginFromCurrentState, .allowUserInteraction]) {
      self.bottomPanel.alpha = 0
      self.bottomPanel.transform = CGAffineTransform(
        translationX: 0, y: self.panelSlideDistance)
    } completion: { _ in
      if !self.controlsVisible {
        self.bottomPanel.isUserInteractionEnabled = false
      }
    }
  }

  @objc private func longPress(_ gesture: UILongPressGestureRecognizer) {
    switch gesture.state {
    case .began:
      guard engine.isPlaying else { return }
      engine.setRate(2.0)
      speedFeedback.impactOccurred(intensity: 1.0)
      speedFeedback.prepare()
    case .ended, .cancelled, .failed:
      engine.setRate(1.0)
    default:
      break
    }
  }

  @objc private func handleContentClosePan(_ gesture: UIPanGestureRecognizer) {
    let reference = view.superview ?? view
    let width = max(1, view.bounds.width)
    let translation = gesture.translation(in: reference)
    switch gesture.state {
    case .began:
      horizontalSlideLeft = contentCloseStartX > width * 5.0 / 6.0
      horizontalSlideRight = !horizontalSlideLeft
      view.transform = .identity
      beginHorizontalClose()
    case .changed:
      let direction: CGFloat = horizontalSlideLeft ? -1 : 1
      updateHorizontalClose(max(0, min(1, translation.x * direction / width)))
    case .ended, .cancelled:
      guard horizontalCloseActive else { return }
      let velocity = gesture.velocity(in: reference).x
      let far = horizontalSlideLeft
        ? -translation.x > width * 0.22
        : translation.x > width * 0.22
      let fast = horizontalSlideLeft ? velocity < -380 : velocity > 380
      finishHorizontalClose(far || fast)
    default:
      break
    }
  }

  @objc private func handlePan(_ gesture: UIPanGestureRecognizer) {
    if portraitShrinking || isMiniWindow || horizontalCloseActive { return }
    let reference = view.superview ?? view
    let translation = gesture.translation(in: reference)
    switch gesture.state {
    case .began:
      closeSwipe = false
      landscapeDrag = false
      landscapeAdjusting = false
      landscapeControl = .none
      portraitUpDrag = false
      portraitRestoreDrag = false
      portraitDownClose = false
      panDirectionDecided = false
      portraitDragActive = true
      let wasSettling = portraitSettling
      portraitSettleToken += 1
      portraitSettling = false
      if wasSettling {
        videoContainer.layer.removeAllAnimations()
        bottomPanel.layer.removeAllAnimations()
        contentController?.view.layer.removeAllAnimations()
        danmakuOverlay.layer.removeAllAnimations()
        portraitTransition = portraitStageIsTop ? 1 : 0
        applyPortraitTransition(portraitTransition)
      }
      portraitDragBase = portraitTransition
      panStartFrame = videoContainer.frame
      panProgress = 0
      view.transform = .identity
      view.layer.cornerRadius = 0
      if isLandscapePlayer {
        let x = gesture.location(in: view).x
        let width = max(1, view.bounds.width)
        if x < width / 3.0 {
          landscapeControl = .brightness
          landscapeStartValue = Float(UIScreen.main.brightness)
        } else if x > width * 2.0 / 3.0 {
          landscapeControl = .volume
          if volumeSlider == nil {
            volumeSlider = findVolumeSlider(in: volumeView)
          }
          landscapeStartValue = volumeSlider?.value ?? 0.5
        }
      }
      let velocity = gesture.velocity(in: videoContainer)
      if abs(velocity.x) > abs(velocity.y) && abs(velocity.x) > 80 {
        panDirectionDecided = true
      }
    case .changed:
      if !panDirectionDecided {
        let threshold: CGFloat = 12
        if abs(translation.x) > threshold || abs(translation.y) > threshold {
          if abs(translation.x) > abs(translation.y) * 1.15 {
            panDirectionDecided = true
          } else if !isLandscapePlayer {
            panDirectionDecided = true
            if translation.y < 0 {
              portraitUpDrag = true
            } else if portraitDragBase <= 0.02 {
              portraitDownClose = true
            } else {
              portraitRestoreDrag = true
            }
          } else {
            panDirectionDecided = true
            if landscapeControl != .none {
              landscapeAdjusting = true
              hideControls()
            } else {
              // A vertical swipe in the middle of the landscape stage now
              // returns to the half-screen player instead of minimizing.
              landscapeDrag = true
            }
          }
        }
      }
      if closeSwipe {
        if !horizontalCloseActive {
          horizontalSlideRight = true
          beginHorizontalClose()
        }
        let width = max(1, view.bounds.width)
        updateHorizontalClose(max(0, min(1, translation.x / width)))
        return
      }
      if isLandscapePlayer && landscapeAdjusting {
        applyVerticalControl(translation, control: landscapeControl,
                             base: landscapeStartValue)
        return
      }
      if isLandscapePlayer && landscapeDrag {
        // The return animation runs on release; do not shrink the stage
        // continuously while the finger is down.
        return
      }
      if portraitDownClose {
        // A downward swipe from portrait full screen returns to the
        // half-screen stage, exactly like the upward gesture.
        let rects = portraitVideoRects()
        let distance = max(120, rects.center.minY - rects.top.minY)
        let p = portraitDragBase + abs(translation.y) / distance
        applyPortraitTransition(max(0, min(1, p)))
        return
      }
      guard !isLandscapePlayer || landscapeDrag else { return }
      if !isLandscapePlayer {
        let rects = portraitVideoRects()
        let distance = max(120, rects.center.minY - rects.top.minY)
        if portraitUpDrag || portraitRestoreDrag {
          let p = portraitDragBase - translation.y / distance
          applyPortraitTransition(max(0, min(1, p)))
        }
        return
      }
      let down = max(0, translation.y)
      let maxDistance = max(120, view.bounds.height * 0.52)
      panProgress = min(1, down / maxDistance)
      let full = view.bounds
      let targetW = full.width - 48
      let targetH = targetW * 9.0 / 16.0
      let target = CGRect(
        x: 24,
        y: view.safeAreaInsets.top + 12,
        width: targetW,
        height: targetH
      )
      let p = panProgress
      let rect = CGRect(
        x: full.minX + (target.minX - full.minX) * p,
        y: full.minY + (target.minY - full.minY) * p,
        width: full.width + (target.width - full.width) * p,
        height: full.height + (target.height - full.height) * p
      )
      videoContainer.frame = rect
      topBar.alpha = 1 - p
      bottomPanel.alpha = 1 - p
      playButton.alpha = 0
      dim.alpha = 1 - p * 0.5
    case .ended, .cancelled:
      let endVelocity = gesture.velocity(in: view)
      if closeSwipe {
        closeSwipe = false
        panDirectionDecided = false
        portraitDragActive = false
        let width = max(1, view.bounds.width)
        let shouldClose = translation.x > width * 0.22 || endVelocity.x > 380
        finishHorizontalClose(shouldClose)
        return
      }
      if landscapeAdjusting {
        landscapeAdjusting = false
        landscapeControl = .none
        landscapeDrag = false
        panDirectionDecided = false
        portraitDragActive = false
        return
      }
      if portraitDownClose {
        portraitDownClose = false
        panDirectionDecided = false
        portraitDragActive = false
        settlePortrait(top: true, animated: true)
        return
      }
      if isLandscapePlayer && !landscapeDrag {
        landscapeDrag = false
        landscapeControl = .none
        panDirectionDecided = false
        portraitDragActive = false
        return
      }
      landscapeDrag = false
      landscapeControl = .none
      if !isLandscapePlayer {
        let rects = portraitVideoRects()
        let distance = max(120, rects.center.minY - rects.top.minY)
        if portraitUpDrag || portraitRestoreDrag {
          portraitUpDrag = false
          portraitRestoreDrag = false
          panDirectionDecided = false
          let p = max(0, min(1, portraitDragBase - translation.y / distance))
          let targetTop: Bool
          if endVelocity.y < -420 {
            targetTop = true
          } else if endVelocity.y > 420 {
            targetTop = false
          } else {
            targetTop = p > 0.5
          }
          settlePortrait(top: targetTop, animated: true)
          return
        }
        panDirectionDecided = false
        portraitDragActive = false
        return
      }
      panDirectionDecided = false
      portraitDragActive = false
      // Landscape vertical swipe: rotate back and settle into the
      // half-screen stage instead of collapsing into the mini window.
      returnToHalfScreen()
    default:
      break
    }
  }

  private func selectPage(_ page: VideoPage) {
    guard page.cid > 0, page.cid != item.cid else { return }
    saveWatchProgress()
    item.cid = page.cid
    if page.duration > 0 {
      item.durationSec = page.duration
      item.duration = format(Double(page.duration))
    }
    forcePageStart = true
    lastProgressSave = 0
    lastHistoryReport = 0
    userPaused = false
    lastAppliedPlaying = false
    engine.stop()
    videoFrameReady = false
    initialSeekPending = false
    loadDanmaku(cid: page.cid)
    contentController?.setCurrentPage(page)
    loadInitialQuality(ThemeManager.shared.quality)
  }

  private func openRelatedPanel() {
    hideControls()
    ensurePlayerContent().select(.related)
  }

  func play(_ value: VideoItem, startAt: Double = 0) {
    pendingStartSeconds = max(0, startAt)
    if value.bvid == item.bvid && value.roomId == item.roomId {
      // Reopening the same item used to keep whatever tab was last selected,
      // so a minimized player could come back on 详情 instead of 评论.
      ensurePlayerContent().select(.comments)
      return
    }
    replace(with: value, feedback: false)
  }

  private func replace(with value: VideoItem, feedback: Bool = true) {
    guard value.bvid != item.bvid || value.roomId != item.roomId else { return }
    if feedback && !advancingLoop {
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
    if !advancingLoop {
      loopQueue = []
      loopIndex = 0
      loadingNextLoop = false
    }
    stopLiveChat()
    cancelUpgradePreload()
    saveWatchProgress()
    engine.stop()
    videoFrameReady = false
    initialSeekPending = false
    controlsVisible = false
    bottomPanel.alpha = 0
    bottomPanel.transform = CGAffineTransform(translationX: 0, y: panelSlideDistance)
    bottomPanel.isUserInteractionEnabled = false
    item = value
    following = false
    updateFollowButton()
    refreshFollowState()
    lastProgressSave = 0
    lastHistoryReport = 0
    userPaused = false
    lastAppliedPlaying = false
    forcePageStart = false
    closing = false
    loadingView.hide()
    poster.isHidden = false
    ImageLoader.shared.load(value.pic, into: poster)
    ImageLoader.shared.load(value.pic, into: backdrop)
    titleLabel.text = value.title
    ownerLabel.text = value.owner
    wheel.progress = 0
    grid.progress = 0
    wheel.durationSeconds = 0
    liveChat.isHidden = true
    beginDanmakuLog()
    if value.roomId == 0 {
      loadDanmaku(cid: value.cid)
    } else {
      appendDanmakuLog("直播模式，不加载视频弹幕")
      danmakuOverlay.isHidden = true
    }
    BiiBiiAgentTrace.mark(
      "player", "replace bvid=\(value.bvid) cid=\(value.cid) room=\(value.roomId)")
    currentQuality = ThemeManager.shared.quality
    contentController?.update(
      item: value,
      quality: currentQuality,
      danmaku: danmakuOverlay.enabled,
      loop: loopMode == .single,
      select: .comments
    )
    view.setNeedsLayout()
    loadInitialQuality(currentQuality)
  }

  private func openCommentsPanel() {
    let comments = CommentsPanelViewController(aid: item.aid)
    present(comments, animated: false)
    comments.view.transform = CGAffineTransform(translationX: view.bounds.width, y: 0)
    UIView.animate(withDuration: 0.34, delay: 0, options: [.curveEaseOut]) {
      comments.view.transform = .identity
    }
  }

  private func openDetailPanel() {
    hideControls()
    ensurePlayerContent().select(.detail)
  }

  private func setLoopMode(_ mode: PlaybackLoopMode) {
    loopMode = mode
    mode.store()
    applyLoopMode()
  }

  private func applyLoopMode() {
    let single = loopMode == .single
    engine.setLoop(single)
    upgradeEngine?.setLoop(single)
    engine.onEnd = { [weak self] in self?.handlePlaybackEnded() }
    upgradeEngine?.onEnd = { [weak self] in self?.handlePlaybackEnded() }
  }

  private func handlePlaybackEnded() {
    guard !closing else { return }
    if loopMode == .off {
      userPaused = true
      engine.pause()
      engine.seek(to: 0, resume: false)
      applyPlaying(false)
      return
    }
    guard loopMode == .list, !loadingNextLoop else { return }
    loadingNextLoop = true
    if loopQueue.isEmpty {
      BiliAPI.shared.related(item.bvid) { [weak self] result in
        guard let self = self else { return }
        self.loadingNextLoop = false
        guard case .success(let values) = result else { return }
        self.loopQueue = values.filter {
          $0.bvid != self.item.bvid && $0.seasonId == 0 && $0.kind != "season"
        }
        self.loopIndex = 0
        self.playNextLoopItem()
      }
    } else {
      loadingNextLoop = false
      playNextLoopItem()
    }
  }

  private func playNextLoopItem() {
    guard loopMode == .list, !loopQueue.isEmpty else { return }
    if loopIndex >= loopQueue.count { loopIndex = 0 }
    let next = loopQueue[loopIndex]
    loopIndex = (loopIndex + 1) % loopQueue.count
    guard next.bvid != item.bvid else { return }
    advancingLoop = true
    replace(with: next, feedback: false)
    advancingLoop = false
  }

  @objc private func closeTapped() {
    closePlayer(animated: true)
  }

  private func cancelUpgradePreload() {
    upgradePending = false
    upgradeGeneration += 1
    if let upgrade = upgradeEngine, upgrade !== engine {
      upgrade.stop()
    }
  }

  private func closePlayer(animated: Bool, feedback: Bool = true) {
    guard !closing else { return }
    closing = true
    NowPlayingController.shared.deactivate(self)
    stopLoadFeedbackTimer()
    if feedback {
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
    if #available(iOS 16.0, *) {
      view.window?.windowScene?.requestGeometryUpdate(
        .iOS(interfaceOrientations: .portrait))
    }
    stopLiveChat()
    stopProgressLink()
    cancelUpgradePreload()
    loadingView.hide()
    danmakuErrorView.hide()
    cancelDanmakuHold()
    saveWatchProgress()
    if isImmersiveHandoff, !isMiniWindow, !isSystemPip,
       !isLandscapePlayer {
      engine.stopPip()
      animateImmersiveReturn()
      return
    }
    danmakuOverlay.load(cid: 0)
    engine.stop()
    engine.stopPip()
    if animated {
      UIView.animate(withDuration: 0.22, delay: 0, options: [.curveEaseIn], animations: {
        self.view.alpha = 0
      }) { _ in
        self.onClose?()
      }
    } else {
      onClose?()
    }
  }

  private func closeFromPip() {
    closing = true
    NowPlayingController.shared.deactivate(self)
    isSystemPip = false
    stopLiveChat()
    stopProgressLink()
    cancelUpgradePreload()
    saveWatchProgress()
    engine.stop()
    onClose?()
  }

  private var canScrubVideo: Bool {
    guard !isMiniWindow, !closing, !portraitShrinking, !horizontalCloseActive,
          !portraitDragActive, !openingTransition, engine.duration > 0 else {
      return false
    }
    return isLandscapePlayer || !portraitStageIsTop
  }

  @objc private func handleScrubPan(_ gesture: UIPanGestureRecognizer) {
    let duration = engine.duration
    guard duration > 0 else { return }
    switch gesture.state {
    case .began:
      showControls()
      scrubStartRatio = max(0, min(1, engine.currentTime / duration))
      scrubLastSeek = 0
      scrub(ratio: scrubStartRatio, finished: false, liveSeek: true)
    case .changed:
      let ratio = scrubRatio(
        for: gesture.translation(in: view).x, duration: duration)
      scrub(ratio: ratio, finished: false, liveSeek: true)
    case .ended, .cancelled:
      let ratio = scrubRatio(
        for: gesture.translation(in: view).x, duration: duration)
      scrub(ratio: ratio, finished: true)
    default:
      break
    }
  }

  private func scrubRatio(for translationX: CGFloat, duration: Double) -> Double {
    let width = max(1, view.bounds.width)
    let secondsPerWidth = max(20, min(duration * 0.25, 120))
    let seconds = Double(translationX / width) * secondsPerWidth
    return max(0, min(1, scrubStartRatio + seconds / max(0.001, duration)))
  }

  private func scrub(ratio: Double, finished: Bool, liveSeek: Bool = false) {
    let duration = engine.duration
    let value = max(0, min(1, ratio))
    if !finished {
      if !isScrubbing {
        isScrubbing = true
        scrubGeneration += 1
        cancelDanmakuHold()
        danmakuOverlay.setPlaybackActive(false, at: 0)
        if scrubLoadingShown {
          loadingView.hide()
          scrubLoadingShown = false
        }
        // Use the viewer's intent, not the momentary AVPlayer state: while a
        // stream is buffering isPlaying is false even though playback should
        // continue after the seek.
        wasPlayingBeforeScrub = !userPaused
        scrubLastSeek = 0
        engine.pauseForSeek()
      }
      if duration > 0 { wheel.durationSeconds = duration }
      wheel.progress = value
      grid.progress = value
      wheel.currentText = format(duration * value)
      seekBubble.text = formatMs(duration * value)
      seekBubble.isHidden = false
      if liveSeek, duration > 0 {
        let now = CACurrentMediaTime()
        if now - scrubLastSeek >= 0.18 {
          scrubLastSeek = now
          engine.seek(to: duration * value, resume: false, tolerance: 0.8)
        }
      }
      return
    }
    // A wheel tap can finish without a drag; capture the intent in that case
    // instead of reusing a stale flag from the previous gesture.
    let shouldResume = isScrubbing ? wasPlayingBeforeScrub : !userPaused
    seekBubble.isHidden = true
    if duration > 0 { wheel.durationSeconds = duration }
    wheel.progress = value
    grid.progress = value
    wheel.currentText = format(duration * value)
    isScrubbing = false
    wasPlayingBeforeScrub = shouldResume
    scrubGeneration += 1
    let generation = scrubGeneration
    let seekTarget = duration * value
    cancelDanmakuHold()
    danmakuOverlay.setPlaybackActive(false, at: 0)
    if shouldResume, loadingView.isHidden {
      loadingView.show("正在跳转")
      scrubLoadingShown = true
    }
    engine.seek(to: seekTarget, resume: false, tolerance: 0.25) { [weak self] in
      DispatchQueue.main.async {
        guard let self = self, self.scrubGeneration == generation,
              !self.closing else { return }
        let alreadyPlaying = self.engine.isPlaying
        if shouldResume {
          self.userPaused = false
          self.engine.play()
          self.updatePauseButton()
          if alreadyPlaying, self.videoFrameReady, !self.initialSeekPending {
            self.danmakuOverlay.setPlaybackActive(true, at: seekTarget)
          }
        } else {
          if self.scrubLoadingShown {
            self.loadingView.hide()
            self.scrubLoadingShown = false
          }
          self.userPaused = true
          self.engine.pause()
          self.applyPlaying(false)
        }
        if self.scrubLoadingShown, self.engine.isPlaying {
          self.loadingView.hide()
          self.scrubLoadingShown = false
        }
        BiiBiiAgentTrace.mark(
          "player", "scrub landed resume=\(shouldResume) at=\(Int(duration * value))s")
      }
    }
  }

  private func format(_ seconds: Double) -> String {
    guard seconds.isFinite, seconds >= 0 else { return "00:00" }
    let total = Int(seconds.rounded())
    let hours = total / 3600
    let minutes = (total % 3600) / 60
    let secs = total % 60
    if hours > 0 {
      return String(format: "%d:%02d:%02d", hours, minutes, secs)
    }
    return String(format: "%02d:%02d", minutes, secs)
  }

  private func formatMs(_ seconds: Double) -> String {
    guard seconds.isFinite, seconds >= 0 else { return "00:00.000" }
    let total = Int(seconds)
    let minutes = total / 60
    let secs = total % 60
    let millis = Int((seconds - floor(seconds)) * 1000)
    return String(format: "%02d:%02d.%03d", minutes, secs, millis)
  }

  @objc private func openProfile() {
    onProfile?(item.mid)
  }

  /// Pause before covering the player with the UP page. Returns true only when
  /// playback should continue after that page is dismissed. A video that was
  /// already paused by the viewer stays paused.
  @discardableResult
  func pauseForProfile() -> Bool {
    guard !closing, !isMiniWindow, !isSystemPip else { return false }
    let duration = engine.duration
    let atEnd = duration > 0 && engine.currentTime >= duration - 1
    let shouldResume = !userPaused && !atEnd
    userPaused = true
    engine.pause()
    applyPlaying(false)
    return shouldResume
  }

  func resumeAfterProfile() {
    guard !closing, !isMiniWindow, !isSystemPip else { return }
    userPaused = false
    engine.play()
    applyPlaying(true)
  }

  @objc private func openComments() {
    let comments = CommentsViewController(aid: item.aid)
    comments.modalPresentationStyle = .pageSheet
    present(comments, animated: true)
  }

  @objc private func like() {
    BiliAPI.shared.like(aid: item.aid, on: true) { [weak self] ok in
      guard let self = self else { return }
      self.likeButton.tintColor = ok ? NativeTheme.accent : .white
      if ok {
        BiliAPI.shared.invalidateVideoInfo(aid: self.item.aid, bvid: self.item.bvid)
      }
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  @objc private func coin() {
    BiliAPI.shared.coin(aid: item.aid) { [weak self] ok in
      self?.coinButton.tintColor = ok ? NativeTheme.warmOrange : .white
      if ok {
        BiliAPI.shared.invalidateVideoInfo(aid: self?.item.aid ?? 0,
                                           bvid: self?.item.bvid ?? "")
      }
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  @objc private func favorite() {
    BiliAPI.shared.favorite(aid: item.aid, on: true) { [weak self] ok in
      self?.favButton.tintColor = ok ? NativeTheme.warmOrange : .white
      if ok {
        BiliAPI.shared.invalidateVideoInfo(aid: self?.item.aid ?? 0,
                                           bvid: self?.item.bvid ?? "")
      }
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    if gestureRecognizer === scrubPan {
      guard canScrubVideo,
            longPressRecognizer?.state != .began,
            longPressRecognizer?.state != .changed,
            let pan = gestureRecognizer as? UIPanGestureRecognizer else {
        return false
      }
      let velocity = pan.velocity(in: videoContainer)
      let translation = pan.translation(in: videoContainer)
      return abs(translation.x) > abs(translation.y) * 1.2
        || abs(velocity.x) > abs(velocity.y) * 1.2
    }
    if gestureRecognizer === contentClosePan {
      guard !closing, !isLandscapePlayer, !isMiniWindow, portraitCloseReady,
            !portraitShrinking, !horizontalCloseActive,
            let pan = gestureRecognizer as? UIPanGestureRecognizer else {
        return false
      }
      let width = max(1, view.bounds.width)
      let translation = pan.translation(in: view)
      let velocity = pan.velocity(in: view)
      let leftZone = contentCloseStartX > width * 5.0 / 6.0
      let rightZone = contentCloseStartX < width / 6.0
      let movingLeft = translation.x < -2 || velocity.x < -80
      let movingRight = translation.x > 2 || velocity.x > 80
      guard (leftZone && movingLeft) || (rightZone && movingRight) else {
        return false
      }
      return abs(translation.x) > abs(translation.y) * 1.15
        || abs(velocity.x) > abs(velocity.y) * 1.15
    }
    if let pan = gestureRecognizer as? UIPanGestureRecognizer {
      let velocity = pan.velocity(in: videoContainer)
      let translation = pan.translation(in: videoContainer)
      if pan !== contentClosePan, canScrubVideo,
         abs(translation.x) > abs(translation.y) * 1.15
           || abs(velocity.x) > abs(velocity.y) * 1.15 {
        return false
      }
      return abs(velocity.x) > 20 || abs(velocity.y) > 20
        || abs(translation.x) > 6 || abs(translation.y) > 6
    }
    return true
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    if gestureRecognizer === contentClosePan {
      contentCloseStartX = touch.location(in: view).x
      if let content = contentController,
         content.isTouchInsideOwnerDeck(touch.view) {
        return false
      }
    }
    if gestureRecognizer === scrubPan {
      let x = touch.location(in: view).x
      let width = max(1, view.bounds.width)
      if x < width / 6.0 || x > width * 5.0 / 6.0 {
        return false
      }
    }
    if touch.view is UIControl { return false }
    if touch.view?.isDescendant(of: bottomPanel) == true { return false }
    if touch.view?.isDescendant(of: topBar) == true { return false }
    if gestureRecognizer !== contentClosePan,
       gestureRecognizer !== longPressRecognizer,
       let content = contentController,
       touch.view?.isDescendant(of: content.view) == true { return false }
    return true
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
    guard gestureRecognizer === contentClosePan || other === contentClosePan else {
      return false
    }
    let companion = gestureRecognizer === contentClosePan ? other : gestureRecognizer
    return companion is UIPanGestureRecognizer
  }
}

/// A bare SF Symbol rendered as frosted glass: the blur is masked to the glyph
/// itself, so there is no circle or panel behind it, only the frosted shape.
final class FrostedGlyphView: UIView {
  private let blur = UIVisualEffectView(
    effect: UIBlurEffect(style: .systemThinMaterialLight))
  private let glyphMask = UIImageView()
  private let glyph = UIImageView()

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
    isUserInteractionEnabled = false
    blur.isUserInteractionEnabled = false
    blur.contentView.backgroundColor = UIColor.white.withAlphaComponent(0.14)
    addSubview(blur)

    glyphMask.contentMode = .scaleAspectFit
    blur.mask = glyphMask

    glyph.contentMode = .scaleAspectFit
    glyph.tintColor = .white
    glyph.alpha = 0.5
    glyph.layer.shadowColor = UIColor.black.cgColor
    glyph.layer.shadowOpacity = 0.55
    glyph.layer.shadowRadius = 11
    glyph.layer.shadowOffset = CGSize(width: 0, height: 2)
    addSubview(glyph)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func setSymbol(_ name: String, pointSize: CGFloat) {
    let configuration = UIImage.SymbolConfiguration(
      pointSize: pointSize, weight: .semibold)
    guard let image = UIImage(
      systemName: name, withConfiguration: configuration) else { return }
    glyphMask.image = image.withTintColor(.white, renderingMode: .alwaysOriginal)
    glyph.image = image
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    blur.frame = bounds
    glyphMask.frame = blur.bounds
    glyph.frame = bounds
  }
}

// MARK: - Tutorial

extension PlayerViewController: TutorialProviding {
  var tutorialPageID: TutorialPageID { .player }

  func tutorialSteps() -> [TutorialStep] {
    var steps: [TutorialStep] = []
    let video: () -> CGRect? = { [weak self] in
      guard let self = self else { return nil }
      return self.videoContainer.convert(self.videoContainer.bounds, to: nil)
    }
    steps.append(TutorialStep(
      title: "轻点画面",
      message: "显示或隐藏控制栏。竖屏顶部再轻点会收起视频、露出评论。",
      gesture: .tap,
      target: video))
    steps.append(TutorialStep(
      title: "播放 / 暂停",
      message: "双击画面播放或暂停，和轻点不会冲突。",
      gesture: .doubleTap,
      target: video))
    steps.append(TutorialStep(
      title: "长按 2 倍速",
      message: "按住画面临时 2 倍速，松开立即恢复。",
      gesture: .longPress,
      target: video))
    steps.append(TutorialStep(
      title: "左右拖动",
      message: "在画面上左右拖可以快进/快退，松手后跳转。",
      gesture: .drag,
      target: video))
    steps.append(TutorialStep(
      title: "底部控制栏",
      message: "点清晰度标签循环清晰度，点倍速标签调倍速；进度条可以拖动。",
      gesture: .tap,
      target: { [weak self] in
        guard let self = self else { return nil }
        self.showControls()
        return self.bottomPanel.convert(self.bottomPanel.bounds, to: nil)
      },
      onWillShow: { [weak self] in self?.showControls() }))
    steps.append(TutorialStep(
      title: "返回信息流",
      message: "点左上角返回；播放器会缩小并回到原来的信息流位置。",
      gesture: .tap,
      target: { [weak self] in
        guard let self = self else { return nil }
        return self.backButton.convert(self.backButton.bounds, to: nil)
      }))
    if let content = contentController?.view, content.window != nil {
      steps.append(TutorialStep(
        title: "评论与简介",
        message: "评论和简介区域可以上下滚动；把视频往上拖也能展开评论。",
        gesture: .scroll,
        target: { [weak content] in
          guard let content = content else { return nil }
          return content.convert(content.bounds, to: nil)
        }))
    }
    return steps
  }
}
