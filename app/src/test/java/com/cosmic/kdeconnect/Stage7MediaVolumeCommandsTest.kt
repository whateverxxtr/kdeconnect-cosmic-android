package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.plugins.PcAudioSink
import com.cosmic.kdeconnect.core.plugins.Stage7ProtocolCodec
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage7MediaVolumeCommandsTest {
    @Test
    fun mprisRequestsAndUpdatesParseCleanly() {
        val listPkt = NetworkPacket(
            type = "kdeconnect.mpris",
            body = buildJsonObject {
                put("playerList", buildJsonArray {
                    add(kotlinx.serialization.json.JsonPrimitive("Spotify"))
                    add(kotlinx.serialization.json.JsonPrimitive("Firefox"))
                })
            },
        )
        assertEquals(listOf("Spotify", "Firefox"), Stage7ProtocolCodec.parseMprisPlayerList(listPkt))

        val trackPkt = NetworkPacket(
            type = "kdeconnect.mpris",
            body = buildJsonObject {
                put("player", "Spotify")
                put("title", "Starlight")
                put("artist", "Muse")
                put("isPlaying", true)
                put("volume", 78)
                put("length", 240000L)
                put("pos", 45000L)
            },
        )
        val parsed = Stage7ProtocolCodec.parseMprisTrackUpdate(trackPkt, null)
        assertNotNull(parsed)
        assertEquals("Spotify", parsed!!.player)
        assertEquals("Starlight", parsed.title)
        assertEquals("Muse", parsed.artist)
        assertTrue(parsed.isPlaying)
        assertEquals(78, parsed.volume)

        val actWire = Stage7ProtocolCodec.mprisAction("Spotify", "PlayPause").toWire()
        val actDec = NetworkPacket.parseLine(actWire)!!
        assertEquals("kdeconnect.mpris.request", actDec.type)
        assertEquals("PlayPause", actDec.bodyString("action"))
    }

    @Test
    fun systemVolumeParsesSinksScales65536AndUpdatesSingleSink() {
        val sinkListPkt = NetworkPacket(
            type = "kdeconnect.systemvolume",
            body = buildJsonObject {
                put("sinkList", buildJsonArray {
                    add(buildJsonObject {
                        put("name", "alsa_out.analog")
                        put("description", "Hoparlör")
                        put("volume", 32768)
                        put("maxVolume", 65536)
                        put("muted", false)
                        put("enabled", true)
                    })
                    add(buildJsonObject {
                        put("name", "bluez_out.buds")
                        put("description", "Galaxy Buds2 Pro")
                        put("volume", 65536)
                        put("maxVolume", 65536)
                        put("muted", false)
                        put("enabled", false)
                    })
                })
            },
        )
        val sinks = Stage7ProtocolCodec.parseSystemVolumePacket(sinkListPkt, emptyList())!!
        assertEquals(2, sinks.size)
        assertEquals(50, sinks[0].percent)
        assertEquals(100, sinks[1].percent)
        assertEquals(32768, sinks[0].volumeFromPercent(50))

        // Tekil güncellemede varsayılan çıkış değiştiğinde diğeri enabled=false olmalı
        val singleUpdate = NetworkPacket(
            type = "kdeconnect.systemvolume",
            body = buildJsonObject {
                put("name", "bluez_out.buds")
                put("volume", 49152)
                put("muted", true)
                put("enabled", true)
            },
        )
        val updated = Stage7ProtocolCodec.parseSystemVolumePacket(singleUpdate, sinks)!!
        assertFalse(updated[0].enabled)
        assertTrue(updated[1].enabled)
        assertTrue(updated[1].muted)
        assertEquals(75, updated[1].percent)
    }

    @Test
    fun runCommandParsesEscapedJsonCommandListAndPhotoPackets() {
        // PC packet.rs commandList'i JSON dizesi olarak gönderir
        val escapedMap = """{"lock":{"name":"Ekranı Kilitle","command":"loginctl lock-session"},"sleep":{"name":"Uyut","command":"systemctl suspend"}}"""
        val cmdPkt = NetworkPacket(
            type = "kdeconnect.runcommand",
            body = buildJsonObject {
                put("commandList", escapedMap)
                put("canAddCommand", true)
            },
        )
        val (commands, canAdd) = Stage7ProtocolCodec.parseRunCommandList(cmdPkt)
        assertTrue(canAdd)
        assertEquals(2, commands.size)
        assertEquals("Ekranı Kilitle", commands[0].name)
        assertEquals("Uyut", commands[1].name)

        val execPkt = NetworkPacket.parseLine(Stage7ProtocolCodec.runCommandExecute("lock").toWire())!!
        assertEquals("kdeconnect.runcommand.request", execPkt.type)
        assertEquals("lock", execPkt.bodyString("key"))

        val photoPkt = NetworkPacket.parseLine(
            Stage7ProtocolCodec.photoFilePacket("COSMIC_1.jpg", 123456L, 1740).toWire(),
        )!!
        assertEquals("kdeconnect.photo", photoPkt.type)
        assertEquals(1740, photoPkt.payloadTransferPort())
        assertEquals(123456L, photoPkt.payloadSize)

        val cancelPkt = NetworkPacket.parseLine(Stage7ProtocolCodec.photoCancelPacket().toWire())!!
        assertEquals(true, cancelPkt.bodyBool("cancel"))
    }
}
