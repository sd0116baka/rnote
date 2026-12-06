import PDFKit
import UIKit

/// Committed native strokes retain the exact input accepted by the Rust
/// composer. Editing materializes a dictionary; saves reuse the encoded value.
enum ElementPayload {
  case object(JSON)
  case composed(Data)

  var object: JSON {
    switch self {
    case let .object(value): return value
    case let .composed(data):
      // Only locally serialized JSON objects accepted by the composer enter this case.
      guard let value = try? JSONSerialization.jsonObject(with: data) as? JSON else {
        preconditionFailure("Invalid in-memory composer input")
      }
      return value
    }
  }
  func encoded() throws -> Data {
    switch self {
    case let .object(value): return try JSONSerialization.data(withJSONObject: value)
    case let .composed(data): return data
    }
  }
}

final class Element {
  weak var archiveChunk: ArchiveChunk?
  let id: UUID
  var stateRevision: UInt64 = 0
  private(set) var payload: ElementPayload
  private(set) var kind: String
  var raw: JSON {
    get { payload.object }
    set {
      archiveChunk?.valid = false
      payload = .object(newValue)
      kind = newValue.keys.first ?? "unknown"
      stateRevision &+= 1
    }
  }
  var layer: Any { didSet { archiveChunk?.valid = false; stateRevision &+= 1 } }
  var path = UIBezierPath()
  var ink: [InkPoint] = []
  var color = UIColor.black
  var fill: UIColor?
  var width: Double = 2
  var constant = false
  var transform = CGAffineTransform.identity
  private static let vectorCache: NSCache<NSString, UIImage> = {
    let cache = NSCache<NSString, UIImage>()
    cache.totalCostLimit = 96 * 1024 * 1024
    return cache
  }()
  private var bitmapImage: UIImage?
  private var vectorSource: String?
  var image: UIImage? {
    get {
      guard let source = vectorSource else { return bitmapImage }
      let key = id.uuidString as NSString
      if let cached = Self.vectorCache.object(forKey: key) { return cached }
      guard let image = NativeComposition.svg(Data(source.utf8)) else { return nil }
      Self.vectorCache.setObject(
        image, forKey: key, cost: Int(image.size.width * image.size.height) * 4)
      return image
    }
    set { bitmapImage = newValue }
  }
  var pdf: PDFDocument?
  private var compiledSVGSource: String?
  private var compiledSVGDocument: PDFDocument?
  var localRect = CGRect.zero
  var text: NSAttributedString?
  var supported = true
  var composition: NativeComposition?
  var isPreview = false
  var bounds: CGRect = .zero { didSet { archiveChunk?.valid = false } }
  init(raw: JSON, layer: Any = ["user_layer": 0], preview: Bool = false, id: UUID = UUID()) {
    self.id = id
    self.payload = .object(raw)
    self.kind = raw.keys.first ?? "unknown"
    self.layer = layer
    self.isPreview = preview
    rebuild()
  }
  var body: JSON { raw[kind] as? JSON ?? [:] }
  func rebuild() {
    composition = nil
    vectorSource = nil
    path = UIBezierPath()
    ink = []
    text = nil
    image = nil
    pdf = nil
    transform = .identity
    supported = true
    let b = body
    let styles = b["style"] as? JSON ?? [:]
    let style =
      styles["smooth"] as? JSON ?? styles["rough"] as? JSON ?? styles["textured"] as? JSON ?? [:]
    width = number(style["stroke_width"], 2)
    color = rgba(style["stroke_color"], fallback: .black)
    fill = (style["fill_color"] as? JSON).map { rgba($0) }
    constant = (style["pressure_curve"] as? String ?? "linear") == "const"
    switch kind {
    case "brushstroke":
      let p = b["path"] as? JSON ?? [:]
      let start = p["start"] as? JSON ?? [:]
      ink = [InkPoint(p: point(start["pos"]), pressure: number(start["pressure"], 0.5))]
      path.move(to: ink[0].p)
      for s in p["segments"] as? [JSON] ?? [] {
        let k = s.keys.first ?? ""
        let v = s[k] as? JSON ?? [:]
        let e = v["end"] as? JSON ?? [:]
        let end = point(e["pos"])
        let previous = ink.last!
        if k == "quadbezto" || k == "cubbezto" {
          let cp1 = point(v[k == "quadbezto" ? "cp" : "cp1"])
          let cp2 = point(v["cp2"])
          for i in 1...16 {
            let t = Double(i) / 16
            let u = 1 - t
            let p: CGPoint
            if k == "quadbezto" {
              p = CGPoint(
                x: u * u * previous.p.x + 2 * u * t * cp1.x + t * t * end.x,
                y: u * u * previous.p.y + 2 * u * t * cp1.y + t * t * end.y)
            } else {
              p = CGPoint(
                x: u * u * u * previous.p.x + 3 * u * u * t * cp1.x + 3 * u * t * t * cp2.x + t * t
                  * t * end.x,
                y: u * u * u * previous.p.y + 3 * u * u * t * cp1.y + 3 * u * t * t * cp2.y + t * t
                  * t * end.y)
            }
            ink.append(
              InkPoint(p: p, pressure: previous.pressure * (1 - t) + number(e["pressure"], 0.5) * t)
            )
          }
        } else {
          ink.append(InkPoint(p: end, pressure: number(e["pressure"], 0.5)))
        }
      }
      for p in ink.dropFirst() { path.addLine(to: p.p) }
    case "shapestroke":
      let shapes = b["shape"] as? JSON ?? [:]
      let k = shapes.keys.first ?? ""
      let s = shapes[k] as? JSON ?? [:]
      switch k {
      case "rect", "ellipse":
        let half = k == "rect" ? point((s["cuboid"] as? JSON)?["half_extents"]) : point(s["radii"])
        localRect = CGRect(x: -half.x, y: -half.y, width: half.x * 2, height: half.y * 2)
        path = k == "rect" ? UIBezierPath(rect: localRect) : UIBezierPath(ovalIn: localRect)
        path.apply(affine(s))
      case "line", "arrow", "quadbez", "cubbez":
        let a = point(s["start"])
        let z = point(s[k == "arrow" ? "tip" : "end"])
        path.move(to: a)
        if k == "quadbez" {
          path.addQuadCurve(to: z, controlPoint: point(s["cp"]))
        } else if k == "cubbez" {
          path.addCurve(to: z, controlPoint1: point(s["cp1"]), controlPoint2: point(s["cp2"]))
        } else {
          path.addLine(to: z)
          if k == "arrow" {
            let angle = atan2(z.y - a.y, z.x - a.x)
            let l = max(12, width * 4)
            for d in [-0.5, 0.5] {
              path.move(to: z)
              path.addLine(to: CGPoint(x: z.x - l * cos(angle + d), y: z.y - l * sin(angle + d)))
            }
          }
        }
      case "polyline", "polygon":
        let vertices =
          [numbers(s["start"])] + (s["path"] as? [[Double]] ?? s["vertices"] as? [[Double]] ?? [])
        for (i, p) in vertices.enumerated() {
          if i == 0 { path.move(to: point(p)) } else { path.addLine(to: point(p)) }
        }
        if k == "polygon" { path.close() }
      default: supported = false
      }
    case "textstroke":
      transform = affine(b)
      let style = b["text_style"] as? JSON ?? [:]
      text = Self.attributedText(b["text"] as? String ?? "", style: style)
      let maxWidth = number(style["max_width"], 600)
      let r = text!.boundingRect(
        with: CGSize(width: maxWidth, height: 100000),
        options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
      localRect = CGRect(x: 0, y: 0, width: max(1, r.width + 2), height: max(1, r.height + 2))
      path = UIBezierPath(rect: localRect)
      path.apply(transform)
    case "bitmapimage", "vectorimage":
      let rect = b["rectangle"] as? JSON ?? [:]
      transform = affine(rect)
      let half = point((rect["cuboid"] as? JSON)?["half_extents"])
      localRect = CGRect(x: -half.x, y: -half.y, width: half.x * 2, height: half.y * 2)
      path = UIBezierPath(rect: localRect)
      path.apply(transform)
      if kind == "bitmapimage", let bitmap = b["image"] as? JSON,
        let encoded = bitmap["data"] as? String, let data = Data(base64Encoded: encoded)
      {
        let w = Int(number(bitmap["pixel_width"]))
        let h = Int(number(bitmap["pixel_height"]))
        if w > 0, h > 0, w < 20000, h < 20000, data.count == w * h * 4,
          let provider = CGDataProvider(data: data as CFData),
          let cg = CGImage(
            width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: w * 4,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
            provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
        {
          image = UIImage(cgImage: cg)
        }
      } else if kind == "vectorimage", let svg = b["svg_data"] as? String {
        vectorSource = svg
        if compiledSVGSource != svg {
          compiledSVGSource = svg
          compiledSVGDocument = NativeComposition.svgPDF(Data(svg.utf8)).flatMap {
            PDFDocument(data: $0)
          }
        }
        pdf = compiledSVGDocument
        supported = pdf != nil
      } else {
        supported = false
      }
    default: supported = false
    }
    bounds = path.bounds.insetBy(dx: -max(width / 2, 1), dy: -max(width / 2, 1))
    if bounds.isEmpty || bounds.isInfinite || bounds.isNull {
      bounds = CGRect(x: 0, y: 0, width: 100, height: 40)
    }
    if let data = b["ipad_pdf_data"] as? String, let bytes = Data(base64Encoded: data) {
      pdf = PDFDocument(data: bytes)
    }
    if !isPreview && (kind == "brushstroke" || kind == "shapestroke"),
      let data = try? payload.encoded(), let native = NativeComposition(data: data)
    {
      payload = .composed(data)
      composition = native
      bounds = native.bounds
      supported = true
    }
  }
  func draw(_ c: CGContext, vector: Bool = false) {
    c.saveGState()
    defer { c.restoreGState() }
    if let page = pdf?.page(at: 0) {
      c.concatenate(transform)
      let pageRect = page.bounds(for: .mediaBox)
      c.translateBy(x: localRect.minX, y: localRect.maxY)
      c.scaleBy(x: localRect.width / pageRect.width, y: -localRect.height / pageRect.height)
      c.translateBy(x: -pageRect.minX, y: -pageRect.minY)
      page.draw(with: .mediaBox, to: c)
      return
    }
    if let composition {
      composition.draw(c)
      return
    }
    if kind == "textstroke" {
      c.concatenate(transform)
      text?.draw(in: localRect)
      return
    }
    if let image {
      c.concatenate(transform)
      image.draw(in: localRect)
      return
    }
    if !supported {
      UIColor.systemOrange.withAlphaComponent(0.12).setFill()
      UIBezierPath(rect: bounds).fill()
      ("Unsupported \(kind) — preserved" as NSString).draw(
        in: bounds,
        withAttributes: [
          .font: UIFont.systemFont(ofSize: 12), .foregroundColor: UIColor.systemOrange,
        ])
      return
    }
    if !ink.isEmpty {
      c.setAlpha(color.cgColor.alpha)
      c.beginTransparencyLayer(auxiliaryInfo: nil)
      c.setStrokeColor(color.withAlphaComponent(1).cgColor)
      c.setFillColor(color.withAlphaComponent(1).cgColor)
      c.setLineCap(.round)
      c.setLineJoin(.round)
      for i in ink.indices {
        let p = ink[i]
        let w = max(0.15, width * (constant ? 1 : max(0.05, p.pressure)))
        if i == 0 {
          c.fillEllipse(in: CGRect(x: p.p.x - w / 2, y: p.p.y - w / 2, width: w, height: w))
        } else {
          c.setLineWidth(w)
          c.move(to: ink[i - 1].p)
          c.addLine(to: p.p)
          c.strokePath()
        }
      }
      c.endTransparencyLayer()
    } else {
      if let fill {
        fill.setFill()
        path.fill()
      }
      color.setStroke()
      path.lineWidth = width
      path.lineCapStyle = .round
      path.lineJoinStyle = .round
      path.stroke()
    }
  }
  func hit(_ p: CGPoint, tolerance: Double) -> Bool {
    guard bounds.insetBy(dx: -tolerance, dy: -tolerance).contains(p) else { return false }
    if kind == "bitmapimage" || kind == "textstroke" || kind == "vectorimage" { return true }
    return path.cgPath.copy(
      strokingWithWidth: max(width, 1) + tolerance * 2, lineCap: .round, lineJoin: .round,
      miterLimit: 10
    ).contains(p) || (fill != nil && path.contains(p))
  }
  func apply(_ t: CGAffineTransform) {
    func mapped(_ value: Any, key: String = "") -> Any {
      if ["pos", "start", "end", "tip", "cp", "cp1", "cp2", "path"].contains(key),
        let a = value as? [Any], a.count == 2
      {
        let p = point(a).applying(t)
        return [p.x, p.y]
      }
      if var dict = value as? JSON {
        if dict["affine"] != nil || dict["transform"] != nil {
          dict["affine"] = affineJSON(affine(dict).concatenating(t))
          dict.removeValue(forKey: "transform")
          return dict
        }
        for (k, v) in dict { dict[k] = mapped(v, key: k) }
        return dict
      }
      if let a = value as? [Any] { return a.map { mapped($0, key: key) } }
      return value
    }
    raw = mapped(raw) as? JSON ?? raw
    rebuild()
  }
  static func vector(
    _ svg: String, at p: CGPoint, width: Double, intrinsic: CGSize? = nil, pdfData: Data? = nil
  ) throws -> Element {
    let size: CGSize
    if let intrinsic {
      size = intrinsic
    } else {
      guard let intrinsic = NativeComposition.svgSize(Data(svg.utf8)) else {
        throw RnoteError(message: "Could not read this SVG.")
      }
      size = intrinsic
    }
    guard size.width > 0, size.height > 0 else {
      throw RnoteError(message: "The vector image has an invalid size.")
    }
    let height = width * size.height / size.width
    let rect: JSON = [
      "cuboid": ["half_extents": [width / 2, height / 2]],
      "affine": [1, 0, 0, 1, p.x + width / 2, p.y + height / 2],
    ]
    var body: JSON = [
      "svg_data": svg, "intrinsic_size": [size.width, size.height], "rectangle": rect,
    ]
    if let pdfData { body["ipad_pdf_data"] = pdfData.base64EncodedString() }
    return Element(raw: ["vectorimage": body], layer: "document")
  }
  static func bitmap(_ image: UIImage, at p: CGPoint, width: Double) throws -> Element {
    guard let cg = image.cgImage else { throw RnoteError(message: "Could not decode image.") }
    let w = cg.width
    let h = cg.height
    var bytes = Data(count: w * h * 4)
    let success = bytes.withUnsafeMutableBytes { buf -> Bool in
      guard
        let c = CGContext(
          data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
          space: CGColorSpaceCreateDeviceRGB(),
          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
      else { return false }
      c.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
      return true
    }
    guard success else { throw RnoteError(message: "Could not allocate image memory.") }
    let height = width * Double(h) / Double(w)
    let rect: JSON = [
      "cuboid": ["half_extents": [width / 2, height / 2]],
      "affine": [1, 0, 0, 1, p.x + width / 2, p.y + height / 2],
    ]
    return Element(
      raw: [
        "bitmapimage": [
          "image": [
            "data": bytes.base64EncodedString(), "pixel_width": w, "pixel_height": h,
            "memory_format": "R8g8b8a8Premultiplied", "rectangle": rect,
          ], "rectangle": rect,
        ]
      ], layer: "document")
  }
}
