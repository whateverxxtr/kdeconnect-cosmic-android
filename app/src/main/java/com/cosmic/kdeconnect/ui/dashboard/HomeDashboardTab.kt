package com.cosmic.kdeconnect.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.crypto.CertificateUtils
import com.cosmic.kdeconnect.core.crypto.TrustedPeer
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.DiscoveredDevice
import com.cosmic.kdeconnect.core.network.NetworkSnapshot
import com.cosmic.kdeconnect.core.network.PairingRequest
import com.cosmic.kdeconnect.core.permissions.PermissionAudit
import com.cosmic.kdeconnect.core.plugins.DeviceTelemetry
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicActionTile
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicDangerButton
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun HomeDashboardTab(
    snapshot: NetworkSnapshot,
    telemetry: DeviceTelemetry,
    permissionAudit: PermissionAudit,
    onScanNetwork: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenManualHostDialog: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
    onConnectDirect: (host: String, port: Int) -> Unit,
    onRemoveManualHost: (String) -> Unit,
    onRequestPair: (deviceId: String, deviceName: String) -> Unit,
    onAcceptPair: (deviceId: String, deviceName: String) -> Unit,
    onRejectOrUnpair: (deviceId: String, deviceName: String) -> Unit,
    onDisconnect: (deviceId: String, deviceName: String) -> Unit,
    onInspectPairRequest: (PairingRequest) -> Unit,
    onSendPing: (deviceId: String, deviceName: String) -> Unit,
    onQuickPushClipboard: () -> Unit,
    onOpenShareTab: () -> Unit,
    onOpenTouchpad: () -> Unit,
    onOpenMediaAndVolume: () -> Unit,
    onOpenRunCommands: () -> Unit,
    onToast: (String) -> Unit,
) {
    val p = CosmicTheme.palette
    var logsExpanded by remember { mutableStateOf(false) }

    val connectedIds = remember(snapshot.connectedDevices) {
        snapshot.connectedDevices.map { it.deviceId }.toSet()
    }
    val offlineTrustedPeers = remember(snapshot.trustedPeers, connectedIds) {
        snapshot.trustedPeers.filter { it.deviceId !in connectedIds }
    }
    val primaryPairedPc = remember(snapshot.connectedDevices) {
        snapshot.connectedDevices.firstOrNull { it.paired }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Kritik izin uyarısı (Samsung One UI pil + bildirim)
        if (!permissionAudit.allCriticalGranted) {
            item(key = "perm_banner") {
                CosmicCard(accentHighlight = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(p.warning.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = p.warning,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "S22 Ultra Kurulum Kontrolü",
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                            )
                            Text(
                                text = "${permissionAudit.criticalMissingCount} kritik izin/pil ayarı bekleniyor. Arka planda kesintisiz bağlantı için aç.",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.mutedText,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CosmicAccentButton(
                        text = "İzin Sihirbazını Aç (${permissionAudit.grantedCount}/${permissionAudit.totalCount})",
                        icon = Icons.Rounded.Shield,
                        onClick = onOpenPermissionWizard,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // 2. Hero Bağlantı / Keşif Kartı
        item(key = "hero_card") {
            CosmicCard(accentHighlight = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (primaryPairedPc != null) {
                                primaryPairedPc.deviceName
                            } else {
                                "CachyOS / COSMIC PC Aranıyor"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = p.primaryOn,
                        )
                        Text(
                            text = if (primaryPairedPc != null) {
                                val netKind = if (primaryPairedPc.isTailscale) "Tailscale" else "Yerel Wi-Fi"
                                "$netKind · ${primaryPairedPc.host}:${primaryPairedPc.tcpPort} · TLS v${primaryPairedPc.protocolVersion}"
                            } else if (snapshot.isRunning) {
                                "UDP 1716 + mDNS aktif · Port ${snapshot.localTcpPort} · ${snapshot.localDeviceName}"
                            } else {
                                "Ağ motoru başlatılıyor..."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                        if (telemetry.batteryPercent >= 0) {
                            val chargeTxt = if (telemetry.isCharging) "Şarjda" else "Pil"
                            val sigTxt = if (telemetry.networkType != "Unknown") {
                                " · ${telemetry.networkType} (${telemetry.signalBars}/4)"
                            } else {
                                ""
                            }
                            Text(
                                text = "$chargeTxt %${telemetry.batteryPercent}$sigTxt · PC'ye canlı aktarılıyor",
                                style = MaterialTheme.typography.labelSmall,
                                color = p.accentBase,
                            )
                        }
                    }
                    if (primaryPairedPc != null) {
                        CosmicStatusChip(
                            text = if (primaryPairedPc.isTailscale) "Tailscale" else "LAN",
                            dotColor = p.success,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CosmicAccentButton(
                        text = if (snapshot.isScanning) "Taranıyor..." else "Ağı Tara",
                        icon = Icons.Rounded.Refresh,
                        onClick = onScanNetwork,
                        enabled = !snapshot.isScanning,
                        modifier = Modifier.weight(1f),
                    )
                    CosmicSecondaryButton(
                        text = "QR Tara",
                        icon = Icons.Rounded.QrCodeScanner,
                        onClick = onOpenQrScanner,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(8.dp))

                if (primaryPairedPc != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CosmicSecondaryButton(
                            text = "Panoyu Gönder",
                            onClick = onQuickPushClipboard,
                            modifier = Modifier.weight(1f),
                        )
                        CosmicSecondaryButton(
                            text = "Dosya / URL",
                            onClick = onOpenShareTab,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }

                CosmicSecondaryButton(
                    text = "Manuel IP / Tailscale Adresi Ekle",
                    icon = Icons.Rounded.Add,
                    onClick = onOpenManualHostDialog,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 3. Gelen Eşleştirme İstekleri
        if (snapshot.pendingPairRequests.isNotEmpty()) {
            item(key = "hdr_pending") {
                CosmicSectionHeader(
                    title = "Gelen Eşleştirme İsteği",
                    subtitle = "v8 doğrulama kodunu PC ekranıyla karşılaştır",
                )
            }
            items(snapshot.pendingPairRequests, key = { "pair_${it.deviceId}" }) { req ->
                PendingPairBannerCard(
                    request = req,
                    onInspect = { onInspectPairRequest(req) },
                    onAccept = { onAcceptPair(req.deviceId, req.deviceName) },
                    onReject = { onRejectOrUnpair(req.deviceId, req.deviceName) },
                )
            }
        }

        // 4. Aktif mTLS Bağlı Cihazlar
        if (snapshot.connectedDevices.isNotEmpty()) {
            item(key = "hdr_connected") {
                CosmicSectionHeader(
                    title = "Bağlı Cihazlar (${snapshot.connectedDevices.size})",
                    subtitle = "EC P-256 mTLS şifreli aktif oturumlar",
                )
            }
            items(snapshot.connectedDevices, key = { "conn_${it.deviceId}" }) { dev ->
                ConnectedDeviceDashboardCard(
                    device = dev,
                    onPing = { onSendPing(dev.deviceId, dev.deviceName) },
                    onPair = { onRequestPair(dev.deviceId, dev.deviceName) },
                    onDisconnect = { onDisconnect(dev.deviceId, dev.deviceName) },
                    onUnpair = { onRejectOrUnpair(dev.deviceId, dev.deviceName) },
                )
            }
        }

        // 5. Ağda Keşfedilen Yeni Cihazlar
        if (snapshot.discoveredDevices.isNotEmpty()) {
            item(key = "hdr_discovered") {
                CosmicSectionHeader(
                    title = "Ağda Bulunanlar (${snapshot.discoveredDevices.size})",
                    subtitle = "UDP 1716 veya mDNS (_kdeconnect._udp.) ile keşfedildi",
                )
            }
            items(snapshot.discoveredDevices, key = { "disc_${it.deviceId}" }) { dev ->
                DiscoveredDeviceDashboardCard(
                    device = dev,
                    onPair = { onRequestPair(dev.deviceId, dev.deviceName) },
                )
            }
        }

        // 6. Daha Önce Eşlenen (Çevrimdışı) PC'ler
        if (offlineTrustedPeers.isNotEmpty()) {
            item(key = "hdr_trusted_offline") {
                CosmicSectionHeader(
                    title = "Kayıtlı Eşli PC'ler (${offlineTrustedPeers.size})",
                    subtitle = "Sabitlenmiş sertifika · son bilinen IP'ye tek dokunuşla bağlan",
                )
            }
            items(offlineTrustedPeers, key = { "trusted_${it.deviceId}" }) { peer ->
                OfflineTrustedPeerCard(
                    peer = peer,
                    onReconnect = {
                        if (peer.lastIp.isNotBlank()) {
                            onConnectDirect(peer.lastIp, peer.lastPort)
                        } else {
                            onScanNetwork()
                        }
                    },
                    onForget = { onRejectOrUnpair(peer.deviceId, peer.name) },
                )
            }
        }

        // 7. Manuel / Tailscale Adresleri
        if (snapshot.manualHosts.isNotEmpty()) {
            item(key = "hdr_manual") {
                CosmicSectionHeader(
                    title = "Kayıtlı IP / Tailscale Hedefleri",
                    subtitle = "Her taramada doğrudan bağlanılır",
                )
            }
            items(snapshot.manualHosts, key = { "manual_$it" }) { rawHost ->
                ManualHostRowCard(
                    rawHost = rawHost,
                    onConnect = {
                        val (host, port) = splitHostPort(rawHost)
                        onConnectDirect(host, port)
                    },
                    onDelete = { onRemoveManualHost(rawHost) },
                )
            }
        }

        // 8. Hızlı Kontroller
        item(key = "hdr_quick") {
            CosmicSectionHeader(
                title = "Hızlı Kontroller",
                subtitle = "PC bağlandığında tek dokunuşla erişim",
            )
        }

        item(key = "tiles_row_1") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CosmicActionTile(
                    title = "Touchpad",
                    subtitle = "120Hz fare & klavye",
                    icon = Icons.Rounded.TouchApp,
                    badge = if (primaryPairedPc != null) "120Hz" else null,
                    onClick = {
                        if (primaryPairedPc != null) onOpenTouchpad()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
                CosmicActionTile(
                    title = "Medya & Ses",
                    subtitle = "MPRIS + PC ses mikseri",
                    icon = Icons.Rounded.MusicNote,
                    badge = if (primaryPairedPc != null) "Canlı" else null,
                    onClick = {
                        if (primaryPairedPc != null) onOpenMediaAndVolume()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "tiles_row_2") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CosmicActionTile(
                    title = "PC Komutları",
                    subtitle = "Ekran kilitle, uyut, özel",
                    icon = Icons.Rounded.Terminal,
                    badge = if (primaryPairedPc != null) "Hazır" else null,
                    onClick = {
                        if (primaryPairedPc != null) onOpenRunCommands()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
                CosmicActionTile(
                    title = "İzin Sihirbazı",
                    subtitle = "Samsung S22 Ultra kontrolü",
                    icon = Icons.Rounded.Shield,
                    badge = "${permissionAudit.grantedCount}/${permissionAudit.totalCount}",
                    onClick = onOpenPermissionWizard,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 9. Canlı Ağ Olay Günlüğü (Açılır-Kapanır)
        item(key = "event_logs") {
            CosmicCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { logsExpanded = !logsExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Canlı Ağ Günlüğü",
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                        Text(
                            text = snapshot.recentLogs.firstOrNull() ?: "Olay bekleniyor...",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = if (logsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = p.mutedText,
                    )
                }
                AnimatedVisibility(visible = logsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(p.radiusS))
                            .background(p.secondaryBase)
                            .border(1.dp, p.primaryDivider, RoundedCornerShape(p.radiusS))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (snapshot.recentLogs.isEmpty()) {
                            Text(
                                text = "Henüz günlük kaydı yok.",
                                style = MaterialTheme.typography.labelSmall,
                                color = p.mutedText,
                            )
                        } else {
                            snapshot.recentLogs.take(12).forEach { entry ->
                                Text(
                                    text = "• $entry",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = p.secondaryOn,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingPairBannerCard(
    request: PairingRequest,
    onInspect: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard(accentHighlight = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onInspect() },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${request.deviceName} eşleşmek istiyor",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                )
                Text(
                    text = "IP: ${request.host} · Kod: ${request.verificationKey ?: "v7"}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = p.accentBase,
                )
            }
            Text(
                text = "Detay",
                style = MaterialTheme.typography.labelMedium,
                color = p.accentBase,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CosmicAccentButton(
                text = "Kabul Et",
                icon = Icons.Rounded.Check,
                onClick = onAccept,
                modifier = Modifier.weight(1f),
            )
            CosmicDangerButton(
                text = "Reddet",
                icon = Icons.Rounded.Close,
                onClick = onReject,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConnectedDeviceDashboardCard(
    device: ConnectedDevice,
    onPing: () -> Unit,
    onPair: () -> Unit,
    onDisconnect: () -> Unit,
    onUnpair: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard(accentHighlight = device.paired) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(p.radiusS))
                        .background(if (device.paired) p.success.copy(alpha = 0.16f) else p.accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Computer,
                        contentDescription = null,
                        tint = if (device.paired) p.success else p.accentBase,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        color = p.primaryOn,
                    )
                    Text(
                        text = "${device.host}:${device.tcpPort} · v${device.protocolVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.mutedText,
                    )
                    Text(
                        text = "SHA-256: ${CertificateUtils.shortFingerprint(device.fingerprint)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = p.mutedText,
                    )
                }
            }
            CosmicStatusChip(
                text = if (device.paired) "Eşli" else "Bağlı",
                dotColor = if (device.paired) p.success else p.warning,
            )
        }

        if (device.outgoingVerificationKey != null && !device.paired) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(p.radiusS))
                    .background(p.secondaryBase)
                    .border(1.dp, p.accentBase, RoundedCornerShape(p.radiusS))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "PC ekranında onayla · v8 Kod: ${device.outgoingVerificationKey}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = p.accentBase,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (device.paired) {
                CosmicAccentButton(
                    text = "Ping",
                    icon = Icons.Rounded.NotificationsActive,
                    onClick = onPing,
                    modifier = Modifier.weight(1f),
                )
                CosmicSecondaryButton(
                    text = "Kes",
                    onClick = onDisconnect,
                    modifier = Modifier.weight(0.7f),
                )
                CosmicDangerButton(
                    text = "Unut",
                    icon = Icons.Rounded.LinkOff,
                    onClick = onUnpair,
                    modifier = Modifier.weight(0.85f),
                )
            } else {
                CosmicAccentButton(
                    text = "Eşleştir",
                    icon = Icons.Rounded.Link,
                    onClick = onPair,
                    modifier = Modifier.weight(1f),
                )
                CosmicSecondaryButton(
                    text = "Kapat",
                    onClick = onDisconnect,
                    modifier = Modifier.weight(0.7f),
                )
            }
        }
    }
}

@Composable
private fun DiscoveredDeviceDashboardCard(
    device: DiscoveredDevice,
    onPair: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (device.isTailscale) Icons.Rounded.Public else Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = p.accentBase,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        color = p.primaryOn,
                    )
                    Text(
                        text = "${device.host}:${device.tcpPort} · v${device.protocolVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.mutedText,
                    )
                }
            }
            CosmicAccentButton(
                text = "Eşleştir",
                icon = Icons.Rounded.Link,
                onClick = onPair,
            )
        }
    }
}

@Composable
private fun OfflineTrustedPeerCard(
    peer: TrustedPeer,
    onReconnect: () -> Unit,
    onForget: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peer.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                )
                Text(
                    text = if (peer.lastIp.isNotBlank()) {
                        "Son IP: ${peer.lastIp}:${peer.lastPort}"
                    } else {
                        "Çevrimdışı · yerel ağ bekleniyor"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CosmicSecondaryButton(
                    text = "Bağlan",
                    onClick = onReconnect,
                )
                IconButton(onClick = onForget) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Eşleşmeyi unut",
                        tint = p.destructive,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualHostRowCard(
    rawHost: String,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = CosmicTheme.palette
    val isTailscale = rawHost.trim().startsWith("100.")
    CosmicCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (isTailscale) Icons.Rounded.Public else Icons.Rounded.Lan,
                    contentDescription = null,
                    tint = p.accentBase,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        text = rawHost,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                        color = p.primaryOn,
                    )
                    Text(
                        text = if (isTailscale) "Tailscale Uzak Ağ" else "Manuel LAN Hedefi",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.mutedText,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CosmicSecondaryButton(
                    text = "Bağlan",
                    onClick = onConnect,
                )
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Adresi sil",
                        tint = p.mutedText,
                    )
                }
            }
        }
    }
}

private fun splitHostPort(raw: String): Pair<String, Int> {
    val clean = raw.trim()
    val idx = clean.lastIndexOf(':')
    if (idx > 0 && clean.indexOf(':') == idx) {
        val h = clean.substring(0, idx).trim()
        val p = clean.substring(idx + 1).trim().toIntOrNull() ?: 1716
        return h to p
    }
    return clean to 1716
}
