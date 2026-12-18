package com.rehearsecam.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Colour roles. A camera is used next to its own picture, so the app is a quiet graphite ramp in both modes and the
 * feed carries the colour. The one accent is the tally red: it means live or recording and nothing else.
 */
@Immutable
internal data class Palette(
    val background: Color,
    val card: Color,
    val cardTop: Color,
    val border: Color,
    val muted: Color,
    val fg: Color,
    val mutedFg: Color,
    val subtle: Color,
    val brand: Color,
    val onBrand: Color,
    val primary: Color,
    val onPrimary: Color,
    val destructive: Color,
    val success: Color,
    val dark: Boolean,
)

// Graphite: neutral greys with a faint cool cast, like a monitor housing on set.
internal val SaberDark = Palette(
    background = Color(0xFF0A0A0A), card = Color(0xFF141414), cardTop = Color(0xFF141414), border = Color(0x1AFFFFFF),
    muted = Color(0xFF1F1F1F), fg = Color(0xFFF5F5F5), mutedFg = Color(0xFFA3A3A3), subtle = Color(0xFF6B6B6B),
    brand = Color(0xFFF5F5F5), onBrand = Color(0xFF0A0A0A), primary = Color(0xFFF5F5F5), onPrimary = Color(0xFF0A0A0A),
    destructive = Color(0xFFF5F5F5), success = Color(0xFFF5F5F5), dark = true,
)

internal val SaberLight = Palette(
    background = Color(0xFFF5F5F5), card = Color(0xFFFFFFFF), cardTop = Color(0xFFFFFFFF), border = Color(0x14000000),
    muted = Color(0xFFEBEBEB), fg = Color(0xFF0A0A0A), mutedFg = Color(0xFF5C5C5C), subtle = Color(0xFF8A8A8A),
    brand = Color(0xFF0A0A0A), onBrand = Color(0xFFFFFFFF), primary = Color(0xFF0A0A0A), onPrimary = Color(0xFFFFFFFF),
    destructive = Color(0xFF0A0A0A), success = Color(0xFF0A0A0A), dark = false,
)

internal val LocalPalette = staticCompositionLocalOf { SaberDark }

/** Every colour and size the app uses. Colours follow the current palette. */
internal object Tokens {
    val background: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.background
    val card: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.card
    val cardTop: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.cardTop
    val border: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.border
    val muted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
    val fg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg
    val mutedFg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.mutedFg
    val subtle: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.subtle
    val brand: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.brand
    val onBrand: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onBrand
    val primary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.primary
    val onPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onPrimary
    val destructive: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.destructive
    val success: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.success
    val dark: Boolean @Composable @ReadOnlyComposable get() = LocalPalette.current.dark

    /** The camera well and the scrim over it are dark in both modes: the feed is the picture. */
    val well = Color(0xFF000000)
    val scrim = Color(0x99000000)
    val onScrim = Color(0xFFF5F5F5)
    /** The tally light, live and recording only. The UI is monochrome, so it is plain white. */
    val tally = Color(0xFFFFFFFF)
    /** White the viewfinder turns to light a face from the front camera. */
    val fill = Color(0xFFFFFFFF)

    // Controls 10, cards 16; nested corners subtract the padding between them.
    val radiusSm = 4.dp
    val radiusMd = 8.dp
    val radiusLg = 10.dp
    val radiusXl = 12.dp
    val radius2xl = 16.dp
    val gutter = 20.dp
    val controlHeight = 48.dp
}

// Two weights, 400 and 500. Hierarchy comes from size and colour; only the countdown is tight-tracked display type.
private fun type(fg: Color) = Typography(
    displayLarge = TextStyle(fontSize = 96.sp, lineHeight = 100.sp, fontWeight = FontWeight.Medium, letterSpacing = (-2).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = fg),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(Tokens.radiusSm),
    small = RoundedCornerShape(Tokens.radiusMd),
    medium = RoundedCornerShape(Tokens.radiusXl),
    large = RoundedCornerShape(Tokens.radius2xl),
    extraLarge = RoundedCornerShape(Tokens.radius2xl),
)

@Composable
internal fun RehearseTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    val p = if (dark) SaberDark else SaberLight
    val scheme = if (dark) darkColorScheme(
        primary = p.primary, onPrimary = p.onPrimary, secondary = p.brand, onSecondary = p.onBrand, tertiary = p.success,
        error = p.destructive, background = p.background, onBackground = p.fg, surface = p.card, onSurface = p.fg,
        surfaceVariant = p.muted, onSurfaceVariant = p.mutedFg, surfaceContainer = p.card, surfaceContainerHigh = p.cardTop,
        surfaceContainerHighest = p.muted, outline = p.border, outlineVariant = p.border,
    ) else lightColorScheme(
        primary = p.primary, onPrimary = p.onPrimary, secondary = p.brand, onSecondary = p.onBrand, tertiary = p.success,
        error = p.destructive, background = p.background, onBackground = p.fg, surface = p.card, onSurface = p.fg,
        surfaceVariant = p.muted, onSurfaceVariant = p.mutedFg, surfaceContainer = p.card, surfaceContainerHigh = p.card,
        surfaceContainerHighest = p.muted, outline = p.border, outlineVariant = p.border,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = type(p.fg), shapes = shapes, content = content)
    }
}
