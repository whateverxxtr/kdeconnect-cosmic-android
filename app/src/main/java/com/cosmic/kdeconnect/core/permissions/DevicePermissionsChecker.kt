package com.cosmic.kdeconnect.core.permissions

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

enum class PermissionCategory {
    CRITICAL,
    RECOMMENDED,
}

enum class PermissionActionType {
    RUNTIME_PERMISSIONS,
    BATTERY_OPTIMIZATION,
    NOTIFICATION_LISTENER,
    APP_DETAILS,
}

data class PermissionItemStatus(
    val id: String,
    val title: String,
    val description: String,
    val category: PermissionCategory,
    val granted: Boolean,
    val actionType: PermissionActionType,
    val runtimePermissions: List<String> = emptyList(),
)

data class PermissionAudit(
    val items: List<PermissionItemStatus>,
) {
    val grantedCount: Int get() = items.count { it.granted }
    val totalCount: Int get() = items.size
    val criticalMissingCount: Int
        get() = items.count { it.category == PermissionCategory.CRITICAL && !it.granted }
    val allCriticalGranted: Boolean get() = criticalMissingCount == 0
}

object DevicePermissionsChecker {
    fun audit(context: Context): PermissionAudit {
        val items = buildList {
            // 1. Bildirimler (Android 13+)
            val notifPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                emptyList()
            }
            add(
                PermissionItemStatus(
                    id = "notifications",
                    title = "Bildirim Gösterimi",
                    description = "Arka plan bağlantı servisi, gelen eşleştirme kodu ve ping uyarıları için zorunlu.",
                    category = PermissionCategory.CRITICAL,
                    granted = hasAllPermissions(context, notifPerms),
                    actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                    runtimePermissions = notifPerms,
                ),
            )

            // 2. Pil Optimizasyonundan Hariç Tutma (Samsung One UI Uyku Engeli)
            add(
                PermissionItemStatus(
                    id = "battery",
                    title = "Pil Kısıtlamasız Çalışma (One UI)",
                    description = "Samsung uyku modunun ekran kapalıyken bağlantıyı kesmesini engeller.",
                    category = PermissionCategory.CRITICAL,
                    granted = isIgnoringBatteryOptimizations(context),
                    actionType = PermissionActionType.BATTERY_OPTIMIZATION,
                ),
            )

            // 3. Bildirim Erişimi (PC'ye telefon bildirimlerini yansıtma)
            add(
                PermissionItemStatus(
                    id = "notif_listener",
                    title = "Bildirim Erişimi (PC Yansıtma)",
                    description = "WhatsApp ve sistem bildirimlerini COSMIC masaüstüne iletir ve yanıtlama sağlar.",
                    category = PermissionCategory.RECOMMENDED,
                    granted = isNotificationListenerEnabled(context),
                    actionType = PermissionActionType.NOTIFICATION_LISTENER,
                ),
            )

            // 4. Kamera (QR Tarama & Uzaktan Fotoğraf)
            add(
                PermissionItemStatus(
                    id = "camera",
                    title = "Kamera (QR & Uzaktan Çekim)",
                    description = "PC'deki QR koduyla anında eşleştirme ve PC'den uzaktan fotoğraf çekme için.",
                    category = PermissionCategory.RECOMMENDED,
                    granted = hasAllPermissions(context, listOf(Manifest.permission.CAMERA)),
                    actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                    runtimePermissions = listOf(Manifest.permission.CAMERA),
                ),
            )

            // 5. Kişiler (Rehber Eşitleme)
            add(
                PermissionItemStatus(
                    id = "contacts",
                    title = "Rehber Eşitleme",
                    description = "PC'de SMS ve arayan kişi adlarının görünmesi için vCard eşitlemesi sağlar.",
                    category = PermissionCategory.RECOMMENDED,
                    granted = hasAllPermissions(context, listOf(Manifest.permission.READ_CONTACTS)),
                    actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                    runtimePermissions = listOf(Manifest.permission.READ_CONTACTS),
                ),
            )

            // 6. SMS & Telefon Durumu
            val smsPhonePerms = listOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
            )
            add(
                PermissionItemStatus(
                    id = "sms_phone",
                    title = "SMS & Çağrı Köprüsü",
                    description = "COSMIC'ten SMS okuma/gönderme, gelen arama bildirimi ve sessize alma için.",
                    category = PermissionCategory.RECOMMENDED,
                    granted = hasAllPermissions(context, smsPhonePerms),
                    actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                    runtimePermissions = smsPhonePerms,
                ),
            )

            // 7. Fotoğraf & Medya
            val mediaPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            add(
                PermissionItemStatus(
                    id = "media",
                    title = "Galeri & Medya Paylaşımı",
                    description = "Fotoğraf ve videoları PC'ye göndermek veya Wi-Fi yedeklemek için.",
                    category = PermissionCategory.RECOMMENDED,
                    granted = hasAllPermissions(context, mediaPerms),
                    actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                    runtimePermissions = mediaPerms,
                ),
            )
        }
        return PermissionAudit(items)
    }

    fun isSamsungDevice(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        return enabled.split(':').any { entry ->
            entry.contains(context.packageName, ignoreCase = true)
        }
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(direct)
        }.onFailure {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun hasAllPermissions(context: Context, perms: List<String>): Boolean {
        if (perms.isEmpty()) return true
        return perms.all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }
}
