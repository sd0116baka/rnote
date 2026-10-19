package org.rnote.android.canvas

import org.junit.Assert.assertEquals
import org.junit.Test
import org.rnote.android.model.Bounds

class CameraTest {
    @Test
    fun zoomKeepsTheWorldPointUnderTheFocus() {
        val camera = Camera(density = 2f, offsetX = 30f, offsetY = 40f, zoom = 1f)
        val before = camera.screenToWorld(210f, 330f)

        camera.zoomBy(2f, 210f, 330f)

        val after = camera.screenToWorld(210f, 330f)
        assertEquals(before[0], after[0], 0.001f)
        assertEquals(before[1], after[1], 0.001f)
        assertEquals(2f, camera.zoom, 0.0001f)
    }

    @Test
    fun zoomClampsAndStillKeepsTheAnchor() {
        val camera = Camera(density = 1f, zoom = 1f)
        camera.zoomBy(100f, 120f, 80f)
        assertEquals(Camera.MAX_ZOOM, camera.zoom, 0.0001f)
        val highAnchor = camera.screenToWorld(120f, 80f)

        camera.zoomBy(0.0001f, 120f, 80f)
        assertEquals(Camera.MIN_ZOOM, camera.zoom, 0.0001f)
        val lowAnchor = camera.screenToWorld(120f, 80f)
        assertEquals(highAnchor[0], lowAnchor[0], 0.001f)
        assertEquals(highAnchor[1], lowAnchor[1], 0.001f)
    }

    @Test
    fun panMovesTheOffsetAndNotTheZoom() {
        val camera = Camera(density = 3f, offsetX = -10f, offsetY = 5f, zoom = 2f)

        camera.panBy(25f, -40f)

        assertEquals(2f, camera.zoom, 0f)
        assertEquals(15f, camera.offsetX, 0.0001f)
        assertEquals(-35f, camera.offsetY, 0.0001f)
    }

    @Test
    fun fitClampsTheZoomAndCentersTheBounds() {
        val camera = Camera(density = 1f)

        camera.fit(Bounds(0f, 0f, 100_000f, 100_000f), 1000f, 800f, 50f)
        assertEquals(Camera.MIN_ZOOM, camera.zoom, 0.0001f)

        camera.fit(Bounds(0f, 0f, 1f, 1f), 1000f, 800f, 50f)
        assertEquals(Camera.MAX_ZOOM, camera.zoom, 0.0001f)
        val center = camera.screenToWorld(500f, 400f)
        assertEquals(0.5f, center[0], 0.0001f)
        assertEquals(0.5f, center[1], 0.0001f)
    }

    @Test
    fun worldAndScreenRoundTrip() {
        val camera = Camera(density = 2.5f, offsetX = -15f, offsetY = 60f, zoom = 1.6f)
        val screen = camera.worldToScreen(42f, -13f)
        val world = camera.screenToWorld(screen[0], screen[1])
        assertEquals(42f, world[0], 0.001f)
        assertEquals(-13f, world[1], 0.001f)
    }
}
