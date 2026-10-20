package org.rnote.android.canvas

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import org.rnote.android.model.Bounds
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Draws the background patterns in document coordinates. Shared by the canvas
 * and the PDF export so both use the same geometry; the caller supplies the
 * line width in document units (the canvas compensates for the camera zoom).
 */
object PatternRenderer {
    private const val SQRT_THREE = 1.7320508f
    private const val DOT_RADIUS = 0.8f

    fun draw(
        canvas: Canvas,
        pattern: String,
        color: Int,
        spacing: Float,
        area: Bounds,
        lineWidth: Float,
    ) {
        if (pattern == "none") return
        if (area.width <= 0f || area.height <= 0f) return
        val step = max(4f, spacing)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        when (pattern) {
            "dots" -> {
                paint.style = Paint.Style.FILL
                var x = floor(area.minX / step) * step
                while (x <= area.maxX) {
                    var y = floor(area.minY / step) * step
                    while (y <= area.maxY) {
                        canvas.drawCircle(x, y, DOT_RADIUS, paint)
                        y += step
                    }
                    x += step
                }
            }
            "isometric_grid" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = lineWidth
                val path = Path()
                val halfWidth = step * SQRT_THREE / 2f
                var x = floor(area.minX / halfWidth) * halfWidth
                while (x <= area.maxX) {
                    path.moveTo(x, area.minY)
                    path.lineTo(x, area.maxY)
                    x += halfWidth
                }
                val diagonal = 1f / SQRT_THREE
                var c = floor((area.minY - area.maxX * diagonal) / step) * step
                while (c <= area.maxY - area.minX * diagonal) {
                    path.moveTo(area.minX, area.minX * diagonal + c)
                    path.lineTo(area.maxX, area.maxX * diagonal + c)
                    c += step
                }
                c = floor((area.minY + area.maxX * diagonal - step) / step) * step + step
                while (c <= area.maxY + area.minX * diagonal) {
                    path.moveTo(area.minX, -area.minX * diagonal + c)
                    path.lineTo(area.maxX, -area.maxX * diagonal + c)
                    c += step
                }
                canvas.drawPath(path, paint)
            }
            "isometric_dots" -> {
                paint.style = Paint.Style.FILL
                val width = step * SQRT_THREE
                var row = floor(area.minY / step) * step
                var rowIndex = 0
                while (row <= area.maxY) {
                    var x = floor(area.minX / (width / 2f)) * (width / 2f)
                    var column = 0
                    while (x <= area.maxX) {
                        val dotX = if ((rowIndex + column) % 2 == 0) x else x + width / 2f
                        val dot = Path()
                        for (index in 0 until 6) {
                            val angle = Math.toRadians(60.0 * index)
                            val px = dotX + (cos(angle)).toFloat() * 0.866f
                            val py = row + (sin(angle)).toFloat()
                            if (index == 0) dot.moveTo(px, py) else dot.lineTo(px, py)
                        }
                        dot.close()
                        canvas.drawPath(dot, paint)
                        x += width / 2f
                        column++
                    }
                    row += step
                    rowIndex++
                }
            }
            else -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = lineWidth
                val path = Path()
                var y = floor(area.minY / step) * step
                while (y <= area.maxY) {
                    path.moveTo(area.minX, y)
                    path.lineTo(area.maxX, y)
                    y += step
                }
                if (pattern != "lines") {
                    var x = floor(area.minX / step) * step
                    while (x <= area.maxX) {
                        path.moveTo(x, area.minY)
                        path.lineTo(x, area.maxY)
                        x += step
                    }
                }
                canvas.drawPath(path, paint)
            }
        }
    }
}
