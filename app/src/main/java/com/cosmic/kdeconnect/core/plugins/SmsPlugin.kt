package com.cosmic.kdeconnect.core.plugins

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.SmsManager
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.TlsPayloadTransfer
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * SMS / MMS köprüsü (`kdeconnect.sms.*`).
 * - Konuşma listesi ve sohbet geçmişi (SMS + MMS metin/ekleri)
 * - PC'den Türkçe UTF-8 çok parçalı SMS gönderme
 * - MMS eklerini mTLS kanalından PC'ye aktarma (`kdeconnect.sms.attachment_file`)
 * - Gelen yeni SMS'leri (OTP kodları dahil) ContentObserver ile anında PC'ye itme
 */
class SmsPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    private val scopeLock = Any()
    private var scope: CoroutineScope? = null
    private val lastPushedSmsId = AtomicLong(-1L)
    private var observerRegistered = false

    private fun activeScope(): CoroutineScope = synchronized(scopeLock) {
        scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
    }

    private val smsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            activeScope().launch { pushLatestIncomingSmsIfNew() }
        }
    }

    fun start() {
        if (observerRegistered || !hasReadSmsPermission()) return
        runCatching {
            lastPushedSmsId.set(queryMaxSmsId())
            appContext.contentResolver.registerContentObserver(
                Telephony.Sms.CONTENT_URI,
                true,
                smsObserver,
            )
            observerRegistered = true
        }
    }

    fun stop() {
        if (observerRegistered) {
            observerRegistered = false
            runCatching { appContext.contentResolver.unregisterContentObserver(smsObserver) }
        }
        synchronized(scopeLock) {
            scope?.cancel()
            scope = null
        }
    }

    suspend fun handlePacket(
        device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ): Boolean {
        return when (packet.type) {
            "kdeconnect.sms.request_conversations" -> {
                if (!hasReadSmsPermission()) {
                    engine.logExternal("SMS konuşmaları istendi (${device.deviceName}) ancak SMS izni yok.")
                    return true
                }
                start()
                val convs = withContext(Dispatchers.IO) { queryRecentConversations(limit = 40) }
                if (convs.isNotEmpty()) {
                    reply(SmsAndTelephonyCodec.buildSmsMessagesPacket(convs))
                }
                true
            }
            "kdeconnect.sms.request_conversation" -> {
                if (!hasReadSmsPermission()) return true
                val threadId = packet.bodyLong("threadID") ?: packet.bodyLong("thread_id") ?: return true
                val limit = (packet.bodyInt("numberToRequest") ?: 50).coerceIn(1, 200)
                val msgs = withContext(Dispatchers.IO) { queryConversationMessages(threadId, limit) }
                if (msgs.isNotEmpty()) {
                    reply(SmsAndTelephonyCodec.buildSmsMessagesPacket(msgs))
                }
                true
            }
            "kdeconnect.sms.request" -> {
                val shouldSend = packet.bodyBool("sendSms") ?: true
                if (!shouldSend) return true
                val target = SmsAndTelephonyCodec.extractTargetPhoneNumber(packet)
                val body = packet.bodyString("messageBody").orEmpty()
                if (target.isNullOrBlank() || body.isBlank()) return true
                if (!hasSendSmsPermission()) {
                    engine.logExternal("PC SMS göndermek istedi ancak SEND_SMS izni yok.")
                    return true
                }
                withContext(Dispatchers.IO) {
                    sendSmsMessage(target, body)
                }
                engine.logExternal("${device.deviceName} üzerinden SMS gönderildi -> $target")
                true
            }
            "kdeconnect.sms.request_attachment" -> {
                if (!hasReadSmsPermission()) return true
                val partId = packet.bodyLong("part_id")
                    ?: packet.bodyString("unique_identifier")?.toLongOrNull()
                    ?: return true
                activeScope().launch {
                    serveMmsAttachment(device, partId)
                }
                true
            }
            else -> false
        }
    }

    private fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasSendSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun sendSmsMessage(destination: String, body: String) {
        val manager = resolveSmsManager() ?: return
        runCatching {
            val parts = manager.divideMessage(body)
            if (parts.size <= 1) {
                manager.sendTextMessage(destination, null, body, null, null)
            } else {
                manager.sendMultipartTextMessage(destination, null, parts, null, null)
            }
        }.onFailure { err ->
            engine.logExternal("SMS gönderilemedi ($destination): ${err.message}")
        }
    }

    private fun resolveSmsManager(): SmsManager? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(SmsManager::class.java)
        } else {
            getLegacySmsManager()
        }
    }

    @Suppress("DEPRECATION")
    private fun getLegacySmsManager(): SmsManager? = SmsManager.getDefault()

    private fun queryMaxSmsId(): Long {
        return runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                null,
                null,
                "${Telephony.Sms._ID} DESC LIMIT 1",
            )?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun pushLatestIncomingSmsIfNew() {
        if (!hasReadSmsPermission()) return
        val paired = engine.snapshot.value.connectedDevices.filter { it.paired }
        if (paired.isEmpty()) return

        val prevMax = lastPushedSmsId.get()
        if (prevMax < 0L) {
            lastPushedSmsId.set(queryMaxSmsId())
            return
        }

        val fresh = mutableListOf<SmsWireMessage>()
        var newestId = prevMax
        runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.READ,
                ),
                "${Telephony.Sms._ID} > ?",
                arrayOf(prevMax.toString()),
                "${Telephony.Sms._ID} ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val threadId = c.getLong(1)
                    val address = c.getString(2)?.trim().orEmpty()
                    val body = c.getString(3).orEmpty()
                    val date = c.getLong(4)
                    val type = c.getInt(5)
                    val read = c.getInt(6)
                    if (id > newestId) newestId = id
                    if (address.isNotEmpty() && body.isNotEmpty() && (type == 1 || type == 2)) {
                        fresh.add(
                            SmsWireMessage(
                                id = id,
                                threadId = threadId,
                                addresses = listOf(address),
                                body = body,
                                dateMs = date,
                                type = type,
                                read = read,
                            ),
                        )
                    }
                }
            }
        }

        if (newestId > prevMax) {
            lastPushedSmsId.set(newestId)
        }
        if (fresh.isNotEmpty()) {
            val pkt = SmsAndTelephonyCodec.buildSmsMessagesPacket(fresh)
            paired.forEach { peer -> engine.sendPacketAsync(peer.deviceId, pkt) }
        }
    }

    private fun queryRecentConversations(limit: Int): List<SmsWireMessage> {
        val latestByThread = LinkedHashMap<Long, SmsWireMessage>()
        runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.READ,
                ),
                null,
                null,
                "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext() && latestByThread.size < limit) {
                    val threadId = c.getLong(1)
                    if (latestByThread.containsKey(threadId)) continue
                    val address = c.getString(2)?.trim().orEmpty()
                    val body = c.getString(3).orEmpty()
                    if (address.isEmpty() || body.isEmpty()) continue
                    val type = c.getInt(5)
                    if (type != 1 && type != 2) continue
                    latestByThread[threadId] = SmsWireMessage(
                        id = c.getLong(0),
                        threadId = threadId,
                        addresses = listOf(address),
                        body = body,
                        dateMs = c.getLong(4),
                        type = type,
                        read = c.getInt(6),
                    )
                }
            }
        }
        return latestByThread.values.toList()
    }

    private fun queryConversationMessages(threadId: Long, limit: Int): List<SmsWireMessage> {
        val out = mutableListOf<SmsWireMessage>()
        runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.THREAD_ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.READ,
                ),
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val address = c.getString(2)?.trim().orEmpty()
                    val body = c.getString(3).orEmpty()
                    val type = c.getInt(5)
                    if (address.isEmpty() || (type != 1 && type != 2)) continue
                    out.add(
                        SmsWireMessage(
                            id = c.getLong(0),
                            threadId = c.getLong(1),
                            addresses = listOf(address),
                            body = body,
                            dateMs = c.getLong(4),
                            type = type,
                            read = c.getInt(6),
                        ),
                    )
                }
            }
        }

        // Aynı sohbete ait MMS mesajları ve görsel/dosya ekleri
        val mmsList = queryMmsForThread(threadId, limit = 15)
        out.addAll(mmsList)

        return out.sortedByDescending { it.dateMs }.take(limit)
    }

    private fun queryMmsForThread(threadId: Long, limit: Int): List<SmsWireMessage> {
        val out = mutableListOf<SmsWireMessage>()
        val mmsUri = Uri.parse("content://mms")
        runCatching {
            appContext.contentResolver.query(
                mmsUri,
                arrayOf("_id", "date", "msg_box", "read"),
                "thread_id = ?",
                arrayOf(threadId.toString()),
                "date DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val mmsId = c.getLong(0)
                    val dateSec = c.getLong(1)
                    val dateMs = if (dateSec < 10_000_000_000L) dateSec * 1000L else dateSec
                    val box = c.getInt(2)
                    val read = c.getInt(3)
                    val msgType = if (box == 2) 2 else 1

                    val (textBody, attachments) = queryMmsParts(mmsId)
                    if (textBody.isEmpty() && attachments.isEmpty()) continue
                    val address = queryMmsAddress(mmsId) ?: "MMS"
                    out.add(
                        SmsWireMessage(
                            id = -mmsId,
                            threadId = threadId,
                            addresses = listOf(address),
                            body = textBody,
                            dateMs = dateMs,
                            type = msgType,
                            read = read,
                            attachments = attachments,
                        ),
                    )
                }
            }
        }
        return out
    }

    private fun queryMmsParts(mmsId: Long): Pair<String, List<SmsAttachmentMeta>> {
        val textSb = StringBuilder()
        val attachments = mutableListOf<SmsAttachmentMeta>()
        val partUri = Uri.parse("content://mms/part")
        runCatching {
            appContext.contentResolver.query(
                partUri,
                arrayOf("_id", "ct", "text"),
                "mid = ?",
                arrayOf(mmsId.toString()),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val partId = c.getLong(0)
                    val mime = c.getString(1)?.trim().orEmpty()
                    val text = c.getString(2).orEmpty()
                    if (mime.equals("text/plain", ignoreCase = true) && text.isNotBlank()) {
                        if (textSb.isNotEmpty()) textSb.append('\n')
                        textSb.append(text.trim())
                    } else if (
                        mime.isNotEmpty() &&
                        !mime.equals("application/smil", ignoreCase = true) &&
                        !mime.startsWith("text/", ignoreCase = true)
                    ) {
                        attachments.add(
                            SmsAttachmentMeta(
                                partId = partId,
                                mimeType = mime,
                                uniqueIdentifier = partId.toString(),
                            ),
                        )
                    }
                }
            }
        }
        return textSb.toString() to attachments
    }

    private fun queryMmsAddress(mmsId: Long): String? {
        val addrUri = Uri.parse("content://mms/$mmsId/addr")
        return runCatching {
            appContext.contentResolver.query(
                addrUri,
                arrayOf("address", "type"),
                null,
                null,
                null,
            )?.use { c ->
                var fallback: String? = null
                while (c.moveToNext()) {
                    val addr = c.getString(0)?.trim().orEmpty()
                    val type = c.getInt(1)
                    if (addr.isEmpty() || addr.equals("insert-address-token", ignoreCase = true)) continue
                    if (type == 137) return@use addr // FROM
                    if (fallback == null) fallback = addr
                }
                fallback
            }
        }.getOrNull()
    }

    private suspend fun serveMmsAttachment(device: ConnectedDevice, partId: Long) {
        val partUri = Uri.parse("content://mms/part/$partId")
        val mime = runCatching { appContext.contentResolver.getType(partUri) }.getOrNull()
            ?: "application/octet-stream"
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
        val filename = "mms_ek_$partId.$ext"

        val input = runCatching { appContext.contentResolver.openInputStream(partUri) }.getOrNull()
            ?: return
        val bytes = input.use { it.readBytes() }
        val server = runCatching { TlsPayloadTransfer.bindTransferServer() }.getOrNull() ?: return

        val pkt = SmsAndTelephonyCodec.buildSmsAttachmentPacket(
            filename = filename,
            payloadSize = bytes.size.toLong(),
            port = server.localPort,
        )
        if (!engine.sendPacket(device.deviceId, pkt)) {
            runCatching { server.close() }
            return
        }

        TlsPayloadTransfer.servePayload(
            server = server,
            sslContext = engine.sslContext,
            expectedFingerprint = device.fingerprint,
            inputStream = bytes.inputStream(),
            totalBytes = bytes.size.toLong(),
        )
    }
}
