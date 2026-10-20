package org.rnote.android.export

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import org.rnote.android.canvas.Composition
import org.rnote.android.canvas.ImageRenderer
import org.rnote.android.canvas.SvgRenderer
import org.rnote.android.canvas.TextRenderer
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.rgba
import java.io.OutputStream
import kotlin.math.max

/**
 * Writes one vector PDF page with the platform PDF canvas. Document units are
 * 96 dpi pixels, PDF uses 72 dpi points.
 */
object PdfExport {
    private const val POINTS_PER_UNIT = 72f / 96f

    fun write(document: NoteDocument, output: OutputStream) {
        val elements = document.orderedElements()
        val bounds = SvgExport.exportBounds(elements, document.paperBounds(), document.isBounded())
        val widthPt = max(1, (bounds.width * POINTS_PER_UNIT).toInt())
        val heightPt = max(1, (bounds.height * POINTS_PER_UNIT).toInt())

        val pdf = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(widthPt, heightPt, 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas: Canvas = page.canvas
            val background = document.config.optJSONObject("background")
            val color = rgba(background?.optJSONObject("color"), 0xFFFFFFFF.toInt())
                ?: 0xFFFFFFFF.toInt()
            canvas.drawColor(color)
            canvas.save()
            canvas.scale(POINTS_PER_UNIT, POINTS_PER_UNIT)
            canvas.translate(-bounds.minX, -bounds.minY)
            for (element in elements) {
                if (element.kind == "textstroke") {
                    TextRenderer.draw(canvas, element)
                } else if (element.kind == "bitmapimage") {
                    ImageRenderer.draw(canvas, element)
                } else if (element.kind == "vectorimage") {
                    SvgRenderer.draw(canvas, element)
                } else {
                    Composition.compose(element)?.draw(canvas)
                }
            }
            canvas.restore()
            pdf.finishPage(page)
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
    }
}
