package com.wlinus.photobound

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Optional reverse geocoding with the same output rules as the Windows build:
 * road + house number, district, city, province and country. Street/community
 * level entries are filtered out.
 *
 * The primary OSM endpoint (Nominatim) is not reachable from some networks, so
 * Photon (also OSM based) is tried first and Nominatim remains as a fallback.
 */
object ReverseGeocoder {

    data class Result(
        val label: String,
        val source: String = "",
        val error: String = ""
    )

    private val USER_AGENT =
        "PhotoBound/${AppInfo.VERSION} (Android photo framing app; ${AppInfo.AUTHOR_EMAIL})"

    private val ADMIN_FIELDS = listOf(
        "city_district", "district", "county", "city", "state", "province", "region", "country"
    )
    private val STREET_LEVEL_SUFFIXES = listOf(
        "街道", "镇", "乡", "苏木", "社区", "街区", "小区", "村", "嘎查"
    )
    private val PROVINCE_SUFFIXES = listOf("省", "自治区", "特别行政区")
    private val CITY_SUFFIXES = listOf("市", "自治州", "地区", "盟")

    private var cacheFile: File? = null
    private var cache: MutableMap<String, String>? = null
    private var lastNominatim = 0L

    fun reverse(context: Context, lat: Double, lon: Double, amapKey: String = ""): String =
        reverseDetailed(context, lat, lon, amapKey).label

    fun reverseDetailed(
        context: Context,
        lat: Double,
        lon: Double,
        amapKey: String = ""
    ): Result {
        synchronized(this) {
            prepare(context)
            val coordinate = String.format(Locale.US, "%.6f,%.6f", lat, lon)
            val key = amapKey.trim()
            val errors = mutableListOf<String>()

            if (key.isNotEmpty()) {
                val amapCacheKey = "amap:$coordinate"
                cache?.get(amapCacheKey)?.let { return Result(it, "高德缓存") }
                val amap = amapReverse(lat, lon, key)
                if (amap.label.isNotEmpty()) {
                    cache?.put(amapCacheKey, amap.label)
                    saveCache()
                    return amap
                }
                errors.add(amap.error.ifBlank { "高德未返回地址" })
            }

            val osmKey = "osm:$coordinate"
            cache?.get(osmKey)?.let { return Result(it, "OSM 缓存") }

            val photon = photonReverse(lat, lon)
            if (photon.label.isNotEmpty()) {
                cache?.put(osmKey, photon.label)
                saveCache()
                return photon
            }
            errors.add(photon.error.ifBlank { "Photon 未返回地址" })

            val nominatim = nominatimReverse(lat, lon)
            if (nominatim.label.isNotEmpty()) {
                cache?.put(osmKey, nominatim.label)
                saveCache()
                return nominatim
            }
            errors.add(nominatim.error.ifBlank { "Nominatim 未返回地址" })

            return Result("", "", errors.joinToString("；"))
        }
    }

    private fun prepare(context: Context) {
        if (cache != null) return
        cacheFile = File(context.filesDir, "geocode_cache.json")
        val loaded = mutableMapOf<String, String>()
        try {
            val file = cacheFile
            if (file != null && file.exists()) {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = root.opt(key)
                    if (value is String) loaded[key] = value
                }
            }
        } catch (_: Exception) {
            // Ignore a corrupt cache.
        }
        cache = loaded
    }

    private fun saveCache() {
        try {
            val file = cacheFile ?: return
            val root = JSONObject()
            cache?.forEach { (key, value) -> root.put(key, value) }
            file.writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
            // Geocoding still works without persistence.
        }
    }

    // ------------------------------------------------------------------
    // OpenStreetMap / Nominatim
    // ------------------------------------------------------------------
    private fun photonReverse(lat: Double, lon: Double): Result {
        val params = buildString {
            append("lat=").append(String.format(Locale.US, "%.6f", lat))
            append("&lon=").append(String.format(Locale.US, "%.6f", lon))
            append("&limit=1")
        }
        val response = fetch(
            "https://photon.komoot.io/reverse?$params",
            mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json")
        )
        val body = response.body
        if (body.isNullOrEmpty()) {
            return Result("", "Photon", response.error.ifBlank { "Photon 无响应" })
        }
        return try {
            val label = photonLabel(JSONObject(body))
            if (label.isNotEmpty()) {
                Result(label, "Photon / OpenStreetMap")
            } else {
                Result("", "Photon", "Photon 未找到匹配地址")
            }
        } catch (_: Exception) {
            Result("", "Photon", "Photon 返回数据解析失败")
        }
    }

    internal fun photonLabel(data: JSONObject): String {
        val features = data.optJSONArray("features") ?: return ""
        if (features.length() == 0) return ""
        val properties = features.optJSONObject(0)?.optJSONObject("properties") ?: return ""

        val state = str(properties, "state")
        val city = str(properties, "city")
        val county = str(properties, "county")
        val locality = str(properties, "locality")
        var street = str(properties, "street")
        if (street.isEmpty() && str(properties, "osm_key") == "highway") {
            street = str(properties, "name")
        }

        val adminPrefixes = listOf(state, city, county, locality)
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
        for (admin in adminPrefixes) {
            if (street.startsWith(admin)) {
                street = street.removePrefix(admin).trim()
            }
        }

        var district = ""
        for (candidate in listOf(county, locality)) {
            if (candidate.isNotEmpty() && !candidate.endsWithAny(STREET_LEVEL_SUFFIXES)) {
                district = candidate
                break
            }
        }
        if (district.isEmpty()) {
            val prefix = districtPrefix(street)
            if (prefix.isNotEmpty()) {
                district = prefix
                street = street.removePrefix(prefix).trim()
            }
        }
        if (district.isEmpty()) {
            val candidate = str(properties, "district")
            if (candidate.isNotEmpty() && !candidate.endsWithAny(STREET_LEVEL_SUFFIXES)) {
                district = candidate
            }
        }
        for (admin in adminPrefixes) {
            if (street.startsWith(admin)) {
                street = street.removePrefix(admin).trim()
            }
        }

        val road = street.trim(' ', ',', '，')
        val number = str(properties, "housenumber")
        val roadLabel = when {
            road.isEmpty() -> ""
            number.isEmpty() || road.endsWith(number) -> road
            else -> "$road $number"
        }
        val parts = mutableListOf<String>()
        if (roadLabel.isNotEmpty()) parts.add(roadLabel)
        if (district.isNotEmpty()) parts.add(district)
        if (city.isNotEmpty()) parts.add(city)
        if (state.isNotEmpty()) parts.add(state)
        val country = str(properties, "country")
        if (country.isNotEmpty()) parts.add(country)
        return joinParts(parts)
    }

    private fun districtPrefix(text: String): String {
        if (text.isEmpty()) return ""
        val match = Regex("^(.{1,12}?(?:自治县|自治旗|新区|区|县|旗))").find(text) ?: return ""
        val candidate = match.groupValues[1]
        return if (candidate.length < text.length) candidate else ""
    }

    // ------------------------------------------------------------------
    // Nominatim fallback
    // ------------------------------------------------------------------
    private fun nominatimReverse(lat: Double, lon: Double): Result {
        val params = buildString {
            append("format=jsonv2")
            append("&lat=").append(String.format(Locale.US, "%.6f", lat))
            append("&lon=").append(String.format(Locale.US, "%.6f", lon))
            append("&zoom=18&addressdetails=1&accept-language=zh-CN")
        }
        val url = "https://nominatim.openstreetmap.org/reverse?$params"
        val wait = 1000L - (System.currentTimeMillis() - lastNominatim)
        if (wait > 0) {
            try {
                Thread.sleep(wait)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return Result("", "Nominatim", "位置请求已取消")
            }
        }
        return try {
            val response = fetch(
                url,
                mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept-Language" to "zh-CN",
                    "Accept" to "application/json"
                )
            )
            val body = response.body
            if (body.isNullOrEmpty()) {
                Result("", "Nominatim", response.error.ifBlank { "Nominatim 无响应" })
            } else {
                val label = nominatimLabel(JSONObject(body))
                if (label.isNotEmpty()) {
                    Result(label, "Nominatim / OpenStreetMap")
                } else {
                    Result("", "Nominatim", "Nominatim 未找到匹配地址")
                }
            }
        } catch (_: Exception) {
            Result("", "Nominatim", "Nominatim 返回数据解析失败")
        } finally {
            lastNominatim = System.currentTimeMillis()
        }
    }

    internal fun nominatimLabel(data: JSONObject): String {
        val address = data.optJSONObject("address") ?: JSONObject()
        val road = str(address, "road").ifEmpty { str(address, "pedestrian") }
            .ifEmpty { str(address, "footway") }
            .ifEmpty { str(address, "path") }
            .ifEmpty { str(address, "square") }
        val number = str(address, "house_number")
        val roadLabel = if (road.isNotEmpty()) "$road $number".trim() else ""

        val adminNames = mutableSetOf<String>()
        for (field in ADMIN_FIELDS) {
            val value = str(address, field)
            if (value.isNotEmpty()) adminNames.add(value)
        }

        val parts = mutableListOf<String>()
        if (roadLabel.isNotEmpty()) parts.add(roadLabel)
        val display = str(data, "display_name")
        if (display.isNotEmpty()) {
            for (raw in display.split(",")) {
                val piece = raw.trim()
                if (piece.isEmpty()) continue
                if (piece.all { it.isDigit() } && piece.length in 4..6) continue
                if (road.isNotEmpty() && piece == road) continue
                if (road.isNotEmpty() && piece.startsWith(road)) {
                    val suffix = piece.substring(road.length).trim()
                    if (suffix.isNotEmpty() && number.isEmpty() && suffix.any { it.isDigit() }) {
                        if (parts.isNotEmpty()) parts[0] = piece
                        continue
                    }
                    if (suffix.isEmpty() || piece.endsWithAny(STREET_LEVEL_SUFFIXES)) continue
                }
                if (piece.endsWithAny(STREET_LEVEL_SUFFIXES)) continue
                if (piece in adminNames ||
                    piece.endsWithAny(PROVINCE_SUFFIXES) ||
                    piece.endsWithAny(CITY_SUFFIXES) ||
                    piece.endsWith("国")
                ) {
                    if (piece !in parts) parts.add(piece)
                }
            }
        }
        if (parts.size > (if (roadLabel.isNotEmpty()) 1 else 0)) {
            return joinParts(parts)
        }

        val fallback = mutableListOf<String>()
        if (roadLabel.isNotEmpty()) fallback.add(roadLabel)
        for (field in ADMIN_FIELDS) {
            val value = str(address, field)
            if (value.isNotEmpty()) fallback.add(value)
        }
        return joinParts(fallback)
    }

    // ------------------------------------------------------------------
    // Amap
    // ------------------------------------------------------------------
    private fun amapReverse(lat: Double, lon: Double, key: String): Result {
        val gcj = wgs84ToGcj02(lat, lon)
        val params = buildString {
            append("key=").append(URLEncoder.encode(key, "UTF-8"))
            append("&location=").append(
                String.format(Locale.US, "%.6f,%.6f", gcj.second, gcj.first)
            )
            append("&extensions=all&output=JSON")
        }
        return try {
            val response = fetch(
                "https://restapi.amap.com/v3/geocode/regeo?$params",
                mapOf("User-Agent" to USER_AGENT, "Accept" to "application/json")
            )
            val body = response.body
            if (body.isNullOrEmpty()) {
                Result("", "高德", response.error.ifBlank { "高德无响应" })
            } else {
                val data = JSONObject(body)
                if (str(data, "status") != "1") {
                    val info = str(data, "info").ifBlank { "状态 ${str(data, "status")}" }
                    Result("", "高德", "高德：$info")
                } else {
                    val label = amapLabel(data)
                    if (label.isNotEmpty()) {
                        Result(label, "高德")
                    } else {
                        Result("", "高德", "高德未找到匹配地址")
                    }
                }
            }
        } catch (_: Exception) {
            Result("", "高德", "高德返回数据解析失败")
        }
    }

    internal fun amapLabel(data: JSONObject): String {
        if (str(data, "status") != "1") return ""
        val regeocode = data.optJSONObject("regeocode") ?: return ""
        val component = regeocode.optJSONObject("addressComponent") ?: return ""
        val parts = mutableListOf<String>()
        val streetNumber = component.optJSONObject("streetNumber")
        if (streetNumber != null) {
            val street = str(streetNumber, "street")
            val number = str(streetNumber, "number")
            if (street.isNotEmpty()) parts.add("$street $number".trim())
        }
        for (field in listOf("district", "city", "province", "country")) {
            val value = str(component, field)
            if (value.isNotEmpty()) parts.add(value)
        }
        return joinParts(parts)
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------
    private data class HttpText(val body: String?, val code: Int, val error: String)

    private fun fetch(url: String, headers: Map<String, String> = emptyMap()): HttpText {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = true
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = try {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText().take(120) }
                } catch (_: Exception) {
                    null
                }
                val suffix = if (detail.isNullOrBlank()) "" else
                    "（${detail.replace(Regex("\\s+"), " ")}）"
                HttpText(null, code, "HTTP $code$suffix")
            } else {
                HttpText(
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() },
                    code,
                    ""
                )
            }
        } catch (_: SocketTimeoutException) {
            HttpText(null, -1, "连接超时")
        } catch (_: UnknownHostException) {
            HttpText(null, -1, "无法连接网络（域名解析失败）")
        } catch (_: SSLException) {
            HttpText(null, -1, "HTTPS 连接失败")
        } catch (error: Exception) {
            HttpText(null, -1, "网络请求失败：${error.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun str(obj: JSONObject, field: String): String {
        val value = obj.opt(field) ?: return ""
        if (value == JSONObject.NULL) return ""
        return value.toString().replace("\u0000", "").trim()
    }

    private fun joinParts(parts: List<String>, limit: Int = 7): String {
        val unique = mutableListOf<String>()
        for (raw in parts) {
            val part = raw.trim().trim(',')
            if (part.isNotEmpty() && part !in unique) unique.add(part)
            if (unique.size >= limit) break
        }
        return unique.joinToString(", ")
    }

    private fun String.endsWithAny(suffixes: List<String>): Boolean =
        suffixes.any { endsWith(it) }

    private fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        if (lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271) {
            return Pair(lat, lon)
        }
        var dLat = transformLat(lon - 105.0, lat - 35.0)
        var dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * Math.PI
        var magic = sin(radLat)
        magic = 1 - 0.00669342162296594323 * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((6335552.717000426 / (magic * sqrtMagic)) * Math.PI)
        dLon = (dLon * 180.0) / ((6378245.0 / sqrtMagic * cos(radLat)) * Math.PI)
        return Pair(lat + dLat, lon + dLon)
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * Math.PI) + 40.0 * sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * Math.PI) + 320.0 * sin(y * Math.PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * Math.PI) + 20.0 * sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * Math.PI) + 40.0 * sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * Math.PI) + 300.0 * sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
        return ret
    }
}
