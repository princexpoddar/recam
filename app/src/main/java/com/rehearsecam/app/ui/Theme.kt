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
 * Colour roles, ported from the SABER design system (Tailwind 4 OKLCH tokens, see the SABER bundle's
 * SABER_DESIGN_SYSTEM.md). Light: alabaster ground, white cards, saffron brand. Dark: deep zinc ground, zinc cards,
 * luminous amber brand.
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

internal val SaberLight = Palette(
    background = Color(0xFFFAF9F7), card = Color(0xFFFFFFFF), cardTop = Color(0xFFFFFFFF), border = Color(0xFFE4E4E7),
    muted = Color(0xFFF4F4F5), fg = Color(0xFF18181B), mutedFg = Color(0xFF71717A), subtle = Color(0xFFA1A1AA),
    brand = Color(0xFFEA580C), onBrand = Color(0xFFFFFFFF), primary = Color(0xFFEA580C), onPrimary = Color(0xFFFFFFFF),
    destructive = Color(0xFFDC2626), success = Color(0xFF16A34A), dark = false,
)

internal val SaberDark = Palette(
    background = Color(0xFF09090B), card = Color(0xFF141416), cardTop = Color(0xFF1C1C1F), border = Color(0xFF27272A),
    muted = Color(0xFF27272A), fg = Color(0xFFFAFAFA), mutedFg = Color(0xFFA1A1AA), subtle = Color(0xFF71717A),
    brand = Color(0xFFFB923C), onBrand = Color(0xFF18181B), primary = Color(0xFFFAFAFA), onPrimary = Color(0xFF18181B),
    destructive = Color(0xFFEF4444), success = Color(0xFF22C55E), dark = true,
)

internal val LocalPalette = staticCompositionLocalOf { SaberLight }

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
    val well = Color(0xFF0B0B0D)
    val scrim = Color(0xB80B0B0D)
    val onScrim = Color(0xFFFAFAFA)
    /** Warm white the viewfinder turns to light a face from the front camera. */
    val fill = Color(0xFFFFE8CE)

    // SABER radius scale (base 0.625 rem).
    val radiusSm = 6.dp
    val radiusMd = 8.dp
    val radiusLg = 10.dp
    val radiusXl = 14.dp
    val radius2xl = 18.dp
    val gutter = 16.dp
    val controlHeight = 50.dp
}

private fun type(fg: Color) = Typography(
    displayLarge = TextStyle(fontSize = 96.sp, lineHeight = 100.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = fg),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    // SABER's tracked capitals for section and stat labels.
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(Tokens.radiusSm),
    small = RoundedCornerShape(Tokens.radiusMd),
    medium = RoundedCornerShape(Tokens.radiusXl),
    large = RoundedCornerShape(Tokens.radius2xl),
    extraLarge = RoundedCornerShape(Tokens.radius2xl),
)

@Composable
internal fun RehearseTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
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
