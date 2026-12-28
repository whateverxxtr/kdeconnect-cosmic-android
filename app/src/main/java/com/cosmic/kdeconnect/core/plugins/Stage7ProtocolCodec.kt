package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

data class PcAudioSink(
    val name: String,
    val description: String,
    val volume: Int,
    val maxVolume: Int = 65536,
    val muted: Boolean = false,
    val enabled: Boolean = false,
) {
    val percent: Int
        get() = if (maxVolume <= 0) 0 else ((volume.toDouble() / maxVolume.toDouble()) * 100.0).roundToInt().coerceIn(0, 150)

    fun volumeFromPercent(pct: Int): Int {
        val safeMax = maxVolume.coerceAtLeast(100)
        return ((pct.coerceIn(0, 100) / 100.0) * safeMax).roundToInt().coerceIn(0, safeMax)
    }
}

data class PcRemoteCommand(
    val id: String,
    val name: String,
    val command: String,
)

data class PcMediaPlayerState(
    val player: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val nowPlaying: String = "",
    val isPlaying: Boolean = false,
    val posMs: Long = 0L,
    val lengthMs: Long = 0L,
    val volume: Int = 100,
    val canPlay: Boolean = true,
    val canPause: Boolean = true,
    val canGoNext: Boolean = true,
    val canGoPrevious: Boolean = true,
    val canSeek: Boolean = false,
)

/**
 * Pure Kotlin MPRIS, SystemVolume, RunCommand ve RemotePhoto protokol kodlayıcı/ayrıştırıcısı.
 */
object Stage7ProtocolCodec {
    private val lenientJson = Json { ignoreUnknownKeys = true }

    // --- MPRIS ---
    fun mprisRequestPlayerList(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject { put("requestPlayerList", true) },
    )

    fun mprisRequestState(player: String): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject {
            put("player", player)
            put("requestNowPlaying", true)
            put("requestVolume", true)
        },
    )

    fun mprisAction(player: String, action: String): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject {
            put("player", player)
            put("action", action)
        },
    )

    fun mprisSetVolume(player: String, volumePercent: Int): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject {
            put("player", player)
            put("setVolume", volumePercent.coerceIn(0, 100))
        },
    )

    fun mprisSeek(player: String, offsetMicroseconds: Long): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject {
            put("player", player)
            put("Seek", offsetMicroseconds)
        },
    )

    fun mprisSetPosition(player: String, positionMs: Long): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mpris.request",
        body = buildJsonObject {
            put("player", player)
            put("SetPosition", positionMs.coerceAtLeast(0L))
        },
    )

    fun parseMprisPlayerList(packet: NetworkPacket): List<String>? {
        val arr = packet.body["playerList"] as? JsonArray ?: return null
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    fun parseMprisTrackUpdate(packet: NetworkPacket, previous: PcMediaPlayerState?): PcMediaPlayerState? {
        val player = packet.bodyString("player")?.trim().orEmpty()
        if (player.isEmpty()) return null
        val base = if (previous?.player == player) previous else PcMediaPlayerState(player = player)
        return base.copy(
            player = player,
            title = packet.bodyString("title") ?: base.title,
            artist = packet.bodyString("artist") ?: base.artist,
            album = packet.bodyString("album") ?: base.album,
            nowPlaying = packet.bodyString("nowPlaying") ?: base.nowPlaying,
            isPlaying = packet.bodyBool("isPlaying") ?: base.isPlaying,
            posMs = packet.bodyLong("pos") ?: base.posMs,
            lengthMs = packet.bodyLong("length") ?: base.lengthMs,
            volume = packet.bodyInt("volume") ?: base.volume,
            canPlay = packet.bodyBool("canPlay") ?: base.canPlay,
            canPause = packet.bodyBool("canPause") ?: base.canPause,
            canGoNext = packet.bodyBool("canGoNext") ?: base.canGoNext,
            canGoPrevious = packet.bodyBool("canGoPrevious") ?: base.canGoPrevious,
            canSeek = packet.bodyBool("canSeek") ?: base.canSeek,
        )
    }

    // --- System Volume ---
    fun systemVolumeRequestSinks(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.systemvolume.request",
        body = buildJsonObject { put("requestSinks", true) },
    )

    fun systemVolumeSetVolume(sinkName: String, volume: Int): NetworkPacket = NetworkPacket(
        type = "kdeconnect.systemvolume.request",
        body = buildJsonObject {
            put("name", sinkName)
            put("volume", volume.coerceAtLeast(0))
        },
    )

    fun systemVolumeSetMuted(sinkName: String, muted: Boolean): NetworkPacket = NetworkPacket(
        type = "kdeconnect.systemvolume.request",
        body = buildJsonObject {
            put("name", sinkName)
            put("muted", muted)
        },
    )

    fun systemVolumeSetDefault(sinkName: String): NetworkPacket = NetworkPacket(
        type = "kdeconnect.systemvolume.request",
        body = buildJsonObject {
            put("name", sinkName)
            put("enabled", true)
        },
    )

    fun parseSystemVolumePacket(
        packet: NetworkPacket,
        existing: List<PcAudioSink>,
    ): List<PcAudioSink>? {
        val sinkListArr = packet.body["sinkList"] as? JsonArray
        if (sinkListArr != null) {
            return sinkListArr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val desc = (obj["description"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                PcAudioSink(
                    name = name,
                    description = desc.ifEmpty { name },
                    volume = (obj["volume"] as? JsonPrimitive)?.intOrNull ?: 0,
                    maxVolume = ((obj["maxVolume"] as? JsonPrimitive)?.intOrNull ?: 65536).coerceAtLeast(1),
                    muted = (obj["muted"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    enabled = (obj["enabled"] as? JsonPrimitive)?.booleanOrNull ?: false,
                )
            }
        }

        val singleName = packet.bodyString("name")?.trim().orEmpty()
        if (singleName.isEmpty()) return null
        val updated = existing.toMutableList()
        val idx = updated.indexOfFirst { it.name == singleName }
        if (idx >= 0) {
            val prev = updated[idx]
            val enabledNow = packet.bodyBool("enabled") ?: prev.enabled
            updated[idx] = prev.copy(
                description = packet.bodyString("description")?.takeIf { it.isNotBlank() } ?: prev.description,
                volume = packet.bodyInt("volume") ?: prev.volume,
                maxVolume = packet.bodyInt("maxVolume")?.coerceAtLeast(1) ?: prev.maxVolume,
                muted = packet.bodyBool("muted") ?: prev.muted,
                enabled = enabledNow,
            )
            if (enabledNow) {
                for (i in updated.indices) {
                    if (i != idx && updated[i].enabled) {
                        updated[i] = updated[i].copy(enabled = false)
                    }
                }
            }
            return updated
        }
        return null
    }

    // --- RunCommand ---
    fun runCommandRequestList(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.runcommand.request",
        body = buildJsonObject { put("requestCommandList", true) },
    )

    fun runCommandExecute(key: String): NetworkPacket = NetworkPacket(
        type = "kdeconnect.runcommand.request",
        body = buildJsonObject { put("key", key) },
    )

    fun runCommandOpenSetup(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.runcommand.request",
        body = buildJsonObject { put("setup", true) },
    )

    fun parseRunCommandList(packet: NetworkPacket): Pair<List<PcRemoteCommand>, Boolean> {
        val canAdd = packet.bodyBool("canAddCommand") ?: false
        val rawElem = packet.body["commandList"]
        val mapObj: JsonObject? = when (rawElem) {
            is JsonObject -> rawElem
            is JsonPrimitive -> rawElem.contentOrNull?.let { s ->
                runCatching { lenientJson.decodeFromString<JsonObject>(s) }.getOrNull()
            }
            else -> null
        }
        if (mapObj == null) return emptyList<PcRemoteCommand>() to canAdd

        val commands = mapObj.entries.mapNotNull { (id, v) ->
            val obj = v as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val cmd = (obj["command"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (id.isBlank() || name.isEmpty()) return@mapNotNull null
            PcRemoteCommand(id = id, name = name, command = cmd)
        }.sortedBy { it.name.lowercase() }
        return commands to canAdd
    }

    // --- Photo ---
    fun photoFilePacket(filename: String, payloadSize: Long, port: Int): NetworkPacket = NetworkPacket(
        type = "kdeconnect.photo",
        body = buildJsonObject { put("filename", filename) },
        payloadSize = payloadSize,
        payloadTransferInfo = buildJsonObject { put("port", port) },
    )

    fun photoCancelPacket(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.photo",
        body = buildJsonObject { put("cancel", true) },
    )
}
