package com.cosmic.kdeconnect.core.plugins

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.cosmic.kdeconnect.MainActivity
import com.cosmic.kdeconnect.R
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.ui.findmyphone.FindMyPhoneActivity
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gelen `kdeconnect.ping` bildirimlerini ve sessiz modda bile tam ses çalan
 * `kdeconnect.findmyphone.request` alarmını yönetir.
 */
class PingAndFindMyPhonePlugin(context: Context) {
    private val appContext = context.applicationContext
    private val nextPingNotifId = AtomicInteger(2100)

    init {
        ensureChannels()
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        return when (packet.type) {
            "kdeconnect.ping" -> {
                val msg = packet.bodyString("message").orEmpty().ifBlank { "Ping!" }
                showPingNotification(device.deviceName, msg)
                true
            }
            "kdeconnect.findmyphone.request" -> {
                triggerFindMyPhone(device.deviceName)
                true
            }
            else -> false
        }
    }

    private fun showPingNotification(peerName: String, message: String) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            appContext,
            200,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(appContext, CHANNEL_PING)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle("$peerName · Ping")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(nextPingNotifId.incrementAndGet(), notif)
    }

    private fun triggerFindMyPhone(peerName: String) {
        val alarmIntent = Intent(appContext, FindMyPhoneActivity::class.java).apply {
            putExtra(FindMyPhoneActivity.EXTRA_PEER_NAME, peerName)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }

        val fullScreenPending = PendingIntent.getActivity(
            appContext,
            FIND_MY_PHONE_NOTIF_ID,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val nm = appContext.getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(appContext, CHANNEL_FIND_MY_PHONE)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle("Telefonumu Bul ($peerName)")
            .setContentText("Alarmı susturmak için dokun")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)
            .build()
        nm?.notify(FIND_MY_PHONE_NOTIF_ID, notif)

        runCatching { appContext.startActivity(alarmIntent) }
    }

    private fun ensureChannels() {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PING,
                "Ping Bildirimleri",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "COSMIC PC'den gönderilen anlık ping mesajları."
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_FIND_MY_PHONE,
                "Telefonumu Bul Alarmı",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "PC'den telefon çaldırma isteği geldiğinde tam ekran alarm gösterir."
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
        )
    }

    companion object {
        const val CHANNEL_PING = "cosmic_ping_channel"
        const val CHANNEL_FIND_MY_PHONE = "cosmic_findmyphone_channel"
        const val FIND_MY_PHONE_NOTIF_ID = 2999
    }
}
