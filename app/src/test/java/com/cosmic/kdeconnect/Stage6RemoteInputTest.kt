package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.plugins.RemoteInputCodec
import com.cosmic.kdeconnect.core.plugins.SpecialKey
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage6RemoteInputTest {
    @Test
    fun mousepadKeyboardPresenterAndLockPacketsMatchPcSchema() {
        val move = NetworkPacket.parseLine(RemoteInputCodec.pointerMove(12.5, -4.25).toWire())!!
        assertEquals("kdeconnect.mousepad.request", move.type)
        assertEquals(12.5, (move.body["dx"] as JsonPrimitive).doubleOrNull!!, 0.001)
        assertEquals(-4.25, (move.body["dy"] as JsonPrimitive).doubleOrNull!!, 0.001)

        val scroll = NetworkPacket.parseLine(RemoteInputCodec.scroll(0.0, 18.0).toWire())!!
        assertEquals(true, scroll.bodyBool("scroll"))
        assertEquals(18.0, (scroll.body["dy"] as JsonPrimitive).doubleOrNull!!, 0.001)

        val rclick = NetworkPacket.parseLine(RemoteInputCodec.rightClick().toWire())!!
        assertEquals(true, rclick.bodyBool("rightclick"))

        val turkishKey = NetworkPacket.parseLine(RemoteInputCodec.keyText("ğ", ctrl = true).toWire())!!
        assertEquals("ğ", turkishKey.bodyString("key"))
        assertEquals(true, turkishKey.bodyBool("ctrl"))

        val altTab = NetworkPacket.parseLine(
            RemoteInputCodec.specialKey(SpecialKey.TAB, alt = true).toWire(),
        )!!
        assertEquals(2, altTab.bodyInt("specialKey"))
        assertEquals(true, altTab.bodyBool("alt"))

        val presenter = NetworkPacket.parseLine(RemoteInputCodec.presenterMove(0.03, -0.02).toWire())!!
        assertEquals("kdeconnect.presenter", presenter.type)
        assertEquals(0.03, (presenter.body["dx"] as JsonPrimitive).doubleOrNull!!, 0.0001)

        val stop = NetworkPacket.parseLine(RemoteInputCodec.presenterStop().toWire())!!
        assertEquals(true, stop.bodyBool("stop"))

        val lock = NetworkPacket.parseLine(RemoteInputCodec.lockSet(true).toWire())!!
        assertEquals("kdeconnect.lock.request", lock.type)
        assertEquals(true, lock.bodyBool("setLocked"))
    }

    @Test
    fun pointerAccelerationAndGyroDeltaScaleProperly() {
        val (smallDx, _) = RemoteInputCodec.applyPointerAcceleration(2f, 0f, sensitivity = 1.0f)
        val (fastDx, _) = RemoteInputCodec.applyPointerAcceleration(40f, 0f, sensitivity = 1.0f)
        assertTrue(smallDx > 1.5 && smallDx < 3.0)
        assertTrue("Fast swipe should accelerate super-linearly", fastDx / 40.0 > smallDx / 2.0)

        val (gDx, gDy) = RemoteInputCodec.gyroToPresenterDelta(
            gyroZRadPerSec = 1.5f,
            gyroXRadPerSec = -1.0f,
            dtSeconds = 0.02f,
            sensitivity = 1.0f,
        )
        assertTrue(gDx < 0.0 && gDx > -0.15)
        assertTrue(gDy > 0.0 && gDy < 0.15)

        // Outliers (e.g. first frame dt > 0.25s) return 0 cleanly
        val (zeroDx, zeroDy) = RemoteInputCodec.gyroToPresenterDelta(5f, 5f, dtSeconds = 1.0f)
        assertEquals(0.0, zeroDx, 0.0001)
        assertEquals(0.0, zeroDy, 0.0001)
    }
}
