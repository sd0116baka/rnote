package org.rnote.android.export

import org.rnote.android.canvas.ImageRenderer
import org.rnote.android.model.NoteDocument
import org.rnote.android.model.RnoteError
import org.rnote.android.model.rgba
import java.io.OutputStream

/** Export entry shared by the UI and the automation interface. */
object ExportService {
    val FORMATS = listOf("rnote", "svg", "pdf", "png")

    /** Measures text bounds on the export copy, never on the live document. */
    private fun applyTextBounds(document: NoteDocument) {
        for (element in document.elements) {
            if (element.kind != "textstroke") continue
            element.layoutBounds = runCatching {
                org.rnote.android.canvas.TextShaper.bounds(element)
            }.getOrNull()
        }
    }

    fun write(
        document: NoteDocument,
        format: String,
        output: OutputStream,
        options: ExportOptions = ExportOptions(),
    ) {
        when (format.trim().lowercase()) {
            "rnote" -> output.write(document.encode())
            "svg" -> output.write(svgBytes(document, options))
            "pdf" -> PdfExport.write(document, output, options)
            "png" -> PngExport.write(document, output, options)
            else -> throw RnoteError("Unsupported export format: $format")
        }
    }

    /**
     * One SVG per document page for continuous vertical layouts, one for the
     * other layouts. The page files are named like the desktop export.
     */
    fun svgPages(
        document: NoteDocument,
        options: ExportOptions = ExportOptions(),
    ): List<Pair<String, ByteArray>> {
        applyTextBounds(document)
        val sourceElements = document.orderedElements()
        val elements = if (options.optimizePrinting) {
            PrintOptimizer.adjustElements(sourceElements)
        } else {
            sourceElements
        }
        val background = document.config.optJSONObject("background")
        val layout = document.config.optString("layout", "infinite")
        val paper = document.paperBounds()
        val pageHeight = maxOf(
            32f,
            document.config.optJSONObject("format")?.optDouble("height", 1123.0)?.toFloat()
                ?: 1123f,
        )
        val pageCount = if (layout == "continuous_vertical") {
            maxOf(1, kotlin.math.ceil(paper.height / pageHeight).toInt())
        } else {
            1
        }
        val baseName = sanitize(
            document.file?.nameWithoutExtension ?: document.title.ifBlank { "Untitled" },
        )
        var backgroundColor = rgba(background?.optJSONObject("color"), 0xFFFFFFFF.toInt())
            ?: 0xFFFFFFFF.toInt()
        val pattern = background?.optString("pattern", "dots") ?: "dots"
        var patternColor = rgba(background?.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
            ?: 0xFFC9D8E8.toInt()
        if (options.optimizePrinting) {
            val optimized = PrintOptimizer.backgroundColors(background ?: org.json.JSONObject())
            backgroundColor = optimized.first
            patternColor = optimized.second
        }
        val patternSize = background?.optJSONArray("pattern_size")?.optDouble(0, 32.0)
            ?.toFloat() ?: 32f
        return (0 until pageCount).map { index ->
            val bounds = if (pageCount == 1) {
                SvgExport.exportBounds(elements, paper, document.isBounded())
            } else {
                org.rnote.android.model.Bounds(
                    paper.minX,
                    paper.minY + index * pageHeight,
                    paper.maxX,
                    paper.minY + (index + 1) * pageHeight,
                )
            }
            val svg = SvgExport.render(
                elements = elements,
                documentBounds = bounds,
                background = backgroundColor,
                pattern = pattern,
                patternColor = patternColor,
                patternSize = patternSize,
                imageEncoder = { element -> ImageRenderer.pngBase64(element) },
                vectorEncoder = { element -> element.svgData },
                withBackground = options.withBackground,
                withPattern = options.withPattern,
                clipToBounds = pageCount > 1,
            )
            val name = if (pageCount > 1) "$baseName - page ${index + 1}.svg" else "$baseName.svg"
            name to svg.toByteArray(Charsets.UTF_8)
        }
    }

    private fun sanitize(name: String): String = name
        .map { character ->
            if (character.isLetterOrDigit() || character in "-_. ") character else '_'
        }
        .joinToString("")
        .trim()
        .ifBlank { "Untitled" }

    fun svgBytes(
        document: NoteDocument,
        options: ExportOptions = ExportOptions(),
    ): ByteArray {
        applyTextBounds(document)
        val sourceElements = document.orderedElements()
        val elements = if (options.optimizePrinting) {
            PrintOptimizer.adjustElements(sourceElements)
        } else {
            sourceElements
        }
        val background = document.config.optJSONObject("background")
        val bounds = SvgExport.exportBounds(elements, document.paperBounds(), document.isBounded())
        var backgroundColor = rgba(background?.optJSONObject("color"), 0xFFFFFFFF.toInt())
            ?: 0xFFFFFFFF.toInt()
        var patternColor = rgba(background?.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
            ?: 0xFFC9D8E8.toInt()
        if (options.optimizePrinting) {
            val optimized = PrintOptimizer.backgroundColors(background ?: org.json.JSONObject())
            backgroundColor = optimized.first
            patternColor = optimized.second
        }
        val svg = SvgExport.render(
            elements = elements,
            documentBounds = bounds,
            background = backgroundColor,
            pattern = background?.optString("pattern", "dots") ?: "dots",
            patternColor = patternColor,
            patternSize = background?.optJSONArray("pattern_size")?.optDouble(0, 32.0)
                ?.toFloat() ?: 32f,
            imageEncoder = { element -> ImageRenderer.pngBase64(element) },
            vectorEncoder = { element -> element.svgData },
            textShaper = { element -> org.rnote.android.canvas.TextShaper.shape(element) },
            withBackground = options.withBackground,
            withPattern = options.withPattern,
        )
        return svg.toByteArray(Charsets.UTF_8)
    }
}
