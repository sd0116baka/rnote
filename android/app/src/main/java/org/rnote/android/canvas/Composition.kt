package org.rnote.android.canvas

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.model.Bounds
import org.rnote.android.model.Element
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android port of the iPad display list. The native core returns platform
 * neutral Path commands; this class turns them into cached Android paths and
 * paints. Compose one instance per element revision.
 */
class Composition private constructor(
    val bounds: Bounds,
    private val commands: List<Command>,
) {
    private class Command(
        val path: Path,
        val paint: Paint,
        val matrix: Matrix,
    )

    fun draw(canvas: Canvas) {
        for (command in commands) {
            canvas.save()
            canvas.concat(command.matrix)
            canvas.drawPath(command.path, command.paint)
            canvas.restore()
        }
    }

    companion object {
        /** Composes an element through the native core, or null when unavailable. */
        fun compose(element: Element): Composition? = from(NativeCore.compose(element.payload()))

        fun from(result: JSONObject?): Composition? {
            if (result == null) return null
            val boundValues = result.optJSONArray("bounds") ?: return null
            if (boundValues.length() < 4) return null
            val bounds = Bounds(
                boundValues.optDouble(0, 0.0).toFloat(),
                boundValues.optDouble(1, 0.0).toFloat(),
                boundValues.optDouble(2, 0.0).toFloat(),
                boundValues.optDouble(3, 0.0).toFloat(),
            )
            val list = result.optJSONArray("commands") ?: return null
            val commands = ArrayList<Command>(list.length())
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val operation = item.optString("op")
                // The transform is applied per command, so save and restore are no-ops.
                if (operation != "stroke" && operation != "fill" && operation != "evenodd") continue
                val path = buildPath(item.optJSONArray("path"))
                if (operation == "evenodd") path.fillType = Path.FillType.EVEN_ODD
                commands.add(
                    Command(path, buildPaint(operation, item), buildMatrix(item.optJSONArray("transform"))),
                )
            }
            return Composition(bounds, commands)
        }

        /** Draws pressure-scaled round ink segments, used when composition is null. */
        fun drawInk(canvas: Canvas, element: Element) {
            if (element.ink.isEmpty()) return
            val color = element.strokeColor
            val alpha = (color ushr 24) and 0xFF
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = color or 0xFF000000.toInt()
            val layered = alpha < 0xFF
            if (layered) {
                val b = element.bounds.expanded(max(element.strokeWidth, 1f))
                canvas.saveLayerAlpha(RectF(b.minX, b.minY, b.maxX, b.maxY), alpha)
            }
            for (index in element.ink.indices) {
                val point = element.ink[index]
                val width = max(
                    0.15f,
                    element.strokeWidth *
                        if (element.constantWidth) 1f else max(0.05f, point.pressure),
                )
                if (index == 0) {
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(point.x, point.y, width / 2f, paint)
                    paint.style = Paint.Style.STROKE
                } else {
                    paint.strokeWidth = width
                    val previous = element.ink[index - 1]
                    canvas.drawLine(previous.x, previous.y, point.x, point.y, paint)
                }
            }
            if (layered) canvas.restore()
        }

        private fun buildPath(values: JSONArray?): Path {
            val path = Path()
            if (values == null) return path
            for (index in 0 until values.length()) {
                val element = values.optJSONArray(index) ?: continue
                when (element.optInt(0, -1)) {
                    0 -> if (element.length() >= 3) {
                        path.moveTo(element.optDouble(1).toFloat(), element.optDouble(2).toFloat())
                    }
                    1 -> if (element.length() >= 3) {
                        path.lineTo(element.optDouble(1).toFloat(), element.optDouble(2).toFloat())
                    }
                    2 -> if (element.length() >= 5) {
                        path.quadTo(
                            element.optDouble(1).toFloat(),
                            element.optDouble(2).toFloat(),
                            element.optDouble(3).toFloat(),
                            element.optDouble(4).toFloat(),
                        )
                    }
                    3 -> if (element.length() >= 7) {
                        path.cubicTo(
                            element.optDouble(1).toFloat(),
                            element.optDouble(2).toFloat(),
                            element.optDouble(3).toFloat(),
                            element.optDouble(4).toFloat(),
                            element.optDouble(5).toFloat(),
                            element.optDouble(6).toFloat(),
                        )
                    }
                    4 -> path.close()
                }
            }
            return path
        }

        private fun buildPaint(operation: String, item: JSONObject): Paint {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = color(item.optJSONArray("color"))
            if (operation == "stroke") {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = item.optDouble("width", 1.0).toFloat()
                paint.strokeCap = when (item.optInt("cap", 0)) {
                    1 -> Paint.Cap.ROUND
                    2 -> Paint.Cap.SQUARE
                    else -> Paint.Cap.BUTT
                }
                paint.strokeJoin = when (item.optInt("join", 0)) {
                    1 -> Paint.Join.ROUND
                    2 -> Paint.Join.BEVEL
                    else -> Paint.Join.MITER
                }
                paint.strokeMiter = item.optDouble("miter", 10.0).toFloat()
                val dashValues = item.optJSONArray("dash")
                if (dashValues != null && dashValues.length() > 0) {
                    val dash = FloatArray(dashValues.length()) {
                        dashValues.optDouble(it, 0.0).toFloat()
                    }
                    if (dash.any { it > 0f }) {
                        paint.pathEffect = DashPathEffect(
                            dash,
                            item.optDouble("dashOffset", 0.0).toFloat(),
                        )
                    }
                }
            } else {
                paint.style = Paint.Style.FILL
            }
            return paint
        }

        /** Native order is [m11,m12,m21,m22,m31,m32]; Android order differs. */
        private fun buildMatrix(values: JSONArray?): Matrix {
            val matrix = Matrix()
            if (values == null || values.length() < 6) return matrix
            val m = FloatArray(6) { index ->
                values.optDouble(index, if (index == 0 || index == 3) 1.0 else 0.0).toFloat()
            }
            matrix.setValues(
                floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f),
            )
            return matrix
        }

        private fun color(values: JSONArray?): Int {
            if (values == null || values.length() < 4) return 0x00000000
            fun channel(index: Int): Int =
                (values.optDouble(index, 0.0).coerceIn(0.0, 1.0) * 255.0).roundToInt()
            return (channel(3) shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        }
    }
}
