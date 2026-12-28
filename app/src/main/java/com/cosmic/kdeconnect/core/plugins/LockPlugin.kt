package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PC ekran kilidi durumu izleme ve kilitleme/açma eklentisi (`kdeconnect.lock` / `kdeconnect.lock.request`).
 */
class LockPlugin(
    private val engine: CosmicNetworkEngine,
) {
    private val _lockedByDevice = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val lockedByDevice: StateFlow<Map<String, Boolean>> = _lockedByDevice.asStateFlow()

    fun requestLockStatus(deviceId: String) {
        engine.sendPacketAsync(deviceId, RemoteInputCodec.lockRequestStatus())
    }

    fun setLocked(deviceId: String, locked: Boolean) {
        engine.sendPacketAsync(deviceId, RemoteInputCodec.lockSet(locked))
        engine.logExternal(if (locked) "PC ekran kilidi istendi." else "PC kilit açma istendi.")
    }

    fun toggleLock(deviceId: String) {
        val currentlyLocked = _lockedByDevice.value[deviceId] == true
        setLocked(deviceId, !currentlyLocked)
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.lock") return false
        val isLocked = packet.bodyBool("isLocked") ?: return true
        val next = _lockedByDevice.value.toMutableMap()
        next[device.deviceId] = isLocked
        _lockedByDevice.value = next
        return true
    }
}
