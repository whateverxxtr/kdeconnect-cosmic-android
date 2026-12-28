package com.cosmic.kdeconnect.core.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.cosmic.kdeconnect.MainActivity

/**
 * Android Hızlı Ayarlar (Quick Settings) Karosu.
 * Bildirim panelinden bağlı PC durumunu gösterir; dokunulduğunda ağı tarar veya uygulamayı açar.
 */
class CosmicQuickSettingsTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val appCtx = applicationContext
        CosmicConnectService.start(appCtx)
        val snap = CosmicEngineHolder.snapshot.value
        val paired = snap.connectedDevices.filter { it.paired }

        if (paired.isEmpty()) {
            CosmicConnectService.triggerScan(appCtx)
            refreshTile(scanningNow = true)
        } else {
            openMainActivity()
        }
    }

    private fun refreshTile(scanningNow: Boolean = false) {
        val tile = qsTile ?: return
        val snap = CosmicEngineHolder.snapshot.value
        val paired = snap.connectedDevices.filter { it.paired }

        if (paired.isNotEmpty()) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "COSMIC Bağlı"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = paired.first().deviceName
            }
        } else if (scanningNow || snap.isScanning) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "COSMIC Taranıyor"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "PC aranıyor..."
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "KDE Connect"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Taramak için dokun"
            }
        }
        tile.updateTile()
    }

    private fun openMainActivity() {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                applicationContext,
                5100,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            openActivityLegacy(intent)
        }
    }

    @Suppress("DEPRECATION")
    private fun openActivityLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}
