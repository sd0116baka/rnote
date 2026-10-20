package org.rnote.android.export

import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.canvas.TextShaper
import org.rnote.android.model.Bounds
import org.rnote.android.model.Element
import org.rnote.android.model.TextLayout
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Writes the native display lists as an SVG document. Coordinates stay in
 * document units, so the output is vector and matches the canvas geometry.
 */
object SvgExport {
    private const val MARGIN = 50f

    fun render(
        elements: List<Element>,
        documentBounds: Bounds,
        background: Int,
        pattern: String,
        patternColor: Int,
        patternSize: Float,
        compose: (String) -> JSONObject? = NativeCore::compose,
        imageEncoder: ((Element) -> String?)? = null,
        vectorEncoder: ((Element) -> String?)? = null,
        textShaper: ((Element) -> TextShaper.Shaped?)? = null,
        withBackground: Boolean = true,
        withPattern: Boolean = true,
        clipToBounds: Boolean = false,
    ): String {
        val bounds = documentBounds
        val width = max(1f, bounds.width)
        val height = max(1f, bounds.height)
        val builder = StringBuilder()
        builder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        builder.append(
            String.format(
                Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%.3f\" height=\"%.3f\" " +
                    "viewBox=\"%.3f %.3f %.3f %.3f\">\n",
                width,
                height,
                bounds.minX,
                bounds.minY,
                width,
                height,
            ),
        )
        if (withBackground) {
            if (withPattern && pattern != "none") {
                appendPattern(builder, pattern, patternColor, patternSize, bounds)
            }
            builder.append(
                String.format(
                    Locale.US,
                    "<rect x=\"%.3f\" y=\"%.3f\" width=\"%.3f\" height=\"%.3f\" fill=\"%s\"%s/>\n",
                    bounds.minX,
                    bounds.minY,
                    width,
                    height,
                    hexColor(background),
                    if (withPattern && pattern != "none") " fill-opacity=\"1\"" else "",
                ),
            )
            if (withPattern && pattern != "none") {
                builder.append(
                    String.format(
                        Locale.US,
                        "<rect x=\"%.3f\" y=\"%.3f\" width=\"%.3f\" height=\"%.3f\" fill=\"url(#rnote-pattern)\"/>\n",
                        bounds.minX,
                        bounds.minY,
                        width,
                        height,
                    ),
                )
            }
        }
        if (clipToBounds) {
            builder.append(
                String.format(
                    Locale.US,
                    "<clipPath id=\"rnote-page-clip\"><rect x=\"%.4f\" y=\"%.4f\" " +
                        "width=\"%.4f\" height=\"%.4f\"/></clipPath>\n" +
                        "<g clip-path=\"url(#rnote-page-clip)\">\n",
                    bounds.minX,
                    bounds.minY,
                    width,
                    height,
                ),
            )
        }
        for (element in elements) {
            if (element.kind == "textstroke") {
                appendText(builder, element, textShaper)
                continue
            }
            if (element.kind == "bitmapimage") {
                appendImage(builder, element, imageEncoder)
                continue
            }
            if (element.kind == "vectorimage") {
                appendVectorImage(builder, element, vectorEncoder)
                continue
            }
            val displayList = compose(element.payload()) ?: continue
            appendCommands(builder, displayList)
        }
        if (clipToBounds) builder.append("</g>\n")
        builder.append("</svg>\n")
        return builder.toString()
    }

    fun exportBounds(elements: List<Element>, paper: Bounds, bounded: Boolean): Bounds {
        if (bounded) return paper
        var union = paper
        for (element in elements) union = union.union(element.bounds)
        return union.expanded(MARGIN)
    }

    private fun appendPattern(
        builder: StringBuilder,
        pattern: String,
        color: Int,
        size: Float,
        bounds: Bounds,
    ) {
        if (pattern == "none") return
        val step = max(4f, size)
        val tileWidth = if (pattern.startsWith("isometric")) step * 1.7320508f else step
        builder.append("<defs><pattern id=\"rnote-pattern\" x=\"0\" y=\"0\" " +
            "width=\"${fmt(tileWidth)}\" height=\"${fmt(step)}\" patternUnits=\"userSpaceOnUse\">\n")
        when (pattern) {
            "isometric_grid" -> {
                val width = step * 1.7320508f
                builder.append(
                    String.format(
                        Locale.US,
                        "<path d=\"M 0 0 L %s %s M 0 %s L %s 0 M %s 0 V %s M 0 0 V %s\" " +
                            "fill=\"none\" stroke=\"%s\" stroke-opacity=\"%s\" stroke-width=\"0.5\"/>\n",
                        fmt(width), fmt(step), fmt(step), fmt(width),
                        fmt(width / 2f), fmt(step), fmt(step),
                        hexColor(color), opacity(color),
                    ),
                )
            }
            "isometric_dots" -> {
                val width = step * 1.7320508f
                builder.append(
                    "<circle cx=\"0\" cy=\"0\" r=\"1\" fill=\"${hexColor(color)}\" " +
                        "fill-opacity=\"${opacity(color)}\"/>\n",
                )
                builder.append(
                    String.format(
                        Locale.US,
                        "<circle cx=\"%s\" cy=\"%s\" r=\"1\" fill=\"%s\" fill-opacity=\"%s\"/>\n",
                        fmt(width / 2f), fmt(step / 2f), hexColor(color), opacity(color),
                    ),
                )
            }
            "dots" -> builder.append(
                "<circle cx=\"${fmt(step / 2f)}\" cy=\"${fmt(step / 2f)}\" r=\"${fmt(0.8f)}\" " +
                    "fill=\"${hexColor(color)}\" fill-opacity=\"${opacity(color)}\"/>\n",
            )
            "lines" -> builder.append(
                "<path d=\"M 0 ${fmt(step)} H ${fmt(step)}\" stroke=\"${hexColor(color)}\" " +
                    "stroke-opacity=\"${opacity(color)}\" stroke-width=\"0.5\"/>\n",
            )
            else -> builder.append(
                "<path d=\"M 0 ${fmt(step)} H ${fmt(step)} M ${fmt(step)} 0 V ${fmt(step)}\" " +
                    "stroke=\"${hexColor(color)}\" stroke-opacity=\"${opacity(color)}\" " +
                    "stroke-width=\"0.5\"/>\n",
            )
        }
        builder.append("</pattern></defs>\n")
    }

    private fun appendText(
        builder: StringBuilder,
        element: Element,
        textShaper: ((Element) -> TextShaper.Shaped?)?,
    ) {
        if (element.text.isEmpty()) return
        val shaped = textShaper?.invoke(element)
        if (shaped != null) {
            appendShapedText(builder, element, shaped)
            return
        }
        val lines = TextLayout.wrap(element.text, element.textFontSize, element.textMaxWidth)
        val width = TextLayout.localWidth(lines, element.textFontSize, element.textMaxWidth)
        val lineHeight = element.textFontSize * TextLayout.LINE_HEIGHT
        val affine = element.textAffine
        val transform = String.format(
            Locale.US,
            "matrix(%s %s %s %s %s %s)",
            fmt(affine[0]),
            fmt(affine[1]),
            fmt(affine[2]),
            fmt(affine[3]),
            fmt(affine[4]),
            fmt(affine[5]),
        )
        val anchor = when (element.textAlignment) {
            "center" -> "middle"
            "end" -> "end"
            else -> "start"
        }
        val x = when (element.textAlignment) {
            "center" -> width / 2f
            "end" -> width
            else -> 0f
        }
        for ((index, line) in lines.withIndex()) {
            val baseline = element.textFontSize + index * lineHeight
            builder.append(
                String.format(
                    Locale.US,
                    "<text x=\"%s\" y=\"%s\" transform=\"%s\" font-family=\"sans-serif\" " +
                        "font-size=\"%s\" font-weight=\"%d\" font-style=\"%s\" " +
                        "text-anchor=\"%s\" fill=\"%s\" fill-opacity=\"%s\">%s</text>\n",
                    fmt(x),
                    fmt(baseline),
                    transform,
                    fmt(element.textFontSize),
                    if (element.textBold) 700 else 400,
                    if (element.textItalic) "italic" else "normal",
                    anchor,
                    hexColor(element.textColor),
                    opacity(element.textColor),
                    escape(line),
                ),
            )
        }
    }

    private fun appendVectorImage(
        builder: StringBuilder,
        element: Element,
        vectorEncoder: ((Element) -> String?)?,
    ) {
        val encoder = vectorEncoder ?: return
        val svg = encoder(element) ?: return
        if (svg.isEmpty()) return
        val encoded = java.util.Base64.getEncoder().encodeToString(svg.toByteArray())
        appendImageTag(builder, element, "data:image/svg+xml;base64,$encoded")
    }

    private fun appendImage(
        builder: StringBuilder,
        element: Element,
        imageEncoder: ((Element) -> String?)?,
    ) {
        val encoder = imageEncoder ?: return
        val png = encoder(element) ?: return
        if (png.isEmpty()) return
        appendImageTag(builder, element, "data:image/png;base64,$png")
    }

    private fun appendImageTag(builder: StringBuilder, element: Element, href: String) {
        val affine = element.imageAffine
        val halfWidth = element.imageHalfExtents[0]
        val halfHeight = element.imageHalfExtents[1]
        val transform = String.format(
            Locale.US,
            "matrix(%s %s %s %s %s %s)",
            fmt(affine[0]),
            fmt(affine[1]),
            fmt(affine[2]),
            fmt(affine[3]),
            fmt(affine[4]),
            fmt(affine[5]),
        )
        builder.append(
            String.format(
                Locale.US,
                "<image x=\"%s\" y=\"%s\" width=\"%s\" height=\"%s\" " +
                    "transform=\"%s\" preserveAspectRatio=\"none\" href=\"%s\"/>\n",
                fmt(-halfWidth),
                fmt(-halfHeight),
                fmt(halfWidth * 2f),
                fmt(halfHeight * 2f),
                transform,
                href,
            ),
        )
    }

    private fun appendShapedText(
        builder: StringBuilder,
        element: Element,
        shaped: TextShaper.Shaped,
    ) {
        val affine = element.textAffine
        val transform = String.format(
            Locale.US,
            "matrix(%s %s %s %s %s %s)",
            fmt(affine[0]),
            fmt(affine[1]),
            fmt(affine[2]),
            fmt(affine[3]),
            fmt(affine[4]),
            fmt(affine[5]),
        )
        builder.append(
            String.format(
                Locale.US,
                "<text transform=\"%s\" font-family=\"sans-serif\" font-size=\"%s\" " +
                    "font-weight=\"%d\" font-style=\"%s\" fill=\"%s\" " +
                    "fill-opacity=\"%s\" xml:space=\"preserve\">",
                transform,
                fmt(element.textFontSize),
                if (element.textBold) 700 else 400,
                if (element.textItalic) "italic" else "normal",
                hexColor(element.textColor),
                opacity(element.textColor),
            ),
        )
        for (line in shaped.lines) {
            for (cluster in line.clusters) {
                if (cluster.text.isEmpty()) continue
                val attributes = StringBuilder()
                cluster.italic?.let {
                    attributes.append(" font-style=\"").append(if (it) "italic" else "normal")
                        .append("\"")
                }
                cluster.weight?.let {
                    attributes.append(" font-weight=\"").append(it).append("\"")
                }
                cluster.fontSize?.let {
                    attributes.append(" font-size=\"").append(fmt(it)).append("\"")
                }
                cluster.color?.let {
                    attributes.append(" fill=\"").append(hexColor(it))
                        .append("\" fill-opacity=\"").append(opacity(it)).append("\"")
                }
                val decorations = buildList {
                    if (cluster.underline) add("underline")
                    if (cluster.strikethrough) add("line-through")
                }
                if (decorations.isNotEmpty()) {
                    attributes.append(" text-decoration=\"").append(decorations.joinToString(" "))
                        .append("\"")
                }
                builder.append(
                    String.format(
                        Locale.US,
                        "<tspan x=\"%s\" y=\"%s\"%s>%s</tspan>",
                        fmt(cluster.x),
                        fmt(line.baseline),
                        attributes,
                        escape(cluster.text),
                    ),
                )
            }
        }
        builder.append("</text>\n")
    }

    private fun escape(value: String): String = buildString {
        for (character in value) {
            when (character) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(character)
            }
        }
    }

    private fun appendCommands(builder: StringBuilder, displayList: JSONObject) {
        val commands = displayList.optJSONArray("commands") ?: return
        for (index in 0 until commands.length()) {
            val command = commands.optJSONObject(index) ?: continue
            when (command.optString("op")) {
                "stroke", "fill", "evenodd" -> appendPath(builder, command)
                else -> Unit
            }
        }
    }

    private fun appendPath(builder: StringBuilder, command: JSONObject) {
        val path = command.optJSONArray("path") ?: return
        val d = pathData(path) ?: return
        val color = command.optJSONArray("color")
        val rgb = hexColor(color)
        val alpha = opacity(color)
        val transform = command.optJSONArray("transform")
        val attributes = StringBuilder()
        attributes.append("d=\"").append(d).append("\" ")
        if (transform != null && transform.length() >= 6) {
            attributes.append(
                String.format(
                    Locale.US,
                    "transform=\"matrix(%s %s %s %s %s %s)\" ",
                    fmt(transform.optDouble(0, 1.0).toFloat()),
                    fmt(transform.optDouble(1, 0.0).toFloat()),
                    fmt(transform.optDouble(2, 0.0).toFloat()),
                    fmt(transform.optDouble(3, 1.0).toFloat()),
                    fmt(transform.optDouble(4, 0.0).toFloat()),
                    fmt(transform.optDouble(5, 0.0).toFloat()),
                ),
            )
        }
        if (command.optString("op") == "stroke") {
            attributes.append("fill=\"none\" stroke=\"").append(rgb).append("\" ")
            attributes.append("stroke-width=\"").append(fmt(command.optDouble("width", 2.0).toFloat()))
                .append("\" ")
            if (alpha < 1f) attributes.append("stroke-opacity=\"").append(fmt(alpha)).append("\" ")
            val cap = command.optString("cap")
            if (cap.isNotEmpty()) attributes.append("stroke-linecap=\"").append(cap).append("\" ")
            val join = command.optString("join")
            if (join.isNotEmpty()) attributes.append("stroke-linejoin=\"").append(join).append("\" ")
            val dash = command.optJSONArray("dash")
            if (dash != null && dash.length() > 0) {
                val values = (0 until dash.length())
                    .map { fmt(dash.optDouble(it, 0.0).toFloat()) }
                    .joinToString(" ")
                attributes.append("stroke-dasharray=\"").append(values).append("\" ")
                attributes.append("stroke-dashoffset=\"")
                    .append(fmt(command.optDouble("dashOffset", 0.0).toFloat())).append("\" ")
            }
        } else {
            attributes.append("fill=\"").append(rgb).append("\" ")
            if (alpha < 1f) attributes.append("fill-opacity=\"").append(fmt(alpha)).append("\" ")
            if (command.optString("op") == "evenodd") {
                attributes.append("fill-rule=\"evenodd\" ")
            }
        }
        builder.append("<path ").append(attributes).append("/>\n")
    }

    private fun pathData(path: JSONArray): String? {
        if (path.length() == 0) return null
        val builder = StringBuilder()
        for (index in 0 until path.length()) {
            val element = path.optJSONArray(index) ?: continue
            if (element.length() == 0) continue
            when (element.optInt(0, -1)) {
                0 -> builder.append("M ").append(coords(element, 1, 2))
                1 -> builder.append("L ").append(coords(element, 1, 2))
                2 -> builder.append("Q ").append(coords(element, 1, 4))
                3 -> builder.append("C ").append(coords(element, 1, 6))
                4 -> builder.append("Z ")
                else -> Unit
            }
        }
        return if (builder.isEmpty()) null else builder.toString().trim()
    }

    private fun coords(element: JSONArray, from: Int, count: Int): String {
        val values = (from until from + count).map { index ->
            fmt(element.optDouble(index, 0.0).toFloat())
        }
        return values.joinToString(" ") + " "
    }

    private fun hexColor(values: JSONArray?): String {
        if (values == null || values.length() < 3) return "#000000"
        fun channel(index: Int): Int =
            (values.optDouble(index, 0.0).coerceIn(0.0, 1.0) * 255.0).roundToInt()
        return String.format(
            Locale.US,
            "#%02x%02x%02x",
            channel(0),
            channel(1),
            channel(2),
        )
    }

    private fun hexColor(color: Int): String = String.format(
        Locale.US,
        "#%02x%02x%02x",
        (color shr 16) and 0xFF,
        (color shr 8) and 0xFF,
        color and 0xFF,
    )

    private fun opacity(values: JSONArray?): Float {
        if (values == null || values.length() < 4) return 1f
        return values.optDouble(3, 1.0).coerceIn(0.0, 1.0).toFloat()
    }

    private fun opacity(color: Int): Float =
        ((color ushr 24) and 0xFF).toFloat() / 255f

    private fun fmt(value: Float): String = String.format(Locale.US, "%.4f", value)
}
