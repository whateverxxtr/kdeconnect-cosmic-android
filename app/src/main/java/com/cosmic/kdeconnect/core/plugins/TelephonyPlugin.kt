package com.cosmic.kdeconnect.core.plugins

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket

/**
 * Gelen/aktif/cevapsız arama olaylarını COSMIC PC'ye ileten (`kdeconnect.telephony`)
 * ve PC'den gelen sessize alma komutunu (`kdeconnect.telephony.request_mute`) uygulayan eklenti.
 */
class TelephonyPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
    private val contactsPlugin: ContactsPlugin,
) {
    private val appContext = context.applicationContext
    private var registered = false
    private var lastState: Int = TelephonyManager.CALL_STATE_IDLE
    private var activeNumber: String? = null
    private var activeContactName: String? = null

    private val phoneStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            val incomingNum = readLegacyIncomingNumber(intent)
            val newState = when (stateStr) {
                TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
                TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
                else -> TelephonyManager.CALL_STATE_IDLE
            }
            onCallStateChanged(newState, incomingNum)
        }
    }

    fun start() {
        if (registered || !hasPhoneStatePermission()) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                phoneStateReceiver,
                IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { appContext.unregisterReceiver(phoneStateReceiver) }
    }

    fun handlePacket(device: ConnectedDevice, packet: NetworkPacket): Boolean {
        if (packet.type != "kdeconnect.telephony.request_mute") return false
        muteRinger()
        engine.logExternal("${device.deviceName} gelen aramayı sessize aldı.")
        return true
    }

    private fun onCallStateChanged(newState: Int, incomingNumber: String?) {
        val number = incomingNumber?.trim()?.takeIf { it.isNotEmpty() } ?: activeNumber
        if (!number.isNullOrEmpty() && number != activeNumber) {
            activeNumber = number
            activeContactName = contactsPlugin.resolveContactNameByNumber(number)
        }

        if (newState == lastState) return
        val prevState = lastState
        lastState = newState

        when (newState) {
            TelephonyManager.CALL_STATE_RINGING -> {
                broadcastTelephony(
                    SmsAndTelephonyCodec.buildTelephonyPacket(
                        event = "ringing",
                        phoneNumber = activeNumber,
                        contactName = activeContactName,
                    ),
                )
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (prevState == TelephonyManager.CALL_STATE_RINGING) {
                    broadcastTelephony(
                        SmsAndTelephonyCodec.buildTelephonyPacket(
                            event = "ringing",
                            phoneNumber = activeNumber,
                            contactName = activeContactName,
                            isCancel = true,
                        ),
                    )
                }
                broadcastTelephony(
                    SmsAndTelephonyCodec.buildTelephonyPacket(
                        event = "talking",
                        phoneNumber = activeNumber,
                        contactName = activeContactName,
                    ),
                )
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (prevState == TelephonyManager.CALL_STATE_RINGING) {
                    broadcastTelephony(
                        SmsAndTelephonyCodec.buildTelephonyPacket(
                            event = "ringing",
                            phoneNumber = activeNumber,
                            contactName = activeContactName,
                            isCancel = true,
                        ),
                    )
                    broadcastTelephony(
                        SmsAndTelephonyCodec.buildTelephonyPacket(
                            event = "missedCall",
                            phoneNumber = activeNumber,
                            contactName = activeContactName,
                        ),
                    )
                } else if (prevState == TelephonyManager.CALL_STATE_OFFHOOK) {
                    broadcastTelephony(
                        SmsAndTelephonyCodec.buildTelephonyPacket(
                            event = "talking",
                            phoneNumber = activeNumber,
                            contactName = activeContactName,
                            isCancel = true,
                        ),
                    )
                }
                activeNumber = null
                activeContactName = null
            }
        }
    }

    private fun broadcastTelephony(packet: NetworkPacket) {
        engine.snapshot.value.connectedDevices
            .filter { it.paired }
            .forEach { peer -> engine.sendPacketAsync(peer.deviceId, packet) }
    }

    private fun muteRinger() {
        val am = appContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
        }
    }

    private fun hasPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun readLegacyIncomingNumber(intent: Intent): String? =
        intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
}
