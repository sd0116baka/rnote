package org.rnote.android.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import android.util.LruCache
import org.rnote.android.model.Element
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Draws bitmap image objects. Upstream stores the pixels as base64 RGBA data
 * plus a rectangle with the pixel size and an affine placement.
 */
object ImageRenderer {
    private val cache = object : LruCache<Long, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.byteCount
    }

    fun bitmap(element: Element): Bitmap? {
        if (element.kind != "bitmapimage") return null
        cache.get(element.id)?.let { return it }
        val data = element.imageBase64 ?: return null
        val width = element.imagePixelWidth
        val height = element.imagePixelHeight
        if (width <= 0 || height <= 0 || width > 20000 || height > 20000) return null
        val bytes = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: return null
        if (bytes.size.toLong() != width.toLong() * height.toLong() * 4L) return null
        val bitmap = runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                it.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
            }
        }.getOrNull() ?: return null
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

    /** PNG data URI content for SVG export. */
    fun pngBase64(element: Element): String? {
        val bitmap = bitmap(element) ?: return null
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return null
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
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
