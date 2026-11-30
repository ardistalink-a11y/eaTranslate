package com.eatranslate.app.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.eatranslate.app.EaTranslateApplication
import com.eatranslate.app.MainActivity

/**
 * Quick Settings Tile in the Android notification shade to toggle the Floating Bubble on/off.
 */
class EaTranslateTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val repo = EaTranslateApplication.instance.configRepo
        if (OverlayBubbleService.isRunning.value) {
            repo.update { it.copy(bubbleEnabled = false) }
            OverlayBubbleService.stop(this)
        } else {
            repo.update { it.copy(bubbleEnabled = true) }
            OverlayBubbleService.start(this)
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val active = OverlayBubbleService.isRunning.value
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "eaTranslate"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "Bubble On" else "Bubble Off"
        }
        tile.updateTile()
    }
}
