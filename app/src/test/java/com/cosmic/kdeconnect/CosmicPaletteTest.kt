package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.ui.theme.CosmicAccentPreset
import com.cosmic.kdeconnect.ui.theme.CosmicPalette
import com.cosmic.kdeconnect.ui.theme.CosmicThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CosmicPaletteTest {
    @Test
    fun resolvesDarkAmoledAndLightModesCorrectly() {
        val dark = CosmicPalette.resolve(CosmicThemeMode.DARK, systemIsDark = false)
        assertTrue(dark.isDark)
        assertEquals(0xFF1B1B1B.toInt(), dark.bgBase.value.shr(32).toInt())

        val amoled = CosmicPalette.resolve(CosmicThemeMode.AMOLED, systemIsDark = false)
        assertTrue(amoled.isDark)
        assertEquals(0xFF000000.toInt(), amoled.bgBase.value.shr(32).toInt())

        val light = CosmicPalette.resolve(CosmicThemeMode.LIGHT, systemIsDark = true)
        assertFalse(light.isDark)
        assertEquals(0xFFF4F4F4.toInt(), light.bgBase.value.shr(32).toInt())

        val sysDark = CosmicPalette.resolve(
            CosmicThemeMode.SYSTEM,
            systemIsDark = true,
            accent = CosmicAccentPreset.SIGNAL_ORANGE,
        )
        assertTrue(sysDark.isDark)
        assertEquals(CosmicAccentPreset.SIGNAL_ORANGE.darkAccent, sysDark.accentBase)
    }
}
