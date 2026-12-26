import UIKit

/// The uploader card. A single owner renders exactly like the original detail
/// card; several collaborators are stacked as a deck and can be swiped through.
final class OwnerDeckView: UIView, UIGestureRecognizerDelegate {
  var onOpenProfile: ((Int64) -> Void)?
  var onFollow: ((VideoOwner, Bool) -> Void)?

  private let pan = UIPanGestureRecognizer()
  private let tap = UITapGestureRecognizer()

  private var cards: [OwnerCardView] = []
  private(set) var owners: [VideoOwner] = []
  private var currentIndex = 0
  private var stack: [Int] = []
  private var swipeProgress: CGFloat = 0
  private var isSettling = false
  private var returningCardIndex: Int?
  private var heightConstraint: NSLayoutConstraint?

  private let stackedDeckHeight: CGFloat = 180
  private let stackedCardHeight: CGFloat = 138
  private let singleDeckHeight: CGFloat = 108
  private var deckHeight: CGFloat {
    cards.count > 1 ? stackedDeckHeight : singleDeckHeight
  }
  private var cardHeight: CGFloat {
    cards.count > 1 ? stackedCardHeight : singleDeckHeight
  }

  override init(frame: CGRect) {
    super.init(frame: frame)
    clipsToBounds = false
    backgroundColor = .clear
    let height = heightAnchor.constraint(equalToConstant: singleDeckHeight)
    height.isActive = true
    heightConstraint = height

    pan.addTarget(self, action: #selector(handlePan(_:)))
    pan.delegate = self
    pan.cancelsTouchesInView = true
    addGestureRecognizer(pan)

    tap.addTarget(self, action: #selector(deckTapped(_:)))
    tap.delegate = self
    addGestureRecognizer(tap)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func didMoveToWindow() {
    super.didMoveToWindow()
    if window == nil {
      stopMotion()
      applyTransforms()
    }
  }

  var deckPan: UIPanGestureRecognizer { pan }

  var isStacked: Bool { cards.count > 1 }

  override func layoutSubviews() {
    super.layoutSubviews()
    let width = bounds.width
    guard width > 1 else { return }
    let height = deckHeight
    let cardH = cardHeight
    for card in cards {
      if cards.count == 1 {
        card.transform = .identity
        card.layer.transform = CATransform3DIdentity
        card.frame = CGRect(x: 0, y: 0, width: width, height: cardH)
      } else {
        card.bounds = CGRect(x: 0, y: 0, width: width, height: cardH)
        card.center = CGPoint(x: width / 2, y: height / 2)
      }
    }
    if !isSettling {
      if returningCardIndex != nil {
        // The returning card is still sliding under the stack; leave all
        // transforms alone so a layout pass cannot cut that animation short.
      } else if abs(swipeProgress) > 0.001 {
        applyDragTransforms()
      } else {
        applyTransforms()
      }
    }
  }

  override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
    super.traitCollectionDidChange(previousTraitCollection)
    cards.forEach { $0.refreshTheme() }
  }

  // MARK: - Data

  func setOwners(_ newOwners: [VideoOwner]) {
    stopMotion()
    let previousMid = owners.indices.contains(currentIndex) ? owners[currentIndex].mid : 0
    let sameMids = owners.map { $0.mid } == newOwners.map { $0.mid }
    var merged = newOwners
    for index in merged.indices {
      if let old = owners.first(where: { $0.mid == merged[index].mid }) {
        if merged[index].name.isEmpty { merged[index].name = old.name }
        if merged[index].face.isEmpty { merged[index].face = old.face }
        if merged[index].follower == 0 { merged[index].follower = old.follower }
      }
    }
    owners = merged

    if sameMids, cards.count == owners.count {
      for (index, owner) in owners.enumerated() {
        cards[index].update(owner)
      }
      normalizeStack(preferredMid: previousMid)
      updateDeckHeight()
      applyTransforms()
      return
    }

    cards.forEach { $0.removeFromSuperview() }
    cards = owners.enumerated().map { index, owner in
      let card = OwnerCardView(owner: owner)
      card.onFollow = { [weak self] next in
        guard let self = self, self.owners.indices.contains(index) else { return }
        self.onFollow?(self.owners[index], next)
      }
      addSubview(card)
      return card
    }
    normalizeStack(preferredMid: previousMid)
    swipeProgress = 0
    refreshFollowStates()
    updateDeckHeight()
    setNeedsLayout()
    layoutIfNeeded()
    applyTransforms()
  }

  private func normalizeStack(preferredMid: Int64) {
    guard !owners.isEmpty else {
      stack = []
      currentIndex = 0
      return
    }
    let preferred = owners.firstIndex { $0.mid == preferredMid }
    var result: [Int] = []
    if let preferred = preferred {
      result.append(preferred)
    }
    for index in owners.indices where !result.contains(index) {
      result.append(index)
    }
    if result.count != owners.count {
      result = Array(owners.indices)
    }
    stack = result
    currentIndex = stack.first ?? 0
  }

  private func updateDeckHeight() {
    let target = deckHeight
    guard abs((heightConstraint?.constant ?? 0) - target) > 0.5 else { return }
    heightConstraint?.constant = target
    setNeedsLayout()
    superview?.layoutIfNeeded()
  }

  func updateOwner(_ owner: VideoOwner) {
    guard let index = owners.firstIndex(where: { $0.mid == owner.mid }) else { return }
    var merged = owner
    if merged.name.isEmpty { merged.name = owners[index].name }
    if merged.face.isEmpty { merged.face = owners[index].face }
    if merged.follower == 0 { merged.follower = owners[index].follower }
    owners[index] = merged
    cards[index].update(merged)
  }

  func setFollowState(mid: Int64, followed: Bool) {
    for card in cards where card.owner.mid == mid {
      card.setFollowing(followed)
    }
  }

  func setFollowBusy(mid: Int64, busy: Bool) {
    for card in cards where card.owner.mid == mid {
      card.setBusy(busy)
    }
  }

  private func refreshFollowStates() {
    for card in cards {
      if let cached = FollowStateStore.cached(mid: card.owner.mid) {
        card.setFollowing(cached)
      }
    }
  }

  // MARK: - Stack motion

  private var rotatedOrder: [Int] {
    guard stack.count > 1, let first = stack.first else { return stack }
    return Array(stack.dropFirst()) + [first]
  }

  private struct RestPose {
    let x: CGFloat
    let y: CGFloat
    let rotation: CGFloat
    let scale: CGFloat
  }

  private func restPose(position: Int, cardIndex: Int) -> RestPose {
    if cards.count <= 1 { return RestPose(x: 0, y: 0, rotation: 0, scale: 1) }
    switch position {
    case 0:
      let tilt: CGFloat = cardIndex % 2 == 0 ? 0.018 : -0.018
      return RestPose(x: 0, y: 0, rotation: tilt, scale: 1)
    case 1:
      return RestPose(x: 10, y: 8, rotation: 0.055, scale: 0.97)
    default:
      return RestPose(x: -12, y: 16, rotation: -0.065, scale: 0.945)
    }
  }

  private func motionTransform(x: CGFloat, y: CGFloat,
                               rotation: CGFloat, scale: CGFloat) -> CGAffineTransform {
    CGAffineTransform(translationX: x, y: y)
      .rotated(by: rotation)
      .scaledBy(x: scale, y: scale)
  }

  private func restTransform(cardIndex: Int, position: Int) -> CGAffineTransform {
    let pose = restPose(position: position, cardIndex: cardIndex)
    return motionTransform(x: pose.x, y: pose.y,
                           rotation: pose.rotation, scale: pose.scale)
  }

  @objc private func handlePan(_ gesture: UIPanGestureRecognizer) {
    guard cards.count > 1, !isSettling else { return }
    let distance = max(90, bounds.width * 0.30)
    switch gesture.state {
    case .began:
      if let returning = returningCardIndex {
        cards[returning].layer.removeAllAnimations()
        returningCardIndex = nil
      }
      swipeProgress = 0
      applyTransforms()
    case .changed:
      let translation = gesture.translation(in: self).x
      swipeProgress = max(-1, min(1, translation / distance))
      applyDragTransforms()
    case .ended, .cancelled:
      let velocity = gesture.velocity(in: self).x
      let projected = swipeProgress + velocity / distance * 0.18
      if abs(projected) >= 0.38 {
        commitSwipe(direction: projected < 0 ? -1 : 1)
      } else {
        snapBack()
      }
    default:
      break
    }
  }

  /// Both directions send the first card out in the swipe direction and loop
  /// it to the last slot. The cards underneath rise one position.
  private func applyDragTransforms() {
    let count = cards.count
    guard count > 1, !stack.isEmpty else { return }
    let width = max(1, bounds.width)
    let distance = max(90, width * 0.30)
    let p = max(0, min(1, abs(swipeProgress)))
    let eased = p * p * (3 - 2 * p)
    let top = stack[0]
    for (index, card) in cards.enumerated() {
      guard let position = stack.firstIndex(of: index) else { continue }
      let x: CGFloat
      let y: CGFloat
      let rotation: CGFloat
      let scale: CGFloat
      let z: CGFloat
      if index == top {
        let pose = restPose(position: 0, cardIndex: index)
        x = swipeProgress * distance
        y = pose.y - eased * 4
        rotation = pose.rotation + swipeProgress * 0.055
        scale = 1 + eased * 0.012
        z = 300
      } else {
        let from = restPose(position: position, cardIndex: index)
        let to = restPose(position: max(0, position - 1), cardIndex: index)
        x = from.x + (to.x - from.x) * eased
        y = from.y + (to.y - from.y) * eased
        rotation = from.rotation + (to.rotation - from.rotation) * eased
        scale = from.scale + (to.scale - from.scale) * eased
        z = CGFloat(200 - max(0, position - 1))
      }
      card.transform = motionTransform(
        x: x, y: y, rotation: rotation, scale: scale)
      card.layer.zPosition = z
      card.isUserInteractionEnabled = false
    }
  }

  private func applyTransforms() {
    let count = cards.count
    guard count > 0 else { return }
    if count == 1 {
      let card = cards[0]
      card.transform = .identity
      card.layer.zPosition = 100
      card.isUserInteractionEnabled = !isSettling
      return
    }
    guard !stack.isEmpty else { return }
    for (index, card) in cards.enumerated() {
      let position = stack.firstIndex(of: index) ?? 0
      card.transform = restTransform(cardIndex: index, position: position)
      card.layer.zPosition = CGFloat(100 - min(2, position))
      card.isUserInteractionEnabled = position == 0 && !isSettling
    }
  }

  private func snapBack() {
    guard cards.count > 1 else { return }
    isSettling = true
    UIView.animate(withDuration: 0.18, delay: 0,
                   options: [.curveEaseOut]) {
      self.applyTransforms()
    } completion: { _ in
      guard self.isSettling else { return }
      self.swipeProgress = 0
      self.isSettling = false
      self.applyTransforms()
    }
  }

  private func commitSwipe(direction: CGFloat) {
    guard cards.count > 1, let departing = stack.first else { return }
    isSettling = true
    let updated = rotatedOrder
    let width = max(1, bounds.width)
    let departureX = direction * width * 1.15

    UIView.animate(withDuration: 0.17, delay: 0,
                   options: [.curveEaseOut]) {
      for (index, card) in self.cards.enumerated() where index != departing {
        guard let position = updated.firstIndex(of: index) else { continue }
        card.transform = self.restTransform(cardIndex: index, position: position)
        card.layer.zPosition = CGFloat(100 - min(2, position))
        card.isUserInteractionEnabled = false
      }
      let card = self.cards[departing]
      card.transform = self.motionTransform(
        x: departureX, y: -6,
        rotation: direction * 0.26, scale: 1)
      card.layer.zPosition = 300
    } completion: { _ in
      guard self.isSettling else { return }
      self.stack = updated
      self.currentIndex = updated.first ?? 0
      self.swipeProgress = 0
      self.isSettling = false
      let top = updated.first ?? 0
      for (index, card) in self.cards.enumerated() {
        card.isUserInteractionEnabled = index == top
      }
      let card = self.cards[departing]
      let bottom = max(0, updated.count - 1)
      card.layer.zPosition = -2
      self.returningCardIndex = departing
      UISelectionFeedbackGenerator().selectionChanged()
      UIView.animate(withDuration: 0.20, delay: 0,
                     options: [.curveEaseInOut]) {
        card.transform = self.restTransform(
          cardIndex: departing, position: bottom)
      } completion: { _ in
        if self.returningCardIndex == departing {
          self.returningCardIndex = nil
          card.layer.zPosition = CGFloat(100 - min(2, bottom))
        }
      }
    }
  }

  private func stopMotion() {
    isSettling = false
    returningCardIndex = nil
    swipeProgress = 0
    cards.forEach { $0.layer.removeAllAnimations() }
  }

  @objc private func deckTapped(_ gesture: UITapGestureRecognizer) {
    guard !cards.isEmpty, !isSettling, abs(swipeProgress) < 0.01,
          owners.indices.contains(currentIndex) else { return }
    let point = gesture.location(in: self)
    if let hit = hitTest(point, with: nil),
       cards[currentIndex].ownsFollowControl(hit) {
      return
    }
    let mid = owners[currentIndex].mid
    guard mid > 0 else { return }
    onOpenProfile?(mid)
  }

  override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
    guard gestureRecognizer === pan else { return true }
    guard cards.count > 1, !isSettling else { return false }
    let velocity = pan.velocity(in: self)
    return abs(velocity.x) > abs(velocity.y) * 1.15
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                         shouldReceive touch: UITouch) -> Bool {
    guard let touched = touch.view else { return true }
    // A tap on 关注/已关注 belongs to the button, but a horizontal drag that
    // starts there must still cycle the stacked cards. The pan cancels the
    // button touch once it recognizes, so following cannot fire by accident.
    if gestureRecognizer === tap,
       cards.contains(where: { $0.ownsFollowControl(touched) }) {
      return false
    }
    return true
  }
}

private final class OwnerCardView: UIView {
  private(set) var owner: VideoOwner
  private let hero = ProfileHeroBackground()
  private let ring = ProfileAvatarRing()
  private let avatar = UIImageView()
  private let nameLabel = UILabel()
  private let metaLabel = UILabel()
  private let followButton = UIButton(type: .custom)
  private var following = false
  private var busy = false
  var onFollow: ((Bool) -> Void)?

  init(owner: VideoOwner) {
    self.owner = owner
    super.init(frame: .zero)
    backgroundColor = .clear
    layer.cornerRadius = NativeTheme.cornerRadius
    layer.cornerCurve = .continuous
    clipsToBounds = false

    hero.translatesAutoresizingMaskIntoConstraints = false
    hero.showsBorder = false
    addSubview(hero)

    ring.isUserInteractionEnabled = false
    ring.translatesAutoresizingMaskIntoConstraints = false
    addSubview(ring)

    avatar.contentMode = .scaleAspectFill
    avatar.clipsToBounds = true
    avatar.layer.cornerRadius = 27
    avatar.layer.cornerCurve = .continuous
    avatar.backgroundColor = NativeTheme.tertiary.withAlphaComponent(0.2)
    avatar.translatesAutoresizingMaskIntoConstraints = false
    addSubview(avatar)

    nameLabel.font = NativeTheme.font(18, weight: .bold)
    nameLabel.textColor = NativeTheme.foreground
    nameLabel.numberOfLines = 1
    nameLabel.lineBreakMode = .byTruncatingTail

    metaLabel.font = NativeTheme.numberFont(9.5, weight: .regular)
    metaLabel.textColor = NativeTheme.secondary
    metaLabel.numberOfLines = 1
    metaLabel.lineBreakMode = .byTruncatingTail

    let info = UIStackView(arrangedSubviews: [nameLabel, metaLabel])
    info.axis = .vertical
    info.alignment = .leading
    info.spacing = 2
    info.translatesAutoresizingMaskIntoConstraints = false
    addSubview(info)

    followButton.titleLabel?.font = NativeTheme.font(11.5, weight: .bold)
    followButton.layer.cornerRadius = NativeTheme.cornerRadius
    followButton.layer.cornerCurve = .continuous
    followButton.layer.borderWidth = 0.5
    followButton.contentEdgeInsets = UIEdgeInsets(top: 0, left: 14, bottom: 0, right: 14)
    followButton.addTarget(self, action: #selector(followTapped), for: .touchUpInside)
    followButton.translatesAutoresizingMaskIntoConstraints = false
    addSubview(followButton)

    NSLayoutConstraint.activate([
      hero.leadingAnchor.constraint(equalTo: leadingAnchor),
      hero.trailingAnchor.constraint(equalTo: trailingAnchor),
      hero.topAnchor.constraint(equalTo: topAnchor),
      hero.bottomAnchor.constraint(equalTo: bottomAnchor),

      ring.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 16),
      ring.centerYAnchor.constraint(equalTo: centerYAnchor),
      ring.widthAnchor.constraint(equalToConstant: 60),
      ring.heightAnchor.constraint(equalToConstant: 60),

      avatar.centerXAnchor.constraint(equalTo: ring.centerXAnchor),
      avatar.centerYAnchor.constraint(equalTo: ring.centerYAnchor),
      avatar.widthAnchor.constraint(equalToConstant: 54),
      avatar.heightAnchor.constraint(equalToConstant: 54),

      info.leadingAnchor.constraint(equalTo: ring.trailingAnchor, constant: 12),
      info.trailingAnchor.constraint(lessThanOrEqualTo: followButton.leadingAnchor,
                                     constant: -10),
      info.centerYAnchor.constraint(equalTo: centerYAnchor),

      followButton.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -16),
      followButton.centerYAnchor.constraint(equalTo: centerYAnchor),
      followButton.heightAnchor.constraint(equalToConstant: 34),
    ])

    update(owner)
    refreshTheme()
    updateFollowStyle()
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func update(_ owner: VideoOwner) {
    self.owner = owner
    hero.follower = owner.follower
    ring.follower = owner.follower
    nameLabel.text = owner.name.isEmpty ? "UP 主" : owner.name
    metaLabel.text = metaText(owner)
    if !owner.face.isEmpty {
      ImageLoader.shared.load(owner.face, into: avatar, placeholder: nil)
    }
  }

  func setFollowing(_ value: Bool) {
    following = value
    updateFollowStyle()
  }

  func setBusy(_ value: Bool) {
    busy = value
    updateFollowStyle()
  }

  func ownsFollowControl(_ view: UIView) -> Bool {
    return view === followButton || view.isDescendant(of: followButton)
  }

  func refreshTheme() {
    updateFollowStyle()
  }

  private func metaText(_ owner: VideoOwner) -> String {
    if owner.mid > 0, owner.follower > 0 {
      return "UID \(owner.mid) · \(biibiagentCount(owner.follower)) 粉丝"
    }
    if owner.mid > 0 {
      return "UID \(owner.mid)"
    }
    if owner.follower > 0 {
      return "\(biibiagentCount(owner.follower)) 粉丝"
    }
    return ""
  }

  private func updateFollowStyle() {
    followButton.isEnabled = !busy
    followButton.alpha = busy ? 0.55 : (following ? 0.6 : 1)
    if following {
      followButton.setTitle("已关注", for: .normal)
      followButton.setTitleColor(NativeTheme.navBlue, for: .normal)
      followButton.backgroundColor = NativeTheme.navBlue.withAlphaComponent(0.12)
      followButton.layer.borderColor = NativeTheme.navBlue.withAlphaComponent(0.30).cgColor
    } else {
      followButton.setTitle("关注", for: .normal)
      followButton.setTitleColor(NativeTheme.foreground, for: .normal)
      followButton.backgroundColor = NativeTheme.foreground.withAlphaComponent(0.06)
      followButton.layer.borderColor = NativeTheme.hairline.cgColor
    }
  }

  @objc private func followTapped() {
    guard !busy else { return }
    onFollow?(!following)
  }
}
