package com.axel.aiwriter

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class AxelQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.qs_tile_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = "Clipboard & AI"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        runCatching {
            unlockAndRun {
                runCatching {
                    val launchIntent = Intent(this, ProcessTextActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(ProcessTextActivity.EXTRA_AUTO_PASTE_CLIPBOARD, true)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val pendingIntent = PendingIntent.getActivity(
                            this,
                            REQUEST_CODE_QS_TILE,
                            launchIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        startActivityAndCollapse(pendingIntent)
                    } else {
                        launchLegacyTileActivity(launchIntent)
                    }
                }
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchLegacyTileActivity(launchIntent: Intent) {
        startActivityAndCollapse(launchIntent)
    }

    companion object {
        private const val REQUEST_CODE_QS_TILE = 2023
    }
}
