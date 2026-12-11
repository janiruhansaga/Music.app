package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.preferences.AppColorPalette

@Immutable
data class PalettePreviewTokens(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val canvas: Color,
    val surface: Color,
)

fun palettePreviewTokens(palette: AppColorPalette): PalettePreviewTokens = when (palette) {
    AppColorPalette.CRIMSON_NIGHT -> PalettePreviewTokens(
        primary = CoralPrimary,
        secondary = AmethystSecondary,
        tertiary = AmberTertiary,
        canvas = ObsidianCanvas,
        surface = ObsidianSurfaceHigh,
    )
    AppColorPalette.OCEAN_CYAN -> PalettePreviewTokens(
        primary = Color(0xFF00D4FF),
        secondary = Color(0xFF3B82F6),
        tertiary = Color(0xFF2DD4BF),
        canvas = Color(0xFF050D18),
        surface = Color(0xFF102238),
    )
    AppColorPalette.ROYAL_AMETHYST -> PalettePreviewTokens(
        primary = Color(0xFFA855F7),
        secondary = Color(0xFFEC4899),
        tertiary = Color(0xFF818CF8),
        canvas = Color(0xFF0B0716),
        surface = Color(0xFF1C1333),
    )
    AppColorPalette.EMERALD_AURORA -> PalettePreviewTokens(
        primary = Color(0xFF10B981),
        secondary = Color(0xFF84CC16),
        tertiary = Color(0xFF14B8A6),
        canvas = Color(0xFF05120E),
        surface = Color(0xFF102820),
    )
    AppColorPalette.SUNSET_AMBER -> PalettePreviewTokens(
        primary = Color(0xFFFF7A18),
        secondary = Color(0xFFFBBF24),
        tertiary = Color(0xFFFB7185),
        canvas = Color(0xFF130B06),
        surface = Color(0xFF28190E),
    )
    AppColorPalette.ROSE_SAKURA -> PalettePreviewTokens(
        primary = Color(0xFFF43F5E),
        secondary = Color(0xFFE879F9),
        tertiary = Color(0xFFFDA4AF),
        canvas = Color(0xFF130810),
        surface = Color(0xFF291223),
    )
    AppColorPalette.MIDNIGHT_MONO -> PalettePreviewTokens(
        primary = Color(0xFFE2E8F0),
        secondary = Color(0xFF38BDF8),
        tertiary = Color(0xFF94A3B8),
        canvas = Color(0xFF080A0F),
        surface = Color(0xFF171B24),
    )
}

private fun darkColorSchemeFor(palette: AppColorPalette): ColorScheme = when (palette) {
    AppColorPalette.CRIMSON_NIGHT -> darkColorScheme(
        primary = CoralPrimary,
        onPrimary = Color.White,
        primaryContainer = CoralContainer,
        onPrimaryContainer = CoralPrimaryLight,
        secondary = AmethystSecondary,
        onSecondary = Color(0xFF261700),
        secondaryContainer = AmethystContainer,
        onSecondaryContainer = Color(0xFFFFE2A8),
        tertiary = AmberTertiary,
        onTertiary = Color(0xFF002114),
        background = ObsidianCanvas,
        onBackground = TextPrimaryDark,
        surface = ObsidianSurface,
        onSurface = TextPrimaryDark,
        surfaceVariant = ObsidianSurfaceHigh,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainerLow = ObsidianSurface,
        surfaceContainer = ObsidianSurfaceHigh,
        surfaceContainerHigh = ObsidianSurfaceHighest,
        outline = ObsidianOutline,
        outlineVariant = Color(0xFF222E4B),
    )

    AppColorPalette.OCEAN_CYAN -> darkColorScheme(
        primary = Color(0xFF00D4FF),
        onPrimary = Color(0xFF001F29),
        primaryContainer = Color(0xFF083952),
        onPrimaryContainer = Color(0xFFB5F0FF),
        secondary = Color(0xFF60A5FA),
        onSecondary = Color(0xFF001D3D),
        secondaryContainer = Color(0xFF142E54),
        onSecondaryContainer = Color(0xFFD6E7FF),
        tertiary = Color(0xFF2DD4BF),
        onTertiary = Color(0xFF00201C),
        background = Color(0xFF050D18),
        onBackground = Color(0xFFF2F9FF),
        surface = Color(0xFF0A1626),
        onSurface = Color(0xFFF2F9FF),
        surfaceVariant = Color(0xFF102238),
        onSurfaceVariant = Color(0xFFA8C2DB),
        surfaceContainerLow = Color(0xFF0A1626),
        surfaceContainer = Color(0xFF102238),
        surfaceContainerHigh = Color(0xFF172F4D),
        outline = Color(0xFF2B486B),
        outlineVariant = Color(0xFF1C324E),
    )

    AppColorPalette.ROYAL_AMETHYST -> darkColorScheme(
        primary = Color(0xFFA855F7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3E1866),
        onPrimaryContainer = Color(0xFFEBD4FF),
        secondary = Color(0xFFEC4899),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFF541439),
        onSecondaryContainer = Color(0xFFFFD6EB),
        tertiary = Color(0xFF818CF8),
        onTertiary = Color(0xFF0F133A),
        background = Color(0xFF0B0716),
        onBackground = Color(0xFFF9F5FF),
        surface = Color(0xFF130D24),
        onSurface = Color(0xFFF9F5FF),
        surfaceVariant = Color(0xFF1C1333),
        onSurfaceVariant = Color(0xFFC2B4DC),
        surfaceContainerLow = Color(0xFF130D24),
        surfaceContainer = Color(0xFF1C1333),
        surfaceContainerHigh = Color(0xFF271B45),
        outline = Color(0xFF45336B),
        outlineVariant = Color(0xFF2D204B),
    )

    AppColorPalette.EMERALD_AURORA -> darkColorScheme(
        primary = Color(0xFF10B981),
        onPrimary = Color(0xFF002116),
        primaryContainer = Color(0xFF0C3E2D),
        onPrimaryContainer = Color(0xFFAEF8DC),
        secondary = Color(0xFFA3E635),
        onSecondary = Color(0xFF1A2800),
        secondaryContainer = Color(0xFF293B0B),
        onSecondaryContainer = Color(0xFFE4FCA8),
        tertiary = Color(0xFF2DD4BF),
        onTertiary = Color(0xFF00201C),
        background = Color(0xFF05120E),
        onBackground = Color(0xFFF2FFF9),
        surface = Color(0xFF0B1C16),
        onSurface = Color(0xFFF2FFF9),
        surfaceVariant = Color(0xFF102820),
        onSurfaceVariant = Color(0xFFA6C9BC),
        surfaceContainerLow = Color(0xFF0B1C16),
        surfaceContainer = Color(0xFF102820),
        surfaceContainerHigh = Color(0xFF17362C),
        outline = Color(0xFF2B5446),
        outlineVariant = Color(0xFF1A392F),
    )

    AppColorPalette.SUNSET_AMBER -> darkColorScheme(
        primary = Color(0xFFFF7A18),
        onPrimary = Color(0xFF290F00),
        primaryContainer = Color(0xFF562506),
        onPrimaryContainer = Color(0xFFFFD8BA),
        secondary = Color(0xFFFBBF24),
        onSecondary = Color(0xFF2A1B00),
        secondaryContainer = Color(0xFF473207),
        onSecondaryContainer = Color(0xFFFFECB3),
        tertiary = Color(0xFFFB7185),
        onTertiary = Color(0xFF330610),
        background = Color(0xFF130B06),
        onBackground = Color(0xFFFFF8F2),
        surface = Color(0xFF1D120A),
        onSurface = Color(0xFFFFF8F2),
        surfaceVariant = Color(0xFF28190E),
        onSurfaceVariant = Color(0xFFD6BCA9),
        surfaceContainerLow = Color(0xFF1D120A),
        surfaceContainer = Color(0xFF28190E),
        surfaceContainerHigh = Color(0xFF362214),
        outline = Color(0xFF5C3E29),
        outlineVariant = Color(0xFF3E291A),
    )

    AppColorPalette.ROSE_SAKURA -> darkColorScheme(
        primary = Color(0xFFF43F5E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF571224),
        onPrimaryContainer = Color(0xFFFFD2DA),
        secondary = Color(0xFFE879F9),
        onSecondary = Color(0xFF33053B),
        secondaryContainer = Color(0xFF4A1352),
        onSecondaryContainer = Color(0xFFFAD8FF),
        tertiary = Color(0xFFFDA4AF),
        onTertiary = Color(0xFF3A0914),
        background = Color(0xFF130810),
        onBackground = Color(0xFFFFF5FA),
        surface = Color(0xFF1E0D1A),
        onSurface = Color(0xFFFFF5FA),
        surfaceVariant = Color(0xFF291223),
        onSurfaceVariant = Color(0xFFD7B5CC),
        surfaceContainerLow = Color(0xFF1E0D1A),
        surfaceContainer = Color(0xFF291223),
        surfaceContainerHigh = Color(0xFF381A30),
        outline = Color(0xFF5C2E50),
        outlineVariant = Color(0xFF401F38),
    )

    AppColorPalette.MIDNIGHT_MONO -> darkColorScheme(
        primary = Color(0xFFE2E8F0),
        onPrimary = Color(0xFF090D14),
        primaryContainer = Color(0xFF2B3240),
        onPrimaryContainer = Color(0xFFF8FAFC),
        secondary = Color(0xFF38BDF8),
        onSecondary = Color(0xFF001E2E),
        secondaryContainer = Color(0xFF133045),
        onSecondaryContainer = Color(0xFFCDEEFF),
        tertiary = Color(0xFF94A3B8),
        onTertiary = Color(0xFF0E131B),
        background = Color(0xFF080A0F),
        onBackground = Color(0xFFF8FAFC),
        surface = Color(0xFF10131A),
        onSurface = Color(0xFFF8FAFC),
        surfaceVariant = Color(0xFF171B24),
        onSurfaceVariant = Color(0xFFAAB4C4),
        surfaceContainerLow = Color(0xFF10131A),
        surfaceContainer = Color(0xFF171B24),
        surfaceContainerHigh = Color(0xFF212734),
        outline = Color(0xFF3A4356),
        outlineVariant = Color(0xFF262D3B),
    )
}

private val JHMusicLightColorScheme = lightColorScheme(
    primary = CoralPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E0),
    onPrimaryContainer = Color(0xFF3E0014),
    secondary = Color(0xFF6B3FD6),
    onSecondary = Color.White,
    background = AlabasterCanvas,
    onBackground = TextPrimaryLight,
    surface = AlabasterSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = AlabasterSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
)

private val JHMusicShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun JHMusicTheme(
    colorPalette: AppColorPalette = AppColorPalette.CRIMSON_NIGHT,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) darkColorSchemeFor(colorPalette) else JHMusicLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = JHMusicTypography,
        shapes = JHMusicShapes,
        content = content,
    )
}
