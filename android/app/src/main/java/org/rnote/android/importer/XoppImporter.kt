package org.rnote.android.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.model.RnoteError
import org.rnote.android.model.colorJson
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.GZIPInputStream
import kotlin.math.max

/**
 * Imports Xournal++ `.xopp` files. Mirrors the desktop conversion: 72 dpi
 * coordinates are scaled to the document dpi, pages are stacked vertically,
 * pen strokes become smooth brush strokes, highlighter strokes go to the
 * highlighter layer, text becomes text strokes and images become bitmaps.
 */
object XoppImporter {
    const val DPI = 96.0
    private const val XOPP_DPI = 72.0
    private const val MAX_IMAGE_DIMENSION = 4096

    data class Imported(
        val elements: List<Pair<JSONObject, Any>>,
        val width: Float,
        val height: Float,
        val pageHeight: Float,
        val title: String?,
    )

    private class Stroke(
        val tool: String,
        val color: Int,
        val widths: List<Double>,
        val coords: List<Pair<Double, Double>>,
    )

    private class Text(
        val font: String,
        val size: Double,
        val x: Double,
        val y: Double,
        val color: Int,
        val text: String,
    )

    private class Image(
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
        val data: String,
    )

    private class Layer(
        val strokes: MutableList<Stroke> = mutableListOf(),
        val texts: MutableList<Text> = mutableListOf(),
        val images: MutableList<Image> = mutableListOf(),
    )

    private class Page(val width: Double, val height: Double, val layers: MutableList<Layer>)

    fun import(context: Context, uri: Uri): Imported {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw RnoteError("Could not open the XOPP file.")
        return parse(bytes)
    }

    fun parse(bytes: ByteArray): Imported {
        val xml = decompress(bytes)
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(InputStreamReader(ByteArrayInputStream(xml), Charsets.UTF_8))
        var title: String? = null
        val pages = mutableListOf<Page>()
        var page: Page? = null
        var layer: Layer? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "title" -> title = parser.nextText()
                    "page" -> {
                        page = Page(
                            parser.getAttributeValue(null, "width")?.toDoubleOrNull() ?: 600.0,
                            parser.getAttributeValue(null, "height")?.toDoubleOrNull() ?: 800.0,
                            mutableListOf(),
                        )
                        pages.add(page)
                    }
                    "layer" -> {
                        layer = Layer()
                        page?.layers?.add(layer)
                    }
                    "stroke" -> {
                        val tool = parser.getAttributeValue(null, "tool") ?: "pen"
                        val color = parseColor(parser.getAttributeValue(null, "color"))
                        val widths = parser.getAttributeValue(null, "width")
                            ?.split(' ')
                            ?.mapNotNull { it.toDoubleOrNull() }
                            ?: emptyList()
                        val coords = mutableListOf<Pair<Double, Double>>()
                        val values = parser.nextText()
                            .split(' ')
                            .mapNotNull { it.toDoubleOrNull() }
                        var index = 0
                        while (index + 1 < values.size) {
                            coords.add(values[index] to values[index + 1])
                            index += 2
                        }
                        layer?.strokes?.add(Stroke(tool, color, widths, coords))
                    }
                    "text" -> {
                        val text = Text(
                            parser.getAttributeValue(null, "font") ?: "Sans",
                            parser.getAttributeValue(null, "size")?.toDoubleOrNull() ?: 12.0,
                            parser.getAttributeValue(null, "x")?.toDoubleOrNull() ?: 0.0,
                            parser.getAttributeValue(null, "y")?.toDoubleOrNull() ?: 0.0,
                            parseColor(parser.getAttributeValue(null, "color")),
                            parser.nextText(),
                        )
                        layer?.texts?.add(text)
                    }
                    "image" -> {
                        val image = Image(
                            parser.getAttributeValue(null, "left")?.toDoubleOrNull() ?: 0.0,
                            parser.getAttributeValue(null, "top")?.toDoubleOrNull() ?: 0.0,
                            parser.getAttributeValue(null, "right")?.toDoubleOrNull() ?: 0.0,
                            parser.getAttributeValue(null, "bottom")?.toDoubleOrNull() ?: 0.0,
                            parser.nextText().trim(),
                        )
                        layer?.images?.add(image)
                    }
                }
            }
            event = parser.next()
        }
        if (pages.isEmpty()) throw RnoteError("The XOPP file has no pages.")

        val scale = DPI / XOPP_DPI
        val elements = mutableListOf<Pair<JSONObject, Any>>()
        var offsetY = 0.0
        for (current in pages) {
            for (currentLayer in current.layers) {
                for (stroke in currentLayer.strokes) {
                    convertStroke(stroke, offsetY, scale)?.let(elements::add)
                }
                for (image in currentLayer.images) {
                    convertImage(image, offsetY, scale)?.let(elements::add)
                }
                for (text in currentLayer.texts) {
                    convertText(text, offsetY, scale)?.let(elements::add)
                }
            }
            offsetY += current.height * scale
        }
        if (elements.isEmpty()) throw RnoteError("The XOPP file has no supported content.")
        val width = pages.maxOf { it.width } * scale
        val height = pages.sumOf { it.height } * scale
        val pageHeight = (pages.sumOf { it.height } / pages.size) * scale
        return Imported(elements, width.toFloat(), height.toFloat(), pageHeight.toFloat(), title)
    }

    private fun convertStroke(
        stroke: Stroke,
        offsetY: Double,
        scale: Double,
    ): Pair<JSONObject, Any>? {
        if (stroke.coords.isEmpty()) return null
        val pressures = if (stroke.widths.size > 1) {
            val absolute = stroke.widths.first()
            val relative = stroke.widths.drop(1)
            val maximum = relative.max().coerceAtLeast(absolute)
            relative.map { it / maximum }
        } else {
            stroke.coords.map { 1.0 }
        }
        val strokeWidth = if (stroke.widths.size > 1) {
            stroke.widths.drop(1).max()
        } else {
            stroke.widths.firstOrNull() ?: 1.0
        }
        val color = when (stroke.tool) {
            "highlighter" -> colorJson((stroke.color and 0x00FFFFFF) or 0x80000000.toInt())
            "eraser" -> colorJson(0xFFFFFFFF.toInt())
            else -> colorJson(stroke.color)
        }
        val start = element(
            stroke.coords.first().first * scale,
            stroke.coords.first().second * scale + offsetY,
            pressures.firstOrNull() ?: 1.0,
        )
        val segments = JSONArray()
        for (index in 1 until stroke.coords.size) {
            segments.put(
                JSONObject().put(
                    "lineto",
                    JSONObject().put(
                        "end",
                        element(
                            stroke.coords[index].first * scale,
                            stroke.coords[index].second * scale + offsetY,
                            pressures.getOrElse(index) { 1.0 },
                        ),
                    ),
                ),
            )
        }
        val style = JSONObject()
            .put("stroke_width", strokeWidth * scale)
            .put("stroke_color", color)
            .put("fill_color", JSONObject.NULL)
            .put("pressure_curve", "const")
            .put("line_style", "solid")
            .put("line_cap", "straight")
        val raw = JSONObject().put(
            "brushstroke",
            JSONObject()
                .put(
                    "path",
                    JSONObject().put("start", start).put("segments", segments),
                )
                .put("style", JSONObject().put("smooth", style)),
        )
        val layer: Any = if (stroke.tool == "highlighter") {
            "highlighter"
        } else {
            JSONObject().put("user_layer", 0)
        }
        return raw to layer
    }

    private fun convertText(
        text: Text,
        offsetY: Double,
        scale: Double,
    ): Pair<JSONObject, Any>? {
        if (text.text.isEmpty()) return null
        val style = JSONObject()
            .put("font_family", mapFont(text.font))
            .put("font_size", text.size * scale)
            .put("font_weight", 400)
            .put("font_style", "regular")
            .put("color", colorJson(text.color))
            .put("max_width", 800.0)
            .put("alignment", "start")
            .put("ranged_text_attributes", JSONArray())
        val affine = JSONArray()
            .put(1).put(0).put(0).put(1)
            .put(text.x * scale)
            .put(text.y * scale + offsetY)
        val raw = JSONObject().put(
            "textstroke",
            JSONObject()
                .put("text", text.text)
                .put("affine", affine)
                .put("text_style", style),
        )
        return raw to JSONObject().put("user_layer", 0)
    }

    private fun convertImage(
        image: Image,
        offsetY: Double,
        scale: Double,
    ): Pair<JSONObject, Any>? {
        val bytes = runCatching { Base64.getDecoder().decode(image.data) }.getOrNull()
            ?: return null
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return null
        val width = decoded.width
        val height = decoded.height
        if (width <= 0 || height <= 0) return null
        val longest = max(width, height)
        if (longest > MAX_IMAGE_DIMENSION) {
            val factor = MAX_IMAGE_DIMENSION.toFloat() / longest
            val scaled = Bitmap.createScaledBitmap(
                decoded,
                max(1, (width * factor).toInt()),
                max(1, (height * factor).toInt()),
                true,
            )
            if (scaled !== decoded) decoded.recycle()
            return encodeBitmap(scaled, image, offsetY, scale).also { scaled.recycle() }
        }
        return encodeBitmap(decoded, image, offsetY, scale).also { decoded.recycle() }
    }

    private fun encodeBitmap(
        bitmap: Bitmap,
        image: Image,
        offsetY: Double,
        scale: Double,
    ): Pair<JSONObject, Any>? {
        val buffer = ByteBuffer.allocate(bitmap.width * bitmap.height * 4)
        bitmap.copyPixelsToBuffer(buffer)
        val encoded = Base64.getEncoder().encodeToString(buffer.array())
        val left = image.left * scale
        val top = image.top * scale + offsetY
        val right = image.right * scale
        val bottom = image.bottom * scale + offsetY
        val halfExtents = JSONArray()
            .put((right - left) / 2.0)
            .put((bottom - top) / 2.0)
        val affine = JSONArray()
            .put(1).put(0).put(0).put(1)
            .put((left + right) / 2.0)
            .put((top + bottom) / 2.0)
        val raw = JSONObject().put(
            "bitmapimage",
            JSONObject()
                .put(
                    "image",
                    JSONObject()
                        .put("data", encoded)
                        .put("pixel_width", bitmap.width)
                        .put("pixel_height", bitmap.height),
                )
                .put(
                    "rectangle",
                    JSONObject()
                        .put("cuboid", JSONObject().put("half_extents", halfExtents))
                        .put("affine", affine),
                ),
        )
        return raw to "image"
    }

    private fun element(x: Double, y: Double, pressure: Double): JSONObject =
        JSONObject()
            .put("pos", JSONArray().put(x).put(y))
            .put("pressure", pressure)

    private fun mapFont(font: String): String = when (font.lowercase()) {
        "sans", "sans-serif", "helvetica", "arial" -> "sans-serif"
        "serif", "times", "times new roman" -> "serif"
        "mono", "monospace", "courier" -> "monospace"
        else -> "sans-serif"
    }

    private fun parseColor(value: String?): Int {
        if (value == null) return 0xFF000000.toInt()
        val named = when (value.lowercase()) {
            "black" -> 0x000000FFL
            "blue" -> 0x3333CCFFL
            "red" -> 0xFF0000FFL
            "green" -> 0x008000FFL
            "gray" -> 0x808080FFL
            "lightblue" -> 0x80C0FFFFL
            "lightgreen" -> 0x00FF00FFL
            "magenta" -> 0xFF00FFFFL
            "orange" -> 0xFFC080FFL
            "yellow" -> 0xFFFF80FFL
            "white" -> 0xFFFFFFFFL
            else -> null
        }
        val rgb = named ?: run {
            val hex = value.trim().replace("#", "")
            val parsed = hex.toLongOrNull(16) ?: 0x000000FFL
            if (hex.length <= 6) (0xFF000000L or parsed) else parsed
        }
        val red = ((rgb ushr 24) and 0xFF).toInt()
        val green = ((rgb ushr 16) and 0xFF).toInt()
        val blue = ((rgb ushr 8) and 0xFF).toInt()
        val alpha = (rgb and 0xFF).toInt()
        return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun decompress(bytes: ByteArray): ByteArray {
        val gzip = bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
        if (!gzip) return bytes
        return GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    }
}
