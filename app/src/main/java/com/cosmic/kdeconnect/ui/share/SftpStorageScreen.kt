package com.cosmic.kdeconnect.ui.share

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.SftpUiState
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicDangerButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun SftpStorageScreen(
    state: SftpUiState,
    onAddFolderUri: (Uri) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onClose: () -> Unit,
) {
    val p = CosmicTheme.palette

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            onAddFolderUri(treeUri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = p.bgOn,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Kablosuz Dosya Paylaşımı (SFTP)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = "Android SAF · CachyOS sshfs & COSMIC Files uyumlu",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }
            CosmicStatusChip(
                text = if (state.running) ":${state.port}" else "Hazır",
                dotColor = if (state.running) p.success else p.accentBase,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Sunucu Durumu & Klasör Ekle
            item(key = "sftp_hero") {
                CosmicCard(accentHighlight = state.running || state.folders.isEmpty()) {
                    Text(
                        text = if (state.running) {
                            "SFTP Sunucusu Aktif"
                        } else if (state.folders.isEmpty()) {
                            "Paylaşılacak Klasör Seç"
                        } else {
                            "SFTP Beklemede (PC İsteyince Otomatik Başlar)"
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = p.primaryOn,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (state.running && state.localIp.isNotBlank()) {
                            "sftp://kdeconnect@${state.localIp}:${state.port}/ · ${state.folders.size} klasör paylaşımda"
                        } else {
                            "DCIM, Download veya istediğin klasörleri ekle. PC'de 'Dosyalara Göz At' veya 'Galeri' dediğinde otomatik bağlanır."
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = if (state.running) FontFamily.Monospace else FontFamily.Default,
                        ),
                        color = if (state.running) p.accentBase else p.mutedText,
                    )
                    if (!state.lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.lastError,
                            style = MaterialTheme.typography.labelSmall,
                            color = p.destructive,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CosmicAccentButton(
                            text = "+ Klasör Ekle",
                            icon = Icons.Rounded.CreateNewFolder,
                            onClick = { folderPickerLauncher.launch(null) },
                            modifier = Modifier.weight(1f),
                        )
                        if (state.running) {
                            CosmicDangerButton(
                                text = "Durdur",
                                icon = Icons.Rounded.Stop,
                                onClick = onStopServer,
                                modifier = Modifier.weight(0.75f),
                            )
                        } else if (state.folders.isNotEmpty()) {
                            CosmicAccentButton(
                                text = "Başlat",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = onStartServer,
                                modifier = Modifier.weight(0.75f),
                            )
                        }
                    }
                }
            }

            // 2. Paylaşılan Klasörler Listesi
            item(key = "hdr_folders") {
                CosmicSectionHeader(
                    title = "Paylaşılan Klasörler (${state.folders.size})",
                    subtitle = "Sadece burada eklediğin klasörlere PC erişebilir",
                )
            }

            if (state.folders.isEmpty()) {
                item(key = "empty_folders") {
                    CosmicCard {
                        Text(
                            text = "Henüz klasör eklenmedi",
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Samsung S22 Ultra'da '+ Klasör Ekle' tuşuna basıp DCIM veya Download klasörüne gir ve 'Bu klasörü kullan' seçeneğini onayla.",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                    }
                }
            } else {
                items(state.folders, key = { it.id }) { folder ->
                    CosmicCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(p.radiusS))
                                    .background(p.accentContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = p.accentBase,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = p.primaryOn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "SFTP Yolu: ${folder.virtualPath}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = p.accentBase,
                                )
                            }
                            IconButton(onClick = { onRemoveFolder(folder.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Kaldır",
                                    tint = p.destructive,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
