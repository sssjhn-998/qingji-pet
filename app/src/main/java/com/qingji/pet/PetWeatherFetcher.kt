package com.qingji.pet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PetWeatherInfo(
    val city: String,
    val weather: String,
    val temperatureC: String,
    val humidity: String,
) {
    fun toShortLine(): String {
        val icon = when {
            "晴" in weather -> "☀️"
            "雨" in weather -> "🌧️"
            "雪" in weather -> "❄️"
            "雾" in weather || "霾" in weather -> "🌫️"
            "阴" in weather -> "☁️"
            else -> "🌤️"
        }
        return "$icon $city $weather ${temperatureC}°C"
    }
}

/**
 * 国内免密钥实时天气获取器（全 HTTPS，30 分钟缓存）：
 * 1. 自动通过 IP 获取所在城市（pconline / ipinfo 容灾，默认回退北京）；
 * 2. 通过 uapis.cn 免费 HTTPS 天气接口拉取当前天气与温度。
 */
object PetWeatherFetcher {
    @Volatile
    private var cached: PetWeatherInfo? = null
    @Volatile
    private var cachedAtMillis: Long = 0L
    private const val CACHE_TTL_MS = 30 * 60_000L

    suspend fun getWeather(forceRefresh: Boolean = false): PetWeatherInfo? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val prev = cached
        if (!forceRefresh && prev != null && now - cachedAtMillis < CACHE_TTL_MS) {
            return@withContext prev
        }
        val city = detectCityName() ?: "北京"
        val fetched = fetchCityWeather(city) ?: if (city != "北京") fetchCityWeather("北京") else null
        if (fetched != null) {
            cached = fetched
            cachedAtMillis = now
        }
        fetched ?: prev
    }

    private fun detectCityName(): String? {
        // 1) 优先国内 pconline IP 归属地（~0.7s）
        try {
            val raw = httpGet("https://whois.pconline.com.cn/ipJson.jsp?json=true", charset = "GBK", timeoutMs = 4500)
            if (raw != null) {
                val json = JSONObject(raw.trim())
                val city = json.optString("city").trim().removeSuffix("市")
                if (city.isNotBlank()) return city
                val pro = json.optString("pro").trim().removeSuffix("省").removeSuffix("市")
                if (pro.isNotBlank()) return pro
            }
        } catch (_: Exception) {}

        // 2) 备用 ipinfo.io
        try {
            val raw = httpGet("https://ipinfo.io/json", charset = "UTF-8", timeoutMs = 4500)
            if (raw != null) {
                val city = JSONObject(raw.trim()).optString("city").trim()
                if (city.isNotBlank()) return city
            }
        } catch (_: Exception) {}

        return null
    }

    private fun fetchCityWeather(city: String): PetWeatherInfo? {
        return try {
            val enc = URLEncoder.encode(city, "UTF-8")
            val raw = httpGet("https://uapis.cn/api/v1/misc/weather?city=$enc", charset = "UTF-8", timeoutMs = 7000)
                ?: return null
            val json = JSONObject(raw.trim())
            val weather = json.optString("weather").trim()
            if (weather.isBlank()) return null
            val cityName = json.optString("city").trim().ifBlank { city }.removeSuffix("市")
            val temp = json.opt("temperature")?.toString()?.trim().orEmpty()
            val humidity = json.opt("humidity")?.toString()?.trim().orEmpty()
            PetWeatherInfo(
                city = cityName,
                weather = weather,
                temperatureC = temp.ifBlank { "--" },
                humidity = humidity,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(urlStr: String, charset: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", "QingJiPet/1.0")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(java.nio.charset.Charset.forName(charset)).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
