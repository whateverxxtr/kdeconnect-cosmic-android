package com.cosmic.kdeconnect.core.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Cihaz açıldığında veya uygulama güncellendiğinde `CosmicConnectService`'i güvenli şekilde başlatır.
 * Android 12+ kısıtlamalarında çökmemesi için başlatma hatasını yakalar.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            runCatching {
                CosmicConnectService.start(context.applicationContext)
            }
        }
    }
}
