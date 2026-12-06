import UIKit

// Tiles contain transparent ink in document coordinates. Paper and transient tools
// are painted by CanvasView, so a tile can be reused at any camera position.
final class InkTiles {
  private struct Key: Hashable {
    let level: Int, x: Int, y: Int
    var size: CGFloat { 256 / pow(2, CGFloat(level)) }
    var rect: CGRect { CGRect(x: CGFloat(x)*size, y: CGFloat(y)*size, width: size, height: size) }
    var parent: Key {
      Key(level: level-1, x: Int(floor(Double(x)/2)), y: Int(floor(Double(y)/2)))
    }
  }

  private struct Tile {
    var image: UIImage?
    var exact: Bool
    var used: Int
  }

  // Only immutable upstream display lists cross the worker boundary. PDFKit and
  // rich text stay on the editing thread.
  private let workers: OperationQueue = {
    let queue = OperationQueue()
    queue.name = "Rnote ink tiles"
    queue.qualityOfService = .userInitiated
    queue.maxConcurrentOperationCount = 2
    return queue
  }()
  private var cache: [Key: Tile] = [:]
  private var jobs: [Key: BlockOperation] = [:]
  private weak var document: NoteDocument?
  private var generation = -1
  private var count = 0
  private var frame = 0
  private var displayScale: CGFloat = 0
  var didRefine: (() -> Void)?
  var pending: Bool { !jobs.isEmpty }

  func clear() {
    for operation in jobs.values { operation.cancel() }
    jobs.removeAll()
    cache.removeAll()
    generation = -1
  }

  private static func raster(_ rect: CGRect, scale: CGFloat, _ draw: (CGContext) -> Void) -> UIImage {
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.preferredRange = .standard
    return UIGraphicsImageRenderer(size: rect.size, format: format).image { renderer in
      let c = renderer.cgContext
      c.translateBy(x: -rect.minX, y: -rect.minY)
      draw(c)
    }
  }

  private func synchronize(_ doc: NoteDocument, index: StrokeIndex, scale: CGFloat) {
    index.synchronize(doc)
    if document !== doc || generation != doc.geometryGeneration || displayScale != scale || count > doc.elements.count {
      clear()
      document = doc
      generation = doc.geometryGeneration
      displayScale = scale
    } else if count < doc.elements.count {
      for i in count..<doc.elements.count {
        let e = doc.elements[i]
        // A new highlighter or lower-layer pen can overlap existing ink. Repaint
        // that region in desktop chronology, including anti-aliased edge pixels.
        for key in Array(cache.keys) {
          let resolution = scale * pow(2, CGFloat(key.level))
          let margin = 2 / resolution
          let expanded = e.bounds.insetBy(dx: -margin, dy: -margin)
          let pixels = expanded.applying(CGAffineTransform(scaleX: resolution, y: resolution)).integral
          let dirty = key.rect.intersection(pixels.applying(CGAffineTransform(scaleX: 1/resolution, y: 1/resolution)))
          guard !dirty.isNull, !dirty.isEmpty else { continue }
          jobs.removeValue(forKey: key)?.cancel()
          guard let tile = cache[key], tile.exact, tile.used == frame else {
            cache.removeValue(forKey: key)
            continue
          }
          let keys = index.keys(in: dirty)
          let image = Self.raster(key.rect, scale: resolution) { c in
            tile.image?.draw(in: key.rect)
            c.clip(to: dirty)
            c.clear(dirty)
            for key in keys { doc.elements[key].draw(c) }
          }
          cache[key] = Tile(image: image, exact: true, used: frame)
        }
      }
    }
    count = doc.elements.count
  }

  func draw(_ doc: NoteDocument, index: StrokeIndex, visible: CGRect, zoom: CGFloat,
            scale: CGFloat, hidden: UUID?) {
    synchronize(doc, index: index, scale: scale)
    frame += 1
    let level = Int(ceil(log2(zoom)))
    let size = 256 / pow(2, CGFloat(level))
    let lower = CGPoint(x: floor(visible.minX/size), y: floor(visible.minY/size))
    let upper = CGPoint(x: ceil(visible.maxX/size), y: ceil(visible.maxY/size))
    // Imported camera coordinates need not fit in an integer tile address.
    guard let minX = Int(exactly: lower.x), let minY = Int(exactly: lower.y),
          let endX = Int(exactly: upper.x), let endY = Int(exactly: upper.y),
          endX > minX, endY > minY else { return }
    var wanted = Set<Key>()
    for y in minY..<endY {
      for x in minX..<endX { wanted.insert(Key(level: level, x: x, y: y)) }
    }
    for key in Array(jobs.keys) where !wanted.contains(key) { jobs.removeValue(forKey: key)?.cancel() }
    for key in wanted {
      if cache[key]?.exact != true && jobs[key] == nil {
        prepare(key, doc: doc, index: index, hidden: hidden)
      }
      cache[key]?.used = frame
      cache[key]?.image?.draw(in: key.rect)
    }
    // Retina RGBA tiles are 1 MiB each on iPad. Keep the current viewport and
    // evict the least recently drawn tiles first.
    let excess = cache.count - max(64, wanted.count)
    if excess > 0 {
      let old = cache.keys.filter { !wanted.contains($0) }.sorted { cache[$0]!.used < cache[$1]!.used }
      for key in old.prefix(excess) { cache.removeValue(forKey: key) }
    }
  }

  private func prepare(_ key: Key, doc: NoteDocument, index: StrokeIndex, hidden: UUID?) {
    let rect = key.rect
    let elements = index.keys(in: rect).map { doc.elements[$0] }.filter { hidden == nil || $0.id != hidden }
    guard !elements.isEmpty else {
      cache[key] = Tile(image: nil, exact: true, used: frame)
      return
    }
    let scale = displayScale * pow(2, CGFloat(key.level))
    let paths = elements.compactMap(\.composition)
    if paths.count != elements.count || elements.count < 12 {
      cache[key] = Tile(image: Self.raster(rect, scale: scale) { c in
        for e in elements { e.draw(c) }
      }, exact: true, used: frame)
      return
    }
    if cache[key]?.image == nil {
      let previewScale = scale / 4
      let image: UIImage
      if let coarse = cache[key.parent], coarse.exact, let parent = coarse.image {
        image = Self.raster(rect, scale: previewScale) { _ in parent.draw(in: key.parent.rect) }
      } else {
        image = Self.raster(rect, scale: previewScale) { c in
          for e in elements {
            if !e.ink.isEmpty {
              c.setLineWidth(e.width)
              c.setLineCap(.round)
              c.setStrokeColor(e.color.cgColor)
              c.addPath(e.path.cgPath)
              c.strokePath()
            } else { e.draw(c) }
          }
        }
      }
      cache[key] = Tile(image: image, exact: false, used: frame)
    }
    let operation = BlockOperation()
    jobs[key] = operation
    operation.addExecutionBlock { [weak self, weak operation] in
      guard let operation, !operation.isCancelled else { return }
      let image = Self.raster(rect, scale: scale) { c in
        for path in paths {
          if operation.isCancelled { break }
          path.draw(c)
        }
      }
      DispatchQueue.main.async {
        guard let self, self.jobs[key] === operation else { return }
        self.jobs.removeValue(forKey: key)
        self.cache[key] = Tile(image: image, exact: true, used: self.frame)
        self.didRefine?()
      }
    }
    workers.addOperation(operation)
  }
}
