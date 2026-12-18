package com.fakeip.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.fakeip.app.core.IpInfo
import com.fakeip.app.core.IpInfoClient
import com.fakeip.app.core.Prefs
import com.fakeip.app.core.ProxyFetcher
import com.fakeip.app.core.VpnState
import com.fakeip.app.core.VpnStatus
import com.fakeip.app.service.FakeIpVpnService
import com.fakeip.app.ui.HomeScreen
import com.fakeip.app.ui.ServersScreen
import com.fakeip.app.ui.SettingsScreen
import com.fakeip.app.ui.theme.FakeIpTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var pendingConnect = false

    private val vpnPermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (pendingConnect) {
            pendingConnect = false
            if (result.resultCode == RESULT_OK) {
                VpnState.error.value = null
                FakeIpVpnService.start(this)
            } else {
                VpnState.error.value = "Izin VPN ditolak. FakeIP butuh izin VPN untuk mengubah IP."
                VpnState.status.value = VpnStatus.DISCONNECTED
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        requestNotificationPermission()
        val st = VpnState.status.value
        if (st != VpnStatus.CONNECTED && st != VpnStatus.CONNECTING) {
            refreshOriginalIp()
        }
        setContent {
            FakeIpTheme {
                AppRoot()
            }
        }
    }

    @Composable
    private fun AppRoot() {
        val status by VpnState.status.collectAsState()
        val activeServer by VpnState.server.collectAsState()
        val publicIp by VpnState.publicIp.collectAsState()
        val originalIp by VpnState.originalIp.collectAsState()
        val connectedAt by VpnState.connectedAt.collectAsState()
        val rx by VpnState.rx.collectAsState()
        val tx by VpnState.tx.collectAsState()
        val connections by VpnState.connections.collectAsState()
        val error by VpnState.error.collectAsState()
        val scanning by VpnState.scanning.collectAsState()
        val scanStatus by VpnState.scanStatus.collectAsState()
        val results by VpnState.scanResults.collectAsState()

        var route by rememberSaveable { mutableStateOf("home") }
        var revision by remember { mutableStateOf(0) }
        val prefs = remember { Prefs.get(this) }
        val servers = remember(revision) { prefs.servers().toList() }
        val selected = remember(revision) { prefs.selected }
        val shownServer = activeServer ?: selected
        val scope = rememberCoroutineScope()
        val poolCount = remember(revision, results) {
            (prefs.servers() + prefs.proxyPool() + results)
                .distinctBy { "${it.type}:${it.host}:${it.port}" }
                .size
        }

        // Refresh the real IP each time the tunnel goes down or fails, and
        // re-read saved servers after the service persisted a random pick.
        LaunchedEffect(status) {
            if (status == VpnStatus.CONNECTED) revision++
            if (status == VpnStatus.DISCONNECTED || status == VpnStatus.ERROR) {
                delay(800)
                revision++
                refreshOriginalIp()
            }
        }

        BackHandler(enabled = route != "home") { route = "home" }

        when (route) {
            "servers" -> ServersScreen(
                servers = servers,
                selected = selected,
                scanning = scanning,
                scanStatus = scanStatus,
                results = results,
                onBack = { route = "home" },
                onPick = { proxy ->
                    VpnState.error.value = null
                    prefs.addServer(proxy)
                    prefs.selected = proxy
                    prefs.randomIp = false
                    revision++
                    route = "home"
                    if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
                        // Reconnect so the picked proxy is used. Picking a server
                        // manually always turns random mode off.
                        FakeIpVpnService.rotate(this@MainActivity)
                    }
                },
                onDelete = { proxy ->
                    val wasSelected = prefs.selected?.let {
                        it.host == proxy.host && it.port == proxy.port && it.type == proxy.type
                    } == true
                    prefs.removeServer(proxy)
                    revision++
                    if (wasSelected && (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING)) {
                        FakeIpVpnService.stop(this@MainActivity)
                    }
                },
                onAdd = { proxy ->
                    VpnState.error.value = null
                    prefs.addServer(proxy)
                    prefs.selected = proxy
                    prefs.randomIp = false
                    revision++
                },
                onScan = {
                    if (!VpnState.scanning.value) {
                        scope.launch {
                            VpnState.scanning.value = true
                            VpnState.scanStatus.value = "Menyiapkan…"
                            try {
                                val res = ProxyFetcher.scan { msg ->
                                    VpnState.scanStatus.value = msg
                                }
                                VpnState.scanResults.value = res
                                // Keep the previous pool if this scan found nothing.
                                if (res.isNotEmpty()) prefs.saveProxyPool(res)
                                if (res.isEmpty()) {
                                    VpnState.scanStatus.value =
                                        "Tidak ada proxy hidup yang ditemukan. Coba lagi nanti."
                                } else {
                                    VpnState.scanStatus.value =
                                        "${res.size} proxy hidup masuk pool · ketuk salah satu untuk memakai"
                                }
                            } catch (t: Throwable) {
                                VpnState.scanStatus.value =
                                    "Gagal: ${t.message ?: "kesalahan tidak diketahui"}"
                            } finally {
                                VpnState.scanning.value = false
                            }
                        }
                    }
                },
            )

            "settings" -> SettingsScreen(
                blockIpv6 = prefs.blockIpv6,
                autoConnect = prefs.autoConnect,
                dnsUpstream = prefs.dnsUpstream,
                mtu = prefs.mtu,
                onBack = { route = "home" },
                onBlockIpv6 = { prefs.blockIpv6 = it },
                onAutoConnect = { prefs.autoConnect = it },
                onSaveNetwork = { dns, mtu ->
                    prefs.dnsUpstream = dns
                    prefs.mtu = mtu
                },
            )

            else -> HomeScreen(
                status = status,
                server = shownServer,
                publicIp = publicIp,
                originalIp = originalIp,
                connectedAt = connectedAt,
                rx = rx,
                tx = tx,
                connections = connections,
                error = error,
                randomIp = prefs.randomIp,
                poolCount = poolCount,
                onRandomIpChange = { enabled ->
                    prefs.randomIp = enabled
                    revision++
                },
                onRotate = { FakeIpVpnService.rotate(this@MainActivity) },
                onConnect = {
                    if (!hasUsableProxy()) {
                        VpnState.error.value = if (prefs.randomIp) {
                            "Belum ada proxy untuk mode IP Acak. Scan dulu di tab Server."
                        } else {
                            "Pilih server dulu sebelum menghubungkan."
                        }
                        route = "servers"
                    } else {
                        connect()
                    }
                },
                onDisconnect = { FakeIpVpnService.stop(this@MainActivity) },
                onOpenServers = { route = "servers" },
                onOpenSettings = { route = "settings" },
                onDismissError = {
                    VpnState.error.value = null
                    if (VpnState.status.value == VpnStatus.ERROR) {
                        VpnState.status.value = VpnStatus.DISCONNECTED
                    }
                },
            )
        }
    }

    /**
     * A fixed connect needs a selected server; random mode also accepts any
     * saved server or live proxy from the last scan as its pool.
     */
    private fun hasUsableProxy(): Boolean {
        val prefs = Prefs.get(this)
        if (prefs.selected != null) return true
        return prefs.randomIp && (
            prefs.servers().isNotEmpty() ||
                prefs.proxyPool().isNotEmpty() ||
                VpnState.scanResults.value.isNotEmpty()
            )
    }

    private fun connect() {
        if (!hasUsableProxy()) {
            val prefs = Prefs.get(this)
            VpnState.error.value = if (prefs.randomIp) {
                "Belum ada proxy untuk mode IP Acak. Scan dulu di tab Server."
            } else {
                "Pilih server dulu sebelum menghubungkan."
            }
            return
        }
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            pendingConnect = true
            vpnPermission.launch(prepare)
        } else {
            VpnState.error.value = null
            FakeIpVpnService.start(this)
        }
    }

    private fun refreshOriginalIp() {
        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) { IpInfoClient.fetch() }
            val st = VpnState.status.value
            if (st == VpnStatus.CONNECTED || st == VpnStatus.CONNECTING) return@launch
            if (info != null) {
                VpnState.originalIp.value = info
                Prefs.get(this@MainActivity).lastOriginalIp = info.ip
            } else {
                val cached = Prefs.get(this@MainActivity).lastOriginalIp
                if (cached.isNotBlank() && VpnState.originalIp.value == null) {
                    VpnState.originalIp.value = IpInfo(cached)
                }
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            val perm = Manifest.permission.POST_NOTIFICATIONS
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(perm), 7)
            }
        }
    }
}
