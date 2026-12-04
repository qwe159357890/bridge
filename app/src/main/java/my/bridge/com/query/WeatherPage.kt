package my.bridge.com.query

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val TabSelected = Color(0xFFEAF1FB)
private val WarnRed = Color(0xFFE24B4A)

/** 天气预报页顶层 UI 状态。 */
object WeatherUiState {
    var showPage by mutableStateOf(false)
}

/** 每日预报预设天数档位（和风支持 3/7/10/15/30，10/15/30 为付费档位）。 */
private val DAILY_OPTIONS = listOf(3, 7, 10, 15, 30)
private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 「天气预报」页（v0.3.030，借鉴 wxhelper nonebot query/weather.py）。
 *
 * 和风天气 API（免费订阅），实时/逐小时/3-30天 视图，城市可记忆。
 */
@Composable
fun WeatherPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cityInput by remember { mutableStateOf(QueryPrefs.weatherCity(context)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cityInfo by remember { mutableStateOf<WeatherApi.CityInfo?>(null) }
    var now by remember { mutableStateOf<WeatherApi.NowWeather?>(null) }
    var air by remember { mutableStateOf<WeatherApi.AirNow?>(null) }
    var dailyFull by remember { mutableStateOf<List<WeatherApi.DailyWeather>>(emptyList()) }
    var hourly by remember { mutableStateOf<List<WeatherApi.HourlyWeather>>(emptyList()) }
    var mode by remember { mutableStateOf("now") }
    var dailyDays by remember { mutableStateOf(7) }
    var dailyTruncated by remember { mutableStateOf(false) }
    var dailyLoading by remember { mutableStateOf(false) }
    var customDays by remember { mutableStateOf("") }

    fun query() {
        val city = cityInput.trim().ifEmpty { WeatherApi.DEFAULT_CITY }
        scope.launch {
            loading = true
            error = null
            try {
                val ci = WeatherApi.lookupCity(city)
                if (ci == null) {
                    error = "未找到城市「$city」，请检查城市名"
                    return@launch
                }
                val n = WeatherApi.fetchNow(ci.id)
                val a = WeatherApi.fetchAir(ci.id)
                val dr = WeatherApi.fetchDaily(ci.id, 7)
                val h = WeatherApi.fetchHourly(ci.id)
                cityInfo = ci
                now = n
                air = a
                dailyFull = dr.list
                dailyDays = dr.actualDays.coerceAtMost(7)
                dailyTruncated = false
                hourly = h
                QueryPrefs.setWeatherCity(context, cityInput.trim())
                if (n == null && dailyFull.isEmpty()) error = "获取天气数据失败，请稍后重试"
            } catch (e: Exception) {
                error = "查询失败：${e.message}"
            } finally {
                loading = false
            }
        }
    }

    // 切换每日预报天数：已有足够数据直接截断，否则拉取（含降级）。
    fun selectDailyDays(n: Int) {
        val ci = cityInfo ?: return
        mode = "daily"
        if (n <= dailyFull.size) {
            dailyDays = n
            dailyTruncated = false
        } else {
            dailyLoading = true
            scope.launch {
                try {
                    val r = WeatherApi.fetchDaily(ci.id, n)
                    dailyFull = r.list
                    dailyDays = r.actualDays
                    dailyTruncated = r.actualDays < r.requestedDays
                } catch (e: Exception) {
                    // 拉取失败保持原数据，不覆盖
                } finally {
                    dailyLoading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) { query() }
    BackHandler { WeatherUiState.showPage = false }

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
            IconButton(onClick = { WeatherUiState.showPage = false }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text("天气预报", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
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
                placeholder = { Text("城市，如 临沂 / 北京 / 上海", fontSize = 12.sp) },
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
            error != null && cityInfo == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error!!, fontSize = 14.sp, color = InactiveColor)
            }
            else -> Column(Modifier.fillMaxSize()) {
                // 实时天气卡片（顶部固定）
                val ci = cityInfo
                if (ci != null) {
                    NowCard(ci, now, air)
                }

                // 视图切换 chips（横向滚动）
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    item { ModeChip("实时", mode == "now") { mode = "now" } }
                    item { ModeChip("小时", mode == "hourly") { mode = "hourly" } }
                    items(DAILY_OPTIONS) { n ->
                        ModeChip("${n}天", mode == "daily" && dailyDays == n) { selectDailyDays(n) }
                    }
                }

                // 自定义天数（仅 daily 模式显示）
                if (mode == "daily") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("自定义", fontSize = 12.sp, color = InactiveColor)
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = customDays,
                            onValueChange = { customDays = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("1-30 天，如 5 / 12 / 20", fontSize = 12.sp) },
                            singleLine = true,
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(BrandBlue)
                                .clickable {
                                    val n = customDays.trim().toIntOrNull()
                                    if (n != null && n in 1..30) selectDailyDays(n)
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text("查看", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                when (mode) {
                    "hourly" -> HourlyList(hourly)
                    "daily" -> {
                        if (dailyTruncated) {
                            Text(
                                "免费订阅最多展示 7 天，10/15/30 天需和风天气付费订阅",
                                fontSize = 11.sp,
                                color = WarnRed,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            )
                        }
                        if (dailyLoading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = BrandBlue)
                            }
                        } else {
                            DailyList(dailyFull.take(dailyDays))
                        }
                    }
                    else -> TodaySection(dailyFull.firstOrNull())
                }
            }
        }
    }
}

/** 视图切换 chip。 */
@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) TabSelected else Color(0xFFF2F3F5))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) BrandBlue else Color(0xFF555555),
        )
    }
}

/** 实时天气卡片。 */
@Composable
private fun NowCard(ci: WeatherApi.CityInfo, now: WeatherApi.NowWeather?, air: WeatherApi.AirNow?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ci.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF262626))
            Spacer(Modifier.width(6.dp))
            if (ci.adm1.isNotBlank()) Text(ci.adm1, fontSize = 12.sp, color = InactiveColor)
            Spacer(Modifier.weight(1f))
            if (now != null && now.obsTime.isNotBlank()) {
                Text("观测 ${now.obsTime.substringAfter("T").take(5)}", fontSize = 11.sp, color = InactiveColor)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (now != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(now.temp, fontSize = 46.sp, fontWeight = FontWeight.Bold, color = Color(0xFF262626))
                Text("°C", fontSize = 16.sp, color = Color(0xFF262626), modifier = Modifier.padding(bottom = 8.dp))
                Spacer(Modifier.width(14.dp))
                Text(now.text, fontSize = 18.sp, color = Color(0xFF555555), modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row {
                InfoCell("体感", "${now.feelsLike}°C")
                Spacer(Modifier.weight(1f))
                InfoCell("湿度", "${now.humidity}%")
                Spacer(Modifier.weight(1f))
                InfoCell("风力", "${now.windDir}${now.windScale}级")
                Spacer(Modifier.weight(1f))
                InfoCell("空气质量", if (air != null) "${air.aqi} ${air.category}" else "—")
            }
        } else {
            Text("实时天气获取失败", fontSize = 13.sp, color = InactiveColor)
        }
    }
}

@Composable
private fun InfoCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = InactiveColor)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 13.sp, color = Color(0xFF262626))
    }
}

/** 今日预报区块。 */
@Composable
private fun TodaySection(today: WeatherApi.DailyWeather?) {
    if (today == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无预报数据", fontSize = 14.sp, color = InactiveColor)
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text("今日预报", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White, RoundedCornerShape(10.dp))
                .padding(14.dp),
        ) {
            Text("白天 ${today.textDay} / 夜间 ${today.textNight}", fontSize = 14.sp, color = Color(0xFF262626))
            Spacer(Modifier.height(6.dp))
            Text("温度 ${today.tempMin}°C ~ ${today.tempMax}°C", fontSize = 14.sp, color = Color(0xFF262626))
            if (today.sunrise.isNotBlank() && today.sunset.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text("日出 ${today.sunrise} / 日落 ${today.sunset}", fontSize = 12.sp, color = InactiveColor)
            }
        }
    }
}

/** 逐小时预报（横向滚动）。 */
@Composable
private fun HourlyList(hourly: List<WeatherApi.HourlyWeather>) {
    if (hourly.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无逐小时数据", fontSize = 14.sp, color = InactiveColor)
        }
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(hourly) { h ->
            Column(
                modifier = Modifier
                    .background(Color.White, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(h.time, fontSize = 12.sp, color = InactiveColor)
                Spacer(Modifier.height(6.dp))
                Text(h.text, fontSize = 13.sp, color = Color(0xFF262626))
                Spacer(Modifier.height(6.dp))
                Text("${h.temp}°C", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
                if (h.pop.isNotBlank() && h.pop != "0") {
                    Spacer(Modifier.height(4.dp))
                    Text("💧${h.pop}%", fontSize = 11.sp, color = BrandBlue)
                }
            }
        }
    }
}

/** 每日预报列表（N 天）。 */
@Composable
private fun DailyList(daily: List<WeatherApi.DailyWeather>) {
    if (daily.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("暂无预报数据", fontSize = 14.sp, color = InactiveColor)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(daily) { d ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(d.date.substringAfter("-") + " " + weekday(d.date), fontSize = 12.sp, color = InactiveColor)
                    Spacer(Modifier.height(2.dp))
                    Text("${d.textDay} / ${d.textNight}", fontSize = 14.sp, color = Color(0xFF262626))
                }
                Spacer(Modifier.weight(1f))
                Text("${d.tempMin}° ~ ${d.tempMax}°", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF262626))
            }
        }
    }
}

/** 日期转星期。 */
private fun weekday(dateStr: String): String = try {
    val cal = Calendar.getInstance()
    cal.time = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateStr)!!
    WEEKDAYS[(cal.get(Calendar.DAY_OF_WEEK) + 5) % 7]
} catch (e: Exception) {
    ""
}
