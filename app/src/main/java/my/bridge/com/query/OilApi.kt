package my.bridge.com.query

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 油价数据层（借鉴 wxhelper nonebot query/oil.py）
 *
 * 数据源：百度 faster.pae.baidu.com/weaver/async/plot_by_filters
 * POST 请求，body 为 JSON 字符串（Content-Type 标 form-urlencoded），
 * 返回各油品历史调价记录（约 14 天一个周期），无需 API Key。
 */
object OilApi {

    /** 单油品配置。 */
    data class OilCategory(val category: String, val name: String, val symbol: String)

    /** 单条调价记录。 */
    data class OilRecord(val date: String, val rawDate: String, val price: Double, val isCurrent: Boolean)

    /** 油品清单（百度不支持 98 号，仅 92/95/0 号）。 */
    val OIL_CODES = listOf(
        OilCategory("92号汽油", "92号汽油", "92#"),
        OilCategory("95号汽油", "95号汽油", "95#"),
        OilCategory("0号柴油", "0号柴油", "0#"),
    )

    /** 默认查询城市（对齐 nonebot 配置）。 */
    const val DEFAULT_CITY = "临沂"

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val municipalities = setOf("北京", "上海", "天津", "重庆")
    private val provinces = setOf(
        "山东", "广东", "江苏", "浙江", "河北", "四川", "河南", "湖北",
        "湖南", "福建", "安徽", "江西", "辽宁", "吉林", "黑龙江", "山西",
        "陕西", "甘肃", "青海", "云南", "贵州", "海南", "台湾",
    )
    private val autonomous = setOf("内蒙古", "广西", "西藏", "宁夏", "新疆")

    /** 规范化地区名（对齐 nonebot _normalize_location）。 */
    fun normalizeLocation(location: String): String {
        for (suffix in listOf("市", "省", "自治区", "特别行政区")) {
            if (location.endsWith(suffix)) return location
        }
        if (location in municipalities) return location + "市"
        if (location in provinces) return location + "省"
        if (location in autonomous) return location + "自治区"
        return location + "市"
    }

    /** 拉取指定地区 + 油品的历史调价记录。 */
    suspend fun fetchHistory(location: String, category: String): List<OilRecord> =
        withContext(Dispatchers.IO) {
            val body = buildPayload(location, category)
                .toRequestBody("application/x-www-form-urlencoded".toMediaType())
            val req = Request.Builder()
                .url("https://faster.pae.baidu.com/weaver/async/plot_by_filters")
                .post(body)
                .header("Origin", "https://www.baidu.com")
                .header("Referer", "https://www.baidu.com/")
                .header("User-Agent", UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                parseResponse(resp.body?.string().orEmpty())
            }
        }

    /** 解析响应：data.chartData.dataset.source → 调价记录列表。 */
    private fun parseResponse(text: String): List<OilRecord> {
        val obj = JSONObject(text)
        if (obj.optInt("code") != 0) return emptyList()
        val source = obj.optJSONObject("data")
            ?.optJSONObject("chartData")
            ?.optJSONObject("dataset")
            ?.optJSONArray("source") ?: return emptyList()
        val list = mutableListOf<OilRecord>()
        for (i in 0 until source.length()) {
            val item = source.optJSONArray(i) ?: continue
            if (item.length() < 2) continue
            val raw = item.optString(0)
            val price = item.optDouble(1)
            val (date, isCurrent) = parseOilDate(raw)
            list.add(OilRecord(date, raw, price, isCurrent))
        }
        return list
    }

    /** 解析油价日期：历史 "2026.06.05" / 当前周期 "2026.06.19-07.03"。 */
    private fun parseOilDate(raw: String): Pair<String, Boolean> {
        if (!raw.contains("-")) return Pair(raw, false)
        return Pair(raw.substringBefore("-"), true)
    }

    /** 构建百度油价请求体（对齐 nonebot _build_payload，schema 固定）。 */
    private fun buildPayload(location: String, category: String): String {
        val schema = "{\"year\":{\"type\":\"integer\",\"title\":\"年份\"}," +
            "\"week\":{\"type\":\"integer\",\"title\":\"周\"}," +
            "\"url\":{\"type\":\"string\",\"title\":\"数据落地页url\"}," +
            "\"time_level\":{\"type\":\"string\",\"title\":\"时间等级\"}," +
            "\"quarter\":{\"type\":\"string\",\"title\":\"季度\"}," +
            "\"province\":{\"type\":\"string\",\"title\":\"省份\"}," +
            "\"oil_category\":{\"type\":\"string\",\"title\":\"燃油分类\"}," +
            "\"month\":{\"type\":\"integer\",\"title\":\"月份\"}," +
            "\"indicator_value\":{\"type\":\"number\"}," +
            "\"indicator_unit\":{\"type\":\"string\"}," +
            "\"indicator_name\":{\"type\":\"string\",\"display\":\"1\"}," +
            "\"district\":{\"type\":\"string\",\"title\":\"区县\"}," +
            "\"display_location\":{\"type\":\"\"}," +
            "\"day\":{\"type\":\"integer\",\"title\":\"日\"}," +
            "\"country\":{\"type\":\"string\",\"title\":\"国家\"}," +
            "\"city\":{\"type\":\"string\",\"title\":\"城市\"}," +
            "\"area_level\":{\"type\":\"string\",\"title\":\"地域层级\"}," +
            "\"area\":{\"type\":\"string\",\"title\":\"地区\",\"display_description\":\"地区\"}}"

        return "{\"title\":\"${location}最新油价及调整信息\"," +
            "\"tableSearchParamInfos\":[{\"task_no\":\"filterAsyncReBuild\",\"task_idx\":0," +
            "\"table_search_params\":{\"table_name\":\"weaver_bendibaocar\"," +
            "\"schema\":$schema,\"over_date_filter_args\":null," +
            "\"order_args\":[{\"order_key\":\"time_sort\",\"direction\":\"desc\"}," +
            "{\"order_key\":\"time_sort\",\"direction\":\"desc\"}," +
            "{\"order_key\":\"indicator_value\",\"direction\":\"desc\"}," +
            "{\"order_key\":\"uniq_id\",\"direction\":\"desc\"}]," +
            "\"industry_id\":\"tpbendibao_car\",\"indicator_name_original\":\"油价\",\"from\":\"\"," +
            "\"filter_args\":{\"oil_category\":\"$category\",\"indicator_name\":\"油价\",\"display_location\":\"$location\"}}}]," +
            "\"query\":\"${location}油价查询\",\"plotterType\":\"line\",\"needTopSearchFilterArgs\":null," +
            "\"llmDisplayCharts\":{\"chart_type\":\"折线图\",\"chart_data\":{\"yAxis_name\":\"\",\"xAxis_name\":\"\",\"select_data\":\"\"," +
            "\"outer_data\":\"display_time\",\"inner_data\":\"oil_category\"}}," +
            "\"isStrong\":\"\",\"intentType\":\"查询\",\"industryID\":\"tpbendibao_car\"," +
            "\"indicatorNames\":[\"油价\"],\"filterParams\":{\"display_location\":[\"$location\"],\"oil_category\":[\"$category\"]}}"
    }
}
