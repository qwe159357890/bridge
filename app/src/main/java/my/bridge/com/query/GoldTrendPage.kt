package my.bridge.com.query

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val CardBorder = Color(0xFFEDEFF2)
private val TdOrange = Color(0xFFFA8C16)

/** 金价趋势页顶层 UI 状态。 */
object GoldTrendUiState {
    var showPage by mutableStateOf(false)
}

/** 参数解析结果。 */
private sealed class TrendArg {
    data class Days(val n: Int) : TrendArg()
    data class Single(val date: String, val apiDate: String) : TrendArg()
    data class Range(val start: String, val end: String, val beg: String, val apiEnd: String) : TrendArg()
    data class Error(val msg: String) : TrendArg()
}

/**
 * 「金价趋势」页（v0.3.030，借鉴 wxhelper nonebot query/gold_trend.py）。
 *
 * 复用 GoldApi 的东方财富日 K，支持天数（默认 15）/ 单日 / 区间三种模式。
 */
@Composable
fun GoldTrendPage() {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var chartData by remember { mutableStateOf<List<ChartSeries>>(emptyList()) }
    var singleReport by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    fun query(arg: String) {
        scope.launch {
            loading = true
            message = null
            chartData = emptyList()
            singleReport = emptyList()
            title = ""
            try {
                when (val parsed = parseTrendArg(arg)) {
                    is TrendArg.Error -> message = parsed.msg
                    is TrendArg.Days -> {
                        val map = fetchAll(days = parsed.n)
                        val chart = buildChart(map)
                        if (chart.isEmpty()) message = "历史数据获取失败"
                        else {
                            chartData = chart
                            title = "近 ${parsed.n} 个交易日"
                        }
                    }
                    is TrendArg.Range -> {
                        val map = fetchAll(beg = parsed.beg, end = parsed.apiEnd)
                        val chart = buildChart(map)
                        if (chart.isEmpty()) message = "${parsed.start} 至 ${parsed.end} 无数据（可能均为非交易日）"
                        else {
                            chartData = chart
                            title = "${parsed.start} 至 ${parsed.end}"
                        }
                    }
                    is TrendArg.Single -> {
                        val map = fetchAll(beg = parsed.apiDate, end = parsed.apiDate)
                        val report = GoldApi.GOLD_CODES.mapNotNull { gc ->
                            val kl = map[gc.code]?.firstOrNull() ?: return@mapNotNull null
                            listOf(
                                gc.name, gc.symbol,
                                "%.2f".format(kl.open), "%.2f".format(kl.high),
                                "%.2f".format(kl.low), "%.2f".format(kl.close),
                                "%.2f".format(kl.change), "%.2f".format(kl.percent),
                            )
                        }
                        if (report.isEmpty()) message = "${parsed.date} 非交易日，请查询工作日"
                        else {
                            singleReport = report
                            title = parsed.date
                        }
                    }
                }
            } catch (e: Exception) {
                message = "查询失败：${e.message}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { query("") }
    BackHandler { GoldTrendUiState.showPage = false }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { GoldTrendUiState.showPage = false }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                "金价趋势",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // 参数输入行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("如 30天 / 2025-06-01 / 2025-06-01 2025-06-30", fontSize = 12.sp) },
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(BrandBlue)
                    .clickable { query(input) }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text("查询", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BrandBlue)
            }
            message != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(message!!, fontSize = 14.sp, color = InactiveColor)
            }
            singleReport.isNotEmpty() -> SingleDayReport(singleReport, title)
            chartData.isNotEmpty() -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                Text("$title 走势", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
                Spacer(Modifier.height(4.dp))
                TrendChart(chartData)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 从历史 K 线构建折线图数据。 */
private fun buildChart(map: Map<String, List<GoldApi.Kline>>): List<ChartSeries> =
    GoldApi.GOLD_CODES.mapNotNull { gc ->
        val kl = map[gc.code]?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        ChartSeries(
            name = gc.name,
            color = if (gc.code == "JO_71") BrandBlue else TdOrange,
            points = kl.map { ChartPoint(it.day, it.close.toFloat()) },
        )
    }

/** 单日价格报告。 */
@Composable
private fun SingleDayReport(report: List<List<String>>, date: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text("$date 价格报告", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
        Spacer(Modifier.height(8.dp))
        report.forEach { r ->
            val name = r[0]; val symbol = r[1]
            val open = r[2].toDouble(); val high = r[3].toDouble(); val low = r[4].toDouble()
            val close = r[5].toDouble(); val change = r[6].toDouble(); val percent = r[7].toDouble()
            val trendColor = if (change >= 0) UpRed else DownGreen
            val trend = if (change >= 0) "▲" else "▼"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .background(Color.White, RoundedCornerShape(10.dp))
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
                    Spacer(Modifier.width(6.dp))
                    Text(symbol, fontSize = 12.sp, color = InactiveColor)
                    Spacer(Modifier.weight(1f))
                    Text("$trend ${"%.2f".format(percent)}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = trendColor)
                }
                Spacer(Modifier.height(8.dp))
                ReportRow("开盘", "%.2f".format(open))
                ReportRow("最高", "%.2f".format(high))
                ReportRow("最低", "%.2f".format(low))
                ReportRow("收盘", "%.2f".format(close))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ReportRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 12.sp, color = InactiveColor, modifier = Modifier.width(60.dp))
        Text(value, fontSize = 13.sp, color = Color(0xFF262626))
    }
}

/** 拉取全部品种历史 K 线。 */
private suspend fun fetchAll(days: Int? = null, beg: String? = null, end: String? = null): Map<String, List<GoldApi.Kline>> {
    val map = mutableMapOf<String, List<GoldApi.Kline>>()
    GoldApi.GOLD_CODES.forEach { gc ->
        val kl = if (beg != null) GoldApi.fetchHistoryRange(gc.secid, beg, end ?: "20500101")
        else GoldApi.fetchHistory(gc.secid, days ?: 15)
        map[gc.code] = kl
    }
    return map
}

private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }

private fun isValidDate(s: String): Boolean = try {
    dateFmt.parse(s) != null
} catch (e: Exception) {
    false
}

/** 解析参数：天数 / 单日 / 区间（对齐 nonebot gold_trend.py 口径）。 */
private fun parseTrendArg(raw: String): TrendArg {
    val text = raw.trim()
    if (text.isEmpty()) return TrendArg.Days(15)
    val range = Regex("^(\\d{4}-\\d{1,2}-\\d{1,2})\\s+(\\d{4}-\\d{1,2}-\\d{1,2})$").find(text)
    if (range != null) {
        val s = range.groupValues[1]; val e = range.groupValues[2]
        if (!isValidDate(s) || !isValidDate(e)) return TrendArg.Error("日期格式错误，请用 YYYY-MM-DD")
        if (s > e) return TrendArg.Error("开始日期需早于结束日期")
        return TrendArg.Range(s, e, s.replace("-", ""), e.replace("-", ""))
    }
    val single = Regex("^(\\d{4}-\\d{1,2}-\\d{1,2})$").find(text)
    if (single != null) {
        val d = single.groupValues[1]
        if (!isValidDate(d)) return TrendArg.Error("日期格式错误，请用 YYYY-MM-DD")
        return TrendArg.Single(d, d.replace("-", ""))
    }
    val days = Regex("^(\\d+)\\s*[天hH]?$").find(text)
    if (days != null) return TrendArg.Days(days.groupValues[1].toInt().coerceIn(5, 365))
    return TrendArg.Error("无法识别，支持：天数（如 30天）/ 单日（2025-06-01）/ 区间（两个日期）")
}
