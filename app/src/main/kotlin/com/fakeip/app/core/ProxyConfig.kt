package com.fakeip.app.core

import org.json.JSONObject

enum class ProxyType {
    SOCKS5,
    HTTP;

    val label: String
        get() = if (this == SOCKS5) "SOCKS5" else "HTTP"
}

data class ProxyConfig(
    val host: String,
    val port: Int,
    val type: ProxyType = ProxyType.SOCKS5,
    val name: String = "",
    val user: String = "",
    val pass: String = "",
    val country: String = "",
    val latencyMs: Int = 0,
) {
    val label: String
        get() = name.ifBlank { "$host:$port" }

    val endpoint: String
        get() = "$host:$port"

    fun toJson(): JSONObject = JSONObject().apply {
        put("host", host)
        put("port", port)
        put("type", type.name)
        put("name", name)
        put("user", user)
        put("pass", pass)
        put("country", country)
        put("latency", latencyMs)
    }

    companion object {
        fun fromJson(o: JSONObject): ProxyConfig = ProxyConfig(
            host = o.optString("host"),
            port = o.optInt("port", 1080),
            type = runCatching { ProxyType.valueOf(o.optString("type", "SOCKS5")) }
                .getOrDefault(ProxyType.SOCKS5),
            name = o.optString("name"),
            user = o.optString("user"),
            pass = o.optString("pass"),
            country = o.optString("country"),
            latencyMs = o.optInt("latency", 0),
        )
    }
}

/** True when both configs point at the same proxy endpoint (credentials and latency ignored). */
fun sameProxy(a: ProxyConfig?, b: ProxyConfig?): Boolean =
    a != null && b != null && a.host == b.host && a.port == b.port && a.type == b.type
