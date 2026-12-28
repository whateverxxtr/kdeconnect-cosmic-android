package com.cosmic.kdeconnect.core.plugins

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeviceTelemetry(
    val batteryPercent: Int = -1,
    val isCharging: Boolean = false,
    val networkType: String = "Unknown",
    val signalBars: Int = 0,
)

/**
 * Pil (`kdeconnect.battery`) ve 5G/LTE sinyal (`kdeconnect.connectivity_report`) eklentisi.
 * Değişiklikleri canlı takip edip bağlı tüm eşli PC'lere anlık bildirir.
 */
class BatteryAndSignalPlugin(
    private val context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    private val _telemetry = MutableStateFlow(DeviceTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private var registered = false
    private var lastSentBatteryPercent = -1
    private var lastSentCharging: Boolean? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            updateBatteryFromIntent(intent, pushIfChanged = true)
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                appContext,
                batteryReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.getOrNull()
        registered = true
        if (sticky != null) {
            updateBatteryFromIntent(sticky, pushIfChanged = false)
        }
        refreshSignalSnapshot()
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { appContext.unregisterReceiver(batteryReceiver) }
    }

    fun sendInitialState(deviceId: String) {
        readStickyBattery()
        refreshSignalSnapshot()
        val state = _telemetry.value
        if (state.batteryPercent >= 0) {
            engine.sendPacketAsync(
                deviceId,
                NetworkPacket.battery(state.batteryPercent, state.isCharging),
            )
        }
        engine.sendPacketAsync(deviceId, buildConnectivityPacket(state))
    }

    fun refreshSignalToAllPeers() {
        refreshSignalSnapshot()
        val pkt = buildConnectivityPacket(_telemetry.value)
        engine.snapshot.value.connectedDevices
            .filter { it.paired }
            .forEach { peer -> engine.sendPacketAsync(peer.deviceId, pkt) }
    }

    suspend fun handlePacket(
        @Suppress("UNUSED_PARAMETER") device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ): Boolean {
        return when (packet.type) {
            "kdeconnect.battery.request" -> {
                readStickyBattery()
                val st = _telemetry.value
                if (st.batteryPercent >= 0) {
                    reply(NetworkPacket.battery(st.batteryPercent, st.isCharging))
                }
                true
            }
            "kdeconnect.connectivity_report.request" -> {
                refreshSignalSnapshot()
                reply(buildConnectivityPacket(_telemetry.value))
                true
            }
            else -> false
        }
    }

    private fun readStickyBattery() {
        val sticky = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            updateBatteryFromIntent(sticky, pushIfChanged = false)
        }
    }

    private fun updateBatteryFromIntent(intent: Intent, pushIfChanged: Boolean) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        _telemetry.value = _telemetry.value.copy(
            batteryPercent = pct,
            isCharging = charging,
        )

        if (pushIfChanged && (pct != lastSentBatteryPercent || charging != lastSentCharging)) {
            lastSentBatteryPercent = pct
            lastSentCharging = charging
            val pkt = NetworkPacket.battery(pct, charging)
            engine.snapshot.value.connectedDevices
                .filter { it.paired }
                .forEach { peer -> engine.sendPacketAsync(peer.deviceId, pkt) }
        }
    }

    private fun refreshSignalSnapshot() {
        val tm = appContext.getSystemService(TelephonyManager::class.java)
        val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { tm?.signalStrength?.level?.coerceIn(0, 4) ?: 0 }.getOrDefault(0)
        } else {
            0
        }
        val netType = readCellularNetworkType(tm)
        _telemetry.value = _telemetry.value.copy(
            networkType = netType,
            signalBars = bars,
        )
    }

    private fun readCellularNetworkType(tm: TelephonyManager?): String {
        if (tm == null) return "Unknown"
        val hasPhonePerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhonePerm) return "Mobile"
        val rawType = runCatching { tm.dataNetworkType }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        return mapNetworkType(rawType)
    }

    private fun buildConnectivityPacket(state: DeviceTelemetry): NetworkPacket {
        return NetworkPacket.connectivityReport(
            mapOf("0" to (state.networkType to state.signalBars)),
        )
    }

    companion object {
        fun mapNetworkType(telephonyType: Int): String = when (telephonyType) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            -> "HSPA"
            TelephonyManager.NETWORK_TYPE_UMTS,
            TelephonyManager.NETWORK_TYPE_EVDO_0,
            TelephonyManager.NETWORK_TYPE_EVDO_A,
            TelephonyManager.NETWORK_TYPE_EVDO_B,
            -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_GSM,
            -> "GSM"
            else -> "Unknown"
        }
    }
}
