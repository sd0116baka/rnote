package org.rnote.android.export

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rnote.android.model.Element
import org.rnote.android.model.colorJson

class PrintOptimizerTest {
    @Test
    fun darkestPicksTheDarkerOfOriginalAndInversion() {
        val lightYellow = 0xFFFFFF00.toInt()
        val optimized = PrintOptimizer.darkest(lightYellow)
        assertTrue(
            "A light stroke must become darker for print",
            PrintOptimizer.luma(optimized) < PrintOptimizer.luma(lightYellow),
        )

        val black = 0xFF000000.toInt()
        assertEquals(black, PrintOptimizer.darkest(black))
    }

    @Test
    fun backgroundBecomesWhiteAndDarkPatternsAreInverted() {
        val light = JSONObject()
            .put("color", colorJson(0xFFFDF6E3.toInt()))
            .put("pattern_color", colorJson(0xFFC9D8E8.toInt()))
        val (lightBackground, lightPattern) = PrintOptimizer.backgroundColors(light)
        assertEquals(0xFFFFFFFF.toInt(), lightBackground)
        assertEquals(0xFFC9D8E8.toInt(), lightPattern)

        val dark = JSONObject()
            .put("color", colorJson(0xFF202020.toInt()))
            .put("pattern_color", colorJson(0xFF101010.toInt()))
        val (_, darkPattern) = PrintOptimizer.backgroundColors(dark)
        assertTrue(
            "A dark pattern must be brightened for print",
            PrintOptimizer.luma(darkPattern) > PrintOptimizer.luma(0xFF101010.toInt()),
        )
    }

    @Test
    fun brushStrokeColorsAreRecoloredForPrint() {
        val style = JSONObject().put(
            "smooth",
            JSONObject()
                .put("stroke_width", 4.0)
                .put("stroke_color", colorJson(0xFFFFFF00.toInt()))
                .put("fill_color", JSONObject.NULL),
        )
        val raw = JSONObject().put(
            "brushstroke",
            JSONObject()
                .put(
                    "path",
                    JSONObject().put(
                        "start",
                        JSONObject().put("pos", JSONArray().put(0).put(0))
                            .put("pressure", 1.0),
                    ),
                )
                .put("style", style),
        )
        val adjusted = PrintOptimizer.adjustElements(listOf(Element(raw))).first()
        val color = adjusted.raw.getJSONObject("brushstroke").getJSONObject("style")
            .getJSONObject("smooth").getJSONObject("stroke_color")
        val red = color.getDouble("r")
        val green = color.getDouble("g")
        val blue = color.getDouble("b")
        val luma = (0.299 * red + 0.587 * green + 0.114 * blue).toFloat()
        assertTrue("The stroke must be darker: $luma", luma < PrintOptimizer.luma(0xFFFFFF00.toInt()))
        assertFalse(adjusted.raw.has("error"))
    }
}
