package com.cosmic.kdeconnect.core.network

import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.crypto.LocalIdentity
import com.cosmic.kdeconnect.core.crypto.PinStatus
import com.cosmic.kdeconnect.core.crypto.TrustedDeviceStore
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Tek bir PC ile kurulan çift yönlü KDE Connect v7/v8 mTLS oturumu.
 *
 * Protokol kuralı (rol dönüşümü):
 * - Gelen TCP bağlantısını kabul eden taraf (TCP Server) -> TLS İstemci (ClientMode = true)
 * - Giden TCP bağlantısını açan taraf (TCP Client) -> önce açık kimlik gönderir, sonra TLS Sunucu (ClientMode = false, needClientAuth = true)
 */
class TlsPeerSession private constructor(
    private val sslSocket: SSLSocket,
    private val input: BufferedInputStream,
    private val output: OutputStream,
    private val localIdentity: LocalIdentity,
    private val trustedStore: TrustedDeviceStore,
    initialDevice: ConnectedDevice,
    private val peerPublicKeyDer: ByteArray,
    private var initialPacket: NetworkPacket?,
) {
    @Volatile
    var device: ConnectedDevice = initialDevice
        private set

    @Volatile
    private var localApproved: Boolean = initialDevice.paired

    @Volatile
    private var remoteApproved: Boolean = initialDevice.paired

    private val closed = AtomicBoolean(false)
    private val outbound = Channel<NetworkPacket>(capacity = 256)
    private var readerJob: Job? = null
    private var writerJob: Job? = null

    fun startLoops(
        scope: CoroutineScope,
        onStateChanged: (ConnectedDevice) -> Unit,
        onPairRequested: (PairingRequest) -> Unit,
        onPacket: suspend (ConnectedDevice, NetworkPacket) -> Unit,
        onClosed: (String) -> Unit,
        onLog: (String) -> Unit,
    ) {
        writerJob = scope.launch(Dispatchers.IO) {
            try {
                for (pkt in outbound) {
                    val bytes = pkt.toWire().toByteArray(Charsets.UTF_8)
                    output.write(bytes)
                    output.flush()
                }
            } catch (_: Exception) {
                close()
            }
        }

        readerJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && !closed.get()) {
                    val pkt = initialPacket?.also { initialPacket = null }
                        ?: readPacketLine(input)
                        ?: break

                    when (pkt.type) {
                        "kdeconnect.pair" -> handlePairPacket(
                            pkt = pkt,
                            onStateChanged = onStateChanged,
                            onPairRequested = onPairRequested,
                            onLog = onLog,
                        )
                        "kdeconnect.identity" -> {
                            val newName = pkt.bodyString("deviceName")
                            val newType = pkt.bodyString("deviceType")
                            val newProto = pkt.bodyInt("protocolVersion")
                            if (!newName.isNullOrBlank() || !newType.isNullOrBlank() || newProto != null) {
                                device = device.copy(
                                    deviceName = newName?.takeIf { it.isNotBlank() } ?: device.deviceName,
                                    deviceType = newType?.takeIf { it.isNotBlank() } ?: device.deviceType,
                                    protocolVersion = newProto ?: device.protocolVersion,
                                )
                                onStateChanged(device)
                            }
                        }
                        else -> {
                            if (device.paired) {
                                onPacket(device, pkt)
                            } else {
                                onLog("${device.deviceName} eşli olmadığı için ${pkt.type} paketi yok sayıldı.")
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Oturum koptu
            } finally {
                close()
                onClosed(device.deviceId)
            }
        }
    }

    suspend fun send(packet: NetworkPacket): Boolean {
        if (closed.get()) return false
        return outbound.trySend(packet).isSuccess
    }

    suspend fun requestPair(onStateChanged: (ConnectedDevice) -> Unit = {}): Boolean {
        if (device.paired) return true
        localApproved = true
        val ts = System.currentTimeMillis() / 1000L
        val v8Key = CertificateUtils.computeV8VerificationKey(
            localPubKeyDer = localIdentity.certificate.publicKey.encoded,
            remotePubKeyDer = peerPublicKeyDer,
            timestampSeconds = ts,
        )
        device = device.copy(outgoingVerificationKey = v8Key)
        onStateChanged(device)
        return send(NetworkPacket.pairRequest(ts))
    }

    suspend fun acceptPair(onStateChanged: (ConnectedDevice) -> Unit): Boolean {
        localApproved = true
        val ok = send(NetworkPacket.pairResponse(true))
        if (remoteApproved && !device.paired) {
            pinDevice(onStateChanged)
        }
        return ok
    }

    suspend fun rejectOrUnpair(onStateChanged: (ConnectedDevice) -> Unit) {
        localApproved = false
        remoteApproved = false
        send(NetworkPacket.pairResponse(false))
        trustedStore.remove(device.deviceId)
        if (device.paired || device.outgoingVerificationKey != null) {
            device = device.copy(paired = false, outgoingVerificationKey = null)
            onStateChanged(device)
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            outbound.close()
            readerJob?.cancel()
            writerJob?.cancel()
            runCatching { sslSocket.close() }
        }
    }

    private fun handlePairPacket(
        pkt: NetworkPacket,
        onStateChanged: (ConnectedDevice) -> Unit,
        onPairRequested: (PairingRequest) -> Unit,
        onLog: (String) -> Unit,
    ) {
        val wantsPair = pkt.bodyBool("pair") ?: false
        if (wantsPair) {
            remoteApproved = true
            if (localApproved && !device.paired) {
                pinDevice(onStateChanged)
                onLog("${device.deviceName} ile eşleştirme tamamlandı ve sertifika sabitlendi.")
            } else if (!device.paired) {
                val ts = pkt.bodyLong("timestamp")
                val v8Key = ts?.let {
                    CertificateUtils.computeV8VerificationKey(
                        localPubKeyDer = localIdentity.certificate.publicKey.encoded,
                        remotePubKeyDer = peerPublicKeyDer,
                        timestampSeconds = it,
                    )
                }
                onPairRequested(
                    PairingRequest(
                        deviceId = device.deviceId,
                        deviceName = device.deviceName,
                        host = device.host,
                        fingerprint = device.fingerprint,
                        verificationKey = v8Key,
                        timestampSeconds = ts,
                    ),
                )
            }
        } else {
            localApproved = false
            remoteApproved = false
            trustedStore.remove(device.deviceId)
            if (device.paired || device.outgoingVerificationKey != null) {
                device = device.copy(paired = false, outgoingVerificationKey = null)
                onStateChanged(device)
            }
            onLog("${device.deviceName} eşleştirmeyi sonlandırdı veya reddetti.")
        }
    }

    private fun pinDevice(onStateChanged: (ConnectedDevice) -> Unit) {
        trustedStore.pin(
            deviceId = device.deviceId,
            name = device.deviceName,
            fingerprint = device.fingerprint,
            lastIp = device.host,
            lastPort = device.tcpPort,
        )
        device = device.copy(paired = true, outgoingVerificationKey = null)
        onStateChanged(device)
    }

    companion object {
        private const val MAX_LINE_BYTES = 8 * 1024 * 1024
        private const val HANDSHAKE_TIMEOUT_MS = 10_000

        /**
         * Gelen TCP bağlantısını kabul eder: açık kimliği okur, sonra TLS İstemci olarak el sıkışır.
         */
        suspend fun acceptIncoming(
            rawSocket: Socket,
            sslContext: SSLContext,
            localIdentity: LocalIdentity,
            localDeviceName: String,
            trustedStore: TrustedDeviceStore,
        ): Result<TlsPeerSession> = withContext(Dispatchers.IO) {
            runCatching {
                rawSocket.tcpNoDelay = true
                rawSocket.keepAlive = true
                rawSocket.soTimeout = HANDSHAKE_TIMEOUT_MS

                val rawIn = rawSocket.getInputStream()
                val plainLine = readExactLineRaw(rawIn)
                    ?: error("Gelen bağlantıda kimlik paketi okunamadı")
                val plainIdent = NetworkPacket.parseLine(plainLine)
                    ?.takeIf { it.type == "kdeconnect.identity" }
                    ?: error("İlk paket geçerli kdeconnect.identity değil")

                val announcedId = plainIdent.bodyString("deviceId").orEmpty()
                var peerName = plainIdent.bodyString("deviceName") ?: announcedId.ifEmpty { "PC" }
                var peerType = plainIdent.bodyString("deviceType") ?: "desktop"
                var peerProto = plainIdent.bodyInt("protocolVersion") ?: 7
                val peerTcpPort = plainIdent.bodyInt("tcpPort") ?: NetworkPacket.DEFAULT_PORT
                val host = rawSocket.inetAddress?.hostAddress ?: "0.0.0.0"

                val ssl = sslContext.socketFactory.createSocket(
                    rawSocket,
                    host,
                    rawSocket.port,
                    true,
                ) as SSLSocket
                ssl.useClientMode = true
                ssl.soTimeout = HANDSHAKE_TIMEOUT_MS
                ssl.startHandshake()

                val peerCert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: error("Karşı cihaz TLS sertifikası sunmadı")
                val certCn = CertificateUtils.extractCommonName(peerCert)
                val peerId = certCn?.takeIf { it.isNotBlank() }
                    ?: announcedId.takeIf { it.isNotBlank() }
                    ?: error("Karşı cihaz kimliği belirlenemedi")

                val fingerprint = CertificateUtils.sha256Fingerprint(peerCert)
                val paired = when (val pin = trustedStore.verify(peerId, fingerprint)) {
                    PinStatus.Trusted -> true
                    PinStatus.Untrusted -> false
                    is PinStatus.Mismatch -> {
                        runCatching { ssl.close() }
                        error("Sertifika uyuşmazlığı ($peerName)! Beklenen: ${CertificateUtils.shortFingerprint(pin.expectedFingerprint)}")
                    }
                }

                val sslIn = BufferedInputStream(ssl.inputStream, 32 * 1024)
                val sslOut = ssl.outputStream

                var initialPkt: NetworkPacket? = null
                if (peerProto >= 8) {
                    val encSelf = NetworkPacket.encryptedIdentity(localIdentity.deviceId, localDeviceName)
                    sslOut.write(encSelf.toWire().toByteArray(Charsets.UTF_8))
                    sslOut.flush()

                    val firstEnc = readPacketLine(sslIn)
                    if (firstEnc != null && firstEnc.type == "kdeconnect.identity") {
                        peerName = firstEnc.bodyString("deviceName")?.takeIf { it.isNotBlank() } ?: peerName
                        peerType = firstEnc.bodyString("deviceType")?.takeIf { it.isNotBlank() } ?: peerType
                        peerProto = firstEnc.bodyInt("protocolVersion") ?: peerProto
                    } else {
                        initialPkt = firstEnc
                    }
                }

                ssl.soTimeout = 0
                if (paired) {
                    trustedStore.updateLastEndpoint(peerId, host, peerTcpPort, peerName)
                }

                TlsPeerSession(
                    sslSocket = ssl,
                    input = sslIn,
                    output = sslOut,
                    localIdentity = localIdentity,
                    trustedStore = trustedStore,
                    initialDevice = ConnectedDevice(
                        deviceId = peerId,
                        deviceName = peerName,
                        deviceType = peerType,
                        protocolVersion = peerProto,
                        host = host,
                        tcpPort = peerTcpPort,
                        fingerprint = fingerprint,
                        paired = paired,
                    ),
                    peerPublicKeyDer = peerCert.publicKey.encoded,
                    initialPacket = initialPkt,
                )
            }
        }

        /**
         * PC'ye giden TCP bağlantısı açar: önce açık kimlik paketi yollar, sonra TLS Sunucu olarak el sıkışır.
         */
        suspend fun connectOutgoing(
            host: String,
            port: Int,
            targetDeviceId: String?,
            targetDeviceName: String?,
            targetProtocolVersion: Int?,
            sslContext: SSLContext,
            localIdentity: LocalIdentity,
            localDeviceName: String,
            localTcpPort: Int,
            trustedStore: TrustedDeviceStore,
        ): Result<TlsPeerSession> = withContext(Dispatchers.IO) {
            runCatching {
                val raw = Socket()
                raw.tcpNoDelay = true
                raw.keepAlive = true
                raw.connect(InetSocketAddress(host, port), 5_000)
                raw.soTimeout = HANDSHAKE_TIMEOUT_MS

                val connIdent = NetworkPacket.connectionIdentity(
                    deviceId = localIdentity.deviceId,
                    deviceName = localDeviceName,
                    tcpPort = localTcpPort,
                    targetDeviceId = targetDeviceId,
                    targetProtocolVersion = targetProtocolVersion,
                )
                raw.getOutputStream().apply {
                    write(connIdent.toWire().toByteArray(Charsets.UTF_8))
                    flush()
                }

                val ssl = sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
                ssl.useClientMode = false
                ssl.needClientAuth = true
                ssl.soTimeout = HANDSHAKE_TIMEOUT_MS
                ssl.startHandshake()

                val peerCert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: error("PC TLS sertifikası sunmadı")
                val peerId = CertificateUtils.extractCommonName(peerCert)
                    ?: targetDeviceId?.takeIf { it.isNotBlank() }
                    ?: error("PC sertifikasında CN bulunamadı")

                val fingerprint = CertificateUtils.sha256Fingerprint(peerCert)
                val paired = when (val pin = trustedStore.verify(peerId, fingerprint)) {
                    PinStatus.Trusted -> true
                    PinStatus.Untrusted -> false
                    is PinStatus.Mismatch -> {
                        runCatching { ssl.close() }
                        error("Sertifika uyuşmazlığı! Beklenen: ${CertificateUtils.shortFingerprint(pin.expectedFingerprint)}")
                    }
                }

                val sslIn = BufferedInputStream(ssl.inputStream, 32 * 1024)
                val sslOut = ssl.outputStream

                var peerName = targetDeviceName?.takeIf { it.isNotBlank() } ?: host
                var peerType = "desktop"
                var peerProto = targetProtocolVersion ?: NetworkPacket.PROTOCOL_VERSION
                var initialPkt: NetworkPacket? = null

                // Protokol v8 (veya sürüm bilinmiyorsa): TLS hemen ardından şifreli kimliği gönder
                if (targetProtocolVersion == null || targetProtocolVersion >= 8) {
                    val encSelf = NetworkPacket.encryptedIdentity(localIdentity.deviceId, localDeviceName)
                    sslOut.write(encSelf.toWire().toByteArray(Charsets.UTF_8))
                    sslOut.flush()

                    // Karşı taraf v8 ise şifreli kimlik döner; v7 ise ilk uygulama paketini okuyup sakla
                    val firstPkt = runCatching {
                        ssl.soTimeout = 2_500
                        readPacketLine(sslIn)
                    }.getOrNull()
                    if (firstPkt != null) {
                        if (firstPkt.type == "kdeconnect.identity") {
                            peerName = firstPkt.bodyString("deviceName")?.takeIf { it.isNotBlank() } ?: peerName
                            peerType = firstPkt.bodyString("deviceType")?.takeIf { it.isNotBlank() } ?: peerType
                            peerProto = firstPkt.bodyInt("protocolVersion") ?: peerProto
                        } else {
                            initialPkt = firstPkt
                        }
                    }
                }

                ssl.soTimeout = 0
                if (paired) {
                    trustedStore.updateLastEndpoint(peerId, host, port, peerName)
                }

                TlsPeerSession(
                    sslSocket = ssl,
                    input = sslIn,
                    output = sslOut,
                    localIdentity = localIdentity,
                    trustedStore = trustedStore,
                    initialDevice = ConnectedDevice(
                        deviceId = peerId,
                        deviceName = peerName,
                        deviceType = peerType,
                        protocolVersion = peerProto,
                        host = host,
                        tcpPort = port,
                        fingerprint = fingerprint,
                        paired = paired,
                    ),
                    peerPublicKeyDer = peerCert.publicKey.encoded,
                    initialPacket = initialPkt,
                )
            }
        }

        /**
         * TLS yükseltmesinden ÖNCE tam olarak `\n` karakterine kadar tek bayt tek bayt okur.
         * BufferedReader kullanılmaz; böylece TLS ClientHello baytları kesinlikle tampona çekilmez.
         */
        private fun readExactLineRaw(input: InputStream): String? {
            val out = ByteArrayOutputStream(512)
            while (out.size() < 65_536) {
                val b = input.read()
                if (b == -1) {
                    return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
                }
                if (b == '\n'.code) break
                out.write(b)
            }
            return out.toString(Charsets.UTF_8.name()).trimEnd('\r')
        }

        private fun readPacketLine(input: BufferedInputStream): NetworkPacket? {
            val out = ByteArrayOutputStream(1024)
            while (out.size() < MAX_LINE_BYTES) {
                val b = input.read()
                if (b == -1) {
                    if (out.size() == 0) return null
                    break
                }
                if (b == '\n'.code) break
                out.write(b)
            }
            val line = out.toString(Charsets.UTF_8.name()).trimEnd('\r')
            return NetworkPacket.parseLine(line)
        }
    }
}
