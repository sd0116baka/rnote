package org.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore
import org.rnote.android.model.Element
import kotlin.math.roundToInt

/**
 * Renders vector image objects. The SVG is converted to flat Android paths by
 * the Rust core so the canvas and the PDF export stay vector. SVGs with
 * gradients, images or filters fall back to a resvg rasterization.
 */
object SvgRenderer {
    private const val MAX_DIMENSION = 1024

    private sealed interface PaintSpec
    private data class ColorSpec(val color: Int) : PaintSpec

    private class GradientSpec(
        val type: String,
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val radius: Float,
        val cx: Float,
        val cy: Float,
        val fx: Float,
        val fy: Float,
        val focalRadius: Float,
        val stops: List<Pair<Float, Int>>,
        val spread: Shader.TileMode,
        val transform: Matrix?,
    ) : PaintSpec {
        val shader: Shader? by lazy { buildShader() }

        private fun buildShader(): Shader? {
            if (stops.size < 2) return null
            val colors = IntArray(stops.size) { stops[it].second }
            val positions = FloatArray(stops.size) { stops[it].first }
            val created = runCatching {
                if (type == "linear") {
                    LinearGradient(x1, y1, x2, y2, colors, positions, spread)
                } else {
                    // Two centre shader so the SVG focal point (fx, fy) works.
                    val longColors = LongArray(colors.size) { index ->
                        android.graphics.Color.pack(colors[index])
                    }
                    RadialGradient(
                        cx,
                        cy,
                        radius.coerceAtLeast(0.01f),
                        fx,
                        fy,
                        focalRadius,
                        longColors,
                        positions,
                        spread,
                    )
                }
            }.getOrNull() ?: return null
            transform?.let { created.setLocalMatrix(it) }
            return created
        }
    }

    private class VectorImage(
        val bitmap: Bitmap,
        val width: Float,
        val height: Float,
        val transform: Matrix?,
    )

    private class VectorCommand(
        val path: Path,
        val image: VectorImage?,
        val fill: PaintSpec?,
        val stroke: PaintSpec?,
        val width: Float,
        val cap: Paint.Cap,
        val join: Paint.Join,
        val miter: Float,
        val dash: FloatArray?,
        val dashOffset: Float,
        val evenOdd: Boolean,
    )

    private class VectorResult(val commands: List<VectorCommand>)

    private val vectorCache = HashMap<Long, VectorResult?>()
    private val bitmapCache = object : LruCache<Long, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
    }

    fun draw(canvas: Canvas, element: Element) {
        val vector = vectorCommands(element)
        if (vector != null && vector.commands.isNotEmpty()) {
            drawVector(canvas, element, vector)
            return
        }
        drawBitmap(canvas, element)
    }

    private fun vectorCommands(element: Element): VectorResult? {
        if (vectorCache.containsKey(element.id)) return vectorCache[element.id]
        val svg = element.svgData ?: return null
        val result = NativeCore.svgPaths(svg)
        val value = if (result == null || result.optBoolean("fallback", false)) {
            null
        } else {
            VectorResult(parseCommands(result.optJSONArray("commands")))
        }
        vectorCache[element.id] = value
        return value
    }

    private fun parseCommands(items: JSONArray?): List<VectorCommand> {
        if (items == null) return emptyList()
        val commands = ArrayList<VectorCommand>(items.length())
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val image = parseImage(item)
            val path = parsePath(item.optJSONArray("path") ?: org.json.JSONArray()) ?: Path()
            if (image == null && item.optJSONArray("path") == null) continue
            commands.add(
                VectorCommand(
                    path = path,
                    image = image,
                    fill = parsePaint(item.opt("fill")),
                    stroke = parsePaint(item.opt("stroke")),
                    width = item.optDouble("width", 1.0).toFloat(),
                    cap = when (item.optString("cap")) {
                        "round" -> Paint.Cap.ROUND
                        "square" -> Paint.Cap.SQUARE
                        else -> Paint.Cap.BUTT
                    },
                    join = when (item.optString("join")) {
                        "round" -> Paint.Join.ROUND
                        "bevel" -> Paint.Join.BEVEL
                        else -> Paint.Join.MITER
                    },
                    miter = item.optDouble("miter", 4.0).toFloat(),
                    dash = item.optJSONArray("dash")?.let { values ->
                        FloatArray(values.length()) {
                            values.optDouble(it, 0.0).toFloat()
                        }.takeIf { array -> array.any { it > 0f } }
                    },
                    dashOffset = item.optDouble("dashOffset", 0.0).toFloat(),
                    evenOdd = item.optBoolean("evenOdd", false),
                ),
            )
        }
        return commands
    }

    private fun parsePath(segments: JSONArray): Path? {
        if (segments.length() == 0) return null
        val path = Path()
        for (index in 0 until segments.length()) {
            val segment = segments.optJSONArray(index) ?: continue
            when (segment.optInt(0, -1)) {
                0 -> path.moveTo(segment.optDouble(1, 0.0).toFloat(), segment.optDouble(2, 0.0).toFloat())
                1 -> path.lineTo(segment.optDouble(1, 0.0).toFloat(), segment.optDouble(2, 0.0).toFloat())
                2 -> path.quadTo(
                    segment.optDouble(1, 0.0).toFloat(),
                    segment.optDouble(2, 0.0).toFloat(),
                    segment.optDouble(3, 0.0).toFloat(),
                    segment.optDouble(4, 0.0).toFloat(),
                )
                3 -> path.cubicTo(
                    segment.optDouble(1, 0.0).toFloat(),
                    segment.optDouble(2, 0.0).toFloat(),
                    segment.optDouble(3, 0.0).toFloat(),
                    segment.optDouble(4, 0.0).toFloat(),
                    segment.optDouble(5, 0.0).toFloat(),
                    segment.optDouble(6, 0.0).toFloat(),
                )
                4 -> path.close()
            }
        }
        return path
    }

    private fun drawVector(canvas: Canvas, element: Element, vector: VectorResult) {
        val width = element.svgIntrinsicSize[0]
        val height = element.svgIntrinsicSize[1]
        if (width <= 0f || height <= 0f) return
        val halfWidth = element.imageHalfExtents[0]
        val halfHeight = element.imageHalfExtents[1]
        canvas.save()
        canvas.concat(matrixOf(element))
        canvas.scale((halfWidth * 2f) / width, (halfHeight * 2f) / height)
        canvas.translate(-width / 2f, -height / 2f)
        for (command in vector.commands) {
            val image = command.image
            if (image != null) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.save()
                image.transform?.let(canvas::concat)
                canvas.drawBitmap(
                    image.bitmap,
                    null,
                    android.graphics.RectF(0f, 0f, image.width, image.height),
                    paint,
                )
                canvas.restore()
                continue
            }
            command.fill?.let { spec ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.style = Paint.Style.FILL
                if (!applyPaint(spec, paint)) return@let
                val path = if (command.evenOdd) {
                    Path(command.path).also { it.fillType = Path.FillType.EVEN_ODD }
                } else {
                    command.path
                }
                canvas.drawPath(path, paint)
            }
            command.stroke?.let { spec ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.style = Paint.Style.STROKE
                if (!applyPaint(spec, paint)) return@let
                paint.strokeWidth = command.width
                paint.strokeCap = command.cap
                paint.strokeJoin = command.join
                paint.strokeMiter = command.miter
                if (command.dash != null) {
                    paint.pathEffect = DashPathEffect(command.dash, command.dashOffset)
                }
                canvas.drawPath(command.path, paint)
            }
        }
        canvas.restore()
    }

    private fun drawBitmap(canvas: Canvas, element: Element) {
        val bitmap = bitmap(element) ?: return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val halfWidth = element.imageHalfExtents[0]
        val halfHeight = element.imageHalfExtents[1]
        canvas.save()
        canvas.concat(matrixOf(element))
        canvas.drawBitmap(
            bitmap,
            null,
            android.graphics.RectF(-halfWidth, -halfHeight, halfWidth, halfHeight),
            paint,
        )
        canvas.restore()
    }

    private fun bitmap(element: Element): Bitmap? {
        bitmapCache.get(element.id)?.let { return it }
        val svg = element.svgData ?: return null
        val png = NativeCore.svgPng(svg, MAX_DIMENSION) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
        bitmapCache.put(element.id, bitmap)
        return bitmap
    }

    private fun matrixOf(element: Element): Matrix {
        val affine = element.imageAffine
        return Matrix().apply {
            setValues(
                floatArrayOf(
                    affine[0], affine[2], affine[4],
                    affine[1], affine[3], affine[5],
                    0f, 0f, 1f,
                ),
            )
        }
    }

    private fun applyPaint(spec: PaintSpec, paint: Paint): Boolean = when (spec) {
        is ColorSpec -> {
            paint.color = spec.color
            true
        }
        is GradientSpec -> {
            val shader = spec.shader ?: return false
            paint.shader = shader
            true
        }
    }

    private fun parseImage(item: JSONObject): VectorImage? {
        val encoded = item.optString("image").takeIf { it.isNotEmpty() } ?: return null
        val bytes = runCatching { java.util.Base64.getDecoder().decode(encoded) }.getOrNull()
            ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val matrix = item.optJSONArray("transform")?.takeIf { it.length() >= 6 }?.let { values ->
            Matrix().apply {
                setValues(
                    floatArrayOf(
                        values.optDouble(0, 1.0).toFloat(),
                        values.optDouble(2, 0.0).toFloat(),
                        values.optDouble(4, 0.0).toFloat(),
                        values.optDouble(1, 0.0).toFloat(),
                        values.optDouble(3, 1.0).toFloat(),
                        values.optDouble(5, 0.0).toFloat(),
                        0f, 0f, 1f,
                    ),
                )
            }
        }
        return VectorImage(
            bitmap = bitmap,
            width = item.optDouble("width", bitmap.width.toDouble()).toFloat(),
            height = item.optDouble("height", bitmap.height.toDouble()).toFloat(),
            transform = matrix,
        )
    }

    private fun parsePaint(value: Any?): PaintSpec? = when (value) {
        is JSONArray -> color(value)?.let(::ColorSpec)
        is JSONObject -> gradient(value)
        else -> null
    }

    private fun color(values: JSONArray?): Int? {
        if (values == null || values.length() < 4) return null
        fun channel(index: Int): Int =
            (values.optDouble(index, 0.0).coerceIn(0.0, 1.0) * 255.0).roundToInt()
        return (channel(3) shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }

    private fun gradient(value: JSONObject): GradientSpec? {
        val type = value.optString("type")
        if (type != "linear" && type != "radial") return null
        val rawStops = value.optJSONArray("stops") ?: return null
        val stops = ArrayList<Pair<Float, Int>>(rawStops.length())
        for (index in 0 until rawStops.length()) {
            val stop = rawStops.optJSONArray(index) ?: continue
            if (stop.length() < 5) continue
            fun channel(offset: Int): Int =
                (stop.optDouble(offset, 0.0).coerceIn(0.0, 1.0) * 255.0).roundToInt()
            val argb = (channel(4) shl 24) or (channel(1) shl 16) or (channel(2) shl 8) or channel(3)
            stops.add(stop.optDouble(0, 0.0).toFloat() to argb)
        }
        if (stops.size < 2) return null
        val spread = when (value.optString("spread")) {
            "reflect" -> Shader.TileMode.MIRROR
            "repeat" -> Shader.TileMode.REPEAT
            else -> Shader.TileMode.CLAMP
        }
        val matrix = value.optJSONArray("transform")?.takeIf { it.length() >= 6 }?.let { values ->
            Matrix().apply {
                setValues(
                    floatArrayOf(
                        values.optDouble(0, 1.0).toFloat(),
                        values.optDouble(2, 0.0).toFloat(),
                        values.optDouble(4, 0.0).toFloat(),
                        values.optDouble(1, 0.0).toFloat(),
                        values.optDouble(3, 1.0).toFloat(),
                        values.optDouble(5, 0.0).toFloat(),
                        0f, 0f, 1f,
                    ),
                )
            }
        }
        return GradientSpec(
            type = type,
            x1 = value.optDouble("x1", 0.0).toFloat(),
            y1 = value.optDouble("y1", 0.0).toFloat(),
            x2 = value.optDouble("x2", 1.0).toFloat(),
            y2 = value.optDouble("y2", 0.0).toFloat(),
            radius = value.optDouble("r", 1.0).toFloat(),
            cx = value.optDouble("cx", 0.0).toFloat(),
            cy = value.optDouble("cy", 0.0).toFloat(),
            fx = value.optDouble("fx", value.optDouble("cx", 0.0)).toFloat(),
            fy = value.optDouble("fy", value.optDouble("cy", 0.0)).toFloat(),
            focalRadius = value.optDouble("fr", 0.0).toFloat(),
            stops = stops,
            spread = spread,
            transform = matrix,
        )
    }
}
