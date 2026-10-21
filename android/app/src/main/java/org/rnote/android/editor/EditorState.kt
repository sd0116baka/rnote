package org.rnote.android.editor

import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.model.Element
import org.rnote.android.model.InkPoint
import org.rnote.android.model.Bounds
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.RawJson
import org.rnote.android.model.TextTransform
import org.rnote.android.model.RnoteFile
import org.rnote.android.model.RnoteError
import org.rnote.android.model.colorJson
import org.rnote.android.model.StrokeSplit
import java.io.File
import kotlin.math.abs
import kotlin.math.round
import java.io.InputStream
import java.io.OutputStream

private const val DOCUMENT_SNAP_DISTANCE = 10f

/**
 * Editor state shared by the Compose shell, the canvas and the automation
 * entry point. The canvas and automation call these same methods, so input
 * does not change the document rules.
 */
class EditorState {
    /** Supplies measured text bounds on the device; null keeps the estimate. */
    var textBoundsProvider: ((Element) -> Bounds?)? = null

    companion object {
        const val AUTOSAVE_FILE_NAME = "autosave.rnote"
        const val ERASER_WIDTH_MIN = 1f
        const val ERASER_WIDTH_MAX = 500f

        /** Upstream `EraserConfig::WIDTH_DEFAULT`. */
        const val ERASER_WIDTH_DEFAULT = 12f

        /** Upstream `Layout` values the renderer understands. */
        val LAYOUTS = listOf("infinite", "fixed_size", "continuous_vertical", "semi_infinite")

        /** Upstream `PatternStyle` values the renderer draws. */
        val TEXT_ALIGNMENTS = listOf("start", "center", "end")

        val PATTERNS = listOf(
            "none",
            "lines",
            "grid",
            "dots",
            "isometric_grid",
            "isometric_dots",
        )

        /** Upstream shaper builders, in the desktop page order. */
        val SHAPE_KINDS = listOf(
            "line",
            "arrow",
            "rect",
            "ellipse",
            "foci_ellipse",
            "grid",
            "coords_2d",
            "coords_3d",
            "quadrant",
            "quadbez",
            "cubbez",
            "polyline",
            "polygon",
        )
    }

    var document: NoteDocument = NoteDocument()
        private set
    var tool: Tool = Tool.PEN
        private set
    var previousTool: Tool = Tool.PEN
        private set
    var inkColor: Int = 0xFF1B1B1F.toInt()
        private set
    var inkWidth: Float = 2f
        private set
    /** View position, kept so a recreated canvas shows the same place. */
    var viewOffsetX: Float = 0f
        private set
    var viewOffsetY: Float = 0f
        private set
    var viewZoom: Float = 1f
        private set

    var brushStyle: String = "smooth"
        private set
    var pressureCurve: String = "linear"
        private set
    var inputMode: InputMode = InputMode.FINGER_PAN_PENCIL_DRAW
        private set
    var eraserStyle: EraserStyle = EraserStyle.TRASH_COLLIDING_STROKES
        private set
    var selectorMode: SelectorMode = SelectorMode.RECTANGLE
        private set
    var textSize: Float = 32f
        private set
    var textBold: Boolean = false
        private set
    var textItalic: Boolean = false
        private set
    var textAlignment: String = "start"
        private set
    var penSoundsEnabled: Boolean = false
        private set
    /** True while the hardware space bar is held (desktop pan modifier). */
    var spacePanPressed: Boolean = false
    /** True while Ctrl is held, temporarily enabling shaper constraints. */
    var shapeConstraintsModifier: Boolean = false
    var blockPinchZoom: Boolean = false
        private set
    var respectBordersWhenPasting: Boolean = false
        private set
    var snapPositions: Boolean = false
        private set
    var exportWithBackground: Boolean = true
        private set
    var exportWithPattern: Boolean = true
        private set
    var exportOptimizePrinting: Boolean = false
        private set
    var penSoundVolume: Float = 0.5f
        private set
    private var selection: Set<Long> = emptySet()
    private var clipboard: List<Pair<String, Any>> = emptyList()
    private var gestureOriginals: LinkedHashMap<Long, Element>? = null
    private var gestureCurrent: MutableMap<Long, Long> = mutableMapOf()
    private var selectionCheckpointed = false
    var shapeKind: String = SHAPE_KINDS.first()
        private set
    var shapeFill: Boolean = false
        private set
    var fillColor: Int = 0x551E88E5.toInt()
        private set

    /** True while a shape construction waits for its final event. */
    var shapeInProgress: Boolean = false
        private set
    var eraserWidth: Float = ERASER_WIDTH_DEFAULT
        private set
    var revision: Long = 0
        private set

    private var eraseCheckpointed = false
    private val listeners = LinkedHashSet<() -> Unit>()

    val canUndo: Boolean get() = document.canUndo
    val canRedo: Boolean get() = document.canRedo
    val selectionCount: Int get() = selection.size
    val clipboardCount: Int get() = clipboard.size

    fun selectedElements(): List<Element> =
        document.elements.filter { it.id in selection }

    fun setBlockPinchZoom(block: Boolean) {
        blockPinchZoom = block
        notifyChanged()
    }

    fun setExportWithBackground(enabled: Boolean) {
        exportWithBackground = enabled
        notifyChanged()
    }

    fun setExportWithPattern(enabled: Boolean) {
        exportWithPattern = enabled
        notifyChanged()
    }

    fun setExportOptimizePrinting(enabled: Boolean) {
        exportOptimizePrinting = enabled
        notifyChanged()
    }

    fun setSnapPositions(snap: Boolean) {
        snapPositions = snap
        notifyChanged()
    }

    /** Snaps a world position to the page and background pattern grids. */
    fun snapPosition(x: Float, y: Float): FloatArray {
        val format = document.config.optJSONObject("format")
        val documentWidth = format?.optDouble("width", 793.7)?.toFloat() ?: 793.7f
        val documentHeight = format?.optDouble("height", 1123.0)?.toFloat() ?: 1123f
        val background = document.config.optJSONObject("background")
        val pattern = background?.optString("pattern") ?: "dots"
        val patternSize = background?.optJSONArray("pattern_size")
        val spacingX = patternSize?.optDouble(0, 32.0)?.toFloat() ?: 32f
        val spacingY = patternSize?.optDouble(1, 32.0)?.toFloat() ?: 32f

        val documentX = round(x / documentWidth) * documentWidth
        val documentY = round(y / documentHeight) * documentHeight
        val snappedX: Float
        val snappedY: Float
        when (pattern) {
            "none" -> {
                snappedX = x
                snappedY = y
            }
            "lines" -> {
                snappedX = x
                snappedY = (round(y / spacingY) * spacingY)
            }
            "grid", "dots" -> {
                snappedX = round(x / spacingX) * spacingX
                snappedY = round(y / spacingY) * spacingY
            }
            "isometric_grid", "isometric_dots" -> {
                val isometric = snapIsometric(x, y, spacingY)
                snappedX = isometric[0]
                snappedY = isometric[1]
            }
            else -> {
                snappedX = x
                snappedY = y
            }
        }
        val resultX = if (abs(documentX - x) < DOCUMENT_SNAP_DISTANCE) documentX else snappedX
        val resultY = if (abs(documentY - y) < DOCUMENT_SNAP_DISTANCE) documentY else snappedY
        return floatArrayOf(resultX, resultY)
    }

    /** Snaps a selection drag offset using the selection corner. */
    fun snapSelectionOffset(bounds: Bounds, dx: Float, dy: Float): FloatArray {
        if (!snapPositions) return floatArrayOf(dx, dy)
        val snapped = snapPosition(bounds.minX + dx, bounds.minY + dy)
        return floatArrayOf(snapped[0] - bounds.minX, snapped[1] - bounds.minY)
    }

    private fun snapIsometric(x: Float, y: Float, spacing: Float): FloatArray {
        val columnWidth = spacing * 1.7320508075688772f
        val rowHeight = spacing * 0.5f
        val q = x / columnWidth + y / spacing
        val r = x / columnWidth - y / spacing
        val s = -q - r
        var roundedQ = round(q)
        var roundedR = round(r)
        val roundedS = round(s)
        val qDiff = abs(roundedQ - q)
        val rDiff = abs(roundedR - r)
        val sDiff = abs(roundedS - s)
        if (qDiff > rDiff && qDiff > sDiff) {
            roundedQ = -roundedR - roundedS
        } else if (rDiff > sDiff) {
            roundedR = -roundedQ - roundedS
        }
        return floatArrayOf(
            (roundedQ + roundedR) * columnWidth * 0.5f,
            (roundedQ - roundedR) * rowHeight,
        )
    }

    fun setRespectBordersWhenPasting(respect: Boolean) {
        respectBordersWhenPasting = respect
        notifyChanged()
    }

    fun setPenSoundsEnabled(enabled: Boolean) {
        penSoundsEnabled = enabled
        notifyChanged()
    }

    fun setPenSoundVolume(volume: Float) {
        penSoundVolume = volume.coerceIn(0f, 1f)
        notifyChanged()
    }

    fun setTextSize(size: Float) {
        textSize = size.coerceIn(1f, 512f)
        notifyChanged()
    }

    fun setTextBold(bold: Boolean) {
        textBold = bold
        notifyChanged()
    }

    fun setTextItalic(italic: Boolean) {
        textItalic = italic
        notifyChanged()
    }

    fun setTextAlignment(alignment: String) {
        if (alignment !in TEXT_ALIGNMENTS) throw RnoteError("Unknown alignment: $alignment")
        textAlignment = alignment
        notifyChanged()
    }

    /** Creates a text stroke at the world position with the current style. */
    fun addText(text: String, x: Float, y: Float, size: Float = textSize): Element? {
        if (text.isEmpty()) return null
        val element = Element(textStroke(text, x, y, size))
        document.add(element)
        selection = setOf(element.id)
        notifyChanged()
        return element
    }

    /** Replaces the text of an existing text stroke as one undo step. */
    fun updateText(element: Element, text: String): Boolean {
        if (element.kind != "textstroke" || text.isEmpty()) return false
        document.checkpoint()
        val updated = element.withText(text)
        document.replaceAll(mapOf(element to updated))
        selection = setOf(updated.id)
        notifyChanged()
        return true
    }

    fun textStroke(text: String, x: Float, y: Float, size: Float = textSize): JSONObject {
        val style = JSONObject()
            .put("font_family", "sans-serif")
            .put("font_size", size.toDouble())
            .put("font_weight", if (textBold) 700 else 400)
            .put("font_style", if (textItalic) "italic" else "regular")
            .put("color", colorJson(inkColor))
            .put("max_width", 600.0)
            .put("alignment", textAlignment)
            .put("ranged_text_attributes", JSONArray())
        return JSONObject().put(
            "textstroke",
            JSONObject()
                .put("text", text)
                .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(x.toDouble()).put(y.toDouble()))
                .put("text_style", style),
        )
    }

    fun setSelectorMode(mode: SelectorMode) {
        selectorMode = mode
        notifyChanged()
    }

    fun setSelection(elements: Collection<Element>) {
        selection = elements.map { it.id }.toSet()
        notifyChanged()
    }

    fun clearSelection() {
        if (selection.isEmpty()) return
        selection = emptySet()
        notifyChanged()
    }

    fun selectAll(): Int {
        selection = document.elements.filter { it.supported }.map { it.id }.toSet()
        notifyChanged()
        return selection.size
    }

    /** Duplicates the selection in place and selects the copies. */
    fun duplicateSelection(): Int {
        val selected = selectedElements()
        if (selected.isEmpty()) return 0
        document.checkpoint()
        val copies = selected.map { Element(JSONObject(it.payload()), it.layer) }
        document.appendAll(copies)
        selection = copies.map { it.id }.toSet()
        notifyChanged()
        return copies.size
    }

    /** Moves the selection by one or ten document units, like the arrow keys. */
    fun nudgeSelection(dx: Float, dy: Float): Boolean {
        if (selection.isEmpty()) return false
        beginSelectionTransform()
        applySelectionTransform(
            JSONArray().put(
                JSONObject().put("type", "translate")
                    .put("dx", dx.toDouble())
                    .put("dy", dy.toDouble()),
            ),
        )
        endSelectionTransform()
        return true
    }

    fun deleteSelection(): Boolean {
        val selected = selectedElements()
        if (selected.isEmpty()) return false
        document.checkpoint()
        document.removeAll(selected, checkpoint = false)
        selection = emptySet()
        notifyChanged()
        return true
    }

    fun copySelection(): Boolean {
        val selected = selectedElements()
        if (selected.isEmpty()) return false
        clipboard = selected.map { it.payload() to it.layer }
        notifyChanged()
        return true
    }

    /** Pastes the clipboard with a small offset, as one undo step. */
    fun pasteClipboard(offset: Float = 20f): Int {
        if (clipboard.isEmpty()) return 0
        var dx = offset
        var dy = offset
        if (respectBordersWhenPasting && document.isBounded()) {
            // Keep the pasted elements inside the page by shifting the offset.
            var union: Bounds? = null
            for ((payload, layer) in clipboard) {
                val bounds = Element(JSONObject(payload), layer).bounds
                union = union?.union(bounds) ?: bounds
            }
            val paper = document.paperBounds()
            val bounds = union
            if (bounds != null) {
                if (bounds.minX + dx < paper.minX) dx = paper.minX - bounds.minX
                if (bounds.maxX + dx > paper.maxX) dx = paper.maxX - bounds.maxX
                if (bounds.minY + dy < paper.minY) dy = paper.minY - bounds.minY
                if (bounds.maxY + dy > paper.maxY) dy = paper.maxY - bounds.maxY
            }
        }
        val ops = JSONArray().put(
            JSONObject().put("type", "translate").put("dx", dx.toDouble())
                .put("dy", dy.toDouble()),
        )
        val additions = clipboard.mapNotNull { (payload, layer) ->
            val text = NativeCore.transform(payload, ops) ?: return@mapNotNull null
            Element(JSONObject(text), layer, source = RawJson.parseElement(text))
        }
        if (additions.isEmpty()) return 0
        document.checkpoint()
        document.appendAll(additions)
        selection = additions.map { it.id }.toSet()
        notifyChanged()
        return additions.size
    }

    /**
     * Starts a transform gesture. The checkpoint is taken once, then the
     * canvas sends cumulative ops while the pointer moves.
     */
    fun beginSelectionTransform() {
        if (gestureOriginals != null) return
        if (!selectionCheckpointed) {
            document.checkpoint()
            selectionCheckpointed = true
        }
        val originals = LinkedHashMap<Long, Element>()
        for (element in selectedElements()) originals[element.id] = element
        gestureOriginals = originals
        gestureCurrent = originals.keys.associateWith { it }.toMutableMap()
    }

    /** Applies cumulative ops on top of the elements at gesture start. */
    fun applySelectionTransform(ops: JSONArray) {
        val originals = gestureOriginals ?: return
        val replacements = LinkedHashMap<Element, Element>()
        for ((originalId, original) in originals) {
            val currentId = gestureCurrent[originalId] ?: continue
            val current = document.elements.firstOrNull { it.id == currentId } ?: continue
            val transformed = transformElement(original, ops) ?: continue
            replacements[current] = transformed
            gestureCurrent[originalId] = transformed.id
        }
        if (replacements.isEmpty()) return
        document.replaceAll(replacements)
        selection = gestureCurrent.values.toSet()
        notifyChanged()
    }

    fun endSelectionTransform() {
        gestureOriginals = null
        gestureCurrent = mutableMapOf()
        selectionCheckpointed = false
    }

    private fun transformElement(element: Element, ops: JSONArray): Element? {
        if (element.kind == "textstroke") {
            val raw = TextTransform.apply(element.raw, ops) ?: return null
            return Element(raw, element.layer)
        }
        val text = NativeCore.transform(element.payload(), ops) ?: return null
        return Element(JSONObject(text), element.layer, source = RawJson.parseElement(text))
    }

    init {
        document.onChanged = { notifyChanged() }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Replaces estimated text bounds with the measured shared layout. */
    private fun refreshTextBounds() {
        val provider = textBoundsProvider ?: return
        for (element in document.elements) {
            if (element.kind != "textstroke") continue
            element.layoutBounds = runCatching { provider(element) }.getOrNull()
        }
    }

    fun notifyChanged() {
        refreshTextBounds()
        revision++
        listeners.toList().forEach { it() }
    }

    fun setTool(next: Tool) {
        if (tool == next) return
        previousTool = tool
        tool = next
        eraseCheckpointed = false
        notifyChanged()
    }

    fun setInkColor(color: Int) {
        if (inkColor == color) return
        inkColor = color
        notifyChanged()
    }

    fun setInkWidth(width: Float) {
        val clamped = width.coerceIn(0.1f, 32f)
        if (inkWidth == clamped) return
        inkWidth = clamped
        notifyChanged()
    }

    fun setBrushStyle(style: String) {
        if (brushStyle == style) return
        brushStyle = style
        notifyChanged()
    }

    fun setPressureCurve(curve: String) {
        if (pressureCurve == curve) return
        pressureCurve = curve
        notifyChanged()
    }

    fun setTitle(title: String) {
        if (document.title == title) return
        document.title = title
        notifyChanged()
    }

    fun setInputMode(mode: InputMode) {
        if (inputMode == mode) return
        inputMode = mode
        notifyChanged()
    }

    /** Path of the recovery copy, when one exists. */
    var recoveryFile: File? = null
        private set

    /**
     * Writes a recovery copy of unsaved work. It does not change the document
     * file, the dirty flag or the undo history.
     */
    fun writeRecovery(file: File) {
        RnoteFile.writeAtomically(file, document.encode())
        recoveryFile = file
    }

    /** Loads a recovery copy as unsaved work. Undo history starts empty. */
    fun restoreRecovery(file: File) {
        val next = NoteDocument()
        next.decode(file.readBytes())
        next.markDirty()
        document = next.also { it.onChanged = { notifyChanged() } }
        recoveryFile = file
        eraseCheckpointed = false
        resetView()
        notifyChanged()
    }

    /** Drops the recovery copy after an explicit save, open or discard. */
    fun discardRecovery() {
        recoveryFile?.delete()
        recoveryFile = null
    }

    /** Records the camera after pan, zoom or fit. View changes never touch history. */
    fun recordCamera(offsetX: Float, offsetY: Float, zoom: Float) {
        viewOffsetX = offsetX
        viewOffsetY = offsetY
        viewZoom = zoom
    }

    private fun resetView() {
        viewOffsetX = 0f
        viewOffsetY = 0f
        viewZoom = 1f
    }

    fun newDocument(title: String = "Untitled") {
        document = NoteDocument().also {
            it.title = title
            it.onChanged = { notifyChanged() }
        }
        eraseCheckpointed = false
        resetView()
        discardRecovery()
        clearSelectionInternal()
        notifyChanged()
    }

    fun open(stream: InputStream, displayName: String? = null) {
        val next = NoteDocument()
        next.decode(stream.readBytes())
        if (!displayName.isNullOrBlank()) {
            next.title = displayName.removeSuffix(".rnote")
        }
        document = next.also { it.onChanged = { notifyChanged() } }
        eraseCheckpointed = false
        resetView()
        discardRecovery()
        clearSelectionInternal()
        notifyChanged()
    }

    fun loadFrom(file: File) {
        val next = NoteDocument()
        next.load(file)
        document = next.also { it.onChanged = { notifyChanged() } }
        eraseCheckpointed = false
        resetView()
        discardRecovery()
        clearSelectionInternal()
        notifyChanged()
    }

    fun saveTo(file: File) {
        document.save(file)
        discardRecovery()
        notifyChanged()
    }

    /** Saves through a document-provider stream; the caller owns the stream. */
    fun save(stream: OutputStream) {
        stream.write(document.encode())
        stream.flush()
        document.markSaved()
        discardRecovery()
    }

    fun undo(): Boolean {
        val changed = document.undo()
        clearSelectionInternal()
        notifyChanged()
        return changed
    }

    fun redo(): Boolean {
        val changed = document.redo()
        clearSelectionInternal()
        notifyChanged()
        return changed
    }

    private fun clearSelectionInternal() {
        selection = emptySet()
        gestureOriginals = null
        gestureCurrent = mutableMapOf()
        selectionCheckpointed = false
    }

    /**
     * Commits a stroke through the same path the canvas uses: upstream stroke
     * modeling first, then one document checkpoint.
     */
    fun addStroke(points: List<InkPoint>, toolOverride: Tool? = null): Element? {
        if (points.isEmpty()) return null
        val usedTool = toolOverride ?: tool
        val marker = usedTool == Tool.MARKER
        val element = NoteDocument.brush(
            points,
            inkColor,
            inkWidth,
            marker = marker,
            styleName = if (marker) "smooth" else brushStyle,
            curve = pressureCurve,
        )
        val samples = JSONArray()
        points.forEach { samples.put(it.toJson().put("time", it.time)) }
        val modeled = NativeCore.buildPath(samples, 2)
        if (modeled != null && modeled.optJSONArray("segments") != null) {
            val raw = JSONObject(element.raw.toString())
            raw.getJSONObject("brushstroke").put("path", JSONObject(modeled.toString()))
            element.raw = raw
        }
        document.add(element)
        return element
    }

    fun setLayout(layout: String) {
        if (layout !in LAYOUTS) throw RnoteError("Unknown layout: $layout")
        document.updateConfig { config -> config.put("layout", layout) }
        notifyChanged()
    }

    fun setBackgroundPattern(pattern: String) {
        if (pattern !in PATTERNS) throw RnoteError("Unknown pattern: $pattern")
        document.updateConfig { config ->
            val background = config.optJSONObject("background")
                ?: JSONObject().also { config.put("background", it) }
            background.put("pattern", pattern)
        }
        notifyChanged()
    }

    fun setBackgroundColor(color: Int) {
        document.updateConfig { config ->
            val background = config.optJSONObject("background")
                ?: JSONObject().also { config.put("background", it) }
            background.put("color", colorJson(color))
        }
        notifyChanged()
    }

    fun setPatternColor(color: Int) {
        document.updateConfig { config ->
            val background = config.optJSONObject("background")
                ?: JSONObject().also { config.put("background", it) }
            background.put("pattern_color", colorJson(color))
        }
        notifyChanged()
    }

    fun setPatternSize(width: Float, height: Float) {
        if (width < 4f || height < 4f) throw RnoteError("The pattern is too small.")
        document.updateConfig { config ->
            val background = config.optJSONObject("background")
                ?: JSONObject().also { config.put("background", it) }
            background.put(
                "pattern_size",
                JSONArray().put(width.toDouble()).put(height.toDouble()),
            )
        }
        notifyChanged()
    }

    fun setShowBorders(show: Boolean) {
        document.updateConfig { config ->
            val format = config.optJSONObject("format")
                ?: JSONObject().also { config.put("format", it) }
            format.put("show_borders", show)
        }
        notifyChanged()
    }

    /** Page size in document units, like the desktop page format. */
    fun setPageFormat(width: Float, height: Float, dpi: Float? = null) {
        if (width < 32f || height < 32f) throw RnoteError("The page is too small.")
        document.updateConfig { config ->
            val format = config.optJSONObject("format")
                ?: JSONObject().also { config.put("format", it) }
            format.put("width", width.toDouble())
            format.put("height", height.toDouble())
            if (dpi != null) format.put("dpi", dpi.toDouble())
        }
        notifyChanged()
    }

    val layout: String get() = document.config.optString("layout", "infinite")
    val backgroundPattern: String
        get() = document.config.optJSONObject("background")?.optString("pattern", "dots") ?: "dots"
    val showBorders: Boolean
        get() = document.config.optJSONObject("format")?.optBoolean("show_borders", true) ?: true

    fun setShapeKind(kind: String) {
        if (kind !in SHAPE_KINDS) throw RnoteError("Unknown shape kind: $kind")
        shapeKind = kind
        notifyChanged()
    }

    fun setShapeFill(fill: Boolean) {
        shapeFill = fill
        notifyChanged()
    }

    fun setFillColor(color: Int) {
        fillColor = color
        notifyChanged()
    }

    fun setShapeInProgress(inProgress: Boolean) {
        if (shapeInProgress == inProgress) return
        shapeInProgress = inProgress
        notifyChanged()
    }

    /** Style block shared by the shaper preview and the committed strokes. */
    fun shapeStyleJson(): JSONObject = JSONObject().put(
        "smooth",
        JSONObject()
            .put("stroke_width", inkWidth.toDouble())
            .put("stroke_color", colorJson(inkColor))
            .put(
                "fill_color",
                if (shapeFill) colorJson(fillColor) else JSONObject.NULL,
            )
            .put("pressure_curve", "const")
            .put("line_style", "solid")
            .put("line_cap", "straight"),
    )

    /**
     * Replays shaper pointer events through the upstream builders. The result
     * holds the live preview `commands` and, when finished, the `strokes`.
     */
    fun buildShape(events: List<JSONObject>, zoom: Float): JSONObject? {
        val effectiveEvents = if (snapPositions) {
            events.map { event ->
                val phase = event.optString("phase")
                if (phase == "down" || phase == "up") {
                    val position = event.optJSONArray("pos")
                    val x = position?.optDouble(0, 0.0)?.toFloat() ?: 0f
                    val y = position?.optDouble(1, 0.0)?.toFloat() ?: 0f
                    val snapped = snapPosition(x, y)
                    JSONObject()
                        .put("phase", phase)
                        .put("pos", JSONArray().put(snapped[0].toDouble()).put(snapped[1].toDouble()))
                        .put("pressure", event.optDouble("pressure", 1.0))
                } else {
                    event
                }
            }
        } else {
            events
        }
        if (effectiveEvents.isEmpty()) return null
        return NativeCore.buildShape(
            JSONObject()
                .put("kind", shapeKind)
                .put("style", shapeStyleJson())
                .put("zoom", zoom.toDouble())
                .put(
                    "constraints",
                    JSONObject()
                        .put("enabled", shapeConstraintsModifier)
                        .put(
                            "ratios",
                            JSONArray()
                                .put("one_to_one")
                                .put("horizontal")
                                .put("vertical"),
                        ),
                )
                .put("events", JSONArray(effectiveEvents)),
        )
    }

    /**
     * Replaces the content with imported elements, e.g. from a XOPP file. The
     * caller is expected to use a fresh tab, like the desktop import does.
     */
    fun importContent(
        elements: List<Pair<JSONObject, Any>>,
        layout: String,
        pageWidth: Float,
        pageHeight: Float,
    ): Int {
        if (elements.isEmpty()) throw RnoteError("The import has no content.")
        document.checkpoint()
        document.updateConfig { config ->
            config.put("layout", layout)
            val format = config.optJSONObject("format")
                ?: JSONObject().also { config.put("format", it) }
            format.put("width", pageWidth.toDouble())
            format.put("height", pageHeight.toDouble())
            val background = config.optJSONObject("background")
                ?: JSONObject().also { config.put("background", it) }
            background.put("pattern", "none")
        }
        document.appendAll(elements.map { (raw, layer) -> Element(raw, layer) })
        selection = emptySet()
        notifyChanged()
        return elements.size
    }

    /** Adds imported image objects as one undo step, on the image layer. */
    fun addImages(images: List<JSONObject>): Int {
        if (images.isEmpty()) return 0
        document.checkpoint()
        document.appendAll(images.map { Element(it, "image") })
        selection = document.elements.takeLast(images.size).map { it.id }.toSet()
        notifyChanged()
        return images.size
    }

    /** Adds every stroke of one finished construction as a single undo step. */
    fun addShapeStrokes(strokes: List<JSONObject>): Int {
        if (strokes.isEmpty()) return 0
        document.checkpoint()
        document.appendAll(strokes.map { Element(it) })
        return strokes.size
    }

    fun setEraserStyle(style: EraserStyle) {
        eraserStyle = style
        notifyChanged()
    }

    fun setEraserWidth(width: Float) {
        eraserWidth = width.coerceIn(ERASER_WIDTH_MIN, ERASER_WIDTH_MAX)
        notifyChanged()
    }

    /** Half width of the eraser tip, the distance the hit test uses. */
    fun eraserTolerance(): Float = maxOf(eraserWidth, ERASER_WIDTH_MIN) / 2f

    fun beginEraseGesture() {
        eraseCheckpointed = false
    }

    /**
     * Erases under the pointer. One checkpoint per gesture.
     *
     * `TRASH_COLLIDING_STROKES` removes whole strokes. `SPLIT_COLLIDING_STROKES`
     * removes only the covered parts of brush strokes and keeps the rest, like
     * the desktop app. Shape strokes are trashed in both modes, and preserved
     * object kinds are never touched.
     */
    fun eraseAt(x: Float, y: Float, tolerance: Float): Boolean {
        // Unsupported objects are only preserved; erasing them would delete data
        // that Android cannot show.
        // The desktop eraser ignores text and image strokes.
        val hits = document.elements.filter {
            it.supported && it.kind != "textstroke" && it.hit(x, y, tolerance)
        }
        if (hits.isEmpty()) return false
        if (eraserStyle == EraserStyle.SPLIT_COLLIDING_STROKES) {
            return splitErase(hits, x, y)
        }
        if (!eraseCheckpointed) {
            document.checkpoint()
            eraseCheckpointed = true
        }
        document.removeAll(hits, checkpoint = false)
        return true
    }

    private fun splitErase(hits: List<Element>, x: Float, y: Float): Boolean {
        val half = eraserTolerance()
        val bounds = Bounds(x - half, y - half, x + half, y + half)
        val leading = mutableMapOf<Element, Element>()
        val removed = mutableListOf<Element>()
        val additions = mutableListOf<Element>()
        for (element in hits) {
            if (element.kind != "brushstroke") {
                // Upstream trashes colliding shape strokes in both eraser modes.
                if (element.kind == "shapestroke") removed.add(element)
                continue
            }
            val result = StrokeSplit.split(element.raw, bounds, element.strokeWidth) ?: continue
            val next = result.leadingPath
            if (next != null) {
                leading[element] = element.withBrushPath(next)
            } else {
                removed.add(element)
            }
            for (piece in result.piecePaths) additions.add(element.withBrushPath(piece))
        }
        if (leading.isEmpty() && removed.isEmpty() && additions.isEmpty()) return false
        if (!eraseCheckpointed) {
            document.checkpoint()
            eraseCheckpointed = true
        }
        document.applyErase(leading, removed, additions)
        return true
    }

    fun endEraseGesture() {
        eraseCheckpointed = false
    }
}
