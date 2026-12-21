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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

/**
 * 祈愿与签语子页：问事抽签（12 支签 + 摇签动效 + 收藏/分享）+ 祈愿灯（3 种灯 + 心愿记录/还愿）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RitualPage(
    assets: HuangliAssets,
    palette: HuangliPalette,
    selectedDate: String,
    signFavs: List<HuangliSignFavorite>,
    lamps: List<HuangliLamp>,
    onBack: () -> Unit,
    onToggleSignFav: (String) -> Unit,
    onAddLamp: (String, String) -> Unit,
    onToggleLampFulfilled: (HuangliLamp) -> Unit,
    onDeleteLamp: (HuangliLamp) -> Unit,
    onPreviewPoster: (PosterPreviewData) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("draw") }
    var topicId by remember { mutableStateOf(assets.ritual.topics.firstOrNull()?.id ?: "daily") }
    var drawnSign by remember { mutableStateOf<RitualSign?>(null) }
    var shaking by remember { mutableStateOf(false) }
    var shakeAngle by remember { mutableStateOf(0f) }
    val topic = assets.ritual.topics.firstOrNull { it.id == topicId } ?: assets.ritual.topics.firstOrNull()

    /** 执行摇签动画并抽取一支签（尽量不连续重复）。 */
    fun doDraw() {
        if (shaking || assets.ritual.signs.isEmpty()) return
        scope.launch {
            val previous = drawnSign
            shaking = true
            drawnSign = null
            repeat(8) { i ->
                shakeAngle = if (i % 2 == 0) 9f else -9f
                delay(65)
            }
            shakeAngle = 0f
            val signs = assets.ritual.signs
            val pool = if (signs.size > 1 && previous != null) signs.filter { it.id != previous.id } else signs
            drawnSign = pool[Random.nextInt(pool.size)]
            shaking = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "祈愿与签语", subtitle = "心有所愿 · 行有所向", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            // 模式切换
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HuangliChip(
                    text = "问事抽签",
                    selected = mode == "draw",
                    onClick = { mode = "draw" },
                )
                HuangliChip(
                    text = "点一盏灯",
                    selected = mode == "lamp",
                    onClick = { mode = "lamp" },
                )
            }
            Spacer(Modifier.height(10.dp))

            if (mode == "draw") {
                // 话题选择
                HuangliCard {
                    SectionHeader(title = "问事抽签", subtitle = "心有所愿 · 行有所向")
                    Spacer(Modifier.height(8.dp))
                    Text("选择此刻想留意的话题", fontSize = 12.sp, color = palette.muted)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        assets.ritual.topics.forEach { t ->
                            HuangliChip(
                                text = t.label,
                                selected = topicId == t.id,
                                onClick = { topicId = t.id },
                            )
                        }
                    }
                    if (topic != null) {
                        Spacer(Modifier.height(6.dp))
                        Text("${topic.label}：${topic.hint}", fontSize = 12.sp, color = palette.muted)
                    }
                }
                Spacer(Modifier.height(10.dp))

                // 签筒区域
                HuangliCard(padding = PaddingValues(vertical = 16.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 170.dp, height = 200.dp)
                                .graphicsLayer { rotationZ = shakeAngle },
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                // 12 根签条
                                for (i in 0 until 12) {
                                    val t = i / 11f
                                    val x = w * (0.22f + 0.56f * t)
                                    val stickH = h * (0.42f + (i % 3) * 0.06f)
                                    val top = h * 0.08f + (i % 2) * h * 0.03f
                                    drawRoundRect(
                                        color = if (i % 2 == 0) Color(0xFFD8A85A) else Color(0xFFB98A45),
                                        topLeft = Offset(x - 4f, top),
                                        size = Size(8f, stickH),
                                        cornerRadius = CornerRadius(4f, 4f),
                                    )
                                }
                                // 签筒主体
                                drawRoundRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(palette.ink, palette.inkDeep, palette.ink),
                                    ),
                                    topLeft = Offset(w * 0.14f, h * 0.42f),
                                    size = Size(w * 0.72f, h * 0.48f),
                                    cornerRadius = CornerRadius(26f, 26f),
                                )
                                drawRoundRect(
                                    color = palette.gold.copy(alpha = 0.7f),
                                    topLeft = Offset(w * 0.14f, h * 0.42f),
                                    size = Size(w * 0.72f, h * 0.48f),
                                    cornerRadius = CornerRadius(26f, 26f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f),
                                )
                            }
                            Text(
                                "签筒",
                                fontSize = 20.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                color = palette.onInk,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (shaking) "签筒轻摇，静心等待…" else "静心默念所问之事，轻点下方摇签",
                            fontSize = 12.sp,
                            color = palette.muted,
                        )
                        Spacer(Modifier.height(10.dp))
                        GradientActionButton(
                            text = if (shaking) "摇签中…" else "摇签问事",
                            modifier = Modifier.width(200.dp),
                            onClick = { doDraw() },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // 签文结果
                val sign = drawnSign
                if (sign != null) {
                    val isFav = signFavs.any { it.signId == sign.id }
                    val shape = RoundedCornerShape(22.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(palette.card)
                            .border(1.5.dp, palette.gold.copy(alpha = 0.75f), shape)
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "第 ${sign.number} 签 · ${topic?.label.orEmpty()}",
                            fontSize = 12.sp,
                            color = palette.gold,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            sign.name,
                            fontSize = 30.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.height(10.dp))
                        sign.verse.forEach { line ->
                            Text(
                                line,
                                fontSize = 18.sp,
                                fontFamily = FontFamily.Serif,
                                color = palette.ink,
                                lineHeight = 28.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
                        Spacer(Modifier.height(12.dp))
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text("签意", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.gold)
                            Spacer(Modifier.height(4.dp))
                            Text(sign.meaning, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 21.sp)
                            Spacer(Modifier.height(10.dp))
                            Text("行动建议", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.gold)
                            Spacer(Modifier.height(4.dp))
                            Text(sign.action, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 21.sp)
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SoftActionButton(
                                text = if (isFav) "已收藏" else "收藏此签",
                                modifier = Modifier.weight(1f),
                                onClick = { onToggleSignFav(sign.id) },
                            )
                            SoftActionButton(
                                text = "分享签面",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        val bmp = withContext(Dispatchers.Default) {
                                            HuangliPoster.renderSignPoster(
                                                sign = sign,
                                                palette = palette,
                                                topicLabel = topic?.label.orEmpty(),
                                                provenance = assets.ritual.provenance,
                                            )
                                        }
                                        onPreviewPoster(
                                            PosterPreviewData(
                                                title = "分享签面",
                                                bitmap = bmp,
                                                fileName = HuangliPoster.posterFileName("huangli_sign_${sign.id}"),
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SoftActionButton(
                            text = "再抽一签",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { doDraw() },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    assets.ritual.provenance.ifBlank { "签文借传统意象表达日常启发，仅供文化娱乐参考。" },
                    fontSize = 11.sp,
                    color = palette.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                )
            } else {
                LampSection(
                    assets = assets,
                    palette = palette,
                    lamps = lamps,
                    onAddLamp = onAddLamp,
                    onToggleLampFulfilled = onToggleLampFulfilled,
                    onDeleteLamp = onDeleteLamp,
                    onPreviewPoster = onPreviewPoster,
                )
            }
        }
    }
}

/** 祈愿灯区域（3 种灯 + 心愿输入 + 我的祈愿列表）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LampSection(
    assets: HuangliAssets,
    palette: HuangliPalette,
    lamps: List<HuangliLamp>,
    onAddLamp: (String, String) -> Unit,
    onToggleLampFulfilled: (HuangliLamp) -> Unit,
    onDeleteLamp: (HuangliLamp) -> Unit,
    onPreviewPoster: (PosterPreviewData) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedLampId by remember { mutableStateOf(assets.ritual.lamps.firstOrNull()?.id ?: "peace") }
    var wish by remember { mutableStateOf("") }
    val selectedLamp = assets.ritual.lamps.firstOrNull { it.id == selectedLampId } ?: assets.ritual.lamps.firstOrNull()

    HuangliCard {
        SectionHeader(title = "祈愿灯", subtitle = "为心愿，留一盏光")
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            assets.ritual.lamps.forEach { lamp ->
                val selected = selectedLampId == lamp.id
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (selected) palette.tint else palette.paper)
                        .border(
                            width = if (selected) 1.8.dp else 1.dp,
                            color = if (selected) palette.gold else palette.line,
                            shape = shape,
                        )
                        .clickable { selectedLampId = lamp.id }
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        when (lamp.id) {
                            "peace" -> "🕯️"
                            "career" -> "🌟"
                            else -> "🏮"
                        },
                        fontSize = 24.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        lamp.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.inkDeep,
                    )
                    Text(
                        lamp.hint,
                        fontSize = 10.sp,
                        color = palette.muted,
                        textAlign = TextAlign.Center,
                        lineHeight = 14.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = wish,
            onValueChange = { wish = it.take(60) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("写下心愿（选填，最多 60 字）") },
            placeholder = { Text("愿牵挂的人平安自在…") },
            maxLines = 3,
        )
        Spacer(Modifier.height(10.dp))
        GradientActionButton(
            text = "点亮${selectedLamp?.label ?: "祈愿灯"}",
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (selectedLamp == null) return@GradientActionButton
                onAddLamp(selectedLamp.id, wish.trim())
                wish = ""
                Toast.makeText(context, "已点亮${selectedLamp.label}", Toast.LENGTH_SHORT).show()
            },
        )
    }
    Spacer(Modifier.height(10.dp))

    // 我的祈愿
    SectionHeader(title = "我的祈愿", subtitle = "共 ${lamps.size} 盏灯")
    Spacer(Modifier.height(8.dp))
    if (lamps.isEmpty()) {
        HuangliCard { EmptyHint("还没有祈愿灯。点一盏灯，留一份心意。") }
    } else {
        lamps.forEach { lamp ->
            val lampInfo = assets.ritual.lamps.firstOrNull { it.id == lamp.type }
            val dateText = remember(lamp.createdAt) {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(lamp.createdAt))
            }
            HuangliCard(
                modifier = Modifier.padding(bottom = 8.dp),
                padding = PaddingValues(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(palette.tint, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (lamp.type) {
                                "peace" -> "🕯️"
                                "career" -> "🌟"
                                else -> "🏮"
                            },
                            fontSize = 18.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                lampInfo?.label ?: "祈愿灯",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.inkDeep,
                            )
                            Spacer(Modifier.width(6.dp))
                            HuangliChip(
                                text = if (lamp.fulfilled) "已还愿" else "祈愿中",
                                selected = true,
                                accent = if (lamp.fulfilled) palette.gold else palette.good,
                            )
                        }
                        Text(dateText, fontSize = 10.sp, color = palette.muted)
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val data = withContext(Dispatchers.Default) {
                                    buildLampPosterData(lamp, lampInfo, palette)
                                }
                                onPreviewPoster(data)
                            }
                        },
                    ) {
                        Text("分享", fontSize = 12.sp, color = palette.ink)
                    }
                }
                if (lamp.wish.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "「${lamp.wish}」",
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Serif,
                        color = palette.inkDeep,
                        lineHeight = 21.sp,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftActionButton(
                        text = if (lamp.fulfilled) "恢复祈愿" else "还愿",
                        modifier = Modifier.weight(1f),
                        onClick = { onToggleLampFulfilled(lamp) },
                    )
                    SoftActionButton(
                        text = "删除",
                        modifier = Modifier.weight(1f),
                        onClick = { onDeleteLamp(lamp) },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** 构建祈愿灯分享海报数据。 */
private fun buildLampPosterData(
    lamp: HuangliLamp,
    lampInfo: RitualLamp?,
    palette: HuangliPalette,
): PosterPreviewData {
    val type = lampInfo ?: RitualLamp(lamp.type, "祈愿灯", "留一盏灯，照看心愿")
    val bitmap = HuangliPoster.renderLampPoster(type, lamp.wish, palette, includeWish = lamp.wish.isNotBlank())
    return PosterPreviewData("分享祈愿灯", bitmap, HuangliPoster.posterFileName("huangli_lamp_${lamp.type}"))
}

/**
 * 日期工具子页：公历 → 农历 与 农历 → 公历 双向换算。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalculatorPage(
    assets: HuangliAssets,
    today: String,
    onBack: () -> Unit,
    onOpenDay: (String) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val context = LocalContext.current
    var mode by remember { mutableStateOf("solar") }

    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "日期工具", subtitle = "公农历日期换算", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HuangliChip(
                    text = "公历 → 农历",
                    selected = mode == "solar",
                    onClick = { mode = "solar" },
                )
                HuangliChip(
                    text = "农历 → 公历",
                    selected = mode == "lunar",
                    onClick = { mode = "lunar" },
                )
            }
            Spacer(Modifier.height(10.dp))

            if (mode == "solar") {
                var solarDate by remember { mutableStateOf(today) }
                val result = remember(solarDate) {
                    val (y, m, d) = HuangliEngine.parseYmd(solarDate)
                    HuangliEngine.solarToLunar(y, m, d)
                }
                HuangliCard {
                    SectionHeader(title = "选择公历日期", subtitle = "点击日期可切换")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.tint)
                            .clickable { pickDate(context, solarDate) { solarDate = it } }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "$solarDate ${HuangliEngine.weekDayName(solarDate)}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.inkDeep,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (result != null) {
                    HuangliCard {
                        SectionHeader(title = "农历结果", subtitle = "公历 $solarDate ${result.weekDay}")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            result.lunarText,
                            fontSize = 22.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.height(8.dp))
                        InfoRow("生肖", result.shengXiao)
                        InfoRow("干支", "${result.yearGanZhi}年 ${result.monthGanZhi}月 ${result.dayGanZhi}日")
                        InfoRow("纳音", result.naYin)
                        InfoRow("节气", result.jieQi.ifBlank { "非节气日" })
                        InfoRow("宜", result.yi.take(8).joinToString("、").ifBlank { "无" })
                        InfoRow("忌", result.ji.take(8).joinToString("、").ifBlank { "无" })
                        Spacer(Modifier.height(10.dp))
                        GradientActionButton(
                            text = "查看当日完整黄历",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenDay(solarDate) },
                        )
                    }
                } else {
                    HuangliCard { EmptyHint("该公历日期暂不支持换算（支持 1901-2100 年）") }
                }
            } else {
                // 农历转公历
                val todayLunarYear = remember(today) {
                    val (y, m, d) = HuangliEngine.parseYmd(today)
                    HuangliEngine.solarToLunar(y, m, d)?.lunarYear ?: y
                }
                var lunarYear by remember { mutableIntStateOf(todayLunarYear) }
                var signedMonth by remember { mutableIntStateOf(1) }
                var lunarDay by remember { mutableIntStateOf(1) }
                val monthOptions = remember(lunarYear) { HuangliEngine.lunarMonthOptions(lunarYear) }
                val safeMonth = monthOptions.firstOrNull { it.first == signedMonth }?.first ?: monthOptions.firstOrNull()?.first ?: 1
                val dayCount = remember(lunarYear, safeMonth) { HuangliEngine.lunarMonthDayCount(lunarYear, safeMonth) }
                val safeDay = lunarDay.coerceIn(1, dayCount)
                val monthLabel = monthOptions.firstOrNull { it.first == safeMonth }?.second ?: "正月"
                val solarYmd = remember(lunarYear, safeMonth, safeDay) {
                    HuangliEngine.lunarToSolar(lunarYear, kotlin.math.abs(safeMonth), safeDay, safeMonth < 0)
                }

                HuangliCard {
                    SectionHeader(title = "选择农历日期", subtitle = "支持闰月与大小月")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        IconButton(onClick = { lunarYear = (lunarYear - 1).coerceAtLeast(HuangliEngine.MIN_YEAR) }) {
                            Text("－", fontSize = 18.sp, color = palette.ink)
                        }
                        Text(
                            "${lunarYear}年",
                            fontSize = 19.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        IconButton(onClick = { lunarYear = (lunarYear + 1).coerceAtMost(HuangliEngine.MAX_YEAR) }) {
                            Text("＋", fontSize = 18.sp, color = palette.ink)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("月份", fontSize = 12.sp, color = palette.muted)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        monthOptions.forEach { (value, label) ->
                            HuangliChip(
                                text = label,
                                selected = safeMonth == value,
                                onClick = {
                                    signedMonth = value
                                    lunarDay = lunarDay.coerceIn(1, HuangliEngine.lunarMonthDayCount(lunarYear, value))
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("日期（共 $dayCount 天）", fontSize = 12.sp, color = palette.muted)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (d in 1..dayCount) {
                            HuangliChip(
                                text = HuangliEngine.lunarDayLabel(d),
                                selected = safeDay == d,
                                onClick = { lunarDay = d },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                HuangliCard {
                    SectionHeader(title = "公历结果", subtitle = "农历 $lunarYear 年 $monthLabel ${HuangliEngine.lunarDayLabel(safeDay)}")
                    Spacer(Modifier.height(8.dp))
                    if (solarYmd != null) {
                        Text(
                            "$solarYmd ${HuangliEngine.weekDayName(solarYmd)}",
                            fontSize = 22.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.height(10.dp))
                        GradientActionButton(
                            text = "查看当日完整黄历",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenDay(solarYmd) },
                        )
                    } else {
                        Text("该农历日期不存在，请检查闰月或日期。", fontSize = 13.sp, color = palette.bad)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * 黄历小百科子页：439 条术语搜索 + 分类筛选 + 详情弹窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlossaryPage(
    assets: HuangliAssets,
    onBack: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("全部") }
    var selected by remember { mutableStateOf<GlossaryTerm?>(null) }
    val categories = remember(assets) {
        listOf("全部") + assets.glossary.map { it.categoryLabel }.distinct()
    }
    val filtered = remember(query, category, assets) {
        val q = query.trim()
        assets.glossary.filter { term ->
            val catOk = category == "全部" || term.categoryLabel == category
            val queryOk = q.isEmpty() ||
                term.term.contains(q, ignoreCase = true) ||
                term.aliases.any { it.contains(q, ignoreCase = true) } ||
                term.summary.contains(q, ignoreCase = true) ||
                term.explanation.contains(q, ignoreCase = true)
            catOk && queryOk
        }
    }

    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(title = "黄历小百科", subtitle = "读懂黄历术语", onBack = onBack)
        Column(modifier = Modifier.padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = palette.muted) },
                trailingIcon = {
                    if (query.isNotBlank()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空搜索", tint = palette.muted)
                        }
                    }
                },
                placeholder = { Text("搜索术语、别名或解释") },
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                categories.forEach { cat ->
                    HuangliChip(
                        text = cat,
                        selected = category == cat,
                        onClick = { category = cat },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("共 ${filtered.size} 条", fontSize = 11.sp, color = palette.muted)
        }
        Spacer(Modifier.height(4.dp))
        if (filtered.isEmpty()) {
            EmptyHint("未找到相关术语，试试其他关键词或切换分类")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { term ->
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(palette.card)
                            .border(1.dp, palette.line, shape)
                            .clickable { selected = term }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    term.term,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.inkDeep,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(term.categoryLabel, fontSize = 10.sp, color = palette.gold)
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                term.summary,
                                fontSize = 12.sp,
                                color = palette.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp,
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    val detail = selected
    if (detail != null) {
        GlossaryTermDialog(term = detail, onDismiss = { selected = null })
    }
}

/**
 * 梦境手记子页：本地记录梦境 + 4 篇示例解读 + 离线关键词意象参考（非 AI）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DreamPage(
    assets: HuangliAssets,
    palette: HuangliPalette,
    dreams: List<HuangliDreamEntry>,
    today: String,
    onBack: () -> Unit,
    onAddDream: (HuangliDreamEntry) -> Unit,
    onDeleteDream: (HuangliDreamEntry) -> Unit,
) {
    val context = LocalContext.current
    var view by remember { mutableStateOf("hub") }
    var selectedEntry by remember { mutableStateOf<HuangliDreamEntry?>(null) }
    var selectedSample by remember { mutableStateOf<DreamSample?>(null) }
    // 编辑器状态
    var title by remember { mutableStateOf("") }
    var dreamDate by remember { mutableStateOf(today) }
    var mood by remember { mutableStateOf("平静") }
    var dreamText by remember { mutableStateOf("") }
    var contextText by remember { mutableStateOf("") }
    val moods = listOf("平静", "开心", "紧张", "难过", "好奇", "疲惫", "不安")

    Column(Modifier.fillMaxSize()) {
        HuangliTopBar(
            title = when (view) {
                "editor" -> "记下我的梦"
                "reading" -> "梦境解读"
                "sample" -> "示例解读"
                else -> "梦境手记"
            },
            subtitle = "把梦记下来，慢慢读懂自己",
            onBack = {
                when (view) {
                    "editor", "reading", "sample" -> view = "hub"
                    else -> onBack()
                }
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            when (view) {
                "hub" -> {
                    // 开场卡
                    val shape = RoundedCornerShape(22.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Brush.horizontalGradient(listOf(palette.ink, palette.inkDeep)))
                            .padding(18.dp),
                    ) {
                        Column {
                            Text(
                                "把梦记下来，慢慢读懂自己。",
                                fontSize = 20.sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                color = palette.onInk,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "记下一段梦，从传统意象与梦中细节，看看它与你此刻的联系。",
                                fontSize = 12.sp,
                                color = palette.onInk.copy(alpha = 0.86f),
                                lineHeight = 18.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("一夜有梦 · 醒来有光", fontSize = 12.sp, color = palette.gold)
                                Spacer(Modifier.weight(1f))
                                Text("🌙", fontSize = 26.sp)
                            }
                            Spacer(Modifier.height(12.dp))
                            GradientActionButton(
                                text = "记下我的梦",
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    title = ""
                                    dreamDate = today
                                    mood = "平静"
                                    dreamText = ""
                                    contextText = ""
                                    view = "editor"
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // 示例解读
                    SectionHeader(title = "看看这些梦的解读", subtitle = "4 篇离线示例 · 传统意象与自我觉察")
                    Spacer(Modifier.height(8.dp))
                    assets.dreams.forEach { sample ->
                        val sShape = RoundedCornerShape(16.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(sShape)
                                .background(palette.card)
                                .border(1.dp, palette.line, sShape)
                                .clickable {
                                    selectedSample = sample
                                    view = "sample"
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(sample.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
                                Text("${sample.mood} · 示例", fontSize = 11.sp, color = palette.muted)
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    // 我的梦册
                    SectionHeader(title = "我的梦册", subtitle = "共 ${dreams.size} 条 · 仅保存在本机")
                    Spacer(Modifier.height(8.dp))
                    if (dreams.isEmpty()) {
                        HuangliCard { EmptyHint("还没有记录。记下一段梦，从意象与细节慢慢读懂自己。") }
                    } else {
                        dreams.forEach { entry ->
                            val eShape = RoundedCornerShape(16.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .clip(eShape)
                                    .background(palette.card)
                                    .border(1.dp, palette.line, eShape)
                                    .clickable {
                                        selectedEntry = entry
                                        view = "reading"
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        entry.title.ifBlank { "我的梦" },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.inkDeep,
                                    )
                                    Text(
                                        "${entry.date} · ${entry.mood} · ${entry.readingTitle}",
                                        fontSize = 11.sp,
                                        color = palette.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                "editor" -> {
                    HuangliCard {
                        SectionHeader(title = "你还记得哪些片段？", subtitle = "不必写成完整的故事，一个场景或一句话也可以")
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it.take(40) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("给这一页起个名字（选填）") },
                            placeholder = { Text("例如：没赶上的那班车") },
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.tint)
                                .clickable { pickDate(context, dreamDate) { dreamDate = it } }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("梦醒日期：$dreamDate", fontSize = 13.sp, color = palette.inkDeep)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("醒来时的感觉", fontSize = 12.sp, color = palette.muted)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            moods.forEach { m ->
                                HuangliChip(
                                    text = m,
                                    selected = mood == m,
                                    onClick = { mood = m },
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = dreamText,
                            onValueChange = { dreamText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("梦里发生了什么？（必填）") },
                            placeholder = { Text("场景、人物、声音，或一个清楚的画面……") },
                            minLines = 4,
                            maxLines = 8,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = contextText,
                            onValueChange = { contextText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("现实背景（选填）") },
                            placeholder = { Text("最近在忙什么、担心什么，可以留空") },
                            maxLines = 3,
                        )
                        Spacer(Modifier.height(10.dp))
                        GradientActionButton(
                            text = "生成本地意象解读",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (dreamText.trim().isEmpty()) {
                                    Toast.makeText(context, "请先写下梦里的片段", Toast.LENGTH_SHORT).show()
                                    return@GradientActionButton
                                }
                                val entry = buildLocalDreamReading(
                                    title = title.trim(),
                                    date = dreamDate,
                                    mood = mood,
                                    dream = dreamText.trim(),
                                    context = contextText.trim(),
                                )
                                onAddDream(entry)
                                selectedEntry = entry
                                view = "reading"
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "离线本地意象参考（非 AI）：根据梦中常见意象与传统心理视角给出自我觉察提示，仅供娱乐与情绪梳理参考。",
                            fontSize = 11.sp,
                            color = palette.muted,
                            lineHeight = 16.sp,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                "reading" -> {
                    val entry = selectedEntry
                    if (entry != null) {
                        DreamReadingView(
                            title = entry.title.ifBlank { "我的梦" },
                            date = entry.date,
                            mood = entry.mood,
                            dream = entry.dream,
                            context = entry.context,
                            readingTitle = entry.readingTitle,
                            tradition = entry.tradition,
                            details = entry.details,
                            reality = entry.reality,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftActionButton(
                                text = "删除这条梦",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onDeleteDream(entry)
                                    selectedEntry = null
                                    view = "hub"
                                },
                            )
                            SoftActionButton(
                                text = "返回梦册",
                                modifier = Modifier.weight(1f),
                                onClick = { view = "hub" },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                "sample" -> {
                    val sample = selectedSample
                    if (sample != null) {
                        DreamReadingView(
                            title = sample.title,
                            date = "示例",
                            mood = sample.mood,
                            dream = sample.dream,
                            context = sample.context,
                            readingTitle = "示例解读 · ${sample.label}",
                            tradition = sample.tradition,
                            details = sample.details,
                            reality = sample.reality,
                        )
                        Spacer(Modifier.height(10.dp))
                        SoftActionButton(
                            text = "返回梦境手记",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { view = "hub" },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

/** 梦境解读展示组件（示例与本地记录共用）。 */
@Composable
private fun DreamReadingView(
    title: String,
    date: String,
    mood: String,
    dream: String,
    context: String,
    readingTitle: String,
    tradition: String,
    details: List<Pair<String, String>>,
    reality: String,
) {
    val palette = LocalHuangliPalette.current
    HuangliCard {
        Text(readingTitle, fontSize = 11.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            title,
            fontSize = 20.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            color = palette.inkDeep,
        )
        Spacer(Modifier.height(4.dp))
        Text("$date · $mood", fontSize = 11.sp, color = palette.muted)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.tint)
                .padding(12.dp),
        ) {
            Text(dream, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 20.sp)
        }
        if (context.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("现实背景：$context", fontSize = 12.sp, color = palette.muted, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text("传统意象", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.gold)
        Spacer(Modifier.height(4.dp))
        Text(tradition, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 21.sp)
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("可以留意的细节", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.gold)
            Spacer(Modifier.height(6.dp))
            details.forEach { (head, body) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.paper)
                        .border(1.dp, palette.line, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Text(head, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
                    Spacer(Modifier.height(2.dp))
                    Text(body, fontSize = 12.sp, color = palette.muted, lineHeight = 18.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("与现实联系", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = palette.gold)
        Spacer(Modifier.height(4.dp))
        Text(reality, fontSize = 13.sp, color = palette.inkDeep, lineHeight = 21.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "以上解读仅作自我觉察与情绪梳理参考，不构成预言、诊断或医疗建议。",
            fontSize = 11.sp,
            color = palette.muted,
            lineHeight = 16.sp,
        )
    }
}

/** 梦中意象关键词参考表：(关键词列表, 意象名, 参考解读)。 */
private data class DreamSymbol(val keywords: List<String>, val name: String, val reading: String)

private val DREAM_SYMBOLS = listOf(
    DreamSymbol(listOf("水", "河", "海", "湖", "雨", "游泳", "洪水"), "水", "水常被看作情绪与生命力的象征；清澈平静的水多对应安稳，浑浊或汹涌的水可提醒你留意近期情绪起伏。"),
    DreamSymbol(listOf("飞", "翅膀", "翱翔", "腾空"), "飞行", "飞行常与自由、突破限制和视野变化有关，也可能反映你对新方向的期待与顾虑。"),
    DreamSymbol(listOf("坠落", "掉落", "掉下去", "摔下", "踩空"), "坠落", "坠落梦常出现在压力变化或掌控感下降的阶段，提醒你关注现实中的不安与疲惫。"),
    DreamSymbol(listOf("追", "逃跑", "逃", "躲"), "追赶", "被追赶的情节常与想回避的压力或未完成的事务有关，可以想想最近有什么一直拖着没面对。"),
    DreamSymbol(listOf("考试", "考场", "答题", "迟到", "赶车", "车站", "飞机", "误点", "赶不上"), "赶路与考试", "赶车、迟到或考试类梦境，常与时间压力、准备不足的担心有关，反映你对结果的在意。"),
    DreamSymbol(listOf("门", "走廊", "迷宫", "迷路", "找不到", "出口"), "门与迷路", "门、走廊与迷路常呈现寻找方向的过程；反复找不到出口时，可以把它看作内心在梳理选择的信号。"),
    DreamSymbol(listOf("蛇"), "蛇", "蛇在传统意象中既有变化、智慧的一面，也可能对应潜藏的不安；结合梦里的情绪理解更重要。"),
    DreamSymbol(listOf("猫", "狗"), "猫狗", "猫狗常与陪伴、亲近关系或直觉有关，梦里它们的亲疏态度可映照你对某段关系的感受。"),
    DreamSymbol(listOf("鱼"), "鱼", "鱼常与丰足、机会和潜意识中的灵感有关，水中游动的状态也可对照你近期的状态。"),
    DreamSymbol(listOf("牙", "牙齿", "掉牙"), "牙齿", "掉牙梦常与形象焦虑、表达受阻或生活阶段变化有关，也可能只是身体紧张带来的梦。"),
    DreamSymbol(listOf("火", "燃烧", "火灾", "烟"), "火", "火象征热情、能量与冲突；温暖的火与失控的火含义不同，可结合梦中的情绪体会。"),
    DreamSymbol(listOf("山", "爬山", "登高", "山顶"), "山", "山常代表目标与挑战，攀登的过程比是否登顶更能反映你对当前目标的态度。"),
    DreamSymbol(listOf("房子", "旧家", "房间", "老屋", "家"), "房屋", "房屋常被看作自我与安全感的投射；旧家与老房间容易唤起记忆和归属感。"),
    DreamSymbol(listOf("亲人", "父母", "妈妈", "爸爸", "外婆", "奶奶", "爷爷", "孩子", "去世"), "亲人", "梦见亲人常与牵挂、记忆和情感联结有关，尤其是日常相处的细节，更多是内心的思念与照顾。"),
    DreamSymbol(listOf("光", "太阳", "月亮", "星星", "夜", "黑"), "光与夜", "光与夜常对应希望与不确定感的交替，梦境里的明暗变化可映照你当下的心境。"),
    DreamSymbol(listOf("镜子", "照镜子"), "镜子", "镜子常与自我审视、身份感有关，梦里镜中的样子可留意你对自我的期待。"),
    DreamSymbol(listOf("桥", "过桥", "河岸", "渡口"), "桥", "桥象征过渡与连接，可能对应你正在经历的选择、转变或关系联结。"),
    DreamSymbol(listOf("哭", "眼泪", "笑", "愤怒", "生气", "害怕", "恐惧"), "情绪", "梦里强烈的情绪往往是现实感受的放大，醒来后先接纳它，再慢慢分辨它想提醒什么。"),
)

/** 离线梦境解读生成（关键词意象匹配 + 情绪/背景联系 + 免责声明）。 */
private fun buildLocalDreamReading(
    title: String,
    date: String,
    mood: String,
    dream: String,
    context: String,
): HuangliDreamEntry {
    val matched = DREAM_SYMBOLS.filter { symbol ->
        symbol.keywords.any { dream.contains(it) }
    }.take(4)
    val readingTitle = if (matched.isEmpty()) {
        "梦境意象参考"
    } else {
        "梦境意象参考：${matched.joinToString("、") { it.name }}"
    }
    val tradition = if (matched.isEmpty()) {
        "这段梦暂未匹配到常见传统意象。可以从梦中反复出现的场景、人物与醒来时的感受入手，慢慢梳理它与你近期生活的联系。传统解梦更多被看作日常思绪的映照，而不是确定的预言。"
    } else {
        "传统解梦常把梦中的场景与情绪看作日常思绪的映照，而不是确定的预言。" +
            matched.joinToString("") { it.reading }
    }
    val details = ArrayList<Pair<String, String>>()
    matched.forEach { details.add(it.name to it.reading) }
    details.add(
        "醒来时的感受（$mood）" to
            "情绪是理解梦境的重要线索。醒来时的$mood 感受，比梦里的具体画面更值得先被看见和接纳。",
    )
    if (context.isNotBlank()) {
        details.add(
            "现实背景" to "你写下的现实背景是「$context」。可以留意梦里的情节是否与这份现实感受有呼应，但不必把梦当作现实的结论。",
        )
    } else {
        details.add(
            "现实联系" to "可以回想最近让你牵挂的一件事，看看它是否在梦里换了一种形式出现；如果没有，也不必勉强寻找对应。",
        )
    }
    val reality = if (context.isNotBlank()) {
        "你在现实中写下了「$context」。梦里的情节与情绪可以和这份背景放在一起理解，这只是一种自我觉察的视角，并不替你决定现实中的选择。"
    } else {
        "梦境常把白天的思绪、情绪与记忆重新组合。把它当作一次和自己对话的机会，关注醒来后的感受与需要，而不是预测吉凶。"
    }
    return HuangliDreamEntry(
        id = UUID.randomUUID().toString(),
        title = title,
        date = date,
        mood = mood,
        dream = dream,
        context = context,
        readingTitle = readingTitle,
        tradition = tradition,
        details = details,
        reality = reality,
        createdAt = System.currentTimeMillis(),
    )
}
