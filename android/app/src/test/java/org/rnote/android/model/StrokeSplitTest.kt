package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors the upstream `split_colliding_strokes` behavior. */
class StrokeSplitTest {
    private fun element(x: Float, y: Float, pressure: Float = 0.5f): JSONObject = JSONObject()
        .put("pos", JSONArray().put(x.toDouble()).put(y.toDouble()))
        .put("pressure", pressure.toDouble())

    private fun lineStroke(xs: List<Float>, width: Float = 2f): JSONObject {
        val segments = JSONArray()
        xs.drop(1).forEach { x ->
            segments.put(JSONObject().put("lineto", JSONObject().put("end", element(x, 0f))))
        }
        val style = JSONObject()
            .put("stroke_width", width.toDouble())
            .put("stroke_color", colorJson(0xFF112233.toInt()))
        return JSONObject().put(
            "brushstroke",
            JSONObject()
                .put(
                    "path",
                    JSONObject().put("start", element(xs.first(), 0f)).put("segments", segments),
                )
                .put("style", JSONObject().put("smooth", style)),
        )
    }

    private fun pathOf(raw: JSONObject): JSONObject =
        raw.getJSONObject("brushstroke").getJSONObject("path")

    private fun segmentCount(raw: JSONObject): Int = pathOf(raw).getJSONArray("segments").length()

    private fun startX(raw: JSONObject): Double =
        pathOf(raw).getJSONObject("start").getJSONArray("pos").getDouble(0)

    @Test
    fun splitsTheStrokeWhereTheEraserCoversIt() {
        val raw = lineStroke(listOf(0f, 25f, 50f, 75f, 100f, 125f))
        val result = StrokeSplit.split(raw, Bounds(44f, -6f, 56f, 6f), 2f)
        assertNotNull("The covered stroke must split", result)

        // Segments 1 and 2 are covered: the original keeps segment 0 only.
        assertNotNull(result!!.leading)
        assertEquals(1, segmentCount(result.leading!!))
        assertEquals(0.0, startX(result.leading!!), 0.001)

        // One piece remains, starting at the end of the last covered segment.
        assertEquals(1, result.pieces.size)
        assertEquals(75.0, startX(result.pieces[0]), 0.001)
        assertEquals(2, segmentCount(result.pieces[0]))

        // Style and pressure data survive the split.
        val style = result.pieces[0].getJSONObject("brushstroke")
            .getJSONObject("style").getJSONObject("smooth")
        assertEquals(2.0, style.getDouble("stroke_width"), 0.001)
        assertEquals(0x11 / 255.0, style.getJSONObject("stroke_color").getDouble("r"), 0.01)
    }

    @Test
    fun missesLeaveTheStrokeAlone() {
        val raw = lineStroke(listOf(0f, 25f, 50f, 75f, 100f, 125f))
        assertNull(StrokeSplit.split(raw, Bounds(300f, 300f, 320f, 320f), 2f))
    }

    @Test
    fun erasingTheStartKeepsTheRest() {
        val raw = lineStroke(listOf(0f, 25f, 50f, 75f, 100f, 125f))
        val result = StrokeSplit.split(raw, Bounds(-6f, -6f, 6f, 6f), 2f)!!
        assertNull("Nothing stays before the first covered segment", result.leading)
        assertEquals(1, result.pieces.size)
        assertEquals(25.0, startX(result.pieces[0]), 0.001)
    }

    @Test
    fun aSingleSegmentStrokeIsRemovedInsteadOfSplit() {
        // Upstream needs at least one segment before the split point.
        val raw = lineStroke(listOf(0f, 100f))
        val result = StrokeSplit.split(raw, Bounds(44f, -6f, 56f, 6f), 2f)!!
        assertNull(result.leading)
        assertTrue("A one-segment stroke cannot be split", result.pieces.isEmpty())
    }

    @Test
    fun splitsCurvedSegments() {
        val segments = JSONArray()
        segments.put(
            JSONObject().put(
                "quadbezto",
                JSONObject()
                    .put("cp", element(25f, 40f))
                    .put("end", element(50f, 0f)),
            ),
        )
        segments.put(JSONObject().put("lineto", JSONObject().put("end", element(75f, 0f))))
        segments.put(JSONObject().put("lineto", JSONObject().put("end", element(100f, 0f))))
        val raw = JSONObject().put(
            "brushstroke",
            JSONObject()
                .put(
                    "path",
                    JSONObject().put("start", element(0f, 0f)).put("segments", segments),
                )
                .put(
                    "style",
                    JSONObject().put(
                        "smooth",
                        JSONObject().put("stroke_width", 2.0),
                    ),
                ),
        )

        // The curve passes through (25, 20); the eraser covers that part only.
        val result = StrokeSplit.split(raw, Bounds(20f, 15f, 30f, 25f), 2f)
        assertNotNull("The curve must be hit", result)
        assertNull(result!!.leading)
        assertEquals(1, result.pieces.size)
        assertEquals(50.0, startX(result.pieces[0]), 0.001)
    }
}
