package org.rnote.android.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale as scaleDrawScope
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject
import org.rnote.android.core.NativeCore

private class SymbolCommand(
    val path: Path,
    val filled: Boolean,
)

private val symbolCache = HashMap<String, List<SymbolCommand>?>()
private val symbolSizeCache = HashMap<String, Pair<Float, Float>>()

private fun glyphAsset(glyph: RnoteGlyph): String? = when (glyph) {
    RnoteGlyph.NewTab -> "new_tab"
    RnoteGlyph.Tabs -> null
    RnoteGlyph.Focus -> "focus"
    RnoteGlyph.Save -> "save"
    RnoteGlyph.Workspace -> "workspace"
    RnoteGlyph.CanvasMenu -> "canvas_menu"
    RnoteGlyph.AppMenu -> null
    RnoteGlyph.Close -> "close"
    RnoteGlyph.Plus -> "plus"
    RnoteGlyph.Minus -> "minus"
    RnoteGlyph.Check -> null
    RnoteGlyph.Up -> "up"
    RnoteGlyph.Folder -> "folder"
    RnoteGlyph.File -> "file"
    RnoteGlyph.Undo -> "undo"
    RnoteGlyph.Redo -> "redo"
    RnoteGlyph.Brush -> "brush"
    RnoteGlyph.Shaper -> "shaper"
    RnoteGlyph.Typewriter -> "typewriter"
    RnoteGlyph.Eraser -> "eraser"
    RnoteGlyph.Selector -> "selector"
    RnoteGlyph.Tools -> "tools"
    RnoteGlyph.StrokeColor -> "stroke_color"
    RnoteGlyph.FillColor -> "fill_color"
    RnoteGlyph.CustomColor -> "custom_color"
    RnoteGlyph.ZoomIn -> "zoom_in"
    RnoteGlyph.ZoomOut -> "zoom_out"
    RnoteGlyph.Fit -> "fit"
}

private fun loadSymbol(context: Context, name: String): List<SymbolCommand>? {
    val svg = runCatching {
        context.assets.open("icons/$name.svg").bufferedReader().use { it.readText() }
    }.getOrNull() ?: return null
    val result = NativeCore.svgPaths(svg) ?: return null
    if (result.optBoolean("fallback", true)) return null
    val commands = result.optJSONArray("commands") ?: return null
    val width = result.optDouble("width", 16.0).toFloat()
    val height = result.optDouble("height", 16.0).toFloat()
    symbolSizeCache[name] = width to height
    val paths = ArrayList<SymbolCommand>(commands.length())
    for (index in 0 until commands.length()) {
        val command = commands.optJSONObject(index) ?: continue
        val path = parsePath(command.optJSONArray("path") ?: continue) ?: continue
        val filled = command.optJSONArray("fill") != null
        paths.add(SymbolCommand(path, filled))
    }
    return paths.ifEmpty { null }
}

private fun parsePath(segments: JSONArray): Path? {
    if (segments.length() == 0) return null
    val path = Path()
    for (index in 0 until segments.length()) {
        val segment = segments.optJSONArray(index) ?: continue
        when (segment.optInt(0, -1)) {
            0 -> path.moveTo(
                segment.optDouble(1, 0.0).toFloat(),
                segment.optDouble(2, 0.0).toFloat(),
            )
            1 -> path.lineTo(
                segment.optDouble(1, 0.0).toFloat(),
                segment.optDouble(2, 0.0).toFloat(),
            )
            2 -> path.quadraticBezierTo(
                segment.optDouble(1, 0.0).toFloat(),
                segment.optDouble(2, 0.0).toFloat(),
                segment.optDouble(3, 0.0).toFloat(),
                segment.optDouble(4, 0.0).toFloat(),
            )
            3 -> path.cubicTo(
                segment.optDouble(1, 0.0).toFloat(),
                segment.optDouble(2, 0.0).toFloat(),
                segment.optDouble(3, 0.0).toFloat(),
                segment.optDouble(4, 0.0).toFloat(),
                segment.optDouble(5, 0.0).toFloat(),
                segment.optDouble(6, 0.0).toFloat(),
            )
            4 -> path.close()
        }
    }
    return path
}

/** Draws the upstream symbolic icon for [glyph], with the local tint. */
@Composable
internal fun UpstreamSymbol(glyph: RnoteGlyph, tint: Color, modifier: Modifier): Boolean {
    val name = glyphAsset(glyph) ?: return false
    val context = LocalContext.current
    val commands = remember(name) {
        symbolCache[name] ?: loadSymbol(context, name).also { symbolCache[name] = it }
    }
    if (commands.isNullOrEmpty()) return false
    val size = symbolSizeCache[name] ?: (16f to 16f)
    Canvas(modifier = modifier) {
        val scaleX = this.size.width / size.first.coerceAtLeast(0.01f)
        val scaleY = this.size.height / size.second.coerceAtLeast(0.01f)
        scaleDrawScope(scaleX, scaleY, pivot = Offset.Zero) {
            for (command in commands) {
                if (command.filled) {
                    drawPath(command.path, tint)
                } else {
                    drawPath(
                        command.path,
                        tint,
                        style = Stroke(
                            width = 1.4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
        }
    }
    return true
}
