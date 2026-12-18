package com.fakeip.app.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Minimal SOCKS5 client (RFC 1928 + RFC 1929) used to open TCP tunnels and
 * UDP associations through a remote proxy. Everything runs on a plain
 * [Socket] that the VpnService has already `protect()`ed, so it never loops
 * back into our own tun device.
 */
object Socks5 {

    private const val VER = 0x05
    private const val CMD_CONNECT = 0x01
    private const val CMD_UDP = 0x03
    private const val ATYP_IPV4 = 0x01
    private const val ATYP_DOMAIN = 0x03
    private const val ATYP_IPV6 = 0x04

    fun connect(socket: Socket, host: String, port: Int, user: String, pass: String): Boolean {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        if (!handshake(input, output, user, pass)) return false
        return request(input, output, CMD_CONNECT, host, port) != null
    }

    /**
     * Asks the proxy for a UDP relay endpoint. Returns the relay address or
     * null when the proxy does not support UDP.
     */
    fun udpAssociate(socket: Socket, host: String, user: String, pass: String): InetSocketAddress? {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        if (!handshake(input, output, user, pass)) return null
        val reply = request(input, output, CMD_UDP, "0.0.0.0", 0) ?: return null
        return if (reply.address.isAnyLocalAddress || reply.address.isLoopbackAddress) {
            InetSocketAddress(host, reply.port)
        } else {
            InetSocketAddress(reply.address, reply.port)
        }
    }

    private fun handshake(input: InputStream, output: OutputStream, user: String, pass: String): Boolean {
        val useAuth = user.isNotEmpty()
        if (useAuth) {
            output.write(byteArrayOf(VER.toByte(), 2, 0x00, 0x02))
        } else {
            output.write(byteArrayOf(VER.toByte(), 1, 0x00))
        }
        output.flush()
        val resp = ByteArray(2)
        readFully(input, resp, 2)
        if (resp[0].toInt() != VER) return false
        return when (resp[1].toInt() and 0xff) {
            0x00 -> true
            0x02 -> {
                if (!useAuth) return false
                val u = user.toByteArray(Charsets.UTF_8)
                val p = pass.toByteArray(Charsets.UTF_8)
                val req = ByteArray(3 + u.size + p.size)
                req[0] = 0x01
                req[1] = u.size.toByte()
                System.arraycopy(u, 0, req, 2, u.size)
                req[2 + u.size] = p.size.toByte()
                System.arraycopy(p, 0, req, 3 + u.size, p.size)
                output.write(req)
                output.flush()
                val ar = ByteArray(2)
                readFully(input, ar, 2)
                ar[1].toInt() == 0
            }
            else -> false
        }
    }

    private class Reply(val address: java.net.InetAddress, val port: Int)

    private fun request(
        input: InputStream,
        output: OutputStream,
        cmd: Int,
        host: String,
        port: Int,
    ): Reply? {
        val ip = Net.parseIp(host)
        val addrBytes: ByteArray
        val atyp: Int
        if (ip != null) {
            atyp = ATYP_IPV4
            addrBytes = byteArrayOf(
                ((ip ushr 24) and 0xff).toByte(),
                ((ip ushr 16) and 0xff).toByte(),
                ((ip ushr 8) and 0xff).toByte(),
                (ip and 0xff).toByte(),
            )
        } else {
            atyp = ATYP_DOMAIN
            val name = host.toByteArray(Charsets.UTF_8)
            addrBytes = ByteArray(1 + name.size)
            addrBytes[0] = name.size.toByte()
            System.arraycopy(name, 0, addrBytes, 1, name.size)
        }
        val req = ByteArray(4 + addrBytes.size + 2)
        req[0] = VER.toByte()
        req[1] = cmd.toByte()
        req[2] = 0x00
        req[3] = atyp.toByte()
        System.arraycopy(addrBytes, 0, req, 4, addrBytes.size)
        req[req.size - 2] = ((port ushr 8) and 0xff).toByte()
        req[req.size - 1] = (port and 0xff).toByte()
        output.write(req)
        output.flush()

        val head = ByteArray(4)
        readFully(input, head, 4)
        if (head[0].toInt() != VER) return null
        if (head[1].toInt() != 0x00) return null
        val replyAtyp = head[3].toInt() and 0xff
        val addr: ByteArray = when (replyAtyp) {
            ATYP_IPV4 -> ByteArray(4).also { readFully(input, it, 4) }
            ATYP_IPV6 -> ByteArray(16).also { readFully(input, it, 16) }
            ATYP_DOMAIN -> {
                val len = ByteArray(1)
                readFully(input, len, 1)
                ByteArray(len[0].toInt() and 0xff).also { readFully(input, it, it.size) }
            }
            else -> return null
        }
        val portBytes = ByteArray(2)
        readFully(input, portBytes, 2)
        val replyPort = ((portBytes[0].toInt() and 0xff) shl 8) or (portBytes[1].toInt() and 0xff)
        val inet = when (replyAtyp) {
            ATYP_IPV4 -> java.net.InetAddress.getByAddress(addr)
            ATYP_IPV6 -> java.net.InetAddress.getByAddress(addr)
            else -> java.net.InetAddress.getByName(String(addr, Charsets.UTF_8))
        }
        return Reply(inet, replyPort)
    }

    fun readFully(input: InputStream, buffer: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val n = input.read(buffer, off, len - off)
            if (n < 0) throw EOFException("proxy closed the connection")
            off += n
        }
    }
}
