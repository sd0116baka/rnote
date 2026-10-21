package org.rnote.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.rnote.android.canvas.CanvasView
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.EraserStyle
import org.rnote.android.editor.InputMode
import org.rnote.android.editor.SelectorMode
import org.rnote.android.editor.Tool
import org.rnote.android.model.Element
import org.rnote.android.model.rgba
import java.util.Locale

private val InkColors = listOf(
    0xFF1B1B1F.toInt(),
    0xFFE53935.toInt(),
    0xFFFB8C00.toInt(),
    0xFFFDD835.toInt(),
    0xFF43A047.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
    0xFFFFFFFF.toInt(),
)

private val BackgroundColors = listOf(
    0xFFFFFFFF.toInt(),
    0xFFFDF6E3.toInt(),
    0xFFF0F0F0.toInt(),
    0xFF3C3C3C.toInt(),
    0xFF1B1B1F.toInt(),
)

private val WidthPresets = listOf(2f, 8f, 16f)

/** Slider range for the eraser width, matching the desktop 1-500 range. */
private const val ERASER_SLIDER_MAX = 500f

/** Immutable view of the editor that changes when [EditorState.revision] changes. */
private data class EditorSnapshot(
    val revision: Long,
    val name: String,
    val dirty: Boolean,
    val tool: Tool,
    val inkColor: Int,
    val inkWidth: Float,
    val inputMode: InputMode,
    val eraserStyle: EraserStyle,
    val eraserWidth: Float,
    val shapeKind: String,
    val shapeFill: Boolean,
    val fillColor: Int,
    val shapeInProgress: Boolean,
    val textSize: Float,
    val textBold: Boolean,
    val textItalic: Boolean,
    val textAlignment: String,
    val selectorMode: SelectorMode,
    val selectionCount: Int,
    val clipboardCount: Int,
    val layout: String,
    val backgroundPattern: String,
    val backgroundColor: Int,
    val showBorders: Boolean,
    val penSounds: Boolean,
    val penSoundVolume: Float,
    val blockPinchZoom: Boolean,
    val respectBorders: Boolean,
    val snapPositions: Boolean,
    val exportWithBackground: Boolean,
    val exportWithPattern: Boolean,
    val exportOptimizePrinting: Boolean,
    val canUndo: Boolean,
    val canRedo: Boolean,
)

private data class TextRequest(val x: Float, val y: Float, val element: Element?)

/**
 * Desktop-like shell: header and tab bar on top, canvas in the middle with
 * floating pickers, and an optional left sidebar with Workspace and Settings.
 */
@Composable
fun RnoteApp(
    state: EditorState,
    tabRevision: Int,
    tabStates: List<EditorState>,
    activeTab: Int,
    recentDocuments: List<Pair<String, String>>,
    workspaceFolderName: String?,
    workspaceFiles: List<Pair<String, String>>,
    workspaceFolders: List<Pair<String, String>>,
    workspaceCanGoUp: Boolean,
    onChooseWorkspace: () -> Unit,
    onOpenWorkspaceFolder: (String, String) -> Unit,
    onWorkspaceGoUp: () -> Unit,
    onOpenWorkspaceFile: (String) -> Unit,
    onNewTab: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onOpenRecent: (String) -> Unit,
    onCanvasView: (CanvasView) -> Unit,
    onOpenDocument: () -> Unit,
    onSaveDocument: () -> Unit,
    onPersistInputMode: (InputMode) -> Unit,
    onExportDocument: (String) -> Unit,
    onExportSvgPages: () -> Unit,
    onImportPdf: () -> Unit,
    onImportSvg: () -> Unit,
    onImportXopp: () -> Unit,
    onPersistEraserStyle: (EraserStyle) -> Unit,
    onPersistEraserWidth: (Float) -> Unit,
    onPersistPenSounds: (Boolean) -> Unit,
    onPersistPenSoundVolume: (Float) -> Unit,
    onPersistBlockPinchZoom: (Boolean) -> Unit,
    onPersistRespectBorders: (Boolean) -> Unit,
    onPersistSnapPositions: (Boolean) -> Unit,
    onPersistExportBackground: (Boolean) -> Unit,
    onPersistExportPattern: (Boolean) -> Unit,
    onPersistExportOptimize: (Boolean) -> Unit,
    onExit: () -> Unit,
) {
    var revision by remember(state) { mutableLongStateOf(state.revision) }
    DisposableEffect(state) {
        val listener: () -> Unit = { revision = state.revision }
        state.addListener(listener)
        onDispose { state.removeListener(listener) }
    }

    val tabs = tabStates.map { it.document.file?.name ?: "${it.document.title}.rnote" }
    val dirtyTabs = tabStates.map { it.document.dirty }
    var focusMode by remember { mutableStateOf(false) }
    var sidebarVisible by remember { mutableStateOf(false) }
    var sidebarPage by remember { mutableIntStateOf(0) }
    var showAppMenu by remember { mutableStateOf(false) }
    var showTabOverview by remember { mutableStateOf(false) }
    var showCanvasMenu by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showNewConfirm by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var pendingCloseTab by remember { mutableStateOf<Int?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    val canvas = remember { mutableStateOf<CanvasView?>(null) }
    var textRequest by remember { mutableStateOf<TextRequest?>(null) }

    val snapshot = EditorSnapshot(
        revision = revision,
        name = state.document.file?.name ?: "${state.document.title}.rnote",
        dirty = state.document.dirty,
        tool = state.tool,
        inkColor = state.inkColor,
        inkWidth = state.inkWidth,
        inputMode = state.inputMode,
        eraserStyle = state.eraserStyle,
        eraserWidth = state.eraserWidth,
        shapeKind = state.shapeKind,
        shapeFill = state.shapeFill,
        fillColor = state.fillColor,
        shapeInProgress = state.shapeInProgress,
        textSize = state.textSize,
        textBold = state.textBold,
        textItalic = state.textItalic,
        textAlignment = state.textAlignment,
        selectorMode = state.selectorMode,
        selectionCount = state.selectionCount,
        clipboardCount = state.clipboardCount,
        layout = state.layout,
        backgroundPattern = state.backgroundPattern,
        backgroundColor = state.document.config.optJSONObject("background")
            ?.optJSONObject("color")?.let { rgba(it, 0xFFFFFFFF.toInt()) } ?: 0xFFFFFFFF.toInt(),
        showBorders = state.showBorders,
        penSounds = state.penSoundsEnabled,
        penSoundVolume = state.penSoundVolume,
        blockPinchZoom = state.blockPinchZoom,
        respectBorders = state.respectBordersWhenPasting,
        snapPositions = state.snapPositions,
        exportWithBackground = state.exportWithBackground,
        exportWithPattern = state.exportWithPattern,
        exportOptimizePrinting = state.exportOptimizePrinting,
        canUndo = state.canUndo,
        canRedo = state.canRedo,
    )

    fun newDocument() {
        state.newDocument()
        canvas.value?.invalidateDocument()
        canvas.value?.fitContent()
    }

    // Read the live document state: composition can lag one frame behind a stroke.
    BackHandler {
        if (state.document.dirty) {
            showExitConfirm = true
        } else {
            onExit()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        key(tabRevision) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (sidebarVisible && !focusMode) {
                    Sidebar(
                        page = sidebarPage,
                        onPage = { sidebarPage = it },
                        snapshot = snapshot,
                        recentDocuments = recentDocuments,
                        workspaceFolderName = workspaceFolderName,
                        workspaceFiles = workspaceFiles,
                        workspaceFolders = workspaceFolders,
                        workspaceCanGoUp = workspaceCanGoUp,
                        onChooseWorkspace = onChooseWorkspace,
                        onOpenWorkspaceFolder = onOpenWorkspaceFolder,
                        onWorkspaceGoUp = onWorkspaceGoUp,
                        onOpenWorkspaceFile = onOpenWorkspaceFile,
                        onOpenRecent = onOpenRecent,
                        onOpenDocument = onOpenDocument,
                        onNewTab = onNewTab,
                        onInputMode = { mode ->
                            state.setInputMode(mode)
                            onPersistInputMode(mode)
                        },
                        onEraserStyle = { style ->
                            state.setEraserStyle(style)
                            onPersistEraserStyle(style)
                        },
                        onEraserWidth = { width ->
                            state.setEraserWidth(width)
                            onPersistEraserWidth(width)
                        },
                        onLayout = state::setLayout,
                        onBackground = state::setBackgroundColor,
                        onPattern = state::setBackgroundPattern,
                        onShowBorders = state::setShowBorders,
                        onPageFormat = state::setPageFormat,
                        onShortcuts = { showShortcuts = true },
                        onPenSounds = { enabled ->
                            state.setPenSoundsEnabled(enabled)
                            onPersistPenSounds(enabled)
                        },
                        onPenSoundVolume = { volume ->
                            state.setPenSoundVolume(volume)
                            onPersistPenSoundVolume(volume)
                        },
                        onToggleBlockPinchZoom = {
                            val block = !state.blockPinchZoom
                            state.setBlockPinchZoom(block)
                            onPersistBlockPinchZoom(block)
                        },
                        onToggleRespectBorders = {
                            val respect = !state.respectBordersWhenPasting
                            state.setRespectBordersWhenPasting(respect)
                            onPersistRespectBorders(respect)
                        },
                        onToggleSnapPositions = {
                            val snap = !state.snapPositions
                            state.setSnapPositions(snap)
                            onPersistSnapPositions(snap)
                        },
                        onToggle = { sidebarVisible = false },
                    )
                }
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    EditorHeader(
                        snapshot = snapshot,
                        focusMode = focusMode,
                        onToggleSidebar = { sidebarVisible = !sidebarVisible },
                        onNewTab = onNewTab,
                        onSave = onSaveDocument,
                        onCanvasMenu = { showCanvasMenu = true },
                        onAppMenu = { showAppMenu = true },
                        onToggleFocus = { focusMode = !focusMode },
                        onTabOverview = { showTabOverview = true },
                    )
                    if (!focusMode) {
                        TabBar(
                            tabs = tabs,
                            activeTab = activeTab,
                            dirtyTabs = dirtyTabs,
                            onSelect = onSelectTab,
                            onNew = onNewTab,
                            onClose = { index ->
                                if (dirtyTabs.getOrElse(index) { false }) {
                                    pendingCloseTab = index
                                } else {
                                    onCloseTab(index)
                                }
                            },
                        )
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        key(state) {
                            AndroidView(
                                factory = { context ->
                                    CanvasView(context, state).also { view ->
                                        view.onTextTap = { x, y, existing ->
                                            textRequest = TextRequest(x, y, existing)
                                        }
                                        canvas.value = view
                                        onCanvasView(view)
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (!focusMode) {
                            ColorBar(
                                snapshot = snapshot,
                                onInkColor = state::setInkColor,
                                onFillColor = state::setFillColor,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 10.dp),
                            )
                        }
                        if (!focusMode) {
                            PensPanel(
                                snapshot = snapshot,
                            onWidth = state::setInkWidth,
                            onEraserWidth = { width ->
                                state.setEraserWidth(width)
                                onPersistEraserWidth(width)
                            },
                            onEraserStyle = { style ->
                                state.setEraserStyle(style)
                                onPersistEraserStyle(style)
                            },
                            onShapeKind = state::setShapeKind,
                            onShapeFill = state::setShapeFill,
                            onSelectorMode = state::setSelectorMode,
                            onTextSize = state::setTextSize,
                            onTextBold = state::setTextBold,
                            onTextItalic = state::setTextItalic,
                            onTextAlignment = state::setTextAlignment,
                            onDeleteSelection = { state.deleteSelection() },
                            onCopySelection = { state.copySelection() },
                            onPasteClipboard = { state.pasteClipboard() },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 10.dp),
                            )
                        }
                        if (!focusMode) {
                            PenPicker(
                            tool = snapshot.tool,
                            canUndo = snapshot.canUndo,
                            canRedo = snapshot.canRedo,
                            canFinishShape = snapshot.shapeInProgress,
                            onTool = state::setTool,
                            onUndo = { state.undo() },
                            onRedo = { state.redo() },
                                onFinishShape = { canvas.value?.finishShape() },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTabOverview) {
        TabOverviewDialog(
            tabs = tabs,
            activeTab = activeTab,
            dirtyTabs = dirtyTabs,
            onSelect = { index ->
                showTabOverview = false
                onSelectTab(index)
            },
            onClose = { index ->
                showTabOverview = false
                if (dirtyTabs.getOrElse(index) { false }) {
                    pendingCloseTab = index
                } else {
                    onCloseTab(index)
                }
            },
            onNewTab = {
                showTabOverview = false
                onNewTab()
            },
            onDismiss = { showTabOverview = false },
        )
    }
    if (showAppMenu) {
        AppMenuDialog(
            onDismiss = { showAppMenu = false },
            onNewTab = {
                showAppMenu = false
                onNewTab()
            },
            onOpen = {
                showAppMenu = false
                onOpenDocument()
            },
            onCopySelection = {
                showAppMenu = false
                state.copySelection()
                canvas.value?.invalidate()
            },
            onPaste = {
                showAppMenu = false
                state.pasteClipboard()
                canvas.value?.invalidateDocument()
            },
            onSave = {
                showAppMenu = false
                onSaveDocument()
            },
            onExport = {
                showAppMenu = false
                showExport = true
            },
            onExportSvgPages = {
                showAppMenu = false
                onExportSvgPages()
            },
            onImportPdf = {
                showAppMenu = false
                onImportPdf()
            },
            onImportSvg = {
                showAppMenu = false
                onImportSvg()
            },
            onImportXopp = {
                showAppMenu = false
                onImportXopp()
            },
            onSettings = {
                showAppMenu = false
                sidebarVisible = true
                sidebarPage = 1
            },
            onShortcuts = {
                showAppMenu = false
                showShortcuts = true
            },
            onAbout = {
                showAppMenu = false
                showAbout = true
            },
        )
    }
    if (showCanvasMenu) {
        CanvasMenuDialog(
            snapshot = snapshot,
            onDismiss = { showCanvasMenu = false },
            onZoomOut = {
                canvas.value?.let { it.zoomBy(0.8f, it.width / 2f, it.height / 2f) }
            },
            onZoomIn = {
                canvas.value?.let { it.zoomBy(1.25f, it.width / 2f, it.height / 2f) }
            },
            onZoomReset = { canvas.value?.resetZoom() },
            onZoomPageWidth = { canvas.value?.fitPageWidth() },
            onFitContent = { canvas.value?.fitContent() },
            onToggleTouchDrawing = {
                val mode = if (snapshot.inputMode == InputMode.FINGER_AND_PENCIL_DRAW) {
                    InputMode.FINGER_PAN_PENCIL_DRAW
                } else {
                    InputMode.FINGER_AND_PENCIL_DRAW
                }
                state.setInputMode(mode)
                onPersistInputMode(mode)
            },
            onClear = {
                showCanvasMenu = false
                pendingClear = true
            },
            onTogglePenSounds = {
                val enabled = !state.penSoundsEnabled
                state.setPenSoundsEnabled(enabled)
                onPersistPenSounds(enabled)
            },
            onToggleBlockPinchZoom = {
                val block = !state.blockPinchZoom
                state.setBlockPinchZoom(block)
                onPersistBlockPinchZoom(block)
            },
            onToggleRespectBorders = {
                val respect = !state.respectBordersWhenPasting
                state.setRespectBordersWhenPasting(respect)
                onPersistRespectBorders(respect)
            },
            onToggleSnapPositions = {
                val snap = !state.snapPositions
                state.setSnapPositions(snap)
                onPersistSnapPositions(snap)
            },
        )
    }
    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("Export") },
            text = {
                Column {
                    Text("Background", style = MaterialTheme.typography.labelLarge)
                    FilterChip(
                        selected = snapshot.exportWithBackground,
                        onClick = {
                            val enabled = !snapshot.exportWithBackground
                            state.setExportWithBackground(enabled)
                            onPersistExportBackground(enabled)
                        },
                        label = { Text(if (snapshot.exportWithBackground) "On" else "Off") },
                    )
                    FilterChip(
                        selected = snapshot.exportWithPattern,
                        onClick = {
                            val enabled = !snapshot.exportWithPattern
                            state.setExportWithPattern(enabled)
                            onPersistExportPattern(enabled)
                        },
                        label = { Text("Pattern: ${if (snapshot.exportWithPattern) "On" else "Off"}") },
                    )
                    FilterChip(
                        selected = snapshot.exportOptimizePrinting,
                        onClick = {
                            val enabled = !snapshot.exportOptimizePrinting
                            state.setExportOptimizePrinting(enabled)
                            onPersistExportOptimize(enabled)
                        },
                        label = {
                            Text("Optimize for printing: ${if (snapshot.exportOptimizePrinting) "On" else "Off"}")
                        },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    for (format in listOf("rnote", "svg", "png", "pdf")) {
                        TextButton(
                            onClick = {
                                showExport = false
                                onExportDocument(format)
                            },
                        ) { Text(format.uppercase(Locale.US)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text("Cancel") } },
        )
    }
    if (showShortcuts) {
        AlertDialog(
            onDismissRequest = { showShortcuts = false },
            title = { Text("Keyboard shortcuts") },
            text = {
                Column {
                    for (line in ShortcutLines) {
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showShortcuts = false }) { Text("Close") } },
        )
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("About") },
            text = { Text("Rnote for Android 0.2.3\nReuses the upstream drawing core.") },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Close") } },
        )
    }
    pendingCloseTab?.let { index ->
        AlertDialog(
            onDismissRequest = { pendingCloseTab = null },
            title = { Text("Discard changes?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCloseTab = null
                        onCloseTab(index)
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { pendingCloseTab = null }) { Text("Cancel") }
            },
        )
    }
    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text("Clear document?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = false
                        newDocument()
                    },
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = false }) { Text("Cancel") }
            },
        )
    }
    if (showNewConfirm) {
        AlertDialog(
            onDismissRequest = { showNewConfirm = false },
            title = { Text("Discard changes?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNewConfirm = false
                        newDocument()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showNewConfirm = false }) { Text("Cancel") }
            },
        )
    }
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("Discard changes?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirm = false
                        onExit()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("Cancel") }
            },
        )
    }
    textRequest?.let { request ->
        TextDialog(
            request = request,
            initialSize = request.element?.textFontSize ?: snapshot.textSize,
            onConfirm = { text, size ->
                state.setTextSize(size)
                val existing = request.element
                textRequest = null
                if (existing != null) {
                    state.updateText(existing, text)
                } else {
                    state.addText(text, request.x, request.y, size)
                }
                canvas.value?.invalidate()
            },
            onCancel = { textRequest = null },
        )
    }
}

private val ShortcutLines = listOf(
    "Ctrl+Z / Ctrl+Shift+Z       Undo / Redo",
    "Ctrl+S / Ctrl+O             Save / Open",
    "Ctrl+T / Ctrl+W             New / close tab",
    "Ctrl+C / Ctrl+X / Ctrl+V    Copy / Cut / Paste",
    "Ctrl+B / Ctrl+I             Bold / Italic",
    "Ctrl+1..6                   Pen styles",
    "Ctrl+= / Ctrl+- / Ctrl+0    Zoom",
    "Delete                      Delete selection",
    "Esc                         Cancel",
)

@Composable
private fun EditorHeader(
    snapshot: EditorSnapshot,
    focusMode: Boolean,
    onToggleSidebar: () -> Unit,
    onNewTab: () -> Unit,
    onSave: () -> Unit,
    onCanvasMenu: () -> Unit,
    onAppMenu: () -> Unit,
    onToggleFocus: () -> Unit,
    onTabOverview: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNewTab) {
                    Icon(Icons.Default.Add, contentDescription = "New tab")
                }
                TextButton(onClick = onTabOverview) { Text("Tabs") }
                IconButton(onClick = onToggleFocus) {
                    Icon(
                        Icons.Default.Star,
                        contentDescription = if (focusMode) {
                            "Exit focus mode"
                        } else {
                            "Focus mode"
                        },
                    )
                }
            }
            Text(
                text = if (snapshot.dirty) "${snapshot.name} •" else snapshot.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSave) { Text("Save") }
                IconButton(onClick = onToggleSidebar) {
                    Icon(Icons.Default.Menu, contentDescription = "Workspace")
                }
                IconButton(onClick = onCanvasMenu) {
                    Icon(Icons.Default.Settings, contentDescription = "Canvas menu")
                }
                IconButton(onClick = onAppMenu) {
                    Icon(Icons.Default.MoreVert, contentDescription = "App menu")
                }
            }
        }
    }
}

@Composable
private fun TabBar(
    tabs: List<String>,
    activeTab: Int,
    dirtyTabs: List<Boolean>,
    onSelect: (Int) -> Unit,
    onNew: () -> Unit,
    onClose: (Int) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((index, title) in tabs.withIndex()) {
                val selected = index == activeTab
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.surfaceVariant
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable { onSelect(index) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (dirtyTabs.getOrElse(index) { false }) "$title •" else title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                    if (tabs.size > 1) {
                        Text(
                            "  ×",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable { onClose(index) },
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            TextButton(onClick = onNew) { Text("+") }
        }
    }
}

@Composable
private fun ColorBar(
    snapshot: EditorSnapshot,
    onInkColor: (Int) -> Unit,
    onFillColor: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Ink", style = MaterialTheme.typography.labelSmall)
            for (color in InkColors) {
                Swatch(
                    color = color,
                    selected = snapshot.inkColor == color,
                    onClick = { onInkColor(color) },
                )
            }
            Text("Fill", style = MaterialTheme.typography.labelSmall)
            for (color in InkColors) {
                val fill = fillSwatch(color)
                Swatch(
                    color = fill,
                    selected = snapshot.fillColor == fill,
                    onClick = { onFillColor(fill) },
                )
            }
        }
    }
}

@Composable
private fun Swatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(Color(color))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline,
                shape = CircleShape,
            )
            .clickable { onClick() },
    )
}

@Composable
private fun PensPanel(
    snapshot: EditorSnapshot,
    onWidth: (Float) -> Unit,
    onEraserWidth: (Float) -> Unit,
    onEraserStyle: (EraserStyle) -> Unit,
    onShapeKind: (String) -> Unit,
    onShapeFill: (Boolean) -> Unit,
    onSelectorMode: (SelectorMode) -> Unit,
    onTextSize: (Float) -> Unit,
    onTextBold: (Boolean) -> Unit,
    onTextItalic: (Boolean) -> Unit,
    onTextAlignment: (String) -> Unit,
    onDeleteSelection: () -> Unit,
    onCopySelection: () -> Unit,
    onPasteClipboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.width(214.dp).heightIn(max = 560.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(toolLabel(snapshot.tool), style = MaterialTheme.typography.titleSmall)
            when (snapshot.tool) {
                Tool.PEN, Tool.MARKER -> BrushPage(snapshot = snapshot, onWidth = onWidth)
                Tool.SHAPER -> ShaperPage(
                    snapshot = snapshot,
                    onShapeKind = onShapeKind,
                    onShapeFill = onShapeFill,
                )
                Tool.TEXT -> TypewriterPage(
                    snapshot = snapshot,
                    onTextSize = onTextSize,
                    onTextBold = onTextBold,
                    onTextItalic = onTextItalic,
                    onTextAlignment = onTextAlignment,
                )
                Tool.ERASER -> EraserPage(
                    snapshot = snapshot,
                    onEraserWidth = onEraserWidth,
                    onEraserStyle = onEraserStyle,
                )
                Tool.SELECT -> SelectorPage(
                    snapshot = snapshot,
                    onSelectorMode = onSelectorMode,
                    onDeleteSelection = onDeleteSelection,
                    onCopySelection = onCopySelection,
                    onPasteClipboard = onPasteClipboard,
                )
                Tool.HAND -> ToolsPage()
            }
        }
    }
}

@Composable
private fun BrushPage(snapshot: EditorSnapshot, onWidth: (Float) -> Unit) {
    Text("Width", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (width in WidthPresets) {
            FilterChip(
                selected = snapshot.inkWidth == width,
                onClick = { onWidth(width) },
                label = { Text(width.toInt().toString()) },
                modifier = Modifier.weight(1f),
            )
        }
    }
    Slider(value = snapshot.inkWidth, onValueChange = onWidth, valueRange = 0.1f..32f)
    Text(String.format(Locale.US, "%.1f", snapshot.inkWidth))
    Text("Style", style = MaterialTheme.typography.labelLarge)
    Text(
        "Solid stroke with the upstream pen path builder.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun ShaperPage(
    snapshot: EditorSnapshot,
    onShapeKind: (String) -> Unit,
    onShapeFill: (Boolean) -> Unit,
) {
    Text("Shape", style = MaterialTheme.typography.labelLarge)
    for (row in EditorState.SHAPE_KINDS.chunked(2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (kind in row) {
                FilterChip(
                    selected = snapshot.shapeKind == kind,
                    onClick = { onShapeKind(kind) },
                    label = {
                        Text(
                            shapeKindLabel(kind),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    FilterChip(
        selected = snapshot.shapeFill,
        onClick = { onShapeFill(!snapshot.shapeFill) },
        label = { Text("Fill") },
    )
}

@Composable
private fun TypewriterPage(
    snapshot: EditorSnapshot,
    onTextSize: (Float) -> Unit,
    onTextBold: (Boolean) -> Unit,
    onTextItalic: (Boolean) -> Unit,
    onTextAlignment: (String) -> Unit,
) {
    Text("Size", style = MaterialTheme.typography.labelLarge)
    Slider(
        value = snapshot.textSize.coerceIn(8f, 96f),
        onValueChange = onTextSize,
        valueRange = 8f..96f,
    )
    Text(String.format(Locale.US, "%.0f", snapshot.textSize))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = snapshot.textBold,
            onClick = { onTextBold(!snapshot.textBold) },
            label = { Text("Bold") },
        )
        FilterChip(
            selected = snapshot.textItalic,
            onClick = { onTextItalic(!snapshot.textItalic) },
            label = { Text("Italic") },
        )
    }
    Text("Alignment", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (alignment in listOf("start", "center", "end")) {
            FilterChip(
                selected = snapshot.textAlignment == alignment,
                onClick = { onTextAlignment(alignment) },
                label = {
                    Text(
                        when (alignment) {
                            "start" -> "Left"
                            "center" -> "Center"
                            else -> "Right"
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun EraserPage(
    snapshot: EditorSnapshot,
    onEraserWidth: (Float) -> Unit,
    onEraserStyle: (EraserStyle) -> Unit,
) {
    Text("Style", style = MaterialTheme.typography.labelLarge)
    for (style in EraserStyle.entries) {
        FilterChip(
            selected = snapshot.eraserStyle == style,
            onClick = { onEraserStyle(style) },
            label = { Text(eraserStyleLabel(style)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Text("Width", style = MaterialTheme.typography.labelLarge)
    Slider(
        value = snapshot.eraserWidth.coerceIn(EditorState.ERASER_WIDTH_MIN, ERASER_SLIDER_MAX),
        onValueChange = onEraserWidth,
        valueRange = EditorState.ERASER_WIDTH_MIN..ERASER_SLIDER_MAX,
    )
    Text(String.format(Locale.US, "%.0f", snapshot.eraserWidth))
}

@Composable
private fun SelectorPage(
    snapshot: EditorSnapshot,
    onSelectorMode: (SelectorMode) -> Unit,
    onDeleteSelection: () -> Unit,
    onCopySelection: () -> Unit,
    onPasteClipboard: () -> Unit,
) {
    Text("Mode", style = MaterialTheme.typography.labelLarge)
    for (mode in SelectorMode.entries) {
        FilterChip(
            selected = snapshot.selectorMode == mode,
            onClick = { onSelectorMode(mode) },
            label = { Text(selectorModeLabel(mode)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Text("Selected: ${snapshot.selectionCount}", style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = onDeleteSelection, enabled = snapshot.selectionCount > 0) {
            Text("Delete")
        }
        TextButton(onClick = onCopySelection, enabled = snapshot.selectionCount > 0) {
            Text("Copy")
        }
        TextButton(onClick = onPasteClipboard, enabled = snapshot.clipboardCount > 0) {
            Text("Paste")
        }
    }
}

@Composable
private fun ToolsPage() {
    Text("Tools", style = MaterialTheme.typography.labelLarge)
    Text(
        "Hand: drag to move the canvas, pinch to zoom.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun PenPicker(
    tool: Tool,
    canUndo: Boolean,
    canRedo: Boolean,
    canFinishShape: Boolean,
    onTool: (Tool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFinishShape: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val styles = listOf(
                Tool.PEN,
                Tool.SHAPER,
                Tool.TEXT,
                Tool.ERASER,
                Tool.SELECT,
                Tool.HAND,
            )
            for (style in styles) {
                FilterChip(
                    selected = tool == style,
                    onClick = { onTool(style) },
                    label = { Text(penStyleLabel(style)) },
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            if (canFinishShape) {
                TextButton(onClick = onFinishShape) { Text("Finish") }
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(onClick = onUndo, enabled = canUndo) { Text("Undo") }
            TextButton(onClick = onRedo, enabled = canRedo) { Text("Redo") }
        }
    }
}

@Composable
private fun Sidebar(
    page: Int,
    onPage: (Int) -> Unit,
    snapshot: EditorSnapshot,
    recentDocuments: List<Pair<String, String>>,
    workspaceFolderName: String?,
    workspaceFiles: List<Pair<String, String>>,
    workspaceFolders: List<Pair<String, String>>,
    workspaceCanGoUp: Boolean,
    onChooseWorkspace: () -> Unit,
    onOpenWorkspaceFolder: (String, String) -> Unit,
    onWorkspaceGoUp: () -> Unit,
    onOpenWorkspaceFile: (String) -> Unit,
    onOpenRecent: (String) -> Unit,
    onOpenDocument: () -> Unit,
    onNewTab: () -> Unit,
    onInputMode: (InputMode) -> Unit,
    onEraserStyle: (EraserStyle) -> Unit,
    onEraserWidth: (Float) -> Unit,
    onLayout: (String) -> Unit,
    onBackground: (Int) -> Unit,
    onPattern: (String) -> Unit,
    onShowBorders: (Boolean) -> Unit,
    onPageFormat: (Float, Float) -> Unit,
    onShortcuts: () -> Unit,
    onPenSounds: (Boolean) -> Unit,
    onPenSoundVolume: (Float) -> Unit,
    onToggleBlockPinchZoom: () -> Unit,
    onToggleRespectBorders: () -> Unit,
    onToggleSnapPositions: () -> Unit,
    onToggle: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(340.dp).fillMaxHeight(),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = page == 0,
                    onClick = { onPage(0) },
                    label = { Text("Workspace") },
                )
                Spacer(modifier = Modifier.width(6.dp))
                FilterChip(
                    selected = page == 1,
                    onClick = { onPage(1) },
                    label = { Text("Settings") },
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onToggle) { Text("Hide") }
            }
            if (page == 0) {
                WorkspacePage(
                    recentDocuments = recentDocuments,
                    workspaceFolderName = workspaceFolderName,
                    workspaceFiles = workspaceFiles,
                    workspaceFolders = workspaceFolders,
                    workspaceCanGoUp = workspaceCanGoUp,
                    onChooseWorkspace = onChooseWorkspace,
                    onOpenWorkspaceFolder = onOpenWorkspaceFolder,
                    onWorkspaceGoUp = onWorkspaceGoUp,
                    onOpenWorkspaceFile = onOpenWorkspaceFile,
                    onOpenRecent = onOpenRecent,
                    onOpenDocument = onOpenDocument,
                    onNewTab = onNewTab,
                )
            } else {
                SettingsPage(
                    snapshot = snapshot,
                    onInputMode = onInputMode,
                    onEraserStyle = onEraserStyle,
                    onEraserWidth = onEraserWidth,
                    onLayout = onLayout,
                    onBackground = onBackground,
                    onPattern = onPattern,
                    onShowBorders = onShowBorders,
                    onPageFormat = onPageFormat,
                    onShortcuts = onShortcuts,
                    onPenSounds = onPenSounds,
                    onPenSoundVolume = onPenSoundVolume,
                    onToggleBlockPinchZoom = onToggleBlockPinchZoom,
                    onToggleRespectBorders = onToggleRespectBorders,
                    onToggleSnapPositions = onToggleSnapPositions,
                )
            }
        }
    }
}

@Composable
private fun WorkspacePage(
    recentDocuments: List<Pair<String, String>>,
    workspaceFolderName: String?,
    workspaceFiles: List<Pair<String, String>>,
    workspaceFolders: List<Pair<String, String>>,
    workspaceCanGoUp: Boolean,
    onChooseWorkspace: () -> Unit,
    onOpenWorkspaceFolder: (String, String) -> Unit,
    onWorkspaceGoUp: () -> Unit,
    onOpenWorkspaceFile: (String) -> Unit,
    onOpenRecent: (String) -> Unit,
    onOpenDocument: () -> Unit,
    onNewTab: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onOpenDocument) { Text("Open") }
            TextButton(onClick = onNewTab) { Text("New tab") }
        }
        Text(
            workspaceFolderName?.let { "Folder: $it" } ?: "No workspace folder",
            style = MaterialTheme.typography.labelLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onChooseWorkspace) { Text("Choose folder") }
            if (workspaceCanGoUp) {
                TextButton(onClick = onWorkspaceGoUp) { Text("Parent folder") }
            }
        }
        for ((uri, name) in workspaceFolders) {
            Surface(
                modifier = Modifier.fillMaxWidth()
                    .clickable { onOpenWorkspaceFolder(uri, name) },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    "▸ $name",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
        for ((uri, name) in workspaceFiles) {
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onOpenWorkspaceFile(uri) },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
        Text("Recent documents", style = MaterialTheme.typography.labelLarge)
        if (recentDocuments.isEmpty()) {
            Text("No recent documents.", style = MaterialTheme.typography.bodySmall)
        }
        for ((uri, name) in recentDocuments) {
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onOpenRecent(uri) },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsPage(
    snapshot: EditorSnapshot,
    onInputMode: (InputMode) -> Unit,
    onEraserStyle: (EraserStyle) -> Unit,
    onEraserWidth: (Float) -> Unit,
    onLayout: (String) -> Unit,
    onBackground: (Int) -> Unit,
    onPattern: (String) -> Unit,
    onShowBorders: (Boolean) -> Unit,
    onPageFormat: (Float, Float) -> Unit,
    onShortcuts: () -> Unit,
    onPenSounds: (Boolean) -> Unit,
    onPenSoundVolume: (Float) -> Unit,
    onToggleBlockPinchZoom: () -> Unit,
    onToggleRespectBorders: () -> Unit,
    onToggleSnapPositions: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Input", style = MaterialTheme.typography.labelLarge)
        for (mode in InputMode.entries) {
            RadioRow(
                label = inputModeLabel(mode),
                selected = snapshot.inputMode == mode,
                onClick = { onInputMode(mode) },
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text("Eraser", style = MaterialTheme.typography.labelLarge)
        for (style in EraserStyle.entries) {
            RadioRow(
                label = eraserStyleLabel(style),
                selected = snapshot.eraserStyle == style,
                onClick = { onEraserStyle(style) },
            )
        }
        Slider(
            value = snapshot.eraserWidth.coerceIn(EditorState.ERASER_WIDTH_MIN, ERASER_SLIDER_MAX),
            onValueChange = onEraserWidth,
            valueRange = EditorState.ERASER_WIDTH_MIN..ERASER_SLIDER_MAX,
        )
        Text(String.format(Locale.US, "Eraser width %.0f", snapshot.eraserWidth))
        Spacer(modifier = Modifier.height(6.dp))
        Text("Document", style = MaterialTheme.typography.labelLarge)
        for (layout in EditorState.LAYOUTS) {
            RadioRow(
                label = layoutLabel(layout),
                selected = snapshot.layout == layout,
                onClick = { onLayout(layout) },
            )
        }
        Text("Background", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (color in BackgroundColors) {
                Swatch(
                    color = color,
                    selected = snapshot.backgroundColor == color,
                    onClick = { onBackground(color) },
                )
            }
        }
        Text("Pattern", style = MaterialTheme.typography.labelLarge)
        for (pattern in EditorState.PATTERNS) {
            RadioRow(
                label = patternLabel(pattern),
                selected = snapshot.backgroundPattern == pattern,
                onClick = { onPattern(pattern) },
            )
        }
        FilterChip(
            selected = snapshot.showBorders,
            onClick = { onShowBorders(!snapshot.showBorders) },
            label = { Text("Page borders") },
        )
        Text("Page size", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, size) in PagePresets) {
                TextButton(onClick = { onPageFormat(size.first, size.second) }) {
                    Text(label)
                }
            }
        }
        Text("Canvas", style = MaterialTheme.typography.labelLarge)
        FilterChip(
            selected = snapshot.blockPinchZoom,
            onClick = onToggleBlockPinchZoom,
            label = { Text("Block pinch zoom") },
        )
        FilterChip(
            selected = snapshot.respectBorders,
            onClick = onToggleRespectBorders,
            label = { Text("Respect borders when pasting") },
        )
        FilterChip(
            selected = snapshot.snapPositions,
            onClick = onToggleSnapPositions,
            label = { Text("Snap positions") },
        )
        Text("Pen sounds", style = MaterialTheme.typography.labelLarge)
        FilterChip(
            selected = snapshot.penSounds,
            onClick = { onPenSounds(!snapshot.penSounds) },
            label = { Text(if (snapshot.penSounds) "On" else "Off") },
        )
        if (snapshot.penSounds) {
            Slider(
                value = snapshot.penSoundVolume.coerceIn(0f, 1f),
                onValueChange = onPenSoundVolume,
                valueRange = 0f..1f,
            )
            Text(String.format(Locale.US, "Volume %.0f%%", snapshot.penSoundVolume * 100f))
        }
        TextButton(onClick = onShortcuts) { Text("Keyboard shortcuts") }
    }
}

private val PagePresets = listOf(
    "A4" to (793.7f to 1122.5f),
    "A5" to (559.4f to 793.7f),
    "Letter" to (816f to 1056f),
)

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = CircleShape,
                )
                .background(
                    if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                ),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TabOverviewDialog(
    tabs: List<String>,
    activeTab: Int,
    dirtyTabs: List<Boolean>,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open tabs") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                for (row in tabs.indices.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (index in row) {
                            val selected = index == activeTab
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(74.dp)
                                    .clickable { onSelect(index) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                tonalElevation = if (selected) 3.dp else 0.dp,
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            if (dirtyTabs.getOrElse(index) { false }) {
                                                tabs[index] + " •"
                                            } else {
                                                tabs[index]
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (tabs.size > 1) {
                                            Text(
                                                "×",
                                                style = MaterialTheme.typography.titleMedium,
                                                modifier = Modifier
                                                    .clickable { onClose(index) }
                                                    .padding(start = 6.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        if (selected) "Active tab" else "Tap to switch",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            }
                        }
                        if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
                TextButton(onClick = onNewTab) { Text("+ New tab") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun AppMenuDialog(
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onOpen: () -> Unit,
    onCopySelection: () -> Unit,
    onPaste: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onExportSvgPages: () -> Unit,
    onImportPdf: () -> Unit,
    onImportSvg: () -> Unit,
    onImportXopp: () -> Unit,
    onSettings: () -> Unit,
    onShortcuts: () -> Unit,
    onAbout: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rnote") },
        text = {
            Column {
                for ((label, action) in listOf(
                    "New tab" to onNewTab,
                    "Open" to onOpen,
                    "Copy selection" to onCopySelection,
                    "Paste" to onPaste,
                    "Save" to onSave,
                    "Export" to onExport,
                    "Export SVG pages" to onExportSvgPages,
                    "Import PDF" to onImportPdf,
                    "Import SVG" to onImportSvg,
                    "Import XOPP" to onImportXopp,
                    "Settings" to onSettings,
                    "Keyboard shortcuts" to onShortcuts,
                    "About" to onAbout,
                )) {
                    TextButton(onClick = action) { Text(label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun CanvasMenuDialog(
    snapshot: EditorSnapshot,
    onDismiss: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomReset: () -> Unit,
    onZoomPageWidth: () -> Unit,
    onFitContent: () -> Unit,
    onToggleTouchDrawing: () -> Unit,
    onClear: () -> Unit,
    onTogglePenSounds: () -> Unit,
    onToggleBlockPinchZoom: () -> Unit,
    onToggleRespectBorders: () -> Unit,
    onToggleSnapPositions: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Canvas") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onZoomOut) { Text("Zoom out") }
                    TextButton(onClick = onZoomIn) { Text("Zoom in") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onZoomReset) { Text("Reset 100%") }
                    TextButton(onClick = onZoomPageWidth) { Text("Page width") }
                    TextButton(onClick = onFitContent) { Text("Fit content") }
                }
                FilterChip(
                    selected = snapshot.inputMode == InputMode.FINGER_AND_PENCIL_DRAW,
                    onClick = onToggleTouchDrawing,
                    label = { Text("Draw with touch") },
                )
                FilterChip(
                    selected = snapshot.penSounds,
                    onClick = onTogglePenSounds,
                    label = { Text("Pen sounds") },
                )
                FilterChip(
                    selected = snapshot.blockPinchZoom,
                    onClick = onToggleBlockPinchZoom,
                    label = { Text("Block pinch zoom") },
                )
                FilterChip(
                    selected = snapshot.respectBorders,
                    onClick = onToggleRespectBorders,
                    label = { Text("Respect borders") },
                )
                FilterChip(
                    selected = snapshot.snapPositions,
                    onClick = onToggleSnapPositions,
                    label = { Text("Snap positions") },
                )
                TextButton(onClick = onClear) { Text("Clear document") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun TextDialog(
    request: TextRequest,
    initialSize: Float,
    onConfirm: (String, Float) -> Unit,
    onCancel: () -> Unit,
) {
    var value by remember(request) { mutableStateOf(request.element?.text ?: "") }
    var size by remember(request) { mutableStateOf(initialSize) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (request.element != null) "Edit text" else "Add text") },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Text") },
                    minLines = 2,
                )
                Spacer(modifier = Modifier.size(8.dp))
                Slider(
                    value = size.coerceIn(8f, 96f),
                    onValueChange = { size = it },
                    valueRange = 8f..96f,
                )
                Text(String.format(Locale.US, "Size %.0f", size))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value, size) },
                enabled = value.isNotEmpty(),
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private fun penStyleLabel(tool: Tool): String = when (tool) {
    Tool.PEN -> "Brush"
    Tool.MARKER -> "Marker"
    Tool.SHAPER -> "Shaper"
    Tool.TEXT -> "Typewriter"
    Tool.ERASER -> "Eraser"
    Tool.SELECT -> "Selector"
    Tool.HAND -> "Tools"
}

private fun toolLabel(tool: Tool): String = when (tool) {
    Tool.PEN -> "Brush"
    Tool.MARKER -> "Marker"
    Tool.SHAPER -> "Shaper"
    Tool.TEXT -> "Typewriter"
    Tool.ERASER -> "Eraser"
    Tool.SELECT -> "Selector"
    Tool.HAND -> "Tools"
}

private fun selectorModeLabel(mode: SelectorMode): String = when (mode) {
    SelectorMode.RECTANGLE -> "Rectangle"
    SelectorMode.LASSO -> "Lasso"
    SelectorMode.SINGLE -> "Single"
    SelectorMode.INTERSECTING_PATH -> "Intersecting path"
}

private fun layoutLabel(layout: String): String = when (layout) {
    "infinite" -> "Infinite"
    "fixed_size" -> "Fixed size"
    "continuous_vertical" -> "Continuous vertical"
    "semi_infinite" -> "Semi infinite"
    else -> layout
}

private fun patternLabel(pattern: String): String = when (pattern) {
    "none" -> "None"
    "lines" -> "Lines"
    "grid" -> "Grid"
    "dots" -> "Dots"
    "isometric_grid" -> "Iso grid"
    "isometric_dots" -> "Iso dots"
    else -> pattern
}

private fun fillSwatch(color: Int): Int = (color and 0x00FFFFFF) or 0x55000000

private fun shapeKindLabel(kind: String): String = when (kind) {
    "line" -> "Line"
    "arrow" -> "Arrow"
    "rect" -> "Rect"
    "ellipse" -> "Ellipse"
    "foci_ellipse" -> "Foci"
    "grid" -> "Grid"
    "coords_2d" -> "2D"
    "coords_3d" -> "3D"
    "quadrant" -> "Quadrant"
    "quadbez" -> "Quad Bez"
    "cubbez" -> "Cub Bez"
    "polyline" -> "Polyline"
    "polygon" -> "Polygon"
    else -> kind
}

private fun eraserStyleLabel(style: EraserStyle): String = when (style) {
    EraserStyle.TRASH_COLLIDING_STROKES -> "Trash strokes"
    EraserStyle.SPLIT_COLLIDING_STROKES -> "Split strokes"
}

private fun inputModeLabel(mode: InputMode): String = when (mode) {
    InputMode.FINGER_PAN_PENCIL_DRAW -> "Finger: Pan · Pencil: Draw"
    InputMode.FINGER_AND_PENCIL_DRAW -> "Finger & Pencil: Draw"
}
