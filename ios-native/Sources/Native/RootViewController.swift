import UIKit

final class RootViewController: UIViewController, UIGestureRecognizerDelegate {
  private let mainHost = UIView()
  private let contentView = UIView()
  private let tabBar = GlassTabBar()
  private let searchButton = UIButton(type: .system)
  private let avatarButton = UIButton(type: .system)
  private let topAvatar = UIImageView()
  private var currentChild: UIViewController?
  private var player: PlayerViewController?
  private var playerCoversHome: Bool {
    guard let player = player else { return false }
    return !player.isMiniWindow && !player.isSystemPip
  }
  private var upProfile: UpProfileViewController?
  private var profileCoveredByPlayer = false
  private var resumePlayerAfterProfile = false
  private var feed: FeedViewController?
  private var following: VideoListViewController?
  private var dynamic: DynamicViewController?
  private var messages: MessagesViewController?
  private var fish: AIViewController?
  private var moduleCache: [String: UIViewController] = [:]
  private var currentEntryID = "recommend"
  private var shareLoadingView: ShareLoadingView?
  private var shareLoadingTimeout: DispatchWorkItem?
  private var allowsHomeSearchSwipe: Bool {
    if messages != nil { return false }
    if currentChild is MessagesViewController { return false }
    return !["settings", "fish", "live", "messages", "history", "dynamic"]
      .contains(currentEntryID)
  }
  private var homeSearch: SearchViewController?
  private var homeSearchOpen = false
  private var homeSearchPan: UIPanGestureRecognizer?
  private var homeSearchStartX: CGFloat = 0
  private var homeSearchEntryDirection: CGFloat = 1
  private var homeSearchDirection: CGFloat = 1
  private var sidebar: SidebarView?
  private var sidebarProgress: CGFloat = 0
  private var sidebarDragStartProgress: CGFloat = 0
  private var sidebarEdgePan: UIScreenEdgePanGestureRecognizer?
  private var sidebarClosePan: UIPanGestureRecognizer?
  private var myController: MyViewController?
  private var feedScrollingAtEdgeTouch = false
  private var orientationObserver: NSObjectProtocol?
  private var lastLandscapeDevice: UIDeviceOrientation?
  private var playerOrientationMask: UIInterfaceOrientationMask?
  private var playerOrientationReadyAt: CFTimeInterval = 0
  private var pendingOrientationWork: DispatchWorkItem?
  private var homeLoadingView: HomeLoadingView?
  private var loginGate: LoginViewController?
  private var feedDidLoad = false

  override var preferredStatusBarStyle: UIStatusBarStyle {
    return traitCollection.userInterfaceStyle == .dark ? .lightContent : .darkContent
  }

  override var prefersHomeIndicatorAutoHidden: Bool { true }

  override var supportedInterfaceOrientations: UIInterfaceOrientationMask {
    if let player = player, !player.isMiniWindow, !player.isSystemPip {
      return playerOrientationMask ?? .allButUpsideDown
    }
    return .portrait
  }

  override var prefersStatusBarHidden: Bool {
    return false
  }

  override var childForStatusBarStyle: UIViewController? {
    if let player = player, player.isMiniWindow || player.isSystemPip { return nil }
    if profileCoveredByPlayer, let player = player { return player }
    return upProfile ?? player
  }

  override var childForStatusBarHidden: UIViewController? {
    if let player = player, player.isMiniWindow || player.isSystemPip { return nil }
    if profileCoveredByPlayer, let player = player { return player }
    return upProfile ?? player
  }

  private func setPlayerOrientation(_ landscape: Bool) {
    if #available(iOS 16.0, *) {
      setNeedsUpdateOfSupportedInterfaceOrientations()
      if let scene = view.window?.windowScene {
        scene.requestGeometryUpdate(
          .iOS(interfaceOrientations: landscape ? .landscapeRight : .portrait))
      }
    } else {
      UIViewController.attemptRotationToDeviceOrientation()
    }
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = NativeTheme.background
    ThemeManager.shared.apply()
    UIApplication.shared.isIdleTimerDisabled = true

    mainHost.backgroundColor = NativeTheme.background
    view.addSubview(mainHost)
    mainHost.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      mainHost.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      mainHost.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      mainHost.topAnchor.constraint(equalTo: view.topAnchor),
      mainHost.bottomAnchor.constraint(equalTo: view.bottomAnchor),
    ])

    contentView.backgroundColor = NativeTheme.background
    mainHost.addSubview(contentView)
    contentView.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      contentView.leadingAnchor.constraint(equalTo: mainHost.leadingAnchor),
      contentView.trailingAnchor.constraint(equalTo: mainHost.trailingAnchor),
      contentView.topAnchor.constraint(equalTo: mainHost.topAnchor),
      contentView.bottomAnchor.constraint(equalTo: mainHost.bottomAnchor),
    ])

    tabBar.onSelect = { [weak self] id in
      self?.selectEntry(id)
    }
    tabBar.onReselect = { [weak self] id in
      self?.reselectEntry(id)
    }
    mainHost.addSubview(tabBar)
    tabBar.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      tabBar.leadingAnchor.constraint(equalTo: mainHost.leadingAnchor, constant: 12),
      tabBar.trailingAnchor.constraint(equalTo: mainHost.trailingAnchor, constant: -12),
      tabBar.bottomAnchor.constraint(equalTo: mainHost.bottomAnchor, constant: -24),
    ])

    // The floating search/avatar buttons above the feed were removed by request.


    let edge = UIScreenEdgePanGestureRecognizer(
      target: self, action: #selector(handleSidebarEdge(_:)))
    edge.edges = .left
    edge.delegate = self
    edge.isEnabled = false
    view.addGestureRecognizer(edge)
    sidebarEdgePan = edge

    let closePan = UIPanGestureRecognizer(
      target: self, action: #selector(handleSidebarCloseDrag(_:)))
    closePan.delegate = self
    closePan.cancelsTouchesInView = true
    view.addGestureRecognizer(closePan)
    sidebarClosePan = closePan

    let searchEdge = UIPanGestureRecognizer(
      target: self, action: #selector(handleHomeSearchEdge(_:)))
    searchEdge.delegate = self
    // Once the edge swipe is recognised nothing underneath may also receive
    // the touch (previously the card tap opened the video at the same time).
    searchEdge.cancelsTouchesInView = true
    view.addGestureRecognizer(searchEdge)
    homeSearchPan = searchEdge
    NotificationCenter.default.addObserver(
      self, selector: #selector(sideLyingModeChanged),
      name: SideLyingMode.changed, object: nil)
    NotificationCenter.default.addObserver(
      self, selector: #selector(homeFeedLayoutChanged),
      name: HomeFeedLayout.changed, object: nil)

    BiliAPI.shared.client.prewarm()
    if BiliAPI.shared.isLoggedIn {
      BiliAPI.shared.history(page: 1) { result in
        if case .success(let items) = result {
          WatchProgressStore.shared.mergeHistory(items)
        }
      }
      bootstrapAuthenticatedUI()
    } else {
      tabBar.setHidden(true, animated: false)
      searchButton.isHidden = true
      avatarButton.isHidden = true
    }
  }

  override func viewDidAppear(_ animated: Bool) {
    super.viewDidAppear(animated)
    ThemeManager.shared.apply()
    updateTabBarStyle()
    ClipboardShareWatcher.shared.onOpen = { [weak self] target in
      self?.openShared(target)
    }
    ClipboardShareWatcher.shared.onBusy = { [weak self] busy in
      DispatchQueue.main.async {
        if busy {
          self?.showShareLoading()
        } else {
          self?.hideShareLoading()
        }
      }
    }
    ClipboardShareWatcher.shared.start()
    TutorialCoordinator.shared.register(root: self)
    if !BiliAPI.shared.isLoggedIn && loginGate == nil &&
       presentedViewController == nil && currentChild == nil {
      presentLoginGate()
    }
  }

  override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
    super.traitCollectionDidChange(previousTraitCollection)
    setNeedsStatusBarAppearanceUpdate()
    tabBar.setNeedsDisplay()
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    let searchPath = UIBezierPath(
      roundedRect: searchButton.bounds, cornerRadius: 12).cgPath
    searchButton.layer.shadowPath = searchPath
    let avatarPath = UIBezierPath(
      roundedRect: avatarButton.bounds, cornerRadius: 12).cgPath
    avatarButton.layer.shadowPath = avatarPath
  }

  private func showHomeLoading() {
    guard homeLoadingView == nil, !feedDidLoad else { return }
    let loading = HomeLoadingView()
    loading.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(loading)
    NSLayoutConstraint.activate([
      loading.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      loading.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      loading.topAnchor.constraint(equalTo: view.topAnchor),
      loading.bottomAnchor.constraint(equalTo: view.bottomAnchor),
    ])
    view.bringSubviewToFront(loading)
    tabBar.setHidden(true, animated: false)
    homeLoadingView = loading
    loading.start()
  }

  private func handleInitialFeedLoaded() {
    feedDidLoad = true
    guard let loading = homeLoadingView else { return }
    homeLoadingView = nil
    loading.finish { [weak self, weak loading] in
      loading?.removeFromSuperview()
      guard let self = self else { return }
      let chromeHidden = self.playerCoversHome || self.homeSearchOpen
      self.tabBar.setHidden(chromeHidden, animated: false)
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
        guard let self = self, self.view.window != nil,
              BiliAPI.shared.isLoggedIn, self.loginGate == nil,
              self.presentedViewController == nil else { return }
        TutorialCoordinator.shared.firstLaunchIfNeeded(from: self)
      }
    }
  }

  private func bootstrapAuthenticatedUI() {
    guard BiliAPI.shared.isLoggedIn else { return }
    feedDidLoad = false
    currentEntryID = "recommend"
    selectEntry("recommend")
    showHomeLoading()
  }

  private func presentLoginGate() {
    guard loginGate == nil, presentedViewController == nil, currentChild == nil else { return }
    let login = LoginViewController()
    login.modalPresentationStyle = .fullScreen
    login.cancellable = false
    login.onLogin = { [weak self] in
      guard let self = self else { return }
      self.loginGate = nil
      self.dynamic?.reload()
      NotificationCenter.default.post(name: BiliAPI.accountChanged, object: nil)
      self.bootstrapAuthenticatedUI()
    }
    loginGate = login
    tabBar.setHidden(true, animated: false)
    searchButton.isHidden = true
    avatarButton.isHidden = true
    present(login, animated: true)
  }

  private func presentLoginGateAfterTeardown(attempt: Int = 0) {
    guard !BiliAPI.shared.isLoggedIn, loginGate == nil else { return }
    if let presented = presentedViewController {
      if attempt == 0 {
        presented.dismiss(animated: false)
      }
      guard attempt < 12 else { return }
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in
        self?.presentLoginGateAfterTeardown(attempt: attempt + 1)
      }
      return
    }
    if currentChild != nil {
      guard attempt < 12 else { return }
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in
        self?.presentLoginGateAfterTeardown(attempt: attempt + 1)
      }
      return
    }
    presentLoginGate()
  }

  private func returnToLoginGate() {
    ProfileCache.clearAccount()
    teardownAuthenticatedUI()
    presentLoginGateAfterTeardown()
  }

  private func teardownAuthenticatedUI() {
    pendingOrientationWork?.cancel()
    pendingOrientationWork = nil
    if let controller = player {
      player = nil
      controller.stopForLogout()
      controller.willMove(toParent: nil)
      controller.view.removeFromSuperview()
      controller.removeFromParent()
    }
    playerOrientationMask = nil
    playerOrientationReadyAt = 0
    profileCoveredByPlayer = false
    resumePlayerAfterProfile = false
    endOrientationTracking()
    if let my = myController {
      myController = nil
      my.willMove(toParent: nil)
      my.view.removeFromSuperview()
      my.removeFromParent()
    }
    if let page = upProfile {
      upProfile = nil
      page.willMove(toParent: nil)
      page.view.removeFromSuperview()
      page.removeFromParent()
    }
    homeSearchOpen = false
    if let search = homeSearch {
      search.view.isHidden = true
      search.view.transform = .identity
      search.resignKeyboard()
      search.reset()
    }
    if let sidebar = sidebar {
      sidebar.removeFromSuperview()
      self.sidebar = nil
    }
    sidebarProgress = 0
    setRecedeProgress(0)
    if let controller = messages {
      messages = nil
      if currentChild !== controller {
        controller.willMove(toParent: nil)
        controller.view.removeFromSuperview()
        controller.removeFromParent()
      }
    }
    feed?.shutdown()
    if let child = currentChild {
      currentChild = nil
      child.willMove(toParent: nil)
      child.view.removeFromSuperview()
      child.removeFromParent()
    }
    contentView.subviews.forEach { $0.removeFromSuperview() }
    if let loading = homeLoadingView {
      homeLoadingView = nil
      loading.removeFromSuperview()
    }
    hideShareLoading()
    feed = nil
    following = nil
    dynamic = nil
    fish = nil
    moduleCache.removeAll()
    feedDidLoad = false
    currentEntryID = "recommend"
    tabBar.setHidden(true, animated: false)
    searchButton.isHidden = true
    avatarButton.isHidden = true
    updateTabBarStyle()
    setNeedsStatusBarAppearanceUpdate()
  }

  private func makeFeed() -> FeedViewController {
    if let feed = feed { return feed }
    let controller = FeedViewController()
    controller.onOpen = { [weak self] item, cell in
      self?.openPlayer(item, from: cell)
    }
    controller.onOpenPreview = { [weak self] item, cell, preview in
      self?.openPlayer(item, from: cell, preview: preview)
    }
    controller.onProfile = { [weak self] mid in
      self?.openProfile(mid)
    }
    controller.onSearchOpen = { [weak self] item in
      self?.openPlayer(item, from: nil)
    }
    controller.onSearchUser = { [weak self] mid in
      self?.openProfile(mid)
    }
    controller.onSearchSeason = { [weak self] seasonId, title in
      guard let self = self, seasonId > 0 else { return }
      self.presentModule(from: self, mode: .season, target: seasonId,
                         title: title.isEmpty ? "番剧" : title)
    }
    controller.onSeason = { [weak self] item in
      guard let self = self else { return }
      let title = item.title.isEmpty ? "番剧" : item.title
      self.presentModule(from: self, mode: .season, target: item.seasonId, title: title)
    }
    controller.onSidebar = { [weak self] in
      self?.openMy()
    }
    controller.onSidebarPanBegan = {}
    controller.onSidebarPanChanged = { _ in }
    controller.onSidebarPanEnded = { [weak self] translation, velocity in
      guard let self = self else { return }
      let width = max(1, self.view.bounds.width)
      if translation > width * 0.22 || velocity > 350 {
        self.openMy()
      } else if self.currentEntryID == "recommend",
                self.currentChild is FeedViewController {
        self.feed?.resumePreview()
      }
    }
    controller.onToolbar = { [weak self] hidden in
      self?.setTopChromeHidden(hidden, animated: true)
    }
    if let module = HomeModules.currentDef, module.source != "recommend" {
      controller.initialSource = (module.source, module.name)
    }
    controller.onInitialLoadFinished = { [weak self] in
      self?.handleInitialFeedLoaded()
    }
    feed = controller
    return controller
  }

  private func selectEntry(_ id: String) {
    if id == "search" {
      openHomeSearchFromToolbar()
      return
    }
    tabBar.selectEntry(id, notify: false)
    showEntry(id)
  }

  private func openHomeSearchFromToolbar() {
    guard BiliAPI.shared.isLoggedIn, loginGate == nil else { return }
    if currentEntryID != "recommend" || !(currentChild is FeedViewController) {
      selectEntry("recommend")
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self] in
        guard let self = self, self.currentEntryID == "recommend",
              self.loginGate == nil, self.myController == nil,
              self.upProfile == nil, self.player == nil else { return }
        self.openHomeSearch(from: 1)
      }
    } else {
      openHomeSearch(from: 1)
    }
  }

  private func reselectEntry(_ id: String) {
    guard id == currentEntryID else { return }
    if id == "dynamic" {
      dynamic?.refreshFromTop()
      return
    }
    if let scroll = currentChild?.view as? UIScrollView {
      scroll.setContentOffset(CGPoint(x: 0, y: -scroll.adjustedContentInset.top),
                              animated: true)
    }
  }

  @objc private func homeFeedLayoutChanged() {
    updateTabBarStyle()
    if currentEntryID == "recommend", let feed = feed,
       feed.tutorialPageID == .immersive {
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
        guard let self = self, self.view.window != nil else { return }
        TutorialCoordinator.shared.pageDidAppear(.immersive, from: self)
      }
    }
  }

  /// Douyin mode is the only place that keeps the bottom bar dark regardless
  /// of the app theme; every other entry restores the normal material.
  private func updateTabBarStyle() {
    tabBar.setForcedDark(
      currentEntryID == "recommend" && HomeFeedLayout.isImmersive)
  }

  private func showEntry(_ id: String) {
    feed?.setToolbarHidden(false)
    tabBar.setHidden(false, animated: false)
    searchButton.isHidden = false
    avatarButton.isHidden = false
    setTopChromeHidden(false, animated: true)
    if id != "recommend" {
      feed?.suspendPreview()
    } else {
      feed?.resumePreview()
    }
    currentEntryID = id
    updateTabBarStyle()
    let existingDynamic = dynamic
    let controller = controller(for: id)
    if id == "dynamic", existingDynamic != nil {
      dynamic?.refreshFromTop()
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { [weak self] in
      guard let self = self, self.currentEntryID == id else { return }
      self.showChild(controller)
    }
  }

  private func controller(for id: String) -> UIViewController {
    switch id {
    case "recommend":
      return makeFeed()
    case "dynamic":
      if dynamic == nil {
        let list = DynamicViewController()
        list.onOpenVideo = { [weak self] item in self?.openPlayer(item, from: nil) }
        list.onOpenComments = { [weak self] item in
          self?.presentDynamicComments(item)
        }
        list.onProfile = { [weak self] mid in
          self?.openProfile(mid)
        }
        list.onOpenArticle = { [weak self] cvid, title in
          self?.openArticle(cvid: cvid, title: title)
        }
        list.onOpenLink = { [weak self] url, title in
          self?.openLink(url: url, title: title)
        }
        list.onToolbar = { [weak self] hidden in
          self?.setTopChromeHidden(hidden, animated: true)
        }
        list.onLogin = { [weak self, weak list] in
          guard let self = self else { return }
          let login = LoginViewController()
          login.modalPresentationStyle = .formSheet
          login.onLogin = { [weak list] in list?.reload() }
          self.present(login, animated: true)
        }
        dynamic = list
      }
      return dynamic!
    case "fish":
      if fish == nil { fish = AIViewController() }
      return fish!
    default:
      if let cached = moduleCache[id] { return cached }
      let controller = makeModule(id)
      moduleCache[id] = controller
      return controller
    }
  }

  private func makeModule(_ id: String) -> UIViewController {
    switch id {
    case "favorites":
      let list = VideoListViewController(mode: .favorites, title: "收藏夹")
      list.onOpen = { [weak self] item, cell in self?.openPlayer(item, from: cell) }
      return list
    case "watch_later":
      let list = VideoListViewController(mode: .watchLater, title: "稍后再看")
      list.onOpen = { [weak self] item, cell in self?.openPlayer(item, from: cell) }
      return list
    case "live":
      let grid = MediaGridViewController(kind: .live)
      grid.embedded = true
      grid.onSelect = { [weak self] item in
        self?.openPlayer(item, from: nil)
      }
      return grid
    case "bangumi":
      let grid = MediaGridViewController(kind: .bangumi)
      grid.embedded = true
      grid.onSelect = { [weak self] item in
        self?.openPlayer(item, from: nil)
      }
      return grid
    case "messages":
      let list = MessagesViewController()
      list.onLogin = { [weak self, weak list] in
        guard let self = self else { return }
        let login = LoginViewController()
        login.modalPresentationStyle = .formSheet
        login.onLogin = { [weak list] in list?.reload() }
        self.present(login, animated: true)
      }
      return list
    case "history":
      let list = ModuleListViewController(mode: .history, targetId: 0, title: "播放历史")
      list.embedded = true
      list.onSelect = { [weak self] item in
        self?.openPlayer(item, from: nil)
      }
      list.onToolbar = { [weak self] hidden in
        self?.setTopChromeHidden(hidden, animated: true)
      }
      list.onLogin = { [weak self, weak list] in
        guard let self = self else { return }
        let login = LoginViewController()
        login.modalPresentationStyle = .formSheet
        login.onLogin = { [weak list] in list?.reload() }
        self.present(login, animated: true)
      }
      return list
    case "settings":
      let settings = SettingsViewController()
      settings.embedded = true
      settings.onToolbar = { [weak self] hidden in
        self?.setTopChromeHidden(hidden, animated: true)
      }
      settings.onLogout = { [weak self] in self?.returnToLoginGate() }
      let nav = UINavigationController(rootViewController: settings)
      nav.setNavigationBarHidden(true, animated: false)
      nav.navigationBar.prefersLargeTitles = false
      nav.navigationBar.tintColor = NativeTheme.foreground
      return nav
    default:
      return makeFeed()
    }
  }

  private func installHomeSearchDependency(in root: UIView) {
    guard let pan = homeSearchPan else { return }
    if let scroll = root as? UIScrollView {
      scroll.panGestureRecognizer.require(toFail: pan)
    }
    for child in root.subviews {
      installHomeSearchDependency(in: child)
    }
  }

  private func presentDynamicComments(_ item: DynamicItem) {
    let raw = item.commentId.isEmpty ? item.id : item.commentId
    guard let oid = Int64(raw), oid > 0 else { return }
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    let controller = CommentsPanelViewController(
      aid: oid, commentType: max(1, item.commentType))
    controller.modalPresentationStyle = .overFullScreen
    present(controller, animated: true)
  }

  private func showChild(_ controller: UIViewController) {
    if currentChild === controller {
      return
    }
    currentChild?.willMove(toParent: nil)
    currentChild?.view.removeFromSuperview()
    currentChild?.removeFromParent()
    addChild(controller)
    controller.view.frame = contentView.bounds
    controller.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    contentView.addSubview(controller.view)
    controller.didMove(toParent: self)
    currentChild = controller
    installHomeSearchDependency(in: controller.view)
    mainHost.bringSubviewToFront(tabBar)
    mainHost.bringSubviewToFront(searchButton)
    mainHost.bringSubviewToFront(avatarButton)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [weak self, weak controller] in
      guard let self = self, let controller = controller,
            self.currentChild === controller else { return }
      let page = self.tutorialPageID
      guard self.tutorialProvider(for: page) != nil else { return }
      TutorialCoordinator.shared.pageDidAppear(page, from: self)
    }
  }

  private func openPlayer(_ item: VideoItem, from source: UIView?,
                          startAt: Double = 0,
                          preview: PreviewHandoff? = nil) {
    guard !SideLyingShortcut.shared.suppressSingleTap else { return }
    guard BiliAPI.shared.isLoggedIn else {
      returnToLoginGate()
      return
    }
    BiiBiiAgentTrace.mark(
      "open", "player bvid=\(item.bvid) cid=\(item.cid) room=\(item.roomId) start=\(String(format: "%.1f", startAt)) existing=\(player != nil) preview=\(preview != nil)")
    // The player owns its edge gestures. While it is open (or opening) the
    // home search pan must not compete with close/seek swipes.
    homeSearchPan?.isEnabled = false
    if let presented = presentedViewController {
      presented.dismiss(animated: false)
    }
    if let existing = player {
      if existing.isSystemPip {
        existing.restoreFromSystemPiP()
      }
      if existing.isMiniWindow {
        existing.exitMiniWindow()
      }
      existing.play(item, startAt: startAt)
      view.bringSubviewToFront(existing.view)
      if upProfile != nil {
        profileCoveredByPlayer = true
        setNeedsStatusBarAppearanceUpdate()
      }
      return
    }
    guard player == nil else { return }
    feed?.suspendPreview()
    let sourceView = (source as? HomeGridCell)?.mediaHost
      ?? (source as? MiniVideoCardView)?.mediaHost
      ?? source
    let controller = PlayerViewController(
      item: item, sourceView: sourceView, preview: preview)
    controller.pendingStartSeconds = startAt
    controller.onClose = { [weak self] in
      self?.closePlayer()
    }
    controller.onImmersiveReturn = { [weak self, weak controller] engine, cid in
      guard let self = self, let controller = controller else {
        engine.stop()
        return
      }
      // Only hand a player engine back to the immersive feed when the
      // recommend tab is actually the visible tab. A player opened from the
      // dynamic tab must stop its engine instead of resuming hidden feed audio.
      guard self.currentEntryID == "recommend",
            self.currentChild is FeedViewController else {
        engine.stop()
        return
      }
      self.feed?.adoptImmersiveHandback(
        engine: engine, bvid: controller.item.bvid, cid: cid)
    }
    controller.onProfile = { [weak self] mid in
      self?.openProfile(mid, pausePlayer: true)
    }
    controller.onMinimize = { [weak self] in
      self?.playerDidMinimize()
    }
    controller.onExpand = { [weak self] in
      self?.playerDidExpand()
    }
    let currentMask = currentInterfaceMask()
    playerOrientationMask = currentMask
    _ = playerInterfaceMask(for: UIDevice.current.orientation)
    playerOrientationReadyAt = CACurrentMediaTime() + 0.55
    addChild(controller)
    controller.view.frame = view.bounds
    controller.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(controller.view)
    controller.didMove(toParent: self)
    player = controller
    tabBar.setHidden(true, animated: false)
    searchButton.isHidden = true
    avatarButton.isHidden = true
    if upProfile != nil {
      profileCoveredByPlayer = true
    }
    controller.start()
    let warmBvid = item.bvid
    if !warmBvid.isEmpty {
      DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) {
        BiliAPI.shared.prefetchVideoInfo(bvid: warmBvid)
        BiliAPI.shared.prefetchRelated(warmBvid)
      }
    }
    if #available(iOS 16.0, *) {
      setNeedsUpdateOfSupportedInterfaceOrientations()
    }
    beginOrientationTracking()
    schedulePlayerOrientation(after: 0.55)
    setNeedsStatusBarAppearanceUpdate()
  }

  private func setTopChromeHidden(_ hidden: Bool, animated: Bool) {
    // Keep the Douyin-only dark bar in sync with every chrome visibility
    // update, including the first show after the home loading screen.
    updateTabBarStyle()
    // Scroll-driven visibility must never override a full-screen player or the
    // home search overlay. A minimized player still leaves the home toolbar up.
    let hide = hidden || homeSearchOpen || playerCoversHome
    tabBar.setHidden(hide, animated: animated)
    let alpha: CGFloat = hide ? 0 : 1
    if animated {
      UIView.animate(withDuration: 0.35, delay: 0,
                     options: [.allowUserInteraction, .beginFromCurrentState]) {
        self.searchButton.alpha = alpha
        self.avatarButton.alpha = alpha
      }
    } else {
      searchButton.alpha = alpha
      avatarButton.alpha = alpha
    }
  }

  /// A full-screen module or the My page can hide the home chrome. Restore it
  /// once that cover is gone, unless a player or the search page owns the
  /// screen.
  private func restoreHomeChrome() {
    guard myController == nil, !playerCoversHome, !homeSearchOpen else { return }
    feed?.setToolbarHidden(false)
    tabBar.setHidden(false, animated: false)
    searchButton.isHidden = false
    avatarButton.isHidden = false
    setTopChromeHidden(false, animated: true)
    setNeedsStatusBarAppearanceUpdate()
  }

  private func playerDidMinimize() {
    pendingOrientationWork?.cancel()
    pendingOrientationWork = nil
    if homeSearchOpen {
      tabBar.setHidden(true, animated: false)
      searchButton.isHidden = true
      avatarButton.isHidden = true
      setNeedsStatusBarAppearanceUpdate()
      return
    }
    tabBar.setHidden(false, animated: false)
    searchButton.isHidden = false
    avatarButton.isHidden = false
    feed?.setToolbarHidden(false)
    setTopChromeHidden(false, animated: true)
    setNeedsStatusBarAppearanceUpdate()
  }

  private func playerDidExpand() {
    tabBar.setHidden(true, animated: false)
    searchButton.isHidden = true
    avatarButton.isHidden = true
    let current = currentInterfaceMask()
    playerOrientationMask = current
    _ = playerInterfaceMask(for: UIDevice.current.orientation)
    playerOrientationReadyAt = CACurrentMediaTime() + 0.45
    schedulePlayerOrientation(after: 0.45)
    setNeedsStatusBarAppearanceUpdate()
  }

  private func closePlayer() {
    guard let controller = player else { return }
    pendingOrientationWork?.cancel()
    pendingOrientationWork = nil
    playerOrientationMask = nil
    playerOrientationReadyAt = 0
    controller.willMove(toParent: nil)
    controller.view.removeFromSuperview()
    controller.removeFromParent()
    player = nil
    profileCoveredByPlayer = false
    endOrientationTracking()
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
      guard let self = self, self.player == nil,
            self.presentedViewController == nil else { return }
      self.homeSearchPan?.isEnabled = true
    }
    if homeSearchOpen {
      tabBar.setHidden(true, animated: false)
      searchButton.isHidden = true
      avatarButton.isHidden = true
      if let search = homeSearch {
        search.view.frame = view.bounds
        search.view.transform = .identity
        view.bringSubviewToFront(search.view)
      }
    } else {
      tabBar.setHidden(false, animated: false)
      searchButton.isHidden = false
      avatarButton.isHidden = false
      feed?.setToolbarHidden(false)
      setTopChromeHidden(false, animated: true)
    }
    setPlayerOrientation(false)
    setNeedsStatusBarAppearanceUpdate()
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) { [weak self] in
      guard let self = self, self.player == nil else { return }
      if self.homeSearchOpen { return }
      // Closing a player opened from 动态 must not restart the hidden
      // recommend feed's video/audio.
      guard self.currentEntryID == "recommend",
            self.currentChild is FeedViewController else { return }
      self.feed?.resumePreview()
    }
  }

  private func beginOrientationTracking() {
    guard orientationObserver == nil else { return }
    UIDevice.current.beginGeneratingDeviceOrientationNotifications()
    orientationObserver = NotificationCenter.default.addObserver(
      forName: UIDevice.orientationDidChangeNotification,
      object: nil,
      queue: .main
    ) { [weak self] _ in
      guard let self = self, self.player != nil else { return }
      guard CACurrentMediaTime() >= self.playerOrientationReadyAt else { return }
      self.requestPlayerOrientation(for: UIDevice.current.orientation)
    }
  }

  private func endOrientationTracking() {
    if let observer = orientationObserver {
      NotificationCenter.default.removeObserver(observer)
      orientationObserver = nil
    }
    UIDevice.current.endGeneratingDeviceOrientationNotifications()
  }

  private func requestPlayerOrientation(for device: UIDeviceOrientation) {
    guard let mask = playerInterfaceMask(for: device) else { return }
    playerOrientationMask = mask
    if #available(iOS 16.0, *) {
      setNeedsUpdateOfSupportedInterfaceOrientations()
      view.window?.windowScene?.requestGeometryUpdate(
        .iOS(interfaceOrientations: mask))
    } else {
      UIViewController.attemptRotationToDeviceOrientation()
    }
  }

  private func schedulePlayerOrientation(after delay: TimeInterval) {
    pendingOrientationWork?.cancel()
    let work = DispatchWorkItem { [weak self] in
      guard let self = self, let player = self.player,
            !player.isMiniWindow, !player.isSystemPip else { return }
      self.playerOrientationReadyAt = CACurrentMediaTime()
      self.requestPlayerOrientation(for: UIDevice.current.orientation)
    }
    pendingOrientationWork = work
    DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work)
  }

  private func currentInterfaceMask() -> UIInterfaceOrientationMask {
    let orientation: UIInterfaceOrientation
    if #available(iOS 16.0, *) {
      orientation = view.window?.windowScene?.interfaceOrientation ?? .portrait
    } else {
      orientation = UIApplication.shared.statusBarOrientation
    }
    switch orientation {
    case .landscapeLeft: return .landscapeLeft
    case .landscapeRight: return .landscapeRight
    case .portraitUpsideDown: return .portraitUpsideDown
    default: return .portrait
    }
  }

  private func playerInterfaceMask(
    for device: UIDeviceOrientation
  ) -> UIInterfaceOrientationMask? {
    let sideLying = SideLyingMode.enabled
    switch device {
    case .landscapeLeft:
      lastLandscapeDevice = .landscapeLeft
      return sideLying ? .portrait : .landscapeRight
    case .landscapeRight:
      lastLandscapeDevice = .landscapeRight
      return sideLying ? .portrait : .landscapeLeft
    case .portrait:
      guard sideLying else { return .portrait }
      return sideLyingLandscape(upsideDown: false)
    case .portraitUpsideDown:
      guard sideLying else { return .portrait }
      return sideLyingLandscape(upsideDown: true)
    default:
      return nil
    }
  }

  private func sideLyingLandscape(upsideDown: Bool) -> UIInterfaceOrientationMask {
    // The last physical landscape direction tells which side of the phone was
    // down. Side-lying uses the opposite interface landscape so the player is
    // upright; the upside-down physical portrait mirrors that choice.
    if lastLandscapeDevice == .landscapeRight {
      return upsideDown ? .landscapeLeft : .landscapeRight
    }
    return upsideDown ? .landscapeRight : .landscapeLeft
  }

  @objc private func sideLyingModeChanged() {
    guard playerCoversHome else { return }
    requestPlayerOrientation(for: UIDevice.current.orientation)
  }

  private func openArticle(cvid: Int64, title: String) {
    guard cvid > 0 else { return }
    let page = ArticleViewController(cvid: cvid, title: title)
    present(page, animated: true)
  }

  private func openLink(url: String, title: String) {
    guard let pageURL = URL(string: url) else { return }
    let page = ArticleViewController(url: pageURL, title: title)
    present(page, animated: true)
  }

  private func openProfile(_ mid: Int64, pausePlayer: Bool = false) {
    guard !SideLyingShortcut.shared.suppressSingleTap else { return }
    guard mid > 0, upProfile == nil else { return }
    if pausePlayer, let player = player,
       !player.isMiniWindow, !player.isSystemPip {
      resumePlayerAfterProfile = player.pauseForProfile()
    } else {
      resumePlayerAfterProfile = false
    }
    let page = UpProfileViewController(mid: mid)
    page.onClose = { [weak self] in self?.closeProfile() }
    page.onCloseDirection = { [weak self] direction in
      self?.closeProfile(direction: direction)
    }
    page.onOpenVideo = { [weak self] item, source in
      self?.openPlayer(item, from: source)
    }
    addChild(page)
    page.view.frame = view.bounds
    page.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(page.view)
    page.didMove(toParent: self)
    upProfile = page
    profileCoveredByPlayer = false
    page.view.transform = CGAffineTransform(translationX: view.bounds.width, y: 0)
    UIView.animate(withDuration: 0.38, delay: 0,
                   usingSpringWithDamping: 0.94, initialSpringVelocity: 0.2,
                   options: [.curveEaseOut]) {
      page.view.transform = .identity
    }
    setNeedsStatusBarAppearanceUpdate()
  }

  private func closeProfile(direction: CGFloat = 1) {
    guard let page = upProfile else { return }
    upProfile = nil
    profileCoveredByPlayer = false
    setNeedsStatusBarAppearanceUpdate()
    page.willMove(toParent: nil)
    UIView.animate(withDuration: 0.30, delay: 0,
                   options: [.curveEaseIn, .beginFromCurrentState]) {
      page.view.transform = CGAffineTransform(
        translationX: self.view.bounds.width * direction, y: 0)
    } completion: { _ in
      page.view.removeFromSuperview()
      page.removeFromParent()
      let shouldResume = self.resumePlayerAfterProfile
      self.resumePlayerAfterProfile = false
      if let player = self.player {
        if shouldResume {
          player.resumeAfterProfile()
        }
      } else if self.currentEntryID == "recommend",
                self.currentChild is FeedViewController {
        self.feed?.resumePreviewAfterProfile()
      }
    }
  }

  @discardableResult
  private func ensureSidebar() -> SidebarView {
    if let sidebar = sidebar { return sidebar }
    let view = SidebarView()
    view.onHome = { [weak self] in
      self?.selectEntry("recommend")
    }
    view.onModule = { [weak self] mode, title in
      guard let self = self else { return }
      if mode == .messages {
        self.selectEntry("messages")
      } else {
        self.presentModule(from: self, mode: mode, target: 0, title: title)
      }
    }
    view.onMy = { [weak self] in
      self?.openMy()
    }
    view.onSearch = { [weak self] in
      guard let self = self else { return }
      self.selectEntry("recommend")
      self.openHomeSearch(from: 1)
    }
    view.onClose = { [weak self] in
      guard let self = self else { return }
      self.sidebarProgress = 0
      self.animateRecede(to: 0)
    }
    sidebar = view
    return view
  }

  private func setSidebarProgress(_ value: CGFloat) {
    let p = max(0, min(1, value))
    sidebarProgress = p
    sidebar?.setProgress(p)
    setRecedeProgress(p)
  }

  private func setRecedeProgress(_ p: CGFloat) {
    let progress = max(0, min(1, p))
    mainHost.layer.masksToBounds = progress > 0
    mainHost.layer.cornerRadius = NativeTheme.cornerRadius * progress
    let scale = 1 - 0.10 * progress
    let dx = view.bounds.width * 0.10 * progress
    let dy = -view.bounds.height * 0.5 * (1 - scale)
    mainHost.transform = CGAffineTransform(translationX: dx, y: dy)
      .scaledBy(x: scale, y: scale)
  }

  private func animateRecede(to p: CGFloat) {
    UIView.animate(withDuration: 0.34, delay: 0,
                   usingSpringWithDamping: 1, initialSpringVelocity: 0,
                   options: [.curveEaseOut]) {
      self.setRecedeProgress(p)
    }
  }

  private func prepareSidebarForDrag() {
    let sidebar = ensureSidebar()
    sidebar.prepare(in: view)
    view.bringSubviewToFront(sidebar)
    setSidebarProgress(0)
  }

  private func finishSidebarOpen() {
    guard let sidebar = sidebar, sidebar.superview != nil else { return }
    sidebar.animateOpen()
    sidebarProgress = 1
    animateRecede(to: 1)
  }

  private func finishSidebarClose() {
    guard let sidebar = sidebar, sidebar.superview != nil else { return }
    sidebarProgress = 0
    sidebar.close()
  }

  private func openSidebar() {
    if let sidebar = sidebar, sidebar.superview != nil { return }
    prepareSidebarForDrag()
    finishSidebarOpen()
  }

  @objc private func handleSidebarEdge(_ gesture: UIScreenEdgePanGestureRecognizer) {
    let translation = gesture.translation(in: view)
    let width = max(1, view.bounds.width)
    switch gesture.state {
    case .began:
      guard sidebar?.superview == nil,
            feed?.isSearchOpen() != true else { return }
      prepareSidebarForDrag()
    case .changed:
      guard sidebar?.superview != nil else { return }
      setSidebarProgress(max(0, translation.x) / (width * 0.50))
    case .ended, .cancelled:
      guard sidebar?.superview != nil else { return }
      let velocity = gesture.velocity(in: view).x
      let progress = max(0, translation.x) / (width * 0.50)
      if translation.x > 0 && (progress > 0.35 || velocity > 500) {
        finishSidebarOpen()
      } else {
        finishSidebarClose()
      }
    default:
      break
    }
  }

  @objc private func handleSidebarCloseDrag(_ gesture: UIPanGestureRecognizer) {
    let width = max(1, view.bounds.width)
    switch gesture.state {
    case .began:
      guard sidebar?.superview != nil else { return }
      sidebarDragStartProgress = sidebarProgress
    case .changed:
      guard sidebar?.superview != nil else { return }
      let translation = gesture.translation(in: view).x
      setSidebarProgress(sidebarDragStartProgress + translation / (width * 0.50))
    case .ended, .cancelled:
      guard sidebar?.superview != nil else { return }
      let velocity = gesture.velocity(in: view).x
      if sidebarProgress < 0.65 || velocity < -500 {
        finishSidebarClose()
      } else {
        finishSidebarOpen()
      }
    default:
      break
    }
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    if gestureRecognizer === sidebarEdgePan {
      feedScrollingAtEdgeTouch = feed?.isFeedScrolling() ?? false
    }
    if gestureRecognizer === homeSearchPan {
      if homeSearchOpen || player != nil || presentedViewController != nil {
        return false
      }
      guard allowsHomeSearchSwipe else { return false }
      if touch.view?.isDescendant(of: tabBar) == true { return false }
      if touch.view?.isDescendant(of: searchButton) == true { return false }
      if touch.view?.isDescendant(of: avatarButton) == true { return false }
      homeSearchStartX = touch.location(in: view).x
    }
    return true
  }

  func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    if gestureRecognizer === homeSearchPan {
      guard !homeSearchOpen, allowsHomeSearchSwipe, player == nil,
            presentedViewController == nil,
            sidebar?.superview == nil, myController == nil,
            upProfile == nil,
            let pan = gestureRecognizer as? UIPanGestureRecognizer else {
        return false
      }
      let width = max(1, view.bounds.width)
      let translation = pan.translation(in: view)
      let velocity = pan.velocity(in: view)
      let horizontal = abs(translation.x) > abs(translation.y) * 1.25
        || abs(velocity.x) > abs(velocity.y) * 1.5
      guard horizontal else { return false }
      if homeSearchStartX < width / 6.0 {
        guard translation.x > 1 || velocity.x > 1 else { return false }
        feed?.suppressCardTapForEdgeSwipe()
        return true
      }
      if homeSearchStartX > width * 5.0 / 6.0 {
        guard translation.x < -1 || velocity.x < -1 else { return false }
        feed?.suppressCardTapForEdgeSwipe()
        return true
      }
      return false
    }
    if gestureRecognizer === sidebarEdgePan {
      guard player == nil, presentedViewController == nil,
            feed?.isSearchOpen() != true, sidebar?.superview == nil,
            !feedScrollingAtEdgeTouch else { return false }
      return true
    }
    if gestureRecognizer === sidebarClosePan {
      guard sidebar?.superview != nil else { return false }
      let velocity = (gestureRecognizer as? UIPanGestureRecognizer)?.velocity(in: view) ?? .zero
      let translation = (gestureRecognizer as? UIPanGestureRecognizer)?.translation(in: view) ?? .zero
      let movingLeft = velocity.x < -1 || translation.x < -1
      return movingLeft && (abs(translation.x) > abs(translation.y) * 1.1
        || abs(velocity.x) > abs(velocity.y) * 1.1)
    }
    return true
  }

  @objc private func handleHomeSearchEdge(_ gesture: UIPanGestureRecognizer) {
    guard gesture.state == .ended || gesture.state == .cancelled else { return }
    let width = max(1, view.bounds.width)
    let translation = gesture.translation(in: view).x
    let velocity = gesture.velocity(in: view).x
    let fromLeft = homeSearchStartX < width / 6.0
    let fromRight = homeSearchStartX > width * 5.0 / 6.0
    guard fromLeft || fromRight else { return }
    let distance = fromLeft ? translation : -translation
    let speed = fromLeft ? velocity : -velocity
    guard distance > 55 || speed > 420 else { return }
    openHomeSearch(from: fromLeft ? -1 : 1)
  }

  private func ensureHomeSearch() -> SearchViewController {
    if let search = homeSearch { return search }
    let search = SearchViewController()
    search.onClose = { [weak self] in self?.closeHomeSearch(animated: true) }
    search.onInteractiveClose = { [weak self] progress, direction in
      guard let self = self else { return }
      self.homeSearchDirection = direction
      self.updateHomeSearchProgress(progress)
    }
    search.onCloseSettled = { [weak self] shouldClose, direction in
      guard let self = self else { return }
      self.homeSearchDirection = direction
      if shouldClose {
        self.closeHomeSearch(animated: true)
      } else {
        self.settleHomeSearch(open: true)
      }
    }
    search.onOpenVideo = { [weak self] item in
      self?.openPlayer(item, from: nil)
    }
    search.onOpenUser = { [weak self] mid in
      self?.openProfile(mid)
    }
    search.onOpenSeason = { [weak self] seasonId, title in
      guard let self = self else { return }
      self.presentModule(from: self, mode: .season, target: seasonId,
                         title: title.isEmpty ? "番剧" : title)
    }
    addChild(search)
    search.view.frame = view.bounds
    search.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(search.view)
    search.didMove(toParent: self)
    search.view.isHidden = true
    homeSearch = search
    return search
  }

  private func openHomeSearch(from side: CGFloat) {
    guard !homeSearchOpen, player == nil,
          myController == nil, upProfile == nil,
          sidebar?.superview == nil else { return }
    let search = ensureHomeSearch()
    homeSearchOpen = true
    homeSearchEntryDirection = side
    homeSearchDirection = side
    search.view.isHidden = false
    search.view.frame = view.bounds
    search.view.transform = CGAffineTransform(
      translationX: max(1, view.bounds.width) * side, y: 0)
    view.bringSubviewToFront(search.view)
    tabBar.setExpanded(false, animated: false)
    tabBar.setHidden(true, animated: false)
    searchButton.isHidden = true
    avatarButton.isHidden = true
    feed?.setToolbarHidden(true)
    feed?.suspendPreview()
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    UIView.animate(withDuration: 0.30, delay: 0,
                   usingSpringWithDamping: 0.9, initialSpringVelocity: 0,
                   options: [.curveEaseOut, .allowUserInteraction]) {
      search.view.transform = .identity
    } completion: { _ in
      search.focusNow()
    }
  }

  private func updateHomeSearchProgress(_ value: CGFloat) {
    guard let search = homeSearch else { return }
    let progress = max(0, min(1, value))
    search.view.isHidden = false
    search.view.transform = CGAffineTransform(
      translationX: max(1, view.bounds.width) * (1 - progress) * homeSearchDirection,
      y: 0)
  }

  private func settleHomeSearch(open: Bool) {
    guard let search = homeSearch else { return }
    if open {
      homeSearchOpen = true
      UIView.animate(withDuration: 0.26, delay: 0,
                     options: [.curveEaseOut, .allowUserInteraction]) {
        search.view.transform = .identity
      }
    } else {
      closeHomeSearch(animated: true)
    }
  }

  private func closeHomeSearch(animated: Bool) {
    guard homeSearchOpen, let search = homeSearch else { return }
    homeSearchOpen = false
    search.resignKeyboard()
    let finish = { [weak self, weak search] in
      guard let self = self, let search = search else { return }
      search.view.isHidden = true
      search.view.transform = .identity
      search.reset()
      guard !self.playerCoversHome else { return }
      self.searchButton.isHidden = false
      self.avatarButton.isHidden = false
      self.setTopChromeHidden(false, animated: false)
      if self.currentChild is FeedViewController {
        self.feed?.setToolbarHidden(false)
        self.feed?.resumePreview()
      }
    }
    if animated {
      UIView.animate(withDuration: 0.24, delay: 0,
                     options: [.curveEaseIn, .beginFromCurrentState]) {
        search.view.transform = CGAffineTransform(
          translationX: max(1, self.view.bounds.width) * self.homeSearchDirection,
          y: 0)
      } completion: { _ in finish() }
    } else {
      finish()
    }
  }

  private func openMessages() {
    guard messages == nil else { return }
    let controller = MessagesViewController()
    controller.onLogin = { [weak self, weak controller] in
      guard let self = self else { return }
      let login = LoginViewController()
      login.modalPresentationStyle = .formSheet
      login.onLogin = { [weak controller] in controller?.reload() }
      self.present(login, animated: true)
    }
    controller.onClose = { [weak self] in self?.closeMessages() }
    addChild(controller)
    controller.view.frame = contentView.bounds
    controller.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    contentView.addSubview(controller.view)
    controller.didMove(toParent: self)
    messages = controller
    mainHost.bringSubviewToFront(tabBar)
    mainHost.bringSubviewToFront(searchButton)
    mainHost.bringSubviewToFront(avatarButton)
  }

  private func closeMessages() {
    guard let controller = messages else { return }
    controller.willMove(toParent: nil)
    controller.view.removeFromSuperview()
    controller.removeFromParent()
    messages = nil
  }

  private func openShared(_ target: BiliShareTarget) {
    if target.part <= 1, !target.bvid.isEmpty,
       let cached = feed?.cachedItem(bvid: target.bvid) {
      hideShareLoading()
      openPlayer(cached, from: nil, startAt: target.startSeconds)
      return
    }
    let apply: ([String: Any]) -> Void = { [weak self] json in
      guard let self = self else { return }
      var dict = json
      if let stat = json["stat"] as? [String: Any] {
        dict["play"] = biibiagentInt64(stat["view"])
        dict["playText"] = biibiagentCount(biibiagentInt64(stat["view"]))
      }
      if let pages = json["pages"] as? [[String: Any]],
         target.part > 1, target.part <= pages.count {
        dict["cid"] = pages[target.part - 1]["cid"]
      }
      let item = VideoItem(json: dict)
      guard !item.bvid.isEmpty else {
        DispatchQueue.main.async { self.hideShareLoading() }
        return
      }
      DispatchQueue.main.async {
        self.hideShareLoading()
        self.openPlayer(item, from: nil, startAt: target.startSeconds)
      }
    }
    let fallback: () -> Void = { [weak self] in
      guard let self = self, !target.bvid.isEmpty else { return }
      var item = VideoItem()
      item.bvid = target.bvid
      item.aid = target.aid
      item.title = target.bvid
      item.owner = "B站视频"
      item.kind = "video"
      DispatchQueue.main.async {
        self.hideShareLoading()
        self.openPlayer(item, from: nil, startAt: target.startSeconds)
      }
    }
    if !target.bvid.isEmpty {
      BiliAPI.shared.videoInfo(target.bvid) { result in
        switch result {
        case .success(let json): apply(json)
        case .failure: fallback()
        }
      }
    } else if target.aid > 0 {
      BiliAPI.shared.videoInfo(aid: target.aid) { result in
        switch result {
        case .success(let json): apply(json)
        case .failure:
          DispatchQueue.main.async { self.hideShareLoading() }
        }
      }
    } else {
      hideShareLoading()
    }
  }

  private func showShareLoading() {
    guard shareLoadingView == nil, isViewLoaded else { return }
    let hud = ShareLoadingView()
    hud.translatesAutoresizingMaskIntoConstraints = false
    hud.alpha = 0
    hud.transform = CGAffineTransform(scaleX: 0.94, y: 0.94)
    view.addSubview(hud)
    NSLayoutConstraint.activate([
      hud.centerXAnchor.constraint(equalTo: view.centerXAnchor),
      hud.centerYAnchor.constraint(equalTo: view.centerYAnchor),
      hud.widthAnchor.constraint(equalToConstant: 196),
      hud.heightAnchor.constraint(equalToConstant: 82),
    ])
    view.bringSubviewToFront(hud)
    shareLoadingView = hud

    let timeout = DispatchWorkItem { [weak self] in
      self?.hideShareLoading()
    }
    shareLoadingTimeout = timeout
    DispatchQueue.main.asyncAfter(deadline: .now() + 15, execute: timeout)

    UIView.animate(withDuration: 0.2, delay: 0,
                   options: [.curveEaseOut, .allowUserInteraction]) {
      hud.alpha = 1
      hud.transform = .identity
    }
  }

  private func hideShareLoading() {
    shareLoadingTimeout?.cancel()
    shareLoadingTimeout = nil
    guard let hud = shareLoadingView else { return }
    shareLoadingView = nil
    UIView.animate(withDuration: 0.16, delay: 0,
                   options: [.curveEaseIn, .beginFromCurrentState]) {
      hud.alpha = 0
      hud.transform = CGAffineTransform(scaleX: 0.96, y: 0.96)
    } completion: { _ in
      hud.removeFromSuperview()
    }
  }

  @objc private func openSearchFromTop() {
    selectEntry("recommend")
    openHomeSearch(from: 1)
  }

  private func loadTopAvatar() {
    BiliAPI.shared.account { [weak self] info in
      guard let self = self, !info.face.isEmpty else { return }
      ImageLoader.shared.load(info.face, into: self.topAvatar)
      self.topAvatar.isHidden = false
      self.avatarButton.setImage(nil, for: .normal)
    }
  }

  @objc private func openMy() {
    guard myController == nil else { return }
    if let feed = feed, currentChild === feed {
      feed.suspendPreview()
    }
    let my = makeMyController()
    addChild(my)
    my.view.frame = view.bounds
    my.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(my.view)
    my.didMove(toParent: self)
    myController = my
    my.view.transform = CGAffineTransform(translationX: -view.bounds.width, y: 0)
    setRecedeProgress(0)
    finishMyOpen()
  }

  private func makeMyController() -> MyViewController {
    let my = MyViewController()
    my.onClose = { [weak self] in self?.removeMyController() }
    my.onLogout = { [weak self] in self?.returnToLoginGate() }
    my.onFish = { [weak self] in
      self?.closeMy { [weak self] in self?.selectEntry("fish") }
    }
    my.onOpenModule = { [weak self, weak my] mode, target, title in
      guard let self = self, let my = my else { return }
      if mode == .dynamic {
        self.closeMy { [weak self] in self?.selectEntry("dynamic") }
        return
      }
      self.presentModule(from: my, mode: mode, target: target, title: title)
    }
    return my
  }

  private func beginMyDrag() {
    guard myController == nil else { return }
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    if let feed = feed, currentChild === feed {
      feed.suspendPreview()
    }
    let my = makeMyController()
    addChild(my)
    my.view.frame = view.bounds
    my.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(my.view)
    my.didMove(toParent: self)
    myController = my
    my.view.transform = CGAffineTransform(translationX: -view.bounds.width, y: 0)
    setRecedeProgress(0)
  }

  private func setMyProgress(_ value: CGFloat) {
    guard let my = myController else { return }
    let p = max(0, min(1, value))
    let width = max(1, view.bounds.width)
    my.view.transform = CGAffineTransform(
      translationX: -width * (1 - p), y: 0)
  }

  private func finishMyOpen() {
    guard let my = myController else { return }
    UIView.animate(withDuration: 0.34, delay: 0,
                   usingSpringWithDamping: 0.9,
                   initialSpringVelocity: 0.25,
                   options: [.beginFromCurrentState, .allowUserInteraction]) {
      my.view.transform = .identity
    }
  }

  private func closeMy(then action: @escaping () -> Void) {
    guard let my = myController else {
      action()
      return
    }
    myController = nil
    UIView.animate(withDuration: 0.24, delay: 0,
                   options: [.curveEaseIn, .beginFromCurrentState]) {
      my.view.transform = CGAffineTransform(
        translationX: -self.view.bounds.width, y: 0)
    } completion: { _ in
      my.willMove(toParent: nil)
      my.view.removeFromSuperview()
      my.removeFromParent()
      if let feed = self.feed, self.currentChild === feed {
        feed.resumePreview()
      }
      self.restoreHomeChrome()
      action()
    }
  }

  private func removeMyController() {
    guard let my = myController else { return }
    myController = nil
    my.willMove(toParent: nil)
    my.view.removeFromSuperview()
    my.removeFromParent()
    if let feed = feed, currentChild === feed {
      feed.resumePreview()
    }
    animateRecede(to: 0)
    restoreHomeChrome()
  }

  private func presentModule(from host: UIViewController,
                             mode: ModuleListViewController.Mode,
                             target: Int64,
                             title: String) {
    if mode == .live || mode == .bangumi {
      let grid = MediaGridViewController(kind: mode == .live ? .live : .bangumi)
      grid.modalPresentationStyle = .fullScreen
      grid.onClose = { [weak grid] in grid?.dismiss(animated: true) }
      grid.onSelect = { [weak self, weak grid] item in
        guard let self = self, let grid = grid else { return }
        self.openModuleItem(item, from: grid)
      }
      host.present(grid, animated: true)
      return
    }
    let module = ModuleListViewController(mode: mode, targetId: target, title: title)
    module.modalPresentationStyle = .fullScreen
    module.onClose = { [weak self, weak module, weak host] in
      guard let module = module else { return }
      module.dismiss(animated: true) { [weak self, weak host] in
        guard let self = self, let host = host, host === self else { return }
        self.restoreHomeChrome()
      }
    }
    module.onLogin = { [weak module] in
      let login = LoginViewController()
      login.modalPresentationStyle = .formSheet
      login.onLogin = { [weak module] in module?.reload() }
      module?.present(login, animated: true)
    }
    module.onSelect = { [weak self, weak module] item in
      guard let self = self, let module = module else { return }
      self.openModuleItem(item, from: module)
    }
    host.present(module, animated: true)
  }

  private func openModuleItem(_ item: VideoItem, from host: UIViewController) {
    guard !SideLyingShortcut.shared.suppressSingleTap else { return }
    if item.kind == "season", item.seasonId > 0 {
      presentModule(from: host, mode: .season, target: item.seasonId, title: item.title)
      return
    }
    let player = PlayerViewController(item: item, sourceView: nil)
    player.modalPresentationStyle = .overFullScreen
    player.onClose = { [weak player] in player?.dismiss(animated: false) }
    host.present(player, animated: false)
  }

}

// MARK: - Tutorial

extension RootViewController {
  var tutorialPageID: TutorialPageID {
    if let article = tutorialArticleController(), article.view.window != nil {
      return .article
    }
    switch currentEntryID {
    case "dynamic": return .dynamic
    case "fish": return .fish
    case "settings": return .settings
    case "recommend":
      return feed?.tutorialPageID ?? .home
    default:
      return .home
    }
  }

  func tutorialLesson(
    for page: TutorialPageID,
    includeWelcome: Bool = false
  ) -> TutorialLesson? {
    var steps: [TutorialStep] = []
    if page == .player, let player = player {
      steps = player.tutorialSteps()
    } else if page == .article, let article = tutorialArticleController() {
      steps = article.tutorialSteps()
    } else if let provider = tutorialProvider(for: page) {
      steps = provider.tutorialSteps()
    }
    if steps.isEmpty { return nil }
    if page != .player && page != .article {
      steps.append(contentsOf: tutorialCommonSteps(for: page))
    }
    if includeWelcome {
      steps.insert(welcomeTutorialStep(), at: 0)
    }
    return TutorialLesson(page: page, steps: steps)
  }

  func openTutorialPage(_ page: TutorialPageID) {
    switch page {
    case .player:
      guard let player = player, player.view.window != nil else {
        tutorialAlert("先打开一个视频，播放器教学会自动出现。")
        return
      }
      TutorialCoordinator.shared.presentForced(
        lesson: TutorialLesson(page: .player, steps: player.tutorialSteps()))
    case .article:
      guard let article = tutorialArticleController(), article.view.window != nil else {
        tutorialAlert("先打开一篇文章，文章教学会自动出现。")
        return
      }
      TutorialCoordinator.shared.presentForced(
        lesson: TutorialLesson(page: .article, steps: article.tutorialSteps()))
    case .home:
      tutorialSelect("recommend", mode: .grid)
    case .immersive:
      tutorialSelect("recommend", mode: .immersive)
    case .dynamic:
      tutorialSelect("dynamic", mode: nil)
    case .fish:
      tutorialSelect("fish", mode: nil)
    case .settings:
      tutorialSelect("settings", mode: nil)
    }
  }

  fileprivate func tutorialProvider(for page: TutorialPageID) -> TutorialProviding? {
    switch page {
    case .home, .immersive:
      return feed
    case .dynamic:
      return dynamic
    case .fish:
      return fish
    case .settings:
      guard let nav = currentChild as? UINavigationController else { return nil }
      return nav.topViewController as? SettingsViewController
    case .player:
      return player
    case .article:
      return tutorialArticleController()
    }
  }

  fileprivate func tutorialArticleController() -> ArticleViewController? {
    if let article = presentedViewController as? ArticleViewController {
      return article
    }
    if let nav = presentedViewController as? UINavigationController,
       let article = nav.topViewController as? ArticleViewController {
      return article
    }
    return nil
  }

  fileprivate func tutorialSelect(_ id: String, mode: HomeFeedLayout.Mode?) {
    if let mode = mode, HomeFeedLayout.mode != mode {
      HomeFeedLayout.mode = mode
      NotificationCenter.default.post(name: HomeFeedLayout.changed, object: nil)
    }
    TutorialProgressStore.markSeen(tutorialPageForEntry(id, mode: mode))
    selectEntry(id)
    let page = tutorialPageForEntry(id, mode: mode)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.9) { [weak self] in
      guard let self = self, self.view.window != nil else { return }
      TutorialCoordinator.shared.presentPage(page, from: self, force: true)
    }
  }

  private func tutorialPageForEntry(
    _ id: String,
    mode: HomeFeedLayout.Mode?
  ) -> TutorialPageID {
    switch id {
    case "dynamic": return .dynamic
    case "fish": return .fish
    case "settings": return .settings
    default:
      return mode == .immersive ? .immersive : .home
    }
  }

  private func tutorialCommonSteps(for page: TutorialPageID) -> [TutorialStep] {
    var steps: [TutorialStep] = []
    steps.append(TutorialStep(
      title: "底部导航",
      message: "推荐、动态、养鱼、设置四个入口。点一下切换页面；再次点击当前入口会回到顶部。",
      gesture: .tap,
      target: { [weak self] in
        guard let self = self, !self.tabBar.isHidden else { return nil }
        return self.tabBar.convert(self.tabBar.bounds, to: nil)
      }))
    if page == .home || page == .immersive {
      steps.append(TutorialStep(
        title: "左边缘：侧边栏",
        message: "从屏幕左边缘向右滑，打开侧边栏。",
        gesture: .swipeRight,
        target: { [weak self] in
          guard let self = self else { return nil }
          let top = self.view.safeAreaInsets.top + 46
          let bottom = self.view.safeAreaInsets.bottom + 90
          let height = max(120, self.view.bounds.height - top - bottom)
          return self.view.convert(
            CGRect(x: 0, y: top, width: 28, height: height), to: nil)
        }))
      steps.append(TutorialStep(
        title: "右边缘：搜索",
        message: "从屏幕右边缘向左滑，打开搜索。",
        gesture: .swipeLeft,
        target: { [weak self] in
          guard let self = self else { return nil }
          let top = self.view.safeAreaInsets.top + 46
          let bottom = self.view.safeAreaInsets.bottom + 90
          let height = max(120, self.view.bounds.height - top - bottom)
          return self.view.convert(
            CGRect(x: self.view.bounds.width - 28, y: top,
                   width: 28, height: height), to: nil)
        }))
    }
    return steps
  }

  private func welcomeTutorialStep() -> TutorialStep {
    return TutorialStep(
      title: "欢迎使用 BiiBiiAgent",
      message: "用一分钟认识主要手势。以后随时可以在 设置 → 教学 里重新播放。",
      gesture: .tap,
      target: { nil })
  }

  private func tutorialAlert(_ message: String) {
    let alert = UIAlertController(
      title: "教学", message: message, preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: "知道了", style: .default))
    present(alert, animated: true)
  }
}
