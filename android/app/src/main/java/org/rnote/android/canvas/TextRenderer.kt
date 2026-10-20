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
        val lines = TextLayout.wrap(element.text, element.textFontSize, element.textMaxWidth)
        val lineHeight = element.textFontSize * TextLayout.LINE_HEIGHT
        val width = TextLayout.localWidth(lines, element.textFontSize, element.textMaxWidth)
        val metrics = paint.fontMetrics
        val firstBaseline = -metrics.ascent
        canvas.save()
        canvas.concat(matrixOf(element))
        var baseline = firstBaseline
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
