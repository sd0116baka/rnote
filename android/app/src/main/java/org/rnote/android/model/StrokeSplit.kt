package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Splits a brush stroke where an eraser rectangle covers it. This mirrors the
 * upstream desktop `StrokeStore::split_colliding_strokes`:
 *
 * - a segment is hit when its loosened hitbox intersects the eraser rectangle,
 * - the original stroke keeps the segments before the first hit,
 * - each slice between two hits becomes a new stroke, starting at the end of
 *   the first segment of the slice, and is dropped when it has no extra segment,
 * - the last slice runs to the end of the path.
 *
 * The upstream code measures curve hitboxes from the stroked outline perimeter.
 * This port doubles the flattened curve length instead, which keeps the hitbox
 * count and the split points close without stroking the outline.
 */
object StrokeSplit {
    /** Result of one split attempt. [leading] is null when nothing stays. */
    class SplitResult(val leading: JSONObject?, val pieces: List<JSONObject>)

    private const val MAX_HITBOX_DIAGONAL = 15.0
    private const val MAX_SUBSEGMENT_ELEMENTS = 5
    private const val CURVE_SAMPLES = 16

    fun split(raw: JSONObject, eraser: Bounds, strokeWidth: Float): SplitResult? {
        val body = raw.optJSONObject("brushstroke") ?: return null
        val path = body.optJSONObject("path") ?: return null
        val start = path.optJSONObject("start") ?: return null
        val segments = path.optJSONArray("segments") ?: return null
        if (segments.length() == 0) return null

        val segmentList = (0 until segments.length()).mapNotNull { segments.optJSONObject(it) }
        if (segmentList.size != segments.length()) return null

        val hits = hitSegmentIndices(segmentList, start, eraser, strokeWidth)
        if (hits.isEmpty()) return null

        val firstHit = hits.first()
        val leading = if (firstHit > 0) {
            brushStroke(body, start, segmentList.subList(0, firstHit))
        } else {
            null
        }

        val pieces = mutableListOf<JSONObject>()
        var previous = firstHit
        for (index in 1 until hits.size) {
            val hit = hits[index]
            addPiece(body, segmentList, previous, hit, pieces)
            previous = hit
        }
        addPiece(body, segmentList, previous, segmentList.size, pieces)
        return SplitResult(leading, pieces)
    }

    /** Mirrors `PenPath::hittest` for a stroke with at least one segment. */
    private fun hitSegmentIndices(
        segments: List<JSONObject>,
        start: JSONObject,
        eraser: Bounds,
        strokeWidth: Float,
    ): List<Int> {
        val loosened = max(strokeWidth, 0f) / 2f
        val hits = mutableListOf<Int>()
        var previous = start
        for ((index, segment) in segments.withIndex()) {
            val end = segment.optJSONObject(segment.keys().asSequence().firstOrNull() ?: "")
                ?.optJSONObject("end") ?: return hits
            val hitboxes = hitboxes(previous, segment, end)
            if (hitboxes.any { it.expanded(loosened).intersects(eraser) }) hits.add(index)
            previous = end
        }
        return hits
    }

    private fun hitboxes(previous: JSONObject, segment: JSONObject, end: JSONObject): List<Bounds> {
        val key = segment.keys().asSequence().firstOrNull() ?: return emptyList()
        val body = segment.optJSONObject(key) ?: return emptyList()
        val start = position(previous) ?: return emptyList()
        val finish = position(end) ?: return emptyList()
        return when (key) {
            "lineto" -> lineHitboxes(start, finish)
            "quadbezto" -> {
                val control = position(body.optJSONObject("cp")) ?: return emptyList()
                curveHitboxes(start, control, null, finish)
            }
            "cubbezto" -> {
                val control1 = position(body.optJSONObject("cp1")) ?: return emptyList()
                val control2 = position(body.optJSONObject("cp2")) ?: return emptyList()
                curveHitboxes(start, control1, control2, finish)
            }
            else -> emptyList()
        }
    }

    private fun lineHitboxes(start: FloatArray, end: FloatArray): List<Bounds> {
        val length = hypot((end[0] - start[0]).toDouble(), (end[1] - start[1]).toDouble())
        val count = subsegmentCount(length)
        return (0 until count).map { index ->
            val from = lerp(start, end, index.toDouble() / count)
            val to = lerp(start, end, (index + 1).toDouble() / count)
            Bounds(min(from[0], to[0]), min(from[1], to[1]), max(from[0], to[0]), max(from[1], to[1]))
        }
    }

    private fun curveHitboxes(
        start: FloatArray,
        control1: FloatArray,
        control2: FloatArray?,
        end: FloatArray,
    ): List<Bounds> {
        // Upstream measures the stroked outline perimeter. Twice the flattened
        // curve length is a close, cheap stand-in for it.
        var length = 0.0
        var previous = curvePoint(start, control1, control2, end, 0.0)
        for (index in 1..CURVE_SAMPLES) {
            val next = curvePoint(start, control1, control2, end, index.toDouble() / CURVE_SAMPLES)
            length += hypot((next[0] - previous[0]).toDouble(), (next[1] - previous[1]).toDouble())
            previous = next
        }
        val count = subsegmentCount(length * 2.0)
        return (0 until count).map { index ->
            val from = curvePoint(start, control1, control2, end, index.toDouble() / count)
            val to = curvePoint(start, control1, control2, end, (index + 1).toDouble() / count)
            Bounds(min(from[0], to[0]), min(from[1], to[1]), max(from[0], to[0]), max(from[1], to[1]))
        }
    }

    private fun curvePoint(
        start: FloatArray,
        control1: FloatArray,
        control2: FloatArray?,
        end: FloatArray,
        t: Double,
    ): FloatArray {
        val inverse = 1.0 - t
        return if (control2 == null) {
            floatArrayOf(
                (inverse * inverse * start[0] + 2 * inverse * t * control1[0] + t * t * end[0]).toFloat(),
                (inverse * inverse * start[1] + 2 * inverse * t * control1[1] + t * t * end[1]).toFloat(),
            )
        } else {
            floatArrayOf(
                (inverse * inverse * inverse * start[0] + 3 * inverse * inverse * t * control1[0] +
                    3 * inverse * t * t * control2[0] + t * t * t * end[0]).toFloat(),
                (inverse * inverse * inverse * start[1] + 3 * inverse * inverse * t * control1[1] +
                    3 * inverse * t * t * control2[1] + t * t * t * end[1]).toFloat(),
            )
        }
    }

    private fun addPiece(
        body: JSONObject,
        segments: List<JSONObject>,
        from: Int,
        until: Int,
        pieces: MutableList<JSONObject>,
    ) {
        if (until - from <= 1) return
        val slice = segments.subList(from, until)
        val startElement = endElement(slice[0]) ?: return
        pieces.add(brushStroke(body, startElement, slice.subList(1, slice.size)))
    }

    private fun brushStroke(
        body: JSONObject,
        start: JSONObject,
        segments: List<JSONObject>,
    ): JSONObject {
        val copy = JSONObject(body.toString())
        val path = JSONObject()
            .put("start", JSONObject(start.toString()))
            .put("segments", JSONArray(segments.map { JSONObject(it.toString()) }))
        copy.put("path", path)
        return JSONObject().put("brushstroke", copy)
    }

    private fun endElement(segment: JSONObject): JSONObject? {
        val key = segment.keys().asSequence().firstOrNull() ?: return null
        return segment.optJSONObject(key)?.optJSONObject("end")
    }

    private fun subsegmentCount(length: Double): Int {
        if (length < MAX_HITBOX_DIAGONAL * MAX_SUBSEGMENT_ELEMENTS) {
            return max(1, ceil(length / MAX_HITBOX_DIAGONAL).toInt())
        }
        return MAX_SUBSEGMENT_ELEMENTS
    }

    private fun position(element: JSONObject?): FloatArray? {
        val pos = element?.optJSONArray("pos") ?: return null
        if (pos.length() < 2) return null
        return floatArrayOf(pos.optDouble(0, 0.0).toFloat(), pos.optDouble(1, 0.0).toFloat())
    }

    private fun lerp(from: FloatArray, to: FloatArray, t: Double): FloatArray = floatArrayOf(
        (from[0] + (to[0] - from[0]) * t).toFloat(),
        (from[1] + (to[1] - from[1]) * t).toFloat(),
    )
}
