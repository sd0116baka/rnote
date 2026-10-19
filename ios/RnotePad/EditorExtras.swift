import UIKit

extension EditorController {
  func paperMenu() -> UIMenu {
    let patterns = UIMenu(
      title: "Paper pattern",
      children: [("Dots", "dots"), ("Grid", "grid"), ("Ruled", "lines"), ("Plain", "none")].map {
        name, value in
        UIAction(title: name) { [weak self] _ in
          guard let self else { return }
          self.document.checkpoint()
          var bg = self.document.background
          bg["pattern"] = value
          self.document.background = bg
          self.document.notify()
        }
      })
    let layouts = UIMenu(
      title: "Canvas layout",
      children: [
        ("Infinite canvas", "infinite"), ("Vertical pages", "continuous_vertical"),
        ("Single page", "fixed_size"),
      ].map { name, value in
        UIAction(title: name) { [weak self] _ in
          guard let self else { return }
          self.document.checkpoint()
          var config = self.document.config
          config["layout"] = value
          self.document.config = config
          self.document.notify()
          self.canvas.fitContent()
        }
      })
    let sizes = UIMenu(
      title: "Page size",
      children: [("A4", 794.0, 1123.0), ("US Letter", 816.0, 1056.0), ("Square", 900.0, 900.0)].map
      { name, w, h in
        UIAction(title: name) { [weak self] _ in
          guard let self else { return }
          self.document.checkpoint()
          var config = self.document.config
          config["format"] = ["width": w, "height": h, "dpi": 96, "orientation": "portrait"]
          self.document.config = config
          self.document.notify()
        }
      })
    let colors = UIMenu(
      title: "Paper color",
      children: [
        ("White", UIColor.white), ("Warm", UIColor(red: 1, green: 0.98, blue: 0.92, alpha: 1)),
        ("Blue", UIColor(red: 0.91, green: 0.96, blue: 1, alpha: 1)),
      ].map { name, color in
        UIAction(title: name) { [weak self] _ in
          guard let self else { return }
          self.document.checkpoint()
          var bg = self.document.background
          bg["color"] = colorJSON(color)
          self.document.background = bg
          self.document.notify()
        }
      })
    return UIMenu(children: [
      patterns, layouts, sizes, colors,
      UIAction(
        title: "Toggle Finger Pan / Finger Drawing", image: UIImage(systemName: "applepencil")
      ) {
        [weak self] _ in
        guard let self else { return }
        self.canvas.pencilOnly.toggle()
        self.workbench.rememberControlPreferences()
        self.workbench.rebuildSidebar()
        self.refresh()
      },
    ])
  }
  func copySelection() {
    let elements = document.elements.filter { canvas.selected.contains($0.id) }.map {
      ["raw": $0.raw, "layer": $0.layer] as JSON
    }
    guard !elements.isEmpty, let data = try? JSONSerialization.data(withJSONObject: elements) else {
      return
    }
    UIPasteboard.general.setData(data, forPasteboardType: "org.rnote.selection")
  }
  func pasteContent() {
    do {
      if let data = UIPasteboard.general.data(forPasteboardType: "org.rnote.selection"),
        let values = try JSONSerialization.jsonObject(with: data) as? [JSON]
      {
        let pasted = values.compactMap { value -> Element? in
          guard let raw = value["raw"] as? JSON else { return nil }
          return Element(raw: raw, layer: value["layer"] ?? ["user_layer": 0])
        }
        guard !pasted.isEmpty else { return }
        let bounds = pasted.reduce(CGRect.null) { $0.union($1.bounds) }
        let center = canvas.visibleWorld
        let transform = CGAffineTransform(
          translationX: center.midX - bounds.midX, y: center.midY - bounds.midY)
        for e in pasted { e.apply(transform) }
        document.checkpoint()
        document.elements.append(contentsOf: pasted)
        canvas.tool = .select
        canvas.selected = Set(pasted.map(\.id))
        document.notify()
        refreshProperties()
      } else if let image = UIPasteboard.general.image {
        document.add(try Element.bitmap(image, at: canvas.world(CGPoint(x: 80, y: 80)), width: 600))
      } else if let text = UIPasteboard.general.string {
        document.add(
          NoteDocument.text(
            text, at: canvas.world(CGPoint(x: 80, y: 80)), color: canvas.inkColor,
            size: canvas.textSize))
      }
    } catch { showError(error) }
  }
  func orderSelection(front: Bool) {
    guard !canvas.selected.isEmpty else { return }
    document.checkpoint()
    let selected = document.elements.filter { canvas.selected.contains($0.id) }
    document.elements.removeAll { canvas.selected.contains($0.id) }
    for e in selected { e.layer = ["user_layer": 0] }
    if front {
      document.elements.append(contentsOf: selected)
    } else {
      document.elements.insert(contentsOf: selected, at: 0)
    }
    document.notify()
  }
}
