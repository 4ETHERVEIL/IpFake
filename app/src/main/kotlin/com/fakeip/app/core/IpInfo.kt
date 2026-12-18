package com.fakeip.app.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class IpInfo(
    val ip: String,
    val country: String = "",
    val countryCode: String = "",
    val city: String = "",
    val isp: String = "",
) {
    val flag: String
        get() = countryCode.toFlagEmoji()

    val place: String
        get() = listOf(city, country).filter { it.isNotBlank() }.joinToString(", ")
}

fun String.toFlagEmoji(): String {
    if (length != 2) return ""
    val sb = StringBuilder()
    for (c in uppercase()) {
        if (c in 'A'..'Z') {
            sb.appendCodePoint(0x1F1E6 + (c - 'A'))
        }
    }
    return sb.toString()
}

/**
 * Looks up the public IP. When the VPN is up this request travels through the
 * tunnel, so the answer is the proxy's address.
 */
object IpInfoClient {

    fun fetch(): IpInfo? {
        return fetchIpApi() ?: fetchIpify()
    }

    private fun fetchIpApi(): IpInfo? {
        return try {
            val conn = URL("http://ip-api.com/json/?fields=status,message,country,countryCode,city,isp,query")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "FakeIP/1.0")
            conn.requestMethod = "GET"
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val obj = JSONObject(body)
            if (obj.optString("status") != "success") return null
            val ip = obj.optString("query")
            if (ip.isBlank()) return null
            IpInfo(
                ip = ip,
                country = obj.optString("country"),
                countryCode = obj.optString("countryCode"),
                city = obj.optString("city"),
                isp = obj.optString("isp"),
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun fetchIpify(): IpInfo? {
        return try {
            val conn = URL("https://api.ipify.org?format=json").openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val ip = JSONObject(body).optString("ip")
            if (ip.isBlank()) null else IpInfo(ip = ip)
        } catch (e: Exception) {
            null
        }
    }
}
