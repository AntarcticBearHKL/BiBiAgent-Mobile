import UIKit

/// Followed creators' timeline. Chrome is deliberately absent: the list runs
/// under one soft top blur, and the whole page is a flat stack of posts split
/// by the same dividers used by comments.
final class DynamicViewController: UIViewController, UIScrollViewDelegate {
  var onOpenVideo: ((VideoItem) -> Void)?
  var onOpenComments: ((DynamicItem) -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onOpenArticle: ((Int64, String) -> Void)?
  var onOpenLink: ((String, String) -> Void)?
  var onLogin: (() -> Void)?
  var onToolbar: ((Bool) -> Void)?

  private let scroll = UIScrollView()
  private let list = UIStackView()
  private let topFade = TopBlurView()

  private let loadingStack = UIStackView()
  private let loadingSpinner = UIActivityIndicatorView(style: .medium)
  private let loadingLabel = UILabel()

  private let stateStack = UIStackView()
  private let stateIconWrap = UIView()
  private let stateIcon = UIImageView()
  private let stateTitle = UILabel()
  private let stateDetail = UILabel()
  private let stateButton = UIButton(type: .system)

  private let footer = UIView()
  private let footerSpinner = UIActivityIndicatorView(style: .medium)

  private var items: [DynamicItem] = []
  private var offset = ""
  private var loading = false
  private var hasMore = true
  private var failed = false
  private var needsLogin = false
  private var requestToken = 0

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = NativeTheme.background

    buildList()
    buildLoading()
    buildState()
    buildFooter()
    reload()
  }

  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    onToolbar?(false)
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    updateInsets()
  }

  override func viewSafeAreaInsetsDidChange() {
    super.viewSafeAreaInsetsDidChange()
    updateInsets()
  }

  private func updateInsets() {
    scroll.contentInset = UIEdgeInsets(top: view.safeAreaInsets.top + 12,
                                       left: 0,
                                       bottom: 112 + view.safeAreaInsets.bottom,
                                       right: 0)
    scroll.verticalScrollIndicatorInsets.top = view.safeAreaInsets.top
    topFade.updateHeight(safeAreaTop: view.safeAreaInsets.top)
  }

  private func buildList() {
    scroll.backgroundColor = .clear
    scroll.alwaysBounceVertical = true
    scroll.showsVerticalScrollIndicator = false
    scroll.contentInsetAdjustmentBehavior = .never
    scroll.delegate = self
    view.addSubview(scroll)
    scroll.translatesAutoresizingMaskIntoConstraints = false

    list.axis = .vertical
    list.spacing = 0
    list.alignment = .fill
    scroll.addSubview(list)
    list.translatesAutoresizingMaskIntoConstraints = false

    NSLayoutConstraint.activate([
      scroll.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      scroll.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      scroll.topAnchor.constraint(equalTo: view.topAnchor),
      scroll.bottomAnchor.constraint(equalTo: view.bottomAnchor),

      list.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
      list.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor),
      list.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor),
      list.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
      list.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
    ])

    topFade.isUserInteractionEnabled = false
    topFade.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(topFade)
    NSLayoutConstraint.activate([
      topFade.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      topFade.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      topFade.topAnchor.constraint(equalTo: view.topAnchor),
    ])
    topFade.updateHeight(safeAreaTop: view.safeAreaInsets.top)
    view.bringSubviewToFront(topFade)
  }

  private func buildLoading() {
    loadingSpinner.color = NativeTheme.secondary
    loadingLabel.text = "正在同步关注动态…"
    loadingLabel.font = NativeTheme.bodyFont(12)
    loadingLabel.textColor = NativeTheme.secondary
    loadingStack.axis = .vertical
    loadingStack.alignment = .center
    loadingStack.spacing = 10
    loadingStack.addArrangedSubview(loadingSpinner)
    loadingStack.addArrangedSubview(loadingLabel)
    loadingStack.isHidden = true
    view.addSubview(loadingStack)
    loadingStack.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      loadingStack.centerXAnchor.constraint(equalTo: view.centerXAnchor),
      loadingStack.centerYAnchor.constraint(equalTo: view.centerYAnchor, constant: -16),
    ])
  }

  private func buildState() {
    stateIconWrap.backgroundColor = NativeTheme.navSoft
    stateIconWrap.layer.cornerRadius = 28
    stateIconWrap.layer.cornerCurve = .continuous
    stateIcon.contentMode = .scaleAspectFit
    stateIcon.tintColor = NativeTheme.navBlue
    stateIconWrap.addSubview(stateIcon)
    stateIconWrap.translatesAutoresizingMaskIntoConstraints = false
    stateIcon.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      stateIconWrap.widthAnchor.constraint(equalToConstant: 56),
      stateIconWrap.heightAnchor.constraint(equalToConstant: 56),
      stateIcon.centerXAnchor.constraint(equalTo: stateIconWrap.centerXAnchor),
      stateIcon.centerYAnchor.constraint(equalTo: stateIconWrap.centerYAnchor),
      stateIcon.widthAnchor.constraint(equalToConstant: 24),
      stateIcon.heightAnchor.constraint(equalToConstant: 24),
    ])

    stateTitle.font = NativeTheme.font(16, weight: .bold)
    stateTitle.textColor = NativeTheme.foreground
    stateTitle.textAlignment = .center
    stateDetail.font = NativeTheme.bodyFont(13)
    stateDetail.textColor = NativeTheme.secondary
    stateDetail.numberOfLines = 0
    stateDetail.textAlignment = .center

    stateButton.titleLabel?.font = NativeTheme.font(12, weight: .bold)
    stateButton.setTitleColor(NativeTheme.navBlue, for: .normal)
    stateButton.backgroundColor = NativeTheme.navSoft
    stateButton.layer.cornerRadius = 10
    stateButton.layer.cornerCurve = .continuous
    stateButton.contentEdgeInsets = UIEdgeInsets(top: 0, left: 18, bottom: 0, right: 18)
    stateButton.heightAnchor.constraint(equalToConstant: 36).isActive = true
    stateButton.addTarget(self, action: #selector(stateAction), for: .touchUpInside)

    stateStack.axis = .vertical
    stateStack.alignment = .center
    stateStack.spacing = 8
    stateStack.addArrangedSubview(stateIconWrap)
    stateStack.addArrangedSubview(stateTitle)
    stateStack.addArrangedSubview(stateDetail)
    stateStack.addArrangedSubview(stateButton)
    stateStack.setCustomSpacing(16, after: stateIconWrap)
    stateStack.setCustomSpacing(18, after: stateDetail)
    stateStack.isHidden = true
    view.addSubview(stateStack)
    stateStack.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      stateStack.centerXAnchor.constraint(equalTo: view.centerXAnchor),
      stateStack.centerYAnchor.constraint(equalTo: view.centerYAnchor, constant: -12),
      stateStack.leadingAnchor.constraint(greaterThanOrEqualTo: view.leadingAnchor, constant: 40),
      stateStack.trailingAnchor.constraint(lessThanOrEqualTo: view.trailingAnchor, constant: -40),
    ])
  }

  private func buildFooter() {
    footer.translatesAutoresizingMaskIntoConstraints = false
    footerSpinner.color = NativeTheme.secondary
    footer.addSubview(footerSpinner)
    footerSpinner.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      footerSpinner.centerXAnchor.constraint(equalTo: footer.centerXAnchor),
      footerSpinner.centerYAnchor.constraint(equalTo: footer.centerYAnchor),
      footer.heightAnchor.constraint(equalToConstant: 44),
    ])
  }

  private func resetAndLoad() {
    requestToken += 1
    offset = ""
    hasMore = true
    failed = false
    needsLogin = false
    load(reset: true)
  }

  // MARK: - Data

  func reload() {
    requestToken += 1
    loading = false
    items = []
    offset = ""
    hasMore = true
    failed = false
    needsLogin = false
    rebuildRows()
    load(reset: true)
  }

  func refreshFromTop() {
    scroll.setContentOffset(CGPoint(x: 0, y: -scroll.adjustedContentInset.top),
                            animated: false)
    reload()
  }

  private func load(reset: Bool) {
    guard !loading else { return }
    guard hasMore || reset else { return }
    let token = requestToken
    if reset {
      offset = ""
      hasMore = true
    }
    let requestOffset = reset ? "" : offset
    loading = true
    updateState()
    updateFooter()
    BiliAPI.shared.dynamicTimeline(offset: requestOffset, filter: "all") { [weak self] result in
      guard let self = self, token == self.requestToken else { return }
      self.loading = false
      switch result {
      case .failure(let error):
        self.failed = true
        if self.items.isEmpty {
          let message = error.localizedDescription
          self.needsLogin = message.contains("登录") ||
            message.lowercased().contains("login")
          self.showState(
            title: self.needsLogin ? "登录后查看关注动态" : "动态加载失败",
            detail: self.needsLogin ? "登录后同步关注 UP 主的新视频和动态。" : message,
            action: self.needsLogin ? "去登录" : "重试",
            icon: self.needsLogin ? "person.crop.circle" : "arrow.clockwise.circle")
        }
      case .success(let value):
        self.failed = false
        self.needsLogin = false
        var seen = Set(self.items.map { $0.id })
        if reset {
          self.items = []
          seen = []
        }
        for row in value.0 where !row.id.isEmpty && !seen.contains(row.id) {
          self.items.append(row)
          seen.insert(row.id)
        }
        self.offset = value.2
        self.hasMore = value.1 && !value.2.isEmpty && value.2 != requestOffset
        self.rebuildRows()
        self.updateState()
      }
      self.updateFooter()
    }
  }

  private func updateState() {
    let empty = items.isEmpty
    loadingStack.isHidden = !(empty && loading)
    scroll.isHidden = empty && !loading
    if empty && loading {
      stateStack.isHidden = true
      loadingSpinner.startAnimating()
      return
    }
    loadingSpinner.stopAnimating()
    guard empty else {
      stateStack.isHidden = true
      return
    }
    if failed || needsLogin {
      return
    }
    showState(title: "还没有新动态",
              detail: "关注 UP 主更新后，新视频和动态会按时间出现在这里。",
              action: "刷新", icon: "person.2")
  }

  private func showState(title: String, detail: String, action: String?, icon: String) {
    stateTitle.text = title
    stateDetail.text = detail
    stateButton.isHidden = action == nil
    stateButton.setTitle(action, for: .normal)
    stateIcon.image = UIImage(systemName: icon)
      ?? UIImage(systemName: "sparkles")
    stateStack.isHidden = false
    loadingStack.isHidden = true
    loadingSpinner.stopAnimating()
    scroll.isHidden = true
  }

  private func updateFooter() {
    if loading && !items.isEmpty {
      if footer.superview == nil {
        list.addArrangedSubview(footer)
      }
      footerSpinner.startAnimating()
    } else {
      footer.removeFromSuperview()
      footerSpinner.stopAnimating()
    }
  }

  @objc private func stateAction() {
    if needsLogin {
      onLogin?()
    } else if failed {
      reload()
    } else {
      resetAndLoad()
    }
  }

  // MARK: - List

  private func rebuildRows() {
    list.arrangedSubviews.forEach { $0.removeFromSuperview() }
    for (index, item) in items.enumerated() {
      let row = DynamicPostView(frame: .zero)
      row.translatesAutoresizingMaskIntoConstraints = false
      row.configure(item, showsTopSeparator: index != 0)
      row.onVideo = { [weak self] video in
        self?.onOpenVideo?(video)
      }
      row.onProfile = { [weak self] mid in
        self?.onProfile?(mid)
      }
      row.onArticle = { [weak self] cvid, title in
        self?.onOpenArticle?(cvid, title)
      }
      row.onLink = { [weak self] url, title in
        self?.onOpenLink?(url, title)
      }
      row.onOpen = { [weak self] in
        guard let self = self else { return }
        if let video = item.video {
          self.onOpenVideo?(video)
        } else {
          self.onOpenComments?(item)
        }
      }
      list.addArrangedSubview(row)
    }
    updateFooter()
  }

  func scrollViewDidScroll(_ scrollView: UIScrollView) {
    guard scrollView === scroll else { return }
    guard !loading, hasMore, !items.isEmpty else { return }
    guard scrollView.contentSize.height > 0 else { return }
    if scrollView.contentOffset.y > scrollView.contentSize.height - scrollView.bounds.height * 1.6 {
      load(reset: false)
    }
  }
}

final class DynamicPostView: UIView, UIGestureRecognizerDelegate {
  var onVideo: ((VideoItem) -> Void)?
  var onProfile: ((Int64) -> Void)?
  var onArticle: ((Int64, String) -> Void)?
  var onLink: ((String, String) -> Void)?
  var onOpen: (() -> Void)?
  var measureOnly = false

  private let contentView = UIView()

  private let avatar = UIImageView()
  private let author = UILabel()
  private let time = UILabel()
  private let text = UILabel()
  private let mediaScroll = UIScrollView()
  private let mediaStack = UIStackView()
  private let videoCard = UIView()
  private let videoCover = UIImageView()
  private let videoDuration = UILabel()
  private let videoTitle = UILabel()
  private let articleCard = UIView()
  private let articleCover = UIImageView()
  private let articleTitle = UILabel()
  private let articleTag = UILabel()
  private let sharedCard = DynamicSharedView()
  private let likeIcon = UIImageView()
  private let likeLabel = UILabel()
  private let commentIcon = UIImageView()
  private let commentLabel = UILabel()
  private let separator = UIView()
  private var video: VideoItem?
  private var profileMid: Int64 = 0
  private var articleId: Int64 = 0
  private var articleTitleText = ""
  private var linkURL = ""
  private var linkTitleText = ""

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
    clipsToBounds = true
    contentView.backgroundColor = .clear
    contentView.clipsToBounds = true
    addSubview(contentView)
    contentView.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      contentView.leadingAnchor.constraint(equalTo: leadingAnchor),
      contentView.trailingAnchor.constraint(equalTo: trailingAnchor),
      contentView.topAnchor.constraint(equalTo: topAnchor),
      contentView.bottomAnchor.constraint(equalTo: bottomAnchor),
    ])

    avatar.contentMode = .scaleAspectFill
    avatar.clipsToBounds = true
    avatar.layer.cornerRadius = 21
    avatar.layer.cornerCurve = .continuous
    avatar.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.14)
    avatar.widthAnchor.constraint(equalToConstant: 42).isActive = true
    avatar.heightAnchor.constraint(equalToConstant: 42).isActive = true
    avatar.isUserInteractionEnabled = true
    avatar.addGestureRecognizer(
      UITapGestureRecognizer(target: self, action: #selector(avatarTapped)))

    author.font = NativeTheme.font(14, weight: .semibold)
    author.textColor = NativeTheme.foreground
    author.numberOfLines = 1
    author.lineBreakMode = .byTruncatingTail
    author.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    time.font = NativeTheme.numberFont(11, weight: .medium)
    time.textColor = NativeTheme.tertiary
    time.textAlignment = .right
    time.setContentHuggingPriority(.required, for: .horizontal)
    time.setContentCompressionResistancePriority(.required, for: .horizontal)

    let owner = UIStackView(arrangedSubviews: [avatar, author])
    owner.axis = .horizontal
    owner.alignment = .center
    owner.spacing = 10
    owner.setContentHuggingPriority(.defaultLow, for: .horizontal)

    // Taller title row: avatar and name on the left, publish time on the right.
    let header = UIStackView(arrangedSubviews: [owner, time])
    header.axis = .horizontal
    header.alignment = .center
    header.spacing = 12
    header.heightAnchor.constraint(equalToConstant: 54).isActive = true

    text.font = NativeTheme.bodyFont(15)
    text.textColor = NativeTheme.foreground.withAlphaComponent(0.92)
    text.numberOfLines = 0
    text.isHidden = true

    // Full-bleed horizontal image rail. Cards are taller than the old grid
    // and can slide past both screen edges.
    mediaScroll.showsHorizontalScrollIndicator = false
    mediaScroll.alwaysBounceHorizontal = true
    mediaScroll.clipsToBounds = true
    mediaScroll.isHidden = true
    mediaScroll.contentInset = UIEdgeInsets(top: 0, left: 10, bottom: 0, right: 10)
    mediaScroll.heightAnchor.constraint(equalToConstant: 380).isActive = true
    mediaScroll.addSubview(mediaStack)
    mediaStack.axis = .horizontal
    mediaStack.spacing = 10
    mediaStack.alignment = .fill
    mediaStack.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      mediaStack.leadingAnchor.constraint(
        equalTo: mediaScroll.contentLayoutGuide.leadingAnchor),
      mediaStack.trailingAnchor.constraint(
        equalTo: mediaScroll.contentLayoutGuide.trailingAnchor),
      mediaStack.topAnchor.constraint(
        equalTo: mediaScroll.contentLayoutGuide.topAnchor),
      mediaStack.bottomAnchor.constraint(
        equalTo: mediaScroll.contentLayoutGuide.bottomAnchor),
      mediaStack.heightAnchor.constraint(
        equalTo: mediaScroll.frameLayoutGuide.heightAnchor),
    ])

    buildVideoCard()
    videoCard.isHidden = true
    buildArticleCard()
    articleCard.isHidden = true
    sharedCard.isHidden = true
    sharedCard.onVideo = { [weak self] video in self?.onVideo?(video) }
    sharedCard.onArticle = { [weak self] cvid, title in self?.onArticle?(cvid, title) }
    sharedCard.onLink = { [weak self] url, title in self?.onLink?(url, title) }
    let footer = buildFooter()

    let top = UIStackView(arrangedSubviews: [header, text])
    top.axis = .vertical
    top.spacing = 12
    top.isLayoutMarginsRelativeArrangement = true
    top.directionalLayoutMargins = NSDirectionalEdgeInsets(
      top: 10, leading: 10, bottom: 0, trailing: 10)

    let bottom = UIStackView(arrangedSubviews: [videoCard, articleCard, sharedCard, footer])
    bottom.axis = .vertical
    bottom.spacing = 12
    bottom.isLayoutMarginsRelativeArrangement = true
    bottom.directionalLayoutMargins = NSDirectionalEdgeInsets(
      top: 0, leading: 10, bottom: 10, trailing: 10)

    let content = UIStackView(arrangedSubviews: [top, mediaScroll, bottom])
    content.axis = .vertical
    content.spacing = 12
    content.alignment = .fill
    contentView.addSubview(content)
    content.translatesAutoresizingMaskIntoConstraints = false

    separator.backgroundColor = NativeTheme.commentSeparator
    contentView.addSubview(separator)
    separator.translatesAutoresizingMaskIntoConstraints = false

    NSLayoutConstraint.activate([
      content.leadingAnchor.constraint(equalTo: contentView.leadingAnchor),
      content.trailingAnchor.constraint(equalTo: contentView.trailingAnchor),
      content.topAnchor.constraint(equalTo: contentView.topAnchor),
      content.bottomAnchor.constraint(equalTo: contentView.bottomAnchor),

      // Divider belongs to the top of every post; the first row hides it.
      separator.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: 6),
      separator.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -6),
      separator.topAnchor.constraint(equalTo: contentView.topAnchor),
      separator.heightAnchor.constraint(equalToConstant: 0.75),
    ])

    let tap = UITapGestureRecognizer(target: self, action: #selector(cellTapped))
    tap.delegate = self
    tap.cancelsTouchesInView = false
    contentView.addGestureRecognizer(tap)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func buildVideoCard() {
    // Full-width cover with the video title underneath.
    videoCard.backgroundColor = .clear
    videoCard.clipsToBounds = false
    videoCard.addGestureRecognizer(
      UITapGestureRecognizer(target: self, action: #selector(videoTapped)))

    videoCover.contentMode = .scaleAspectFill
    videoCover.clipsToBounds = true
    videoCover.layer.cornerRadius = NativeTheme.videoCornerRadius
    videoCover.layer.cornerCurve = .continuous
    videoCover.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.12)
    videoCover.isUserInteractionEnabled = false
    videoCard.addSubview(videoCover)

    videoDuration.font = NativeTheme.numberFont(10, weight: .semibold)
    videoDuration.textColor = .white
    videoDuration.textAlignment = .center
    videoDuration.backgroundColor = UIColor.black.withAlphaComponent(0.58)
    videoDuration.layer.cornerRadius = 4
    videoDuration.layer.cornerCurve = .continuous
    videoDuration.clipsToBounds = true
    videoDuration.isUserInteractionEnabled = false
    videoCard.addSubview(videoDuration)

    videoTitle.font = NativeTheme.font(14.5, weight: .semibold)
    videoTitle.textColor = NativeTheme.foreground
    videoTitle.numberOfLines = 2
    videoTitle.lineBreakMode = .byTruncatingTail
    videoTitle.isUserInteractionEnabled = false
    videoCard.addSubview(videoTitle)

    [videoCover, videoDuration, videoTitle].forEach {
      $0.translatesAutoresizingMaskIntoConstraints = false
    }
    NSLayoutConstraint.activate([
      videoCover.leadingAnchor.constraint(equalTo: videoCard.leadingAnchor),
      videoCover.trailingAnchor.constraint(equalTo: videoCard.trailingAnchor),
      videoCover.topAnchor.constraint(equalTo: videoCard.topAnchor),
      videoCover.heightAnchor.constraint(
        equalTo: videoCover.widthAnchor, multiplier: 9.0 / 16.0),

      videoDuration.trailingAnchor.constraint(equalTo: videoCover.trailingAnchor, constant: -4),
      videoDuration.bottomAnchor.constraint(equalTo: videoCover.bottomAnchor, constant: -4),
      videoDuration.heightAnchor.constraint(equalToConstant: 17),
      videoDuration.widthAnchor.constraint(greaterThanOrEqualToConstant: 34),

      videoTitle.leadingAnchor.constraint(equalTo: videoCard.leadingAnchor),
      videoTitle.trailingAnchor.constraint(equalTo: videoCard.trailingAnchor),
      videoTitle.topAnchor.constraint(equalTo: videoCover.bottomAnchor, constant: 8),
      videoTitle.bottomAnchor.constraint(equalTo: videoCard.bottomAnchor, constant: -8),
    ])
  }

  private func buildArticleCard() {
    articleCard.backgroundColor = NativeTheme.surface
    articleCard.layer.cornerRadius = NativeTheme.videoCornerRadius
    articleCard.layer.cornerCurve = .continuous
    articleCard.clipsToBounds = true
    articleCard.heightAnchor.constraint(equalToConstant: 84).isActive = true
    articleCard.addGestureRecognizer(
      UITapGestureRecognizer(target: self, action: #selector(articleTapped)))

    articleCover.contentMode = .scaleAspectFill
    articleCover.clipsToBounds = true
    articleCover.layer.cornerRadius = NativeTheme.videoCornerRadius
    articleCover.layer.cornerCurve = .continuous
    articleCover.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.12)
    articleCover.isUserInteractionEnabled = false
    articleCard.addSubview(articleCover)

    articleTag.text = "专栏"
    articleTag.font = NativeTheme.font(10.5, weight: .semibold)
    articleTag.textColor = NativeTheme.navBlue
    articleTitle.font = NativeTheme.font(14.5, weight: .semibold)
    articleTitle.textColor = NativeTheme.foreground
    articleTitle.numberOfLines = 2
    articleTitle.lineBreakMode = .byTruncatingTail
    let copy = UIStackView(arrangedSubviews: [articleTag, articleTitle])
    copy.axis = .vertical
    copy.alignment = .leading
    copy.spacing = 3
    copy.isUserInteractionEnabled = false
    articleCard.addSubview(copy)

    [articleCover, copy].forEach { $0.translatesAutoresizingMaskIntoConstraints = false }
    NSLayoutConstraint.activate([
      articleCover.leadingAnchor.constraint(equalTo: articleCard.leadingAnchor, constant: 8),
      articleCover.centerYAnchor.constraint(equalTo: articleCard.centerYAnchor),
      articleCover.widthAnchor.constraint(equalToConstant: 116),
      articleCover.heightAnchor.constraint(equalToConstant: 68),

      copy.leadingAnchor.constraint(equalTo: articleCover.trailingAnchor, constant: 10),
      copy.trailingAnchor.constraint(equalTo: articleCard.trailingAnchor, constant: -10),
      copy.centerYAnchor.constraint(equalTo: articleCard.centerYAnchor),
    ])
  }

  private func buildFooter() -> UIStackView {
    let footer = UIStackView()
    footer.axis = .horizontal
    footer.alignment = .center
    footer.spacing = 18

    let like = makeStat(iconView: likeIcon, label: likeLabel, symbol: "hand.thumbsup")
    let comment = makeStat(iconView: commentIcon, label: commentLabel, symbol: "bubble.left")
    footer.addArrangedSubview(like)
    footer.addArrangedSubview(comment)
    return footer
  }

  private func makeStat(iconView: UIImageView, label: UILabel,
                        symbol: String) -> UIView {
    let config = UIImage.SymbolConfiguration(pointSize: 12, weight: .medium)
    iconView.image = UIImage(systemName: symbol, withConfiguration: config)
    iconView.tintColor = NativeTheme.tertiary
    iconView.contentMode = .scaleAspectFit
    iconView.widthAnchor.constraint(equalToConstant: 14).isActive = true
    iconView.heightAnchor.constraint(equalToConstant: 14).isActive = true

    label.font = NativeTheme.numberFont(11)
    label.textColor = NativeTheme.tertiary
    label.textAlignment = .left

    let group = UIStackView(arrangedSubviews: [iconView, label])
    group.axis = .horizontal
    group.alignment = .center
    group.spacing = 5
    return group
  }

  func configure(_ item: DynamicItem, showsTopSeparator: Bool) {
    profileMid = item.mid
    author.text = item.author
    time.text = NativeTheme.freshness(item.time)
    time.textColor = NativeTheme.freshnessColor(item.time)
    if !measureOnly {
      ImageLoader.shared.load(item.avatar, into: avatar, placeholder: nil)
    }

    if item.text.isEmpty {
      text.isHidden = true
    } else {
      text.isHidden = false
      let paragraph = NSMutableParagraphStyle()
      paragraph.minimumLineHeight = 22.5
      paragraph.maximumLineHeight = 22.5
      text.attributedText = NSAttributedString(
        string: item.text,
        attributes: [
          .font: NativeTheme.bodyFont(15),
          .foregroundColor: NativeTheme.foreground.withAlphaComponent(0.92),
          .paragraphStyle: paragraph,
        ])
    }

    buildMedia(item.images)

    video = item.video
    if let video = item.video {
      videoCard.isHidden = false
      videoCover.image = nil
      if !measureOnly {
        ImageLoader.shared.load(video.pic, into: videoCover, placeholder: nil)
      }
      videoTitle.attributedText = tightTitle(
        video.title, font: NativeTheme.font(14.5, weight: .semibold),
        lineHeight: 16.5)
      videoTitle.isHidden = video.title.isEmpty
      let hasDuration = video.duration != "00:00"
      videoDuration.isHidden = !hasDuration
      videoDuration.text = hasDuration ? " \(video.duration) " : ""
    } else {
      videoCard.isHidden = true
    }

    articleId = item.articleId
    articleTitleText = item.articleTitle
    linkURL = item.linkURL
    linkTitleText = item.linkTitle
    if item.kind == "article" {
      linkURL = ""
      articleCard.isHidden = false
      articleTag.text = "专栏"
      articleTitle.attributedText = tightTitle(
        item.articleTitle,
        font: NativeTheme.font(14.5, weight: .semibold),
        lineHeight: 16.5)
      articleCover.image = nil
      if !measureOnly {
        ImageLoader.shared.load(item.articleCover, into: articleCover, placeholder: nil)
      }
    } else if !item.linkTitle.isEmpty {
      articleCard.isHidden = false
      articleTag.text = item.linkLabel.isEmpty ? "相关动态" : item.linkLabel
      articleTitle.attributedText = tightTitle(
        item.linkTitle,
        font: NativeTheme.font(14.5, weight: .semibold),
        lineHeight: 16.5)
      articleCover.image = nil
      if !measureOnly {
        ImageLoader.shared.load(item.linkCover, into: articleCover, placeholder: nil)
      }
    } else {
      articleCard.isHidden = true
    }

    if let shared = item.shared {
      sharedCard.isHidden = false
      sharedCard.configure(shared)
    } else if item.kind == "forward" {
      sharedCard.isHidden = false
      sharedCard.configureUnavailable()
    } else {
      sharedCard.isHidden = true
    }

    likeLabel.text = biibiagentCount(Int64(item.likes))
    commentLabel.text = biibiagentCount(Int64(item.comments))
    separator.backgroundColor = NativeTheme.commentSeparator
    separator.isHidden = !showsTopSeparator
  }

  private func tightTitle(_ value: String, font: UIFont,
                          lineHeight: CGFloat) -> NSAttributedString {
    let paragraph = NSMutableParagraphStyle()
    paragraph.minimumLineHeight = lineHeight
    paragraph.maximumLineHeight = lineHeight
    return NSAttributedString(
      string: value,
      attributes: [
        .font: font,
        .foregroundColor: NativeTheme.foreground,
        .paragraphStyle: paragraph,
      ])
  }

  private func buildMedia(_ images: [String]) {
    mediaStack.arrangedSubviews.forEach { $0.removeFromSuperview() }
    let urls = Array(images.prefix(9)).filter { !$0.isEmpty }
    mediaScroll.isHidden = urls.isEmpty
    guard !urls.isEmpty else { return }
    mediaScroll.alwaysBounceHorizontal = urls.count > 1
    mediaScroll.contentOffset = CGPoint(x: -10, y: 0)

    for url in urls {
      let image = UIImageView()
      image.contentMode = .scaleAspectFill
      image.clipsToBounds = true
      image.layer.cornerRadius = 12
      image.layer.cornerCurve = .continuous
      image.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.12)
      mediaStack.addArrangedSubview(image)

      if urls.count == 1 {
        image.widthAnchor.constraint(
          equalTo: contentView.widthAnchor, constant: -20).isActive = true
      } else {
        image.widthAnchor.constraint(
          lessThanOrEqualTo: contentView.widthAnchor, constant: -36).isActive = true
        image.widthAnchor.constraint(lessThanOrEqualToConstant: 380).isActive = true
        let preferred = image.widthAnchor.constraint(equalToConstant: 380)
        preferred.priority = .defaultHigh
        preferred.isActive = true
      }
      if !measureOnly {
        ImageLoader.shared.load(url, into: image, placeholder: nil)
      }
    }
  }

  @objc private func cellTapped() {
    Haptics.tap()
    onOpen?()
  }

  @objc private func avatarTapped() {
    guard profileMid > 0 else { return }
    onProfile?(profileMid)
  }

  @objc private func articleTapped() {
    if !linkURL.isEmpty {
      onLink?(linkURL, linkTitleText)
      return
    }
    guard articleId > 0 else { return }
    onArticle?(articleId, articleTitleText)
  }

  @objc private func videoTapped() {
    guard let video = video else { return }
    Haptics.tap()
    onVideo?(video)
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    if touch.view?.isDescendant(of: videoCard) == true { return false }
    if touch.view?.isDescendant(of: articleCard) == true { return false }
    if touch.view?.isDescendant(of: sharedCard) == true { return false }
    if touch.view?.isDescendant(of: avatar) == true { return false }
    var view = touch.view
    while let current = view {
      if current is UIControl { return false }
      view = current.superview
    }
    return true
  }
}

// MARK: - Tutorial

extension DynamicViewController: TutorialProviding {
  var tutorialPageID: TutorialPageID { .dynamic }

  func tutorialSteps() -> [TutorialStep] {
    var steps: [TutorialStep] = []
    steps.append(TutorialStep(
      title: "动态时间线",
      message: "上下滚动查看关注的动态。",
      gesture: .scroll,
      target: { [weak self] in
        guard let self = self else { return nil }
        return self.scroll.convert(self.scroll.bounds, to: nil)
      }))
    steps.append(TutorialStep(
      title: "打开动态",
      message: "点视频、专栏或转发卡片进入详情；点赞和评论在卡片底部。",
      gesture: .tap,
      target: { [weak self] in
        guard let self = self else { return nil }
        if let card = self.list.arrangedSubviews.first {
          return card.convert(card.bounds, to: nil)
        }
        return self.scroll.convert(self.scroll.bounds, to: nil)
      }))
    return steps
  }
}
