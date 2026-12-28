package com.cosmic.kdeconnect.ui.findmyphone

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cosmic.kdeconnect.core.plugins.PingAndFindMyPhonePlugin
import com.cosmic.kdeconnect.core.prefs.CosmicPrefsStore
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.theme.CosmicConnectTheme
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

/**
 * Kilit ekranı üzerinde dahi açılan ve sessiz modda bile alarm kanalından tam ses çalan
 * "Telefonumu Bul" tam ekran COSMIC aktivitesi.
 */
class FindMyPhoneActivity : ComponentActivity() {
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var previousAlarmVolume: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenDisplay()

        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "COSMIC PC" }
        val themeMode = CosmicPrefsStore.loadThemeMode(applicationContext)
        val accentPreset = CosmicPrefsStore.loadAccentPreset(applicationContext)

        startAlarmAndVibration()

        setContent {
            CosmicConnectTheme(mode = themeMode, accent = accentPreset) {
                FindMyPhoneScreen(
                    peerName = peerName,
                    onSilence = {
                        stopAlarmAndVibration()
                        finish()
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        stopAlarmAndVibration()
        super.onDestroy()
    }

    private fun configureLockScreenDisplay() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            applyLegacyLockScreenFlags()
        }
    }

    @Suppress("DEPRECATION")
    private fun applyLegacyLockScreenFlags() {
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
        )
    }

    private fun startAlarmAndVibration() {
        val am = getSystemService(AudioManager::class.java)
        audioManager = am
        if (am != null) {
            runCatching {
                previousAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
            }
        }

        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (uri != null) {
            runCatching {
                val player = MediaPlayer().apply {
                    setDataSource(applicationContext, uri)
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
            }
        }

        runCatching {
            val pattern = longArrayOf(0, 600, 350, 600, 350)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            getVibrator()?.vibrate(effect)
        }
    }

    private fun stopAlarmAndVibration() {
        runCatching {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        mediaPlayer = null

        runCatching { getVibrator()?.cancel() }

        val am = audioManager
        if (am != null && previousAlarmVolume >= 0) {
            runCatching {
                am.setStreamVolume(AudioManager.STREAM_ALARM, previousAlarmVolume, 0)
            }
            previousAlarmVolume = -1
        }

        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.cancel(PingAndFindMyPhonePlugin.FIND_MY_PHONE_NOTIF_ID)
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            getLegacyVibrator()
        }
    }

    @Suppress("DEPRECATION")
    private fun getLegacyVibrator(): Vibrator? =
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    companion object {
        const val EXTRA_PEER_NAME = "extra_peer_name"
    }
}

@Composable
private fun FindMyPhoneScreen(
    peerName: String,
    onSilence: () -> Unit,
) {
    val p = CosmicTheme.palette
    val pulseTransition = rememberInfiniteTransition(label = "findPhonePulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(164.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(p.accentBase.copy(alpha = 0.16f))
                .border(2.dp, p.accentBase, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(108.dp)
                    .clip(CircleShape)
                    .background(p.accentBase),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = p.accentOn,
                    modifier = Modifier.size(54.dp),
                )
            }
        }

        Spacer(Modifier.height(34.dp))

        Text(
            text = "Telefonumu Bul!",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = p.bgOn,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "$peerName bu cihazı çaldırıyor.\nSessiz mod geçici olarak aşıldı.",
            style = MaterialTheme.typography.bodyMedium,
            color = p.mutedText,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(44.dp))

        CosmicAccentButton(
            text = "BULUNDU · ALARMI SUSTUR",
            icon = Icons.Rounded.Stop,
            onClick = onSilence,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
