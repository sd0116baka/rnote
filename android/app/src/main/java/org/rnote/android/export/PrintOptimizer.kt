package org.rnote.android.export

import org.json.JSONObject
import org.rnote.android.model.Element
import org.rnote.android.model.colorJson
import org.rnote.android.model.rgba
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Print optimization, mirroring the desktop rules: the background becomes
 * white, the pattern keeps its color on bright backgrounds and gets an
 * inverted brightness on dark ones, and every stroke color is replaced by the
 * darker of the original and the brightness inverted color.
 */
object PrintOptimizer {
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun backgroundColors(background: JSONObject): Pair<Int, Int> {
        val color = rgba(background.optJSONObject("color"), WHITE) ?: WHITE
        val patternColor = rgba(background.optJSONObject("pattern_color"), 0xFFC9D8E8.toInt())
            ?: 0xFFC9D8E8.toInt()
        val adjustedPattern = if (luma(color) > 0.5f) patternColor else invertBrightness(patternColor)
        return WHITE to adjustedPattern
    }

    fun adjustElements(elements: List<Element>): List<Element> = elements.map { element ->
        val raw = runCatching { JSONObject(element.raw.toString()) }.getOrNull() ?: return@map element
        when (element.kind) {
            "brushstroke" -> adjustStyle(raw.optJSONObject("brushstroke"))
            "shapestroke" -> adjustStyle(raw.optJSONObject("shapestroke"))
            "textstroke" -> {
                val textStyle = raw.optJSONObject("textstroke")?.optJSONObject("text_style")
                textStyle?.optJSONObject("color")?.let { color ->
                    textStyle.put("color", colorJson(darkest(rgba(color, 0xFF000000.toInt())
                        ?: 0xFF000000.toInt())))
                }
            }
        }
        Element(raw, element.layer)
    }

    private fun adjustStyle(body: JSONObject?) {
        if (body == null) return
        val style = body.optJSONObject("style") ?: return
        for (variant in listOf("smooth", "rough", "textured")) {
            val options = style.optJSONObject(variant) ?: continue
            options.optJSONObject("stroke_color")?.let { color ->
                options.put("stroke_color", colorJson(darkest(rgba(color, 0xFF000000.toInt())
                    ?: 0xFF000000.toInt())))
            }
            options.optJSONObject("fill_color")?.let { color ->
                val value = rgba(color, 0) ?: 0
                if (value ushr 24 != 0) {
                    options.put("fill_color", colorJson(darkest(value)))
                }
            }
        }
    }

    /** The darker of the color and its brightness inversion. */
    fun darkest(color: Int): Int {
        val inverted = invertBrightness(color)
        return if (luma(inverted) < luma(color)) inverted else color
    }

    /**
     * Inverts the brightness while keeping the hue: light colors become dark
     * and dark colors become light. This approximates the desktop Okhwba
     * brightness inversion used for print optimization.
     */
    fun invertBrightness(color: Int): Int {
        val alpha = color ushr 24
        val currentLuma = luma(color)
        if (currentLuma < 0.0001f) return color
        val scale = ((1f - currentLuma) / currentLuma).coerceIn(0f, 32f)
        fun channel(shift: Int): Int =
            (((color ushr shift and 0xFF) * scale).toInt()).coerceIn(0, 255)
        return (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    fun luma(color: Int): Float {
        val red = (color ushr 16 and 0xFF) / 255f
        val green = (color ushr 8 and 0xFF) / 255f
        val blue = (color and 0xFF) / 255f
        return 0.299f * red + 0.587f * green + 0.114f * blue
    }
}
