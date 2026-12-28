package com.cosmic.kdeconnect.ui.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.prefs.CosmicPrefsStore
import com.cosmic.kdeconnect.core.service.CosmicConnectService
import com.cosmic.kdeconnect.core.service.CosmicEngineHolder
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.theme.CosmicConnectTheme
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

/**
 * Android sistem Paylaşım Menüsü (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) hedefi.
 * Galeri, Chrome, WhatsApp veya Dosyalar uygulamasından tek dokunuşla PC'ye dosya/URL/metin gönderir.
 */
class ShareTargetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appCtx = applicationContext
        CosmicEngineHolder.getOrCreate(appCtx)
        CosmicConnectService.start(appCtx)

        val payload = extractPayload(intent)
        if (payload == null) {
            Toast.makeText(this, "Paylaşılacak içerik bulunamadı", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val hub = CosmicEngineHolder.getOrCreatePluginHub(appCtx)
        val pairedNow = CosmicEngineHolder.snapshot.value.connectedDevices.filter { it.paired }

        // Tek bir eşli PC zaten bağlıysa hiç sormadan doğrudan gönder!
        if (pairedNow.size == 1) {
            dispatchPayload(hub, pairedNow.first(), payload)
            finish()
            return
        }

        val themeMode = CosmicPrefsStore.loadThemeMode(appCtx)
        val accentPreset = CosmicPrefsStore.loadAccentPreset(appCtx)

        setContent {
            val snapshot by CosmicEngineHolder.snapshot.collectAsStateWithLifecycle()
            val paired = snapshot.connectedDevices.filter { it.paired }
            CosmicConnectTheme(mode = themeMode, accent = accentPreset) {
                ShareTargetChooserScreen(
                    summary = payload.summary,
                    pairedDevices = paired,
                    onSelectDevice = { dev ->
                        dispatchPayload(hub, dev, payload)
                        finish()
                    },
                    onScan = { CosmicConnectService.triggerScan(appCtx) },
                    onCancel = { finish() },
                )
            }
        }
    }

    private fun dispatchPayload(
        hub: com.cosmic.kdeconnect.core.plugins.CosmicPluginHub,
        device: ConnectedDevice,
        payload: IncomingSharePayload,
    ) {
        when (payload) {
            is IncomingSharePayload.Files -> {
                hub.share.sendFiles(device.deviceId, payload.uris)
                Toast.makeText(
                    this,
                    "${payload.uris.size} dosya ${device.deviceName} cihazına gönderiliyor...",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            is IncomingSharePayload.Url -> {
                hub.share.sendUrl(device.deviceId, payload.url)
                Toast.makeText(
                    this,
                    "Bağlantı ${device.deviceName} tarayıcısına gönderildi",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            is IncomingSharePayload.PlainText -> {
                hub.share.sendText(device.deviceId, payload.text)
                Toast.makeText(
                    this,
                    "Metin ${device.deviceName} cihazına gönderildi",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun extractPayload(intent: Intent?): IncomingSharePayload? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val streamUri = readParcelableUri(intent, Intent.EXTRA_STREAM)
                if (streamUri != null) {
                    IncomingSharePayload.Files(listOf(streamUri))
                } else {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                    if (text.isEmpty()) {
                        null
                    } else if (
                        text.startsWith("http://", ignoreCase = true) ||
                        text.startsWith("https://", ignoreCase = true)
                    ) {
                        IncomingSharePayload.Url(text)
                    } else {
                        IncomingSharePayload.PlainText(text)
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = readParcelableUriList(intent, Intent.EXTRA_STREAM)
                if (uris.isNotEmpty()) IncomingSharePayload.Files(uris) else null
            }
            else -> null
        }
    }

    private fun readParcelableUri(intent: Intent, key: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            readLegacyUri(intent, key)
        }
    }

    private fun readParcelableUriList(intent: Intent, key: String): List<Uri> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java).orEmpty()
        } else {
            readLegacyUriList(intent, key)
        }
    }

    @Suppress("DEPRECATION")
    private fun readLegacyUri(intent: Intent, key: String): Uri? =
        intent.getParcelableExtra(key)

    @Suppress("DEPRECATION")
    private fun readLegacyUriList(intent: Intent, key: String): List<Uri> =
        intent.getParcelableArrayListExtra<Uri>(key).orEmpty()

    private sealed interface IncomingSharePayload {
        val summary: String

        data class Files(val uris: List<Uri>) : IncomingSharePayload {
            override val summary: String = "${uris.size} dosya seçildi"
        }

        data class Url(val url: String) : IncomingSharePayload {
            override val summary: String = url
        }

        data class PlainText(val text: String) : IncomingSharePayload {
            override val summary: String = text.take(80)
        }
    }
}

@Composable
private fun ShareTargetChooserScreen(
    summary: String,
    pairedDevices: List<ConnectedDevice>,
    onSelectDevice: (ConnectedDevice) -> Unit,
    onScan: () -> Unit,
    onCancel: () -> Unit,
) {
    val p = CosmicTheme.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase.copy(alpha = 0.94f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        CosmicCard(accentHighlight = true) {
            Text(
                text = "KDE Connect COSMIC ile Paylaş",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = p.primaryOn,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = p.accentBase,
                maxLines = 2,
            )
            Spacer(Modifier.height(14.dp))

            if (pairedDevices.isEmpty()) {
                Text(
                    text = "Şu an bağlı eşli PC görünmüyor. PC açıksa ağı tarayıp birkaç saniye bekle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                Spacer(Modifier.height(12.dp))
                CosmicAccentButton(
                    text = "Ağı Tara",
                    onClick = onScan,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pairedDevices.forEach { dev ->
                        CosmicAccentButton(
                            text = "${dev.deviceName} (${dev.host})",
                            icon = Icons.Rounded.Computer,
                            onClick = { onSelectDevice(dev) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            CosmicSecondaryButton(
                text = "İptal",
                icon = Icons.AutoMirrored.Rounded.Send,
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
