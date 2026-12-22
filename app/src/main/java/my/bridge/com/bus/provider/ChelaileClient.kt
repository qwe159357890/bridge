package my.bridge.com.bus.provider

import java.io.IOException
import java.util.concurrent.TimeUnit

import android.content.Context
import android.net.Uri

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

import my.bridge.com.bus.BusCity

/**
 * 车来了数据源异常（带错误码与中文提示）。
 */
class BusDataException(
    message: String,
    val code: String = "",
) : Exception(message)

/**
 * 车来了全国实时公交直连客户端（参考 Trackr v0.1.13 协议，用 OkHttp + org.json 重写）。
 * 负责域名轮换、请求参数签名、加解密、响应解析与错误归类。
 */
class ChelaileClient {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(ChelaileConfig.CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(ChelaileConfig.READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // 统一请求执行（域名轮换 + 签名 + 加解密）
    /**
     * 执行车来了 GET 请求并返回 data JSONObject
     *
     * @param context 应用上下文
     * @param path 接口路径（相对域名，以 / 开头）
     * @param params 业务参数
     * @param encrypted 是否加密接口（响应走信封解析/解密）
     * @param sign 是否计算 cryptoSign（加密接口必签）
     * @param label 日志标签（中文接口名）
     * @return 响应 data 对应的 JSONObject
     */
    private suspend fun request(
        context: Context,
        path: String,
        params: Map<String, String>,
        encrypted: Boolean,
        sign: Boolean = encrypted,
        label: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val domains = ChelaileConfig.domains(context)
        var lastError: Exception? = null
        for (domain in domains) {
            val started = System.currentTimeMillis()
            try {
                val signedParams = LinkedHashMap(params)
                if (sign) {
                    signedParams["cryptoSign"] = ChelaileCrypto.cryptoSign(signedParams)
                }
                val urlBuilder = Uri.parse(domain + path).buildUpon()
                signedParams.forEach { (k, v) -> urlBuilder.appendQueryParameter(k, v) }
                val url = urlBuilder.build().toString()
                val reqBuilder = Request.Builder().url(url).get()
                ChelaileConfig.REQUEST_HEADERS.forEach { (k, v) -> reqBuilder.header(k, v) }
                // 不声明 Accept-Encoding: br，交给 OkHttp 自动协商 gzip
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val cost = System.currentTimeMillis() - started
                    val host = Uri.parse(domain).host ?: domain
                    Timber.i("[实时公交] 请求 $label 域名=$host HTTP=${resp.code} 耗时=${cost}ms")
                    if (!resp.isSuccessful) {
                        if (resp.code >= 500) {
                            throw IOException("HTTP ${resp.code}")
                        }
                        throw BusDataException("数据源请求失败（HTTP ${resp.code}）", "HTTP_${resp.code}")
                    }
                    if (body.isBlank()) {
                        throw BusDataException("数据源返回为空", "EMPTY_BODY")
                    }
                    val result = if (encrypted) {
                        ChelaileCrypto.extractEnvelopeDataJson(body)
                    } else {
                        ChelaileCrypto.parsePlainJson(body)
                    }
                    return@withContext result
                }
            } catch (e: Exception) {
                lastError = e
                val host = Uri.parse(domain).host ?: domain
                Timber.w("[实时公交] 请求 $label 域名=$host 失败：${e.message}")
                // 协议/业务类错误不换域名重试，直接上抛
                if (e is BusDataException) throw e
            }
        }
        throw lastError ?: BusDataException("车来了数据源不可用", "NO_DOMAIN")
    }

    // 获取城市列表
    /**
     * 获取车来了支持的城市列表（明文接口）
     *
     * @param context 应用上下文
     * @return 城市列表
     */
    suspend fun fetchCities(context: Context): List<BusCity> {
        val params = ChelaileConfig.params(context)
        val json = request(
            context = context,
            path = ChelaileConfig.PATH_CITIES,
            params = params,
            encrypted = false,
            sign = false,
            label = "城市列表",
        )
        val data = json.optJSONObject("jsonr")?.optJSONObject("data")
            ?: json.optJSONObject("data")
            ?: json
        val arr = data.optJSONArray("cityList") ?: JSONArray()
        val result = ArrayList<BusCity>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val cityId = item.optString("cityId").trim()
            val cityName = item.optString("cityName").trim()
            if (cityId.isEmpty() || cityName.isEmpty()) continue
            result.add(
                BusCity(
                    cityId = cityId,
                    cityName = cityName,
                    pinyin = item.optString("pinyin"),
                    province = item.optString("province"),
                    supportSubway = item.optInt("supportSubway", 0) == 1,
                    isHot = item.optInt("isHot", 0) == 1,
                )
            )
        }
        if (result.isEmpty()) throw BusDataException("城市列表解析为空", "CITY_EMPTY")
        return result
    }

    // 经纬度反查城市/区县
    /**
     * 根据 WGS84 经纬度反查城市与区县信息
     *
     * @param context 应用上下文
     * @param lat 纬度（WGS84）
     * @param lng 经度（WGS84）
     * @return 反查结果 JSON（含 cityName/districtName）；无结果返回 null
     */
    suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): Pair<String?, String?>? {
        val params = ChelaileConfig.params(context).apply {
            put("lat", lat.toString())
            put("lng", lng.toString())
            put("geo_lat", lat.toString())
            put("geo_lng", lng.toString())
            put("gpsType", "wgs")
            put("gpstype", "wgs")
            put("geo_type", "wgs")
        }
        val json = request(
            context = context,
            path = ChelaileConfig.PATH_REVERSE_GEOCODE,
            params = params,
            encrypted = false,
            sign = true,
            label = "逆地理",
        )
        val data = json.optJSONObject("jsonr")?.optJSONObject("data")
            ?: json.optJSONObject("data")
            ?: json
        val regeocode = data.optJSONObject("regeocode") ?: json.optJSONObject("regeocode")
        val address = regeocode?.optJSONObject("addressComponent")
        var rawCity: String? = null
        var rawDistrict: String? = null
        if (address != null) {
            rawDistrict = optStringOrFirst(address, "district")
            rawCity = optStringOrFirst(address, "city")
            if (rawCity.isNullOrBlank()) rawCity = optStringOrFirst(address, "province")
        }
        if (rawCity.isNullOrBlank()) {
            rawCity = data.optString("cityName")
                .ifBlank { data.optString("city") }
                .ifBlank { data.optString("adname") }
                .ifBlank { data.optString("city_name") }
        }
        val cleanedCity = cleanCityName(rawCity)
        if (cleanedCity == null && rawDistrict == null) return null
        return cleanedCity to rawDistrict
    }

    // 从 JSON 字段取字符串（兼容字符串或数组两种上游格式）
    private fun optStringOrFirst(obj: JSONObject, key: String): String? {
        val value = obj.opt(key) ?: return null
        return when (value) {
            is String -> value.takeIf { it.isNotBlank() && it != "[]" }?.trim()
            is JSONArray -> value.optString(0).takeIf { it.isNotBlank() && it != "[]" }?.trim()
            else -> null
        }
    }

    // 清洗城市名（去掉「市」「省」等后缀用于匹配）
    /**
     * 清洗城市名（去除「特别行政区/自治州/市/省」等后缀，便于城市列表匹配）
     *
     * @param raw 原始城市名
     * @return 清洗后的城市名；空返回 null
     */
    fun cleanCityName(raw: String?): String? {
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

    // 线路/站点搜索
    /**
     * 搜索线路与站点
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param keyword 关键词
     * @param lat 用户纬度（WGS84，可空）
     * @param lng 用户经度（WGS84，可空）
     * @return 响应的 result 对象
     */
    suspend fun search(
        context: Context,
        cityId: String,
        keyword: String,
        lat: Double? = null,
        lng: Double? = null,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cityId", cityId)
            put("localCityId", cityId)
            put("key", keyword)
            put("supportPhyStn", "true")
            if (lat != null && lng != null && lat > 0.0 && lng > 0.0) {
                put("lat", lat.toString())
                put("lng", lng.toString())
                put("geo_lat", lat.toString())
                put("geo_lng", lng.toString())
            }
        }
        val data = request(context, ChelaileConfig.PATH_SEARCH, params, true, true, "线路搜索")
        return data.optJSONObject("result") ?: JSONObject()
    }

    // 附近站点
    /**
     * 获取附近站点及实时到站（加密接口）
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @return 响应 data 对象
     */
    suspend fun nearby(
        context: Context,
        cityId: String,
        lat: Double,
        lng: Double,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cityId", cityId)
            put("localCityId", "undefined")
            put("lat", lat.toString())
            put("lng", lng.toString())
            put("geo_lat", lat.toString())
            put("geo_lng", lng.toString())
            put("type", "5")
            put("permission", "0")
        }
        return request(context, ChelaileConfig.PATH_NEARBY, params, true, true, "附近站点")
    }

    // 站点详情
    /**
     * 获取物理站台/同名站台详情（加密接口）
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param physicalStId 物理站台 ID
     * @param namesakeStId 同名站 ID
     * @param stationId 站点 ID
     * @param lat 用户纬度（WGS84，可空）
     * @param lng 用户经度（WGS84，可空）
     * @return 响应 data 对象
     */
    suspend fun stopDetail(
        context: Context,
        cityId: String,
        physicalStId: String,
        namesakeStId: String?,
        stationId: String?,
        lat: Double? = null,
        lng: Double? = null,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cityId", cityId)
            put("localCityId", cityId)
            put("physicalStId", physicalStId)
            put("namesakeStId", namesakeStId ?: "")
            put("firstLineId", "")
            put("stationId", stationId ?: "")
            put("lat", lat?.takeIf { it > 0.0 }?.toString() ?: "")
            put("lng", lng?.takeIf { it > 0.0 }?.toString() ?: "")
            put("geo_lat", lat?.takeIf { it > 0.0 }?.toString() ?: "")
            put("geo_lng", lng?.takeIf { it > 0.0 }?.toString() ?: "")
            put("actionState", "1")
            put("permission", "0")
        }
        return request(context, ChelaileConfig.PATH_STOP_DETAIL, params, true, true, "站点详情")
    }

    // 线路详情
    /**
     * 获取线路详情（站表 + 在途车辆；加密接口）
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param lineId 线路方向 ID
     * @param lat 用户纬度（WGS84，可空）
     * @param lng 用户经度（WGS84，可空）
     * @return 响应 data 对象
     */
    suspend fun lineDetail(
        context: Context,
        cityId: String,
        lineId: String,
        lat: Double? = null,
        lng: Double? = null,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cityId", cityId)
            put("localCityId", cityId)
            put("lineId", lineId)
            put("lat", lat?.toString() ?: "")
            put("lng", lng?.toString() ?: "")
            put("geo_lat", lat?.toString() ?: "")
            put("geo_lng", lng?.toString() ?: "")
        }
        return request(context, ChelaileConfig.PATH_LINE_DETAIL, params, true, true, "线路详情")
    }

    // 线路到站预测（指定候车站）
    /**
     * 获取线路在指定候车站的到站预测（加密接口）
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param lineId 线路方向 ID
     * @param targetOrder 目标候车站序
     * @param stationId 目标候车站 ID
     * @param lat 候车站纬度（WGS84，可空）
     * @param lng 候车站经度（WGS84，可空）
     * @return 响应 data 对象
     */
    suspend fun busDetail(
        context: Context,
        cityId: String,
        lineId: String,
        targetOrder: Int,
        stationId: String,
        lat: Double? = null,
        lng: Double? = null,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cshow", "busDetail")
            put("specail", "0")
            put("specialType", "undefined")
            put("cityId", cityId)
            put("localCityId", cityId)
            put("lineId", lineId)
            put("targetOrder", targetOrder.toString())
            put("specialTargetOrder", targetOrder.toString())
            put("stationId", stationId)
            put("lat", lat?.toString() ?: "")
            put("lng", lng?.toString() ?: "")
            put("geo_lat", lat?.toString() ?: "")
            put("geo_lng", lng?.toString() ?: "")
            put("userId", "")
            put("h5Id", "")
            put("unionId", "")
            put("accountId", "")
            put("secret", "")
        }
        return request(context, ChelaileConfig.PATH_BUS_DETAIL, params, true, true, "到站预测")
    }

    // 时刻表
    /**
     * 获取首站发车时刻表（加密接口）
     *
     * @param context 应用上下文
     * @param cityId 城市 ID
     * @param lineId 线路方向 ID
     * @param lineNo 线路号
     * @param direction 方向
     * @return 响应 data 对象
     */
    suspend fun timetable(
        context: Context,
        cityId: String,
        lineId: String,
        lineNo: String,
        direction: Int,
    ): JSONObject {
        val params = ChelaileConfig.params(context).apply {
            put("cityId", cityId)
            put("lineId", lineId)
            put("lineNo", lineNo)
            put("direction", direction.toString())
        }
        return request(context, ChelaileConfig.PATH_TIMETABLE, params, true, true, "时刻表")
    }
}
