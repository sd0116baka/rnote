package org.rnote.android.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.audio.PenAudioPlayer
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.InkPointLike
import org.rnote.android.editor.Selection
import org.rnote.android.editor.SelectorMode
import org.rnote.android.editor.Tool
import org.rnote.android.model.Bounds
import org.rnote.android.model.Element
import org.rnote.android.model.InkPoint
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.rgba
import java.util.Locale
import kotlin.math.floor
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The drawing canvas. A plain [View]: it owns the camera, paints committed
 * elements through cached native compositions, and turns touch events into
 * strokes, erasing or camera navigation. The model is only changed through
 * [EditorState], so gestures and automation share the same rules.
 */
class CanvasView(context: Context, private val state: EditorState) : View(context) {
    private enum class Gesture { NONE, DRAW, ERASE, NAVIGATE, SHAPE, SELECT, TEXT }

    private enum class SelectionDrag { NONE, MOVE, SCALE, ROTATE }

    private class CachedComposition(val revision: Long, val composition: Composition?)

    private val camera = Camera()
    private val compositionCache = HashMap<Long, CachedComposition>()
    private var documentRef: NoteDocument? = null

    private val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val patternPath = Path()
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val placeholderTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var eraserTip: FloatArray? = null
    private var hoverPoint: FloatArray? = null
    private var penAudio: PenAudioPlayer? = null
    private val shapeEvents = mutableListOf<JSONObject>()
    private var shapePreview: Composition? = null
    private var selectionDrag = SelectionDrag.NONE
    private var selectionStartWorld = floatArrayOf(0f, 0f)
    private var selectionPath = mutableListOf<FloatArray>()
    var onTextTap: ((Float, Float, Element?) -> Unit)? = null
    private val selectionPathPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var gesture = Gesture.NONE
    private var activePointerId = -1
    private var activeKind = PointerKind.OTHER
    private var activeTool = Tool.PEN
    private val points = mutableListOf<InkPoint>()
    private var preview: Element? = null
    private val navPointers = mutableListOf<Int>()
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var lastDistance = 0f
    private var fitPending = false

    private val onStateChanged: () -> Unit = { postInvalidateOnAnimation() }

    init {
        camera.density = context.resources.displayMetrics.density
        camera.offsetX = state.viewOffsetX
        camera.offsetY = state.viewOffsetY
        camera.zoom = state.viewZoom
        pagePaint.style = Paint.Style.FILL
        patternPaint.style = Paint.Style.FILL
        borderPaint.style = Paint.Style.STROKE
        borderPaint.color = 0xFFAEB6C0.toInt()
        placeholderFillPaint.color = 0x1FFFA500
        placeholderStrokePaint.style = Paint.Style.STROKE
        placeholderStrokePaint.color = 0xFFFFA500.toInt()
        placeholderTextPaint.color = 0xFFE07B00.toInt()
        eraserCursorPaint.style = Paint.Style.STROKE
        eraserCursorPaint.strokeWidth = 2f
        eraserCursorPaint.color = 0x99000000.toInt()
        selectionPaint.style = Paint.Style.STROKE
        selectionPaint.strokeWidth = 2f
        selectionPaint.color = 0xFF1E88E5.toInt()
        selectionPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 8f), 0f)
        selectionPathPaint.style = Paint.Style.STROKE
        selectionPathPaint.strokeWidth = 1.5f
        selectionPathPaint.color = 0x991E88E5.toInt()
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        state.addListener(onStateChanged)
        postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        state.removeListener(onStateChanged)
        penAudio?.release()
        penAudio = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (fitPending) fitContent()
    }

    // ------------------------------------------------------------------- public

    /** Requests a repaint without touching the document. */
    fun requestRedraw() {
        invalidate()
    }

    /** Drops cached display lists, for example after a document load or undo. */
    fun invalidateDocument() {
        compositionCache.clear()
        documentRef = state.document
        invalidate()
    }

    fun panBy(dxPx: Float, dyPx: Float) {
        camera.panBy(dxPx, dyPx)
        recordCamera()
        invalidate()
    }

    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        camera.zoomBy(factor, focusX, focusY)
        recordCamera()
        invalidate()
    }

    fun fitContent() {
        if (width <= 0 || height <= 0) {
            fitPending = true
            return
        }
        fitPending = false
        val document = state.document
        val bounded = document.config.optString("layout", "infinite") != "infinite"
        val bounds = if (bounded) {
            document.paperBounds()
        } else {
            var union: Bounds? = null
            for (element in document.elements) {
                union = union?.union(element.bounds) ?: element.bounds
            }
            union ?: document.paperBounds()
        }
        camera.fit(bounds, width.toFloat(), height.toFloat(), FIT_MARGIN_DP * camera.density)
        recordCamera()
        invalidate()
    }

    fun zoom(): Float = camera.zoom

    fun screenToWorld(x: Float, y: Float): FloatArray = camera.screenToWorld(x, y)

    fun cameraDescription(): String = String.format(
        Locale.US,
        "zoom=%.2f offsetX=%.1f offsetY=%.1f density=%.2f",
        camera.zoom,
        camera.offsetX,
        camera.offsetY,
        camera.density,
    )

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val document = state.document
        if (document !== documentRef) {
            documentRef = document
            compositionCache.clear()
        }
        canvas.drawColor(BACKGROUND_COLOR)
        if (width <= 0 || height <= 0) return
        val visible = visibleWorldBounds()
        drawPage(canvas, document, visible)
        drawElements(canvas, document, visible)
        shapePreview?.let { preview ->
            canvas.save()
            applyCamera(canvas)
            preview.draw(canvas)
            canvas.restore()
        }
        drawSelection(canvas)
        drawEraserCursor(canvas)
    }

    /** Desktop-style eraser tip outline at the pointer. */
    /** Three line families 60 degrees apart, like the desktop isometric grid. */
    private fun drawIsometricGrid(canvas: Canvas, area: Bounds, spacing: Float) {
        val s = max(4f, spacing)
        val width = s * SQRT_THREE
        val halfWidth = width / 2f
        patternPaint.style = Paint.Style.STROKE
        patternPaint.strokeWidth = max(0.25f, 0.5f / max(camera.zoom, 0.01f))
        patternPath.reset()
        var x = floor(area.minX / halfWidth) * halfWidth
        while (x <= area.maxX) {
            patternPath.moveTo(x, area.minY)
            patternPath.lineTo(x, area.maxY)
            x += halfWidth
        }
        val diagonal = 1f / SQRT_THREE
        var c = floor((area.minY - area.maxX * diagonal) / s) * s
        while (c <= area.maxY - area.minX * diagonal) {
            patternPath.moveTo(area.minX, area.minX * diagonal + c)
            patternPath.lineTo(area.maxX, area.maxX * diagonal + c)
            c += s
        }
        c = floor((area.minY + area.maxX * diagonal - s) / s) * s + s
        while (c <= area.maxY + area.minX * diagonal) {
            patternPath.moveTo(area.minX, -area.minX * diagonal + c)
            patternPath.lineTo(area.maxX, -area.maxX * diagonal + c)
            c += s
        }
        canvas.drawPath(patternPath, patternPaint)
    }

    /** Hexagon dots on a triangular lattice, like the desktop isometric dots. */
    private fun drawIsometricDots(canvas: Canvas, area: Bounds, spacing: Float) {
        val s = max(4f, spacing)
        val width = s * SQRT_THREE
        val radius = 1f
        patternPaint.style = Paint.Style.FILL
        var row = floor(area.minY / s) * s
        var rowIndex = 0
        while (row <= area.maxY) {
            var x = floor(area.minX / (width / 2f)) * (width / 2f)
            var column = 0
            while (x <= area.maxX) {
                val dotX = if ((rowIndex + column) % 2 == 0) x else x + width / 2f
                patternPath.reset()
                for (index in 0 until 6) {
                    val angle = Math.toRadians(60.0 * index)
                    val px = dotX + (radius * Math.cos(angle)).toFloat() * 0.866f
                    val py = row + (radius * Math.sin(angle)).toFloat()
                    if (index == 0) patternPath.moveTo(px, py) else patternPath.lineTo(px, py)
                }
                patternPath.close()
                canvas.drawPath(patternPath, patternPaint)
                column++
                x += width / 2f
            }
            rowIndex++
            row += s
        }
    }

    /** Tool cursor for the stylus tip or hover, like the desktop pen cursor. */
    private fun drawEraserCursor(canvas: Canvas) {
        val tip = eraserTip ?: hoverPoint ?: return
        val tool = state.tool
        val width = when (tool) {
            Tool.ERASER -> max(1f, state.eraserWidth)
            Tool.SHAPER -> max(1f, state.inkWidth)
            else -> max(1f, state.inkWidth)
        }
        val radius = max(1.5f, width / 2f * camera.zoom * camera.density)
        eraserCursorPaint.color = when (tool) {
            Tool.ERASER -> 0x99000000.toInt()
            else -> state.inkColor
        }
        canvas.drawCircle(tip[0], tip[1], radius, eraserCursorPaint)
    }

    private fun drawPage(canvas: Canvas, document: NoteDocument, visible: Bounds) {
        val config = document.config
        val background = config.optJSONObject("background") ?: JSONObject()
        val layout = config.optString("layout", "infinite")
        val bounded = layout == "fixed_size" || layout == "continuous_vertical"
        val paper = if (bounded) document.paperBounds() else visible
        canvas.save()
        applyCamera(canvas)
        if (bounded) canvas.clipRect(paper.minX, paper.minY, paper.maxX, paper.maxY)
        pagePaint.color = rgba(background.optJSONObject("color"), 0xFFFFFFFF.toInt())
            ?: 0xFFFFFFFF.toInt()
        canvas.drawRect(visible.minX, visible.minY, visible.maxX, visible.maxY, pagePaint)
        drawPattern(canvas, background, visible, if (bounded) paper else null)
        val showBorders = config.optJSONObject("format")?.optBoolean("show_borders", true) ?: true
        if (bounded && showBorders) {
            borderPaint.strokeWidth = max(0.5f, 1f / (camera.zoom * camera.density))
            canvas.drawRect(paper.minX, paper.minY, paper.maxX, paper.maxY, borderPaint)
        }
        canvas.restore()
    }

    private fun drawPattern(canvas: Canvas, background: JSONObject, visible: Bounds, paper: Bounds?) {
        val pattern = background.optString("pattern", "dots")
        if (pattern == "none") return
        val spacing = max(
            8f,
            background.optJSONArray("pattern_size")?.optDouble(0, 32.0)?.toFloat() ?: 32f,
        )
        val step = if (camera.zoom < 0.3f) spacing * 4f else spacing
        val area = if (paper == null) {
            visible
        } else {
            Bounds(
                max(visible.minX, paper.minX),
                max(visible.minY, paper.minY),
                min(visible.maxX, paper.maxX),
                min(visible.maxY, paper.maxY),
            )
        }
        if (area.width <= 0f || area.height <= 0f) return
        patternPaint.color = rgba(background.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
            ?: 0xFFC9D8E8.toInt()
        if (pattern == "dots") {
            patternPaint.style = Paint.Style.FILL
            var x = floor(area.minX / step) * step
            while (x <= area.maxX) {
                var y = floor(area.minY / step) * step
                while (y <= area.maxY) {
                    canvas.drawCircle(x, y, DOT_RADIUS, patternPaint)
                    y += step
                }
                x += step
            }
        } else if (pattern == "isometric_grid") {
            drawIsometricGrid(canvas, area, step)
        } else if (pattern == "isometric_dots") {
            drawIsometricDots(canvas, area, step)
        } else {
            patternPaint.style = Paint.Style.STROKE
            patternPaint.strokeWidth = max(0.25f, 0.5f / max(camera.zoom, 0.01f))
            patternPath.reset()
            var y = floor(area.minY / step) * step
            while (y <= area.maxY) {
                patternPath.moveTo(area.minX, y)
                patternPath.lineTo(area.maxX, y)
                y += step
            }
            if (pattern != "lines") {
                var x = floor(area.minX / step) * step
                while (x <= area.maxX) {
                    patternPath.moveTo(x, area.minY)
                    patternPath.lineTo(x, area.maxY)
                    x += step
                }
            }
            canvas.drawPath(patternPath, patternPaint)
        }
    }

    private fun drawElements(canvas: Canvas, document: NoteDocument, visible: Bounds) {
        canvas.save()
        applyCamera(canvas)
        if (document.config.optString("layout", "infinite") == "fixed_size") {
            val paper = document.paperBounds()
            canvas.clipRect(paper.minX, paper.minY, paper.maxX, paper.maxY)
        }
        for (element in document.orderedElements()) {
            if (!element.bounds.intersects(visible)) continue
            drawElement(canvas, element)
        }
        preview?.let { Composition.drawInk(canvas, it) }
        canvas.restore()
    }

    private fun drawElement(canvas: Canvas, element: Element) {
        if (!element.supported) {
            drawPlaceholder(canvas, element)
            return
        }
        if (element.kind == "textstroke") {
            TextRenderer.draw(canvas, element)
            return
        }
        if (element.kind == "bitmapimage") {
            ImageRenderer.draw(canvas, element)
            return
        }
        if (element.kind == "vectorimage") {
            SvgRenderer.draw(canvas, element)
            return
        }
        val composition = compositionFor(element)
        if (composition != null) composition.draw(canvas) else Composition.drawInk(canvas, element)
    }

    private fun compositionFor(element: Element): Composition? {
        val cached = compositionCache[element.id]
        if (cached != null && cached.revision == element.revision) return cached.composition
        val composition = Composition.compose(element)
        compositionCache[element.id] = CachedComposition(element.revision, composition)
        return composition
    }

    private fun drawPlaceholder(canvas: Canvas, element: Element) {
        val bounds = element.bounds
        val rect = RectF(bounds.minX, bounds.minY, bounds.maxX, bounds.maxY)
        canvas.drawRect(rect, placeholderFillPaint)
        placeholderStrokePaint.strokeWidth = max(0.5f, 1f / (camera.zoom * camera.density))
        canvas.drawRect(rect, placeholderStrokePaint)
        placeholderTextPaint.textSize = 12f
        canvas.drawText(
            "Unsupported ${element.kind} - preserved",
            rect.left + 4f,
            rect.top + 14f,
            placeholderTextPaint,
        )
    }

    private fun applyCamera(canvas: Canvas) {
        canvas.translate(camera.offsetX, camera.offsetY)
        val scale = camera.zoom * camera.density
        canvas.scale(scale, scale)
    }

    private fun visibleWorldBounds(): Bounds {
        val topLeft = camera.screenToWorld(0f, 0f)
        val bottomRight = camera.screenToWorld(width.toFloat(), height.toFloat())
        return Bounds(topLeft[0], topLeft[1], bottomRight[0], bottomRight[1])
    }

    // -------------------------------------------------------------------- input

    public override fun onHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                hoverPoint = floatArrayOf(event.x, event.y)
                invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                hoverPoint = null
                invalidate()
            }
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> {
                eraserTip = if (state.tool == Tool.ERASER) {
                    floatArrayOf(event.x, event.y)
                } else {
                    null
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_DOWN -> startGesture(event)
            MotionEvent.ACTION_POINTER_DOWN -> pointerDown(event)
            MotionEvent.ACTION_MOVE -> moveGesture(event)
            MotionEvent.ACTION_POINTER_UP -> pointerUp(event)
            MotionEvent.ACTION_UP -> endGesture(event)
            MotionEvent.ACTION_CANCEL -> cancelGesture()
            else -> return true
        }
        invalidate()
        return true
    }

    private fun startGesture(event: MotionEvent) {
        val index = 0
        activeKind = pointerKind(event.getToolType(index))
        activeTool = state.tool
        activePointerId = event.getPointerId(index)
        val action = if (activeTool == Tool.HAND) {
            InputAction.NAVIGATE
        } else {
            InputPolicy.action(activeKind, state.inputMode, event.pointerCount)
        }
        when (action) {
            InputAction.DRAW -> when (activeTool) {
                Tool.PEN, Tool.MARKER -> beginStroke(event, index)
                Tool.SHAPER -> beginShape(event, index)
                Tool.ERASER -> beginErase(event, index)
                Tool.SELECT -> beginSelect(event, index)
                Tool.TEXT -> beginText(event, index)
                Tool.HAND -> beginNavigation(event, -1)
            }
            InputAction.NAVIGATE -> beginNavigation(event, -1)
            InputAction.IGNORE -> gesture = Gesture.NONE
        }
    }

    private fun beginStroke(event: MotionEvent, index: Int) {
        gesture = Gesture.DRAW
        points.clear()
        preview = null
        if (activeTool == Tool.PEN || activeTool == Tool.MARKER) {
            audio().update(state.penSoundsEnabled, state.penSoundVolume)
            audio().moved(activeTool == Tool.MARKER)
        }
        addSample(
            event.getX(index),
            event.getY(index),
            pressure(event, index, activeKind),
            event.eventTime / 1000.0,
        )
    }

    /**
     * Feeds shaper pointer events to the upstream builders. A new press keeps
     * an unfinished polyline or polygon going, like the desktop shaper pen.
     */
    private fun beginShape(event: MotionEvent, index: Int) {
        gesture = Gesture.SHAPE
        if (shapeEvents.isEmpty()) {
            shapePreview = null
            state.setShapeInProgress(true)
        }
        feedShape(event.getX(index), event.getY(index), "down")
    }

    /** Cancels an unfinished shaper construction or selection. */
    fun cancelConstruction() {
        if (gesture == Gesture.SHAPE) {
            shapeEvents.clear()
            shapePreview = null
            state.setShapeInProgress(false)
        }
        if (gesture == Gesture.SELECT) {
            if (selectionDrag != SelectionDrag.NONE) state.endSelectionTransform()
            selectionDrag = SelectionDrag.NONE
            selectionPath.clear()
        }
        resetGesture()
        invalidate()
    }

    /** Sends the Return key event that finishes polylines and polygons. */
    fun finishShape() {
        val last = shapeEvents.lastOrNull()?.optJSONArray("pos") ?: return
        feedShapeWorld(last.optDouble(0, 0.0).toFloat(), last.optDouble(1, 0.0).toFloat(), "finish")
    }

    private fun feedShape(xPx: Float, yPx: Float, phase: String) {
        val world = camera.screenToWorld(xPx, yPx)
        feedShapeWorld(world[0], world[1], phase)
    }

    private fun feedShapeWorld(x: Float, y: Float, phase: String) {
        shapeEvents.add(
            JSONObject()
                .put("phase", phase)
                .put("pos", JSONArray().put(x.toDouble()).put(y.toDouble()))
                .put("pressure", 1.0),
        )
        val result = state.buildShape(shapeEvents, camera.zoom) ?: return
        if (result.optBoolean("finished", false)) {
            commitShape(result)
        } else {
            shapePreview = Composition.from(result)
        }
        invalidate()
    }

    private fun commitShape(result: JSONObject) {
        val strokes = result.optJSONArray("strokes")
        val list = mutableListOf<JSONObject>()
        if (strokes != null) {
            for (index in 0 until strokes.length()) {
                strokes.optJSONObject(index)?.let(list::add)
            }
        }
        state.addShapeStrokes(list)
        shapeEvents.clear()
        shapePreview = null
        state.setShapeInProgress(false)
    }

    // ------------------------------------------------------------ selection

    private fun beginSelect(event: MotionEvent, index: Int) {
        gesture = Gesture.SELECT
        selectionDrag = SelectionDrag.NONE
        selectionStartWorld = camera.screenToWorld(event.getX(index), event.getY(index))
        selectionPath.clear()
        selectionPath.add(floatArrayOf(event.getX(index), event.getY(index)))

        val selected = state.selectedElements()
        val bounds = Selection.boundsOf(selected)
        if (bounds == null) return
        val rotateHandle = rotationHandleScreen(bounds)
        val distance = hypot(
            event.getX(index) - rotateHandle[0],
            event.getY(index) - rotateHandle[1],
        )
        if (distance <= HANDLE_TOUCH_PX) {
            startSelectionDrag(SelectionDrag.ROTATE, bounds, event)
            return
        }
        val corner = cornerHandleAt(event.getX(index), event.getY(index), bounds)
        if (corner != null) {
            startSelectionDrag(SelectionDrag.SCALE, bounds, event)
            selectionCorner = corner
            selectionFixedCorner = oppositeCorner(bounds, corner)
            return
        }
        if (bounds.contains(selectionStartWorld[0], selectionStartWorld[1])) {
            startSelectionDrag(SelectionDrag.MOVE, bounds, event)
        }
    }

    private var selectionCorner = floatArrayOf(0f, 0f)
    private var selectionFixedCorner = floatArrayOf(0f, 0f)
    private var selectionCenter = floatArrayOf(0f, 0f)
    private var selectionStartAngle = 0f
    private var selectionDragBounds: Bounds? = null

    private fun startSelectionDrag(kind: SelectionDrag, bounds: Bounds, event: MotionEvent) {
        selectionDrag = kind
        selectionDragBounds = bounds
        selectionCenter = floatArrayOf(
            (bounds.minX + bounds.maxX) / 2f,
            (bounds.minY + bounds.maxY) / 2f,
        )
        val world = camera.screenToWorld(event.x, event.y)
        selectionStartAngle = atan2(world[1] - selectionCenter[1], world[0] - selectionCenter[0])
    }

    private fun updateSelectionDrag(event: MotionEvent) {
        val world = camera.screenToWorld(event.x, event.y)
        state.beginSelectionTransform()
        val ops = JSONArray()
        when (selectionDrag) {
            SelectionDrag.MOVE -> {
                var dx = world[0] - selectionStartWorld[0]
                var dy = world[1] - selectionStartWorld[1]
                selectionDragBounds?.let { bounds ->
                    val snapped = state.snapSelectionOffset(bounds, dx, dy)
                    dx = snapped[0]
                    dy = snapped[1]
                }
                ops.put(
                    JSONObject().put("type", "translate")
                        .put("dx", dx.toDouble())
                        .put("dy", dy.toDouble()),
                )
            }
            SelectionDrag.SCALE -> {
                val startX = selectionCorner[0] - selectionFixedCorner[0]
                val startY = selectionCorner[1] - selectionFixedCorner[1]
                if (abs(startX) < 0.001f || abs(startY) < 0.001f) return
                var scaleX = (world[0] - selectionFixedCorner[0]) / startX
                var scaleY = (world[1] - selectionFixedCorner[1]) / startY
                if (abs(scaleX) < MIN_SELECTION_SCALE) scaleX = MIN_SELECTION_SCALE
                if (abs(scaleY) < MIN_SELECTION_SCALE) scaleY = MIN_SELECTION_SCALE
                ops.put(
                    JSONObject().put("type", "scale")
                        .put("sx", scaleX.toDouble())
                        .put("sy", scaleY.toDouble())
                        .put(
                            "center",
                            JSONArray().put(selectionFixedCorner[0].toDouble())
                                .put(selectionFixedCorner[1].toDouble()),
                        ),
                )
            }
            SelectionDrag.ROTATE -> {
                val angle = atan2(
                    world[1] - selectionCenter[1],
                    world[0] - selectionCenter[0],
                ) - selectionStartAngle
                ops.put(
                    JSONObject().put("type", "rotate")
                        .put("angle", angle.toDouble())
                        .put(
                            "center",
                            JSONArray().put(selectionCenter[0].toDouble())
                                .put(selectionCenter[1].toDouble()),
                        ),
                )
            }
            SelectionDrag.NONE -> return
        }
        state.applySelectionTransform(ops)
    }

    private fun finishSelect(event: MotionEvent?) {
        if (selectionDrag != SelectionDrag.NONE) {
            state.endSelectionTransform()
            selectionDrag = SelectionDrag.NONE
            return
        }
        val world = if (event != null) camera.screenToWorld(event.x, event.y) else selectionStartWorld
        val elements = state.document.elements
        val tolerance = SELECT_TOLERANCE_DP / camera.zoom
        val selected = when (state.selectorMode) {
            SelectorMode.RECTANGLE -> Selection.inRectangle(
                elements,
                Bounds(
                    min(selectionStartWorld[0], world[0]),
                    min(selectionStartWorld[1], world[1]),
                    max(selectionStartWorld[0], world[0]),
                    max(selectionStartWorld[1], world[1]),
                ),
            )
            SelectorMode.LASSO -> Selection.inPolygon(
                elements,
                selectionPath.map { point ->
                    val p = camera.screenToWorld(point[0], point[1])
                    InkPointLike(p[0], p[1])
                },
            )
            SelectorMode.INTERSECTING_PATH -> Selection.alongPath(
                elements,
                selectionPath.map { point ->
                    val p = camera.screenToWorld(point[0], point[1])
                    InkPointLike(p[0], p[1])
                },
                tolerance,
            )
            SelectorMode.SINGLE -> listOfNotNull(
                Selection.singleAt(elements, world[0], world[1], tolerance),
            )
        }
        state.setSelection(selected)
        selectionPath.clear()
    }

    private fun cornerHandles(bounds: Bounds): List<FloatArray> = listOf(
        floatArrayOf(bounds.minX, bounds.minY),
        floatArrayOf(bounds.maxX, bounds.minY),
        floatArrayOf(bounds.maxX, bounds.maxY),
        floatArrayOf(bounds.minX, bounds.maxY),
    )

    private fun cornerHandleAt(xPx: Float, yPx: Float, bounds: Bounds): FloatArray? {
        for (corner in cornerHandles(bounds)) {
            val screen = camera.worldToScreen(corner[0], corner[1])
            if (hypot(xPx - screen[0], yPx - screen[1]) <= HANDLE_TOUCH_PX) return corner
        }
        return null
    }

    private fun oppositeCorner(bounds: Bounds, corner: FloatArray): FloatArray = floatArrayOf(
        if (corner[0] == bounds.minX) bounds.maxX else bounds.minX,
        if (corner[1] == bounds.minY) bounds.maxY else bounds.minY,
    )

    private fun rotationHandleScreen(bounds: Bounds): FloatArray {
        val top = camera.worldToScreen((bounds.minX + bounds.maxX) / 2f, bounds.minY)
        return floatArrayOf(top[0], top[1] - ROTATE_HANDLE_OFFSET_PX)
    }

    private fun drawSelection(canvas: Canvas) {
        // Selection in progress.
        if (gesture == Gesture.SELECT && selectionDrag == SelectionDrag.NONE &&
            selectionPath.size > 0 && state.selectionCount == 0
        ) {
            if (state.selectorMode == SelectorMode.RECTANGLE) {
                val last = selectionPath.last()
                canvas.drawRect(
                    min(selectionPath[0][0], last[0]),
                    min(selectionPath[0][1], last[1]),
                    max(selectionPath[0][0], last[0]),
                    max(selectionPath[0][1], last[1]),
                    selectionPaint,
                )
            } else {
                selectionPathPaint.style = Paint.Style.STROKE
                val path = Path()
                selectionPath.forEachIndexed { index, point ->
                    if (index == 0) path.moveTo(point[0], point[1])
                    else path.lineTo(point[0], point[1])
                }
                canvas.drawPath(path, selectionPathPaint)
            }
        }

        val selected = state.selectedElements()
        val bounds = Selection.boundsOf(selected) ?: return
        val topLeft = camera.worldToScreen(bounds.minX, bounds.minY)
        val bottomRight = camera.worldToScreen(bounds.maxX, bounds.maxY)
        canvas.drawRect(
            min(topLeft[0], bottomRight[0]),
            min(topLeft[1], bottomRight[1]),
            max(topLeft[0], bottomRight[0]),
            max(topLeft[1], bottomRight[1]),
            selectionPaint,
        )
        for (corner in cornerHandles(bounds)) {
            val screen = camera.worldToScreen(corner[0], corner[1])
            canvas.drawCircle(screen[0], screen[1], HANDLE_RADIUS_PX, selectionPaint)
        }
        val topCenter = camera.worldToScreen((bounds.minX + bounds.maxX) / 2f, bounds.minY)
        val rotateHandle = rotationHandleScreen(bounds)
        canvas.drawLine(topCenter[0], topCenter[1], rotateHandle[0], rotateHandle[1], selectionPaint)
        canvas.drawCircle(rotateHandle[0], rotateHandle[1], HANDLE_RADIUS_PX, selectionPaint)
    }

    /** Opens the text editor for a new text or for the text under the point. */
    private fun beginText(event: MotionEvent, index: Int) {
        gesture = Gesture.TEXT
        val world = camera.screenToWorld(event.getX(index), event.getY(index))
        val tolerance = SELECT_TOLERANCE_DP / camera.zoom
        val existing = state.document.elements.lastOrNull {
            it.kind == "textstroke" && it.hit(world[0], world[1], tolerance)
        }
        onTextTap?.invoke(world[0], world[1], existing)
    }

    private fun beginErase(event: MotionEvent, index: Int) {
        gesture = Gesture.ERASE
        eraserTip = floatArrayOf(event.getX(index), event.getY(index))
        state.beginEraseGesture()
        eraseAt(event.getX(index), event.getY(index))
    }

    private fun beginNavigation(event: MotionEvent, skipIndex: Int) {
        gesture = Gesture.NAVIGATE
        navPointers.clear()
        for (index in 0 until event.pointerCount) {
            if (index == skipIndex) continue
            navPointers.add(event.getPointerId(index))
        }
        rebaseNavigation(event)
    }

    private fun moveGesture(event: MotionEvent) {
        when (gesture) {
            Gesture.DRAW -> {
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return
                if (activeTool == Tool.PEN || activeTool == Tool.MARKER) {
                    audio().update(state.penSoundsEnabled, state.penSoundVolume)
                    audio().moved(activeTool == Tool.MARKER)
                }
                for (history in 0 until event.historySize) {
                    addSample(
                        event.getHistoricalX(index, history),
                        event.getHistoricalY(index, history),
                        pressure(event, index, activeKind, history),
                        event.getHistoricalEventTime(history) / 1000.0,
                    )
                }
                addSample(
                    event.getX(index),
                    event.getY(index),
                    pressure(event, index, activeKind),
                    event.eventTime / 1000.0,
                )
            }
            Gesture.ERASE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) {
                    eraserTip = floatArrayOf(event.getX(index), event.getY(index))
                    eraseAt(event.getX(index), event.getY(index))
                }
            }
            Gesture.SHAPE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) feedShape(event.getX(index), event.getY(index), "down")
            }
            Gesture.SELECT -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) {
                    if (selectionDrag != SelectionDrag.NONE) {
                        updateSelectionDrag(event)
                    } else {
                        selectionPath.add(floatArrayOf(event.getX(index), event.getY(index)))
                    }
                }
            }
            Gesture.TEXT -> Unit
            Gesture.NAVIGATE -> {
                val center = navigationCenter(event)
                camera.panBy(center[0] - lastMidX, center[1] - lastMidY)
                val distance = navigationDistance(event)
                if (!state.blockPinchZoom && navPointers.size >= 2 &&
                    lastDistance > 1f && distance > 1f
                ) {
                    camera.zoomBy(distance / lastDistance, center[0], center[1])
                }
                lastMidX = center[0]
                lastMidY = center[1]
                lastDistance = distance
                recordCamera()
            }
            Gesture.NONE -> Unit
        }
    }

    private fun pointerDown(event: MotionEvent) {
        when (gesture) {
            Gesture.DRAW -> {
                // Finger draw mode: a second finger cancels the stroke and starts navigation.
                if (activeKind == PointerKind.FINGER) {
                    points.clear()
                    preview = null
                    beginNavigation(event, -1)
                }
            }
            Gesture.NAVIGATE -> {
                navPointers.add(event.getPointerId(event.actionIndex))
                rebaseNavigation(event)
            }
            Gesture.NONE -> if (event.pointerCount >= 2) beginNavigation(event, -1)
            Gesture.ERASE, Gesture.SHAPE, Gesture.SELECT, Gesture.TEXT -> Unit
        }
    }

    private fun pointerUp(event: MotionEvent) {
        val lifted = event.getPointerId(event.actionIndex)
        when (gesture) {
            Gesture.DRAW -> if (lifted == activePointerId) {
                finishStroke(event, event.actionIndex)
                resetGesture()
            }
            Gesture.ERASE -> if (lifted == activePointerId) {
                state.endEraseGesture()
                resetGesture()
            }
            Gesture.NAVIGATE -> {
                navPointers.remove(lifted)
                if (navPointers.isEmpty()) resetGesture() else rebaseNavigation(event)
            }
            Gesture.SELECT -> if (lifted == activePointerId) {
                finishSelect(event)
                resetGesture()
                invalidate()
            }
            Gesture.TEXT -> if (lifted == activePointerId) resetGesture()
            Gesture.SHAPE -> if (lifted == activePointerId) {
                feedShape(event.getX(event.actionIndex), event.getY(event.actionIndex), "up")
                resetGesture()
            }
            Gesture.NONE -> Unit
        }
    }

    private fun endGesture(event: MotionEvent) {
        when (gesture) {
            Gesture.DRAW -> finishStroke(event, event.findPointerIndex(activePointerId))
            Gesture.ERASE -> state.endEraseGesture()
            Gesture.SHAPE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) feedShape(event.getX(index), event.getY(index), "up")
            }
            Gesture.SELECT -> finishSelect(event)
            Gesture.TEXT -> Unit
            Gesture.NAVIGATE, Gesture.NONE -> Unit
        }
        resetGesture()
        invalidate()
    }

    private fun cancelGesture() {
        if (gesture == Gesture.ERASE) state.endEraseGesture()
        if (gesture == Gesture.SHAPE) {
            shapeEvents.clear()
            shapePreview = null
            state.setShapeInProgress(false)
        }
        if (gesture == Gesture.SELECT) {
            if (selectionDrag != SelectionDrag.NONE) state.endSelectionTransform()
            selectionDrag = SelectionDrag.NONE
            selectionPath.clear()
        }
        resetGesture()
        invalidate()
    }

    private fun resetGesture() {
        penAudio?.stop()
        gesture = Gesture.NONE
        activePointerId = -1
        points.clear()
        preview = null
        navPointers.clear()
    }

    private fun audio(): PenAudioPlayer =
        penAudio ?: PenAudioPlayer(context).also { penAudio = it }

    private fun finishStroke(event: MotionEvent?, index: Int) {
        if (event != null && index >= 0) {
            addSample(
                event.getX(index),
                event.getY(index),
                pressure(event, index, activeKind),
                event.eventTime / 1000.0,
            )
        }
        if (points.isNotEmpty()) state.addStroke(points.toList(), activeTool)
        points.clear()
        preview = null
    }

    private fun addSample(xPx: Float, yPx: Float, pressure: Float, time: Double) {
        val world = camera.screenToWorld(xPx, yPx)
        val last = points.lastOrNull()
        if (last != null && hypot(world[0] - last.x, world[1] - last.y) < MIN_SAMPLE_DISTANCE) {
            return
        }
        points.add(InkPoint(world[0], world[1], pressure.coerceIn(0f, 1f), time))
        preview = NoteDocument.brush(
            points = points,
            color = state.inkColor,
            width = state.inkWidth,
            marker = activeTool == Tool.MARKER,
            styleName = if (activeTool == Tool.MARKER) "smooth" else state.brushStyle,
            curve = state.pressureCurve,
        )
    }

    private fun eraseAt(xPx: Float, yPx: Float) {
        val world = camera.screenToWorld(xPx, yPx)
        state.eraseAt(world[0], world[1], state.eraserTolerance())
    }

    private fun rebaseNavigation(event: MotionEvent) {
        val center = navigationCenter(event)
        lastMidX = center[0]
        lastMidY = center[1]
        lastDistance = navigationDistance(event)
    }

    private fun navigationCenter(event: MotionEvent): FloatArray {
        var x = 0f
        var y = 0f
        var count = 0
        for (id in navPointers) {
            val index = event.findPointerIndex(id)
            if (index < 0) continue
            x += event.getX(index)
            y += event.getY(index)
            count++
        }
        if (count == 0) return floatArrayOf(lastMidX, lastMidY)
        return floatArrayOf(x / count, y / count)
    }

    private fun navigationDistance(event: MotionEvent): Float {
        if (navPointers.size < 2) return 0f
        val first = event.findPointerIndex(navPointers[0])
        val second = event.findPointerIndex(navPointers[1])
        if (first < 0 || second < 0) return 0f
        return hypot(
            event.getX(second) - event.getX(first),
            event.getY(second) - event.getY(first),
        )
    }

    private fun recordCamera() {
        state.recordCamera(camera.offsetX, camera.offsetY, camera.zoom)
    }

    private fun pointerKind(toolType: Int): PointerKind = when (toolType) {
        MotionEvent.TOOL_TYPE_FINGER -> PointerKind.FINGER
        MotionEvent.TOOL_TYPE_STYLUS -> PointerKind.STYLUS
        MotionEvent.TOOL_TYPE_MOUSE -> PointerKind.MOUSE
        else -> PointerKind.OTHER
    }

    private fun pressure(
        event: MotionEvent,
        index: Int,
        kind: PointerKind,
        history: Int = -1,
    ): Float {
        if (kind != PointerKind.STYLUS) return FINGER_PRESSURE
        val value = if (history >= 0) {
            event.getHistoricalPressure(index, history)
        } else {
            event.getPressure(index)
        }
        return value.coerceIn(0f, 1f)
    }

    companion object {
        private const val BACKGROUND_COLOR = 0xFFE6EAEF.toInt()
        private const val FIT_MARGIN_DP = 50f
        private const val MIN_SAMPLE_DISTANCE = 0.15f
        private const val FINGER_PRESSURE = 0.5f
        private const val DOT_RADIUS = 0.8f
        private const val SQRT_THREE = 1.7320508f
        private const val HANDLE_RADIUS_PX = 9f
        private const val HANDLE_TOUCH_PX = 26f
        private const val ROTATE_HANDLE_OFFSET_PX = 36f
        private const val SELECT_TOLERANCE_DP = 8f
        private const val MIN_SELECTION_SCALE = 0.02f
    }
}
