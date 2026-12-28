package com.cosmic.kdeconnect.core.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TrustedPeer(
    val deviceId: String,
    val name: String,
    val fingerprint: String,
    val pairedAtMs: Long,
    val lastIp: String = "",
    val lastPort: Int = 1716,
)

sealed interface PinStatus {
    data object Trusted : PinStatus
    data object Untrusted : PinStatus
    data class Mismatch(val expectedFingerprint: String) : PinStatus
}

class TrustedDeviceStore(stateDir: File) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }
    private val peersFile = File(stateDir, "trusted_peers.json")
    private val manualHostsFile = File(stateDir, "manual_hosts.json")
    private val lock = Any()

    private val peers: MutableMap<String, TrustedPeer> = mutableMapOf()
    private val manualHosts: MutableList<String> = mutableListOf()

    init {
        stateDir.mkdirs()
        reload()
    }

    private fun reload() {
        synchronized(lock) {
            peers.clear()
            if (peersFile.isFile) {
                runCatching {
                    val list = json.decodeFromString<List<TrustedPeer>>(peersFile.readText())
                    list.forEach { peers[it.deviceId] = it }
                }
            }
            manualHosts.clear()
            if (manualHostsFile.isFile) {
                runCatching {
                    manualHosts.addAll(json.decodeFromString<List<String>>(manualHostsFile.readText()))
                }
            }
        }
    }

    fun verify(deviceId: String, fingerprint: String): PinStatus = synchronized(lock) {
        val existing = peers[deviceId] ?: return PinStatus.Untrusted
        if (existing.fingerprint.equals(fingerprint, ignoreCase = true)) {
            PinStatus.Trusted
        } else {
            PinStatus.Mismatch(existing.fingerprint)
        }
    }

    fun isTrusted(deviceId: String, fingerprint: String): Boolean =
        verify(deviceId, fingerprint) == PinStatus.Trusted

    fun pin(
        deviceId: String,
        name: String,
        fingerprint: String,
        lastIp: String = "",
        lastPort: Int = 1716,
    ) = synchronized(lock) {
        val prev = peers[deviceId]
        peers[deviceId] = TrustedPeer(
            deviceId = deviceId,
            name = name,
            fingerprint = fingerprint,
            pairedAtMs = System.currentTimeMillis(),
            lastIp = lastIp.ifBlank { prev?.lastIp.orEmpty() },
            lastPort = if (lastPort > 0) lastPort else (prev?.lastPort ?: 1716),
        )
        persistPeersLocked()
    }

    fun updateLastEndpoint(deviceId: String, ip: String, port: Int, name: String? = null) =
        synchronized(lock) {
            val prev = peers[deviceId] ?: return
            peers[deviceId] = prev.copy(
                name = name?.takeIf { it.isNotBlank() } ?: prev.name,
                lastIp = ip,
                lastPort = port,
            )
            persistPeersLocked()
        }

    fun remove(deviceId: String) = synchronized(lock) {
        if (peers.remove(deviceId) != null) {
            persistPeersLocked()
        }
    }

    fun listPeers(): List<TrustedPeer> = synchronized(lock) {
        peers.values.sortedByDescending { it.pairedAtMs }
    }

    fun addManualHost(host: String) = synchronized(lock) {
        val clean = host.trim()
        if (clean.isNotEmpty() && !manualHosts.contains(clean)) {
            manualHosts.add(clean)
            persistManualHostsLocked()
        }
    }

    fun removeManualHost(host: String) = synchronized(lock) {
        if (manualHosts.remove(host.trim())) {
            persistManualHostsLocked()
        }
    }

    fun listManualHosts(): List<String> = synchronized(lock) { manualHosts.toList() }

    private fun persistPeersLocked() {
        runCatching {
            peersFile.writeText(json.encodeToString(peers.values.toList()))
        }
    }

    private fun persistManualHostsLocked() {
        runCatching {
            manualHostsFile.writeText(json.encodeToString(manualHosts.toList()))
        }
    }
}
