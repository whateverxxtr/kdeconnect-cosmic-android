package com.cosmic.kdeconnect.core.plugins

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationFilterState(
    val enabled: Boolean = true,
    val blockedPackages: Set<String> = emptySet(),
    val recentApps: Map<String, String> = emptyMap(),
)

/**
 * Uygulama bazlı bildirim filtresi tercihleri (hangi uygulamaların PC'ye yansıtılmayacağı).
 */
class NotificationFilterStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<NotificationFilterState> = _state.asStateFlow()

    fun isForwardingAllowed(packageName: String, ownPackageName: String): Boolean {
        val current = _state.value
        if (!current.enabled) return false
        if (packageName.isBlank() || packageName == ownPackageName) return false
        if (packageName in DEFAULT_ALWAYS_SKIP) return false
        return packageName !in current.blockedPackages
    }

    fun setMasterEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = _state.value.copy(enabled = enabled)
    }

    fun setPackageBlocked(packageName: String, blocked: Boolean) {
        val next = _state.value.blockedPackages.toMutableSet()
        if (blocked) next.add(packageName) else next.remove(packageName)
        prefs.edit().putStringSet(KEY_BLOCKED, next).apply()
        _state.value = _state.value.copy(blockedPackages = next)
    }

    fun recordSeenApp(packageName: String, appLabel: String) {
        if (packageName.isBlank() || appLabel.isBlank()) return
        val current = _state.value.recentApps
        if (current[packageName] == appLabel) return
        val next = current.toMutableMap()
        next[packageName] = appLabel
        _state.value = _state.value.copy(recentApps = next)
    }

    private fun loadInitial(): NotificationFilterState {
        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val blocked = prefs.getStringSet(KEY_BLOCKED, emptySet())?.toSet() ?: emptySet()
        return NotificationFilterState(enabled = enabled, blockedPackages = blocked)
    }

    companion object {
        private const val PREFS_NAME = "cosmic_notif_filter_prefs"
        private const val KEY_ENABLED = "notif_forward_enabled"
        private const val KEY_BLOCKED = "notif_blocked_packages"

        private val DEFAULT_ALWAYS_SKIP = setOf(
            "com.android.systemui",
            "android",
        )
    }
}
