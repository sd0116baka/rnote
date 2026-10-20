package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * Affine helpers for text strokes. Text keeps its geometry in the text stroke
 * `affine`, so translate, scale and rotate compose a new matrix.
 * Matrix order is `[a, b, c, d, e, f]` with `x' = a*x + c*y + e`.
 */
object TextTransform {
    val IDENTITY = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)

    fun affineOf(body: JSONObject): FloatArray {
        val values = body.optJSONArray("affine") ?: body.optJSONArray("transform")
            ?: return IDENTITY.copyOf()
        if (values.length() < 6) return IDENTITY.copyOf()
        return FloatArray(6) { values.optDouble(it, IDENTITY[it].toDouble()).toFloat() }
    }

    /** Applies ops in order and returns the new stroke value. */
    fun apply(raw: JSONObject, ops: JSONArray): JSONObject? {
        val body = raw.optJSONObject("textstroke") ?: return null
        var affine = affineOf(body)
        for (index in 0 until ops.length()) {
            val op = ops.optJSONObject(index) ?: continue
            affine = when (op.optString("type")) {
                "translate" -> compose(
                    translate(op.optDouble("dx", 0.0).toFloat(), op.optDouble("dy", 0.0).toFloat()),
                    affine,
                )
                "scale" -> compose(
                    scale(
                        op.optDouble("sx", 1.0).toFloat(),
                        op.optDouble("sy", 1.0).toFloat(),
                        center(op),
                    ),
                    affine,
                )
                "rotate" -> compose(
                    rotate(op.optDouble("angle", 0.0).toFloat(), center(op)),
                    affine,
                )
                else -> affine
            }
        }
        val copy = JSONObject(raw.toString())
        val copyBody = copy.getJSONObject("textstroke")
        copyBody.put("affine", affineJson(affine))
        return copy
    }

    fun compose(left: FloatArray, right: FloatArray): FloatArray = floatArrayOf(
        left[0] * right[0] + left[2] * right[1],
        left[1] * right[0] + left[3] * right[1],
        left[0] * right[2] + left[2] * right[3],
        left[1] * right[2] + left[3] * right[3],
        left[0] * right[4] + left[2] * right[5] + left[4],
        left[1] * right[4] + left[3] * right[5] + left[5],
    )

    fun translate(dx: Float, dy: Float): FloatArray = floatArrayOf(1f, 0f, 0f, 1f, dx, dy)

    fun scale(sx: Float, sy: Float, center: FloatArray): FloatArray = floatArrayOf(
        sx,
        0f,
        0f,
        sy,
        center[0] - sx * center[0],
        center[1] - sy * center[1],
    )

    fun rotate(angle: Float, center: FloatArray): FloatArray {
        val cosine = cos(angle)
        val sine = sin(angle)
        return floatArrayOf(
            cosine,
            sine,
            -sine,
            cosine,
            center[0] - cosine * center[0] + sine * center[1],
            center[1] - sine * center[0] - cosine * center[1],
        )
    }

    fun center(op: JSONObject): FloatArray {
        val values = op.optJSONArray("center")
        if (values == null || values.length() < 2) return floatArrayOf(0f, 0f)
        return floatArrayOf(
            values.optDouble(0, 0.0).toFloat(),
            values.optDouble(1, 0.0).toFloat(),
        )
    }

    fun affineJson(affine: FloatArray): JSONArray = JSONArray().apply {
        for (value in affine) put(value.toDouble())
    }

    fun applyPoint(affine: FloatArray, x: Float, y: Float): FloatArray = floatArrayOf(
        affine[0] * x + affine[2] * y + affine[4],
        affine[1] * x + affine[3] * y + affine[5],
    )
}
