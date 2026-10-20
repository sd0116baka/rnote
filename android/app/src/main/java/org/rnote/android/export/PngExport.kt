package org.rnote.android.export

import android.graphics.Bitmap
import android.graphics.Canvas
import org.json.JSONObject
import org.rnote.android.canvas.Composition
import org.rnote.android.canvas.ImageRenderer
import org.rnote.android.canvas.PatternRenderer
import org.rnote.android.canvas.SvgRenderer
import org.rnote.android.canvas.TextRenderer
import org.rnote.android.canvas.TextShaper
import org.rnote.android.model.Bounds
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.rgba
import java.io.OutputStream
import kotlin.math.max

/** Renders the document page bounds to a PNG, like the desktop PNG export. */
object PngExport {
    private const val SCALE = 2f
    private const val MAX_DIMENSION = 8192
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun write(
        document: NoteDocument,
        output: OutputStream,
        options: ExportOptions = ExportOptions(),
    ) {
        for (element in document.elements) {
            if (element.kind != "textstroke") continue
            element.layoutBounds = runCatching { TextShaper.bounds(element) }.getOrNull()
        }
        val sourceElements = document.orderedElements()
        val elements = if (options.optimizePrinting) {
            PrintOptimizer.adjustElements(sourceElements)
        } else {
            sourceElements
        }
        val paper = document.paperBounds()
        val bounds = SvgExport.exportBounds(elements, paper, document.isBounded())
        var scale = SCALE
        val longest = max(bounds.width, bounds.height)
        if (longest * scale > MAX_DIMENSION) {
            scale = MAX_DIMENSION / longest
        }
        val width = max(1, (bounds.width * scale).toInt())
        val height = max(1, (bounds.height * scale).toInt())
        val background = document.config.optJSONObject("background") ?: JSONObject()
        val color = when {
            !options.withBackground -> WHITE
            options.optimizePrinting -> PrintOptimizer.backgroundColors(background).first
            else -> rgba(background.optJSONObject("color"), WHITE) ?: WHITE
        }
        val patternColor = when {
            options.optimizePrinting -> PrintOptimizer.backgroundColors(background).second
            else -> rgba(background.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
                ?: 0xFFC9D8E8.toInt()
        }
        val pattern = background.optString("pattern", "dots")
        val patternSize = background.optJSONArray("pattern_size")
            ?.optDouble(0, 32.0)?.toFloat() ?: 32f

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color)
        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-bounds.minX, -bounds.minY)
        if (options.withBackground && options.withPattern) {
            PatternRenderer.draw(
                canvas = canvas,
                pattern = pattern,
                color = patternColor,
                spacing = max(4f, patternSize),
                area = Bounds(bounds.minX, bounds.minY, bounds.maxX, bounds.maxY),
                lineWidth = 0.5f,
            )
        }
        for (element in elements) drawElement(canvas, element)
        canvas.restore()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        bitmap.recycle()
    }

    private fun drawElement(canvas: Canvas, element: org.rnote.android.model.Element) {
        when (element.kind) {
            "textstroke" -> TextRenderer.draw(canvas, element)
            "bitmapimage" -> ImageRenderer.draw(canvas, element)
            "vectorimage" -> SvgRenderer.draw(canvas, element)
            else -> Composition.compose(element)?.draw(canvas)
        }
    }
}
