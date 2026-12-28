package com.cosmic.kdeconnect.core.network

import com.cosmic.kdeconnect.core.crypto.TrustedPeer
import com.cosmic.kdeconnect.core.protocol.NetworkPacket

data class DiscoveredDevice(
    val deviceId: String,
    val deviceName: String,
    val deviceType: String,
    val protocolVersion: Int,
    val host: String,
    val tcpPort: Int,
    val lastSeenMs: Long = System.currentTimeMillis(),
) {
    val isTailscale: Boolean
        get() = host.startsWith("100.")
}

data class ConnectedDevice(
    val deviceId: String,
    val deviceName: String,
    val deviceType: String,
    val protocolVersion: Int,
    val host: String,
    val tcpPort: Int,
    val fingerprint: String,
    val paired: Boolean,
    val outgoingVerificationKey: String? = null,
) {
    val isTailscale: Boolean
        get() = host.startsWith("100.")
}

data class PairingRequest(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val fingerprint: String,
    val verificationKey: String?,
    val timestampSeconds: Long?,
)

data class NetworkSnapshot(
    val localDeviceId: String = "",
    val localDeviceName: String = "",
    val localFingerprint: String = "",
    val localTcpPort: Int = NetworkPacket.DEFAULT_PORT,
    val isRunning: Boolean = false,
    val isScanning: Boolean = false,
    val connectedDevices: List<ConnectedDevice> = emptyList(),
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val trustedPeers: List<TrustedPeer> = emptyList(),
    val manualHosts: List<String> = emptyList(),
    val pendingPairRequests: List<PairingRequest> = emptyList(),
    val recentLogs: List<String> = emptyList(),
)

fun interface PacketListener {
    suspend fun onPacket(
        device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    )
}
