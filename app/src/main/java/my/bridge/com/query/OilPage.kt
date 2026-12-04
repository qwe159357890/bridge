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
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val Oil95 = Color(0xFFFA8C16)
private val Oil0 = Color(0xFF722ED1)

/** 今日油价页顶层 UI 状态。 */
object OilUiState {
    var showPage by mutableStateOf(false)
}

private val OIL_COLORS = listOf(BrandBlue, Oil95, Oil0)

/**
 * 「今日油价」页（v0.3.030，借鉴 wxhelper nonebot query/oil.py）。
 *
 * 百度公开接口（POST JSON），92/95/0 号三油品，文本报告 + 阶梯线走势图。
 */
@Composable
fun OilPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cityInput by remember { mutableStateOf(QueryPrefs.oilCity(context)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var location by remember { mutableStateOf("") }
    var historyMap by remember { mutableStateOf<Map<String, List<OilApi.OilRecord>>>(emptyMap()) }

    fun query() {
        val loc = OilApi.normalizeLocation(cityInput.trim().ifEmpty { OilApi.DEFAULT_CITY })
        scope.launch {
            loading = true
            error = null
            historyMap = emptyMap()
            location = ""
            try {
                val map = mutableMapOf<String, List<OilApi.OilRecord>>()
                OilApi.OIL_CODES.forEach { oc ->
                    map[oc.category] = OilApi.fetchHistory(loc, oc.category)
                }
                historyMap = map
                location = loc
                QueryPrefs.setOilCity(context, cityInput.trim())
                if (map.values.all { it.isEmpty() }) error = "未获取到 $loc 的油价数据，请确认地区名"
            } catch (e: Exception) {
                error = "查询失败：${e.message}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { query() }
    BackHandler { OilUiState.showPage = false }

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
            IconButton(onClick = { OilUiState.showPage = false }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text("今日油价", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { query() }, enabled = !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = BrandBlue)
            }
        }

        // 城市输入行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = cityInput,
                onValueChange = { cityInput = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("城市，如 临沂 / 北京 / 山东", fontSize = 12.sp) },
                singleLine = true,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(BrandBlue)
                    .clickable { query() }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text("查询", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BrandBlue)
            }
            error != null && historyMap.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error!!, fontSize = 14.sp, color = InactiveColor)
            }
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                Text("$location 油价", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF262626))

                // 当前调价周期
                val period = currentPeriod(historyMap)
                if (period != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("当前周期：$period", fontSize = 12.sp, color = InactiveColor)
                }

                Spacer(Modifier.height(8.dp))
                OilApi.OIL_CODES.forEach { oc ->
                    val records = historyMap[oc.category] ?: return@forEach
                    if (records.isEmpty()) return@forEach
                    OilCard(oc, records)
                }

                Spacer(Modifier.height(8.dp))
                Text("历史走势", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
                Spacer(Modifier.height(4.dp))
                val chart = OilApi.OIL_CODES.mapIndexedNotNull { i, oc ->
                    val records = historyMap[oc.category]?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
                    ChartSeries(
                        name = oc.name,
                        color = OIL_COLORS[i % OIL_COLORS.size],
                        points = records.map { ChartPoint(it.date, it.price.toFloat()) },
                    )
                }
                if (chart.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("暂无历史走势数据", fontSize = 13.sp, color = InactiveColor)
                } else {
                    TrendChart(chart, stepLine = true)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 提取当前调价周期文本。 */
private fun currentPeriod(historyMap: Map<String, List<OilApi.OilRecord>>): String? {
    for (records in historyMap.values) {
        val last = records.lastOrNull() ?: continue
        if (last.isCurrent) {
            val start = last.date
            val end = last.rawDate.substringAfter("-", start)
            return "$start - $end"
        }
    }
    return null
}

/** 单油品卡片：当前价 + 调价幅度。 */
@Composable
private fun OilCard(oc: OilApi.OilCategory, records: List<OilApi.OilRecord>) {
    val current = records.last()
    val price = current.price
    val prev = records.getOrNull(records.size - 2)
    val change = if (prev != null) price - prev.price else 0.0
    val changeColor = if (change >= 0) UpRed else DownGreen
    val trend = if (change >= 0) "▲" else "▼"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(Color.White, RoundedCornerShape(10.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(oc.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
            Spacer(Modifier.width(6.dp))
            Text(oc.symbol, fontSize = 12.sp, color = InactiveColor)
            Spacer(Modifier.weight(1f))
            Text("当前价", fontSize = 11.sp, color = InactiveColor)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%.2f".format(price), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF262626))
            Spacer(Modifier.width(4.dp))
            Text("元/升", fontSize = 11.sp, color = InactiveColor, modifier = Modifier.padding(bottom = 3.dp))
            Spacer(Modifier.weight(1f))
            if (prev != null) {
                Text(
                    "$trend ${"%.2f".format(change)} 元/升",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = changeColor,
                )
            }
        }
    }
}
