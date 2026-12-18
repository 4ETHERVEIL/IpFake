package com.fakeip.app.core

/**
 * Low level helpers to read and build IPv4 / TCP / UDP packets.
 *
 * Everything here works on plain byte arrays because the tun device hands us
 * raw IP packets. We never checksum-verify incoming packets (the kernel may
 * hand them over with offload checksums) but we always produce valid
 * checksums on the packets we inject back into the tun device.
 */
object Net {

    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10

    fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xff) shl 8) or (b[off + 1].toInt() and 0xff)

    fun u32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xff) shl 24) or
            ((b[off + 1].toLong() and 0xff) shl 16) or
            ((b[off + 2].toLong() and 0xff) shl 8) or
            (b[off + 3].toLong() and 0xff)

    fun putU32(b: ByteArray, off: Int, v: Long) {
        b[off] = ((v ushr 24) and 0xff).toByte()
        b[off + 1] = ((v ushr 16) and 0xff).toByte()
        b[off + 2] = ((v ushr 8) and 0xff).toByte()
        b[off + 3] = (v and 0xff).toByte()
    }

    fun ipStr(ip: Int): String =
        "${(ip ushr 24) and 0xff}.${(ip ushr 16) and 0xff}.${(ip ushr 8) and 0xff}.${ip and 0xff}"

    fun parseIp(s: String): Int? {
        val parts = s.trim().split('.')
        if (parts.size != 4) return null
        var v = 0
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n < 0 || n > 255) return null
            v = (v shl 8) or n
        }
        return v
    }

    /** True when sequence number [a] is after [b] in the 32 bit sequence space. */
    fun after(a: Long, b: Long): Boolean {
        val d = (a - b) and 0xFFFFFFFFL
        return d != 0L && d < 0x80000000L
    }

    private fun sum(data: ByteArray, off: Int, len: Int, initial: Long): Long {
        var s = initial
        var i = off
        val end = off + len
        while (i + 1 < end) {
            s += (((data[i].toInt() and 0xff) shl 8) or (data[i + 1].toInt() and 0xff)).toLong()
            i += 2
        }
        if (i < end) s += ((data[i].toInt() and 0xff) shl 8).toLong()
        return s
    }

    private fun fold(s0: Long): Int {
        var s = s0
        while ((s shr 16) != 0L) s = (s and 0xffff) + (s shr 16)
        return (s.inv() and 0xffff).toInt()
    }

    private fun pseudo(srcIp: Int, dstIp: Int, proto: Int, len: Int): Long {
        var s = 0L
        s += ((srcIp ushr 16) and 0xffff).toLong()
        s += (srcIp and 0xffff).toLong()
        s += ((dstIp ushr 16) and 0xffff).toLong()
        s += (dstIp and 0xffff).toLong()
        s += proto.toLong()
        s += len.toLong()
        return s
    }

    fun buildTcp(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        window: Int,
        payload: ByteArray?,
        payloadOff: Int,
        payloadLen: Int,
        mss: Int,
    ): ByteArray {
        val optLen = if ((flags and SYN) != 0 && mss > 0) 4 else 0
        val tcpHdr = 20 + optLen
        val total = 20 + tcpHdr + payloadLen
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = ((total ushr 8) and 0xff).toByte()
        p[3] = (total and 0xff).toByte()
        p[4] = 0x00
        p[5] = 0x01
        p[6] = 0x40
        p[7] = 0x00
        p[8] = 64
        p[9] = 6
        putU32(p, 12, srcIp.toLong() and 0xFFFFFFFFL)
        putU32(p, 16, dstIp.toLong() and 0xFFFFFFFFL)
        val hc = fold(sum(p, 0, 20, 0))
        p[10] = ((hc ushr 8) and 0xff).toByte()
        p[11] = (hc and 0xff).toByte()

        val t = 20
        p[t] = ((srcPort ushr 8) and 0xff).toByte()
        p[t + 1] = (srcPort and 0xff).toByte()
        p[t + 2] = ((dstPort ushr 8) and 0xff).toByte()
        p[t + 3] = (dstPort and 0xff).toByte()
        putU32(p, t + 4, seq)
        putU32(p, t + 8, ack)
        p[t + 12] = (((tcpHdr / 4) shl 4) and 0xff).toByte()
        p[t + 13] = (flags and 0xff).toByte()
        p[t + 14] = ((window ushr 8) and 0xff).toByte()
        p[t + 15] = (window and 0xff).toByte()
        if (optLen > 0) {
            p[t + 20] = 2
            p[t + 21] = 4
            p[t + 22] = ((mss ushr 8) and 0xff).toByte()
            p[t + 23] = (mss and 0xff).toByte()
        }
        if (payloadLen > 0 && payload != null) {
            System.arraycopy(payload, payloadOff, p, 20 + tcpHdr, payloadLen)
        }
        val ck = fold(sum(p, t, tcpHdr + payloadLen, pseudo(srcIp, dstIp, 6, tcpHdr + payloadLen)))
        p[t + 16] = ((ck ushr 8) and 0xff).toByte()
        p[t + 17] = (ck and 0xff).toByte()
        return p
    }

    fun buildUdp(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
        payloadOff: Int,
        payloadLen: Int,
    ): ByteArray {
        val total = 20 + 8 + payloadLen
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = ((total ushr 8) and 0xff).toByte()
        p[3] = (total and 0xff).toByte()
        p[4] = 0x00
        p[5] = 0x02
        p[6] = 0x40
        p[7] = 0x00
        p[8] = 64
        p[9] = 17
        putU32(p, 12, srcIp.toLong() and 0xFFFFFFFFL)
        putU32(p, 16, dstIp.toLong() and 0xFFFFFFFFL)
        val hc = fold(sum(p, 0, 20, 0))
        p[10] = ((hc ushr 8) and 0xff).toByte()
        p[11] = (hc and 0xff).toByte()

        val u = 20
        p[u] = ((srcPort ushr 8) and 0xff).toByte()
        p[u + 1] = (srcPort and 0xff).toByte()
        p[u + 2] = ((dstPort ushr 8) and 0xff).toByte()
        p[u + 3] = (dstPort and 0xff).toByte()
        val ulen = 8 + payloadLen
        p[u + 4] = ((ulen ushr 8) and 0xff).toByte()
        p[u + 5] = (ulen and 0xff).toByte()
        System.arraycopy(payload, payloadOff, p, 28, payloadLen)
        val ck = fold(sum(p, u, ulen, pseudo(srcIp, dstIp, 17, ulen)))
        val fixed = if (ck == 0) 0xffff else ck
        p[u + 6] = ((fixed ushr 8) and 0xff).toByte()
        p[u + 7] = (fixed and 0xff).toByte()
        return p
    }
}
