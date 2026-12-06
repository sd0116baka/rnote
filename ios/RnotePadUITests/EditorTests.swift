import XCTest

final class EditorTests: XCTestCase {
  func launch(_ arguments: [String] = []) -> XCUIApplication {
    let app = XCUIApplication()
    app.launchArguments = ["--uitesting"] + arguments
    app.launch()
    XCTAssertTrue(app.otherElements["canvas"].waitForExistence(timeout: 20))
    // XCTest produces finger touches; opt into finger drawing for drawing tests.
    if !arguments.contains("--pencil-navigation") { enableFingerDrawing(app) }
    return app
  }
  func enableFingerDrawing(_ app: XCUIApplication) {
    app.buttons["Workspace"].tap()
    app.segmentedControls.buttons["Settings"].tap()
    let mode = app.buttons["Finger: Pan · Pencil: Draw"]
    if !mode.isHittable { app.scrollViews.allElementsBoundByIndex.last?.swipeUp() }
    if mode.exists { mode.tap() }
    app.buttons["Close Sidebar"].tap()
  }
  func testFingerNavigationDoesNotDraw() {
    let app = launch(["--pencil-navigation"])
    drag(app, CGVector(dx: 0.25, dy: 0.35), CGVector(dx: 0.6, dy: 0.45))
    XCTAssertEqual(count(app), 0)
    enableFingerDrawing(app)
    drag(app, CGVector(dx: 0.25, dy: 0.35), CGVector(dx: 0.6, dy: 0.45))
    XCTAssertEqual(count(app), 1)
  }
  func testBrowseLocalNotesAndReturnToCanvas() {
    let app = XCUIApplication()
    app.launch()
    app.buttons["App Menu"].tap()
    app.buttons["Notes"].tap()
    let newFolder = app.buttons["New Folder"]
    XCTAssertTrue(newFolder.waitForExistence(timeout: 5))
    newFolder.tap()
    XCTAssertTrue(app.alerts.textFields.firstMatch.waitForExistence(timeout: 3))
    app.alerts.buttons["Cancel"].tap()
    app.buttons["Back"].tap()
    XCTAssertTrue(app.otherElements["canvas"].isHittable)
  }
  func count(_ app: XCUIApplication) -> Int {
    Int((app.otherElements["canvas"].value as? String ?? "").split(separator: " ").first ?? "-1")
      ?? -1
  }
  func drag(_ app: XCUIApplication, _ from: CGVector, _ to: CGVector) {
    let canvas = app.otherElements["canvas"]
    canvas.coordinate(withNormalizedOffset: from).press(
      forDuration: 0.1, thenDragTo: canvas.coordinate(withNormalizedOffset: to))
  }
  func chooseShape(_ app: XCUIApplication, _ name: String) {
    app.buttons["Shaper"].tap()
    app.buttons["Shape Builders"].tap()
    app.buttons[name].tap()
  }
  func capture(_ app: XCUIApplication, _ name: String) {
    let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    a.name = name
    a.lifetime = .keepAlways
    add(a)
  }
  func testPenSoundAndGestureSettingsPersist() {
    let app = launch()
    app.buttons["Workspace"].tap()
    app.segmentedControls.buttons["Settings"].tap()
    let sound = app.buttons["penSounds"]
    if sound.label.contains("Off") { sound.tap() }
    XCTAssertTrue(app.buttons["penSounds"].label.contains("On"))
    app.buttons["pencil-doubleTap"].tap()
    app.buttons["Pan Canvas"].tap()
    app.buttons["pencil-squeeze"].tap()
    app.buttons.matching(identifier: "Undo").allElementsBoundByIndex.last!.tap()
    capture(app, "Pen sounds and independent Pencil gesture mappings")
    app.buttons["Close Sidebar"].tap()
    drag(app, CGVector(dx: 0.2, dy: 0.3), CGVector(dx: 0.5, dy: 0.4))
    XCTAssertEqual(count(app), 1)
    app.terminate()
    app.launch()
    app.buttons["Workspace"].tap()
    app.segmentedControls.buttons["Settings"].tap()
    XCTAssertTrue(app.buttons["penSounds"].label.contains("On"))
    XCTAssertTrue(app.buttons["pencil-doubleTap"].label.contains("Pan Canvas"))
    XCTAssertTrue(app.buttons["pencil-squeeze"].label.contains("Undo"))
    app.buttons["penSounds"].tap()
    app.buttons["pencil-doubleTap"].tap()
    app.buttons["Toggle Eraser"].tap()
    app.buttons["pencil-squeeze"].tap()
    app.buttons["Selection"].tap()
  }
  func testOriginalLayoutAndAdvancedBuilders() {
    let app = launch()
    let canvas = app.otherElements["canvas"]
    XCTAssertGreaterThan(app.buttons["Brush"].frame.midY, canvas.frame.midY)
    XCTAssertLessThan(app.buttons["Stroke Color"].frame.midY, canvas.frame.midY)
    XCTAssertGreaterThan(app.buttons["Brush Style"].frame.midX, canvas.frame.midX)
    chooseShape(app, "3D Coordinate System")
    drag(app, CGVector(dx: 0.2, dy: 0.25), CGVector(dx: 0.55, dy: 0.5))
    XCTAssertEqual(count(app), 6)
    app.buttons["Undo"].tap()
    XCTAssertEqual(count(app), 0)
    app.buttons["Redo"].tap()
    XCTAssertEqual(count(app), 6)
    app.buttons["Shape Builders"].tap()
    app.buttons["Cubic Bézier Curve"].tap()
    drag(app, CGVector(dx: 0.2, dy: 0.65), CGVector(dx: 0.3, dy: 0.45))
    XCTAssertEqual(count(app), 6)
    drag(app, CGVector(dx: 0.4, dy: 0.65), CGVector(dx: 0.45, dy: 0.7))
    XCTAssertEqual(count(app), 6)
    drag(app, CGVector(dx: 0.6, dy: 0.5), CGVector(dx: 0.65, dy: 0.65))
    XCTAssertEqual(count(app), 7)
    capture(app, "Original layout with 3D axes and cubic Bézier")
  }
  func testTabsKeepSeparateDocumentsAndUndoHistory() {
    let app = launch()
    drag(app, CGVector(dx: 0.15, dy: 0.25), CGVector(dx: 0.5, dy: 0.35))
    XCTAssertEqual(count(app), 1)
    app.buttons["New"].tap()
    XCTAssertEqual(count(app), 0)
    chooseShape(app, "3D Coordinate System")
    drag(app, CGVector(dx: 0.2, dy: 0.25), CGVector(dx: 0.55, dy: 0.5))
    XCTAssertEqual(count(app), 6)
    app.buttons["View Open Tabs"].tap()
    XCTAssertTrue(app.buttons["Open tab 1: Untitled"].waitForExistence(timeout: 3))
    app.buttons["Open tab 1: Untitled"].tap()
    XCTAssertEqual(count(app), 1)
    app.buttons["Undo"].tap()
    XCTAssertEqual(count(app), 0)
    app.buttons["document-tab-1"].tap()
    XCTAssertEqual(count(app), 6)
    app.buttons["document-tab-0"].tap()
    app.buttons["Redo"].tap()
    XCTAssertEqual(count(app), 1)
    app.buttons["Close tab 2"].tap()
    XCTAssertFalse(app.buttons["document-tab-1"].exists)
    app.buttons["Workspace"].tap()
    XCTAssertTrue(app.buttons["Close Sidebar"].waitForExistence(timeout: 3))
    app.buttons["Close Sidebar"].tap()
    app.terminate()
    app.launchArguments = []
    app.launch()
    XCTAssertTrue(app.otherElements["canvas"].waitForExistence(timeout: 20))
    XCTAssertEqual(count(app), 1)
  }
  func testInlineTextAndDirectSelectionHandles() {
    let app = launch()
    let canvas = app.otherElements["canvas"]
    app.buttons["Typewriter"].tap()
    canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)).tap()
    let text = app.textViews["textInput"]
    XCTAssertTrue(text.waitForExistence(timeout: 3))
    XCTAssertFalse(app.navigationBars["Text"].exists)
    text.typeText("Rnote inline\nSecond line")
    app.buttons["Done"].tap()
    XCTAssertEqual(count(app), 1)
    chooseShape(app, "Rectangle")
    drag(app, CGVector(dx: 0.15, dy: 0.2), CGVector(dx: 0.45, dy: 0.4))
    XCTAssertEqual(count(app), 2)
    app.buttons["Selector"].tap()
    canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.3)).tap()
    let before = canvas.value as? String ?? ""
    XCTAssertTrue(before.contains("1 selected"))
    let handle = canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.45, dy: 0.4)).withOffset(
      CGVector(dx: 10, dy: 10))
    handle.press(forDuration: 0.1, thenDragTo: handle.withOffset(CGVector(dx: 70, dy: 70)))
    XCTAssertNotEqual(canvas.value as? String, before)
    capture(app, "Selection resize and rotation handles")
    app.buttons["Duplicate"].tap()
    XCTAssertEqual(count(app), 3)
    app.buttons["Delete"].tap()
    XCTAssertEqual(count(app), 2)
    capture(app, "Inline typewriter and selection handles")
  }
  func testBrushVariantsEraserAndLandscape() {
    let app = launch()
    app.buttons["Brush Style"].tap()
    app.buttons["Marker"].tap()
    drag(app, CGVector(dx: 0.2, dy: 0.3), CGVector(dx: 0.6, dy: 0.3))
    XCTAssertEqual(count(app), 1)
    app.buttons["Eraser"].tap()
    app.buttons["Split Strokes"].tap()
    drag(app, CGVector(dx: 0.4, dy: 0.25), CGVector(dx: 0.4, dy: 0.35))
    XCTAssertGreaterThanOrEqual(count(app), 2)
    app.buttons["Undo"].tap()
    XCTAssertEqual(count(app), 1)
    XCUIDevice.shared.orientation = .landscapeLeft
    XCTAssertGreaterThan(app.frame.width, app.frame.height)
    app.buttons["Tools"].tap()
    app.buttons["Move View"].tap()
    drag(app, CGVector(dx: 0.3, dy: 0.4), CGVector(dx: 0.5, dy: 0.5))
    app.buttons["Canvas Menu"].tap()
    app.buttons["Fit Content"].tap()
    capture(app, "Desktop toolbar layout in landscape")
    XCUIDevice.shared.orientation = .portrait
  }
  func testOfficialDocumentAndFocusMode() {
    let app = launch(["--sample", "--dark"])
    let canvas = app.otherElements["canvas"]
    expectation(
      for: NSPredicate(format: "value BEGINSWITH %@", "414 objects"), evaluatedWith: canvas)
    waitForExpectations(timeout: 30)
    capture(app, "Original document with Rnote dark UI")
    app.buttons["Focus Mode"].tap()
    XCTAssertFalse(app.buttons["Brush"].exists)
    app.buttons["Exit Focus Mode"].tap()
    XCTAssertTrue(app.buttons["Brush"].exists)
    drag(app, CGVector(dx: 0.5, dy: 0.65), CGVector(dx: 0.6, dy: 0.75))
    XCTAssertEqual(count(app), 415)
    app.buttons["Undo"].tap()
    XCTAssertEqual(count(app), 414)
  }
}

extension EditorTests {
  func testInlineSaveKeepsEditingAndRecoversDraft() {
    let app = launch()
    let canvas = app.otherElements["canvas"]
    drag(app, CGVector(dx: 0.15, dy: 0.25), CGVector(dx: 0.5, dy: 0.35))
    app.buttons["Typewriter"].tap()
    canvas.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)).tap()
    let text = app.textViews["textInput"]
    XCTAssertTrue(text.waitForExistence(timeout: 3))
    text.typeText("Saved while editing")
    app.buttons["Save Document"].tap()
    XCTAssertTrue(text.exists)
    text.typeText(" and continued")
    app.buttons["Save Document"].tap()
    XCTAssertTrue(text.exists)
    app.terminate()
    app.launchArguments = []
    app.launch()
    XCTAssertTrue(app.otherElements["canvas"].waitForExistence(timeout: 20))
    XCTAssertEqual(count(app), 2)
  }
}
