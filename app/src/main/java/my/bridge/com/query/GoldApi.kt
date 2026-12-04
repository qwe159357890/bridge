package my.bridge.com.query

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 金价数据层（借鉴 wxhelper nonebot query/gold.py）
 *
 * 数据源：
 *  - 实时行情：jijinhao quoteCenter/realTime.htm（返回 JS 变量 quote_json，需正则提取）
 *  - 历史日 K：东方财富 push2his（JSON，klines 逗号分隔，支持天数/区间）
 * 均为公开接口，无需 API Key，客户端 OkHttp 直连（带 referer 防拒）。
 */
object GoldApi {

    /** 单品种配置（code 用于实时 API，secid 用于历史 K 线）。 */
    data class GoldCode(val code: String, val secid: String, val name: String, val symbol: String)

    /** 实时行情。 */
    data class RealtimeQuote(
        val code: String, val name: String, val symbol: String,
        val price: Double, val open: Double, val high: Double, val low: Double,
        val prevClose: Double, val change: Double, val changePercent: Double,
        val unit: String, val digits: Int, val timeMs: Long,
    )

    /** 历史日 K。 */
    data class Kline(
        val day: String, val open: Double, val close: Double,
        val high: Double, val low: Double, val percent: Double, val change: Double,
    )

    /** 品种清单（上海金交所，单位元/克）。 */
    val GOLD_CODES = listOf(
        GoldCode("JO_71", "118.au9999", "实物金", "Au9999"),
        GoldCode("JO_9753", "118.autd", "TD合约", "Au(T+D)"),
    )

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val headers = mapOf(
        "accept" to "*/*",
        "referer" to "https://quote.cngold.org/",
        "user-agent" to UA,
    )

    private fun get(url: String): String {
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
            return body.orEmpty()
        }
    }

    /** 拉取全部品种实时行情（jijinhao）。 */
    suspend fun fetchRealtime(): List<RealtimeQuote> = withContext(Dispatchers.IO) {
        val codes = GOLD_CODES.joinToString(",") { it.code }
        val text = get("https://api.jijinhao.com/quoteCenter/realTime.htm?codes=$codes")
        val m = Regex("quote_json\\s*=\\s*(\\{.*\\})", RegexOption.DOT_MATCHES_ALL).find(text)
            ?: return@withContext emptyList()
        val obj = JSONObject(m.groupValues[1])
        if (!obj.optBoolean("flag")) return@withContext emptyList()
        GOLD_CODES.mapNotNull { gc ->
            val d = obj.optJSONObject(gc.code) ?: return@mapNotNull null
            RealtimeQuote(
                code = gc.code, name = gc.name, symbol = gc.symbol,
                price = d.optDouble("q63"),
                open = d.optDouble("q1"),
                high = d.optDouble("q3"),
                low = d.optDouble("q4"),
                prevClose = d.optDouble("q2"),
                change = d.optDouble("q70"),
                changePercent = d.optDouble("q80"),
                unit = d.optString("unit", "元/克"),
                digits = d.optInt("digits", 2),
                timeMs = d.optLong("time"),
            )
        }
    }

    /** 拉取最近 N 个交易日日 K（东方财富，天数模式）。 */
    suspend fun fetchHistory(secid: String, days: Int = 10): List<Kline> =
        withContext(Dispatchers.IO) {
            fetchKlines(
                "https://push2his.eastmoney.com/api/qt/stock/kline/get" +
                    "?secid=$secid&fields1=f1,f2,f3,f4,f5,f6" +
                    "&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61" +
                    "&klt=101&fqt=0&lmt=$days&end=20500101",
            )
        }

    /** 拉取指定日期区间日 K（东方财富，区间模式，YYYYMMDD）。 */
    suspend fun fetchHistoryRange(secid: String, beg: String, end: String): List<Kline> =
        withContext(Dispatchers.IO) {
            fetchKlines(
                "https://push2his.eastmoney.com/api/qt/stock/kline/get" +
                    "?secid=$secid&fields1=f1,f2,f3,f4,f5,f6" +
                    "&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61" +
                    "&klt=101&fqt=0&beg=$beg&end=$end",
            )
        }

    /** 解析东方财富 klines（逗号分隔，11 字段）。 */
    private fun fetchKlines(url: String): List<Kline> {
        val body = get(url)
        val data = JSONObject(body).optJSONObject("data") ?: return emptyList()
        val klines = data.optJSONArray("klines") ?: return emptyList()
        val list = mutableListOf<Kline>()
        for (i in 0 until klines.length()) {
            val parts = klines.optString(i).split(",")
            if (parts.size < 10) continue
            list.add(
                Kline(
                    day = parts[0].replace("-", "/"),
                    open = parts[1].toDoubleOrNull() ?: 0.0,
                    close = parts[2].toDoubleOrNull() ?: 0.0,
                    high = parts[3].toDoubleOrNull() ?: 0.0,
                    low = parts[4].toDoubleOrNull() ?: 0.0,
                    percent = parts[8].toDoubleOrNull() ?: 0.0,
                    change = parts[9].toDoubleOrNull() ?: 0.0,
                ),
            )
        }
        return list
    }
}
