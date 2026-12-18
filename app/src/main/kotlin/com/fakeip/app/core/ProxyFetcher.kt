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
import kotlin.random.Random

/**
 * Downloads public proxy lists, samples a quota from every source so fresh
 * (pre-checked) lists are not drowned out by huge stale ones, then keeps every
 * proxy that accepts a CONNECT to 1.1.1.1:443 right now.
 *
 * The goal is a pool of 100+ live proxies: dead free proxies are common, so
 * roughly 1.500 candidates are tested to end up with up to [MAX_LIVE] winners.
 */
object ProxyFetcher {

    private const val MAX_LIVE = 160
    private const val TEST_TIMEOUT_MS = 3500
    private const val PARALLEL_TESTS = 64

    private data class Source(val url: String, val type: ProxyType, val quota: Int)

    private val SOURCES = listOf(
        // SOCKS5
        Source("https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt", ProxyType.SOCKS5, 100),
        Source("https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text", ProxyType.SOCKS5, 120),
        Source("https://www.proxy-list.download/api/v1/get?type=socks5", ProxyType.SOCKS5, 80),
        Source("https://api.proxyscrape.com/?request=displayproxies&proxytype=socks5&timeout=10000&country=all", ProxyType.SOCKS5, 90),
        Source("https://raw.githubusercontent.com/zloi-user/hideip.me/main/socks5.txt", ProxyType.SOCKS5, 90),
        Source("https://raw.githubusercontent.com/mmpx12/proxy-list/master/socks5.txt", ProxyType.SOCKS5, 80),
        Source("https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt", ProxyType.SOCKS5, 100),
        Source("https://raw.githubusercontent.com/hookzof/socks5_list/master/proxy.txt", ProxyType.SOCKS5, 100),
        Source("https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/protocols/socks5/data.txt", ProxyType.SOCKS5, 80),
        // HTTP CONNECT
        Source("https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/http.txt", ProxyType.HTTP, 100),
        Source("https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&protocol=http&proxy_format=ipport&format=text", ProxyType.HTTP, 100),
        Source("https://www.proxy-list.download/api/v1/get?type=http", ProxyType.HTTP, 70),
        Source("https://api.proxyscrape.com/?request=displayproxies&proxytype=http&timeout=10000&country=all", ProxyType.HTTP, 80),
        Source("https://raw.githubusercontent.com/zloi-user/hideip.me/main/http.txt", ProxyType.HTTP, 60),
        Source("https://raw.githubusercontent.com/mmpx12/proxy-list/master/http.txt", ProxyType.HTTP, 70),
        Source("https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/http.txt", ProxyType.HTTP, 90),
        Source("https://raw.githubusercontent.com/proxifly/free-proxy-list/main/proxies/protocols/http/data.txt", ProxyType.HTTP, 60),
    )

    private val pattern = Regex("""(\d{1,3}(?:\.\d{1,3}){3}):(\d{2,5})""")

    suspend fun scan(onProgress: (String) -> Unit): List<ProxyConfig> = withContext(Dispatchers.IO) {
        onProgress("Mengunduh ${SOURCES.size} sumber daftar proxy…")
        // Download every source in parallel so one slow server cannot stall the scan.
        val downloads = coroutineScope {
            SOURCES.map { src ->
                async { src to fetchText(src.url) }
            }.awaitAll()
        }

        val candidates = ArrayList<ProxyConfig>()
        val seen = HashSet<String>()
        for ((src, text) in downloads) {
            if (text.isNullOrBlank()) continue
            val parsed = parse(text, src.type)
            // Random quota per source: keeps fresh lists strongly represented
            // and spreads the test budget across many countries.
            for (p in parsed.shuffled(Random.Default).take(src.quota)) {
                if (seen.add("${p.type}:${p.host}:${p.port}")) candidates.add(p)
            }
        }
        val pool = candidates.shuffled(Random.Default)

        if (pool.isEmpty()) {
            onProgress("Gagal mengunduh daftar proxy. Coba lagi.")
            return@withContext emptyList()
        }

        onProgress("Menguji ${pool.size} kandidat proxy…")
        val found = Collections.synchronizedList(ArrayList<ProxyConfig>())
        val done = AtomicInteger()
        val semaphore = Semaphore(PARALLEL_TESTS)

        coroutineScope {
            pool.map { proxy ->
                async {
                    semaphore.withPermit {
                        val latency = test(proxy)
                        if (latency > 0) {
                            found.add(proxy.copy(latencyMs = latency))
                        }
                        val d = done.incrementAndGet()
                        if (d % 50 == 0 || d == pool.size) {
                            onProgress("Menguji proxy… $d/${pool.size} · ${found.size} hidup")
                        }
                    }
                }
            }.awaitAll()
        }

        val result = found.sortedBy { it.latencyMs }.take(MAX_LIVE)
        onProgress("Selesai · ${result.size} proxy hidup masuk pool")
        result
    }

    private fun fetchText(url: String): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 10000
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
        val seen = HashSet<String>()
        for (match in pattern.findAll(text)) {
            val host = match.groupValues[1]
            val port = match.groupValues[2].toIntOrNull() ?: continue
            if (port !in 1..65535) continue
            if (host.split('.').any { (it.toIntOrNull() ?: 999) > 255 }) continue
            if (!seen.add("$host:$port")) continue
            out.add(ProxyConfig(host = host, port = port, type = type))
        }
        return out
    }

    private fun test(proxy: ProxyConfig): Int {
        val start = System.currentTimeMillis()
        var socket: Socket? = null
        return try {
            val s = Socket()
            socket = s
            s.connect(InetSocketAddress(proxy.host, proxy.port), TEST_TIMEOUT_MS)
            s.soTimeout = TEST_TIMEOUT_MS
            s.tcpNoDelay = true
            val ok = when (proxy.type) {
                ProxyType.SOCKS5 -> Socks5.connect(s, "1.1.1.1", 443, proxy.user, proxy.pass)
                ProxyType.HTTP -> HttpProxy.connect(s, "1.1.1.1", 443, proxy.user, proxy.pass)
            }
            if (ok) (System.currentTimeMillis() - start).toInt().coerceAtLeast(1) else -1
        } catch (e: Exception) {
            -1
        } finally {
            runCatching { socket?.close() }
        }
    }
}
