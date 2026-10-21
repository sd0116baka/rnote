package org.rnote.android

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.rnote.android.canvas.CanvasView
import org.rnote.android.editor.EditorState
import org.rnote.android.editor.InputMode
import org.rnote.android.editor.Tool
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Emulator checks for the input and document contract. Stylus events are
 * synthesized with TOOL_TYPE_STYLUS; this verifies the code path, not a real
 * pen's latency, pressure or palm rejection.
 */
@RunWith(AndroidJUnit4::class)
class EditorBehaviorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var activity: MainActivity
    private lateinit var canvas: CanvasView

    private class Session(
        val scenario: ActivityScenario<MainActivity>,
        val activity: MainActivity,
        val canvas: CanvasView,
    )

    @Before
    fun clearPreferences() {
        instrumentation.targetContext
            .getSharedPreferences("rnote-editor", Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(instrumentation.targetContext.filesDir, EditorState.AUTOSAVE_FILE_NAME).delete()
    }

    @After
    fun closeEditor() {
        if (::scenario.isInitialized) scenario.close()
    }

    private fun launchEditor(): Session {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        val canvasRef = AtomicReference<CanvasView?>()
        val activityRef = AtomicReference<MainActivity?>()
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (canvasRef.get() == null && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { activity ->
                activityRef.set(activity)
                canvasRef.set(activity.canvasView)
            }
            if (canvasRef.get() == null) Thread.sleep(50)
        }
        activity = activityRef.get() ?: error("Activity did not start")
        canvas = canvasRef.get() ?: error("Canvas did not attach")
        return Session(scenario, activity, canvas)
    }

    /** Re-reads the Activity and canvas after a recreation. */
    private fun refreshEditor() {
        val canvasRef = AtomicReference<CanvasView?>()
        val activityRef = AtomicReference<MainActivity?>()
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (canvasRef.get() == null && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { activity ->
                activityRef.set(activity)
                canvasRef.set(activity.canvasView)
            }
            if (canvasRef.get() == null) Thread.sleep(50)
        }
        activity = activityRef.get() ?: error("Activity did not resume")
        canvas = canvasRef.get() ?: error("Canvas did not attach")
    }

    private fun onMain(block: () -> Unit) {
        instrumentation.runOnMainSync(block)
    }

    private fun elementCount(): Int {
        var count = -1
        scenario.onActivity { count = it.state.document.elements.size }
        return count
    }

    private fun documentRevision(): Long {
        var revision = -1L
        scenario.onActivity { revision = it.state.document.revision }
        return revision
    }

    private fun runCommand(command: JSONObject): JSONObject {
        val result = AtomicReference<JSONObject>()
        scenario.onActivity { result.set(it.applyAutomationCommand(command)) }
        return result.get()
    }

    private fun strokeCommand(vararg points: Pair<Float, Float>): JSONObject {
        val array = JSONArray()
        for ((x, y) in points) array.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
        return JSONObject().put("type", "stroke").put("points", array)
    }

    private fun shapeCommand(
        kind: String,
        finish: Boolean,
        vararg points: Pair<Float, Float>,
    ): JSONObject {
        val array = JSONArray()
        for ((x, y) in points) array.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
        return JSONObject().put("type", "shape").put("kind", kind).put("points", array)
            .put("finish", finish)
    }

    private fun pointer(
        toolType: Int,
        x: Float,
        y: Float,
        pressure: Float = 0.7f,
    ): Pair<Array<MotionEvent.PointerProperties>, Array<MotionEvent.PointerCoords>> {
        val properties = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            this.toolType = toolType
        })
        val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            this.pressure = pressure
            this.size = 1f
        })
        return properties to coordinates
    }

    private fun stylusStroke(points: List<Pair<Float, Float>>, pressure: Float = 0.7f) {
        val start = SystemClock.uptimeMillis()
        val source = InputDevice.SOURCE_STYLUS
        var index = 0
        for ((x, y) in points) {
            val (properties, coordinates) = pointer(MotionEvent.TOOL_TYPE_STYLUS, x, y, pressure)
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN
                points.lastIndex -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(
                start,
                start + index * 16L,
                action,
                1,
                properties,
                coordinates,
                0,
                0,
                1f,
                1f,
                0,
                0,
                source,
                0,
            )
            onMain { canvas.dispatchTouchEvent(event) }
            event.recycle()
            index++
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun fingerStroke(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        stylusStrokeWithTool(
            MotionEvent.TOOL_TYPE_FINGER,
            InputDevice.SOURCE_TOUCHSCREEN,
            listOf(fromX to fromY, (fromX + toX) / 2f to (fromY + toY) / 2f, toX to toY),
        )
    }

    private fun stylusStrokeWithTool(
        toolType: Int,
        source: Int,
        points: List<Pair<Float, Float>>,
    ) {
        val start = SystemClock.uptimeMillis()
        points.forEachIndexed { index, (x, y) ->
            val (properties, coordinates) = pointer(toolType, x, y, 0.5f)
            val action = when (index) {
                0 -> MotionEvent.ACTION_DOWN
                points.lastIndex -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(
                start, start + index * 16L, action, 1, properties, coordinates,
                0, 0, 1f, 1f, 0, 0, source, 0,
            )
            onMain { canvas.dispatchTouchEvent(event) }
            event.recycle()
        }
        instrumentation.waitForIdleSync()
    }

    /** Two-finger pinch with pointer ids 0 and 1. */
    private fun pinch(fromDistance: Float, toDistance: Float) {
        val start = SystemClock.uptimeMillis()
        val centerX = canvas.width / 2f
        val centerY = canvas.height / 2f
        fun properties(ids: IntArray) = Array(ids.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = ids[index]
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        fun coordinates(ids: IntArray, distance: Float) = Array(ids.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = centerX + if (index == 0) -distance / 2f else distance / 2f
                y = centerY
                pressure = 0.5f
                size = 1f
            }
        }
        fun send(action: Int, ids: IntArray, distance: Float, time: Long) {
            val event = MotionEvent.obtain(
                start,
                start + time,
                action,
                ids.size,
                properties(ids),
                coordinates(ids, distance),
                0,
                0,
                1f,
                1f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0,
            )
            onMain { canvas.dispatchTouchEvent(event) }
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, intArrayOf(0), fromDistance, 0)
        send(
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            intArrayOf(0, 1),
            fromDistance,
            16,
        )
        send(MotionEvent.ACTION_MOVE, intArrayOf(0, 1), toDistance, 32)
        send(
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            intArrayOf(0, 1),
            toDistance,
            48,
        )
        send(MotionEvent.ACTION_UP, intArrayOf(0), toDistance, 64)
        instrumentation.waitForIdleSync()
    }

    @Test
    fun stylusDrawsCommitUndoAndRedo() {
        launchEditor()
        val before = elementCount()
        stylusStroke(listOf(600f to 400f, 700f to 420f, 800f to 400f))
        assertEquals("Stylus stroke should add one object", before + 1, elementCount())
        assertTrue("Stroke should be undoable", runCommand(JSONObject().put("type", "state"))
            .getBoolean("canUndo"))

        assertTrue(runCommand(JSONObject().put("type", "undo")).getBoolean("ok"))
        assertEquals(before, elementCount())
        assertTrue(runCommand(JSONObject().put("type", "redo")).getBoolean("ok"))
        assertEquals(before + 1, elementCount())
    }

    @Test
    fun fingerPansByDefaultWithoutTouchingTheDocument() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 200f to 150f))
        val revisionBefore = documentRevision()
        val worldBefore = AtomicReference<FloatArray>()
        scenario.onActivity { worldBefore.set(it.canvasView!!.screenToWorld(500f, 500f)) }

        fingerStroke(400f, 400f, 600f, 500f)

        assertEquals("Panning must not add objects", 1, elementCount())
        assertEquals("Panning must not change document history", revisionBefore, documentRevision())
        val worldAfter = AtomicReference<FloatArray>()
        scenario.onActivity { worldAfter.set(it.canvasView!!.screenToWorld(500f, 500f)) }
        assertNotEquals(
            "The camera offset must change",
            worldBefore.get()[0],
            worldAfter.get()[0],
            0.01f,
        )
    }

    @Test
    fun fingerDrawsWhenFingerDrawModeIsSelected() {
        launchEditor()
        onMain { activity.state.setInputMode(InputMode.FINGER_AND_PENCIL_DRAW) }
        fingerStroke(500f, 500f, 800f, 600f)
        assertEquals(1, elementCount())
    }

    @Test
    fun twoFingerPinchChangesZoomOnly() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 200f to 150f))
        val revisionBefore = documentRevision()
        val zoomBefore = AtomicReference<Float>()
        scenario.onActivity { zoomBefore.set(it.canvasView!!.zoom()) }

        pinch(fromDistance = 200f, toDistance = 500f)

        val zoomAfter = AtomicReference<Float>()
        scenario.onActivity { zoomAfter.set(it.canvasView!!.zoom()) }
        assertTrue(
            "Pinch must zoom in (before=${zoomBefore.get()}, after=${zoomAfter.get()})",
            zoomAfter.get() > zoomBefore.get(),
        )
        assertEquals("Zooming must not add objects", 1, elementCount())
        assertEquals("Zooming must not change history", revisionBefore, documentRevision())
    }

    @Test
    fun stylusEraserRemovesCommittedStrokeAndUndoRestoresIt() {
        launchEditor()
        stylusStroke(listOf(600f to 400f, 700f to 420f, 800f to 400f))
        assertEquals(1, elementCount())

        onMain { activity.state.setTool(Tool.ERASER) }
        stylusStroke(listOf(610f to 401f, 700f to 421f))
        assertEquals("Stylus eraser must remove the stroke", 0, elementCount())

        assertTrue(runCommand(JSONObject().put("type", "undo")).getBoolean("ok"))
        assertEquals(1, elementCount())
    }

    @Test
    fun workspaceFolderSettingIsStored() {
        launchEditor()
        val settings = org.rnote.android.editor.EditorSettings(instrumentation.targetContext)
        settings.clearWorkspaceFolder()
        assertNull("No folder is chosen by default", settings.workspaceFolder())
        settings.saveWorkspaceFolder("content://test/tree/Downloads", "Downloads")
        val folder = settings.workspaceFolder()
        assertNotNull(folder)
        assertEquals("content://test/tree/Downloads", folder!!.first)
        assertEquals("Downloads", folder.second)
        // Do not leak the fake URI into later app runs.
        settings.clearWorkspaceFolder()
    }

    @Test
    fun penSoundSettingsPersistAndStrokesPlayWithoutCrash() {
        launchEditor()
        assertEquals(false, runCommand(JSONObject().put("type", "state")).getBoolean("penSounds"))

        runCommand(
            JSONObject().put("type", "setPenSounds").put("enabled", true).put("volume", 0.7),
        )
        stylusStroke(listOf(600f to 400f, 700f to 420f, 800f to 400f))
        assertEquals(1, elementCount())

        scenario.recreate()
        refreshEditor()
        val state = runCommand(JSONObject().put("type", "state"))
        assertTrue("Pen sounds must stay enabled", state.getBoolean("penSounds"))
        assertEquals(0.7, state.getDouble("penSoundVolume"), 0.001)

        runCommand(JSONObject().put("type", "setPenSounds").put("enabled", false))
        assertFalse(
            runCommand(JSONObject().put("type", "state")).getBoolean("penSounds"),
        )
    }

    @Test
    fun svgImportAddsVectorImageAndExportsIt() {
        launchEditor()
        val svgFile = File(instrumentation.targetContext.filesDir, "import-test.svg")
        svgFile.writeText(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"120\" height=\"60\">" +
                "<rect width=\"120\" height=\"60\" fill=\"#ff0000\"/></svg>",
        )
        val result = runCommand(
            JSONObject().put("type", "importSvg").put("path", svgFile.absolutePath),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        assertEquals(1, result.getInt("elementCount"))
        assertEquals(1, result.getInt("supportedCount"))
        assertEquals(0, result.getInt("unsupportedCount"))
        assertEquals(1, result.getInt("selectionCount"))

        val svg = File(instrumentation.targetContext.filesDir, "vector-export.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val text = svg.readText()
        assertTrue(text.contains("<image"))
        assertTrue(text.contains("data:image/svg+xml;base64,"))

        runCommand(JSONObject().put("type", "undo"))
        assertEquals(0, elementCount())
    }

    @Test
    fun pdfImportAddsImagePagesAndExportsThem() {
        launchEditor()
        val pdfFile = File(instrumentation.targetContext.filesDir, "import-test.pdf")
        pdfFile.delete()
        val pdf = android.graphics.pdf.PdfDocument()
        for (index in 1..2) {
            val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(300, 400, index).create()
            val page = pdf.startPage(info)
            page.canvas.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.RED
            }
            page.canvas.drawRect(50f, 50f, 250f, 350f, paint)
            pdf.finishPage(page)
        }
        FileOutputStream(pdfFile).use { pdf.writeTo(it) }
        pdf.close()

        val result = runCommand(
            JSONObject().put("type", "importPdf").put("path", pdfFile.absolutePath),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        assertEquals("Both pages are imported", 2, result.getInt("elementCount"))
        assertEquals(2, result.getInt("supportedCount"))
        assertEquals(2, result.getInt("selectionCount"))

        val svg = File(instrumentation.targetContext.filesDir, "import-test.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val text = svg.readText()
        assertEquals(2, Regex("<image ").findAll(text).count())
        assertTrue(text.contains("data:image/png;base64,"))

        runCommand(JSONObject().put("type", "undo"))
        assertEquals(0, elementCount())
    }

    @Test
    fun keyboardShortcutsUndoRedoAndSwitchTabs() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 100f))
        assertEquals(1, elementCount())

        // The Activity maps hardware key events to these actions. The mapping
        // itself is unit tested; this covers the actions.
        fun press(action: org.rnote.android.ui.ShortcutAction) {
            scenario.onActivity { it.applyShortcut(action) }
            instrumentation.waitForIdleSync()
        }

        press(org.rnote.android.ui.ShortcutAction.UNDO)
        assertEquals("Ctrl+Z must undo", 0, elementCount())
        press(org.rnote.android.ui.ShortcutAction.REDO)
        assertEquals("Ctrl+Shift+Z must redo", 1, elementCount())

        press(org.rnote.android.ui.ShortcutAction.NEW_TAB)
        var state = runCommand(JSONObject().put("type", "state"))
        assertEquals("Ctrl+T must open a tab", 2, state.getInt("tabCount"))
        assertEquals(1, state.getInt("activeTab"))

        press(org.rnote.android.ui.ShortcutAction.ERASER)
        assertEquals("ERASER", runCommand(JSONObject().put("type", "state")).getString("tool"))
        runCommand(JSONObject().put("type", "selectTab").put("index", 0))

        runCommand(JSONObject().put("type", "selectAll"))
        press(org.rnote.android.ui.ShortcutAction.NUDGE_RIGHT)
        val snappedBefore = runCommand(JSONObject().put("type", "state"))
        assertTrue(snappedBefore.getBoolean("ok"))
        press(org.rnote.android.ui.ShortcutAction.DUPLICATE_SELECTION)
        assertEquals(2, elementCount())
        press(org.rnote.android.ui.ShortcutAction.TOGGLE_SNAP)
        assertTrue(runCommand(JSONObject().put("type", "state")).getBoolean("snapPositions"))
        press(org.rnote.android.ui.ShortcutAction.COLOR_7)
        assertEquals(
            0xFFA31F33.toInt(),
            runCommand(JSONObject().put("type", "state")).getInt("inkColor"),
        )
        scenario.onActivity { it.applyShortcut(org.rnote.android.ui.ShortcutAction.NEXT_TAB) }
        assertEquals(1, runCommand(JSONObject().put("type", "state")).getInt("activeTab"))
    }

    @Test
    fun shaperConstraintsFollowTheCtrlModifier() {
        launchEditor()
        runCommand(JSONObject().put("type", "setShapeKind").put("kind", "rect"))
        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("shapeConstraints", true),
        )
        assertTrue(
            runCommand(JSONObject().put("type", "state")).getBoolean("shapeConstraints"),
        )

        fun shapePathBounds(name: String): android.graphics.RectF {
            runCommand(
                JSONObject().put("type", "shape").put("kind", "rect").put(
                    "points",
                    JSONArray().put(JSONArray().put(100).put(100))
                        .put(JSONArray().put(200).put(190)),
                ),
            )
            val file = File(instrumentation.targetContext.filesDir, name)
            file.delete()
            runCommand(
                JSONObject().put("type", "export").put("format", "svg")
                    .put("path", file.absolutePath),
            )
            val text = file.readText()
            val d = Regex("<path d=\"([^\"]+)\"").findAll(text).lastOrNull()
                ?.groupValues?.get(1)
                ?: throw AssertionError("No shape path in the export")
            val numbers = Regex("-?[0-9.]+").findAll(d).map {
                it.value.toFloat()
            }.toList()
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var index = 0
            while (index + 1 < numbers.size) {
                minX = minOf(minX, numbers[index])
                maxX = maxOf(maxX, numbers[index])
                minY = minOf(minY, numbers[index + 1])
                maxY = maxOf(maxY, numbers[index + 1])
                index += 2
            }
            return android.graphics.RectF(minX, minY, maxX, maxY)
        }

        val square = shapePathBounds("constraint-on.svg")
        assertEquals("1:1 constraint width", 100f, square.width(), 3f)
        assertEquals("1:1 constraint height", 100f, square.height(), 3f)

        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("shapeConstraints", false),
        )
        val free = shapePathBounds("constraint-off.svg")
        assertEquals("free width", 100f, free.width(), 3f)
        assertEquals("free height", 90f, free.height(), 3f)
    }

    @Test
    fun spaceAndMiddleMousePanInteractions() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 100f))
        assertEquals(1, elementCount())

        var before = floatArrayOf()
        scenario.onActivity { before = it.canvasView!!.cameraOffset() }
        scenario.onActivity { activity ->
            activity.state.spacePanPressed = true
            val down = android.view.MotionEvent.obtain(
                0L, 0L, android.view.MotionEvent.ACTION_DOWN, 600f, 600f, 0,
            )
            down.setSource(android.view.InputDevice.SOURCE_MOUSE)
            val move = android.view.MotionEvent.obtain(
                0L, 10L, android.view.MotionEvent.ACTION_MOVE, 750f, 700f, 0,
            )
            move.setSource(android.view.InputDevice.SOURCE_MOUSE)
            val up = android.view.MotionEvent.obtain(
                0L, 20L, android.view.MotionEvent.ACTION_UP, 750f, 700f, 0,
            )
            up.setSource(android.view.InputDevice.SOURCE_MOUSE)
            activity.canvasView!!.dispatchTouchEvent(down)
            activity.canvasView!!.dispatchTouchEvent(move)
            activity.canvasView!!.dispatchTouchEvent(up)
            down.recycle()
            move.recycle()
            up.recycle()
            activity.state.spacePanPressed = false
        }
        instrumentation.waitForIdleSync()
        var after = floatArrayOf()
        scenario.onActivity { after = it.canvasView!!.cameraOffset() }
        assertTrue(
            "Space+drag must pan the camera",
            kotlin.math.abs(after[0] - before[0]) > 0.5f ||
                kotlin.math.abs(after[1] - before[1]) > 0.5f,
        )
        assertEquals("Space+drag must not draw", 1, elementCount())

        before = after
        scenario.onActivity { activity ->
            fun mouse(action: Int, x: Float, y: Float, buttonState: Int): android.view.MotionEvent {
                val properties = android.view.MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = android.view.MotionEvent.TOOL_TYPE_MOUSE
                }
                val coords = android.view.MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    pressure = 1f
                }
                return android.view.MotionEvent.obtain(
                    0L, 0L, action, 1,
                    arrayOf(properties), arrayOf(coords),
                    0, buttonState, 1f, 1f, 0, 0,
                    android.view.InputDevice.SOURCE_MOUSE, 0,
                )
            }
            val down = mouse(
                android.view.MotionEvent.ACTION_DOWN,
                600f, 600f,
                android.view.MotionEvent.BUTTON_TERTIARY,
            )
            val move = mouse(
                android.view.MotionEvent.ACTION_MOVE,
                800f, 700f,
                android.view.MotionEvent.BUTTON_TERTIARY,
            )
            val up = mouse(
                android.view.MotionEvent.ACTION_UP,
                800f, 700f,
                0,
            )
            activity.canvasView!!.dispatchTouchEvent(down)
            activity.canvasView!!.dispatchTouchEvent(move)
            activity.canvasView!!.dispatchTouchEvent(up)
            down.recycle()
            move.recycle()
            up.recycle()
        }
        instrumentation.waitForIdleSync()
        scenario.onActivity { after = it.canvasView!!.cameraOffset() }
        assertTrue(
            "Middle mouse drag must pan the camera",
            kotlin.math.abs(after[0] - before[0]) > 0.5f ||
                kotlin.math.abs(after[1] - before[1]) > 0.5f,
        )
        assertEquals("Middle drag must not draw", 1, elementCount())
    }

    @Test
    fun selectionCommandsSelectDuplicateAndNudge() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 200f to 120f))
        runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(80).put(80))
                    .put(JSONArray().put(250).put(160)),
            ),
        ).let { assertEquals(1, it.getInt("selectionCount")) }

        val duplicated = runCommand(JSONObject().put("type", "duplicateSelection"))
        assertEquals(2, duplicated.getInt("elementCount"))
        assertEquals(1, duplicated.getInt("selectionCount"))

        var before = 0f
        var after = 0f
        scenario.onActivity { before = it.state.document.elements.last().bounds.minX }
        runCommand(
            JSONObject().put("type", "nudgeSelection").put("dx", 10).put("dy", 0),
        )
        scenario.onActivity { after = it.state.document.elements.last().bounds.minX }
        assertEquals(before + 10f, after, 0.01f)

        val all = runCommand(JSONObject().put("type", "selectAll"))
        assertEquals(2, all.getInt("selectionCount"))
        assertEquals(0, runCommand(JSONObject().put("type", "clearSelection")).getInt("selectionCount"))
    }

    @Test
    fun tabsKeepIndependentDocuments() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 100f))
        assertEquals(1, elementCount())

        var result = runCommand(JSONObject().put("type", "newTab"))
        assertEquals(2, result.getInt("tabCount"))
        assertEquals(1, result.getInt("activeTab"))
        assertEquals("A new tab starts empty", 0, result.getInt("elementCount"))

        runCommand(strokeCommand(100f to 200f, 300f to 200f))
        assertEquals(1, elementCount())

        result = runCommand(JSONObject().put("type", "selectTab").put("index", 0))
        assertEquals(0, result.getInt("activeTab"))
        assertEquals("The first tab keeps its own document", 1, elementCount())
        assertEquals(JSONArray().put("Untitled.rnote").put("Untitled.rnote"), result.getJSONArray("tabTitles"))

        result = runCommand(JSONObject().put("type", "selectTab").put("index", 1))
        assertEquals(1, result.getInt("activeTab"))
        assertEquals(1, elementCount())

        result = runCommand(JSONObject().put("type", "closeTab").put("index", 1))
        assertEquals(1, result.getInt("tabCount"))
        assertEquals(0, result.getInt("activeTab"))
        assertEquals(1, elementCount())
    }

    @Test
    fun textIsCreatedEditedExportedAndIgnoredByTheEraser() {
        launchEditor()
        var result = runCommand(
            JSONObject().put("type", "text").put("text", "Hello Rnote")
                .put("x", 100).put("y", 100).put("size", 40),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        assertEquals(1, result.getInt("elementCount"))
        assertEquals(1, result.getInt("selectionCount"))
        assertEquals(40.0, result.getDouble("textSize"), 0.001)

        fun exportSvg(name: String): String {
            val file = File(instrumentation.targetContext.filesDir, name)
            file.delete()
            runCommand(
                JSONObject().put("type", "export").put("format", "svg")
                    .put("path", file.absolutePath),
            )
            return file.readText()
        }

        fun svgText(svg: String): String = svg.replace(Regex("<[^>]+>"), "")

        var svg = exportSvg("text.svg")
        assertTrue("The SVG must contain text", svg.contains("<text"))
        assertTrue(svgText(svg).contains("Hello Rnote"))
        assertTrue(
            "The text affine must be in the SVG: $svg",
            svg.contains("matrix(1.0000 0.0000 0.0000 1.0000 100.0000 100.0000)"),
        )

        // Move the text with the selector, then edit it.
        runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(80).put(80))
                    .put(JSONArray().put(400).put(160)),
            ),
        ).let { assertEquals(1, it.getInt("selectionCount")) }
        runCommand(JSONObject().put("type", "moveSelection").put("dx", 200).put("dy", 0))
        svg = exportSvg("text-moved.svg")
        assertTrue(
            "The moved text keeps its new position: $svg",
            svg.contains("matrix(1.0000 0.0000 0.0000 1.0000 300.0000 100.0000)"),
        )

        result = runCommand(
            JSONObject().put("type", "editText").put("text", "Edited")
                .put("x", 300).put("y", 100),
        )
        assertEquals(1, result.getInt("elementCount"))
        svg = exportSvg("text-edited.svg")
        assertTrue(svgText(svg).contains("Edited"))
        assertFalse(svgText(svg).contains("Hello Rnote"))

        // The desktop eraser ignores text strokes.
        result = runCommand(JSONObject().put("type", "erase").put("x", 300).put("y", 100))
        assertEquals("Text must survive the eraser", 1, result.getInt("elementCount"))

        runCommand(JSONObject().put("type", "undo"))
        svg = exportSvg("text-undo.svg")
        assertTrue(svgText(svg).contains("Hello Rnote"))
    }

    @Test
    fun selectionMovesScalesCopiesAndDeletes() {
        launchEditor()
        val tool = runCommand(JSONObject().put("type", "tool").put("name", "select"))
        assertEquals("SELECT", tool.getString("tool"))
        runCommand(strokeCommand(100f to 100f, 300f to 100f))
        runCommand(strokeCommand(100f to 300f, 300f to 300f))

        fun selectFirst() = runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(50).put(50))
                    .put(JSONArray().put(350).put(150)),
            ),
        )

        var result = selectFirst()
        assertEquals(1, result.getInt("selectionCount"))
        assertEquals("rectangle", result.getString("selectorMode"))

        // Move the selected stroke and confirm the geometry moved.
        result = runCommand(
            JSONObject().put("type", "moveSelection").put("dx", 200).put("dy", 0),
        )
        assertEquals(1, result.getInt("selectionCount"))
        val svg = File(instrumentation.targetContext.filesDir, "selection-move.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        assertTrue(
            "The moved stroke must start at x=300: ${svg.readText().take(2000)}",
            svg.readText().contains("M 300.0000"),
        )

        runCommand(JSONObject().put("type", "undo"))
        assertEquals(2, elementCount())

        result = selectFirst()
        assertEquals(1, result.getInt("selectionCount"))
        result = runCommand(
            JSONObject().put("type", "scaleSelection").put("factor", 2.0),
        )
        assertEquals(1, result.getInt("selectionCount"))
        result = runCommand(
            JSONObject().put("type", "rotateSelection").put("angle", 0.5),
        )
        assertEquals(1, result.getInt("selectionCount"))
        assertEquals(2, result.getInt("elementCount"))

        result = runCommand(JSONObject().put("type", "copySelection"))
        assertEquals(1, result.getInt("clipboardCount"))
        result = runCommand(
            JSONObject().put("type", "pasteClipboard").put("offset", 40),
        )
        assertEquals(3, result.getInt("elementCount"))
        assertEquals(1, result.getInt("selectionCount"))

        result = runCommand(JSONObject().put("type", "deleteSelection"))
        assertEquals(2, result.getInt("elementCount"))
        assertEquals(0, result.getInt("selectionCount"))
    }

    @Test
    fun hoverDrawsTheToolCursor() {
        launchEditor()
        onMain {
            activity.state.setTool(Tool.PEN)
            activity.state.setInkColor(0xFF1B1B1F.toInt())
            activity.state.setInkWidth(8f)
        }
        val bitmap = android.graphics.Bitmap.createBitmap(
            canvas.width,
            canvas.height,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        onMain {
            val hover = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_MOVE, 500f, 500f, 0)
            canvas.onHoverEvent(hover)
            hover.recycle()
            canvas.draw(android.graphics.Canvas(bitmap))
        }
        var darkPixels = 0
        for (y in 480 until 520) {
            for (x in 480 until 520) {
                val color = bitmap.getPixel(x, y)
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                if (r < 120 && g < 120 && b < 120) darkPixels++
            }
        }
        assertTrue("The hover cursor must be drawn (dark=$darkPixels)", darkPixels > 20)
    }

    @Test
    fun exportWritesSvgAndPdf() {
        launchEditor()
        runCommand(shapeCommand("line", false, 100f to 100f, 300f to 220f))
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 595.0).put("pageHeight", 842.0),
        )

        val svg = File(instrumentation.targetContext.filesDir, "export-test.svg")
        svg.delete()
        val svgResult = runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        assertTrue(svgResult.optString("error", "no error"), svgResult.getBoolean("ok"))
        assertTrue("The SVG must exist", svg.isFile && svg.length() > 0)
        val svgText = svg.readText()
        assertTrue("Not an SVG document: ${svgText.take(80)}", svgText.startsWith("<?xml"))
        assertTrue(svgText.contains("<svg"))
        assertTrue("The SVG must contain the stroke", svgText.contains("<path"))

        val pdf = File(instrumentation.targetContext.filesDir, "export-test.pdf")
        pdf.delete()
        val pdfResult = runCommand(
            JSONObject().put("type", "export").put("format", "pdf").put("path", pdf.absolutePath),
        )
        assertTrue(pdfResult.optString("error", "no error"), pdfResult.getBoolean("ok"))
        assertTrue("The PDF must exist", pdf.isFile && pdf.length() > 0)
        val pdfBytes = pdf.readBytes()
        assertEquals("%PDF", String(pdfBytes, 0, 4, Charsets.US_ASCII))
        val pdfText = String(pdfBytes, Charsets.ISO_8859_1)
        assertTrue("The PDF must have a page", pdfText.contains("/Type /Page"))
    }

    @Test
    fun blockPinchZoomKeepsTheCameraFixed() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("blockPinchZoom", true),
        )
        var before = 0f
        scenario.onActivity { before = it.canvasView!!.zoom() }
        pinch(fromDistance = 200f, toDistance = 500f)
        var after = 0f
        scenario.onActivity { after = it.canvasView!!.zoom() }
        assertEquals("Pinch must be blocked", before, after, 0.0001f)

        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("blockPinchZoom", false),
        )
        pinch(fromDistance = 200f, toDistance = 500f)
        scenario.onActivity { after = it.canvasView!!.zoom() }
        assertTrue("Pinch must work again", after > before)
    }

    @Test
    fun respectBordersPastingStaysInsideThePage() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 595.0).put("pageHeight", 842.0),
        )
        runCommand(strokeCommand(100f to 100f, 200f to 120f))
        runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(50).put(50))
                    .put(JSONArray().put(300).put(200)),
            ),
        )
        assertTrue(runCommand(JSONObject().put("type", "copySelection")).getBoolean("ok"))
        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("respectBorders", true),
        )
        val pasted = runCommand(
            JSONObject().put("type", "pasteClipboard").put("offset", 5000),
        )
        assertTrue(pasted.getBoolean("ok"))
        assertEquals(2, pasted.getInt("elementCount"))
        var lastBounds: org.rnote.android.model.Bounds? = null
        scenario.onActivity { lastBounds = it.state.document.elements.last().bounds }
        val bounds = lastBounds!!
        assertTrue("Pasted bounds ${bounds} must stay in the page", bounds.minX >= 0f)
        assertTrue(bounds.maxX <= 595.1f)
        assertTrue(bounds.minY >= 0f)
        assertTrue(bounds.maxY <= 842.1f)
    }

    @Test
    fun xoppImportAddsStrokesTextAndImages() {
        launchEditor()
        // A tiny PNG for the Xopp image object.
        val image = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.GREEN)
        val imageBytes = java.io.ByteArrayOutputStream().also {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        image.recycle()
        val imageBase64 = java.util.Base64.getEncoder().encodeToString(imageBytes)

        val xml = """
            <?xml version="1.0" standalone="no"?>
            <xournal fileversion="4">
              <title>Imported</title>
              <page width="600" height="800">
                <background type="solid" color="#ffffff"/>
                <layer>
                  <stroke tool="pen" color="#000000" width="2">10 10 100 100 200 50</stroke>
                  <text font="Sans" size="12" x="20" y="40" color="#000000">Hello Xopp</text>
                  <image left="300" top="100" right="400" bottom="200">
                    $imageBase64
                  </image>
                </layer>
              </page>
              <page width="600" height="800">
                <background type="solid" color="#ffffff"/>
                <layer>
                  <stroke tool="highlighter" color="#ffff00" width="8">20 20 120 30</stroke>
                </layer>
              </page>
            </xournal>
        """.trimIndent()
        val file = File(instrumentation.targetContext.filesDir, "import-test.xopp")
        java.util.zip.GZIPOutputStream(java.io.FileOutputStream(file)).use {
            it.write(xml.toByteArray())
        }

        val result = runCommand(
            JSONObject().put("type", "importXopp").put("path", file.absolutePath),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        assertEquals("A new tab holds the import", 2, result.getInt("tabCount"))
        assertEquals("Two strokes, one text and one image", 4, result.getInt("elementCount"))
        assertEquals(4, result.getInt("supportedCount"))
        assertEquals("continuous_vertical", result.getString("layout"))

        val svg = File(instrumentation.targetContext.filesDir, "xopp-import.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val exported = svg.readText()
        assertTrue(exported.contains("<path"))
        assertTrue(exported.contains("<text"))
        assertTrue(exported.contains("data:image/png;base64,"))

        runCommand(JSONObject().put("type", "undo"))
        assertEquals(0, elementCount())
    }

    @Test
    fun snapPositionsSnapTheShaper() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "infinite")
                .put("pattern", "dots").put("patternSize", 10.0),
        )
        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("snapPositions", true),
        )
        runCommand(
            JSONObject().put("type", "shape").put("kind", "line").put(
                "points",
                JSONArray().put(JSONArray().put(13).put(17))
                    .put(JSONArray().put(47).put(52)),
            ),
        )
        var bounds: org.rnote.android.model.Bounds? = null
        scenario.onActivity { bounds = it.state.document.elements.last().bounds }
        val snapped = bounds!!
        assertTrue("minX ${snapped.minX}", snapped.minX in 5f..15f)
        assertTrue("minY ${snapped.minY}", snapped.minY in 15f..25f)
        assertTrue("maxX ${snapped.maxX}", snapped.maxX in 45f..55f)
        assertTrue("maxY ${snapped.maxY}", snapped.maxY in 42f..58f)

        runCommand(
            JSONObject().put("type", "setCanvasOptions").put("snapPositions", false),
        )
        runCommand(
            JSONObject().put("type", "shape").put("kind", "line").put(
                "points",
                JSONArray().put(JSONArray().put(213).put(217))
                    .put(JSONArray().put(247).put(252)),
            ),
        )
        scenario.onActivity { bounds = it.state.document.elements.last().bounds }
        val unsnapped = bounds!!
        assertTrue("minX ${unsnapped.minX}", unsnapped.minX in 205f..225f)
    }

    @Test
    fun svgPagesExportWritesOneFilePerPage() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "continuous_vertical")
                .put("pageWidth", 595.0).put("pageHeight", 400.0),
        )
        runCommand(strokeCommand(100f to 900f, 300f to 950f))
        val directory = File(instrumentation.targetContext.filesDir, "svg-pages")
        directory.deleteRecursively()
        val result = runCommand(
            JSONObject().put("type", "exportSvgPages").put("path", directory.absolutePath),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        val pages = directory.listFiles { file -> file.extension == "svg" }?.sortedBy { it.name }
            ?: emptyList()
        assertTrue("One SVG per page, got ${pages.size}", pages.size >= 2)
        for (page in pages) {
            val text = page.readText()
            assertTrue(text.startsWith("<?xml"))
            assertTrue(text.contains("<svg"))
            assertTrue("The page content is clipped", text.contains("rnote-page-clip"))
        }

        runCommand(JSONObject().put("type", "setDocument").put("layout", "infinite"))
        val singleDirectory = File(instrumentation.targetContext.filesDir, "svg-single")
        singleDirectory.deleteRecursively()
        runCommand(
            JSONObject().put("type", "exportSvgPages")
                .put("path", singleDirectory.absolutePath),
        )
        val single = singleDirectory.listFiles { file -> file.extension == "svg" } ?: emptyArray()
        assertEquals(1, single.size)
    }

    @Test
    fun vectorImagesExportAsVectorPdf() {
        launchEditor()
        val svgFile = File(instrumentation.targetContext.filesDir, "vector-pdf.svg")
        svgFile.writeText(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"200\" height=\"100\">" +
                "<rect width=\"200\" height=\"100\" fill=\"#ff0000\"/></svg>",
        )
        runCommand(JSONObject().put("type", "importSvg").put("path", svgFile.absolutePath))
        val pdf = File(instrumentation.targetContext.filesDir, "vector.pdf")
        pdf.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "pdf").put("path", pdf.absolutePath),
        )
        val text = String(pdf.readBytes(), Charsets.ISO_8859_1)
        assertFalse(
            "The vector page must not embed a raster image",
            text.contains("/Subtype /Image"),
        )
        assertTrue("The PDF must have a content stream", text.contains("/Contents"))
    }

    @Test
    fun textExportUsesShapedClusterPositions() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "text").put("text", "Hello Rnote")
                .put("x", 100.0).put("y", 200.0),
        )
        val svg = File(instrumentation.targetContext.filesDir, "shaped-text.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val text = svg.readText()
        assertTrue("Text must be exported as shaped spans", text.contains("<tspan"))
        assertTrue(text.contains("xml:space=\"preserve\""))
        val content = text.replace(Regex("<[^>]+>"), "")
        assertTrue("Cluster text stays readable", content.contains("Hello Rnote"))
        val positions = Regex("<tspan x=\"([0-9.-]+)\"").findAll(text)
            .map { it.groupValues[1].toFloat() }.toList()
        assertTrue("Several clusters must be exported", positions.size > 3)
        assertEquals(positions.sorted(), positions)
    }

    @Test
    fun rnoteAndPngExportsAreValid() {
        launchEditor()
        runCommand(strokeCommand(50f to 50f, 250f to 80f))

        val rnote = File(instrumentation.targetContext.filesDir, "export-test.rnote")
        rnote.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "rnote")
                .put("path", rnote.absolutePath),
        )
        val rnoteBytes = rnote.readBytes()
        assertTrue("The rnote export is empty", rnoteBytes.size > 100)
        assertEquals("The rnote export is gzip compressed", 0x1f, rnoteBytes[0].toInt())
        assertEquals(0x8b, rnoteBytes[1].toInt() and 0xFF)

        val png = File(instrumentation.targetContext.filesDir, "export-test.png")
        png.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "png").put("path", png.absolutePath),
        )
        val pngBytes = png.readBytes()
        assertTrue("The PNG export is empty", pngBytes.size > 100)
        assertEquals(0x89, pngBytes[0].toInt() and 0xFF)
        assertEquals('P'.code, pngBytes[1].toInt())
        assertEquals('N'.code, pngBytes[2].toInt())
        assertEquals('G'.code, pngBytes[3].toInt())
        val bitmap = android.graphics.BitmapFactory.decodeFile(png.absolutePath)
        assertNotNull("The PNG must decode", bitmap)
        var drawn = 0
        for (x in 0 until bitmap!!.width step 3) {
            for (y in 0 until bitmap.height step 3) {
                if (android.graphics.Color.red(bitmap.getPixel(x, y)) < 120) drawn++
            }
        }
        bitmap.recycle()
        assertTrue("The stroke must be visible in the PNG", drawn > 0)
    }

    @Test
    fun rangedFontSizesAreApplied() {
        launchEditor()
        val style = JSONObject()
            .put("font_family", "sans-serif")
            .put("font_size", 48.0)
            .put("font_weight", 400)
            .put("font_style", "regular")
            .put(
                "color",
                JSONObject().put("r", 0.0).put("g", 0.0).put("b", 0.0).put("a", 1.0),
            )
            .put("max_width", 900.0)
            .put("alignment", "start")
            .put(
                "ranged_text_attributes",
                JSONArray().put(
                    JSONObject()
                        .put("range", JSONObject().put("start", 0).put("end", 5))
                        .put("attribute", JSONObject().put("font_size", 96.0)),
                ),
            )
        val raw = JSONObject().put(
            "textstroke",
            JSONObject()
                .put("text", "Hello world")
                .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(100).put(200))
                .put("text_style", style),
        )
        scenario.onActivity { activity ->
            activity.state.document.add(org.rnote.android.model.Element(raw))
            activity.state.notifyChanged()
        }
        var bounds: org.rnote.android.model.Bounds? = null
        scenario.onActivity { bounds = it.state.document.elements.last().bounds }
        assertTrue("The large range must raise the bounds", bounds!!.height > 80f)

        val svg = File(instrumentation.targetContext.filesDir, "ranged-size.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val text = svg.readText()
        assertTrue("The ranged size must reach the tspans", text.contains("font-size=\"96.0000\""))
        assertTrue("The base size stays on the text element", text.contains("font-size=\"48.0000\""))
    }

    @Test
    fun embeddedSvgImagesAreDrawnInPdf() {
        launchEditor()
        val source = android.graphics.Bitmap.createBitmap(
            8,
            8,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        source.eraseColor(android.graphics.Color.RED)
        val png = java.io.ByteArrayOutputStream().also {
            source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        source.recycle()
        val base64 = java.util.Base64.getEncoder().encodeToString(png)
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\">" +
            "<image x=\"0\" y=\"0\" width=\"100\" height=\"100\" " +
            "href=\"data:image/png;base64,$base64\"/></svg>"
        assertFalse(
            "Embedded images must not force the raster fallback",
            org.rnote.android.core.NativeCore.svgPaths(svg)!!.optBoolean("fallback", true),
        )

        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 100.0).put("pageHeight", 100.0)
                .put("pattern", "none"),
        )
        val svgFile = File(instrumentation.targetContext.filesDir, "image-gradient.svg")
        svgFile.writeText(svg)
        runCommand(JSONObject().put("type", "importSvg").put("path", svgFile.absolutePath))

        val pdf = File(instrumentation.targetContext.filesDir, "embedded-image.pdf")
        pdf.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "pdf").put("path", pdf.absolutePath),
        )
        val descriptor = android.os.ParcelFileDescriptor.open(
            pdf,
            android.os.ParcelFileDescriptor.MODE_READ_ONLY,
        )
        val renderer = android.graphics.pdf.PdfRenderer(descriptor)
        val page = renderer.openPage(0)
        val bitmap = android.graphics.Bitmap.createBitmap(
            page.width * 4,
            page.height * 4,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val center = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        page.close()
        renderer.close()
        descriptor.close()
        bitmap.recycle()
        assertTrue(
            "The embedded image must be drawn, got ${Integer.toHexString(center)}",
            android.graphics.Color.red(center) > 200 &&
                android.graphics.Color.green(center) < 80,
        )
    }

    @Test
    fun gradientSvgStaysVectorInPdf() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 200.0).put("pageHeight", 100.0)
                .put("pattern", "none"),
        )
        val svgFile = File(instrumentation.targetContext.filesDir, "gradient.svg")
        svgFile.writeText(
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"200\" height=\"100\">" +
                "<defs><linearGradient id=\"g\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"0\">" +
                "<stop offset=\"0\" stop-color=\"#ff0000\"/>" +
                "<stop offset=\"1\" stop-color=\"#0000ff\"/>" +
                "</linearGradient></defs>" +
                "<rect width=\"200\" height=\"100\" fill=\"url(#g)\"/></svg>",
        )
        runCommand(JSONObject().put("type", "importSvg").put("path", svgFile.absolutePath))

        val pdf = File(instrumentation.targetContext.filesDir, "gradient.pdf")
        pdf.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "pdf").put("path", pdf.absolutePath),
        )
        val raw = String(pdf.readBytes(), Charsets.ISO_8859_1)
        assertFalse("A gradient must not force a raster image", raw.contains("/Subtype /Image"))

        val descriptor = android.os.ParcelFileDescriptor.open(
            pdf,
            android.os.ParcelFileDescriptor.MODE_READ_ONLY,
        )
        val renderer = android.graphics.pdf.PdfRenderer(descriptor)
        val page = renderer.openPage(0)
        val bitmap = android.graphics.Bitmap.createBitmap(
            page.width * 4,
            page.height * 4,
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        val left = bitmap.getPixel(bitmap.width / 5, bitmap.height / 2)
        val right = bitmap.getPixel(bitmap.width * 4 / 5, bitmap.height / 2)
        page.close()
        renderer.close()
        descriptor.close()
        assertTrue(
            "Left side must be red, got ${Integer.toHexString(left)}",
            android.graphics.Color.red(left) > android.graphics.Color.blue(left) + 30,
        )
        assertTrue(
            "Right side must be blue, got ${Integer.toHexString(right)}",
            android.graphics.Color.blue(right) > android.graphics.Color.red(right) + 30,
        )
        bitmap.recycle()
    }

    @Test
    fun rangedTextAttributesAreApplied() {
        launchEditor()
        val style = JSONObject()
            .put("font_family", "sans-serif")
            .put("font_size", 48.0)
            .put("font_weight", 400)
            .put("font_style", "regular")
            .put(
                "color",
                JSONObject().put("r", 0.0).put("g", 0.0).put("b", 0.0).put("a", 1.0),
            )
            .put("max_width", 600.0)
            .put("alignment", "start")
            .put(
                "ranged_text_attributes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("range", JSONObject().put("start", 0).put("end", 5))
                            .put("attribute", JSONObject().put("font_style", "italic")),
                    )
                    .put(
                        JSONObject()
                            .put("range", JSONObject().put("start", 6).put("end", 11))
                            .put(
                                "attribute",
                                JSONObject()
                                    .put("font_weight", 700)
                                    .put(
                                        "text_color",
                                        JSONObject().put("r", 1.0).put("g", 0.0)
                                            .put("b", 0.0).put("a", 1.0),
                                    ),
                            ),
                    ),
            )
        val raw = JSONObject().put(
            "textstroke",
            JSONObject()
                .put("text", "Hello world")
                .put(
                    "affine",
                    JSONArray().put(1).put(0).put(0).put(1).put(100).put(200),
                )
                .put("text_style", style),
        )
        scenario.onActivity { activity ->
            activity.state.document.add(org.rnote.android.model.Element(raw))
            activity.state.notifyChanged()
        }

        val svg = File(instrumentation.targetContext.filesDir, "ranged-text.svg")
        svg.delete()
        runCommand(
            JSONObject().put("type", "export").put("format", "svg").put("path", svg.absolutePath),
        )
        val text = svg.readText()
        assertTrue("Ranged italic must reach the SVG: ${text.takeLast(1200)}", text.contains("font-style=\"italic\""))
        assertTrue("Ranged weight must reach the SVG", text.contains("font-weight=\"700\""))
        assertTrue("Ranged color must reach the SVG", text.contains("fill=\"#ff0000\""))
    }

    @Test
    fun textBoundsUseTheShapedLayout() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "text").put("text", "iii")
                .put("x", 100.0).put("y", 200.0).put("size", 100.0),
        )
        var bounds: org.rnote.android.model.Bounds? = null
        scenario.onActivity { bounds = it.state.document.elements.last().bounds }
        val shaped = bounds!!
        assertTrue("Shaped height ${shaped.height}", shaped.height in 100f..140f)
        assertTrue(
            "Narrow glyphs must use the measured width, got ${shaped.width}",
            shaped.width < 80f,
        )

        // Inside the measured bounds selects the text.
        runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(105).put(205))
                    .put(JSONArray().put(105 + shaped.width - 5).put(200 + shaped.height - 5)),
            ),
        ).let { assertEquals(1, it.getInt("selectionCount")) }

        // Beyond the measured width but inside the old character estimate.
        runCommand(
            JSONObject().put("type", "select").put("mode", "rectangle").put(
                "points",
                JSONArray().put(JSONArray().put(200).put(205))
                    .put(JSONArray().put(240).put(300)),
            ),
        ).let { assertEquals(0, it.getInt("selectionCount")) }
    }

    @Test
    fun exportOptionsControlTheSvgBackgroundAndPattern() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 300.0).put("pageHeight", 300.0)
                .put("pattern", "grid").put("patternSize", 30.0),
        )

        fun exportSvg(name: String): String {
            val file = File(instrumentation.targetContext.filesDir, name)
            file.delete()
            runCommand(
                JSONObject().put("type", "export").put("format", "svg")
                    .put("path", file.absolutePath),
            )
            return file.readText()
        }

        runCommand(
            JSONObject().put("type", "setExportOptions")
                .put("withBackground", true).put("withPattern", false),
        )
        val colorOnly = exportSvg("export-color-only.svg")
        assertTrue(colorOnly.contains("<rect"))
        assertFalse(colorOnly.contains("url(#rnote-pattern)"))

        runCommand(
            JSONObject().put("type", "setExportOptions").put("withBackground", false),
        )
        val blank = exportSvg("export-blank.svg")
        assertFalse(blank.contains("<rect"))

        runCommand(
            JSONObject().put("type", "setExportOptions")
                .put("withBackground", true).put("withPattern", true)
                .put("optimizePrinting", true),
        )
        val optimized = exportSvg("export-optimized.svg")
        assertTrue(optimized.contains("fill=\"#ffffff\""))
        assertTrue(optimized.contains("url(#rnote-pattern)"))
        assertEquals(
            "Optimize for printing stays stored between exports",
            true,
            runCommand(JSONObject().put("type", "state")).getBoolean("exportOptimizePrinting"),
        )
    }

    @Test
    fun pdfExportIncludesTheBackgroundPattern() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "fixed_size")
                .put("pageWidth", 300.0).put("pageHeight", 300.0)
                .put("pattern", "grid").put("patternSize", 30.0),
        )

        fun darkPixels(path: String): Int {
            val file = File(instrumentation.targetContext.filesDir, path)
            file.delete()
            runCommand(
                JSONObject().put("type", "export").put("format", "pdf")
                    .put("path", file.absolutePath),
            )
            val descriptor = android.os.ParcelFileDescriptor.open(
                file,
                android.os.ParcelFileDescriptor.MODE_READ_ONLY,
            )
            val renderer = android.graphics.pdf.PdfRenderer(descriptor)
            val page = renderer.openPage(0)
            val bitmap = android.graphics.Bitmap.createBitmap(
                page.width * 2,
                page.height * 2,
                android.graphics.Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            renderer.close()
            descriptor.close()
            var count = 0
            for (x in 0 until bitmap.width) {
                for (y in 0 until bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    // The default pattern is light blue; count anything not white.
                    if (android.graphics.Color.red(color) < 250) {
                        count++
                    }
                }
            }
            bitmap.recycle()
            return count
        }

        val withPattern = darkPixels("pattern.pdf")
        assertTrue("The PDF must contain the grid pattern ($withPattern pixels)", withPattern > 500)

        runCommand(
            JSONObject().put("type", "setDocument").put("pattern", "none"),
        )
        val withoutPattern = darkPixels("no-pattern.pdf")
        assertTrue(
            "Removing the pattern must reduce the drawn pixels ($withPattern vs $withoutPattern)",
            withPattern > withoutPattern + 200,
        )
    }

    @Test
    fun continuousLayoutExportsMultiplePdfPages() {
        launchEditor()
        runCommand(
            JSONObject().put("type", "setDocument").put("layout", "continuous_vertical")
                .put("pageWidth", 595.0).put("pageHeight", 400.0),
        )
        // Draw below the first page so the document needs at least two pages.
        runCommand(strokeCommand(100f to 900f, 300f to 950f))
        val pdf = File(instrumentation.targetContext.filesDir, "multi-page.pdf")
        pdf.delete()
        val result = runCommand(
            JSONObject().put("type", "export").put("format", "pdf").put("path", pdf.absolutePath),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        val text = String(pdf.readBytes(), Charsets.ISO_8859_1)
        val pages = Regex("/Type /Page[^s]").findAll(text).count()
        assertTrue("Expected at least two PDF pages, found $pages", pages >= 2)
    }

    @Test
    fun documentSettingsAreAppliedToTheDocument() {
        launchEditor()
        val result = runCommand(
            JSONObject().put("type", "setDocument")
                .put("layout", "fixed_size")
                .put("pattern", "grid")
                .put("background", 0xFFFDF6E3.toInt())
                .put("showBorders", false)
                .put("pageWidth", 595.0)
                .put("pageHeight", 842.0),
        )
        assertTrue(result.optString("error", "no error"), result.getBoolean("ok"))
        assertEquals("fixed_size", result.getString("layout"))
        assertEquals("grid", result.getString("pattern"))
        assertFalse(result.getBoolean("showBorders"))
        assertEquals(595.0, result.getDouble("pageWidth"), 1.0)
        assertEquals(842.0, result.getDouble("pageHeight"), 1.0)
        assertTrue("Document changes count as unsaved", result.getBoolean("dirty"))
    }

    @Test
    fun shaperCommitsOneConstructionAndUndoRemovesIt() {
        launchEditor()
        val line = runCommand(shapeCommand("line", false, 100f to 100f, 300f to 220f))
        assertTrue(line.optString("error", "no error"), line.getBoolean("ok"))
        assertEquals("line", line.getString("shapeKind"))
        assertEquals(1, elementCount())
        assertFalse(line.getBoolean("shapeInProgress"))

        runCommand(JSONObject().put("type", "undo"))
        assertEquals("One undo removes the whole shape", 0, elementCount())
    }

    @Test
    fun polygonWaitsForFinishBeforeItIsCommitted() {
        launchEditor()
        val open = runCommand(
            shapeCommand("polygon", false, 100f to 100f, 300f to 100f, 300f to 300f),
        )
        assertTrue(open.getBoolean("ok"))
        assertEquals("An unfinished polygon is not committed", 0, elementCount())
        assertTrue("The construction stays in progress", open.getBoolean("shapeInProgress"))

        val closed = runCommand(
            shapeCommand("polygon", true, 100f to 100f, 300f to 100f, 300f to 300f),
        )
        assertTrue(closed.getBoolean("ok"))
        assertEquals(1, elementCount())
        assertFalse(closed.getBoolean("shapeInProgress"))
    }

    @Test
    fun splitEraserCutsTheStrokeAndOneUndoRestoresIt() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 150f to 100f, 200f to 100f, 250f to 100f, 300f to 100f, 350f to 100f))
        assertEquals(1, elementCount())

        val style = runCommand(
            JSONObject().put("type", "setEraserStyle").put("name", "split"),
        )
        assertEquals("split_colliding_strokes", style.getString("eraserStyle"))

        val erased = runCommand(
            JSONObject().put("type", "erase").put("x", 225).put("y", 100),
        )
        assertTrue(erased.optString("error", "no error"), erased.getBoolean("ok"))
        assertEquals("The covered part must split the stroke", 2, elementCount())

        runCommand(JSONObject().put("type", "undo"))
        assertEquals("One undo must restore the whole stroke", 1, elementCount())
    }

    @Test
    fun eraserStyleAndWidthSurviveRecreation() {
        launchEditor()
        val defaults = runCommand(JSONObject().put("type", "state"))
        assertEquals("trash_colliding_strokes", defaults.getString("eraserStyle"))
        assertEquals(12.0, defaults.getDouble("eraserWidth"), 0.001)

        runCommand(JSONObject().put("type", "setEraserStyle").put("name", "split"))
        runCommand(JSONObject().put("type", "setEraserWidth").put("width", 30))

        scenario.recreate()
        refreshEditor()

        val after = runCommand(JSONObject().put("type", "state"))
        assertEquals("split_colliding_strokes", after.getString("eraserStyle"))
        assertEquals(30.0, after.getDouble("eraserWidth"), 0.001)
    }

    @Test
    fun eraserRemovesStrokesAndUndoRestoresThem() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 100f))
        runCommand(strokeCommand(100f to 300f, 300f to 300f))
        assertEquals(2, elementCount())

        val erased = runCommand(
            JSONObject().put("type", "erase").put("x", 200).put("y", 100)
                .put("tolerance", 4),
        )
        assertTrue(erased.getBoolean("ok"))
        assertEquals(1, elementCount())

        runCommand(JSONObject().put("type", "undo"))
        assertEquals(2, elementCount())
    }

    @Test
    fun saveReloadKeepContentEditable() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 200f to 200f))
        runCommand(strokeCommand(120f to 100f, 220f to 200f))
        val file = File(instrumentation.targetContext.filesDir, "behavior-test.rnote")
        file.delete()
        val saved = runCommand(
            JSONObject().put("type", "save").put("path", file.absolutePath),
        )
        assertTrue(saved.optString("error", "no error"), saved.getBoolean("ok"))
        assertTrue("The document file must exist", file.isFile && file.length() > 0)

        runCommand(JSONObject().put("type", "new"))
        assertEquals(0, elementCount())
        val opened = runCommand(
            JSONObject().put("type", "open").put("path", file.absolutePath),
        )
        assertTrue(opened.optString("error", "no error"), opened.getBoolean("ok"))
        assertEquals(2, elementCount())

        // The reloaded document continues to edit and undo like a live one.
        runCommand(strokeCommand(300f to 300f, 400f to 400f))
        assertEquals(3, elementCount())
        runCommand(JSONObject().put("type", "undo"))
        assertEquals(2, elementCount())
    }

    @Test
    fun automationToolAndStateMatchTheUiModel() {
        launchEditor()
        val marker = runCommand(JSONObject().put("type", "tool").put("name", "marker"))
        assertTrue(marker.getBoolean("ok"))
        assertEquals(Tool.MARKER.name, marker.getString("tool"))

        val stroke = runCommand(strokeCommand(100f to 100f, 200f to 200f))
        assertEquals(1, stroke.getInt("elementCount"))
        assertEquals(1, stroke.getInt("supportedCount"))
        assertEquals(0, stroke.getInt("unsupportedCount"))

        val pan = runCommand(JSONObject().put("type", "pan").put("dx", 40).put("dy", 20))
        assertEquals("Panning keeps the document", 1, pan.getInt("elementCount"))
    }

    @Test
    fun automationNewAndOpenFitTheViewLikeTheUi() {
        launchEditor()
        onMain { canvas.zoomBy(3f, canvas.width / 2f, canvas.height / 2f) }
        var zoomed = 0f
        scenario.onActivity { zoomed = it.canvasView!!.zoom() }
        assertTrue("Setup must zoom in (was $zoomed)", zoomed > 2f)

        runCommand(JSONObject().put("type", "new"))
        var emptyZoom = 0f
        scenario.onActivity { emptyZoom = it.canvasView!!.zoom() }
        assertTrue("New must fit the empty page (was $emptyZoom)", emptyZoom < 1f)

        runCommand(strokeCommand(100f to 100f, 300f to 200f))
        val file = File(instrumentation.targetContext.filesDir, "fit-test.rnote")
        file.delete()
        assertTrue(
            runCommand(JSONObject().put("type", "save").put("path", file.absolutePath))
                .getBoolean("ok"),
        )
        runCommand(JSONObject().put("type", "new"))
        runCommand(JSONObject().put("type", "open").put("path", file.absolutePath))
        var contentZoom = 0f
        scenario.onActivity { contentZoom = it.canvasView!!.zoom() }
        assertTrue(
            "Open must fit the loaded content (empty=$emptyZoom, content=$contentZoom)",
            contentZoom > emptyZoom,
        )
    }

    @Test
    fun viewSurvivesConfigurationChange() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 200f))
        onMain { canvas.panBy(-140f, 80f) }
        onMain { canvas.zoomBy(1.6f, canvas.width / 2f, canvas.height / 2f) }
        var before = ""
        scenario.onActivity { before = it.canvasView!!.cameraDescription() }

        scenario.recreate()
        refreshEditor()

        var after = ""
        scenario.onActivity { after = it.canvasView!!.cameraDescription() }
        assertEquals("The camera must survive recreation", before, after)
    }

    @Test
    fun unsavedWorkIsRecoveredAfterTheAppStops() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 200f))
        assertEquals(1, elementCount())

        // Leaving the foreground writes the recovery copy.
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.close()

        launchEditor()
        assertEquals("Unsaved work must be recovered", 1, elementCount())
        val state = runCommand(JSONObject().put("type", "state"))
        assertTrue("Recovered work must count as unsaved", state.getBoolean("dirty"))
        assertFalse("A recovered document starts with no history", state.getBoolean("canUndo"))
    }

    @Test
    fun backPressKeepsDirtyDocument() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 200f))
        assertEquals(1, elementCount())

        instrumentation.waitForIdleSync()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        var finishing = true
        scenario.onActivity { finishing = it.isFinishing }
        assertFalse("The app must ask before leaving a dirty document", finishing)
        assertEquals(1, elementCount())
    }

    @Test
    fun documentSurvivesConfigurationChange() {
        launchEditor()
        runCommand(strokeCommand(100f to 100f, 300f to 200f))
        assertEquals(1, elementCount())
        val revisionBefore = documentRevision()

        // ActivityScenario.recreate acts like a rotation.
        scenario.recreate()
        refreshEditor()

        assertEquals("The open document must survive recreation", 1, elementCount())
        assertEquals(revisionBefore, documentRevision())
        assertTrue(runCommand(JSONObject().put("type", "state")).getBoolean("canUndo"))
    }

    @Test
    fun inputModePersistsAcrossRecreation() {
        launchEditor()
        val result = runCommand(
            JSONObject().put("type", "setInputMode").put("mode", "finger_and_pencil"),
        )
        assertTrue(result.getBoolean("ok"))

        scenario.recreate()
        val canvasRef = AtomicReference<CanvasView?>()
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (canvasRef.get() == null && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { canvasRef.set(it.canvasView) }
            if (canvasRef.get() == null) Thread.sleep(50)
        }
        var mode: InputMode? = null
        scenario.onActivity { mode = it.state.inputMode }
        assertNotNull(canvasRef.get())
        assertEquals(InputMode.FINGER_AND_PENCIL_DRAW, mode)
    }

}
