package org.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import org.rnote.android.core.NativeCore
import org.rnote.android.model.Element

/**
 * Renders vector image objects by rasterizing their SVG with the shared Rust
 * core (resvg). The original SVG stays in the document and is exported as-is.
 */
object SvgRenderer {
    private const val MAX_DIMENSION = 1024

    private val cache = object : LruCache<Long, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
    }

    fun bitmap(element: Element): Bitmap? {
        if (element.kind != "vectorimage") return null
        cache.get(element.id)?.let { return it }
        val svg = element.svgData ?: return null
        val png = NativeCore.svgPng(svg, MAX_DIMENSION) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
        cache.put(element.id, bitmap)
        return bitmap
    }

    fun draw(canvas: Canvas, element: Element) {
        val bitmap = bitmap(element) ?: return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val halfWidth = element.imageHalfExtents[0]
        val halfHeight = element.imageHalfExtents[1]
        canvas.save()
        canvas.concat(matrixOf(element))
        canvas.drawBitmap(
            bitmap,
            null,
            RectF(-halfWidth, -halfHeight, halfWidth, halfHeight),
            paint,
        )
        canvas.restore()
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
}
