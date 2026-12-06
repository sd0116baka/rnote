import CoreFoundation
import PDFKit
import XCTest

@testable import RnotePad

final class DocumentTests: XCTestCase {
  func testGzipRoundTripAndCorruption() throws {
    let data = Data((0..<100000).map { UInt8($0 % 251) })
    let compressed = try Gzip.process(data, compress: true)
    XCTAssertEqual(try Gzip.process(compressed, compress: false), data)
    XCTAssertThrowsError(try Gzip.process(Data([0, 1, 2]), compress: false))
    XCTAssertThrowsError(try Gzip.process(compressed.dropLast(10), compress: false))
  }
  func testDocumentRoundTripPreservesEditableObjects() throws {
    let doc = NoteDocument()
    doc.add(
      NoteDocument.brush(
        [
          InkPoint(p: CGPoint(x: 10, y: 20), pressure: 0.2),
          InkPoint(p: CGPoint(x: 90, y: 70), pressure: 0.9),
        ], color: .blue, width: 4))
    doc.add(
      NoteDocument.shape(
        "rect", start: CGPoint(x: 50, y: 80), end: CGPoint(x: 170, y: 200), color: .red, width: 3))
    doc.add(
      NoteDocument.text("Hello, iPad 中文", at: CGPoint(x: 100, y: 300), color: .black, size: 24))
    let next = NoteDocument()
    try next.decodeJSON(doc.encodedJSON())
    XCTAssertEqual(next.elements.count, 3)
    XCTAssertEqual(next.elements[0].ink[1].pressure, 0.9)
    XCTAssertTrue(next.elements[1].bounds.contains(CGPoint(x: 100, y: 100)))
    XCTAssertEqual(next.elements[2].body["text"] as? String, "Hello, iPad 中文")
    XCTAssertEqual(try next.encodedJSON(), try doc.encodedJSON())
  }
  func testUndoRedoAndTransforms() throws {
    let doc = NoteDocument()
    doc.add(
      NoteDocument.shape(
        "ellipse", start: CGPoint(x: 0, y: 0), end: CGPoint(x: 100, y: 60), color: .black, width: 2)
    )
    doc.checkpoint()
    doc.elements[0].apply(CGAffineTransform(translationX: 100, y: 150))
    doc.notify()
    XCTAssertEqual(doc.elements[0].bounds.midX, 150, accuracy: 0.1)
    doc.undo()
    XCTAssertEqual(doc.elements[0].bounds.midX, 50, accuracy: 0.1)
    doc.undo()
    XCTAssertTrue(doc.elements.isEmpty)
    doc.redo()
    XCTAssertEqual(doc.elements.count, 1)
    doc.redo()
    XCTAssertEqual(doc.elements[0].bounds.midY, 180, accuracy: 0.1)
  }
  func testUpstreamFixturePreservesAllObjects() throws {
    let bundle = Bundle(for: Self.self)
    let url = try XCTUnwrap(bundle.url(forResource: "v0-15-0-test", withExtension: "rnote"))
    let bytes = try Gzip.process(Data(contentsOf: url), compress: false)
    let wrapper = try JSONSerialization.jsonObject(with: bytes) as! JSON
    let snap = (wrapper["data"] as! JSON)["engine_snapshot"] as! JSON
    let original = (snap["stroke_components"] as! [JSON]).compactMap { $0["value"] as? JSON }
    let doc = NoteDocument()
    try doc.load(url)
    XCTAssertEqual(doc.elements.count, original.count)
    let reloaded = NoteDocument()
    try reloaded.decodeJSON(doc.encodedJSON())
    XCTAssertEqual(reloaded.elements.count, original.count)
    // Foundation distinguishes -0 from 0 and sometimes Decimal from Double in
    // NSDictionary equality; compare canonical JSON, normalizing only zero.
    func canonical(_ value: Any) -> Any {
      if let object = value as? JSON { return object.mapValues(canonical) }
      if let array = value as? [Any] { return array.map(canonical) }
      if let n = value as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID(), n.doubleValue == 0 {
        return 0
      }
      return value
    }
    let before = try original.map {
      try JSONSerialization.data(withJSONObject: canonical($0), options: .sortedKeys)
    }.sorted { $0.lexicographicallyPrecedes($1) }
    let after = try reloaded.elements.map {
      try JSONSerialization.data(withJSONObject: canonical($0.raw), options: .sortedKeys)
    }.sorted { $0.lexicographicallyPrecedes($1) }
    XCTAssertEqual(before, after)
    print("Unsupported fixture objects: \(doc.elements.filter { !$0.supported }.map { $0.kind })")
    XCTAssertTrue(doc.elements.allSatisfy { $0.supported })

  }
  func testAtomicSaveReload() throws {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent(
      UUID().uuidString + ".rnote")
    defer { try? FileManager.default.removeItem(at: url) }
    let doc = NoteDocument()
    doc.add(NoteDocument.text("Persistence", at: .zero, color: .black, size: 24))
    try doc.write(url)
    let next = NoteDocument()
    try next.load(url)
    XCTAssertEqual(next.elements.count, 1)
    XCTAssertFalse(doc.dirty)
  }
  func testBitmapRoundTrip() throws {
    let image = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 30)).image { c in
      UIColor.red.setFill()
      c.fill(CGRect(x: 0, y: 0, width: 40, height: 30))
    }
    let e = try Element.bitmap(image, at: CGPoint(x: 10, y: 20), width: 80)
    XCTAssertNotNil(e.image)
    XCTAssertEqual(e.bounds.midX, 50, accuracy: 0.1)
    XCTAssertEqual(e.bounds.midY, 50, accuracy: 0.1)
    let doc = NoteDocument()
    doc.add(e)
    let next = NoteDocument()
    try next.decodeJSON(doc.encodedJSON())
    XCTAssertNotNil(next.elements[0].image)
  }
}

extension DocumentTests {
  func testLegacyOfficialFixturesMigrateWithoutDroppingObjects() throws {
    for name in ["v0-5-5-test", "v0-5-13-test", "v0-6-0-test", "v0-9-0-test", "v0-14-2-test"] {
      let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "rnote"))
      let data = try Gzip.process(Data(contentsOf: url), compress: false)
      let wrapper = try JSONSerialization.jsonObject(with: data) as! JSON
      let payload = wrapper["data"] as! JSON
      let store = payload["engine_snapshot"] as? JSON ?? payload["store_snapshot"] as! JSON
      let count = (store["stroke_components"] as! [JSON]).filter { $0["value"] is JSON }.count
      let doc = NoteDocument()
      try doc.load(url)
      XCTAssertEqual(doc.elements.count, count)
      XCTAssertNotNil(doc.config["background"])
      print(
        "Migrated \(name): \(count) objects; unsupported: \(doc.elements.filter { !$0.supported }.map { $0.kind })"
      )
      XCTAssertTrue(doc.elements.allSatisfy { $0.supported })
      let next = NoteDocument()
      try next.decodeJSON(doc.encodedJSON())
      XCTAssertEqual(next.elements.count, count)
      XCTAssertTrue(next.elements.allSatisfy { $0.supported })
    }
  }
  func testNativeStylesAndArrowGeometry() throws {
    for name in ["line", "arrow", "rect", "ellipse"] {
      for style in ["smooth", "rough"] {
        let e = NoteDocument.shape(
          name, start: CGPoint(x: 100, y: 100), end: CGPoint(x: 300, y: 250), color: .blue,
          width: 4, fill: true, styleName: style, seed: 12)
        XCTAssertNotNil(e.composition, "\(name)/\(style)")
        XCTAssertGreaterThan(e.bounds.maxX, 290)
        e.apply(CGAffineTransform(translationX: 150, y: 100))
        XCTAssertGreaterThan(e.bounds.maxX, 440)
      }
    }
    let pencil = NoteDocument.brush(
      [InkPoint(p: .zero, pressure: 0.1), InkPoint(p: CGPoint(x: 100, y: 100), pressure: 0.9)],
      color: .black, width: 9, styleName: "textured", seed: 20)
    XCTAssertNotNil(pencil.composition)
  }
  func testPDFAndSVGRoundTrip() throws {
    let bytes = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 300, height: 400)).pdfData {
      context in
      for i in 0..<2 {
        context.beginPage()
        UIColor.white.setFill()
        context.fill(CGRect(x: 0, y: 0, width: 300, height: 400))
        ("Page \(i+1)" as NSString).draw(
          at: CGPoint(x: 30, y: 40), withAttributes: [.font: UIFont.systemFont(ofSize: 24)])
        UIColor.red.setStroke()
        let p = UIBezierPath()
        p.move(to: CGPoint(x: 20, y: 90))
        p.addLine(to: CGPoint(x: 200, y: 200))
        p.lineWidth = 4
        p.stroke()
      }
    }
    let pages = try NativeComposition.pdfPages(bytes)
    XCTAssertEqual(pages.count, 2)
    let svg = try XCTUnwrap(pages[0]["svg"] as? String)
    XCTAssertTrue(svg.contains("<svg"))
    XCTAssertNotNil(NativeComposition.svg(Data(svg.utf8)))
    let e = try Element.vector(
      svg, at: CGPoint(x: 20, y: 40), width: 600, intrinsic: CGSize(width: 300, height: 400),
      pdfData: bytes)
    XCTAssertNotNil(e.pdf)
    XCTAssertNotNil(e.image)
    let doc = NoteDocument()
    doc.add(e)
    doc.add(
      NoteDocument.shape("arrow", start: .zero, end: CGPoint(x: 100, y: 100), color: .red, width: 3)
    )
    let exported = SVGExport.render(
      elements: doc.elements, bounds: doc.paperRect, background: doc.background)
    XCTAssertNotNil(NativeComposition.svg(Data(exported.utf8)))
    let next = NoteDocument()
    try next.decodeJSON(doc.encodedJSON())
    XCTAssertNotNil(next.elements[0].pdf)
    XCTAssertEqual(next.elements.count, 2)
  }
  func testStrokeModelingAndPageLayouts() throws {
    let samples = (0..<30).map { i in
      InkPoint(p: CGPoint(x: i * 4, y: i * 3), pressure: 0.5, time: Double(i) / 120)
    }
    let path = try XCTUnwrap(NativeComposition.model(samples))
    XCTAssertNotNil(path["start"])
    XCTAssertFalse((path["segments"] as? [JSON] ?? []).isEmpty)
    let doc = NoteDocument()
    var config = doc.config
    config["layout"] = "continuous_vertical"
    doc.config = config
    doc.add(NoteDocument.text("Second page", at: CGPoint(x: 30, y: 1500), color: .black, size: 24))
    XCTAssertEqual(doc.paperRect.height, doc.pageSize.height * 2)
    config["layout"] = "fixed_size"
    doc.config = config
    XCTAssertEqual(doc.paperRect.height, doc.pageSize.height)
  }
}

extension DocumentTests {
  func testRichTextUsesUTF8RangesAndVectorOutlines() throws {
    let text = "中文 Rnote"
    let styled = Element.attributedText(
      text,
      style: [
        "font_family": "sans-serif", "font_size": 24,
        "ranged_text_attributes": [
          ["range": ["start": 7, "end": 12], "attribute": ["font_style": "italic"]],
          ["range": ["start": 0, "end": 6], "attribute": ["text_color": colorJSON(.red)]],
        ],
      ])
    let font = try XCTUnwrap(styled.attribute(.font, at: 3, effectiveRange: nil) as? UIFont)
    XCTAssertTrue(font.fontDescriptor.symbolicTraits.contains(.traitItalic))
    let color = try XCTUnwrap(
      styled.attribute(.foregroundColor, at: 0, effectiveRange: nil) as? UIColor)
    XCTAssertEqual(color, .red)
    XCTAssertFalse(
      TextOutlines.paths(styled, in: CGRect(x: 0, y: 0, width: 600, height: 60)).isEmpty)
  }
  func testBitmapOrientationIsPreserved() throws {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    let image = UIGraphicsImageRenderer(size: CGSize(width: 30, height: 40), format: format).image {
      context in
      UIColor.red.setFill()
      context.fill(CGRect(x: 0, y: 0, width: 30, height: 20))
      UIColor.blue.setFill()
      context.fill(CGRect(x: 0, y: 20, width: 30, height: 20))
    }
    let element = try Element.bitmap(image, at: .zero, width: 30)
    let imported = try XCTUnwrap(element.image)
    let rendered = UIGraphicsImageRenderer(size: image.size, format: format).image { _ in
      imported.draw(at: .zero)
    }
    XCTAssertEqual(image.pngData(), rendered.pngData())
  }
}

extension DocumentTests {
  func testAllUpstreamShapeBuildersAreAvailable() throws {
    let once = ["line", "arrow", "rect", "ellipse", "coords_2d", "coords_3d", "quadrant"]
    for kind in once {
      let result = try XCTUnwrap(
        NativeComposition.buildShape([
          "kind": kind,
          "events": [
            ["phase": "down", "pos": [10, 10], "pressure": 1],
            ["phase": "down", "pos": [100, 100], "pressure": 1],
            ["phase": "up", "pos": [100, 100], "pressure": 1],
          ], "style": ["smooth": ["stroke_width": 2]],
        ]))
      XCTAssertNil(result["error"], kind)
      XCTAssertEqual(result["finished"] as? Bool, true)
      XCTAssertFalse((result["strokes"] as? [JSON] ?? []).isEmpty)
      if kind == "coords_3d" { XCTAssertEqual((result["strokes"] as? [JSON])?.count, 6) }
    }
    for kind in ["grid", "foci_ellipse", "quadbez", "cubbez", "polyline", "polygon"] {
      let result = try XCTUnwrap(
        NativeComposition.buildShape([
          "kind": kind,
          "events": [
            ["phase": "down", "pos": [10, 10], "pressure": 1],
            ["phase": "down", "pos": [100, 100], "pressure": 1],
            ["phase": "up", "pos": [100, 100], "pressure": 1],
          ], "style": ["smooth": ["stroke_width": 2]],
        ]))
      XCTAssertNil(result["error"], kind)
      XCTAssertEqual(result["finished"] as? Bool, false, kind)
      XCTAssertNotNil(NativeComposition(result: result), kind)
    }
  }
  func testSVGUsesVectorPathsInPDF() throws {
    let svg =
      "<svg xmlns='http://www.w3.org/2000/svg' width='300' height='100'><rect width='300' height='100' fill='white'/><circle cx='50' cy='50' r='30' fill='red'/><path d='M100 80Q150 0 200 80' fill='none' stroke='blue' stroke-width='3'/></svg>"
    let pdf = try XCTUnwrap(NativeComposition.svgPDF(Data(svg.utf8)))
    XCTAssertTrue(pdf.starts(with: Data("%PDF".utf8)))
    let syntax = String(decoding: pdf, as: UTF8.self)
    XCTAssertNil(syntax.range(of: "/Subtype\\s*/Image", options: .regularExpression))
    let e = try Element.vector(svg, at: .zero, width: 300)
    XCTAssertNotNil(e.pdf)
    XCTAssertTrue(e.supported)
    let document = NoteDocument()
    document.add(e)
    let next = NoteDocument()
    try next.decodeJSON(document.encodedJSON())
    XCTAssertEqual(next.elements[0].body["svg_data"] as? String, svg)
    XCTAssertNotNil(next.elements[0].pdf)
  }
  func testStreamingPNGTileBoundariesAndColors() throws {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent(
      UUID().uuidString + ".png")
    defer { try? FileManager.default.removeItem(at: url) }
    try StreamingPNG.write(to: url, bounds: CGRect(x: 0, y: 0, width: 64, height: 260)) { c, _ in
      c.setFillColor(UIColor.red.cgColor)
      c.fill(CGRect(x: 0, y: 0, width: 64, height: 129))
      c.setFillColor(UIColor.blue.cgColor)
      c.fill(CGRect(x: 0, y: 129, width: 64, height: 131))
    }
    let image = try XCTUnwrap(UIImage(contentsOfFile: url.path)?.cgImage)
    XCTAssertEqual(image.width, 64)
    XCTAssertEqual(image.height, 260)
    let bytes = try XCTUnwrap(image.dataProvider?.data) as Data
    for row in [0, 127, 128] {
      XCTAssertEqual(
        Array(bytes[(row * image.bytesPerRow)..<(row * image.bytesPerRow + 4)]), [255, 0, 0, 255])
    }
    for row in [129, 255, 259] {
      XCTAssertEqual(
        Array(bytes[(row * image.bytesPerRow)..<(row * image.bytesPerRow + 4)]), [0, 0, 255, 255])
    }
  }
  func testStreamingPNGBeyondPreviousPixelLimit() throws {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent(
      UUID().uuidString + ".png")
    defer { try? FileManager.default.removeItem(at: url) }
    try StreamingPNG.write(to: url, bounds: CGRect(x: 0, y: 0, width: 10001, height: 8000)) {
      context, tile in
      context.setFillColor(UIColor.white.cgColor)
      context.fill(tile)
    }
    let file = try FileHandle(forReadingFrom: url)
    defer { try? file.close() }
    let header = try XCTUnwrap(try file.read(upToCount: 24))
    func number(_ offset: Int) -> Int {
      header[offset..<offset + 4].reduce(0) { ($0 << 8) | Int($1) }
    }
    XCTAssertEqual(number(16), 10001)
    XCTAssertEqual(number(20), 8000)
  }
}

extension DocumentTests {
  func testUndoRestoresInPlaceChangesAndKeepsDocumentName() throws {
    let doc = NoteDocument()
    doc.add(
      NoteDocument.shape("rect", start: .zero, end: CGPoint(x: 100, y: 80), color: .blue, width: 2))
    let id = doc.elements[0].id
    doc.checkpoint()
    doc.elements[0].apply(CGAffineTransform(translationX: 80, y: 100))
    doc.elements[0].layer = "highlighter"
    doc.notify()
    doc.title = "Renamed notebook"
    doc.undo()
    XCTAssertEqual(doc.title, "Renamed notebook")
    XCTAssertEqual(doc.elements[0].id, id)
    XCTAssertEqual(doc.elements[0].bounds.midX, 50, accuracy: 0.1)
    XCTAssertNotNil(doc.elements[0].layer as? JSON)
    doc.redo()
    XCTAssertEqual(doc.elements[0].bounds.midX, 130, accuracy: 0.1)
    XCTAssertEqual(doc.elements[0].layer as? String, "highlighter")
    XCTAssertEqual(doc.title, "Renamed notebook")
  }
  func testInlineSerializationKeepsMixedFontsAndWeights() throws {
    let content = NSMutableAttributedString(
      string: "One two", attributes: [.font: UIFont.systemFont(ofSize: 24, weight: .medium)])
    content.addAttribute(
      .font, value: UIFont.monospacedSystemFont(ofSize: 20, weight: .regular),
      range: NSRange(location: 4, length: 3))
    let editor = EditorController()
    let element = editor.serializedInlineText(content, at: .zero, existing: nil)
    let text = try XCTUnwrap(element.text)
    let first = try XCTUnwrap(text.attribute(.font, at: 0, effectiveRange: nil) as? UIFont)
    let second = try XCTUnwrap(text.attribute(.font, at: 4, effectiveRange: nil) as? UIFont)
    XCTAssertEqual(Element.cssWeight(first), 500)
    XCTAssertTrue(second.fontDescriptor.symbolicTraits.contains(.traitMonoSpace))
    XCTAssertEqual(second.pointSize, 20)
  }
}

extension DocumentTests {
  func testPDFExportRetainsPhysicalPageSizeAndPagination() throws {
    let url = FileManager.default.temporaryDirectory.appendingPathComponent(
      UUID().uuidString + ".pdf")
    defer { try? FileManager.default.removeItem(at: url) }
    let letter = CGSize(width: 816, height: 1056)
    try PDFExporter.write(
      to: url, bounds: CGRect(x: 0, y: 0, width: 816, height: 2112), dpi: 96, pageSize: letter
    ) { context in
      context.setStrokeColor(UIColor.black.cgColor)
      context.setLineWidth(2)
      context.move(to: CGPoint(x: 48, y: 48))
      context.addLine(to: CGPoint(x: 500, y: 1800))
      context.strokePath()
    }
    let pdf = try XCTUnwrap(PDFDocument(url: url))
    XCTAssertEqual(pdf.pageCount, 2)
    for i in 0..<2 {
      let bounds = try XCTUnwrap(pdf.page(at: i)).bounds(for: .mediaBox)
      XCTAssertEqual(bounds.width, 612, accuracy: 0.01)
      XCTAssertEqual(bounds.height, 792, accuracy: 0.01)
    }
  }
}

extension DocumentTests {
  func testLocalNotesIncludeClosedNotesAndSkipOtherFilesAndLinks() throws {
    let files = FileManager.default
    let root = files.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try files.createDirectory(at: root, withIntermediateDirectories: false)
    defer { try? files.removeItem(at: root) }
    let note = root.appendingPathComponent("Closed.rnote")
    try Data().write(to: note)
    try Data().write(to: root.appendingPathComponent("Other.pdf"))
    try files.createSymbolicLink(at: root.appendingPathComponent("Link.rnote"), withDestinationURL: note)
    XCTAssertEqual(try NoteLibrary(root: root).contents(in: root).notes.map(\.lastPathComponent), ["Closed.rnote"])
  }
}


extension DocumentTests {
  func testFoldersMoveNotesWithoutOverwritingOrEscapingLibrary() throws {
    let files = FileManager.default
    let root = files.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
    try files.createDirectory(at: root, withIntermediateDirectories: false)
    defer { try? files.removeItem(at: root) }
    let library = NoteLibrary(root: root)
    let folder = try library.createFolder(named: "Course", in: root)
    let first = root.appendingPathComponent("A.rnote")
    let second = root.appendingPathComponent("B.rnote")
    let collision = folder.appendingPathComponent("B.rnote")
    for url in [first, second, collision] { try Data(url.path.utf8).write(to: url) }
    XCTAssertThrowsError(try library.move([first, second], into: folder) { _, _ in XCTFail() })
    XCTAssertTrue(files.fileExists(atPath: first.path))
    XCTAssertEqual(try Data(contentsOf: collision), Data(collision.path.utf8))
    try files.removeItem(at: collision)
    var moved: [URL: URL] = [:]
    try library.move([first, second], into: folder) { moved[$0] = $1 }
    XCTAssertEqual(moved.count, 2)
    XCTAssertEqual(try library.contents(in: folder).notes.count, 2)
    XCTAssertTrue(try library.contents(in: root).notes.isEmpty)
    XCTAssertThrowsError(try library.createFolder(named: "../Outside", in: root))
    XCTAssertThrowsError(try library.contents(in: root.deletingLastPathComponent()))
  }
}

extension DocumentTests {
  @MainActor func testMovingOpenNoteChangesSaveAndRestorationPaths() throws {
    let defaults = UserDefaults.standard
    let oldLast = defaults.object(forKey: "lastDocument")
    let oldTabs = defaults.object(forKey: "openDocuments")
    defer {
      defaults.set(oldLast, forKey: "lastDocument")
      defaults.set(oldTabs, forKey: "openDocuments")
    }
    let files = FileManager.default
    let root = files.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
    try files.createDirectory(at: root, withIntermediateDirectories: false)
    defer { try? files.removeItem(at: root) }
    let library = NoteLibrary(root: root)
    let folder = try library.createFolder(named: "Folder", in: root)
    let editor = EditorController()
    let old = root.appendingPathComponent("Open.rnote")
    try editor.document.write(old)
    editor.openDocuments = [editor.document]
    try library.move([old], into: folder, didMove: editor.relocateOpenNote)
    let new = folder.appendingPathComponent("Open.rnote")
    XCTAssertEqual(editor.document.fileURL, new)
    XCTAssertEqual(defaults.string(forKey: "lastDocument"), new.path)
    XCTAssertEqual(defaults.stringArray(forKey: "openDocuments"), [new.path])
    editor.document.title = "Moved"
    XCTAssertTrue(editor.save())
    let reopened = NoteDocument()
    try reopened.load(new)
    XCTAssertEqual(reopened.title, "Moved")
    XCTAssertFalse(files.fileExists(atPath: old.path))
  }
}

extension DocumentTests {
  func testNativeExportReusesSavedArchiveWithoutChangingTheBackingFile() throws {
    let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: root) }
    let source = root.appendingPathComponent("Note.rnote")
    let export = root.appendingPathComponent("Export.rnote")
    let note = NoteDocument()
    try note.write(source)
    try note.exportArchive(to: export)
    XCTAssertEqual(try Data(contentsOf: source), try Data(contentsOf: export))
    note.add(NoteDocument.shape("rect", start: .zero, end: CGPoint(x: 10, y: 10), color: .blue, width: 1))
    try note.exportArchive(to: export)
    let reopened = NoteDocument()
    try reopened.load(export)
    XCTAssertEqual(reopened.elements.count, 1)
    XCTAssertTrue(note.dirty)
    XCTAssertEqual(note.fileURL, source)
  }
  func testArchiveCaptureIsIndependentOfLaterEdits() throws {
    let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: root) }
    let url = root.appendingPathComponent("Snapshot.rnote")
    let note = NoteDocument()
    let stroke = NoteDocument.shape("rect", start: .zero, end: CGPoint(x: 30, y: 20), color: .black, width: 2)
    note.add(stroke)
    let snapshot = DocumentArchive(note)
    let original = try note.encodedJSON()
    stroke.apply(CGAffineTransform(translationX: 50, y: 50))
    try DocumentArchive.publish(snapshot.stage(beside: url), to: url)
    let loaded = NoteDocument()
    try loaded.load(url)
    XCTAssertEqual(try loaded.encodedJSON(), original)
  }
}

extension DocumentTests {
  func testSaveChunksReuseUnaffectedStrokesAndPreserveSnapshots() throws {
    let note = NoteDocument()
    for i in 0..<257 {
      note.add(NoteDocument.shape("rect", start: CGPoint(x:i,y:0), end: CGPoint(x:i+2,y:3), color: .black, width: 1))
    }
    let before = note.chunksForSave()
    note.add(NoteDocument.shape("rect", start:.zero, end:CGPoint(x:12,y:4), color:.red, width:2))
    let appended = note.chunksForSave()
    XCTAssertTrue(before[0] === appended[0])
    XCTAssertFalse(before[1] === appended[1])
    note.elements[2].layer = "highlighter"
    let edited = note.chunksForSave()
    XCTAssertFalse(appended[0] === edited[0])
    XCTAssertTrue(appended[1] === edited[1])
    XCTAssertNil(before[0].values[2].layer as? String)
    XCTAssertEqual(edited[0].values[2].layer as? String, "highlighter")
    note.undo()
    XCTAssertEqual(note.chunksForSave().last?.values.count, 1)
  }
}
