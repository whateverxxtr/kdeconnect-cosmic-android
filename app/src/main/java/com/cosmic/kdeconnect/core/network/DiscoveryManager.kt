package com.cosmic.kdeconnect.core.network

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException

/**
 * UDP 1716 yayın dinleyicisi ve tüm aktif ağ arayüzlerine kimlik yayını göndericisi.
 * Manuel IP / Tailscale (100.x) adreslerine de unicast UDP kimlik paketi yollar.
 */
class UdpDiscoveryManager(
    private val localDeviceId: String,
    private val deviceNameProvider: () -> String,
    private val localTcpPortProvider: () -> Int,
    private val onDiscovered: (DiscoveredDevice) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private var socket: DatagramSocket? = null
    private var listenJob: Job? = null

    fun start(scope: CoroutineScope, listenPort: Int = NetworkPacket.DEFAULT_PORT) {
        stop()
        val sock = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(listenPort))
            }
        }.getOrElse { err ->
            onLog("UDP $listenPort dinleyicisi açılamadı (geçici port kullanılacak): ${err.message}")
            runCatching {
                DatagramSocket().apply {
                    reuseAddress = true
                    broadcast = true
                }
            }.getOrNull()
        } ?: return

        socket = sock
        listenJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(16 * 1024)
            while (isActive && !sock.isClosed) {
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val text = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                    val parsed = NetworkPacket.parseLine(text) ?: continue
                    if (parsed.type != "kdeconnect.identity") continue

                    val peerId = parsed.bodyString("deviceId")?.takeIf { it.isNotBlank() } ?: continue
                    if (peerId == localDeviceId) continue

                    val peerName = parsed.bodyString("deviceName")?.takeIf { it.isNotBlank() } ?: peerId
                    val peerType = parsed.bodyString("deviceType") ?: "desktop"
                    val protoVer = parsed.bodyInt("protocolVersion") ?: 7
                    val tcpPort = parsed.bodyInt("tcpPort") ?: NetworkPacket.DEFAULT_PORT
                    val host = pkt.address?.hostAddress ?: continue

                    onDiscovered(
                        DiscoveredDevice(
                            deviceId = peerId,
                            deviceName = peerName,
                            deviceType = peerType,
                            protocolVersion = protoVer,
                            host = host,
                            tcpPort = tcpPort,
                            lastSeenMs = System.currentTimeMillis(),
                        ),
                    )
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    // Geçersiz paket veya geçici ağ kesintisi
                }
            }
        }
    }

    fun broadcastIdentity(extraUnicastHosts: List<String> = emptyList()) {
        val sock = socket ?: return
        val payload = NetworkPacket.identity(
            deviceId = localDeviceId,
            deviceName = deviceNameProvider(),
            tcpPort = localTcpPortProvider(),
        ).toWire().toByteArray(Charsets.UTF_8)

        val targets = linkedSetOf<InetAddress>()
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }

        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address) {
                        targets.add(bcast)
                    }
                }
            }
        }

        for (rawHost in extraUnicastHosts) {
            val hostOnly = rawHost.trim().substringBefore(':')
            if (hostOnly.isNotEmpty()) {
                runCatching { targets.add(InetAddress.getByName(hostOnly)) }
            }
        }

        for (addr in targets) {
            runCatching {
                val dp = DatagramPacket(payload, payload.size, addr, NetworkPacket.DEFAULT_PORT)
                sock.send(dp)
            }
        }
    }

    fun sendIdentityUnicast(host: String) {
        val sock = socket ?: return
        val cleanHost = host.trim().substringBefore(':')
        if (cleanHost.isEmpty()) return
        val payload = NetworkPacket.identity(
            deviceId = localDeviceId,
            deviceName = deviceNameProvider(),
            tcpPort = localTcpPortProvider(),
        ).toWire().toByteArray(Charsets.UTF_8)
        runCatching {
            val addr = InetAddress.getByName(cleanHost)
            val dp = DatagramPacket(payload, payload.size, addr, NetworkPacket.DEFAULT_PORT)
            sock.send(dp)
        }
    }

    fun stop() {
        listenJob?.cancel()
        listenJob = null
        runCatching { socket?.close() }
        socket = null
    }
}
