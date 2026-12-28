package com.cosmic.kdeconnect.ui.permissions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cosmic.kdeconnect.core.permissions.DevicePermissionsChecker
import com.cosmic.kdeconnect.core.permissions.PermissionActionType
import com.cosmic.kdeconnect.core.permissions.PermissionCategory
import com.cosmic.kdeconnect.core.permissions.PermissionItemStatus
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.components.CosmicStatusChip
import com.cosmic.kdeconnect.ui.theme.CosmicTheme

@Composable
fun PermissionWizardScreen(
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val p = CosmicTheme.palette

    var audit by remember { mutableStateOf(DevicePermissionsChecker.audit(context)) }
    val refreshAudit = { audit = DevicePermissionsChecker.audit(context) }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        refreshAudit()
    }

    // Ayarlar'dan geri dönünce izin durumlarını otomatik yenile
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAudit()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgBase)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Üst başlık
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                    text = "İzin & Pil Sihirbazı",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = p.bgOn,
                )
                Text(
                    text = "Samsung One UI & Android 14/15 tek ekran kontrolü",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }
            CosmicStatusChip(
                text = "${audit.grantedCount}/${audit.totalCount}",
                dotColor = if (audit.allCriticalGranted) p.success else p.warning,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Özet ilerleme kartı
            item {
                val progress = if (audit.totalCount > 0) {
                    audit.grantedCount.toFloat() / audit.totalCount.toFloat()
                } else {
                    1f
                }
                CosmicCard(accentHighlight = !audit.allCriticalGranted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (audit.allCriticalGranted) {
                                        p.success.copy(alpha = 0.16f)
                                    } else {
                                        p.accentContainer
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (audit.allCriticalGranted) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.Shield
                                },
                                contentDescription = null,
                                tint = if (audit.allCriticalGranted) p.success else p.accentBase,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (audit.allCriticalGranted) {
                                    "Temel bağlantı izinleri tamam"
                                } else {
                                    "${audit.criticalMissingCount} kritik ayar bekleniyor"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                            )
                            Text(
                                text = "İzinleri dilediğin kadar açabilirsin; sadece kullandığın eklentiler için gerekli.",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.mutedText,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(p.radiusL)),
                        color = if (audit.allCriticalGranted) p.success else p.accentBase,
                        trackColor = p.secondaryBase,
                    )
                }
            }

            // Samsung S22 Ultra / One UI özel ipucu kartı
            item {
                CosmicCard {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = p.accentBase,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(20.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (DevicePermissionsChecker.isSamsungDevice()) {
                                    "Samsung One UI (S22 Ultra) İpucu"
                                } else {
                                    "Android 13/14/15 APK Kurulum İpucu"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = p.primaryOn,
                            )
                            Text(
                                text = "APK ile kurulumda \"Bildirim Erişimi\" gri görünürse: Uygulama Bilgileri > sağ üst ⋮ menü > \"Kısıtlı ayarlara izin ver\" seçeneğini bir kez aç. Pil ayarını da \"Kısıtlanmamış\" yap.",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.mutedText,
                            )
                            Spacer(Modifier.height(2.dp))
                            CosmicSecondaryButton(
                                text = "Uygulama Bilgilerini Aç",
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                onClick = { DevicePermissionsChecker.openAppDetailsSettings(context) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // Tüm izin satırları
            items(audit.items, key = { it.id }) { item ->
                PermissionRowCard(
                    item = item,
                    onRequest = {
                        when (item.actionType) {
                            PermissionActionType.RUNTIME_PERMISSIONS -> {
                                if (item.runtimePermissions.isNotEmpty()) {
                                    multiPermissionLauncher.launch(item.runtimePermissions.toTypedArray())
                                }
                            }
                            PermissionActionType.BATTERY_OPTIMIZATION -> {
                                DevicePermissionsChecker.openBatteryOptimizationSettings(context)
                            }
                            PermissionActionType.NOTIFICATION_LISTENER -> {
                                DevicePermissionsChecker.openNotificationListenerSettings(context)
                            }
                            PermissionActionType.APP_DETAILS -> {
                                DevicePermissionsChecker.openAppDetailsSettings(context)
                            }
                        }
                    },
                )
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun PermissionRowCard(
    item: PermissionItemStatus,
    onRequest: () -> Unit,
) {
    val p = CosmicTheme.palette
    CosmicCard(accentHighlight = item.category == PermissionCategory.CRITICAL && !item.granted) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = p.primaryOn,
                    )
                    if (item.category == PermissionCategory.CRITICAL && !item.granted) {
                        Text(
                            text = "ÖNEMLİ",
                            style = MaterialTheme.typography.labelSmall,
                            color = p.warning,
                            modifier = Modifier
                                .clip(RoundedCornerShape(p.radiusXs))
                                .background(p.warning.copy(alpha = 0.16f))
                                .border(1.dp, p.warning.copy(alpha = 0.45f), RoundedCornerShape(p.radiusXs))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
            }

            Icon(
                imageVector = if (item.granted) {
                    Icons.Rounded.CheckCircle
                } else if (item.actionType == PermissionActionType.BATTERY_OPTIMIZATION) {
                    Icons.Rounded.BatteryChargingFull
                } else {
                    Icons.Rounded.WarningAmber
                },
                contentDescription = null,
                tint = if (item.granted) p.success else p.warning,
                modifier = Modifier.size(22.dp),
            )
        }

        if (!item.granted) {
            Spacer(Modifier.height(12.dp))
            val btnText = when (item.actionType) {
                PermissionActionType.RUNTIME_PERMISSIONS -> "İzin Ver"
                PermissionActionType.BATTERY_OPTIMIZATION -> "Kısıtlanmamış Yap"
                PermissionActionType.NOTIFICATION_LISTENER -> "Bildirim Erişimini Aç"
                PermissionActionType.APP_DETAILS -> "Ayarları Aç"
            }
            if (item.category == PermissionCategory.CRITICAL) {
                CosmicAccentButton(
                    text = btnText,
                    onClick = onRequest,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                CosmicSecondaryButton(
                    text = btnText,
                    onClick = onRequest,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
