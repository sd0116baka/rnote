package org.rnote.android.editor

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rnote.android.model.Bounds
import org.rnote.android.model.Element
import org.rnote.android.model.InkPoint
import org.rnote.android.model.NoteDocument

class SelectionTest {
    private fun stroke(points: List<Pair<Float, Float>>): Element = NoteDocument.brush(
        points.map { (x, y) -> InkPoint(x, y, 0.5f, 0.0) },
        0xFF000000.toInt(),
        2f,
    )

    @Test
    fun rectangleSelectsIntersectingElements() {
        val first = stroke(listOf(0f to 0f, 100f to 0f))
        val second = stroke(listOf(0f to 500f, 100f to 500f))
        val selected = Selection.inRectangle(
            listOf(first, second),
            Bounds(-10f, -10f, 120f, 20f),
        )
        assertEquals(listOf(first), selected)
    }

    @Test
    fun lassoSelectsElementsInsideThePolygon() {
        val inside = stroke(listOf(20f to 20f, 80f to 30f))
        val outside = stroke(listOf(400f to 400f, 480f to 430f))
        val polygon = listOf(
            InkPointLike(0f, 0f),
            InkPointLike(120f, 0f),
            InkPointLike(120f, 120f),
            InkPointLike(0f, 120f),
        )
        assertEquals(listOf(inside), Selection.inPolygon(listOf(inside, outside), polygon))
    }

    @Test
    fun intersectingPathSelectsTouchedElements() {
        val first = stroke(listOf(0f to 0f, 100f to 0f))
        val second = stroke(listOf(0f to 300f, 100f to 300f))
        val path = listOf(InkPointLike(50f, 40f), InkPointLike(50f, 0f))
        assertEquals(listOf(first), Selection.alongPath(listOf(first, second), path, 8f))
    }

    @Test
    fun singleSelectsTheTopmostElement() {
        val first = stroke(listOf(0f to 0f, 100f to 0f))
        val second = stroke(listOf(0f to 2f, 100f to 2f))
        assertEquals(second, Selection.singleAt(listOf(first, second), 50f, 0f, 8f))
        assertNull(Selection.singleAt(listOf(first, second), 50f, 500f, 8f))
    }

    @Test
    fun pointInPolygonHandlesEdgesAndOutside() {
        val square = listOf(
            InkPointLike(0f, 0f),
            InkPointLike(10f, 0f),
            InkPointLike(10f, 10f),
            InkPointLike(0f, 10f),
        )
        assertTrue(Selection.pointInPolygon(5f, 5f, square))
        assertFalse(Selection.pointInPolygon(15f, 5f, square))
        assertFalse(Selection.pointInPolygon(-1f, 5f, square))
    }

    @Test
    fun boundsCoverAllSelectedElements() {
        val first = stroke(listOf(0f to 0f, 10f to 0f))
        val second = stroke(listOf(0f to 100f, 40f to 100f))
        val bounds = Selection.boundsOf(listOf(first, second))!!
        // Stroke bounds include half the stroke width.
        assertEquals(-1f, bounds.minX, 0.1f)
        assertEquals(101f, bounds.maxY, 0.1f)
        assertNull(Selection.boundsOf(emptyList()))
    }

    @Test
    fun selectorModesMapToUpstreamKeys() {
        assertEquals(SelectorMode.RECTANGLE, SelectorMode.fromKey("rectangle"))
        assertEquals(SelectorMode.LASSO, SelectorMode.fromKey("polygon"))
        assertEquals(SelectorMode.SINGLE, SelectorMode.fromKey("single"))
        assertEquals(
            SelectorMode.INTERSECTING_PATH,
            SelectorMode.fromKey("intersecting_path"),
        )
        assertNull(SelectorMode.fromKey("spiral"))
    }
}
