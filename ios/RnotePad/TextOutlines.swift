import CoreText
import UIKit

enum TextOutlines {
  static func paths(_ text: NSAttributedString, in rect: CGRect) -> [(CGPath, CGColor)] {
    let framesetter = CTFramesetterCreateWithAttributedString(text)
    let frame = CTFramesetterCreateFrame(
      framesetter, CFRange(location: 0, length: text.length), CGPath(rect: rect, transform: nil),
      nil)
    let lines = CTFrameGetLines(frame) as! [CTLine]
    var origins = [CGPoint](repeating: .zero, count: lines.count)
    CTFrameGetLineOrigins(frame, CFRange(location: 0, length: 0), &origins)
    var output: [(CGPath, CGColor)] = []
    for (i, line) in lines.enumerated() {
      for run in CTLineGetGlyphRuns(line) as! [CTRun] {
        let count = CTRunGetGlyphCount(run)
        let attributes = CTRunGetAttributes(run) as NSDictionary
        guard let font = attributes[kCTFontAttributeName] else { continue }
        let ctFont = font as! CTFont
        let paint: CGColor
        if let color = attributes[kCTForegroundColorAttributeName] as? UIColor {
          paint = color.cgColor
        } else if let color = attributes[kCTForegroundColorAttributeName] {
          paint = color as! CGColor
        } else {
          paint = UIColor.black.cgColor
        }
        var glyphs = [CGGlyph](repeating: 0, count: count)
        var positions = [CGPoint](repeating: .zero, count: count)
        CTRunGetGlyphs(run, CFRange(location: 0, length: 0), &glyphs)
        CTRunGetPositions(run, CFRange(location: 0, length: 0), &positions)
        let path = CGMutablePath()
        for j in 0..<count {
          guard let glyph = CTFontCreatePathForGlyph(ctFont, glyphs[j], nil) else { continue }
          let translation = CGAffineTransform(
            translationX: origins[i].x + positions[j].x, y: origins[i].y + positions[j].y)
          let flip = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: rect.height)
          path.addPath(glyph, transform: translation.concatenating(flip))
        }
        let width = CTRunGetTypographicBounds(run, CFRange(location: 0, length: 0), nil, nil, nil)
        let startX = origins[i].x + (positions.first?.x ?? 0)
        let flip = CGAffineTransform(a: 1, b: 0, c: 0, d: -1, tx: 0, ty: rect.height)
        if number(attributes[NSAttributedString.Key.underlineStyle.rawValue]) != 0 {
          path.addRect(
            CGRect(
              x: startX, y: origins[i].y + CTFontGetUnderlinePosition(ctFont), width: width,
              height: max(0.5, CTFontGetUnderlineThickness(ctFont))), transform: flip)
        }
        if number(attributes[NSAttributedString.Key.strikethroughStyle.rawValue]) != 0 {
          path.addRect(
            CGRect(
              x: startX, y: origins[i].y + CTFontGetXHeight(ctFont) / 2, width: width,
              height: max(0.5, CTFontGetUnderlineThickness(ctFont))), transform: flip)
        }
        output.append((path, paint))
      }
    }
    return output
  }
}
