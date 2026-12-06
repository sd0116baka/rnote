import SwiftUI

struct NoteLibrary {
  let root: URL

  func notes(in directory: URL) throws -> [URL] {
    let files = try FileManager.default.contentsOfDirectory(
      at: directory, includingPropertiesForKeys: [.isRegularFileKey, .isSymbolicLinkKey],
      options: .skipsHiddenFiles)
    return try files.filter {
      let info = try $0.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey])
      return info.isSymbolicLink != true && info.isRegularFile == true
        && $0.pathExtension.lowercased() == "rnote"
    }.sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
  }
}

struct NoteLibraryView: View {
  unowned let editor: EditorController
  let library: NoteLibrary
  let close: () -> Void
  @State private var notes: [URL] = []
  @State private var errorMessage: String?

  var body: some View {
    VStack(spacing: 0) {
      HStack {
        Button("Back", systemImage: "chevron.left", action: close)
        Spacer()
        Text("Notes").font(.headline)
        Spacer()
      }.padding()
      Divider()
      ScrollView {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150, maximum: 240))], spacing: 16) {
          ForEach(notes, id: \.self) { url in
            Button {
              editor.openDocument(url)
              if editor.document.fileURL?.standardizedFileURL == url.standardizedFileURL { close() }
            } label: {
              NoteTile(url: url)
            }.buttonStyle(.plain)
          }
        }.padding()
        if notes.isEmpty { Text("No notes").foregroundStyle(.secondary) }
      }
    }
    .background(Color(uiColor: .systemBackground))
    .onAppear {
      do { notes = try library.notes(in: library.root) }
      catch { errorMessage = error.localizedDescription }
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
