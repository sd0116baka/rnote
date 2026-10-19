import AVFoundation
import XCTest

@testable import RnotePad

final class PencilTests: XCTestCase {
  func testBundledUpstreamSoundsDecode() throws {
    for name in ["brush"] + (0..<15).map({ String(format: "marker_%02d", $0) }) {
      let url = try XCTUnwrap(PenAudioPlayer.resourceURL(name), name)
      let audio = try AVAudioFile(forReading: url)
      XCTAssertGreaterThan(audio.length, 0, name)
      XCTAssertGreaterThan(audio.processingFormat.sampleRate, 0, name)
    }
  }
  @MainActor func testAudioStopsOnIdleAndInterruption() async throws {
    let enabled = PencilPreferences.soundEnabled
    defer { PencilPreferences.soundEnabled = enabled }
    let audio = PenAudioPlayer()
    PencilPreferences.soundEnabled = false
    audio.moved(marker: false)
    XCTAssertNil(audio.activeSample)
    PencilPreferences.soundEnabled = true
    audio.moved(marker: false)
    XCTAssertEqual(audio.activeSample, "brush")
    try await Task.sleep(nanoseconds: 300_000_000)
    XCTAssertNil(audio.activeSample)
    audio.moved(marker: true)
    XCTAssertTrue(audio.activeSample?.hasPrefix("marker_") == true)
    NotificationCenter.default.post(name: AVAudioSession.interruptionNotification, object: nil)
    XCTAssertNil(audio.activeSample)
    audio.moved(marker: false)
    audio.stop()
    XCTAssertNil(audio.activeSample)
  }
}
