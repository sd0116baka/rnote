package org.rnote.android.automation

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.MainActivity
import org.rnote.android.core.NativeCore
import org.rnote.android.editor.EditorSettings
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.EraserStyle
import org.rnote.android.editor.InkPointLike
import org.rnote.android.editor.Selection
import org.rnote.android.editor.SelectorMode
import org.rnote.android.editor.InputMode
import org.rnote.android.editor.Tool
import org.rnote.android.model.Bounds
import org.rnote.android.model.InkPoint
import org.rnote.android.model.RnoteError
import java.io.File

/**
 * JSON command entry used by debug instrumentation and the debug broadcast
 * receiver. Commands call the same [EditorState] and canvas methods as the UI.
 */
object EditorAutomation {
    const val TAG = "RNOTE_AUTOMATION"
    const val STATE_FILE_NAME = "automation-state.json"

    fun execute(activity: MainActivity, command: JSONObject): JSONObject {
        val result = JSONObject()
        if (!activity.isStateReady) {
            result.put("ok", false)
            result.put("error", "The editor state is not ready.")
            persist(activity, result)
            Log.i(TAG, result.toString())
            return result
        }
        try {
            run(activity, command.optString("type"), command)
            result.put("ok", true)
        } catch (error: Exception) {
            result.put("error", (error as? RnoteError)?.message ?: error.message ?: "The command failed.")
            result.put("ok", false)
        }
        fillState(activity, activity.state, activity.canvasView?.zoom(), result)
        persist(activity, result)
        Log.i(TAG, result.toString())
        return result
    }

    private fun run(activity: MainActivity, type: String, command: JSONObject) {
        val state = activity.state
        when (type) {
            "new" -> {
                state.newDocument()
                activity.canvasView?.invalidateDocument()
                activity.canvasView?.fitContent()
            }
            "stroke" -> stroke(state, command)
            "erase" -> erase(state, command)
            "shape" -> shape(activity, state, command)
            "newTab" -> activity.openNewTab()
            "selectTab" -> {
                val index = command.optInt("index", -1)
                if (index < 0) throw RnoteError("Select tab needs an index.")
                activity.selectTab(index)
            }
            "closeTab" -> {
                val index = command.optInt("index", -1)
                if (index < 0) throw RnoteError("Close tab needs an index.")
                if (!activity.closeTab(index)) throw RnoteError("The tab cannot be closed.")
            }
            "text" -> {
                val value = command.optString("text")
                if (value.isEmpty()) throw RnoteError("Text is required.")
                val x = command.optDouble("x", Double.NaN).toFloat()
                val y = command.optDouble("y", Double.NaN).toFloat()
                if (x.isNaN() || y.isNaN()) throw RnoteError("Text needs x and y.")
                val size = command.optDouble("size", state.textSize.toDouble()).toFloat()
                state.setTextSize(size)
                state.addText(value, x, y, size)
            }
            "editText" -> {
                val value = command.optString("text")
                if (value.isEmpty()) throw RnoteError("Text is required.")
                val x = command.optDouble("x", Double.NaN).toFloat()
                val y = command.optDouble("y", Double.NaN).toFloat()
                if (x.isNaN() || y.isNaN()) throw RnoteError("Edit text needs x and y.")
                val tolerance = command.optDouble("tolerance", 8.0).toFloat()
                val element = state.document.elements.lastOrNull {
                    it.kind == "textstroke" && it.hit(x, y, tolerance)
                } ?: throw RnoteError("No text at that position.")
                state.updateText(element, value)
            }
            "setCanvasOptions" -> {
                if (command.has("blockPinchZoom")) {
                    val block = command.optBoolean("blockPinchZoom")
                    state.setBlockPinchZoom(block)
                    EditorSettings(activity).saveBlockPinchZoom(block)
                }
                if (command.has("shapeConstraints")) {
                    state.shapeConstraintsModifier = command.optBoolean("shapeConstraints")
                }
                if (command.has("snapPositions")) {
                    val snap = command.optBoolean("snapPositions")
                    state.setSnapPositions(snap)
                    EditorSettings(activity).saveSnapPositions(snap)
                }
                if (command.has("respectBorders")) {
                    val respect = command.optBoolean("respectBorders")
                    state.setRespectBordersWhenPasting(respect)
                    EditorSettings(activity).saveRespectBordersWhenPasting(respect)
                }
            }
            "setPenSounds" -> {
                if (command.has("enabled")) {
                    val enabled = command.optBoolean("enabled")
                    state.setPenSoundsEnabled(enabled)
                    EditorSettings(activity).savePenSounds(enabled)
                }
                if (command.has("volume")) {
                    val volume = command.optDouble("volume").toFloat()
                    state.setPenSoundVolume(volume)
                    EditorSettings(activity).savePenSoundVolume(volume)
                }
            }
            "setTextStyle" -> {
                if (command.has("size")) state.setTextSize(command.optDouble("size").toFloat())
                if (command.has("bold")) state.setTextBold(command.optBoolean("bold"))
                if (command.has("italic")) state.setTextItalic(command.optBoolean("italic"))
                if (command.has("alignment")) {
                    state.setTextAlignment(command.optString("alignment"))
                }
            }
            "select" -> select(state, command)
            "clearSelection" -> state.clearSelection()
            "selectAll" -> state.selectAll()
            "duplicateSelection" -> state.duplicateSelection()
            "nudgeSelection" -> {
                val dx = command.optDouble("dx", 0.0).toFloat()
                val dy = command.optDouble("dy", 0.0).toFloat()
                state.nudgeSelection(dx, dy)
            }
            "deleteSelection" -> {
                if (!state.deleteSelection()) throw RnoteError("Nothing is selected.")
            }
            "copySelection" -> {
                if (!state.copySelection()) throw RnoteError("Nothing is selected.")
            }
            "pasteClipboard" -> {
                val offset = command.optDouble("offset", 20.0).toFloat()
                if (state.pasteClipboard(offset) == 0) throw RnoteError("The clipboard is empty.")
            }
            "moveSelection" -> transformSelection(
                state,
                JSONArray().put(
                    JSONObject().put("type", "translate")
                        .put("dx", command.optDouble("dx", 0.0))
                        .put("dy", command.optDouble("dy", 0.0)),
                ),
            )
            "scaleSelection" -> transformSelection(
                state,
                JSONArray().put(
                    JSONObject().put("type", "scale")
                        .put("sx", command.optDouble("factor", 1.0))
                        .put("sy", command.optDouble("factor", 1.0))
                        .put("center", center(state)),
                ),
            )
            "rotateSelection" -> transformSelection(
                state,
                JSONArray().put(
                    JSONObject().put("type", "rotate")
                        .put("angle", command.optDouble("angle", 0.0))
                        .put("center", center(state)),
                ),
            )
            "setSelectorMode" -> {
                val mode = SelectorMode.fromKey(command.optString("mode"))
                    ?: throw RnoteError("Unknown selector mode.")
                state.setSelectorMode(mode)
            }
            "setDocument" -> {
                command.optString("layout").takeIf { it.isNotBlank() }?.let(state::setLayout)
                command.optString("pattern").takeIf { it.isNotBlank() }?.let(state::setBackgroundPattern)
                if (command.has("patternSize")) {
                    state.setPatternSize(
                        command.optDouble("patternSize", 32.0).toFloat(),
                        command.optDouble("patternSize", 32.0).toFloat(),
                    )
                }
                if (command.has("background")) {
                    state.setBackgroundColor(command.optLong("background").toInt())
                }
                if (command.has("patternColor")) {
                    state.setPatternColor(command.optLong("patternColor").toInt())
                }
                if (command.has("showBorders")) {
                    state.setShowBorders(command.optBoolean("showBorders"))
                }
                val width = command.optDouble("pageWidth", Double.NaN).toFloat()
                val height = command.optDouble("pageHeight", Double.NaN).toFloat()
                if (!width.isNaN() && !height.isNaN()) {
                    val dpi = if (command.has("dpi")) command.optDouble("dpi").toFloat() else null
                    state.setPageFormat(width, height, dpi)
                }
            }
            "setShapeKind" -> state.setShapeKind(command.optString("kind"))
            "setShapeFill" -> state.setShapeFill(command.optBoolean("fill", true))
            "setFillColor" -> state.setFillColor(command.optLong("color", 0x551E88E5).toInt())
            "setInkColor" -> state.setInkColor(command.optLong("color", 0xFF000000L).toInt())
            "fit" -> {
                val canvas = activity.canvasView ?: throw RnoteError("The canvas is not ready.")
                canvas.fitContent()
            }
            "undo" -> state.undo()
            "redo" -> state.redo()
            "pan" -> {
                val canvas = activity.canvasView ?: throw RnoteError("The canvas is not ready.")
                canvas.panBy(
                    command.optDouble("dx", 0.0).toFloat(),
                    command.optDouble("dy", 0.0).toFloat(),
                )
            }
            "zoom" -> {
                val canvas = activity.canvasView ?: throw RnoteError("The canvas is not ready.")
                val factor = command.optDouble("factor", 1.0).toFloat()
                if (factor <= 0f) throw RnoteError("The zoom factor must be positive.")
                val focusX = command.optDouble("x", canvas.width / 2.0).toFloat()
                val focusY = command.optDouble("y", canvas.height / 2.0).toFloat()
                canvas.zoomBy(factor, focusX, focusY)
            }
            "save" -> {
                val file = allowedFile(activity, command.optString("path"))
                state.saveTo(file)
                state.setTitle(file.nameWithoutExtension)
            }
            "importXopp" -> {
                val file = allowedFile(activity, command.optString("path"))
                if (!file.isFile) throw RnoteError("The XOPP does not exist.")
                activity.importXoppFromFile(file)
            }
            "importSvg" -> {
                val file = allowedFile(activity, command.optString("path"))
                if (!file.isFile) throw RnoteError("The SVG does not exist.")
                activity.importSvgFromFile(file)
            }
            "importPdf" -> {
                val file = allowedFile(activity, command.optString("path"))
                if (!file.isFile) throw RnoteError("The PDF does not exist.")
                activity.importPdfFromFile(file)
            }
            "exportSvgPages" -> {
                val directory = allowedFile(activity, command.optString("path"))
                activity.exportSvgPagesToDirectory(directory)
            }
            "export" -> {
                val file = allowedFile(activity, command.optString("path"))
                val format = command.optString("format").ifBlank { "svg" }
                if (format.lowercase() !in org.rnote.android.export.ExportService.FORMATS) {
                    throw RnoteError("Unsupported export format: $format")
                }
                val options = activity.exportOptions().let { defaults ->
                    org.rnote.android.export.ExportOptions(
                        withBackground = if (command.has("withBackground")) {
                            command.optBoolean("withBackground")
                        } else {
                            defaults.withBackground
                        },
                        withPattern = if (command.has("withPattern")) {
                            command.optBoolean("withPattern")
                        } else {
                            defaults.withPattern
                        },
                        optimizePrinting = if (command.has("optimizePrinting")) {
                            command.optBoolean("optimizePrinting")
                        } else {
                            defaults.optimizePrinting
                        },
                    )
                }
                activity.exportToFile(file, format, options)
            }
            "setExportOptions" -> {
                if (command.has("withBackground")) {
                    val enabled = command.optBoolean("withBackground")
                    state.setExportWithBackground(enabled)
                    EditorSettings(activity).saveExportBackground(enabled)
                }
                if (command.has("withPattern")) {
                    val enabled = command.optBoolean("withPattern")
                    state.setExportWithPattern(enabled)
                    EditorSettings(activity).saveExportPattern(enabled)
                }
                if (command.has("optimizePrinting")) {
                    val enabled = command.optBoolean("optimizePrinting")
                    state.setExportOptimizePrinting(enabled)
                    EditorSettings(activity).saveExportOptimizePrinting(enabled)
                }
            }
            "open" -> {
                val file = allowedFile(activity, command.optString("path"))
                if (!file.isFile) throw RnoteError("The document does not exist.")
                state.loadFrom(file)
                activity.canvasView?.invalidateDocument()
                activity.canvasView?.fitContent()
            }
            "state" -> Unit
            "tool" -> state.setTool(tool(command.optString("name")))
            "setEraserStyle" -> state.setEraserStyle(eraserStyle(command.optString("name")))
            "setEraserWidth" -> {
                val width = command.optDouble("width", Double.NaN).toFloat()
                if (width.isNaN()) throw RnoteError("The eraser width is required.")
                state.setEraserWidth(width)
            }
            "setInputMode" -> {
                val mode = inputMode(command.optString("mode"))
                state.setInputMode(mode)
                EditorSettings(activity).saveInputMode(mode)
            }
            else -> throw RnoteError("Unknown command type: $type")
        }
    }

    private fun stroke(state: EditorState, command: JSONObject) {
        val values = command.optJSONArray("points") ?: throw RnoteError("A stroke needs points.")
        val points = mutableListOf<InkPoint>()
        for (index in 0 until values.length()) {
            val point = readPoint(values.opt(index), index) ?: continue
            points.add(point)
        }
        if (points.isEmpty()) throw RnoteError("A stroke needs at least one point.")
        state.addStroke(points) ?: throw RnoteError("The stroke could not be added.")
    }

    private fun readPoint(value: Any?, index: Int): InkPoint? {
        if (value is JSONArray) {
            if (value.length() < 2) return null
            return InkPoint(
                value.optDouble(0, 0.0).toFloat(),
                value.optDouble(1, 0.0).toFloat(),
                value.optDouble(2, 0.5).toFloat().coerceIn(0f, 1f),
                index * 8.0,
            )
        }
        if (value is JSONObject) {
            val position = value.optJSONArray("pos")
            val x = position?.optDouble(0) ?: value.optDouble("x", Double.NaN)
            val y = position?.optDouble(1) ?: value.optDouble("y", Double.NaN)
            if (x.isNaN() || y.isNaN()) return null
            return InkPoint(
                x.toFloat(),
                y.toFloat(),
                value.optDouble("pressure", 0.5).toFloat().coerceIn(0f, 1f),
                index * 8.0,
            )
        }
        return null
    }

    /**
     * Replays a shaper gesture through the same builders as the canvas. The
     * caller can add `finish` for polylines and polygons.
     */
    private fun shape(activity: MainActivity, state: EditorState, command: JSONObject) {
        command.optString("kind").takeIf { it.isNotBlank() }?.let(state::setShapeKind)
        val values = command.optJSONArray("points") ?: throw RnoteError("A shape needs points.")
        if (values.length() < 2) throw RnoteError("A shape needs at least two points.")
        val events = mutableListOf<JSONObject>()
        for (index in 0 until values.length()) {
            val point = readPoint(values.opt(index), index) ?: continue
            val phase = if (index == 0) "down" else "down"
            events.add(event(phase, point))
        }
        if (events.isEmpty()) throw RnoteError("A shape needs valid points.")
        events.add(event("up", readPoint(values.opt(values.length() - 1), values.length() - 1)!!))
        if (command.optBoolean("finish", false)) {
            events.add(event("finish", readPoint(values.opt(values.length() - 1), values.length() - 1)!!))
        }
        val zoom = activity.canvasView?.zoom() ?: 1f
        val result = state.buildShape(events, zoom) ?: throw RnoteError("The shaper is unavailable.")
        if (result.has("error")) throw RnoteError(result.optString("error"))
        val finished = result.optBoolean("finished", false)
        if (finished) {
            val strokes = result.optJSONArray("strokes")
            val list = mutableListOf<JSONObject>()
            if (strokes != null) {
                for (index in 0 until strokes.length()) {
                    strokes.optJSONObject(index)?.let(list::add)
                }
            }
            state.addShapeStrokes(list)
            state.setShapeInProgress(false)
        } else {
            state.setShapeInProgress(true)
        }
    }

    /** Selects elements the way the canvas does for the given mode. */
    private fun select(state: EditorState, command: JSONObject) {
        val mode = SelectorMode.fromKey(command.optString("mode").ifBlank { "rectangle" })
            ?: throw RnoteError("Unknown selector mode.")
        state.setSelectorMode(mode)
        val values = command.optJSONArray("points") ?: throw RnoteError("Selection needs points.")
        val points = (0 until values.length()).mapNotNull { readPoint(values.opt(it), it) }
        if (points.isEmpty()) throw RnoteError("Selection needs points.")
        val elements = state.document.elements
        val tolerance = command.optDouble("tolerance", 8.0).toFloat()
        val selected = when (mode) {
            SelectorMode.RECTANGLE -> {
                if (points.size < 2) throw RnoteError("A rectangle needs two points.")
                Selection.inRectangle(
                    elements,
                    Bounds(
                        minOf(points[0].x, points[1].x),
                        minOf(points[0].y, points[1].y),
                        maxOf(points[0].x, points[1].x),
                        maxOf(points[0].y, points[1].y),
                    ),
                )
            }
            SelectorMode.LASSO -> Selection.inPolygon(
                elements,
                points.map { InkPointLike(it.x, it.y) },
            )
            SelectorMode.INTERSECTING_PATH -> Selection.alongPath(
                elements,
                points.map { InkPointLike(it.x, it.y) },
                tolerance,
            )
            SelectorMode.SINGLE -> listOfNotNull(
                Selection.singleAt(elements, points[0].x, points[0].y, tolerance),
            )
        }
        state.setSelection(selected)
    }

    private fun transformSelection(state: EditorState, ops: JSONArray) {
        state.beginSelectionTransform()
        try {
            state.applySelectionTransform(ops)
        } finally {
            state.endSelectionTransform()
        }
    }

    private fun center(state: EditorState): JSONArray {
        val elements = state.selectedElements()
        val bounds = Selection.boundsOf(elements) ?: return JSONArray().put(0).put(0)
        return JSONArray()
            .put(((bounds.minX + bounds.maxX) / 2f).toDouble())
            .put(((bounds.minY + bounds.maxY) / 2f).toDouble())
    }

    private fun event(phase: String, point: InkPoint): JSONObject = JSONObject()
        .put("phase", phase)
        .put("pos", JSONArray().put(point.x.toDouble()).put(point.y.toDouble()))
        .put("pressure", 1.0)

    private fun erase(state: EditorState, command: JSONObject) {
        val x = command.optDouble("x", Double.NaN).toFloat()
        val y = command.optDouble("y", Double.NaN).toFloat()
        if (x.isNaN() || y.isNaN()) throw RnoteError("Erase needs x and y.")
        val tolerance = if (command.has("tolerance")) {
            command.optDouble("tolerance", 6.0).toFloat()
        } else {
            state.eraserTolerance()
        }
        state.beginEraseGesture()
        try {
            state.eraseAt(x, y, tolerance)
        } finally {
            state.endEraseGesture()
        }
    }

    /** The UI and automation both stay inside the app files and cache folders. */
    private fun allowedFile(activity: MainActivity, rawPath: String): File {
        if (rawPath.isBlank()) throw RnoteError("A file path is required.")
        val file = File(rawPath)
        if (!file.isAbsolute) throw RnoteError("The file path must be absolute.")
        val canonical = file.canonicalFile
        val roots = listOf(activity.filesDir.canonicalFile, activity.cacheDir.canonicalFile)
        val allowed = roots.any { root ->
            canonical.path == root.path || canonical.path.startsWith(root.path + File.separator)
        }
        if (!allowed) throw RnoteError("The file path is outside the app storage.")
        return canonical
    }

    private fun tool(name: String): Tool = when (name.trim().uppercase()) {
        "PEN", "BRUSH" -> Tool.PEN
        "MARKER", "HIGHLIGHTER" -> Tool.MARKER
        "SHAPER", "SHAPE" -> Tool.SHAPER
        "SELECT", "SELECTOR" -> Tool.SELECT
        "TEXT", "TYPEWRITER" -> Tool.TEXT
        "ERASER" -> Tool.ERASER
        "HAND" -> Tool.HAND
        else -> throw RnoteError("Unknown tool: $name")
    }

    private fun eraserStyle(name: String): EraserStyle =
        EraserStyle.fromKey(name) ?: throw RnoteError("Unknown eraser style: $name")

    private fun inputMode(name: String): InputMode {
        val key = name.filter(Char::isLetterOrDigit).uppercase()
        return when (key) {
            "FINGERPANPENCILDRAW", "FINGERPAN", "PAN" -> InputMode.FINGER_PAN_PENCIL_DRAW
            "FINGERANDPENCILDRAW", "FINGERANDPENCIL", "DRAW" -> InputMode.FINGER_AND_PENCIL_DRAW
            else -> throw RnoteError("Unknown input mode: $name")
        }
    }

    private fun fillState(
        activity: MainActivity,
        state: EditorState,
        zoom: Float?,
        result: JSONObject,
    ) {
        val elements = state.document.elements
        result
            .put("title", state.document.title)
            .put("elementCount", elements.size)
            .put("supportedCount", elements.count { it.supported })
            .put("unsupportedCount", elements.count { !it.supported })
            .put("canUndo", state.canUndo)
            .put("canRedo", state.canRedo)
            .put("tool", state.tool.name)
            .put("inputMode", state.inputMode.name)
            .put("zoom", (zoom ?: 1f).toDouble())
            .put("documentRevision", state.document.revision)
            .put("dirty", state.document.dirty)
            .put("eraserStyle", state.eraserStyle.key)
            .put("eraserWidth", state.eraserWidth.toDouble())
            .put("shapeKind", state.shapeKind)
            .put("shapeFill", state.shapeFill)
            .put("fillColor", state.fillColor)
            .put("inkColor", state.inkColor)
            .put("shapeInProgress", state.shapeInProgress)
            .put("layout", state.layout)
            .put("pattern", state.backgroundPattern)
            .put("showBorders", state.showBorders)
            .put("pageWidth", state.document.paperBounds().width.toDouble())
            .put("pageHeight", state.document.paperBounds().height.toDouble())
            .put("exportFormats", JSONArray(org.rnote.android.export.ExportService.FORMATS))
            .put("penSounds", state.penSoundsEnabled)
            .put("blockPinchZoom", state.blockPinchZoom)
            .put("snapPositions", state.snapPositions)
            .put("shapeConstraints", state.shapeConstraintsModifier)
            .put("exportWithBackground", state.exportWithBackground)
            .put("exportWithPattern", state.exportWithPattern)
            .put("exportOptimizePrinting", state.exportOptimizePrinting)
            .put("respectBorders", state.respectBordersWhenPasting)
            .put("penSoundVolume", state.penSoundVolume.toDouble())
            .put("textSize", state.textSize.toDouble())
            .put("textBold", state.textBold)
            .put("textItalic", state.textItalic)
            .put("textAlignment", state.textAlignment)
            .put("tabCount", activity.tabCount)
            .put("activeTab", activity.activeTab)
            .put("tabTitles", JSONArray(activity.tabTitles()))
            .put("selectorMode", state.selectorMode.key)
            .put("selectionCount", state.selectionCount)
            .put("clipboardCount", state.clipboardCount)
            .put("nativeCoreAvailable", NativeCore.isAvailable())
            .put("nativeCoreVersion", NativeCore.version())
    }

    private fun persist(activity: MainActivity, result: JSONObject) {
        runCatching {
            File(activity.filesDir, STATE_FILE_NAME).writeText(result.toString())
        }
    }
}
