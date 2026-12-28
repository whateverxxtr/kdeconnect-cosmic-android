package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PcRunCommandsState(
    val commands: List<PcRemoteCommand> = emptyList(),
    val canAddCommand: Boolean = false,
)

/**
 * PC üzerinde kayıtlı özel COSMIC/CachyOS komutlarını listeleyip çalıştıran eklenti (`kdeconnect.runcommand`).
 */
class RunCommandPlugin(
    private val engine: CosmicNetworkEngine,
) {
    private val _stateByDevice = MutableStateFlow<Map<String, PcRunCommandsState>>(emptyMap())
    val stateByDevice: StateFlow<Map<String, PcRunCommandsState>> = _stateByDevice.asStateFlow()

    fun refreshCommands(deviceId: String) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.runCommandRequestList())
    }

    fun executeCommand(deviceId: String, command: PcRemoteCommand) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.runCommandExecute(command.id))
        engine.logExternal("PC komutu çalıştırıldı: ${command.name}")
    }

    fun openPcCommandSetup(deviceId: String) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.runCommandOpenSetup())
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.runcommand") return false
        val (commands, canAdd) = Stage7ProtocolCodec.parseRunCommandList(packet)
        val map = _stateByDevice.value.toMutableMap()
        map[device.deviceId] = PcRunCommandsState(commands = commands, canAddCommand = canAdd)
        _stateByDevice.value = map
        return true
    }
}
