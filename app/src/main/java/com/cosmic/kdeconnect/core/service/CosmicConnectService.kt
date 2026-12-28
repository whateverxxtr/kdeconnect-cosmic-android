package com.cosmic.kdeconnect.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cosmic.kdeconnect.MainActivity
import com.cosmic.kdeconnect.R
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.network.MdnsDiscoveryBridge
import com.cosmic.kdeconnect.core.network.NetworkSnapshot
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Uygulama çapında tek `CosmicNetworkEngine` örneğini ve canlı durum akışını yönetir.
 * UI ve eklentiler servis yeniden başlasa bile bu köprü üzerinden motorla konuşur.
 */
object CosmicEngineHolder {
    private val lock = Any()

    @Volatile
    private var engineInstance: CosmicNetworkEngine? = null

    @Volatile
    private var pluginHubInstance: com.cosmic.kdeconnect.core.plugins.CosmicPluginHub? = null

    private val _snapshot = MutableStateFlow(NetworkSnapshot())
    val snapshot: StateFlow<NetworkSnapshot> = _snapshot.asStateFlow()

    private val relayScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var relayJob: Job? = null

    fun getOrCreate(context: Context): CosmicNetworkEngine {
        engineInstance?.let { return it }
        synchronized(lock) {
            engineInstance?.let { return it }
            val stateDir = File(context.applicationContext.filesDir, "cosmic_kdeconnect")
            val engine = CosmicNetworkEngine(
                stateDir = stateDir,
                deviceNameProvider = { resolveLocalDeviceName(context.applicationContext) },
                enableUdpDiscovery = true,
            )
            engineInstance = engine
            relayJob?.cancel()
            relayJob = relayScope.launch {
                engine.snapshot.collect { snap ->
                    _snapshot.value = snap
                }
            }
            return engine
        }
    }

    fun getOrCreatePluginHub(context: Context): com.cosmic.kdeconnect.core.plugins.CosmicPluginHub {
        pluginHubInstance?.let { return it }
        synchronized(lock) {
            pluginHubInstance?.let { return it }
            val hub = com.cosmic.kdeconnect.core.plugins.CosmicPluginHub(
                context = context.applicationContext,
                engine = getOrCreate(context.applicationContext),
            )
            pluginHubInstance = hub
            return hub
        }
    }

    fun currentOrNull(): CosmicNetworkEngine? = engineInstance

    fun resolveLocalDeviceName(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val custom = prefs.getString(KEY_DEVICE_NAME, null)?.trim()
        if (!custom.isNullOrEmpty()) {
            return NetworkPacket.sanitizeDeviceName(custom)
        }
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val combined = when {
            model.isBlank() -> "Android COSMIC"
            manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true) ->
                "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            else -> model
        }
        return NetworkPacket.sanitizeDeviceName(combined)
    }

    fun setLocalDeviceName(context: Context, name: String) {
        val clean = NetworkPacket.sanitizeDeviceName(name)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEVICE_NAME, clean)
            .apply()
    }

    private const val PREFS_NAME = "cosmic_connect_prefs"
    private const val KEY_DEVICE_NAME = "device_name"
}

/**
 * Samsung One UI / Android 14-15 uyumlu kalıcı ForegroundService.
 * Wi-Fi MulticastLock, UDP 1716, mDNS `_kdeconnect._udp.` ve TCP mTLS sunucusunu arka planda canlı tutar.
 */
class CosmicConnectService : Service() {
    private var multicastLock: WifiManager.MulticastLock? = null
    private var mdnsBridge: MdnsDiscoveryBridge? = null
    private var serviceScope: CoroutineScope? = null
    private var notifJob: Job? = null
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireMulticastLock()

        val engine = CosmicEngineHolder.getOrCreate(applicationContext)
        val pluginHub = CosmicEngineHolder.getOrCreatePluginHub(applicationContext)
        startForegroundSafely(buildStatusNotification(engine.snapshot.value))

        engine.start()
        pluginHub.start()

        val mdns = MdnsDiscoveryBridge(
            context = applicationContext,
            localDeviceId = engine.identity.deviceId,
            deviceNameProvider = { CosmicEngineHolder.resolveLocalDeviceName(applicationContext) },
            localTcpPortProvider = { engine.localTcpPort },
            onDiscovered = { dev -> engine.onDeviceDiscovered(dev) },
            onLog = { msg -> engine.logExternal(msg) },
        )
        mdns.start()
        mdnsBridge = mdns
        registerNetworkWatcher(engine)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        serviceScope = scope
        notifJob = scope.launch {
            engine.snapshot.collect { snap ->
                updateNotification(snap)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = CosmicEngineHolder.getOrCreate(applicationContext)
        val pluginHub = CosmicEngineHolder.getOrCreatePluginHub(applicationContext)
        if (!engine.snapshot.value.isRunning) {
            engine.start()
        }
        pluginHub.start()
        when (intent?.action) {
            ACTION_SCAN -> {
                mdnsBridge?.restartDiscovery()
                engine.scanNetwork()
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterNetworkWatcher()
        notifJob?.cancel()
        serviceScope?.cancel()
        serviceScope = null
        mdnsBridge?.stop()
        mdnsBridge = null
        CosmicEngineHolder.getOrCreatePluginHub(applicationContext).stop()
        CosmicEngineHolder.currentOrNull()?.stop()
        releaseMulticastLock()
        super.onDestroy()
    }

    private fun registerNetworkWatcher(engine: CosmicNetworkEngine) {
        val cm = applicationContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val req = android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_VPN)
            .build()
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                mdnsBridge?.restartDiscovery()
                engine.scanNetwork()
            }
        }
        runCatching {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkWatcher() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = applicationContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun startForegroundSafely(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun updateNotification(snapshot: NetworkSnapshot) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildStatusNotification(snapshot))
    }

    private fun buildStatusNotification(snapshot: NetworkSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val scanIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CosmicConnectService::class.java).apply { action = ACTION_SCAN },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val pairedConnected = snapshot.connectedDevices.filter { it.paired }
        val title = when {
            pairedConnected.size == 1 -> "Bağlı: ${pairedConnected.first().deviceName}"
            pairedConnected.size > 1 -> "${pairedConnected.size} PC bağlı"
            snapshot.pendingPairRequests.isNotEmpty() ->
                "Eşleştirme isteği: ${snapshot.pendingPairRequests.first().deviceName}"
            snapshot.connectedDevices.isNotEmpty() ->
                "Eşleştirme bekleniyor: ${snapshot.connectedDevices.first().deviceName}"
            else -> "KDE Connect COSMIC aktif"
        }

        val subtitle = when {
            pairedConnected.isNotEmpty() ->
                "TLS v8 şifreli · TCP:${snapshot.localTcpPort}"
            snapshot.discoveredDevices.isNotEmpty() ->
                "${snapshot.discoveredDevices.size} cihaz ağda bulundu · TCP:${snapshot.localTcpPort}"
            else ->
                "CachyOS / COSMIC PC bekleniyor · Port ${snapshot.localTcpPort}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_kdeconnect)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Ağı Tara", scanIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "KDE Connect COSMIC Arka Plan Bağlantısı",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "PC ile kesintisiz şifreli bağlantıyı ve yerel ağ keşfini canlı tutar."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun acquireMulticastLock() {
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        runCatching {
            val lock = wifi.createMulticastLock("cosmic_kdeconnect_mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            multicastLock?.let { if (it.isHeld) it.release() }
        }
        multicastLock = null
    }

    companion object {
        const val CHANNEL_ID = "cosmic_connect_persistent"
        const val NOTIFICATION_ID = 1716
        const val ACTION_START = "com.cosmic.kdeconnect.ACTION_START"
        const val ACTION_SCAN = "com.cosmic.kdeconnect.ACTION_SCAN"
        const val ACTION_STOP = "com.cosmic.kdeconnect.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, CosmicConnectService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun triggerScan(context: Context) {
            val intent = Intent(context, CosmicConnectService::class.java).apply {
                action = ACTION_SCAN
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                CosmicEngineHolder.currentOrNull()?.scanNetwork()
            }
        }
    }
}
