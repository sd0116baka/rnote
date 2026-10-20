package org.rnote.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.rnote.android.core.NativeCore
import org.rnote.android.model.InkPoint
import org.rnote.android.model.NoteDocument

/**
 * Checks the JNI bridge to the reused Rust core. This is the Android device
 * build of the native library, not a desktop test binary.
 */
@RunWith(AndroidJUnit4::class)
class NativeCoreTest {
    private val samples = List(5) { index ->
        InkPoint(
            x = index * 20f,
            y = index * 10f,
            pressure = 0.5f + index * 0.1f,
            time = index * 0.015,
        )
    }

    @Test
    fun nativeLibraryLoadsAndReportsVersion() {
        assertTrue("librnote_jni.so must load on the device", NativeCore.isAvailable())
        val version = NativeCore.version()
        assertTrue("Unexpected native version: $version", version.isNotBlank())
        assertTrue("Unexpected native version: $version", version != "unavailable")
    }

    @Test
    fun buildPathReturnsModelFromSamples() {
        val array = JSONArray()
        samples.forEachIndexed { index, point ->
            array.put(point.toJson().put("time", index * 0.015))
        }
        for (mode in 0..2) {
            val path = NativeCore.buildPath(array, mode)
            assertNotNull("Builder mode $mode returned no path", path)
            assertEquals("Builder mode $mode failed: $path", null, path!!.opt("error"))
            val segments = path.optJSONArray("segments")
            assertNotNull("Builder mode $mode returned no segments", segments)
            assertTrue("Builder mode $mode returned no segments", segments!!.length() > 0)
        }
    }

    @Test
    fun composeReturnsDisplayListForBrushStroke() {
        val element = NoteDocument.brush(samples, 0xFF1B1B1F.toInt(), 2f)
        val displayList = NativeCore.compose(element.raw)
        assertNotNull("The native composer returned no display list", displayList)
        val commands = displayList!!.optJSONArray("commands")
        assertNotNull("The display list has no commands", commands)
        assertTrue("The display list is empty", commands!!.length() > 0)
        var strokes = 0
        for (index in 0 until commands.length()) {
            val command = commands.getJSONObject(index)
            if (command.optString("op") == "stroke" || command.optString("op") == "fill") strokes++
        }
        assertTrue("The display list has no painted command", strokes > 0)
    }

    @Test
    fun composeRoundTripsThroughJsonAndKeepsColor() {
        val color = 0xFFAA3311.toInt()
        val element = NoteDocument.brush(samples, color, 4f)
        val displayList = NativeCore.compose(element.raw)!!
        val commands = displayList.getJSONArray("commands")
        var found = false
        for (index in 0 until commands.length()) {
            val command = commands.optJSONObject(index) ?: continue
            val value = command.optJSONArray("color") ?: continue
            if (value.length() == 4) {
                val alpha = value.optDouble(3, 0.0)
                if (alpha > 0.99) found = true
            }
        }
        assertTrue("The display list must carry an opaque stroke color", found)

        // The Android color to JSON helper must stay consistent with the input.
        val json = JSONObject().put("stroke_color", org.rnote.android.model.colorJson(color))
        assertEquals(0xAA / 255.0, json.getJSONObject("stroke_color").getDouble("r"), 0.01)
    }

    @Test
    fun shaperBuildersProducePreviewAndStrokes() {
        val style = JSONObject().put(
            "smooth",
            JSONObject()
                .put("stroke_width", 2.0)
                .put("stroke_color", org.rnote.android.model.colorJson(0xFF1B1B1F.toInt()))
                .put("fill_color", JSONObject.NULL)
                .put("pressure_curve", "const")
                .put("line_style", "solid")
                .put("line_cap", "straight"),
        )
        fun run(kind: String, events: List<JSONObject>): JSONObject {
            val array = JSONArray()
            events.forEach(array::put)
            val result = NativeCore.buildShape(
                JSONObject().put("kind", kind).put("style", style).put("zoom", 1.0)
                    .put("constraints", JSONObject()).put("events", array),
            )
            assertNotNull("$kind returned no result", result)
            assertEquals("$kind failed: $result", null, result!!.opt("error"))
            return result
        }
        fun drag(events: MutableList<JSONObject>, x: Float, y: Float) {
            events.add(event(x, y, "down"))
            events.add(event(x, y, "up"))
        }
        fun drags(count: Int, vararg points: Pair<Float, Float>): MutableList<JSONObject> {
            val events = mutableListOf(event(100f, 100f, "down"))
            repeat(count) { index ->
                val (x, y) = points[index]
                drag(events, x, y)
            }
            return events
        }

        // Every kind previews after the first press.
        for (kind in listOf(
            "line", "arrow", "rect", "ellipse", "foci_ellipse", "grid", "coords_2d",
            "coords_3d", "quadrant", "quadbez", "cubbez", "polyline", "polygon",
        )) {
            val preview = run(kind, listOf(event(100f, 100f, "down")))
            assertFalse("$kind must not be finished after one press", preview.optBoolean("finished"))
            assertTrue("$kind preview has no commands", preview.getJSONArray("commands").length() > 0)
        }

        // One drag finishes these; some emit more than one stroke.
        for ((kind, strokes) in listOf(
            "line" to 1, "arrow" to 1, "rect" to 1, "ellipse" to 1,
            "coords_2d" to 4, "quadrant" to 2, "coords_3d" to 6,
        )) {
            val result = run(kind, drags(1, 220f to 180f))
            assertTrue("$kind must finish on up", result.optBoolean("finished"))
            assertEquals("$kind stroke count", strokes, result.getJSONArray("strokes").length())
        }

        // Two drags.
        for (kind in listOf("quadbez", "grid")) {
            val result = run(kind, drags(2, 180f to 120f, 240f to 200f))
            assertTrue("$kind must finish after two drags", result.optBoolean("finished"))
            assertTrue("$kind produced no stroke", result.getJSONArray("strokes").length() > 0)
        }

        // Three drags.
        for (kind in listOf("cubbez", "foci_ellipse")) {
            val result = run(kind, drags(3, 160f to 90f, 220f to 210f, 280f to 120f))
            assertTrue("$kind must finish after three drags", result.optBoolean("finished"))
            assertTrue("$kind produced no stroke", result.getJSONArray("strokes").length() > 0)
        }

        // Polylines and polygons need the Return key event.
        for (kind in listOf("polyline", "polygon")) {
            val events = drags(2, 220f to 100f, 220f to 240f)
            assertFalse(
                "$kind must wait for the finish event",
                run(kind, events).optBoolean("finished"),
            )
            events.add(event(220f, 240f, "finish"))
            val closed = run(kind, events)
            assertTrue("$kind must finish on Return", closed.optBoolean("finished"))
            assertEquals("$kind stroke count", 1, closed.getJSONArray("strokes").length())
        }
    }

    @Test
    fun polygonWaitsForTheFinishEvent() {
        val style = JSONObject().put(
            "smooth",
            JSONObject().put("stroke_width", 2.0)
                .put("stroke_color", org.rnote.android.model.colorJson(0xFF1B1B1F.toInt()))
                .put("fill_color", JSONObject.NULL)
                .put("pressure_curve", "const")
                .put("line_style", "solid")
                .put("line_cap", "straight"),
        )
        val events = JSONArray()
            .put(event(0f, 0f, "down"))
            .put(event(100f, 0f, "down"))
            .put(event(100f, 100f, "down"))
            .put(event(100f, 100f, "up"))
        val open = NativeCore.buildShape(
            JSONObject().put("kind", "polygon").put("style", style).put("zoom", 1.0)
                .put("constraints", JSONObject()).put("events", events),
        )!!
        assertEquals("A polygon needs the Return key event", false, open.optBoolean("finished"))

        events.put(event(100f, 100f, "finish"))
        val closed = NativeCore.buildShape(
            JSONObject().put("kind", "polygon").put("style", style).put("zoom", 1.0)
                .put("constraints", JSONObject()).put("events", events),
        )!!
        assertEquals(true, closed.optBoolean("finished"))
        assertTrue(closed.getJSONArray("strokes").length() > 0)
    }

    private fun event(x: Float, y: Float, phase: String): JSONObject = JSONObject()
        .put("phase", phase)
        .put("pos", JSONArray().put(x.toDouble()).put(y.toDouble()))
        .put("pressure", 1.0)

    @Test
    fun transformMovesStrokesAndKeepsTheExactSeed() {
        val seed = "12126857806287394736"
        val raw = """{"brushstroke":{"path":{"start":{"pos":[0,0],"pressure":0.5},""" +
            """"segments":[{"lineto":{"end":{"pos":[10,0],"pressure":0.5}}}]},""" +
            """"style":{"rough":{"stroke_width":4.0,"seed":$seed}}}}"""
        val ops = JSONArray().put(
            JSONObject().put("type", "translate").put("dx", 100.0).put("dy", 50.0),
        )
        val transformed = NativeCore.transform(raw, ops)
        assertNotNull("The transform failed", transformed)
        val value = JSONObject(transformed!!)
        assertEquals(
            100.0,
            value.getJSONObject("brushstroke").getJSONObject("path")
                .getJSONObject("start").getJSONArray("pos").getDouble(0),
            0.001,
        )
        assertTrue("The u64 seed must stay exact", transformed.contains(seed))
    }

    @Test
    fun transformScalesShapesThroughTheirAffine() {
        val shape = """{"shapestroke":{"shape":{"rect":{"cuboid":{"half_extents":[10,5]},""" +
            """"affine":[1,0,0,1,0,0]}},"style":{"smooth":{"stroke_width":2}}}}"""
        val ops = JSONArray().put(
            JSONObject().put("type", "scale").put("sx", 2.0).put("sy", 2.0)
                .put("center", JSONArray().put(0.0).put(0.0)),
        )
        val transformed = NativeCore.transform(shape, ops)
        assertNotNull(transformed)
        val affine = JSONObject(transformed!!).getJSONObject("shapestroke")
            .getJSONObject("shape").getJSONObject("rect").getJSONArray("affine")
        assertEquals(2.0, affine.getDouble(0), 0.001)
        assertEquals(2.0, affine.getDouble(3), 0.001)
    }

    @Test
    fun svgRasterizesAndReportsItsSize() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"50\">" +
            "<rect width=\"100\" height=\"50\" fill=\"#ff0000\"/></svg>"
        val size = NativeCore.svgSize(svg)
        assertNotNull("The SVG size failed", size)
        assertEquals(100f, size!![0], 0.01f)
        assertEquals(50f, size[1], 0.01f)

        val png = NativeCore.svgPng(svg, 256)
        assertNotNull("The SVG rasterization failed", png)
        assertEquals(0x89.toByte(), png!![0])
        assertEquals('P'.code.toByte(), png[1])
        assertEquals('N'.code.toByte(), png[2])
        assertEquals('G'.code.toByte(), png[3])
    }

    @Test
    fun textLayoutShapesLinesAndClusters() {
        val request = JSONObject()
            .put("text", "Hello world")
            .put("fontSize", 32.0)
            .put("maxWidth", 400.0)
        val layout = NativeCore.textLayout(request)
        assertNotNull("Text layout failed", layout)
        val lines = layout!!.getJSONArray("lines")
        assertEquals(1, lines.length())
        val clusters = lines.getJSONObject(0).getJSONArray("clusters")
        assertTrue("No shaped clusters", clusters.length() > 0)
        assertTrue(layout.getDouble("width") > 0.0)
        assertTrue(
            clusters.getJSONObject(clusters.length() - 1).getDouble("x")
                > clusters.getJSONObject(0).getDouble("x"),
        )

        val narrow = JSONObject()
            .put("text", "one two three four five six seven")
            .put("fontSize", 32.0)
            .put("maxWidth", 100.0)
        val wrapped = NativeCore.textLayout(narrow)
        assertNotNull(wrapped)
        assertTrue(wrapped!!.getJSONArray("lines").length() > 1)
    }

    @Test
    fun svgPathsBecomeVectorCommands() {
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"50\">" +
            "<rect width=\"100\" height=\"50\" fill=\"#ff0000\"/></svg>"
        val paths = NativeCore.svgPaths(svg)
        assertNotNull("The SVG path conversion failed", paths)
        assertEquals(false, paths!!.optBoolean("fallback", true))
        val commands = paths.getJSONArray("commands")
        assertTrue(commands.length() > 0)
        val fill = commands.getJSONObject(0).getJSONArray("fill")
        assertEquals(1.0, fill.getDouble(0), 0.01)

        val gradient = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\">" +
            "<defs><linearGradient id=\"g\"><stop offset=\"0\" stop-color=\"#ff0000\"/>" +
            "<stop offset=\"1\" stop-color=\"#0000ff\"/></linearGradient></defs>" +
            "<rect width=\"10\" height=\"10\" fill=\"url(#g)\"/></svg>"
        val gradientPaths = NativeCore.svgPaths(gradient)!!
        assertEquals("Gradients stay vector", false, gradientPaths.optBoolean("fallback", true))
        val gradientFill = gradientPaths.getJSONArray("commands").getJSONObject(0)
            .getJSONObject("fill")
        assertEquals("linear", gradientFill.getString("type"))
        assertEquals(2, gradientFill.getJSONArray("stops").length())
    }

    @Test
    fun sharedNativeObjectsAreFreedWithoutCrash() {
        repeat(200) {
            val element = NoteDocument.brush(samples, 0xFF000000.toInt(), 2f)
            NativeCore.compose(element.raw)
            NativeCore.buildPath(JSONArray().put(JSONArray().put(1.0).put(2.0)), 2)
        }
        // Reaching this point means no double free or leak crash occurred.
        assertTrue(NativeCore.isAvailable())
    }
}
