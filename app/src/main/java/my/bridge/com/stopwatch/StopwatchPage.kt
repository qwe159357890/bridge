package my.bridge.com.stopwatch

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 页面背景（浅暖纸色）。 */
private val SwBackground = Color(0xFFF7F3EA)

/** 表盘与计次卡片底色。 */
private val SwPaper = Color(0xFFFFFDF8)

/** 卡片与描边色。 */
private val SwBorder = Color(0xFFE8E0D2)

/** 主要文字墨色。 */
private val SwInk = Color(0xFF23211D)

/** 次要文字灰色。 */
private val SwSecondary = Color(0xFF8B8478)

/** 品牌蓝强调色（秒针、主按钮、百分秒）。 */
private val SwAccent = Color(0xFF1A6EE8)

/** 计次按钮浅蓝底。 */
private val SwAccentSoft = Color(0xFFE7EFFF)

/** 次级按钮浅灰暖底。 */
private val SwFuncBg = Color(0xFFEDE7DB)

/** 最快圈绿色。 */
private val SwFast = Color(0xFF2E9E6B)

/** 最快圈浅绿底。 */
private val SwFastSoft = Color(0xFFE7F5EE)

/** 最慢圈红色。 */
private val SwSlow = Color(0xFFD9534F)

/** 最慢圈浅红底。 */
private val SwSlowSoft = Color(0xFFFBEAE9)

/** 暂停状态橙色。 */
private val SwPaused = Color(0xFFE69138)

/** 未运行状态圆点灰色。 */
private val SwIdleDot = Color(0xFFC9C2B6)

/** 计次次数与平均用时次要文字色。 */
private val SwLapMeta = Color(0xFF6F685D)

/** 等宽数字文字样式（避免计时数字抖动）。 */
private val TabularTextStyle = TextStyle(fontFeatureSettings = "tnum")

/** 秒表计次统计结果（用于最快/最慢/平均标注）。 */
private data class StopwatchLapStats(
    val fastestMs: Long,
    val slowestMs: Long,
    val averageMs: Long,
    val hasSpread: Boolean,
)

// 渲染秒表全屏页面
/**
 * 秒表全屏页面（工具页「秒表」宫格进入的全屏覆盖层）。
 *
 * 顶部为圆形模拟秒表表盘与数字读数，中部为两个 76dp 大号操作按钮（计次/归零、开始/暂停/继续），
 * 下方为计次记录卡片。计时基于墙钟时间戳计算，运行状态与计次记录实时保存到本机，
 * 退出页面或进程重建后仍按真实时间继续；不启动后台服务、不常驻通知。
 */
@Composable
fun StopwatchPage() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(StopwatchPrefs.load(context)) }

    // 同步状态到界面并持久化
    /**
     * 更新内存中的秒表状态并落盘持久化。
     *
     * @param next 新的秒表状态
     */
    fun persist(next: StopwatchState) {
        state = next
        StopwatchPrefs.save(context, next)
    }

    // 开始、暂停或继续计时
    /**
     * 处理右侧主按钮：根据当前状态开始、暂停或继续计时并保存状态。
     *
     * 暂停时把已计时毫秒数写入累计值并清空开始时间；开始/继续时记录当前时间戳作为起点。
     */
    fun togglePrimary() {
        val now = System.currentTimeMillis()
        val next = if (state.running) {
            state.copy(
                running = false,
                accumulatedMs = state.elapsedMs(now),
                startAt = 0L,
            )
        } else {
            state.copy(
                running = true,
                startAt = now,
            )
        }
        persist(next)
    }

    // 记录一次计次
    /**
     * 运行中记录一圈计次：计算本圈用时与总计用时并插入到列表最前。
     */
    fun recordLap() {
        if (!state.running) return
        val now = System.currentTimeMillis()
        val elapsed = state.elapsedMs(now)
        val lastTotal = state.laps.firstOrNull()?.totalMs ?: 0L
        val lapMs = (elapsed - lastTotal).coerceAtLeast(0L)
        val nextIndex = (state.laps.firstOrNull()?.index ?: 0) + 1
        val lap = StopwatchLap(index = nextIndex, lapMs = lapMs, totalMs = elapsed)
        persist(state.copy(laps = (listOf(lap) + state.laps).take(StopwatchPrefs.MAX_LAPS)))
    }

    // 归零重置秒表
    /**
     * 暂停状态下归零：清空累计时间与全部计次记录并保存。
     */
    fun resetStopwatch() {
        persist(StopwatchState())
    }

    BackHandler {
        StopwatchUiState.close()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SwBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            StopwatchTopBar(onBack = { StopwatchUiState.close() })
            StopwatchDialSection(
                state = state,
                modifier = Modifier.fillMaxWidth(),
            )
            StopwatchControls(
                state = state,
                onLeft = {
                    if (state.running) {
                        recordLap()
                    } else if (state.accumulatedMs > 0L || state.laps.isNotEmpty()) {
                        resetStopwatch()
                    }
                },
                onRight = { togglePrimary() },
                modifier = Modifier.fillMaxWidth(),
            )
            StopwatchLapsSection(
                laps = state.laps,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

// 渲染秒表顶部标题栏
/**
 * 秒表页面顶部标题栏（返回按钮与标题）。
 *
 * @param onBack 点击返回回调
 */
@Composable
private fun StopwatchTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = SwInk,
            )
        }
        Text(
            text = "秒表",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = SwInk,
        )
    }
}

// 渲染顶部表盘与状态区
/**
 * 秒表顶部区域：圆形模拟表盘（外圈 60 个秒刻度与 5~60 数字、内圈 30 分钟子表盘、
 * 蓝色主秒针）、表盘内数字读数与运行状态/本圈实时用时。
 *
 * 运行中通过逐帧刷新更新读数与指针；暂停或退出页面后停止刷新，重新进入时按时间戳恢复。
 *
 * @param state 当前秒表状态
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchDialSection(
    state: StopwatchState,
    modifier: Modifier = Modifier,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(state.running) {
        if (!state.running) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            withFrameNanos { }
        }
    }

    val elapsed = if (state.running) state.elapsedMs(nowMs) else state.accumulatedMs
    val showLong = StopwatchFormat.hour(elapsed) > 0L
    val mainText = if (showLong) StopwatchFormat.longMain(elapsed) else StopwatchFormat.shortMain(elapsed)
    val centisText = ".${StopwatchFormat.centis(elapsed)}"
    val paused = !state.running && (state.accumulatedMs > 0L || state.laps.isNotEmpty())
    val statusText = when {
        state.running -> "计时中"
        paused -> "已暂停"
        else -> "准备就绪"
    }
    val dotColor = when {
        state.running -> SwFast
        paused -> SwPaused
        else -> SwIdleDot
    }
    val lastTotal = state.laps.firstOrNull()?.totalMs
    val showCurrentLap = lastTotal != null && elapsed > 0L
    val currentLapMs = if (lastTotal != null) (elapsed - lastTotal).coerceAtLeast(0L) else 0L

    Column(
        modifier = modifier.padding(top = 14.dp, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val dialSize = minOf(264.dp, maxWidth)
            Box(
                modifier = Modifier
                    .size(dialSize)
                    .shadow(elevation = 12.dp, shape = CircleShape, clip = false)
                    .background(SwPaper, CircleShape)
                    .border(1.dp, SwBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                StopwatchDialFace(
                    dialSize = dialSize,
                    modifier = Modifier.fillMaxSize(),
                )
                StopwatchHands(
                    elapsedMs = elapsed,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = dialSize * 0.22f),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = mainText,
                        modifier = Modifier.alignByBaseline(),
                        fontSize = if (showLong) 32.sp else 44.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SwInk,
                        style = TabularTextStyle,
                    )
                    Text(
                        text = centisText,
                        modifier = Modifier
                            .alignByBaseline()
                            .padding(start = 2.dp),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SwAccent,
                        style = TabularTextStyle,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.height(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StopwatchStatusDot(color = dotColor, pulsing = state.running)
            Text(
                text = statusText,
                fontSize = 12.sp,
                color = SwSecondary,
            )
            if (showCurrentLap) {
                Text(
                    text = "·",
                    fontSize = 12.sp,
                    color = SwSecondary,
                )
                Text(
                    text = "本圈 ${StopwatchFormat.full(currentLapMs)}",
                    fontSize = 12.sp,
                    color = SwLapMeta,
                    style = TabularTextStyle,
                )
            }
        }
    }
}

// 渲染状态圆点
/**
 * 渲染运行状态指示圆点，计时中带轻微呼吸闪烁。
 *
 * @param color 圆点颜色
 * @param pulsing 是否呼吸闪烁
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchStatusDot(
    color: Color,
    pulsing: Boolean,
    modifier: Modifier = Modifier,
) {
    val baseModifier = modifier
        .size(7.dp)
        .clip(CircleShape)
        .background(color)
    if (!pulsing) {
        Box(modifier = baseModifier)
        return
    }
    val transition = rememberInfiniteTransition(label = "秒表状态点")
    val dotAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "状态点透明度",
    )
    Box(modifier = baseModifier.graphicsLayer { alpha = dotAlpha })
}

// 渲染静态表盘刻度与数字
/**
 * 绘制表盘静态部分：外圈 60 个秒刻度、5~60 数字标签、内圈 30 分钟子表盘刻度与数字。
 *
 * 静态画布不随计时刷新重绘，只有尺寸变化时重新绘制。
 *
 * @param dialSize 表盘边长（dp）
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchDialFace(
    dialSize: Dp,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val unitDp = dialSize.value / 300f
    val outerLabelStyle = remember(unitDp) {
        TextStyle(
            color = SwInk,
            fontSize = (12f * unitDp).sp,
            fontWeight = FontWeight.Medium,
        )
    }
    val innerLabelStyle = remember(unitDp) {
        TextStyle(
            color = Color(0xFF5B554B),
            fontSize = (8.5f * unitDp).sp,
            fontWeight = FontWeight.Medium,
        )
    }
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 300f
        val center = Offset(size.width / 2f, size.height / 2f)
        val minorColor = Color(0xFFB4AC9F)

        // 外圈 60 个秒刻度，每 5 秒一个主刻度并标注数字（顶部 60）
        for (i in 0 until 60) {
            val major = i % 5 == 0
            val angle = i * 6f
            val outer = polarPoint(center, 134f * unit, angle)
            val inner = polarPoint(center, (if (major) 121f else 127f) * unit, angle)
            drawLine(
                color = if (major) SwInk else minorColor,
                start = outer,
                end = inner,
                strokeWidth = (if (major) 1.9f else 1.1f) * unit,
                cap = StrokeCap.Round,
            )
            if (major) {
                val labelText = if (i == 0) "60" else i.toString()
                val layout = textMeasurer.measure(text = labelText, style = outerLabelStyle)
                val pos = polarPoint(center, 104f * unit, angle)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = pos.x - layout.size.width / 2f,
                        y = pos.y - layout.size.height / 2f,
                    ),
                )
            }
        }

        // 内圈 30 分钟子表盘：顶部为 30，顺时针 5/10/15/20/25
        val subCenter = Offset(center.x, center.y + 58f * unit)
        drawCircle(
            color = Color(0xFFDED5C4),
            radius = 40f * unit,
            center = subCenter,
            style = Stroke(width = 1f * unit),
        )
        for (s in 0 until 30) {
            val major = s % 5 == 0
            val angle = s * 12f
            val outer = polarPoint(subCenter, 37f * unit, angle)
            val inner = polarPoint(subCenter, (if (major) 31f else 34f) * unit, angle)
            drawLine(
                color = if (major) SwInk else minorColor,
                start = outer,
                end = inner,
                strokeWidth = (if (major) 1.2f else 0.8f) * unit,
            )
            if (major) {
                val labelText = if (s == 0) "30" else s.toString()
                val layout = textMeasurer.measure(text = labelText, style = innerLabelStyle)
                val pos = polarPoint(subCenter, 24f * unit, angle)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = pos.x - layout.size.width / 2f,
                        y = pos.y - layout.size.height / 2f,
                    ),
                )
            }
        }
    }
}

// 渲染动态指针
/**
 * 绘制表盘动态部分：蓝色主秒针（60 秒一圈、按百分秒平滑转动）、内圈子表盘分针
 * （30 分钟一圈）与中心轴帽。
 *
 * @param elapsedMs 当前已计时毫秒数
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchHands(
    elapsedMs: Long,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 300f
        val center = Offset(size.width / 2f, size.height / 2f)
        val subCenter = Offset(center.x, center.y + 58f * unit)

        // 主秒针：60 秒一圈，按百分秒平滑转动
        val secondAngle = ((elapsedMs % 60_000L) / 60_000f) * 360f
        rotate(degrees = secondAngle, pivot = center) {
            drawLine(
                color = SwAccent,
                start = Offset(center.x, center.y + 22f * unit),
                end = Offset(center.x, center.y - 106f * unit),
                strokeWidth = 3.2f * unit,
                cap = StrokeCap.Round,
            )
        }

        // 内圈子表盘分针：30 分钟一圈
        val minuteAngle = ((elapsedMs / 60_000f) % 30f) * 12f
        rotate(degrees = minuteAngle, pivot = subCenter) {
            drawLine(
                color = SwInk,
                start = subCenter,
                end = Offset(subCenter.x, subCenter.y - 20f * unit),
                strokeWidth = 2.2f * unit,
                cap = StrokeCap.Round,
            )
        }

        // 子表盘中心圆点与主表盘中心轴帽
        drawCircle(color = SwInk, radius = 3.2f * unit, center = subCenter)
        drawCircle(color = SwInk, radius = 7f * unit, center = center)
        drawCircle(color = SwAccent, radius = 3.4f * unit, center = center)
    }
}

// 计算表盘圆上的坐标
/**
 * 计算表盘圆上指定角度与半径处的坐标（0 度在顶部，顺时针增加）。
 *
 * @param center 圆心坐标
 * @param radius 半径（像素）
 * @param angleDeg 角度（度，0 度在顶部顺时针）
 * @return 对应坐标
 */
private fun polarPoint(center: Offset, radius: Float, angleDeg: Float): Offset {
    val rad = (angleDeg - 90f) * PI.toFloat() / 180f
    return Offset(
        x = center.x + radius * cos(rad),
        y = center.y + radius * sin(rad),
    )
}

// 渲染操作按钮区
/**
 * 秒表操作区：左右两个 76dp 高的大按钮，随状态切换为
 * 「计次 / 开始」「计次 / 暂停」「归零 / 继续」。
 *
 * @param state 当前秒表状态
 * @param onLeft 点击左侧按钮（计次或归零）
 * @param onRight 点击右侧按钮（开始、暂停或继续）
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchControls(
    state: StopwatchState,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paused = !state.running && (state.accumulatedMs > 0L || state.laps.isNotEmpty())
    val leftEnabled = state.running || paused
    val leftText: String
    val leftBackground: Color
    val leftForeground: Color
    when {
        state.running -> {
            leftText = "计次"
            leftBackground = SwAccentSoft
            leftForeground = SwAccent
        }
        paused -> {
            leftText = "归零"
            leftBackground = SwFuncBg
            leftForeground = SwInk
        }
        else -> {
            leftText = "计次"
            leftBackground = SwFuncBg
            leftForeground = SwInk
        }
    }
    val rightText = when {
        state.running -> "暂停"
        paused -> "继续"
        else -> "开始"
    }
    Row(
        modifier = modifier.padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StopwatchActionButton(
            text = leftText,
            background = leftBackground,
            foreground = leftForeground,
            enabled = leftEnabled,
            onClick = onLeft,
            modifier = Modifier.weight(1f),
        )
        StopwatchActionButton(
            text = rightText,
            background = SwAccent,
            foreground = Color.White,
            enabled = true,
            onClick = onRight,
            modifier = Modifier.weight(1f),
        )
    }
}

// 渲染单个大操作按钮
/**
 * 单个圆角大操作按钮（高 76dp、全圆角、20sp 半粗体文字）。
 *
 * @param text 按钮文字
 * @param background 背景色
 * @param foreground 文字颜色
 * @param enabled 是否可点击
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchActionButton(
    text: String,
    background: Color,
    foreground: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(76.dp)
            .clip(RoundedCornerShape(38.dp))
            .background(if (enabled) background else background.copy(alpha = 0.38f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) foreground else foreground.copy(alpha = 0.45f),
        )
    }
}

// 渲染计次记录区域
/**
 * 秒表计次记录区：标题栏显示次数与平均用时，卡片内按最新在前展示每次计次，
 * 两圈以上自动标注「最快」与「最慢」。
 *
 * @param laps 计次记录列表（最新在前）
 * @param modifier 布局修饰符
 */
@Composable
private fun StopwatchLapsSection(
    laps: List<StopwatchLap>,
    modifier: Modifier = Modifier,
) {
    val stats = remember(laps) {
        if (laps.isEmpty()) {
            null
        } else {
            var sum = 0L
            var fastest = Long.MAX_VALUE
            var slowest = Long.MIN_VALUE
            laps.forEach { lap ->
                sum += lap.lapMs
                if (lap.lapMs < fastest) fastest = lap.lapMs
                if (lap.lapMs > slowest) slowest = lap.lapMs
            }
            StopwatchLapStats(
                fastestMs = fastest,
                slowestMs = slowest,
                averageMs = sum / laps.size,
                hasSpread = laps.size >= 2 && slowest > fastest,
            )
        }
    }
    Column(modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "计次记录",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SwSecondary,
            )
            if (stats != null) {
                val summary = buildString {
                    append("共 ${laps.size} 次")
                    if (laps.size >= 2) {
                        append(" · 平均 ${StopwatchFormat.full(stats.averageMs)}")
                    }
                }
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    color = SwSecondary,
                    style = TabularTextStyle,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(SwPaper)
                .border(1.dp, SwBorder, RoundedCornerShape(18.dp)),
        ) {
            if (laps.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "点击「计次」记录每圈用时",
                        fontSize = 12.sp,
                        color = SwSecondary,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(laps, key = { _, lap -> lap.index }) { index, lap ->
                        val isFastest = stats != null && stats.hasSpread && lap.lapMs == stats.fastestMs
                        val isSlowest = stats != null && stats.hasSpread && lap.lapMs == stats.slowestMs
                        StopwatchLapRow(
                            lap = lap,
                            isFastest = isFastest,
                            isSlowest = isSlowest,
                            showDivider = index < laps.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

// 渲染单条计次记录
/**
 * 计次列表中的一条记录：左侧次数与最快/最慢标签，中间单圈用时，右侧总计用时。
 *
 * @param lap 计次记录
 * @param isFastest 是否为最快圈
 * @param isSlowest 是否为最慢圈
 * @param showDivider 是否显示底部分割线
 */
@Composable
private fun StopwatchLapRow(
    lap: StopwatchLap,
    isFastest: Boolean,
    isSlowest: Boolean,
    showDivider: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.width(64.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "第 ${lap.index} 次",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = SwSecondary,
                    maxLines = 1,
                )
                if (isFastest || isSlowest) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isFastest) SwFastSoft else SwSlowSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (isFastest) "最快" else "最慢",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isFastest) SwFast else SwSlow,
                        )
                    }
                }
            }
            Text(
                text = StopwatchFormat.full(lap.lapMs),
                modifier = Modifier.weight(1f),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    isFastest -> SwFast
                    isSlowest -> SwSlow
                    else -> SwInk
                },
                textAlign = TextAlign.End,
                maxLines = 1,
                style = TabularTextStyle,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "总计 ${StopwatchFormat.full(lap.totalMs)}",
                modifier = Modifier.width(104.dp),
                fontSize = 12.sp,
                color = SwSecondary,
                textAlign = TextAlign.End,
                maxLines = 1,
                style = TabularTextStyle,
            )
        }
        if (showDivider) {
            HorizontalDivider(color = SwBorder.copy(alpha = 0.65f), thickness = 1.dp)
        }
    }
}
