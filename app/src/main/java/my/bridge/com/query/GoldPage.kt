package my.bridge.com.query

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val CardBorder = Color(0xFFEDEFF2)
private val TdOrange = Color(0xFFFA8C16)

/** 今日金价页顶层 UI 状态。 */
object GoldUiState {
    var showPage by mutableStateOf(false)
}

/**
 * 「今日金价」页（v0.3.030，借鉴 wxhelper nonebot query/gold.py）。
 *
 * jijinhao 实时行情 + 东方财富日 K 折线图（实物金/TD 合约双品种），客户端直连。
 */
@Composable
fun GoldPage() {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var realtime by remember { mutableStateOf<List<GoldApi.RealtimeQuote>>(emptyList()) }
    var history by remember { mutableStateOf<Map<String, List<GoldApi.Kline>>>(emptyMap()) }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                val rt = GoldApi.fetchRealtime()
                val hist = mutableMapOf<String, List<GoldApi.Kline>>()
                GoldApi.GOLD_CODES.forEach { gc ->
                    hist[gc.code] = GoldApi.fetchHistory(gc.secid, 10)
                }
                realtime = rt
                history = hist
                if (rt.isEmpty()) error = "实时金价获取失败，请稍后重试"
            } catch (e: Exception) {
                error = "查询失败：${e.message}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }
    BackHandler { GoldUiState.showPage = false }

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
            IconButton(onClick = { GoldUiState.showPage = false }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                "今日金价",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { refresh() }, enabled = !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = BrandBlue)
            }
        }

        when {
            loading && realtime.isEmpty() -> CenterBox { CircularProgressIndicator(color = BrandBlue) }
            error != null && realtime.isEmpty() -> CenterBox { Text(error!!, fontSize = 14.sp, color = InactiveColor) }
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                // 标题：实物金最新价
                val jb = realtime.firstOrNull { it.code == "JO_71" }
                if (jb != null) {
                    val priceStr = "%.${jb.digits}f".format(jb.price)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(priceStr, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color(0xFF262626))
                        Spacer(Modifier.width(6.dp))
                        Text(jb.unit, fontSize = 13.sp, color = InactiveColor, modifier = Modifier.padding(bottom = 5.dp))
                        Spacer(Modifier.width(10.dp))
                        val trendColor = if (jb.change >= 0) UpRed else DownGreen
                        val trend = if (jb.change >= 0) "▲" else "▼"
                        Text(
                            "$trend ${"%.${jb.digits}f".format(jb.change)} (${"%.2f".format(jb.changePercent)}%)",
                            fontSize = 13.sp, color = trendColor, modifier = Modifier.padding(bottom = 5.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // 品种卡片
                GoldApi.GOLD_CODES.forEach { gc ->
                    val q = realtime.firstOrNull { it.code == gc.code }
                    if (q != null) QuoteCard(q)
                }

                Spacer(Modifier.height(12.dp))
                Text("近 10 个交易日走势", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
                Spacer(Modifier.height(4.dp))
                val chart = GoldApi.GOLD_CODES.mapNotNull { gc ->
                    val kl = history[gc.code]?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    ChartSeries(
                        name = gc.name,
                        color = if (gc.code == "JO_71") BrandBlue else TdOrange,
                        points = kl.map { ChartPoint(it.day, it.close.toFloat()) },
                    )
                }
                if (chart.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("暂无历史走势数据", fontSize = 13.sp, color = InactiveColor)
                } else {
                    TrendChart(chart)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 单品种行情卡片。 */
@Composable
private fun QuoteCard(q: GoldApi.RealtimeQuote) {
    val fmt = "%.${q.digits}f"
    val trendColor = if (q.change >= 0) UpRed else DownGreen
    val trend = if (q.change >= 0) "▲" else "▼"
    val time = if (q.timeMs > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        .format(Date(q.timeMs)) else "未知"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(Color.White, RoundedCornerShape(10.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(q.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
            Spacer(Modifier.width(6.dp))
            Text(q.symbol, fontSize = 12.sp, color = InactiveColor)
            Spacer(Modifier.weight(1f))
            Text("$trend ${"%.2f".format(q.changePercent)}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = trendColor)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(fmt.format(q.price), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = trendColor)
            Spacer(Modifier.width(4.dp))
            Text(q.unit, fontSize = 11.sp, color = InactiveColor, modifier = Modifier.padding(bottom = 3.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row {
            InfoItem("开盘", fmt.format(q.open))
            Spacer(Modifier.weight(1f))
            InfoItem("最高", fmt.format(q.high))
            Spacer(Modifier.weight(1f))
            InfoItem("最低", fmt.format(q.low))
            Spacer(Modifier.weight(1f))
            InfoItem("昨收", fmt.format(q.prevClose))
        }
        Spacer(Modifier.height(8.dp))
        Text("更新 $time", fontSize = 11.sp, color = InactiveColor)
    }
}

@Composable
private fun InfoItem(label: String, value: String) {
    Column {
        Text(label, fontSize = 11.sp, color = InactiveColor)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 13.sp, color = Color(0xFF262626))
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
