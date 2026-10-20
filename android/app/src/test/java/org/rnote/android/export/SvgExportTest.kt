package org.rnote.android.export

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rnote.android.model.Bounds
import org.rnote.android.model.Element

class SvgExportTest {
    private fun element(): Element = Element(JSONObject().put("brushstroke", JSONObject()))

    private fun displayList(): JSONObject {
        val command = JSONObject()
            .put("op", "stroke")
            .put(
                "path",
                JSONArray()
                    .put(JSONArray().put(0).put(0).put(0))
                    .put(JSONArray().put(1).put(10).put(10)),
            )
            .put("color", JSONArray().put(1.0).put(0.0).put(0.0).put(1.0))
            .put("width", 2.0)
            .put("transform", JSONArray().put(1.0).put(0.0).put(0.0).put(1.0).put(5.0).put(6.0))
        return JSONObject().put("commands", JSONArray().put(command))
    }

    @Test
    fun writesVectorPathsWithTransformAndColour() {
        val svg = SvgExport.render(
            elements = listOf(element()),
            documentBounds = Bounds(0f, 0f, 100f, 50f),
            background = 0xFFFFFFFF.toInt(),
            pattern = "none",
            patternColor = 0xFFC9D8E8.toInt(),
            patternSize = 32f,
            compose = { displayList() },
        )
        assertTrue(svg.startsWith("<?xml"))
        assertTrue(svg.contains("<svg"))
        assertTrue(svg.contains("viewBox=\"0.000 0.000 100.000 50.000\""))
        assertTrue(svg.contains("<rect"))
        assertTrue(svg.contains("fill=\"#ffffff\""))
        assertTrue(svg.contains("d=\"M 0.0000 0.0000 L 10.0000 10.0000\""))
        assertTrue(svg.contains("stroke=\"#ff0000\""))
        assertTrue(svg.contains("stroke-width=\"2.0000\""))
        assertTrue(
            svg.contains(
                "transform=\"matrix(1.0000 0.0000 0.0000 1.0000 5.0000 6.0000)\"",
            ),
        )
    }

    @Test
    fun drawsTheBackgroundPattern() {
        val svg = SvgExport.render(
            elements = emptyList(),
            documentBounds = Bounds(0f, 0f, 100f, 100f),
            background = 0xFFFDF6E3.toInt(),
            pattern = "grid",
            patternColor = 0xFFC9D8E8.toInt(),
            patternSize = 32f,
            compose = { null },
        )
        assertTrue(svg.contains("<pattern id=\"rnote-pattern\""))
        assertTrue(svg.contains("fill=\"#fdf6e3\""))
        assertTrue(svg.contains("url(#rnote-pattern)"))
    }

    @Test
    fun embedsBitmapImagesThroughTheEncoder() {
        val image = Element(
            JSONObject().put(
                "bitmapimage",
                JSONObject()
                    .put(
                        "image",
                        JSONObject().put("data", "AAAA").put("pixel_width", 1)
                            .put("pixel_height", 1),
                    )
                    .put(
                        "rectangle",
                        JSONObject()
                            .put(
                                "cuboid",
                                JSONObject().put(
                                    "half_extents",
                                    JSONArray().put(10).put(20),
                                ),
                            )
                            .put(
                                "affine",
                                JSONArray().put(1).put(0).put(0).put(1).put(100).put(200),
                            ),
                    ),
            ),
        )
        val svg = SvgExport.render(
            elements = listOf(image),
            documentBounds = Bounds(0f, 0f, 300f, 400f),
            background = 0xFFFFFFFF.toInt(),
            pattern = "none",
            patternColor = 0xFFC9D8E8.toInt(),
            patternSize = 32f,
            compose = { null },
            imageEncoder = { "PNG" },
        )
        assertTrue(svg.contains("<image"))
        assertTrue(svg.contains("x=\"-10.0000\""))
        assertTrue(svg.contains("width=\"20.0000\""))
        assertTrue(svg.contains("data:image/png;base64,PNG"))
        assertTrue(svg.contains("matrix(1.0000 0.0000 0.0000 1.0000 100.0000 200.0000)"))
    }

    @Test
    fun embedsOriginalVectorData() {
        val vector = Element(
            JSONObject().put(
                "vectorimage",
                JSONObject()
                    .put("svg_data", "<svg width=\"10\" height=\"10\"/>")
                    .put("intrinsic_size", JSONArray().put(10).put(10))
                    .put(
                        "rectangle",
                        JSONObject()
                            .put(
                                "cuboid",
                                JSONObject().put(
                                    "half_extents",
                                    JSONArray().put(5).put(5),
                                ),
                            )
                            .put(
                                "affine",
                                JSONArray().put(1).put(0).put(0).put(1).put(50).put(50),
                            ),
                    ),
            ),
        )
        val svg = SvgExport.render(
            elements = listOf(vector),
            documentBounds = Bounds(0f, 0f, 100f, 100f),
            background = 0xFFFFFFFF.toInt(),
            pattern = "none",
            patternColor = 0xFFC9D8E8.toInt(),
            patternSize = 32f,
            compose = { null },
            vectorEncoder = { it.svgData },
        )
        assertTrue(svg.contains("<image"))
        assertTrue(svg.contains("data:image/svg+xml;base64,"))
    }

    @Test
    fun backgroundAndPatternOptionsAreRespected() {
        fun render(withBackground: Boolean, withPattern: Boolean): String = SvgExport.render(
            elements = emptyList(),
            documentBounds = Bounds(0f, 0f, 100f, 100f),
            background = 0xFFFFFFFF.toInt(),
            pattern = "grid",
            patternColor = 0xFFC9D8E8.toInt(),
            patternSize = 32f,
            compose = { null },
            withBackground = withBackground,
            withPattern = withPattern,
        )

        val both = render(true, true)
        assertTrue(both.contains("url(#rnote-pattern)"))
        assertTrue(both.contains("<rect"))

        val colorOnly = render(true, false)
        assertFalse(colorOnly.contains("url(#rnote-pattern)"))
        assertTrue(colorOnly.contains("<rect"))

        val none = render(false, false)
        assertFalse(none.contains("url(#rnote-pattern)"))
        assertFalse(none.contains("<rect"))
    }

    @Test
    fun drawsIsometricPatterns() {
        for (pattern in listOf("isometric_grid", "isometric_dots")) {
            val svg = SvgExport.render(
                elements = emptyList(),
                documentBounds = Bounds(0f, 0f, 100f, 100f),
                background = 0xFFFFFFFF.toInt(),
                pattern = pattern,
                patternColor = 0xFFC9D8E8.toInt(),
                patternSize = 20f,
                compose = { null },
            )
            assertTrue("$pattern missing", svg.contains("<pattern id=\"rnote-pattern\""))
            assertTrue("$pattern tile width", svg.contains("width=\"34.6410\""))
            assertTrue("$pattern is filled", svg.contains("url(#rnote-pattern)"))
        }
    }

    @Test
    fun exportBoundsFollowTheLayout() {
        val paper = Bounds(0f, 0f, 794f, 1123f)
        val bounded = SvgExport.exportBounds(listOf(element()), paper, bounded = true)
        assertEquals(paper, bounded)

        // Infinite layouts export the content union with a margin.
        val unlimited = SvgExport.exportBounds(listOf(element()), paper, bounded = false)
        assertEquals(paper.minX - 50f, unlimited.minX, 0.01f)
        assertEquals(paper.maxX + 50f, unlimited.maxX, 0.01f)
        assertEquals(paper.maxY + 50f, unlimited.maxY, 0.01f)
    }
}
