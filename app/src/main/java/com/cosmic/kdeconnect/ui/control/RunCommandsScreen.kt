package com.cosmic.kdeconnect.ui.control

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.PcRemoteCommand
import com.cosmic.kdeconnect.core.plugins.PcRunCommandsState
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun RunCommandsScreen(
    peerName: String,
    state: PcRunCommandsState,
    onRefresh: () -> Unit,
    onExecute: (PcRemoteCommand) -> Unit,
    onOpenPcSetup: () -> Unit,
    onClose: () -> Unit,
) {
    val p = CosmicTheme.palette

    LaunchedEffect(Unit) {
        onRefresh()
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
                    text = "Uzaktan PC Komutları",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = "$peerName · ${state.commands.size} kayıtlı komut",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.accentBase,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Yenile",
                    tint = p.accentBase,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.commands.isEmpty()) {
                item(key = "empty_cmds") {
                    CosmicCard(accentHighlight = true) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Henüz kayıtlı PC komutu yok",
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                            )
                            Text(
                                text = "CachyOS / COSMIC masaüstü uygulamasındaki Kumanda sekmesinden özel komutlar ekleyebilirsin (ekran kapat, uyut, servis başlat vb.).",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.mutedText,
                            )
                            if (state.canAddCommand) {
                                Spacer(Modifier.height(4.dp))
                                CosmicAccentButton(
                                    text = "PC'de Komut Ekleme Ekranını Aç",
                                    icon = Icons.Rounded.Add,
                                    onClick = onOpenPcSetup,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.commands, key = { it.id }) { cmd ->
                    CosmicCard {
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
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = p.accentBase,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cmd.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = p.primaryOn,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (cmd.command.isNotBlank()) {
                                    Text(
                                        text = cmd.command,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = p.mutedText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            CosmicAccentButton(
                                text = "Çalıştır",
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { onExecute(cmd) },
                            )
                        }
                    }
                }

                if (state.canAddCommand) {
                    item(key = "add_cmd_btn") {
                        CosmicSecondaryButton(
                            text = "PC'de Yeni Komut Düzenle",
                            icon = Icons.Rounded.Add,
                            onClick = onOpenPcSetup,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
