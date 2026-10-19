package org.rnote.android.canvas

import org.rnote.android.model.Bounds
import kotlin.math.max
import kotlin.math.min

/**
 * Document-to-screen camera. World units are dp and screen values are px:
 * `screen = world * zoom * density + offset`. Pure Kotlin so JVM tests can
 * cover the transform without the Android framework.
 */
class Camera(
    var density: Float = 1f,
    var offsetX: Float = 0f,
    var offsetY: Float = 0f,
    zoom: Float = 1f,
) {
    var zoom: Float = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        set(value) {
            field = value.coerceIn(MIN_ZOOM, MAX_ZOOM)
        }

    fun screenToWorld(x: Float, y: Float): FloatArray {
        val scale = zoom * density
        return floatArrayOf((x - offsetX) / scale, (y - offsetY) / scale)
    }

    fun worldToScreen(x: Float, y: Float): FloatArray {
        val scale = zoom * density
        return floatArrayOf(x * scale + offsetX, y * scale + offsetY)
    }

    fun panBy(dxPx: Float, dyPx: Float) {
        offsetX += dxPx
        offsetY += dyPx
    }

    /** Zooms around a screen point and keeps the world point under it stable. */
    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        if (factor <= 0f) return
        val anchor = screenToWorld(focusX, focusY)
        zoom *= factor
        val scale = zoom * density
        offsetX = focusX - anchor[0] * scale
        offsetY = focusY - anchor[1] * scale
    }

    /** Fits the bounds into the view with a pixel margin and clamps the zoom. */
    fun fit(bounds: Bounds, viewWidthPx: Float, viewHeightPx: Float, marginPx: Float) {
        val availableWidth = max(1f, viewWidthPx - 2f * marginPx)
        val availableHeight = max(1f, viewHeightPx - 2f * marginPx)
        val width = max(bounds.width * density, 0.001f)
        val height = max(bounds.height * density, 0.001f)
        zoom = min(availableWidth / width, availableHeight / height)
        val centerX = (bounds.minX + bounds.maxX) / 2f
        val centerY = (bounds.minY + bounds.maxY) / 2f
        val scale = zoom * density
        offsetX = viewWidthPx / 2f - centerX * scale
        offsetY = viewHeightPx / 2f - centerY * scale
    }

    companion object {
        const val MIN_ZOOM = 0.1f
        const val MAX_ZOOM = 8f
    }
}
