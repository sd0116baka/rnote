import UIKit

enum PencilPreferences {
  static var soundEnabled: Bool {
    get { UserDefaults.standard.bool(forKey: "pencil.soundEnabled") }
    set { UserDefaults.standard.set(newValue, forKey: "pencil.soundEnabled") }
  }
  static var volume: Float {
    get { (UserDefaults.standard.object(forKey: "pencil.volume") as? NSNumber)?.floatValue ?? 0.5 }
    set { UserDefaults.standard.set(max(0, min(1, newValue)), forKey: "pencil.volume") }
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
