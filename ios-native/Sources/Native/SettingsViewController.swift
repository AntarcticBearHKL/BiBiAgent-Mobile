import UIKit

final class SettingsViewController: UIViewController, UITableViewDataSource, UITableViewDelegate {
  var embedded = false
  var onToolbar: ((Bool) -> Void)?
  var onLogout: (() -> Void)?

  private enum Row {
    case navigation(title: String, value: String?, action: () -> Void)
    case toggle(title: String, isOn: Bool, action: (Bool) -> Void)
    case slider(title: String, fraction: Float,
                format: (Float) -> String, action: (Float) -> Void)
    case logout
  }

  private struct Section {
    let title: String?
    let rows: [Row]
  }

  private let table = UITableView(frame: .zero, style: .plain)
  private let topFade = TopBlurView()
  private var account = AccountInfo()
  private let themes = AppTheme.allCases
  private let qualities: [(String, Int)] = [
    ("1080P60", 116), ("1080P+", 112), ("1080P", 80),
    ("720P60", 74), ("720P", 64), ("480P", 32), ("360P", 16),
  ]
  private let feedLayouts = HomeFeedLayout.displayTitles
  private var sections: [Section] = []
  private var sideLyingObserver: NSObjectProtocol?
  private var accountObserver: NSObjectProtocol?

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = NativeTheme.background
    navigationItem.title = nil
    navigationController?.setNavigationBarHidden(true, animated: false)

    table.backgroundColor = .clear
    table.separatorStyle = .none
    table.dataSource = self
    table.delegate = self
    table.showsVerticalScrollIndicator = false
    table.showsHorizontalScrollIndicator = false
    table.register(SettingsRowCell.self, forCellReuseIdentifier: SettingsRowCell.reuseID)
    table.contentInsetAdjustmentBehavior = .automatic
    table.estimatedRowHeight = 56
    if embedded {
      table.contentInset.bottom = 120
    }
    view.addSubview(table)
    table.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      table.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      table.trailingAnchor.constraint(equalTo: view.trailingAnchor),
      table.topAnchor.constraint(equalTo: view.topAnchor),
      table.bottomAnchor.constraint(equalTo: view.bottomAnchor),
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

    rebuildSections()
    BiliAPI.shared.account { [weak self] info in
      self?.account = info
      self?.rebuildSections()
    }
    sideLyingObserver = NotificationCenter.default.addObserver(
      forName: SideLyingMode.changed, object: nil, queue: .main
    ) { [weak self] _ in
      guard let self = self, self.viewIfLoaded?.window != nil else { return }
      DispatchQueue.main.async { [weak self] in self?.rebuildSections() }
    }
    accountObserver = NotificationCenter.default.addObserver(
      forName: BiliAPI.accountChanged, object: nil, queue: .main
    ) { [weak self] _ in
      self?.loadAccount()
    }
  }

  deinit {
    if let observer = sideLyingObserver {
      NotificationCenter.default.removeObserver(observer)
    }
    if let observer = accountObserver {
      NotificationCenter.default.removeObserver(observer)
    }
  }

  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    navigationController?.setNavigationBarHidden(true, animated: false)
    topFade.updateHeight(safeAreaTop: view.safeAreaInsets.top)
    onToolbar?(false)
    rebuildSections()
  }

  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    topFade.updateHeight(safeAreaTop: view.safeAreaInsets.top)
  }

  override func viewSafeAreaInsetsDidChange() {
    super.viewSafeAreaInsetsDidChange()
    topFade.updateHeight(safeAreaTop: view.safeAreaInsets.top)
  }

  // MARK: - Sections

  private func rebuildSections() {
    let appearance: [Row] = [
      .navigation(title: "色彩主题", value: ThemeManager.shared.theme.title) {
        [weak self] in self?.showThemeDrawer()
      },
      .toggle(title: "侧躺模式", isOn: SideLyingMode.enabled) { value in
        SideLyingMode.enabled = value
      },
      .toggle(title: "无摩擦模式", isOn: FrictionlessSettings.enabled) { value in
        FrictionlessSettings.enabled = value
      },
      .slider(
        title: "滚动速度",
        fraction: Self.speedFraction(FrictionlessSettings.speedMultiplier),
        format: { fraction in
          String(format: "%.1f×", Self.speedValue(fraction))
        },
        action: { fraction in
          FrictionlessSettings.speedMultiplier = CGFloat(Self.speedValue(fraction))
        }),
    ]
    let playback: [Row] = [
      .navigation(title: "播放",
                  value: PlaybackSettings.qualityName(ThemeManager.shared.quality)) {
        [weak self] in self?.showPlaybackDrawer()
      },
      .navigation(title: "循环模式", value: PlaybackLoopMode.stored.title) {
        [weak self] in self?.showLoopDrawer()
      },
    ]
    let playlist: [Row] = [
      .navigation(title: "首页布局",
                  value: feedLayouts[HomeFeedLayout.displayIndex(
                    for: HomeFeedLayout.mode)]) {
        [weak self] in self?.showLayoutDrawer()
      },
      .toggle(title: "过滤看过的", isOn: FeedFilterSettings.filterWatched) { value in
        FeedFilterSettings.filterWatched = value
      },
      .navigation(title: "时间筛选", value: FeedFilterSettings.timeFilter.title) {
        [weak self] in self?.showTimeFilterDrawer()
      },
    ]
    let danmaku: [Row] = [
      .toggle(title: "弹幕显示", isOn: storedBool("danmaku_enabled", true)) { value in
        UserDefaults.standard.set(value, forKey: "danmaku_enabled")
      },
      .navigation(
        title: "字体粗细",
        value: DanmakuSettings.weightLabels[DanmakuSettings.weight()]) {
        [weak self] in self?.showDanmakuWeightDrawer()
      },
      .slider(
        title: "不透明度",
        fraction: storedFloat("danmaku_opacity", 88) / 100,
        format: { "\(Int(($0 * 100).rounded()))%" },
        action: { value in
          UserDefaults.standard.set(value * 100, forKey: "danmaku_opacity")
        }),
      .slider(
        title: "字号",
        fraction: (storedFloat("danmaku_size", 100) - 50) / 100,
        format: { "\(Int((50 + $0 * 100).rounded()))%" },
        action: { value in
          UserDefaults.standard.set(50 + value * 100, forKey: "danmaku_size")
        }),
      .slider(
        title: "速度",
        fraction: (storedFloat("danmaku_speed", 100) - 50) / 150,
        format: { String(format: "%.1f×", (50 + $0 * 150) / 100) },
        action: { value in
          UserDefaults.standard.set(50 + value * 150, forKey: "danmaku_speed")
        }),
      .slider(
        title: "显示区域",
        fraction: (DanmakuSettings.areaPercent() - DanmakuSettings.areaMinimum)
          / (DanmakuSettings.areaMaximum - DanmakuSettings.areaMinimum),
        format: { value in
          let percent = DanmakuSettings.areaMinimum
            + value * (DanmakuSettings.areaMaximum - DanmakuSettings.areaMinimum)
          return "\(Int(percent.rounded()))%"
        },
        action: { value in
          DanmakuSettings.setAreaPercent(
            DanmakuSettings.areaMinimum
              + value * (DanmakuSettings.areaMaximum - DanmakuSettings.areaMinimum))
        }),
    ]
    let help: [Row] = [
      .navigation(title: "教学", value: "手势与操作指引") { [weak self] in
        guard let self = self else { return }
        TutorialCoordinator.shared.presentHub(from: self)
      },
    ]
    sections = [
      Section(title: "外观", rows: appearance),
      Section(title: "播放", rows: playback),
      Section(title: "播放列表", rows: playlist),
      Section(title: "弹幕", rows: danmaku),
      Section(title: "帮助", rows: help),
      Section(title: nil, rows: [.logout]),
    ]
    table.reloadData()
    table.layoutIfNeeded()
  }

  // MARK: - Table

  func numberOfSections(in tableView: UITableView) -> Int {
    return sections.count
  }

  func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
    return sections[section].rows.count
  }

  func tableView(_ tableView: UITableView, viewForHeaderInSection section: Int) -> UIView? {
    let title = sections[section].title
    if section == 0 && title == nil { return nil }
    let holder = UIView()
    if section > 0 {
      let line = UIView()
      line.backgroundColor = NativeTheme.commentSeparator
      line.translatesAutoresizingMaskIntoConstraints = false
      holder.addSubview(line)
      NSLayoutConstraint.activate([
        line.leadingAnchor.constraint(equalTo: holder.leadingAnchor, constant: 10),
        line.trailingAnchor.constraint(equalTo: holder.trailingAnchor, constant: -10),
        line.topAnchor.constraint(equalTo: holder.topAnchor),
        line.heightAnchor.constraint(equalToConstant: 0.5),
      ])
    }
    guard let title = title else { return holder }
    let label = UILabel()
    label.text = title
    label.font = NativeTheme.font(17, weight: .bold)
    label.textColor = NativeTheme.foreground
    holder.addSubview(label)
    label.translatesAutoresizingMaskIntoConstraints = false
    NSLayoutConstraint.activate([
      label.leadingAnchor.constraint(equalTo: holder.leadingAnchor, constant: 10),
      label.bottomAnchor.constraint(equalTo: holder.bottomAnchor, constant: -8),
    ])
    return holder
  }

  func tableView(_ tableView: UITableView, heightForHeaderInSection section: Int) -> CGFloat {
    if section == 0 && sections[section].title == nil { return 0.01 }
    if sections[section].title != nil { return 38 }
    return 20
  }

  func tableView(_ tableView: UITableView, heightForFooterInSection section: Int) -> CGFloat {
    return 0.01
  }

  func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
    let cell = tableView.dequeueReusableCell(
      withIdentifier: SettingsRowCell.reuseID, for: indexPath) as! SettingsRowCell
    switch sections[indexPath.section].rows[indexPath.row] {
    case .navigation(let title, let value, _):
      cell.configureNavigation(title: title, value: value)
    case .toggle(let title, let isOn, let action):
      cell.configureToggle(title: title, isOn: isOn, action: action)
    case .slider(let title, let fraction, let format, let action):
      cell.configureSlider(title: title, fraction: fraction,
                           format: format, action: action)
    case .logout:
      cell.configureLogout(title: "退出登录") { [weak self] in
        self?.logoutTapped()
      }
    }
    return cell
  }

  func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
    tableView.deselectRow(at: indexPath, animated: false)
    switch sections[indexPath.section].rows[indexPath.row] {
    case .navigation(_, _, let action):
      action()
    case .toggle:
      (tableView.cellForRow(at: indexPath) as? SettingsRowCell)?.toggleFromRow()
    case .logout:
      logoutTapped()
    default:
      break
    }
  }

  // MARK: - Drawers

  private func presentDrawer(_ rows: [SettingsSheetRow]) {
    present(SettingsSheetViewController(title: "", rows: rows), animated: false)
  }

  private func showThemeDrawer() {
    presentDrawer([
      .list(options: themes.map { $0.title },
            selected: ThemeManager.shared.theme.title) { [weak self] value in
        guard let theme = AppTheme.allCases.first(where: { $0.title == value }) else {
          return
        }
        ThemeManager.shared.theme = theme
        self?.rebuildSections()
      },
    ])
  }

  private func showPlaybackDrawer() {
    presentDrawer([
      .list(options: qualities.map { $0.0 },
            selected: PlaybackSettings.qualityName(ThemeManager.shared.quality)) {
        [weak self] value in
        guard let entry = self?.qualities.first(where: { $0.0 == value }) else {
          return
        }
        ThemeManager.shared.quality = entry.1
        UserDefaults.standard.set(entry.0, forKey: "biibiagent.defaultQuality")
        self?.rebuildSections()
      },
    ])
  }

  private func showLoopDrawer() {
    presentDrawer([
      .list(options: PlaybackSettings.loopOptions,
            selected: PlaybackLoopMode.stored.title) { [weak self] value in
        PlaybackLoopMode.from(title: value).store()
        self?.rebuildSections()
      },
    ])
  }

  private func showLayoutDrawer() {
    presentDrawer([
      .list(options: feedLayouts,
            selected: feedLayouts[HomeFeedLayout.displayIndex(
              for: HomeFeedLayout.mode)]) {
        [weak self] value in
        if let index = self?.feedLayouts.firstIndex(of: value) {
          HomeFeedLayout.mode = HomeFeedLayout.mode(atDisplayIndex: index)
        }
        NotificationCenter.default.post(name: HomeFeedLayout.changed, object: nil)
        self?.rebuildSections()
      },
    ])
  }

  private func showTimeFilterDrawer() {
    presentDrawer([
      .list(options: FeedTimeFilter.allCases.map { $0.title },
            selected: FeedFilterSettings.timeFilter.title) { [weak self] value in
        FeedFilterSettings.timeFilter = FeedTimeFilter.from(title: value)
        self?.rebuildSections()
      },
    ])
  }

  private func showDanmakuWeightDrawer() {
    presentDrawer([
      .list(options: DanmakuSettings.weightLabels,
            selected: DanmakuSettings.weightLabels[DanmakuSettings.weight()]) {
        [weak self] value in
        if let index = DanmakuSettings.weightLabels.firstIndex(of: value) {
          DanmakuSettings.setWeight(index)
        }
        self?.rebuildSections()
      },
    ])
  }

  // MARK: - Account

  private func logoutTapped() {
    if account.loggedIn {
      BiliAPI.shared.logout()
      account = AccountInfo()
      rebuildSections()
      if let onLogout = onLogout {
        onLogout()
      } else {
        let login = LoginViewController()
        login.modalPresentationStyle = .fullScreen
        login.cancellable = false
        login.onLogin = { [weak self] in self?.loadAccount() }
        present(login, animated: true)
      }
    } else {
      let login = LoginViewController()
      login.modalPresentationStyle = .formSheet
      login.onLogin = { [weak self] in
        self?.loadAccount()
      }
      present(login, animated: true)
    }
  }

  private func loadAccount() {
    BiliAPI.shared.account { [weak self] info in
      self?.account = info
      self?.rebuildSections()
    }
  }

  // MARK: - Values

  private func storedFloat(_ key: String, _ fallback: Float) -> Float {
    let defaults = UserDefaults.standard
    if defaults.object(forKey: key) == nil { return fallback }
    return defaults.float(forKey: key)
  }

  private func storedBool(_ key: String, _ fallback: Bool) -> Bool {
    let defaults = UserDefaults.standard
    if defaults.object(forKey: key) == nil { return fallback }
    return defaults.bool(forKey: key)
  }

  /// 0.5x is the left end, 1x is exactly the middle, 3x is the right end.
  private static func speedFraction(_ speed: CGFloat) -> Float {
    let value = max(FrictionlessSettings.speedMin,
                    min(FrictionlessSettings.speedMax, speed))
    if value <= 1 {
      return Float((value - FrictionlessSettings.speedMin)
        / (1 - FrictionlessSettings.speedMin) * 0.5)
    }
    return Float(0.5 + (value - 1)
      / (FrictionlessSettings.speedMax - 1) * 0.5)
  }

  private static func speedValue(_ fraction: Float) -> CGFloat {
    let value = max(0, min(1, CGFloat(fraction)))
    if value <= 0.5 {
      return FrictionlessSettings.speedMin
        + value / 0.5 * (1 - FrictionlessSettings.speedMin)
    }
    return 1 + (value - 0.5) / 0.5
      * (FrictionlessSettings.speedMax - 1)
  }
}

private final class SettingsRowCell: UITableViewCell {
  static let reuseID = "SettingsRowCell"

  private let pill = UIView()
  private let body = UIStackView()
  private let titleRow = UIStackView()
  private let titleLabel = UILabel()
  private let valueLabel = UILabel()
  private let chevron = UIImageView()
  private let toggle = SettingsToggleControl()
  private let slider = SettingsBarSlider()
  private let logoutButton = UIButton(type: .custom)
  private var sliderHandler: ((Float) -> Void)?
  private var sliderFormat: ((Float) -> String)?
  private var toggleHandler: ((Bool) -> Void)?
  private var logoutHandler: (() -> Void)?

  override init(style: UITableViewCell.CellStyle, reuseIdentifier: String?) {
    super.init(style: style, reuseIdentifier: reuseIdentifier)
    backgroundColor = .clear
    contentView.backgroundColor = .clear
    selectionStyle = .none

    pill.layer.cornerRadius = 6
    pill.layer.cornerCurve = .continuous
    pill.translatesAutoresizingMaskIntoConstraints = false
    contentView.addSubview(pill)

    body.axis = .vertical
    body.alignment = .fill
    body.spacing = 6
    body.isLayoutMarginsRelativeArrangement = true
    body.layoutMargins = UIEdgeInsets(top: 2, left: 6, bottom: 2, right: 6)
    body.translatesAutoresizingMaskIntoConstraints = false
    pill.addSubview(body)

    titleLabel.font = NativeTheme.font(14, weight: .regular)
    titleLabel.textColor = NativeTheme.foreground.withAlphaComponent(0.78)
    titleLabel.numberOfLines = 1
    titleLabel.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)

    valueLabel.font = NativeTheme.font(12, weight: .regular)
    valueLabel.textColor = NativeTheme.secondary
    valueLabel.textAlignment = .left
    valueLabel.setContentHuggingPriority(.required, for: .horizontal)

    chevron.image = UIImage(systemName: "chevron.right",
                            withConfiguration: UIImage.SymbolConfiguration(
                              pointSize: 11, weight: .semibold))
    chevron.tintColor = NativeTheme.tertiary

    toggle.addTarget(self, action: #selector(toggleChanged), for: .valueChanged)
    toggle.setContentHuggingPriority(.required, for: .horizontal)
    toggle.setContentCompressionResistancePriority(.required, for: .horizontal)

    let trailing = UIView()
    trailing.translatesAutoresizingMaskIntoConstraints = false
    trailing.widthAnchor.constraint(equalToConstant: 72).isActive = true
    trailing.heightAnchor.constraint(equalToConstant: 48).isActive = true
    [valueLabel, chevron, toggle].forEach {
      $0.translatesAutoresizingMaskIntoConstraints = false
      trailing.addSubview($0)
    }
    NSLayoutConstraint.activate([
      valueLabel.leadingAnchor.constraint(equalTo: trailing.leadingAnchor),
      valueLabel.centerYAnchor.constraint(equalTo: trailing.centerYAnchor),
      valueLabel.widthAnchor.constraint(equalToConstant: 56),

      chevron.trailingAnchor.constraint(equalTo: trailing.trailingAnchor),
      chevron.centerYAnchor.constraint(equalTo: trailing.centerYAnchor),
      chevron.widthAnchor.constraint(equalToConstant: 12),
      chevron.heightAnchor.constraint(equalToConstant: 12),

      toggle.leadingAnchor.constraint(equalTo: trailing.leadingAnchor),
      toggle.centerYAnchor.constraint(equalTo: trailing.centerYAnchor),
    ])

    let spacer = UIView()
    spacer.setContentHuggingPriority(.defaultLow, for: .horizontal)
    spacer.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    titleRow.axis = .horizontal
    titleRow.alignment = .center
    titleRow.spacing = 8
    [titleLabel, spacer, trailing].forEach {
      titleRow.addArrangedSubview($0)
    }
    body.addArrangedSubview(titleRow)

    slider.addTarget(self, action: #selector(sliderChanged), for: .valueChanged)
    body.addArrangedSubview(slider)

    logoutButton.backgroundColor = UIColor(red: 0.99, green: 0.87, blue: 0.91, alpha: 1)
    logoutButton.layer.cornerRadius = 6
    logoutButton.layer.cornerCurve = .continuous
    logoutButton.layer.borderWidth = 0
    logoutButton.setTitleColor(
      UIColor(red: 0.82, green: 0.30, blue: 0.44, alpha: 1), for: .normal)
    logoutButton.titleLabel?.font = NativeTheme.font(14.5, weight: .semibold)
    logoutButton.translatesAutoresizingMaskIntoConstraints = false
    logoutButton.addTarget(self, action: #selector(logoutTapped), for: .touchUpInside)
    contentView.addSubview(logoutButton)

    let sliderHeight = slider.heightAnchor.constraint(equalToConstant: 48)
    sliderHeight.priority = UILayoutPriority(999)
    sliderHeight.isActive = true

    let toggleWidth = toggle.widthAnchor.constraint(equalToConstant: 72)
    toggleWidth.priority = UILayoutPriority(999)
    toggleWidth.isActive = true
    let toggleHeight = toggle.heightAnchor.constraint(equalToConstant: 48)
    toggleHeight.priority = UILayoutPriority(999)
    toggleHeight.isActive = true

    NSLayoutConstraint.activate([
      pill.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: 4),
      pill.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -4),
      pill.topAnchor.constraint(equalTo: contentView.topAnchor, constant: 2),
      pill.bottomAnchor.constraint(equalTo: contentView.bottomAnchor, constant: -2),
      pill.heightAnchor.constraint(greaterThanOrEqualToConstant: 52),

      body.leadingAnchor.constraint(equalTo: pill.leadingAnchor),
      body.trailingAnchor.constraint(equalTo: pill.trailingAnchor),
      body.topAnchor.constraint(equalTo: pill.topAnchor),
      body.bottomAnchor.constraint(equalTo: pill.bottomAnchor),
      titleRow.heightAnchor.constraint(greaterThanOrEqualToConstant: 48),

      logoutButton.leadingAnchor.constraint(equalTo: contentView.leadingAnchor, constant: 4),
      logoutButton.trailingAnchor.constraint(equalTo: contentView.trailingAnchor, constant: -4),
      logoutButton.topAnchor.constraint(equalTo: contentView.topAnchor, constant: 6),
      logoutButton.bottomAnchor.constraint(equalTo: contentView.bottomAnchor, constant: -6),
      logoutButton.heightAnchor.constraint(equalToConstant: 54),
    ])
    reset()
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override func prepareForReuse() {
    super.prepareForReuse()
    reset()
  }

  private func reset() {
    sliderHandler = nil
    sliderFormat = nil
    toggleHandler = nil
    logoutHandler = nil
    pill.isHidden = false
    body.isHidden = false
    titleRow.isHidden = false
    titleLabel.isHidden = false
    valueLabel.isHidden = true
    chevron.isHidden = true
    toggle.isHidden = true
    slider.isHidden = true
    logoutButton.isHidden = true
    body.layoutMargins = UIEdgeInsets(top: 2, left: 6, bottom: 2, right: 6)
  }

  func configureNavigation(title: String, value: String?) {
    reset()
    titleLabel.text = title
    valueLabel.text = value ?? ""
    valueLabel.isHidden = false
    chevron.isHidden = false
  }

  func configureToggle(title: String, isOn: Bool, action: @escaping (Bool) -> Void) {
    reset()
    titleLabel.text = title
    toggle.isHidden = false
    toggle.isOn = isOn
    toggle.accessibilityLabel = title
    toggleHandler = action
  }

  func configureSlider(title: String, fraction: Float,
                       format: @escaping (Float) -> String,
                       action: @escaping (Float) -> Void) {
    reset()
    titleRow.isHidden = true
    body.layoutMargins = UIEdgeInsets(top: 2, left: 5, bottom: 2, right: 7)
    slider.isHidden = false
    slider.configure(title: title, valueText: format(fraction),
                     value: max(0, min(1, fraction)))
    sliderFormat = format
    sliderHandler = action
  }

  func configureLogout(title: String, action: @escaping () -> Void) {
    reset()
    pill.isHidden = true
    body.isHidden = true
    logoutButton.isHidden = false
    logoutButton.setTitle(title, for: .normal)
    logoutHandler = action
  }

  func toggleFromRow() {
    guard !toggle.isHidden else { return }
    toggle.flip()
  }

  @objc private func toggleChanged() {
    toggleHandler?(toggle.isOn)
  }

  @objc private func sliderChanged() {
    slider.valueText = sliderFormat?(slider.value) ?? ""
    sliderHandler?(slider.value)
  }

  @objc private func logoutTapped() {
    logoutHandler?()
  }
}

private final class SettingsBarSlider: UIControl {
  private let track = UIView()
  private let fill = UIView()
  private let titleLabel = UILabel()
  private let valueLabel = UILabel()

  var value: Float = 0 {
    didSet { setNeedsLayout() }
  }
  var valueText = "" {
    didSet {
      valueLabel.text = valueText
      setNeedsLayout()
    }
  }

  override init(frame: CGRect) {
    super.init(frame: frame)
    isUserInteractionEnabled = true
    clipsToBounds = true
    layer.cornerRadius = 6
    layer.cornerCurve = .continuous
    track.isUserInteractionEnabled = false
    fill.isUserInteractionEnabled = false
    track.backgroundColor = .clear
    fill.backgroundColor = NativeTheme.navSoft
    addSubview(track)
    addSubview(fill)

    titleLabel.font = NativeTheme.font(13.5, weight: .regular)
    titleLabel.textColor = NativeTheme.foreground
    titleLabel.numberOfLines = 1
    titleLabel.lineBreakMode = .byTruncatingTail
    titleLabel.isUserInteractionEnabled = false
    valueLabel.font = NativeTheme.numberFont(12, weight: .regular)
    valueLabel.textColor = NativeTheme.secondary
    valueLabel.textAlignment = .left
    valueLabel.isUserInteractionEnabled = false
    addSubview(titleLabel)
    addSubview(valueLabel)
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  func configure(title: String, valueText: String, value: Float) {
    titleLabel.text = title
    self.valueText = valueText
    self.value = value
  }

  override var intrinsicContentSize: CGSize {
    CGSize(width: UIView.noIntrinsicMetric, height: 48)
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    track.frame = bounds
    let width = bounds.width * CGFloat(max(0, min(1, value)))
    fill.frame = CGRect(x: 0, y: 0, width: width, height: bounds.height)
    track.layer.cornerRadius = 6
    fill.layer.cornerRadius = 6
    track.layer.cornerCurve = .continuous
    fill.layer.cornerCurve = .continuous

    let inset: CGFloat = 6
    let valueColumn: CGFloat = 72
    let valueX = max(1, bounds.width - valueColumn + 1)
    valueLabel.frame = CGRect(x: valueX, y: 0,
                              width: max(1, valueColumn - inset - 1),
                              height: bounds.height)
    titleLabel.frame = CGRect(x: 1, y: 0,
                              width: max(1, valueLabel.frame.minX - 9),
                              height: bounds.height)
  }

  override func beginTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
    updateValue(touch)
    return true
  }

  override func continueTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
    updateValue(touch)
    return true
  }

  private func updateValue(_ touch: UITouch) {
    guard bounds.width > 1 else { return }
    let x = touch.location(in: self).x
    let next = Float(max(0, min(1, x / bounds.width)))
    if abs(next - value) > 0.0001 {
      value = next
      sendActions(for: .valueChanged)
    }
  }
}

private final class SettingsToggleControl: UIControl {
  private let label = UILabel()
  private let accentColor = NativeTheme.navBlue

  var isOn = false {
    didSet { updateAppearance() }
  }

  override init(frame: CGRect) {
    super.init(frame: frame)
    layer.cornerRadius = 6
    layer.cornerCurve = .continuous
    clipsToBounds = true
    isAccessibilityElement = true
    accessibilityLabel = "开关"

    label.font = NativeTheme.font(12.5, weight: .semibold)
    label.textAlignment = .left
    label.isUserInteractionEnabled = false
    addSubview(label)

    addTarget(self, action: #selector(tapped), for: .touchUpInside)
    updateAppearance()
  }

  required init?(coder: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  override var intrinsicContentSize: CGSize {
    CGSize(width: 72, height: 48)
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    label.frame = bounds
  }

  override var isHighlighted: Bool {
    didSet { alpha = isHighlighted ? 0.82 : 1 }
  }

  private func updateAppearance() {
    label.text = isOn ? "ON" : "OFF"
    label.textColor = isOn ? accentColor : NativeTheme.secondary
    backgroundColor = .clear
    accessibilityValue = isOn ? "开" : "关"
    accessibilityTraits = isOn ? [.button, .selected] : [.button]
  }

  override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
    super.traitCollectionDidChange(previousTraitCollection)
    updateAppearance()
  }

  func flip() {
    isOn.toggle()
    UIImpactFeedbackGenerator(style: .light).impactOccurred()
    sendActions(for: .valueChanged)
  }

  @objc private func tapped() {
    flip()
  }
}

// MARK: - Tutorial

extension SettingsViewController: TutorialProviding {
  var tutorialPageID: TutorialPageID { .settings }

  func tutorialSteps() -> [TutorialStep] {
    var steps: [TutorialStep] = []
    steps.append(TutorialStep(
      title: "设置列表",
      message: "上下滚动查看外观、播放、弹幕等设置。",
      gesture: .scroll,
      target: { [weak self] in
        guard let self = self else { return nil }
        return self.table.convert(self.table.bounds, to: nil)
      }))
    if let indexPath = tutorialHelpIndexPath() {
      steps.append(TutorialStep(
        title: "教学入口",
        message: "点「教学」可以按页面重播手势指引；也可以选择从头开始完整教学。",
        gesture: .tap,
        target: { [weak self] in self?.tutorialHelpRect() },
        onWillShow: { [weak self] in
          guard let self = self, let indexPath = self.tutorialHelpIndexPath() else {
            return
          }
          self.table.scrollToRow(at: indexPath, at: .middle, animated: false)
          self.table.layoutIfNeeded()
        }))
    }
    return steps
  }

  private func tutorialHelpIndexPath() -> IndexPath? {
    guard let section = sections.firstIndex(where: { $0.title == "帮助" }),
          !sections[section].rows.isEmpty else { return nil }
    return IndexPath(row: 0, section: section)
  }

  private func tutorialHelpRect() -> CGRect? {
    guard let indexPath = tutorialHelpIndexPath() else { return nil }
    let rect = table.rectForRow(at: indexPath)
    guard rect.height > 0 else { return nil }
    return table.convert(rect, to: nil)
  }
}
