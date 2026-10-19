import Darwin
import UIKit
import zlib

enum ResourceBudget {
  static var available: Int {
    let reported = os_proc_available_memory()
    if reported > 0 { return Int(reported) }
    #if targetEnvironment(simulator)
      return Int(ProcessInfo.processInfo.physicalMemory / 4)
    #else
      return 0
    #endif
  }
  // JSON objects, geometry and font/image caches need room in addition to input bytes.
  static var documentBytes: Int { max(65536, available / 8) }
  static func message(_ bytes: Int) -> String {
    ByteCountFormatter.string(fromByteCount: Int64(bytes), countStyle: .memory)
  }
}

/// Writes a PNG scanline stream. Peak bitmap memory depends on width, not total pixel area.
enum StreamingPNG {
  static func write(
    to destination: URL, bounds: CGRect, opaque: Bool = true, draw: (CGContext, CGRect) -> Void
  ) throws {
    guard bounds.width.isFinite, bounds.height.isFinite, bounds.width > 0, bounds.height > 0,
      bounds.width < Double(Int32.max), bounds.height < Double(Int32.max)
    else { throw RnoteError(message: "PNG dimensions are invalid.") }
    let width = Int(ceil(bounds.width))
    let height = Int(ceil(bounds.height))
    let rowBytes = width * 4
    let bitmapBudget = max(65536, min(32 * 1024 * 1024, ResourceBudget.available / 8))
    guard rowBytes < bitmapBudget else {
      throw RnoteError(
        message:
          "A single scanline needs more memory than is currently available. Export as SVG or PDF.")
    }
    let rows = max(1, min(128, bitmapBudget / rowBytes))
    let temporary = destination.deletingLastPathComponent().appendingPathComponent(
      ".png-\(UUID().uuidString)")
    FileManager.default.createFile(atPath: temporary.path, contents: nil)
    let file = try FileHandle(forWritingTo: temporary)
    defer {
      try? file.close()
      try? FileManager.default.removeItem(at: temporary)
    }
    func u32(_ value: UInt32) -> Data {
      var big = value.bigEndian
      return withUnsafeBytes(of: &big) { Data($0) }
    }
    func chunk(_ type: String, _ data: Data) throws {
      let name = Data(type.utf8)
      try file.write(contentsOf: u32(UInt32(data.count)))
      try file.write(contentsOf: name)
      try file.write(contentsOf: data)
      var crc = name.withUnsafeBytes {
        crc32(0, $0.bindMemory(to: Bytef.self).baseAddress, uInt(name.count))
      }
      crc = data.withUnsafeBytes {
        crc32(crc, $0.bindMemory(to: Bytef.self).baseAddress, uInt(data.count))
      }
      try file.write(contentsOf: u32(UInt32(crc)))
    }
    try file.write(contentsOf: Data([137, 80, 78, 71, 13, 10, 26, 10]))
    var header = u32(UInt32(width))
    header.append(u32(UInt32(height)))
    header.append(contentsOf: [8, 6, 0, 0, 0])
    try chunk("IHDR", header)
    var stream = z_stream()
    guard deflateInit_(&stream, 5, ZLIB_VERSION, Int32(MemoryLayout<z_stream>.size)) == Z_OK else {
      throw RnoteError(message: "PNG compression could not start.")
    }
    defer { deflateEnd(&stream) }
    var output = [UInt8](repeating: 0, count: 65536)
    func compress(_ input: Data, finish: Bool = false) throws {
      try input.withUnsafeBytes { inputBytes in
        stream.next_in = UnsafeMutablePointer(
          mutating: inputBytes.bindMemory(to: UInt8.self).baseAddress)
        stream.avail_in = uInt(input.count)
        var code: Int32 = Z_OK
        repeat {
          let produced = output.withUnsafeMutableBytes { bytes -> Int in
            stream.next_out = bytes.bindMemory(to: UInt8.self).baseAddress
            stream.avail_out = uInt(bytes.count)
            code = deflate(&stream, finish ? Z_FINISH : Z_NO_FLUSH)
            return bytes.count - Int(stream.avail_out)
          }
          guard code == Z_OK || code == Z_STREAM_END else {
            throw RnoteError(message: "PNG compression failed.")
          }
          if produced > 0 { try chunk("IDAT", Data(output.prefix(produced))) }
        } while stream.avail_in > 0 || stream.avail_out == 0 || (finish && code != Z_STREAM_END)
      }
    }
    for start in stride(from: 0, to: height, by: rows) {
      let count = min(rows, height - start)
      var pixels = Data(count: rowBytes * count)
      try pixels.withUnsafeMutableBytes { bytes in
        guard
          let context = CGContext(
            data: bytes.baseAddress, width: width, height: count, bitsPerComponent: 8,
            bytesPerRow: rowBytes, space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              | CGBitmapInfo.byteOrder32Big.rawValue)
        else { throw RnoteError(message: "The system could not allocate a PNG tile.") }
        context.translateBy(x: 0, y: Double(count))
        context.scaleBy(x: 1, y: -1)
        context.translateBy(x: -bounds.minX, y: -bounds.minY - Double(start))
        UIGraphicsPushContext(context)
        draw(
          context,
          CGRect(
            x: bounds.minX, y: bounds.minY + Double(start), width: Double(width),
            height: Double(count)))
        UIGraphicsPopContext()
        if !opaque {
          let pixels = bytes.bindMemory(to: UInt8.self)
          for i in stride(from: 0, to: pixels.count, by: 4) {
            let alpha = Int(pixels[i + 3])
            if alpha > 0 && alpha < 255 {
              for channel in 0..<3 {
                pixels[i + channel] = UInt8(
                  min(255, (Int(pixels[i + channel]) * 255 + alpha / 2) / alpha))
              }
            }
          }
        }
      }
      for row in 0..<count {
        var scanline = Data([0])
        scanline.append(pixels[(row * rowBytes)..<((row + 1) * rowBytes)])
        try compress(scanline)
      }
    }
    try compress(Data(), finish: true)
    try chunk("IEND", Data())
    try file.close()
    guard rename(temporary.path, destination.path) == 0 else {
      throw NSError(domain: NSPOSIXErrorDomain, code: Int(errno))
    }
  }
}
