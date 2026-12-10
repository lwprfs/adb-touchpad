package com.alex.touchpad.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.alex.touchpad.TouchpadApplication

/** Quick Settings tile: a one-tap way to stop (or resume) touch capture without opening the app. */
class TouchpadTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val service = TouchpadAccessibilityService.instance
        if (service != null) {
            service.toggleCaptureFromTile()
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val container = (application as? TouchpadApplication)?.appContainer
        val serviceRunning = TouchpadAccessibilityService.instance != null
        val active = container != null && (container.overlayDesired.value || container.overlayAttached.value)
        tile.state = when {
            !serviceRunning -> Tile.STATE_UNAVAILABLE
            active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
