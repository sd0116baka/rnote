package org.rnote.android.canvas

import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.model.Element

/**
 * Shared text shaping: the Rust core lays the text out with cosmic-text and
 * returns baselines and cluster positions, which the canvas, the PDF export
 * and the SVG export all draw at the same coordinates.
 */
object TextShaper {
    data class Cluster(
        val text: String,
        val x: Float,
        val italic: Boolean? = null,
        val weight: Int? = null,
        val color: Int? = null,
        val fontSize: Float? = null,
        val underline: Boolean = false,
        val strikethrough: Boolean = false,
    )
    data class Line(val baseline: Float, val top: Float, val width: Float, val clusters: List<Cluster>)
    data class Shaped(
        val width: Float,
        val height: Float,
        val lineHeight: Float,
        val widestLine: Float,
        val lines: List<Line>,
    )

    private val cache = HashMap<Long, Shaped?>()

    fun shape(element: Element): Shaped? {
        if (element.kind != "textstroke" || element.text.isEmpty()) return null
        if (cache.containsKey(element.id)) return cache[element.id]
        val request = JSONObject()
            .put("text", element.text)
            .put("fontSize", element.textFontSize.toDouble())
            .put("maxWidth", element.textMaxWidth.toDouble())
            .put("weight", if (element.textBold) 700 else 400)
            .put("italic", element.textItalic)
            .put("alignment", element.textAlignment)
            .put("family", "sans-serif")
        rangedAttributes(element)?.let { request.put("ranges", it) }
        val result = NativeCore.textLayout(request)
        val shaped = result?.let { parse(it) }
        cache[element.id] = shaped
        return shaped
    }

    /** Layout bounds in document coordinates, or null when shaping failed. */
    fun bounds(element: Element): org.rnote.android.model.Bounds? {
        if (element.kind != "textstroke") return null
        val shaped = shape(element) ?: return null
        val width = shaped.widestLine.coerceAtLeast(1f)
        val height = shaped.height.coerceAtLeast(1f)
        val affine = element.textAffine
        val corners = listOf(
            applyPoint(affine, 0f, 0f),
            applyPoint(affine, width, 0f),
            applyPoint(affine, width, height),
            applyPoint(affine, 0f, height),
        )
        return org.rnote.android.model.Bounds(
            corners.minOf { it[0] },
            corners.minOf { it[1] },
            corners.maxOf { it[0] },
            corners.maxOf { it[1] },
        )
    }

    private fun applyPoint(affine: FloatArray, x: Float, y: Float): FloatArray =
        floatArrayOf(
            affine[0] * x + affine[2] * y + affine[4],
            affine[1] * x + affine[3] * y + affine[5],
        )

    /** Ranged attributes from the text style, in character offsets. */
    private fun rangedAttributes(element: Element): org.json.JSONArray? {
        val textStyle = element.raw.optJSONObject("textstroke")
            ?.optJSONObject("text_style") ?: return null
        val items = textStyle.optJSONArray("ranged_text_attributes") ?: return null
        if (items.length() == 0) return null
        val ranges = org.json.JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val range = item.optJSONObject("range") ?: continue
            val attribute = item.optJSONObject("attribute") ?: continue
            val start = range.optInt("start", 0)
            val end = range.optInt("end", 0)
            if (end <= start) continue
            val entry = JSONObject().put("start", start).put("end", end)
            when (attribute.optString("font_style")) {
                "italic", "oblique" -> entry.put("italic", true)
                "regular" -> entry.put("italic", false)
            }
            if (attribute.has("font_weight")) {
                entry.put("weight", attribute.optInt("font_weight", 400))
            }
            if (attribute.has("font_size")) {
                entry.put("fontSize", attribute.optDouble("font_size", 0.0))
            }
            if (attribute.has("font_family")) {
                entry.put("family", attribute.optString("font_family"))
            }
            attribute.optJSONObject("text_color")?.let { color ->
                entry.put(
                    "color",
                    org.json.JSONArray()
                        .put(color.optDouble("r", 0.0))
                        .put(color.optDouble("g", 0.0))
                        .put(color.optDouble("b", 0.0))
                        .put(color.optDouble("a", 1.0)),
                )
            }
            if (attribute.has("underline")) {
                entry.put("underline", attribute.optBoolean("underline"))
            }
            if (attribute.has("strikethrough")) {
                entry.put("strikethrough", attribute.optBoolean("strikethrough"))
            }
            ranges.put(entry)
        }
        return ranges.takeIf { it.length() > 0 }
    }

    private fun parse(result: JSONObject): Shaped {
        val lines = mutableListOf<Line>()
        val items = result.optJSONArray("lines")
        if (items != null) {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val clusters = mutableListOf<Cluster>()
                val clusterItems = item.optJSONArray("clusters")
                if (clusterItems != null) {
                    for (clusterIndex in 0 until clusterItems.length()) {
                        val cluster = clusterItems.optJSONObject(clusterIndex) ?: continue
                        clusters.add(
                            Cluster(
                                text = cluster.optString("text"),
                                x = cluster.optDouble("x", 0.0).toFloat(),
                                italic = if (cluster.has("italic")) {
                                    cluster.optBoolean("italic")
                                } else {
                                    null
                                },
                                weight = if (cluster.has("weight")) {
                                    cluster.optInt("weight")
                                } else {
                                    null
                                },
                                fontSize = if (cluster.has("fontSize")) {
                                    cluster.optDouble("fontSize", 0.0).toFloat()
                                } else {
                                    null
                                },
                                color = cluster.optJSONArray("color")?.let { values ->
                                    fun channel(index: Int): Int =
                                        (values.optDouble(index, 0.0).coerceIn(0.0, 1.0) * 255.0)
                                            .toInt()
                                    (channel(3) shl 24) or (channel(0) shl 16) or
                                        (channel(1) shl 8) or channel(2)
                                },
                                underline = cluster.optBoolean("underline", false),
                                strikethrough = cluster.optBoolean("strikethrough", false),
                            ),
                        )
                    }
                }
                lines.add(
                    Line(
                        baseline = item.optDouble("baseline", 0.0).toFloat(),
                        top = item.optDouble("top", 0.0).toFloat(),
                        width = item.optDouble("width", 0.0).toFloat(),
                        clusters = clusters,
                    ),
                )
            }
        }
        return Shaped(
            width = result.optDouble("width", 1.0).toFloat(),
            height = result.optDouble("height", 1.0).toFloat(),
            lineHeight = result.optDouble("lineHeight", 1.0).toFloat(),
            widestLine = result.optDouble("widestLine", 1.0).toFloat(),
            lines = lines,
        )
    }
}
