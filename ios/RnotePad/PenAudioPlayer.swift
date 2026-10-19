import AVFoundation
import UIKit

/// Plays upstream Rnote samples only while an ink stroke is moving.
final class PenAudioPlayer {
  private var players: [String: AVAudioPlayer] = [:]
  private var current: AVAudioPlayer?
  private var idleTimer: Timer?
  private var observers: [NSObjectProtocol] = []
  private(set) var activeSample: String?
  init() {
    for name in [
      UIApplication.willResignActiveNotification, AVAudioSession.interruptionNotification,
      AVAudioSession.routeChangeNotification,
    ] {
      observers.append(
        NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) {
          [weak self] _ in self?.stop()
        })
    }
  }
  deinit {
    idleTimer?.invalidate()
    current?.stop()
    for observer in observers { NotificationCenter.default.removeObserver(observer) }
  }
  static func resourceURL(_ name: String) -> URL? {
    Bundle.main.url(forResource: name, withExtension: "wav")
  }
  func moved(marker: Bool) {
    guard PencilPreferences.soundEnabled, UIApplication.shared.applicationState == .active else {
      stop()
      return
    }
    if current == nil {
      let name = marker ? String(format: "marker_%02d", Int.random(in: 0..<15)) : "brush"
      do {
        // Ambient respects Silent Mode and mixes with the user's music.
        let session = AVAudioSession.sharedInstance()
        if session.category != .ambient { try session.setCategory(.ambient, mode: .default) }
        try session.setActive(true)
        guard let url = Self.resourceURL(name) else { return }
        let player: AVAudioPlayer
        if let cached = players[name] {
          player = cached
        } else {
          player = try AVAudioPlayer(contentsOf: url)
          player.numberOfLoops = -1
          player.prepareToPlay()
          players[name] = player
        }
        player.currentTime = marker ? 0 : [0, 0.91, 4.129, 6, 8.56].randomElement()!
        player.volume = PencilPreferences.volume
        guard player.play() else { return }
        current = player
        activeSample = name
      } catch {
        stop()
        return
      }
    }
    current?.volume = PencilPreferences.volume
    idleTimer?.invalidate()
    idleTimer = Timer.scheduledTimer(withTimeInterval: 0.12, repeats: false) { [weak self] _ in
      self?.stop()
    }
  }
  func stop() {
    idleTimer?.invalidate()
    idleTimer = nil
    current?.stop()
    current = nil
    activeSample = nil
  }
}
