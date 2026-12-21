package my.bridge.com.query

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 天气数据层（借鉴 wxhelper nonebot query/weather.py）
 *
 * 和风天气 API（免费订阅）：
 *  - Geo API：城市名 → LocationID
 *  - 实时天气 / 空气质量 / 每日预报（3/7 天）/ 逐小时预报
 * 注意：API Key 直接内置于客户端（个人项目可接受）；若需防泄露可改服务端代理。
 */
object WeatherApi {

    /** 和风天气 API Key（免费订阅 devapi）。 */
    const val API_KEY = "63493cf6e5bc4b92802c707954804f33"

    private const val GEO_HOST = "https://geoapi.qweather.com"
    private const val WEATHER_HOST = "https://devapi.qweather.com"

    /** 默认城市（对齐 nonebot 配置）。 */
    const val DEFAULT_CITY = "临沂"

    data class CityInfo(val id: String, val name: String, val adm1: String, val adm2: String)
    data class NowWeather(
        val temp: String, val feelsLike: String, val text: String,
        val humidity: String, val windDir: String, val windScale: String, val obsTime: String,
    )
    data class AirNow(val aqi: String, val category: String)
    data class DailyWeather(
        val date: String, val textDay: String, val textNight: String,
        val tempMax: String, val tempMin: String, val sunrise: String, val sunset: String,
        /** 降水量（毫米，和风每日预报 precip 字段；黄历页择日防雨提示使用）。 */
        val precip: String = "",
    )
    data class HourlyWeather(val time: String, val temp: String, val text: String, val pop: String)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun get(url: String): JSONObject? {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val obj = JSONObject(body)
            if (obj.optString("code") != "200") return null
            return obj
        }
    }

    /** 城市名 → 城市信息（含 LocationID）。 */
    suspend fun lookupCity(city: String): CityInfo? = withContext(Dispatchers.IO) {
        val obj = get("$GEO_HOST/v2/city/lookup?location=${city.urlEncode()}&key=$API_KEY&number=1")
            ?: return@withContext null
        val loc = obj.optJSONArray("location")?.optJSONObject(0) ?: return@withContext null
        CityInfo(
            id = loc.optString("id"),
            name = loc.optString("name", city),
            adm1 = loc.optString("adm1", ""),
            adm2 = loc.optString("adm2", ""),
        )
    }

    /** 实时天气。 */
    suspend fun fetchNow(locationId: String): NowWeather? = withContext(Dispatchers.IO) {
        val obj = get("$WEATHER_HOST/v7/weather/now?location=$locationId&key=$API_KEY")
            ?: return@withContext null
        val now = obj.optJSONObject("now") ?: return@withContext null
        NowWeather(
            temp = now.optString("temp"),
            feelsLike = now.optString("feelsLike"),
            text = now.optString("text"),
            humidity = now.optString("humidity"),
            windDir = now.optString("windDir"),
            windScale = now.optString("windScale"),
            obsTime = now.optString("obsTime"),
        )
    }

    /** 实时空气质量。 */
    suspend fun fetchAir(locationId: String): AirNow? = withContext(Dispatchers.IO) {
        val obj = get("$WEATHER_HOST/v7/air/now?location=$locationId&key=$API_KEY")
            ?: return@withContext null
        val now = obj.optJSONObject("now") ?: return@withContext null
        AirNow(aqi = now.optString("aqi"), category = now.optString("category"))
    }

    /** 每日预报结果：list 为实际返回的预报（已截断到目标天数），requestedDays 为请求天数，actualDays 为实际拿到天数。 */
    data class DailyResult(
        val list: List<DailyWeather>,
        val requestedDays: Int,
        val actualDays: Int,
    )

    /**
     * 每日预报（支持 1-30 天）。
     *
     * 和风每日预报只有 3/7/10/15/30 五个档位，且 10/15/30 为付费档位。
     * 这里把任意 1-30 映射到「不小于它的最近档位」，拉取后截断到目标天数；
     * 付费档位请求失败（免费订阅权限不足）时自动降级到免费上限 7 天。
     */
    suspend fun fetchDaily(locationId: String, days: Int): DailyResult =
        withContext(Dispatchers.IO) {
            val requested = days.coerceIn(1, 30)
            val step = when {
                requested <= 3 -> 3
                requested <= 7 -> 7
                requested <= 10 -> 10
                requested <= 15 -> 15
                else -> 30
            }
            var list = fetchDailyRaw(locationId, step)
            var actualStep = step
            if (list.isEmpty() && step > 7) {
                // 付费档位（10/15/30）失败 → 降级到免费上限 7 天
                list = fetchDailyRaw(locationId, 7)
                actualStep = 7
            }
            val taken = list.take(minOf(requested, actualStep))
            DailyResult(taken, requested, actualDays = taken.size)
        }

    /** 请求和风每日预报原始档位（3/7/10/15/30），须在 IO 线程调用。 */
    private fun fetchDailyRaw(locationId: String, days: Int): List<DailyWeather> {
        val obj = get("$WEATHER_HOST/v7/weather/${days}d?location=$locationId&key=$API_KEY")
            ?: return emptyList()
        val arr = obj.optJSONArray("daily") ?: return emptyList()
        val list = mutableListOf<DailyWeather>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            list.add(
                DailyWeather(
                    date = d.optString("fxDate"),
                    textDay = d.optString("textDay"),
                    textNight = d.optString("textNight"),
                    tempMax = d.optString("tempMax"),
                    tempMin = d.optString("tempMin"),
                    sunrise = d.optString("sunrise"),
                    sunset = d.optString("sunset"),
                    precip = d.optString("precip"),
                ),
            )
        }
        return list
    }

    /** 逐小时预报（24h）。 */
    suspend fun fetchHourly(locationId: String): List<HourlyWeather> =
        withContext(Dispatchers.IO) {
            val obj = get("$WEATHER_HOST/v7/weather/24h?location=$locationId&key=$API_KEY")
                ?: return@withContext emptyList()
            val arr = obj.optJSONArray("hourly") ?: return@withContext emptyList()
            val list = mutableListOf<HourlyWeather>()
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                list.add(
                    HourlyWeather(
                        time = h.optString("fxTime").substringAfter("T").take(5),
                        temp = h.optString("temp"),
                        text = h.optString("text"),
                        pop = h.optString("pop"),
                    ),
                )
            }
            list
        }

    private fun String.urlEncode(): String =
        java.net.URLEncoder.encode(this, "UTF-8")
}
