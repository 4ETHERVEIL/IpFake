package com.fakeip.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small SharedPreferences wrapper. Everything the UI and the VPN service need
 * to agree on lives here.
 */
class Prefs private constructor(ctx: Context) {

    private val sp = ctx.applicationContext.getSharedPreferences("fakeip", Context.MODE_PRIVATE)

    var blockIpv6: Boolean
        get() = sp.getBoolean("block_ipv6", true)
        set(value) = sp.edit().putBoolean("block_ipv6", value).apply()

    var autoConnect: Boolean
        get() = sp.getBoolean("auto_connect", false)
        set(value) = sp.edit().putBoolean("auto_connect", value).apply()

    /** "Mode IP Acak": each new connection picks a random live proxy. */
    var randomIp: Boolean
        get() = sp.getBoolean("random_ip", false)
        set(value) = sp.edit().putBoolean("random_ip", value).apply()

    var dnsUpstream: String
        get() = sp.getString("dns_upstream", "1.1.1.1") ?: "1.1.1.1"
        set(value) = sp.edit().putString("dns_upstream", value.trim()).apply()

    var mtu: Int
        get() = sp.getInt("mtu", 1500)
        set(value) = sp.edit().putInt("mtu", value.coerceIn(1280, 1500)).apply()

    var selected: ProxyConfig?
        get() = sp.getString("selected", null)?.let {
            runCatching { ProxyConfig.fromJson(JSONObject(it)) }.getOrNull()
        }
        set(value) = sp.edit().putString("selected", value?.toJson()?.toString()).apply()

    var lastPublicIp: String
        get() = sp.getString("last_public_ip", "") ?: ""
        set(value) = sp.edit().putString("last_public_ip", value).apply()

    var lastOriginalIp: String
        get() = sp.getString("last_original_ip", "") ?: ""
        set(value) = sp.edit().putString("last_original_ip", value).apply()

    fun servers(): MutableList<ProxyConfig> = parseList(sp.getString("servers", null))

    fun saveServers(list: List<ProxyConfig>) {
        sp.edit().putString("servers", encodeList(list)).apply()
    }

    /**
     * Persisted pool of live proxies from the last scan. Kept separate from the
     * saved server list so 100+ candidates do not clutter the UI; Mode IP Acak
     * draws from [servers] + this pool + the latest in-memory scan results.
     */
    fun proxyPool(): List<ProxyConfig> = parseList(sp.getString("proxy_pool", null))

    fun saveProxyPool(list: List<ProxyConfig>) {
        sp.edit().putString("proxy_pool", encodeList(list)).apply()
    }

    private fun encodeList(list: List<ProxyConfig>): String {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    private fun parseList(raw: String?): MutableList<ProxyConfig> {
        if (raw == null) return mutableListOf()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val out = mutableListOf<ProxyConfig>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val p = runCatching { ProxyConfig.fromJson(obj) }.getOrNull() ?: continue
            if (p.host.isNotBlank() && p.port > 0) out.add(p)
        }
        return out
    }

    fun addServer(proxy: ProxyConfig) {
        val list = servers()
        list.removeAll { it.host == proxy.host && it.port == proxy.port && it.type == proxy.type }
        list.add(0, proxy)
        saveServers(list)
    }

    fun removeServer(proxy: ProxyConfig) {
        val list = servers()
        list.removeAll { it.host == proxy.host && it.port == proxy.port && it.type == proxy.type }
        saveServers(list)
        if (selected?.let { it.host == proxy.host && it.port == proxy.port && it.type == proxy.type } == true) {
            selected = null
        }
    }

    companion object {
        @Volatile private var instance: Prefs? = null

        fun get(ctx: Context): Prefs {
            return instance ?: synchronized(this) {
                instance ?: Prefs(ctx).also { instance = it }
            }
        }
    }
}
