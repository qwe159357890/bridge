package my.bridge.com.bus.amap

import java.io.IOException
import java.util.concurrent.TimeUnit

import android.net.Uri

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

import my.bridge.com.bus.BusAddress
import my.bridge.com.bus.BusAmapStop
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusRouteScheme
import my.bridge.com.bus.BusRouteSegment
import my.bridge.com.bus.BusTip
import my.bridge.com.bus.provider.BusDataException

/**
 * 高德 Web 服务客户端（restapi.amap.com，使用 Web 服务 Key）：
 * 逆地理编码、周边公交站检索、输入提示兜底、公交路径规划兜底。
 */
class AmapWebClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private companion object {
        const val BASE_URL = "https://restapi.amap.com/v3"
        const val BUS_STOP_POI_TYPE = "150700"
    }

    // 通用 GET 请求并解析 JSON
    /**
     * 调用高德 Web 接口并解析为 JSONObject（自动校验 status）
     *
     * @param path 接口路径（相对 /v3）
     * @param params 查询参数（不含 key）
     * @param key 高德 Web 服务 Key
     * @param label 日志标签
     * @return 响应 JSONObject
     */
    private suspend fun get(
        path: String,
        params: Map<String, String>,
        key: String,
        label: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw BusDataException("未配置高德 Web 服务 Key", "AMAP_NO_KEY")
        val builder = Uri.parse(BASE_URL + path).buildUpon()
        params.forEach { (k, v) -> builder.appendQueryParameter(k, v) }
        builder.appendQueryParameter("key", key)
        val request = Request.Builder().url(builder.build().toString()).get().build()
        try {
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                Timber.i("[实时公交] 高德 $label HTTP=${resp.code}")
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                if (body.isBlank()) throw BusDataException("高德接口返回为空", "AMAP_EMPTY")
                val json = JSONObject(body)
                if (json.optString("status") != "1") {
                    val info = json.optString("info").ifBlank { "高德接口失败" }
                    val infoCode = json.optString("infocode")
                    throw BusDataException("高德：$info（$infoCode）", "AMAP_$infoCode")
                }
                json
            }
        } catch (e: BusDataException) {
            throw e
        } catch (e: Exception) {
            throw BusDataException("高德接口调用失败：${e.message}", "AMAP_ERROR")
        }
    }

    // 输入提示
    /**
     * 高德输入提示（地点关键字联想）
     *
     * @param keyword 关键词
     * @param city 城市名
     * @param key 高德 Web 服务 Key
     * @param location 当前位置 "lng,lat"（GCJ02，可空）
     * @return 提示列表
     */
    suspend fun inputTips(
        keyword: String,
        city: String,
        key: String,
        location: String? = null,
    ): List<BusTip> {
        val params = linkedMapOf(
            "keywords" to keyword.trim(),
            "city" to city.trim(),
            "offset" to "10",
            "datatype" to "all",
        )
        if (!location.isNullOrBlank()) params["location"] = location
        val json = get("/assistant/inputtips", params, key, "输入提示")
        val arr = json.optJSONArray("tips") ?: JSONArray()
        val result = ArrayList<BusTip>(arr.length())
        for (i in 0 until arr.length()) {
            val tip = arr.optJSONObject(i) ?: continue
            val name = tip.optString("name").trim()
            if (name.isBlank()) continue
            val point = BusGeo.parseLngLat(tip.optString("location"))
            result.add(
                BusTip(
                    id = tip.optString("id"),
                    name = name,
                    address = tip.optString("address"),
                    district = tip.optString("district"),
                    cityName = optText(tip.opt("city")),
                    lng = point?.lng ?: 0.0,
                    lat = point?.lat ?: 0.0,
                )
            )
        }
        return result
    }

    // 逆地理编码详情（GCJ02）
    /**
     * 高德逆地理编码详情（返回格式化地址、城市、区县，供地图选点回显）
     *
     * @param lat 纬度（GCJ02）
     * @param lng 经度（GCJ02）
     * @param key 高德 Web 服务 Key
     * @return 地址详情；失败返回 null
     */
    suspend fun reverseGeocodeDetail(lat: Double, lng: Double, key: String): BusAddress? {
        return runCatching {
            val json = get(
                "/geocode/regeo",
                linkedMapOf("location" to BusGeo.lngLatString(lat, lng), "extensions" to "base"),
                key,
                "逆地理",
            )
            val regeocode = json.optJSONObject("regeocode")
            val formatted = regeocode?.optString("formatted_address").orEmpty()
                .trim().takeIf { it.isNotBlank() && it != "[]" }.orEmpty()
            val addr = regeocode?.optJSONObject("addressComponent")
            val city = cleanCityName(optText(addr?.opt("city")))
                ?: cleanCityName(optText(addr?.opt("province")))
                ?: ""
            val district = optText(addr?.opt("district"))
            val name = formatted.ifBlank {
                listOf(city, district).filter { it.isNotBlank() }.joinToString("")
            }
            if (name.isBlank()) null else BusAddress(name = name, city = city, district = district)
        }.onFailure { Timber.w("[实时公交] 高德逆地理失败：${it.message}") }.getOrNull()
    }

    // 逆地理编码（GCJ02，仅城市名）
    /**
     * 高德逆地理编码，返回城市名
     *
     * @param lat 纬度（GCJ02）
     * @param lng 经度（GCJ02）
     * @param key 高德 Web 服务 Key
     * @return 清洗后的城市名；失败返回 null
     */
    suspend fun reverseGeocodeCity(lat: Double, lng: Double, key: String): String? {
        val detail = reverseGeocodeDetail(lat, lng, key) ?: return null
        return detail.city.takeIf { it.isNotBlank() }
            ?: detail.name.takeIf { it.isNotBlank() }
    }

    // 周边公交站检索
    /**
     * 高德周边公交站检索（POI 分类码 150700）
     *
     * @param lat 中心点纬度（GCJ02）
     * @param lng 中心点经度（GCJ02）
     * @param key 高德 Web 服务 Key
     * @param radiusMeters 检索半径（米）
     * @return 周边公交站列表
     */
    suspend fun nearbyBusStops(
        lat: Double,
        lng: Double,
        key: String,
        radiusMeters: Int = 1000,
    ): List<BusAmapStop> {
        val json = get(
            "/place/around",
            linkedMapOf(
                "location" to BusGeo.lngLatString(lat, lng),
                "types" to BUS_STOP_POI_TYPE,
                "radius" to radiusMeters.coerceIn(100, 5000).toString(),
                "offset" to "10",
                "page" to "1",
            ),
            key,
            "周边公交站",
        )
        val pois = json.optJSONArray("pois") ?: JSONArray()
        val result = ArrayList<BusAmapStop>(pois.length())
        for (i in 0 until pois.length()) {
            val poi = pois.optJSONObject(i) ?: continue
            val rawName = poi.optString("name").trim()
            if (rawName.isBlank()) continue
            val point = BusGeo.parseLngLat(poi.optString("location")) ?: continue
            val dist = poi.optString("distance").toIntOrNull()
            result.add(
                BusAmapStop(
                    id = poi.optString("id"),
                    name = cleanBusStopName(rawName),
                    lat = point.lat,
                    lng = point.lng,
                    linesSummary = poi.optString("address"),
                    distanceMeters = dist?.takeIf { it > 0 },
                )
            )
        }
        return result
    }

    // 公交路径规划（Web 兜底）
    /**
     * 高德 Web 公交路径规划（/v3/direction/transit/integrated）
     *
     * @param originLngLat 起点 "lng,lat"（GCJ02）
     * @param destLngLat 终点 "lng,lat"（GCJ02）
     * @param cityName 起点城市名
     * @param destCityName 终点城市名（可空）
     * @param key 高德 Web 服务 Key
     * @param originName 起点展示名
     * @param destName 终点展示名
     * @return 换乘方案列表
     */
    suspend fun planTransit(
        originLngLat: String,
        destLngLat: String,
        cityName: String,
        destCityName: String?,
        key: String,
        originName: String,
        destName: String,
    ): List<BusRouteScheme> {
        val params = linkedMapOf(
            "origin" to originLngLat,
            "destination" to destLngLat,
            "city" to cityName,
            "strategy" to "0",
            "nightflag" to "0",
        )
        if (!destCityName.isNullOrBlank()) params["cityd"] = destCityName
        val json = get("/direction/transit/integrated", params, key, "公交算路")
        val transits = json.optJSONObject("route")?.optJSONArray("transits") ?: JSONArray()
        val result = ArrayList<BusRouteScheme>(transits.length())
        for (i in 0 until transits.length()) {
            val transit = transits.optJSONObject(i) ?: continue
            val scheme = parseTransitObject(transit, originName, destName)
            if (scheme != null) result.add(scheme)
        }
        return result
    }

    // 解析高德 Web 算路的单个方案
    private fun parseTransitObject(
        transit: JSONObject,
        originName: String,
        destName: String,
    ): BusRouteScheme? {
        val durationSec = transit.optString("duration").toIntOrNull() ?: 0
        val walkingMeters = transit.optString("walking_distance").toIntOrNull() ?: 0
        val cost = parseCost(transit.opt("cost"))
        val segmentsArr = transit.optJSONArray("segments") ?: JSONArray()
        val segments = ArrayList<BusRouteSegment>()
        val allPoints = ArrayList<BusLatLng>()
        var busCount = 0

        for (i in 0 until segmentsArr.length()) {
            val seg = segmentsArr.optJSONObject(i) ?: continue
            val walkObj = seg.optJSONObject("walking")
            if (walkObj != null) {
                val walkPoints = parseWalkingPoints(walkObj)
                val walkDist = walkObj.optString("distance").toIntOrNull() ?: 0
                val walkDur = walkObj.optString("duration").toIntOrNull() ?: 0
                if (walkDist > 0 || walkPoints.isNotEmpty()) {
                    segments.add(
                        BusRouteSegment(
                            type = "walk",
                            title = "步行 ${walkDist}米",
                            durationSeconds = walkDur,
                            distanceMeters = walkDist,
                            points = walkPoints,
                        )
                    )
                    allPoints.addAll(walkPoints)
                }
            }
            val busObj = seg.optJSONObject("bus")
            val busLines = busObj?.optJSONArray("buslines")
            if (busLines != null && busLines.length() > 0) {
                val line = busLines.optJSONObject(0) ?: continue
                val rawName = line.optString("name").trim()
                val lineName = rawName.substringBefore("(").trim().ifBlank { rawName }
                val lineType = line.optString("type")
                val isSubway = lineType.contains("地铁") || lineName.contains("地铁") ||
                    lineName.contains("号线")
                val depName = line.optJSONObject("departure_stop")?.optString("name").orEmpty()
                val arrName = line.optJSONObject("arrival_stop")?.optString("name").orEmpty()
                val depPoint = BusGeo.parseLngLat(line.optJSONObject("departure_stop")?.optString("location"))
                val arrPoint = BusGeo.parseLngLat(line.optJSONObject("arrival_stop")?.optString("location"))
                var points = BusGeo.parsePolyline(line.optString("polyline"))
                if (points.isEmpty()) {
                    points = listOfNotNull(depPoint, arrPoint)
                }
                val dur = line.optString("duration").toIntOrNull() ?: 0
                val dist = line.optString("distance").toIntOrNull() ?: 0
                val via = line.optString("via_num").toIntOrNull() ?: 0
                segments.add(
                    BusRouteSegment(
                        type = if (isSubway) "subway" else "bus",
                        title = lineName,
                        lineName = lineName,
                        startName = depName,
                        endName = arrName,
                        durationSeconds = dur,
                        distanceMeters = dist,
                        viaStops = via,
                        points = points,
                    )
                )
                allPoints.addAll(points)
                busCount++
            }
        }
        if (segments.isEmpty()) return null
        val durationMinutes = ((durationSec + 59) / 60).coerceAtLeast(1)
        return BusRouteScheme(
            title = buildRouteTitle(segments),
            durationMinutes = durationMinutes,
            walkingMeters = walkingMeters,
            costYuan = cost,
            transferCount = (busCount - 1).coerceAtLeast(0),
            segments = segments,
            allPoints = allPoints,
            originName = originName,
            destName = destName,
        )
    }

    // 拼接步行折线点
    private fun parseWalkingPoints(walkObj: JSONObject): List<BusLatLng> {
        val steps = walkObj.optJSONArray("steps") ?: return emptyList()
        val points = ArrayList<BusLatLng>()
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            points.addAll(BusGeo.parsePolyline(step.optString("polyline")))
        }
        return points
    }

    // 解析高德费用字段（兼容字符串或对象）
    private fun parseCost(value: Any?): String {
        return when (value) {
            is String -> value.trim()
            is JSONObject -> value.optString("transit_fee").ifBlank { value.optString("duration") }
            is Number -> value.toString()
            else -> ""
        }
    }

    // 构造方案标题
    private fun buildRouteTitle(segments: List<BusRouteSegment>): String {
        val busNames = segments.filter { it.type != "walk" }.map { it.lineName }.filter { it.isNotBlank() }
        if (busNames.isEmpty()) return "步行方案"
        return if (busNames.size <= 1) "${busNames.first()} 直达" else "${busNames.joinToString(" ➔ ")} · ${busNames.size - 1}次换乘"
    }

    // 提取 JSON 字段文本（兼容数组）
    private fun optText(value: Any?): String {
        return when (value) {
            is String -> value.trim().takeIf { it != "[]" } ?: ""
            is JSONArray -> value.optString(0).trim().takeIf { it != "[]" } ?: ""
            else -> ""
        }
    }

    // 清洗城市名
    private fun cleanCityName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var name = raw.trim()
        val suffixes = listOf("特别行政区", "自治州", "地区", "盟", "市", "省")
        for (suffix in suffixes) {
            if (name.length > suffix.length && name.endsWith(suffix)) {
                name = name.dropLast(suffix.length)
                break
            }
        }
        return name.ifBlank { null }
    }

    // 清洗高德公交站名后缀
    /**
     * 清洗高德公交站名后缀（如「XX(公交站)」→「XX」）
     *
     * @param rawName 原始站名
     * @return 清洗后的站名
     */
    fun cleanBusStopName(rawName: String): String {
        val trimmed = rawName.trim()
        return trimmed
            .removeSuffix("(公交站)")
            .removeSuffix("（公交站）")
            .trim()
            .ifEmpty { trimmed }
    }
}
