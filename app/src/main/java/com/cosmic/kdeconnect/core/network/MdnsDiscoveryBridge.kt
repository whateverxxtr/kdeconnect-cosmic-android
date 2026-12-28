package com.cosmic.kdeconnect.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android NsdManager üzerinden KDE Connect `_kdeconnect._udp.` mDNS duyurusu ve PC keşfi.
 * CachyOS/COSMIC masaüstü uygulamasındaki `src/mdns.rs` ile birebir aynı servis tipi ve
 * TXT kayıtlarını (`id`, `name`, `type`, `protocol`) kullanır.
 */
class MdnsDiscoveryBridge(
    context: Context,
    private val localDeviceId: String,
    private val deviceNameProvider: () -> String,
    private val localTcpPortProvider: () -> Int,
    private val onDiscovered: (DiscoveredDevice) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val nsdManager: NsdManager? =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val started = AtomicBoolean(false)
    private var resolveExecutor: ExecutorService? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val activeInfoCallbacks = ConcurrentHashMap<String, Any>()

    fun start() {
        val manager = nsdManager ?: return
        if (!started.compareAndSet(false, true)) return
        resolveExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "cosmic-mdns-resolve").apply { isDaemon = true }
        }
        registerSelf(manager)
        startDiscovery(manager)
    }

    fun restartDiscovery() {
        val manager = nsdManager ?: return
        if (!started.get()) return
        stopDiscoveryOnly(manager)
        startDiscovery(manager)
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        val manager = nsdManager
        if (manager != null) {
            stopDiscoveryOnly(manager)
            registrationListener?.let { listener ->
                runCatching { manager.unregisterService(listener) }
            }
            registrationListener = null
        }
        resolveExecutor?.shutdownNow()
        resolveExecutor = null
    }

    private fun registerSelf(manager: NsdManager) {
        val info = NsdServiceInfo().apply {
            serviceName = localDeviceId
            serviceType = SERVICE_TYPE
            port = localTcpPortProvider()
            setAttribute("id", localDeviceId)
            setAttribute("name", NetworkPacket.sanitizeDeviceName(deviceNameProvider()))
            setAttribute("type", "phone")
            setAttribute("protocol", NetworkPacket.PROTOCOL_VERSION.toString())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                onLog("mDNS duyurusu aktif (${serviceInfo.serviceName} · $SERVICE_TYPE)")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                onLog("mDNS kaydı başarısız (kod: $errorCode)")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            onLog("mDNS başlatılamadı: ${err.message}")
        }
    }

    private fun startDiscovery(manager: NsdManager) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName.orEmpty()
                if (name.isBlank() || name == localDeviceId) return
                resolvePeer(manager, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val key = serviceInfo.serviceName.orEmpty()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unregisterApi34Callback(manager, key)
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                onLog("mDNS tarama başlatılamadı (kod: $errorCode)")
                runCatching { manager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { manager.stopServiceDiscovery(this) }
            }
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { err ->
            onLog("mDNS dinleyici hatası: ${err.message}")
        }
    }

    private fun stopDiscoveryOnly(manager: NsdManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activeInfoCallbacks.keys.toList().forEach { key ->
                unregisterApi34Callback(manager, key)
            }
        } else {
            activeInfoCallbacks.clear()
        }
        discoveryListener?.let { listener ->
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
    }

    private fun resolvePeer(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resolveApi34(manager, serviceInfo)
        } else {
            resolveLegacy(manager, serviceInfo)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun resolveApi34(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        val key = serviceInfo.serviceName.orEmpty()
        val executor = resolveExecutor ?: return
        unregisterApi34Callback(manager, key)

        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                activeInfoCallbacks.remove(key)
            }

            override fun onServiceUpdated(updated: NsdServiceInfo) {
                val addr = pickBestAddress(updated.hostAddresses) ?: return
                handleResolvedService(updated, addr)
            }

            override fun onServiceLost() {
                activeInfoCallbacks.remove(key)
            }

            override fun onServiceInfoCallbackUnregistered() {
                activeInfoCallbacks.remove(key)
            }
        }
        activeInfoCallbacks[key] = callback
        runCatching {
            manager.registerServiceInfoCallback(serviceInfo, executor, callback)
        }.onFailure {
            activeInfoCallbacks.remove(key)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregisterApi34Callback(manager: NsdManager, key: String) {
        val cb = activeInfoCallbacks.remove(key) as? NsdManager.ServiceInfoCallback ?: return
        runCatching { manager.unregisterServiceInfoCallback(cb) }
    }

    @Suppress("DEPRECATION")
    private fun resolveLegacy(manager: NsdManager, serviceInfo: NsdServiceInfo) {
        runCatching {
            manager.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val addr = resolved.host ?: return
                        handleResolvedService(resolved, addr)
                    }
                },
            )
        }
    }

    private fun handleResolvedService(info: NsdServiceInfo, addr: InetAddress) {
        if (addr.isLoopbackAddress) return
        val host = addr.hostAddress ?: return
        val attrs = info.attributes.orEmpty()
        fun attr(key: String): String? =
            attrs[key]?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }

        val deviceId = attr("id") ?: info.serviceName?.trim().orEmpty()
        if (deviceId.isBlank() || deviceId == localDeviceId) return

        val deviceName = attr("name") ?: deviceId
        val deviceType = attr("type") ?: "desktop"
        val proto = attr("protocol")?.toIntOrNull() ?: NetworkPacket.PROTOCOL_VERSION
        val port = info.port.takeIf { it in 1..65535 } ?: NetworkPacket.DEFAULT_PORT

        onDiscovered(
            DiscoveredDevice(
                deviceId = deviceId,
                deviceName = deviceName,
                deviceType = deviceType,
                protocolVersion = proto,
                host = host,
                tcpPort = port,
            ),
        )
    }

    private fun pickBestAddress(addresses: List<InetAddress>): InetAddress? {
        return addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?: addresses.firstOrNull { !it.isLoopbackAddress }
    }

    companion object {
        const val SERVICE_TYPE = "_kdeconnect._udp."
    }
}
