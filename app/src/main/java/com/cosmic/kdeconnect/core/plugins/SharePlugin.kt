package com.cosmic.kdeconnect.core.plugins

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import com.cosmic.kdeconnect.R
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.TlsPayloadTransfer
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class TransferState {
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class TransferRecord(
    val id: Long,
    val peerName: String,
    val outgoing: Boolean,
    val name: String,
    val uriOrUrl: String,
    val isUrl: Boolean,
    val transferredBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val state: TransferState,
    val statusText: String,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    val progressFraction: Float
        get() = if (totalBytes > 0) {
            (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else if (state == TransferState.COMPLETED) {
            1f
        } else {
            0f
        }
}

/**
 * Çift yönlü dosya, URL ve metin paylaşım eklentisi (`kdeconnect.share.request`).
 * - Telefon -> PC: `TlsPayloadTransfer.servePayload` (1739..1764 mTLS sunucu + SHA-256 pinning)
 * - PC -> Telefon: `TlsPayloadTransfer.receivePayload` -> `Downloads/KDE Connect COSMIC`
 */
class SharePlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
    private val clipboardPlugin: ClipboardPlugin,
) {
    private val appContext = context.applicationContext
    private val scopeLock = Any()
    private var scope: CoroutineScope? = null
    private val nextTransferId = AtomicLong(1L)
    private val cancelFlags = ConcurrentHashMap<Long, AtomicBoolean>()

    private val _transfers = MutableStateFlow<List<TransferRecord>>(emptyList())
    val transfers: StateFlow<List<TransferRecord>> = _transfers.asStateFlow()

    init {
        ensureShareChannel()
    }

    private fun activeScope(): CoroutineScope = synchronized(scopeLock) {
        scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
    }

    fun stop() {
        cancelFlags.values.forEach { it.set(true) }
        cancelFlags.clear()
        synchronized(scopeLock) {
            scope?.cancel()
            scope = null
        }
    }

    fun cancelTransfer(id: Long) {
        cancelFlags[id]?.set(true)
    }

    fun clearFinishedTransfers() {
        _transfers.value = _transfers.value.filter { it.state == TransferState.IN_PROGRESS }
    }

    fun sendUrl(deviceId: String, url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty()) return false
        val device = engine.snapshot.value.connectedDevices.firstOrNull { it.deviceId == deviceId && it.paired }
            ?: return false
        engine.sendPacketAsync(deviceId, NetworkPacket.shareUrl(clean))
        upsertRecord(
            TransferRecord(
                id = nextTransferId.getAndIncrement(),
                peerName = device.deviceName,
                outgoing = true,
                name = clean,
                uriOrUrl = clean,
                isUrl = true,
                transferredBytes = clean.length.toLong(),
                totalBytes = clean.length.toLong(),
                speedBytesPerSec = 0L,
                state = TransferState.COMPLETED,
                statusText = "${device.deviceName} tarayıcısına gönderildi",
            ),
        )
        engine.logExternal("URL gönderildi (${device.deviceName}): $clean")
        return true
    }

    fun sendText(deviceId: String, text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val device = engine.snapshot.value.connectedDevices.firstOrNull { it.deviceId == deviceId && it.paired }
            ?: return false
        engine.sendPacketAsync(deviceId, NetworkPacket.shareText(clean))
        upsertRecord(
            TransferRecord(
                id = nextTransferId.getAndIncrement(),
                peerName = device.deviceName,
                outgoing = true,
                name = clean.take(64),
                uriOrUrl = clean,
                isUrl = false,
                transferredBytes = clean.length.toLong(),
                totalBytes = clean.length.toLong(),
                speedBytesPerSec = 0L,
                state = TransferState.COMPLETED,
                statusText = "${device.deviceName} cihazına metin gönderildi",
            ),
        )
        return true
    }

    fun sendFiles(deviceId: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val device = engine.snapshot.value.connectedDevices.firstOrNull { it.deviceId == deviceId && it.paired }
            ?: return

        activeScope().launch {
            val metas = uris.map { uri -> resolveUriMeta(uri) }
            val batchTotal = metas.sumOf { it.size.coerceAtLeast(0L) }
            val count = metas.size

            for (meta in metas) {
                sendSingleFile(
                    device = device,
                    meta = meta,
                    numberOfFiles = count,
                    totalBatchSize = batchTotal.coerceAtLeast(meta.size.coerceAtLeast(0L)),
                )
            }
        }
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.share.request") return false

        val payloadPort = packet.payloadTransferPort()
        if (payloadPort != null) {
            val filename = TlsPayloadTransfer.sanitizeFilename(
                packet.bodyString("filename") ?: "dosya.bin",
            )
            val expectedSize = packet.payloadSize ?: packet.bodyLong("totalPayloadSize") ?: 0L
            activeScope().launch {
                receiveSingleFile(device, payloadPort, filename, expectedSize)
            }
            return true
        }

        val url = packet.bodyString("url")?.trim().orEmpty()
        if (url.isNotEmpty()) {
            val id = nextTransferId.getAndIncrement()
            upsertRecord(
                TransferRecord(
                    id = id,
                    peerName = device.deviceName,
                    outgoing = false,
                    name = url,
                    uriOrUrl = url,
                    isUrl = true,
                    transferredBytes = url.length.toLong(),
                    totalBytes = url.length.toLong(),
                    speedBytesPerSec = 0L,
                    state = TransferState.COMPLETED,
                    statusText = "${device.deviceName} bağlantı paylaştı",
                ),
            )
            postUrlNotification(device.deviceName, url, id.toInt())
            engine.logExternal("URL alındı (${device.deviceName}): $url")
            return true
        }

        val text = packet.bodyString("text")?.trim().orEmpty()
        if (text.isNotEmpty()) {
            clipboardPlugin.copyToLocalClipboard(text)
            val id = nextTransferId.getAndIncrement()
            upsertRecord(
                TransferRecord(
                    id = id,
                    peerName = device.deviceName,
                    outgoing = false,
                    name = text.take(64),
                    uriOrUrl = text,
                    isUrl = false,
                    transferredBytes = text.length.toLong(),
                    totalBytes = text.length.toLong(),
                    speedBytesPerSec = 0L,
                    state = TransferState.COMPLETED,
                    statusText = "Metin alındı ve panoya kopyalandı",
                ),
            )
            engine.logExternal("Paylaşılan metin panoya kopyalandı (${device.deviceName})")
            return true
        }

        return true
    }

    private suspend fun sendSingleFile(
        device: ConnectedDevice,
        meta: UriFileMeta,
        numberOfFiles: Int,
        totalBatchSize: Long,
    ) {
        val transferId = nextTransferId.getAndIncrement()
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[transferId] = cancelFlag

        val baseRecord = TransferRecord(
            id = transferId,
            peerName = device.deviceName,
            outgoing = true,
            name = meta.name,
            uriOrUrl = meta.uri.toString(),
            isUrl = false,
            transferredBytes = 0L,
            totalBytes = meta.size.coerceAtLeast(0L),
            speedBytesPerSec = 0L,
            state = TransferState.IN_PROGRESS,
            statusText = "${device.deviceName} bağlantısı bekleniyor...",
        )
        upsertRecord(baseRecord)

        val inputStream = runCatching { appContext.contentResolver.openInputStream(meta.uri) }.getOrNull()
        if (inputStream == null) {
            cancelFlags.remove(transferId)
            upsertRecord(
                baseRecord.copy(
                    state = TransferState.FAILED,
                    statusText = "Dosya okunamadı",
                ),
            )
            return
        }

        val server = runCatching { TlsPayloadTransfer.bindTransferServer() }.getOrNull()
        if (server == null) {
            runCatching { inputStream.close() }
            cancelFlags.remove(transferId)
            upsertRecord(
                baseRecord.copy(
                    state = TransferState.FAILED,
                    statusText = "Aktarım portu açılamadı",
                ),
            )
            return
        }

        val pkt = NetworkPacket.shareFile(
            filename = meta.name,
            payloadSize = meta.size.coerceAtLeast(0L),
            port = server.localPort,
            numberOfFiles = numberOfFiles,
            totalPayloadSize = totalBatchSize,
        )
        val sentPacket = engine.sendPacket(device.deviceId, pkt)
        if (!sentPacket) {
            runCatching { server.close() }
            runCatching { inputStream.close() }
            cancelFlags.remove(transferId)
            upsertRecord(
                baseRecord.copy(
                    state = TransferState.FAILED,
                    statusText = "PC oturumu kapalı",
                ),
            )
            return
        }

        val result = inputStream.use { stream ->
            TlsPayloadTransfer.servePayload(
                server = server,
                sslContext = engine.sslContext,
                expectedFingerprint = device.fingerprint,
                inputStream = stream,
                totalBytes = meta.size.coerceAtLeast(0L),
                cancelFlag = cancelFlag,
                onProgress = { prog ->
                    upsertRecord(
                        baseRecord.copy(
                            transferredBytes = prog.transferredBytes,
                            totalBytes = prog.totalBytes.coerceAtLeast(prog.transferredBytes),
                            speedBytesPerSec = prog.speedBytesPerSec,
                            statusText = "Gönderiliyor · ${formatSpeed(prog.speedBytesPerSec)}",
                        ),
                    )
                },
            )
        }

        cancelFlags.remove(transferId)
        result.onSuccess { sentBytes ->
            upsertRecord(
                baseRecord.copy(
                    transferredBytes = sentBytes,
                    totalBytes = meta.size.coerceAtLeast(sentBytes),
                    state = TransferState.COMPLETED,
                    statusText = "${device.deviceName} cihazına gönderildi (${formatBytes(sentBytes)})",
                ),
            )
            engine.logExternal("Gönderildi: ${meta.name} (${formatBytes(sentBytes)}) -> ${device.deviceName}")
        }.onFailure { err ->
            val wasCancelled = cancelFlag.get()
            upsertRecord(
                baseRecord.copy(
                    state = if (wasCancelled) TransferState.CANCELLED else TransferState.FAILED,
                    statusText = if (wasCancelled) "İptal edildi" else (err.message ?: "Aktarım başarısız"),
                ),
            )
            engine.logExternal("Gönderim başarısız (${meta.name}): ${err.message}")
        }
    }

    private suspend fun receiveSingleFile(
        device: ConnectedDevice,
        port: Int,
        filename: String,
        expectedSize: Long,
    ) {
        val transferId = nextTransferId.getAndIncrement()
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[transferId] = cancelFlag

        val baseRecord = TransferRecord(
            id = transferId,
            peerName = device.deviceName,
            outgoing = false,
            name = filename,
            uriOrUrl = "",
            isUrl = false,
            transferredBytes = 0L,
            totalBytes = expectedSize.coerceAtLeast(0L),
            speedBytesPerSec = 0L,
            state = TransferState.IN_PROGRESS,
            statusText = "${device.deviceName} üzerinden indiriliyor...",
        )
        upsertRecord(baseRecord)

        val sink = openDownloadSink(filename)
        if (sink == null) {
            cancelFlags.remove(transferId)
            upsertRecord(
                baseRecord.copy(
                    state = TransferState.FAILED,
                    statusText = "İndirilenler klasörüne yazılamadı",
                ),
            )
            return
        }

        val result = sink.outputStream.use { out ->
            TlsPayloadTransfer.receivePayload(
                host = device.host,
                port = port,
                sslContext = engine.sslContext,
                expectedFingerprint = device.fingerprint,
                outputStream = out,
                expectedSize = expectedSize,
                cancelFlag = cancelFlag,
                onProgress = { prog ->
                    upsertRecord(
                        baseRecord.copy(
                            uriOrUrl = sink.uri.toString(),
                            transferredBytes = prog.transferredBytes,
                            totalBytes = prog.totalBytes.coerceAtLeast(prog.transferredBytes),
                            speedBytesPerSec = prog.speedBytesPerSec,
                            statusText = "İndiriliyor · ${formatSpeed(prog.speedBytesPerSec)}",
                        ),
                    )
                },
            )
        }

        cancelFlags.remove(transferId)
        result.onSuccess { bytes ->
            sink.commit()
            upsertRecord(
                baseRecord.copy(
                    uriOrUrl = sink.uri.toString(),
                    transferredBytes = bytes,
                    totalBytes = expectedSize.coerceAtLeast(bytes),
                    state = TransferState.COMPLETED,
                    statusText = "Downloads/KDE Connect COSMIC içine kaydedildi (${formatBytes(bytes)})",
                ),
            )
            postReceivedFileNotification(device.deviceName, filename, sink.uri, sink.mimeType, transferId.toInt())
            engine.logExternal("Dosya alındı: $filename (${formatBytes(bytes)}) <- ${device.deviceName}")
        }.onFailure { err ->
            sink.abort()
            val wasCancelled = cancelFlag.get()
            upsertRecord(
                baseRecord.copy(
                    state = if (wasCancelled) TransferState.CANCELLED else TransferState.FAILED,
                    statusText = if (wasCancelled) "İndirme iptal edildi" else (err.message ?: "İndirme başarısız"),
                ),
            )
            engine.logExternal("Dosya indirme hatası ($filename): ${err.message}")
        }
    }

    private fun resolveUriMeta(uri: Uri): UriFileMeta {
        var displayName: String? = null
        var size = -1L
        runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        val cleanName = TlsPayloadTransfer.sanitizeFilename(
            displayName ?: uri.lastPathSegment ?: "dosya.bin",
        )
        if (size < 0L) {
            size = runCatching {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
            }.getOrDefault(0L)
        }
        return UriFileMeta(uri = uri, name = cleanName, size = size.coerceAtLeast(0L))
    }

    private fun openDownloadSink(filename: String): DownloadSink? {
        val ext = filename.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/KDE Connect COSMIC",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull() ?: return null
            val out = runCatching { resolver.openOutputStream(uri) }.getOrNull() ?: run {
                runCatching { resolver.delete(uri, null, null) }
                return null
            }
            return DownloadSink(
                uri = uri,
                mimeType = mime,
                outputStream = out,
                commit = {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    runCatching { resolver.update(uri, done, null, null) }
                },
                abort = {
                    runCatching { resolver.delete(uri, null, null) }
                },
            )
        } else {
            return openLegacyDownloadSink(filename, mime)
        }
    }

    @Suppress("DEPRECATION")
    private fun openLegacyDownloadSink(filename: String, mime: String): DownloadSink? {
        val root = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "KDE Connect COSMIC",
        )
        root.mkdirs()
        var target = File(root, filename)
        var counter = 1
        while (target.exists()) {
            val base = filename.substringBeforeLast('.', filename)
            val ext = filename.substringAfterLast('.', "")
            target = if (ext.isNotEmpty() && ext != filename) {
                File(root, "${base}_$counter.$ext")
            } else {
                File(root, "${filename}_$counter")
            }
            counter++
        }
        val out = runCatching { FileOutputStream(target) }.getOrNull() ?: return null
        return DownloadSink(
            uri = Uri.fromFile(target),
            mimeType = mime,
            outputStream = out,
            commit = {},
            abort = { runCatching { target.delete() } },
        )
    }

    private fun postReceivedFileNotification(
        peerName: String,
        filename: String,
        uri: Uri,
        mimeType: String,
        notifId: Int,
    ) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pending = PendingIntent.getActivity(
            appContext,
            notifId,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(appContext, CHANNEL_SHARE)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle("Dosya Alındı · $peerName")
            .setContentText(filename)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        nm.notify(3000 + (notifId % 500), notif)
    }

    private fun postUrlNotification(peerName: String, url: String, notifId: Int) {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pending = PendingIntent.getActivity(
            appContext,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(appContext, CHANNEL_SHARE)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle("Bağlantı Paylaşıldı · $peerName")
            .setContentText(url)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(3500 + (notifId % 500), notif)
    }

    private fun ensureShareChannel() {
        val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SHARE,
                "Dosya & Bağlantı Paylaşımı",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "PC'den alınan dosya ve web bağlantısı bildirimleri."
            },
        )
    }

    private fun upsertRecord(record: TransferRecord) {
        val current = _transfers.value.toMutableList()
        val idx = current.indexOfFirst { it.id == record.id }
        if (idx >= 0) {
            current[idx] = record
        } else {
            current.add(0, record)
        }
        _transfers.value = current.take(40)
    }

    private data class UriFileMeta(val uri: Uri, val name: String, val size: Long)

    private class DownloadSink(
        val uri: Uri,
        val mimeType: String,
        val outputStream: OutputStream,
        val commit: () -> Unit,
        val abort: () -> Unit,
    )

    companion object {
        const val CHANNEL_SHARE = "cosmic_share_channel"

        fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return "%.1f KB".format(kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return "%.2f MB".format(mb)
            return "%.2f GB".format(mb / 1024.0)
        }

        fun formatSpeed(bps: Long): String {
            if (bps <= 0L) return "0 KB/s"
            return "${formatBytes(bps)}/s"
        }
    }
}
