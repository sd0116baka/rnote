import UIKit
import zlib

typealias JSON = [String: Any]
func number(_ x: Any?, _ fallback: Double = 0) -> Double {
  (x as? NSNumber)?.doubleValue ?? fallback
}
func numbers(_ x: Any?) -> [Double] { (x as? [Any] ?? []).map { number($0) } }
func point(_ x: Any?) -> CGPoint {
  let a = numbers(x)
  return a.count >= 2 ? CGPoint(x: a[0], y: a[1]) : .zero
}
func rgba(_ x: Any?, fallback: UIColor = .label) -> UIColor {
  guard let c = x as? JSON else { return fallback }
  return UIColor(
    red: number(c["r"]), green: number(c["g"]), blue: number(c["b"]), alpha: number(c["a"], 1))
}
func colorJSON(_ c: UIColor) -> JSON {
  var r: CGFloat = 0
  var g: CGFloat = 0
  var b: CGFloat = 0
  var a: CGFloat = 0
  c.getRed(&r, green: &g, blue: &b, alpha: &a)
  return ["r": r, "g": g, "b": b, "a": a]
}
func affine(_ obj: JSON) -> CGAffineTransform {
  var a = numbers(obj["affine"])
  if a.isEmpty, let old = obj["transform"] as? JSON, old["affine"] != nil,
    numbers(old["affine"]).count == 9
  {
    let m = numbers(old["affine"])
    a = [m[0], m[1], m[3], m[4], m[6], m[7]]
  }
  return a.count == 6
    ? CGAffineTransform(a: a[0], b: a[1], c: a[2], d: a[3], tx: a[4], ty: a[5]) : .identity
}
func affineJSON(_ t: CGAffineTransform) -> [Double] { [t.a, t.b, t.c, t.d, t.tx, t.ty] }

struct RnoteError: LocalizedError {
  var message: String
  var errorDescription: String? { message }
}
enum Gzip {
  static func process(_ data: Data, compress: Bool) throws -> Data {
    let budget = ResourceBudget.documentBytes
    guard data.count < budget && data.count < Int(UInt32.max) else {
      throw RnoteError(
        message:
          "This operation needs more document memory than is currently available (budget: \(ResourceBudget.message(budget))). Close other documents or apps and try again."
      )
    }
    var stream = z_stream()
    let initCode =
      compress
      ? deflateInit2_(
        &stream, 5, Z_DEFLATED, 31, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION,
        Int32(MemoryLayout<z_stream>.size))
      : inflateInit2_(&stream, 47, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size))
    guard initCode == Z_OK else {
      throw RnoteError(message: "Could not initialize document compression.")
    }
    defer { if compress { deflateEnd(&stream) } else { inflateEnd(&stream) } }
    return try data.withUnsafeBytes { src in
      stream.next_in = UnsafeMutablePointer(mutating: src.bindMemory(to: UInt8.self).baseAddress)
      stream.avail_in = uInt(data.count)
      var result = Data()
      var buffer = [UInt8](repeating: 0, count: 65536)
      var code: Int32 = Z_OK
      repeat {
        let produced = buffer.withUnsafeMutableBytes { dst -> Int in
          stream.next_out = dst.bindMemory(to: UInt8.self).baseAddress
          stream.avail_out = uInt(dst.count)
          code = compress ? deflate(&stream, Z_FINISH) : inflate(&stream, Z_NO_FLUSH)
          return dst.count - Int(stream.avail_out)
        }
        guard code == Z_OK || code == Z_STREAM_END else {
          throw RnoteError(message: "The Rnote file is damaged or incomplete.")
        }
        result.append(contentsOf: buffer.prefix(produced))
        guard result.count < budget else {
          throw RnoteError(
            message:
              "The decoded document exceeds the current memory budget of \(ResourceBudget.message(budget)). Close other documents or apps and try again."
          )
        }
      } while code != Z_STREAM_END
      return result
    }
  }
}

struct InkPoint {
  var p: CGPoint
  var pressure: Double
  var time: Double = 0
  var json: JSON { ["pos": [p.x, p.y], "pressure": pressure] }
}

final class NoteDocument {
  var snapshot: JSON
  private var archiveChunks: [ArchiveChunk] = []
  private var storedElements: [Element] = []
  var elements: [Element] {
    get { storedElements }
    set {
      archiveChunks.removeAll()
      storedElements = newValue
    }
    _modify {
      archiveChunks.removeAll()
      yield &storedElements
    }
  }

  func chunksForSave() -> [ArchiveChunk] {
    for start in stride(from: 0, to: elements.count, by: ArchiveChunk.capacity) {
      let end = min(start + ArchiveChunk.capacity, elements.count)
      let index = start / ArchiveChunk.capacity
      if index == archiveChunks.count {
        archiveChunks.append(ArchiveChunk(elements[start..<end]))
      } else if !archiveChunks[index].valid || archiveChunks[index].values.count != end-start {
        archiveChunks[index] = ArchiveChunk(elements[start..<end])
      }
    }
    return archiveChunks
  }
  var title: String = "Untitled"
  var fileURL: URL?
  var undoStates: [NoteHistory] = []
  var redoStates: [NoteHistory] = []
  var changed: (() -> Void)?
  var dirty = false
  private(set) var geometryGeneration = 0
  var revision = 0
  init() {
    snapshot = [
      "document": [
        "x": 0, "y": 0, "width": 794, "height": 1123,
        "config": [
          "layout": "infinite",
          "format": ["width": 794, "height": 1123, "dpi": 96, "orientation": "portrait"],
          "background": [
            "color": colorJSON(.white), "pattern": "dots", "pattern_size": [32, 32],
            "pattern_color": colorJSON(UIColor(red: 0.8, green: 0.9, blue: 1, alpha: 1)),
          ],
        ],
      ],
      "camera": ["offset": [0, 0], "size": [1000, 800], "zoom": 1],
    ]
  }
  static func availableURL(in directory: URL, title: String, excluding current: URL? = nil) -> URL {
    var name = title.components(separatedBy: CharacterSet(charactersIn: "/\\:\0")).joined(
      separator: "-"
    ).trimmingCharacters(in: .whitespacesAndNewlines)
    if name.isEmpty { name = "Untitled" }
    while name.utf8.count > 180 { name.removeLast() }
    var index = 1
    while true {
      let suffix = index == 1 ? "" : " (\(index))"
      let url = directory.appendingPathComponent(name + suffix + ".rnote")
      if url == current || !FileManager.default.fileExists(atPath: url.path) { return url }
      index += 1
    }
  }
  var pageSize: CGSize {
    let f = config["format"] as? JSON ?? [:]
    return CGSize(
      width: max(32, number(f["width"], 794)), height: max(32, number(f["height"], 1123)))
  }
  var paperRect: CGRect { paperRect(contentBounds: nil) }
  private func paperRect(contentBounds: CGRect?) -> CGRect {
    let size = pageSize
    let layout = config["layout"] as? String ?? "infinite"
    if layout == "fixed_size" { return CGRect(origin: .zero, size: size) }
    if layout == "continuous_vertical" {
      let bottom = contentBounds.map { $0.isNull ? size.height : $0.maxY } ?? elements.map { $0.bounds.maxY }.max() ?? size.height
      return CGRect(
        x: 0, y: 0, width: size.width,
        height: max(size.height, ceil(bottom / size.height) * size.height))
    }
    let content = contentBounds ?? elements.reduce(CGRect.null) { $0.union($1.bounds) }
    return CGRect(origin: .zero, size: size).union(content)
  }
  var config: JSON {
    get { (snapshot["document"] as? JSON)?["config"] as? JSON ?? [:] }
    set {
      var d = snapshot["document"] as? JSON ?? [:]
      d["config"] = newValue
      snapshot["document"] = d
    }
  }
  var background: JSON {
    get { config["background"] as? JSON ?? [:] }
    set {
      var c = config
      c["background"] = newValue
      config = c
    }
  }
  func historySnapshot() -> NoteHistory {
    .snapshot(snapshot, elements.map(HistoryElement.init))
  }
  private func recordUndo(_ state: NoteHistory) {
    undoStates.append(state)
    if undoStates.count > 99 { undoStates.removeFirst() }
    redoStates.removeAll()
  }
  func checkpoint() {
    recordUndo(historySnapshot())
  }
  func notify() {
    geometryGeneration += 1
    markChanged()
  }
  private func markChanged() {
    revision += 1
    dirty = true
    changed?()
  }
  private func applyHistory(_ action: NoteHistory) -> NoteHistory {
    switch action {
    case let .snapshot(metadata, stored):
      let inverse = historySnapshot()
      snapshot = metadata
      elements = stored.map { $0.restore() }
      return inverse
    case let .removeLast(metadata):
      let inverse = NoteHistory.append(snapshot, HistoryElement(elements.removeLast()))
      snapshot = metadata
      return inverse
    case let .append(metadata, item):
      let inverse = NoteHistory.removeLast(snapshot)
      elements.append(item.restore())
      snapshot = metadata
      return inverse
    }
  }
  func undo() {
    guard let state = undoStates.popLast() else { return }
    redoStates.append(applyHistory(state))
    notify()
  }
  func redo() {
    guard let state = redoStates.popLast() else { return }
    undoStates.append(applyHistory(state))
    notify()
  }
  func archiveMetadata(contentBounds: CGRect? = nil) -> JSON {
    var s = snapshot
    s["ipad_title"] = title
    var doc = s["document"] as? JSON ?? [:]
    let bounds = paperRect(contentBounds: contentBounds)
    doc["x"] = bounds.minX
    doc["y"] = bounds.minY
    doc["width"] = bounds.width
    doc["height"] = bounds.height
    s["document"] = doc
    return s
  }
  func encodedJSON() throws -> Data {
    var s = archiveMetadata()
    var strokes: [JSON] = [["value": NSNull(), "version": 0]]
    var chrono: [JSON] = [["value": NSNull(), "version": 0]]
    for (i, element) in elements.enumerated() {
      strokes.append(["value": element.raw, "version": 1])
      chrono.append(["value": ["t": i + 1, "layer": element.layer], "version": 1])
    }
    s["stroke_components"] = strokes
    s["chrono_components"] = chrono
    s["chrono_counter"] = elements.count + 1
    return try JSONSerialization.data(
      withJSONObject: ["version": "0.15.0", "data": ["engine_snapshot": s]], options: [.sortedKeys])
  }
  func decodeJSON(_ bytes: Data) throws {
    guard let wrapper = try JSONSerialization.jsonObject(with: bytes) as? JSON,
      let version = wrapper["version"] as? String,
      let d = wrapper["data"] as? JSON
    else { throw RnoteError(message: "This file does not contain a supported Rnote document.") }
    let parts = version.split(separator: ".").compactMap { Int($0) }
    guard parts.count >= 2, parts[0] == 0, parts[1] >= 5, parts[1] <= 15 else {
      throw RnoteError(message: "Supported Rnote versions: 0.5 through 0.15.")
    }
    var s: JSON
    if let snapshot = d["engine_snapshot"] as? JSON {
      s = snapshot
    } else if let store = d["store_snapshot"] as? JSON {
      s = store
      s["document"] = d["document"] ?? d["sheet"] ?? [:]
    } else {
      throw RnoteError(message: "The Rnote document has no stroke store.")
    }
    guard let strokes = s["stroke_components"] as? [JSON] else {
      throw RnoteError(message: "The Rnote stroke store is invalid.")
    }
    if s["camera"] == nil { s["camera"] = ["offset": [0, 0], "size": [1000, 800], "zoom": 1] }
    if parts[1] < 13, var doc = s["document"] as? JSON {
      doc["config"] = [
        "format": doc.removeValue(forKey: "format") ?? [:],
        "background": doc.removeValue(forKey: "background") ?? [:],
        "layout": doc.removeValue(forKey: "layout") ?? "infinite",
      ]
      doc.removeValue(forKey: "snap_positions")
      s["document"] = doc
    }
    func upgraded(_ value: Any) -> Any {
      if var object = value as? JSON {
        if let path = object["path"] as? [JSON], let first = path.first,
          let segment = first.values.first as? JSON,
          let start = segment["element"] ?? segment["start"]
        {
          let segments: [JSON] = path.compactMap { segment in
            guard let key = segment.keys.first, var body = segment[key] as? JSON else { return nil }
            if key == "dot" { return ["lineto": ["end": body["element"] ?? [:]]] }
            body.removeValue(forKey: "start")
            return [
              (key == "line"
                ? "lineto" : key == "quadbez" ? "quadbezto" : key == "cubbez" ? "cubbezto" : key):
                body
            ]
          }
          object["path"] = ["start": start, "segments": segments]
        }
        if let old = object.removeValue(forKey: "transform") as? JSON {
          object["affine"] = affineJSON(affine(["transform": old]))
        }
        for (key, value) in object { object[key] = upgraded(value) }
        return object
      }
      if let array = value as? [Any] { return array.map(upgraded) }
      return value
    }
    let chronology = s["chrono_components"] as? [JSON] ?? []
    var indexed: [(Int, Element)] = []
    for (i, entry) in strokes.enumerated() {
      guard let raw = entry["value"] as? JSON else { continue }
      let ch = i < chronology.count ? chronology[i]["value"] as? JSON ?? [:] : [:]
      let normalized = parts[1] < 15 ? (upgraded(raw) as? JSON ?? raw) : raw
      let element = Element(raw: normalized, layer: ch["layer"] ?? ["user_layer": 0])
      indexed.append((Int(number(ch["t"], Double(i))), element))
    }
    geometryGeneration += 1
    snapshot = s
    snapshot.removeValue(forKey: "stroke_components")
    snapshot.removeValue(forKey: "chrono_components")
    snapshot.removeValue(forKey: "chrono_counter")
    if let title = s["ipad_title"] as? String { self.title = title }
    elements = indexed.sorted { $0.0 < $1.0 }.map(\.1)
  }
  func load(_ url: URL) throws {
    let bytes = try Data(contentsOf: url, options: .mappedIfSafe)
    try decodeJSON(Gzip.process(bytes, compress: false))
    title = snapshot["ipad_title"] as? String ?? url.deletingPathExtension().lastPathComponent
    undoStates.removeAll()
    redoStates.removeAll()
    dirty = false
  }
  func write(_ url: URL) throws {
    let temp = try DocumentArchive(self).stage(beside: url)
    try DocumentArchive.publish(temp, to: url)
    fileURL = url
    dirty = false
  }
  func exportArchive(to url: URL) throws {
    if !dirty, let fileURL, FileManager.default.fileExists(atPath: fileURL.path) {
      if fileURL.standardizedFileURL == url.standardizedFileURL { return }
      let temp = url.deletingLastPathComponent().appendingPathComponent(".\(UUID().uuidString).tmp")
      defer { try? FileManager.default.removeItem(at: temp) }
      try FileManager.default.copyItem(at: fileURL, to: temp)
      try DocumentArchive.publish(temp, to: url)
    } else {
      try DocumentArchive.publish(DocumentArchive(self).stage(beside: url), to: url)
    }
  }
  func add(_ element: Element) {
    recordUndo(.removeLast(snapshot))
    storedElements.append(element)
    markChanged()
  }
  static func brushStyle(color: UIColor, width: Double, marker: Bool, styleName: String,
                         curve: String, seed: UInt64, density: Double) -> JSON {
    var style: JSON = [
      "stroke_width": width, "stroke_color": colorJSON(color), "fill_color": NSNull(),
      "pressure_curve": marker ? "const" : curve, "line_style": "solid",
      "line_cap": marker ? "straight" : "rounded",
    ]
    if styleName == "textured" {
      style["density"] = density
      style["seed"] = seed
    }
    return [marker ? "smooth" : styleName: style]
  }
  static func brush(
    _ points: [InkPoint], color: UIColor, width: Double, marker: Bool = false,
    preview: Bool = false, styleName: String = "smooth", curve: String = "linear", seed: UInt64 = 1,
    density: Double = 5
  ) -> Element {
    let style = brushStyle(color: color, width: width, marker: marker, styleName: styleName, curve: curve, seed: seed, density: density)
    return Element(
      raw: [
        "brushstroke": [
          "path": [
            "start": points[0].json,
            "segments": points.dropFirst().map { ["lineto": ["end": $0.json]] },
          ], "style": style,
        ]
      ], layer: marker ? "highlighter" : ["user_layer": 0], preview: preview)
  }
  static func shape(
    _ kind: String, start: CGPoint, end: CGPoint, color: UIColor, width: Double, fill: Bool = false,
    styleName: String = "smooth", seed: UInt64 = 1
  ) -> Element {
    let r = CGRect(
      x: min(start.x, end.x), y: min(start.y, end.y), width: abs(end.x - start.x),
      height: abs(end.y - start.y))
    var data: JSON = [
      "start": [start.x, start.y], (kind == "arrow" ? "tip" : "end"): [end.x, end.y],
    ]
    if kind == "rect" || kind == "ellipse" {
      data = ["affine": [1, 0, 0, 1, r.midX, r.midY]]
      if kind == "rect" {
        data["cuboid"] = ["half_extents": [r.width / 2, r.height / 2]]
      } else {
        data["radii"] = [r.width / 2, r.height / 2]
      }
    }
    var style: JSON = [
      "stroke_width": width, "stroke_color": colorJSON(color),
      "fill_color": fill ? colorJSON(color.withAlphaComponent(0.15)) : NSNull(),
      "pressure_curve": "const", "line_style": "solid", "line_cap": "rounded",
    ]
    style["seed"] = seed
    return Element(raw: ["shapestroke": ["shape": [kind: data], "style": [styleName: style]]])
  }
  static func text(_ text: String, at p: CGPoint, color: UIColor, size: Double) -> Element {
    Element(raw: [
      "textstroke": [
        "text": text, "affine": [1, 0, 0, 1, p.x, p.y],
        "text_style": [
          "font_family": "sans-serif", "font_size": size, "font_weight": 400,
          "font_style": "regular", "color": colorJSON(color), "max_width": 600,
          "alignment": "start", "ranged_text_attributes": [],
        ],
      ]
    ])
  }
}

/// Copy-on-write raw geometry plus reusable render caches, like the upstream
/// shared store snapshots. A stroke never serializes the whole document for undo.
struct HistoryElement {
  let original: Element
  let revision: UInt64
  let payload: ElementPayload
  let layer: Any
  init(_ element: Element) {
    original = element
    revision = element.stateRevision
    payload = element.payload
    layer = element.layer
  }
  func restore() -> Element {
    if original.stateRevision == revision { return original }
    return Element(raw: payload.object, layer: layer, id: original.id)
  }
}
enum NoteHistory {
  case snapshot(JSON, [HistoryElement])
  case removeLast(JSON)
  case append(JSON, HistoryElement)
}
