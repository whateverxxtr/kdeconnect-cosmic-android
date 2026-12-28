package com.cosmic.kdeconnect.core.plugins

import android.content.Context
import android.net.Uri
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.core.sftp.CosmicSftpServer
import com.cosmic.kdeconnect.core.sftp.SafDocumentVirtualNode
import com.cosmic.kdeconnect.core.sftp.SftpFolderStore
import com.cosmic.kdeconnect.core.sftp.SftpSharedFolder
import com.cosmic.kdeconnect.core.sftp.VirtualFsNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.Inet4Address
import java.net.NetworkInterface

data class SftpUiState(
    val running: Boolean = false,
    val port: Int = 0,
    val localIp: String = "",
    val folders: List<SftpSharedFolder> = emptyList(),
    val lastError: String? = null,
)

/**
 * Kablosuz Dosya Paylaşımı eklentisi (`kdeconnect.sftp.request` -> `kdeconnect.sftp`).
 * SAF ile seçilen klasörleri dahili SFTP sunucusu üzerinden CachyOS / COSMIC `sshfs`'e sunar.
 */
class SftpPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext
    val folderStore = SftpFolderStore(appContext)

    private val sftpServer = CosmicSftpServer(
        rootsProvider = { buildActiveRoots() },
    )

    private val _uiState = MutableStateFlow(
        SftpUiState(folders = folderStore.listFolders()),
    )
    val uiState: StateFlow<SftpUiState> = _uiState.asStateFlow()

    fun addFolder(treeUri: Uri): SftpSharedFolder? {
        val added = folderStore.addTreeUri(treeUri)
        refreshUiState()
        if (added != null) {
            engine.logExternal("SFTP klasörü eklendi: ${added.displayName} (${added.virtualPath})")
        }
        return added
    }

    fun removeFolder(id: String) {
        folderStore.removeFolder(id)
        if (folderStore.listFolders().isEmpty() && sftpServer.isRunning) {
            sftpServer.stop()
        }
        refreshUiState()
    }

    fun startServerManual(): Boolean {
        if (folderStore.listFolders().isEmpty()) {
            _uiState.value = _uiState.value.copy(
                lastError = "Önce '+ Klasör Ekle' ile en az bir klasör seç.",
            )
            return false
        }
        val res = sftpServer.start()
        refreshUiState(error = res.exceptionOrNull()?.message)
        return res.isSuccess
    }

    fun stopServer() {
        sftpServer.stop()
        refreshUiState()
    }

    suspend fun handlePacket(
        device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ): Boolean {
        if (packet.type != "kdeconnect.sftp.request") return false
        val folders = folderStore.listFolders()
        if (folders.isEmpty()) {
            reply(
                NetworkPacket(
                    type = "kdeconnect.sftp",
                    body = buildJsonObject {
                        put(
                            "errorMessage",
                            "Telefonda paylaşılan klasör yok. KDE Connect COSMIC > Paylaşım > Kablosuz SFTP bölümünden '+ Klasör Ekle' ile DCIM veya Download klasörünü ekleyin.",
                        )
                    },
                ),
            )
            engine.logExternal("${device.deviceName} SFTP istedi ancak paylaşılan klasör seçilmemiş.")
            return true
        }

        val startRes = sftpServer.start()
        if (startRes.isFailure) {
            val msg = startRes.exceptionOrNull()?.message ?: "SFTP sunucusu başlatılamadı"
            reply(
                NetworkPacket(
                    type = "kdeconnect.sftp",
                    body = buildJsonObject { put("errorMessage", msg) },
                ),
            )
            refreshUiState(error = msg)
            return true
        }

        val activePort = sftpServer.port
        val localIp = pickLocalIpForPeer(preferTailscale = device.isTailscale)
        refreshUiState(ipOverride = localIp)

        val response = NetworkPacket(
            type = "kdeconnect.sftp",
            body = buildJsonObject {
                if (localIp.isNotBlank()) put("ip", localIp)
                put("port", activePort)
                put("user", sftpServer.username)
                put("password", sftpServer.password)
                put("path", "/")
                put(
                    "multiPaths",
                    buildJsonArray { folders.forEach { add(JsonPrimitive(it.virtualPath)) } },
                )
                put(
                    "pathNames",
                    buildJsonArray { folders.forEach { add(JsonPrimitive(it.displayName)) } },
                )
            },
        )
        reply(response)
        engine.logExternal("SFTP oturumu hazır (${device.deviceName} · $localIp:$activePort · ${folders.size} klasör).")
        return true
    }

    private fun buildActiveRoots(): Map<String, VirtualFsNode> {
        val map = LinkedHashMap<String, VirtualFsNode>()
        for (folder in folderStore.listFolders()) {
            val node = SafDocumentVirtualNode.fromTreeUri(appContext, folder.treeUri, folder.mountName)
            if (node != null) {
                map[folder.mountName] = node
            }
        }
        return map
    }

    private fun refreshUiState(error: String? = null, ipOverride: String? = null) {
        val ip = ipOverride ?: pickLocalIpForPeer(preferTailscale = false)
        _uiState.value = SftpUiState(
            running = sftpServer.isRunning,
            port = sftpServer.port,
            localIp = ip,
            folders = folderStore.listFolders(),
            lastError = error,
        )
    }

    private fun pickLocalIpForPeer(preferTailscale: Boolean): String {
        val all = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { all.add(it) }
                    }
                }
            }
        }
        if (preferTailscale) {
            all.firstOrNull { it.startsWith("100.") }?.let { return it }
        }
        return all.firstOrNull { !it.startsWith("100.") }
            ?: all.firstOrNull()
            ?: ""
    }
}
