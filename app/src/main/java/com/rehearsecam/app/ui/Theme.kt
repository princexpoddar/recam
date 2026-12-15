package com.rehearsecam.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens. Every colour in the app comes from here. The app is dark because it is a viewfinder: the
 * preview carries the colour, the chrome stays neutral. One accent (amber) marks guidance; red is reserved for
 * recording and destructive actions; green only for passed checks.
 */
internal object Tokens {
    val paper = Color(0xFF16181B)
    val paper2 = Color(0xFF1E2125)
    val paper3 = Color(0xFF282C31)
    val rule = Color(0xFF363B42)
    val well = Color(0xFF0D0E10)
    val ink = Color(0xFFECEDEE)
    val ink2 = Color(0xFFA6ACB3)
    val ink3 = Color(0xFF737980)
    val onInk = Color(0xFF141619)
    val accent = Color(0xFFF2B54A)
    val record = Color(0xFFE5484D)
    val good = Color(0xFF4CBF86)
    val scrim = Color(0xB3101113)
    val fill = Color(0xFFFFE8CE)

    val radiusCard = 16.dp
    val radiusControl = 12.dp
    val radiusPreview = 20.dp
    val gutter = 20.dp
    val controlHeight = 52.dp
}

private val scheme = darkColorScheme(
    primary = Tokens.ink,
    onPrimary = Tokens.onInk,
    secondary = Tokens.accent,
    onSecondary = Tokens.onInk,
    tertiary = Tokens.good,
    error = Tokens.record,
    onError = Tokens.ink,
    background = Tokens.paper,
    onBackground = Tokens.ink,
    surface = Tokens.paper,
    onSurface = Tokens.ink,
    surfaceVariant = Tokens.paper2,
    onSurfaceVariant = Tokens.ink2,
    surfaceContainerLowest = Tokens.paper,
    surfaceContainerLow = Tokens.paper2,
    surfaceContainer = Tokens.paper2,
    surfaceContainerHigh = Tokens.paper3,
    surfaceContainerHighest = Tokens.paper3,
    outline = Tokens.rule,
    outlineVariant = Tokens.rule,
)

private val type = Typography(
    displayLarge = TextStyle(fontSize = 96.sp, lineHeight = 100.sp, fontWeight = FontWeight.Light),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(Tokens.radiusControl),
    medium = RoundedCornerShape(Tokens.radiusControl),
    large = RoundedCornerShape(Tokens.radiusCard),
    extraLarge = RoundedCornerShape(Tokens.radiusCard),
)

@Composable
internal fun RehearseTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
