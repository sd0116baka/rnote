package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class DocumentTest {
    private fun samples(points: List<Pair<Float, Float>>): List<InkPoint> =
        points.mapIndexed { index, (x, y) ->
            InkPoint(x, y, 0.2f + index * 0.1f, index * 0.01)
        }

    private fun fixtureDirectory(): File {
        var directory = File(System.getProperty("user.dir")).absoluteFile
        repeat(6) {
            val candidate = File(directory, "ios/Fixtures")
            if (candidate.isDirectory) return candidate
            directory = directory.parentFile ?: return@repeat
        }
        throw AssertionError("Could not locate ios/Fixtures from ${System.getProperty("user.dir")}")
    }

    @Test
    fun newDocumentHasUpstreamDefaults() {
        val document = NoteDocument()
        assertEquals(0, document.elements.size)
        assertEquals("infinite", document.config.optString("layout"))
        assertEquals(794.0, document.config.getJSONObject("format").optDouble("width"), 0.001)
        assertFalse(document.canUndo)
        assertFalse(document.canRedo)
    }

    @Test
    fun addingStrokeCreatesUndoableElement() {
        val document = NoteDocument()
        val element = NoteDocument.brush(samples(listOf(0f to 0f, 10f to 10f, 20f to 5f)), 0xFF112233.toInt(), 4f)
        document.add(element)
        assertEquals(1, document.elements.size)
        assertEquals("brushstroke", document.elements[0].kind)
        assertTrue(document.canUndo)

        assertTrue(document.undo())
        assertEquals(0, document.elements.size)
        assertTrue(document.canRedo)

        assertTrue(document.redo())
        assertEquals(1, document.elements.size)
        assertEquals("brushstroke", document.elements[0].kind)
    }

    @Test
    fun encodeDecodeRoundTripKeepsStrokes() {
        val document = NoteDocument()
        document.title = "Round trip"
        document.add(NoteDocument.brush(samples(listOf(1f to 2f, 30f to 40f)), 0xFFAA0000.toInt(), 8f))
        document.add(NoteDocument.brush(samples(listOf(5f to 5f, 60f to 10f)), 0xFF0000AA.toInt(), 2f, marker = true))
        val encoded = document.encode()

        val reloaded = NoteDocument()
        reloaded.decode(encoded)
        assertEquals(2, reloaded.elements.size)
        assertEquals("Round trip", reloaded.title)
        assertEquals("brushstroke", reloaded.elements[0].kind)
        assertEquals("highlighter", reloaded.elements[1].layer)
        assertEquals(2f, reloaded.elements[1].strokeWidth, 0.001f)
        // The saved file is a 0.15.0 gzip JSON wrapper.
        val wrapper = JSONObject(String(RnoteFile.decompress(encoded), Charsets.UTF_8))
        assertEquals("0.15.0", wrapper.getString("version"))
        assertTrue(wrapper.getJSONObject("data").has("engine_snapshot"))
    }

    @Test
    fun largeIntegerValuesSurviveASaveRoundTrip() {
        // Upstream stores brush seeds as u64. Values above Long.MAX_VALUE must
        // stay integers, or the desktop app rejects the file.
        val seed = "12126857806287394736"
        val json = """{"version":"0.15.0","data":{"engine_snapshot":{""" +
            """"document":{"x":0,"y":0,"width":794,"height":1123,"config":{"layout":"infinite"}},""" +
            """"camera":{"offset":[0,0],"size":[1000,800],"zoom":1},""" +
            """"stroke_components":[{"value":null,"version":0},{"value":{"brushstroke":{"path":{"start":{"pos":[0,0],"pressure":0.5},"segments":[{"lineto":{"end":{"pos":[10,10],"pressure":0.5}}}]},"style":{"rough":{"stroke_width":4.0,"seed":$seed}}}},"version":1}],""" +
            """"chrono_components":[{"value":null,"version":0},{"value":{"t":1,"layer":{"user_layer":0}},"version":1}],""" +
            """"chrono_counter":2}}}"""

        val document = NoteDocument()
        document.decode(org.rnote.android.model.RnoteFile.compress(json.toByteArray()))
        assertEquals(1, document.elements.size)

        val saved = String(org.rnote.android.model.RnoteFile.decompress(document.encode()))
        assertTrue("The u64 seed must stay an integer: $saved", saved.contains(seed))
        assertFalse("No floating point form is allowed", saved.contains("E19"))
    }

    @Test
    fun oldFixturesKeepTheirLargeSeedsWhenResaved() {
        val directory = fixtureDirectory()
        val names = listOf(
            "v0-5-13-test.rnote",
            "v0-6-0-test.rnote",
            "v0-9-0-test.rnote",
            "v0-14-2-test.rnote",
            "v0-15-0-test.rnote",
        )
        for (name in names) {
            val document = NoteDocument()
            document.load(File(directory, name))
            assertTrue("$name has no elements", document.elements.isNotEmpty())
            val saved = String(org.rnote.android.model.RnoteFile.decompress(document.encode()))
            assertTrue(
                "$name lost its u64 seed: ${saved.take(200)}",
                saved.contains("12126857806287394736"),
            )
            assertFalse("$name wrote a float seed", saved.contains("e+19") || saved.contains("E19"))
        }
    }

    @Test
    fun oldPenPathSegmentsAreUpgraded() {
        val document = NoteDocument()
        document.load(File(fixtureDirectory(), "v0-5-13-test.rnote"))
        val saved = String(org.rnote.android.model.RnoteFile.decompress(document.encode()))
        assertTrue("Old path segments must become lineto", saved.contains("\"lineto\""))
        assertFalse("The old line key must be gone", saved.contains("\"line\":{"))
        assertTrue("The transform matrix must become affine", saved.contains("\"affine\""))
    }

    @Test
    fun officialFixtureKeepsItsLargeSeedLiteral() {
        val directory = fixtureDirectory()
        val file = File(directory, "v0-15-0-test.rnote")
        val document = NoteDocument()
        document.load(file)
        val saved = String(org.rnote.android.model.RnoteFile.decompress(document.encode()))
        assertTrue(
            "The fixture seed must survive a re-save",
            saved.contains("12126857806287394736"),
        )
    }

    @Test
    fun savesTitleForBothApps() {
        val document = NoteDocument()
        document.title = "Shared title"
        val bytes = document.encode()

        val wrapper = JSONObject(String(org.rnote.android.model.RnoteFile.decompress(bytes)))
        val snapshot = wrapper.getJSONObject("data").getJSONObject("engine_snapshot")
        assertEquals("Shared title", snapshot.getString("android_title"))
        assertEquals("Shared title", snapshot.getString("ipad_title"))

        val reopened = NoteDocument()
        reopened.decode(bytes)
        assertEquals("Shared title", reopened.title)

        // An iPad file carries only "ipad_title"; Android still reads it.
        val ipadOnly = JSONObject(snapshot.toString())
        ipadOnly.remove("android_title")
        val ipadWrapper = JSONObject()
            .put("version", "0.15.0")
            .put("data", JSONObject().put("engine_snapshot", ipadOnly))
        val fromIpad = NoteDocument()
        fromIpad.decode(org.rnote.android.model.RnoteFile.compress(ipadWrapper.toString().toByteArray()))
        assertEquals("Shared title", fromIpad.title)
    }

    @Test
    fun savedFileReloadsAndStaysEditable() {
        val directory = createTempDir()
        try {
            val file = File(directory, "doc.rnote")
            val document = NoteDocument()
            document.add(NoteDocument.brush(samples(listOf(0f to 0f, 50f to 50f)), 0xFF010203.toInt(), 4f))
            document.save(file)
            assertFalse(document.dirty)

            val reopened = NoteDocument()
            reopened.load(file)
            assertEquals(1, reopened.elements.size)
            assertTrue(reopened.canUndo.not())
            reopened.add(NoteDocument.brush(samples(listOf(10f to 10f, 20f to 20f)), 0xFF040506.toInt(), 4f))
            assertEquals(2, reopened.elements.size)
            assertTrue(reopened.undo())
            assertEquals(1, reopened.elements.size)
            reopened.save(file)
            assertTrue(file.length() > 0)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unknownObjectsArePreservedNotDropped() {
        val wrapper = JSONObject().put("version", "0.15.0").put(
            "data",
            JSONObject().put(
                "engine_snapshot",
                JSONObject()
                    .put("document", JSONObject().put("config", JSONObject().put("layout", "infinite")))
                    .put(
                        "stroke_components",
                        JSONArray()
                            .put(JSONObject().put("value", JSONObject.NULL).put("version", 0))
                            .put(
                                JSONObject().put(
                                    "value",
                                    JSONObject().put(
                                        "unknownstroke",
                                        JSONObject().put("some_future_field", 42)
                                            .put("geometry", JSONArray().put(1).put(2)),
                                    ),
                                ).put("version", 1),
                            ),
                    )
                    .put(
                        "chrono_components",
                        JSONArray()
                            .put(JSONObject().put("value", JSONObject.NULL).put("version", 0))
                            .put(
                                JSONObject().put(
                                    "value",
                                    JSONObject().put("t", 1).put("layer", JSONObject().put("user_layer", 0)),
                                ).put("version", 1),
                            ),
                    )
                    .put("chrono_counter", 2),
            ),
        )
        val document = NoteDocument()
        document.decode(RnoteFile.compress(wrapper.toString().toByteArray()))
        assertEquals(1, document.elements.size)
        assertEquals("unknownstroke", document.elements[0].kind)
        assertFalse(document.elements[0].supported)

        val reloaded = NoteDocument()
        reloaded.decode(document.encode())
        assertEquals(1, reloaded.elements.size)
        assertEquals("unknownstroke", reloaded.elements[0].kind)
        assertEquals(
            42,
            reloaded.elements[0].raw.getJSONObject("unknownstroke").getInt("some_future_field"),
        )
    }

    @Test
    fun rejectsUnsupportedVersions() {
        val wrapper = JSONObject().put("version", "0.4.0").put("data", JSONObject())
        val document = NoteDocument()
        assertThrows(RnoteError::class.java) {
            document.decode(RnoteFile.compress(wrapper.toString().toByteArray()))
        }
        val newer = JSONObject().put("version", "0.16.0").put("data", JSONObject())
        assertThrows(RnoteError::class.java) {
            document.decode(RnoteFile.compress(newer.toString().toByteArray()))
        }
    }

    @Test
    fun readsOfficialFixturesAndKeepsObjectCounts() {
        val directory = fixtureDirectory()
        val files = directory.listFiles { file -> file.extension == "rnote" }?.sortedBy { it.name }
            ?: emptyList()
        assertTrue("No .rnote fixtures found", files.isNotEmpty())
        for (file in files) {
            val document = NoteDocument()
            document.load(file)
            val count = document.elements.size
            assertTrue("${file.name} has no elements", count > 0)
            assertTrue("${file.name} should not be dirty after load", !document.dirty)
            assertFalse("${file.name} must start with empty history", document.canUndo)
            assertEquals("${file.name} keeps all objects after decode", count, document.elements.size)

            // Content stays editable after reading an official file.
            document.add(
                NoteDocument.brush(samples(listOf(10f to 10f, 30f to 30f)), 0xFF000000.toInt(), 2f),
            )
            assertEquals(count + 1, document.elements.size)
            assertTrue(document.undo())
            assertEquals(count, document.elements.size)

            val reloaded = NoteDocument()
            reloaded.decode(document.encode())
            assertEquals("${file.name} round-trips all objects", count, reloaded.elements.size)
        }
    }

    @Test
    fun upgradesPre15PenPathFormat() {
        // Pre-0.15 brush strokes stored a segment array instead of start/segments.
        val oldStroke = JSONObject().put(
            "brushstroke",
            JSONObject()
                .put(
                    "path",
                    JSONArray()
                        .put(
                            JSONObject().put(
                                "line",
                                JSONObject().put("start", JSONObject().put("pos", JSONArray().put(0).put(0)))
                                    .put("end", JSONObject().put("pos", JSONArray().put(10).put(0)).put("pressure", 0.5)),
                            ),
                        )
                        .put(
                            JSONObject().put(
                                "quadbez",
                                JSONObject().put("end", JSONObject().put("pos", JSONArray().put(20).put(10)))
                                    .put("cp", JSONObject().put("pos", JSONArray().put(15).put(0))),
                            ),
                        ),
                )
                .put("style", JSONObject().put("smooth", JSONObject().put("stroke_width", 3))),
        )
        val wrapper = JSONObject().put("version", "0.5.13").put(
            "data",
            JSONObject().put(
                "engine_snapshot",
                JSONObject().put("document", JSONObject().put("format", JSONObject().put("width", 800)))
                    .put(
                        "stroke_components",
                        JSONArray()
                            .put(JSONObject().put("value", JSONObject.NULL).put("version", 0))
                            .put(JSONObject().put("value", oldStroke).put("version", 1)),
                    )
                    .put("chrono_components", JSONArray().put(JSONObject().put("value", JSONObject.NULL)))
                    .put("chrono_counter", 2),
            ),
        )
        val document = NoteDocument()
        document.decode(RnoteFile.compress(wrapper.toString().toByteArray()))
        assertEquals(1, document.elements.size)
        val element = document.elements[0]
        assertEquals("brushstroke", element.kind)
        assertTrue("upgraded path should yield ink samples", element.ink.size > 4)
        assertTrue(hypot(element.ink.last().x - 20f, element.ink.last().y - 10f) < 1f)
        // The document config was restructured for pre-0.13 files.
        assertEquals("infinite", document.config.optString("layout"))
    }
}
