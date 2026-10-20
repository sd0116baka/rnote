package org.rnote.android.model

/**
 * Approximate text layout shared by the canvas, the PDF export and the SVG
 * export. Android has no cosmic-text shaping, so widths are estimated from
 * character classes. The result is consistent across renderers.
 */
object TextLayout {
    const val LINE_HEIGHT = 1.2f

    fun estimateWidth(line: String, fontSize: Float): Float {
        var width = 0f
        for (character in line) {
            width += when {
                character.code > 0x2E80 -> 1.0f
                character == ' ' -> 0.28f
                character in "MWmw@" -> 0.82f
                else -> 0.52f
            }
        }
        return width * fontSize
    }

    /** Greedy wrap at [maxWidth]; words break on spaces, CJK breaks per character. */
    fun wrap(text: String, fontSize: Float, maxWidth: Float): List<String> {
        val limit = if (maxWidth > 1f) maxWidth else Float.MAX_VALUE
        val lines = mutableListOf<String>()
        for (paragraph in text.split('\n')) {
            if (paragraph.isEmpty()) {
                lines.add("")
                continue
            }
            val builder = StringBuilder()
            for (word in paragraph.split(' ')) {
                val candidate = if (builder.isEmpty()) word else "$builder $word"
                if (estimateWidth(candidate, fontSize) <= limit || builder.isEmpty()) {
                    builder.clear()
                    builder.append(candidate)
                } else {
                    lines.add(builder.toString())
                    builder.clear()
                    builder.append(word)
                }
            }
            if (builder.isNotEmpty()) lines.add(builder.toString())
        }
        if (lines.isEmpty()) lines.add("")
        return lines
    }

    fun localWidth(lines: List<String>, fontSize: Float, maxWidth: Float): Float {
        val widest = lines.maxOfOrNull { estimateWidth(it, fontSize) } ?: 1f
        val limit = if (maxWidth > 1f) maxWidth else widest
        return minOf(maxOf(widest, 1f), limit).coerceAtLeast(1f)
    }
}
