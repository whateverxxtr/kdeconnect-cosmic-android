package com.cosmic.kdeconnect.core.network

import com.cosmic.kdeconnect.core.crypto.DeviceCertificateManager
import com.cosmic.kdeconnect.core.crypto.LocalIdentity
import com.cosmic.kdeconnect.core.crypto.TrustedDeviceStore
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext

/**
 * KDE Connect COSMIC çekirdek ağ motoru.
 * Pure JVM/Kotlin uyumludur; Android ForegroundService içinden çalıştırılır ve birim testlerde
 * doğrudan loopback üzerinden test edilebilir.
 */
class CosmicNetworkEngine(
    stateDir: File,
    private val deviceNameProvider: () -> String,
    private val enableUdpDiscovery: Boolean = true,
) {
    private val certManager = DeviceCertificateManager(stateDir)
    val trustedStore = TrustedDeviceStore(stateDir)

    val identity: LocalIdentity = certManager.loadOrCreate()
    val sslContext: SSLContext = certManager.createSslContext(identity)

    private var scope: CoroutineScope? = null
    private var tcpServer: ServerSocket? = null
    private var acceptJob: Job? = null
    private var udpDiscovery: UdpDiscoveryManager? = null

    private val running = AtomicBoolean(false)
    private val sessions = ConcurrentHashMap<String, TlsPeerSession>()
    private val discovered = ConcurrentHashMap<String, DiscoveredDevice>()
    private val pendingPairs = ConcurrentHashMap<String, PairingRequest>()
    private val connectingHosts = ConcurrentHashMap<String, Long>()
    private val packetListeners = CopyOnWriteArrayList<PacketListener>()

    private val logsLock = Any()
    private val recentLogs = ArrayDeque<String>(60)

    private val _snapshot = MutableStateFlow(
        NetworkSnapshot(
            localDeviceId = identity.deviceId,
            localDeviceName = NetworkPacket.sanitizeDeviceName(deviceNameProvider()),
            localFingerprint = identity.fingerprint,
            trustedPeers = trustedStore.listPeers(),
            manualHosts = trustedStore.listManualHosts(),
        ),
    )
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var localTcpPort: Int = NetworkPacket.DEFAULT_PORT
        private set

    fun addPacketListener(listener: PacketListener) {
        packetListeners.addIfAbsent(listener)
    }

    fun removePacketListener(listener: PacketListener) {
        packetListeners.remove(listener)
    }

    fun start(preferredTcpPort: Int = NetworkPacket.DEFAULT_PORT) {
        if (!running.compareAndSet(false, true)) return

        val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = engineScope

        val server = bindTcpServer(preferredTcpPort)
        if (server == null) {
            running.set(false)
            appendLog("TCP sunucu portu (${NetworkPacket.MIN_TCP_PORT}-${NetworkPacket.MAX_TCP_PORT}) açılamadı.")
            publishSnapshot()
            return
        }
        tcpServer = server
        localTcpPort = server.localPort
        appendLog("Ağ motoru başlatıldı (TCP:$localTcpPort · kimlik ${identity.shortFingerprint}).")

        acceptJob = engineScope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                try {
                    val client = server.accept()
                    launch {
                        handleIncomingTcp(client)
                    }
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    // Geçici kabul hatası
                }
            }
        }

        if (enableUdpDiscovery) {
            val udp = UdpDiscoveryManager(
                localDeviceId = identity.deviceId,
                deviceNameProvider = deviceNameProvider,
                localTcpPortProvider = { localTcpPort },
                onDiscovered = { dev -> onDeviceDiscovered(dev) },
                onLog = { msg -> appendLog(msg) },
            )
            udp.start(engineScope)
            udpDiscovery = udp

            // Başlangıçta ağı ve bilinen/manuel IP'leri tara
            engineScope.launch {
                delay(250)
                scanNetwork()
            }
        }

        publishSnapshot()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        udpDiscovery?.stop()
        udpDiscovery = null
        acceptJob?.cancel()
        acceptJob = null
        runCatching { tcpServer?.close() }
        tcpServer = null
        sessions.values.forEach { it.close() }
        sessions.clear()
        pendingPairs.clear()
        scope?.cancel()
        scope = null
        publishSnapshot()
    }

    private val lastUnicastReplyMs = ConcurrentHashMap<String, Long>()

    fun onDeviceDiscovered(dev: DiscoveredDevice) {
        if (dev.deviceId == identity.deviceId) return
        discovered[dev.deviceId] = dev
        publishSnapshot()

        // Daha önce güvenilen (eşli) bir PC keşfedildiyse otomatik bağlan
        val isKnownTrusted = trustedStore.listPeers().any { it.deviceId == dev.deviceId }
        if (isKnownTrusted && !sessions.containsKey(dev.deviceId)) {
            connectToDiscovered(dev)
        } else if (!sessions.containsKey(dev.deviceId)) {
            // Tek yönlü broadcast düşüren modemlerde PC'nin de telefonu anında görmesi için unicast yanıt ver
            val now = System.currentTimeMillis()
            val prev = lastUnicastReplyMs[dev.host] ?: 0L
            if (now - prev >= 5_000L) {
                lastUnicastReplyMs[dev.host] = now
                scope?.launch(Dispatchers.IO) {
                    udpDiscovery?.sendIdentityUnicast(dev.host)
                }
            }
        }
    }

    fun scanNetwork() {
        val engineScope = scope ?: return
        engineScope.launch(Dispatchers.IO) {
            _snapshot.value = _snapshot.value.copy(isScanning = true)
            val targets = buildList {
                addAll(trustedStore.listManualHosts())
                trustedStore.listPeers()
                    .map { it.lastIp }
                    .filter { it.isNotBlank() }
                    .forEach { add(it) }
            }.distinct()

            udpDiscovery?.broadcastIdentity(targets)

            // Manuel eklenen ve daha önce eşlenen son IP'lere doğrudan TCP bağlantısı da dene
            for (rawHost in targets) {
                val (host, port) = parseHostPort(rawHost)
                if (host.isNotBlank() && sessions.values.none { it.device.host == host }) {
                    launch {
                        connectDirect(host, port)
                    }
                }
            }

            delay(1500)
            _snapshot.value = _snapshot.value.copy(isScanning = false)
            publishSnapshot()
        }
    }

    fun addManualHostAndConnect(rawHost: String, autoPair: Boolean = false) {
        val clean = rawHost.trim()
        if (clean.isEmpty()) return
        trustedStore.addManualHost(clean)
        publishSnapshot()
        val (host, port) = parseHostPort(clean)
        if (host.isNotBlank()) {
            connectDirect(host = host, port = port, autoPairIfUntrusted = autoPair)
        }
    }

    fun removeManualHost(rawHost: String) {
        trustedStore.removeManualHost(rawHost)
        publishSnapshot()
    }

    fun refreshIdentity() {
        publishSnapshot()
    }

    fun disconnect(deviceId: String) {
        sessions.remove(deviceId)?.close()
        pendingPairs.remove(deviceId)
        publishSnapshot()
    }

    fun connectToDiscovered(dev: DiscoveredDevice, autoPairIfUntrusted: Boolean = false) {
        connectDirect(
            host = dev.host,
            port = dev.tcpPort,
            targetDeviceId = dev.deviceId,
            targetDeviceName = dev.deviceName,
            targetProtocolVersion = dev.protocolVersion,
            autoPairIfUntrusted = autoPairIfUntrusted,
        )
    }

    fun connectDirect(
        host: String,
        port: Int = NetworkPacket.DEFAULT_PORT,
        targetDeviceId: String? = null,
        targetDeviceName: String? = null,
        targetProtocolVersion: Int? = null,
        autoPairIfUntrusted: Boolean = false,
    ) {
        val engineScope = scope ?: return
        val key = "$host:$port"
        val now = System.currentTimeMillis()
        val prev = connectingHosts[key]
        if (prev != null && now - prev < 3_000L) return
        connectingHosts[key] = now

        engineScope.launch(Dispatchers.IO) {
            val res = TlsPeerSession.connectOutgoing(
                host = host,
                port = port,
                targetDeviceId = targetDeviceId,
                targetDeviceName = targetDeviceName,
                targetProtocolVersion = targetProtocolVersion,
                sslContext = sslContext,
                localIdentity = identity,
                localDeviceName = deviceNameProvider(),
                localTcpPort = localTcpPort,
                trustedStore = trustedStore,
            )
            res.onSuccess { session ->
                registerSession(session, engineScope)
                appendLog("${session.device.deviceName} ($host:$port) ile TLS bağlantısı kuruldu.")
                if (autoPairIfUntrusted && !session.device.paired) {
                    session.requestPair { publishSnapshot() }
                    appendLog("${session.device.deviceName} için otomatik eşleştirme istendi (kod: ${session.device.outgoingVerificationKey ?: "-"}).")
                }
            }.onFailure { err ->
                appendLog("$host:$port bağlantısı başarısız: ${err.message}")
            }
            connectingHosts.remove(key)
        }
    }

    fun requestPair(deviceId: String) {
        val engineScope = scope ?: return
        engineScope.launch {
            val active = sessions[deviceId]
            if (active != null) {
                active.requestPair { publishSnapshot() }
                appendLog("${active.device.deviceName} cihazına eşleştirme isteği gönderildi (kod: ${active.device.outgoingVerificationKey ?: "-"}).")
            } else {
                val disc = discovered[deviceId]
                if (disc != null) {
                    val res = TlsPeerSession.connectOutgoing(
                        host = disc.host,
                        port = disc.tcpPort,
                        targetDeviceId = disc.deviceId,
                        targetDeviceName = disc.deviceName,
                        targetProtocolVersion = disc.protocolVersion,
                        sslContext = sslContext,
                        localIdentity = identity,
                        localDeviceName = deviceNameProvider(),
                        localTcpPort = localTcpPort,
                        trustedStore = trustedStore,
                    )
                    res.onSuccess { sess ->
                        registerSession(sess, engineScope)
                        sess.requestPair { publishSnapshot() }
                        appendLog("${sess.device.deviceName} ile bağlanıldı ve eşleştirme istendi (kod: ${sess.device.outgoingVerificationKey ?: "-"}).")
                    }.onFailure { err ->
                        appendLog("${disc.deviceName} bağlantısı başarısız: ${err.message}")
                    }
                }
            }
        }
    }

    fun acceptPair(deviceId: String) {
        val engineScope = scope ?: return
        engineScope.launch {
            pendingPairs.remove(deviceId)
            sessions[deviceId]?.acceptPair { publishSnapshot() }
            publishSnapshot()
        }
    }

    fun rejectOrUnpair(deviceId: String) {
        val engineScope = scope ?: return
        engineScope.launch {
            pendingPairs.remove(deviceId)
            val sess = sessions[deviceId]
            if (sess != null) {
                sess.rejectOrUnpair { publishSnapshot() }
            } else {
                trustedStore.remove(deviceId)
            }
            publishSnapshot()
        }
    }

    suspend fun sendPacket(deviceId: String, packet: NetworkPacket): Boolean {
        return sessions[deviceId]?.send(packet) ?: false
    }

    fun sendPacketAsync(deviceId: String, packet: NetworkPacket) {
        scope?.launch { sendPacket(deviceId, packet) }
    }

    private suspend fun handleIncomingTcp(rawSocket: java.net.Socket) {
        val engineScope = scope ?: return
        val res = TlsPeerSession.acceptIncoming(
            rawSocket = rawSocket,
            sslContext = sslContext,
            localIdentity = identity,
            localDeviceName = deviceNameProvider(),
            trustedStore = trustedStore,
        )
        res.onSuccess { session ->
            registerSession(session, engineScope)
            appendLog("${session.device.deviceName} (${session.device.host}) gelen TLS bağlantısı kabul edildi.")
        }.onFailure { err ->
            runCatching { rawSocket.close() }
            appendLog("Gelen TLS bağlantısı reddedildi: ${err.message}")
        }
    }

    private fun registerSession(session: TlsPeerSession, engineScope: CoroutineScope) {
        val peerId = session.device.deviceId
        sessions.put(peerId, session)?.close()
        session.startLoops(
            scope = engineScope,
            onStateChanged = { updated ->
                if (updated.paired) {
                    pendingPairs.remove(updated.deviceId)
                }
                publishSnapshot()
            },
            onPairRequested = { req ->
                pendingPairs[req.deviceId] = req
                appendLog("${req.deviceName} eşleştirme istedi (kod: ${req.verificationKey ?: "v7"}).")
                publishSnapshot()
            },
            onPacket = { dev, pkt ->
                if (pkt.type == "kdeconnect.ping") {
                    val msg = pkt.bodyString("message").orEmpty().ifBlank { "Ping!" }
                    appendLog("🔔 ${dev.deviceName}: $msg")
                }
                for (listener in packetListeners) {
                    runCatching {
                        listener.onPacket(dev, pkt) { reply -> session.send(reply) }
                    }
                }
            },
            onClosed = { closedId ->
                if (sessions[closedId] === session) {
                    sessions.remove(closedId)
                }
                pendingPairs.remove(closedId)
                appendLog("${session.device.deviceName} bağlantısı kapandı.")
                publishSnapshot()
            },
            onLog = { msg -> appendLog(msg) },
        )
        publishSnapshot()
    }

    private fun bindTcpServer(preferredPort: Int): ServerSocket? {
        val candidates = buildList {
            if (preferredPort == 0) {
                add(0)
            } else {
                add(preferredPort)
                for (p in NetworkPacket.MIN_TCP_PORT..NetworkPacket.MAX_TCP_PORT) {
                    if (p != preferredPort) add(p)
                }
            }
        }
        for (port in candidates) {
            val srv = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            }.getOrNull()
            if (srv != null) return srv
        }
        return null
    }

    private fun parseHostPort(raw: String): Pair<String, Int> {
        val trimmed = raw.trim()
        val colonIdx = trimmed.lastIndexOf(':')
        if (colonIdx > 0 && trimmed.indexOf(':') == colonIdx) {
            val host = trimmed.substring(0, colonIdx).trim()
            val port = trimmed.substring(colonIdx + 1).trim().toIntOrNull()
                ?: NetworkPacket.DEFAULT_PORT
            return host to port
        }
        return trimmed to NetworkPacket.DEFAULT_PORT
    }

    fun logExternal(msg: String) {
        appendLog(msg)
    }

    private fun appendLog(msg: String) {
        synchronized(logsLock) {
            if (recentLogs.size >= 50) recentLogs.removeFirst()
            recentLogs.addLast(msg)
        }
        publishSnapshot()
    }

    private fun publishSnapshot() {
        val logsCopy = synchronized(logsLock) { recentLogs.toList().reversed() }
        val activeIds = sessions.keys.toSet()
        _snapshot.value = NetworkSnapshot(
            localDeviceId = identity.deviceId,
            localDeviceName = NetworkPacket.sanitizeDeviceName(deviceNameProvider()),
            localFingerprint = identity.fingerprint,
            localTcpPort = localTcpPort,
            isRunning = running.get(),
            isScanning = _snapshot.value.isScanning,
            connectedDevices = sessions.values.map { it.device }.sortedBy { it.deviceName },
            discoveredDevices = discovered.values
                .filter { it.deviceId !in activeIds }
                .sortedByDescending { it.lastSeenMs },
            trustedPeers = trustedStore.listPeers(),
            manualHosts = trustedStore.listManualHosts(),
            pendingPairRequests = pendingPairs.values.toList(),
            recentLogs = logsCopy,
        )
    }
}
