package com.cosmic.kdeconnect

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cosmic.kdeconnect.core.prefs.CosmicPrefsStore
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.core.service.CosmicConnectService
import com.cosmic.kdeconnect.core.service.CosmicEngineHolder
import com.cosmic.kdeconnect.ui.CosmicAppShell
import com.cosmic.kdeconnect.ui.theme.CosmicConnectTheme
import com.cosmic.kdeconnect.ui.theme.CosmicThemeMode

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            CosmicConnectService.start(applicationContext)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appCtx = applicationContext
        CosmicEngineHolder.getOrCreate(appCtx)
        val pluginHub = CosmicEngineHolder.getOrCreatePluginHub(appCtx)
        CosmicConnectService.start(appCtx)
        requestNotificationPermissionIfNeeded()

        setContent {
            var themeMode by remember { mutableStateOf(CosmicPrefsStore.loadThemeMode(appCtx)) }
            var accentPreset by remember { mutableStateOf(CosmicPrefsStore.loadAccentPreset(appCtx)) }
            val snapshot by CosmicEngineHolder.snapshot.collectAsStateWithLifecycle()
            val telemetry by pluginHub.batteryAndSignal.telemetry.collectAsStateWithLifecycle()
            val clipboardState by pluginHub.clipboard.state.collectAsStateWithLifecycle()
            val transfers by pluginHub.share.transfers.collectAsStateWithLifecycle()
            val notifFilterState by pluginHub.notificationFilter.state.collectAsStateWithLifecycle()
            val lockedByDevice by pluginHub.lock.lockedByDevice.collectAsStateWithLifecycle()
            val mprisByDevice by pluginHub.mpris.stateByDevice.collectAsStateWithLifecycle()
            val sinksByDevice by pluginHub.systemVolume.sinksByDevice.collectAsStateWithLifecycle()
            val commandsByDevice by pluginHub.runCommand.stateByDevice.collectAsStateWithLifecycle()
            val sftpState by pluginHub.sftp.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                CosmicThemeMode.SYSTEM -> systemDark
                CosmicThemeMode.DARK, CosmicThemeMode.AMOLED -> true
                CosmicThemeMode.LIGHT -> false
            }

            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            CosmicConnectTheme(mode = themeMode, accent = accentPreset) {
                CosmicAppShell(
                    snapshot = snapshot,
                    telemetry = telemetry,
                    clipboardState = clipboardState,
                    transfers = transfers,
                    notifFilterState = notifFilterState,
                    lockedByDevice = lockedByDevice,
                    mprisByDevice = mprisByDevice,
                    sinksByDevice = sinksByDevice,
                    commandsByDevice = commandsByDevice,
                    sftpState = sftpState,
                    themeMode = themeMode,
                    accentPreset = accentPreset,
                    onThemeModeChange = { next ->
                        themeMode = next
                        CosmicPrefsStore.saveThemeMode(appCtx, next)
                    },
                    onAccentPresetChange = { next ->
                        accentPreset = next
                        CosmicPrefsStore.saveAccentPreset(appCtx, next)
                    },
                    onScanNetwork = { CosmicConnectService.triggerScan(appCtx) },
                    onAddManualHost = { address, autoPair ->
                        CosmicEngineHolder.getOrCreate(appCtx)
                            .addManualHostAndConnect(address, autoPair = autoPair)
                    },
                    onRemoveManualHost = { address ->
                        CosmicEngineHolder.getOrCreate(appCtx).removeManualHost(address)
                    },
                    onConnectDirect = { host, port, autoPair ->
                        CosmicEngineHolder.getOrCreate(appCtx)
                            .connectDirect(host = host, port = port, autoPairIfUntrusted = autoPair)
                    },
                    onRequestPair = { deviceId ->
                        CosmicEngineHolder.getOrCreate(appCtx).requestPair(deviceId)
                    },
                    onAcceptPair = { deviceId ->
                        CosmicEngineHolder.getOrCreate(appCtx).acceptPair(deviceId)
                    },
                    onRejectOrUnpair = { deviceId ->
                        CosmicEngineHolder.getOrCreate(appCtx).rejectOrUnpair(deviceId)
                    },
                    onDisconnect = { deviceId ->
                        CosmicEngineHolder.getOrCreate(appCtx).disconnect(deviceId)
                    },
                    onSendPing = { deviceId ->
                        CosmicEngineHolder.getOrCreate(appCtx)
                            .sendPacketAsync(deviceId, NetworkPacket.ping())
                    },
                    onUpdateDeviceName = { newName ->
                        CosmicEngineHolder.setLocalDeviceName(appCtx, newName)
                        CosmicEngineHolder.getOrCreate(appCtx).refreshIdentity()
                        CosmicConnectService.triggerScan(appCtx)
                    },
                    onToggleClipboardAutoSync = { enabled ->
                        pluginHub.clipboard.setAutoSyncEnabled(enabled)
                    },
                    onPushClipboard = { pluginHub.clipboard.pushCurrentClipboardToPeers() },
                    onPushClipboardText = { text -> pluginHub.clipboard.pushCustomTextToPeers(text) },
                    onSendFiles = { deviceId, uris -> pluginHub.share.sendFiles(deviceId, uris) },
                    onSendUrlOrText = { deviceId, raw ->
                        val trimmed = raw.trim()
                        if (
                            trimmed.startsWith("http://", ignoreCase = true) ||
                            trimmed.startsWith("https://", ignoreCase = true)
                        ) {
                            pluginHub.share.sendUrl(deviceId, trimmed)
                        } else {
                            pluginHub.share.sendText(deviceId, trimmed)
                        }
                    },
                    onCancelTransfer = { id -> pluginHub.share.cancelTransfer(id) },
                    onClearFinishedTransfers = { pluginHub.share.clearFinishedTransfers() },
                    onSetNotifMasterEnabled = { enabled ->
                        pluginHub.notificationFilter.setMasterEnabled(enabled)
                    },
                    onSetNotifPackageBlocked = { pkg, blocked ->
                        pluginHub.notificationFilter.setPackageBlocked(pkg, blocked)
                    },
                    onPermissionsChanged = { pluginHub.refreshRuntimeObservers() },
                    onSendRemotePacket = { deviceId, packet ->
                        CosmicEngineHolder.getOrCreate(appCtx).sendPacketAsync(deviceId, packet)
                    },
                    onSetPcLocked = { deviceId, locked ->
                        pluginHub.lock.setLocked(deviceId, locked)
                    },
                    onRefreshMediaAndVolume = { deviceId ->
                        pluginHub.mpris.refreshPlayers(deviceId)
                        pluginHub.systemVolume.refreshSinks(deviceId)
                    },
                    onSelectMprisPlayer = { deviceId, player ->
                        pluginHub.mpris.selectPlayer(deviceId, player)
                    },
                    onMediaAction = { deviceId, player, action ->
                        pluginHub.mpris.sendAction(deviceId, player, action)
                    },
                    onMediaVolume = { deviceId, player, pct ->
                        pluginHub.mpris.setPlayerVolume(deviceId, player, pct)
                    },
                    onMediaSeekDelta = { deviceId, player, deltaSec ->
                        pluginHub.mpris.seekBySeconds(deviceId, player, deltaSec)
                    },
                    onSinkVolume = { deviceId, sink, pct ->
                        pluginHub.systemVolume.setSinkVolumePercent(deviceId, sink, pct)
                    },
                    onSinkMuted = { deviceId, sink, muted ->
                        pluginHub.systemVolume.setSinkMuted(deviceId, sink, muted)
                    },
                    onSinkSetDefault = { deviceId, sink ->
                        pluginHub.systemVolume.setDefaultSink(deviceId, sink)
                    },
                    onRefreshCommands = { deviceId ->
                        pluginHub.runCommand.refreshCommands(deviceId)
                    },
                    onExecuteCommand = { deviceId, cmd ->
                        pluginHub.runCommand.executeCommand(deviceId, cmd)
                    },
                    onOpenPcCommandSetup = { deviceId ->
                        pluginHub.runCommand.openPcCommandSetup(deviceId)
                    },
                    onLaunchRemoteCamera = { deviceId, deviceName ->
                        pluginHub.photo.launchRemoteCamera(deviceId, deviceName, triggeredByPc = false)
                    },
                    onAddSftpFolder = { uri -> pluginHub.sftp.addFolder(uri) != null },
                    onRemoveSftpFolder = { id -> pluginHub.sftp.removeFolder(id) },
                    onStartSftpServer = { pluginHub.sftp.startServerManual() },
                    onStopSftpServer = { pluginHub.sftp.stopServer() },
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
