package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PC PipeWire / PulseAudio sistem ses mikseri eklentisi (`kdeconnect.systemvolume`).
 */
class SystemVolumePlugin(
    private val engine: CosmicNetworkEngine,
) {
    private val _sinksByDevice = MutableStateFlow<Map<String, List<PcAudioSink>>>(emptyMap())
    val sinksByDevice: StateFlow<Map<String, List<PcAudioSink>>> = _sinksByDevice.asStateFlow()

    fun refreshSinks(deviceId: String) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.systemVolumeRequestSinks())
    }

    fun setSinkVolumePercent(deviceId: String, sink: PcAudioSink, percent: Int) {
        val raw = sink.volumeFromPercent(percent)
        // İyimser UI güncellemesi — akıcı sürgü deneyimi
        updateLocalSink(deviceId, sink.name) { it.copy(volume = raw) }
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.systemVolumeSetVolume(sink.name, raw))
    }

    fun setSinkMuted(deviceId: String, sink: PcAudioSink, muted: Boolean) {
        updateLocalSink(deviceId, sink.name) { it.copy(muted = muted) }
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.systemVolumeSetMuted(sink.name, muted))
    }

    fun setDefaultSink(deviceId: String, sink: PcAudioSink) {
        val current = _sinksByDevice.value[deviceId].orEmpty()
        val updated = current.map { it.copy(enabled = it.name == sink.name) }
        val map = _sinksByDevice.value.toMutableMap()
        map[deviceId] = updated
        _sinksByDevice.value = map
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.systemVolumeSetDefault(sink.name))
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.systemvolume") return false
        val existing = _sinksByDevice.value[device.deviceId].orEmpty()
        val parsed = Stage7ProtocolCodec.parseSystemVolumePacket(packet, existing) ?: return true
        val map = _sinksByDevice.value.toMutableMap()
        map[device.deviceId] = parsed
        _sinksByDevice.value = map
        return true
    }

    private fun updateLocalSink(
        deviceId: String,
        sinkName: String,
        transform: (PcAudioSink) -> PcAudioSink,
    ) {
        val current = _sinksByDevice.value[deviceId] ?: return
        val next = current.map { if (it.name == sinkName) transform(it) else it }
        val map = _sinksByDevice.value.toMutableMap()
        map[deviceId] = next
        _sinksByDevice.value = map
    }
}
