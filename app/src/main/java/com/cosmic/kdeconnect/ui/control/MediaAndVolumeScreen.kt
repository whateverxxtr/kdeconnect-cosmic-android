package com.cosmic.kdeconnect.ui.control

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.PcAudioSink
import com.cosmic.kdeconnect.core.plugins.PcMprisDeviceState
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicSectionHeader
import com.cosmic.kdeconnect.ui.theme.CosmicTheme
import kotlin.math.roundToInt

/**
 * PC MPRIS Medya Kontrolü + PipeWire/PulseAudio Sistem Ses Mikseri ekranı.
 */
@Composable
fun MediaAndVolumeScreen(
    peerName: String,
    mprisState: PcMprisDeviceState,
    sinks: List<PcAudioSink>,
    onRefreshAll: () -> Unit,
    onSelectPlayer: (String) -> Unit,
    onMediaAction: (player: String, action: String) -> Unit,
    onMediaVolume: (player: String, percent: Int) -> Unit,
    onMediaSeekDelta: (player: String, deltaSec: Long) -> Unit,
    onSinkVolume: (sink: PcAudioSink, percent: Int) -> Unit,
    onSinkMuted: (sink: PcAudioSink, muted: Boolean) -> Unit,
    onSinkSetDefault: (sink: PcAudioSink) -> Unit,
    onClose: () -> Unit,
) {
    val p = CosmicTheme.palette

    LaunchedEffect(Unit) {
        onRefreshAll()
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
                    text = "Medya & PC Ses Mikseri",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = peerName,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.accentBase,
                )
            }
            IconButton(onClick = onRefreshAll) {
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. MPRIS Medya Kontrolü
            item(key = "hdr_mpris") {
                CosmicSectionHeader(
                    title = "PC Medya Oynatıcı (MPRIS)",
                    subtitle = "Spotify, tarayıcı, VLC vb. oynatıcıları yönet",
                )
            }

            item(key = "card_mpris") {
                val track = mprisState.activeTrack
                val activePlayer = mprisState.selectedPlayer.ifBlank { mprisState.players.firstOrNull().orEmpty() }
                CosmicCard(accentHighlight = track?.isPlaying == true) {
                    if (mprisState.players.isEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = p.mutedText,
                                modifier = Modifier.size(28.dp),
                            )
                            Column {
                                Text(
                                    text = "PC'de aktif medya oynatıcı bulunamadı",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = p.primaryOn,
                                )
                                Text(
                                    text = "Spotify, YouTube veya VLC açıp yenile tuşuna bas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.mutedText,
                                )
                            }
                        }
                    } else {
                        // Oynatıcı seçici şerit
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            mprisState.players.forEach { player ->
                                val selected = player == activePlayer
                                val shape = RoundedCornerShape(p.radiusS)
                                Text(
                                    text = player,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) p.accentOn else p.secondaryOn,
                                    modifier = Modifier
                                        .clip(shape)
                                        .background(if (selected) p.accentBase else p.secondaryBase)
                                        .border(1.dp, if (selected) p.accentBase else p.primaryDivider, shape)
                                        .clickable { onSelectPlayer(player) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        val displayTitle = track?.title?.takeIf { it.isNotBlank() }
                            ?: track?.nowPlaying?.takeIf { it.isNotBlank() }
                            ?: activePlayer
                        val displaySub = listOfNotNull(
                            track?.artist?.takeIf { it.isNotBlank() },
                            track?.album?.takeIf { it.isNotBlank() },
                        ).joinToString(" · ").ifBlank {
                            if (track?.isPlaying == true) "Çalıyor" else "Duraklatıldı"
                        }

                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = p.primaryOn,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = displaySub,
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(Modifier.height(16.dp))

                        // Oynatma kontrol tuşları
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { onMediaSeekDelta(activePlayer, -10L) }) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "-10sn", tint = p.mutedText)
                            }
                            IconButton(onClick = { onMediaAction(activePlayer, "Previous") }) {
                                Icon(
                                    Icons.Rounded.SkipPrevious,
                                    contentDescription = "Önceki",
                                    tint = p.primaryOn,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(p.accentBase)
                                    .clickable { onMediaAction(activePlayer, "PlayPause") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (track?.isPlaying == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Oynat/Duraklat",
                                    tint = p.accentOn,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                            IconButton(onClick = { onMediaAction(activePlayer, "Next") }) {
                                Icon(
                                    Icons.Rounded.SkipNext,
                                    contentDescription = "Sonraki",
                                    tint = p.primaryOn,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            IconButton(onClick = { onMediaSeekDelta(activePlayer, 10L) }) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "+10sn", tint = p.mutedText)
                            }
                        }

                        if (track != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = null,
                                    tint = p.mutedText,
                                    modifier = Modifier.size(18.dp),
                                )
                                Slider(
                                    value = track.volume.coerceIn(0, 100).toFloat(),
                                    onValueChange = { v -> onMediaVolume(activePlayer, v.roundToInt()) },
                                    valueRange = 0f..100f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = p.accentBase,
                                        activeTrackColor = p.accentBase,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "%${track.volume.coerceIn(0, 100)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.mutedText,
                                )
                            }
                        }
                    }
                }
            }

            // 2. PC Sistem Ses Mikseri
            item(key = "hdr_sinks") {
                CosmicSectionHeader(
                    title = "PC Sistem Ses Mikseri (${sinks.size})",
                    subtitle = "CachyOS / PipeWire çıkış cihazları, ses seviyesi ve varsayılan seçim",
                )
            }

            if (sinks.isEmpty()) {
                item(key = "no_sinks") {
                    CosmicCard {
                        Text(
                            text = "Ses çıkışı listesi bekleniyor",
                            style = MaterialTheme.typography.titleSmall,
                            color = p.primaryOn,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "PC uygulamasında Sistem Sesi eklentisinin açık olduğundan emin olup yenile.",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                        )
                    }
                }
            } else {
                items(sinks, key = { "sink_${it.name}" }) { sink ->
                    AudioSinkCard(
                        sink = sink,
                        onVolumeChange = { pct -> onSinkVolume(sink, pct) },
                        onToggleMute = { onSinkMuted(sink, !sink.muted) },
                        onSetDefault = { onSinkSetDefault(sink) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioSinkCard(
    sink: PcAudioSink,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onSetDefault: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard(accentHighlight = sink.enabled) {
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
                    imageVector = if (sink.enabled) Icons.Rounded.CheckCircle else Icons.Rounded.Speaker,
                    contentDescription = null,
                    tint = if (sink.enabled) p.success else p.mutedText,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = sink.description,
                        style = MaterialTheme.typography.titleSmall,
                        color = p.primaryOn,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (sink.enabled) "Varsayılan çıkış" else "Çıkış cihazı",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sink.enabled) p.success else p.mutedText,
                    )
                }
            }
            if (!sink.enabled) {
                CosmicSecondaryButton(
                    text = "Varsayılan",
                    onClick = onSetDefault,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onToggleMute) {
                Icon(
                    imageVector = if (sink.muted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = "Sessiz",
                    tint = if (sink.muted) p.destructive else p.accentBase,
                )
            }
            Slider(
                value = sink.percent.coerceIn(0, 100).toFloat(),
                onValueChange = { v -> onVolumeChange(v.roundToInt()) },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = if (sink.muted) p.mutedText else p.accentBase,
                    activeTrackColor = if (sink.muted) p.mutedText else p.accentBase,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (sink.muted) "Sessiz" else "%${sink.percent}",
                style = MaterialTheme.typography.labelMedium,
                color = if (sink.muted) p.destructive else p.primaryOn,
            )
        }
    }
}
