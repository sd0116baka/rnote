package org.rnote.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Small symbolic icons drawn like the desktop symbolic icon set. */
enum class RnoteGlyph {
    NewTab,
    Tabs,
    Focus,
    Save,
    Workspace,
    CanvasMenu,
    AppMenu,
    Close,
    Plus,
    Minus,
    Check,
    Up,
    Folder,
    File,
    Undo,
    Redo,
    Brush,
    Shaper,
    Typewriter,
    Eraser,
    Selector,
    Tools,
    StrokeColor,
    FillColor,
    CustomColor,
    ZoomIn,
    ZoomOut,
    Fit,
}

@Composable
fun RnoteIcon(
    glyph: RnoteGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    if (UpstreamSymbol(glyph, tint, modifier)) return
    Canvas(modifier = modifier) {
        val s = size.minDimension / 24f
        val stroke = 1.8f * s
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
            color = tint,
            start = Offset(x1 * s, y1 * s),
            end = Offset(x2 * s, y2 * s),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        fun rect(x: Float, y: Float, w: Float, h: Float, radius: Float = 2f) = drawRoundRect(
            color = tint,
            topLeft = Offset(x * s, y * s),
            size = Size(w * s, h * s),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * s),
            style = Stroke(width = stroke),
        )
        fun path(filled: Boolean = false, build: Path.() -> Unit) {
            val p = Path().apply(build)
            drawPath(p, tint, style = if (filled) androidx.compose.ui.graphics.drawscope.Fill
            else Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        when (glyph) {
            RnoteGlyph.NewTab -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            RnoteGlyph.Tabs -> {
                rect(5f, 7f, 14f, 12f, 2f)
                line(8f, 4f, 18f, 4f)
            }
            RnoteGlyph.Focus -> {
                line(5f, 9f, 5f, 5f); line(5f, 5f, 9f, 5f)
                line(15f, 5f, 19f, 5f); line(19f, 5f, 19f, 9f)
                line(19f, 15f, 19f, 19f); line(19f, 19f, 15f, 19f)
                line(9f, 19f, 5f, 19f); line(5f, 19f, 5f, 15f)
            }
            RnoteGlyph.Save -> {
                line(12f, 4f, 12f, 14f)
                path {
                    moveTo(8.5f * s, 10f * s); lineTo(12f * s, 14f * s); lineTo(15.5f * s, 10f * s)
                }
                line(5f, 17f, 5f, 20f); line(5f, 20f, 19f, 20f); line(19f, 20f, 19f, 17f)
            }
            RnoteGlyph.Workspace -> {
                rect(4f, 5f, 16f, 14f, 2f)
                line(9f, 5f, 9f, 19f)
            }
            RnoteGlyph.CanvasMenu -> {
                line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
                drawCircle(tint, radius = 1.8f * s, center = Offset(9f * s, 7f * s))
                drawCircle(tint, radius = 1.8f * s, center = Offset(15f * s, 12f * s))
                drawCircle(tint, radius = 1.8f * s, center = Offset(10f * s, 17f * s))
            }
            RnoteGlyph.AppMenu -> {
                line(4f, 7f, 20f, 7f); line(4f, 12f, 20f, 12f); line(4f, 17f, 20f, 17f)
            }
            RnoteGlyph.Close -> {
                line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f)
            }
            RnoteGlyph.Plus -> {
                line(12f, 6f, 12f, 18f); line(6f, 12f, 18f, 12f)
            }
            RnoteGlyph.Minus -> line(6f, 12f, 18f, 12f)
            RnoteGlyph.Check -> path {
                moveTo(5f * s, 12.5f * s)
                lineTo(10f * s, 17f * s)
                lineTo(19f * s, 7f * s)
            }
            RnoteGlyph.Up -> path {
                moveTo(6f * s, 14f * s)
                lineTo(12f * s, 8f * s)
                lineTo(18f * s, 14f * s)
            }
            RnoteGlyph.Folder -> path {
                moveTo(4f * s, 7f * s)
                lineTo(10f * s, 7f * s)
                lineTo(12f * s, 9f * s)
                lineTo(20f * s, 9f * s)
                lineTo(20f * s, 18f * s)
                lineTo(4f * s, 18f * s)
                close()
            }
            RnoteGlyph.File -> path {
                moveTo(6f * s, 4f * s)
                lineTo(14f * s, 4f * s)
                lineTo(18f * s, 8f * s)
                lineTo(18f * s, 20f * s)
                lineTo(6f * s, 20f * s)
                close()
                moveTo(14f * s, 4f * s); lineTo(14f * s, 8f * s); lineTo(18f * s, 8f * s)
            }
            RnoteGlyph.Undo -> {
                path {
                    moveTo(9f * s, 7f * s)
                    lineTo(5f * s, 11f * s)
                    lineTo(9f * s, 15f * s)
                }
                path {
                    moveTo(5f * s, 11f * s)
                    cubicTo(13f * s, 11f * s, 19f * s, 12f * s, 19f * s, 18f * s)
                }
            }
            RnoteGlyph.Redo -> {
                path {
                    moveTo(15f * s, 7f * s)
                    lineTo(19f * s, 11f * s)
                    lineTo(15f * s, 15f * s)
                }
                path {
                    moveTo(19f * s, 11f * s)
                    cubicTo(11f * s, 11f * s, 5f * s, 12f * s, 5f * s, 18f * s)
                }
            }
            RnoteGlyph.Brush -> {
                line(5f, 19f, 16f, 8f)
                path {
                    moveTo(14f * s, 5f * s)
                    lineTo(19f * s, 10f * s)
                    lineTo(17f * s, 12f * s)
                    lineTo(12f * s, 7f * s)
                    close()
                }
            }
            RnoteGlyph.Shaper -> rect(5f, 6f, 14f, 12f, 1.5f)
            RnoteGlyph.Typewriter -> {
                line(6f, 6f, 18f, 6f)
                line(12f, 6f, 12f, 18f)
                line(8f, 18f, 16f, 18f)
            }
            RnoteGlyph.Eraser -> {
                path {
                    moveTo(6f * s, 16f * s)
                    lineTo(13f * s, 6f * s)
                    lineTo(19f * s, 10f * s)
                    lineTo(12f * s, 20f * s)
                    close()
                }
                line(9f, 19f, 16f, 18f)
            }
            RnoteGlyph.Selector -> {
                val dash = 3f * s
                fun dashed(x1: Float, y1: Float, x2: Float, y2: Float) {
                    val dx = (x2 - x1) * s
                    val dy = (y2 - y1) * s
                    val length = kotlin.math.hypot(dx, dy)
                    val count = (length / (dash * 1.7f)).toInt().coerceAtLeast(1)
                    for (index in 0 until count) {
                        if (index % 2 != 0) continue
                        val start = index.toFloat() / count
                        val end = (index + 1).toFloat() / count
                        line(
                            x1 + (x2 - x1) * start,
                            y1 + (y2 - y1) * start,
                            x1 + (x2 - x1) * end,
                            y1 + (y2 - y1) * end,
                        )
                    }
                }
                dashed(5f, 6f, 19f, 6f); dashed(19f, 6f, 19f, 18f)
                dashed(19f, 18f, 5f, 18f); dashed(5f, 18f, 5f, 6f)
            }
            RnoteGlyph.Tools -> {
                rect(6f, 10f, 12f, 10f, 3f)
                line(9f, 10f, 9f, 6f); line(12f, 10f, 12f, 5f); line(15f, 10f, 15f, 7f)
            }
            RnoteGlyph.StrokeColor -> {
                drawCircle(tint, radius = 5.5f * s, center = Offset(12f * s, 12f * s),
                    style = Stroke(width = stroke))
                drawCircle(tint, radius = 2.2f * s, center = Offset(12f * s, 12f * s))
            }
            RnoteGlyph.FillColor -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(4.5f * s, 4.5f * s),
                    size = Size(15f * s, 15f * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f * s),
                    style = Stroke(width = stroke),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(8f * s, 8f * s),
                    size = Size(8f * s, 8f * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * s),
                )
            }
            RnoteGlyph.CustomColor -> {
                drawCircle(tint, radius = 6.5f * s, center = Offset(12f * s, 12f * s),
                    style = Stroke(width = stroke))
                line(12f, 8f, 12f, 16f)
                line(8f, 12f, 16f, 12f)
            }
            RnoteGlyph.ZoomIn -> {
                drawCircle(tint, radius = 5f * s, center = Offset(10f * s, 10f * s),
                    style = Stroke(width = stroke))
                line(14f, 14f, 19f, 19f)
                line(10f, 7.5f, 10f, 12.5f); line(7.5f, 10f, 12.5f, 10f)
            }
            RnoteGlyph.ZoomOut -> {
                drawCircle(tint, radius = 5f * s, center = Offset(10f * s, 10f * s),
                    style = Stroke(width = stroke))
                line(14f, 14f, 19f, 19f)
                line(7.5f, 10f, 12.5f, 10f)
            }
            RnoteGlyph.Fit -> {
                rect(4f, 5f, 16f, 14f, 2f)
                line(8f, 15f, 11f, 10f); line(11f, 10f, 13f, 13f); line(13f, 13f, 16f, 9f)
            }
        }
    }
}
