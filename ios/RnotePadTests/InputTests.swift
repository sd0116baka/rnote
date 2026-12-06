import UIKit
import XCTest

@testable import RnotePad

final class InputTests: XCTestCase {
  @MainActor func testToolbarProtectionCoversLongStrokesAndGapsBetweenStrokes() {
    let guardGesture = ToolbarPalmGuard()
    XCTAssertFalse(guardGesture.protectsControls(at: 1))
    guardGesture.pencilContact(down: true, at: 2)
    XCTAssertTrue(guardGesture.protectsControls(at: 20))
    guardGesture.pencilContact(down: false, at: 21)
    XCTAssertTrue(guardGesture.protectsControls(at: 21.2))
    XCTAssertFalse(guardGesture.protectsControls(at: 21.5))
  }

  @MainActor func testDefaultSeparatesFingerNavigationFromPencilDrawing() throws {
    let canvas = CanvasView(document: NoteDocument())
    for tool in Tool.allCases {
      canvas.tool = tool
      XCTAssertFalse(canvas.allowsDrawingInput(.direct), tool.rawValue)
      XCTAssertTrue(canvas.allowsDrawingInput(.pencil), tool.rawValue)
    }
    let pan = try XCTUnwrap(
      canvas.gestureRecognizers?.compactMap { $0 as? UIPanGestureRecognizer }.first)
    let pinch = try XCTUnwrap(
      canvas.gestureRecognizers?.compactMap { $0 as? UIPinchGestureRecognizer }.first)
    XCTAssertEqual(pan.minimumNumberOfTouches, 1)
    XCTAssertEqual(pan.allowedTouchTypes, [NSNumber(value: UITouch.TouchType.direct.rawValue)])
    XCTAssertEqual(pinch.allowedTouchTypes, pan.allowedTouchTypes)
    canvas.tool = .pen
    canvas.pencilOnly = false
    XCTAssertTrue(canvas.allowsDrawingInput(.direct))
    XCTAssertTrue(canvas.allowsDrawingInput(.pencil))
    XCTAssertEqual(pan.minimumNumberOfTouches, 2)
    canvas.pencilOnly = true
    XCTAssertEqual(pan.minimumNumberOfTouches, 1)
  }
  @MainActor func testPanMovesViewportWithoutChangingDocumentOrUndoHistory() {
    let document = NoteDocument()
    document.add(
      NoteDocument.shape(
        "rect", start: .zero, end: CGPoint(x: 100, y: 100), color: .black, width: 2))
    let canvas = CanvasView(document: document)
    canvas.offset = CGPoint(x: 50, y: 40)
    let originalBounds = document.elements[0].bounds
    let originalHistory = document.undoStates.count
    let pan = TestPan()
    pan.testState = .began
    canvas.panned(pan)
    pan.testState = .changed
    pan.testTranslation = CGPoint(x: 80, y: -30)
    canvas.panned(pan)
    XCTAssertEqual(canvas.offset, CGPoint(x: 130, y: 10))
    XCTAssertEqual(document.elements.count, 1)
    XCTAssertEqual(document.elements[0].bounds, originalBounds)
    XCTAssertEqual(document.undoStates.count, originalHistory)
  }
}

private final class TestPan: UIPanGestureRecognizer {
  var testTranslation = CGPoint.zero
  override func translation(in view: UIView?) -> CGPoint { testTranslation }
  var testState: UIGestureRecognizer.State = .possible
  override var state: UIGestureRecognizer.State {
    get { testState }
    set { testState = newValue }
  }
}

extension InputTests {
  @MainActor func testViewportUsesDesktopLayerOrderAndTracksDocumentChanges() {
    let doc = NoteDocument()
    for layer: Any in ["highlighter", ["user_layer": 0], "image", "document"] {
      let e = NoteDocument.shape("rect", start: .zero, end: CGPoint(x: 50, y: 50), color: .black, width: 2)
      e.layer = layer
      doc.add(e)
    }
    let index = StrokeIndex()
    let area = CGRect(x: 0, y: 0, width: 5, height: 5)
    index.synchronize(doc)
    XCTAssertEqual(index.keys(in: area), [3, 2, 1, 0])
    let outside = NoteDocument.shape("rect", start: CGPoint(x: 300, y: 300), end: CGPoint(x: 310, y: 310), color: .black, width: 2)
    doc.add(outside)
    index.synchronize(doc)
    XCTAssertEqual(index.keys(in: nil), [3, 2, 1, 4, 0])
    XCTAssertEqual(index.keys(in: area), [3, 2, 1, 0])
    outside.apply(CGAffineTransform(translationX: -300, y: -300))
    doc.notify()
    index.synchronize(doc)
    XCTAssertEqual(index.keys(in: area), [3, 2, 1, 4, 0])
  }
}

extension InputTests {
  @MainActor func testTileAppendKeepsHighlighterAbovePenAndUndoClearsTile() throws {
    let doc = NoteDocument()
    let area = CGRect(x: 0, y: 0, width: 256, height: 256)
    let samples = [InkPoint(p: CGPoint(x: 80, y: 80), pressure: 1),
                   InkPoint(p: CGPoint(x: 160, y: 80), pressure: 1)]
    doc.add(NoteDocument.brush(samples, color: .yellow, width: 18, marker: true))
    let cache = InkTiles(), index = StrokeIndex()
    func pixels(_ tiles: InkTiles) -> Data? {
      UIGraphicsImageRenderer(size: area.size).image { _ in
        tiles.draw(doc, index: index, visible: area, zoom: 1, scale: 2, hidden: nil)
      }.pngData()
    }
    let initial = try XCTUnwrap(pixels(cache))
    doc.add(NoteDocument.brush([InkPoint(p: CGPoint(x: 120, y: 40), pressure: 1),
                                InkPoint(p: CGPoint(x: 120, y: 120), pressure: 1)], color: .blue, width: 10))
    let added = try XCTUnwrap(pixels(cache))
    XCTAssertNotEqual(initial, added)
    XCTAssertEqual(added, pixels(InkTiles()))
    doc.undo()
    XCTAssertEqual(initial, pixels(cache))
  }
}

extension InputTests {
  @MainActor func testCompositedPanMatchesSettledInkAndPaper() async throws {
    let doc = NoteDocument()
    for i in 0..<1000 {
      let x = 1000 + CGFloat(i%100), y = CGFloat(i/100)
      doc.elements.append(NoteDocument.shape("rect", start: CGPoint(x:x,y:y),
                                             end: CGPoint(x:x+5,y:y+5), color: .blue, width: 1))
    }
    doc.add(NoteDocument.shape("rect", start: CGPoint(x:60,y:70), end: CGPoint(x:160,y:180),
                               color:.red, width:12, fill:true))
    let canvas = CanvasView(document: doc)
    let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
    let window = UIWindow(windowScene: scene)
    window.rootViewController = UIViewController()
    window.isHidden = false
    defer { window.isHidden = true }
    canvas.frame = CGRect(x:0,y:0,width:250,height:200)
    canvas.zoom = 0.5
    canvas.offset = CGPoint(x:20,y:10)
    window.rootViewController?.view.addSubview(canvas)
    canvas.setNeedsDisplay()
    canvas.layer.displayIfNeeded()
    for _ in 0..<100 where canvas.inkTiles.panImage(for: doc, at: canvas.zoom*canvas.contentScaleFactor) == nil {
      try await Task.sleep(nanoseconds: 20_000_000)
    }
    let pan = TestPan()
    pan.testState = .began
    canvas.panned(pan)
    pan.testState = .changed
    pan.testTranslation = CGPoint(x:31,y:-11)
    canvas.panned(pan)
    XCTAssertTrue(canvas.layer.sublayers?.contains { $0.name == "Infinite canvas pan" } ?? false)
    func pixels() throws -> [UInt8] {
      let w = Int(canvas.bounds.width*2), h = Int(canvas.bounds.height*2)
      let c = try XCTUnwrap(CGContext(data:nil,width:w,height:h,bitsPerComponent:8,bytesPerRow:w*4,
                                      space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:CGImageAlphaInfo.premultipliedLast.rawValue))
      canvas.layer.displayIfNeeded()
      c.scaleBy(x:2,y:2)
      canvas.layer.render(in:c)
      return Array(UnsafeBufferPointer(start:c.data!.assumingMemoryBound(to:UInt8.self),count:w*h*4))
    }
    let moving = try pixels()
    pan.testState = .ended
    canvas.panned(pan)
    let settled = try pixels()
    func redCentroid(_ bytes: [UInt8]) throws -> CGPoint {
      var sx = 0, sy = 0, count = 0
      for i in stride(from:0,to:bytes.count,by:4) where Int(bytes[i])-Int(bytes[i+1]) > 140 {
        sx += (i/4)%500
        sy += (i/4)/500
        count += 1
      }
      XCTAssertGreaterThan(count,100)
      return CGPoint(x: Double(sx)/Double(max(1,count)*2), y:Double(sy)/Double(max(1,count)*2))
    }
    let a = try redCentroid(moving), b = try redCentroid(settled)
    XCTAssertEqual(a.x,b.x,accuracy:1)
    XCTAssertEqual(a.y,b.y,accuracy:1)
    let total = zip(moving,settled).reduce(0) { $0 + abs(Int($1.0)-Int($1.1)) }
    XCTAssertLessThan(Double(total)/Double(moving.count),2)
  }
}

extension InputTests {
  @MainActor func testNotesButtonOpensLibraryInNarrowAndWideEditor() throws {
    let editor = EditorController()
    editor.loadViewIfNeeded()
    let workbench = try XCTUnwrap(editor.workbench)
    let notes = try XCTUnwrap(workbench.left.arrangedSubviews.first as? UIButton)
    for width: CGFloat in [320, 744, 1133] {
      workbench.frame = CGRect(x: 0, y: 0, width: width, height: 700)
      workbench.layoutIfNeeded()
      let center = notes.convert(CGPoint(x: notes.bounds.midX, y: notes.bounds.midY), to: workbench)
      XCTAssertTrue(workbench.hitTest(center, with: nil) === notes)
      XCTAssertFalse(workbench.left.frame.intersects(workbench.right.frame))
    }
    notes.sendActions(for: .touchUpInside)
    XCTAssertTrue(workbench.isHidden)
    XCTAssertEqual(editor.children.count, 1)
  }
}
