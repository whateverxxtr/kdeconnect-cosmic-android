package com.cosmic.kdeconnect.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.plugins.RemoteInputCodec
import com.cosmic.kdeconnect.core.plugins.SpecialKey
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicActionTile
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlTabScreen(
    primaryPeer: ConnectedDevice?,
    isPcLocked: Boolean?,
    mediaPlayersCount: Int,
    audioSinksCount: Int,
    commandsCount: Int,
    onOpenTouchpad: () -> Unit,
    onOpenPresenter: () -> Unit,
    onOpenMediaAndVolume: () -> Unit,
    onOpenRunCommands: () -> Unit,
    onSetPcLocked: (Boolean) -> Unit,
    onSendInputPacket: (NetworkPacket) -> Unit,
    onToast: (String) -> Unit,
) {
    val p = CosmicTheme.palette
    val connected = primaryPeer != null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "hdr_control") {
            CosmicSectionHeader(
                title = "PC Uzaktan Kontrol",
                subtitle = if (primaryPeer != null) {
                    "Hedef: ${primaryPeer.deviceName} · 120Hz dokunmatik, medya, ses & komutlar"
                } else {
                    "Kontrolleri kullanmak için eşli bir COSMIC PC bağla"
                },
            )
        }

        // 1. Touchpad & Sunum Kumandası
        item(key = "row_input_tools") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CosmicActionTile(
                    title = "Touchpad & Klavye",
                    subtitle = "120Hz çoklu dokunma, Türkçe yazım",
                    icon = Icons.Rounded.TouchApp,
                    badge = if (connected) "120Hz" else null,
                    onClick = {
                        if (connected) onOpenTouchpad()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
                CosmicActionTile(
                    title = "Sunum Kumandası",
                    subtitle = "Slayt kontrolü & jiroskop lazer",
                    icon = Icons.Rounded.Slideshow,
                    badge = if (connected) "Jiroskop" else null,
                    onClick = {
                        if (connected) onOpenPresenter()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 2. Medya (MPRIS), PC Ses Mikseri ve Uzaktan Komutlar (CANLI!)
        item(key = "hdr_stage7") {
            CosmicSectionHeader(
                title = "Medya, Ses Mikseri & Komutlar",
                subtitle = "MPRIS oynatıcılar, PipeWire ses çıkışları ve özel COSMIC komutları",
            )
        }
        item(key = "row_stage7") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CosmicActionTile(
                    title = "PC Ses Mikseri",
                    subtitle = "Çıkış seçimi & canlı ses çubuğu",
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    badge = if (connected && audioSinksCount > 0) "$audioSinksCount çıkış" else null,
                    onClick = {
                        if (connected) onOpenMediaAndVolume()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
                CosmicActionTile(
                    title = "Medya (MPRIS)",
                    subtitle = "Oynat/duraklat, sarma & ses",
                    icon = Icons.Rounded.MusicNote,
                    badge = if (connected && mediaPlayersCount > 0) "$mediaPlayersCount oynatıcı" else null,
                    onClick = {
                        if (connected) onOpenMediaAndVolume()
                        else onToast("Önce eşli bir COSMIC PC bağla")
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item(key = "tile_cmd") {
            CosmicActionTile(
                title = "Uzaktan PC Komutları",
                subtitle = "CachyOS / COSMIC kayıtlı özel komutlarını tek tıkla çalıştır",
                icon = Icons.Rounded.Terminal,
                badge = if (connected) "$commandsCount komut" else null,
                onClick = {
                    if (connected) onOpenRunCommands()
                    else onToast("Önce eşli bir COSMIC PC bağla")
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 3. PC Ekran Kilidi Kartı
        item(key = "card_lock") {
            CosmicCard(accentHighlight = isPcLocked == true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PC Ekran Kilidi",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = p.primaryOn,
                        )
                        Text(
                            text = when {
                                !connected -> "Eşli PC bağlı değil"
                                isPcLocked == true -> "${primaryPeer!!.deviceName} ekranı şu an kilitli"
                                isPcLocked == false -> "${primaryPeer!!.deviceName} ekranı açık"
                                else -> "Durum sorgulanıyor · tek tıkla kilitleyebilirsin"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                    }
                    if (connected) {
                        CosmicStatusChip(
                            text = when (isPcLocked) {
                                true -> "Kilitli"
                                false -> "Açık"
                                null -> "Hazır"
                            },
                            dotColor = if (isPcLocked == true) p.warning else p.success,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CosmicAccentButton(
                        text = "Ekranı Kilitle",
                        icon = Icons.Rounded.Lock,
                        enabled = connected,
                        onClick = { onSetPcLocked(true) },
                        modifier = Modifier.weight(1f),
                    )
                    CosmicSecondaryButton(
                        text = "Kilidi Aç",
                        icon = Icons.Rounded.LockOpen,
                        enabled = connected,
                        onClick = { onSetPcLocked(false) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 4. Hızlı COSMIC Kısayolları
        item(key = "card_shortcuts") {
            CosmicCard {
                Text(
                    text = "Hızlı COSMIC Kısayolları",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Tek dokunuşla PC'ye tuş kombinasyonu gönder",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CosmicSecondaryButton(
                        text = "COSMIC (Super)",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.specialKey(SpecialKey.SUPER)) },
                    )
                    CosmicSecondaryButton(
                        text = "Alt + Tab",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.specialKey(SpecialKey.TAB, alt = true)) },
                    )
                    CosmicSecondaryButton(
                        text = "Esc",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.specialKey(SpecialKey.ESCAPE)) },
                    )
                    CosmicSecondaryButton(
                        text = "Enter",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.specialKey(SpecialKey.ENTER)) },
                    )
                    CosmicSecondaryButton(
                        text = "Ctrl + C",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.keyText("c", ctrl = true)) },
                    )
                    CosmicSecondaryButton(
                        text = "Ctrl + V",
                        enabled = connected,
                        onClick = { onSendInputPacket(RemoteInputCodec.keyText("v", ctrl = true)) },
                    )
                }
            }
        }
    }
}
