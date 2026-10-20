package org.rnote.android.canvas

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import org.rnote.android.model.Element
import org.rnote.android.model.TextLayout

/** Draws text strokes with the platform text renderer. */
object TextRenderer {
    fun draw(canvas: Canvas, element: Element) {
        if (element.text.isEmpty()) return
        val paint = paintFor(element)
        val shaped = TextShaper.shape(element)
        canvas.save()
        canvas.concat(matrixOf(element))
        if (shaped != null) {
            // The shared Rust layout owns wrapping, alignment and positions;
            // ranged attributes change the paint per cluster.
            paint.textAlign = Paint.Align.LEFT
            for (line in shaped.lines) {
                for (cluster in line.clusters) {
                    if (cluster.text.isEmpty()) continue
                    val effective = paintForCluster(element, paint, cluster)
                    canvas.drawText(cluster.text, cluster.x, line.baseline, effective)
                }
            }
            canvas.restore()
            return
        }
        val lines = TextLayout.wrap(element.text, element.textFontSize, element.textMaxWidth)
        val lineHeight = element.textFontSize * TextLayout.LINE_HEIGHT
        val width = TextLayout.localWidth(lines, element.textFontSize, element.textMaxWidth)
        val metrics = paint.fontMetrics
        var baseline = -metrics.ascent
        for (line in lines) {
            val x = when (element.textAlignment) {
                "center" -> width / 2f
                "end" -> width
                else -> 0f
            }
            canvas.drawText(line, x, baseline, paint)
            baseline += lineHeight
        }
        canvas.restore()
    }

    private fun paintForCluster(
        element: Element,
        base: Paint,
        cluster: TextShaper.Cluster,
    ): Paint {
        if (cluster.italic == null && cluster.weight == null && cluster.color == null &&
            cluster.fontSize == null && !cluster.underline && !cluster.strikethrough
        ) {
            return base
        }
        val paint = Paint(base)
        val bold = element.textBold || (cluster.weight ?: 0) >= 600
        val italic = element.textItalic || cluster.italic == true
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        paint.typeface = Typeface.create("sans-serif", style)
        paint.textSize = cluster.fontSize ?: element.textFontSize
        paint.color = cluster.color ?: element.textColor
        paint.isUnderlineText = cluster.underline
        paint.isStrikeThruText = cluster.strikethrough
        return paint
    }

    private fun paintFor(element: Element): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.FILL
        paint.color = element.textColor
        paint.textSize = element.textFontSize
        val style = when {
            element.textBold && element.textItalic -> Typeface.BOLD_ITALIC
            element.textBold -> Typeface.BOLD
            element.textItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        paint.typeface = Typeface.create("sans-serif", style)
        paint.textAlign = when (element.textAlignment) {
            "center" -> Paint.Align.CENTER
            "end" -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }
        return paint
    }

    private fun matrixOf(element: Element): Matrix {
        val affine = element.textAffine
        val matrix = Matrix()
        matrix.setValues(
            floatArrayOf(
                affine[0], affine[2], affine[4],
                affine[1], affine[3], affine[5],
                0f, 0f, 1f,
            ),
        )
        return matrix
    }
}
