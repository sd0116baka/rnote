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

extension PencilTests {
  @MainActor func testLiveBuilderPreservesPathAcrossCoalescedBatches() throws {
    let canvas = CanvasView(document: NoteDocument())
    canvas.frame = CGRect(x: 0,y: 0,width: 320,height: 320)
    var points: [InkPoint] = []
    for index in 0..<60 {
      let n = Double(index)
      let location = CGPoint(x: 4 + n * 2, y: 100 + sin(n / 4) * 15)
      points.append(InkPoint(p: location, pressure: 0.15 + Double(index % 11) / 15, time: n / 120))
    }
    for mode in 0...2 {
      canvas.pathMode = mode
      let stroke = try XCTUnwrap(LiveInk(first: points[0], canvas: canvas, seed: 5))
      for i in stride(from: 1, to: points.count, by: 7) {
        stroke.append(points[i..<min(i+7,points.count)], canvas: canvas)
      }
      let committed = try XCTUnwrap(stroke.finish()?.body["path"] as? JSON)
      let replay = try XCTUnwrap(NativeComposition.model(points, mode: mode))
      XCTAssertEqual(try JSONSerialization.data(withJSONObject: committed, options: .sortedKeys),
                     try JSONSerialization.data(withJSONObject: replay, options: .sortedKeys))
    }
  }
}

extension PencilTests {
  @MainActor func testLivePreviewContainsTheStrokeBeforeLiftAndClearsOnCancel() throws {
    let canvas = CanvasView(document: NoteDocument())
    canvas.frame = CGRect(x:0,y:0,width:220,height:160)
    canvas.offset = .zero
    canvas.inkColor = UIColor.red.withAlphaComponent(0.55)
    canvas.inkWidth = 8
    let samples = (0..<80).map { i -> InkPoint in
      let n = Double(i)
      return InkPoint(p: CGPoint(x:20+n*2,y:80+sin(n/12)*20), pressure:0.65,time:n/120)
    }
    var live: LiveInk? = try XCTUnwrap(LiveInk(first: samples[0], canvas: canvas, seed: 2))
    for start in stride(from:1,to:samples.count,by:4) {
      live?.append(samples[start..<min(start+4,samples.count)],canvas:canvas)
    }
    func coveredColumns() throws -> Set<Int> {
      let c = try XCTUnwrap(CGContext(data:nil,width:220,height:160,bitsPerComponent:8,bytesPerRow:880,
                                     space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue))
      c.setFillColor(UIColor.white.cgColor)
      c.fill(canvas.bounds)
      canvas.layer.render(in:c)
      let bytes = c.data!.assumingMemoryBound(to:UInt8.self)
      var columns = Set<Int>()
      for i in 0..<(220*160) where Int(bytes[i*4])-Int(bytes[i*4+1]) > 30 { columns.insert(i%220) }
      return columns
    }
    XCTAssertGreaterThan(try coveredColumns().count, 110)
    live = nil
    XCTAssertTrue(try coveredColumns().isEmpty)
    XCTAssertTrue(canvas.document.elements.isEmpty)
  }
}
