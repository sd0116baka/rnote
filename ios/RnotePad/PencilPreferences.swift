import UIKit

enum PencilGesture: String, CaseIterable {
  case doubleTap, squeeze
  var title: String { self == .doubleTap ? "Pencil Double Tap" : "Pencil Squeeze" }
}
enum PencilAction: String, CaseIterable {
  case none, eraser, previous, selection, pan, undo, redo, colors
  var title: String {
    switch self {
    case .none: return "No Action"
    case .eraser: return "Toggle Eraser"
    case .previous: return "Previous Tool"
    case .selection: return "Selection"
    case .pan: return "Pan Canvas"
    case .undo: return "Undo"
    case .redo: return "Redo"
    case .colors: return "Color Palette"
    }
  }
}
enum PencilPreferences {
  static func action(for gesture: PencilGesture, defaults: UserDefaults = .standard) -> PencilAction
  {
    PencilAction(rawValue: defaults.string(forKey: "pencil.\(gesture.rawValue)") ?? "")
      ?? (gesture == .doubleTap ? .eraser : .selection)
  }
  static func set(
    _ action: PencilAction, for gesture: PencilGesture, defaults: UserDefaults = .standard
  ) {
    defaults.set(action.rawValue, forKey: "pencil.\(gesture.rawValue)")
  }
  static var soundEnabled: Bool {
    get { UserDefaults.standard.bool(forKey: "pencil.soundEnabled") }
    set { UserDefaults.standard.set(newValue, forKey: "pencil.soundEnabled") }
  }
  static var volume: Float {
    get { (UserDefaults.standard.object(forKey: "pencil.volume") as? NSNumber)?.floatValue ?? 0.5 }
    set { UserDefaults.standard.set(max(0, min(1, newValue)), forKey: "pencil.volume") }
  }
}
extension EditorController {
  func performPencilAction(_ action: PencilAction) {
    switch action {
    case .none: break
    case .eraser:
      workbench.selectTool(canvas.tool == .eraser ? canvas.previousTool : .eraser)
    case .previous: workbench.selectTool(canvas.previousTool)
    case .selection: workbench.selectTool(.select)
    case .pan:
      canvas.toolsMode = "move"
      workbench.selectTool(.hand)
    case .undo:
      canvas.cancelStroke()
      keyUndo()
    case .redo:
      canvas.cancelStroke()
      keyRedo()
    case .colors:
      finishInlineText()
      canvas.cancelStroke()
      workbench.editingFill = false
      workbench.focusMode = false
      workbench.setNeedsLayout()
      let picker = UIColorPickerViewController()
      picker.selectedColor = canvas.inkColor
      picker.supportsAlpha = true
      picker.delegate = self
      if presentedViewController == nil { present(picker, animated: true) }
    }
  }
}
extension RnoteWorkbench {
  func addPencilSettings() {
    let audio = sidebarRow(
      "Pen Sounds: \(PencilPreferences.soundEnabled ? "On" : "Off")", "speaker.wave.2"
    ) { [weak self] in
      PencilPreferences.soundEnabled.toggle()
      self?.editor.canvas.penAudio.stop()
      self?.rebuildSidebar()
    }
    audio.accessibilityIdentifier = "penSounds"
    sidebarBody.addArrangedSubview(audio)
    let volume = sidebarRow(
      "Sound Volume: \(Int(PencilPreferences.volume * 100))%", "speaker.wave.1"
    ) {}
    volume.menu = UIMenu(
      children: [25, 50, 75, 100].map { level in
        UIAction(
          title: "\(level)%", state: Int(PencilPreferences.volume * 100) == level ? .on : .off
        ) { [weak self] _ in
          PencilPreferences.volume = Float(level) / 100
          self?.rebuildSidebar()
        }
      })
    volume.showsMenuAsPrimaryAction = true
    sidebarBody.addArrangedSubview(volume)
    for gesture in PencilGesture.allCases {
      let row = sidebarRow(
        "\(gesture.title): \(PencilPreferences.action(for: gesture).title)", "applepencil"
      ) {}
      row.accessibilityIdentifier = "pencil-\(gesture.rawValue)"
      row.menu = UIMenu(
        children: PencilAction.allCases.map { action in
          UIAction(
            title: action.title,
            state: PencilPreferences.action(for: gesture) == action ? .on : .off
          ) { [weak self] _ in
            PencilPreferences.set(action, for: gesture)
            self?.rebuildSidebar()
          }
        })
      row.showsMenuAsPrimaryAction = true
      sidebarBody.addArrangedSubview(row)
    }
    let detail = UILabel()
    detail.text =
      "Gestures require a compatible Apple Pencil. Squeeze requires Pencil Pro and iPadOS 17.5+. Other pen buttons depend on iPadOS event support."
    detail.numberOfLines = 0
    detail.font = .preferredFont(forTextStyle: .footnote)
    detail.textColor = .secondaryLabel
    sidebarBody.addArrangedSubview(detail)
    sidebarBody.addArrangedSubview(
      sidebarRow("Sound Credits", "info.circle") { [weak self] in
        let alert = UIAlertController(
          title: "Sound Credits",
          message:
            "Pencil: “Pencil, Writing, Close, A” by InspectorJ (freesound.org/s/398271/), CC BY 3.0 (creativecommons.org/licenses/by/3.0/). Uses the brush.wav excerpt distributed with Rnote; unchanged. Marker samples: CC0 1.0. Playback loops and varies the starting position.",
          preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        self?.editor.present(alert, animated: true)
      })
  }
}
