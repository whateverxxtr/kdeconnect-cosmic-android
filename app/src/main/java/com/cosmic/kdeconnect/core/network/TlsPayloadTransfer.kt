package com.cosmic.kdeconnect.core.network

import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

data class TransferProgress(
    val transferredBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
)

/**
 * KDE Connect mTLS dosya/ek yük aktarım motoru (pure JVM — birim testlerde loopback test edilebilir).
 *
 * Rol eşleşmesi (PC `src/network.rs` ile %100 uyumlu):
 * - Gönderici (Sender): 1739..1764 TCP Sunucu açar, gelen bağlantıyı TLS Sunucu (`useClientMode = false`,
 *   `needClientAuth = true`) olarak kabul eder, karşı SHA-256 parmak izini doğrular ve akışı yazar.
 * - Alıcı (Receiver): Karşı `(host, port)` adresine TCP İstemci olarak bağlanır, TLS İstemci
 *   (`useClientMode = true`) olarak el sıkışır, karşı SHA-256 parmak izini doğrular ve akışı okur.
 */
object TlsPayloadTransfer {
    private const val CHUNK_SIZE = 32 * 1024
    private const val ACCEPT_TIMEOUT_MS = 25_000
    private const val CONNECT_TIMEOUT_MS = 10_000

    fun bindTransferServer(preferredFirstPort: Int = NetworkPacket.MIN_TRANSFER_PORT): ServerSocket {
        if (preferredFirstPort > 0) {
            for (p in preferredFirstPort..NetworkPacket.MAX_TCP_PORT) {
                val srv = runCatching {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(p))
                    }
                }.getOrNull()
                if (srv != null) return srv
            }
        }
        return ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(0))
        }
    }

    /**
     * Açık bir `ServerSocket` üzerinden tek bir mTLS dosya yüklemesi gerçekleştirir.
     * `onServerReady` geri çağrısı açılan portu gönderir (örn. `kdeconnect.share.request` yollamak için).
     */
    suspend fun servePayload(
        server: ServerSocket,
        sslContext: SSLContext,
        expectedFingerprint: String,
        inputStream: InputStream,
        totalBytes: Long,
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onProgress: (TransferProgress) -> Unit = {},
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            server.use { srv ->
                srv.soTimeout = ACCEPT_TIMEOUT_MS
                val raw = srv.accept()
                raw.tcpNoDelay = true
                raw.soTimeout = 15_000

                val ssl = sslContext.socketFactory.createSocket(
                    raw,
                    raw.inetAddress?.hostAddress ?: "0.0.0.0",
                    raw.port,
                    true,
                ) as SSLSocket
                ssl.use { sock ->
                    sock.useClientMode = false
                    sock.needClientAuth = true
                    sock.soTimeout = 15_000
                    sock.startHandshake()

                    verifyPeerFingerprint(sock, expectedFingerprint)
                    sock.soTimeout = 30_000

                    val out = sock.outputStream
                    val buf = ByteArray(CHUNK_SIZE)
                    var sent = 0L
                    val startedNs = System.nanoTime()
                    var lastTickMs = 0L

                    while (true) {
                        if (cancelFlag.get()) error("Aktarım iptal edildi")
                        val read = inputStream.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        sent += read

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastTickMs >= 120L || (totalBytes > 0 && sent >= totalBytes)) {
                            lastTickMs = nowMs
                            val elapsedSec = ((System.nanoTime() - startedNs) / 1_000_000_000.0)
                                .coerceAtLeast(0.001)
                            onProgress(
                                TransferProgress(
                                    transferredBytes = sent,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = (sent / elapsedSec).toLong(),
                                ),
                            )
                        }
                    }
                    out.flush()
                    sent
                }
            }
        }
    }

    /**
     * Karşı cihazın açtığı mTLS aktarım portundan dosya indirir.
     */
    suspend fun receivePayload(
        host: String,
        port: Int,
        sslContext: SSLContext,
        expectedFingerprint: String,
        outputStream: OutputStream,
        expectedSize: Long,
        cancelFlag: AtomicBoolean = AtomicBoolean(false),
        onProgress: (TransferProgress) -> Unit = {},
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = Socket()
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            raw.soTimeout = 15_000

            val ssl = sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            ssl.use { sock ->
                sock.useClientMode = true
                sock.soTimeout = 15_000
                sock.startHandshake()

                verifyPeerFingerprint(sock, expectedFingerprint)
                sock.soTimeout = 30_000

                val input = sock.inputStream
                val buf = ByteArray(CHUNK_SIZE)
                var received = 0L
                val startedNs = System.nanoTime()
                var lastTickMs = 0L

                while (true) {
                    if (cancelFlag.get()) error("Aktarım iptal edildi")
                    val read = input.read(buf)
                    if (read <= 0) break
                    outputStream.write(buf, 0, read)
                    received += read

                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastTickMs >= 120L || (expectedSize > 0 && received >= expectedSize)) {
                        lastTickMs = nowMs
                        val elapsedSec = ((System.nanoTime() - startedNs) / 1_000_000_000.0)
                            .coerceAtLeast(0.001)
                        onProgress(
                            TransferProgress(
                                transferredBytes = received,
                                totalBytes = expectedSize.coerceAtLeast(received),
                                speedBytesPerSec = (received / elapsedSec).toLong(),
                            ),
                        )
                    }
                    if (expectedSize > 0 && received >= expectedSize) {
                        break
                    }
                }
                outputStream.flush()
                received
            }
        }
    }

    fun sanitizeFilename(raw: String): String {
        val base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .filter { ch -> ch !in FORBIDDEN_FILE_CHARS && !ch.isISOControl() }
            .take(180)
            .trim()
        return base.ifEmpty { "dosya_${System.currentTimeMillis()}.bin" }
    }

    private fun verifyPeerFingerprint(sock: SSLSocket, expectedFingerprint: String) {
        val peerCert = sock.session.peerCertificates.firstOrNull() as? X509Certificate
            ?: error("Aktarım kanalında karşı TLS sertifikası alınamadı")
        val actual = CertificateUtils.sha256Fingerprint(peerCert)
        if (!actual.equals(expectedFingerprint, ignoreCase = true)) {
            error("Aktarım kanalında sertifika uyuşmazlığı tespit edildi")
        }
    }

    private val FORBIDDEN_FILE_CHARS = setOf('<', '>', ':', '"', '/', '\\', '|', '?', '*')
}
