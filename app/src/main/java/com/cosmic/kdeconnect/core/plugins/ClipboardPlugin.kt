package com.cosmic.kdeconnect.core.plugins

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ClipboardEntry(
    val content: String,
    val directionLabel: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ClipboardSyncState(
    val autoSyncEnabled: Boolean = true,
    val lastSyncedText: String = "",
    val lastDirection: String = "",
    val history: List<ClipboardEntry> = emptyList(),
)

/**
 * Çift yönlü pano köprüsü (`kdeconnect.clipboard` ve `kdeconnect.clipboard.connect`).
 * Yankı döngüsünü önler, Android 10+ arka plan sınırına uygun şekilde hem canlı dinleme
 * hem de tek dokunuşla PC'ye gönderme sağlar.
 */
class ClipboardPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clipboardManager: ClipboardManager? =
        appContext.getSystemService(ClipboardManager::class.java)

    private val _state = MutableStateFlow(ClipboardSyncState())
    val state: StateFlow<ClipboardSyncState> = _state.asStateFlow()

    @Volatile
    private var lastAppliedFromRemote: String? = null

    @Volatile
    private var lastAppliedAtMs: Long = 0L

    private var listening = false

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!_state.value.autoSyncEnabled) return@OnPrimaryClipChangedListener
        val text = readLocalClipboardText().orEmpty()
        if (text.isBlank()) return@OnPrimaryClipChangedListener
        val now = System.currentTimeMillis()
        if (text == lastAppliedFromRemote && now - lastAppliedAtMs < 3_000L) {
            return@OnPrimaryClipChangedListener
        }
        sendTextToPairedPeers(text, isInitialConnect = false)
    }

    fun start() {
        if (listening) return
        mainHandler.post {
            runCatching {
                clipboardManager?.addPrimaryClipChangedListener(clipListener)
                listening = true
            }
        }
    }

    fun stop() {
        if (!listening) return
        listening = false
        mainHandler.post {
            runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(autoSyncEnabled = enabled)
    }

    fun sendInitialClipboard(deviceId: String) {
        if (!_state.value.autoSyncEnabled) return
        mainHandler.post {
            val text = readLocalClipboardText().orEmpty()
            if (text.isNotBlank()) {
                engine.sendPacketAsync(deviceId, NetworkPacket.clipboardConnect(text))
            }
        }
    }

    /**
     * Telefonun güncel panosunu bağlı tüm eşli PC'lere gönderir (Android 10+ güvenliği gereği
     * ön plandayken çağrıldığında her zaman güvenilir şekilde okur).
     */
    fun pushCurrentClipboardToPeers(): Boolean {
        val text = readLocalClipboardText().orEmpty()
        if (text.isBlank()) return false
        return sendTextToPairedPeers(text, isInitialConnect = false)
    }

    fun pushCustomTextToPeers(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return sendTextToPairedPeers(trimmed, isInitialConnect = false)
    }

    fun copyToLocalClipboard(text: String) {
        if (text.isBlank()) return
        lastAppliedFromRemote = text
        lastAppliedAtMs = System.currentTimeMillis()
        mainHandler.post {
            runCatching {
                clipboardManager?.setPrimaryClip(ClipData.newPlainText("KDE Connect COSMIC", text))
            }
        }
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.clipboard" && packet.type != "kdeconnect.clipboard.connect") {
            return false
        }
        if (!_state.value.autoSyncEnabled) return true

        if (packet.type == "kdeconnect.clipboard.connect") {
            val ts = packet.bodyLong("timestamp") ?: 0L
            if (ts == 0L) return true
        }

        val content = packet.bodyString("content").orEmpty()
        if (content.isBlank()) return true

        copyToLocalClipboard(content)
        recordEntry(content, "${device.deviceName} → Telefon")
        engine.logExternal("Pano alındı (${device.deviceName}): ${content.take(40)}")
        return true
    }

    private fun sendTextToPairedPeers(text: String, isInitialConnect: Boolean): Boolean {
        val paired = engine.snapshot.value.connectedDevices.filter { it.paired }
        if (paired.isEmpty()) return false
        val pkt = if (isInitialConnect) {
            NetworkPacket.clipboardConnect(text)
        } else {
            NetworkPacket.clipboard(text)
        }
        paired.forEach { peer -> engine.sendPacketAsync(peer.deviceId, pkt) }
        recordEntry(text, "Telefon → PC")
        engine.logExternal("Pano PC'ye gönderildi (${text.length} karakter)")
        return true
    }

    private fun readLocalClipboardText(): String? {
        return runCatching {
            val clip = clipboardManager?.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            clip.getItemAt(0).coerceToText(appContext)?.toString()
        }.getOrNull()
    }

    private fun recordEntry(content: String, direction: String) {
        val current = _state.value
        val updatedHistory = buildList {
            add(ClipboardEntry(content = content, directionLabel = direction))
            current.history
                .filterNot { it.content == content }
                .take(7)
                .forEach { add(it) }
        }
        _state.value = current.copy(
            lastSyncedText = content,
            lastDirection = direction,
            history = updatedHistory,
        )
    }
}
