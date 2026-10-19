import UIKit

extension EditorController: UITextViewDelegate {
  func beginInlineText(at position: CGPoint, element: Element?) {
    if let inlineElement, inlineElement === element {
      inlineEditor?.becomeFirstResponder()
      return
    }
    finishInlineText()
    inlineElement = element
    inlinePosition = element.map { CGPoint(x: $0.transform.tx, y: $0.transform.ty) } ?? position
    let text = UITextView()
    text.autocorrectionType = .no
    text.spellCheckingType = .no
    text.autocapitalizationType = .none
    text.smartQuotesType = .no
    text.smartDashesType = .no
    text.smartInsertDeleteType = .no
    text.allowsEditingTextAttributes = true
    text.accessibilityIdentifier = "textInput"
    text.backgroundColor = .clear
    text.layer.borderWidth = 1
    text.layer.borderColor = UIColor.systemBlue.cgColor
    text.textContainerInset = .zero
    text.textContainer.lineFragmentPadding = 0
    text.isScrollEnabled = false
    text.contentInsetAdjustmentBehavior = .never
    text.delegate = self
    if let element {
      text.attributedText = element.text
      let style = element.body["text_style"] as? JSON ?? [:]
      canvas.textSize = number(style["font_size"], 24)
      canvas.textFamily = style["font_family"] as? String ?? "sans-serif"
      canvas.textAlignment = style["alignment"] as? String ?? "start"
    } else {
      text.typingAttributes = typingAttributes()
    }
    let bar = UIToolbar(frame: CGRect(x: 0, y: 0, width: 300, height: 44))
    bar.items = [
      UIBarButtonItem(title: "Rnote · Typewriter", style: .plain, target: nil, action: nil),
      UIBarButtonItem(systemItem: .flexibleSpace),
      UIBarButtonItem(
        title: "Done", style: .done, target: self, action: #selector(commitInlineText)),
    ]
    text.inputAccessoryView = bar
    inlineEditor = text
    canvas.addSubview(text)
    canvas.hiddenTextID = element?.id
    canvas.invalidateCommittedCanvas()
    layoutInlineEditor()
    text.becomeFirstResponder()
    refreshProperties()
  }
  func typingAttributes() -> [NSAttributedString.Key: Any] {
    let font = Element.font(
      family: canvas.textFamily, size: canvas.textSize,
      weight: canvas.textTraits.contains(.traitBold) ? 700 : 400,
      italic: canvas.textTraits.contains(.traitItalic))
    let paragraph = NSMutableParagraphStyle()
    paragraph.alignment =
      canvas.textAlignment == "center"
      ? .center
      : canvas.textAlignment == "end" ? .right : canvas.textAlignment == "fill" ? .justified : .left
    return [
      .font: font, .foregroundColor: canvas.inkColor, .paragraphStyle: paragraph,
      .underlineStyle: canvas.textUnderline ? 1 : 0, .strikethroughStyle: canvas.textStrike ? 1 : 0,
    ]
  }
  func layoutInlineEditor() {
    guard let text = inlineEditor else { return }
    let width = max(120, number((inlineElement?.body["text_style"] as? JSON)?["max_width"], 500))
    let height = max(
      canvas.textSize * 1.5, text.sizeThatFits(CGSize(width: width, height: 100000)).height + 6)
    let size = CGSize(width: width, height: height)
    if text.bounds.size != size {
      var bounds = text.bounds
      bounds.size = size
      text.bounds = bounds
    }
    let transform = CGAffineTransform(scaleX: canvas.zoom, y: canvas.zoom)
    if text.transform != transform { text.transform = transform }
    let center = canvas.screen(
      CGPoint(x: inlinePosition.x + width / 2, y: inlinePosition.y + height / 2))
    if text.center != center { text.center = center }
  }
  func textViewDidChange(_ textView: UITextView) {
    document.dirty = true
    scheduleAutosave()
    refresh()
    layoutInlineEditor()
    keepCaretVisible()
  }
  func applyInlineAttribute(_ key: NSAttributedString.Key, value: Any) {
    guard let text = inlineEditor else { return }
    if text.selectedRange.length > 0 {
      let range = text.selectedRange
      let content = NSMutableAttributedString(attributedString: text.attributedText)
      content.addAttribute(key, value: value, range: range)
      replaceInlineContent(content, selection: range)
    }
    var attributes = text.typingAttributes
    attributes[key] = value
    text.typingAttributes = attributes
    layoutInlineEditor()
  }
  func currentInlineAttributes() -> [NSAttributedString.Key: Any] {
    guard let text = inlineEditor else { return typingAttributes() }
    if text.selectedRange.length > 0 && text.attributedText.length > 0 {
      return text.attributedText.attributes(
        at: min(text.selectedRange.location, text.attributedText.length - 1), effectiveRange: nil)
    }
    return text.typingAttributes
  }
  func replaceInlineContent(_ value: NSAttributedString, selection: NSRange) {
    guard let text = inlineEditor else { return }
    let previous = NSAttributedString(attributedString: text.attributedText)
    let oldSelection = text.selectedRange
    text.undoManager?.registerUndo(withTarget: self) { [weak text] editor in
      guard editor.inlineEditor === text else { return }
      editor.replaceInlineContent(previous, selection: oldSelection)
    }
    changingInlineFormatting = true
    text.textStorage.setAttributedString(value)
    text.selectedRange = selection
    changingInlineFormatting = false
    textViewDidChange(text)
  }
  func transformInlineFonts(_ operation: (UIFont) -> UIFont) {
    guard let text = inlineEditor else { return }
    if text.selectedRange.length > 0 {
      let value = NSMutableAttributedString(attributedString: text.attributedText)
      let range = text.selectedRange
      text.attributedText.enumerateAttribute(.font, in: range) { font, subrange, _ in
        if let font = font as? UIFont {
          value.addAttribute(.font, value: operation(font), range: subrange)
        }
      }
      replaceInlineContent(value, selection: range)
    }
    var attributes = text.typingAttributes
    if let old = attributes[.font] as? UIFont { attributes[.font] = operation(old) }
    text.typingAttributes = attributes
    layoutInlineEditor()
  }
  func setInlineFont(changeFamily: Bool = false) {
    transformInlineFonts { font in
      if changeFamily {
        return Element.font(
          family: canvas.textFamily, size: font.pointSize,
          weight: canvas.textTraits.contains(.traitBold) ? 700 : 400,
          italic: canvas.textTraits.contains(.traitItalic))
      }
      return UIFont(descriptor: font.fontDescriptor, size: canvas.textSize)
    }
  }
  func setInlineAlignment() {
    applyInlineAttribute(.paragraphStyle, value: typingAttributes()[.paragraphStyle]!)
  }
  func toggleInlineTrait(_ trait: UIFontDescriptor.SymbolicTraits) {
    let current =
      (currentInlineAttributes()[.font] as? UIFont)?.fontDescriptor.symbolicTraits
      ?? canvas.textTraits
    let enabled = !current.contains(trait)
    if enabled { canvas.textTraits.insert(trait) } else { canvas.textTraits.remove(trait) }
    transformInlineFonts { font in
      var traits = font.fontDescriptor.symbolicTraits
      if enabled { traits.insert(trait) } else { traits.remove(trait) }
      return UIFont(
        descriptor: font.fontDescriptor.withSymbolicTraits(traits) ?? font.fontDescriptor,
        size: font.pointSize)
    }
  }
  func textViewDidChangeSelection(_ textView: UITextView) {
    guard inlineEditor === textView, !changingInlineFormatting else { return }
    let attributes = currentInlineAttributes()
    if let font = attributes[.font] as? UIFont {
      canvas.textTraits = font.fontDescriptor.symbolicTraits
      canvas.textSize = font.pointSize
    }
    canvas.textUnderline = number(attributes[.underlineStyle]) != 0
    canvas.textStrike = number(attributes[.strikethroughStyle]) != 0
    for case let button as UIButton in workbench.rail.arrangedSubviews {
      let on: Bool
      switch button.accessibilityIdentifier {
      case "Bold": on = canvas.textTraits.contains(.traitBold)
      case "Italic": on = canvas.textTraits.contains(.traitItalic)
      case "Underline": on = canvas.textUnderline
      case "Strikethrough": on = canvas.textStrike
      default: continue
      }
      button.backgroundColor = on ? UIColor.label.withAlphaComponent(0.12) : .clear
    }
  }
  func toggleInlineDecoration(_ key: NSAttributedString.Key) {
    if key == .underlineStyle {
      canvas.textUnderline.toggle()
      applyInlineAttribute(key, value: canvas.textUnderline ? 1 : 0)
    } else {
      canvas.textStrike.toggle()
      applyInlineAttribute(key, value: canvas.textStrike ? 1 : 0)
    }
  }
  @objc func commitInlineText() { finishInlineText() }
  func finishInlineText() {
    guard let text = inlineEditor else { return }
    let content = NSAttributedString(attributedString: text.attributedText)
    let existing = inlineElement
    let position = inlinePosition
    inlineEditor = nil
    inlineElement = nil
    canvas.hiddenTextID = nil
    text.resignFirstResponder()
    text.removeFromSuperview()
    canvas.invalidateCommittedCanvas()
    if content.length == 0 {
      if let existing {
        document.checkpoint()
        document.elements.removeAll { $0 === existing }
        document.notify()
      }
      return
    }
    if let existing, existing.text?.isEqual(to: content) == true { return }
    let replacement = serializedInlineText(content, at: position, existing: existing)
    var finalBody = replacement.body
    var finalStyle = finalBody["text_style"] as? JSON ?? [:]
    finalStyle["max_width"] = text.bounds.width
    finalBody["text_style"] = finalStyle
    replacement.raw = ["textstroke": finalBody]
    replacement.rebuild()
    document.checkpoint()
    if let existing {
      existing.raw = replacement.raw
      existing.rebuild()
    } else {
      document.elements.append(replacement)
    }
    document.notify()
  }
  func serializedInlineText(_ content: NSAttributedString, at position: CGPoint, existing: Element?)
    -> Element
  {
    let element =
      existing
      ?? NoteDocument.text(
        content.string, at: position, color: canvas.inkColor, size: canvas.textSize)
    var body = element.body
    var style = body["text_style"] as? JSON ?? [:]
    body["text"] = content.string
    style["font_family"] = canvas.textFamily
    style["font_size"] = canvas.textSize
    style["alignment"] = canvas.textAlignment
    var attributes: [JSON] = []
    content.enumerateAttributes(in: NSRange(location: 0, length: content.length)) {
      values, range, _ in
      guard let swiftRange = Range(range, in: content.string) else { return }
      let start = content.string[..<swiftRange.lowerBound].utf8.count
      let end = content.string[..<swiftRange.upperBound].utf8.count
      func add(_ key: String, _ value: Any) {
        attributes.append(["range": ["start": start, "end": end], "attribute": [key: value]])
      }
      if let font = values[.font] as? UIFont {
        add("font_size", font.pointSize)
        add("font_weight", Element.cssWeight(font))
        add("font_family", Element.portableFamily(font, preferred: canvas.textFamily))
        add(
          "font_style",
          font.fontDescriptor.symbolicTraits.contains(.traitItalic) ? "italic" : "regular")
      }
      if let color = values[.foregroundColor] as? UIColor { add("text_color", colorJSON(color)) }
      add("underline", number(values[.underlineStyle]) != 0)
      add("strikethrough", number(values[.strikethroughStyle]) != 0)
    }
    style["ranged_text_attributes"] = attributes
    style["max_width"] = inlineEditor?.bounds.width ?? number(style["max_width"], 500)
    body["text_style"] = style
    return Element(raw: ["textstroke": body], layer: existing?.layer ?? ["user_layer": 0])
  }
  func inlineDocumentSnapshot() -> NoteDocument? {
    guard let text = inlineEditor else { return nil }
    let snapshot = NoteDocument()
    snapshot.snapshot = document.snapshot
    snapshot.title = document.title
    snapshot.elements = document.elements
    let index = inlineElement.flatMap { old in snapshot.elements.firstIndex { $0 === old } }
    if let index { snapshot.elements.remove(at: index) }
    if text.attributedText.length > 0 {
      snapshot.elements.insert(
        serializedInlineText(text.attributedText, at: inlinePosition, existing: inlineElement),
        at: index ?? snapshot.elements.count)
    }
    return snapshot
  }

}

extension EditorController {
  @objc func keyboardChanged(_ notification: Notification) {
    guard let rectangle = notification.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect
    else { return }
    keyboardFrame = view.convert(rectangle, from: nil).intersection(view.bounds)
    workbench.bottomOcclusion =
      keyboardFrame.isNull ? 0 : max(0, view.bounds.maxY - keyboardFrame.minY)
    workbench.setNeedsLayout()
    keepCaretVisible()
  }
  func keepCaretVisible() {
    guard !keyboardFrame.isNull, let text = inlineEditor, let selection = text.selectedTextRange
    else { return }
    let caret = text.convert(text.caretRect(for: selection.end), to: view)
    if caret.maxY > keyboardFrame.minY - 16 {
      canvas.offset.y -= caret.maxY - keyboardFrame.minY + 16
      canvas.setNeedsDisplay()
      layoutInlineEditor()
    }
  }
}

extension EditorController: UIFontPickerViewControllerDelegate {
  func chooseFont() {
    let config = UIFontPickerViewController.Configuration()
    config.includeFaces = true
    let picker = UIFontPickerViewController(configuration: config)
    picker.delegate = self
    picker.selectedFontDescriptor = (typingAttributes()[.font] as? UIFont)?.fontDescriptor
    present(picker, animated: true)
  }
  func fontPickerViewControllerDidCancel(_ viewController: UIFontPickerViewController) {
    viewController.dismiss(animated: true)
  }
  func fontPickerViewControllerDidPickFont(_ viewController: UIFontPickerViewController) {
    if let descriptor = viewController.selectedFontDescriptor {
      canvas.textFamily = descriptor.object(forKey: .family) as? String ?? "serif"
      canvas.textTraits = descriptor.symbolicTraits
      setInlineFont(changeFamily: true)
      workbench.rememberControlPreferences()
    }
    viewController.dismiss(animated: true)
  }
}
