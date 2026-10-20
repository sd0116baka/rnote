package org.rnote.android.export

import org.rnote.android.canvas.ImageRenderer
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.RnoteError
import org.rnote.android.model.rgba
import java.io.OutputStream

/** Export entry shared by the UI and the automation interface. */
object ExportService {
    val FORMATS = listOf("svg", "pdf")

    fun write(document: NoteDocument, format: String, output: OutputStream) {
        when (format.trim().lowercase()) {
            "svg" -> output.write(svgBytes(document))
            "pdf" -> PdfExport.write(document, output)
            else -> throw RnoteError("Unsupported export format: $format")
        }
    }

    fun svgBytes(document: NoteDocument): ByteArray {
        val elements = document.orderedElements()
        val background = document.config.optJSONObject("background")
        val bounds = SvgExport.exportBounds(elements, document.paperBounds(), document.isBounded())
        val svg = SvgExport.render(
            elements = elements,
            documentBounds = bounds,
            background = rgba(background?.optJSONObject("color"), 0xFFFFFFFF.toInt())
                ?: 0xFFFFFFFF.toInt(),
            pattern = background?.optString("pattern", "dots") ?: "dots",
            patternColor = rgba(background?.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
                ?: 0xFFC9D8E8.toInt(),
            patternSize = background?.optJSONArray("pattern_size")?.optDouble(0, 32.0)
                ?.toFloat() ?: 32f,
            imageEncoder = { element -> ImageRenderer.pngBase64(element) },
            vectorEncoder = { element -> element.svgData },
        )
        return svg.toByteArray(Charsets.UTF_8)
    }
}
