package org.rnote.android.export

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import org.rnote.android.canvas.Composition
import org.rnote.android.canvas.ImageRenderer
import org.rnote.android.canvas.PatternRenderer
import org.rnote.android.canvas.TextShaper
import org.rnote.android.canvas.SvgRenderer
import org.rnote.android.canvas.TextRenderer
import org.rnote.android.model.Element
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.rgba
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max

/**
 * Writes a vector PDF. Continuous vertical documents are split at the page
 * height like the desktop doc-pages export; other layouts produce one page.
 */
object PdfExport {
    private const val POINTS_PER_UNIT = 72f / 96f
    private const val MIN_PAGE_UNITS = 32f

    fun write(
        document: NoteDocument,
        output: OutputStream,
        options: ExportOptions = ExportOptions(),
    ) {
        for (element in document.elements) {
            if (element.kind != "textstroke") continue
            element.layoutBounds = runCatching {
                TextShaper.bounds(element)
            }.getOrNull()
        }
        val sourceElements = document.orderedElements()
        val elements = if (options.optimizePrinting) {
            PrintOptimizer.adjustElements(sourceElements)
        } else {
            sourceElements
        }
        val layout = document.config.optString("layout", "infinite")
        val paper = document.paperBounds()
        val pageHeight = max(
            MIN_PAGE_UNITS,
            document.config.optJSONObject("format")?.optDouble("height", 1123.0)?.toFloat()
                ?: 1123f,
        )
        val pages = if (layout == "continuous_vertical") {
            max(1, ceil(paper.height / pageHeight).toInt())
        } else {
            1
        }
        val bounds = if (layout == "continuous_vertical") {
            paper
        } else {
            SvgExport.exportBounds(elements, paper, document.isBounded())
        }
        val background = document.config.optJSONObject("background")
        val rawColor = rgba(background?.optJSONObject("color"), 0xFFFFFFFF.toInt())
            ?: 0xFFFFFFFF.toInt()
        val rawPatternColor = rgba(
            background?.optJSONObject("pattern_color"),
            0xFFC9D8E8.toInt(),
        ) ?: 0xFFC9D8E8.toInt()
        val color = when {
            !options.withBackground -> 0xFFFFFFFF.toInt()
            options.optimizePrinting -> PrintOptimizer.backgroundColors(
                background ?: org.json.JSONObject(),
            ).first
            else -> rawColor
        }
        val patternColor = if (options.optimizePrinting) {
            PrintOptimizer.backgroundColors(background ?: org.json.JSONObject()).second
        } else {
            rawPatternColor
        }
        val pattern = background?.optString("pattern", "dots") ?: "dots"
        val patternSize = background?.optJSONArray("pattern_size")
            ?.optDouble(0, 32.0)?.toFloat() ?: 32f

        val pdf = PdfDocument()
        try {
            for (index in 0 until pages) {
                val originY = bounds.minY + index * pageHeight
                val heightUnits = if (pages == 1) bounds.height else pageHeight
                val widthPt = max(1, (bounds.width * POINTS_PER_UNIT).toInt())
                val heightPt = max(1, (heightUnits * POINTS_PER_UNIT).toInt())
                val pageInfo = PdfDocument.PageInfo.Builder(widthPt, heightPt, index + 1).create()
                val page = pdf.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawColor(color)
                canvas.save()
                canvas.scale(POINTS_PER_UNIT, POINTS_PER_UNIT)
                canvas.translate(-bounds.minX, -originY)
                // The desktop prefs control the pattern independently of the colour.
                if (options.withBackground && options.withPattern) PatternRenderer.draw(
                    canvas = canvas,
                    pattern = pattern,
                    color = patternColor,
                    spacing = max(4f, patternSize),
                    area = org.rnote.android.model.Bounds(
                        bounds.minX,
                        originY,
                        bounds.maxX,
                        originY + heightUnits,
                    ),
                    lineWidth = 0.5f,
                )
                for (element in elements) drawElement(canvas, element)
                canvas.restore()
                pdf.finishPage(page)
            }
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
    }

    private fun drawElement(canvas: Canvas, element: Element) {
        when (element.kind) {
            "textstroke" -> TextRenderer.draw(canvas, element)
            "bitmapimage" -> ImageRenderer.draw(canvas, element)
            "vectorimage" -> SvgRenderer.draw(canvas, element)
            else -> Composition.compose(element)?.draw(canvas)
        }
    }
}
