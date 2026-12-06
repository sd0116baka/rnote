import UIKit
import UIKit.UIGestureRecognizerSubclass

/// Mirrors rnote-ui's mainheader.ui, overlays.ui, penpicker.ui and penssidebar.
final class RnoteWorkbench: UIView {
  let palmGuard = ToolbarPalmGuard()
  unowned let editor: EditorController
  let overview = UIScrollView()
  var overviewVisible = false
  var overviewWidth: CGFloat = 0
  let header = UIView()
  let stage = UIView()
  let colors = UIStackView(), picker = UIStackView(), rail = UIStackView()
  let tabs = UIStackView(), tabsScroll = UIScrollView(), railScroll = UIScrollView()
  let sidebar = UIView(), sidebarBody = UIStackView(), sidebarScroll = UIScrollView()
  let sidebarSwitch = UISegmentedControl(items: ["Workspace", "Settings"])
  let dimmer = UIControl()
  var exitFocus = UIButton(type: .system)
  let title = UILabel(), subtitle = UILabel(), left = UIStackView(), right = UIStackView()
  var mainButtons: [Tool: UIButton] = [:]
  var undoButton = UIButton(type: .system), redoButton = UIButton(type: .system)
  var strokeButton = UIButton(type: .system), fillButton = UIButton(type: .system)
  var widthValue: UIButton?
  var sidebarVisible = false, focusMode = false, editingFill = false
  var bottomOcclusion: CGFloat = 0
  var lastTabs = "", lastTool = "", workspaceURL: URL
  var sidebarClose = UIButton(type: .system)
  var widths: [String: Double] = [
    "smooth": 2, "textured": 6, "marker": 12, "shape": 2, "shape-rough": 2.4, "shape-smooth": 2,
    "eraser": 12,
  ]
  var brush = "smooth"
  private static var iconCache: [String: UIImage] = [:]
  static let shapes: [(String, String, String)] = [
    ("Line", "line", "shapebuilder-line-symbolic"),
    ("Arrow", "arrow", "shapebuilder-arrow-symbolic"),
    ("Rectangle", "rect", "shapebuilder-rectangle-symbolic"),
    ("Ellipse", "ellipse", "shapebuilder-ellipse-symbolic"),
    ("Ellipse from Foci", "foci_ellipse", "shapebuilder-fociellipse-symbolic"),
    ("Grid", "grid", "shapebuilder-grid-symbolic"),
    ("2D Coordinate System", "coords_2d", "shapebuilder-coordsystem2d-symbolic"),
    ("3D Coordinate System", "coords_3d", "shapebuilder-coordsystem3d-symbolic"),
    ("Quadrant Coordinate System", "quadrant", "shapebuilder-quadrantcoordsystem2d-symbolic"),
    ("Quadratic Bézier Curve", "quadbez", "shapebuilder-quadbez-symbolic"),
    ("Cubic Bézier Curve", "cubbez", "shapebuilder-cubbez-symbolic"),
    ("Polyline", "polyline", "shapebuilder-polyline-symbolic"),
    ("Polygon", "polygon", "shapebuilder-polygon-symbolic"),
  ]
  init(editor: EditorController) {
    self.editor = editor
    workspaceURL = editor.libraryURL
    super.init(frame: .zero)
    backgroundColor = .systemBackground
    addSubview(header)
    addSubview(tabsScroll)
    addSubview(stage)
    stage.addSubview(editor.canvas)
    palmGuard.canvas = editor.canvas
    addGestureRecognizer(palmGuard)
    editor.canvas.onPencilContact = { [weak palmGuard] down, time in
      palmGuard?.pencilContact(down: down, at: time)
    }
    header.backgroundColor = .secondarySystemBackground
    tabsScroll.backgroundColor = .secondarySystemBackground
    tabsScroll.showsHorizontalScrollIndicator = false
    tabs.axis = .horizontal
    tabs.spacing = 4
    tabsScroll.addSubview(tabs)
    for stack in [left, right, colors, picker] {
      stack.axis = .horizontal
      stack.alignment = .center
      stack.spacing = 4
    }
    header.addSubview(left)
    header.addSubview(right)
    header.addSubview(title)
    header.addSubview(subtitle)
    title.textAlignment = .center
    title.font = .systemFont(ofSize: 14, weight: .semibold)
    subtitle.textAlignment = .center
    subtitle.font = .systemFont(ofSize: 10)
    subtitle.textColor = .secondaryLabel
    title.isUserInteractionEnabled = true
    title.accessibilityIdentifier = "documentTitle"
    title.addGestureRecognizer(
      UITapGestureRecognizer(target: editor, action: #selector(EditorController.renameFromHeader)))
    left.addArrangedSubview(
      control("Notes", "books.vertical") { [weak editor] in editor?.showNotes() })
    left.addArrangedSubview(
      control("New", "tab-new-symbolic") { [weak editor] in editor?.newDocument() })
    let overviewButton = control("View Open Tabs", "view-grid-symbolic") { [weak self] in
      self?.showOverview()
    }
    left.addArrangedSubview(overviewButton)
    left.addArrangedSubview(
      control("Focus Mode", "focus-mode-symbolic") { [weak self] in self?.toggleFocus() })
    right.addArrangedSubview(
      control("Save Document", "save-symbolic") { [weak editor] in editor?.save() })
    right.addArrangedSubview(
      control("Workspace", "sidebar-reveal-symbolic") { [weak self] in self?.toggleSidebar() })
    let zoom = control("Canvas Menu", "canvasmenu-symbolic") {}
    zoom.menu = canvasMenu()
    zoom.showsMenuAsPrimaryAction = true
    right.addArrangedSubview(zoom)
    let menu = control("App Menu", "line.3.horizontal") {}
    menu.menu = appMenu()
    menu.showsMenuAsPrimaryAction = true
    right.addArrangedSubview(menu)
    configurePalette()
    for (tool, name, icon) in [
      (Tool.pen, "Brush", "pen-brush-symbolic"), (.shape, "Shaper", "pen-shaper-symbolic"),
      (.text, "Typewriter", "pen-typewriter-symbolic"), (.eraser, "Eraser", "pen-eraser-symbolic"),
      (.select, "Selector", "pen-selector-symbolic"), (.hand, "Tools", "pen-tools-symbolic"),
    ] {
      let button = control(name, icon) { [weak self] in self?.selectTool(tool) }
      mainButtons[tool] = button
      picker.addArrangedSubview(button)
    }
    picker.addArrangedSubview(divider(vertical: true))
    undoButton = control("Undo", "edit-undo-symbolic") { [weak editor] in
      editor?.keyUndo()
    }
    redoButton = control("Redo", "edit-redo-symbolic") { [weak editor] in editor?.keyRedo() }
    picker.addArrangedSubview(undoButton)
    picker.addArrangedSubview(redoButton)
    for card in [colors, picker, railScroll] {
      decorate(card)
      stage.addSubview(card)
    }
    rail.axis = .vertical
    rail.alignment = .center
    rail.spacing = 4
    railScroll.addSubview(rail)
    railScroll.showsVerticalScrollIndicator = false
    dimmer.backgroundColor = UIColor.black.withAlphaComponent(0.12)
    dimmer.addAction(UIAction { [weak self] _ in self?.toggleSidebar() }, for: .touchUpInside)
    addSubview(dimmer)
    sidebar.backgroundColor = .secondarySystemBackground
    addSubview(sidebar)
    sidebarClose = control("Close Sidebar", "chevron.right") { [weak self] in self?.toggleSidebar()
    }
    sidebar.addSubview(sidebarClose)
    sidebar.addSubview(sidebarSwitch)
    sidebarSwitch.selectedSegmentIndex = 0
    sidebarSwitch.addAction(
      UIAction { [weak self] _ in self?.rebuildSidebar() }, for: .valueChanged)
    sidebar.addSubview(sidebarScroll)
    sidebarBody.axis = .vertical
    sidebarBody.spacing = 4
    sidebarScroll.addSubview(sidebarBody)
    exitFocus = control("Exit Focus Mode", "focus-mode-symbolic") { [weak self] in
      self?.toggleFocus()
    }
    decorate(exitFocus)
    stage.addSubview(exitFocus)
    self.overview.backgroundColor = .systemBackground
    self.overview.isHidden = true
    addSubview(self.overview)
    editor.canvas.inkWidth = 2
    restoreControlPreferences()
    rebuildInspector()
    refresh()
  }
  required init?(coder: NSCoder) { fatalError() }
  static func image(_ name: String) -> UIImage? {
    if let cached = iconCache[name] { return cached }
    if let url = Bundle.main.url(forResource: name, withExtension: "svg"),
      let data = try? Data(contentsOf: url),
      let bitmap = NativeComposition.svg(data, maxDimension: 36), let cg = bitmap.cgImage
    {
      let image = UIImage(cgImage: cg, scale: 2, orientation: .up).withRenderingMode(
        .alwaysTemplate)
      iconCache[name] = image
      return image
    }
    return UIImage(systemName: name == "view-grid-symbolic" ? "square.grid.2x2" : name)
  }
  func control(_ label: String, _ icon: String, action: @escaping () -> Void) -> UIButton {
    let button = UIButton(type: .custom)
    button.setImage(Self.image(icon), for: .normal)
    button.tintColor = .label
    button.accessibilityLabel = label
    button.accessibilityIdentifier = label
    button.layer.cornerRadius = 7
    button.widthAnchor.constraint(equalToConstant: 40).isActive = true
    button.heightAnchor.constraint(equalToConstant: 38).isActive = true
    button.addAction(UIAction { _ in action() }, for: .touchUpInside)
    return button
  }
  func decorate(_ view: UIView) {
    view.backgroundColor = .secondarySystemBackground
    view.layer.cornerRadius = 12
    view.layer.borderWidth = 1
    view.layer.borderColor = UIColor.separator.withAlphaComponent(0.55).cgColor
    view.layer.shadowColor = UIColor.black.cgColor
    view.layer.shadowOpacity = 0.16
    view.layer.shadowRadius = 5
    view.layer.shadowOffset = CGSize(width: 0, height: 3)
    if let stack = view as? UIStackView {
      stack.isLayoutMarginsRelativeArrangement = true
      stack.layoutMargins = UIEdgeInsets(top: 6, left: 6, bottom: 6, right: 6)
    }
  }
  func divider(vertical: Bool = false) -> UIView {
    let line = UIView()
    line.backgroundColor = .separator
    if vertical {
      line.widthAnchor.constraint(equalToConstant: 1).isActive = true
      line.heightAnchor.constraint(equalToConstant: 28).isActive = true
    } else {
      line.heightAnchor.constraint(equalToConstant: 1).isActive = true
      line.widthAnchor.constraint(equalToConstant: 50).isActive = true
    }
    return line
  }
  override func layoutSubviews() {
    super.layoutSubviews()
    overview.frame = bounds
    if overviewVisible && overviewWidth != bounds.width {
      overviewWidth = bounds.width
      rebuildOverview()
    }
    let tabHeight: CGFloat = focusMode ? 0 : 38
    let pinned = sidebarVisible && bounds.width >= 1250
    let sideWidth = min(500, bounds.width - 70)
    let contentWidth = bounds.width - (pinned ? sideWidth : 0)
    let buttonWidth: CGFloat = 172
    let twoRows = contentWidth < 2 * buttonWidth + 64
    let headerHeight: CGFloat = focusMode ? 0 : (twoRows ? 92 : 48)
    header.frame = CGRect(x: 0, y: 0, width: contentWidth, height: headerHeight)
    left.frame = CGRect(x: 6, y: 5, width: buttonWidth, height: 38)
    right.frame = CGRect(x: contentWidth - buttonWidth - 6, y: twoRows ? 49 : 5, width: buttonWidth, height: 38)
    let titleStart = left.frame.maxX + 8
    let titleEnd = twoRows ? contentWidth - 6 : right.frame.minX - 8
    title.frame = CGRect(x: titleStart, y: 6, width: max(0, titleEnd - titleStart), height: 20)
    subtitle.frame = CGRect(x: titleStart, y: 26, width: title.frame.width, height: 16)
    tabsScroll.frame = CGRect(x: 0, y: headerHeight, width: contentWidth, height: tabHeight)
    let tabWidth = max(contentWidth, CGFloat(editor.openDocuments.count) * 220)
    tabs.frame = CGRect(x: 6, y: 3, width: tabWidth - 12, height: 32)
    tabsScroll.contentSize = CGSize(width: tabWidth, height: tabHeight)
    stage.frame = CGRect(
      x: 0, y: headerHeight + tabHeight, width: contentWidth,
      height: bounds.height - headerHeight - tabHeight)
    editor.canvas.frame = stage.bounds
    let paletteWidth = colors.systemLayoutSizeFitting(UIView.layoutFittingCompressedSize).width
    colors.frame = CGRect(
      x: (contentWidth - paletteWidth) / 2, y: 18, width: paletteWidth, height: 50)
    let pickerWidth = picker.systemLayoutSizeFitting(UIView.layoutFittingCompressedSize).width
    let usableHeight = max(180, stage.bounds.height - bottomOcclusion)
    picker.frame = CGRect(
      x: (contentWidth - pickerWidth) / 2, y: usableHeight - 68, width: pickerWidth, height: 50)
    let railHeight = rail.systemLayoutSizeFitting(
      CGSize(width: 50, height: UIView.layoutFittingCompressedSize.height)
    ).height
    let viewport = max(120, min(railHeight + 12, usableHeight - 168))
    railScroll.frame = CGRect(
      x: contentWidth - 80, y: (usableHeight - viewport) / 2, width: 62, height: viewport)
    rail.frame = CGRect(x: 6, y: 6, width: 50, height: railHeight)
    railScroll.contentSize = CGSize(width: 62, height: railHeight + 12)
    header.isHidden = focusMode || overviewVisible
    tabsScroll.isHidden = focusMode || overviewVisible
    colors.isHidden = focusMode
    picker.isHidden = focusMode
    railScroll.isHidden = focusMode
    exitFocus.frame = CGRect(x: 18, y: 18, width: 44, height: 44)
    exitFocus.isHidden = !focusMode
    stage.isHidden = overviewVisible
    sidebar.isHidden = !sidebarVisible
    dimmer.isHidden = !sidebarVisible || pinned
    dimmer.frame = bounds
    sidebar.frame = CGRect(
      x: bounds.width - sideWidth, y: 0, width: sideWidth, height: bounds.height)
    sidebarSwitch.frame = CGRect(x: 48, y: 10, width: sideWidth - 96, height: 32)
    sidebarClose.frame = CGRect(x: sideWidth - 44, y: 7, width: 40, height: 38)
    sidebarScroll.frame = CGRect(x: 0, y: 50, width: sideWidth, height: bounds.height - 50)
    let bodyHeight = sidebarBody.systemLayoutSizeFitting(
      CGSize(width: sideWidth - 24, height: UIView.layoutFittingCompressedSize.height)
    ).height
    sidebarBody.frame = CGRect(x: 12, y: 8, width: sideWidth - 24, height: bodyHeight)
    sidebarScroll.contentSize = CGSize(width: sideWidth, height: bodyHeight + 24)
  }
  func refresh() {
    title.text = (editor.document.dirty ? "• " : "") + editor.document.title
    subtitle.text =
      editor.document.fileURL?.deletingLastPathComponent().lastPathComponent ?? "Draft"
    let active = editor.canvas.tool == .marker ? Tool.pen : editor.canvas.tool
    for (tool, button) in mainButtons {
      button.backgroundColor = tool == active ? UIColor.label.withAlphaComponent(0.12) : .clear
      button.tintColor = .label
      button.isSelected = tool == active
    }
    undoButton.isEnabled =
      (editor.inlineEditor?.undoManager?.canUndo ?? false) || !editor.document.undoStates.isEmpty
    redoButton.isEnabled =
      (editor.inlineEditor?.undoManager?.canRedo ?? false) || !editor.document.redoStates.isEmpty
    widthValue?.setTitle(
      String(
        format: "%.1f",
        editor.canvas.tool == .text ? editor.canvas.textSize : editor.canvas.inkWidth), for: .normal
    )
    strokeButton.backgroundColor =
      !editingFill ? UIColor.systemBlue.withAlphaComponent(0.22) : .clear
    fillButton.backgroundColor = editingFill ? UIColor.systemBlue.withAlphaComponent(0.22) : .clear
    let key = editor.openDocuments.map {
      "\(ObjectIdentifier($0)):\($0.title):\($0 === editor.document)"
    }.joined(separator: "|")
    if key != lastTabs {
      lastTabs = key
      rebuildTabs()
    }
    let toolKey = "\(active.rawValue)-\(brush)"
    if toolKey != lastTool {
      lastTool = toolKey
      rebuildInspector()
    }
    setNeedsLayout()
  }
  func rebuildTabs() {
    clear(tabs)
    for (index, note) in editor.openDocuments.enumerated() {
      let row = UIStackView()
      row.axis = .horizontal
      row.spacing = 2
      row.layer.cornerRadius = 7
      row.backgroundColor = note === editor.document ? UIColor.tertiarySystemFill : .clear
      let label = UIButton(type: .system)
      label.setTitle(note.title, for: .normal)
      label.tintColor = .label
      label.titleLabel?.font = .systemFont(ofSize: 13)
      label.accessibilityIdentifier = "document-tab-\(index)"
      label.addAction(
        UIAction { [weak editor] _ in editor?.switchDocument(note) }, for: .touchUpInside)
      let close = UIButton(type: .system)
      close.setImage(UIImage(systemName: "xmark"), for: .normal)
      close.tintColor = .secondaryLabel
      close.accessibilityLabel = "Close tab \(index+1)"
      close.widthAnchor.constraint(equalToConstant: 30).isActive = true
      close.addAction(
        UIAction { [weak editor] _ in editor?.closeDocument(note) }, for: .touchUpInside)
      row.addArrangedSubview(label)
      row.addArrangedSubview(close)
      tabs.addArrangedSubview(row)
      row.widthAnchor.constraint(greaterThanOrEqualToConstant: 190).isActive = true
    }
    tabs.distribution = .fillEqually
  }
  func clear(_ stack: UIStackView) {
    for view in stack.arrangedSubviews {
      stack.removeArrangedSubview(view)
      view.removeFromSuperview()
    }
  }
  func toggleFocus() {
    editor.finishInlineText()
    focusMode.toggle()
    if focusMode { sidebarVisible = false }
    setNeedsLayout()
  }
  func toggleSidebar() {
    editor.finishInlineText()
    sidebarVisible.toggle()
    if sidebarVisible { rebuildSidebar() }
    setNeedsLayout()
  }
  func widthKey() -> String {
    if editor.canvas.tool == .pen || editor.canvas.tool == .marker { return brush }
    if editor.canvas.tool == .shape { return "shape-" + editor.canvas.shapeStyle }
    return editor.canvas.tool.rawValue.lowercased()
  }
  func selectTool(_ tool: Tool) {
    editor.finishInlineText()
    editor.canvas.cancelStroke()
    widths[widthKey()] = editor.canvas.inkWidth
    let next = tool == .pen && brush == "marker" ? Tool.marker : tool
    editor.canvas.tool = next
    editor.canvas.inkWidth = widths[widthKey()] ?? 2
    rebuildInspector()
    refresh()
    rememberControlPreferences()
  }
  func setBrush(_ style: String) {
    widths[widthKey()] = editor.canvas.inkWidth
    brush = style
    editor.canvas.brushStyle = style == "textured" ? "textured" : "smooth"
    editor.canvas.tool = style == "marker" ? .marker : .pen
    editor.canvas.inkWidth = widths[style] ?? 2
    rebuildInspector()
    refresh()
    rememberControlPreferences()
  }
  func configurePalette() {
    strokeButton = control("Stroke Color", "stroke-color-symbolic") { [weak self] in
      self?.editingFill = false
      self?.refresh()
    }
    fillButton = control("Fill Color", "fill-color-symbolic") { [weak self] in
      self?.editingFill = true
      self?.refresh()
    }
    colors.addArrangedSubview(strokeButton)
    colors.addArrangedSubview(fillButton)
    colors.addArrangedSubview(divider(vertical: true))
    let palette: [UIColor] = [
      .black, .clear, UIColor(red: 0.6, green: 0.76, blue: 0.94, alpha: 1),
      UIColor(red: 0.1, green: 0.37, blue: 0.7, alpha: 1),
      UIColor(red: 0.15, green: 0.64, blue: 0.41, alpha: 1),
      UIColor(red: 0.97, green: 0.83, blue: 0.18, alpha: 1),
      UIColor(red: 0.96, green: 0.47, blue: 0, alpha: 1),
      UIColor(red: 0.64, green: 0.12, blue: 0.2, alpha: 1), .white,
    ]
    for (index, color) in palette.enumerated() {
      let button = UIButton(type: .system)
      button.backgroundColor = color
      button.layer.cornerRadius = 3
      button.layer.borderWidth = 1
      button.layer.borderColor = UIColor.separator.cgColor
      if color == .clear {
        button.setImage(UIImage(systemName: "square.dashed"), for: .normal)
        button.tintColor = .secondaryLabel
      }
      button.widthAnchor.constraint(equalToConstant: 28).isActive = true
      button.heightAnchor.constraint(equalToConstant: 34).isActive = true
      button.accessibilityLabel = "Color \(index+1)"
      button.addAction(
        UIAction { [weak self] _ in self?.setActiveColor(color) }, for: .touchUpInside)
      colors.addArrangedSubview(button)
    }
    colors.addArrangedSubview(
      control("Custom color", "preferences-color-symbolic") { [weak editor] in
        guard let editor else { return }
        let picker = UIColorPickerViewController()
        picker.selectedColor =
          editor.workbench.editingFill ? editor.canvas.fillColor : editor.canvas.inkColor
        picker.delegate = editor
        editor.present(picker, animated: true)
      })
  }
  func setActiveColor(_ color: UIColor) {
    if editingFill {
      editor.canvas.fillColor = color
      editor.canvas.fillShape = color.cgColor.alpha > 0
    } else {
      editor.canvas.inkColor = color
      editor.applyInlineAttribute(.foregroundColor, value: color)
    }
    refresh()
  }
}

extension EditorController {
  @objc func renameFromHeader() { rename() }
}

// Only observes direct touches on workbench controls. UIKit retains ownership of
// the cancelled contact until lift, even if the Pencil lifts before the palm.
final class ToolbarPalmGuard: UIGestureRecognizer, UIGestureRecognizerDelegate {
  weak var canvas: CanvasView?
  private var pencilDown = false
  private var lastLift = -Double.infinity
  private var pendingContacts = Set<UITouch>()

  init() {
    super.init(target: nil, action: nil)
    allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
    delegate = self
  }

  func pencilContact(down: Bool, at time: TimeInterval) {
    pencilDown = down
    if down {
      if !pendingContacts.isEmpty && state == .possible { state = .began }
    } else {
      lastLift = time
    }
  }

  func protectsControls(at time: TimeInterval) -> Bool {
    pencilDown || time - lastLift < 0.4
  }

  func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch)
    -> Bool
  {
    guard let target = touch.view, let canvas else { return false }
    return !target.isDescendant(of: canvas)
  }

  override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
    pendingContacts.formUnion(touches)
    if state == .possible && touches.contains(where: { protectsControls(at: $0.timestamp) }) {
      state = .began
    }
  }

  override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
    pendingContacts.subtract(touches)
    if pendingContacts.isEmpty { state = state == .possible ? .failed : .ended }
  }

  override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
    pendingContacts.subtract(touches)
    if pendingContacts.isEmpty { state = state == .possible ? .failed : .cancelled }
  }

  override func reset() {
    super.reset()
    pendingContacts.removeAll()
  }
}
