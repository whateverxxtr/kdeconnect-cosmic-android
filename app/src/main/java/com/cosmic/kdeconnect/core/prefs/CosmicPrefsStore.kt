package com.cosmic.kdeconnect.core.prefs

import android.content.Context
import com.cosmic.kdeconnect.ui.theme.CosmicAccentPreset
import com.cosmic.kdeconnect.ui.theme.CosmicThemeMode

/**
 * Tema, vurgu rengi ve cihaz tercihlerini anlık/senkron saklar; uygulama açılışında tema titremesi olmaz.
 */
object CosmicPrefsStore {
    private const val PREFS_NAME = "cosmic_ui_prefs"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_ACCENT_PRESET = "accent_preset"

    fun loadThemeMode(context: Context): CosmicThemeMode {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, null)
        return CosmicThemeMode.entries.firstOrNull { it.name == raw } ?: CosmicThemeMode.DARK
    }

    fun saveThemeMode(context: Context, mode: CosmicThemeMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.name)
            .apply()
    }

    fun loadAccentPreset(context: Context): CosmicAccentPreset {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACCENT_PRESET, null)
        return CosmicAccentPreset.entries.firstOrNull { it.name == raw }
            ?: CosmicAccentPreset.COSMIC_TEAL
    }

    fun saveAccentPreset(context: Context, preset: CosmicAccentPreset) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACCENT_PRESET, preset.name)
            .apply()
    }
}
