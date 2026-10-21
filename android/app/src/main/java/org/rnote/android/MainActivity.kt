package org.rnote.android

import android.net.Uri
import android.view.KeyEvent as KeyboardEvent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import org.rnote.android.ui.RnoteTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONObject
import org.rnote.android.automation.EditorAutomation
import org.rnote.android.export.ExportOptions
import org.rnote.android.export.ExportService
import org.rnote.android.canvas.CanvasView
import org.rnote.android.editor.EditorSettings
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.Tool
import org.rnote.android.model.RnoteError
import org.rnote.android.importer.PdfImporter
import org.rnote.android.importer.SvgImporter
import org.rnote.android.importer.XoppImporter
import org.rnote.android.ui.RnoteApp
import org.rnote.android.ui.ShortcutAction
import org.rnote.android.ui.Shortcuts
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    private val editorModel: EditorViewModel by viewModels()

    /** The editor state of the active tab. */
    val state: EditorState get() = editorModel.active

    private val tabsVersion = mutableIntStateOf(0)
    private val requestedUiState = androidx.compose.runtime.mutableStateOf<String?>(null)
    private var textInputActive = false

    fun clearUiRequest() {
        requestedUiState.value = null
    }

    fun setTextInputActive(active: Boolean) {
        textInputActive = active
    }
    private var ready = false

    var canvasView: CanvasView? = null
        private set

    internal val isStateReady: Boolean get() = ready

    private lateinit var settings: EditorSettings
    private var pendingFit = false
    private lateinit var openDocumentLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var saveDocumentLauncher: ActivityResultLauncher<String>
    private lateinit var exportSvgLauncher: ActivityResultLauncher<String>
    private lateinit var exportPdfLauncher: ActivityResultLauncher<String>
    private lateinit var exportRnoteLauncher: ActivityResultLauncher<String>
    private lateinit var exportPngLauncher: ActivityResultLauncher<String>

    private var workspaceCurrentId: String? = null
    private var workspaceCurrentName: String? = null
    private val workspacePath = ArrayDeque<Pair<String, String>>()
    private lateinit var importPdfLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var importSvgLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var workspaceFolderLauncher: ActivityResultLauncher<Uri?>
    private lateinit var exportSvgPagesLauncher: ActivityResultLauncher<Uri?>
    private lateinit var importXoppLauncher: ActivityResultLauncher<Array<String>>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(
                if (dark) 0xFF242424.toInt() else 0xFFFAFAFA.toInt(),
            ),
        )
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        settings = EditorSettings(this)
        if (!editorModel.settingsLoaded) {
            settings.loadInto(state)
            editorModel.settingsLoaded = true
        }
        ready = true
        if (!editorModel.recoveryChecked) {
            editorModel.recoveryChecked = true
            val recovery = File(filesDir, EditorState.AUTOSAVE_FILE_NAME)
            if (recovery.isFile) {
                runCatching { state.restoreRecovery(recovery) }
                    .onSuccess { pendingFit = true }
                    .onFailure { recovery.delete() }
            }
        }

        openDocumentLauncher =
            registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri == null) return@registerForActivityResult
                try {
                    val stream = contentResolver.openInputStream(uri)
                        ?: throw RnoteError("Could not open the document.")
                    stream.use { state.open(it, displayName(uri)) }
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    displayName(uri)?.let { settings.saveRecent(uri.toString(), it) }
                    tabsVersion.intValue++
                    canvasView?.fitContent()
                } catch (error: Exception) {
                    showError(error)
                }
            }
        saveDocumentLauncher =
            registerForActivityResult(ActivityResultContracts.CreateDocument("application/x-rnote")) { uri ->
                if (uri == null) return@registerForActivityResult
                try {
                    val stream = contentResolver.openOutputStream(uri)
                        ?: throw RnoteError("Could not save the document.")
                    stream.use { state.save(it) }
                    displayName(uri)?.removeSuffix(".rnote")?.let(state::setTitle)
                } catch (error: Exception) {
                    showError(error)
                }
            }

        importXoppLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let { importXopp(it) } }
        exportSvgPagesLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> uri?.let { exportSvgPagesToTree(it) } }
        workspaceFolderLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> uri?.let { saveWorkspaceFolder(it) } }
        importSvgLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let { importSvg(it) } }
        importPdfLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let { importPdf(it) } }
        exportSvgLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("image/svg+xml"),
        ) { uri -> uri?.let { exportTo(it, "svg") } }
        exportPdfLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf"),
        ) { uri -> uri?.let { exportTo(it, "pdf") } }
        exportRnoteLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri -> uri?.let { exportTo(it, "rnote") } }
        exportPngLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("image/png"),
        ) { uri -> uri?.let { exportTo(it, "png") } }

        setContent {
            // Read the revision so tab changes recompose the shell.
            val tabRevision = tabsVersion.intValue
            RnoteTheme {
                RnoteApp(
                    tabRevision = tabRevision,
                    uiRequest = requestedUiState.value,
                    onUiRequestHandled = ::clearUiRequest,
                    onTextInputActive = ::setTextInputActive,
                    state = state,
                    tabStates = editorModel.states(),
                    activeTab = editorModel.activeIndex,
                    recentDocuments = settings.recentDocuments(),
                    workspaceFolderName = workspaceFolderName(),
                    workspaceFiles = workspaceFiles(),
                    workspaceFolders = workspaceFolders(),
                    workspaceCanGoUp = workspaceCanGoUp(),
                    onChooseWorkspace = ::chooseWorkspaceFolder,
                    onOpenWorkspaceFolder = ::openWorkspaceFolder,
                    onWorkspaceGoUp = ::workspaceGoUp,
                    onOpenWorkspaceFile = ::openRecentDocument,
                    onOpenRecent = ::openRecentDocument,
                    onNewTab = ::openNewTab,
                    onSelectTab = ::selectTab,
                    onCloseTab = ::closeTab,
                    onCanvasView = {
                        canvasView = it
                        if (pendingFit) {
                            pendingFit = false
                            it.fitContent()
                        }
                        drainAutomation()
                    },
                    onOpenDocument = {
                        openDocumentLauncher.launch(
                            arrayOf("application/x-rnote", "application/octet-stream"),
                        )
                    },
                    onSaveDocument = { saveDocumentLauncher.launch(documentName()) },
                    onPersistInputMode = settings::saveInputMode,
                    onExportDocument = ::exportDocument,
                    onExportSvgPages = ::chooseSvgPagesExport,
                    onImportPdf = ::choosePdfToImport,
                    onImportXopp = ::chooseXoppToImport,
                    onImportSvg = ::chooseSvgToImport,
                    onPersistEraserStyle = settings::saveEraserStyle,
                    onPersistEraserWidth = settings::saveEraserWidth,
                    onPersistPenSounds = settings::savePenSounds,
                    onPersistPenSoundVolume = settings::savePenSoundVolume,
                    onPersistBlockPinchZoom = settings::saveBlockPinchZoom,
                    onPersistRespectBorders = settings::saveRespectBordersWhenPasting,
                    onPersistSnapPositions = settings::saveSnapPositions,
                    onPersistExportBackground = settings::saveExportBackground,
                    onPersistExportPattern = settings::saveExportPattern,
                    onPersistExportOptimize = settings::saveExportOptimizePrinting,
                    onExit = {
                        state.discardRecovery()
                        finish()
                    },
                )
            }
        }
        current = this
        drainAutomation()
    }

    val tabCount: Int get() = editorModel.tabCount
    fun tabTitles(): List<String> = editorModel.titles()
    val activeTab: Int get() = editorModel.activeIndex

    /** Lets the user choose a folder for the multi-page SVG export. */
    fun chooseSvgPagesExport() {
        exportSvgPagesLauncher.launch(null)
    }

    /** Writes one SVG per page into a directory the caller owns. */
    fun exportSvgPagesToDirectory(directory: File): Int {
        val copy = org.rnote.android.model.NoteDocument()
        copy.decode(state.document.encode())
        val pages = ExportService.svgPages(copy, exportOptions())
        if (!directory.exists() && !directory.mkdirs()) {
            throw RnoteError("Could not create the export folder.")
        }
        for ((name, bytes) in pages) {
            File(directory, name).writeBytes(bytes)
        }
        return pages.size
    }

    private fun exportSvgPagesToTree(treeUri: Uri) {
        val snapshot = state.document.encode()
        val options = exportOptions()
        Thread {
            try {
                val copy = org.rnote.android.model.NoteDocument()
                copy.decode(snapshot)
                val pages = ExportService.svgPages(copy, options)
                val treeId = DocumentsContract.getTreeDocumentId(treeUri)
                val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeId)
                for ((name, bytes) in pages) {
                    val documentUri = DocumentsContract.createDocument(
                        contentResolver,
                        parent,
                        "image/svg+xml",
                        name,
                    ) ?: throw RnoteError("Could not create $name.")
                    contentResolver.openOutputStream(documentUri)?.use { it.write(bytes) }
                        ?: throw RnoteError("Could not write $name.")
                }
                runOnUiThread {
                    Toast.makeText(this, "Exported ${pages.size} SVG page(s)", Toast.LENGTH_SHORT)
                        .show()
                }
            } catch (error: Exception) {
                runOnUiThread { showError(error) }
            }
        }.start()
    }

    /** Lets the user choose the workspace folder for the file browser. */
    fun chooseWorkspaceFolder() {
        workspaceFolderLauncher.launch(null)
    }

    private fun saveWorkspaceFolder(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val name = runCatching { displayName(uri) }.getOrNull()
            ?: runCatching {
                android.provider.DocumentsContract.getTreeDocumentId(uri)
                    .substringAfterLast(':')
                    .substringAfterLast('/')
                    .ifBlank { "Workspace" }
            }.getOrNull()
            ?: "Workspace"
        settings.saveWorkspaceFolder(uri.toString(), name)
        workspaceCurrentId = null
        workspaceCurrentName = null
        workspacePath.clear()
        tabsVersion.intValue++
    }

    fun workspaceFolder(): Pair<String, String>? = settings.workspaceFolder()

    private class WorkspaceEntry(val uri: String, val name: String, val directory: Boolean)

    private fun workspaceEntries(): List<WorkspaceEntry> {
        val treeUri = workspaceFolder()?.first?.let(Uri::parse) ?: return emptyList()
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()
        val currentId = workspaceCurrentId ?: treeId
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentId)
        val entries = mutableListOf<WorkspaceEntry>()
        runCatching {
            contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val documentUri =
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                    val directory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    entries.add(WorkspaceEntry(documentUri.toString(), name, directory))
                }
            }
        }
        return entries.sortedBy { it.name.lowercase() }
    }

    /** Sub folders of the current workspace folder. */
    fun workspaceFolders(): List<Pair<String, String>> =
        workspaceEntries().filter { it.directory }.map { it.uri to it.name }

    /** Documents in the current workspace folder, filtered to .rnote files. */
    fun workspaceFiles(): List<Pair<String, String>> = workspaceEntries()
        .filter { !it.directory }
        .filter { it.name.endsWith(".rnote", ignoreCase = true) || it.directory }
        .map { it.uri to it.name }

    fun workspaceFolderName(): String? = workspaceCurrentName
        ?: settings.workspaceFolder()?.second

    fun workspaceCanGoUp(): Boolean = workspacePath.isNotEmpty()

    fun openWorkspaceFolder(uriString: String, name: String) {
        val treeUri = workspaceFolder()?.first?.let(Uri::parse) ?: return
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return
        val currentId = workspaceCurrentId ?: treeId
        val currentName = workspaceFolderName() ?: "Workspace"
        workspacePath.addLast(currentId to currentName)
        workspaceCurrentId = runCatching {
            DocumentsContract.getDocumentId(Uri.parse(uriString))
        }.getOrNull() ?: return
        workspaceCurrentName = name
        tabsVersion.intValue++
    }

    fun workspaceGoUp() {
        val previous = workspacePath.removeLastOrNull() ?: return
        workspaceCurrentId = if (previous.first == workspaceRootId()) null else previous.first
        workspaceCurrentName = if (previous.first == workspaceRootId()) null else previous.second
        tabsVersion.intValue++
    }

    private fun workspaceRootId(): String? =
        settings.workspaceFolder()?.first?.let(Uri::parse)?.let { uri ->
            runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        }

    /** Starts the system picker for a XOPP import. */
    fun chooseXoppToImport() {
        importXoppLauncher.launch(arrayOf("*/*"))
    }

    fun importXopp(uri: Uri) {
        Thread {
            try {
                val imported = XoppImporter.import(this, uri)
                runOnUiThread { applyXoppImport(imported) }
            } catch (error: Exception) {
                runOnUiThread { showError(error) }
            }
        }.start()
    }

    /** Imports a XOPP from an app-private file. Used by automation. */
    fun importXoppFromFile(file: File): Int {
        val imported = XoppImporter.parse(file.readBytes())
        return applyXoppImport(imported, openNewTab = true)
    }

    private fun applyXoppImport(
        imported: XoppImporter.Imported,
        openNewTab: Boolean = true,
    ): Int {
        if (openNewTab) {
            editorModel.newTab()
            tabsVersion.intValue++
        }
        val added = state.importContent(
            imported.elements,
            layout = "continuous_vertical",
            pageWidth = imported.width,
            pageHeight = imported.pageHeight,
        )
        canvasView?.invalidateDocument()
        canvasView?.fitContent()
        Toast.makeText(this, "Imported $added object(s)", Toast.LENGTH_SHORT).show()
        return added
    }

    /** Starts the system picker for an SVG import. */
    fun chooseSvgToImport() {
        importSvgLauncher.launch(arrayOf("image/svg+xml", "application/octet-stream"))
    }

    fun importSvg(uri: Uri) {
        Thread {
            try {
                val element = SvgImporter.import(this, uri)
                runOnUiThread {
                    val added = state.addImages(listOf(element))
                    canvasView?.invalidateDocument()
                    canvasView?.fitContent()
                    tabsVersion.intValue++
                    Toast.makeText(this, "Imported $added image(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (error: Exception) {
                runOnUiThread { showError(error) }
            }
        }.start()
    }

    /** Imports an SVG from an app-private file. Used by automation. */
    fun importSvgFromFile(file: File): Int {
        val added = state.addImages(listOf(SvgImporter.import(this, Uri.fromFile(file))))
        tabsVersion.intValue++
        canvasView?.invalidateDocument()
        canvasView?.fitContent()
        return added
    }

    /** Starts the system picker for a PDF import. */
    fun choosePdfToImport() {
        importPdfLauncher.launch(arrayOf("application/pdf"))
    }

    /** Imports every PDF page as an image object, off the main thread. */
    fun importPdf(uri: Uri) {
        Thread {
            try {
                val pages = PdfImporter.import(this, uri)
                runOnUiThread {
                    val added = state.addImages(pages)
                    canvasView?.invalidateDocument()
                    canvasView?.fitContent()
                    tabsVersion.intValue++
                    Toast.makeText(this, "Imported $added page(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (error: Exception) {
                runOnUiThread { showError(error) }
            }
        }.start()
    }

    /** Imports a PDF from an app-private file. Used by automation. */
    fun importPdfFromFile(file: File): Int {
        val pages = PdfImporter.import(this, Uri.fromFile(file))
        val added = state.addImages(pages)
        tabsVersion.intValue++
        canvasView?.invalidateDocument()
        canvasView?.fitContent()
        return added
    }

    /** Opens a document from the Workspace list. */
    fun openRecentDocument(uriString: String) {
        try {
            val uri = Uri.parse(uriString)
            val stream = contentResolver.openInputStream(uri)
                ?: throw RnoteError("Could not open the document.")
            val name = displayName(uri)
            stream.use { state.open(it, name) }
            tabsVersion.intValue++
            canvasView?.fitContent()
        } catch (error: Exception) {
            showError(error)
        }
    }

    fun openNewTab() {
        val tab = editorModel.newTab()
        settings.loadInto(tab)
        canvasView = null
        pendingFit = true
        tabsVersion.intValue++
    }

    fun selectTab(index: Int) {
        if (index == editorModel.activeIndex) return
        if (!editorModel.selectTab(index)) return
        canvasView = null
        tabsVersion.intValue++
    }

    /** Returns false when the tab stays open because it is the last one. */
    fun closeTab(index: Int): Boolean {
        if (!editorModel.closeTab(index)) return false
        canvasView = null
        tabsVersion.intValue++
        return true
    }

    /** Runs a keyboard shortcut action. Also used by tests. */
    fun applyShortcut(action: ShortcutAction, shift: Boolean = false) {
        when (action) {
            ShortcutAction.UNDO -> state.undo()
            ShortcutAction.REDO -> state.redo()
            ShortcutAction.SAVE -> saveDocumentLauncher.launch(documentName())
            ShortcutAction.OPEN -> openDocumentLauncher.launch(
                arrayOf("application/x-rnote", "application/octet-stream"),
            )
            ShortcutAction.NEW_TAB -> openNewTab()
            ShortcutAction.CLOSE_TAB -> closeTab(activeTab)
            ShortcutAction.COPY -> state.copySelection()
            ShortcutAction.CUT -> if (state.copySelection()) state.deleteSelection()
            ShortcutAction.PASTE -> state.pasteClipboard()
            ShortcutAction.BOLD -> state.setTextBold(!state.textBold)
            ShortcutAction.ITALIC -> state.setTextItalic(!state.textItalic)
            ShortcutAction.PEN -> state.setTool(Tool.PEN)
            ShortcutAction.SHAPER -> state.setTool(Tool.SHAPER)
            ShortcutAction.TEXT -> state.setTool(Tool.TEXT)
            ShortcutAction.ERASER -> state.setTool(Tool.ERASER)
            ShortcutAction.SELECT -> state.setTool(Tool.SELECT)
            ShortcutAction.HAND -> state.setTool(Tool.HAND)
            ShortcutAction.ZOOM_IN -> canvasView?.let {
                it.zoomBy(1.25f, it.width / 2f, it.height / 2f)
            }
            ShortcutAction.ZOOM_OUT -> canvasView?.let {
                it.zoomBy(0.8f, it.width / 2f, it.height / 2f)
            }
            ShortcutAction.ZOOM_RESET -> canvasView?.resetZoom()
            ShortcutAction.DELETE_SELECTION -> {
                state.deleteSelection()
                canvasView?.invalidate()
            }
            ShortcutAction.ESCAPE -> {
                state.clearSelection()
                canvasView?.cancelConstruction()
            }
            ShortcutAction.SELECT_ALL -> {
                state.selectAll()
                canvasView?.invalidate()
            }
            ShortcutAction.DUPLICATE_SELECTION -> {
                state.duplicateSelection()
                canvasView?.invalidateDocument()
            }
            ShortcutAction.TOGGLE_SNAP -> {
                val snap = !state.snapPositions
                state.setSnapPositions(snap)
                settings.saveSnapPositions(snap)
            }
            ShortcutAction.TOGGLE_OVERVIEW -> requestedUiState.value = "overview"
            ShortcutAction.TOGGLE_FOCUS -> requestedUiState.value = "focus"
            ShortcutAction.CLEAR_DOCUMENT -> requestedUiState.value = "clear"
            ShortcutAction.SHOW_SHORTCUTS -> requestedUiState.value = "shortcuts"
            ShortcutAction.OPEN_CANVAS_MENU -> requestedUiState.value = "canvas-menu"
            ShortcutAction.OPEN_APP_MENU -> requestedUiState.value = "app-menu"
            ShortcutAction.NEXT_TAB -> if (tabCount > 1) {
                selectTab((activeTab + 1) % tabCount)
            }
            ShortcutAction.PREVIOUS_TAB -> if (tabCount > 1) {
                selectTab((activeTab - 1 + tabCount) % tabCount)
            }
            ShortcutAction.NUDGE_LEFT -> {
                val step = if (shift) 10f else 1f
                if (state.nudgeSelection(-step, 0f)) canvasView?.invalidateDocument()
            }
            ShortcutAction.NUDGE_RIGHT -> {
                val step = if (shift) 10f else 1f
                if (state.nudgeSelection(step, 0f)) canvasView?.invalidateDocument()
            }
            ShortcutAction.NUDGE_UP -> {
                val step = if (shift) 10f else 1f
                if (state.nudgeSelection(0f, -step)) canvasView?.invalidateDocument()
            }
            ShortcutAction.NUDGE_DOWN -> {
                val step = if (shift) 10f else 1f
                if (state.nudgeSelection(0f, step)) canvasView?.invalidateDocument()
            }
            ShortcutAction.COLOR_1 -> setInkColorShortcut(0)
            ShortcutAction.COLOR_2 -> setInkColorShortcut(1)
            ShortcutAction.COLOR_3 -> setInkColorShortcut(2)
            ShortcutAction.COLOR_4 -> setInkColorShortcut(3)
            ShortcutAction.COLOR_5 -> setInkColorShortcut(4)
            ShortcutAction.COLOR_6 -> setInkColorShortcut(5)
            ShortcutAction.COLOR_7 -> setInkColorShortcut(6)
            ShortcutAction.COLOR_8 -> setInkColorShortcut(7)
            ShortcutAction.COLOR_9 -> setInkColorShortcut(8)
        }
    }

    private fun setInkColorShortcut(index: Int) {
        val color = org.rnote.android.ui.RnoteInkColors.getOrNull(index) ?: return
        state.setInkColor(color)
        canvasView?.invalidate()
    }

    override fun dispatchKeyEvent(event: KeyboardEvent): Boolean {
        // Leave printable keys and navigation to a focused text editor.
        if (textInputActive) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyboardEvent.KEYCODE_CTRL_LEFT ||
            event.keyCode == KeyboardEvent.KEYCODE_CTRL_RIGHT
        ) {
            state.shapeConstraintsModifier = event.action == KeyboardEvent.ACTION_DOWN
            return super.dispatchKeyEvent(event)
        }
        if (event.keyCode == KeyboardEvent.KEYCODE_SPACE) {
            state.spacePanPressed = event.action == KeyboardEvent.ACTION_DOWN
            if (event.action == KeyboardEvent.ACTION_UP) canvasView?.let { it.invalidate() }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyboardEvent.ACTION_DOWN) {
            val action = Shortcuts.action(event.keyCode, event.isCtrlPressed, event.isShiftPressed)
            if (action != null) {
                applyShortcut(action, event.isShiftPressed)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Exports through the system file picker, like Save. */
    fun exportDocument(format: String) {
        val name = (state.document.file?.name ?: documentName()).removeSuffix(".rnote")
        when (format) {
            "rnote" -> exportRnoteLauncher.launch("$name.rnote")
            "svg" -> exportSvgLauncher.launch("$name.svg")
            "png" -> exportPngLauncher.launch("$name.png")
            "pdf" -> exportPdfLauncher.launch("$name.pdf")
        }
    }

    /** Writes an export to a file the caller owns. Used by automation. */
    fun exportOptions(): ExportOptions = ExportOptions(
        withBackground = state.exportWithBackground,
        withPattern = state.exportWithPattern,
        optimizePrinting = state.exportOptimizePrinting,
    )

    fun exportToFile(
        file: File,
        format: String,
        options: ExportOptions = exportOptions(),
    ) {
        val snapshot = state.document.encode()
        val copy = org.rnote.android.model.NoteDocument()
        copy.decode(snapshot)
        FileOutputStream(file).use { output -> ExportService.write(copy, format, output, options) }
    }

    private fun exportTo(uri: Uri, format: String) {
        // Snapshot on the main thread, then write off it.
        val snapshot = state.document.encode()
        val options = exportOptions()
        val name = displayName(uri) ?: "export.$format"
        Thread {
            try {
                val copy = org.rnote.android.model.NoteDocument()
                copy.decode(snapshot)
                contentResolver.openOutputStream(uri)?.use { output ->
                    ExportService.write(copy, format, output, options)
                } ?: throw RnoteError("Could not write the export.")
                runOnUiThread {
                    Toast.makeText(this, "Exported $name", Toast.LENGTH_SHORT).show()
                }
            } catch (error: Exception) {
                runOnUiThread { showError(error) }
            }
        }.start()
    }

    override fun onStop() {
        if (ready && state.document.dirty) {
            runCatching {
                state.writeRecovery(File(filesDir, EditorState.AUTOSAVE_FILE_NAME))
            }
        }
        super.onStop()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        drainAutomation()
    }

    override fun onDestroy() {
        if (current === this) current = null
        canvasView = null
        super.onDestroy()
    }

    fun applyAutomationCommand(command: JSONObject): JSONObject =
        EditorAutomation.execute(this, command)

    /** Executes queued debug automation commands on the main thread. */
    internal fun drainAutomation() {
        if (!ready || canvasView == null) return
        val commands = synchronized(pendingAutomation) {
            if (pendingAutomation.isEmpty()) return
            pendingAutomation.toList().also { pendingAutomation.clear() }
        }
        for (command in commands) applyAutomationCommand(command)
    }

    private fun documentName(): String =
        state.document.file?.name ?: "${state.document.title}.rnote"

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun showError(error: Exception) {
        val message = (error as? RnoteError)?.message
            ?: error.message
            ?: "The operation failed."
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private val pendingAutomation = ArrayDeque<JSONObject>()

        @Volatile
        private var current: MainActivity? = null

        /** Queues one command and runs it in the activity on the main thread. */
        fun enqueueAutomation(command: JSONObject) {
            synchronized(pendingAutomation) { pendingAutomation.addLast(command) }
            Handler(Looper.getMainLooper()).post { current?.drainAutomation() }
        }
    }
}
