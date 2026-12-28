package com.cosmic.kdeconnect.core.plugins

import android.content.Context
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.PacketListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tüm KDE Connect eklentilerini (Pil/Sinyal, Ping/Telefonumu Bul, Pano, Paylaşım,
 * Bildirimler, Rehber, SMS/MMS, Çağrı, Kilit, MPRIS Medya, PC Ses Mikseri, Komutlar ve Uzaktan Fotoğraf)
 * koordine eden merkezi eklenti merkezi.
 */
class CosmicPluginHub(
    context: Context,
    val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext

    val notificationFilter = NotificationFilterStore(appContext)
    val batteryAndSignal = BatteryAndSignalPlugin(appContext, engine)
    val pingAndFindMyPhone = PingAndFindMyPhonePlugin(appContext)
    val clipboard = ClipboardPlugin(appContext, engine)
    val share = SharePlugin(appContext, engine, clipboard)
    val contacts = ContactsPlugin(appContext, engine)
    val sms = SmsPlugin(appContext, engine)
    val telephony = TelephonyPlugin(appContext, engine, contacts)
    val lock = LockPlugin(engine)
    val mpris = MprisPlugin(appContext, engine)
    val systemVolume = SystemVolumePlugin(engine)
    val runCommand = RunCommandPlugin(engine)
    val photo = PhotoPlugin(appContext, engine)
    val sftp = SftpPlugin(appContext, engine)

    private val started = AtomicBoolean(false)
    private var scope: CoroutineScope? = null
    private var peerWatchJob: Job? = null
    private val announcedPeers = mutableSetOf<String>()

    private val packetListener = PacketListener { device, packet, reply ->
        if (batteryAndSignal.handlePacket(device, packet, reply)) return@PacketListener
        if (pingAndFindMyPhone.handlePacket(device, packet)) return@PacketListener
        if (clipboard.handlePacket(device, packet)) return@PacketListener
        if (share.handlePacket(device, packet)) return@PacketListener
        if (CosmicNotificationListenerService.handleIncomingPacket(device, packet)) return@PacketListener
        if (contacts.handlePacket(device, packet, reply)) return@PacketListener
        if (sms.handlePacket(device, packet, reply)) return@PacketListener
        if (telephony.handlePacket(device, packet)) return@PacketListener
        if (lock.handlePacket(device, packet)) return@PacketListener
        if (mpris.handlePacket(device, packet, reply)) return@PacketListener
        if (systemVolume.handlePacket(device, packet)) return@PacketListener
        if (runCommand.handlePacket(device, packet)) return@PacketListener
        if (photo.handlePacket(device, packet)) return@PacketListener
        sftp.handlePacket(device, packet, reply)
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        engine.addPacketListener(packetListener)
        batteryAndSignal.start()
        clipboard.start()
        sms.start()
        telephony.start()

        val hubScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = hubScope
        peerWatchJob = hubScope.launch {
            engine.snapshot.collect { snap ->
                val pairedIds = snap.connectedDevices
                    .filter { it.paired }
                    .map { it.deviceId }
                    .toSet()

                synchronized(announcedPeers) {
                    announcedPeers.retainAll(pairedIds)
                    for (id in pairedIds) {
                        if (announcedPeers.add(id)) {
                            batteryAndSignal.sendInitialState(id)
                            clipboard.sendInitialClipboard(id)
                            CosmicNotificationListenerService.pushActiveToPeer(id)
                            lock.requestLockStatus(id)
                            mpris.refreshPlayers(id)
                            systemVolume.refreshSinks(id)
                            runCommand.refreshCommands(id)
                        }
                    }
                }
            }
        }
    }

    fun refreshRuntimeObservers() {
        sms.start()
        telephony.start()
        batteryAndSignal.refreshSignalToAllPeers()
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        peerWatchJob?.cancel()
        peerWatchJob = null
        scope?.cancel()
        scope = null
        engine.removePacketListener(packetListener)
        batteryAndSignal.stop()
        clipboard.stop()
        share.stop()
        sms.stop()
        telephony.stop()
        photo.stop()
        sftp.stopServer()
    }
}
