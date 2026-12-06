import SwiftUI
import PDFKit
import UIKit
import UniformTypeIdentifiers

final class EditorController: UIViewController, UIDocumentPickerDelegate,
  UIColorPickerViewControllerDelegate
{
  var document = NoteDocument()
  lazy var canvas = CanvasView(document: document)
  var workbench: RnoteWorkbench!
  var openDocuments: [NoteDocument] = []
  private var saveTimer: Timer?
  private var autosaveRunning = false
  private var autosaveQueued = false
  private var saveEpoch = 0
  private var editGeneration = 0
  var pendingFit = true
  private var importing = false
  let libraryURL = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
  var inlineEditor: UITextView?
  var changingInlineFormatting = false
  var inlineElement: Element?
  var inlinePosition = CGPoint.zero
  var keyboardFrame = CGRect.null
  override func viewDidLoad() {
    super.viewDidLoad()
    if ProcessInfo.processInfo.arguments.contains("--dark") { overrideUserInterfaceStyle = .dark }
    view.backgroundColor = .systemBackground
    workbench = RnoteWorkbench(editor: self)
    workbench.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(workbench)
    NSLayoutConstraint.activate([
      workbench.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
      workbench.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor),
      workbench.leadingAnchor.constraint(equalTo: view.leadingAnchor),
      workbench.trailingAnchor.constraint(equalTo: view.trailingAnchor),
    ])
    canvas.addInteraction(UIDropInteraction(delegate: self))
    canvas.onPencilShortcut = { [weak self] gesture in
      self?.performPencilAction(PencilPreferences.action(for: gesture))
    }
    canvas.onStatus = { [weak self] in self?.refresh() }
    canvas.onText = { [weak self] p, e in self?.editText(at: p, element: e) }
    bindDocument()
    if !ProcessInfo.processInfo.arguments.contains("--uitesting"),
      let path = UserDefaults.standard.string(forKey: "lastDocument"),
      FileManager.default.fileExists(atPath: path)
    {
      openDocument(URL(fileURLWithPath: path))
    } else {
      document.fileURL = NoteDocument.availableURL(in: libraryURL, title: "Untitled")
    }
    if openDocuments.isEmpty { openDocuments = [document] }
    if !ProcessInfo.processInfo.arguments.contains("--uitesting"),
      let paths = UserDefaults.standard.stringArray(forKey: "openDocuments")
    {
      let active = document
      var restored: [NoteDocument] = []
      for path in paths {
        let url = URL(fileURLWithPath: path)
        if url == active.fileURL {
          restored.append(active)
        } else {
          let note = NoteDocument()
          if (try? note.load(url)) != nil {
            note.fileURL = url
            restored.append(note)
          }
        }
      }
      if !restored.contains(where: { $0 === active }) { restored.append(active) }
      openDocuments = restored
    }
    refreshProperties()
    refresh()
    if ProcessInfo.processInfo.arguments.contains("--notes") {
      DispatchQueue.main.async { self.showNotes() }
    }
    if ProcessInfo.processInfo.arguments.contains("--sample") {
      DispatchQueue.main.async { self.openExample() }
    }
    NotificationCenter.default.addObserver(
      self, selector: #selector(keyboardChanged(_:)),
      name: UIResponder.keyboardWillChangeFrameNotification, object: nil)
    NotificationCenter.default.addObserver(
      self, selector: #selector(backgroundSave), name: UIApplication.willResignActiveNotification,
      object: nil)
  }
  override func viewDidLayoutSubviews() {
    super.viewDidLayoutSubviews()
    workbench.layoutIfNeeded()
    layoutInlineEditor()
    if pendingFit && canvas.bounds.width > 0 {
      pendingFit = false
      if let camera = document.snapshot["ipad_camera"] as? JSON {
        canvas.zoom = max(0.1, min(8, number(camera["zoom"], 1)))
        canvas.offset = point(camera["offset"])
        canvas.setNeedsDisplay()
        refresh()
      } else {
        canvas.fitContent()
      }
    }
  }
  func bindDocument() {
    canvas.document = document
    document.changed = { [weak self] in
      guard let self else { return }
      if !self.canvas.selected.isEmpty {
        self.canvas.selected.formIntersection(Set(self.document.elements.map(\.id)))
      }
      self.canvas.setNeedsDisplay()
      self.refresh()
      self.scheduleAutosave()
    }
  }
  func refresh() {
    canvas.accessibilityValue =
      "\(document.elements.count) objects, \(canvas.selected.count) selected"
    if !canvas.selected.isEmpty {
      canvas.accessibilityValue! += String(
        format: ", width %.1f height %.1f", canvas.selectionBounds.width,
        canvas.selectionBounds.height)
    }
    workbench?.refresh()
    layoutInlineEditor()
  }
  func refreshProperties() {
    workbench?.rebuildInspector()
    refresh()
  }
  func scheduleAutosave() {
    editGeneration += 1
    saveTimer?.invalidate()
    saveTimer = Timer.scheduledTimer(withTimeInterval: 0.7, repeats: false) { [weak self] _ in
      self?.autosave()
    }
  }
  private func snapshotForSave() -> NoteDocument {
    document.snapshot["ipad_camera"] = [
      "zoom": canvas.zoom, "offset": [canvas.offset.x, canvas.offset.y],
    ]
    return inlineDocumentSnapshot() ?? document
  }
  private func rememberSavedSession(_ url: URL) {
    UserDefaults.standard.set(url.path, forKey: "lastDocument")
    UserDefaults.standard.set(openDocuments.compactMap { $0.fileURL?.path }, forKey: "openDocuments")
  }
  func autosave() {
    guard let url = document.fileURL else { return }
    if autosaveRunning {
      autosaveQueued = true
      return
    }
    workbench?.rememberControlPreferences()
    let archive = DocumentArchive(snapshotForSave())
    let epoch = saveEpoch, edits = editGeneration, note = document
    autosaveRunning = true
    DispatchQueue.global(qos: .utility).async { [weak self] in
      let result = Result { try archive.stage(beside: url) }
      DispatchQueue.main.async {
        guard let self, self.document === note, note.fileURL == url, self.saveEpoch == epoch else {
          if case .success(let temp) = result { try? FileManager.default.removeItem(at: temp) }
          self?.autosaveFinished()
          return
        }
        do {
          try DocumentArchive.publish(result.get(), to: url)
          if self.editGeneration == edits { note.dirty = false }
          self.rememberSavedSession(url)
          self.refresh()
        } catch { self.showError(error) }
        self.autosaveFinished()
      }
    }
  }
  private func autosaveFinished() {
    autosaveRunning = false
    if autosaveQueued {
      autosaveQueued = false
      autosave()
    }
  }
  @objc func backgroundSave() {
    canvas.penAudio.stop()
    save()
  }
  @discardableResult func save() -> Bool {
    saveEpoch += 1
    autosaveQueued = false
    workbench?.rememberControlPreferences()
    saveTimer?.invalidate()
    guard let url = document.fileURL else { return true }
    do {
      try snapshotForSave().write(url)
      document.dirty = false
      rememberSavedSession(url)
      refresh()
      return true
    } catch {
      showError(error)
      return false
    }
  }
  func newDocument() {
    finishInlineText()
    canvas.cancelStroke()
    canvas.cancelConstruction()
    guard save() else { return }
    document = NoteDocument()
    document.fileURL = NoteDocument.availableURL(in: libraryURL, title: "Untitled")
    openDocuments.append(document)
    bindDocument()
    canvas.selected = []
    canvas.fitContent()
    save()
    refresh()
  }
  func openDocument(_ url: URL) {
    if let existing = openDocuments.first(where: { $0.fileURL == url }) {
      switchDocument(existing)
      return
    }
    do {
      let next = NoteDocument()
      try next.load(url)
      next.fileURL = url
      switchDocument(next)
    } catch { showError(error) }
  }
  func switchDocument(_ next: NoteDocument) {
    guard document !== next else { return }
    finishInlineText()
    canvas.cancelStroke()
    canvas.cancelConstruction()
    if document.fileURL != nil && !save() { return }
    if !openDocuments.contains(where: { $0 === next }) { openDocuments.append(next) }
    document = next
    bindDocument()
    canvas.cancelConstruction()
    canvas.selected = []
    pendingFit = true
    view.setNeedsLayout()
    refreshProperties()
    refresh()
  }
  func closeDocument(_ note: NoteDocument) {
    if note === document {
      finishInlineText()
      canvas.cancelStroke()
      canvas.cancelConstruction()
    }
    if note === document && !save() { return }
    openDocuments.removeAll { $0 === note }
    if note === document {
      if let next = openDocuments.last {
        document = next
        bindDocument()
        canvas.cancelConstruction()
        canvas.selected = []
        pendingFit = true
        view.setNeedsLayout()
      } else {
        document = NoteDocument()
        document.fileURL = NoteDocument.availableURL(in: libraryURL, title: "Untitled")
        openDocuments = [document]
        bindDocument()
        canvas.fitContent()
      }
    }
    UserDefaults.standard.set(
      openDocuments.compactMap { $0.fileURL?.path }, forKey: "openDocuments")
    refreshProperties()
    refresh()
  }
  func rename() {
    let alert = UIAlertController(title: "Name this note", message: nil, preferredStyle: .alert)
    alert.addTextField {
      $0.text = self.document.title
      $0.accessibilityIdentifier = "noteName"
    }
    alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
    alert.addAction(
      UIAlertAction(title: "Save", style: .default) { [weak self] _ in
        guard let self,
          let title = alert.textFields?.first?.text?.trimmingCharacters(
            in: .whitespacesAndNewlines), !title.isEmpty
        else { return }
        let oldTitle = self.document.title
        let old = self.document.fileURL
        self.document.title = title
        self.document.fileURL = NoteDocument.availableURL(
          in: old?.deletingLastPathComponent() ?? self.libraryURL, title: title, excluding: old)
        if self.save() {
          if let old, old != self.document.fileURL { try? FileManager.default.removeItem(at: old) }
        } else {
          self.document.title = oldTitle
          self.document.fileURL = old
          self.refresh()
        }
      })
    present(alert, animated: true)
  }
  func openExample() {
    if let url = Bundle.main.url(forResource: "Original Rnote", withExtension: "rnote") {
      importURL(url)
    }
  }
  func relocateOpenNote(from old: URL, to new: URL) {
    guard let note = openDocuments.first(where: { $0.fileURL?.standardizedFileURL == old.standardizedFileURL }) else { return }
    note.fileURL = new
    UserDefaults.standard.set(openDocuments.compactMap { $0.fileURL?.path }, forKey: "openDocuments")
    if note === document { UserDefaults.standard.set(new.path, forKey: "lastDocument") }
  }
  @objc func showNotes() {
    guard children.isEmpty else { return }
    finishInlineText()
    if document.dirty && !save() { return }
    let host = UIHostingController(rootView: NoteLibraryView(editor: self, library: NoteLibrary(root: libraryURL)) { [weak self] in
      guard let self, let host = self.children.first as? UIHostingController<NoteLibraryView> else { return }
      host.willMove(toParent: nil)
      host.view.removeFromSuperview()
      host.removeFromParent()
      self.workbench.isHidden = false
    })
    addChild(host)
    host.view.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(host.view)
    NSLayoutConstraint.activate([
      host.view.topAnchor.constraint(equalTo: workbench.topAnchor),
      host.view.bottomAnchor.constraint(equalTo: workbench.bottomAnchor),
      host.view.leadingAnchor.constraint(equalTo: workbench.leadingAnchor),
      host.view.trailingAnchor.constraint(equalTo: workbench.trailingAnchor),
    ])
    workbench.isHidden = true
    host.didMove(toParent: self)
  }
  func showLibrary() { workbench.toggleSidebar() }
  func editText(at p: CGPoint, element: Element?) { beginInlineText(at: p, element: element) }
  func colorPickerViewControllerDidSelectColor(_ viewController: UIColorPickerViewController) {
    workbench.setActiveColor(viewController.selectedColor)
  }
  func importFile() {
    finishInlineText()
    let picker = UIDocumentPickerViewController(
      forOpeningContentTypes: [.data, .pdf, .image], asCopy: true)
    picker.delegate = self
    present(picker, animated: true)
  }
  func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL])
  {
    guard let url = urls.first else { return }
    importURL(url)
  }
  func importURL(_ url: URL) {
    guard !importing else { return }
    if url.pathExtension.lowercased() == "rnote", !save() { return }
    importing = true
    view.isUserInteractionEnabled = false
    let overlay = UIVisualEffectView(effect: UIBlurEffect(style: .systemMaterial))
    overlay.frame = view.bounds
    overlay.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    let spinner = UIActivityIndicatorView(style: .large)
    spinner.center = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
    spinner.autoresizingMask = [
      .flexibleLeftMargin, .flexibleRightMargin, .flexibleTopMargin, .flexibleBottomMargin,
    ]
    overlay.contentView.addSubview(spinner)
    spinner.startAnimating()
    view.addSubview(overlay)
    let position = canvas.world(CGPoint(x: 60, y: 60))
    let library = libraryURL
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      let result = Result { try DocumentImporter.read(url, at: position, library: library) }
      DispatchQueue.main.async { [weak self] in
        guard let self else { return }
        overlay.removeFromSuperview()
        self.importing = false
        self.view.isUserInteractionEnabled = true
        switch result {
        case .success(.document(let next)):
          self.switchDocument(next)
          self.bindDocument()
          self.canvas.selected = []
          self.pendingFit = true
          self.view.setNeedsLayout()
          self.refresh()
          UserDefaults.standard.set(next.fileURL?.path, forKey: "lastDocument")
        case .success(.elements(let elements)):
          self.document.checkpoint()
          self.document.elements.append(contentsOf: elements)
          self.document.notify()
          self.canvas.fitContent()
        case .failure(let error): self.showError(error)
        }
      }
    }
  }
  func exportFile(_ kind: String) {
    finishInlineText()
    guard save() else { return }
    do {
      let url = FileManager.default.temporaryDirectory.appendingPathComponent(
        "Rnote-export.\(kind)")
      if kind == "rnote" {
        try Gzip.process(document.encodedJSON(), compress: true).write(to: url, options: .atomic)
      } else {
        var r = document.elements.reduce(CGRect.null) { $0.union($1.bounds) }.insetBy(
          dx: -24, dy: -24)
        if r.isNull || r.isEmpty { r = CGRect(x: 0, y: 0, width: 794, height: 1123) }
        if ["fixed_size", "continuous_vertical"].contains(
          document.config["layout"] as? String ?? "")
        {
          r = document.paperRect
        }
        let draw: (CGContext) -> Void = { c in
          c.translateBy(x: -r.minX, y: -r.minY)
          self.canvas.drawPage(c, rect: r, exporting: true)
          for e in self.canvas.orderedElements { e.draw(c, vector: true) }
        }
        if kind == "svg" {
          try SVGExport.render(
            elements: canvas.orderedElements, bounds: r, background: document.background
          ).write(to: url, atomically: true, encoding: .utf8)
        } else if kind == "pdf" {
          let dpi = number((document.config["format"] as? JSON)?["dpi"], 96)
          try PDFExporter.write(
            to: url, bounds: r, dpi: dpi,
            pageSize: document.config["layout"] as? String == "continuous_vertical"
              ? document.pageSize : nil, draw: draw)
        } else {
          let elements = canvas.orderedElements
          try StreamingPNG.write(
            to: url, bounds: r,
            opaque: number((document.background["color"] as? JSON)?["a"], 1) >= 1
          ) { context, tile in
            self.canvas.drawPage(context, rect: tile, exporting: true)
            for element in elements where element.bounds.intersects(tile) {
              element.draw(context, vector: true)
            }
          }
        }
      }
      let share = UIActivityViewController(activityItems: [url], applicationActivities: nil)
      share.popoverPresentationController?.sourceView = workbench.header
      share.popoverPresentationController?.sourceRect = workbench.header.bounds
      present(share, animated: true)
    } catch { showError(error) }
  }
  func showError(_ error: Error) {
    let alert = UIAlertController(
      title: "Could not complete the operation", message: error.localizedDescription,
      preferredStyle: .alert)
    alert.addAction(UIAlertAction(title: "OK", style: .default))
    present(alert, animated: true)
  }
  override var keyCommands: [UIKeyCommand]? {
    if children.contains(where: { $0 is UIHostingController<NoteLibraryView> }) { return [] }
    var commands = [
      UIKeyCommand(title: "Notes", action: #selector(showNotes), input: "l", modifierFlags: .command),
      UIKeyCommand(title: "Undo", action: #selector(keyUndo), input: "z", modifierFlags: .command),
      UIKeyCommand(
        title: "Redo", action: #selector(keyRedo), input: "z", modifierFlags: [.command, .shift]),
      UIKeyCommand(
        title: "Save", action: #selector(backgroundSave), input: "s", modifierFlags: .command),
      UIKeyCommand(title: "Copy", action: #selector(keyCopy), input: "c", modifierFlags: .command),
      UIKeyCommand(
        title: "Paste", action: #selector(keyPaste), input: "v", modifierFlags: .command),
      UIKeyCommand(
        title: "Delete selection", action: #selector(keyDelete), input: UIKeyCommand.inputDelete,
        modifierFlags: []),
    ]
    for modifier in [UIKeyModifierFlags.command, .control] {
      if modifier == .control {
        commands.append(
          UIKeyCommand(
            title: "Undo", action: #selector(keyUndo), input: "z", modifierFlags: .control))
        commands.append(
          UIKeyCommand(
            title: "Redo", action: #selector(keyRedo), input: "z",
            modifierFlags: [.control, .shift]))
        commands.append(
          UIKeyCommand(
            title: "Save", action: #selector(backgroundSave), input: "s", modifierFlags: .control))
      }
      commands.append(
        UIKeyCommand(
          title: "New Tab", action: #selector(keyNewTab), input: "t", modifierFlags: modifier))
      commands.append(
        UIKeyCommand(
          title: "Close Tab", action: #selector(keyCloseTab), input: "w", modifierFlags: modifier))
      for number in 1...6 {
        commands.append(
          UIKeyCommand(
            title: "Switch Tool", action: #selector(keyTool(_:)), input: String(number),
            modifierFlags: modifier))
      }
    }
    commands.append(
      UIKeyCommand(
        title: "Cancel", action: #selector(keyEscape), input: UIKeyCommand.inputEscape,
        modifierFlags: []))
    if canvas.tool == .shape {
      commands.append(
        UIKeyCommand(
          title: "Finish Shape", action: #selector(keyFinishShape), input: "\r", modifierFlags: []))
    }
    return commands
  }
  @objc func keyNewTab() { newDocument() }
  @objc func keyCloseTab() { closeDocument(document) }
  @objc func keyTool(_ command: UIKeyCommand) {
    if let input = command.input, let value = Int(input), value > 0, value <= 6 {
      workbench.selectTool([Tool.pen, .shape, .text, .eraser, .select, .hand][value - 1])
    }
  }
  @objc func keyEscape() {
    finishInlineText()
    canvas.cancelConstruction()
    canvas.selected = []
    canvas.setNeedsDisplay()
    refresh()
  }
  @objc func keyFinishShape() { canvas.finishConstruction() }
  @objc func keyCopy() { copySelection() }
  @objc func keyPaste() { pasteContent() }
  @objc func keyDelete() { canvas.deleteSelection() }
  @objc func keyUndo() {
    if let text = inlineEditor, text.undoManager?.canUndo == true {
      text.undoManager?.undo()
      textViewDidChange(text)
    } else {
      finishInlineText()
      document.undo()
    }
  }
  @objc func keyRedo() {
    if let text = inlineEditor, text.undoManager?.canRedo == true {
      text.undoManager?.redo()
      textViewDidChange(text)
    } else {
      finishInlineText()
      document.redo()
    }
  }
}
