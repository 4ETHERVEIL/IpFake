package com.fakeip.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.fakeip.app.MainActivity
import com.fakeip.app.R
import com.fakeip.app.core.HttpProxy
import com.fakeip.app.core.IpInfo
import com.fakeip.app.core.IpInfoClient
import com.fakeip.app.core.Prefs
import com.fakeip.app.core.ProxyConfig
import com.fakeip.app.core.ProxyType
import com.fakeip.app.core.Socks5
import com.fakeip.app.core.Tun2Socks
import com.fakeip.app.core.VpnState
import com.fakeip.app.core.VpnStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.DatagramSocket as JavaDatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * The real VPN. It creates a tun interface, routes all IPv4 traffic into it and
 * hands the raw packets to [Tun2Socks], which tunnels every TCP connection and
 * UDP flow through the user's proxy.
 */
class FakeIpVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.fakeip.app.action.CONNECT"
        const val ACTION_DISCONNECT = "com.fakeip.app.action.DISCONNECT"
        private const val CHANNEL_ID = "fakeip_status"
        private const val NOTIF_ID = 1001

        fun start(context: Context) {
            runCatching { context.startForegroundService(connectIntent(context)) }
        }

        fun stop(context: Context) {
            runCatching { context.startService(disconnectIntent(context)) }
        }

        fun connectIntent(context: Context): Intent =
            Intent(context, FakeIpVpnService::class.java).setAction(ACTION_CONNECT)

        fun disconnectIntent(context: Context): Intent =
            Intent(context, FakeIpVpnService::class.java).setAction(ACTION_DISCONNECT)
    }

    private val stateLock = Any()
    @Volatile private var engine: Tun2Socks? = null
    @Volatile private var tun: ParcelFileDescriptor? = null
    private var scope: CoroutineScope? = null
    private var statsJob: Job? = null
    private val generation = AtomicInteger(0)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnect()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                if (!startForegroundSafe()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                connect()
                return START_STICKY
            }

            else -> {
                // Restarted by the system with a null intent: resume if a server is saved.
                if (engine == null) {
                    val prefs = Prefs.get(this)
                    if (prefs.selected != null && startForegroundSafe()) {
                        connect()
                    } else {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }
                return START_STICKY
            }
        }
    }

    private fun connect() {
        val prefs = Prefs.get(this)
        val server = prefs.selected
        if (server == null) {
            fail("Pilih server dulu sebelum menghubungkan.")
            return
        }
        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var gen = 0
        synchronized(stateLock) {
            if (engine != null) {
                jobScope.cancel()
                return
            }
            // Abort any half-finished attempt before starting this one.
            statsJob?.cancel()
            statsJob = null
            scope?.cancel()
            gen = generation.incrementAndGet()
            scope = jobScope
            VpnState.error.value = null
            VpnState.status.value = VpnStatus.CONNECTING
            VpnState.server.value = server
            VpnState.publicIp.value = null
            VpnState.connectedAt.value = 0L
            VpnState.rx.value = 0L
            VpnState.tx.value = 0L
            VpnState.connections.value = 0
        }

        jobScope.launch {
            try {
                // Resolve the proxy host before the tunnel exists, otherwise DNS
                // would have to go through the tunnel we are still building.
                val proxyIp = InetAddress.getByName(server.host).hostAddress
                    ?: throw IOException("Alamat proxy tidak valid")
                val resolved: ProxyConfig = server.copy(host = proxyIp.substringBefore('%'))
                if (generation.get() != gen) return@launch

                // Quick reachability probe so a dead free proxy fails loudly
                // instead of silently black-holing all traffic.
                if (!probeProxy(resolved)) {
                    throw IOException("Proxy tidak merespons. Coba server lain.")
                }
                if (generation.get() != gen) return@launch

                val builder = Builder()
                    .setSession("FakeIP")
                    .setMtu(prefs.mtu)
                    .setBlocking(true)
                builder.addAddress("10.8.0.2", 32)
                builder.addDnsServer("10.8.0.1")
                builder.addRoute("0.0.0.0", 0)
                if (prefs.blockIpv6) {
                    // Route IPv6 into the tun as well and drop it there, so no
                    // IPv6 capable app can leak around the proxy.
                    builder.addAddress("fd00:1:fd00:1::2", 128)
                    builder.addRoute("::", 0)
                }

                val pfd = builder.establish()
                    ?: throw IOException("Izin VPN tidak tersedia. Buka ulang aplikasi lalu izinkan VPN.")
                if (generation.get() != gen) {
                    runCatching { pfd.close() }
                    return@launch
                }
                tun = pfd

                val eng = Tun2Socks(pfd, resolved, ::protectAny, prefs.dnsUpstream, prefs.mtu)
                synchronized(stateLock) {
                    if (generation.get() != gen) {
                        runCatching { eng.stop() }
                        return@launch
                    }
                    engine = eng
                    eng.start()
                    VpnState.status.value = VpnStatus.CONNECTED
                    VpnState.connectedAt.value = System.currentTimeMillis()
                    updateNotification("Terhubung · ${server.endpoint}")
                    startStats(jobScope)
                    startIpWatch(jobScope, gen)
                }
            } catch (t: Throwable) {
                if (generation.get() == gen) {
                    fail(t.message ?: "Gagal menghubungkan ke proxy.")
                }
            }
        }
    }

    private fun probeProxy(proxy: ProxyConfig): Boolean {
        return try {
            val s = Socket()
            protectAny(s)
            s.connect(InetSocketAddress(proxy.host, proxy.port), 8000)
            s.soTimeout = 8000
            val ok = when (proxy.type) {
                ProxyType.SOCKS5 -> Socks5.connect(s, "1.1.1.1", 443, proxy.user, proxy.pass)
                ProxyType.HTTP -> HttpProxy.connect(s, "1.1.1.1", 443, proxy.user, proxy.pass)
            }
            runCatching { s.close() }
            ok
        } catch (e: Exception) {
            false
        }
    }

    private fun protectAny(obj: Any): Boolean = when (obj) {
        is Socket -> protect(obj)
        is JavaDatagramSocket -> protect(obj)
        else -> false
    }

    private fun startStats(jobScope: CoroutineScope) {
        statsJob?.cancel()
        statsJob = jobScope.launch {
            while (isActive) {
                val e = engine ?: break
                VpnState.rx.value = e.downBytes.get()
                VpnState.tx.value = e.upBytes.get()
                VpnState.connections.value = e.activeConnections
                delay(1000)
            }
        }
    }

    private fun startIpWatch(jobScope: CoroutineScope, myGen: Int) {
        jobScope.launch {
            var result: IpInfo? = null
            for (attempt in 0 until 3) {
                if (generation.get() != myGen) return@launch
                result = IpInfoClient.fetch()
                if (result != null) break
                delay(3000)
            }
            val info = result
            if (info != null && engine != null && generation.get() == myGen) {
                VpnState.publicIp.value = info
                Prefs.get(this@FakeIpVpnService).lastPublicIp = info.ip
                updateNotification("Terhubung · ${info.ip}")
            }
        }
    }

    private fun disconnect() {
        var eng: Tun2Socks? = null
        synchronized(stateLock) {
            generation.incrementAndGet()
            statsJob?.cancel()
            statsJob = null
            scope?.cancel()
            scope = null
            eng = engine
            engine = null
        }
        if (eng != null) {
            if (VpnState.status.value == VpnStatus.CONNECTED || VpnState.status.value == VpnStatus.CONNECTING) {
                VpnState.status.value = VpnStatus.DISCONNECTING
            }
            runCatching { eng?.stop() }
        }
        runCatching { tun?.close() }
        tun = null
        val failed = VpnState.status.value == VpnStatus.ERROR
        VpnState.reset()
        if (failed) VpnState.status.value = VpnStatus.ERROR
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun fail(message: String) {
        VpnState.error.value = message
        VpnState.status.value = VpnStatus.ERROR
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onRevoke() {
        disconnect()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun startForegroundSafe(): Boolean {
        return try {
            ensureChannel()
            val notification = buildNotification("Menyiapkan tunnel…")
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
            true
        } catch (t: Throwable) {
            VpnState.error.value = "Tidak bisa menjalankan VPN di latar belakang."
            false
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.setShowBadge(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        runCatching {
            ensureChannel()
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIF_ID, buildNotification(text))
        }
    }

    private fun buildNotification(content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.notif_stop), stopIntent)
            .build()
    }
}
