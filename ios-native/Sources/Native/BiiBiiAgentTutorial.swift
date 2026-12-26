import UIKit
import QuartzCore

// MARK: - Model

enum TutorialPageID: String, CaseIterable {
  case home
  case immersive
  case player
  case dynamic
  case fish
  case settings
  case article

  var title: String {
    switch self {
    case .home: return "推荐页"
    case .immersive: return "沉浸播放"
    case .player: return "播放器"
    case .dynamic: return "动态"
    case .fish: return "养鱼"
    case .settings: return "设置"
    case .article: return "文章"
    }
  }

  var subtitle: String {
    switch self {
    case .home: return "浏览推荐、打开视频、左右边缘手势"
    case .immersive: return "上下滑视频、双击暂停、右侧互动"
    case .player: return "播放、暂停、倍速、拖动与清晰度"
    case .dynamic: return "动态时间线"
    case .fish: return "AI 工具页"
    case .settings: return "设置与教学入口"
    case .article: return "专栏阅读"
    }
  }

  var symbol: String {
    switch self {
    case .home: return "house.fill"
    case .immersive: return "rectangle.stack.fill"
    case .player: return "play.rectangle.fill"
    case .dynamic: return "list.bullet"
    case .fish: return "cpu"
    case .settings: return "gearshape.fill"
    case .article: return "doc.text.fill"
    }
  }
}

enum TutorialGesture {
  case tap
  case doubleTap
  case longPress
  case swipeUp
  case swipeDown
  case swipeVertical
  case swipeLeft
  case swipeRight
  case drag
  case scroll

  var badge: String {
    switch self {
    case .tap: return "轻点"
    case .doubleTap: return "双击"
    case .longPress: return "长按"
    case .swipeUp: return "上滑"
    case .swipeDown: return "下滑"
    case .swipeVertical: return "上下滑"
    case .swipeLeft: return "左滑"
    case .swipeRight: return "右滑"
    case .drag: return "左右拖"
    case .scroll: return "滚动"
    }
  }
}

struct TutorialStep {
  let title: String
  let message: String
  let gesture: TutorialGesture
  let target: () -> CGRect?
  let hotzone: (() -> CGRect?)?
  let onWillShow: (() -> Void)?

  init(
    title: String,
    message: String,
    gesture: TutorialGesture,
    target: @escaping () -> CGRect?,
    hotzone: (() -> CGRect?)? = nil,
    onWillShow: (() -> Void)? = nil
  ) {
    self.title = title
    self.message = message
    self.gesture = gesture
    self.target = target
    self.hotzone = hotzone
    self.onWillShow = onWillShow
  }
}

struct TutorialLesson {
  let page: TutorialPageID
  let steps: [TutorialStep]
}

protocol TutorialProviding: AnyObject {
  var tutorialPageID: TutorialPageID { get }
  func tutorialSteps() -> [TutorialStep]
}

// MARK: - Progress

enum TutorialProgressStore {
  private static let seenKey = "biibiagent.tutorial.seen.v2"
  private static let onboardKey = "biibiagent.tutorial.onboarded.v2"

  static var seen: Set<String> {
    return Set(UserDefaults.standard.stringArray(forKey: seenKey) ?? [])
  }

  static var hasOnboarded: Bool {
    return UserDefaults.standard.bool(forKey: onboardKey)
  }

  static func hasSeen(_ page: TutorialPageID) -> Bool {
    return seen.contains(page.rawValue)
  }

  static func markSeen(_ page: TutorialPageID) {
    var values = seen
    values.insert(page.rawValue)
    UserDefaults.standard.set(Array(values), forKey: seenKey)
  }

  static func markAllSeen() {
    UserDefaults.standard.set(
      TutorialPageID.allCases.map { $0.rawValue }, forKey: seenKey)
  }

  static func markOnboarded() {
    UserDefaults.standard.set(true, forKey: onboardKey)
  }

  static func reset() {
    UserDefaults.standard.removeObject(forKey: seenKey)
    UserDefaults.standard.removeObject(forKey: onboardKey)
  }
}

// MARK: - Coordinator

final class TutorialCoordinator {
  static let shared = TutorialCoordinator()

  private weak var overlay: TutorialOverlayView?
  private weak var root: RootViewController?

  private init() {}

  func register(root: RootViewController) {
    self.root = root
  }

  func firstLaunchIfNeeded(from root: RootViewController) {
    self.root = root
    guard !TutorialProgressStore.hasOnboarded,
          BiliAPI.shared.isLoggedIn,
          root.presentedViewController == nil,
          overlay == nil else { return }
    let page = root.tutorialPageID
    guard let lesson = root.tutorialLesson(for: page, includeWelcome: true) else {
      return
    }
    present(lesson, firstLaunch: true)
  }

  func pageDidAppear(_ page: TutorialPageID, from root: RootViewController) {
    self.root = root
    guard TutorialProgressStore.hasOnboarded,
          !TutorialProgressStore.hasSeen(page),
          root.presentedViewController == nil,
          overlay == nil else { return }
    guard let lesson = root.tutorialLesson(for: page, includeWelcome: false) else {
      return
    }
    present(lesson, firstLaunch: false)
  }

  func presentPage(_ page: TutorialPageID, from root: RootViewController, force: Bool) {
    self.root = root
    if !force, TutorialProgressStore.hasSeen(page) { return }
    guard root.presentedViewController == nil, overlay == nil else { return }
    guard let lesson = root.tutorialLesson(for: page, includeWelcome: false) else {
      return
    }
    present(lesson, firstLaunch: false)
  }

  func presentIfNeeded(lesson: TutorialLesson) {
    guard TutorialProgressStore.hasOnboarded,
          !TutorialProgressStore.hasSeen(lesson.page),
          overlay == nil else { return }
    present(lesson, firstLaunch: false)
  }

  func presentForced(lesson: TutorialLesson) {
    present(lesson, firstLaunch: false)
  }

  func presentHub(from presenter: UIViewController) {
    guard let root = findRoot(from: presenter) else { return }
    let hub = TutorialHubViewController()
    hub.root = root
    let nav = UINavigationController(rootViewController: hub)
    nav.modalPresentationStyle = .formSheet
    nav.navigationBar.prefersLargeTitles = false
    nav.navigationBar.tintColor = NativeTheme.foreground
    nav.navigationBar.standardAppearance.configureWithOpaqueBackground()
    nav.navigationBar.standardAppearance.backgroundColor = NativeTheme.background
    nav.navigationBar.standardAppearance.titleTextAttributes = [
      .foregroundColor: NativeTheme.foreground,
    ]
    nav.navigationBar.scrollEdgeAppearance = nav.navigationBar.standardAppearance
    presenter.present(nav, animated: true)
  }

  private func findRoot(from controller: UIViewController) -> RootViewController? {
    if let root = controller.view.window?.rootViewController as? RootViewController {
      return root
    }
    var current: UIViewController? = controller
    while let parent = current?.parent {
      current = parent
    }
    if let root = current as? RootViewController { return root }
    var presented = controller.presentingViewController
    while let value = presented {
      if let root = value as? RootViewController { return root }
      presented = value.presentingViewController
    }
    return root
  }

  private func present(_ lesson: TutorialLesson, firstLaunch: Bool) {
    guard !lesson.steps.isEmpty, let window = keyWindow() else { return }
    overlay?.removeFromSuperview()
    let view = TutorialOverlayView(frame: window.bounds)
    view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.onFinish = { [weak self, weak view] in
      TutorialProgressStore.markSeen(lesson.page)
      if firstLaunch { TutorialProgressStore.markOnboarded() }
      view?.removeFromSuperview()
      self?.overlay = nil
    }
    view.onSkip = { [weak self, weak view] in
      if firstLaunch {
        TutorialProgressStore.markAllSeen()
        TutorialProgressStore.markOnboarded()
      } else {
        TutorialProgressStore.markSeen(lesson.page)
      }
      view?.removeFromSuperview()
      self?.overlay = nil
    }
    window.addSubview(view)
    window.bringSubviewToFront(view)
    overlay = view
    view.start(lesson: lesson, firstLaunch: firstLaunch)
  }

  private func keyWindow() -> UIWindow? {
    for scene in UIApplication.shared.connectedScenes {
      guard let windowScene = scene as? UIWindowScene else { continue }
      if let key = windowScene.windows.first(where: { $0.isKeyWindow }) {
        return key
      }
    }
    return UIApplication.shared.windows.first(where: { $0.isKeyWindow })
  }
}

// MARK: - Overlay

final class TutorialOverlayView: UIView {
  var onFinish: (() -> Void)?
  var onSkip: (() -> Void)?

  private let dim = UIView()
  private let holeMask = CAShapeLayer()
  private let holeBorder = CAShapeLayer()
  private let hotFill = CAShapeLayer()
  private let hotBorder = CAShapeLayer()
  private let hotLabel = UILabel()
  private let card = UIView()
  private let pageLabel = UILabel()
  private let titleLabel = UILabel()
  private let bodyLabel = UILabel()
  private let badgeLabel = UILabel()
  private let prevButton = UIButton(type: .system)
  private let nextButton = UIButton(type: .system)
  private let skipButton = UIButton(type: .system)
  private let gestureView = TutorialGestureView()

  private var lesson: TutorialLesson?
  private var index = 0
  private var firstLaunch = false
  private var cardHeight: CGFloat = 190
  private var lastHotzone = CGRect.zero

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
    isOpaque = false

    dim.backgroundColor = UIColor.black.withAlphaComponent(0.72)
    dim.isUserInteractionEnabled = true
    dim.layer.mask = holeMask
    addSubview(dim)

    holeBorder.fillColor = UIColor.clear.cgColor
    holeBorder.strokeColor = NativeTheme.accent.cgColor
    holeBorder.lineWidth = 2
    holeBorder.lineDashPattern = [7, 5]
    layer.addSublayer(holeBorder)

    hotFill.fillColor = NativeTheme.accent.withAlphaComponent(0.12).cgColor
    hotFill.strokeColor = UIColor.clear.cgColor
    layer.addSublayer(hotFill)

    hotBorder.fillColor = UIColor.clear.cgColor
    hotBorder.strokeColor = NativeTheme.accent.withAlphaComponent(0.95).cgColor
    hotBorder.lineWidth = 1.5
    hotBorder.lineDashPattern = [5, 4]
    layer.addSublayer(hotBorder)

    hotLabel.text = "手势判定范围"
    hotLabel.font = NativeTheme.font(10, weight: .semibold)
    hotLabel.textColor = .white
    hotLabel.backgroundColor = NativeTheme.accent.withAlphaComponent(0.88)
    hotLabel.textAlignment = .center
    hotLabel.layer.cornerRadius = 7
    hotLabel.layer.cornerCurve = .continuous
    hotLabel.clipsToBounds = true
    hotLabel.isHidden = true
    addSubview(hotLabel)

    gestureView.isUserInteractionEnabled = false
    addSubview(gestureView)

    card.backgroundColor = UIColor(white: 0.07, alpha: 0.97)
    card.layer.cornerRadius = 20
    card.layer.cornerCurve = .continuous
    card.layer.borderWidth = 0.5
    card.layer.borderColor = UIColor.white.withAlphaComponent(0.14).cgColor
    card.layer.shadowColor = UIColor.black.cgColor
    card.layer.shadowOpacity = 0.35
    card.layer.shadowRadius = 18
    card.layer.shadowOffset = CGSize(width: 0, height: 8)
    addSubview(card)

    pageLabel.font = NativeTheme.font(11, weight: .semibold)
    pageLabel.textColor = NativeTheme.accent
    card.addSubview(pageLabel)

    titleLabel.font = NativeTheme.font(19, weight: .bold)
    titleLabel.textColor = .white
    titleLabel.numberOfLines = 2
    card.addSubview(titleLabel)

    bodyLabel.font = NativeTheme.font(13, weight: .regular)
    bodyLabel.textColor = UIColor.white.withAlphaComponent(0.78)
    bodyLabel.numberOfLines = 0
    card.addSubview(bodyLabel)

    badgeLabel.font = NativeTheme.font(11, weight: .bold)
    badgeLabel.textColor = NativeTheme.accent
    badgeLabel.backgroundColor = NativeTheme.accent.withAlphaComponent(0.16)
    badgeLabel.textAlignment = .center
    badgeLabel.layer.cornerRadius = 9
    badgeLabel.layer.cornerCurve = .continuous
    badgeLabel.clipsToBounds = true
    card.addSubview(badgeLabel)

    prevButton.setTitle("上一步", for: .normal)
    prevButton.setTitleColor(UIColor.white.withAlphaComponent(0.68), for: .normal)
    prevButton.titleLabel?.font = NativeTheme.font(13, weight: .semibold)
    prevButton.addTarget(self, action: #selector(previousTapped), for: .touchUpInside)
    card.addSubview(prevButton)

    nextButton.setTitle("下一步", for: .normal)
    nextButton.setTitleColor(.white, for: .normal)
    nextButton.titleLabel?.font = NativeTheme.font(13, weight: .bold)
    nextButton.backgroundColor = NativeTheme.accent
    nextButton.layer.cornerRadius = 11
    nextButton.layer.cornerCurve = .continuous
    nextButton.addTarget(self, action: #selector(nextTapped), for: .touchUpInside)
    card.addSubview(nextButton)

    skipButton.setTitle("跳过", for: .normal)
    skipButton.setTitleColor(UIColor.white.withAlphaComponent(0.58), for: .normal)
    skipButton.titleLabel?.font = NativeTheme.font(12, weight: .medium)
    skipButton.addTarget(self, action: #selector(skipTapped), for: .touchUpInside)
    card.addSubview(skipButton)

    let swipe = UISwipeGestureRecognizer(target: self, action: #selector(swiped))
    swipe.direction = [.left, .right, .up, .down]
    addGestureRecognizer(swipe)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func start(lesson: TutorialLesson, firstLaunch: Bool) {
    self.lesson = lesson
    self.firstLaunch = firstLaunch
    self.index = 0
    showStep()
  }

  private var currentStep: TutorialStep? {
    guard let lesson = lesson, lesson.steps.indices.contains(index) else {
      return nil
    }
    return lesson.steps[index]
  }

  private func showStep() {
    guard let lesson = lesson, let step = currentStep else {
      onFinish?()
      return
    }
    step.onWillShow?()
    pageLabel.text = "\(lesson.page.title)  ·  第 \(index + 1)/\(lesson.steps.count) 步"
    titleLabel.text = step.title
    bodyLabel.text = step.message
    badgeLabel.text = step.gesture.badge
    prevButton.isHidden = index == 0
    nextButton.setTitle(index == lesson.steps.count - 1 ? "完成" : "下一步", for: .normal)
    skipButton.setTitle(firstLaunch && index == 0 ? "跳过全部" : "跳过", for: .normal)
    setNeedsLayout()
    layoutIfNeeded()
    gestureView.configure(step.gesture)
    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
      self?.setNeedsLayout()
      self?.layoutIfNeeded()
    }
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    guard bounds.width > 0, bounds.height > 0 else { return }
    dim.frame = bounds
    holeMask.frame = bounds
    holeBorder.frame = bounds
    hotFill.frame = bounds
    hotBorder.frame = bounds

    guard let step = currentStep else { return }
    let target = clamped(step.target() ?? .zero)
    let hot = clamped(step.hotzone?() ?? target)
    let hasHole = target.width > 1 && target.height > 1
    let hole = hasHole ? target.insetBy(dx: -7, dy: -7) : .zero
    updateMask(hole: hole)
    updateBorder(hole: hole, hot: hot, showHot: hasHole && !hot.isEmpty)
    layoutCard(target: hasHole ? target : nil, hot: hot)
    layoutGesture(hot: hasHole ? hot : .zero, gesture: step.gesture)
    lastHotzone = hot
  }

  private func clamped(_ rect: CGRect) -> CGRect {
    guard rect.width > 0, rect.height > 0 else { return .zero }
    return rect.intersection(bounds.insetBy(dx: 2, dy: 2))
  }

  private func updateMask(hole: CGRect) {
    let path = UIBezierPath(rect: bounds)
    if hole.width > 1, hole.height > 1 {
      path.append(UIBezierPath(roundedRect: hole, cornerRadius: 18))
    }
    holeMask.path = path.cgPath
    holeMask.fillRule = .evenOdd
    holeMask.fillColor = UIColor.black.cgColor
  }

  private func updateBorder(hole: CGRect, hot: CGRect, showHot: Bool) {
    if hole.width > 1, hole.height > 1 {
      holeBorder.path = UIBezierPath(roundedRect: hole, cornerRadius: 18).cgPath
      holeBorder.isHidden = false
    } else {
      holeBorder.path = nil
      holeBorder.isHidden = true
    }
    if showHot {
      hotFill.path = UIBezierPath(roundedRect: hot, cornerRadius: 15).cgPath
      hotBorder.path = hotFill.path
      hotFill.isHidden = false
      hotBorder.isHidden = false
      hotLabel.isHidden = false
      let labelWidth = min(max(96, hot.width * 0.36), 132)
      hotLabel.frame = CGRect(
        x: min(max(8, hot.minX + 8), bounds.width - labelWidth - 8),
        y: max(8, hot.minY - 26),
        width: labelWidth, height: 22)
    } else {
      hotFill.path = nil
      hotBorder.path = nil
      hotFill.isHidden = true
      hotBorder.isHidden = true
      hotLabel.isHidden = true
    }
  }

  private func layoutCard(target: CGRect?, hot: CGRect) {
    let cardWidth = min(360, bounds.width - 28)
    let contentWidth = cardWidth - 36
    let titleSize = titleLabel.sizeThatFits(
      CGSize(width: contentWidth, height: .greatestFiniteMagnitude))
    let bodySize = bodyLabel.sizeThatFits(
      CGSize(width: contentWidth, height: .greatestFiniteMagnitude))
    let height = 14 + 14 + 7 + titleSize.height + 7 + bodySize.height
      + 12 + 22 + 14 + 38 + 14
    cardHeight = ceil(height)
    let safeTop = safeAreaInsets.top + 10
    let safeBottom = safeAreaInsets.bottom + 10
    var cardX = (bounds.width - cardWidth) / 2
    var cardY: CGFloat
    if let target = target, target.height > 1 {
      if target.width < 64, target.minX < bounds.width * 0.2 {
        cardX = bounds.width - cardWidth - 16
      } else if target.width < 64, target.maxX > bounds.width * 0.8 {
        cardX = 16
      }
      if target.height > bounds.height * 0.55 {
        cardY = bounds.height - safeBottom - cardHeight - 16
      } else if target.midY > bounds.height / 2 {
        cardY = target.minY - cardHeight - 16
        if cardY < safeTop { cardY = target.maxY + 16 }
      } else {
        cardY = target.maxY + 16
        if cardY + cardHeight > bounds.height - safeBottom {
          cardY = target.minY - cardHeight - 16
        }
      }
    } else {
      cardY = (bounds.height - cardHeight) / 2
    }
    cardY = min(max(safeTop, cardY), bounds.height - safeBottom - cardHeight)
    cardX = min(max(8, cardX), bounds.width - cardWidth - 8)
    card.frame = CGRect(x: cardX, y: cardY, width: cardWidth, height: cardHeight)

    let pad: CGFloat = 18
    pageLabel.frame = CGRect(x: pad, y: 13, width: contentWidth - 80, height: 14)
    titleLabel.frame = CGRect(
      x: pad, y: pageLabel.frame.maxY + 7,
      width: contentWidth, height: titleSize.height)
    bodyLabel.frame = CGRect(
      x: pad, y: titleLabel.frame.maxY + 7,
      width: contentWidth, height: bodySize.height)
    let badgeWidth = min(contentWidth, max(
      54, badgeLabel.intrinsicContentSize.width + 22))
    badgeLabel.frame = CGRect(
      x: pad, y: bodyLabel.frame.maxY + 12,
      width: badgeWidth, height: 22)
    skipButton.frame = CGRect(
      x: cardWidth - 18 - 62, y: 10, width: 62, height: 24)
    let buttonY = cardHeight - 14 - 38
    prevButton.frame = CGRect(x: pad, y: buttonY, width: 76, height: 38)
    nextButton.frame = CGRect(
      x: cardWidth - pad - 104, y: buttonY, width: 104, height: 38)
  }

  private func layoutGesture(hot: CGRect, gesture: TutorialGesture) {
    guard hot.width > 30, hot.height > 30 else {
      gestureView.isHidden = true
      return
    }
    gestureView.isHidden = false
    let insetX = max(24, min(hot.width * 0.18, 90))
    let insetY = max(28, min(hot.height * 0.16, 110))
    let rect = hot.insetBy(dx: insetX, dy: insetY)
    gestureView.frame = rect.width > 40 && rect.height > 40 ? rect : hot
    gestureView.configure(gesture)
  }

  @objc private func nextTapped() {
    guard let lesson = lesson else { return }
    if index >= lesson.steps.count - 1 {
      onFinish?()
      return
    }
    index += 1
    showStep()
  }

  @objc private func previousTapped() {
    guard index > 0 else { return }
    index -= 1
    showStep()
  }

  @objc private func skipTapped() {
    onSkip?()
  }

  @objc private func swiped() {
    // Swipes inside the tutorial are ignored; only the buttons navigate.
  }
}

// MARK: - Gesture animation

private final class TutorialGestureView: UIView {
  private let dot = UIView()
  private let dot2 = UIView()
  private let ring = CAShapeLayer()
  private let arrow = CAShapeLayer()
  private let speedLabel = UILabel()
  private var gesture: TutorialGesture = .tap
  private var lastSize = CGSize.zero

  override init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
    for view in [dot, dot2] {
      view.backgroundColor = UIColor.white.withAlphaComponent(0.96)
      view.layer.cornerRadius = 9
      view.layer.shadowColor = UIColor.black.cgColor
      view.layer.shadowOpacity = 0.35
      view.layer.shadowRadius = 5
      view.layer.shadowOffset = CGSize(width: 0, height: 2)
      view.isHidden = true
      addSubview(view)
    }
    ring.fillColor = UIColor.clear.cgColor
    ring.strokeColor = NativeTheme.accent.cgColor
    ring.lineWidth = 2
    layer.addSublayer(ring)
    arrow.fillColor = UIColor.clear.cgColor
    arrow.strokeColor = NativeTheme.accent.withAlphaComponent(0.95).cgColor
    arrow.lineWidth = 2.5
    arrow.lineCap = .round
    arrow.lineJoin = .round
    arrow.lineDashPattern = [7, 5]
    layer.addSublayer(arrow)
    speedLabel.text = "2×"
    speedLabel.font = NativeTheme.font(15, weight: .heavy)
    speedLabel.textColor = NativeTheme.accent
    speedLabel.textAlignment = .center
    speedLabel.isHidden = true
    addSubview(speedLabel)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func configure(_ gesture: TutorialGesture) {
    self.gesture = gesture
    lastSize = .zero
    setNeedsLayout()
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    guard bounds.width > 20, bounds.height > 20 else { return }
    if lastSize == bounds.size { return }
    lastSize = bounds.size
    dot.bounds = CGRect(x: 0, y: 0, width: 18, height: 18)
    dot2.bounds = dot.bounds
    dot.center = CGPoint(x: bounds.midX, y: bounds.midY)
    dot2.center = dot.center
    dot.isHidden = true
    dot2.isHidden = true
    speedLabel.frame = bounds
    speedLabel.isHidden = true
    ring.frame = bounds
    arrow.frame = bounds
    layer.removeAllAnimations()
    ring.removeAllAnimations()
    dot.layer.removeAllAnimations()
    dot2.layer.removeAllAnimations()
    arrow.removeAllAnimations()
    let center = CGPoint(x: bounds.midX, y: bounds.midY)
    let radius = max(18, min(bounds.width, bounds.height) * 0.18)
    ring.path = UIBezierPath(
      arcCenter: center, radius: radius, startAngle: 0,
      endAngle: .pi * 2, clockwise: true).cgPath
    switch gesture {
    case .tap:
      dot.isHidden = false
      dot.center = center
      pulseRing(duration: 1.25, delay: 0)
      pulseDot(delay: 0)
    case .doubleTap:
      dot.isHidden = false
      dot.center = center
      pulseRing(duration: 1.5, delay: 0)
      pulseRing(duration: 1.5, delay: 0.38)
      pulseDot(delay: 0)
      pulseDot(delay: 0.38)
    case .longPress:
      dot.isHidden = false
      dot.center = center
      speedLabel.isHidden = false
      pulseRing(duration: 1.7, delay: 0)
      let grow = CABasicAnimation(keyPath: "transform.scale")
      grow.fromValue = 0.8
      grow.toValue = 1.35
      grow.duration = 1.7
      grow.repeatCount = .infinity
      grow.autoreverses = true
      dot.layer.add(grow, forKey: "grow")
    case .swipeUp, .swipeDown, .swipeVertical, .scroll:
      dot.isHidden = false
      let path = UIBezierPath()
      let top = CGPoint(x: center.x, y: 18)
      let bottom = CGPoint(x: center.x, y: bounds.height - 18)
      path.move(to: bottom)
      path.addLine(to: top)
      path.move(to: CGPoint(x: top.x - 8, y: top.y + 12))
      path.addLine(to: top)
      path.addLine(to: CGPoint(x: top.x + 8, y: top.y + 12))
      if gesture == .swipeVertical || gesture == .scroll {
        path.move(to: top)
        path.addLine(to: bottom)
        path.move(to: CGPoint(x: bottom.x - 8, y: bottom.y - 12))
        path.addLine(to: bottom)
        path.addLine(to: CGPoint(x: bottom.x + 8, y: bottom.y - 12))
      }
      arrow.path = path.cgPath
      let move = CAKeyframeAnimation(keyPath: "position")
      move.values = [NSValue(cgPoint: bottom), NSValue(cgPoint: top)]
      move.keyTimes = [0, 1]
      move.duration = 1.25
      move.repeatCount = .infinity
      if gesture == .swipeVertical || gesture == .scroll {
        move.values = [NSValue(cgPoint: bottom), NSValue(cgPoint: top),
                       NSValue(cgPoint: bottom)]
        move.keyTimes = [0, 0.5, 1]
      }
      dot.layer.add(move, forKey: "move")
    case .swipeLeft, .swipeRight, .drag:
      dot.isHidden = false
      let left = CGPoint(x: 18, y: center.y)
      let right = CGPoint(x: bounds.width - 18, y: center.y)
      let path = UIBezierPath()
      path.move(to: left)
      path.addLine(to: right)
      path.move(to: CGPoint(x: right.x - 12, y: right.y - 8))
      path.addLine(to: right)
      path.addLine(to: CGPoint(x: right.x - 12, y: right.y + 8))
      if gesture == .drag {
        path.move(to: right)
        path.addLine(to: left)
        path.move(to: CGPoint(x: left.x + 12, y: left.y - 8))
        path.addLine(to: left)
        path.addLine(to: CGPoint(x: left.x + 12, y: left.y + 8))
      }
      arrow.path = path.cgPath
      let move = CAKeyframeAnimation(keyPath: "position")
      move.values = [NSValue(cgPoint: left), NSValue(cgPoint: right)]
      move.keyTimes = [0, 1]
      move.duration = 1.1
      move.repeatCount = .infinity
      if gesture == .drag {
        move.values = [NSValue(cgPoint: left), NSValue(cgPoint: right),
                       NSValue(cgPoint: left)]
        move.keyTimes = [0, 0.5, 1]
      }
      dot.layer.add(move, forKey: "move")
    }
  }

  private func pulseRing(duration: CFTimeInterval, delay: CFTimeInterval) {
    ring.isHidden = false
    let scale = CABasicAnimation(keyPath: "transform.scale")
    scale.fromValue = 0.55
    scale.toValue = 1.65
    scale.duration = duration
    scale.beginTime = CACurrentMediaTime() + delay
    scale.repeatCount = .infinity
    let fade = CABasicAnimation(keyPath: "opacity")
    fade.fromValue = 0.95
    fade.toValue = 0.0
    fade.duration = duration
    fade.beginTime = scale.beginTime
    fade.repeatCount = .infinity
    ring.add(scale, forKey: "scale")
    ring.add(fade, forKey: "fade")
  }

  private func pulseDot(delay: CFTimeInterval) {
    let scale = CABasicAnimation(keyPath: "transform.scale")
    scale.fromValue = 0.85
    scale.toValue = 1.18
    scale.duration = 0.55
    scale.autoreverses = true
    scale.beginTime = CACurrentMediaTime() + delay
    scale.repeatCount = .infinity
    dot.layer.add(scale, forKey: "pulse")
  }
}

// MARK: - Hub

final class TutorialHubViewController: UITableViewController {
  weak var root: RootViewController?

  private let pages = TutorialPageID.allCases

  init() {
    super.init(style: .insetGrouped)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func viewDidLoad() {
    super.viewDidLoad()
    title = "教学"
    view.backgroundColor = NativeTheme.background
    tableView.backgroundColor = NativeTheme.background
    tableView.separatorColor = NativeTheme.commentSeparator
    navigationItem.rightBarButtonItem = UIBarButtonItem(
      barButtonSystemItem: .close, target: self, action: #selector(closeTapped))
  }

  @objc private func closeTapped() {
    dismiss(animated: true)
  }

  override func numberOfSections(in tableView: UITableView) -> Int {
    return 2
  }

  override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
    return section == 0 ? 1 : pages.count
  }

  override func tableView(_ tableView: UITableView, titleForHeaderInSection section: Int) -> String? {
    if section == 0 { return nil }
    return "按页面查看"
  }

  override func tableView(_ tableView: UITableView, titleForFooterInSection section: Int) -> String? {
    if section == 0 {
      return "第一次进入软件会播放推荐页教学；其他页面第一次进入也会显示对应手势。"
    }
    return "播放器和文章页需要先打开对应内容，教学会自动出现。"
  }

  override func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
    let cell = UITableViewCell(style: .subtitle, reuseIdentifier: nil)
    cell.backgroundColor = NativeTheme.surface
    cell.textLabel?.textColor = NativeTheme.foreground
    cell.detailTextLabel?.textColor = NativeTheme.secondary
    cell.detailTextLabel?.numberOfLines = 0
    cell.tintColor = NativeTheme.accent
    if indexPath.section == 0 {
      cell.textLabel?.text = "从头开始完整教学"
      cell.detailTextLabel?.text = "重置已看记录，从推荐页重新开始"
      cell.imageView?.image = UIImage(systemName: "arrow.counterclockwise")
    } else {
      let page = pages[indexPath.row]
      cell.textLabel?.text = page.title
      cell.detailTextLabel?.text = page.subtitle
      cell.imageView?.image = UIImage(systemName: page.symbol)
      cell.accessoryType = TutorialProgressStore.hasSeen(page) ? .checkmark : .disclosureIndicator
    }
    return cell
  }

  override func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
    tableView.deselectRow(at: indexPath, animated: false)
    guard let root = root else {
      dismiss(animated: true)
      return
    }
    if indexPath.section == 0 {
      TutorialProgressStore.reset()
      dismiss(animated: true) { [weak root] in
        root?.openTutorialPage(.home)
      }
      return
    }
    let page = pages[indexPath.row]
    dismiss(animated: true) { [weak root] in
      root?.openTutorialPage(page)
    }
  }
}
