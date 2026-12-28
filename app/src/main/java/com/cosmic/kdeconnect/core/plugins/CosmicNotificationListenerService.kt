package com.cosmic.kdeconnect.core.plugins

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.core.service.CosmicEngineHolder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Android sistem bildirimlerini COSMIC masaüstüne yansıtan, satır içi yanıt (`reply`),
 * bildirim aksiyon düğmeleri (`action`) ve uzaktan temizleme (`cancel`) destekli servis.
 */
class CosmicNotificationListenerService : NotificationListenerService() {
    private data class ReplyTarget(
        val pendingIntent: PendingIntent,
        val remoteInput: RemoteInput,
    )

    private val replyTargets = ConcurrentHashMap<String, ReplyTarget>()
    private val notifActions = ConcurrentHashMap<String, Map<String, PendingIntent>>()
    private val keyToReplyId = ConcurrentHashMap<String, String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = this
        CosmicEngineHolder.currentOrNull()?.logExternal("Bildirim Dinleyici (NotificationListener) bağlandı.")
        sendAllActiveToConnectedPeers()
    }

    override fun onListenerDisconnected() {
        if (activeInstance === this) {
            activeInstance = null
        }
        replyTargets.clear()
        notifActions.clear()
        keyToReplyId.clear()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val engine = CosmicEngineHolder.currentOrNull() ?: return
        val paired = engine.snapshot.value.connectedDevices.filter { it.paired }
        if (paired.isEmpty()) return

        val pkt = buildNotificationPacket(sbn, silent = false) ?: return
        paired.forEach { peer -> engine.sendPacketAsync(peer.deviceId, pkt) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val key = sbn.key ?: return
        keyToReplyId.remove(key)?.let { replyTargets.remove(it) }
        notifActions.remove(key)

        val engine = CosmicEngineHolder.currentOrNull() ?: return
        val paired = engine.snapshot.value.connectedDevices.filter { it.paired }
        if (paired.isEmpty()) return

        val cancelPkt = NetworkPacket(
            type = "kdeconnect.notification",
            body = buildJsonObject {
                put("id", key)
                put("isCancel", true)
            },
        )
        paired.forEach { peer -> engine.sendPacketAsync(peer.deviceId, cancelPkt) }
    }

    fun sendAllActiveToPeer(deviceId: String) {
        val engine = CosmicEngineHolder.currentOrNull() ?: return
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in active) {
            val pkt = buildNotificationPacket(sbn, silent = true) ?: continue
            engine.sendPacketAsync(deviceId, pkt)
        }
    }

    private fun sendAllActiveToConnectedPeers() {
        val engine = CosmicEngineHolder.currentOrNull() ?: return
        engine.snapshot.value.connectedDevices
            .filter { it.paired }
            .forEach { peer -> sendAllActiveToPeer(peer.deviceId) }
    }

    private fun handleRemoteReply(replyId: String, message: String): Boolean {
        val target = replyTargets[replyId] ?: return false
        return runCatching {
            val fillIn = Intent()
            val bundle = Bundle().apply {
                putCharSequence(target.remoteInput.resultKey, message)
            }
            RemoteInput.addResultsToIntent(arrayOf(target.remoteInput), fillIn, bundle)
            target.pendingIntent.send(this, 0, fillIn)
            true
        }.getOrDefault(false)
    }

    private fun handleRemoteAction(notifKey: String, actionTitle: String): Boolean {
        val pi = notifActions[notifKey]?.get(actionTitle) ?: return false
        return runCatching {
            pi.send()
            true
        }.getOrDefault(false)
    }

    private fun handleRemoteCancel(notifKey: String) {
        runCatching { cancelNotification(notifKey) }
    }

    private fun buildNotificationPacket(
        sbn: StatusBarNotification,
        silent: Boolean,
    ): NetworkPacket? {
        val notif = sbn.notification ?: return null
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
        if ((notif.flags and Notification.FLAG_LOCAL_ONLY) != 0) return null
        if (sbn.isOngoing && !sbn.isClearable) return null

        val pkg = sbn.packageName.orEmpty()
        val hub = CosmicEngineHolder.getOrCreatePluginHub(applicationContext)
        val appName = resolveAppLabel(pkg)
        hub.notificationFilter.recordSeenApp(pkg, appName)

        if (!hub.notificationFilter.isForwardingAllowed(pkg, packageName)) {
            return null
        }

        val extras = notif.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val text = when {
            bigText.isNotEmpty() -> bigText
            normalText.isNotEmpty() -> normalText
            subText.isNotEmpty() -> subText
            else -> ""
        }
        if (title.isEmpty() && text.isEmpty()) return null

        val key = sbn.key
        var replyId: String? = null
        val actionMap = LinkedHashMap<String, PendingIntent>()
        val actionTitles = mutableListOf<String>()

        notif.actions?.forEach { action ->
            val remoteInputs = action.remoteInputs
            if (!remoteInputs.isNullOrEmpty() && action.actionIntent != null && replyId == null) {
                val id = keyToReplyId[key] ?: UUID.randomUUID().toString()
                keyToReplyId[key] = id
                replyTargets[id] = ReplyTarget(action.actionIntent, remoteInputs.first())
                replyId = id
            } else {
                val label = action.title?.toString()?.trim().orEmpty()
                if (label.isNotEmpty() && action.actionIntent != null && !actionMap.containsKey(label)) {
                    actionMap[label] = action.actionIntent
                    actionTitles.add(label)
                }
            }
        }
        if (actionMap.isNotEmpty()) {
            notifActions[key] = actionMap
        }

        val ticker = when {
            title.isNotEmpty() && text.isNotEmpty() -> "$title: $text"
            title.isNotEmpty() -> title
            else -> text
        }

        return NetworkPacket(
            type = "kdeconnect.notification",
            body = buildJsonObject {
                put("id", key)
                put("appName", appName)
                put("title", title)
                put("text", text)
                put("ticker", ticker)
                put("isClearable", sbn.isClearable)
                put("silent", silent)
                put("time", sbn.postTime.toString())
                if (replyId != null) {
                    put("requestReplyId", replyId)
                }
                if (actionTitles.isNotEmpty()) {
                    put("actions", stringArray(actionTitles))
                }
            },
        )
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg.isBlank()) return "Uygulama"
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString().trim().ifEmpty { pkg }
        }.getOrDefault(pkg)
    }

    private fun stringArray(items: List<String>): JsonArray = buildJsonArray {
        items.forEach { add(JsonPrimitive(it)) }
    }

    companion object {
        @Volatile
        private var activeInstance: CosmicNotificationListenerService? = null

        fun isConnected(): Boolean = activeInstance != null

        fun pushActiveToPeer(deviceId: String) {
            activeInstance?.sendAllActiveToPeer(deviceId)
        }

        fun handleIncomingPacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
            return when (packet.type) {
                "kdeconnect.notification.request" -> {
                    val cancelKey = packet.bodyString("cancel")?.trim().orEmpty()
                    if (cancelKey.isNotEmpty()) {
                        activeInstance?.handleRemoteCancel(cancelKey)
                    } else if (packet.bodyBool("request") == true) {
                        activeInstance?.sendAllActiveToPeer(device.deviceId)
                    }
                    true
                }
                "kdeconnect.notification.reply" -> {
                    val replyId = packet.bodyString("requestReplyId")?.trim().orEmpty()
                    val msg = packet.bodyString("message").orEmpty()
                    if (replyId.isNotEmpty() && msg.isNotBlank()) {
                        val ok = activeInstance?.handleRemoteReply(replyId, msg) ?: false
                        CosmicEngineHolder.currentOrNull()?.logExternal(
                            if (ok) "${device.deviceName} bildirim yanıtı gönderildi."
                            else "Bildirim yanıtı gönderilemedi (süresi dolmuş olabilir).",
                        )
                    }
                    true
                }
                "kdeconnect.notification.action" -> {
                    val key = packet.bodyString("key")?.trim().orEmpty()
                    val action = packet.bodyString("action")?.trim().orEmpty()
                    if (key.isNotEmpty() && action.isNotEmpty()) {
                        activeInstance?.handleRemoteAction(key, action)
                    }
                    true
                }
                else -> false
            }
        }
    }
}
