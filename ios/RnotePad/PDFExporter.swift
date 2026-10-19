import UIKit

enum PDFExporter {
  /// Rnote canvas units follow document DPI; PDF user-space units are 1/72 inch.
  static func write(
    to url: URL, bounds: CGRect, dpi: Double, pageSize: CGSize? = nil, draw: (CGContext) -> Void
  ) throws {
    let scale = 72 / max(dpi, 1)
    let size = pageSize ?? bounds.size
    let pages = pageSize.map { max(1, Int(ceil(bounds.height / $0.height))) } ?? 1
    guard pages <= 2000 else {
      throw RnoteError(message: "This export contains more than 2,000 pages.")
    }
    let renderer = UIGraphicsPDFRenderer(
      bounds: CGRect(x: 0, y: 0, width: size.width * scale, height: size.height * scale))
    try renderer.writePDF(to: url) { context in
      for index in 0..<pages {
        context.beginPage()
        context.cgContext.scaleBy(x: scale, y: scale)
        context.cgContext.translateBy(x: 0, y: -Double(index) * size.height)
        draw(context.cgContext)
      }
    }
  }
}
