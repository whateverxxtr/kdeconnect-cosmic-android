package com.cosmic.kdeconnect.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class CosmicThemeMode(val label: String) {
    SYSTEM("Sistem"),
    DARK("COSMIC Koyu"),
    AMOLED("AMOLED Siyah"),
    LIGHT("COSMIC Açık"),
}

enum class CosmicAccentPreset(
    val label: String,
    val darkAccent: Color,
    val darkOnAccent: Color,
    val lightAccent: Color,
    val lightOnAccent: Color,
) {
    COSMIC_TEAL(
        label = "COSMIC Teal",
        darkAccent = Color(0xFF94EBEB),
        darkOnAccent = Color(0xFF121C1C),
        lightAccent = Color(0xFF00676E),
        lightOnAccent = Color(0xFFFFFFFF),
    ),
    CACHY_CYAN(
        label = "CachyOS Turkuaz",
        darkAccent = Color(0xFF5CE1E6),
        darkOnAccent = Color(0xFF0B1C1E),
        lightAccent = Color(0xFF00707A),
        lightOnAccent = Color(0xFFFFFFFF),
    ),
    SIGNAL_ORANGE(
        label = "Sinyal Turuncu",
        darkAccent = Color(0xFFFF9B54),
        darkOnAccent = Color(0xFF241205),
        lightAccent = Color(0xFFC44D00),
        lightOnAccent = Color(0xFFFFFFFF),
    ),
    NEBULA_VIOLET(
        label = "Nebula Mor",
        darkAccent = Color(0xFFC4A6FF),
        darkOnAccent = Color(0xFF1A102B),
        lightAccent = Color(0xFF6A3AB2),
        lightOnAccent = Color(0xFFFFFFFF),
    ),
    EMERALD(
        label = "Zümrüt",
        darkAccent = Color(0xFF92CF9C),
        darkOnAccent = Color(0xFF0E2113),
        lightAccent = Color(0xFF1F7A3E),
        lightOnAccent = Color(0xFFFFFFFF),
    ),
}

@Immutable
data class CosmicPalette(
    val isDark: Boolean,
    val bgBase: Color,
    val bgOn: Color,
    val bgDivider: Color,
    val primaryBase: Color,
    val primaryOn: Color,
    val primaryDivider: Color,
    val secondaryBase: Color,
    val secondaryOn: Color,
    val mutedText: Color,
    val accentBase: Color,
    val accentOn: Color,
    val accentContainer: Color,
    val buttonBase: Color,
    val buttonOn: Color,
    val success: Color,
    val warning: Color,
    val destructive: Color,
    val radiusXs: Dp = 6.dp,
    val radiusS: Dp = 10.dp,
    val radiusM: Dp = 16.dp,
    val radiusL: Dp = 22.dp,
) {
    companion object {
        fun resolve(
            mode: CosmicThemeMode,
            systemIsDark: Boolean,
            accent: CosmicAccentPreset = CosmicAccentPreset.COSMIC_TEAL,
        ): CosmicPalette {
            val dark = when (mode) {
                CosmicThemeMode.SYSTEM -> systemIsDark
                CosmicThemeMode.DARK, CosmicThemeMode.AMOLED -> true
                CosmicThemeMode.LIGHT -> false
            }
            return when {
                mode == CosmicThemeMode.AMOLED -> amoled(accent)
                dark -> defaultDark(accent)
                else -> defaultLight(accent)
            }
        }

        fun defaultDark(accent: CosmicAccentPreset = CosmicAccentPreset.COSMIC_TEAL): CosmicPalette =
            CosmicPalette(
                isDark = true,
                bgBase = Color(0xFF1B1B1B),
                bgOn = Color(0xFFEBEBEB),
                bgDivider = Color(0xFF383838),
                primaryBase = Color(0xFF262626),
                primaryOn = Color(0xFFF5F5F5),
                primaryDivider = Color(0xFF444444),
                secondaryBase = Color(0xFF333333),
                secondaryOn = Color(0xFFDCDCDC),
                mutedText = Color(0xFFA3A3A3),
                accentBase = accent.darkAccent,
                accentOn = accent.darkOnAccent,
                accentContainer = accent.darkAccent.copy(alpha = 0.16f),
                buttonBase = Color(0xFF3A3A3A),
                buttonOn = Color(0xFFF0F0F0),
                success = Color(0xFF92CF9C),
                warning = Color(0xFFF7E062),
                destructive = Color(0xFFFDA1A0),
            )

        fun amoled(accent: CosmicAccentPreset = CosmicAccentPreset.COSMIC_TEAL): CosmicPalette =
            CosmicPalette(
                isDark = true,
                bgBase = Color(0xFF000000),
                bgOn = Color(0xFFF2F2F2),
                bgDivider = Color(0xFF23262F),
                primaryBase = Color(0xFF12141A),
                primaryOn = Color(0xFFF7F7F7),
                primaryDivider = Color(0xFF2A2F3B),
                secondaryBase = Color(0xFF1B1F29),
                secondaryOn = Color(0xFFD8DEE9),
                mutedText = Color(0xFF959EAE),
                accentBase = accent.darkAccent,
                accentOn = accent.darkOnAccent,
                accentContainer = accent.darkAccent.copy(alpha = 0.18f),
                buttonBase = Color(0xFF222733),
                buttonOn = Color(0xFFF2F4F8),
                success = Color(0xFF92CF9C),
                warning = Color(0xFFF7E062),
                destructive = Color(0xFFFDA1A0),
            )

        fun defaultLight(accent: CosmicAccentPreset = CosmicAccentPreset.COSMIC_TEAL): CosmicPalette =
            CosmicPalette(
                isDark = false,
                bgBase = Color(0xFFF4F4F4),
                bgOn = Color(0xFF1C1C1C),
                bgDivider = Color(0xFFD6D6D6),
                primaryBase = Color(0xFFFFFFFF),
                primaryOn = Color(0xFF181818),
                primaryDivider = Color(0xFFE0E0E0),
                secondaryBase = Color(0xFFE8E8E8),
                secondaryOn = Color(0xFF2D2D2D),
                mutedText = Color(0xFF666666),
                accentBase = accent.lightAccent,
                accentOn = accent.lightOnAccent,
                accentContainer = accent.lightAccent.copy(alpha = 0.12f),
                buttonBase = Color(0xFFE6E6E6),
                buttonOn = Color(0xFF181818),
                success = Color(0xFF268641),
                warning = Color(0xFFA87600),
                destructive = Color(0xFFBA2A2A),
            )
    }
}
