package com.qingji.pet

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class PetWeatherInfo(
    val city: String,
    val weather: String,
    val temperatureC: String,
    val humidity: String,
    val fromGps: Boolean = false,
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
        val tempInt = temperatureC.toDoubleOrNull()?.toInt()
        val advice = when {
            "雨" in weather -> "出门记得带伞"
            "雪" in weather -> "下雪路滑注意保暖"
            "雾" in weather || "霾" in weather -> "外出建议戴口罩"
            tempInt != null && tempInt <= 5 -> "天冷记得多穿衣"
            tempInt != null && tempInt <= 15 -> "微凉记得添件外套"
            tempInt != null && tempInt >= 28 -> "偏热注意防晒补水"
            else -> "温度舒适适合散步"
        }
        return "$icon $city $weather ${temperatureC}°C · $advice"
    }
}

/**
 * 实时定位 + 国内免密钥天气推荐器（全 HTTPS，30 分钟缓存）：
 * 1. 优先使用手机真实定位（ACCESS_COARSE_LOCATION + LocationManager + Geocoder）精准识别所在城市/区县；
 * 2. 未授予定位权限时自动降级为国内 IP 归属地定位（pconline / ipinfo）；
 * 3. 通过 uapis.cn 免费 HTTPS 天气接口拉取当前天气温度，并生成穿衣/带伞贴心推荐。
 */
object PetWeatherFetcher {
    @Volatile
    private var cached: PetWeatherInfo? = null
    @Volatile
    private var cachedAtMillis: Long = 0L
    private const val CACHE_TTL_MS = 30 * 60_000L

    suspend fun getWeather(context: Context, forceRefresh: Boolean = false): PetWeatherInfo? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val prev = cached
        if (!forceRefresh && prev != null && now - cachedAtMillis < CACHE_TTL_MS) {
            return@withContext prev
        }
        val gpsCity = detectCityByDeviceLocation(context)
        val city = gpsCity ?: detectCityByIp() ?: "北京"
        val fetched = fetchCityWeather(city, fromGps = gpsCity != null)
            ?: if (city != "北京") fetchCityWeather("北京", fromGps = false) else null
        if (fetched != null) {
            cached = fetched
            cachedAtMillis = now
        }
        fetched ?: prev
    }

    @Suppress("DEPRECATION")
    private fun detectCityByDeviceLocation(context: Context): String? {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )
            var best: Location? = null
            for (p in providers) {
                val loc = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } ?: continue
                if (best == null || loc.time > best.time) best = loc
            }
            val loc = best ?: return null
            val geocoder = Geocoder(context, Locale.CHINA)
            val addrs = geocoder.getFromLocation(loc.latitude, loc.longitude, 1)
            val addr = addrs?.firstOrNull() ?: return null
            val city = addr.locality?.trim()?.removeSuffix("市")
                ?.takeIf { it.isNotBlank() }
                ?: addr.adminArea?.trim()?.removeSuffix("省")?.removeSuffix("市")
                    ?.takeIf { it.isNotBlank() }
            city
        } catch (_: Exception) {
            null
        }
    }

    private fun detectCityByIp(): String? {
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

        try {
            val raw = httpGet("https://ipinfo.io/json", charset = "UTF-8", timeoutMs = 4500)
            if (raw != null) {
                val city = JSONObject(raw.trim()).optString("city").trim()
                if (city.isNotBlank()) return city
            }
        } catch (_: Exception) {}

        return null
    }

    private fun fetchCityWeather(city: String, fromGps: Boolean): PetWeatherInfo? {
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
                fromGps = fromGps,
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
