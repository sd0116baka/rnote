package org.rnote.android.model

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageTest {
    private fun image(
        halfWidth: Double = 10.0,
        halfHeight: Double = 20.0,
        x: Double = 30.0,
        y: Double = 40.0,
    ): JSONObject {
        val pixels = ByteArray(4).also { it[0] = 0xFF.toByte() }
        return JSONObject().put(
            "bitmapimage",
            JSONObject()
                .put(
                    "image",
                    JSONObject()
                        .put("data", Base64.encodeToString(pixels, Base64.NO_WRAP))
                        .put("pixel_width", 1)
                        .put("pixel_height", 1),
                )
                .put(
                    "rectangle",
                    JSONObject()
                        .put(
                            "cuboid",
                            JSONObject().put(
                                "half_extents",
                                JSONArray().put(halfWidth).put(halfHeight),
                            ),
                        )
                        .put(
                            "affine",
                            JSONArray().put(1).put(0).put(0).put(1).put(x).put(y),
                        ),
                ),
        )
    }

    @Test
    fun parsesBitmapImageFieldsAndBounds() {
        val element = Element(image())
        assertEquals("bitmapimage", element.kind)
        assertTrue("Images are rendered now", element.supported)
        assertEquals(1, element.imagePixelWidth)
        assertEquals(1, element.imagePixelHeight)
        assertEquals(10f, element.imageHalfExtents[0], 0.001f)
        assertEquals(20f, element.imageHalfExtents[1], 0.001f)
        assertEquals(20f, element.bounds.minX, 0.001f)
        assertEquals(20f, element.bounds.minY, 0.001f)
        assertEquals(40f, element.bounds.maxX, 0.001f)
        assertEquals(60f, element.bounds.maxY, 0.001f)
    }

    @Test
    fun parsesVectorImageFieldsAndBounds() {
        val raw = JSONObject().put(
            "vectorimage",
            JSONObject()
                .put("svg_data", "<svg width=\"100\" height=\"50\"/>")
                .put("intrinsic_size", JSONArray().put(100).put(50))
                .put(
                    "rectangle",
                    JSONObject()
                        .put(
                            "cuboid",
                            JSONObject().put("half_extents", JSONArray().put(50).put(25)),
                        )
                        .put(
                            "affine",
                            JSONArray().put(1).put(0).put(0).put(1).put(200).put(100),
                        ),
                ),
        )
        val element = Element(raw)
        assertEquals("vectorimage", element.kind)
        assertTrue("Vector images are rendered now", element.supported)
        assertEquals("<svg width=\"100\" height=\"50\"/>", element.svgData)
        assertEquals(100f, element.svgIntrinsicSize[0], 0.001f)
        assertEquals(50f, element.svgIntrinsicSize[1], 0.001f)
        assertEquals(150f, element.bounds.minX, 0.001f)
        assertEquals(75f, element.bounds.minY, 0.001f)
        assertEquals(250f, element.bounds.maxX, 0.001f)
        assertEquals(125f, element.bounds.maxY, 0.001f)
    }

    @Test
    fun layerOrderMatchesTheDesktopStore() {
        assertTrue(layerRank("document") < layerRank("image"))
        assertTrue(layerRank("image") < layerRank("highlighter"))
        assertTrue(layerRank("highlighter") < layerRank(JSONObject().put("user_layer", 0)))
    }
}
