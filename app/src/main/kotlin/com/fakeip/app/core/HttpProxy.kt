package com.fakeip.app.core

import android.util.Base64
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

/**
 * HTTP CONNECT tunnelling (used for HTTP proxies). Supports Basic auth.
 */
object HttpProxy {

    fun connect(socket: Socket, host: String, port: Int, user: String, pass: String): Boolean {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val target = "$host:$port"
        val sb = StringBuilder()
        sb.append("CONNECT ").append(target).append(" HTTP/1.1\r\n")
        sb.append("Host: ").append(target).append("\r\n")
        sb.append("Proxy-Connection: keep-alive\r\n")
        sb.append("User-Agent: FakeIP\r\n")
        if (user.isNotEmpty()) {
            val token = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            sb.append("Proxy-Authorization: Basic ").append(token).append("\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        output.flush()
        val statusLine = readLine(input) ?: return false
        // Drain the remaining headers.
        while (true) {
            val line = readLine(input) ?: return false
            if (line.isEmpty()) break
        }
        val parts = statusLine.split(" ")
        if (parts.size < 2) return false
        val code = parts[1].toIntOrNull() ?: return false
        return code in 200..299
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var guard = 0
        while (guard++ < 4096) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
        return null
    }
}
