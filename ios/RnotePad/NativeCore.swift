import UIKit

/// Display lists are composed by upstream Rust and painted using Core Graphics.
/// Keeping paths as vectors preserves sharpness at every zoom level and in PDFs.
final class NativeComposition {
  struct Command {
    var operation: String
    var path: CGPath
    var color: CGColor
    var transform: CGAffineTransform
    var width: CGFloat
    var cap: CGLineCap
    var join: CGLineJoin
    var miter: CGFloat
    var dash: [CGFloat]
    var dashOffset: CGFloat
  }
  let bounds: CGRect
  let commands: [Command]
  convenience init?(raw: JSON) {
    guard let data = try? JSONSerialization.data(withJSONObject: raw),
      let json = String(data: data, encoding: .utf8),
      let pointer = json.withCString({ rnote_compose_json($0) })
    else { return nil }
    defer { rnote_string_free(pointer) }
    let output = Data(String(cString: pointer).utf8)
    guard let result = try? JSONSerialization.jsonObject(with: output) as? JSON else { return nil }
    self.init(result: result)
  }
  init?(result: JSON) {
    guard result["error"] == nil, let rect = result["bounds"] as? [Double], rect.count == 4,
      let list = result["commands"] as? [JSON]
    else { return nil }
    bounds = CGRect(x: rect[0], y: rect[1], width: rect[2] - rect[0], height: rect[3] - rect[1])
    commands = list.map { item in
      let path = CGMutablePath()
      for p in item["path"] as? [[Double]] ?? [] {
        switch Int(p.first ?? -1) {
        case 0: if p.count == 3 { path.move(to: CGPoint(x: p[1], y: p[2])) }
        case 1: if p.count == 3 { path.addLine(to: CGPoint(x: p[1], y: p[2])) }
        case 2:
          if p.count == 5 {
            path.addQuadCurve(to: CGPoint(x: p[3], y: p[4]), control: CGPoint(x: p[1], y: p[2]))
          }
        case 3:
          if p.count == 7 {
            path.addCurve(
              to: CGPoint(x: p[5], y: p[6]), control1: CGPoint(x: p[1], y: p[2]),
              control2: CGPoint(x: p[3], y: p[4]))
          }
        case 4: path.closeSubpath()
        default: break
        }
      }
      let c = numbers(item["color"])
      let color = c.count == 4 ? UIColor(red: c[0], green: c[1], blue: c[2], alpha: c[3]) : .clear
      return Command(
        operation: item["op"] as? String ?? "", path: path, color: color.cgColor,
        transform: affine(["affine": item["transform"] ?? []]), width: number(item["width"], 1),
        cap: CGLineCap(rawValue: Int32(number(item["cap"]))) ?? .butt,
        join: CGLineJoin(rawValue: Int32(number(item["join"]))) ?? .miter,
        miter: number(item["miter"], 10), dash: numbers(item["dash"]).map { CGFloat($0) },
        dashOffset: number(item["dashOffset"]))
    }
  }
  func draw(_ c: CGContext) {
    for command in commands {
      if command.operation == "save" {
        c.saveGState()
        continue
      }
      if command.operation == "restore" {
        c.restoreGState()
        continue
      }
      c.saveGState()
      c.concatenate(command.transform)
      c.addPath(command.path)
      if command.operation == "stroke" {
        c.setStrokeColor(command.color)
        c.setLineWidth(command.width)
        c.setLineCap(command.cap)
        c.setLineJoin(command.join)
        c.setMiterLimit(command.miter)
        c.setLineDash(phase: command.dashOffset, lengths: command.dash)
        c.strokePath()
      } else {
        c.setFillColor(command.color)
        c.fillPath(using: command.operation == "evenodd" ? .evenOdd : .winding)
      }
      c.restoreGState()
    }
  }
  static func svgSize(_ data: Data) -> CGSize? {
    var width = 0.0
    var height = 0.0
    let ok = data.withUnsafeBytes {
      rnote_svg_size($0.bindMemory(to: UInt8.self).baseAddress, data.count, &width, &height)
    }
    return ok ? CGSize(width: width, height: height) : nil
  }
  static func svg(_ data: Data, maxDimension: UInt32 = 1800) -> UIImage? {
    var count = 0
    let pointer = data.withUnsafeBytes { p in
      rnote_svg_png(p.bindMemory(to: UInt8.self).baseAddress, data.count, maxDimension, &count)
    }
    guard let pointer, count > 0 else { return nil }
    defer { rnote_bytes_free(pointer, count) }
    return UIImage(data: Data(bytes: pointer, count: count))
  }
}

extension NativeComposition {
  static func pdfPages(_ data: Data) throws -> [JSON] {
    let pointer = data.withUnsafeBytes { p in
      rnote_pdf_pages(p.bindMemory(to: UInt8.self).baseAddress, data.count)
    }
    guard let pointer else { throw RnoteError(message: "Could not convert PDF.") }
    defer { rnote_string_free(pointer) }
    guard
      let result = try JSONSerialization.jsonObject(with: Data(String(cString: pointer).utf8))
        as? JSON
    else { throw RnoteError(message: "Invalid PDF conversion result.") }
    if let error = result["error"] as? String { throw RnoteError(message: error) }
    guard let pages = result["pages"] as? [JSON], !pages.isEmpty else {
      throw RnoteError(message: "The PDF contains no readable pages.")
    }
    return pages
  }
}

extension NativeComposition {
  static func model(_ samples: [InkPoint], mode: Int = 2) -> JSON? {
    guard samples.count > 2 else { return nil }
    let values = samples.map { p -> JSON in
      var value = p.json
      value["time"] = p.time
      return value
    }
    guard let data = try? JSONSerialization.data(withJSONObject: values),
      let text = String(data: data, encoding: .utf8),
      let pointer = text.withCString({ rnote_build_path($0, Int32(mode)) })
    else { return nil }
    defer { rnote_string_free(pointer) }
    guard
      let value = try? JSONSerialization.jsonObject(with: Data(String(cString: pointer).utf8))
        as? JSON, value["error"] == nil
    else { return nil }
    return value
  }
}

extension NativeComposition {
  static func buildShape(_ input: JSON) -> JSON? {
    guard let data = try? JSONSerialization.data(withJSONObject: input),
      let text = String(data: data, encoding: .utf8),
      let pointer = text.withCString({ rnote_build_shape_json($0) })
    else { return nil }
    defer { rnote_string_free(pointer) }
    return try? JSONSerialization.jsonObject(with: Data(String(cString: pointer).utf8)) as? JSON
  }
  static func svgPDF(_ input: Data) -> Data? {
    var count = 0
    let pointer = input.withUnsafeBytes {
      rnote_svg_pdf($0.bindMemory(to: UInt8.self).baseAddress, input.count, &count)
    }
    guard let pointer, count > 0 else { return nil }
    defer { rnote_bytes_free(pointer, count) }
    return Data(bytes: pointer, count: count)
  }
}
