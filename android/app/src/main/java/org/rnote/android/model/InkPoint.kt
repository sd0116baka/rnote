package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject

/** A captured pointer sample in document coordinates. */
data class InkPoint(val x: Float, val y: Float, val pressure: Float, val time: Double = 0.0) {
    fun toJson(): JSONObject = JSONObject()
        .put("pos", JSONArray().put(x.toDouble()).put(y.toDouble()))
        .put("pressure", pressure.toDouble())
}

/** Axis-aligned rectangle in document units. */
data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    fun expanded(amount: Float): Bounds =
        Bounds(minX - amount, minY - amount, maxX + amount, maxY + amount)

    fun contains(x: Float, y: Float): Boolean = x in minX..maxX && y in minY..maxY
    fun intersects(other: Bounds): Boolean =
        minX <= other.maxX && other.minX <= maxX && minY <= other.maxY && other.minY <= maxY

    fun union(other: Bounds): Bounds = Bounds(
        minOf(minX, other.minX),
        minOf(minY, other.minY),
        maxOf(maxX, other.maxX),
        maxOf(maxY, other.maxY),
    )

    companion object {
        fun ofPoints(points: List<InkPoint>): Bounds = Bounds(
            points.minOf { it.x },
            points.minOf { it.y },
            points.maxOf { it.x },
            points.maxOf { it.y },
        )
    }
}

fun rgba(json: JSONObject?, fallback: Int? = null): Int? {
    if (json == null) return fallback
    fun channel(name: String, default: Double): Double =
        json.optDouble(name, default).coerceIn(0.0, 1.0)
    val a = channel("a", 1.0)
    val r = channel("r", 0.0)
    val g = channel("g", 0.0)
    val b = channel("b", 0.0)
    return (a * 255).toInt().shl(24) or
        (r * 255).toInt().shl(16) or
        (g * 255).toInt().shl(8) or
        (b * 255).toInt()
}

fun colorJson(color: Int): JSONObject = JSONObject()
    .put("r", (color shr 16 and 0xFF) / 255.0)
    .put("g", (color shr 8 and 0xFF) / 255.0)
    .put("b", (color and 0xFF) / 255.0)
    .put("a", (color ushr 24 and 0xFF) / 255.0)

/** Vertical stacking rank: document images, highlighter, then numbered user layers. */
fun layerRank(layer: Any): Int = when (layer) {
    "document" -> -3
    "image" -> -2
    "highlighter" -> -1
    is JSONObject -> layer.optInt("user_layer", 0)
    else -> 0
}
