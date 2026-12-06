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
  private struct Overview {
    let image: UIImage
    let rect: CGRect
    let count: Int
  }
  private var overview: Overview?
  private var overviewJob: BlockOperation?
  private var overviewDirty = CGRect.null
  private var overviewUnavailable = false
  private var lastZoom: CGFloat?
  private var zoomPause: DispatchWorkItem?
  var didRefine: (() -> Void)?
  var pending: Bool { !jobs.isEmpty || zoomPause != nil }

  func clear() {
    for operation in jobs.values { operation.cancel() }
    jobs.removeAll()
    overviewJob?.cancel()
    overviewJob = nil
    overview = nil
    overviewDirty = .null
    overviewUnavailable = false
    lastZoom = nil
    zoomPause?.cancel()
    zoomPause = nil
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
        overviewDirty = overviewDirty.union(e.bounds)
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

  /// Build the navigation preview from the same immutable desktop display lists.
  /// Mixed documents also keep their exact PDF and text tiles.
  private func updateOverview(_ doc: NoteDocument, index: StrokeIndex) {
    guard count >= 1000, overviewJob == nil, !overviewUnavailable, overview?.count != count else { return }
    let previous = overview
    let rect = (previous?.rect ?? .null).union(previous == nil ? doc.paperRect : overviewDirty)
    // Match a tile resolution exactly so a sufficiently detailed overview
    // can remain the final image at fit-to-page scale.
    let scale = min(2, pow(2, floor(log2(2560 / max(1, rect.width, rect.height)))))
    guard scale.isFinite, scale > 0, rect.width * scale >= 1, rect.height * scale >= 1 else { return }
    let patch = previous?.rect == rect ? overviewDirty.insetBy(dx: -2/scale, dy: -2/scale) : rect
    let keys = index.keys(in: patch)
    let paths = keys.compactMap { doc.elements[$0].composition }
    guard paths.count == keys.count else {
      overviewUnavailable = true
      overview = nil
      return
    }
    let capturedCount = count
    let work = BlockOperation()
    overviewJob = work
    work.addExecutionBlock { [weak self, weak work] in
      guard let work, !work.isCancelled else { return }
      let image = Self.raster(rect, scale: scale) { c in
        if let previous, previous.rect == rect {
          previous.image.draw(in: rect)
          c.clip(to: patch)
          c.clear(patch)
        }
        for path in paths {
          if work.isCancelled { return }
          path.draw(c)
        }
      }
      DispatchQueue.main.async {
        guard let self, self.overviewJob === work, let doc = self.document else { return }
        self.overviewJob = nil
        self.overview = Overview(image: image, rect: rect, count: capturedCount)
        self.overviewDirty = doc.elements.dropFirst(capturedCount).reduce(.null) { $0.union($1.bounds) }
        self.didRefine?()
      }
    }
    workers.addOperation(work)
  }

  func panImage(for doc: NoteDocument, at scale: CGFloat) -> (image: UIImage, rect: CGRect)? {
    guard document === doc, generation == doc.geometryGeneration, let overview,
          overview.count == doc.elements.count, overview.image.scale >= scale else { return nil }
    return (overview.image, overview.rect)
  }

  private func showOverview(in rect: CGRect) {
    guard let overview, let c = UIGraphicsGetCurrentContext() else { return }
    c.saveGState()
    c.clip(to: rect)
    overview.image.draw(in: overview.rect)
    c.restoreGState()
  }

  func draw(_ doc: NoteDocument, index: StrokeIndex, visible: CGRect, zoom: CGFloat,
            scale: CGFloat, hidden: UUID?) {
    synchronize(doc, index: index, scale: scale)
    let zoomChanged = lastZoom != nil && lastZoom != zoom
    if lastZoom == nil || zoomChanged {
      if hidden == nil { updateOverview(doc, index: index) }
      if zoomChanged && overview != nil {
        zoomPause?.cancel()
        let work = DispatchWorkItem { [weak self] in
          self?.zoomPause = nil
          self?.didRefine?()
        }
        zoomPause = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.08, execute: work)
      }
    }
    lastZoom = zoom
    frame += 1
    let level = Int(ceil(log2(zoom)))
    let size = 256 / pow(2, CGFloat(level))
    let lower = CGPoint(x: floor(visible.minX/size), y: floor(visible.minY/size))
    let upper = CGPoint(x: ceil(visible.maxX/size), y: ceil(visible.maxY/size))
    // Imported camera coordinates need not fit in an integer tile address.
    guard let minX = Int(exactly: lower.x), let minY = Int(exactly: lower.y),
          let endX = Int(exactly: upper.x), let endY = Int(exactly: upper.y),
          endX > minX, endY > minY else { return }
    if let overview, hidden == nil, !overviewDirty.intersects(visible),
       zoomPause != nil || overview.image.scale >= zoom * scale {
      if overview.image.scale >= zoom * scale {
        zoomPause?.cancel()
        zoomPause = nil
      }
      for job in jobs.values { job.cancel() }
      jobs.removeAll()
      showOverview(in: visible)
      return
    }
    var wanted = Set<Key>()
    for y in minY..<endY {
      for x in minX..<endX { wanted.insert(Key(level: level, x: x, y: y)) }
    }
    for key in Array(jobs.keys) where !wanted.contains(key) { jobs.removeValue(forKey: key)?.cancel() }
    var overviewRects: [CGRect] = []
    for key in wanted {
      if zoomPause != nil, hidden == nil, cache[key]?.exact != true, overview != nil,
         !overviewDirty.intersects(key.rect) {
        overviewRects.append(key.rect)
        continue
      }
      if cache[key]?.exact != true && jobs[key] == nil {
        prepare(key, doc: doc, index: index, hidden: hidden)
      }
      cache[key]?.used = frame
      if let tile = cache[key], let image = tile.image {
        image.draw(in: key.rect)
      } else if cache[key]?.exact == false { overviewRects.append(key.rect) }
    }
    if !overviewRects.isEmpty, let overview, let c = UIGraphicsGetCurrentContext() {
      c.saveGState()
      c.clip(to: overviewRects)
      overview.image.draw(in: overview.rect)
      c.restoreGState()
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
    if hidden == nil && overview != nil && !overviewDirty.intersects(rect) {
      cache[key] = Tile(image: nil, exact: false, used: frame)
    } else if cache[key]?.image == nil {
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
