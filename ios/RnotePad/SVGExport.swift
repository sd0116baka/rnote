import UIKit

enum SVGExport {
  static func escape(_ value: String) -> String {
    value.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
      .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
  }
  static func scalar(_ n: Double) -> String {
    String(format: "%.5f", locale: Locale(identifier: "en_US_POSIX"), n)
  }
  static func matrix(_ t: CGAffineTransform) -> String {
    "matrix(\(affineJSON(t).map(scalar).joined(separator:" ")))"
  }
  static func color(_ c: CGColor) -> (String, Double) {
    let c = UIColor(cgColor: c)
    var r: CGFloat = 0
    var g: CGFloat = 0
    var b: CGFloat = 0
    var a: CGFloat = 0
    c.getRed(&r, green: &g, blue: &b, alpha: &a)
    return (String(format: "#%02x%02x%02x", Int(r * 255), Int(g * 255), Int(b * 255)), a)
  }
  static func path(_ p: CGPath) -> String {
    var text = ""
    p.applyWithBlock { pointer in
      let e = pointer.pointee
      func p(_ i: Int) -> String { "\(scalar(e.points[i].x)) \(scalar(e.points[i].y))" }
      switch e.type {
      case .moveToPoint: text += "M\(p(0))"
      case .addLineToPoint: text += "L\(p(0))"
      case .addQuadCurveToPoint: text += "Q\(p(0)) \(p(1))"
      case .addCurveToPoint: text += "C\(p(0)) \(p(1)) \(p(2))"
      case .closeSubpath: text += "Z"
      @unknown default: break
      }
    }
    return text
  }
  static func render(elements: [Element], bounds: CGRect, background: JSON) -> String {
    let paper = color(rgba(background["color"], fallback: .white).cgColor)
    var svg =
      "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"\(scalar(bounds.width))\" height=\"\(scalar(bounds.height))\" viewBox=\"\(scalar(bounds.minX)) \(scalar(bounds.minY)) \(scalar(bounds.width)) \(scalar(bounds.height))\">"
    svg +=
      "<rect x=\"\(scalar(bounds.minX))\" y=\"\(scalar(bounds.minY))\" width=\"\(scalar(bounds.width))\" height=\"\(scalar(bounds.height))\" fill=\"\(paper.0)\" fill-opacity=\"\(paper.1)\"/>"
    for e in elements {
      if let composed = e.composition {
        for cmd in composed.commands where ["stroke", "fill", "evenodd"].contains(cmd.operation) {
          let paint = color(cmd.color)
          let common =
            "d=\"\(path(cmd.path))\" transform=\"\(matrix(cmd.transform))\" opacity=\"\(scalar(paint.1))\""
          if cmd.operation == "stroke" {
            let cap = cmd.cap == .round ? "round" : cmd.cap == .square ? "square" : "butt"
            let join = cmd.join == .round ? "round" : cmd.join == .bevel ? "bevel" : "miter"
            svg +=
              "<path \(common) fill=\"none\" stroke=\"\(paint.0)\" stroke-width=\"\(scalar(cmd.width))\" stroke-linecap=\"\(cap)\" stroke-linejoin=\"\(join)\" stroke-miterlimit=\"\(scalar(cmd.miter))\" stroke-dasharray=\"\(cmd.dash.isEmpty ? "none":cmd.dash.map { scalar(Double($0)) }.joined(separator:" "))\" stroke-dashoffset=\"\(scalar(cmd.dashOffset))\"/>"
          } else {
            svg +=
              "<path \(common) fill=\"\(paint.0)\" fill-rule=\"\(cmd.operation == "evenodd" ? "evenodd":"nonzero")\"/>"
          }
        }
      } else if e.kind == "textstroke", let text = e.text {
        for (outline, paint) in TextOutlines.paths(text, in: e.localRect) {
          let color = color(paint)
          svg +=
            "<path d=\"\(path(outline))\" transform=\"\(matrix(e.transform))\" fill=\"\(color.0)\" opacity=\"\(scalar(color.1))\"/>"
        }
      } else {
        let data: Data?
        let mime: String
        if let source = e.body["svg_data"] as? String {
          data = Data(source.utf8)
          mime = "image/svg+xml"
        } else {
          data = e.image?.pngData()
          mime = "image/png"
        }
        if let data {
          let r = e.localRect
          svg +=
            "<image transform=\"\(matrix(e.transform))\" x=\"\(scalar(r.minX))\" y=\"\(scalar(r.minY))\" width=\"\(scalar(r.width))\" height=\"\(scalar(r.height))\" xlink:href=\"data:\(mime);base64,\(data.base64EncodedString())\"/>"
        }
      }
    }
    return svg + "</svg>"
  }
}
