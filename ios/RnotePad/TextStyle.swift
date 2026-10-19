import UIKit

extension Element {
  static func font(family: String, size: Double, weight: Double = 400, italic: Bool = false)
    -> UIFont
  {
    var font: UIFont
    switch family.lowercased() {
    case "serif": font = UIFont(name: "Georgia", size: size) ?? .systemFont(ofSize: size)
    case "monospace": font = UIFont.monospacedSystemFont(ofSize: size, weight: .regular)
    case "cursive":
      font = UIFont(name: "GrapeNuts-Regular", size: size) ?? .systemFont(ofSize: size)
    case "sans-serif":
      font = UIFont.systemFont(
        ofSize: size, weight: weight >= 600 ? .bold : weight >= 500 ? .medium : .regular)
    default:
      let exact = UIFont(name: family, size: size)
      let name = UIFont.familyNames.first { $0.caseInsensitiveCompare(family) == .orderedSame }
        .flatMap { UIFont.fontNames(forFamilyName: $0).first }
      font = exact ?? name.flatMap { UIFont(name: $0, size: size) } ?? .systemFont(ofSize: size)
    }
    var traits = font.fontDescriptor.symbolicTraits
    if italic { traits.insert(.traitItalic) }
    if weight >= 600 { traits.insert(.traitBold) }
    return UIFont(
      descriptor: font.fontDescriptor.withSymbolicTraits(traits) ?? font.fontDescriptor, size: size)
  }
  static func attributedText(_ content: String, style: JSON) -> NSAttributedString {
    // Resolve fonts only after all overlapping Rnote attributes are applied.
    // Resolving each attribute separately loses intermediate weights/families.
    let familyKey = NSAttributedString.Key("rnote.family")
    let sizeKey = NSAttributedString.Key("rnote.size")
    let weightKey = NSAttributedString.Key("rnote.weight")
    let italicKey = NSAttributedString.Key("rnote.italic")
    let paragraph = NSMutableParagraphStyle()
    paragraph.alignment =
      style["alignment"] as? String == "center"
      ? .center
      : style["alignment"] as? String == "end"
        ? .right : style["alignment"] as? String == "fill" ? .justified : .left
    let result = NSMutableAttributedString(
      string: content,
      attributes: [
        familyKey: style["font_family"] as? String ?? "serif",
        sizeKey: number(style["font_size"], 32), weightKey: number(style["font_weight"], 500),
        italicKey: style["font_style"] as? String == "italic",
        .foregroundColor: rgba(style["color"], fallback: .black), .paragraphStyle: paragraph,
      ])
    let utf8 = content.utf8
    for item in style["ranged_text_attributes"] as? [JSON] ?? [] {
      guard let offsets = item["range"] as? JSON, let attribute = item["attribute"] as? JSON else {
        continue
      }
      let start = Int(number(offsets["start"]))
      let end = Int(number(offsets["end"]))
      guard start >= 0, end >= start, end <= utf8.count,
        let a = String.Index(utf8.index(utf8.startIndex, offsetBy: start), within: content),
        let b = String.Index(utf8.index(utf8.startIndex, offsetBy: end), within: content)
      else { continue }
      let range = NSRange(a..<b, in: content)
      for (key, value) in attribute {
        switch key {
        case "font_family":
          if let family = value as? String {
            result.addAttribute(familyKey, value: family, range: range)
          }
        case "font_size": result.addAttribute(sizeKey, value: number(value, 32), range: range)
        case "font_weight": result.addAttribute(weightKey, value: number(value, 500), range: range)
        case "font_style":
          result.addAttribute(italicKey, value: value as? String == "italic", range: range)
        case "color", "text_color":
          result.addAttribute(.foregroundColor, value: rgba(value, fallback: .black), range: range)
        case "underline":
          result.addAttribute(
            .underlineStyle, value: (value as? Bool ?? false) ? 1 : 0, range: range)
        case "strikethrough":
          result.addAttribute(
            .strikethroughStyle, value: (value as? Bool ?? false) ? 1 : 0, range: range)
        default: break
        }
      }
    }
    let full = NSRange(location: 0, length: result.length)
    result.enumerateAttributes(in: full) { attributes, range, _ in
      let font = Self.font(
        family: attributes[familyKey] as? String ?? "serif", size: number(attributes[sizeKey], 32),
        weight: number(attributes[weightKey], 500), italic: attributes[italicKey] as? Bool ?? false)
      result.addAttribute(.font, value: font, range: range)
    }
    for key in [familyKey, sizeKey, weightKey, italicKey] {
      result.removeAttribute(key, range: full)
    }
    return result
  }

}

extension Element {
  static func cssWeight(_ font: UIFont) -> Int {
    let traits =
      font.fontDescriptor.object(forKey: .traits) as? [UIFontDescriptor.TraitKey: Any] ?? [:]
    let value = number(traits[.weight])
    let weights: [(Int, UIFont.Weight)] = [
      (100, .ultraLight), (200, .thin), (300, .light), (400, .regular), (500, .medium),
      (600, .semibold), (700, .bold), (800, .heavy), (900, .black),
    ]
    return weights.min { abs(Double($0.1.rawValue) - value) < abs(Double($1.1.rawValue) - value) }?
      .0 ?? 400
  }
  static func portableFamily(_ font: UIFont, preferred: String) -> String {
    if Self.font(family: preferred, size: font.pointSize).familyName == font.familyName {
      return preferred
    }
    if font.fontDescriptor.symbolicTraits.contains(.traitMonoSpace) { return "monospace" }
    if font.familyName.contains("System") || font.familyName.contains("SF Pro")
      || font.familyName == "Helvetica Neue"
    {
      return "sans-serif"
    }
    if font.familyName == "Georgia" || font.familyName == "Times New Roman" { return "serif" }
    return font.familyName
  }
}
