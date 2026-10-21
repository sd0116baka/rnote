package org.rnote.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.IntOffset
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
import kotlin.math.roundToInt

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

private val PagePresets = listOf(
    "A4" to (793.7f to 1122.5f),
    "A5" to (559.4f to 793.7f),
    "Letter" to (816f to 1056f),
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
    uiRequest: String?,
    onUiRequestHandled: () -> Unit,
    onTextInputActive: (Boolean) -> Unit,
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

    LaunchedEffect(uiRequest) {
        when (uiRequest) {
            "canvas-menu" -> showCanvasMenu = true
            "app-menu" -> showAppMenu = true
            "shortcuts" -> showShortcuts = true
            "overview" -> showTabOverview = true
            "clear" -> pendingClear = true
            "focus" -> focusMode = !focusMode
        }
        if (uiRequest != null) onUiRequestHandled()
    }
    LaunchedEffect(textRequest) { onTextInputActive(textRequest != null) }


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

    val colors = LocalRnoteColors.current
    Surface(modifier = Modifier.fillMaxSize(), color = colors.window) {
        key(tabRevision) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = colors.headerBar) {
                    Column(modifier = Modifier.statusBarsPadding()) {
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
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
                    }
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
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
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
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
                                modifier = Modifier.fillMaxSize().clipToBounds(),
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
                                    .navigationBarsPadding()
                                    .padding(bottom = 10.dp),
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
            onSelectAll = {
                showAppMenu = false
                state.selectAll()
                canvas.value?.invalidate()
            },
            onDeselect = {
                showAppMenu = false
                state.clearSelection()
                canvas.value?.invalidate()
            },
            onDuplicateSelection = {
                showAppMenu = false
                state.duplicateSelection()
                canvas.value?.invalidateDocument()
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
            onDismissRequest = { showExport = false },
            title = { Text("Export") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ToggleMenuRow(
                        "Background",
                        snapshot.exportWithBackground,
                    ) {
                        val enabled = !snapshot.exportWithBackground
                        state.setExportWithBackground(enabled)
                        onPersistExportBackground(enabled)
                    }
                    ToggleMenuRow(
                        "Pattern",
                        snapshot.exportWithPattern,
                    ) {
                        val enabled = !snapshot.exportWithPattern
                        state.setExportWithPattern(enabled)
                        onPersistExportPattern(enabled)
                    }
                    ToggleMenuRow(
                        "Optimize for printing",
                        snapshot.exportOptimizePrinting,
                    ) {
                        val enabled = !snapshot.exportOptimizePrinting
                        state.setExportOptimizePrinting(enabled)
                        onPersistExportOptimize(enabled)
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp)
                        .background(LocalRnoteColors.current.separator))
                    for (format in listOf("rnote", "svg", "png", "pdf")) {
                        DialogMenuRow(format.uppercase(Locale.US)) {
                            showExport = false
                            onExportDocument(format)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text("Cancel") } },
        )
    }
    if (showShortcuts) {
        AlertDialog(
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
            onDismissRequest = { showAbout = false },
            title = { Text("About") },
            text = { Text("Rnote for Android 0.2.3\nReuses the upstream drawing core.") },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Close") } },
        )
    }
    pendingCloseTab?.let { index ->
        AlertDialog(
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 430.dp),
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
        val colors = LocalRnoteColors.current
        val density = LocalDensity.current
        val viewWidth = canvas.value?.width ?: 0
        val screen = canvas.value?.worldToScreen(request.x, request.y)
            ?: floatArrayOf(80f, 80f)
        val editorWidthPx = with(density) { 300.dp.toPx() }
        val editorX = screen[0].coerceIn(8f, (viewWidth - editorWidthPx - 8f).coerceAtLeast(8f))
        val editorY = screen[1].coerceAtLeast(8f)
        var value by remember(request) { mutableStateOf(request.element?.text ?: "") }
        val size = request.element?.textFontSize ?: snapshot.textSize
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val commit = {
            if (value.isNotEmpty()) {
                val existing = request.element
                if (existing != null) {
                    state.updateText(existing, value)
                } else {
                    state.addText(value, request.x, request.y, size)
                }
                canvas.value?.invalidate()
            }
            textRequest = null
        }
        LaunchedEffect(request) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(editorX.roundToInt(), editorY.roundToInt()) }
                .widthIn(min = 240.dp, max = 340.dp)
                .then(rnoteCard())
                .padding(10.dp),
        ) {
            Column {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            commit()
                            keyboard?.hide()
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .padding(vertical = 4.dp),
                    decorationBox = { inner ->
                        if (value.isEmpty()) {
                            Text(
                                "Text",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.secondaryText,
                            )
                        }
                        inner()
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = {
                            textRequest = null
                            keyboard?.hide()
                        },
                    ) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            commit()
                            keyboard?.hide()
                        },
                    ) { Text("Done") }
                }
            }
        }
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
private fun RnoteSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
) {
    val colors = LocalRnoteColors.current
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = colors.accent,
            activeTrackColor = colors.accent,
            inactiveTrackColor = colors.separator,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

@Composable
private fun ChromeButton(
    glyph: RnoteGlyph,
    description: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(
                if (selected) colors.accent.copy(alpha = 0.20f) else Color.Transparent,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(
            glyph,
            if (enabled) colors.text else colors.secondaryText.copy(alpha = 0.5f),
            Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ToolbarButton(
    glyph: RnoteGlyph,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (selected) colors.text.copy(alpha = 0.12f) else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(glyph, colors.text, Modifier.size(18.dp))
    }
}

@Composable
private fun VerticalDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(24.dp)
            .background(LocalRnoteColors.current.separator),
    )
}

@Composable
private fun rnoteCard(): Modifier {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(12.dp)
    return Modifier
        .shadow(4.dp, shape)
        .background(colors.card, shape)
        .border(1.dp, colors.cardBorder.copy(alpha = 0.35f), shape)
}

private val PaletteColors = listOf(
    0xFF000000.toInt(),
    0x00000000,
    0xFF99C2EF.toInt(),
    0xFF1A5EAF.toInt(),
    0xFF26A369.toInt(),
    0xFFF7D42E.toInt(),
    0xFFF57800.toInt(),
    0xFFA31F33.toInt(),
    0xFFFFFFFF.toInt(),
)

@Composable
private fun PaletteSwatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = Modifier
            .size(width = 26.dp, height = 28.dp)
            .clip(shape)
            .background(if (color ushr 24 == 0) colors.card else Color(color))
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) colors.accent else colors.separator,
                shape = shape,
            )
            .clickable(onClick = onClick),
    ) {
        if (color ushr 24 == 0) {
            val stripe = colors.secondaryText
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color = stripe,
                    start = Offset(size.width * 0.2f, size.height * 0.8f),
                    end = Offset(size.width * 0.8f, size.height * 0.2f),
                    strokeWidth = 1.5f * density,
                )
            }
        }
    }
}

@Composable
private fun ToolButton(tool: Tool, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.text.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = when (tool) {
                    Tool.PEN -> "Brush"
                    Tool.MARKER -> "Marker"
                    Tool.SHAPER -> "Shaper"
                    Tool.TEXT -> "Typewriter"
                    Tool.ERASER -> "Eraser"
                    Tool.SELECT -> "Selector"
                    Tool.HAND -> "Tools"
                }
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        RnoteIcon(
            when (tool) {
                Tool.PEN, Tool.MARKER -> RnoteGlyph.Brush
                Tool.SHAPER -> RnoteGlyph.Shaper
                Tool.TEXT -> RnoteGlyph.Typewriter
                Tool.ERASER -> RnoteGlyph.Eraser
                Tool.SELECT -> RnoteGlyph.Selector
                Tool.HAND -> RnoteGlyph.Tools
            },
            colors.text,
            Modifier.size(20.dp),
        )
    }
}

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
    val colors = LocalRnoteColors.current
    Box(modifier = Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 6.dp)) {
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ChromeButton(RnoteGlyph.NewTab, "New tab", onNewTab)
            ChromeButton(RnoteGlyph.Tabs, "View open tabs", onTabOverview)
            ChromeButton(
                if (focusMode) RnoteGlyph.Close else RnoteGlyph.Focus,
                if (focusMode) "Exit focus mode" else "Focus mode",
                onToggleFocus,
                selected = focusMode,
            )
        }
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (snapshot.dirty) "${snapshot.name} •" else snapshot.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Rnote document",
                style = MaterialTheme.typography.labelSmall,
                color = colors.secondaryText,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ChromeButton(RnoteGlyph.Save, "Save document", onSave)
            ChromeButton(RnoteGlyph.Workspace, "Workspace", onToggleSidebar)
            ChromeButton(RnoteGlyph.CanvasMenu, "Canvas menu", onCanvasMenu)
            ChromeButton(RnoteGlyph.AppMenu, "App menu", onAppMenu)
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
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for ((index, title) in tabs.withIndex()) {
            val selected = index == activeTab
            val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
            Row(
                modifier = Modifier
                    .padding(end = 2.dp)
                    .height(30.dp)
                    .clip(shape)
                    .background(if (selected) colors.window else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.dp, colors.separator, shape)
                        else Modifier,
                    )
                    .clickable { onSelect(index) }
                    .padding(start = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (dirtyTabs.getOrElse(index) { false }) "$title •" else title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.text else colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp),
                )
                if (tabs.size > 1) {
                    Box(
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(18.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onClose(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        RnoteIcon(RnoteGlyph.Close, colors.secondaryText, Modifier.size(12.dp))
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onNew),
            contentAlignment = Alignment.Center,
        ) {
            RnoteIcon(RnoteGlyph.Plus, colors.secondaryText, Modifier.size(16.dp))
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
    var editingFill by remember { mutableStateOf(false) }
    var showCustomColor by remember { mutableStateOf(false) }
    Box(modifier = modifier.then(rnoteCard()).padding(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ToolbarButton(
                RnoteGlyph.StrokeColor,
                "Stroke color",
                selected = !editingFill,
            ) { editingFill = false }
            ToolbarButton(
                RnoteGlyph.FillColor,
                "Fill color",
                selected = editingFill,
            ) { editingFill = true }
            VerticalDivider()
            for (color in PaletteColors) {
                val applied = if (editingFill) fillSwatch(color) else color
                val selected = if (editingFill) {
                    (snapshot.fillColor and 0x00FFFFFF) == (applied and 0x00FFFFFF)
                } else {
                    snapshot.inkColor == color
                }
                PaletteSwatch(color = applied, selected = selected) {
                    if (editingFill) onFillColor(fillSwatch(color)) else onInkColor(color)
                }
            }
            ToolbarButton(RnoteGlyph.CustomColor, "Custom colour", selected = false) {
                showCustomColor = true
            }
        }
    }
    if (showCustomColor) {
        CustomColorDialog(
            initial = if (editingFill) snapshot.fillColor else snapshot.inkColor,
            onDismiss = { showCustomColor = false },
            onApply = { color ->
                showCustomColor = false
                if (editingFill) onFillColor(fillSwatch(color)) else onInkColor(color)
            },
        )
    }
}

@Composable
private fun CustomColorDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onApply: (Int) -> Unit,
) {
    val colors = LocalRnoteColors.current
    var hex by remember {
        mutableStateOf(String.format(Locale.US, "#%06X", initial and 0x00FFFFFF))
    }
    val parsed = parseHexColor(hex)
    AlertDialog(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.widthIn(max = 380.dp),
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(parsed?.let { Color(it) } ?: colors.card)
                            .border(1.dp, colors.separator, RoundedCornerShape(6.dp)),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { hex = it.uppercase(Locale.US) },
                        singleLine = true,
                        label = { Text("#RRGGBB") },
                    )
                }
                Text(
                    "Enter #RRGGBB or #AARRGGBB",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.secondaryText,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onApply) },
                enabled = parsed != null,
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    if (!hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
    val value = hex.toLongOrNull(16) ?: return null
    return if (hex.length == 6) {
        (0xFF000000L or value).toInt()
    } else {
        value.toInt()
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
private fun PillSelectButton(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(
                if (selected) colors.accent.copy(alpha = 0.18f) else Color.Transparent,
            )
            .border(
                1.dp,
                if (selected) colors.accent.copy(alpha = 0.7f) else colors.separator,
                RoundedCornerShape(7.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                !enabled -> colors.secondaryText.copy(alpha = 0.5f)
                selected -> colors.accent
                else -> colors.text
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.selectedRow else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(
                    2.dp,
                    if (selected) colors.accent else colors.secondaryText,
                    RoundedCornerShape(7.dp),
                )
                .background(if (selected) colors.accent else Color.Transparent),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.text)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = LocalRnoteColors.current.secondaryText,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun PresetCircle(width: Float, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.text.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Stroke preset ${width.toInt()}" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) {
            drawCircle(
                color = colors.text,
                radius = (2.5f + width).coerceAtMost(8f) * density,
            )
        }
    }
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
    val colors = LocalRnoteColors.current
    Column(
        modifier = modifier
            .width(214.dp)
            .heightIn(max = 560.dp)
            .then(rnoteCard())
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            toolLabel(snapshot.tool),
            style = MaterialTheme.typography.titleSmall,
            color = colors.text,
        )
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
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

@Composable
private fun BrushPage(snapshot: EditorSnapshot, onWidth: (Float) -> Unit) {
    val colors = LocalRnoteColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Width", style = MaterialTheme.typography.bodyMedium, color = colors.text)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            String.format(Locale.US, "%.1f", snapshot.inkWidth),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText,
        )
    }
    RnoteSlider(
        value = snapshot.inkWidth.coerceIn(0.1f, 32f),
        onValueChange = onWidth,
        valueRange = 0.1f..32f,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ToolbarButton(RnoteGlyph.Minus, "Decrease width", selected = false) {
            onWidth((snapshot.inkWidth - 1f).coerceAtLeast(0.1f))
        }
        for (preset in WidthPresets) {
            PresetCircle(preset, snapshot.inkWidth == preset) { onWidth(preset) }
        }
        ToolbarButton(RnoteGlyph.Plus, "Increase width", selected = false) {
            onWidth((snapshot.inkWidth + 1f).coerceAtMost(32f))
        }
    }
    SectionTitle("Style")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PillSelectButton("Smooth", selected = true) { }
    }
}

@Composable
private fun ShaperPage(
    snapshot: EditorSnapshot,
    onShapeKind: (String) -> Unit,
    onShapeFill: (Boolean) -> Unit,
) {
    val colors = LocalRnoteColors.current
    Text("Shape", style = MaterialTheme.typography.bodyMedium, color = colors.text)
    for (row in EditorState.SHAPE_KINDS.chunked(2)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (kind in row) {
                Box(modifier = Modifier.weight(1f)) {
                    PillSelectButton(
                        shapeKindLabel(kind),
                        selected = snapshot.shapeKind == kind,
                    ) { onShapeKind(kind) }
                }
            }
            if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PillSelectButton("Fill", selected = snapshot.shapeFill) {
            onShapeFill(!snapshot.shapeFill)
        }
    }
}

@Composable
private fun TypewriterPage(
    snapshot: EditorSnapshot,
    onTextSize: (Float) -> Unit,
    onTextBold: (Boolean) -> Unit,
    onTextItalic: (Boolean) -> Unit,
    onTextAlignment: (String) -> Unit,
) {
    val colors = LocalRnoteColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Size", style = MaterialTheme.typography.bodyMedium, color = colors.text)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            String.format(Locale.US, "%.0f", snapshot.textSize),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText,
        )
    }
    RnoteSlider(
        value = snapshot.textSize.coerceIn(8f, 96f),
        onValueChange = onTextSize,
        valueRange = 8f..96f,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            PillSelectButton("B", selected = snapshot.textBold) {
                onTextBold(!snapshot.textBold)
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            PillSelectButton("I", selected = snapshot.textItalic) {
                onTextItalic(!snapshot.textItalic)
            }
        }
    }
    SectionTitle("Alignment")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (alignment in listOf("start", "center", "end")) {
            Box(modifier = Modifier.weight(1f)) {
                PillSelectButton(
                    when (alignment) {
                        "start" -> "Left"
                        "center" -> "Center"
                        else -> "Right"
                    },
                    selected = snapshot.textAlignment == alignment,
                ) { onTextAlignment(alignment) }
            }
        }
    }
}

@Composable
private fun EraserPage(
    snapshot: EditorSnapshot,
    onEraserWidth: (Float) -> Unit,
    onEraserStyle: (EraserStyle) -> Unit,
) {
    val colors = LocalRnoteColors.current
    Text("Style", style = MaterialTheme.typography.bodyMedium, color = colors.text)
    for (style in EraserStyle.entries) {
        OptionRow(
            label = eraserStyleLabel(style),
            selected = snapshot.eraserStyle == style,
        ) { onEraserStyle(style) }
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Width", style = MaterialTheme.typography.bodyMedium, color = colors.text)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            String.format(Locale.US, "%.0f", snapshot.eraserWidth),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText,
        )
    }
    RnoteSlider(
        value = snapshot.eraserWidth.coerceIn(EditorState.ERASER_WIDTH_MIN, ERASER_SLIDER_MAX),
        onValueChange = onEraserWidth,
        valueRange = EditorState.ERASER_WIDTH_MIN..ERASER_SLIDER_MAX,
    )
}

@Composable
private fun SelectorPage(
    snapshot: EditorSnapshot,
    onSelectorMode: (SelectorMode) -> Unit,
    onDeleteSelection: () -> Unit,
    onCopySelection: () -> Unit,
    onPasteClipboard: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Text("Mode", style = MaterialTheme.typography.bodyMedium, color = colors.text)
    for (mode in SelectorMode.entries) {
        OptionRow(
            label = selectorModeLabel(mode),
            selected = snapshot.selectorMode == mode,
        ) { onSelectorMode(mode) }
    }
    SectionTitle("Selection: ${snapshot.selectionCount}")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            PillSelectButton("Delete", selected = false, enabled = snapshot.selectionCount > 0) {
                onDeleteSelection()
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            PillSelectButton("Copy", selected = false, enabled = snapshot.selectionCount > 0) {
                onCopySelection()
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            PillSelectButton("Paste", selected = false, enabled = snapshot.clipboardCount > 0) {
                onPasteClipboard()
            }
        }
    }
}

@Composable
private fun ToolsPage() {
    Text(
        "Hand: drag to move the canvas, pinch to zoom.",
        style = MaterialTheme.typography.bodySmall,
        color = LocalRnoteColors.current.secondaryText,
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
    Box(modifier = modifier.then(rnoteCard()).padding(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (style in listOf(
                Tool.PEN,
                Tool.SHAPER,
                Tool.TEXT,
                Tool.ERASER,
                Tool.SELECT,
                Tool.HAND,
            )) {
                ToolButton(tool = style, selected = tool == style) { onTool(style) }
            }
            Box(modifier = Modifier.padding(horizontal = 4.dp)) { VerticalDivider() }
            ChromeButton(RnoteGlyph.Undo, "Undo", onUndo, enabled = canUndo)
            ChromeButton(RnoteGlyph.Redo, "Redo", onRedo, enabled = canRedo)
            if (canFinishShape) {
                ChromeButton(RnoteGlyph.Check, "Finish shape", onFinishShape)
            }
        }
    }
}

@Composable
private fun SegmentButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.window else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.text else colors.secondaryText,
        )
    }
}

@Composable
private fun SidebarRow(
    glyph: RnoteGlyph,
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) colors.selectedRow else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RnoteIcon(glyph, colors.secondaryText, Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    val colors = LocalRnoteColors.current
    Surface(
        modifier = Modifier.width(340.dp).fillMaxHeight(),
        color = colors.sidebar,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.headerBar)
                        .padding(2.dp),
                ) {
                    SegmentButton("Workspace", page == 0) { onPage(0) }
                    SegmentButton("Settings", page == 1) { onPage(1) }
                }
                Spacer(modifier = Modifier.weight(1f))
                ChromeButton(RnoteGlyph.Close, "Hide sidebar", onToggle)
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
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
    val colors = LocalRnoteColors.current
    var query by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(colors.window)
                .border(1.dp, colors.separator, RoundedCornerShape(7.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(
                            "Search files…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                        )
                    }
                    inner()
                },
            )
        }
        Text(
            workspaceFolderName ?: "No workspace folder",
            style = MaterialTheme.typography.titleSmall,
            color = colors.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
        SidebarRow(RnoteGlyph.Folder, "Open / Import…", onClick = onOpenDocument)
        if (workspaceFolderName == null) {
            SidebarRow(RnoteGlyph.Folder, "Choose folder", onClick = onChooseWorkspace)
        }
        if (workspaceCanGoUp) {
            SidebarRow(RnoteGlyph.Up, "Parent folder", onClick = onWorkspaceGoUp)
        }
        val visibleFolders = workspaceFolders.filter { it.second.contains(query, ignoreCase = true) }
        val visibleFiles = workspaceFiles.filter { it.second.contains(query, ignoreCase = true) }
        for ((uri, name) in visibleFolders) {
            SidebarRow(RnoteGlyph.Folder, name) { onOpenWorkspaceFolder(uri, name) }
        }
        for ((uri, name) in visibleFiles) {
            SidebarRow(RnoteGlyph.File, name) { onOpenWorkspaceFile(uri) }
        }
        SectionTitle("Recent documents")
        if (recentDocuments.isEmpty()) {
            Text(
                "No recent documents.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        for ((uri, name) in recentDocuments.filter {
            it.second.contains(query, ignoreCase = true)
        }) {
            SidebarRow(RnoteGlyph.File, name) { onOpenRecent(uri) }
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
    val colors = LocalRnoteColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SectionTitle("Input")
        for (mode in InputMode.entries) {
            OptionRow(inputModeLabel(mode), snapshot.inputMode == mode) { onInputMode(mode) }
        }
        SectionTitle("Eraser")
        for (style in EraserStyle.entries) {
            OptionRow(eraserStyleLabel(style), snapshot.eraserStyle == style) { onEraserStyle(style) }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                String.format(Locale.US, "Width %.0f", snapshot.eraserWidth),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
        RnoteSlider(
            value = snapshot.eraserWidth.coerceIn(EditorState.ERASER_WIDTH_MIN, ERASER_SLIDER_MAX),
            onValueChange = onEraserWidth,
            valueRange = EditorState.ERASER_WIDTH_MIN..ERASER_SLIDER_MAX,
        )
        SectionTitle("Document")
        for (layout in EditorState.LAYOUTS) {
            OptionRow(layoutLabel(layout), snapshot.layout == layout) { onLayout(layout) }
        }
        SectionTitle("Background")
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (color in BackgroundColors) {
                PaletteSwatch(
                    color = color,
                    selected = snapshot.backgroundColor == color,
                ) { onBackground(color) }
            }
        }
        SectionTitle("Pattern")
        for (pattern in EditorState.PATTERNS) {
            OptionRow(patternLabel(pattern), snapshot.backgroundPattern == pattern) {
                onPattern(pattern)
            }
        }
        OptionRow("Page borders", snapshot.showBorders) { onShowBorders(!snapshot.showBorders) }
        SectionTitle("Page size")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((label, size) in PagePresets) {
                PillSelectButton(label, selected = false) {
                    onPageFormat(size.first, size.second)
                }
            }
        }
        SectionTitle("Canvas")
        OptionRow("Block pinch zoom", snapshot.blockPinchZoom, onToggleBlockPinchZoom)
        OptionRow("Respect borders", snapshot.respectBorders, onToggleRespectBorders)
        OptionRow("Snap positions", snapshot.snapPositions, onToggleSnapPositions)
        SectionTitle("Pen sounds")
        OptionRow("Pen sounds", snapshot.penSounds) { onPenSounds(!snapshot.penSounds) }
        if (snapshot.penSounds) {
            Slider(
                value = snapshot.penSoundVolume.coerceIn(0f, 1f),
                onValueChange = onPenSoundVolume,
                valueRange = 0f..1f,
            )
        }
        SectionTitle("Shortcuts")
        SidebarRow(RnoteGlyph.CanvasMenu, "Keyboard shortcuts", onClick = onShortcuts)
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
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.widthIn(max = 430.dp),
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
                                color = LocalRnoteColors.current.card,
                                border = androidx.compose.foundation.BorderStroke(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) {
                                        LocalRnoteColors.current.accent
                                    } else {
                                        LocalRnoteColors.current.separator
                                    },
                                ),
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
                                            Box(
                                                modifier = Modifier
                                                    .padding(start = 6.dp)
                                                    .size(20.dp)
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable { onClose(index) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                RnoteIcon(
                                                    RnoteGlyph.Close,
                                                    LocalRnoteColors.current.secondaryText,
                                                    Modifier.size(12.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        if (selected) "Active tab" else "Tap to switch",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LocalRnoteColors.current.secondaryText,
                                    )
                                }
                            }
                        }
                        if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
                DialogMenuRow("+ New tab", onClick = onNewTab)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun DialogMenuRow(
    label: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = when {
                !enabled -> colors.secondaryText.copy(alpha = 0.5f)
                destructive -> colors.destructive
                else -> colors.text
            },
        )
    }
}

@Composable
private fun ToggleMenuRow(label: String, checked: Boolean, onClick: () -> Unit) {
    val colors = LocalRnoteColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.text)
        Spacer(modifier = Modifier.weight(1f))
        if (checked) {
            RnoteIcon(RnoteGlyph.Check, colors.accent, Modifier.size(14.dp))
        }
    }
}

@Composable
private fun AppMenuDialog(
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onOpen: () -> Unit,
    onCopySelection: () -> Unit,
    onSelectAll: () -> Unit,
    onDeselect: () -> Unit,
    onDuplicateSelection: () -> Unit,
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
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.widthIn(max = 430.dp),
        onDismissRequest = onDismiss,
        title = { Text("Rnote") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                for ((label, action) in listOf(
                    "New tab" to onNewTab,
                    "Open / Import" to onOpen,
                    "Copy selection" to onCopySelection,
                    "Select all" to onSelectAll,
                    "Deselect" to onDeselect,
                    "Duplicate selection" to onDuplicateSelection,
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
                    DialogMenuRow(label, onClick = action)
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
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.widthIn(max = 430.dp),
        onDismissRequest = onDismiss,
        title = { Text("Canvas") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DialogMenuRow("Zoom in", onClick = onZoomIn)
                DialogMenuRow("Zoom out", onClick = onZoomOut)
                DialogMenuRow("Reset zoom (100%)", onClick = onZoomReset)
                DialogMenuRow("Zoom to page width", onClick = onZoomPageWidth)
                DialogMenuRow("Fit content", onClick = onFitContent)
                Box(modifier = Modifier.fillMaxWidth().height(1.dp)
                    .background(LocalRnoteColors.current.separator))
                ToggleMenuRow(
                    "Draw with touch",
                    snapshot.inputMode == InputMode.FINGER_AND_PENCIL_DRAW,
                    onToggleTouchDrawing,
                )
                ToggleMenuRow("Pen sounds", snapshot.penSounds, onTogglePenSounds)
                ToggleMenuRow("Block pinch zoom", snapshot.blockPinchZoom, onToggleBlockPinchZoom)
                ToggleMenuRow("Respect borders", snapshot.respectBorders, onToggleRespectBorders)
                ToggleMenuRow("Snap positions", snapshot.snapPositions, onToggleSnapPositions)
                Box(modifier = Modifier.fillMaxWidth().height(1.dp)
                    .background(LocalRnoteColors.current.separator))
                DialogMenuRow("Clear document", destructive = true, onClick = onClear)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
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
