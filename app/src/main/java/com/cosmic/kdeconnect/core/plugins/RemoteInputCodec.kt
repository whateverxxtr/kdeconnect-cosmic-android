package com.cosmic.kdeconnect.core.plugins

import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.hypot
import kotlin.math.pow

/**
 * KDE Connect `kdeconnect.mousepad.request` özel tuş kimlikleri
 * (PC `src/remote_input.rs` `special_key_to_evdev` tablosuyla %100 birebir eşleşir).
 */
object SpecialKey {
    const val BACKSPACE = 1
    const val TAB = 2
    const val LEFT = 4
    const val UP = 5
    const val RIGHT = 6
    const val DOWN = 7
    const val PAGE_UP = 8
    const val PAGE_DOWN = 9
    const val HOME = 10
    const val END = 11
    const val ENTER = 12
    const val DELETE = 13
    const val ESCAPE = 14
    const val PRINT_SCREEN = 15
    const val CTRL = 17
    const val ALT = 18
    const val SHIFT = 19
    const val SUPER = 20
    const val F1 = 21
    const val F4 = 24
    const val F5 = 25
    const val F11 = 31
    const val F12 = 32
}

/**
 * Pure Kotlin Touchpad, Sanal Klavye, Sunum Kumandası ve PC Ekran Kilidi paket üreticisi + hareket matematiği.
 */
object RemoteInputCodec {
    fun pointerMove(dx: Double, dy: Double): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mousepad.request",
        body = buildJsonObject {
            put("dx", dx)
            put("dy", dy)
        },
    )

    fun scroll(dx: Double, dy: Double): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mousepad.request",
        body = buildJsonObject {
            put("dx", dx)
            put("dy", dy)
            put("scroll", true)
        },
    )

    fun singleClick(): NetworkPacket = flagPacket("singleclick")
    fun doubleClick(): NetworkPacket = flagPacket("doubleclick")
    fun rightClick(): NetworkPacket = flagPacket("rightclick")
    fun middleClick(): NetworkPacket = flagPacket("middleclick")
    fun singleHold(): NetworkPacket = flagPacket("singlehold")
    fun singleRelease(): NetworkPacket = flagPacket("singlerelease")

    fun keyText(
        key: String,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        superKey: Boolean = false,
    ): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mousepad.request",
        body = buildJsonObject {
            put("key", key)
            if (ctrl) put("ctrl", true)
            if (alt) put("alt", true)
            if (shift) put("shift", true)
            if (superKey) put("super", true)
        },
    )

    fun specialKey(
        specialKey: Int,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        superKey: Boolean = false,
    ): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mousepad.request",
        body = buildJsonObject {
            put("specialKey", specialKey)
            if (ctrl) put("ctrl", true)
            if (alt) put("alt", true)
            if (shift) put("shift", true)
            if (superKey) put("super", true)
        },
    )

    fun presenterMove(dx: Double, dy: Double): NetworkPacket = NetworkPacket(
        type = "kdeconnect.presenter",
        body = buildJsonObject {
            put("dx", dx)
            put("dy", dy)
        },
    )

    fun presenterStop(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.presenter",
        body = buildJsonObject {
            put("stop", true)
        },
    )

    fun lockRequestStatus(): NetworkPacket = NetworkPacket(
        type = "kdeconnect.lock.request",
        body = buildJsonObject {
            put("requestLocked", true)
        },
    )

    fun lockSet(locked: Boolean): NetworkPacket = NetworkPacket(
        type = "kdeconnect.lock.request",
        body = buildJsonObject {
            put("setLocked", locked)
        },
    )

    /**
     * 120Hz dokunmatik kaydırma için hassas + ivmeli imleç eğrisi.
     * Küçük hareketlerde piksel hassasiyeti, hızlı kaydırmalarda geniş monitör hızlanması sağlar.
     */
    fun applyPointerAcceleration(
        rawDxPx: Float,
        rawDyPx: Float,
        sensitivity: Float = 1.25f,
    ): Pair<Double, Double> {
        val dist = hypot(rawDxPx.toDouble(), rawDyPx.toDouble())
        if (dist < 0.01) return 0.0 to 0.0
        val gain = (0.75 + (dist / 24.0).pow(0.45)).coerceIn(0.75, 3.2) * sensitivity.toDouble()
        return (rawDxPx.toDouble() * gain) to (rawDyPx.toDouble() * gain)
    }

    /**
     * Jiroskop açısal hızını (rad/s) PC `handle_presenter_packet` (`dx * 650.0`) için normalize deltalara çevirir.
     */
    fun gyroToPresenterDelta(
        gyroZRadPerSec: Float,
        gyroXRadPerSec: Float,
        dtSeconds: Float,
        sensitivity: Float = 1.0f,
    ): Pair<Double, Double> {
        if (dtSeconds <= 0f || dtSeconds > 0.25f) return 0.0 to 0.0
        val scale = 0.28 * sensitivity.toDouble()
        val dx = (-gyroZRadPerSec.toDouble() * dtSeconds.toDouble() * scale).coerceIn(-0.15, 0.15)
        val dy = (-gyroXRadPerSec.toDouble() * dtSeconds.toDouble() * scale).coerceIn(-0.15, 0.15)
        return dx to dy
    }

    private fun flagPacket(flag: String): NetworkPacket = NetworkPacket(
        type = "kdeconnect.mousepad.request",
        body = buildJsonObject {
            put(flag, true)
        },
    )
}
