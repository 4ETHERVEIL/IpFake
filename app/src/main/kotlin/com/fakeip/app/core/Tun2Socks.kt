package com.fakeip.app.core

import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Userspace TCP/IP stack for the tun device.
 *
 * The app reads raw IPv4 packets from the tun fd, terminates TCP locally and
 * opens a matching connection through the configured proxy. UDP goes to a
 * SOCKS5 UDP relay, DNS is resolved over the proxy (DNS-over-TCP).
 *
 * Because the tun link is lossless there is no retransmission logic: the
 * kernel only drops a packet if our socket buffers overflow, and we apply
 * backpressure instead (we stop ACKing until the proxy drained the data).
 */
class Tun2Socks(
    private val tun: ParcelFileDescriptor,
    val proxy: ProxyConfig,
    private val protect: (Any) -> Boolean,
    dnsUpstream: String = "1.1.1.1",
    mtu: Int = 1500,
) : Thread("FakeIP-tun2socks") {

    private val input = FileInputStream(tun.fileDescriptor)
    private val output = FileOutputStream(tun.fileDescriptor)
    private val writeLock = Any()
    private val maxMss = (mtu - 40).coerceIn(536, 1460)
    private val maxUdpPayload = (mtu - 28).coerceAtLeast(512)

    private val sessions = ConcurrentHashMap<Long, TcpSession>()
    private val dns = DnsProxy(
        proxy = proxy,
        protect = protect,
        sendUdp = { srcIp, srcPort, dstIp, dstPort, payload ->
            sendUdp(srcIp, srcPort, dstIp, dstPort, payload)
        },
        upstream = dnsUpstream,
    )
    @Volatile private var udpRelay: UdpRelay? = null

    val upBytes = AtomicLong()
    val downBytes = AtomicLong()
    val connectionCount = AtomicInteger()
    val activeConnections: Int get() = sessions.size

    @Volatile private var running = true

    override fun run() {
        Thread({ maintain() }, "FakeIP-maintenance").apply { isDaemon = true }.start()
        val buffer = ByteArray(65535)
        try {
            while (running) {
                val n = try {
                    input.read(buffer)
                } catch (e: IOException) {
                    break
                }
                if (n <= 0) {
                    if (n < 0) break
                    continue
                }
                try {
                    handle(buffer, n)
                } catch (t: Throwable) {
                    // A malformed packet must never kill the tunnel.
                }
            }
        } catch (t: Throwable) {
            // ignored
        } finally {
            closeAll()
        }
    }

    private fun handle(b: ByteArray, len: Int) {
        val version = (b[0].toInt() ushr 4) and 0x0f
        if (version != 4) return // IPv6 is black-holed on purpose
        val ihl = (b[0].toInt() and 0x0f) * 4
        if (ihl < 20) return
        val total = Net.u16(b, 2)
        if (total < ihl || total > len) return
        val srcIp = ((b[12].toInt() and 0xff) shl 24) or
            ((b[13].toInt() and 0xff) shl 16) or
            ((b[14].toInt() and 0xff) shl 8) or
            (b[15].toInt() and 0xff)
        val dstIp = ((b[16].toInt() and 0xff) shl 24) or
            ((b[17].toInt() and 0xff) shl 16) or
            ((b[18].toInt() and 0xff) shl 8) or
            (b[19].toInt() and 0xff)
        when (b[9].toInt() and 0xff) {
            6 -> handleTcp(b, ihl, total, srcIp, dstIp)
            17 -> handleUdp(b, ihl, total, srcIp, dstIp)
        }
    }

    private fun keyOf(srcPort: Int, dstPort: Int, dstIp: Int): Long =
        ((srcPort.toLong() and 0xffff) shl 48) or
            ((dstPort.toLong() and 0xffff) shl 32) or
            (dstIp.toLong() and 0xFFFFFFFFL)

    private fun handleTcp(b: ByteArray, ihl: Int, total: Int, srcIp: Int, dstIp: Int) {
        if (total < ihl + 20) return
        val srcPort = Net.u16(b, ihl)
        val dstPort = Net.u16(b, ihl + 2)
        val seq = Net.u32(b, ihl + 4)
        val ack = Net.u32(b, ihl + 8)
        val dataOff = ((b[ihl + 12].toInt() ushr 4) and 0x0f) * 4
        val flags = b[ihl + 13].toInt() and 0x3f
        val window = Net.u16(b, ihl + 14)
        if (dataOff < 20 || ihl + dataOff > total) return
        val payloadLen = total - ihl - dataOff
        val key = keyOf(srcPort, dstPort, dstIp)

        if ((flags and Net.SYN) != 0 && (flags and Net.ACK) == 0) {
            val existing = sessions[key]
            if (existing != null) {
                // Retransmitted SYN while the proxy is still connecting: wait.
                if (!existing.isEstablished()) return
                // Established session with the same 4-tuple: the app reused the port.
                sessions.remove(key)
                existing.close(false)
            }
            val mss = minOf(parseMss(b, ihl + 20, dataOff - 20), maxMss)
            val session = TcpSession(
                engine = this,
                key = key,
                clientIp = srcIp,
                clientPort = srcPort,
                serverIp = dstIp,
                serverPort = dstPort,
                proxy = proxy,
                protect = protect,
                clientSeq = seq,
                clientWindow = window,
                clientMss = mss,
            )
            sessions[key] = session
            connectionCount.incrementAndGet()
            session.start()
            return
        }

        if ((flags and Net.RST) != 0) {
            sessions[key]?.close(false)
            return
        }

        val session = sessions[key]
        if (session == null) {
            // No state for this flow: tell the client to give up immediately.
            if ((flags and Net.ACK) == 0) {
                send(
                    Net.buildTcp(
                        dstIp, srcIp, dstPort, srcPort,
                        ack, 0L, Net.RST, 0, null, 0, 0, 0,
                    )
                )
            }
            return
        }
        session.onPacket(seq, ack, flags, window, b, ihl + dataOff, payloadLen)
    }

    private fun parseMss(b: ByteArray, off: Int, len: Int): Int {
        var i = off
        val end = off + len
        while (i < end) {
            val kind = b[i].toInt() and 0xff
            if (kind == 0) break
            if (kind == 1) {
                i++
                continue
            }
            if (i + 1 >= end) break
            val optLen = b[i + 1].toInt() and 0xff
            if (optLen < 2 || i + optLen > end) break
            if (kind == 2 && optLen == 4) {
                return Net.u16(b, i + 2)
            }
            i += optLen
        }
        return 1460
    }

    private fun handleUdp(b: ByteArray, ihl: Int, total: Int, srcIp: Int, dstIp: Int) {
        if (total < ihl + 8) return
        val srcPort = Net.u16(b, ihl)
        val dstPort = Net.u16(b, ihl + 2)
        val udpLen = Net.u16(b, ihl + 4)
        if (udpLen < 8) return
        val payloadLen = minOf(udpLen, total - ihl) - 8
        if (payloadLen < 0) return
        if (payloadLen > 0) upBytes.addAndGet(payloadLen.toLong())
        if (dstPort == 53) {
            val payload = b.copyOfRange(ihl + 8, ihl + 8 + payloadLen)
            dns.query(payload, srcIp, srcPort, dstIp, dstPort)
            return
        }
        if (payloadLen == 0 || payloadLen > maxUdpPayload) return
        val payload = b.copyOfRange(ihl + 8, ihl + 8 + payloadLen)
        val relay = udpRelay ?: synchronized(this) {
            udpRelay ?: UdpRelay(this, proxy, protect).also { udpRelay = it }
        }
        relay.send(dstIp, dstPort, srcIp, srcPort, payload)
    }

    fun send(packet: ByteArray) {
        if (!running) return
        synchronized(writeLock) {
            try {
                output.write(packet)
            } catch (e: IOException) {
                // tun closed
            }
        }
    }

    fun sendUdp(srcIp: Int, srcPort: Int, dstIp: Int, dstPort: Int, payload: ByteArray) {
        if (payload.isEmpty() || payload.size > maxUdpPayload) return
        send(Net.buildUdp(srcIp, dstIp, srcPort, dstPort, payload, 0, payload.size))
        downBytes.addAndGet(payload.size.toLong())
    }

    fun addUp(n: Int) {
        upBytes.addAndGet(n.toLong())
    }

    fun addDown(n: Int) {
        downBytes.addAndGet(n.toLong())
    }

    fun remove(key: Long) {
        sessions.remove(key)
    }

    private fun maintain() {
        var last = System.currentTimeMillis()
        while (running) {
            try {
                Thread.sleep(5000)
            } catch (e: InterruptedException) {
                break
            }
            val now = System.currentTimeMillis()
            if (now - last < 15000) continue
            last = now
            for ((key, session) in sessions) {
                if (now - session.lastActive > 240_000) {
                    session.close(true)
                    sessions.remove(key)
                }
            }
            udpRelay?.cleanup()
        }
    }

    private fun closeAll() {
        running = false
        sessions.values.toList().forEach { it.close(false) }
        sessions.clear()
        udpRelay?.close()
        dns.close()
    }

    fun shutdown() {
        running = false
        runCatching { tun.close() }
        closeAll()
        interrupt()
    }
}
