package com.fakeip.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Downloads public proxy lists and measures which ones actually accept a
 * CONNECT request right now. Only reachable proxies are returned.
 */
object ProxyFetcher {

    private val SOCKS5_SOURCES = listOf(
        "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt",
        "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt",
        "https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt",
        "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text",
    )

    private val HTTP_SOURCES = listOf(
        "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt",
        "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt",
    )

    private val pattern = Regex("""(\d{1,3}(?:\.\d{1,3}){3}):(\d{2,5})""")

    suspend fun scan(onProgress: (String) -> Unit): List<ProxyConfig> = withContext(Dispatchers.IO) {
        onProgress("Mengunduh daftar proxy…")
        val raw = ArrayList<ProxyConfig>()
        for (url in SOCKS5_SOURCES) {
            fetchText(url)?.let { raw.addAll(parse(it, ProxyType.SOCKS5)) }
        }
        for (url in HTTP_SOURCES) {
            fetchText(url)?.let { raw.addAll(parse(it, ProxyType.HTTP)) }
        }
        val candidates = raw
            .filter { it.port in 1..65535 }
            .distinctBy { "${it.type}:${it.host}:${it.port}" }
            .shuffled()
            .take(240)

        if (candidates.isEmpty()) {
            onProgress("Gagal mengunduh daftar proxy. Coba lagi.")
            return@withContext emptyList()
        }

        onProgress("Menguji ${candidates.size} proxy…")
        val found = Collections.synchronizedList(ArrayList<ProxyConfig>())
        val done = AtomicInteger()
        val semaphore = Semaphore(60)

        coroutineScope {
            candidates.map { proxy ->
                async {
                    semaphore.withPermit {
                        val latency = test(proxy)
                        if (latency > 0) {
                            found.add(proxy.copy(latencyMs = latency))
                        }
                        val d = done.incrementAndGet()
                        if (d % 10 == 0 || d == candidates.size) {
                            onProgress("Menguji proxy… $d/${candidates.size} · ${found.size} hidup")
                        }
                    }
                }
            }.awaitAll()
        }

        val result = found.sortedBy { it.latencyMs }.take(60)
        onProgress("Selesai · ${result.size} proxy siap dipakai")
        result
    }

    private fun fetchText(url: String): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            conn.setRequestProperty("User-Agent", "FakeIP/1.0")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            text
        } catch (e: Exception) {
            null
        }
    }

    private fun parse(text: String, type: ProxyType): List<ProxyConfig> {
        val out = ArrayList<ProxyConfig>()
        for (match in pattern.findAll(text)) {
            val host = match.groupValues[1]
            val port = match.groupValues[2].toIntOrNull() ?: continue
            out.add(ProxyConfig(host = host, port = port, type = type))
        }
        return out
    }

    private fun test(proxy: ProxyConfig): Int {
        val start = System.currentTimeMillis()
        return try {
            val socket = Socket()
            socket.connect(InetSocketAddress(proxy.host, proxy.port), 3500)
            socket.soTimeout = 3500
            socket.tcpNoDelay = true
            val ok = when (proxy.type) {
                ProxyType.SOCKS5 -> Socks5.connect(socket, "1.1.1.1", 443, proxy.user, proxy.pass)
                ProxyType.HTTP -> HttpProxy.connect(socket, "1.1.1.1", 443, proxy.user, proxy.pass)
            }
            socket.close()
            if (ok) (System.currentTimeMillis() - start).toInt().coerceAtLeast(1) else -1
        } catch (e: Exception) {
            -1
        }
    }
}
