package my.bridge.com.huangli

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 万年历分区：周一开头的定高 6 行月视图 + 左右滑动翻月 + 年月选择 + 选中日摘要。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarTab(
    assets: HuangliAssets,
    region: String,
    day: HuangliDay,
    selectedDate: String,
    today: String,
    dateFavs: List<HuangliDateFavorite>,
    onSelectDate: (String) -> Unit,
    onOpenDay: (String) -> Unit,
    onAddPlan: (String, String) -> Unit,
    onToggleDateFav: (String) -> Unit,
    onShareDay: (String) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val scope = rememberCoroutineScope()
    val (initYear, initMonth, _) = HuangliEngine.parseYmd(selectedDate)
    val pagerState = rememberPagerState(
        initialPage = HuangliEngine.monthPageIndex(initYear, initMonth),
        pageCount = { HuangliEngine.totalMonthPages() },
    )
    val page = pagerState.currentPage
    val (year, month) = HuangliEngine.yearMonthFromPage(page)
    var monthData by remember { mutableStateOf<HuangliCalendarMonth?>(null) }
    var showMonthPicker by remember { mutableStateOf(false) }

    LaunchedEffect(year, month, region, today) {
        monthData = null
        monthData = withContext(Dispatchers.Default) {
            HuangliEngine.buildCalendarMonth(assets, region, year, month, today)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        // 月份导航行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.card)
                .border(1.dp, palette.line, RoundedCornerShape(18.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                val target = (page - 1).coerceAtLeast(0)
                scope.launch { pagerState.animateScrollToPage(target) }
            }) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "上个月", tint = palette.ink)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showMonthPicker = true }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "${year}年${month}月",
                    fontSize = 18.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = palette.inkDeep,
                )
                Text("点击选择年月", fontSize = 10.sp, color = palette.muted)
            }
            IconButton(onClick = {
                val target = (page + 1).coerceAtMost(HuangliEngine.totalMonthPages() - 1)
                scope.launch { pagerState.animateScrollToPage(target) }
            }) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "下个月", tint = palette.ink)
            }
            HuangliChip(
                text = "今天",
                selected = false,
                onClick = {
                    val (ty, tm, _) = HuangliEngine.parseYmd(today)
                    onSelectDate(today)
                    scope.launch {
                        pagerState.animateScrollToPage(HuangliEngine.monthPageIndex(ty, tm))
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
        }
        Spacer(Modifier.height(10.dp))

        // 星期标题
        Row(modifier = Modifier.fillMaxWidth()) {
            HuangliEngine.WEEK_NAMES.forEachIndexed { idx, name ->
                Text(
                    name,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (idx >= 5) palette.bad else palette.muted,
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        // 月历卡片（固定高度 6 行，翻月不跳动）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(326.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(palette.card)
                .border(1.dp, palette.line, RoundedCornerShape(20.dp)),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            ) { pagerPage ->
                val (py, pm) = HuangliEngine.yearMonthFromPage(pagerPage)
                val data = monthData
                if (data != null && data.year == py && data.month == pm) {
                    MonthGrid(
                        data = data,
                        selectedDate = selectedDate,
                        onCellClick = { cell ->
                            onSelectDate(cell.ymd)
                            if (!cell.inMonth) {
                                scope.launch {
                                    pagerState.animateScrollToPage(HuangliEngine.monthPageIndex(cell.year, cell.month))
                                }
                            }
                        },
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = palette.ink, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }

        // 本月节气/节日/假期提示
        val marks = monthData?.monthMarks.orEmpty()
        if (marks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                marks.take(12).forEach { (key, label) ->
                    val datePart = key.substringBeforeLast("-")
                    val shortDate = datePart.takeLast(2).trimStart('0') + "日"
                    HuangliChip("$shortDate $label")
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 选中日摘要卡
        val isFav = dateFavs.any { it.date == selectedDate }
        HuangliCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.ink),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("${day.month}月", fontSize = 11.sp, color = palette.onInk.copy(alpha = 0.82f))
                    Text(
                        day.day.toString().padStart(2, '0'),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif,
                        color = palette.onInk,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${day.year}年${day.month}月${day.day}日 ${day.weekDay}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        if (day.isToday) {
                            Spacer(Modifier.width(6.dp))
                            HuangliChip("今天", selected = true)
                        }
                        val holiday = day.holiday
                        if (holiday != null && holiday.badge.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            SealBox(holiday.badge, palette.bad, size = 22.dp)
                        }
                    }
                    Text(
                        "${day.lunarText} · ${day.lunarYearGanZhi}年 ${day.dayGanZhi}日",
                        fontSize = 12.sp,
                        color = palette.muted,
                    )
                    val extra = buildString {
                        if (day.jieQiToday.isNotBlank()) append("节气：${day.jieQiToday}  ")
                        if (day.festivals.isNotEmpty()) append("节日：${day.festivals.joinToString("、")}  ")
                        val holiday = day.holiday
                        if (holiday != null && holiday.label.isNotBlank()) append("假期：${holiday.label}")
                    }
                    if (extra.isNotBlank()) {
                        Text(extra.trim(), fontSize = 11.sp, color = palette.gold, lineHeight = 16.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.goodTint)
                        .padding(9.dp),
                ) {
                    Text("宜", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.good)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        day.yi.take(6).joinToString(" · ").ifBlank { "诸事不宜" },
                        fontSize = 11.sp,
                        color = palette.inkDeep,
                        lineHeight = 16.sp,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.badTint)
                        .padding(9.dp),
                ) {
                    Text("忌", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.bad)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        day.ji.take(6).joinToString(" · ").ifBlank { "无" },
                        fontSize = 11.sp,
                        color = palette.inkDeep,
                        lineHeight = 16.sp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "冲${day.chongShengXiao} · 煞${day.sha} · ${day.zhiXing}日 · ${day.tianShen}${day.tianShenType}（${day.tianShenLuck}）",
                fontSize = 11.sp,
                color = palette.muted,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GradientActionButton(
                    text = "查看当日黄历",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenDay(selectedDate) },
                )
                SoftActionButton(
                    text = if (isFav) "已收藏" else "收藏此日",
                    modifier = Modifier.weight(1f),
                    onClick = { onToggleDateFav(selectedDate) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SoftActionButton(
                    text = "安排事项",
                    modifier = Modifier.weight(1f),
                    onClick = { onAddPlan(selectedDate, "") },
                )
                SoftActionButton(
                    text = "分享日签",
                    modifier = Modifier.weight(1f),
                    onClick = { onShareDay(selectedDate) },
                )
            }
        }
        Spacer(Modifier.height(22.dp))
    }

    if (showMonthPicker) {
        MonthPickerDialog(
            year = year,
            month = month,
            onPick = { y, m ->
                showMonthPicker = false
                scope.launch {
                    pagerState.animateScrollToPage(HuangliEngine.monthPageIndex(y, m))
                }
            },
            onDismiss = { showMonthPicker = false },
        )
    }
}

/** 月历网格（6 行 × 7 列，固定高度）。 */
@Composable
private fun MonthGrid(
    data: HuangliCalendarMonth,
    selectedDate: String,
    onCellClick: (HuangliCalendarCell) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (row in 0 until 6) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (col in 0 until 7) {
                    val cell = data.cells.getOrNull(row * 7 + col)
                    if (cell == null) {
                        Spacer(Modifier.weight(1f).fillMaxHeight())
                    } else {
                        val selected = cell.ymd == selectedDate
                        val weekend = col >= 5
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .background(
                                    when {
                                        selected -> palette.ink
                                        cell.isToday -> palette.tint
                                        else -> Color.Transparent
                                    },
                                )
                                .then(
                                    if (cell.isToday && !selected) {
                                        Modifier.border(1.2.dp, palette.gold, shape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { onCellClick(cell) }
                                .padding(horizontal = 2.dp, vertical = 3.dp),
                        ) {
                            // 右上角休/班角标
                            if (cell.holidayBadge.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (cell.holidayBadge == "休") palette.bad else palette.gold)
                                        .padding(horizontal = 3.dp),
                                ) {
                                    Text(
                                        cell.holidayBadge,
                                        fontSize = 8.sp,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 10.sp,
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    cell.solarDay.toString(),
                                    fontSize = 15.sp,
                                    fontWeight = if (cell.isToday || selected) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        selected -> Color.White
                                        !cell.inMonth -> palette.muted.copy(alpha = 0.45f)
                                        weekend -> palette.bad
                                        else -> palette.inkDeep
                                    },
                                )
                                Text(
                                    cell.lunarLabel,
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = when {
                                        selected -> Color.White.copy(alpha = 0.86f)
                                        !cell.inMonth -> palette.muted.copy(alpha = 0.45f)
                                        cell.isTerm -> palette.gold
                                        cell.isFestival || cell.holidayLabel.isNotBlank() -> palette.bad
                                        else -> palette.muted
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 年月选择弹窗（年份步进 + 12 个月份）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthPickerDialog(
    year: Int,
    month: Int,
    onPick: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var pickYear by remember { mutableIntStateOf(year) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Text("选择年月", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep)
        },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    IconButton(onClick = {
                        pickYear = (pickYear - 1).coerceAtLeast(HuangliEngine.MIN_YEAR)
                    }) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = "上一年", tint = palette.ink)
                    }
                    Text(
                        "${pickYear}年",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif,
                        color = palette.inkDeep,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    IconButton(onClick = {
                        pickYear = (pickYear + 1).coerceAtMost(HuangliEngine.MAX_YEAR)
                    }) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = "下一年", tint = palette.ink)
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (m in 1..12) {
                        HuangliChip(
                            text = "${m}月",
                            selected = pickYear == year && m == month,
                            onClick = { onPick(pickYear, m) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = palette.muted) }
        },
    )
}

/**
 * 择日分区：15 项活动 × 未来 30/60/90 天匹配，首选/推荐分级 + 近 15 天天气防雨提示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JiriTab(
    assets: HuangliAssets,
    today: String,
    weather: HuangliWeatherState,
    weatherCity: String,
    onChangeCity: () -> Unit,
    onRetryWeather: () -> Unit,
    onOpenDay: (String) -> Unit,
    onAddPlan: (String, String) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var selectedGroup by remember { mutableStateOf("all") }
    var selectedActivityId by remember { mutableStateOf("jiehun") }
    var rangeDays by remember { mutableIntStateOf(30) }
    var results by remember { mutableStateOf<List<JiriMatch>?>(null) }

    val selectedActivity = assets.activities.firstOrNull { it.id == selectedActivityId }
        ?: assets.activities.firstOrNull()
    val visibleActivities = if (selectedGroup == "all") {
        assets.activities
    } else {
        assets.activities.filter { it.group == selectedGroup }
    }

    LaunchedEffect(selectedActivityId, rangeDays, today) {
        results = null
        val activity = selectedActivity
        if (activity == null) {
            results = emptyList()
            return@LaunchedEffect
        }
        results = withContext(Dispatchers.Default) {
            HuangliEngine.findJiriRange(activity, today, rangeDays)
        }
    }

    val weatherByDate = remember(weather.daily) { weather.daily.associateBy { it.date } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        // 说明与活动选择
        HuangliCard {
            SectionHeader(
                title = "择吉日",
                subtitle = "选择事项，从今天起查找未来 ${rangeDays} 天适合的黄道吉日",
            )
            Spacer(Modifier.height(10.dp))
            // 分组筛选
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HuangliChip(
                    text = "全部",
                    selected = selectedGroup == "all",
                    onClick = { selectedGroup = "all" },
                )
                assets.activityGroups.forEach { group ->
                    HuangliChip(
                        text = group.label,
                        selected = selectedGroup == group.id,
                        onClick = {
                            selectedGroup = group.id
                            val stillVisible = assets.activities.any {
                                it.group == group.id && it.id == selectedActivityId
                            }
                            if (!stillVisible) {
                                assets.activities.firstOrNull { it.group == group.id }?.let {
                                    selectedActivityId = it.id
                                }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            // 活动选择
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleActivities.forEach { act ->
                    HuangliChip(
                        text = act.label,
                        selected = selectedActivityId == act.id,
                        onClick = { selectedActivityId = act.id },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            selectedActivity?.let {
                Text(
                    "${it.label}：${it.summary}（优先匹配「${it.rule.coreYi.joinToString("、")}」）",
                    fontSize = 12.sp,
                    color = palette.muted,
                    lineHeight = 18.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
            // 时间范围
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("查询范围", fontSize = 12.sp, color = palette.muted)
                listOf(30, 60, 90).forEach { days ->
                    HuangliChip(
                        text = "未来${days}天",
                        selected = rangeDays == days,
                        onClick = { rangeDays = days },
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // 天气参考条
        HuangliCard(padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        when {
                            weather.loading -> "天气参考加载中…"
                            weather.error != null && weather.now == null && weather.daily.isEmpty() -> "天气暂不可用（${weather.error}）"
                            else -> "天气参考 · ${weather.cityName.ifBlank { weatherCity }} · 未来 ${weather.daily.size} 天"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.inkDeep,
                    )
                    if (weather.now != null) {
                        Text(
                            "实时 ${weather.now.temp}° ${weather.now.text} · 近 15 天候选吉日附带天气与防雨提示",
                            fontSize = 10.sp,
                            color = palette.muted,
                        )
                    }
                }
                if (weather.error != null && weather.now == null) {
                    SoftActionButton(text = "重试", onClick = onRetryWeather)
                    Spacer(Modifier.width(6.dp))
                }
                SoftActionButton(text = "切换城市", onClick = onChangeCity)
            }
        }
        Spacer(Modifier.height(10.dp))

        // 结果
        val list = results
        when {
            list == null -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = palette.ink, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在推演吉日…", fontSize = 13.sp, color = palette.muted)
                    }
                }
            }
            list.isEmpty() -> {
                HuangliCard { EmptyHint("未来 ${rangeDays} 天内暂无适合「${selectedActivity?.label.orEmpty()}」的吉日，可尝试扩大查询范围或更换事项。") }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "共找到 ${list.size} 个吉日",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.inkDeep,
                    )
                    Spacer(Modifier.weight(1f))
                    HuangliChip("首选", accent = palette.good)
                    Spacer(Modifier.width(4.dp))
                    HuangliChip("推荐", accent = palette.ink)
                    Spacer(Modifier.width(4.dp))
                    HuangliChip("可参考", accent = palette.muted)
                }
                Spacer(Modifier.height(8.dp))
                list.forEach { match ->
                    val levelColor = when (match.level) {
                        "great" -> palette.good
                        "good" -> palette.ink
                        else -> palette.muted
                    }
                    val w = weatherByDate[match.ymd]
                    val rainy = w != null && (w.textDay.contains("雨") || w.textDay.contains("雪") || w.textDay.contains("雷") || (w.precip.toDoubleOrNull() ?: 0.0) > 0.1)
                    HuangliCard(
                        modifier = Modifier.padding(bottom = 8.dp),
                        padding = PaddingValues(12.dp),
                        onClick = { onOpenDay(match.ymd) },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 日期块
                            Column(
                                modifier = Modifier
                                    .width(52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (match.level == "great") palette.good else palette.ink)
                                    .padding(vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("${match.month}月", fontSize = 9.sp, color = Color.White.copy(alpha = 0.85f))
                                Text(
                                    match.day.toString().padStart(2, '0'),
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Serif,
                                    color = Color.White,
                                )
                                Text(match.weekDay, fontSize = 9.sp, color = Color.White.copy(alpha = 0.85f))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${match.year}年${match.month}月${match.day}日",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.inkDeep,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(levelColor)
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(match.levelLabel, fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    "${match.lunarText} · ${match.dayGanZhi}日 · ${match.jianChu}日 · ${match.tianShen}${match.tianShenType}",
                                    fontSize = 11.sp,
                                    color = palette.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    match.matchedYi.take(4).forEach { item ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.goodTint)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text("宜 $item", fontSize = 10.sp, color = palette.good, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    match.matchedRelated.take(2).forEach { item ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.tint)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(item, fontSize = 10.sp, color = palette.ink)
                                        }
                                    }
                                }
                                if (w != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${w.textDay} ${w.tempMin}°~${w.tempMax}°",
                                            fontSize = 11.sp,
                                            color = palette.ink,
                                        )
                                        if (rainy) {
                                            Spacer(Modifier.width(6.dp))
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(palette.badTint)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    "留意防雨",
                                                    fontSize = 10.sp,
                                                    color = palette.bad,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                SoftActionButton(
                                    text = "安排",
                                    onClick = { onAddPlan(match.ymd, selectedActivity?.label.orEmpty()) },
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("查看 →", fontSize = 11.sp, color = palette.ink)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        Text(
            "择日结果按当日宜忌、建除十二神与相关事项综合排序，仅供传统民俗文化参考。",
            fontSize = 11.sp,
            color = palette.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 22.dp),
        )
    }
}
