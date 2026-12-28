package com.cosmic.kdeconnect.core.plugins

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.cosmic.kdeconnect.R
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.TlsPayloadTransfer
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.ui.photo.RemotePhotoActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Uzaktan fotoğraf çekimi eklentisi (`kdeconnect.photo.request` -> `kdeconnect.photo`).
 * PC'deki "Fotoğraf Çek" tuşuna basıldığında CameraX vizörünü açar, çekilen fotoğrafı
 * mTLS yük kanalından doğrudan PC'ye iletir; iptalde `cancel: true` yollar.
 */
class PhotoPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    private val scopeLock = Any()
    private var scope: CoroutineScope? = null

    init {
        ensurePhotoChannel()
    }

    private fun activeScope(): CoroutineScope = synchronized(scopeLock) {
        scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
    }

    fun stop() {
        synchronized(scopeLock) {
            scope?.cancel()
            scope = null
        }
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.photo.request") return false
        launchRemoteCamera(device.deviceId, device.deviceName, triggeredByPc = true)
        engine.logExternal("${device.deviceName} uzaktan fotoğraf çekimi istedi.")
        return true
    }

    fun launchRemoteCamera(deviceId: String, deviceName: String, triggeredByPc: Boolean) {
        val intent = Intent(appContext, RemotePhotoActivity::class.java).apply {
            putExtra(RemotePhotoActivity.EXTRA_DEVICE_ID, deviceId)
            putExtra(RemotePhotoActivity.EXTRA_DEVICE_NAME, deviceName)
            putExtra(RemotePhotoActivity.EXTRA_TRIGGERED_BY_PC, triggeredByPc)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }

        if (triggeredByPc) {
            postCameraRequestNotification(deviceName, intent)
        }
        runCatching { appContext.startActivity(intent) }
    }

    fun sendCapturedPhoto(deviceId: String, photoFile: File, onFinished: (Boolean, String) -> Unit = { _, _ -> }) {
        val device = engine.snapshot.value.connectedDevices.firstOrNull { it.deviceId == deviceId && it.paired }
        if (device == null) {
            runCatching { photoFile.delete() }
            onFinished(false, "PC bağlantısı koptu")
            return
        }

        activeScope().launch {
            try {
                val bytesLen = photoFile.length()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val filename = "COSMIC_$stamp.jpg"
                val server = TlsPayloadTransfer.bindTransferServer()

                val pkt = Stage7ProtocolCodec.photoFilePacket(
                    filename = filename,
                    payloadSize = bytesLen,
                    port = server.localPort,
                )
                if (!engine.sendPacket(device.deviceId, pkt)) {
                    runCatching { server.close() }
                    onFinished(false, "Fotoğraf paketi gönderilemedi")
                    return@launch
                }

                val res = photoFile.inputStream().use { stream ->
                    TlsPayloadTransfer.servePayload(
                        server = server,
                        sslContext = engine.sslContext,
                        expectedFingerprint = device.fingerprint,
                        inputStream = stream,
                        totalBytes = bytesLen,
                    )
                }

                res.onSuccess {
                    engine.logExternal("Uzaktan fotoğraf ${device.deviceName} cihazına gönderildi ($filename).")
                    onFinished(true, "$filename gönderildi")
                }.onFailure { err ->
                    engine.logExternal("Fotoğraf aktarımı başarısız: ${err.message}")
                    onFinished(false, err.message ?: "Aktarım başarısız")
                }
            } finally {
                runCatching { photoFile.delete() }
                cancelCameraNotification()
            }
        }
    }

    fun sendPhotoCancelled(deviceId: String) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.photoCancelPacket())
        cancelCameraNotification()
    }

    private fun postCameraRequestNotification(peerName: String, intent: Intent) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val pending = PendingIntent.getActivity(
            appContext,
            PHOTO_NOTIF_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(appContext, CHANNEL_PHOTO)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle("$peerName Fotoğraf İstiyor")
            .setContentText("Kamerayı açıp çekmek için dokun")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(PHOTO_NOTIF_ID, notif)
    }

    private fun cancelCameraNotification() {
        runCatching {
            appContext.getSystemService(NotificationManager::class.java)?.cancel(PHOTO_NOTIF_ID)
        }
    }

    private fun ensurePhotoChannel() {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PHOTO,
                "Uzaktan Fotoğraf Çekimi",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "PC'den fotoğraf çekme isteği geldiğinde kamerayı açar."
            },
        )
    }

    companion object {
        const val CHANNEL_PHOTO = "cosmic_photo_channel"
        const val PHOTO_NOTIF_ID = 4100
    }
}
