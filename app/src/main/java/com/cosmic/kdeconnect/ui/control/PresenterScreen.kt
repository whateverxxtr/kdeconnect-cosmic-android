package com.cosmic.kdeconnect.ui.control

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.RemoteInputCodec
import com.cosmic.kdeconnect.core.plugins.SpecialKey
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

/**
 * COSMIC Sunum Kumandası (`kdeconnect.presenter` + slayt ileri/geri/F5/Esc).
 * Jiroskop lazer işaretçi düğmesine basılı tutulduğunda telefonu havada hareket ettirerek PC imlecini oynatır.
 */
@Composable
fun PresenterScreen(
    peerName: String,
    onSendPacket: (NetworkPacket) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val p = CosmicTheme.palette
    val haptic = LocalHapticFeedback.current

    var laserActive by remember { mutableStateOf(false) }

    val sensorManager = remember {
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val gyroSensor = remember(sensorManager) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    }

    DisposableEffect(laserActive, sensorManager, gyroSensor) {
        if (!laserActive || sensorManager == null || gyroSensor == null) {
            onDispose { }
        } else {
            var lastTimestampNs = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null || event.values.size < 3) return
                    val ts = event.timestamp
                    if (lastTimestampNs != 0L) {
                        val dt = (ts - lastTimestampNs) / 1_000_000_000f
                        val (dx, dy) = RemoteInputCodec.gyroToPresenterDelta(
                            gyroZRadPerSec = event.values[2],
                            gyroXRadPerSec = event.values[0],
                            dtSeconds = dt,
                            sensitivity = 1.25f,
                        )
                        if (dx != 0.0 || dy != 0.0) {
                            onSendPacket(RemoteInputCodec.presenterMove(dx, dy))
                        }
                    }
                    lastTimestampNs = ts
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
            onDispose {
                sensorManager.unregisterListener(listener)
                onSendPacket(RemoteInputCodec.presenterStop())
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Üst başlık
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    text = "Sunum Kumandası",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = peerName,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.accentBase,
                )
            }
        }

        // Üst hızlı sunum kısayolları (F5 / F11 / Esc)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CosmicSecondaryButton(
                text = "Başlat (F5)",
                icon = Icons.Rounded.PlayArrow,
                onClick = { onSendPacket(RemoteInputCodec.specialKey(SpecialKey.F5)) },
                modifier = Modifier.weight(1f),
            )
            CosmicSecondaryButton(
                text = "Tam Ekran",
                icon = Icons.Rounded.Fullscreen,
                onClick = { onSendPacket(RemoteInputCodec.specialKey(SpecialKey.F11)) },
                modifier = Modifier.weight(1f),
            )
            CosmicSecondaryButton(
                text = "Çık",
                icon = Icons.Rounded.Close,
                onClick = { onSendPacket(RemoteInputCodec.specialKey(SpecialKey.ESCAPE)) },
                modifier = Modifier.weight(0.75f),
            )
        }

        // Dev Önceki / Sonraki Slayt Düğmeleri
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CosmicSecondaryButton(
                text = "Önceki",
                icon = Icons.AutoMirrored.Rounded.NavigateBefore,
                onClick = {
                    onSendPacket(RemoteInputCodec.specialKey(SpecialKey.LEFT))
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
            )
            CosmicAccentButton(
                text = "Sonraki",
                icon = Icons.AutoMirrored.Rounded.NavigateNext,
                onClick = {
                    onSendPacket(RemoteInputCodec.specialKey(SpecialKey.RIGHT))
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                modifier = Modifier
                    .weight(1.35f)
                    .fillMaxSize(),
            )
        }

        // Jiroskop Lazer İşaretçi Bas-Tut Pedi
        val laserShape = RoundedCornerShape(p.radiusL)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(laserShape)
                .background(if (laserActive) p.accentBase else p.primaryBase)
                .border(
                    width = if (laserActive) 2.dp else 1.dp,
                    color = if (laserActive) p.accentBase else p.primaryDivider,
                    shape = laserShape,
                )
                .pointerInput(gyroSensor) {
                    if (gyroSensor == null) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            awaitFirstDown(requireUnconsumed = false)
                            laserActive = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            waitForUpOrCancellation()
                            laserActive = false
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GpsFixed,
                    contentDescription = null,
                    tint = if (laserActive) p.accentOn else p.accentBase,
                    modifier = Modifier.size(30.dp),
                )
                Text(
                    text = when {
                        gyroSensor == null -> "Bu cihazda jiroskop sensörü bulunamadı"
                        laserActive -> "JİROSKOP İŞARETÇİ AKTİF — Telefonu hareket ettir"
                        else -> "Lazer İşaretçi İçin Basılı Tut"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (laserActive) p.accentOn else p.primaryOn,
                    textAlign = TextAlign.Center,
                )
                if (gyroSensor != null) {
                    Text(
                        text = "Bırakınca imleç otomatik durur",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (laserActive) p.accentOn.copy(alpha = 0.85f) else p.mutedText,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
