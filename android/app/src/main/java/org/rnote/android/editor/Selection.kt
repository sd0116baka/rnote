package org.rnote.android.editor

import org.rnote.android.model.Bounds
import org.rnote.android.model.Element

/** Selection shapes, matching the upstream `SelectorStyle` values. */
enum class SelectorMode {
    RECTANGLE,
    LASSO,
    SINGLE,
    INTERSECTING_PATH,
    ;

    val key: String
        get() = when (this) {
            RECTANGLE -> "rectangle"
            LASSO -> "lasso"
            SINGLE -> "single"
            INTERSECTING_PATH -> "intersecting_path"
        }

    companion object {
        fun fromKey(value: String): SelectorMode? = when (value.trim().lowercase()) {
            "rectangle", "rect" -> RECTANGLE
            "lasso", "polygon" -> LASSO
            "single", "apiece" -> SINGLE
            "intersecting_path", "intersect" -> INTERSECTING_PATH
            else -> null
        }
    }
}

/** Hit testing for the selector tool. Pure Kotlin so JVM tests cover it. */
object Selection {
    /** Elements whose bounds intersect the rectangle. */
    fun inRectangle(elements: List<Element>, rectangle: Bounds): List<Element> =
        elements.filter { it.supported && it.bounds.intersects(rectangle) }

    /** Elements with an ink sample or bounds centre inside the lasso polygon. */
    fun inPolygon(elements: List<Element>, polygon: List<InkPointLike>): List<Element> {
        if (polygon.size < 3) return emptyList()
        return elements.filter { element ->
            if (!element.supported) return@filter false
            if (element.ink.any { pointInPolygon(it.x, it.y, polygon) }) return@filter true
            val centerX = (element.bounds.minX + element.bounds.maxX) / 2f
            val centerY = (element.bounds.minY + element.bounds.maxY) / 2f
            pointInPolygon(centerX, centerY, polygon)
        }
    }

    /** Elements touched by the pointer path. */
    fun alongPath(
        elements: List<Element>,
        path: List<InkPointLike>,
        tolerance: Float,
    ): List<Element> {
        if (path.isEmpty()) return emptyList()
        return elements.filter { element ->
            element.supported && path.any { element.hit(it.x, it.y, tolerance) }
        }
    }

    /** Topmost single element under the point. */
    fun singleAt(elements: List<Element>, x: Float, y: Float, tolerance: Float): Element? =
        elements.lastOrNull { it.supported && it.hit(x, y, tolerance) }

    fun boundsOf(elements: List<Element>): Bounds? {
        val first = elements.firstOrNull() ?: return null
        var bounds = first.bounds
        for (element in elements.drop(1)) bounds = bounds.union(element.bounds)
        return bounds
    }

    /** Even-odd point in polygon test. */
    fun pointInPolygon(x: Float, y: Float, polygon: List<InkPointLike>): Boolean {
        var inside = false
        var previous = polygon.last()
        for (current in polygon) {
            val intersects = (current.y > y) != (previous.y > y) &&
                x < (previous.x - current.x) * (y - current.y) / (previous.y - current.y) + current.x
            if (intersects) inside = !inside
            previous = current
        }
        return inside
    }
}

/** Minimal point, so the selection geometry does not depend on Android. */
data class InkPointLike(val x: Float, val y: Float)
