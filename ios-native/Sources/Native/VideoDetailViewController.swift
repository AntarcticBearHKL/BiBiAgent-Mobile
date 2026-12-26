import UIKit

final class VideoDetailViewController: UIViewController, UIGestureRecognizerDelegate,
  UIScrollViewDelegate {
  var onClose: (() -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onOpenVideo: ((VideoItem) -> Void)?
  var onQuality: ((Int) -> Void)?
  var onDanmaku: ((Bool) -> Void)?
  var onDanmakuSettingsChanged: (() -> Void)?
  var onLoop: ((Bool) -> Void)?
  var embedded = false
  var onSwipeRight: (() -> Void)?
  var onSwipeRightBegan: (() -> Void)?
  var onSwipeRightChanged: ((CGFloat) -> Void)?
  var onSwipeRightEnded: ((Bool) -> Void)?
  var onPullDown: ((CGFloat) -> Void)?
  var onPullDownEnded: ((Bool) -> Void)?
  var onScroll: ((CGFloat, CGFloat) -> Void)?
  var initialQuality = 80
  var initialDanmakuOn = true
  var initialLoopOn = false

  private let item: VideoItem
  private let detailCardHeight: CGFloat = 80
  private let detailCardRadius: CGFloat = 10
  private let scroll = UIScrollView()
  private let headerTitle = UILabel()
  private let headerBar = UIView()
  private let headerBlur = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterial))
  private let card = UIView()
  private let cover = UIImageView()
  private let durationChip = UILabel()
  private let titleLabel = UILabel()
  private let dateLabel = UILabel()
  private let bvidLabel = UILabel()
  private let playLabel = UILabel()
  private let copyButton = UIButton(type: .system)
  private let timeLabel = UILabel()
  private let ownerDeck = OwnerDeckView()
  private var owners: [VideoOwner] = []
  private var ownerFeedItems: [Int64: [VideoItem]] = [:]
  private var ownerPopularItems: [Int64: [VideoItem]] = [:]
  private var requestedOwners = Set<Int64>()
  private var requestedPopularOwners = Set<Int64>()
  private var pendingOwnerRequests = 0
  private var requestedFollowStates = Set<Int64>()
  private var latestSection: UIView?
  private var latestStack: UIStackView?
  private var popularSection: UIView?
  private var popularStack: UIStackView?
  private let likeValue = UILabel()
  private let favoriteValue = UILabel()
  private let coinValue = UILabel()
  private let likeIcon = UIImageView()
  private let coinIcon = CoinStateView()
  private let favoriteIcon = UIImageView()
  private let shareIcon = UIImageView()
  private let shareTitle = UILabel()
  private var likeCount: Int64 = 0
  private var favoriteCount: Int64 = 0
  private var coinCount: Int64 = 0
  private var liked = false
  private var faved = false
  private var userCoins = 0
  private var favoriteFolders: [FavoriteFolder] = []
  private var likeRequesting = false
  private var coinRequesting = false
  private var detailAid: Int64 = 0
  private var detailBvid = ""
  private let descLabel = UILabel()
  private let descCard = UIView()
  private let qualitySetting = UILabel()
  private let danmakuSetting = UILabel()
  private let loopSetting = UILabel()
  private let qualityChips = UIStackView()
  private var qualityButtons: [UIButton] = []
  private var qualityValue = 80
  private var danmakuOn = true
  private var loopOn = false
  private let danmakuPanel = UIStackView()
  private var danmakuValueLabels: [UILabel] = []
  private var danmakuSliders: [UISlider] = []
  private var danmakuAreaPercent = DanmakuSettings.defaultAreaPercent
  private var danmakuAreaSlider: UISlider?
  private var danmakuAreaValueLabel: UILabel?
  private var danmakuOpacity: Float = 88
  private var danmakuSize: Float = 100
  private var danmakuSpeed: Float = 100
  private var danmakuWeight: Int = DanmakuSettings.defaultWeight
  private var danmakuWeightControl: UISegmentedControl?
  private var detailMid: Int64 = 0
  private var dismissPan: UIPanGestureRecognizer?
  private var closeSwipePan: UIPanGestureRecognizer?
  private weak var tabSwipeRecognizer: UIGestureRecognizer?
  private var closeSwipeStarted = false
  private var pullDownPan: UIPanGestureRecognizer?
  private var pullDownArmed = false
  private var lastDockScrollPosition: CGFloat?

  init(item: VideoItem) {
    self.item = item
    super.init(nibName: nil, bundle: nil)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .clear

    card.backgroundColor = NativeTheme.surface
    card.layer.cornerRadius = embedded ? 0 : NativeTheme.cornerRadius
    card.layer.cornerCurve = .continuous
    card.clipsToBounds = true
    view.addSubview(card)
    card.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      card.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      card.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      card.topAnchor.constraint(equalTo: view.topAnchor),
      card.bottomAnchor.constraint(equalTo: view.bottomAnchor),
    ])

    if embedded {
      headerBar.backgroundColor = .clear
      view.addSubview(headerBar)
      headerBar.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        headerBar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
        headerBar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
        headerBar.topAnchor.constraint(equalTo: view.topAnchor),
        headerBar.heightAnchor.constraint(equalToConstant: 56),
      ])
      headerBlur.isUserInteractionEnabled = false
      headerBlur.clipsToBounds = true
      headerBlur.contentView.backgroundColor = NativeTheme.glassWhite
      headerBar.addSubview(headerBlur)
      headerBlur.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        headerBlur.leadingAnchor.constraint(equalTo: headerBar.leadingAnchor),
        headerBlur.trailingAnchor.constraint(equalTo: headerBar.trailingAnchor),
        headerBlur.topAnchor.constraint(equalTo: headerBar.topAnchor),
        headerBlur.bottomAnchor.constraint(equalTo: headerBar.bottomAnchor),
      ])
      let headerLine = UIView()
      headerLine.backgroundColor = NativeTheme.hairline
      headerLine.isUserInteractionEnabled = false
      headerBar.addSubview(headerLine)
      headerLine.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        headerLine.leadingAnchor.constraint(equalTo: headerBar.leadingAnchor, constant: 10),
        headerLine.trailingAnchor.constraint(equalTo: headerBar.trailingAnchor, constant: -10),
        headerLine.bottomAnchor.constraint(equalTo: headerBar.bottomAnchor),
        headerLine.heightAnchor.constraint(equalToConstant: 0.5),
      ])
      headerTitle.text = "详情"
      headerTitle.font = NativeTheme.font(16, weight: .bold)
      headerTitle.textColor = NativeTheme.foreground
      view.addSubview(headerTitle)
      headerTitle.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        headerTitle.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 10),
        headerTitle.centerYAnchor.constraint(equalTo: view.topAnchor, constant: 28),
      ])
      view.bringSubviewToFront(headerTitle)
    }

    scroll.alwaysBounceVertical = true
    scroll.showsVerticalScrollIndicator = false
    scroll.contentInsetAdjustmentBehavior = .never
    scroll.delegate = self
    card.addSubview(scroll)
    scroll.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      scroll.leadingAnchor.constraint(equalTo: card.leadingAnchor),
      scroll.trailingAnchor.constraint(equalTo: card.trailingAnchor),
      scroll.topAnchor.constraint(equalTo: card.topAnchor),
      scroll.bottomAnchor.constraint(equalTo: card.bottomAnchor),
    ])

    let stack = UIStackView()
    stack.axis = .vertical
    stack.alignment = .fill
    stack.spacing = 14
    scroll.addSubview(stack)
    stack.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      stack.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor, constant: 10),
      stack.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor, constant: -10),
      stack.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor,
                                 constant: embedded ? 12 : view.safeAreaInsets.top + 16),
      stack.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -32),
      stack.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor, constant: -20),
    ])

    cover.contentMode = .scaleAspectFill
    cover.clipsToBounds = true
    cover.layer.cornerRadius = NativeTheme.videoCornerRadius
    cover.layer.cornerCurve = .continuous
    cover.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.18)
    ImageLoader.shared.load(item.pic, into: cover)
    let hero = UIView()
    hero.addSubview(cover)
    cover.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      cover.leadingAnchor.constraint(equalTo: hero.leadingAnchor),
      cover.trailingAnchor.constraint(equalTo: hero.trailingAnchor),
      cover.topAnchor.constraint(equalTo: hero.topAnchor),
      cover.bottomAnchor.constraint(equalTo: hero.bottomAnchor),
      cover.heightAnchor.constraint(equalTo: cover.widthAnchor, multiplier: 9.0 / 16.0),
    ])
    durationChip.text = item.duration
    durationChip.font = NativeTheme.numberFont(11)
    durationChip.textColor = .white
    durationChip.textAlignment = .center
    durationChip.backgroundColor = UIColor.black.withAlphaComponent(0.78)
    durationChip.layer.cornerRadius = 4
    durationChip.layer.cornerCurve = .continuous
    durationChip.clipsToBounds = true
    hero.addSubview(durationChip)
    durationChip.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      durationChip.trailingAnchor.constraint(equalTo: hero.trailingAnchor, constant: -8),
      durationChip.bottomAnchor.constraint(equalTo: hero.bottomAnchor, constant: -8),
      durationChip.widthAnchor.constraint(greaterThanOrEqualToConstant: 40),
      durationChip.heightAnchor.constraint(equalToConstant: 18),
    ])
    stack.addArrangedSubview(hero)
    hero.isHidden = embedded

    titleLabel.text = item.title
    titleLabel.font = NativeTheme.font(19, weight: .bold)
    titleLabel.textColor = NativeTheme.foreground
    titleLabel.numberOfLines = 0
    stack.addArrangedSubview(titleLabel)

    let meta = UIStackView()
    meta.axis = .horizontal
    meta.spacing = 6
    meta.alignment = .center

    bvidLabel.font = NativeTheme.numberFont(10.5)
    bvidLabel.textColor = NativeTheme.tertiary
    bvidLabel.text = item.bvid
    bvidLabel.lineBreakMode = .byTruncatingTail

    let copyConfig = UIImage.SymbolConfiguration(pointSize: 8, weight: .semibold)
    copyButton.setImage(UIImage(systemName: "doc.on.doc", withConfiguration: copyConfig),
                        for: .normal)
    copyButton.tintColor = NativeTheme.tertiary
    copyButton.addTarget(self, action: #selector(copyBvid), for: .touchUpInside)
    copyButton.translatesAutoresizingMaskIntoConstraints = false
    copyButton.widthAnchor.constraint(equalToConstant: 14).isActive = true
    copyButton.heightAnchor.constraint(equalToConstant: 14).isActive = true

    let bvidRow = UIStackView(arrangedSubviews: [bvidLabel, copyButton])
    bvidRow.axis = .horizontal
    bvidRow.spacing = 4
    bvidRow.alignment = .center

    playLabel.font = NativeTheme.numberFont(10.5)
    playLabel.textColor = NativeTheme.playCountColor(item.play)
    playLabel.text = (item.playText.isEmpty ? biibiagentCount(item.play) : item.playText) + "播放"

    dateLabel.font = NativeTheme.numberFont(10.5)
    dateLabel.textColor = NativeTheme.freshnessColor(item.pubdate)
    dateLabel.text = Self.dateText(item.pubdate)

    let metaDot = UILabel()
    metaDot.text = "·"
    metaDot.font = NativeTheme.numberFont(10.5)
    metaDot.textColor = NativeTheme.tertiary

    let metaSpacer = UIView()
    metaSpacer.setContentHuggingPriority(.defaultLow, for: .horizontal)
    metaSpacer.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    [bvidRow, metaSpacer, playLabel, metaDot, dateLabel].forEach {
      meta.addArrangedSubview($0)
    }
    stack.addArrangedSubview(meta)

    owners = resolvedOwners()
    ownerDeck.onOpenProfile = { [weak self] mid in self?.onProfile?(mid) }
    ownerDeck.onFollow = { [weak self] owner, next in
      self?.follow(owner, on: next)
    }
    ownerDeck.setOwners(owners)
    stack.addArrangedSubview(ownerDeck)
    scroll.panGestureRecognizer.require(toFail: ownerDeck.deckPan)

    let actions = UIStackView()
    actions.axis = .horizontal
    actions.distribution = .fillEqually
    actions.alignment = .fill
    actions.backgroundColor = NativeTheme.background
    actions.layer.cornerRadius = detailCardRadius
    actions.layer.cornerCurve = .continuous
    actions.isLayoutMarginsRelativeArrangement = true
    actions.layoutMargins = UIEdgeInsets(top: 7, left: 10, bottom: 7, right: 10)
    stack.addArrangedSubview(actions)
    actions.heightAnchor.constraint(equalToConstant: detailCardHeight).isActive = true

    shareTitle.text = "分享"
    shareTitle.font = NativeTheme.font(11, weight: .semibold)
    shareTitle.textColor = NativeTheme.secondary
    for value in [likeValue, favoriteValue, coinValue] {
      value.font = NativeTheme.numberFont(10, weight: .semibold)
      value.textColor = NativeTheme.secondary
      value.textAlignment = .center
      value.text = "0"
      value.numberOfLines = 1
      value.lineBreakMode = .byTruncatingTail
      value.adjustsFontSizeToFitWidth = true
      value.minimumScaleFactor = 0.7
    }
    coinIcon.setCoinSide(17.5)
    actions.addArrangedSubview(makeActionGroup(
      icon: likeIcon, title: nil,
      count: likeValue, action: #selector(likeTapped)))
    actions.addArrangedSubview(makeActionGroup(
      icon: coinIcon, title: nil,
      count: coinValue, action: #selector(coinTapped)))
    actions.addArrangedSubview(makeActionGroup(
      icon: favoriteIcon, title: nil,
      count: favoriteValue, action: #selector(favoriteTapped)))
    actions.addArrangedSubview(makeActionGroup(
      icon: shareIcon, title: shareTitle,
      count: nil, action: #selector(shareTapped)))
    updateActions()

    descCard.backgroundColor = NativeTheme.background
    descCard.layer.cornerRadius = detailCardRadius
    descCard.layer.cornerCurve = .continuous
    descCard.clipsToBounds = true
    stack.addArrangedSubview(descCard)

    descLabel.numberOfLines = 0
    descCard.addSubview(descLabel)
    descLabel.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      descLabel.leadingAnchor.constraint(equalTo: descCard.leadingAnchor, constant: 10),
      descLabel.trailingAnchor.constraint(equalTo: descCard.trailingAnchor, constant: -10),
      descLabel.topAnchor.constraint(equalTo: descCard.topAnchor, constant: 14),
      descLabel.bottomAnchor.constraint(equalTo: descCard.bottomAnchor, constant: -14),
    ])
    setDescription(item.desc)

    let latest = makeRecommendSection(title: "UP最新视频")
    latestSection = latest.container
    latestStack = latest.stack
    latest.container.isHidden = true
    stack.addArrangedSubview(latest.container)

    let popular = makeRecommendSection(title: "UP最赞视频")
    popularSection = popular.container
    popularStack = popular.stack
    popular.container.isHidden = true
    stack.addArrangedSubview(popular.container)

    qualityValue = initialQuality
    danmakuOn = initialDanmakuOn
    loopOn = initialLoopOn
    let defaults = UserDefaults.standard
    danmakuOpacity = defaults.object(forKey: "danmaku_opacity") == nil
      ? 88 : defaults.float(forKey: "danmaku_opacity")
    danmakuSize = defaults.object(forKey: "danmaku_size") == nil
      ? 100 : defaults.float(forKey: "danmaku_size")
    danmakuSpeed = defaults.object(forKey: "danmaku_speed") == nil
      ? 100 : defaults.float(forKey: "danmaku_speed")
    danmakuWeight = DanmakuSettings.weight(defaults: defaults)
    danmakuAreaPercent = DanmakuSettings.areaPercent(defaults: defaults)

    if embedded {
      let swipe = UIPanGestureRecognizer(target: self, action: #selector(handleCloseSwipe(_:)))
      swipe.delegate = self
      scroll.panGestureRecognizer.require(toFail: swipe)
      view.addGestureRecognizer(swipe)
      closeSwipePan = swipe

      let pull = UIPanGestureRecognizer(target: self, action: #selector(handlePullDown(_:)))
      pull.delegate = self
      scroll.panGestureRecognizer.require(toFail: pull)
      view.addGestureRecognizer(pull)
      pullDownPan = pull
    } else {
      let pan = UIPanGestureRecognizer(target: self, action: #selector(handlePan(_:)))
      pan.delegate = self
      view.addGestureRecognizer(pan)
      dismissPan = pan
    }

    NotificationCenter.default.addObserver(
      self, selector: #selector(followStateChanged(_:)),
      name: FollowStateStore.changed, object: nil)
    loadDetail()
    loadOwnerData(owners)
    refreshFollowStates()
  }

  private func resolvedOwners() -> [VideoOwner] {
    if !item.owners.isEmpty {
      return item.owners.filter { $0.mid > 0 || !$0.name.isEmpty }
    }
    if item.mid > 0 || !item.owner.isEmpty {
      return [VideoOwner(mid: item.mid, name: item.owner, face: item.ownerFace)]
    }
    return []
  }

  private func applyOwners(_ newOwners: [VideoOwner]) {
    let filtered = newOwners.filter { $0.mid > 0 || !$0.name.isEmpty }
    guard !filtered.isEmpty else { return }
    var merged = filtered
    for index in merged.indices {
      if let old = owners.first(where: { $0.mid == merged[index].mid }) {
        if merged[index].name.isEmpty { merged[index].name = old.name }
        if merged[index].face.isEmpty { merged[index].face = old.face }
        if merged[index].role.isEmpty { merged[index].role = old.role }
        if merged[index].follower == 0 { merged[index].follower = old.follower }
      }
    }
    owners = merged
    ownerDeck.setOwners(merged)
    loadOwnerData(merged)
    refreshFollowStates()
  }

  private func loadOwnerData(_ list: [VideoOwner]) {
    var started = false
    for owner in list where owner.mid > 0 {
      if !requestedOwners.contains(owner.mid) {
        requestedOwners.insert(owner.mid)
        pendingOwnerRequests += 1
        started = true
        BiliAPI.shared.upPage(mid: owner.mid, page: 1, order: "pubdate") {
          [weak self] result in
          guard let self = self else { return }
          self.pendingOwnerRequests = max(0, self.pendingOwnerRequests - 1)
          if case .success(let up) = result {
            var updated = self.owners.first(where: { $0.mid == owner.mid })
              ?? VideoOwner(mid: owner.mid, name: owner.name, face: owner.face)
            if !up.name.isEmpty { updated.name = up.name }
            if !up.face.isEmpty { updated.face = up.face }
            if up.follower > 0 { updated.follower = up.follower }
            self.ownerFeedItems[owner.mid] = up.items
            self.ownerDeck.updateOwner(updated)
            if let index = self.owners.firstIndex(where: { $0.mid == owner.mid }) {
              self.owners[index] = updated
            }
          }
          self.renderRecommendationsIfSettled()
        }
      }
      if !requestedPopularOwners.contains(owner.mid) {
        requestedPopularOwners.insert(owner.mid)
        pendingOwnerRequests += 1
        started = true
        BiliAPI.shared.spaceVideos(mid: owner.mid, page: 1, order: "click") {
          [weak self] result in
          guard let self = self else { return }
          self.pendingOwnerRequests = max(0, self.pendingOwnerRequests - 1)
          if case .success(let items) = result {
            self.ownerPopularItems[owner.mid] = items
          }
          self.renderRecommendationsIfSettled()
        }
      }
    }
    if !started, pendingOwnerRequests == 0 {
      renderRecommendations()
    }
  }

  private func renderRecommendationsIfSettled() {
    guard pendingOwnerRequests == 0 else { return }
    renderRecommendations()
  }

  private func refreshFollowStates() {
    for owner in owners where owner.mid > 0 {
      guard !requestedFollowStates.contains(owner.mid) else { continue }
      requestedFollowStates.insert(owner.mid)
      if let cached = FollowStateStore.cached(mid: owner.mid) {
        ownerDeck.setFollowState(mid: owner.mid, followed: cached)
      }
      let token = FollowStateStore.beginRefresh(mid: owner.mid)
      BiliAPI.shared.followState(mid: owner.mid) { [weak self] followed in
        guard let self = self, let followed = followed else { return }
        guard FollowStateStore.applyRemote(mid: owner.mid, followed: followed,
                                           token: token) else { return }
        self.ownerDeck.setFollowState(mid: owner.mid, followed: followed)
      }
    }
  }

  @objc private func followStateChanged(_ note: Notification) {
    let changedMid = (note.userInfo?["mid"] as? Int64)
      ?? (note.userInfo?["mid"] as? NSNumber)?.int64Value ?? 0
    guard changedMid > 0, let raw = note.userInfo?["followed"] else { return }
    let followed = (raw as? Bool) ?? ((raw as? NSNumber)?.boolValue)
    guard let followed = followed else { return }
    ownerDeck.setFollowState(mid: changedMid, followed: followed)
  }

  private func follow(_ owner: VideoOwner, on: Bool) {
    guard owner.mid > 0 else { return }
    ownerDeck.setFollowBusy(mid: owner.mid, busy: true)
    BiliAPI.shared.follow(mid: owner.mid, on: on) { [weak self] ok in
      guard let self = self else { return }
      self.ownerDeck.setFollowBusy(mid: owner.mid, busy: false)
      guard ok else { return }
      FollowStateStore.set(mid: owner.mid, followed: on)
      self.ownerDeck.setFollowState(mid: owner.mid, followed: on)
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    if embedded {
      scroll.contentInset.top = 56
      scroll.contentInset.bottom = 96 + view.safeAreaInsets.bottom
      scroll.verticalScrollIndicatorInsets.top = 56
      scroll.verticalScrollIndicatorInsets.bottom = 60
    }
  }

  func scrollViewDidScroll(_ scrollView: UIScrollView) {
    guard scrollView === scroll else { return }
    if scrollView.isDragging {
      let position = scrollView.contentOffset.y + scrollView.contentInset.top
      if let last = lastDockScrollPosition {
        let delta = position - last
        if abs(delta) > 2 {
          onScroll?(delta, position)
        }
      }
      lastDockScrollPosition = position
    } else {
      lastDockScrollPosition = nil
    }
  }

  @objc private func handleCloseSwipe(_ gesture: UIPanGestureRecognizer) {
    let width = max(1, view.bounds.width)
    let translation = gesture.translation(in: view).x
    switch gesture.state {
    case .began:
      closeSwipeStarted = false
    case .changed:
      if translation > 4, !closeSwipeStarted {
        closeSwipeStarted = true
        onSwipeRightBegan?()
      }
      if closeSwipeStarted {
        onSwipeRightChanged?(max(0, min(1, translation / width)))
      }
    case .ended, .cancelled:
      let velocity = gesture.velocity(in: view).x
      if closeSwipeStarted {
        onSwipeRightEnded?(translation > width * 0.22 || velocity > 380)
      }
      closeSwipeStarted = false
    default:
      break
    }
  }

  @objc private func handlePullDown(_ gesture: UIPanGestureRecognizer) {
    let reference = view.superview ?? view
    let translation = max(0, gesture.translation(in: reference).y)
    let progress = min(1, translation / 240)
    switch gesture.state {
    case .changed:
      onPullDown?(progress)
    case .ended, .cancelled:
      onPullDownEnded?(progress > 0.35 || gesture.velocity(in: reference).y > 450)
    default:
      break
    }
  }

  private func makeSettingsRow(title: String, value: UILabel, chevron: Bool,
                               action: Selector) -> UIView {
    let row = UIButton(type: .custom)
    row.addTarget(self, action: action, for: .touchUpInside)
    row.heightAnchor.constraint(equalToConstant: 52).isActive = true

    let label = UILabel()
    label.text = title
    label.font = NativeTheme.font(13.5, weight: .semibold)
    label.textColor = NativeTheme.foreground
    label.isUserInteractionEnabled = false
    row.addSubview(label)
    row.addSubview(value)
    label.translatesAutoresizingMaskIntoConstraints = false
    value.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      label.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      value.trailingAnchor.constraint(equalTo: row.trailingAnchor,
                                      constant: chevron ? -22 : 0),
      value.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      value.leadingAnchor.constraint(greaterThanOrEqualTo: label.trailingAnchor, constant: 8),
    ])
    if chevron {
      let arrow = UILabel()
      arrow.text = "›"
      arrow.font = NativeTheme.bodyFont(18)
      arrow.textColor = NativeTheme.tertiary
      arrow.isUserInteractionEnabled = false
      row.addSubview(arrow)
      arrow.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        arrow.trailingAnchor.constraint(equalTo: row.trailingAnchor),
        arrow.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      ])
    }
    return row
  }

  private func settingsSeparator() -> UIView {
    let line = UIView()
    line.backgroundColor = NativeTheme.hairline
    line.heightAnchor.constraint(equalToConstant: 0.5).isActive = true
    return line
  }

  private func makeDanmakuPanel() -> UIView {
    danmakuPanel.axis = .vertical
    danmakuPanel.alignment = .fill
    danmakuPanel.spacing = 0
    danmakuPanel.isHidden = true
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuSwitchRow("弹幕显示", isOn: danmakuOn))
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuWeightRow())
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuSliderRow(
      "不透明度", min: 0, max: 100, value: danmakuOpacity, tag: 0))
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuSliderRow(
      "字号", min: 50, max: 150, value: danmakuSize, tag: 1))
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuSliderRow(
      "速度", min: 50, max: 200, value: danmakuSpeed, tag: 2))
    danmakuPanel.addArrangedSubview(settingsSeparator())
    danmakuPanel.addArrangedSubview(makeDanmakuAreaRow())
    let bottom = UIView()
    bottom.heightAnchor.constraint(equalToConstant: 6).isActive = true
    danmakuPanel.addArrangedSubview(bottom)
    return danmakuPanel
  }

  private func makeDanmakuSwitchRow(_ title: String, isOn: Bool) -> UIView {
    let row = UIView()
    row.heightAnchor.constraint(equalToConstant: 48).isActive = true
    let label = UILabel()
    label.text = title
    label.font = NativeTheme.font(12.5, weight: .medium)
    label.textColor = NativeTheme.foreground
    row.addSubview(label)
    label.translatesAutoresizingMaskIntoConstraints = false
    let toggle = UISwitch()
    toggle.isOn = isOn
    toggle.onTintColor = NativeTheme.navBlue
    toggle.addTarget(self, action: #selector(danmakuSwitchChanged(_:)), for: .valueChanged)
    row.addSubview(toggle)
    toggle.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      label.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      toggle.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      toggle.centerYAnchor.constraint(equalTo: row.centerYAnchor),
    ])
    return row
  }

  private func makeDanmakuWeightRow() -> UIView {
    let row = UIView()
    row.heightAnchor.constraint(equalToConstant: 48).isActive = true
    let label = UILabel()
    label.text = "字体粗细"
    label.font = NativeTheme.font(12.5, weight: .medium)
    label.textColor = NativeTheme.foreground
    row.addSubview(label)
    label.translatesAutoresizingMaskIntoConstraints = false
    let control = UISegmentedControl(items: DanmakuSettings.weightLabels)
    control.selectedSegmentIndex = danmakuWeight
    control.selectedSegmentTintColor = NativeTheme.tabPill
    control.setTitleTextAttributes([.font: NativeTheme.font(12, weight: .medium),
                                    .foregroundColor: NativeTheme.secondary], for: .normal)
    control.setTitleTextAttributes([.font: NativeTheme.font(12, weight: .semibold),
                                    .foregroundColor: NativeTheme.navBlue], for: .selected)
    control.addTarget(self, action: #selector(danmakuWeightChanged(_:)), for: .valueChanged)
    row.addSubview(control)
    control.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      label.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      control.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      control.centerYAnchor.constraint(equalTo: row.centerYAnchor),
      control.leadingAnchor.constraint(greaterThanOrEqualTo: label.trailingAnchor, constant: 12),
      control.widthAnchor.constraint(greaterThanOrEqualToConstant: 156),
    ])
    danmakuWeightControl = control
    return row
  }

  @objc private func danmakuWeightChanged(_ sender: UISegmentedControl) {
    danmakuWeight = sender.selectedSegmentIndex
    DanmakuSettings.setWeight(danmakuWeight)
    onDanmakuSettingsChanged?()
  }

  private func makeDanmakuSliderRow(_ title: String, min: Float, max: Float,
                                     value: Float, tag: Int) -> UIView {
    let row = UIView()
    row.heightAnchor.constraint(equalToConstant: 64).isActive = true
    let label = UILabel()
    label.text = title
    label.font = NativeTheme.font(12.5, weight: .medium)
    label.textColor = NativeTheme.foreground
    row.addSubview(label)
    label.translatesAutoresizingMaskIntoConstraints = false
    let valueLabel = UILabel()
    valueLabel.font = NativeTheme.numberFont(10.5, weight: .medium)
    valueLabel.textColor = NativeTheme.secondary
    valueLabel.textAlignment = .right
    row.addSubview(valueLabel)
    valueLabel.translatesAutoresizingMaskIntoConstraints = false
    let slider = UISlider()
    slider.minimumValue = min
    slider.maximumValue = max
    slider.value = value
    slider.tag = tag
    slider.minimumTrackTintColor = NativeTheme.navBlue
    slider.maximumTrackTintColor = NativeTheme.hairline
    slider.addTarget(self, action: #selector(danmakuSliderChanged(_:)), for: .valueChanged)
    row.addSubview(slider)
    slider.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      label.topAnchor.constraint(equalTo: row.topAnchor, constant: 8),
      valueLabel.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      valueLabel.centerYAnchor.constraint(equalTo: label.centerYAnchor),
      slider.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      slider.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      slider.topAnchor.constraint(equalTo: label.bottomAnchor, constant: 2),
      slider.bottomAnchor.constraint(equalTo: row.bottomAnchor, constant: -4),
    ])
    danmakuValueLabels.append(valueLabel)
    danmakuSliders.append(slider)
    updateDanmakuSliderLabel(tag: tag, value: value)
    return row
  }

  private func makeDanmakuAreaRow() -> UIView {
    let row = UIView()
    row.heightAnchor.constraint(equalToConstant: 64).isActive = true
    let label = UILabel()
    label.text = "显示区域"
    label.font = NativeTheme.font(12.5, weight: .medium)
    label.textColor = NativeTheme.foreground
    row.addSubview(label)
    label.translatesAutoresizingMaskIntoConstraints = false
    let valueLabel = UILabel()
    valueLabel.text = "\(Int(danmakuAreaPercent))%"
    valueLabel.font = NativeTheme.numberFont(10.5, weight: .medium)
    valueLabel.textColor = NativeTheme.secondary
    valueLabel.textAlignment = .right
    row.addSubview(valueLabel)
    valueLabel.translatesAutoresizingMaskIntoConstraints = false
    let slider = UISlider()
    slider.minimumValue = DanmakuSettings.areaMinimum
    slider.maximumValue = DanmakuSettings.areaMaximum
    slider.value = danmakuAreaPercent
    slider.minimumTrackTintColor = NativeTheme.navBlue
    slider.maximumTrackTintColor = NativeTheme.hairline
    slider.addTarget(self, action: #selector(danmakuAreaSliderChanged(_:)),
                     for: .valueChanged)
    row.addSubview(slider)
    slider.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      label.topAnchor.constraint(equalTo: row.topAnchor, constant: 8),
      valueLabel.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      valueLabel.centerYAnchor.constraint(equalTo: label.centerYAnchor),
      slider.leadingAnchor.constraint(equalTo: row.leadingAnchor),
      slider.trailingAnchor.constraint(equalTo: row.trailingAnchor),
      slider.topAnchor.constraint(equalTo: label.bottomAnchor, constant: 2),
      slider.bottomAnchor.constraint(equalTo: row.bottomAnchor, constant: -4),
    ])
    danmakuAreaSlider = slider
    danmakuAreaValueLabel = valueLabel
    return row
  }

  private func updateDanmakuSliderLabel(tag: Int, value: Float) {
    guard tag < danmakuValueLabels.count else { return }
    switch tag {
    case 0, 1:
      danmakuValueLabels[tag].text = "\(Int(value))%"
    default:
      danmakuValueLabels[tag].text = String(format: "%.1f×", Double(value) / 100.0)
    }
  }

  @objc private func danmakuSwitchChanged(_ sender: UISwitch) {
    danmakuOn = sender.isOn
    UserDefaults.standard.set(danmakuOn, forKey: "danmaku_enabled")
    updateSettingsLabels()
    onDanmaku?(danmakuOn)
    onDanmakuSettingsChanged?()
  }

  @objc private func danmakuSliderChanged(_ sender: UISlider) {
    if sender.tag == 2 {
      sender.value = (sender.value / 10).rounded() * 10
    }
    let value = sender.value
    let defaults = UserDefaults.standard
    switch sender.tag {
    case 0:
      danmakuOpacity = value
      defaults.set(value, forKey: "danmaku_opacity")
    case 1:
      danmakuSize = value
      defaults.set(value, forKey: "danmaku_size")
    default:
      danmakuSpeed = value
      defaults.set(value, forKey: "danmaku_speed")
    }
    updateDanmakuSliderLabel(tag: sender.tag, value: value)
    onDanmakuSettingsChanged?()
  }

  @objc private func danmakuAreaSliderChanged(_ sender: UISlider) {
    let snapped = DanmakuSettings.snapArea(sender.value)
    if abs(snapped - sender.value) > 0.01 {
      sender.value = snapped
      UISelectionFeedbackGenerator().selectionChanged()
    }
    guard abs(snapped - danmakuAreaPercent) > 0.01 else { return }
    danmakuAreaPercent = snapped
    DanmakuSettings.setAreaPercent(snapped)
    danmakuAreaValueLabel?.text = "\(Int(snapped))%"
    onDanmakuSettingsChanged?()
  }

  private func makeQualityChips() -> UIView {
    qualityChips.axis = .horizontal
    qualityChips.spacing = 6
    qualityChips.alignment = .center
    qualityChips.isLayoutMarginsRelativeArrangement = true
    qualityChips.layoutMargins = UIEdgeInsets(top: 0, left: 0, bottom: 10, right: 0)
    qualityChips.isHidden = true
    let options: [(String, Int)] = [
      ("1080P60", 116), ("1080P+", 112), ("1080P", 80),
      ("720P", 64), ("480P", 32),
    ]
    for entry in options {
      let button = UIButton(type: .custom)
      button.setTitle(entry.0, for: .normal)
      button.titleLabel?.font = NativeTheme.font(10, weight: .bold)
      button.layer.cornerRadius = NativeTheme.cornerRadius
      button.layer.cornerCurve = .continuous
      button.layer.borderWidth = 1
      button.contentEdgeInsets = UIEdgeInsets(top: 5, left: 9, bottom: 5, right: 9)
      button.heightAnchor.constraint(equalToConstant: 26).isActive = true
      button.tag = entry.1
      button.addTarget(self, action: #selector(qualityChipTapped(_:)), for: .touchUpInside)
      qualityButtons.append(button)
      qualityChips.addArrangedSubview(button)
    }
    let spacer = UIView()
    spacer.setContentHuggingPriority(.defaultLow, for: .horizontal)
    qualityChips.addArrangedSubview(spacer)
    updateQualityChips()
    return qualityChips
  }

  @objc private func toggleQualityChips() {
    qualityChips.isHidden.toggle()
    UIView.animate(withDuration: 0.22) {
      self.view.layoutIfNeeded()
    }
  }

  @objc private func qualityChipTapped(_ sender: UIButton) {
    qualityValue = sender.tag
    updateQualityChips()
    updateSettingsLabels()
    onQuality?(sender.tag)
  }

  private func updateQualityChips() {
    for button in qualityButtons {
      let active = button.tag == qualityValue
      button.backgroundColor = active ? NativeTheme.navSoft : .clear
      button.setTitleColor(active ? NativeTheme.navBlue : NativeTheme.secondary,
                           for: .normal)
      button.layer.borderColor = active
        ? NativeTheme.navBlue.withAlphaComponent(0.4).cgColor
        : NativeTheme.hairline.cgColor
    }
  }

  @objc private func toggleDanmakuSetting() {
    danmakuPanel.isHidden.toggle()
    UIView.animate(withDuration: 0.22, animations: {
      self.view.layoutIfNeeded()
    }) { _ in
      guard !self.danmakuPanel.isHidden else { return }
      let rect = self.danmakuPanel.convert(self.danmakuPanel.bounds, to: self.scroll)
      self.scroll.scrollRectToVisible(rect.insetBy(dx: 0, dy: -16), animated: true)
    }
  }

  @objc private func toggleLoopSetting() {
    loopOn.toggle()
    updateSettingsLabels()
    onLoop?(loopOn)
  }

  private func updateSettingsLabels() {
    let name: String
    switch qualityValue {
    case 120: name = "1080P60"
    case 116: name = "1080P60"
    case 112: name = "1080P+"
    case 80: name = "1080P"
    case 74: name = "720P60"
    case 64: name = "720P"
    case 32: name = "480P"
    case 16: name = "360P"
    default: name = "1080P"
    }
    qualitySetting.text = name
    danmakuSetting.text = danmakuOn ? "开" : "关"
    loopSetting.text = loopOn ? "循环" : "单个"
  }

  private func makeActionGroup(icon: UIView, title: UILabel?,
                               count: UILabel?,
                               action: Selector) -> UIView {
    let container = UIView()
    if let imageView = icon as? UIImageView {
      imageView.contentMode = .scaleAspectFit
    }
    icon.translatesAutoresizingMaskIntoConstraints = false
    icon.widthAnchor.constraint(equalToConstant: 24).isActive = true
    icon.heightAnchor.constraint(equalToConstant: 24).isActive = true

    let column = UIStackView()
    column.axis = .vertical
    column.alignment = .center
    column.spacing = 5
    column.addArrangedSubview(icon)
    if let title = title {
      column.addArrangedSubview(title)
    }
    if let count = count {
      column.addArrangedSubview(count)
    }
    container.addSubview(column)
    column.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      column.centerXAnchor.constraint(equalTo: container.centerXAnchor),
      column.centerYAnchor.constraint(equalTo: container.centerYAnchor),
      column.leadingAnchor.constraint(greaterThanOrEqualTo: container.leadingAnchor, constant: 2),
      column.trailingAnchor.constraint(lessThanOrEqualTo: container.trailingAnchor, constant: -2),
    ])
    let button = UIButton(type: .custom)
    button.addTarget(self, action: action, for: .touchUpInside)
    container.addSubview(button)
    button.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      button.leadingAnchor.constraint(equalTo: container.leadingAnchor),
      button.trailingAnchor.constraint(equalTo: container.trailingAnchor),
      button.topAnchor.constraint(equalTo: container.topAnchor),
      button.bottomAnchor.constraint(equalTo: container.bottomAnchor),
    ])
    return container
  }

  private var actionAid: Int64 {
    return detailAid > 0 ? detailAid : item.aid
  }

  private func updateActions(animatedCoin: Bool = false) {
    let config = UIImage.SymbolConfiguration(pointSize: 21, weight: .semibold)
    likeIcon.image = UIImage(systemName: liked ? "hand.thumbsup.fill" : "hand.thumbsup",
                             withConfiguration: config)
    likeIcon.tintColor = liked ? NativeTheme.likePastelActive : NativeTheme.likePastel
    favoriteIcon.image = UIImage(systemName: faved ? "star.fill" : "star",
                                 withConfiguration: config)
    favoriteIcon.tintColor = faved
      ? NativeTheme.favoritePastelActive : NativeTheme.favoritePastel
    shareIcon.image = UIImage(systemName: "square.and.arrow.up", withConfiguration: config)
    shareIcon.tintColor = NativeTheme.sharePastel
    likeValue.text = biibiagentCount(likeCount)
    favoriteValue.text = biibiagentCount(favoriteCount)
    coinValue.text = biibiagentCount(coinCount)
    coinIcon.setCoins(userCoins, animated: animatedCoin)
  }

  @objc private func likeTapped() {
    let aid = actionAid
    guard aid > 0, !likeRequesting else { return }
    let next = !liked
    likeRequesting = true
    BiliAPI.shared.like(aid: aid, on: next) { [weak self] ok in
      guard let self = self else { return }
      self.likeRequesting = false
      guard ok else { return }
      self.liked = next
      self.likeCount = max(0, self.likeCount + (next ? 1 : -1))
      self.updateActions()
      self.animateLike(next)
      self.invalidateInfoCache()
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
  }

  @objc private func coinTapped() {
    let aid = actionAid
    guard aid > 0, !coinRequesting else { return }
    guard userCoins < 2 else {
      UINotificationFeedbackGenerator().notificationOccurred(.warning)
      let shake = CAKeyframeAnimation(keyPath: "transform.translation.x")
      shake.values = [0, -4, 4, -3, 3, 0]
      shake.duration = 0.25
      coinIcon.layer.add(shake, forKey: "coinLimitShake")
      return
    }
    coinRequesting = true
    BiliAPI.shared.coin(aid: aid, count: 1, likeAlso: false) { [weak self] ok in
      guard let self = self else { return }
      self.coinRequesting = false
      guard ok else { return }
      self.userCoins = min(2, self.userCoins + 1)
      self.coinCount += 1
      self.updateActions(animatedCoin: true)
      self.playCoinAnimation()
      self.invalidateInfoCache()
      UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }
  }

  @objc private func favoriteTapped() {
    let aid = actionAid
    guard aid > 0 else { return }
    let sheet = FavoriteFolderSheetViewController()
    sheet.aid = aid
    sheet.initialFolders = favoriteFolders
    sheet.modalPresentationStyle = .overFullScreen
    sheet.onToggle = { [weak self] folder, on, done in
      guard let self = self else { done(false); return }
      BiliAPI.shared.favorite(aid: aid, folderId: folder.id, on: on) {
        [weak self] ok in
        guard let self = self else { done(ok); return }
        if ok {
          self.applyFolder(folder, faved: on)
          let wasFaved = self.faved
          let any = self.favoriteFolders.contains { $0.faved }
          self.faved = any
          if any != wasFaved {
            self.favoriteCount = max(0, self.favoriteCount + (any ? 1 : -1))
          }
          self.updateActions()
          self.invalidateInfoCache()
          UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
        done(ok)
      }
    }
    present(sheet, animated: false)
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

  private func invalidateInfoCache() {
    BiliAPI.shared.invalidateVideoInfo(
      aid: actionAid,
      bvid: detailBvid.isEmpty ? item.bvid : detailBvid)
  }

  private func animateLike(_ on: Bool) {
    likeIcon.layer.removeAllAnimations()
    let bounce = CASpringAnimation(keyPath: "transform.scale")
    bounce.fromValue = on ? 0.7 : 1.18
    bounce.toValue = 1.0
    bounce.mass = 0.5
    bounce.stiffness = 320
    bounce.damping = 12
    bounce.initialVelocity = 0
    bounce.duration = bounce.settlingDuration
    likeIcon.layer.add(bounce, forKey: "likeBounce")
    if on, let host = view {
      let iconRect = likeIcon.convert(likeIcon.bounds, to: host)
      let side = max(24, min(iconRect.width, iconRect.height) + 6)
      let ring = UIView(frame: CGRect(
        x: iconRect.midX - side / 2,
        y: iconRect.midY - side / 2,
        width: side,
        height: side))
      ring.backgroundColor = .clear
      ring.isUserInteractionEnabled = false
      ring.layer.cornerRadius = side / 2
      ring.layer.borderWidth = 1.5
      ring.layer.borderColor = NativeTheme.likePastelActive
        .withAlphaComponent(0.75).cgColor
      ring.alpha = 0.9
      host.addSubview(ring)
      UIView.animate(withDuration: 0.5, delay: 0, options: [.curveEaseOut]) {
        ring.transform = CGAffineTransform(scaleX: 2.1, y: 2.1)
        ring.alpha = 0
      } completion: { _ in
        ring.removeFromSuperview()
      }
    } else {
      let pulse = CABasicAnimation(keyPath: "opacity")
      pulse.fromValue = 1.0
      pulse.toValue = 0.35
      pulse.duration = 0.12
      pulse.autoreverses = true
      likeIcon.layer.add(pulse, forKey: "unlikePulse")
    }
  }

  private func playCoinAnimation() {
    coinValue.layer.removeAllAnimations()
    let pop = CASpringAnimation(keyPath: "transform.scale")
    pop.fromValue = 0.72
    pop.toValue = 1.0
    pop.mass = 0.4
    pop.stiffness = 420
    pop.damping = 14
    pop.duration = pop.settlingDuration
    coinValue.layer.add(pop, forKey: "coinValuePop")
  }

  @objc private func shareTapped() {
    let bvid = detailBvid.isEmpty ? item.bvid : detailBvid
    let title = (titleLabel.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    BiliAPI.shared.shareText(
      aid: actionAid,
      bvid: bvid,
      title: title.isEmpty ? item.title : title
    ) { [weak self] text in
      guard let self = self, !text.isEmpty else { return }
      ClipboardShareWatcher.shared.ignore(text)
      UIPasteboard.general.string = text
      UIImpactFeedbackGenerator(style: .light).impactOccurred()
      self.shareTitle.text = "已复制"
      DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { [weak self] in
        self?.shareTitle.text = "分享"
      }
    }
  }

  private func loadDetail() {
    BiliAPI.shared.videoInfo(item.bvid) { [weak self] result in
      guard let self = self, case .success(let json) = result else { return }
      let title = biibiagentString(json["title"])
      if !title.isEmpty { self.titleLabel.text = title }
      let desc = biibiagentString(json["desc"])
      if !desc.isEmpty {
        self.setDescription(desc)
      }
      let pic = biibiagentHTTPS(biibiagentString(json["pic"]))
      if !pic.isEmpty { ImageLoader.shared.load(pic, into: self.cover) }
      let owner = biibiagentString(json["owner"])
      let face = biibiagentHTTPS(biibiagentString(json["ownerFace"]))
      self.detailMid = biibiagentInt64(json["mid"])
      if let list = json["owners"] as? [[String: Any]] {
        let parsed = list.map { VideoOwner(json: $0) }
        if !parsed.isEmpty {
          self.applyOwners(parsed)
        }
      } else if self.owners.isEmpty, self.detailMid > 0 {
        self.applyOwners([VideoOwner(mid: self.detailMid, name: owner, face: face)])
      }
      self.detailAid = biibiagentInt64(json["aid"])
      self.detailBvid = biibiagentString(json["bvid"])
      if !self.detailBvid.isEmpty {
        self.bvidLabel.text = self.detailBvid
      }
      let duration = biibiagentString(json["duration"])
      if !duration.isEmpty {
        self.timeLabel.text = duration
        self.durationChip.text = duration
      }
      let pubdate = biibiagentInt64(json["pubdate"])
      let date = Self.dateText(pubdate)
      if !date.isEmpty {
        self.dateLabel.text = date
        self.dateLabel.textColor = NativeTheme.freshnessColor(pubdate)
      }
      if let stat = json["stat"] as? [String: Any] {
        let views = biibiagentInt64(stat["view"])
        if views > 0 {
          self.playLabel.text = biibiagentCount(views) + "播放"
          self.playLabel.textColor = NativeTheme.playCountColor(views)
        }
        self.likeCount = biibiagentInt64(stat["like"])
        self.favoriteCount = biibiagentInt64(stat["favorite"])
        self.coinCount = biibiagentInt64(stat["coin"])
      }
      self.liked = biibiagentBool(json["liked"])
      self.faved = biibiagentBool(json["faved"])
      self.userCoins = max(0, min(2, biibiagentInt(json["coined"])))
      if let rows = json["favoriteFolders"] as? [[String: Any]] {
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
      self.updateActions()
    }
  }

  private static func dateText(_ raw: Int64) -> String {
    guard raw > 0 else { return "" }
    let seconds = raw > 100_000_000_000 ? raw / 1000 : raw
    let date = Date(timeIntervalSince1970: TimeInterval(seconds))
    let formatter = DateFormatter()
    formatter.dateFormat = "yyyy年M月d日"
    return formatter.string(from: date)
  }

  @objc private func copyBvid() {
    let bvid = detailBvid.isEmpty ? item.bvid : detailBvid
    guard !bvid.isEmpty else { return }
    UIPasteboard.general.string = bvid
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    let config = UIImage.SymbolConfiguration(pointSize: 8, weight: .semibold)
    copyButton.setImage(UIImage(systemName: "checkmark", withConfiguration: config),
                        for: .normal)
    DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { [weak self] in
      self?.copyButton.setImage(
        UIImage(systemName: "doc.on.doc", withConfiguration: config), for: .normal)
    }
  }

  private func setDescription(_ text: String) {
    let style = NSMutableParagraphStyle()
    style.lineSpacing = 5
    style.lineBreakMode = .byWordWrapping
    descLabel.attributedText = NSAttributedString(
      string: text.isEmpty ? "暂无简介" : text,
      attributes: [
        .font: NativeTheme.bodyFont(13),
        .foregroundColor: NativeTheme.secondary,
        .paragraphStyle: style,
      ])
  }

  private func makeRecommendSection(title text: String)
    -> (container: UIView, stack: UIStackView) {
    let container = UIStackView()
    container.axis = .vertical
    container.alignment = .fill
    container.spacing = 10

    let title = UILabel()
    title.text = text
    title.font = NativeTheme.font(13, weight: .bold)
    title.textColor = NativeTheme.foreground
    container.addArrangedSubview(title)

    let rows = UIStackView()
    rows.axis = .vertical
    rows.alignment = .fill
    rows.spacing = 0
    container.addArrangedSubview(rows)
    return (container, rows)
  }

  private func renderRecommendations() {
    let latest = pickLatest()
    let popular = pickPopular(excluding: Set(latest.map { $0.bvid }))
    populateRecommendations(latestStack, videos: latest)
    populateRecommendations(popularStack, videos: popular)
    latestSection?.isHidden = latest.isEmpty
    popularSection?.isHidden = popular.isEmpty
  }

  private func populateRecommendations(_ rows: UIStackView?, videos: [VideoItem]) {
    guard let rows = rows else { return }
    for view in rows.arrangedSubviews {
      rows.removeArrangedSubview(view)
      view.removeFromSuperview()
    }
    for video in videos {
      let row = VideoRowView(horizontalInset: 0)
      row.configureUp(video, showOwner: true)
      let button = UIButton(type: .custom)
      button.backgroundColor = .clear
      button.addAction(UIAction { [weak self] _ in
        Haptics.tap()
        self?.onOpenVideo?(video)
      }, for: .touchUpInside)
      row.addSubview(button)
      button.translatesAutoresizingMaskIntoConstraints = false
      NSLayoutConstraint.activate([
        button.leadingAnchor.constraint(equalTo: row.leadingAnchor),
        button.trailingAnchor.constraint(equalTo: row.trailingAnchor),
        button.topAnchor.constraint(equalTo: row.topAnchor),
        button.bottomAnchor.constraint(equalTo: row.bottomAnchor),
      ])
      rows.addArrangedSubview(row)
    }
  }

  private func pickLatest() -> [VideoItem] {
    let pools = owners.compactMap { owner -> [VideoItem]? in
      guard let items = ownerFeedItems[owner.mid] else { return nil }
      let filtered = items.filter { isRecommendable($0) }
        .sorted { $0.pubdate > $1.pubdate }
      return filtered.isEmpty ? nil : filtered
    }
    var selected = roundRobin(pools, limit: 5, excluding: [])
    selected.sort { $0.pubdate > $1.pubdate }
    return selected
  }

  private func pickPopular(excluding: Set<String>) -> [VideoItem] {
    let pools = owners.compactMap { owner -> [VideoItem]? in
      let source = ownerPopularItems[owner.mid] ?? ownerFeedItems[owner.mid] ?? []
      let filtered = source.filter { isRecommendable($0) }
      guard !filtered.isEmpty else { return nil }
      let usesLikes = filtered.contains { $0.like > 0 }
      return filtered.sorted {
        let lhs = usesLikes && $0.like > 0 ? $0.like : $0.play
        let rhs = usesLikes && $1.like > 0 ? $1.like : $1.play
        return lhs > rhs
      }
    }
    var selected = roundRobin(pools, limit: 5, excluding: excluding)
    if selected.count < 5 {
      var seen = Set(selected.map { $0.bvid })
      let rest = pools.flatMap { $0 }.sorted {
        let lhs = $0.like > 0 ? $0.like : $0.play
        let rhs = $1.like > 0 ? $1.like : $1.play
        return lhs > rhs
      }
      for video in rest where selected.count < 5 {
        if seen.insert(video.bvid).inserted {
          selected.append(video)
        }
      }
    }
    return selected
  }

  private func roundRobin(_ pools: [[VideoItem]], limit: Int,
                          excluding: Set<String>) -> [VideoItem] {
    guard !pools.isEmpty else { return [] }
    var selected: [VideoItem] = []
    var seen = excluding
    var round = 0
    let maxCount = pools.map { $0.count }.max() ?? 0
    while selected.count < limit, round < maxCount {
      for pool in pools where round < pool.count {
        let video = pool[round]
        if seen.insert(video.bvid).inserted {
          selected.append(video)
          if selected.count == limit { break }
        }
      }
      round += 1
    }
    return selected
  }

  private func isRecommendable(_ video: VideoItem) -> Bool {
    return !video.bvid.isEmpty && video.bvid != item.bvid
      && video.bvid != detailBvid
  }

  func containsHorizontalVideoFeed(_ touched: UIView?) -> Bool {
    guard ownerDeck.isStacked else { return false }
    return isInsideOwnerDeck(touched)
  }

  func isInsideOwnerDeck(_ touched: UIView?) -> Bool {
    guard let touched = touched else { return false }
    return touched === ownerDeck || touched.isDescendant(of: ownerDeck)
  }

  /// Let the player's tab swipe win before the detail page's vertical scroll,
  /// so a horizontal gesture on the owner card switches tabs instead of being
  /// swallowed by the scroll view.
  func requireTabSwipe(_ recognizer: UIGestureRecognizer) {
    guard tabSwipeRecognizer !== recognizer else { return }
    tabSwipeRecognizer = recognizer
    scroll.panGestureRecognizer.require(toFail: recognizer)
    // A stacked owner card owns horizontal drags in both directions. The
    // player's tab swipe must wait for it, otherwise a right drag on the deck
    // is consumed as a tab switch and the card never follows the finger.
    recognizer.require(toFail: ownerDeck.deckPan)
  }

  /// The player's tab swipe owns horizontal gestures; disable the page scroll
  /// while that gesture is active so a horizontal swipe cannot scroll.
  func setScrollEnabled(_ enabled: Bool) {
    scroll.isScrollEnabled = enabled
  }

  @objc private func handlePan(_ gesture: UIPanGestureRecognizer) {
    let width = max(1, view.bounds.width)
    let reference = view.superview ?? view
    let translation = gesture.translation(in: reference).x
    switch gesture.state {
    case .changed:
      view.transform = CGAffineTransform(translationX: min(0, translation), y: 0)
    case .ended, .cancelled:
      let velocity = gesture.velocity(in: view).x
      if translation < -width * 0.24 || velocity < -350 {
        close()
      } else {
        UIView.animate(withDuration: 0.22) { self.view.transform = .identity }
      }
    default:
      break
    }
  }

  func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    guard let pan = gestureRecognizer as? UIPanGestureRecognizer else { return true }
    if pan === pullDownPan {
      guard embedded, pullDownArmed else { return false }
      let velocity = pan.velocity(in: view)
      let translation = pan.translation(in: view)
      return (translation.y > 2 && abs(translation.y) > abs(translation.x) * 1.1)
        || (velocity.y > 60 && abs(velocity.y) > abs(velocity.x) * 1.1)
    }
    if pan === closeSwipePan {
      let velocity = pan.velocity(in: view)
      let translation = pan.translation(in: view)
      return abs(translation.x) > abs(translation.y) * 1.2
        || abs(velocity.x) > abs(velocity.y) * 1.2
    }
    guard pan === dismissPan else { return true }
    let velocity = pan.velocity(in: view)
    let translation = pan.translation(in: view)
    return abs(translation.x) > abs(translation.y) * 1.1
      || abs(velocity.x) > abs(velocity.y) * 1.1
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    if (gestureRecognizer === closeSwipePan || gestureRecognizer === dismissPan),
       isInsideOwnerDeck(touch.view) {
      return false
    }
    if gestureRecognizer === pullDownPan {
      let x = touch.location(in: view).x
      let width = max(1, view.bounds.width)
      pullDownArmed = x < width / 6.0 || x > width * 5.0 / 6.0
    }
    return true
  }

  private func close() {
    onClose?()
  }

  override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
    super.traitCollectionDidChange(previousTraitCollection)
    card.backgroundColor = NativeTheme.surface
    descLabel.textColor = NativeTheme.secondary
  }
}
