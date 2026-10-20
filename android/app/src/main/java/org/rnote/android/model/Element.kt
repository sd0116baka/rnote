package org.rnote.android.model

import com.google.gson.JsonElement
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

/**
 * One entry of the upstream stroke store. The raw JSON is kept exactly as read
 * so unknown object kinds survive a save. Android renders brush and shape
 * strokes through the native core and shows a labeled placeholder for object
 * kinds it cannot draw yet.
 */
class Element(
    raw: JSONObject,
    layer: Any = JSONObject().put("user_layer", 0),
    val id: Long = nextId(),
    source: JsonElement? = null,
) {
    /**
     * The value exactly as it was read from the file, kept until the element
     * changes. Saving and composing use it, so large numbers stay exact.
     */
    var source: JsonElement? = source
        private set

    var raw: JSONObject = raw
        set(value) {
            field = value
            source = null
            rebuild()
        }

    var layer: Any = layer
        set(value) {
            field = value
            revision++
        }

    var kind: String = "unknown"
        private set
    var supported: Boolean = true
        private set
    var strokeWidth: Float = 2f
        private set
    var strokeColor: Int = 0xFF000000.toInt()
        private set
    var fillColor: Int? = null
        private set
    var constantWidth: Boolean = false
        private set
    var ink: List<InkPoint> = emptyList()
        private set
    private var calculatedBounds: Bounds = Bounds(0f, 0f, 100f, 40f)

    /**
     * Bounds measured from the shared text layout once it has been shaped on
     * the device. Hit testing and selection use it instead of the estimate.
     */
    var layoutBounds: Bounds? = null

    val bounds: Bounds
        get() = layoutBounds ?: calculatedBounds
    var text: String = ""
        private set
    var textFontSize: Float = 32f
        private set
    var textColor: Int = 0xFF000000.toInt()
        private set
    var textBold: Boolean = false
        private set
    var textItalic: Boolean = false
        private set
    var textAlignment: String = "start"
        private set
    var textMaxWidth: Float = 600f
        private set
    var textAffine: FloatArray = TextTransform.IDENTITY.copyOf()
        private set
    var imageBase64: String? = null
        private set
    var imagePixelWidth: Int = 0
        private set
    var imagePixelHeight: Int = 0
        private set
    var imageAffine: FloatArray = TextTransform.IDENTITY.copyOf()
        private set
    var imageHalfExtents: FloatArray = floatArrayOf(0f, 0f)
        private set
    var svgData: String? = null
        private set
    var svgIntrinsicSize: FloatArray = floatArrayOf(0f, 0f)
        private set

    /** Increments whenever geometry or layer changes. Used for render caches. */
    var revision: Long = 0
        private set

    init {
        rebuild()
    }

    fun rebuild() {
        revision++
        layoutBounds = null
        ink = emptyList()
        supported = true
        kind = raw.keys().asSequence().firstOrNull() ?: "unknown"
        val body = raw.optJSONObject(kind) ?: JSONObject()
        val styles = body.optJSONObject("style") ?: JSONObject()
        val style = styles.optJSONObject("smooth") ?: styles.optJSONObject("rough")
            ?: styles.optJSONObject("textured") ?: JSONObject()
        strokeWidth = style.optDouble("stroke_width", 2.0).toFloat()
        strokeColor = rgba(style.optJSONObject("stroke_color")) ?: 0xFF000000.toInt()
        fillColor = style.optJSONObject("fill_color")?.let(::rgba)
        constantWidth = style.optString("pressure_curve", "linear") == "const"

        when (kind) {
            "brushstroke" -> {
                ink = readBrushInk(body.optJSONObject("path"))
                calculatedBounds = if (ink.isEmpty()) Bounds(0f, 0f, 1f, 1f)
                else Bounds.ofPoints(ink).expanded(maxOf(strokeWidth / 2f, 1f))
            }
            "shapestroke" -> {
                val shape = body.optJSONObject("shape") ?: JSONObject()
                val points = mutableListOf<InkPoint>()
                collectPoints(shape, points)
                addShapeExtents(shape, points)
                calculatedBounds = if (points.isEmpty()) Bounds(0f, 0f, 1f, 1f)
                else Bounds.ofPoints(points).expanded(maxOf(strokeWidth / 2f, 1f))
            }
            "bitmapimage" -> {
                supported = true
                val image = body.optJSONObject("image") ?: JSONObject()
                imageBase64 = image.optString("data").takeIf { it.isNotEmpty() }
                imagePixelWidth = image.optInt("pixel_width", 0)
                imagePixelHeight = image.optInt("pixel_height", 0)
                val rectangle = body.optJSONObject("rectangle") ?: JSONObject()
                imageAffine = TextTransform.affineOf(rectangle)
                val half = rectangle.optJSONObject("cuboid")?.optJSONArray("half_extents")
                imageHalfExtents = floatArrayOf(
                    half?.optDouble(0, 1.0)?.toFloat() ?: 1f,
                    half?.optDouble(1, 1.0)?.toFloat() ?: 1f,
                )
                calculatedBounds = rectangleBounds(imageAffine, imageHalfExtents)
            }
            "vectorimage" -> {
                supported = true
                svgData = body.optString("svg_data").takeIf { it.isNotEmpty() }
                val intrinsic = body.optJSONArray("intrinsic_size")
                svgIntrinsicSize = floatArrayOf(
                    intrinsic?.optDouble(0, 1.0)?.toFloat() ?: 1f,
                    intrinsic?.optDouble(1, 1.0)?.toFloat() ?: 1f,
                )
                val rectangle = body.optJSONObject("rectangle") ?: JSONObject()
                imageAffine = TextTransform.affineOf(rectangle)
                val half = rectangle.optJSONObject("cuboid")?.optJSONArray("half_extents")
                imageHalfExtents = floatArrayOf(
                    half?.optDouble(0, 1.0)?.toFloat() ?: 1f,
                    half?.optDouble(1, 1.0)?.toFloat() ?: 1f,
                )
                calculatedBounds = rectangleBounds(imageAffine, imageHalfExtents)
            }
            "textstroke" -> {
                supported = true
                text = body.optString("text", "")
                val style = body.optJSONObject("text_style") ?: JSONObject()
                textFontSize = style.optDouble("font_size", 32.0).toFloat().coerceIn(1f, 512f)
                textColor = rgba(style.optJSONObject("color")) ?: 0xFF000000.toInt()
                val weight = style.optInt("font_weight", 400)
                textBold = weight >= 600
                textItalic = style.optString("font_style", "regular").let {
                    it == "italic" || it == "oblique"
                }
                textAlignment = style.optString("alignment", "start")
                textMaxWidth = style.optDouble("max_width", 600.0).toFloat()
                textAffine = TextTransform.affineOf(body)
                calculatedBounds = textBounds()
            }
            else -> {
                val rect = body.optJSONObject("rectangle")
                val half = rect?.optJSONObject("cuboid")?.optJSONArray("half_extents")
                val affine = rect?.optJSONArray("affine")
                if (half != null && half.length() == 2) {
                    val hx = half.optDouble(0, 50.0).toFloat()
                    val hy = half.optDouble(1, 20.0).toFloat()
                    val tx = affine?.takeIf { it.length() == 6 }?.optDouble(4, 0.0)
                        ?.toFloat() ?: 0f
                    val ty = affine?.takeIf { it.length() == 6 }?.optDouble(5, 0.0)
                        ?.toFloat() ?: 0f
                    calculatedBounds = Bounds(tx - hx, ty - hy, tx + hx, ty + hy)
                } else {
                    val affine = body.optJSONArray("affine")
                    val tx = affine?.takeIf { it.length() == 6 }?.optDouble(4, 30.0)
                        ?.toFloat() ?: 30f
                    val ty = affine?.takeIf { it.length() == 6 }?.optDouble(5, 20.0)
                        ?.toFloat() ?: 20f
                    calculatedBounds = Bounds(tx, ty, tx + 100f, ty + 40f)
                }
                supported = false
            }
        }
    }

    private fun rectangleBounds(affine: FloatArray, halfExtents: FloatArray): Bounds {
        val corners = listOf(
            TextTransform.applyPoint(affine, -halfExtents[0], -halfExtents[1]),
            TextTransform.applyPoint(affine, halfExtents[0], -halfExtents[1]),
            TextTransform.applyPoint(affine, halfExtents[0], halfExtents[1]),
            TextTransform.applyPoint(affine, -halfExtents[0], halfExtents[1]),
        )
        return Bounds(
            corners.minOf { it[0] },
            corners.minOf { it[1] },
            corners.maxOf { it[0] },
            corners.maxOf { it[1] },
        )
    }

    /** Approximate axis aligned bounds of the text, including the affine. */
    private fun textBounds(): Bounds {
        if (text.isEmpty()) return Bounds(0f, 0f, 1f, 1f)
        val lines = TextLayout.wrap(text, textFontSize, textMaxWidth)
        val localWidth = TextLayout.localWidth(lines, textFontSize, textMaxWidth)
        val localHeight = maxOf(1f, lines.size * textFontSize * TextLayout.LINE_HEIGHT)
        val corners = listOf(
            TextTransform.applyPoint(textAffine, 0f, 0f),
            TextTransform.applyPoint(textAffine, localWidth, 0f),
            TextTransform.applyPoint(textAffine, localWidth, localHeight),
            TextTransform.applyPoint(textAffine, 0f, localHeight),
        )
        return Bounds(
            corners.minOf { it[0] },
            corners.minOf { it[1] },
            corners.maxOf { it[0] },
            corners.maxOf { it[1] },
        )
    }

    /** Copy with a new text, keeping the affine and the text style. */
    fun withText(value: String): Element {
        val copy = JSONObject(raw.toString())
        copy.getJSONObject("textstroke").put("text", value)
        return Element(copy, layer)
    }

    /** Payload for the native core and for saving. */
    fun payload(): String = source?.toString() ?: raw.toString()

    /**
     * Copy with a different brush path. The style subtree, including values
     * such as a `u64` seed, comes from [source] when it exists.
     */
    fun withBrushPath(path: JSONObject): Element {
        val nextRaw = JSONObject(raw.toString())
        nextRaw.getJSONObject("brushstroke").put("path", path)
        val nextSource = source?.let { value ->
            runCatching {
                val copy = value.deepCopy()
                copy.asJsonObject.getAsJsonObject("brushstroke")
                    .add("path", RawJson.parseElement(path.toString()))
                copy
            }.getOrNull()
        }
        return Element(nextRaw, layer, source = nextSource)
    }

    /** True when the stroke or its placeholder area is close enough to the point. */
    fun hit(x: Float, y: Float, tolerance: Float): Boolean {
        val reach = maxOf(strokeWidth / 2f, 1f) + tolerance
        if (!bounds.expanded(reach).contains(x, y)) return false
        if (ink.size >= 2) {
            for (i in 1 until ink.size) {
                if (distanceToSegment(x, y, ink[i - 1], ink[i]) <= reach) return true
            }
            return false
        }
        if (ink.size == 1) {
            return hypot(x - ink[0].x, y - ink[0].y) <= reach
        }
        // Shapes and preserved unknown objects fall back to their bounds.
        return bounds.expanded(tolerance).contains(x, y)
    }

    companion object {
        private var ids = 0L
        fun nextId(): Long = ++ids

        private fun distanceToSegment(x: Float, y: Float, a: InkPoint, b: InkPoint): Double {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val lengthSquared = dx * dx + dy * dy
            if (lengthSquared <= 0.0001f) return hypot((x - a.x).toDouble(), (y - a.y).toDouble())
            val t = (((x - a.x) * dx + (y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
            return hypot((x - (a.x + t * dx)).toDouble(), (y - (a.y + t * dy)).toDouble())
        }

        private fun readPoint(json: JSONObject?): InkPoint? {
            val pos = json?.optJSONArray("pos") ?: return null
            if (pos.length() < 2) return null
            return InkPoint(
                pos.optDouble(0, 0.0).toFloat(),
                pos.optDouble(1, 0.0).toFloat(),
                json.optDouble("pressure", 0.5).toFloat().coerceIn(0f, 1f),
            )
        }

        private fun readBrushInk(path: JSONObject?): List<InkPoint> {
            if (path == null) return emptyList()
            val start = readPoint(path.optJSONObject("start")) ?: return emptyList()
            val ink = mutableListOf(start)
            val segments = path.optJSONArray("segments") ?: return ink
            for (i in 0 until segments.length()) {
                val segment = segments.optJSONObject(i) ?: continue
                val key = segment.keys().asSequence().firstOrNull() ?: continue
                val body = segment.optJSONObject(key) ?: continue
                val end = readPoint(body.optJSONObject("end")) ?: continue
                val previous = ink.last()
                when (key) {
                    "quadbezto", "cubbezto" -> {
                        val cp1 = readPoint(body.optJSONObject("cp"))
                            ?: readPoint(body.optJSONObject("cp1"))
                            ?: previous
                        val cp2 = if (key == "cubbezto") readPoint(body.optJSONObject("cp2")) ?: end
                        else null
                        for (step in 1..16) {
                            val t = step / 16.0
                            val u = 1 - t
                            val px: Double
                            val py: Double
                            if (cp2 == null) {
                                px = u * u * previous.x + 2 * u * t * cp1.x + t * t * end.x
                                py = u * u * previous.y + 2 * u * t * cp1.y + t * t * end.y
                            } else {
                                px = u * u * u * previous.x + 3 * u * u * t * cp1.x +
                                    3 * u * t * t * cp2.x + t * t * t * end.x
                                py = u * u * u * previous.y + 3 * u * u * t * cp1.y +
                                    3 * u * t * t * cp2.y + t * t * t * end.y
                            }
                            val pressure = previous.pressure * (1 - t) + end.pressure * t
                            ink.add(InkPoint(px.toFloat(), py.toFloat(), pressure.toFloat()))
                        }
                    }
                    else -> ink.add(end)
                }
            }
            return ink
        }

        /** Collects candidate points so bounds are sensible even for advanced shapes. */
        private fun collectPoints(value: Any?, out: MutableList<InkPoint>) {
            when (value) {
                is JSONObject -> {
                    for (key in value.keys()) {
                        collectPoints(value.opt(key), out)
                    }
                }
                is JSONArray -> {
                    if (value.length() == 2 &&
                        value.opt(0) is Number && value.opt(1) is Number
                    ) {
                        out.add(
                            InkPoint(
                                value.optDouble(0, 0.0).toFloat(),
                                value.optDouble(1, 0.0).toFloat(),
                                1f,
                            ),
                        )
                    } else {
                        for (i in 0 until value.length()) collectPoints(value.opt(i), out)
                    }
                }
            }
        }

        private fun addShapeExtents(shape: JSONObject, points: MutableList<InkPoint>) {
            val kind = shape.keys().asSequence().firstOrNull() ?: return
            val body = shape.optJSONObject(kind) ?: return
            val affine = body.optJSONArray("affine")
            val tx = affine?.takeIf { it.length() == 6 }?.optDouble(4, 0.0)?.toFloat() ?: 0f
            val ty = affine?.takeIf { it.length() == 6 }?.optDouble(5, 0.0)?.toFloat() ?: 0f
            val half = when (kind) {
                "rect" -> body.optJSONObject("cuboid")?.optJSONArray("half_extents")
                "ellipse" -> body.optJSONArray("radii")
                else -> null
            }
            if (half != null && half.length() == 2) {
                val hx = half.optDouble(0, 0.0).toFloat()
                val hy = half.optDouble(1, 0.0).toFloat()
                points.add(InkPoint(tx - hx, ty - hy, 1f))
                points.add(InkPoint(tx + hx, ty + hy, 1f))
            }
        }
    }
}
