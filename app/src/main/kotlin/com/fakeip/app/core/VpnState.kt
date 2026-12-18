package com.fakeip.app.core

import kotlinx.coroutines.flow.MutableStateFlow

enum class VpnStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR,
}

/**
 * Process wide connection state. The VPN service writes, the UI observes.
 */
object VpnState {

    val status = MutableStateFlow(VpnStatus.DISCONNECTED)
    val server = MutableStateFlow<ProxyConfig?>(null)
    val publicIp = MutableStateFlow<IpInfo?>(null)
    val originalIp = MutableStateFlow<IpInfo?>(null)
    val connectedAt = MutableStateFlow(0L)
    val rx = MutableStateFlow(0L)
    val tx = MutableStateFlow(0L)
    val connections = MutableStateFlow(0)
    val error = MutableStateFlow<String?>(null)

    val scanning = MutableStateFlow(false)
    val scanStatus = MutableStateFlow("")
    val scanResults = MutableStateFlow<List<ProxyConfig>>(emptyList())

    fun reset() {
        status.value = VpnStatus.DISCONNECTED
        server.value = null
        publicIp.value = null
        connectedAt.value = 0L
        rx.value = 0L
        tx.value = 0L
        connections.value = 0
    }
}
