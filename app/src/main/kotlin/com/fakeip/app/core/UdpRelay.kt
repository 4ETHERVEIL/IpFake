package com.fakeip.app.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Forwards UDP datagrams through a SOCKS5 UDP ASSOCIATE relay.
 *
 * Only SOCKS5 proxies support UDP; HTTP proxies simply drop the traffic and
 * the app falls back to TCP (browsers do this automatically for QUIC).
 */
class UdpRelay(
    private val engine: Tun2Socks,
    private val proxy: ProxyConfig,
    private val protect: (Any) -> Boolean,
) {

    private data class Client(val ip: Int, val port: Int, val seen: Long)

    private val lock = Any()
    private var control: Socket? = null
    private var socket: DatagramSocket? = null
    private var relay: InetSocketAddress? = null
    private val routes = ConcurrentHashMap<Long, Client>()
    @Volatile private var running = true

    private fun routeKey(ip: Int, port: Int): Long =
        (ip.toLong() and 0xFFFFFFFFL) or (port.toLong() shl 32)

    fun send(dstIp: Int, dstPort: Int, clientIp: Int, clientPort: Int, payload: ByteArray) {
        if (!ensure()) return
        val target = relay ?: return
        routes[routeKey(dstIp, dstPort)] = Client(clientIp, clientPort, System.currentTimeMillis())
        val header = ByteArray(10)
        header[3] = 1
        header[4] = ((dstIp ushr 24) and 0xff).toByte()
        header[5] = ((dstIp ushr 16) and 0xff).toByte()
        header[6] = ((dstIp ushr 8) and 0xff).toByte()
        header[7] = (dstIp and 0xff).toByte()
        header[8] = ((dstPort ushr 8) and 0xff).toByte()
        header[9] = (dstPort and 0xff).toByte()
        val packet = ByteArray(header.size + payload.size)
        System.arraycopy(header, 0, packet, 0, header.size)
        System.arraycopy(payload, 0, packet, header.size, payload.size)
        runCatching {
            socket?.send(DatagramPacket(packet, packet.size, target))
        }
    }

    private fun ensure(): Boolean = synchronized(lock) {
        if (socket != null) {
            true
        } else if (proxy.type != ProxyType.SOCKS5) {
            false
        } else {
            var controlSocket: Socket? = null
            try {
                val s = Socket()
                controlSocket = s
                if (!protect(s)) {
                    runCatching { s.close() }
                    false
                } else {
                    s.connect(InetSocketAddress(proxy.host, proxy.port), 6000)
                    s.soTimeout = 6000
                    val relayAddr = Socks5.udpAssociate(s, proxy.host, proxy.user, proxy.pass)
                    if (relayAddr == null) {
                        runCatching { s.close() }
                        false
                    } else {
                        s.soTimeout = 0
                        val ds = DatagramSocket()
                        if (!protect(ds)) {
                            runCatching { ds.close() }
                            runCatching { s.close() }
                            false
                        } else {
                            control = s
                            relay = relayAddr
                            socket = ds
                            Thread({ receiveLoop(ds) }, "udp-relay").apply { isDaemon = true }.start()
                            true
                        }
                    }
                }
            } catch (e: Exception) {
                runCatching { controlSocket?.close() }
                false
            }
        }
    }

    private fun receiveLoop(ds: DatagramSocket) {
        val buffer = ByteArray(65535)
        while (running) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                ds.receive(packet)
                parse(packet.data, packet.length)
            } catch (e: Exception) {
                if (!running) break
            }
        }
    }

    private fun parse(data: ByteArray, len: Int) {
        if (len < 10) return
        if (data[0].toInt() != 0 || data[1].toInt() != 0) return
        if (data[2].toInt() != 0) return // fragmented datagrams are not supported
        val atyp = data[3].toInt() and 0xff
        var offset = 4
        var srcIp = 0
        when (atyp) {
            1 -> {
                if (len < 10) return
                srcIp = ((data[4].toInt() and 0xff) shl 24) or
                    ((data[5].toInt() and 0xff) shl 16) or
                    ((data[6].toInt() and 0xff) shl 8) or
                    (data[7].toInt() and 0xff)
                offset = 8
            }
            3 -> {
                val nameLen = data[4].toInt() and 0xff
                offset = 5 + nameLen
                val name = String(data, 5, nameLen, Charsets.ISO_8859_1)
                srcIp = runCatching { Net.parseIp(java.net.InetAddress.getByName(name).hostAddress) ?: 0 }
                    .getOrDefault(0)
            }
            4 -> return
            else -> return
        }
        if (len < offset + 2) return
        val srcPort = ((data[offset].toInt() and 0xff) shl 8) or (data[offset + 1].toInt() and 0xff)
        offset += 2
        if (offset >= len) return
        val payload = data.copyOfRange(offset, len)
        val client = routes[routeKey(srcIp, srcPort)] ?: return
        engine.sendUdp(srcIp, srcPort, client.ip, client.port, payload)
    }

    fun cleanup() {
        val now = System.currentTimeMillis()
        routes.entries.removeAll { now - it.value.seen > 120_000 }
    }

    fun close() {
        running = false
        runCatching { socket?.close() }
        runCatching { control?.close() }
        socket = null
        control = null
    }
}
