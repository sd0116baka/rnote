import Foundation

/// Value-only capture for the shared desktop archive writer. No live geometry
/// or UIKit object is accessed by the saving queue.
final class DocumentArchive {
  let metadata: JSON
  private let strokes: [(payload: ElementPayload, layer: Any)]

  init(_ document: NoteDocument) {
    metadata = document.archiveMetadata()
    strokes = document.elements.map { ($0.payload, $0.layer) }
  }

  /// The caller publishes the file only after the encoder has closed it.
  func stage(beside url: URL) throws -> URL {
    let temp = url.deletingLastPathComponent().appendingPathComponent(".\(UUID().uuidString).tmp")
    let data = try JSONSerialization.data(withJSONObject: metadata)
    let success = data.withUnsafeBytes { buffer in
      rnote_write_archive(temp.path, buffer.bindMemory(to: UInt8.self).baseAddress, data.count,
                          strokes.count, Unmanaged.passUnretained(self).toOpaque()) { opaque, index, chrono, sink in
        guard let opaque, let sink else { return false }
        let archive = Unmanaged<DocumentArchive>.fromOpaque(opaque).takeUnretainedValue()
        return autoreleasepool {
          let stroke = archive.strokes[index]
          let data = chrono
            ? try? JSONSerialization.data(withJSONObject: stroke.layer, options: .fragmentsAllowed)
            : try? stroke.payload.encoded()
          guard let json = data else { return false }
          json.withUnsafeBytes { bytes in
            rnote_archive_bytes(sink, bytes.bindMemory(to: UInt8.self).baseAddress, json.count)
          }
          return true
        }
      }
    }
    guard success else {
      try? FileManager.default.removeItem(at: temp)
      throw RnoteError(message: "Could not finish writing the Rnote document.")
    }
    return temp
  }

  static func publish(_ temp: URL, to url: URL) throws {
    guard rename(temp.path, url.path) == 0 else {
      let error = NSError(domain: NSPOSIXErrorDomain, code: Int(errno))
      try? FileManager.default.removeItem(at: temp)
      throw error
    }
  }
}
