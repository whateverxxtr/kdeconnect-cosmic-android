package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.qr.CosmicQrParser
import com.cosmic.kdeconnect.core.qr.CosmicQrResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrParserTest {
    @Test
    fun parsesPcLanAndTailscaleBareIps() {
        val lan = CosmicQrParser.parse("192.168.1.42")
        assertTrue(lan is CosmicQrResult.ConnectTarget)
        lan as CosmicQrResult.ConnectTarget
        assertEquals("192.168.1.42", lan.host)
        assertEquals(1716, lan.port)
        assertFalse(lan.isTailscale)
        assertEquals("192.168.1.42", lan.formattedAddress)

        val ts = CosmicQrParser.parse("  100.88.12.5  ")
        assertTrue(ts is CosmicQrResult.ConnectTarget)
        ts as CosmicQrResult.ConnectTarget
        assertEquals("100.88.12.5", ts.host)
        assertEquals(1716, ts.port)
        assertTrue(ts.isTailscale)
    }

    @Test
    fun parsesHostPortUriAndJsonPayloads() {
        val hostPort = CosmicQrParser.parse("192.168.1.42:1718") as CosmicQrResult.ConnectTarget
        assertEquals("192.168.1.42", hostPort.host)
        assertEquals(1718, hostPort.port)
        assertEquals("192.168.1.42:1718", hostPort.formattedAddress)

        val uri = CosmicQrParser.parse(
            "kdeconnect://100.64.10.2:1716?id=abc_123&name=CachyOS+COSMIC",
        ) as CosmicQrResult.ConnectTarget
        assertEquals("100.64.10.2", uri.host)
        assertEquals(1716, uri.port)
        assertEquals("abc_123", uri.deviceId)
        assertEquals("CachyOS COSMIC", uri.deviceName)
        assertTrue(uri.isTailscale)

        val json = CosmicQrParser.parse(
            """{"host":"192.168.0.15","port":1720,"deviceName":"Desktop"}""",
        ) as CosmicQrResult.ConnectTarget
        assertEquals("192.168.0.15", json.host)
        assertEquals(1720, json.port)
        assertEquals("Desktop", json.deviceName)
    }

    @Test
    fun detectsGuestShareHttpUrlsAndRejectsGarbage() {
        val web = CosmicQrParser.parse("http://192.168.1.42:8765/share?token=xyz")
        assertTrue(web is CosmicQrResult.WebShareUrl)
        web as CosmicQrResult.WebShareUrl
        assertEquals("192.168.1.42", web.host)

        assertTrue(CosmicQrParser.parse("") is CosmicQrResult.Unsupported)
        assertTrue(CosmicQrParser.parse("merhaba dunya") is CosmicQrResult.Unsupported)
        assertTrue(CosmicQrParser.parse("999.999.999.999:99999") is CosmicQrResult.Unsupported)
    }
}
