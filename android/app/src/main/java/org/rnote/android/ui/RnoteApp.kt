package org.rnote.android.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import org.rnote.android.canvas.CanvasView
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.EraserStyle
import org.rnote.android.editor.InputMode
import org.rnote.android.editor.SelectorMode
import org.rnote.android.model.Element
import org.rnote.android.editor.Tool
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
    val canUndo: Boolean,
    val canRedo: Boolean,
)

@Composable
fun RnoteApp(
    state: EditorState,
    tabRevision: Int,
    tabStates: List<EditorState>,
    activeTab: Int,
    onNewTab: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onCanvasView: (CanvasView) -> Unit,
    onOpenDocument: () -> Unit,
    onSaveDocument: () -> Unit,
    onPersistInputMode: (InputMode) -> Unit,
    onExportDocument: (String) -> Unit,
    onPersistEraserStyle: (EraserStyle) -> Unit,
    onPersistEraserWidth: (Float) -> Unit,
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
    var showSettings by remember { mutableStateOf(false) }
    var pendingCloseTab by remember { mutableStateOf<Int?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var showNewConfirm by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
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
        canUndo = state.canUndo,
        canRedo = state.canRedo,
    )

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
        Column(modifier = Modifier.fillMaxSize()) {
            TabStrip(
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
            EditorHeader(
                snapshot = snapshot,
                onNew = {
                    if (snapshot.dirty) {
                        showNewConfirm = true
                    } else {
                        state.newDocument()
                        canvas.value?.invalidateDocument()
                        canvas.value?.fitContent()
                    }
                },
                onOpen = onOpenDocument,
                onSave = onSaveDocument,
                onSettings = { showSettings = true },
                onExport = { showExport = true },
            )
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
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
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                }
                ParameterPanel(
                    snapshot = snapshot,
                    onWidth = state::setInkWidth,
                    onColor = state::setInkColor,
                    onEraserWidth = { width ->
                        state.setEraserWidth(width)
                        onPersistEraserWidth(width)
                    },
                    onShapeKind = state::setShapeKind,
                    onShapeFill = state::setShapeFill,
                    onFillColor = state::setFillColor,
                    onSelectorMode = state::setSelectorMode,
                    onTextSize = state::setTextSize,
                    onTextBold = state::setTextBold,
                    onTextItalic = state::setTextItalic,
                    onTextAlignment = state::setTextAlignment,
                    onDeleteSelection = { state.deleteSelection() },
                    onCopySelection = { state.copySelection() },
                    onPasteClipboard = { state.pasteClipboard() },
                    modifier = Modifier.width(168.dp).fillMaxHeight(),
                )
            }
            EditorToolbar(
                snapshot = snapshot,
                onTool = state::setTool,
                onUndo = { state.undo() },
                onRedo = { state.redo() },
                onFit = { canvas.value?.fitContent() },
                onFinishShape = { canvas.value?.finishShape() },
            )
        }
        }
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
    textRequest?.let { request ->
        TextDialog(
            request = request,
            initialSize = if (request.element != null) request.element.textFontSize else snapshot.textSize,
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
    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("Export") },
            text = {
                Column {
                    for (format in listOf("svg", "pdf")) {
                        TextButton(
                            onClick = {
                                showExport = false
                                onExportDocument(format)
                            },
                        ) { Text(format.uppercase(java.util.Locale.US)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text("Cancel") } },
        )
    }
    if (showSettings) {
        SettingsDialog(
            snapshot = snapshot,
            onLayout = state::setLayout,
            onPattern = state::setBackgroundPattern,
            onBackground = state::setBackgroundColor,
            onShowBorders = state::setShowBorders,
            inputMode = snapshot.inputMode,
            eraserStyle = snapshot.eraserStyle,
            onSelectInputMode = { mode ->
                state.setInputMode(mode)
                onPersistInputMode(mode)
            },
            onSelectEraserStyle = { style ->
                state.setEraserStyle(style)
                onPersistEraserStyle(style)
            },
            onClose = { showSettings = false },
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
    if (showNewConfirm) {
        AlertDialog(
            onDismissRequest = { showNewConfirm = false },
            title = { Text("Discard changes?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNewConfirm = false
                        state.newDocument()
                        canvas.value?.invalidateDocument()
                        canvas.value?.fitContent()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showNewConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun TabStrip(
    tabs: List<String>,
    activeTab: Int,
    dirtyTabs: List<Boolean>,
    onSelect: (Int) -> Unit,
    onNew: () -> Unit,
    onClose: (Int) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((index, title) in tabs.withIndex()) {
                val selected = index == activeTab
                Row(
                    modifier = Modifier
                        .clickable { onSelect(index) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (dirtyTabs.getOrElse(index) { false }) "$title •" else title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                    if (tabs.size > 1) {
                        Text(
                            "  ×",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable { onClose(index) },
                        )
                    }
                }
                if (index < tabs.lastIndex) {
                    Text("|", color = MaterialTheme.colorScheme.outline)
                }
            }
            TextButton(onClick = onNew) { Text("+") }
        }
    }
}

@Composable
private fun EditorHeader(
    snapshot: EditorSnapshot,
    onNew: () -> Unit,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onSettings: () -> Unit,
    onExport: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (snapshot.dirty) "${snapshot.name} •" else snapshot.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onNew) { Text("New") }
            TextButton(onClick = onOpen) { Text("Open") }
            TextButton(onClick = onSave) { Text("Save") }
            TextButton(onClick = onExport) { Text("Export") }
            TextButton(onClick = onSettings) { Text("Settings") }
        }
    }
}

@Composable
private fun ParameterPanel(
    snapshot: EditorSnapshot,
    onWidth: (Float) -> Unit,
    onColor: (Int) -> Unit,
    onEraserWidth: (Float) -> Unit,
    onShapeKind: (String) -> Unit,
    onShapeFill: (Boolean) -> Unit,
    onFillColor: (Int) -> Unit,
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
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (snapshot.tool == Tool.TEXT) {
                Text("Text", style = MaterialTheme.typography.labelLarge)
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
            } else if (snapshot.tool == Tool.SELECT) {
                Text("Selection", style = MaterialTheme.typography.labelLarge)
                for (mode in SelectorMode.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectorMode(mode) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = snapshot.selectorMode == mode,
                            onClick = { onSelectorMode(mode) },
                        )
                        Text(selectorModeLabel(mode))
                    }
                }
                Text(
                    "Selected: ${snapshot.selectionCount}",
                    style = MaterialTheme.typography.bodySmall,
                )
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
            } else if (snapshot.tool == Tool.SHAPER) {
                Text("Shape", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in EditorState.SHAPE_KINDS.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (kind in row) {
                                val selected = snapshot.shapeKind == kind
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outline,
                                            shape = MaterialTheme.shapes.small,
                                        )
                                        .clickable { onShapeKind(kind) }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        shapeKindLabel(kind),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                FilterChip(
                    selected = snapshot.shapeFill,
                    onClick = { onShapeFill(!snapshot.shapeFill) },
                    label = { Text("Fill") },
                )
                if (snapshot.shapeFill) {
                    Text("Fill color", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in InkColors.chunked(4)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (color in row) {
                                    val fill = fillSwatch(color)
                                    val selected = snapshot.fillColor == fill
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(fill))
                                            .border(
                                                width = if (selected) 3.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline,
                                                shape = CircleShape,
                                            )
                                            .clickable { onFillColor(fill) },
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (snapshot.tool == Tool.ERASER) {
                // The desktop eraser has its own width, separate from the pen.
                Text("Eraser width", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = snapshot.eraserWidth.coerceIn(
                        EditorState.ERASER_WIDTH_MIN,
                        ERASER_SLIDER_MAX,
                    ),
                    onValueChange = onEraserWidth,
                    valueRange = EditorState.ERASER_WIDTH_MIN..ERASER_SLIDER_MAX,
                )
                Text(String.format(Locale.US, "%.0f", snapshot.eraserWidth))
            } else {
            Text("Width", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (width in WidthPresets) {
                    val selected = snapshot.inkWidth == width
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline,
                                shape = MaterialTheme.shapes.small,
                            )
                            .clickable { onWidth(width) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(width.toInt().toString())
                    }
                }
            }
            Slider(
                value = snapshot.inkWidth,
                onValueChange = onWidth,
                valueRange = 0.1f..32f,
            )
            Text(String.format(Locale.US, "%.1f", snapshot.inkWidth))

            Text("Color", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in InkColors.chunked(4)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (color in row) {
                            val selected = snapshot.inkColor == color
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape,
                                    )
                                    .clickable { onColor(color) },
                            )
                        }
                    }
                }
            }
            }
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun EditorToolbar(
    snapshot: EditorSnapshot,
    onTool: (Tool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFit: () -> Unit,
    onFinishShape: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tool in listOf(
                Tool.PEN,
                Tool.MARKER,
                Tool.SHAPER,
                Tool.ERASER,
                Tool.SELECT,
                Tool.TEXT,
                Tool.HAND,
            )) {
                FilterChip(
                    selected = snapshot.tool == tool,
                    onClick = { onTool(tool) },
                    label = { Text(toolLabel(tool)) },
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            if (snapshot.shapeInProgress) {
                TextButton(onClick = onFinishShape) { Text("Finish shape") }
                Spacer(modifier = Modifier.width(6.dp))
            }
            TextButton(onClick = onUndo, enabled = snapshot.canUndo) { Text("Undo") }
            TextButton(onClick = onRedo, enabled = snapshot.canRedo) { Text("Redo") }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onFit) { Text("Fit canvas") }
        }
    }
}

@Composable
private fun SettingsDialog(
    snapshot: EditorSnapshot,
    onLayout: (String) -> Unit,
    onPattern: (String) -> Unit,
    onBackground: (Int) -> Unit,
    onShowBorders: (Boolean) -> Unit,
    inputMode: InputMode,
    eraserStyle: EraserStyle,
    onSelectInputMode: (InputMode) -> Unit,
    onSelectEraserStyle: (EraserStyle) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Settings") },
        text = {
            Column {
                Text("Input", style = MaterialTheme.typography.labelLarge)
                for (mode in InputMode.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectInputMode(mode) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = inputMode == mode,
                            onClick = { onSelectInputMode(mode) },
                        )
                        Text(inputModeLabel(mode))
                    }
                }
                Spacer(modifier = Modifier.size(12.dp))
                Text("Document", style = MaterialTheme.typography.labelLarge)
                for (layout in EditorState.LAYOUTS) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLayout(layout) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = snapshot.layout == layout,
                            onClick = { onLayout(layout) },
                        )
                        Text(layoutLabel(layout))
                    }
                }
                Text("Background", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (color in BackgroundColors) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .border(
                                    width = if (snapshot.backgroundColor == color) 3.dp else 1.dp,
                                    color = if (snapshot.backgroundColor == color) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape,
                                )
                                .clickable { onBackground(color) },
                        )
                    }
                }
                Spacer(modifier = Modifier.size(8.dp))
                Text("Pattern", style = MaterialTheme.typography.labelLarge)
                for (pattern in EditorState.PATTERNS) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPattern(pattern) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = snapshot.backgroundPattern == pattern,
                            onClick = { onPattern(pattern) },
                        )
                        Text(patternLabel(pattern))
                    }
                }
                FilterChip(
                    selected = snapshot.showBorders,
                    onClick = { onShowBorders(!snapshot.showBorders) },
                    label = { Text("Page borders") },
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text("Eraser", style = MaterialTheme.typography.labelLarge)
                for (style in EraserStyle.entries) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectEraserStyle(style) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = eraserStyle == style,
                            onClick = { onSelectEraserStyle(style) },
                        )
                        Text(eraserStyleLabel(style))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

private data class TextRequest(val x: Float, val y: Float, val element: Element?)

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

private val BackgroundColors = listOf(
    0xFFFFFFFF.toInt(),
    0xFFFDF6E3.toInt(),
    0xFFF0F0F0.toInt(),
    0xFF3C3C3C.toInt(),
    0xFF1B1B1F.toInt(),
)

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

/** Half-transparent fill variants of the ink swatches. */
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

private fun toolLabel(tool: Tool): String = when (tool) {
    Tool.SHAPER -> "Shaper"
    Tool.SELECT -> "Select"
    Tool.TEXT -> "Text"
    Tool.PEN -> "Pen"
    Tool.MARKER -> "Marker"
    Tool.ERASER -> "Eraser"
    Tool.HAND -> "Hand"
}

private fun inputModeLabel(mode: InputMode): String = when (mode) {
    InputMode.FINGER_PAN_PENCIL_DRAW -> "Finger: Pan · Pencil: Draw"
    InputMode.FINGER_AND_PENCIL_DRAW -> "Finger & Pencil: Draw"
}
