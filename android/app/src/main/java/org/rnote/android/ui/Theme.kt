package org.rnote.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Adwaita inspired colours shared by the desktop and the iPad workbench. */
data class RnoteColors(
    val window: Color,
    val headerBar: Color,
    val sidebar: Color,
    val card: Color,
    val cardBorder: Color,
    val accent: Color,
    val text: Color,
    val secondaryText: Color,
    val separator: Color,
    val destructive: Color,
    val selectedRow: Color,
)

val LightRnoteColors = RnoteColors(
    window = Color(0xFFFAFAFA),
    headerBar = Color(0xFFEBEBEB),
    sidebar = Color(0xFFF6F5F4),
    card = Color(0xFFF6F5F4),
    cardBorder = Color(0x8C000000),
    accent = Color(0xFF3584E4),
    text = Color(0xFF2E3436),
    secondaryText = Color(0xFF77767B),
    separator = Color(0x33000000),
    destructive = Color(0xFFE01B24),
    selectedRow = Color(0x333584E4),
)

val DarkRnoteColors = RnoteColors(
    window = Color(0xFF242424),
    headerBar = Color(0xFF303030),
    sidebar = Color(0xFF2B2B2B),
    card = Color(0xFF363636),
    cardBorder = Color(0x40000000),
    accent = Color(0xFF78AEED),
    text = Color(0xFFFFFFFF),
    secondaryText = Color(0xFFBDBDBD),
    separator = Color(0x40FFFFFF),
    destructive = Color(0xFFFF6B6B),
    selectedRow = Color(0x4D78AEED),
)

val LocalRnoteColors = staticCompositionLocalOf { LightRnoteColors }

/** The nine desktop palette colours also used by the number key shortcuts. */
val RnoteInkColors = listOf(
    0xFF000000.toInt(),
    0xFF99C2EF.toInt(),
    0xFF1A5EAF.toInt(),
    0xFF26A369.toInt(),
    0xFFF7D42E.toInt(),
    0xFFF57800.toInt(),
    0xFFA31F33.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF808080.toInt(),
)

private val RnoteTypography = Typography().let { base ->
    base.copy(
        titleMedium = TextStyle(
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 18.sp,
        ),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium),
    )
}

@Composable
fun RnoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkRnoteColors else LightRnoteColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            background = colors.window,
            onBackground = colors.text,
            surface = colors.card,
            onSurface = colors.text,
            surfaceVariant = colors.headerBar,
            onSurfaceVariant = colors.secondaryText,
            outline = colors.cardBorder,
            error = colors.destructive,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            background = colors.window,
            onBackground = colors.text,
            surface = colors.card,
            onSurface = colors.text,
            surfaceVariant = colors.headerBar,
            onSurfaceVariant = colors.secondaryText,
            outline = colors.cardBorder,
            error = colors.destructive,
        )
    }
    CompositionLocalProvider(LocalRnoteColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = RnoteTypography, content = content)
    }
}
