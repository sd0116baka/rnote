import UIKit

extension RnoteWorkbench {
  func choose(
    _ title: String, _ values: [(String, String)], current: String,
    changed: @escaping (String) -> Void
  ) -> UIMenu {
    UIMenu(
      title: title,
      children: values.map { label, value in
        UIAction(title: label, state: value == current ? .on : .off) { [weak self] _ in
          changed(value)
          self?.rebuildInspector()
          self?.refresh()
          self?.rememberControlPreferences()
        }
      })
  }
  func menuControl(_ title: String, _ icon: String, _ menu: UIMenu) -> UIButton {
    let b = control(title, icon) {}
    b.menu = menu
    b.showsMenuAsPrimaryAction = true
    return b
  }
  func rebuildInspector() {
    guard editor.workbench != nil else { return }
    clear(rail)
    widthValue = nil
    let canvas = editor.canvas
    switch canvas.tool {
    case .pen, .marker:
      let icon =
        brush == "marker"
        ? "pen-brush-style-marker-symbolic"
        : brush == "textured"
          ? "pen-brush-style-textured-symbolic" : "pen-brush-style-solid-symbolic"
      rail.addArrangedSubview(
        menuControl(
          "Brush Style", icon,
          choose(
            "Brush Styles", [("Marker", "marker"), ("Solid", "smooth"), ("Textured", "textured")],
            current: brush
          ) { [weak self] in self?.setBrush($0) }))
      rail.addArrangedSubview(
        menuControl(
          "Brush Configuration", "settings-symbolic",
          UIMenu(
            title: "Brush Configuration",
            children: [
              choose(
                "Path Modelling", [("Simple", "0"), ("Curved", "1"), ("Modeled", "2")],
                current: String(canvas.pathMode)
              ) { canvas.pathMode = Int($0) ?? 2 },
              choose(
                "Pressure Curve",
                [
                  ("Constant", "const"), ("Linear", "linear"), ("Square Root", "sqrt"),
                  ("Cubic Root", "cbrt"), ("Quadratic", "pow2"), ("Cubic", "pow3"),
                ], current: canvas.pressureCurve
              ) { canvas.pressureCurve = $0 },
              choose(
                "Texture Density", [("Light", "2"), ("Normal", "5"), ("Dense", "12")],
                current: String(Int(canvas.textureDensity))
              ) { canvas.textureDensity = Double($0) ?? 5 },
            ])))
      rail.addArrangedSubview(divider())
      addWidthControls()
    case .shape:
      let name = Self.shapes.first { $0.1 == canvas.shape }?.2 ?? "shapebuilder-line-symbolic"
      rail.addArrangedSubview(
        menuControl(
          "Shape Builders", name,
          choose("Shape Builders", Self.shapes.map { ($0.0, $0.1) }, current: canvas.shape) {
            canvas.cancelConstruction()
            canvas.shape = $0
          }))
      rail.addArrangedSubview(
        menuControl(
          "Shape Configuration", "settings-symbolic",
          UIMenu(
            title: "Shape Configuration",
            children: [
              choose(
                "Shaper Style", [("Smooth", "smooth"), ("Rough", "rough")],
                current: canvas.shapeStyle
              ) { [weak self] in self?.setShapeStyle($0) },
              choose(
                "Line Cap", [("Straight", "straight"), ("Rounded", "rounded")],
                current: canvas.lineCap
              ) {
                canvas.lineCap = $0
                if $0 == "straight" && canvas.lineStyle == "dotted" { canvas.lineStyle = "solid" }
              },
              choose(
                "Line Style",
                [
                  ("Solid", "solid"), ("Dashed Narrow", "dashed_narrow"),
                  ("Dashed Equidistant", "dashed_equidistant"), ("Dashed Wide", "dashed_wide"),
                  ("Dotted", "dotted"),
                ], current: canvas.lineStyle
              ) {
                canvas.lineStyle = $0
                if $0 == "dotted" { canvas.lineCap = "rounded" }
              },
              choose(
                "Fill Style",
                [
                  ("Solid", "solid"), ("Hachure", "hachure"), ("Crosshatch", "crosshatch"),
                  ("Dots", "dots"), ("Zig Zag", "zig_zag"),
                ], current: canvas.roughFill
              ) { canvas.roughFill = $0 },
              choose(
                "Constraints",
                [
                  ("Disabled", "none"), ("1:1", "one_to_one"), ("3:2", "three_to_two"),
                  ("Golden Ratio", "golden"),
                ], current: canvas.shapeConstraint
              ) { canvas.shapeConstraint = $0 },
            ])))
      if let button = rail.arrangedSubviews.last as? UIButton, let menu = button.menu {
        button.menu = menu.replacingChildren(
          menu.children.filter { item in
            if ["Line Cap", "Line Style"].contains(item.title) {
              return canvas.shapeStyle == "smooth"
            }
            if item.title == "Fill Style" { return canvas.shapeStyle == "rough" }
            return true
          })
      }
      rail.addArrangedSubview(divider())
      addWidthControls()
      if ["grid", "foci_ellipse", "quadbez", "cubbez", "polyline", "polygon"].contains(canvas.shape)
      {
        rail.addArrangedSubview(divider())
        rail.addArrangedSubview(
          control("Finish Shape", "checkmark") { canvas.finishConstruction() })
        rail.addArrangedSubview(control("Cancel Shape", "xmark") { canvas.cancelConstruction() })
      }
    case .eraser:
      for (label, mode, icon) in [
        ("Trash Strokes", false, "pen-eraser-trash-colliding-strokes-symbolic"),
        ("Split Strokes", true, "pen-eraser-split-colliding-strokes-symbolic"),
      ] {
        let b = control(label, icon) { [weak self] in
          canvas.splitEraser = mode
          self?.rebuildInspector()
        }
        b.backgroundColor =
          canvas.splitEraser == mode ? UIColor.systemBlue.withAlphaComponent(0.2) : .clear
        rail.addArrangedSubview(b)
      }
      rail.addArrangedSubview(divider())
      addWidthControls()
    case .select:
      for (label, mode, icon) in [
        ("Select With a Polygon", "polygon", "pen-selector-polygon-symbolic"),
        ("Select With a Rectangle", "rectangle", "pen-selector-rectangle-symbolic"),
        ("Select One by One", "single", "pen-selector-single-symbolic"),
        ("Select Intersecting Path", "intersect", "pen-selector-intersectingpath-symbolic"),
      ] {
        let b = control(label, icon) { [weak self] in
          canvas.selectorMode = mode
          canvas.lasso = mode == "polygon"
          self?.rebuildInspector()
        }
        b.backgroundColor =
          canvas.selectorMode == mode ? UIColor.systemBlue.withAlphaComponent(0.2) : .clear
        rail.addArrangedSubview(b)
      }
      rail.addArrangedSubview(divider())
      let lock = control("Lock Aspect Ratio", "selection-resize-lock-aspectratio-symbolic") {
        [weak self] in
        canvas.aspectLocked.toggle()
        self?.rebuildInspector()
      }
      lock.backgroundColor =
        canvas.aspectLocked ? UIColor.systemBlue.withAlphaComponent(0.2) : .clear
      rail.addArrangedSubview(lock)
      rail.addArrangedSubview(divider())
      for (label, icon, action) in [
        (
          "Select All Strokes", "selection-select-all-symbolic",
          {
            canvas.selected = Set(canvas.document.elements.map(\.id))
            canvas.setNeedsDisplay()
            canvas.onStatus?()
          }
        ),
        (
          "Deselect All Strokes", "selection-deselect-all-symbolic",
          {
            canvas.selected = []
            canvas.setNeedsDisplay()
            canvas.onStatus?()
          }
        ),
        (
          "Invert Color Brightness", "selection-invert-color-symbolic",
          { canvas.invertSelectionColors() }
        ), ("Duplicate", "selection-duplicate-symbolic", { canvas.duplicateSelection() }),
        ("Delete", "selection-trash-symbolic", { canvas.deleteSelection() }),
      ] { rail.addArrangedSubview(control(label, icon, action: action)) }
    case .text:
      rail.addArrangedSubview(
        control("Font Chooser", "pen-typewriter-fontchooser-symbolic") { [weak editor] in
          editor?.chooseFont()
        })
      addWidthControls(text: true)
      rail.addArrangedSubview(divider())
      for (label, icon, trait) in [
        ("Bold", "text-bold-symbolic", UIFontDescriptor.SymbolicTraits.traitBold),
        ("Italic", "text-italic-symbolic", .traitItalic),
      ] {
        rail.addArrangedSubview(
          control(label, icon) { [weak editor] in editor?.toggleInlineTrait(trait) })
      }
      rail.addArrangedSubview(
        control("Underline", "text-underline-symbolic") { [weak editor] in
          editor?.toggleInlineDecoration(.underlineStyle)
        })
      rail.addArrangedSubview(
        control("Strikethrough", "text-strikethrough-symbolic") { [weak editor] in
          editor?.toggleInlineDecoration(.strikethroughStyle)
        })
      rail.addArrangedSubview(divider())
      for (label, value, icon) in [
        ("Align Left", "start", "text-align-start-symbolic"),
        ("Align Center", "center", "text-align-center-symbolic"),
        ("Align Right", "end", "text-align-end-symbolic"),
        ("Fill", "fill", "text-align-fill-symbolic"),
      ] {
        rail.addArrangedSubview(
          control(label, icon) { [weak editor] in
            canvas.textAlignment = value
            editor?.setInlineAlignment()
          })
      }
    case .hand:
      for (label, value, icon) in [
        ("Insert Vertical Space", "vertical", "pen-tools-verticalspacetool-symbolic"),
        ("Move View", "move", "pen-tools-offsetcameratool-symbolic"),
        ("Zoom In/Out", "zoom", "pen-tools-zoomtool-symbolic"),
        ("Laser", "laser", "pen-tools-laser-symbolic"),
      ] {
        let b = control(label, icon) { [weak self] in
          canvas.toolsMode = value
          canvas.updateGestures()
          self?.rebuildInspector()
        }
        b.backgroundColor =
          canvas.toolsMode == value ? UIColor.systemBlue.withAlphaComponent(0.2) : .clear
        rail.addArrangedSubview(b)
      }
    }
    setNeedsLayout()
  }
  func addWidthControls(text: Bool = false) {
    func current() -> Double { text ? editor.canvas.textSize : editor.canvas.inkWidth }
    func change(_ value: Double) {
      if text {
        editor.canvas.textSize = max(1, min(512, value))
        editor.setInlineFont()
      } else {
        editor.canvas.inkWidth = max(0.1, min(500, value))
        widths[widthKey()] = editor.canvas.inkWidth
      }
      refresh()
      rememberControlPreferences()
    }
    rail.addArrangedSubview(
      control(text ? "Increase Font Size" : "Increase Stroke Size", "plus") {
        change(current() + (text ? 1 : 0.1))
      })
    let value = UIButton(type: .system)
    value.setTitle(String(format: "%.1f", current()), for: .normal)
    value.tintColor = .label
    value.titleLabel?.font = .monospacedSystemFont(ofSize: 13, weight: .regular)
    value.heightAnchor.constraint(equalToConstant: 32).isActive = true
    value.widthAnchor.constraint(equalToConstant: 50).isActive = true
    value.accessibilityIdentifier = text ? "Edit Font Size" : "Edit Stroke Size"
    value.addAction(
      UIAction { [weak editor] _ in
        let alert = UIAlertController(
          title: text ? "Font Size" : "Stroke Size", message: nil, preferredStyle: .alert)
        alert.addTextField {
          $0.text = String(format: "%.1f", current())
          $0.keyboardType = .decimalPad
        }
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        alert.addAction(
          UIAlertAction(title: "Apply", style: .default) { _ in
            if let string = alert.textFields?.first?.text, let number = Double(string) {
              change(number)
            }
          })
        editor?.present(alert, animated: true)
      }, for: .touchUpInside)
    rail.addArrangedSubview(value)
    widthValue = value
    rail.addArrangedSubview(
      control(text ? "Decrease Font Size" : "Decrease Stroke Size", "minus") {
        change(current() - (text ? 1 : 0.1))
      })
    if !text {
      for (i, width) in [2.0, 8, 16].enumerated() {
        let b = control("Stroke Preset \(i+1)", "circle.fill") { change(width) }
        b.setPreferredSymbolConfiguration(
          UIImage.SymbolConfiguration(pointSize: CGFloat(4 + i * 5)), forImageIn: .normal)
        rail.addArrangedSubview(b)
      }
    }
  }
  func canvasMenu() -> UIMenu {
    UIMenu(children: [
      UIAction(title: "Zoom In", image: UIImage(systemName: "plus.magnifyingglass")) {
        [weak editor] _ in editor?.canvas.zoomBy(1.2)
      },
      UIAction(title: "Zoom Out", image: UIImage(systemName: "minus.magnifyingglass")) {
        [weak editor] _ in editor?.canvas.zoomBy(1 / 1.2)
      },
      UIAction(title: "Reset Zoom (100%)") { [weak editor] _ in
        guard let c = editor?.canvas else { return }
        c.zoomBy(1 / c.zoom)
      }, UIAction(title: "Zoom to Page Width") { [weak editor] _ in editor?.canvas.fitPageWidth() },
      UIAction(title: "Fit Content") { [weak editor] _ in editor?.canvas.fitContent() },
    ])
  }
  func appMenu() -> UIMenu {
    UIMenu(children: [
      UIAction(title: "Notes", image: UIImage(systemName: "square.grid.2x2")) { [weak editor] _ in
        editor?.showNotes()
      },
      UIAction(title: "Open / Import", image: UIImage(systemName: "folder")) { [weak editor] _ in
        editor?.importFile()
      },
      UIAction(title: "Save", image: UIImage(systemName: "square.and.arrow.down")) {
        [weak editor] _ in editor?.save()
      },
      UIMenu(
        title: "Export",
        children: [("Rnote document", "rnote"), ("PDF", "pdf"), ("SVG", "svg"), ("PNG", "png")].map
        { title, format in UIAction(title: title) { [weak editor] _ in editor?.exportFile(format) }
        }),
      UIAction(title: "Copy Selection") { [weak editor] _ in editor?.copySelection() },
      UIAction(title: "Paste") { [weak editor] _ in editor?.pasteContent() },
      UIAction(title: "Settings", image: UIImage(systemName: "gearshape")) { [weak self] _ in
        guard let self else { return }
        self.sidebarSwitch.selectedSegmentIndex = 1
        self.sidebarVisible = true
        self.rebuildSidebar()
        self.setNeedsLayout()
      },
      UIAction(title: "Open Original Example") { [weak editor] _ in editor?.openExample() },
    ])
  }
  func sidebarRow(_ title: String, _ icon: String, action: @escaping () -> Void) -> UIButton {
    let b = UIButton(type: .system)
    var config = UIButton.Configuration.plain()
    config.title = title
    config.image = Self.image(icon)
    config.imagePadding = 12
    config.titleAlignment = .leading
    config.baseForegroundColor = .label
    b.configuration = config
    b.contentHorizontalAlignment = .leading
    b.heightAnchor.constraint(equalToConstant: 44).isActive = true
    b.accessibilityLabel = title
    b.addAction(UIAction { _ in action() }, for: .touchUpInside)
    return b
  }
  func rebuildSidebar() {
    clear(sidebarBody)
    if sidebarSwitch.selectedSegmentIndex == 0 {
      let folder = UILabel()
      folder.text = workspaceURL.lastPathComponent
      folder.font = .systemFont(ofSize: 14, weight: .semibold)
      folder.textAlignment = .center
      folder.heightAnchor.constraint(equalToConstant: 32).isActive = true
      sidebarBody.addArrangedSubview(folder)
      if workspaceURL != editor.libraryURL {
        sidebarBody.addArrangedSubview(
          sidebarRow("Parent Folder", "arrow.up") { [weak self] in
            self?.workspaceURL.deleteLastPathComponent()
            self?.rebuildSidebar()
          })
      }
      sidebarBody.addArrangedSubview(
        sidebarRow("Open / Import…", "folder") { [weak editor] in editor?.importFile() })
      sidebarBody.addArrangedSubview(
        sidebarRow("Original Rnote Example", "doc.richtext") { [weak self] in
          self?.sidebarVisible = false
          self?.setNeedsLayout()
          self?.editor.openExample()
        })
      let files =
        ((try? FileManager.default.contentsOfDirectory(
          at: workspaceURL, includingPropertiesForKeys: [.isDirectoryKey],
          options: .skipsHiddenFiles)) ?? []).sorted {
          $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending
        }
      for url in files {
        let directory = (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) ?? false
        let row = sidebarRow(url.lastPathComponent, directory ? "folder" : "doc") { [weak self] in
          guard let self else { return }
          if directory {
            self.workspaceURL = url
            self.rebuildSidebar()
          } else {
            self.sidebarVisible = false
            self.setNeedsLayout()
            if url.pathExtension == "rnote" {
              self.editor.openDocument(url)
            } else {
              self.editor.importURL(url)
            }
          }
        }
        if url == editor.document.fileURL {
          row.backgroundColor = UIColor.systemBlue.withAlphaComponent(0.2)
          row.layer.cornerRadius = 6
        }
        sidebarBody.addArrangedSubview(row)
      }
    } else {
      let heading = UILabel()
      heading.text = "Settings"
      heading.font = .systemFont(ofSize: 20, weight: .bold)
      heading.heightAnchor.constraint(equalToConstant: 42).isActive = true
      sidebarBody.addArrangedSubview(heading)
      addPencilSettings()
      for element in editor.paperMenu().children {
        if let menu = element as? UIMenu {
          let row = sidebarRow(menu.title, "gearshape") {}
          row.menu = menu
          row.showsMenuAsPrimaryAction = true
          sidebarBody.addArrangedSubview(row)
        }
      }
      sidebarBody.addArrangedSubview(
        sidebarRow(
          editor.canvas.pencilOnly ? "Finger: Pan · Pencil: Draw" : "Finger & Pencil: Draw",
          "pencil.tip"
        ) { [weak self] in
          self?.editor.canvas.pencilOnly.toggle()
          self?.rememberControlPreferences()
          self?.rebuildSidebar()
        })

    }
    setNeedsLayout()
  }
}
