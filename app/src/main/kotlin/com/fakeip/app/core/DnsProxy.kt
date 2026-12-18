package com.fakeip.app.core

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * DNS resolver that runs every lookup through the proxy using DNS-over-TCP.
 *
 * The VPN routes the device DNS server to a fake address (10.8.0.1); queries
 * landing there (or on any other resolver, port 53) are answered here. This
 * keeps DNS inside the tunnel, so the ISP never sees the domains and the
 * answers come from the proxy's point of view.
 */
class DnsProxy(
    private val proxy: ProxyConfig,
    private val protect: (Any) -> Boolean,
    private val sendUdp: (srcIp: Int, srcPort: Int, dstIp: Int, dstPort: Int, payload: ByteArray) -> Unit,
    private val upstream: String = "1.1.1.1",
) {

    private class Entry(val packet: ByteArray, val expires: Long)

    private val cache = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > 256
    }

    private val pending = AtomicInteger(0)
    private val executor = Executors.newFixedThreadPool(6) { r ->
        Thread(r, "dns-${pending.incrementAndGet()}").apply { isDaemon = true }
    }

    fun query(query: ByteArray, clientIp: Int, clientPort: Int, dstIp: Int, dstPort: Int) {
        if (query.size < 12) return
        val key = cacheKey(query)
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val hit = cache[key]
            if (hit != null && hit.expires > now) {
                sendUdp(dstIp, dstPort, clientIp, clientPort, hit.packet)
                return
            }
        }
        executor.execute {
            val answer = runCatching { resolve(query) }.getOrNull() ?: return@execute
            synchronized(cache) { cache[key] = Entry(answer, System.currentTimeMillis() + 60_000) }
            sendUdp(dstIp, dstPort, clientIp, clientPort, answer)
        }
    }

    private fun resolve(query: ByteArray): ByteArray? {
        val socket = Socket()
        if (!protect(socket)) return null
        return try {
            socket.connect(InetSocketAddress(proxy.host, proxy.port), 6000)
            socket.soTimeout = 8000
            val ok = when (proxy.type) {
                ProxyType.SOCKS5 -> Socks5.connect(socket, upstream, 53, proxy.user, proxy.pass)
                ProxyType.HTTP -> HttpProxy.connect(socket, upstream, 53, proxy.user, proxy.pass)
            }
            if (!ok) return null
            val out = socket.getOutputStream()
            val inp = socket.getInputStream()
            val len = query.size
            out.write(byteArrayOf(((len ushr 8) and 0xff).toByte(), (len and 0xff).toByte()))
            out.write(query)
            out.flush()
            val head = ByteArray(2)
            Socks5.readFully(inp, head, 2)
            val replyLen = ((head[0].toInt() and 0xff) shl 8) or (head[1].toInt() and 0xff)
            if (replyLen <= 0 || replyLen > 8192) return null
            val reply = ByteArray(replyLen)
            Socks5.readFully(inp, reply, replyLen)
            reply
        } catch (e: IOException) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun cacheKey(query: ByteArray): String {
        val sb = StringBuilder()
        var i = 12
        var guard = 0
        while (i < query.size && guard++ < 128) {
            val len = query[i].toInt() and 0xff
            if (len == 0) break
            if (i + 1 + len > query.size) break
            sb.append(String(query, i + 1, len, Charsets.ISO_8859_1)).append('.')
            i += 1 + len
        }
        if (i + 4 < query.size) {
            sb.append(Net.u16(query, i + 1)).append(':').append(Net.u16(query, i + 3))
        }
        return sb.toString()
    }

    fun close() {
        executor.shutdownNow()
    }
}
