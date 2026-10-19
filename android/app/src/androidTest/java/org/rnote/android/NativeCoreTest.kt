package org.rnote.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
