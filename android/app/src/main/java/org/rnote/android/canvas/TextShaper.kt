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
    data class Cluster(val text: String, val x: Float)
    data class Line(val baseline: Float, val top: Float, val width: Float, val clusters: List<Cluster>)
    data class Shaped(
        val width: Float,
        val height: Float,
        val lineHeight: Float,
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
        val result = NativeCore.textLayout(request)
        val shaped = result?.let { parse(it) }
        cache[element.id] = shaped
        return shaped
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
            lines = lines,
        )
    }
}
