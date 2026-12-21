package my.bridge.com.huangli

import android.widget.Toast
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 生活分区入口项。 */
private data class LifeEntry(val key: String, val emoji: String, val title: String, val desc: String)

private val LIFE_ENTRIES = listOf(
    LifeEntry("riqian", "📖", "每日小历", "翻看每日签"),
    LifeEntry("clothing", "👗", "今日穿衣", "五行穿衣参考"),
    LifeEntry("festivals", "🌿", "节气与节日", "节日与地区假期"),
    LifeEntry("ritual", "🏮", "祈愿与签语", "祈愿灯与每日签语"),
    LifeEntry("calculator", "🗓️", "日期工具", "公农历日期换算"),
    LifeEntry("glossary", "📚", "黄历小百科", "读懂黄历术语"),
    LifeEntry("health", "🕰️", "时辰养生", "时辰作息参考"),
    LifeEntry("dream", "🌙", "梦境手记", "把梦记下来，慢慢读懂自己"),
)

/** 生活分区：时令横幅 + 8 个生活子页入口。 */
@Composable
fun LifeTab(
    day: HuangliDay,
    seasonMotion: Boolean,
    palette: HuangliPalette,
    onOpenSub: (String) -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        // 时令横幅
        val shape = RoundedCornerShape(22.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .shadow(4.dp, shape)
                .clip(shape)
                .clickable { onOpenSub("festivals") },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.horizontalGradient(listOf(palette.ink, palette.inkDeep)),
                )
                drawCircle(
                    color = palette.gold.copy(alpha = 0.35f),
                    radius = size.height * 0.55f,
                    center = Offset(size.width * 0.9f, size.height * 0.1f),
                )
                val path = Path().apply {
                    moveTo(0f, size.height)
                    lineTo(0f, size.height * 0.72f)
                    quadraticBezierTo(size.width * 0.25f, size.height * 0.42f, size.width * 0.5f, size.height * 0.68f)
                    quadraticBezierTo(size.width * 0.75f, size.height * 0.48f, size.width, size.height * 0.7f)
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(path, color = Color.White.copy(alpha = 0.08f))
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        "查日子，也照顾生活。",
                        fontSize = 19.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = palette.onInk,
                    )
                    Spacer(Modifier.height(4.dp))
                    val jq = day.currentJieQi.ifBlank { day.jieQiToday }
                    Text(
                        if (jq.isNotBlank()) "当前节气：$jq ${day.currentJieQiRange}" else "传统历法 · 时令生活",
                        fontSize = 12.sp,
                        color = palette.onInk.copy(alpha = 0.85f),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "节气与节日 · 查看时令小记 →",
                        fontSize = 12.sp,
                        color = palette.onInk.copy(alpha = 0.92f),
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        HuangliCard(padding = PaddingValues(4.dp)) {
            LIFE_ENTRIES.forEachIndexed { index, entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenSub(entry.key) }
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(palette.tint, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(entry.emoji, fontSize = 20.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.inkDeep,
                        )
                        Text(entry.desc, fontSize = 11.sp, color = palette.muted)
                    }
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = palette.muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (index != LIFE_ENTRIES.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(1.dp)
                            .background(palette.line.copy(alpha = 0.7f)),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 生活子页统一分发（含返回栏）。 */
@Composable
fun HuangliSubPage(
    key: String,
    assets: HuangliAssets,
    day: HuangliDay,
    selectedDate: String,
    region: String,
    today: String,
    weather: HuangliWeatherState,
    weatherCity: String,
    plans: List<HuangliPlan>,
    lamps: List<HuangliLamp>,
    signFavs: List<HuangliSignFavorite>,
    dateFavs: List<HuangliDateFavorite>,
    dreams: List<HuangliDreamEntry>,
    palette: HuangliPalette,
    onBack: () -> Unit,
    onSelectDate: (String) -> Unit,
    onOpenDay: (String) -> Unit,
    onOpenSub: (String) -> Unit,
    onRetryWeather: () -> Unit,
    onChangeCity: () -> Unit,
    onPreviewPoster: (PosterPreviewData) -> Unit,
    onToggleSignFav: (String) -> Unit,
    onAddLamp: (String, String) -> Unit,
    onToggleLampFulfilled: (HuangliLamp) -> Unit,
    onDeleteLamp: (HuangliLamp) -> Unit,
    onAddDream: (HuangliDreamEntry) -> Unit,
    onDeleteDream: (HuangliDreamEntry) -> Unit,
    onAddPlan: (String, String) -> Unit,
) {
    when (key) {
        "riqian" -> RiqianPage(day, palette, selectedDate, today, onBack, onSelectDate, onOpenDay, onPreviewPoster)
        "clothing" -> ClothingPage(
            assets, day, selectedDate, today, weather, weatherCity,
            onBack, onSelectDate, onRetryWeather, onChangeCity,
        )
        "festivals" -> FestivalsPage(assets, day, selectedDate, region, onBack, onOpenDay)
        "ritual" -> RitualPage(assets, palette, selectedDate, signFavs, lamps, onBack, onToggleSignFav, onAddLamp, onToggleLampFulfilled, onDeleteLamp, onPreviewPoster)
        "calculator" -> CalculatorPage(assets, today, onBack, onOpenDay)
        "glossary" -> GlossaryPage(assets, onBack)
        "health" -> HealthPage(assets, day, onBack)
        "dream" -> DreamPage(assets, palette, dreams, today, onBack, onAddDream, onDeleteDream)
        else -> {
            Column(Modifier.fillMaxSize()) {
                HuangliTopBar(title = "生活", onBack = onBack)
                EmptyHint("未找到该页面")
            }
        }
    }
}

/** 日期切换行（上一天 / 选择日期 / 下一天 / 回到今天）。 */
@Composable
private fun SubDateSwitcher(
    ymd: String,
    today: String,
    onSelectDate: (String) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onSelectDate(HuangliEngine.addDays(ymd, -1)) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "前一天", tint = palette.ink)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.tint)
                    .clickable { pickDate(context, ymd) { onSelectDate(it) } }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val (y, m, d) = HuangliEngine.parseYmd(ymd)
                Text(
                    "${y}年${m}月${d}日 ${HuangliEngine.weekDayName(ymd)}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.inkDeep,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onSelectDate(HuangliEngine.addDays(ymd, 1)) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "后一天", tint = palette.ink)
            }
        }
        if (ymd != today) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                HuangliChip(text = "回到今天", selected = true, onClick = { onSelectDate(today) })
            }
        }
    }
}

/** 每日小历子页（日签大卡 + 分享）。 */
@Composable
private fun RiqianPage(
    day: HuangliDay,
    palette: HuangliPalette,
    selectedDate: String,
    today: String,
    onBack: () -> Unit,
    onSelectDate: (String) -> Unit,
    onOpenDay: (String) -> Unit,
    onPreviewPoster: (PosterPreviewData) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "每日小历", subtitle = "翻看每日签", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            SubDateSwitcher(ymd = selectedDate, today = today, onSelectDate = onSelectDate)
            Spacer(Modifier.height(8.dp))

            // 日签主卡
            val shape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(5.dp, shape)
                    .clip(shape),
            ) {
                Canvas(Modifier.matchParentSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(palette.ink, palette.inkDeep, Color(0xFF1B1F2A))),
                    )
                    drawCircle(
                        color = palette.gold.copy(alpha = 0.35f),
                        radius = size.height * 0.55f,
                        center = Offset(size.width * 0.88f, size.height * 0.12f),
                    )
                    val path = Path().apply {
                        moveTo(0f, size.height)
                        lineTo(0f, size.height * 0.86f)
                        quadraticBezierTo(size.width * 0.3f, size.height * 0.7f, size.width * 0.55f, size.height * 0.84f)
                        quadraticBezierTo(size.width * 0.8f, size.height * 0.74f, size.width, size.height * 0.88f)
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(path, color = Color.White.copy(alpha = 0.07f))
                }
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${day.year} / ${day.month.toString().padStart(2, '0')} / ${day.day.toString().padStart(2, '0')}",
                            fontSize = 12.sp,
                            color = palette.onInk.copy(alpha = 0.8f),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(day.weekDay, fontSize = 12.sp, color = palette.onInk.copy(alpha = 0.85f))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "每日小历 · ${day.riqianTitle}",
                        fontSize = 12.sp,
                        color = palette.gold,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        day.riqianCaption,
                        fontSize = 34.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = palette.onInk,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "「${day.dailyWish}」",
                        fontSize = 17.sp,
                        fontFamily = FontFamily.Serif,
                        color = palette.onInk.copy(alpha = 0.95f),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "${day.lunarText} · ${day.lunarYearGanZhi}年 ${day.dayGanZhi}日",
                        fontSize = 12.sp,
                        color = palette.onInk.copy(alpha = 0.82f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(10.dp),
                        ) {
                            Text("宜", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB8F0C8))
                            Spacer(Modifier.height(3.dp))
                            Text(
                                day.yi.take(4).joinToString(" · ").ifBlank { "诸事不宜" },
                                fontSize = 12.sp,
                                color = palette.onInk,
                                lineHeight = 18.sp,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(10.dp),
                        ) {
                            Text("忌", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF6B8B3))
                            Spacer(Modifier.height(3.dp))
                            Text(
                                day.ji.take(4).joinToString(" · ").ifBlank { "无" },
                                fontSize = 12.sp,
                                color = palette.onInk,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        day.seasonalInfo?.healthTip?.ifBlank { null }
                            ?: "把重要安排记下来。查看当地天气，再决定衣着与出行。",
                        fontSize = 12.sp,
                        color = palette.onInk.copy(alpha = 0.82f),
                        lineHeight = 18.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // 操作按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GradientActionButton(
                    text = "分享日签",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            val bmp = withContext(Dispatchers.Default) {
                                HuangliPoster.renderDayPoster(day, palette)
                            }
                            onPreviewPoster(
                                PosterPreviewData(
                                    title = "分享日签",
                                    bitmap = bmp,
                                    fileName = HuangliPoster.posterFileName("huangli_day_${day.ymd}"),
                                ),
                            )
                        }
                    },
                )
                SoftActionButton(
                    text = "完整黄历",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenDay(selectedDate) },
                )
            }
            Spacer(Modifier.height(12.dp))

            // 节气小记
            val seasonal = day.seasonalInfo
            if (seasonal != null) {
                HuangliCard {
                    SectionHeader(title = "${seasonal.name} · 时令小记", subtitle = seasonal.dateRange)
                    Spacer(Modifier.height(8.dp))
                    Text(seasonal.description, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 20.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        seasonal.healthTip,
                        fontSize = 12.sp,
                        color = palette.muted,
                        lineHeight = 18.sp,
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

/** 五行穿衣子页。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClothingPage(
    assets: HuangliAssets,
    day: HuangliDay,
    selectedDate: String,
    today: String,
    weather: HuangliWeatherState,
    weatherCity: String,
    onBack: () -> Unit,
    onSelectDate: (String) -> Unit,
    onRetryWeather: () -> Unit,
    onChangeCity: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "今日穿衣", subtitle = "五行穿衣参考", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            SubDateSwitcher(ymd = selectedDate, today = today, onSelectDate = onSelectDate)
            Spacer(Modifier.height(8.dp))

            // 日期与日支五行
            HuangliCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${day.year}年${day.month}月${day.day}日 ${day.weekDay}",
                            fontSize = 16.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Text("${day.lunarText} · ${day.dayGanZhi}日", fontSize = 12.sp, color = palette.muted)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.ink)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "日支五行：${day.dayWuXing}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.onInk,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // 天气与穿衣建议
            HuangliCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "天气参考 · ${weather.cityName.ifBlank { weatherCity }}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.inkDeep,
                        )
                        val targetDaily = weather.daily.firstOrNull { it.date == selectedDate }
                        when {
                            weather.loading -> Text("天气加载中…", fontSize = 12.sp, color = palette.muted)
                            selectedDate == today && weather.now != null -> Text(
                                "${weather.now.temp}° ${weather.now.text} · 体感 ${weather.now.feelsLike}°",
                                fontSize = 12.sp,
                                color = palette.ink,
                            )
                            targetDaily != null -> Text(
                                "${targetDaily.textDay} ${targetDaily.tempMin}°~${targetDaily.tempMax}°",
                                fontSize = 12.sp,
                                color = palette.ink,
                            )
                            weather.error != null -> Text(weather.error, fontSize = 12.sp, color = palette.bad)
                            else -> Text("该日期暂不在近 15 天预报范围内", fontSize = 12.sp, color = palette.muted)
                        }
                    }
                    SoftActionButton(
                        text = if (weather.error != null && weather.now == null) "重试" else "换城市",
                        onClick = { if (weather.error != null && weather.now == null) onRetryWeather() else onChangeCity() },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (selectedDate == today) {
                        clothingAdvice(weather)
                    } else {
                        val targetDaily = weather.daily.firstOrNull { it.date == selectedDate }
                        buildString {
                            if (targetDaily != null) {
                                append("${targetDaily.textDay}，${targetDaily.tempMin}°~${targetDaily.tempMax}°。")
                            }
                            append(day.seasonalInfo?.healthTip ?: "请按当地天气与个人体感增减衣物。")
                        }
                    },
                    fontSize = 12.sp,
                    color = palette.ink,
                    lineHeight = 19.sp,
                )
            }
            Spacer(Modifier.height(10.dp))

            // 五档颜色建议
            day.colorGuides.forEachIndexed { index, guide ->
                HuangliCard(
                    modifier = Modifier.padding(bottom = 10.dp),
                    padding = PaddingValues(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Color(guide.bgColor), CircleShape)
                                .border(1.dp, palette.line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                guide.element,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = elementColor(guide.element),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    guide.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.inkDeep,
                                )
                                Spacer(Modifier.width(6.dp))
                                HuangliChip(
                                    text = guide.level,
                                    selected = true,
                                    accent = when (guide.level) {
                                        "吉" -> palette.good
                                        "不宜" -> palette.bad
                                        "次吉" -> palette.ink
                                        else -> palette.muted
                                    },
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                guide.colors,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.ink,
                            )
                        }
                        Text(
                            "0${index + 1}",
                            fontSize = 20.sp,
                            fontFamily = FontFamily.Serif,
                            color = palette.muted.copy(alpha = 0.5f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(guide.description, fontSize = 12.sp, color = palette.muted, lineHeight = 19.sp)
                }
            }

            // 生肖参考
            ZodiacCard(day)
            Spacer(Modifier.height(10.dp))
            Text(
                "传统五行文化参考，穿衣仍以天气、场合与个人喜好为先。",
                fontSize = 11.sp,
                color = palette.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 22.dp),
            )
        }
    }
}

/** 节气与节日子页（未来一年节气/传统节日/地区假期）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FestivalsPage(
    assets: HuangliAssets,
    day: HuangliDay,
    selectedDate: String,
    region: String,
    onBack: () -> Unit,
    onOpenDay: (String) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var segment by remember { mutableStateOf("all") }
    var items by remember { mutableStateOf<List<FestivalItem>?>(null) }

    LaunchedEffect(selectedDate, region) {
        items = null
        items = withContext(Dispatchers.Default) {
            HuangliEngine.buildFestivalList(assets, region, selectedDate, 365)
        }
    }

    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "节气与节日", subtitle = "节日与地区假期", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            // 当前节气小记
            val jqName = day.currentJieQi.ifBlank { day.jieQiToday }
            val info = assets.seasonal[jqName] ?: day.seasonalInfo
            if (info != null) {
                HuangliCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            info.name,
                            fontSize = 22.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(info.dateRange, fontSize = 12.sp, color = palette.gold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(info.description, fontSize = 13.sp, color = palette.ink, lineHeight = 20.sp)
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.tint)
                            .padding(10.dp),
                    ) {
                        Text("时令小记与生活建议", fontSize = 11.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text(info.healthTip, fontSize = 12.sp, color = palette.inkDeep, lineHeight = 18.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // 分段筛选
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "all" to "全部",
                    "term" to "节气",
                    "festival" to "传统节日",
                    "holiday" to "假期",
                ).forEach { (key, label) ->
                    HuangliChip(
                        text = label,
                        selected = segment == key,
                        onClick = { segment = key },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "从 ${selectedDate} 起未来一年内已知节气、传统节日与${regionName(region)}假期；节日不等同休假。",
                fontSize = 11.sp,
                color = palette.muted,
                lineHeight = 16.sp,
            )
            Spacer(Modifier.height(8.dp))

            val list = items
            if (list == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = palette.ink, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在整理节气与节日…", fontSize = 13.sp, color = palette.muted)
                    }
                }
            } else {
                val filtered = when (segment) {
                    "term" -> list.filter { it.kind == "节气" }
                    "festival" -> list.filter { it.kind == "传统节日" }
                    "holiday" -> list.filter { it.kind == "假期" }
                    else -> list
                }
                if (filtered.isEmpty()) {
                    HuangliCard { EmptyHint("暂无符合条件的节气或节日") }
                } else {
                    filtered.forEach { item ->
                        val shape = RoundedCornerShape(16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(shape)
                                .background(palette.card)
                                .border(1.dp, palette.line, shape)
                                .clickable { onOpenDay(item.ymd) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val (iy, im, id) = HuangliEngine.parseYmd(item.ymd)
                            Column(
                                modifier = Modifier
                                    .width(52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.tint)
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("${im}月", fontSize = 9.sp, color = palette.muted)
                                Text(
                                    id.toString().padStart(2, '0'),
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Serif,
                                    color = palette.inkDeep,
                                )
                                Text(item.weekDay, fontSize = 9.sp, color = palette.muted)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        item.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.inkDeep,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    HuangliChip(
                                        text = item.kind,
                                        accent = when (item.kind) {
                                            "节气" -> palette.gold
                                            "假期" -> palette.bad
                                            else -> palette.ink
                                        },
                                    )
                                    if (item.badge.isNotBlank()) {
                                        Spacer(Modifier.width(4.dp))
                                        SealBox(item.badge, palette.bad, size = 20.dp)
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${iy}年 · ${item.lunarText}",
                                    fontSize = 11.sp,
                                    color = palette.muted,
                                )
                            }
                            Text(
                                if (item.daysFromStart == 0) "今天" else "${item.daysFromStart}天后",
                                fontSize = 11.sp,
                                color = if (item.daysFromStart == 0) palette.bad else palette.muted,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** 地区代码转中文名。 */
private fun regionName(region: String): String = when (region) {
    "HK" -> "香港"
    "TW" -> "台湾"
    else -> "内地"
}

/** 时辰养生子页（当前时辰详情 + 十二时辰列表）。 */
@Composable
private fun HealthPage(
    assets: HuangliAssets,
    day: HuangliDay,
    onBack: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val currentIndex = if (day.isToday) day.currentShichenIndex else 0
    val currentHealth = assets.health.getOrNull(currentIndex)
    val currentShichen = day.shichen.getOrNull(currentIndex)
    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "时辰养生", subtitle = "时辰作息参考", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            if (currentHealth != null) {
                // 当前时辰卡片
                val shape = RoundedCornerShape(22.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Brush.horizontalGradient(listOf(palette.ink, palette.inkDeep)))
                        .padding(16.dp),
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${currentHealth.name} · ${currentHealth.time}",
                                fontSize = 20.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                color = palette.onInk,
                            )
                            Spacer(Modifier.weight(1f))
                            currentShichen?.let { sc ->
                                HuangliChip(
                                    text = "${sc.tianShen} · ${if (sc.isJi) "吉" else "凶"}",
                                    selected = true,
                                    accent = if (sc.isJi) palette.good else palette.bad,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${currentHealth.meridian} · ${currentHealth.organ}",
                            fontSize = 13.sp,
                            color = palette.gold,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(currentHealth.focus, fontSize = 12.sp, color = palette.onInk.copy(alpha = 0.9f), lineHeight = 19.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("建议：${currentHealth.advice}", fontSize = 12.sp, color = Color(0xFFC9F0D6), lineHeight = 18.sp)
                        Text("避免：${currentHealth.avoid}", fontSize = 12.sp, color = Color(0xFFF7C6C1), lineHeight = 18.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            assets.health.forEachIndexed { index, h ->
                val sc = day.shichen.getOrNull(index)
                val isCurrent = day.isToday && index == currentIndex
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(shape)
                        .background(palette.card)
                        .border(
                            width = if (isCurrent) 1.5.dp else 1.dp,
                            color = if (isCurrent) palette.gold else palette.line,
                            shape = shape,
                        )
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            h.name,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(h.time, fontSize = 11.sp, color = palette.muted)
                        if (isCurrent) {
                            Spacer(Modifier.width(6.dp))
                            HuangliChip("当前时辰", selected = true, accent = palette.gold)
                        }
                        Spacer(Modifier.weight(1f))
                        if (sc != null) {
                            Text(
                                "${sc.ganZhi}时 · ${sc.tianShen}${if (sc.isJi) "吉" else "凶"}",
                                fontSize = 11.sp,
                                color = if (sc.isJi) palette.good else palette.bad,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("${h.meridian} · ${h.organ}", fontSize = 12.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    Text(h.focus, fontSize = 12.sp, color = palette.ink, lineHeight = 18.sp)
                    Spacer(Modifier.height(3.dp))
                    Text("宜：${h.advice}", fontSize = 11.sp, color = palette.good, lineHeight = 17.sp)
                    Text("忌：${h.avoid}", fontSize = 11.sp, color = palette.bad, lineHeight = 17.sp)
                }
            }
            Text(
                "传统经络时辰对照仅作作息参考，不代替医疗建议；请结合个人作息与身体状况安排。",
                fontSize = 11.sp,
                color = palette.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
        }
    }
}
