import PDFKit
import UIKit

enum ImportedContent {
  case document(NoteDocument)
  case elements([Element])
}
enum DocumentImporter {
  static func read(_ url: URL, at position: CGPoint, library: URL) throws -> ImportedContent {
    let access = url.startAccessingSecurityScopedResource()
    defer { if access { url.stopAccessingSecurityScopedResource() } }
    switch url.pathExtension.lowercased() {
    case "rnote":
      let doc = NoteDocument()
      try doc.load(url)
      let destination = NoteDocument.availableURL(in: library, title: doc.title)
      try doc.write(destination)
      return .document(doc)
    case "pdf":
      let data = try Data(contentsOf: url)
      let pages = try NativeComposition.pdfPages(data)
      let pdf = PDFDocument(data: data)
      var elements: [Element] = []
      var position = position
      for (i, page) in pages.enumerated() {
        let size = CGSize(width: number(page["width"]), height: number(page["height"]))
        guard let svg = page["svg"] as? String, size.width > 0, size.height > 0 else {
          throw RnoteError(message: "PDF page \(i+1) has invalid dimensions.")
        }
        let single = PDFDocument()
        if let page = pdf?.page(at: i) { single.insert(page, at: 0) }
        let element = try Element.vector(
          svg, at: position, width: 794, intrinsic: size, pdfData: single.dataRepresentation())
        guard element.supported else {
          throw RnoteError(message: "PDF page \(i+1) could not be rendered.")
        }
        elements.append(element)
        position.y += 794 * size.height / size.width + 24
      }
      return .elements(elements)
    case "svg":
      let svg = try String(contentsOf: url, encoding: .utf8)
      return .elements([try Element.vector(svg, at: position, width: 600)])
    default:
      guard let image = UIImage(contentsOfFile: url.path) else {
        throw RnoteError(message: "Choose a Rnote file, PDF, SVG or bitmap image.")
      }
      return .elements([try Element.bitmap(image, at: position, width: min(600, image.size.width))])
    }
  }
}
