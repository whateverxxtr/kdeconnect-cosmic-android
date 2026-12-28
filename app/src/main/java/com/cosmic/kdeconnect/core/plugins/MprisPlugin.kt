package com.cosmic.kdeconnect.core.plugins

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

data class PcMprisDeviceState(
    val players: List<String> = emptyList(),
    val selectedPlayer: String = "",
    val trackByPlayer: Map<String, PcMediaPlayerState> = emptyMap(),
) {
    val activeTrack: PcMediaPlayerState?
        get() = trackByPlayer[selectedPlayer] ?: players.firstOrNull()?.let { trackByPlayer[it] }
}

/**
 * Çift yönlü MPRIS medya eklentisi (`kdeconnect.mpris` & `kdeconnect.mpris.request`):
 * - Telefondan PC oynatıcılarını (Spotify, Firefox, VLC vb.) yönetir.
 * - PC'den gelen medya komutlarıyla telefon medyasını (`AudioManager` medya tuşları & ses) yönetir.
 */
class MprisPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    private val _stateByDevice = MutableStateFlow<Map<String, PcMprisDeviceState>>(emptyMap())
    val stateByDevice: StateFlow<Map<String, PcMprisDeviceState>> = _stateByDevice.asStateFlow()

    fun refreshPlayers(deviceId: String) {
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisRequestPlayerList())
    }

    fun selectPlayer(deviceId: String, player: String) {
        val current = _stateByDevice.value[deviceId] ?: PcMprisDeviceState()
        updateDeviceState(deviceId, current.copy(selectedPlayer = player))
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisRequestState(player))
    }

    fun sendAction(deviceId: String, player: String, action: String) {
        if (player.isBlank()) return
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisAction(player, action))
    }

    fun setPlayerVolume(deviceId: String, player: String, volumePercent: Int) {
        if (player.isBlank()) return
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisSetVolume(player, volumePercent))
    }

    fun seekBySeconds(deviceId: String, player: String, deltaSeconds: Long) {
        if (player.isBlank()) return
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisSeek(player, deltaSeconds * 1_000_000L))
    }

    fun setPositionMs(deviceId: String, player: String, positionMs: Long) {
        if (player.isBlank()) return
        engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisSetPosition(player, positionMs))
    }

    suspend fun handlePacket(
        device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ): Boolean {
        return when (packet.type) {
            "kdeconnect.mpris" -> {
                handleIncomingPcMprisUpdate(device.deviceId, packet)
                true
            }
            "kdeconnect.mpris.request" -> {
                handleIncomingPcControlOfPhone(packet, reply)
                true
            }
            else -> false
        }
    }

    private fun handleIncomingPcMprisUpdate(deviceId: String, packet: NetworkPacket) {
        val prev = _stateByDevice.value[deviceId] ?: PcMprisDeviceState()
        val players = Stage7ProtocolCodec.parseMprisPlayerList(packet)
        if (players != null) {
            val chosen = prev.selectedPlayer.takeIf { it in players } ?: players.firstOrNull().orEmpty()
            updateDeviceState(deviceId, prev.copy(players = players, selectedPlayer = chosen))
            if (chosen.isNotEmpty()) {
                engine.sendPacketAsync(deviceId, Stage7ProtocolCodec.mprisRequestState(chosen))
            }
            return
        }

        val playerName = packet.bodyString("player")?.trim().orEmpty()
        if (playerName.isEmpty()) return
        val updatedTrack = Stage7ProtocolCodec.parseMprisTrackUpdate(packet, prev.trackByPlayer[playerName])
            ?: return
        val nextMap = prev.trackByPlayer.toMutableMap()
        nextMap[playerName] = updatedTrack
        val nextPlayers = if (playerName in prev.players) prev.players else (prev.players + playerName)
        val selected = prev.selectedPlayer.ifBlank { playerName }
        updateDeviceState(
            deviceId,
            prev.copy(
                players = nextPlayers,
                selectedPlayer = selected,
                trackByPlayer = nextMap,
            ),
        )
    }

    private suspend fun handleIncomingPcControlOfPhone(
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ) {
        val am = appContext.getSystemService(AudioManager::class.java)
        if (packet.bodyBool("requestPlayerList") == true) {
            reply(
                NetworkPacket(
                    type = "kdeconnect.mpris",
                    body = buildJsonObject {
                        put("playerList", buildJsonArray { add(JsonPrimitive(PHONE_PLAYER_NAME)) })
                        put("supportAlbumArtPayload", false)
                    },
                ),
            )
        }

        val action = packet.bodyString("action")
        if (!action.isNullOrBlank() && am != null) {
            val keyCode = when (action) {
                "Play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                "Pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "PlayPause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                "Next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "Previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "Stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                else -> null
            }
            if (keyCode != null) {
                runCatching {
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                }
            }
        }

        val setVol = packet.bodyInt("setVolume")
        if (setVol != null && am != null) {
            runCatching {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val target = ((setVol.coerceIn(0, 100) / 100.0) * max).roundToInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
        }

        val wantsState = packet.bodyBool("requestNowPlaying") == true ||
            packet.bodyBool("requestVolume") == true ||
            !action.isNullOrBlank() ||
            setVol != null
        if (wantsState && am != null) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val pct = ((cur.toDouble() / max.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            reply(
                NetworkPacket(
                    type = "kdeconnect.mpris",
                    body = buildJsonObject {
                        put("player", PHONE_PLAYER_NAME)
                        put("nowPlaying", if (am.isMusicActive) "Telefon Medyası Çalıyor" else "Telefon Medyası")
                        put("isPlaying", am.isMusicActive)
                        put("volume", pct)
                        put("canPlay", true)
                        put("canPause", true)
                        put("canGoNext", true)
                        put("canGoPrevious", true)
                        put("canSeek", false)
                    },
                ),
            )
        }
    }

    private fun updateDeviceState(deviceId: String, state: PcMprisDeviceState) {
        val next = _stateByDevice.value.toMutableMap()
        next[deviceId] = state
        _stateByDevice.value = next
    }

    companion object {
        private const val PHONE_PLAYER_NAME = "Telefon Medyası"
    }
}
