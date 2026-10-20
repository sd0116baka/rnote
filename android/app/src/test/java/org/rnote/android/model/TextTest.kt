package org.rnote.android.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    private fun textStroke(
        text: String = "Hello",
        size: Double = 32.0,
        x: Double = 10.0,
        y: Double = 20.0,
        bold: Boolean = false,
        italic: Boolean = false,
        alignment: String = "start",
    ): JSONObject = JSONObject().put(
        "textstroke",
        JSONObject()
            .put("text", text)
            .put("affine", JSONArray().put(1).put(0).put(0).put(1).put(x).put(y))
            .put(
                "text_style",
                JSONObject()
                    .put("font_family", "sans-serif")
                    .put("font_size", size)
                    .put("font_weight", if (bold) 700 else 400)
                    .put("font_style", if (italic) "italic" else "regular")
                    .put("color", colorJson(0xFF204080.toInt()))
                    .put("max_width", 600)
                    .put("alignment", alignment)
                    .put("ranged_text_attributes", JSONArray()),
            ),
    )

    @Test
    fun parsesTextStyleAndBounds() {
        val element = Element(textStroke("Hello world", size = 40.0, x = 100.0, y = 200.0))
        assertEquals("textstroke", element.kind)
        assertTrue("Text is rendered now", element.supported)
        assertEquals("Hello world", element.text)
        assertEquals(40f, element.textFontSize, 0.001f)
        assertEquals(0xFF204080.toInt(), element.textColor)
        assertFalse(element.textBold)
        assertTrue("Bounds start at the affine translation", element.bounds.minX >= 100f - 0.01f)
        assertTrue(element.bounds.minY >= 200f - 0.01f)
        assertTrue("Bounds have height", element.bounds.height > 40f)
    }

    @Test
    fun boldItalicAndAlignmentAreRead() {
        val element = Element(textStroke(bold = true, italic = true, alignment = "center"))
        assertTrue(element.textBold)
        assertTrue(element.textItalic)
        assertEquals("center", element.textAlignment)
    }

    @Test
    fun wrappingSplitsLongLines() {
        val lines = TextLayout.wrap("one two three four", 32f, 200f)
        assertTrue("The text must wrap", lines.size > 1)
        for (line in lines) assertTrue(TextLayout.estimateWidth(line, 32f) <= 210f)
    }

    @Test
    fun explicitNewlinesAreKept() {
        val lines = TextLayout.wrap("first\nsecond", 20f, 600f)
        assertEquals(listOf("first", "second"), lines)
    }

    @Test
    fun textTransformComposesTranslation() {
        val raw = textStroke()
        val ops = JSONArray().put(
            JSONObject().put("type", "translate").put("dx", 100.0).put("dy", 50.0),
        )
        val transformed = TextTransform.apply(raw, ops)!!
        val affine = TextTransform.affineOf(transformed.getJSONObject("textstroke"))
        assertEquals(110f, affine[4], 0.001f)
        assertEquals(70f, affine[5], 0.001f)
        assertEquals(1f, affine[0], 0.001f)
    }

    @Test
    fun textTransformScalesAboutTheCenter() {
        val raw = textStroke()
        val ops = JSONArray().put(
            JSONObject().put("type", "scale").put("sx", 2.0).put("sy", 2.0)
                .put("center", JSONArray().put(10.0).put(20.0)),
        )
        val transformed = TextTransform.apply(raw, ops)!!
        val affine = TextTransform.affineOf(transformed.getJSONObject("textstroke"))
        assertEquals(2f, affine[0], 0.001f)
        assertEquals(2f, affine[3], 0.001f)
        // Scaling about its own origin keeps the position.
        assertEquals(10f, affine[4], 0.001f)
        assertEquals(20f, affine[5], 0.001f)
    }

    @Test
    fun textTransformRotatesNinetyDegrees() {
        val raw = textStroke(x = 0.0, y = 0.0)
        val ops = JSONArray().put(
            JSONObject().put("type", "rotate")
                .put("angle", Math.PI / 2)
                .put("center", JSONArray().put(0.0).put(0.0)),
        )
        val transformed = TextTransform.apply(raw, ops)!!
        val affine = TextTransform.affineOf(transformed.getJSONObject("textstroke"))
        assertEquals(0f, affine[0], 0.001f)
        assertEquals(1f, affine[1], 0.001f)
        assertEquals(-1f, affine[2], 0.001f)
    }

    @Test
    fun withTextKeepsTheStyle() {
        val element = Element(textStroke("before", bold = true))
        val updated = element.withText("after")
        assertEquals("after", updated.text)
        assertTrue(updated.textBold)
        assertEquals(element.textColor, updated.textColor)
        assertTrue(element.textAffine.contentEquals(updated.textAffine))
    }
}
