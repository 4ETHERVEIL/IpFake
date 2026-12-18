package com.fakeip.app.service

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.fakeip.app.MainActivity
import com.fakeip.app.core.Prefs
import com.fakeip.app.core.VpnState
import com.fakeip.app.core.VpnStatus

/**
 * Quick Settings tile: tap to connect/disconnect without opening the app.
 * Falls back to opening the app when a server or the VPN permission is missing.
 */
class FakeIpTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (VpnState.status.value == VpnStatus.CONNECTED) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "FakeIP"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        when (VpnState.status.value) {
            VpnStatus.CONNECTED, VpnStatus.CONNECTING -> {
                FakeIpVpnService.stop(this)
                qsTile?.apply {
                    state = Tile.STATE_INACTIVE
                    updateTile()
                }
            }

            else -> {
                val prefs = Prefs.get(this)
                if (prefs.selected != null && VpnService.prepare(this) == null) {
                    FakeIpVpnService.start(this)
                    qsTile?.apply {
                        state = Tile.STATE_ACTIVE
                        updateTile()
                    }
                } else {
                    openApp()
                }
            }
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
