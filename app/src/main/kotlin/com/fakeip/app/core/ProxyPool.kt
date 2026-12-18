package com.fakeip.app.core

import kotlin.random.Random

/**
 * Pool for "Mode IP Acak": every saved server plus the live proxies from the
 * last scan, deduplicated and shuffled. The proxy that is currently selected
 * is moved to the back so a rotation picks a different exit IP whenever any
 * other candidate exists.
 */
fun randomProxyPool(
    saved: List<ProxyConfig>,
    scanned: List<ProxyConfig>,
    current: ProxyConfig?,
): List<ProxyConfig> {
    val seen = HashSet<String>()
    val all = ArrayList<ProxyConfig>()
    for (p in saved + scanned) {
        if (p.host.isBlank() || p.port !in 1..65535) continue
        if (seen.add("${p.type}:${p.host}:${p.port}")) all.add(p)
    }
    if (all.size <= 1) return all
    val fresh = all.filter { !sameProxy(it, current) }.shuffled(Random.Default)
    val rest = all.filter { sameProxy(it, current) }
    return fresh + rest
}
