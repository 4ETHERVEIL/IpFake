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
import com.fakeip.app.core.randomProxyPool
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
        const val ACTION_ROTATE = "com.fakeip.app.action.ROTATE"
        private const val CHANNEL_ID = "fakeip_status"
        private const val NOTIF_ID = 1001
        private const val MAX_RANDOM_ATTEMPTS = 4
        private const val PROBE_TIMEOUT_MS = 8000
        private const val RANDOM_PROBE_TIMEOUT_MS = 5000

        fun start(context: Context) {
            runCatching { context.startForegroundService(connectIntent(context)) }
        }

        fun stop(context: Context) {
            runCatching { context.startService(disconnectIntent(context)) }
        }

        /**
         * Tears down the current tunnel (if any) and connects again with the
         * current settings. Used by "Acak IP Baru" and by picking a new server
         * while already connected.
         */
        fun rotate(context: Context) {
            runCatching { context.startService(rotateIntent(context)) }
        }

        fun connectIntent(context: Context): Intent =
            Intent(context, FakeIpVpnService::class.java).setAction(ACTION_CONNECT)

        fun disconnectIntent(context: Context): Intent =
            Intent(context, FakeIpVpnService::class.java).setAction(ACTION_DISCONNECT)

        fun rotateIntent(context: Context): Intent =
            Intent(context, FakeIpVpnService::class.java).setAction(ACTION_ROTATE)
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

            ACTION_ROTATE -> {
                // Rebuild the tunnel inside the same foreground service: tear
                // the old one down without dropping the notification, then
                // connect again with the latest prefs (new random proxy or the
                // server the user just picked).
                disconnect(removeNotification = false)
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
        val selected = prefs.selected
        val randomMode = prefs.randomIp
        val candidates: List<ProxyConfig> = if (randomMode) {
            // Saved servers + the persisted scan pool + live results from the
            // current scan, shuffled with the currently selected proxy at the
            // back so a rotation changes IP.
            randomProxyPool(
                prefs.servers() + prefs.proxyPool(),
                VpnState.scanResults.value,
                selected,
            ).ifEmpty { listOfNotNull(selected) }
        } else {
            listOfNotNull(selected)
        }
        if (candidates.isEmpty()) {
            fail(
                if (randomMode) "Belum ada proxy untuk mode IP Acak. Scan dulu di tab Server."
                else "Pilih server dulu sebelum menghubungkan."
            )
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
            VpnState.server.value = candidates.first()
            VpnState.publicIp.value = null
            VpnState.connectedAt.value = 0L
            VpnState.rx.value = 0L
            VpnState.tx.value = 0L
            VpnState.connections.value = 0
        }

        jobScope.launch {
            try {
                val maxAttempts = if (randomMode) minOf(candidates.size, MAX_RANDOM_ATTEMPTS) else 1
                var winner: ProxyConfig? = null
                var resolved: ProxyConfig? = null
                var lastError: String? = null

                for (i in 0 until maxAttempts) {
                    if (generation.get() != gen) return@launch
                    val candidate = candidates[i]
                    VpnState.server.value = candidate
                    // Resolve the proxy host before the tunnel exists, otherwise DNS
                    // would have to go through the tunnel we are still building.
                    val proxyIp = try {
                        InetAddress.getByName(candidate.host).hostAddress
                            ?: throw IOException("Alamat proxy tidak valid")
                    } catch (t: Throwable) {
                        lastError = t.message ?: "Alamat proxy tidak valid"
                        continue
                    }
                    if (generation.get() != gen) return@launch
                    val target = candidate.copy(host = proxyIp.substringBefore('%'))
                    // Quick reachability probe so a dead free proxy fails loudly
                    // instead of silently black-holing all traffic.
                    val timeout = if (randomMode) RANDOM_PROBE_TIMEOUT_MS else PROBE_TIMEOUT_MS
                    if (!probeProxy(target, timeout)) {
                        lastError = "Proxy tidak merespons. Coba server lain."
                        continue
                    }
                    if (generation.get() != gen) return@launch
                    winner = candidate
                    resolved = target
                    break
                }

                val failure = if (randomMode) {
                    "Semua kandidat proxy acak gagal dihubungi. Scan ulang atau pilih server manual."
                } else {
                    lastError ?: "Proxy tidak merespons. Coba server lain."
                }
                val chosen = winner ?: throw IOException(failure)
                val target = resolved ?: throw IOException(failure)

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

                val eng = Tun2Socks(pfd, target, ::protectAny, prefs.dnsUpstream, prefs.mtu)
                synchronized(stateLock) {
                    if (generation.get() != gen) {
                        runCatching { eng.shutdown() }
                        return@launch
                    }
                    engine = eng
                    // The proxy that actually worked becomes the selected server.
                    // In random mode it also joins the saved pool so the next
                    // rotation keeps having live candidates.
                    if (randomMode) prefs.addServer(chosen)
                    prefs.selected = chosen
                    eng.start()
                    VpnState.server.value = chosen
                    VpnState.status.value = VpnStatus.CONNECTED
                    VpnState.connectedAt.value = System.currentTimeMillis()
                    updateNotification("Terhubung · ${chosen.endpoint}")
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

    private fun probeProxy(proxy: ProxyConfig, timeoutMs: Int = PROBE_TIMEOUT_MS): Boolean {
        return try {
            val s = Socket()
            protectAny(s)
            s.connect(InetSocketAddress(proxy.host, proxy.port), timeoutMs)
            s.soTimeout = timeoutMs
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

    private fun disconnect(removeNotification: Boolean = true) {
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
            runCatching { eng?.shutdown() }
        }
        runCatching { tun?.close() }
        tun = null
        val failed = VpnState.status.value == VpnStatus.ERROR
        VpnState.reset()
        if (failed) VpnState.status.value = VpnStatus.ERROR
        if (removeNotification) runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun fail(message: String) {
        VpnState.error.value = message
        VpnState.status.value = VpnStatus.ERROR
        // Show the actually saved selection, not a random candidate that failed.
        VpnState.server.value = Prefs.get(this).selected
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
