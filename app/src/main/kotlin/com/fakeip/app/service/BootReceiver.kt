package com.fakeip.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.fakeip.app.core.Prefs

/**
 * Reconnects after boot when the user enabled "auto connect".
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Prefs.get(context)
        if (!prefs.autoConnect) return
        val hasPool = prefs.selected != null ||
            (prefs.randomIp && (prefs.servers().isNotEmpty() || prefs.proxyPool().isNotEmpty()))
        if (!hasPool) return
        // Only start when the VPN permission was already granted.
        if (VpnService.prepare(context) != null) return
        FakeIpVpnService.start(context)
    }
}
