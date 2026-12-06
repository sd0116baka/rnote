import UIKit

extension RnoteWorkbench {
  func setShapeStyle(_ value: String) {
    widths[widthKey()] = editor.canvas.inkWidth
    editor.canvas.shapeStyle = value
    editor.canvas.inkWidth = widths[widthKey()] ?? (value == "rough" ? 2.4 : 2)
    rebuildInspector()
    refresh()
    rememberControlPreferences()
  }
  func rememberControlPreferences() {
    guard !ProcessInfo.processInfo.arguments.contains("--uitesting") else { return }
    let c = editor.canvas
    let value: JSON = [
      "brush": brush, "widths": widths, "shape": c.shape, "shapeStyle": c.shapeStyle,
      "pathMode": c.pathMode, "pressure": c.pressureCurve, "stroke": colorJSON(c.inkColor),
      "fill": colorJSON(c.fillColor), "textSize": c.textSize, "font": c.textFamily,
      "selector": c.selectorMode, "aspectLocked": c.aspectLocked, "pencilOnly": c.pencilOnly,
      "inputModeVersion": 1,
    ]
    UserDefaults.standard.set(value, forKey: "rnote.control-preferences")
  }
  func restoreControlPreferences() {
    guard !ProcessInfo.processInfo.arguments.contains("--uitesting"),
      let value = UserDefaults.standard.dictionary(forKey: "rnote.control-preferences")
    else { return }
    let c = editor.canvas
    brush = value["brush"] as? String ?? "smooth"
    widths = value["widths"] as? [String: Double] ?? widths
    c.shape = value["shape"] as? String ?? "line"
    c.shapeStyle = value["shapeStyle"] as? String ?? "smooth"
    c.pathMode = Int(number(value["pathMode"], 2))
    c.pressureCurve = value["pressure"] as? String ?? "linear"
    c.inkColor = rgba(value["stroke"], fallback: .black)
    c.fillColor = rgba(value["fill"], fallback: .clear)
    c.fillShape = c.fillColor.cgColor.alpha > 0
    c.textSize = number(value["textSize"], 32)
    c.textFamily = value["font"] as? String ?? "serif"
    c.selectorMode = value["selector"] as? String ?? "rectangle"
    c.lasso = c.selectorMode == "polygon"
    c.aspectLocked = value["aspectLocked"] as? Bool ?? false
    // Migrate the old finger-drawing default once; retain later explicit choices.
    c.pencilOnly =
      value["inputModeVersion"] as? Int == 1
      ? (value["pencilOnly"] as? Bool ?? true) : true
    c.tool = brush == "marker" ? .marker : .pen
    c.brushStyle = brush == "textured" ? "textured" : "smooth"
    c.inkWidth = widths[brush] ?? 2
    rememberControlPreferences()
  }
  func showOverview() {
    editor.finishInlineText()
    overviewVisible = true
    sidebarVisible = false
    overview.accessibilityViewIsModal = true
    setNeedsLayout()
    overview.isHidden = false
    bringSubviewToFront(overview)
    rebuildOverview()
  }
  func hideOverview() {
    overviewVisible = false
    overview.isHidden = true
    setNeedsLayout()
  }
  func rebuildOverview() {
    for view in overview.subviews { view.removeFromSuperview() }
    let back = sidebarRow("Back", "chevron.left") { [weak self] in self?.hideOverview() }
    back.frame = CGRect(x: 12, y: 6, width: 110, height: 44)
    overview.addSubview(back)
    let title = UILabel()
    title.text = "Open Tabs"
    title.font = .systemFont(ofSize: 18, weight: .semibold)
    title.textAlignment = .center
    title.frame = CGRect(x: 130, y: 8, width: bounds.width - 260, height: 40)
    overview.addSubview(title)
    let add = control("New Tab in Overview", "tab-new-symbolic") { [weak self] in
      self?.editor.newDocument()
      self?.hideOverview()
    }
    add.frame = CGRect(x: bounds.width - 54, y: 9, width: 40, height: 38)
    overview.addSubview(add)
    let columns = bounds.width >= 900 ? 3 : 2
    let gap: CGFloat = 18
    let width = (bounds.width - gap * CGFloat(columns + 1)) / CGFloat(columns)
    for (index, note) in editor.openDocuments.enumerated() {
      let rect = CGRect(
        x: gap + CGFloat(index % columns) * (width + gap), y: 72 + CGFloat(index / columns) * 250,
        width: width, height: 230)
      let card = UIButton(type: .system)
      card.frame = rect
      card.layer.cornerRadius = 12
      card.layer.borderWidth = note === editor.document ? 2 : 1
      card.layer.borderColor =
        (note === editor.document ? UIColor.systemBlue : UIColor.separator).cgColor
      card.backgroundColor = .secondarySystemBackground
      card.accessibilityLabel = "Open tab \(index+1): \(note.title)"
      card.addAction(
        UIAction { [weak self] _ in
          self?.editor.switchDocument(note)
          self?.hideOverview()
        }, for: .touchUpInside)
      let image = UIImageView(image: Self.thumbnail(note, size: CGSize(width: width - 16, height: 180)))
      image.frame = CGRect(x: 8, y: 8, width: width - 16, height: 180)
      image.contentMode = .scaleAspectFit
      image.backgroundColor = .white
      image.isUserInteractionEnabled = false
      card.addSubview(image)
      let label = UILabel()
      label.text = note.title
      label.font = .systemFont(ofSize: 14, weight: .medium)
      label.frame = CGRect(x: 14, y: 190, width: width - 52, height: 30)
      card.addSubview(label)
      let close = UIButton(type: .system)
      close.setImage(UIImage(systemName: "xmark"), for: .normal)
      close.tintColor = .secondaryLabel
      close.frame = CGRect(x: width - 40, y: 190, width: 34, height: 30)
      close.accessibilityLabel = "Close overview tab \(index+1)"
      close.addAction(
        UIAction { [weak self] _ in
          self?.editor.closeDocument(note)
          self?.rebuildOverview()
        }, for: .touchUpInside)
      card.addSubview(close)
      overview.addSubview(card)
    }
    overview.contentSize = CGSize(
      width: bounds.width,
      height: 72 + CGFloat((editor.openDocuments.count + columns - 1) / columns) * 250)
  }
  nonisolated static func thumbnail(_ note: NoteDocument, size: CGSize) -> UIImage {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    return UIGraphicsImageRenderer(size: size, format: format).image { renderer in
      UIColor.white.setFill()
      renderer.fill(CGRect(origin: .zero, size: size))
      let bounds = note.elements.reduce(CGRect.null) { $0.union($1.bounds) }
      guard !bounds.isNull else { return }
      let scale = min(
        (size.width - 16) / max(bounds.width, 1), (size.height - 16) / max(bounds.height, 1))
      let c = renderer.cgContext
      c.translateBy(
        x: size.width / 2 - bounds.midX * scale, y: size.height / 2 - bounds.midY * scale)
      c.scaleBy(x: scale, y: scale)
      for element in note.elements { element.draw(c, vector: true) }
    }
  }
}
