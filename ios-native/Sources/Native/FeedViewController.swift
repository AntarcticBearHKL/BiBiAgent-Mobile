import UIKit

final class FeedViewController: UIViewController,
  UITableViewDataSource,
  UITableViewDelegate,
  UIGestureRecognizerDelegate {

  var onOpen: ((VideoItem, UIView) -> Void)?
  var onOpenPreview: ((VideoItem, UIView, PreviewHandoff) -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onToolbar: ((Bool) -> Void)?
  var onInitialLoadFinished: (() -> Void)?
  private var reportedInitialLoad = false
  var onSearchOpen: ((VideoItem) -> Void)?
  var onSearchUser: ((Int64) -> Void)?
  var onSearchSeason: ((Int64, String) -> Void)?
  var onSeason: ((VideoItem) -> Void)?
  var onSidebar: (() -> Void)?
  var onSidebarPanBegan: (() -> Void)?
  var onSidebarPanChanged: ((CGFloat) -> Void)?
  var onSidebarPanEnded: ((CGFloat, CGFloat) -> Void)?
  var initialSource: (source: String, title: String)?

  private(set) var items: [VideoItem] = []
  private let table = UITableView(frame: .zero, style: .plain)
  private let statusLabel = UILabel()
  private let topFade = TopBlurView()
  private var profilePausedPreview = false
  private let immersiveView = ImmersiveFeedView()
  private var nextPage = 1
  private var fresh = RecommendSeedStore.next
  private var loading = false
  private var hasMore = true
  private let maxFeedItems = 100
  private var filterFillPasses = 0
  private var filterFilling = false
  private var filterFillBase = 0
  private let filterFillPassLimit = 8
  private var lastOffset: CGFloat = 0
  private var lastGridPrefetchAt: CFTimeInterval = 0
  private var frictionlessLink: CADisplayLink?
  private var frictionlessActive = false
  private var frictionlessMonitoring = false
  private var frictionlessPending = false
  private var frictionlessLastTime: CFTimeInterval = 0
  private var frictionlessWindowTime: CFTimeInterval = 0
  private var frictionlessWindowOffset: CGFloat = 0
  private var frictionlessWindows = 0
  private var frictionlessSpeed = FrictionlessSettings.cruiseSpeed
  private var frictionlessLoadAttempts = 0
  private var frictionlessAnchorTime: CFTimeInterval = 0
  private var frictionlessAnchorOffset: CGFloat = 0
  private var frictionlessLastTickAt: CFTimeInterval = 0
  /// Touching a moving feed must only stop the motion. This marks the touch
  /// that halted a fling/cruise so its card tap cannot open a video.
  private var suppressCardTapForTouch = false
  private var edgeSwipeSuppressUntil: CFTimeInterval = 0
  private let gridBuffer = GridFeedBuffer()
  private var gridToken = 0
  private var gridNextPage = 1
  private var gridFresh = RecommendSeedStore.next
  private var gridHasMore = true
  private var gridFetching = false
  private var gridPendingReplace = false
  private var gridResetRetries = 0
  private var gridConsecutiveFetches = 0
  private var gridCheckScheduled = false
  private var gridLastFocusRow = 0
  private var gridShifting = false

  /// Called by the host as soon as a horizontal edge swipe is recognised.
  /// The tap recognisers underneath must not open a card for the same touch.
  func suppressCardTapForEdgeSwipe() {
    edgeSwipeSuppressUntil = CACurrentMediaTime() + 0.6
  }

  private var isEdgeSwipeSuppressed: Bool {
    CACurrentMediaTime() < edgeSwipeSuppressUntil
  }

  private struct FeedAnchor {
    let key: String
    let screenY: CGFloat
  }

  private var pendingAppendAnchor: FeedAnchor?
  private var toolbarHidden = false
  private var toolbarWasHidden = false
  private var searchController: SearchViewController?
  private var searchPan: UIPanGestureRecognizer?
  private var sidebarPan: UIPanGestureRecognizer?
  private var searchOpen = false
  private var searchProgress: CGFloat = 0
  private var searchCloseDirection: CGFloat = 1
  private var searchSettleToken = 0
  private var searchAnimating = false
  private var searchKeyboardShown = false
  private var searchPanStartX: CGFloat = 0
  private var sidebarPanStartX: CGFloat = 0
  private var feedScrollingAtTouch = false
  private var homeSource = "recommend"
  private var sourceTitle = "推荐"
  private var sourceToken = 0

  deinit {
    frictionlessLink?.invalidate()
    NotificationCenter.default.removeObserver(self)
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    applyFeedBackground()

    table.backgroundColor = .clear
    table.separatorStyle = .none
    table.dataSource = self
    table.delegate = self
    table.register(HomeGridCell.self, forCellReuseIdentifier: HomeGridCell.reuseID)
    table.rowHeight = feedRowHeight()
    table.estimatedRowHeight = 0
    table.estimatedSectionHeaderHeight = 0
    table.estimatedSectionFooterHeight = 0
    table.contentInset = UIEdgeInsets(top: 0, left: 0, bottom: 138, right: 0)
    table.contentInsetAdjustmentBehavior = .never
    table.showsVerticalScrollIndicator = false
    view.addSubview(table)
    table.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      table.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      table.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      table.topAnchor.constraint(equalTo: view.topAnchor),
      table.bottomAnchor.constraint(equalTo: view.bottomAnchor),
    ])
    let stopTouch = UILongPressGestureRecognizer(
      target: self, action: #selector(handleFrictionlessTouch(_:)))
    stopTouch.minimumPressDuration = 0
    stopTouch.cancelsTouchesInView = false
    stopTouch.delegate = self
    table.addGestureRecognizer(stopTouch)

    immersiveView.isHidden = true
    view.insertSubview(immersiveView, aboveSubview: table)
    immersiveView.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      immersiveView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      immersiveView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      immersiveView.topAnchor.constraint(equalTo: view.topAnchor),
      immersiveView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
    ])
    immersiveView.onOpen = { [weak self] item, source, handoff in
      guard let self = self else { return }
      if let handoff = handoff, let openPreview = self.onOpenPreview {
        openPreview(item, source, handoff)
      } else {
        self.immersiveView.cancelHandoff()
        self.open(item, source: source)
      }
    }
    immersiveView.onProfile = { [weak self] mid in
      self?.onProfile?(mid)
    }
    immersiveView.onNeedMore = { [weak self] in
      self?.load(reset: false)
    }
    immersiveView.onToolbarHidden = { [weak self] hidden in
      self?.toolbarHidden = hidden
      self?.onToolbar?(hidden)
    }

    topFade.isUserInteractionEnabled = false
    view.addSubview(topFade)
    topFade.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      topFade.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      topFade.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      topFade.topAnchor.constraint(equalTo: view.topAnchor),
    ])

    statusLabel.font = NativeTheme.bodyFont(14)
    statusLabel.textColor = NativeTheme.secondary
    statusLabel.textAlignment = .center
    statusLabel.numberOfLines = 0
    statusLabel.isHidden = true
    view.addSubview(statusLabel)
    statusLabel.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      statusLabel.centerXAnchor.constraint(equalTo: view.centerXAnchor),
      statusLabel.centerYAnchor.constraint(equalTo: view.centerYAnchor),
      statusLabel.leadingAnchor.constraint(greaterThanOrEqualTo: view.leadingAnchor, constant: 32),
      statusLabel.trailingAnchor.constraint(lessThanOrEqualTo: view.trailingAnchor, constant: -32),
    ])

    let search = SearchViewController()
    search.onClose = { [weak self] in self?.closeSearch(animated: true) }
    search.onInteractiveClose = { [weak self] progress, direction in
      self?.searchCloseDirection = direction
      self?.updateSearchProgress(progress)
    }
    search.onCloseSettled = { [weak self] shouldClose, direction in
      self?.searchCloseDirection = direction
      self?.settleSearch(open: !shouldClose)
    }
    search.onOpenVideo = { [weak self] item in
      self?.onSearchOpen?(item)
    }
    search.onOpenUser = { [weak self] mid in
      self?.onSearchUser?(mid)
    }
    search.onOpenSeason = { [weak self] seasonId, title in
      self?.onSearchSeason?(seasonId, title)
    }
    addChild(search)
    search.view.frame = view.bounds
    search.view.autoresizingMask = [.flexibleHeight]
    search.view.transform = CGAffineTransform(
      translationX: max(1, view.bounds.width), y: 0)
    view.addSubview(search.view)
    search.didMove(toParent: self)
    search.view.isHidden = true
    searchController = search

    let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
    pan.delegate = self
    view.addGestureRecognizer(pan)
    searchPan = pan
    pan.isEnabled = false
    table.panGestureRecognizer.require(toFail: pan)

    let sidebar = UIPanGestureRecognizer(target: self, action: #selector(handleSidebarPan(_:)))
    sidebar.delegate = self
    sidebar.isEnabled = false
    sidebarPan = sidebar

    if let initial = initialSource {
      homeSource = initial.source
      sourceTitle = initial.title
    }
    NotificationCenter.default.addObserver(
      self, selector: #selector(feedLayoutChanged),
      name: HomeFeedLayout.changed, object: nil)
    applyFeedMode()
    NotificationCenter.default.addObserver(
      self, selector: #selector(frictionlessSettingChanged),
      name: FrictionlessSettings.changed, object: nil)
    NotificationCenter.default.addObserver(
      self, selector: #selector(feedFilterChanged),
      name: FeedFilterSettings.changed, object: nil)
    load(reset: true)
  }

  override func viewSafeAreaInsetsDidChange() {
    super.viewSafeAreaInsetsDidChange()
    updateInsets()
  }

  private func updateInsets() {
    let insets = view.safeAreaInsets
    table.contentInset = UIEdgeInsets(top: insets.top, left: 0,
                                      bottom: 122 + insets.bottom, right: 0)
    table.verticalScrollIndicatorInsets.top = insets.top
    topFade.updateHeight(safeAreaTop: insets.top)
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    updateInsets()
    let height = feedRowHeight()
    if abs(table.rowHeight - height) > 0.5 {
      let anchor = captureFeedAnchor()
      table.rowHeight = height
      table.reloadData()
      table.layoutIfNeeded()
      restoreFeedAnchor(anchor, reason: "rowheight")
    }
    if let search = searchController, !searchAnimating {
      let width = max(1, view.bounds.width)
      let progress = max(0, min(1, searchProgress))
      search.view.transform = .identity
      search.view.frame = view.bounds
      search.view.transform = CGAffineTransform(
        translationX: width * (1 - progress) * searchCloseDirection, y: 0)
    }
  }

  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    if !searchOpen, HomeFeedLayout.isImmersive {
      immersiveView.resume()
    }
  }

  override func viewDidDisappear(_ animated: Bool) {
    super.viewDidDisappear(animated)
    stopFrictionlessScroll(restartPreview: false)
    immersiveView.pause()
  }

  override func didReceiveMemoryWarning() {
    super.didReceiveMemoryWarning()
    stopFrictionlessScroll(restartPreview: false)
    ImageLoader.shared.clearMemory()
  }

  // MARK: - data

  func setSource(_ source: String, title: String) {
    guard source != homeSource || items.isEmpty else { return }
    stopFrictionlessScroll(restartPreview: false)
    homeSource = source
    sourceTitle = title
    sourceToken += 1
    loading = false
    hasMore = source != "none" && source != "dynamic" && source != "fish"
    nextPage = 1
    fresh = 1
    items = []
    statusLabel.isHidden = true
    table.reloadData()
    table.setContentOffset(CGPoint(x: 0, y: -table.contentInset.top), animated: false)
    load(reset: true)
  }

  private func load(reset: Bool) {
    if HomeFeedLayout.isGrid && homeSource != "none" && homeSource != "dynamic" && homeSource != "fish" {
      if reset {
        resetGridQueue()
      } else {
        scheduleGridQueueCheck()
      }
      return
    }
    if reset {
      gridToken += 1
      gridFetching = false
      gridPendingReplace = false
      gridBuffer.clear()
      // A refresh replaces the stream instead of piling another page on top of
      // it. Invalidate any request that is still in flight before the old rows
      // disappear.
      sourceToken += 1
      loading = false
      nextPage = 1
      fresh = RecommendSeedStore.next
      hasMore = homeSource != "none" && homeSource != "dynamic" && homeSource != "fish"
      filterFillPasses = 0
      filterFilling = false
      filterFillBase = 0
      items = []
      statusLabel.text = "正在加载\(sourceTitle)…"
      statusLabel.isHidden = false
      table.reloadData()
      table.setContentOffset(CGPoint(x: 0, y: -table.contentInset.top), animated: false)
    }
    guard !loading else { return }
    if homeSource == "none" {
      showEmpty("暂时没有内容\n下拉刷新试试")
      return
    }
    if homeSource == "dynamic" {
      showEmpty("动态请在底部「动态」查看")
      return
    }
    if homeSource == "fish" {
      showEmpty("养鱼请在底部「养鱼」查看")
      return
    }
    guard hasMore else {
      if reset { reportInitialLoadIfNeeded() }
      return
    }
    loading = true
    if reset && items.isEmpty {
      statusLabel.text = "正在加载\(sourceTitle)…"
      statusLabel.isHidden = false
    }
    let pageValue = nextPage
    let token = sourceToken
    let done: (Result<[VideoItem], Error>) -> Void = { [weak self] result in
      guard let self = self, token == self.sourceToken else { return }
      self.loading = false
      switch result {
      case .failure(let error):
        if self.items.isEmpty {
          self.statusLabel.text = error.localizedDescription + "\n轻触屏幕重试"
          self.statusLabel.isHidden = false
          let tap = UITapGestureRecognizer(target: self, action: #selector(self.retry))
          self.view.addGestureRecognizer(tap)
          self.reportInitialLoadIfNeeded()
        }
      case .success(let values):
        self.finish(values, reset: reset)
      }
    }
    switch homeSource {
    case "hot":
      BiliAPI.shared.popularItems(page: pageValue, completion: done)
    case "rank":
      BiliAPI.shared.ranking(page: pageValue, completion: done)
    case "following":
      BiliAPI.shared.following(page: pageValue, completion: done)
    case "favorites":
      BiliAPI.shared.favorites(page: pageValue, completion: done)
    case "history":
      BiliAPI.shared.history(page: pageValue, completion: done)
    case "zone":
      BiliAPI.shared.zone(rid: 1, page: pageValue, completion: done)
    case "bangumi":
      BiliAPI.shared.bangumi(page: pageValue, seasonType: 1, completion: done)
    case "movie":
      BiliAPI.shared.bangumi(page: pageValue, seasonType: 2, completion: done)
    case "live":
      BiliAPI.shared.live(page: pageValue, completion: done)
    default:
      let fetchRow = recommendFetchRow(page: pageValue)
      BiliAPI.shared.recommend(page: pageValue, fresh: fresh,
                               fetchRow: fetchRow) { [weak self] result in
        guard let self = self, token == self.sourceToken else { return }
        self.loading = false
        switch result {
        case .failure(let error):
            if self.items.isEmpty {
            self.statusLabel.text = error.localizedDescription + "\n轻触屏幕重试"
            self.statusLabel.isHidden = false
            self.reportInitialLoadIfNeeded()
          }
        case .success(let feed):
          self.finish(feed.items, reset: reset)
          self.fresh += 1
          RecommendSeedStore.advance(to: self.fresh)
          BiliAPI.shared.prefetchRecommend(
            page: self.nextPage, fresh: self.fresh,
            fetchRow: self.recommendFetchRow(page: self.nextPage))
        }
      }
    }
  }

  /// The recommend endpoint uses fetch_row as a row cursor inside one feed.
  /// We show four cards per row, so a 20-video page advances it by five.
  private func recommendFetchRow(page: Int) -> Int {
    return 1 + (max(1, page) - 1) * 5
  }

  private func finish(_ values: [VideoItem], reset: Bool) {
    WatchProgressStore.shared.mergeHistory(values)
    let filtered = FeedFilterSettings.isActive
      ? values.filter { FeedFilterSettings.allows($0) }
      : values
    if reset {
      items = filtered
      completeFinish(rawValues: values, reset: true, appendStart: 0)
      return
    }
    var existing = Set(items.map { "\($0.bvid)-\($0.roomId)" })
    var incoming: [VideoItem] = []
    for item in filtered where !existing.contains("\(item.bvid)-\(item.roomId)") {
      incoming.append(item)
      existing.insert("\(item.bvid)-\(item.roomId)")
    }
    let appendStart = items.count
    let anchor = captureFeedAnchor()
    pendingAppendAnchor = anchor
    BiiBiiAgentTrace.mark(
      "feed",
      "append begin old=\(items.count) add=\(incoming.count) offset=\(String(format: "%.0f", table.contentOffset.y)) size=\(String(format: "%.0f", table.contentSize.height)) grid=\(HomeFeedLayout.isGrid)")
    items.append(contentsOf: incoming)
    completeFinish(rawValues: values, reset: false, appendStart: appendStart)
    if !isFrictionlessScrolling {
      restoreFeedAnchor(anchor, reason: "append")
    }
  }

  private func completeFinish(rawValues: [VideoItem], reset: Bool,
                              appendStart: Int) {
    hasMore = !rawValues.isEmpty
    nextPage += 1
    if HomeFeedLayout.isImmersive {
      immersiveView.setItems(items)
    }
    statusLabel.isHidden = !items.isEmpty
    if items.isEmpty {
      if FeedFilterSettings.isActive && hasMore
          && filterFillPasses < filterFillPassLimit {
        statusLabel.text = "正在筛选内容…"
      } else {
        statusLabel.text = "\(sourceTitle)暂时没有内容\n轻触屏幕重试"
      }
      statusLabel.isHidden = false
    }
    if reset {
      table.reloadData()
    } else if items.count != appendStart {
      appendLoadedRows(from: appendStart)
    }
    let warmStart = reset ? 0 : appendStart
    if !reset {
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { [weak self] in
        guard let self = self else { return }
        self.prewarmCovers(from: warmStart, count: 20)
      }
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) {
      self.loadMoreIfNeeded()
      BiiBiiAgentTrace.mark(
        "feed",
        "post append offset=\(String(format: "%.0f", self.table.contentOffset.y)) size=\(String(format: "%.0f", self.table.contentSize.height)) dragging=\(self.table.isDragging) decel=\(self.table.isDecelerating)")
      if let anchor = self.pendingAppendAnchor {
        if !self.table.isDragging && !self.table.isDecelerating
            && !self.isFrictionlessScrolling {
          self.restoreFeedAnchor(anchor, reason: "post")
        } else {
          BiiBiiAgentTrace.mark("feed", "anchor post skipped while scrolling")
        }
        self.pendingAppendAnchor = nil
      }
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
      guard let self = self, !self.isFrictionlessScrolling else { return }
      self.prefetchGridPlayURLs(force: true)
    }
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { [weak self] in
      self?.trimIfNeeded()
    }
    fillFilteredFeed(appendStart: appendStart)
  }

  /// With filters on, a raw page can shrink to a handful of cards. Keep
  /// fetching pages until this batch has twenty visible items, the source runs
  /// out, or the pass limit stops a very restrictive filter from spinning.
  private func fillFilteredFeed(appendStart: Int) {
    if !items.isEmpty {
      reportInitialLoadIfNeeded()
    }
    guard FeedFilterSettings.isActive else {
      filterFilling = false
      reportInitialLoadIfNeeded()
      return
    }
    if !filterFilling {
      filterFillBase = appendStart
    }
    let added = max(0, items.count - filterFillBase)
    if added >= 20 || !hasMore || filterFillPasses >= filterFillPassLimit {
      filterFilling = false
      filterFillPasses = 0
      if items.isEmpty {
        statusLabel.text = "没有符合筛选条件的视频"
        statusLabel.isHidden = false
      }
      reportInitialLoadIfNeeded()
      return
    }
    filterFilling = true
    filterFillPasses += 1
    if items.isEmpty {
      statusLabel.text = "正在筛选内容…"
      statusLabel.isHidden = false
    }
    DispatchQueue.main.async { [weak self] in
      guard let self = self, self.hasMore, !self.loading else { return }
      self.load(reset: false)
    }
  }

  private func prewarmCovers(from start: Int, count: Int) {
    guard !items.isEmpty else { return }
    let first = max(0, min(items.count - 1, start))
    let last = min(items.count, first + count)
    guard first < last else { return }
    let pixel = HomeGridCell.coverPixelSize
    for item in items[first..<last] {
      guard !item.pic.isEmpty else { continue }
      ImageLoader.shared.prefetch(item.pic, maxPixelSize: pixel)
    }
  }

  /// Appending a page keeps every visible cell alive and only touches the rows
  /// the new items belong to, so the grid grows without a table-wide reload.
  /// The content offset is restored afterwards: even an implicit layout pass
  /// must not move the card the user is looking at.
  private func captureFeedAnchor() -> FeedAnchor? {
    guard let visible = table.indexPathsForVisibleRows?
      .sorted(by: { $0.row < $1.row }) else { return nil }
    guard let first = visible.first(where: {
      table.rectForRow(at: $0).maxY > table.contentOffset.y + 2
    }) else { return nil }
    let index = first.row * 2
    guard index >= 0, index < items.count else { return nil }
    let item = items[index]
    let rect = table.rectForRow(at: first)
    return FeedAnchor(
      key: "\(item.bvid)-\(item.roomId)",
      screenY: rect.minY - table.contentOffset.y)
  }

  private func restoreFeedAnchor(_ anchor: FeedAnchor?, reason: String) {
    guard let anchor,
          let index = items.firstIndex(where: {
            "\($0.bvid)-\($0.roomId)" == anchor.key
          }) else { return }
    let row = index / 2
    guard row >= 0, row < table.numberOfRows(inSection: 0) else { return }
    table.layoutIfNeeded()
    let rect = table.rectForRow(at: IndexPath(row: row, section: 0))
    let target = max(-table.contentInset.top, rect.minY - anchor.screenY)
    let before = table.contentOffset.y
    guard abs(target - before) > 0.5 else { return }
    table.setContentOffset(CGPoint(x: 0, y: target), animated: false)
    BiiBiiAgentTrace.mark(
      "feed",
      "anchor \(reason) key=\(anchor.key) \(String(format: "%.0f", before))->\(String(format: "%.0f", target)) sy=\(String(format: "%.0f", anchor.screenY))")
  }

  /// Release rows that are far above the viewport once scrolling has settled.
  /// Twenty items above the anchor are kept so a small upward flick still has
  /// content; the anchor item is restored to the same screen y after reload.
  private func trimIfNeeded() {
    if HomeFeedLayout.isImmersive { return }
    scheduleGridQueueCheck()
  }

  private func appendLoadedRows(from oldCount: Int) {    let newCount = items.count
    guard newCount > oldCount else { return }
    let offsetBefore = table.contentOffset
    BiiBiiAgentTrace.mark(
      "feed",
      "rows insert old=\(oldCount) new=\(newCount) rows=\(table.numberOfRows(inSection: 0)) offset=\(String(format: "%.0f", offsetBefore.y)) size=\(String(format: "%.0f", table.contentSize.height)) grid=\(HomeFeedLayout.isGrid)")
    let restoreOffset = {
      guard self.table.contentOffset != offsetBefore else { return }
      BiiBiiAgentTrace.mark(
        "feed",
        "rows insert shifted \(String(format: "%.0f", offsetBefore.y))->\(String(format: "%.0f", self.table.contentOffset.y))")
      self.table.setContentOffset(offsetBefore, animated: false)
    }
    let oldRows = (oldCount + 1) / 2
    let newRows = (newCount + 1) / 2
    guard oldRows > 0 else {
      table.reloadData()
      return
    }
    if oldCount % 2 == 1, oldRows > 0,
       let cell = table.cellForRow(
         at: IndexPath(row: oldRows - 1, section: 0)) as? HomeGridCell {
      let leftIndex = (oldRows - 1) * 2
      let rightIndex = leftIndex + 1
      if rightIndex < items.count {
        cell.updateRight(items[rightIndex])
      }
    }
    var insertPaths: [IndexPath] = []
    if newRows > oldRows {
      for row in oldRows..<newRows {
        insertPaths.append(IndexPath(row: row, section: 0))
      }
    }
    guard !insertPaths.isEmpty else {
      table.layoutIfNeeded()
      restoreOffset()
      return
    }
    UIView.performWithoutAnimation {
      table.performBatchUpdates({
        self.table.insertRows(at: insertPaths, with: .none)
      }, completion: { _ in
        self.table.layoutIfNeeded()
        BiiBiiAgentTrace.mark(
          "feed",
          "rows inserted offset=\(String(format: "%.0f", self.table.contentOffset.y)) size=\(String(format: "%.0f", self.table.contentSize.height))")
        restoreOffset()
        if !self.isFrictionlessScrolling {
          self.restoreFeedAnchor(self.pendingAppendAnchor, reason: "rows")
        }
      })
    }
  }

  private func loadMoreIfNeeded() {
    if HomeFeedLayout.isImmersive { return }
    scheduleGridQueueCheck()
  }

  private func showEmpty(_ text: String) {
    loading = false
    hasMore = false
    items = []
    table.reloadData()
    statusLabel.text = text
    statusLabel.isHidden = false
    reportInitialLoadIfNeeded()
  }

  private func reportInitialLoadIfNeeded() {
    guard !reportedInitialLoad else { return }
    reportedInitialLoad = true
    onInitialLoadFinished?()
  }

  @objc private func retry() {
    guard items.isEmpty, !loading else { return }
    statusLabel.isHidden = true
    load(reset: true)
  }

  // MARK: - Grid queue (18 rows = 3 groups x 6 rows)

  private struct GridFocusAnchor {
    let row: Int
    let screenTop: CGFloat
  }

  private func resetGridQueue() {
    sourceToken += 1
    gridToken += 1
    gridFetching = false
    gridNextPage = 1
    gridFresh = RecommendSeedStore.next
    gridHasMore = true
    gridResetRetries = 0
    gridConsecutiveFetches = 0
    gridLastFocusRow = 0
    gridPendingReplace = true
    gridBuffer.clear()
    loading = false
    filterFillPasses = 0
    filterFilling = false
    filterFillBase = 0
    items = []
    statusLabel.text = "正在加载\(sourceTitle)…"
    statusLabel.isHidden = false
    table.reloadData()
    table.setContentOffset(CGPoint(x: 0, y: -table.contentInset.top), animated: false)
    lastOffset = table.contentOffset.y
    requestGridPage(gridToken)
  }

  private func fetchGridSourcePage(_ page: Int, fresh: Int,
                                   completion: @escaping (Result<[VideoItem], Error>) -> Void) {
    let done: (Result<[VideoItem], Error>) -> Void = { result in
      if case .success(let values) = result {
        WatchProgressStore.shared.mergeHistory(values)
      }
      completion(result)
    }
    switch homeSource {
    case "hot":
      BiliAPI.shared.popularItems(page: page, completion: done)
    case "rank":
      BiliAPI.shared.ranking(page: page, completion: done)
    case "following":
      BiliAPI.shared.following(page: page, completion: done)
    case "favorites":
      BiliAPI.shared.favorites(page: page, completion: done)
    case "history":
      BiliAPI.shared.history(page: page, completion: done)
    case "zone":
      BiliAPI.shared.zone(rid: 1, page: page, completion: done)
    case "bangumi":
      BiliAPI.shared.bangumi(page: page, seasonType: 1, completion: done)
    case "movie":
      BiliAPI.shared.bangumi(page: page, seasonType: 2, completion: done)
    case "live":
      BiliAPI.shared.live(page: page, completion: done)
    default:
      BiliAPI.shared.recommend(
        page: page, fresh: fresh, fetchRow: recommendFetchRow(page: page)
      ) { result in
        switch result {
        case .failure(let error):
          done(.failure(error))
        case .success(let feed):
          done(.success(feed.items))
        }
      }
    }
  }

  private func requestGridPage(_ token: Int) {
    guard token == gridToken, !gridFetching, gridHasMore, HomeFeedLayout.isGrid else { return }
    gridFetching = true
    gridConsecutiveFetches += 1
    let page = gridNextPage
    let fresh = gridFresh
    fetchGridSourcePage(page, fresh: fresh) { [weak self] result in
      guard let self = self, token == self.gridToken, HomeFeedLayout.isGrid else { return }
      self.gridFetching = false
      switch result {
      case .failure(let error):
        if self.gridPendingReplace && self.gridBuffer.activeRowCount == 0 && self.gridResetRetries < 2 {
          self.gridResetRetries += 1
          DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { [weak self] in
            guard let self = self, token == self.gridToken,
                  self.gridPendingReplace, HomeFeedLayout.isGrid else { return }
            self.requestGridPage(token)
          }
          return
        }
        if self.gridPendingReplace {
          self.gridPendingReplace = false
          if self.gridBuffer.activeRowCount > 0 {
            self.replaceGridItemsFromBuffer(scrollTop: true)
            self.prewarmCovers(from: 0, count: 20)
            self.prefetchGridPlayURLs(force: true)
          } else if self.items.isEmpty {
            self.statusLabel.text = error.localizedDescription
            self.statusLabel.isHidden = false
          }
          self.reportInitialLoadIfNeeded()
        }
      case .success(let rawValues):
        let rows = FeedFilterSettings.isActive
          ? rawValues.filter { FeedFilterSettings.allows($0) } : rawValues
        self.gridHasMore = !rawValues.isEmpty
        self.gridNextPage += 1
        self.gridFresh += 1
        RecommendSeedStore.advance(to: self.gridFresh)
        BiliAPI.shared.prefetchRecommend(
          page: self.gridNextPage, fresh: self.gridFresh,
          fetchRow: self.recommendFetchRow(page: self.gridNextPage))
        if !rows.isEmpty {
          self.gridConsecutiveFetches = 0
        }
        self.gridBuffer.enqueue(rows)
        self.applyGridBufferProgress()
      }
    }
  }

  private func replaceGridItemsFromBuffer(scrollTop: Bool) {
    let snapshot = gridBuffer.snapshot()
    items = snapshot
    table.reloadData()
    if scrollTop {
      table.setContentOffset(CGPoint(x: 0, y: -table.contentInset.top), animated: false)
    }
    gridLastFocusRow = 0
    lastOffset = table.contentOffset.y
  }

  private func applyGridBufferProgress() {
    guard HomeFeedLayout.isGrid else { return }
    let free = GridFeedBuffer.queueRows - gridBuffer.activeRowCount
    if free > 0 && gridBuffer.pendingRowCount > 0 {
      let take = min(free, gridBuffer.pendingRowCount)
      gridBuffer.appendPendingRows(take)
    }
    if gridPendingReplace {
      let full = gridBuffer.activeRowCount >= GridFeedBuffer.queueRows
      let ended = !gridHasMore && !gridFetching && gridBuffer.pendingRowCount == 0
      if full || ended {
        gridPendingReplace = false
        replaceGridItemsFromBuffer(scrollTop: true)
        statusLabel.isHidden = true
        reportInitialLoadIfNeeded()
        if !items.isEmpty {
          prewarmCovers(from: 0, count: 20)
          prefetchGridPlayURLs(force: true)
        }
        scheduleGridQueueCheck()
      }
    } else {
      ensureGridQueueWindow()
    }
    maybePrefetchGridBuffer()
  }

  private func maybePrefetchGridBuffer() {
    guard HomeFeedLayout.isGrid, !gridFetching, gridHasMore else { return }
    let active = gridBuffer.activeRowCount
    let pending = gridBuffer.pendingRowCount
    if gridPendingReplace || active < GridFeedBuffer.queueRows {
      let free = max(0, GridFeedBuffer.queueRows - active)
      if pending >= free { return }
    } else {
      if pending >= GridFeedBuffer.pendingTargetRows {
        gridConsecutiveFetches = 0
        return
      }
    }
    if gridConsecutiveFetches >= 12 {
      if gridPendingReplace && active == 0 && pending == 0 {
        gridPendingReplace = false
        replaceGridItemsFromBuffer(scrollTop: true)
        reportInitialLoadIfNeeded()
      }
      return
    }
    requestGridPage(gridToken)
  }

  private func scheduleGridQueueCheck() {
    guard HomeFeedLayout.isGrid, !gridCheckScheduled else { return }
    gridCheckScheduled = true
    DispatchQueue.main.async { [weak self] in
      guard let self = self else { return }
      self.gridCheckScheduled = false
      self.ensureGridQueueWindow()
    }
  }

  private func captureGridFocusAnchor() -> GridFocusAnchor? {
    guard let visible = table.indexPathsForVisibleRows, !visible.isEmpty else { return nil }
    let centerY = table.contentOffset.y + table.bounds.height / 2
    var bestIndexPath: IndexPath?
    var bestDistance = CGFloat.greatestFiniteMagnitude
    for indexPath in visible {
      let rect = table.rectForRow(at: indexPath)
      let distance = abs(rect.midY - centerY)
      if distance < bestDistance {
        bestDistance = distance
        bestIndexPath = indexPath
      }
    }
    guard let best = bestIndexPath else { return nil }
    let rect = table.rectForRow(at: best)
    return GridFocusAnchor(row: best.row, screenTop: rect.minY - table.contentOffset.y)
  }

  private func ensureGridQueueWindow() {
    guard HomeFeedLayout.isGrid else { return }
    if gridPendingReplace {
      maybePrefetchGridBuffer()
      return
    }
    let activeRows = gridBuffer.activeRowCount
    guard activeRows > 0 else {
      maybePrefetchGridBuffer()
      return
    }
    guard let focus = captureGridFocusAnchor() else {
      maybePrefetchGridBuffer()
      return
    }
    gridLastFocusRow = focus.row
    let focusRow = min(max(focus.row, 0), activeRows - 1)
    if activeRows == GridFeedBuffer.queueRows {
      let deficit = max(0, (focusRow + 1 + GridFeedBuffer.rowsAfterFocus) - activeRows)
      if deficit > 0 {
        if gridBuffer.pendingRowCount >= deficit {
          applyGridShift(rows: deficit, focus: focus)
        } else {
          maybePrefetchGridBuffer()
        }
      }
    } else if activeRows < GridFeedBuffer.queueRows && gridBuffer.pendingRowCount > 0 {
      let free = GridFeedBuffer.queueRows - activeRows
      let take = min(free, gridBuffer.pendingRowCount)
      let anchor = captureFeedAnchor()
      let appended = gridBuffer.appendPendingRows(take)
      if !appended.isEmpty {
        items.append(contentsOf: appended)
        table.reloadData()
        table.layoutIfNeeded()
        restoreFeedAnchor(anchor, reason: "gridFill")
      }
    }
    maybePrefetchGridBuffer()
  }

  private func applyGridShift(rows: Int, focus: GridFocusAnchor) {
    guard rows > 0, gridBuffer.pendingRowCount >= rows else { return }
    let focusItemIndex = min(items.count - 1, max(0, focus.row * 2))
    guard focusItemIndex >= 0, focusItemIndex < items.count else { return }
    let focusItem = items[focusItemIndex]
    let anchor = FeedAnchor(
      key: "\(focusItem.bvid)-\(focusItem.roomId)",
      screenY: focus.screenTop)
    gridBuffer.removeFirstRows(rows)
    let appended = gridBuffer.appendPendingRows(rows)
    guard !appended.isEmpty else { return }
    items = gridBuffer.snapshot()
    gridShifting = true
    UIView.performWithoutAnimation {
      table.reloadData()
      table.layoutIfNeeded()
      restoreFeedAnchor(anchor, reason: "gridQueue")
    }
    gridShifting = false
    lastOffset = table.contentOffset.y
    gridLastFocusRow = max(0, focus.row - rows)
    BiiBiiAgentTrace.mark(
      "feed",
      "gridQueue shift remove=\(rows) append=\(rows) activeRows=\(gridBuffer.activeRowCount) pendingRows=\(gridBuffer.pendingRowCount) focusRow=\(gridLastFocusRow)")
    prefetchGridPlayURLs(force: true)
    maybePrefetchGridBuffer()
  }

  // MARK: - table

  func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
    return (items.count + 1) / 2
  }

  private func feedRowHeight() -> CGFloat {
    let width: CGFloat
    if table.bounds.width > 1 {
      width = table.bounds.width
    } else if view.bounds.width > 1 {
      width = view.bounds.width
    } else {
      width = UIScreen.main.bounds.width
    }
    let available = width - HomeGridCell.sideInset * 2
      - HomeGridCell.columnSpacing
    let cardWidth = max(1, available / 2)
    return HomeGridCell.verticalInset * 2
      + cardWidth * 3.0 / 4.0
      + HomeGridCell.infoHeight
  }

  func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
    let cellStart = CACurrentMediaTime()
    defer {
      let elapsed = CACurrentMediaTime() - cellStart
      if elapsed > 0.004 {
        BiiBiiAgentTrace.mark(
          "feed", "cell row=\(indexPath.row) \(Int(elapsed * 1000))ms")
      }
    }
    let cell = tableView.dequeueReusableCell(
      withIdentifier: HomeGridCell.reuseID, for: indexPath) as! HomeGridCell
    let leftIndex = indexPath.row * 2
    guard leftIndex < items.count else { return cell }
    let left = items[leftIndex]
    let right = leftIndex + 1 < items.count ? items[leftIndex + 1] : nil
    cell.configure(left, right)
    cell.onOpen = { [weak self] item, card in
      self?.open(item, source: card)
    }
    cell.onTouchDown = { [weak self] item in
      self?.prefetchPlayURL(item)
    }
    return cell
  }

  private func open(_ item: VideoItem, source: UIView) {
    guard !isEdgeSwipeSuppressed,
          !suppressCardTapForTouch, !isFeedScrolling() else { return }
    Haptics.tap()
    if item.seasonId > 0 || item.kind == "season" {
      onSeason?(item)
      return
    }
    onOpen?(item, source)
  }

  @objc private func feedLayoutChanged() {
    // A different home presentation starts a brand-new stream from page one,
    // instead of carrying the old anchor and position across formats.
    stopFrictionlessScroll(restartPreview: false)
    immersiveView.stop()
    immersiveView.setItems([])
    items = []
    table.reloadData()
    applyFeedMode()
    table.setContentOffset(
      CGPoint(x: 0, y: -table.contentInset.top), animated: false)
    load(reset: true)
  }

  private func applyFeedBackground() {
    if HomeFeedLayout.isImmersive {
      view.backgroundColor = .black
      return
    }
    view.backgroundColor = NativeTheme.feedBackground
  }

  private func applyFeedMode() {
    let immersive = HomeFeedLayout.isImmersive
    immersiveView.isHidden = !immersive
    table.isHidden = immersive
    topFade.isHidden = immersive
    applyFeedBackground()
    if immersive {
      // Douyin mode owns a fixed chrome: the bottom toolbar never follows the
      // vertical swipe, so make sure it is visible when this layout opens.
      if toolbarHidden {
        toolbarHidden = false
        onToolbar?(false)
      }
      statusLabel.textColor = .white
      immersiveView.setItems(items)
      immersiveView.start()
    } else {
      immersiveView.stop()
      if toolbarHidden {
        toolbarHidden = false
        onToolbar?(false)
      }
      statusLabel.textColor = NativeTheme.secondary
      table.rowHeight = feedRowHeight()
      table.reloadData()
    }
  }

  func scrollViewDidScroll(_ scrollView: UIScrollView) {
    // Douyin mode uses a fixed toolbar; the hidden list must not drive it.
    guard !HomeFeedLayout.isImmersive else {
      lastOffset = scrollView.contentOffset.y
      return
    }
    if gridShifting {
      lastOffset = scrollView.contentOffset.y
      return
    }
    let delta = scrollView.contentOffset.y - lastOffset
    let cruising = isFrictionlessScrolling
    if cruising {
      // Anchor corrections or a page insert must never reveal the toolbar
      // while the stream is cruising on its own.
      if !toolbarHidden {
        toolbarHidden = true
        onToolbar?(true)
      }
    } else if abs(delta) > 8 && !searchOpen {
      if delta > 0 && !toolbarHidden && scrollView.contentOffset.y > 24 {
        toolbarHidden = true
        onToolbar?(true)
      } else if delta < 0 && toolbarHidden {
        toolbarHidden = false
        onToolbar?(false)
      }
    }
    lastOffset = scrollView.contentOffset.y
    if !cruising {
      loadMoreIfNeeded()
    }
    scheduleGridQueueCheck()
    if abs(delta) > 120, !scrollView.isTracking,
       !scrollView.isDragging, !scrollView.isDecelerating {
      BiiBiiAgentTrace.mark(
        "feed",
        "unexpected scroll \(String(format: "%.0f", scrollView.contentOffset.y - delta))->\(String(format: "%.0f", scrollView.contentOffset.y)) dragging=false items=\(items.count)")
    }
  }

  func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
    if frictionlessActive || frictionlessMonitoring || frictionlessPending {
      stopFrictionlessScroll(restartPreview: false)
    }
  }

  func scrollViewDidEndDragging(_ scrollView: UIScrollView, willDecelerate decelerate: Bool) {
    frictionlessPending = false
    if decelerate, FrictionlessSettings.enabled {
      let velocity = scrollView.panGestureRecognizer.velocity(in: scrollView).y
      let maxOffset = maxFrictionlessOffset(scrollView)
      BiiBiiAgentTrace.mark(
        "feed",
        "frictionless velocity=\(Int(velocity)) offset=\(String(format: "%.0f", scrollView.contentOffset.y)) max=\(String(format: "%.0f", maxOffset))")
      if velocity < -FrictionlessSettings.triggerVelocity,
         scrollView.contentOffset.y < maxOffset - 8 {
        frictionlessPending = true
      }
    }
    if !decelerate {
      prefetchGridPlayURLs()
      trimIfNeeded()
    }
  }

  func scrollViewWillBeginDecelerating(_ scrollView: UIScrollView) {
    guard frictionlessPending else { return }
    frictionlessPending = false
    beginFrictionlessMonitor(scrollView)
  }

  func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
    if frictionlessMonitoring {
      stopFrictionlessScroll(restartPreview: true)
      return
    }
    guard !frictionlessActive else { return }
    prefetchGridPlayURLs()
    trimIfNeeded()
    if scrollView.contentOffset.y <= 4 && toolbarHidden {
      toolbarHidden = false
      onToolbar?(false)
    }
  }

  // MARK: - frictionless browsing

  private func maxFrictionlessOffset(_ scrollView: UIScrollView) -> CGFloat {
    let inset = scrollView.adjustedContentInset
    return max(-inset.top,
               scrollView.contentSize.height - scrollView.bounds.height + inset.bottom)
  }

  @objc private func frictionlessSettingChanged() {
    if frictionlessActive {
      frictionlessAnchorOffset = table.contentOffset.y
      frictionlessAnchorTime = CACurrentMediaTime()
    }
    frictionlessSpeed = FrictionlessSettings.cruiseSpeed
    if !FrictionlessSettings.enabled {
      stopFrictionlessScroll(restartPreview: true)
    }
  }

  @objc private func feedFilterChanged() {
    guard isViewLoaded else { return }
    load(reset: true)
  }

  @objc private func handleFrictionlessTouch(_ gesture: UILongPressGestureRecognizer) {
    guard gesture.state == .began else { return }
    guard frictionlessActive || frictionlessMonitoring || frictionlessPending else {
      return
    }
    let wasMonitoring = frictionlessMonitoring
    if wasMonitoring {
      cancelSystemDeceleration()
    }
    stopFrictionlessScroll(restartPreview: true)
  }

  private func cancelSystemDeceleration() {
    // setContentOffset alone cancels UIScrollView deceleration without toggling
    // isScrollEnabled, which would cancel the very pan the user is starting.
    let offset = table.contentOffset
    table.setContentOffset(offset, animated: false)
  }

  private func startFrictionlessLink() {
    frictionlessLink?.invalidate()
    let link = CADisplayLink(target: self, selector: #selector(frictionlessTick(_:)))
    let fps = Float(view.window?.screen.maximumFramesPerSecond
      ?? UIScreen.main.maximumFramesPerSecond)
    link.preferredFrameRateRange = CAFrameRateRange(
      minimum: fps, maximum: fps, preferred: fps)
    link.add(to: .main, forMode: .common)
    frictionlessLink = link
    frictionlessLastTickAt = 0
  }

  /// Let UIScrollView keep its own deceleration curve. The display link only
  /// watches the speed until it falls to the configured cruise speed.
  private func beginFrictionlessMonitor(_ scrollView: UIScrollView) {
    guard FrictionlessSettings.enabled,
          !frictionlessActive, !frictionlessMonitoring else { return }
    frictionlessMonitoring = true
    frictionlessPending = false
    frictionlessWindows = 0
    frictionlessSpeed = FrictionlessSettings.cruiseSpeed
    frictionlessLoadAttempts = 0
    let now = CACurrentMediaTime()
    frictionlessLastTime = now
    frictionlessWindowTime = now
    frictionlessWindowOffset = scrollView.contentOffset.y
    startFrictionlessLink()
    BiiBiiAgentTrace.mark(
      "feed",
      "frictionless monitor offset=\(String(format: "%.0f", scrollView.contentOffset.y)) speed=\(Int(frictionlessSpeed))")
  }

  @objc private func frictionlessTick(_ link: CADisplayLink) {
    guard FrictionlessSettings.enabled else {
      stopFrictionlessScroll(restartPreview: true)
      return
    }
    if frictionlessMonitoring {
      frictionlessMonitorTick()
    } else if frictionlessActive {
      frictionlessDriveTick(link)
    } else {
      stopFrictionlessScroll(restartPreview: true)
    }
  }

  private func frictionlessMonitorTick() {
    let now = CACurrentMediaTime()
    let elapsed = now - frictionlessWindowTime
    guard elapsed >= 0.04 else { return }
    guard table.isDecelerating else {
      stopFrictionlessScroll(restartPreview: true)
      return
    }
    let offset = table.contentOffset.y
    let distance = offset - frictionlessWindowOffset
    frictionlessWindowTime = now
    frictionlessWindowOffset = offset
    frictionlessWindows += 1
    // Use a short averaging window instead of one frame so a display-link
    // tick that lands between two scroll updates cannot look like zero speed.
    guard frictionlessWindows > 1 else { return }
    let speed = distance / CGFloat(elapsed)
    if speed <= frictionlessSpeed {
      lockFrictionlessScroll()
    }
  }

  /// Called once the native deceleration has slowed to the selected speed.
  private func lockFrictionlessScroll() {
    guard frictionlessMonitoring else { return }
    frictionlessMonitoring = false
    frictionlessActive = true
    frictionlessLoadAttempts = 0
    let offset = table.contentOffset
    // setContentOffset cancels UIScrollView's deceleration without toggling
    // isScrollEnabled, which can introduce a one-frame jump.
    table.setContentOffset(offset, animated: false)
    frictionlessAnchorTime = CACurrentMediaTime()
    frictionlessAnchorOffset = offset.y
    BiiBiiAgentTrace.mark(
      "feed",
      "frictionless lock offset=\(String(format: "%.0f", offset.y)) speed=\(Int(frictionlessSpeed))")
  }

  private func frictionlessDriveTick(_ link: CADisplayLink) {
    let tickNow = CACurrentMediaTime()
    if frictionlessLastTickAt > 0 {
      let delta = tickNow - frictionlessLastTickAt
      if delta > 0.015 {
        BiiBiiAgentTrace.mark(
          "feed",
          "frictionless hitch \(Int(delta * 1000))ms offset=\(Int(table.contentOffset.y)) loading=\(loading)")
      }
    }
    frictionlessLastTickAt = tickNow
    // Prefetch the next page while there is still a comfortable runway. Waiting
    // until the visual bottom makes the cruise stop for the network request.
    if HomeFeedLayout.isGrid {
      ensureGridQueueWindow()
    } else {
      loadMoreIfNeeded()
    }
    let now = link.targetTimestamp > 0 ? link.targetTimestamp : CACurrentMediaTime()
    let elapsed = max(0, now - frictionlessAnchorTime)
    var target = frictionlessAnchorOffset + frictionlessSpeed * CGFloat(elapsed)
    let current = table.contentOffset.y
    // A late main-thread frame must not turn into a jump: cap the visible step
    // and re-anchor, so a one-off hitch slows the stream instead of teleporting
    // it. A backward anchor (content inserted at the bottom) is re-based too.
    let maxStep = max(1.0, frictionlessSpeed * (1.0 / 60.0) * 2.0)
    if target - current > maxStep || target < current - 2 {
      target = target - current > maxStep ? current + maxStep : current
      frictionlessAnchorTime = now
      frictionlessAnchorOffset = target
    }
    let maxOffset = maxFrictionlessOffset(table)
    if target >= maxOffset - 0.5 {
      setFrictionlessOffset(maxOffset)
      // Keep the absolute clock pinned to the held position while a page is
      // in flight, so loading never creates a catch-up jump afterwards.
      frictionlessAnchorTime = now
      frictionlessAnchorOffset = maxOffset
      if HomeFeedLayout.isGrid {
        maybePrefetchGridBuffer()
        if !gridHasMore && !gridFetching && gridBuffer.pendingRowCount == 0 {
          stopFrictionlessScroll(restartPreview: true)
        }
        return
      }
      if hasMore {
        if !loading {
          if frictionlessLoadAttempts < 2 {
            frictionlessLoadAttempts += 1
            BiiBiiAgentTrace.mark(
              "feed",
              "frictionless page wait attempt=\(frictionlessLoadAttempts)")
            load(reset: false)
          } else {
            stopFrictionlessScroll(restartPreview: true)
          }
        }
        return
      }
      stopFrictionlessScroll(restartPreview: true)
      return
    }
    frictionlessLoadAttempts = 0
    setFrictionlessOffset(target)
  }

  private func setFrictionlessOffset(_ y: CGFloat) {
    let start = CACurrentMediaTime()
    table.setContentOffset(CGPoint(x: table.contentOffset.x, y: y),
                           animated: false)
    let elapsed = CACurrentMediaTime() - start
    if elapsed > 0.005 {
      BiiBiiAgentTrace.mark(
        "feed", "frictionless offset \(Int(elapsed * 1000))ms")
    }
  }

  private func stopFrictionlessScroll(restartPreview: Bool) {
    let wasActive = frictionlessActive || frictionlessMonitoring
      || frictionlessLink != nil
    frictionlessActive = false
    frictionlessMonitoring = false
    frictionlessPending = false
    frictionlessWindows = 0
    frictionlessLoadAttempts = 0
    frictionlessLink?.invalidate()
    frictionlessLink = nil
    guard wasActive else { return }
    if restartPreview {
      resumeAfterFrictionless()
    }
    BiiBiiAgentTrace.mark(
      "feed",
      "frictionless stop offset=\(String(format: "%.0f", table.contentOffset.y))")
  }

  /// A touch that stops a cruise must remain a scroll gesture. Do not reload
  /// the table, trim rows or attach a preview until the finger has lifted and
  /// any resulting deceleration has settled, otherwise the same drag loses
  /// tracking and only "stops" the feed.
  private func resumeAfterFrictionless(attempt: Int = 0) {
    guard attempt < 40 else { return }
    if table.isTracking || table.isDragging || table.isDecelerating {
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { [weak self] in
        self?.resumeAfterFrictionless(attempt: attempt + 1)
      }
      return
    }
    prefetchGridPlayURLs()
    trimIfNeeded()
    loadMoreIfNeeded()
  }

  // MARK: - prefetch

  /// Warm the play URLs for the cards on screen: a tap then gets the signed
  /// media URL from cache and goes straight to AVPlayer.
  private func prefetchGridPlayURLs(force: Bool = false) {
    guard HomeFeedLayout.isGrid, !items.isEmpty else { return }
    let now = ProcessInfo.processInfo.systemUptime
    if !force, now - lastGridPrefetchAt < 0.6 { return }
    lastGridPrefetchAt = now
    var indices = Set<Int>()
    let rows = (table.indexPathsForVisibleRows ?? []).sorted { $0.row < $1.row }
    if rows.isEmpty {
      indices.formUnion(0..<min(8, items.count))
    } else {
      for indexPath in rows {
        let left = indexPath.row * 2
        indices.insert(left)
        if left + 1 < items.count { indices.insert(left + 1) }
      }
      if let last = rows.last {
        for row in (last.row + 1)...(last.row + 2) {
          let left = row * 2
          indices.insert(left)
          if left + 1 < items.count { indices.insert(left + 1) }
        }
      }
    }
    let qn = min(80, PlaybackSettings.previewQuality)
    for index in indices.sorted().prefix(10) where index < items.count {
      let item = items[index]
      guard item.roomId == 0, !item.bvid.isEmpty else { continue }
      BiliAPI.shared.prefetchPlayQuality(item, qn: qn)
    }
  }

  private func prefetchPlayURL(_ item: VideoItem) {
    guard item.roomId == 0, !item.bvid.isEmpty else { return }
    BiliAPI.shared.prefetchPlayQuality(
      item, qn: min(80, PlaybackSettings.previewQuality))
  }

  func adoptImmersiveHandback(engine: VideoEngine, bvid: String, cid: Int64) {
    guard HomeFeedLayout.isImmersive else {
      engine.stop()
      return
    }
    immersiveView.adoptPlayerHandback(engine: engine, bvid: bvid, cid: cid)
  }

  func suspendPreviewForProfile() {
    profilePausedPreview = true
    suspendPreview()
  }

  func resumePreviewAfterProfile() {
    guard profilePausedPreview else { return }
    profilePausedPreview = false
    resumePreview()
  }

  func suspendPreview() {
    stopFrictionlessScroll(restartPreview: false)
    immersiveView.pause()
  }

  func shutdown() {
    stopFrictionlessScroll(restartPreview: false)
    sourceToken += 1
    gridToken += 1
    gridFetching = false
    gridPendingReplace = false
    gridBuffer.clear()
    loading = false
    searchController?.view.isHidden = true
    searchOpen = false
    immersiveView.destroy()
    view.layer.removeAllAnimations()
  }

  func resumePreview() {
    guard !searchOpen else { return }
    profilePausedPreview = false
    if HomeFeedLayout.isImmersive {
      immersiveView.resume()
    } else {
      prefetchGridPlayURLs()
    }
  }

  // MARK: - gestures

  func cachedItem(bvid: String) -> VideoItem? {
    guard !bvid.isEmpty else { return nil }
    return items.first { $0.bvid == bvid }
  }

  private var isFrictionlessScrolling: Bool {
    return frictionlessActive || frictionlessMonitoring || frictionlessPending
  }

  func isFeedScrolling() -> Bool {
    return immersiveView.isScrolling || table.isDragging || table.isDecelerating
      || isFrictionlessScrolling
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    if gestureRecognizer is UILongPressGestureRecognizer {
      // Every feed touch starts here. A touch that begins while the stream is
      // moving is reserved for stopping it; the next touch (from rest) can tap
      // through normally.
      suppressCardTapForTouch = isFeedScrolling()
    }
    if gestureRecognizer === searchPan || gestureRecognizer === sidebarPan {
      feedScrollingAtTouch = isFeedScrolling()
    }
    if gestureRecognizer === searchPan {
      searchPanStartX = touch.location(in: view).x
    }
    if gestureRecognizer === sidebarPan {
      sidebarPanStartX = touch.location(in: view).x
    }
    return true
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
    return gestureRecognizer is UILongPressGestureRecognizer
      || otherGestureRecognizer is UILongPressGestureRecognizer
  }

  func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    guard let pan = gestureRecognizer as? UIPanGestureRecognizer else { return true }
    if pan === searchPan || pan === sidebarPan {
      guard !feedScrollingAtTouch, !isFeedScrolling() else { return false }
    }
    let width = max(1, view.bounds.width)
    let velocity = pan.velocity(in: view)
    let translation = pan.translation(in: view)
    let horizontal = abs(translation.x) > abs(translation.y) * 1.1
      || abs(velocity.x) > abs(velocity.y) * 1.1
    if pan === searchPan {
      guard !searchOpen else { return false }
      guard searchPanStartX >= width * 2.0 / 3.0 else { return false }
      let movingLeft = translation.x < -1 || velocity.x < -1
      return horizontal && movingLeft
    }
    if pan === sidebarPan {
      guard !searchOpen else { return false }
      guard sidebarPanStartX <= width / 3.0 else { return false }
      let movingRight = translation.x > 1 || velocity.x > 1
      return horizontal && movingRight
    }
    return true
  }

  @objc private func handleSidebarPan(_ gesture: UIPanGestureRecognizer) {
    let width = max(1, view.bounds.width)
    let translation = gesture.translation(in: view).x
    switch gesture.state {
    case .began:
      suspendPreview()
      onSidebarPanBegan?()
    case .changed:
      onSidebarPanChanged?(translation / (width * 0.50))
    case .ended, .cancelled:
      let velocity = gesture.velocity(in: view).x
      onSidebarPanEnded?(translation, velocity)
    default:
      break
    }
  }

  @objc private func handlePan(_ gesture: UIPanGestureRecognizer) {
    guard searchController != nil else { return }
    let width = max(1, view.bounds.width)
    let translation = max(0, -gesture.translation(in: view).x)
    switch gesture.state {
    case .began:
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
      suspendPreview()
      beginSearchInteractive()
    case .changed:
      updateSearchProgress(translation / width)
    case .ended, .cancelled:
      let velocity = -gesture.velocity(in: view).x
      let progress = translation / width
      settleSearch(open: progress > 0.26 || velocity > 350)
    default:
      break
    }
  }

  private func updateSearchProgress(_ value: CGFloat) {
    guard let search = searchController else { return }
    let width = max(1, view.bounds.width)
    let progress = max(0, min(1, value))
    searchProgress = progress
    search.view.transform = CGAffineTransform(
      translationX: width * (1 - progress) * searchCloseDirection, y: 0)
  }

  private func beginSearchInteractive() {
    guard let search = searchController else { return }
    stopFrictionlessScroll(restartPreview: false)
    searchSettleToken += 1
    searchAnimating = false
    searchOpen = true
    searchCloseDirection = 1
    search.view.isHidden = false
    search.view.transform = .identity
    search.view.frame = view.bounds
    view.bringSubviewToFront(search.view)
    updateSearchProgress(0)
    toolbarWasHidden = toolbarHidden
    onToolbar?(true)
  }

  private func settleSearch(open: Bool) {
    guard let search = searchController else { return }
    searchSettleToken += 1
    let token = searchSettleToken
    searchOpen = open
    searchAnimating = true
    if !open {
      searchKeyboardShown = false
      search.resignKeyboard()
    }
    let changes = {
      self.updateSearchProgress(open ? 1 : 0)
    }
    UIView.animate(withDuration: open ? 0.30 : 0.26, delay: 0,
                   usingSpringWithDamping: open ? 0.9 : 1,
                   initialSpringVelocity: 0,
                   options: [.curveEaseOut, .allowUserInteraction],
                   animations: changes) { [weak self] _ in
      guard let self = self, token == self.searchSettleToken else { return }
      self.searchAnimating = false
      if open {
        search.focusNow()
        self.searchKeyboardShown = true
      } else {
        search.view.isHidden = true
        self.onToolbar?(self.toolbarWasHidden)
        if !self.searchOpen {
          search.reset()
        }
      }
    }
  }

  private func openSearch(animated: Bool) {
    guard searchController != nil else { return }
    beginSearchInteractive()
    if animated {
      settleSearch(open: true)
    } else {
      updateSearchProgress(1)
      searchOpen = true
      searchController?.focus()
    }
  }

  private func closeSearch(animated: Bool) {
    guard let search = searchController else { return }
    searchOpen = false
    if animated {
      settleSearch(open: false)
    } else {
      updateSearchProgress(0)
      search.view.isHidden = true
      onToolbar?(toolbarWasHidden)
      if !searchOpen {
        search.reset()
      }
    }
  }

  func openSearchFromHost() {
    openSearch(animated: true)
  }

  func isSearchOpen() -> Bool {
    return searchOpen
  }

  func setToolbarHidden(_ hidden: Bool) {
    toolbarHidden = hidden
  }

  func closeSearchFromHost() {
    closeSearch(animated: true)
  }
}

/// The home recommend endpoint advances through one ordered stream with
/// `fresh_idx`; sending 1 on every refresh returns the same opening page. Keep
/// the cursor across refreshes (but start a new stream after a long pause), so
/// pulling to refresh does not put the same videos back on top.
private enum RecommendSeedStore {
  private static let nextKey = "biibiagent_recommend_next_fresh"
  private static let atKey = "biibiagent_recommend_fresh_at"
  private static let window: TimeInterval = 6 * 60 * 60

  static var next: Int {
    let defaults = UserDefaults.standard
    let last = defaults.double(forKey: atKey)
    guard last > 0,
          Date().timeIntervalSince1970 - last <= window else { return 1 }
    let value = defaults.integer(forKey: nextKey)
    return value > 0 ? min(value, 10_000) : 1
  }

  static func advance(to value: Int) {
    let defaults = UserDefaults.standard
    defaults.set(min(max(1, value), 10_000), forKey: nextKey)
    defaults.set(Date().timeIntervalSince1970, forKey: atKey)
  }
}

// MARK: - Tutorial

extension FeedViewController: TutorialProviding {
  var tutorialPageID: TutorialPageID {
    return HomeFeedLayout.isImmersive ? .immersive : .home
  }

  func tutorialSteps() -> [TutorialStep] {
    if tutorialPageID == .immersive {
      return immersiveView.tutorialSteps()
    }
    var steps: [TutorialStep] = []
    steps.append(TutorialStep(
      title: "推荐列表",
      message: "?????????",
      gesture: .scroll,
      target: { [weak self] in
        guard let self = self else { return nil }
        return self.table.convert(self.table.bounds, to: nil)
      }))
    steps.append(TutorialStep(
      title: "打开视频",
      message: "轻点一张视频卡片进入播放页；右侧边缘左滑可以搜索。",
      gesture: .tap,
      target: { [weak self] in
        guard let self = self else { return nil }
        if let cell = self.table.visibleCells.first {
          return cell.convert(cell.bounds, to: nil)
        }
        return self.table.convert(self.table.bounds, to: nil)
      }))
    return steps
  }
}
