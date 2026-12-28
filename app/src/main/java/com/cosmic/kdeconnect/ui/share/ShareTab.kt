package com.cosmic.kdeconnect.ui.share

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.plugins.ClipboardSyncState
import com.cosmic.kdeconnect.core.plugins.SharePlugin
import com.cosmic.kdeconnect.core.plugins.TransferRecord
import com.cosmic.kdeconnect.core.plugins.TransferState
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicActionTile
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun ShareTabScreen(
    primaryPeer: ConnectedDevice?,
    clipboardState: ClipboardSyncState,
    transfers: List<TransferRecord>,
    onToggleClipboardAutoSync: (Boolean) -> Unit,
    onPushClipboard: () -> Unit,
    onPushClipboardHistoryItem: (String) -> Unit,
    onSendFiles: (List<Uri>) -> Unit,
    onSendUrlOrText: (String) -> Unit,
    onCancelTransfer: (Long) -> Unit,
    onClearFinished: () -> Unit,
    sftpFoldersCount: Int,
    onOpenRemoteCamera: () -> Unit,
    onOpenSftpStorage: () -> Unit,
    onToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val p = CosmicTheme.palette
    var shareInput by remember { mutableStateOf("") }

    val multiFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onSendFiles(uris)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Çift Yönlü Pano Köprüsü Kartı
        item(key = "hdr_clip") {
            CosmicSectionHeader(
                title = "Çift Yönlü Pano Köprüsü",
                subtitle = if (primaryPeer != null) {
                    "${primaryPeer.deviceName} ile anlık kopyala-yapıştır"
                } else {
                    "Eşli PC bağlandığında otomatik eşitlenir"
                },
            )
        }

        item(key = "card_clip") {
            CosmicCard(accentHighlight = primaryPeer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Otomatik Pano Eşitleme",
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                        Text(
                            text = "PC'de kopyaladıkların anında telefon panosuna gelir",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                    }
                    Switch(
                        checked = clipboardState.autoSyncEnabled,
                        onCheckedChange = onToggleClipboardAutoSync,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = p.accentOn,
                            checkedTrackColor = p.accentBase,
                        ),
                    )
                }

                Spacer(Modifier.height(12.dp))

                CosmicAccentButton(
                    text = "Telefon Panosunu PC'ye Gönder",
                    icon = Icons.Rounded.ContentPaste,
                    onClick = onPushClipboard,
                    enabled = primaryPeer != null,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (clipboardState.history.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Son Pano Geçmişi (tekrar göndermek için dokun)",
                        style = MaterialTheme.typography.labelSmall,
                        color = p.mutedText,
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        clipboardState.history.take(4).forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(p.radiusS))
                                    .background(p.secondaryBase)
                                    .border(1.dp, p.primaryDivider, RoundedCornerShape(p.radiusS))
                                    .clickable(enabled = primaryPeer != null) {
                                        onPushClipboardHistoryItem(entry.content)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.secondaryOn,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = entry.directionLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = p.accentBase,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Gönder",
                                    tint = p.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Dosya, Fotoğraf, URL & Metin Paylaşımı
        item(key = "hdr_share") {
            CosmicSectionHeader(
                title = "Dosya, Fotoğraf & URL Gönder",
                subtitle = "Android Paylaş menüsünden de doğrudan gönderebilirsin",
            )
        }

        item(key = "card_share_controls") {
            CosmicCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CosmicAccentButton(
                        text = "Dosya / Foto Seç",
                        icon = Icons.Rounded.AttachFile,
                        onClick = {
                            if (primaryPeer == null) {
                                onToast("Önce eşli bir COSMIC PC bağla")
                            } else {
                                multiFilePicker.launch(arrayOf("*/*"))
                            }
                        },
                        enabled = primaryPeer != null,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = shareInput,
                    onValueChange = { shareInput = it },
                    placeholder = { Text("https://... bağlantı veya metin yaz") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (shareInput.isNotBlank() && primaryPeer != null) {
                                onSendUrlOrText(shareInput)
                                shareInput = ""
                            }
                        },
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = p.accentBase,
                        unfocusedBorderColor = p.primaryDivider,
                        focusedTextColor = p.primaryOn,
                        unfocusedTextColor = p.primaryOn,
                        cursorColor = p.accentBase,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))

                CosmicSecondaryButton(
                    text = if (shareInput.trim().startsWith("http")) {
                        "PC Tarayıcısında Aç (URL Gönder)"
                    } else {
                        "Metin / Bağlantı Gönder"
                    },
                    icon = if (shareInput.trim().startsWith("http")) {
                        Icons.Rounded.Link
                    } else {
                        Icons.AutoMirrored.Rounded.Send
                    },
                    onClick = {
                        if (shareInput.isNotBlank()) {
                            onSendUrlOrText(shareInput)
                            shareInput = ""
                        }
                    },
                    enabled = primaryPeer != null && shareInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 3. Canlı Aktarım Listesi
        if (transfers.isNotEmpty()) {
            item(key = "hdr_transfers") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CosmicSectionHeader(
                        title = "Aktarımlar (${transfers.size})",
                        subtitle = "Alınan dosyalar: Downloads/KDE Connect COSMIC",
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClearFinished) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Tamamlananları temizle",
                            tint = p.mutedText,
                        )
                    }
                }
            }

            items(transfers, key = { "tr_${it.id}" }) { record ->
                TransferRecordCard(
                    record = record,
                    onCancel = { onCancelTransfer(record.id) },
                    onOpen = {
                        if (record.uriOrUrl.isNotBlank()) {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(record.uriOrUrl)).apply {
                                    addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                    )
                                }
                                context.startActivity(intent)
                            }.onFailure {
                                onToast("Dosya/bağlantı açılamadı")
                            }
                        }
                    },
                )
            }
        }

        // 4. Gelecek Aşamalar Kısayolları
        item(key = "future_share_tiles") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CosmicActionTile(
                    title = "Uzaktan Kamera",
                    subtitle = "Çek ve anında PC'ye aktar",
                    icon = Icons.Rounded.PhotoCamera,
                    badge = if (primaryPeer != null) "CameraX" else null,
                    onClick = {
                        if (primaryPeer != null) onOpenRemoteCamera()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
                CosmicActionTile(
                    title = "Kablosuz SFTP",
                    subtitle = if (sftpFoldersCount > 0) {
                        "$sftpFoldersCount klasör paylaşımda · SAF"
                    } else {
                        "DCIM/Download klasörlerini PC'ye aç"
                    },
                    icon = Icons.Rounded.FolderOpen,
                    badge = if (sftpFoldersCount > 0) "$sftpFoldersCount klasör" else "Kur",
                    onClick = onOpenSftpStorage,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TransferRecordCard(
    record: TransferRecord,
    onCancel: () -> Unit,
    onOpen: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard(accentHighlight = record.state == TransferState.IN_PROGRESS) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(p.radiusS))
                    .background(
                        when (record.state) {
                            TransferState.COMPLETED -> p.success.copy(alpha = 0.16f)
                            TransferState.FAILED, TransferState.CANCELLED -> p.destructive.copy(alpha = 0.16f)
                            TransferState.IN_PROGRESS -> p.accentContainer
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = when {
                        record.state == TransferState.FAILED || record.state == TransferState.CANCELLED ->
                            Icons.Rounded.ErrorOutline
                        record.isUrl -> Icons.Rounded.Link
                        record.outgoing && record.state == TransferState.COMPLETED -> Icons.Rounded.CheckCircle
                        record.outgoing -> Icons.Rounded.Upload
                        else -> Icons.Rounded.DownloadDone
                    },
                    contentDescription = null,
                    tint = when (record.state) {
                        TransferState.COMPLETED -> p.success
                        TransferState.FAILED, TransferState.CANCELLED -> p.destructive
                        TransferState.IN_PROGRESS -> p.accentBase
                    },
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = record.statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (record.state == TransferState.IN_PROGRESS) {
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "İptal et",
                        tint = p.destructive,
                    )
                }
            } else if (
                record.state == TransferState.COMPLETED &&
                (!record.outgoing || record.isUrl) &&
                record.uriOrUrl.isNotBlank()
            ) {
                IconButton(onClick = onOpen) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Aç",
                        tint = p.accentBase,
                    )
                }
            }
        }

        if (record.state == TransferState.IN_PROGRESS) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { record.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(p.radiusL)),
                color = p.accentBase,
                trackColor = p.secondaryBase,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${SharePlugin.formatBytes(record.transferredBytes)} / ${SharePlugin.formatBytes(record.totalBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = p.mutedText,
            )
        }
    }
}
