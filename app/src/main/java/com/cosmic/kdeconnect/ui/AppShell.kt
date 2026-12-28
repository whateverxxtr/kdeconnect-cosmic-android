package com.cosmic.kdeconnect.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cosmic.kdeconnect.R
import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.network.NetworkSnapshot
import com.cosmic.kdeconnect.core.network.PairingRequest
import com.cosmic.kdeconnect.core.permissions.DevicePermissionsChecker
import com.cosmic.kdeconnect.core.permissions.PermissionAudit
import com.cosmic.kdeconnect.core.plugins.ClipboardSyncState
import com.cosmic.kdeconnect.core.plugins.DeviceTelemetry
import com.cosmic.kdeconnect.core.plugins.NotificationFilterState
import com.cosmic.kdeconnect.core.plugins.PcAudioSink
import com.cosmic.kdeconnect.core.plugins.PcMprisDeviceState
import com.cosmic.kdeconnect.core.plugins.PcRemoteCommand
import com.cosmic.kdeconnect.core.plugins.PcRunCommandsState
import com.cosmic.kdeconnect.core.plugins.SftpUiState
import com.cosmic.kdeconnect.core.plugins.TransferRecord
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.core.qr.CosmicQrResult
import com.cosmic.kdeconnect.ui.components.CosmicActionTile
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.control.ControlTabScreen
import com.cosmic.kdeconnect.ui.control.MediaAndVolumeScreen
import com.cosmic.kdeconnect.ui.control.PresenterScreen
import com.cosmic.kdeconnect.ui.control.RunCommandsScreen
import com.cosmic.kdeconnect.ui.control.TouchpadScreen
import com.cosmic.kdeconnect.ui.dashboard.DeviceNameDialog
import com.cosmic.kdeconnect.ui.dashboard.HomeDashboardTab
import com.cosmic.kdeconnect.ui.dashboard.ManualHostDialog
import com.cosmic.kdeconnect.ui.dashboard.PairingVerificationDialog
import com.cosmic.kdeconnect.ui.dashboard.QrWebUrlDialog
import com.cosmic.kdeconnect.ui.permissions.PermissionWizardScreen
import com.cosmic.kdeconnect.ui.qr.QrScannerScreen
import com.cosmic.kdeconnect.ui.settings.NotificationFilterScreen
import com.cosmic.kdeconnect.ui.share.SftpStorageScreen
import com.cosmic.kdeconnect.ui.share.ShareTabScreen
import com.cosmic.kdeconnect.ui.theme.CosmicAccentPreset
import com.cosmic.kdeconnect.ui.theme.CosmicTheme
import com.cosmic.kdeconnect.ui.theme.CosmicThemeMode
import kotlinx.coroutines.launch

enum class CosmicTab(val label: String, val icon: ImageVector) {
    HOME("Cihazlar", Icons.Rounded.Devices),
    CONTROL("Kontrol", Icons.Rounded.TouchApp),
    SHARE("Paylaşım", Icons.AutoMirrored.Rounded.Send),
    SETTINGS("Ayarlar", Icons.Rounded.Settings),
}

private enum class ActiveOverlay {
    NONE,
    QR_SCANNER,
    PERMISSION_WIZARD,
    NOTIFICATION_FILTER,
    TOUCHPAD,
    PRESENTER,
    MEDIA_AND_VOLUME,
    RUN_COMMANDS,
    SFTP_STORAGE,
}

@Composable
fun CosmicAppShell(
    snapshot: NetworkSnapshot,
    telemetry: DeviceTelemetry,
    clipboardState: ClipboardSyncState,
    transfers: List<TransferRecord>,
    notifFilterState: NotificationFilterState,
    lockedByDevice: Map<String, Boolean>,
    mprisByDevice: Map<String, PcMprisDeviceState>,
    sinksByDevice: Map<String, List<PcAudioSink>>,
    commandsByDevice: Map<String, PcRunCommandsState>,
    sftpState: SftpUiState,
    themeMode: CosmicThemeMode,
    accentPreset: CosmicAccentPreset,
    onThemeModeChange: (CosmicThemeMode) -> Unit,
    onAccentPresetChange: (CosmicAccentPreset) -> Unit,
    onScanNetwork: () -> Unit,
    onAddManualHost: (address: String, autoPair: Boolean) -> Unit,
    onRemoveManualHost: (String) -> Unit,
    onConnectDirect: (host: String, port: Int, autoPair: Boolean) -> Unit,
    onRequestPair: (String) -> Unit,
    onAcceptPair: (String) -> Unit,
    onRejectOrUnpair: (String) -> Unit,
    onDisconnect: (String) -> Unit,
    onSendPing: (String) -> Unit,
    onUpdateDeviceName: (String) -> Unit,
    onToggleClipboardAutoSync: (Boolean) -> Unit,
    onPushClipboard: () -> Boolean,
    onPushClipboardText: (String) -> Boolean,
    onSendFiles: (deviceId: String, uris: List<Uri>) -> Unit,
    onSendUrlOrText: (deviceId: String, raw: String) -> Boolean,
    onCancelTransfer: (Long) -> Unit,
    onClearFinishedTransfers: () -> Unit,
    onSetNotifMasterEnabled: (Boolean) -> Unit,
    onSetNotifPackageBlocked: (packageName: String, blocked: Boolean) -> Unit,
    onPermissionsChanged: () -> Unit,
    onSendRemotePacket: (deviceId: String, packet: NetworkPacket) -> Unit,
    onSetPcLocked: (deviceId: String, locked: Boolean) -> Unit,
    onRefreshMediaAndVolume: (deviceId: String) -> Unit,
    onSelectMprisPlayer: (deviceId: String, player: String) -> Unit,
    onMediaAction: (deviceId: String, player: String, action: String) -> Unit,
    onMediaVolume: (deviceId: String, player: String, pct: Int) -> Unit,
    onMediaSeekDelta: (deviceId: String, player: String, deltaSec: Long) -> Unit,
    onSinkVolume: (deviceId: String, sink: PcAudioSink, pct: Int) -> Unit,
    onSinkMuted: (deviceId: String, sink: PcAudioSink, muted: Boolean) -> Unit,
    onSinkSetDefault: (deviceId: String, sink: PcAudioSink) -> Unit,
    onRefreshCommands: (deviceId: String) -> Unit,
    onExecuteCommand: (deviceId: String, command: PcRemoteCommand) -> Unit,
    onOpenPcCommandSetup: (deviceId: String) -> Unit,
    onLaunchRemoteCamera: (deviceId: String, deviceName: String) -> Unit,
    onAddSftpFolder: (Uri) -> Boolean,
    onRemoveSftpFolder: (String) -> Unit,
    onStartSftpServer: () -> Boolean,
    onStopSftpServer: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val p = CosmicTheme.palette

    var activeTab by remember { mutableStateOf(CosmicTab.HOME) }
    var overlay by remember { mutableStateOf(ActiveOverlay.NONE) }
    var showManualHostDialog by remember { mutableStateOf(false) }
    var showDeviceNameDialog by remember { mutableStateOf(false) }
    var pendingWebQr by remember { mutableStateOf<CosmicQrResult.WebShareUrl?>(null) }
    var inspectedPairRequest by remember { mutableStateOf<PairingRequest?>(null) }
    var dismissedPairIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var permissionAudit by remember { mutableStateOf(DevicePermissionsChecker.audit(context)) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun notify(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    val pairedConnected = snapshot.connectedDevices.filter { it.paired }
    val primaryPeer = pairedConnected.firstOrNull()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionAudit = DevicePermissionsChecker.audit(context)
                onPermissionsChanged()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(snapshot.pendingPairRequests) {
        val activeIds = snapshot.pendingPairRequests.map { it.deviceId }.toSet()
        dismissedPairIds = dismissedPairIds.intersect(activeIds)
        if (inspectedPairRequest != null && inspectedPairRequest!!.deviceId !in activeIds) {
            inspectedPairRequest = null
        }
        val fresh = snapshot.pendingPairRequests.firstOrNull { it.deviceId !in dismissedPairIds }
        if (fresh != null && inspectedPairRequest == null) {
            inspectedPairRequest = fresh
        }
    }

    BackHandler(enabled = overlay != ActiveOverlay.NONE) {
        overlay = ActiveOverlay.NONE
        permissionAudit = DevicePermissionsChecker.audit(context)
        onPermissionsChanged()
    }

    when (overlay) {
        ActiveOverlay.QR_SCANNER -> {
            QrScannerScreen(
                onClose = { overlay = ActiveOverlay.NONE },
                onManualIpRequested = {
                    overlay = ActiveOverlay.NONE
                    showManualHostDialog = true
                },
                onResult = { result ->
                    overlay = ActiveOverlay.NONE
                    when (result) {
                        is CosmicQrResult.ConnectTarget -> {
                            onAddManualHost(result.formattedAddress, true)
                            val netLabel = if (result.isTailscale) "Tailscale" else "LAN"
                            notify("QR okundu ($netLabel · ${result.formattedAddress}) — bağlanılıyor...")
                        }
                        is CosmicQrResult.WebShareUrl -> {
                            pendingWebQr = result
                        }
                        is CosmicQrResult.Unsupported -> {
                            notify("Bu QR kod COSMIC / KDE Connect adresi içermiyor")
                        }
                    }
                },
            )
            return
        }
        ActiveOverlay.PERMISSION_WIZARD -> {
            PermissionWizardScreen(
                onClose = {
                    overlay = ActiveOverlay.NONE
                    permissionAudit = DevicePermissionsChecker.audit(context)
                    onPermissionsChanged()
                },
            )
            return
        }
        ActiveOverlay.NOTIFICATION_FILTER -> {
            NotificationFilterScreen(
                filterState = notifFilterState,
                onSetMasterEnabled = onSetNotifMasterEnabled,
                onSetPackageBlocked = onSetNotifPackageBlocked,
                onClose = {
                    overlay = ActiveOverlay.NONE
                    permissionAudit = DevicePermissionsChecker.audit(context)
                },
            )
            return
        }
        ActiveOverlay.TOUCHPAD -> {
            val peer = primaryPeer
            if (peer == null) {
                overlay = ActiveOverlay.NONE
            } else {
                TouchpadScreen(
                    peerName = peer.deviceName,
                    onSendPacket = { pkt -> onSendRemotePacket(peer.deviceId, pkt) },
                    onClose = { overlay = ActiveOverlay.NONE },
                )
                return
            }
        }
        ActiveOverlay.PRESENTER -> {
            val peer = primaryPeer
            if (peer == null) {
                overlay = ActiveOverlay.NONE
            } else {
                PresenterScreen(
                    peerName = peer.deviceName,
                    onSendPacket = { pkt -> onSendRemotePacket(peer.deviceId, pkt) },
                    onClose = { overlay = ActiveOverlay.NONE },
                )
                return
            }
        }
        ActiveOverlay.MEDIA_AND_VOLUME -> {
            val peer = primaryPeer
            if (peer == null) {
                overlay = ActiveOverlay.NONE
            } else {
                MediaAndVolumeScreen(
                    peerName = peer.deviceName,
                    mprisState = mprisByDevice[peer.deviceId] ?: PcMprisDeviceState(),
                    sinks = sinksByDevice[peer.deviceId].orEmpty(),
                    onRefreshAll = { onRefreshMediaAndVolume(peer.deviceId) },
                    onSelectPlayer = { player -> onSelectMprisPlayer(peer.deviceId, player) },
                    onMediaAction = { player, act -> onMediaAction(peer.deviceId, player, act) },
                    onMediaVolume = { player, pct -> onMediaVolume(peer.deviceId, player, pct) },
                    onMediaSeekDelta = { player, delta -> onMediaSeekDelta(peer.deviceId, player, delta) },
                    onSinkVolume = { sink, pct -> onSinkVolume(peer.deviceId, sink, pct) },
                    onSinkMuted = { sink, muted -> onSinkMuted(peer.deviceId, sink, muted) },
                    onSinkSetDefault = { sink -> onSinkSetDefault(peer.deviceId, sink) },
                    onClose = { overlay = ActiveOverlay.NONE },
                )
                return
            }
        }
        ActiveOverlay.RUN_COMMANDS -> {
            val peer = primaryPeer
            if (peer == null) {
                overlay = ActiveOverlay.NONE
            } else {
                RunCommandsScreen(
                    peerName = peer.deviceName,
                    state = commandsByDevice[peer.deviceId] ?: PcRunCommandsState(),
                    onRefresh = { onRefreshCommands(peer.deviceId) },
                    onExecute = { cmd ->
                        onExecuteCommand(peer.deviceId, cmd)
                        notify("${cmd.name} çalıştırıldı")
                    },
                    onOpenPcSetup = {
                        onOpenPcCommandSetup(peer.deviceId)
                        notify("PC'de komut düzenleme penceresi açıldı")
                    },
                    onClose = { overlay = ActiveOverlay.NONE },
                )
                return
            }
        }
        ActiveOverlay.SFTP_STORAGE -> {
            SftpStorageScreen(
                state = sftpState,
                onAddFolderUri = { uri ->
                    if (onAddSftpFolder(uri)) notify("Klasör SFTP paylaşımına eklendi")
                },
                onRemoveFolder = { id ->
                    onRemoveSftpFolder(id)
                    notify("Klasör paylaşımdan kaldırıldı")
                },
                onStartServer = {
                    if (onStartSftpServer()) notify("SFTP sunucusu başlatıldı")
                },
                onStopServer = {
                    onStopSftpServer()
                    notify("SFTP sunucusu durduruldu")
                },
                onClose = { overlay = ActiveOverlay.NONE },
            )
            return
        }
        ActiveOverlay.NONE -> Unit
    }

    val topStatusText = when {
        pairedConnected.size == 1 -> "Bağlı · ${pairedConnected.first().deviceName}"
        pairedConnected.size > 1 -> "${pairedConnected.size} PC Bağlı"
        snapshot.isScanning -> "Taranıyor..."
        snapshot.isRunning -> "Aktif · :${snapshot.localTcpPort}"
        else -> "Başlatılıyor..."
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = p.bgBase,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            CosmicTopBar(
                statusText = topStatusText,
                connected = pairedConnected.isNotEmpty(),
            )
        },
        bottomBar = {
            CosmicBottomBar(
                activeTab = activeTab,
                onSelect = { activeTab = it },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (activeTab) {
                CosmicTab.HOME -> HomeDashboardTab(
                    snapshot = snapshot,
                    telemetry = telemetry,
                    permissionAudit = permissionAudit,
                    onScanNetwork = {
                        onScanNetwork()
                        notify("UDP 1716 + mDNS + kayıtlı hedefler taranıyor...")
                    },
                    onOpenQrScanner = { overlay = ActiveOverlay.QR_SCANNER },
                    onOpenManualHostDialog = { showManualHostDialog = true },
                    onOpenPermissionWizard = { overlay = ActiveOverlay.PERMISSION_WIZARD },
                    onConnectDirect = { host, port ->
                        onConnectDirect(host, port, false)
                        notify("$host:$port bağlantısı deneniyor...")
                    },
                    onRemoveManualHost = { raw ->
                        onRemoveManualHost(raw)
                        notify("$raw hedef listesinden kaldırıldı")
                    },
                    onRequestPair = { id, name ->
                        onRequestPair(id)
                        notify("$name için eşleştirme isteği gönderildi")
                    },
                    onAcceptPair = { id, name ->
                        onAcceptPair(id)
                        notify("$name eşleştirildi")
                    },
                    onRejectOrUnpair = { id, name ->
                        onRejectOrUnpair(id)
                        notify("$name eşleştirmesi kaldırıldı")
                    },
                    onDisconnect = { id, name ->
                        onDisconnect(id)
                        notify("$name oturumu kapatıldı")
                    },
                    onInspectPairRequest = { req -> inspectedPairRequest = req },
                    onSendPing = { id, name ->
                        onSendPing(id)
                        notify("$name cihazına ping gönderildi")
                    },
                    onQuickPushClipboard = {
                        val ok = onPushClipboard()
                        notify(
                            if (ok) "Telefon panosu PC'ye gönderildi"
                            else "Pano boş veya eşli PC bağlı değil",
                        )
                    },
                    onOpenShareTab = { activeTab = CosmicTab.SHARE },
                    onOpenTouchpad = { overlay = ActiveOverlay.TOUCHPAD },
                    onOpenMediaAndVolume = { overlay = ActiveOverlay.MEDIA_AND_VOLUME },
                    onOpenRunCommands = { overlay = ActiveOverlay.RUN_COMMANDS },
                    onToast = ::notify,
                )
                CosmicTab.CONTROL -> ControlTabScreen(
                    primaryPeer = primaryPeer,
                    isPcLocked = primaryPeer?.let { lockedByDevice[it.deviceId] },
                    mediaPlayersCount = primaryPeer?.let { mprisByDevice[it.deviceId]?.players?.size } ?: 0,
                    audioSinksCount = primaryPeer?.let { sinksByDevice[it.deviceId]?.size } ?: 0,
                    commandsCount = primaryPeer?.let { commandsByDevice[it.deviceId]?.commands?.size } ?: 0,
                    onOpenTouchpad = { overlay = ActiveOverlay.TOUCHPAD },
                    onOpenPresenter = { overlay = ActiveOverlay.PRESENTER },
                    onOpenMediaAndVolume = { overlay = ActiveOverlay.MEDIA_AND_VOLUME },
                    onOpenRunCommands = { overlay = ActiveOverlay.RUN_COMMANDS },
                    onSetPcLocked = { locked ->
                        val peer = primaryPeer
                        if (peer != null) {
                            onSetPcLocked(peer.deviceId, locked)
                            notify(
                                if (locked) "${peer.deviceName} kilitleniyor..."
                                else "${peer.deviceName} kilidi açılıyor...",
                            )
                        }
                    },
                    onSendInputPacket = { pkt ->
                        val peer = primaryPeer
                        if (peer != null) {
                            onSendRemotePacket(peer.deviceId, pkt)
                        }
                    },
                    onToast = ::notify,
                )
                CosmicTab.SHARE -> ShareTabScreen(
                    primaryPeer = primaryPeer,
                    clipboardState = clipboardState,
                    transfers = transfers,
                    onToggleClipboardAutoSync = onToggleClipboardAutoSync,
                    onPushClipboard = {
                        val ok = onPushClipboard()
                        notify(
                            if (ok) "Telefon panosu PC'ye gönderildi"
                            else "Pano boş veya eşli PC bağlı değil",
                        )
                    },
                    onPushClipboardHistoryItem = { text ->
                        val ok = onPushClipboardText(text)
                        if (ok) notify("Seçilen pano öğesi PC'ye gönderildi")
                    },
                    onSendFiles = { uris ->
                        val peer = primaryPeer
                        if (peer != null) {
                            onSendFiles(peer.deviceId, uris)
                            notify("${uris.size} dosya ${peer.deviceName} cihazına gönderiliyor...")
                        }
                    },
                    onSendUrlOrText = { raw ->
                        val peer = primaryPeer
                        if (peer != null && onSendUrlOrText(peer.deviceId, raw)) {
                            notify("${peer.deviceName} cihazına gönderildi")
                        }
                    },
                    onCancelTransfer = onCancelTransfer,
                    onClearFinished = onClearFinishedTransfers,
                    sftpFoldersCount = sftpState.folders.size,
                    onOpenRemoteCamera = {
                        val peer = primaryPeer
                        if (peer != null) {
                            onLaunchRemoteCamera(peer.deviceId, peer.deviceName)
                        }
                    },
                    onOpenSftpStorage = { overlay = ActiveOverlay.SFTP_STORAGE },
                    onToast = ::notify,
                )
                CosmicTab.SETTINGS -> SettingsOverviewTab(
                    snapshot = snapshot,
                    permissionAudit = permissionAudit,
                    notifFilterState = notifFilterState,
                    sftpState = sftpState,
                    themeMode = themeMode,
                    accentPreset = accentPreset,
                    onThemeModeChange = onThemeModeChange,
                    onAccentPresetChange = onAccentPresetChange,
                    onEditDeviceName = { showDeviceNameDialog = true },
                    onOpenPermissionWizard = { overlay = ActiveOverlay.PERMISSION_WIZARD },
                    onOpenNotificationFilter = { overlay = ActiveOverlay.NOTIFICATION_FILTER },
                    onOpenSftpStorage = { overlay = ActiveOverlay.SFTP_STORAGE },
                )
            }
        }
    }

    if (showManualHostDialog) {
        ManualHostDialog(
            onDismiss = { showManualHostDialog = false },
            onConnect = { address, autoPair ->
                showManualHostDialog = false
                onAddManualHost(address, autoPair)
                notify("$address kaydedildi ve bağlantı başlatıldı")
            },
        )
    }

    inspectedPairRequest?.let { req ->
        PairingVerificationDialog(
            request = req,
            onAccept = {
                inspectedPairRequest = null
                onAcceptPair(req.deviceId)
                notify("${req.deviceName} ile mTLS eşleştirme tamamlandı")
            },
            onReject = {
                inspectedPairRequest = null
                onRejectOrUnpair(req.deviceId)
                notify("${req.deviceName} eşleştirme isteği reddedildi")
            },
            onDismiss = {
                dismissedPairIds = dismissedPairIds + req.deviceId
                inspectedPairRequest = null
            },
        )
    }

    pendingWebQr?.let { webQr ->
        QrWebUrlDialog(
            result = webQr,
            onOpenInBrowser = {
                pendingWebQr = null
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(webQr.url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure {
                    notify("Bağlantı açılamadı")
                }
            },
            onConnectKde = {
                pendingWebQr = null
                onAddManualHost(webQr.host, true)
                notify("${webQr.host} ile KDE Connect bağlantısı başlatıldı")
            },
            onDismiss = { pendingWebQr = null },
        )
    }

    if (showDeviceNameDialog) {
        DeviceNameDialog(
            currentName = snapshot.localDeviceName.ifBlank { "Galaxy S22 Ultra" },
            onDismiss = { showDeviceNameDialog = false },
            onSave = { cleanName ->
                showDeviceNameDialog = false
                onUpdateDeviceName(cleanName)
                notify("Telefon adı \"$cleanName\" olarak güncellendi")
            },
        )
    }
}

@Composable
private fun CosmicTopBar(
    statusText: String,
    connected: Boolean,
) {
    val p = CosmicTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.bgBase)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_cosmic_logo),
                contentDescription = "KDE Connect COSMIC",
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(p.radiusS)),
            )
            Column {
                Text(
                    text = "KDE Connect COSMIC",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = "COSMIC Desktop v8 İstemcisi",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }
        }

        CosmicStatusChip(
            text = statusText,
            dotColor = if (connected) p.success else p.accentBase,
        )
    }
}

@Composable
private fun CosmicBottomBar(
    activeTab: CosmicTab,
    onSelect: (CosmicTab) -> Unit,
) {
    val p = CosmicTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.bgBase)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(p.radiusL))
                .background(p.primaryBase)
                .border(1.dp, p.primaryDivider, RoundedCornerShape(p.radiusL))
                .padding(6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CosmicTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val bg = if (selected) p.accentBase else p.primaryBase
                val fg = if (selected) p.accentOn else p.mutedText
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(p.radiusM))
                        .background(bg)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = fg,
                        modifier = Modifier.size(19.dp),
                    )
                    if (selected) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsOverviewTab(
    snapshot: NetworkSnapshot,
    permissionAudit: PermissionAudit,
    notifFilterState: NotificationFilterState,
    sftpState: SftpUiState,
    themeMode: CosmicThemeMode,
    accentPreset: CosmicAccentPreset,
    onThemeModeChange: (CosmicThemeMode) -> Unit,
    onAccentPresetChange: (CosmicAccentPreset) -> Unit,
    onEditDeviceName: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
    onOpenNotificationFilter: () -> Unit,
    onOpenSftpStorage: () -> Unit,
) {
    val p = CosmicTheme.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            CosmicSectionHeader(
                title = "Cihaz Kimliği & TLS Sertifikası",
                subtitle = "EC P-256 X.509 · KDE Connect v8",
            )
        }
        item {
            CosmicCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = p.accentBase,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = snapshot.localDeviceName.ifBlank { "Android COSMIC" },
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                    }
                    CosmicSecondaryButton(
                        text = "Adı Değiştir",
                        icon = Icons.Rounded.Edit,
                        onClick = onEditDeviceName,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "TCP Port: ${snapshot.localTcpPort} · Güvenilen PC: ${snapshot.trustedPeers.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                if (snapshot.localFingerprint.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "SHA-256: ${CertificateUtils.shortFingerprint(snapshot.localFingerprint)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = p.accentBase,
                    )
                }
            }
        }

        item {
            CosmicSectionHeader(
                title = "İzinler, Bildirim Filtresi & Kablosuz Depolama",
                subtitle = "Samsung S22 Ultra pil/izinler, uygulama filtresi ve SFTP klasörleri",
            )
        }
        item {
            CosmicActionTile(
                title = "İzin & Pil Sihirbazını Aç",
                subtitle = if (permissionAudit.allCriticalGranted) {
                    "Temel bağlantı izinleri hazır · ${permissionAudit.grantedCount}/${permissionAudit.totalCount} açık"
                } else {
                    "${permissionAudit.criticalMissingCount} kritik ayar bekleniyor (One UI pil / bildirim)"
                },
                icon = Icons.Rounded.Shield,
                badge = "${permissionAudit.grantedCount}/${permissionAudit.totalCount}",
                onClick = onOpenPermissionWizard,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            CosmicActionTile(
                title = "Bildirim Filtresi (Uygulama Seçimi)",
                subtitle = if (!notifFilterState.enabled) {
                    "Bildirim yansıtma kapalı"
                } else if (notifFilterState.blockedPackages.isEmpty()) {
                    "Tüm uygulamalar PC'ye yansıtılıyor · satır içi yanıt açık"
                } else {
                    "${notifFilterState.blockedPackages.size} uygulama sessize alındı"
                },
                icon = Icons.Rounded.NotificationsActive,
                badge = if (notifFilterState.enabled) "Açık" else "Kapalı",
                onClick = onOpenNotificationFilter,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            CosmicActionTile(
                title = "Kablosuz Dosya Paylaşımı (SFTP / SAF)",
                subtitle = if (sftpState.folders.isEmpty()) {
                    "PC'nin erişeceği DCIM / Download klasörlerini ekle"
                } else {
                    "${sftpState.folders.size} klasör paylaşımda" + if (sftpState.running) " · Aktif (:${sftpState.port})" else ""
                },
                icon = Icons.Rounded.FolderOpen,
                badge = if (sftpState.running) "Aktif" else "${sftpState.folders.size} klasör",
                onClick = onOpenSftpStorage,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            CosmicSectionHeader(
                title = "COSMIC Görünüm",
                subtitle = "Masaüstü temanla birebir uyumlu yüzeyler ve vurgu renkleri",
            )
        }
        item {
            CosmicCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = p.accentBase,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Tema Modu",
                        style = MaterialTheme.typography.titleSmall,
                        color = p.primaryOn,
                    )
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CosmicThemeMode.entries.forEach { mode ->
                        val selected = mode == themeMode
                        val bg = if (selected) p.accentBase else p.secondaryBase
                        val fg = if (selected) p.accentOn else p.secondaryOn
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = fg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(p.radiusS))
                                .background(bg)
                                .border(
                                    1.dp,
                                    if (selected) p.accentBase else p.primaryDivider,
                                    RoundedCornerShape(p.radiusS),
                                )
                                .clickable { onThemeModeChange(mode) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "COSMIC Vurgu Rengi",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CosmicAccentPreset.entries.forEach { preset ->
                        val swatch = if (p.isDark) preset.darkAccent else preset.lightAccent
                        val selected = preset == accentPreset
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) p.primaryOn else p.primaryDivider,
                                    shape = CircleShape,
                                )
                                .clickable { onAccentPresetChange(preset) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = preset.label,
                                    tint = if (p.isDark) preset.darkOnAccent else preset.lightOnAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
