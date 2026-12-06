import UIKit

/// The Rust tree uses the document array index as the chronological key.
final class StrokeIndex {
  private var tree: OpaquePointer?
  private weak var indexedDocument: NoteDocument?
  private var generation = -1
  private(set) var count = 0

  deinit { if let tree { rnote_index_free(tree) } }

  func invalidate() { generation = -1 }

  @discardableResult
  func synchronize(_ document: NoteDocument) -> Bool {
    if indexedDocument !== document || generation != document.geometryGeneration || count > document.elements.count {
      if let tree { rnote_index_free(tree) }
      let entries = document.elements.map(Self.entry)
      tree = entries.withUnsafeBufferPointer { rnote_index_new($0.baseAddress, $0.count) }
      indexedDocument = document
      generation = document.geometryGeneration
      count = entries.count
      return true
    }
    if let tree {
      for element in document.elements[count...] { rnote_index_add(tree, Self.entry(element)) }
    }
    count = document.elements.count
    return false
  }

  func keys(in rect: CGRect?) -> [Int] {
    guard let tree else { return [] }
    let r = rect ?? .zero
    let area = RnoteSpatialEntry(x0: r.minX, y0: r.minY, x1: r.maxX, y1: r.maxY, layer: 0)
    var length = 0
    guard let keys = rnote_index_query(tree, area, rect == nil, &length) else { return [] }
    defer { rnote_index_results_free(keys, length) }
    return Array(UnsafeBufferPointer(start: keys, count: length))
  }

  private static func entry(_ element: Element) -> RnoteSpatialEntry {
    let layer: Int64
    switch element.layer as? String {
    case "document", "Document": layer = -3
    case "image", "Image": layer = -2
    case "highlighter", "Highlighter": layer = -1
    default:
      let value = element.layer as? JSON
      layer = Int64(UInt32(clamping: (value?["user_layer"] as? NSNumber ?? value?["UserLayer"] as? NSNumber)?.int64Value ?? 0))
    }
    let r = element.bounds
    return RnoteSpatialEntry(x0: r.minX, y0: r.minY, x1: r.maxX, y1: r.maxY, layer: layer)
  }
}
