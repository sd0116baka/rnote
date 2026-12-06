import UIKit

/// Retains the upstream builder and paints only its newly emitted segments.
final class LiveInk {
  private let pen: OpaquePointer
  private let style: JSON
  private let marker: Bool
  private let width: CGFloat
  private let scale: CGFloat
  private let root = CALayer()
  private let tip = CAShapeLayer()
  private var end: CGPoint
  private struct Key: Hashable { let x, y: Int }
  private var tiles: [Key: (layer: CALayer, image: UIImage)] = [:]

  init?(first: InkPoint, canvas: CanvasView, seed: UInt64) {
    let marker = canvas.tool == .marker
    self.marker = marker
    width = canvas.inkWidth
    scale = max(0.1, canvas.zoom * canvas.contentScaleFactor)
    func makeStyle(_ color: UIColor) -> JSON {
      NoteDocument.brushStyle(
        color: color, width: canvas.inkWidth, marker: marker,
        styleName: canvas.brushStyle, curve: canvas.pressureCurve, seed: seed,
        density: canvas.textureDensity)
    }
    style = makeStyle(canvas.inkColor)
    let opaque = canvas.inkColor.withAlphaComponent(1)
    guard let data = try? JSONSerialization.data(withJSONObject: makeStyle(opaque)),
      let text = String(data: data, encoding: .utf8),
      let pen = text.withCString({ rnote_live_new(Self.sample(first), Int32(canvas.pathMode), $0) })
    else { return nil }
    self.pen = pen
    end = first.p
    root.anchorPoint = .zero
    root.opacity = Float(canvas.inkColor.cgColor.alpha)
    root.allowsGroupOpacity = true
    root.masksToBounds = true
    root.name = "Active Pencil stroke"
    tip.strokeColor = opaque.cgColor
    tip.fillColor = opaque.cgColor
    tip.lineCap = .round
    tip.zPosition = 1
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    root.addSublayer(tip)
    canvas.layer.addSublayer(root)
    updateCamera(canvas)
    updateTip(first)
    CATransaction.commit()
  }

  deinit {
    rnote_live_free(pen)
    root.removeFromSuperlayer()
  }

  func updateCamera(_ canvas: CanvasView) {
    let visible = canvas.visibleWorld
    let clip =
      canvas.document.config["layout"] as? String == "fixed_size"
      ? visible.intersection(canvas.document.paperRect) : visible
    root.isHidden = clip.isNull
    guard !clip.isNull else { return }
    root.bounds = clip
    root.position = canvas.screen(clip.origin)
    root.setAffineTransform(CGAffineTransform(scaleX: canvas.zoom, y: canvas.zoom))
  }

  private static func sample(_ point: InkPoint) -> RnoteSample {
    RnoteSample(x: point.p.x, y: point.p.y, pressure: point.pressure, time: point.time)
  }

  func append(_ points: ArraySlice<InkPoint>, canvas: CanvasView) {
    guard let last = points.last else { return }
    let samples = points.map(Self.sample)
    let result = samples.withUnsafeBufferPointer { rnote_live_push(pen, $0.baseAddress, $0.count) }
    CATransaction.begin()
    CATransaction.setDisableActions(true)
    defer { CATransaction.commit() }
    updateCamera(canvas)
    if let result {
      defer { rnote_string_free(result) }
      if let value = try? JSONSerialization.jsonObject(with: Data(String(cString: result).utf8))
        as? JSON,
        let part = NativeComposition(result: value)
      {
        paint(part, visible: root.bounds)
        end = point(value["end"])
      }
    }
    updateTip(last)
  }

  private func updateTip(_ sample: InkPoint) {
    let diameter = max(0.15, width * (marker ? 1 : max(0.05, sample.pressure)))
    let path = CGMutablePath()
    if end == sample.p {
      path.addEllipse(
        in: CGRect(
          x: end.x - diameter / 2, y: end.y - diameter / 2, width: diameter, height: diameter))
      tip.lineWidth = 0
    } else {
      path.move(to: end)
      path.addLine(to: sample.p)
      tip.lineWidth = diameter
    }
    tip.path = path
  }

  private func paint(_ part: NativeComposition, visible: CGRect) {
    let area = part.bounds.insetBy(dx: -1 / scale, dy: -1 / scale).intersection(visible)
    let side = 192 / scale
    guard !area.isNull, !area.isEmpty,
      let x0 = Int(exactly: floor(area.minX / side)),
      let x1 = Int(exactly: floor(area.maxX / side)),
      let y0 = Int(exactly: floor(area.minY / side)), let y1 = Int(exactly: floor(area.maxY / side))
    else { return }
    let format = UIGraphicsImageRendererFormat()
    format.scale = scale
    format.preferredRange = .standard
    for y in y0...y1 {
      for x in x0...x1 {
        let key = Key(x: x, y: y)
        let rect = CGRect(x: CGFloat(x) * side, y: CGFloat(y) * side, width: side, height: side)
        let tile: CALayer
        let previous = tiles[key]
        if let previous {
          tile = previous.layer
        } else {
          tile = CALayer()
          tile.frame = rect
          root.addSublayer(tile)
        }
        let image = UIGraphicsImageRenderer(size: rect.size, format: format).image { renderer in
          previous?.image.draw(in: CGRect(origin: .zero, size: rect.size))
          renderer.cgContext.translateBy(x: -rect.minX, y: -rect.minY)
          part.draw(renderer.cgContext)
        }
        tile.contents = image.cgImage
        tiles[key] = (tile, image)
      }
    }
  }

  func finish() -> Element? {
    guard let result = rnote_live_finish(pen) else { return nil }
    defer { rnote_string_free(result) }
    guard
      let path = try? JSONSerialization.jsonObject(with: Data(String(cString: result).utf8))
        as? JSON
    else { return nil }
    return Element(
      raw: ["brushstroke": ["path": path, "style": style]],
      layer: marker ? "highlighter" : ["user_layer": 0])
  }
}
