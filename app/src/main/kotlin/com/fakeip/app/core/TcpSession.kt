package com.fakeip.app.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * One proxied TCP connection.
 *
 * The device side is a fake TCP endpoint: we terminate the handshake ourselves
 * (SYN-ACK), acknowledge every segment and never retransmit, because the tun
 * device is a lossless local link. The remote side is a real TCP socket to the
 * SOCKS5 / HTTP proxy.
 */
class TcpSession(
    private val engine: Tun2Socks,
    private val key: Long,
    private val clientIp: Int,
    private val clientPort: Int,
    private val serverIp: Int,
    private val serverPort: Int,
    private val proxy: ProxyConfig,
    private val protect: (Any) -> Boolean,
    private val clientSeq: Long,
    clientWindow: Int,
    clientMss: Int,
) {

    companion object {
        const val OUR_WINDOW = 65535
    }

    private val random = java.util.Random()
    private val isn = random.nextInt().toLong() and 0xFFFFFFFFL

    @Volatile private var sndNxt = isn
    @Volatile private var sndUna = isn
    @Volatile private var rcvNxt = (clientSeq + 1) and 0xFFFFFFFFL
    @Volatile private var peerWnd = if (clientWindow <= 0) 65535 else clientWindow
    @Volatile private var established = false
    @Volatile private var finSent = false
    @Volatile private var finFromClient = false
    @Volatile private var closed = false
    @Volatile var lastActive = System.currentTimeMillis()

    private val mss = clientMss.coerceIn(536, 1400)
    private val upQ = ArrayBlockingQueue<ByteArray>(128)
    private val lock = ReentrantLock()
    private val windowCond = lock.newCondition()

    private var sock: Socket? = null
    private var out: OutputStream? = null
    private var input: InputStream? = null

    fun start() {
        Thread({ connectAndRun() }, "tcp-$clientPort").start()
    }

    fun isEstablished(): Boolean = established

    private fun connectAndRun() {
        try {
            val s = Socket()
            if (!protect(s)) throw IOException("socket protection failed")
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(proxy.host, proxy.port), 12000)
            s.soTimeout = 15000
            val ok = when (proxy.type) {
                ProxyType.SOCKS5 -> Socks5.connect(s, Net.ipStr(serverIp), serverPort, proxy.user, proxy.pass)
                ProxyType.HTTP -> HttpProxy.connect(s, Net.ipStr(serverIp), serverPort, proxy.user, proxy.pass)
            }
            if (!ok) throw IOException("proxy refused CONNECT")
            s.soTimeout = 0
            sock = s
            out = s.getOutputStream()
            input = s.getInputStream()
            if (closed) {
                runCatching { s.close() }
                return
            }
            established = true
            sndNxt = (isn + 1) and 0xFFFFFFFFL
            engine.send(
                Net.buildTcp(
                    serverIp, clientIp, serverPort, clientPort,
                    isn, rcvNxt, Net.SYN or Net.ACK, OUR_WINDOW,
                    null, 0, 0, mss,
                )
            )
            Thread({ pumpDown() }, "tcp-down-$clientPort").start()
            pumpUp()
        } catch (e: Exception) {
            if (!closed) {
                engine.send(
                    Net.buildTcp(
                        serverIp, clientIp, serverPort, clientPort,
                        0L, (clientSeq + 1) and 0xFFFFFFFFL,
                        Net.RST or Net.ACK, 0, null, 0, 0, 0,
                    )
                )
                close(false)
            }
        }
    }

    private fun pumpUp() {
        val o = out ?: return
        while (!closed) {
            val data = try {
                upQ.poll(500, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                break
            } ?: continue
            if (data.isEmpty()) {
                runCatching { o.flush() }
                runCatching { sock?.shutdownOutput() }
                continue
            }
            try {
                o.write(data)
                o.flush()
                engine.addUp(data.size)
                lastActive = System.currentTimeMillis()
            } catch (e: IOException) {
                close(true)
                return
            }
        }
    }

    private fun pumpDown() {
        val i = input ?: return
        val buffer = ByteArray(16384)
        try {
            while (!closed) {
                val n = i.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                lastActive = System.currentTimeMillis()
                var off = 0
                while (off < n && !closed) {
                    val chunk = minOf(n - off, mss)
                    if (!waitForWindow(chunk)) {
                        close(true)
                        return
                    }
                    val packet = Net.buildTcp(
                        serverIp, clientIp, serverPort, clientPort,
                        sndNxt, rcvNxt, Net.PSH or Net.ACK, OUR_WINDOW,
                        buffer, off, chunk, 0,
                    )
                    engine.send(packet)
                    engine.addDown(chunk)
                    sndNxt = (sndNxt + chunk) and 0xFFFFFFFFL
                    off += chunk
                }
            }
            sendFin()
        } catch (e: Exception) {
            if (!closed) close(true)
        }
    }

    private fun waitForWindow(bytes: Int): Boolean {
        val deadline = System.currentTimeMillis() + 30000
        lock.withLock {
            while (!closed) {
                val inflight = (sndNxt - sndUna) and 0xFFFFFFFFL
                if (inflight + bytes <= peerWnd.toLong()) return true
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return false
                try {
                    windowCond.await(minOf(remaining, 400L), TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    return false
                }
            }
        }
        return false
    }

    private fun signalWindow() {
        lock.withLock { windowCond.signalAll() }
    }

    /** Called on the tun reader thread for every packet that is not a SYN. */
    fun onPacket(seq: Long, ack: Long, flags: Int, window: Int, data: ByteArray, off: Int, len: Int) {
        lastActive = System.currentTimeMillis()
        peerWnd = window
        if ((flags and Net.RST) != 0) {
            close(false)
            return
        }
        if ((flags and Net.ACK) != 0) {
            if (Net.after(ack, sndUna) && !Net.after(ack, sndNxt)) {
                sndUna = ack
            }
            signalWindow()
        }
        if (len > 0) {
            if (seq == rcvNxt) {
                rcvNxt = (rcvNxt + len) and 0xFFFFFFFFL
                if (established) {
                    val copy = data.copyOfRange(off, off + len)
                    try {
                        if (!upQ.offer(copy, 1500, TimeUnit.MILLISECONDS)) {
                            // Proxy is too slow; the segment is dropped.
                        }
                    } catch (e: InterruptedException) {
                        // ignored
                    }
                }
            }
            sendAck()
        }
        if ((flags and Net.FIN) != 0) {
            rcvNxt = (rcvNxt + 1) and 0xFFFFFFFFL
            finFromClient = true
            sendAck()
            try {
                upQ.offer(ByteArray(0), 200, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                // ignored
            }
            if (finSent) close(false)
        }
    }

    private fun sendAck() {
        if (closed) return
        engine.send(
            Net.buildTcp(
                serverIp, clientIp, serverPort, clientPort,
                sndNxt, rcvNxt, Net.ACK, OUR_WINDOW, null, 0, 0, 0,
            )
        )
    }

    private fun sendFin() {
        if (closed || finSent) return
        finSent = true
        engine.send(
            Net.buildTcp(
                serverIp, clientIp, serverPort, clientPort,
                sndNxt, rcvNxt, Net.FIN or Net.ACK, OUR_WINDOW, null, 0, 0, 0,
            )
        )
        sndNxt = (sndNxt + 1) and 0xFFFFFFFFL
        if (finFromClient) close(false)
    }

    fun close(rst: Boolean) {
        if (closed) return
        closed = true
        if (rst) {
            runCatching {
                engine.send(
                    Net.buildTcp(
                        serverIp, clientIp, serverPort, clientPort,
                        sndNxt, rcvNxt, Net.RST or Net.ACK, 0, null, 0, 0, 0,
                    )
                )
            }
        }
        runCatching { sock?.close() }
        lock.withLock { windowCond.signalAll() }
        engine.remove(key)
    }
}
