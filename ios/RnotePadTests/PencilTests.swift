import AVFoundation
import XCTest

@testable import RnotePad

final class PencilTests: XCTestCase {
  func testIndependentGestureMappingsPersistAndHandleUnknownValues() throws {
    let name = "PencilTests.\(UUID().uuidString)"
    let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
    defer { defaults.removePersistentDomain(forName: name) }
    XCTAssertEqual(PencilPreferences.action(for: .doubleTap, defaults: defaults), .eraser)
    XCTAssertEqual(PencilPreferences.action(for: .squeeze, defaults: defaults), .selection)
    PencilPreferences.set(.pan, for: .doubleTap, defaults: defaults)
    PencilPreferences.set(.undo, for: .squeeze, defaults: defaults)
    let reopened = try XCTUnwrap(UserDefaults(suiteName: name))
    XCTAssertEqual(PencilPreferences.action(for: .doubleTap, defaults: reopened), .pan)
    XCTAssertEqual(PencilPreferences.action(for: .squeeze, defaults: reopened), .undo)
    defaults.set("removedAction", forKey: "pencil.doubleTap")
    XCTAssertEqual(PencilPreferences.action(for: .doubleTap, defaults: defaults), .eraser)
  }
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
  @MainActor func testPencilActionsReturnToPriorToolAndChangeHistory() {
    let editor = EditorController()
    editor.loadViewIfNeeded()
    editor.document = NoteDocument()
    editor.bindDocument()
    editor.workbench.selectTool(.shape)
    editor.performPencilAction(.eraser)
    XCTAssertEqual(editor.canvas.tool, .eraser)
    editor.performPencilAction(.eraser)
    XCTAssertEqual(editor.canvas.tool, .shape)
    editor.performPencilAction(.selection)
    XCTAssertEqual(editor.canvas.tool, .select)
    editor.performPencilAction(.pan)
    XCTAssertEqual(editor.canvas.tool, .hand)
    XCTAssertEqual(editor.canvas.toolsMode, "move")
    editor.performPencilAction(.previous)
    XCTAssertEqual(editor.canvas.tool, .select)
    editor.performPencilAction(.none)
    XCTAssertEqual(editor.canvas.tool, .select)
    editor.document.add(
      NoteDocument.shape("line", start: .zero, end: CGPoint(x: 50, y: 50), color: .black, width: 2))
    editor.performPencilAction(.undo)
    XCTAssertTrue(editor.document.elements.isEmpty)
    editor.performPencilAction(.redo)
    XCTAssertEqual(editor.document.elements.count, 1)
  }
}
