import SwiftUI

struct NoteLibrary {
  let root: URL
  private let files = FileManager.default

  private func validate(_ url: URL) throws {
    let canonical = url.standardizedFileURL.resolvingSymlinksInPath().pathComponents
    guard canonical.starts(with: root.standardizedFileURL.resolvingSymlinksInPath().pathComponents) else {
      throw CocoaError(.fileReadNoPermission)
    }
  }

  func contents(in directory: URL) throws -> (folders: [URL], notes: [URL]) {
    try validate(directory)
    let urls = try files.contentsOfDirectory(at: directory,
      includingPropertiesForKeys: [.isDirectoryKey, .isRegularFileKey, .isSymbolicLinkKey],
      options: .skipsHiddenFiles)
    var folders: [URL] = [], notes: [URL] = []
    for url in urls.sorted(by: { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }) {
      let info = try url.resourceValues(forKeys: [.isDirectoryKey, .isRegularFileKey, .isSymbolicLinkKey])
      guard info.isSymbolicLink != true else { continue }
      if info.isDirectory == true { folders.append(url) }
      else if info.isRegularFile == true && url.pathExtension.lowercased() == "rnote" { notes.append(url) }
    }
    return (folders, notes)
  }

  @discardableResult
  func createFolder(named name: String, in directory: URL) throws -> URL {
    try validate(directory)
    let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !name.isEmpty, !name.hasPrefix("."), !name.contains("/"), !name.contains("\0") else {
      throw CocoaError(.fileWriteInvalidFileName)
    }
    let folder = directory.appendingPathComponent(name, isDirectory: true)
    try files.createDirectory(at: folder, withIntermediateDirectories: false)
    return folder
  }

  func move(_ notes: Set<URL>, into folder: URL, didMove: (URL, URL) -> Void) throws {
    try validate(folder)
    var targets: [(URL, URL)] = []
    for note in notes.sorted(by: { $0.path < $1.path }) {
      try validate(note)
      let info = try note.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey])
      guard info.isRegularFile == true, info.isSymbolicLink != true,
        note.pathExtension.lowercased() == "rnote" else { throw CocoaError(.fileReadNoPermission) }
      let target = folder.appendingPathComponent(note.lastPathComponent)
      guard !files.fileExists(atPath: target.path) else {
        throw CocoaError(.fileWriteFileExists, userInfo: [NSFilePathErrorKey: target.path])
      }
      targets.append((note, target))
    }
    for (source, target) in targets {
      try files.moveItem(at: source, to: target)
      didMove(source, target)
    }
  }
}

struct NoteLibraryView: View {
  unowned let editor: EditorController
  let library: NoteLibrary
  let close: () -> Void
  @State private var directory: URL
  @State private var folders: [URL] = []
  @State private var notes: [URL] = []
  @State private var selected = Set<URL>()
  @State private var selecting = false
  @State private var moveSource: URL?
  @State private var namingFolder = false
  @State private var folderName = ""
  @State private var errorMessage: String?

  init(editor: EditorController, library: NoteLibrary, close: @escaping () -> Void) {
    self.editor = editor
    self.library = library
    self.close = close
    _directory = State(initialValue: library.root)
  }

  private var atRoot: Bool { directory.standardizedFileURL.path == library.root.standardizedFileURL.path }

  private func reload() {
    do {
      let entries = try library.contents(in: directory)
      folders = entries.folders
      notes = entries.notes
    } catch {
      folders = []
      notes = []
      errorMessage = error.localizedDescription
    }
  }

  private func finishSelection() {
    if let source = moveSource { directory = source }
    selected.removeAll()
    selecting = false
    moveSource = nil
    reload()
  }

  private func moveHere() {
    do {
      try library.move(selected, into: directory) { old, new in
        editor.relocateOpenNote(from: old, to: new)
        selected.remove(old)
      }
      moveSource = nil
      finishSelection()
    } catch {
      errorMessage = error.localizedDescription
      reload()
    }
  }

  var body: some View {
    VStack(spacing: 0) {
      HStack {
        if !selecting || (moveSource != nil && !atRoot) {
          Button {
            if atRoot { close() }
            else { directory = directory.deletingLastPathComponent(); reload() }
          } label: { Image(systemName: "chevron.left") }.accessibilityLabel("Back")
        }
        Text(atRoot ? "Notes" : directory.lastPathComponent).font(.headline).lineLimit(1)
        Spacer()
        if selecting {
          Button("Cancel") { finishSelection() }
          if moveSource == nil {
            Button("Move") { moveSource = directory; directory = library.root; reload() }
              .disabled(selected.isEmpty)
          } else {
            Button("Move Here", action: moveHere)
              .disabled(moveSource?.standardizedFileURL.path == directory.standardizedFileURL.path)
          }
        } else {
          Button("Select") { selecting = true }.disabled(notes.isEmpty)
        }
        Button {
          folderName = ""
          namingFolder = true
        } label: { Image(systemName: "folder.badge.plus") }.accessibilityLabel("New Folder")
      }.padding()
      Divider()
      ScrollView {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150, maximum: 240))], spacing: 16) {
          ForEach(folders, id: \.self) { folder in
            Button {
              directory = folder
              reload()
            } label: {
              VStack(alignment: .leading) {
                Image(systemName: "folder.fill").font(.largeTitle).foregroundStyle(.tint)
                  .frame(maxWidth: .infinity).aspectRatio(1.5, contentMode: .fit)
                Text(folder.lastPathComponent).lineLimit(1)
              }
            }.buttonStyle(.plain).disabled(selecting && moveSource == nil)
          }
          if moveSource == nil {
            ForEach(notes, id: \.self) { url in
              Button {
                if selecting {
                  if !selected.insert(url).inserted { selected.remove(url) }
                } else {
                  editor.openDocument(url)
                  if editor.document.fileURL?.standardizedFileURL == url.standardizedFileURL { close() }
                }
              } label: {
                NoteTile(url: url).overlay(alignment: .topTrailing) {
                  if selecting {
                    Image(systemName: selected.contains(url) ? "checkmark.circle.fill" : "circle")
                      .padding(6).background(.regularMaterial, in: Circle())
                  }
                }
              }.buttonStyle(.plain)
                .accessibilityAddTraits(selected.contains(url) ? .isSelected : [])
            }
          }
        }.padding()
        if folders.isEmpty && notes.isEmpty && moveSource == nil { Text("No notes").foregroundStyle(.secondary) }
      }
    }
    .background(Color(uiColor: .systemBackground))
    .onAppear(perform: reload)
    .alert("New Folder", isPresented: $namingFolder) {
      TextField("Folder name", text: $folderName)
      Button("Cancel", role: .cancel) {}
      Button("Create") {
        do { try library.createFolder(named: folderName, in: directory); reload() }
        catch { errorMessage = error.localizedDescription }
      }
    }
    .alert("Notes", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
      Button("OK") { errorMessage = nil }
    } message: { Text(errorMessage ?? "") }
  }
}

private struct NoteTile: View {
  let url: URL
  @State private var image: UIImage?
  var body: some View {
    VStack(alignment: .leading) {
      ZStack {
        RoundedRectangle(cornerRadius: 8).fill(Color(uiColor: .secondarySystemBackground))
        if let image {
          Image(uiImage: image).resizable().scaledToFit()
        } else {
          Image(systemName: "doc").foregroundStyle(.secondary)
        }
      }.aspectRatio(1.5, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 8))
      Text(url.deletingPathExtension().lastPathComponent).lineLimit(1)
    }
    .task(id: url) {
      let preview = await NotePreviews.shared.image(for: url)
      if !Task.isCancelled { image = preview }
    }
  }
}

private actor NotePreviews {
  static let shared = NotePreviews()

  func image(for url: URL) -> UIImage? {
    guard !Task.isCancelled else { return nil }
    return autoreleasepool {
      let note = NoteDocument()
      guard (try? note.load(url)) != nil, !Task.isCancelled else { return nil }
      return RnoteWorkbench.thumbnail(note, size: CGSize(width: 300, height: 200))
    }
  }
}
