import UIKit
import UniformTypeIdentifiers

extension EditorController: UIDropInteractionDelegate {
  func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
    session.items.count == 1
      && session.hasItemsConforming(toTypeIdentifiers: [
        UTType.image.identifier, UTType.pdf.identifier, UTType.svg.identifier,
        UTType.plainText.identifier, "org.rnote.document",
      ])
  }
  func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession)
    -> UIDropProposal
  { UIDropProposal(operation: .copy) }
  func dropInteraction(_ interaction: UIDropInteraction, performDrop session: UIDropSession) {
    guard let provider = session.items.first?.itemProvider else { return }
    let location = canvas.world(session.location(in: canvas))
    if provider.canLoadObject(ofClass: UIImage.self) {
      provider.loadObject(ofClass: UIImage.self) { [weak self] object, error in
        DispatchQueue.main.async {
          guard let self else { return }
          if let error {
            self.showError(error)
          } else if let image = object as? UIImage {
            do {
              self.document.add(
                try Element.bitmap(image, at: location, width: min(600, image.size.width)))
            } catch { self.showError(error) }
          }
        }
      }
      return
    }
    for (type, ext) in [
      ("org.rnote.document", "rnote"), (UTType.pdf.identifier, "pdf"),
      (UTType.svg.identifier, "svg"),
    ] where provider.hasItemConformingToTypeIdentifier(type) {
      provider.loadFileRepresentation(forTypeIdentifier: type) { [weak self] url, error in
        do {
          if let error { throw error }
          guard let url else { throw RnoteError(message: "The dropped file is unavailable.") }
          let copy = FileManager.default.temporaryDirectory.appendingPathComponent(
            "Dropped-\(UUID().uuidString).\(ext)")
          try FileManager.default.copyItem(at: url, to: copy)
          DispatchQueue.main.async { self?.importURL(copy) }
        } catch { DispatchQueue.main.async { self?.showError(error) } }
      }
      return
    }
    provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) {
      [weak self] item, error in
      let text = (item as? String) ?? (item as? Data).flatMap { String(data: $0, encoding: .utf8) }
      DispatchQueue.main.async {
        guard let self else { return }
        if let error {
          self.showError(error)
        } else if let text {
          self.document.add(
            NoteDocument.text(
              text, at: location, color: self.canvas.inkColor, size: self.canvas.textSize))
        }
      }
    }
  }
}
