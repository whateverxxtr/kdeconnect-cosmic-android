package com.cosmic.kdeconnect.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalCosmicPalette = staticCompositionLocalOf { CosmicPalette.defaultDark() }

object CosmicTheme {
    val palette: CosmicPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalCosmicPalette.current
}

private val CosmicTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun CosmicConnectTheme(
    mode: CosmicThemeMode = CosmicThemeMode.DARK,
    accent: CosmicAccentPreset = CosmicAccentPreset.COSMIC_TEAL,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val palette = CosmicPalette.resolve(mode = mode, systemIsDark = systemDark, accent = accent)

    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accentBase,
            onPrimary = palette.accentOn,
            primaryContainer = palette.accentContainer,
            onPrimaryContainer = palette.accentBase,
            secondary = palette.secondaryBase,
            onSecondary = palette.secondaryOn,
            background = palette.bgBase,
            onBackground = palette.bgOn,
            surface = palette.primaryBase,
            onSurface = palette.primaryOn,
            surfaceVariant = palette.secondaryBase,
            onSurfaceVariant = palette.mutedText,
            outline = palette.primaryDivider,
            error = palette.destructive,
        )
    } else {
        lightColorScheme(
            primary = palette.accentBase,
            onPrimary = palette.accentOn,
            primaryContainer = palette.accentContainer,
            onPrimaryContainer = palette.accentBase,
            secondary = palette.secondaryBase,
            onSecondary = palette.secondaryOn,
            background = palette.bgBase,
            onBackground = palette.bgOn,
            surface = palette.primaryBase,
            onSurface = palette.primaryOn,
            surfaceVariant = palette.secondaryBase,
            onSurfaceVariant = palette.mutedText,
            outline = palette.primaryDivider,
            error = palette.destructive,
        )
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(palette.radiusXs),
        small = RoundedCornerShape(palette.radiusS),
        medium = RoundedCornerShape(palette.radiusM),
        large = RoundedCornerShape(palette.radiusL),
    )

    CompositionLocalProvider(LocalCosmicPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CosmicTypography,
            shapes = shapes,
            content = content,
        )
    }
}
