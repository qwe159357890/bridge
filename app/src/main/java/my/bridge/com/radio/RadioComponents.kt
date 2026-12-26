package my.bridge.com.radio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import my.bridge.com.R

/**
 * 收音机页面配色（与定档原型 CSS 变量一一对应）。
 */
internal object RadioColors {
    val Bg = Color(0xFFF4F7FB)
    val Card = Color(0xFFFFFFFF)
    val Text = Color(0xFF16233A)
    val Muted = Color(0xFF6B7A90)
    val Soft = Color(0xFF93A1B5)
    val Line = Color(0xFFE6ECF4)
    val Brand = Color(0xFF1A6EE8)
    val BrandSoft = Color(0xFFEAF2FF)
    val Amber = Color(0xFFE08A00)
    val AmberSoft = Color(0xFFFFF6E6)
    val Green = Color(0xFF16A34A)
    val Red = Color(0xFFDC2626)
}

/** 数字等宽字体样式（对应 CSS font-variant-numeric: tabular-nums）。 */
internal val TnumStyle = TextStyle(fontFeatureSettings = "tnum")

// 监听页面是否处于前台可见
/**
 * 观察当前 Lifecycle 是否处于 RESUMED 状态（用于暂停后台动画省电）
 *
 * @return 页面可见返回 true
 */
@Composable
internal fun rememberRadioResumed(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

// 渲染收音机顶栏
/**
 * 收音机顶栏：返回按钮 + 标题「收音机」+ 管理按钮 + 搜索按钮。
 *
 * @param onBack 返回工具页回调
 * @param onSearchClick 顶栏搜索按钮回调（聚焦并滚动到搜索框）
 * @param onManageClick 管理面板按钮回调
 */
@Composable
internal fun RadioTopBar(
    onBack: () -> Unit,
    onSearchClick: () -> Unit,
    onManageClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(Color(0xF0F4F7FB))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioIconButton(
            iconRes = R.drawable.ic_radio_back,
            contentDescription = "返回工具页",
            onClick = onBack,
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = "收音机",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
            color = RadioColors.Text,
        )
        Spacer(Modifier.weight(1f))
        RadioIconButton(
            iconRes = R.drawable.ic_radio_manage,
            contentDescription = "收音机管理",
            onClick = onManageClick,
        )
        Spacer(Modifier.width(2.dp))
        RadioIconButton(
            iconRes = R.drawable.ic_radio_search,
            contentDescription = "搜索电台",
            onClick = onSearchClick,
        )
    }
}

// 渲染顶栏圆形图标按钮
/**
 * 顶栏图标按钮（38dp 圆形点击区 + 21dp 图标）。
 *
 * @param iconRes 图标资源
 * @param contentDescription 图标语义描述
 * @param onClick 点击回调
 */
@Composable
internal fun RadioIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = Color(0xFF2B3C55),
            modifier = Modifier.size(21.dp),
        )
    }
}

// 渲染收音机主卡片
/**
 * 收音机主卡片（hero）：状态、频率台名、频段与流源、音波、双旋钮、播放控制与四辅助按钮。
 *
 * 视觉与交互逐项对齐定档原型主卡片。
 *
 * @param state 页面状态
 * @param station 当前选中电台
 * @param badge 当前频段档下的频率徽章
 * @param source 当前选中流源
 * @param tunePosition 调台旋钮归一化位置（0~1）
 * @param tuneEnabled 调台旋钮是否可用（当前列表非空）
 * @param onBandClick 频段档点击回调
 * @param onSourcePillClick 流源胶囊点击回调
 * @param onPlayClick 播放/暂停按钮回调
 * @param onPrevClick 上一台回调
 * @param onNextClick 下一台回调
 * @param onStopClick 停止回调
 * @param onFavClick 收藏回调
 * @param onShuffleClick 随机听回调
 * @param onTimerClick 睡眠定时回调
 * @param onTuneDragMove 调台旋钮拖动中回调（归一化位置）
 * @param onTuneDragEnd 调台旋钮拖动结束回调
 * @param onTuneDisabled 调台旋钮在列表为空时点击回调
 * @param onTuneWheel 调台旋钮滚轮回调（deltaY 原始值）
 * @param onTuneKey 调台旋钮方向键回调（+1 / -1）
 * @param onVolumeDragMove 音量旋钮拖动中回调（归一化位置）
 * @param onVolumeDragEnd 音量旋钮拖动结束回调
 * @param onVolumeWheel 音量旋钮滚轮回调（deltaY 原始值）
 * @param onVolumeKey 音量旋钮方向键回调（+12? 由页面换算）
 */
@Composable
internal fun RadioHeroCard(
    state: RadioState,
    station: RadioStation,
    badge: RadioFreqBadge,
    source: RadioSource,
    tunePosition: Float,
    tuneEnabled: Boolean,
    onBandClick: (String) -> Unit,
    onSourcePillClick: () -> Unit,
    onPlayClick: () -> Unit,
    onPrevClick: () -> Unit,
    onNextClick: () -> Unit,
    onStopClick: () -> Unit,
    onFavClick: () -> Unit,
    onShuffleClick: () -> Unit,
    onTimerClick: () -> Unit,
    onTuneDragMove: (Float) -> Unit,
    onTuneDragEnd: () -> Unit,
    onTuneDisabled: () -> Unit,
    onTuneWheel: (Float) -> Unit,
    onTuneKey: (Int) -> Unit,
    onVolumeDragMove: (Float) -> Unit,
    onVolumeDragEnd: () -> Unit,
    onVolumeWheel: (Float) -> Unit,
    onVolumeKey: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val playing = state.status == RadioStatus.PLAYING
    val shadowColor = if (playing) Color(0x211A6EE8) else Color(0x14173B70)
    val borderColor = if (playing) Color(0xFFCFE2FF) else Color(0xFFE4ECF6)
    val favorite = station.id in state.favorites
    val bitrateText = if (source.format == "MP3") {
        if (source.bitrate > 0) "${source.bitrate} kbps" else "MP3"
    } else {
        "HLS 直播"
    }
    val baseMeta = "${station.region} · ${station.category} · ${station.sources.size} 个流源"
    val heroMeta = state.currentTrackTitle?.takeIf { it.isNotBlank() }
        ?.let { "$baseMeta · 正在播放：$it" }
        ?: baseMeta
    val timerActive = state.sleepRemainingMs > 0L
    val timerLabel = if (timerActive) {
        val minutes = ((state.sleepRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        "定时 ${minutes}分"
    } else {
        "睡眠定时"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (playing) 12.dp else 10.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFFCFDFF), Color(0xFFF4F9FF)),
                ),
            )
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x38FFC46B), Color(0x00FFC46B)),
                        center = Offset(size.width * 0.94f, size.height * 0.02f),
                        radius = 170.dp.toPx(),
                    ),
                )
            }
            .border(1.dp, borderColor, shape)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
    ) {
        // 顶部状态行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioStatusIndicator(state.status)
        }

        Spacer(Modifier.height(4.dp))

        // 频率与副频
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = badge.unit,
                modifier = Modifier
                    .alignByBaseline()
                    .graphicsLayer { translationY = -2.dp.toPx() },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = RadioColors.Amber,
                maxLines = 1,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = badge.value,
                modifier = Modifier.alignByBaseline(),
                fontSize = 37.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp,
                color = Color(0xFF0F2544),
                style = TnumStyle,
                maxLines = 1,
            )
            badge.alt?.let { alt ->
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFF3F7FC))
                        .border(1.dp, Color(0xFFE3ECF7), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${alt.band} ${RadioCatalog.formatFreqValue(alt)}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                        color = Color(0xFF5B708C),
                        style = TnumStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // 电台名称与元信息
        Text(
            text = station.name,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            fontSize = 17.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF17263F),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = heroMeta,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = Color(0xFF7B889B),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // 频段切换 + 流源胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioBandSwitch(
                currentBand = state.band,
                onSelect = onBandClick,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            RadioSourcePill(count = station.sources.size, onClick = onSourcePillClick)
        }

        // 音波条 + 码率
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioWaveBars(
                status = state.status,
                volume = state.volume,
                modifier = Modifier
                    .weight(1f)
                    .height(30.dp),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = bitrateText,
                modifier = Modifier.widthIn(min = 52.dp),
                textAlign = TextAlign.End,
                fontSize = 10.5.sp,
                color = Color(0xFF7E8EA6),
                style = TnumStyle,
                maxLines = 1,
            )
        }

        // 旋钮 + 播放控制
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioKnobColumn(
                label = "调台",
                sub = "拖动旋转",
                modifier = Modifier.width(80.dp),
            ) {
                RadioKnob(
                    position = tunePosition,
                    isVolume = false,
                    enabled = tuneEnabled,
                    modifier = Modifier.size(76.dp),
                    onDragMove = onTuneDragMove,
                    onDragEnd = onTuneDragEnd,
                    onDisabledTap = onTuneDisabled,
                    onWheel = onTuneWheel,
                    onKeyStep = onTuneKey,
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioTransportButton(
                    iconRes = R.drawable.ic_radio_prev,
                    contentDescription = "上一台",
                    onClick = onPrevClick,
                )
                Spacer(Modifier.width(10.dp))
                RadioPlayButton(status = state.status, onClick = onPlayClick)
                Spacer(Modifier.width(10.dp))
                RadioTransportButton(
                    iconRes = R.drawable.ic_radio_next,
                    contentDescription = "下一台",
                    onClick = onNextClick,
                )
            }
            RadioKnobColumn(
                label = "音量 ${state.volume}",
                sub = "拖动调节",
                modifier = Modifier.width(80.dp),
            ) {
                RadioKnob(
                    position = state.volume / 100f,
                    isVolume = true,
                    enabled = true,
                    modifier = Modifier.size(76.dp),
                    onDragMove = onVolumeDragMove,
                    onDragEnd = onVolumeDragEnd,
                    onDisabledTap = {},
                    onWheel = onVolumeWheel,
                    onKeyStep = onVolumeKey,
                )
            }
        }

        // 辅助操作行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RadioUtilButton(
                iconRes = R.drawable.ic_radio_stop,
                label = "停止",
                active = false,
                onClick = onStopClick,
                modifier = Modifier.weight(1f),
            )
            RadioUtilButton(
                iconRes = if (favorite) R.drawable.ic_radio_star_fill else R.drawable.ic_radio_star,
                label = if (favorite) "已收藏" else "收藏",
                active = favorite,
                activeBg = RadioColors.AmberSoft,
                activeBorder = Color(0xFFFFD591),
                activeColor = Color(0xFFD27A00),
                onClick = onFavClick,
                modifier = Modifier.weight(1f),
            )
            RadioUtilButton(
                iconRes = R.drawable.ic_radio_shuffle,
                label = "随机听",
                active = false,
                onClick = onShuffleClick,
                modifier = Modifier.weight(1f),
            )
            RadioUtilButton(
                iconRes = R.drawable.ic_radio_timer,
                label = timerLabel,
                active = timerActive,
                activeBg = RadioColors.BrandSoft,
                activeBorder = Color(0xFFB7D3FF),
                activeColor = RadioColors.Brand,
                onClick = onTimerClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// 渲染播放状态指示器
/**
 * 状态指示器：圆点 + 中文状态文案（含播放呼吸环与连接脉冲）。
 *
 * @param status 当前播放状态
 */
@Composable
internal fun RadioStatusIndicator(status: RadioStatus) {
    val label = when (status) {
        RadioStatus.IDLE -> "按播放键开机"
        RadioStatus.CONNECTING -> "正在调谐…"
        RadioStatus.PLAYING -> "正在收听"
        RadioStatus.PAUSED -> "已暂停"
        RadioStatus.STOPPED -> "已停止"
    }
    val textColor = when (status) {
        RadioStatus.PLAYING -> Color(0xFF15803D)
        RadioStatus.CONNECTING -> Color(0xFFB45309)
        RadioStatus.PAUSED, RadioStatus.STOPPED -> Color(0xFF64748B)
        else -> RadioColors.Muted
    }
    val dotColor = when (status) {
        RadioStatus.PLAYING -> RadioColors.Green
        RadioStatus.CONNECTING -> RadioColors.Amber
        else -> Color(0xFFC2CCD9)
    }
    val transition = rememberInfiniteTransition(label = "statusDot")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )
    Row(
        modifier = Modifier.height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(7.dp)) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            when (status) {
                RadioStatus.PLAYING -> {
                    val ringAlpha = 0.13f - 0.08f * breath
                    val ringRadius = radius + (4f + 2f * breath) * 1.dp.toPx()
                    drawCircle(
                        color = RadioColors.Green.copy(alpha = ringAlpha),
                        radius = ringRadius + 1.dp.toPx(),
                        center = center,
                    )
                    drawCircle(color = dotColor, radius = radius, center = center)
                }

                RadioStatus.CONNECTING -> {
                    drawCircle(
                        color = dotColor.copy(alpha = 1f - 0.65f * pulse),
                        radius = radius * (1f - 0.22f * pulse),
                        center = center,
                    )
                }

                else -> drawCircle(color = dotColor, radius = radius, center = center)
            }
        }
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
    }
}

// 渲染频段档切换
/**
 * 频段档切换（全部 / FM 调频 / AM 中波 / 频道）。
 *
 * @param currentBand 当前频段档
 * @param onSelect 选择回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioBandSwitch(
    currentBand: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        RadioBands.ALL to "全部",
        RadioBands.FM to "FM 调频",
        RadioBands.AM to "AM 中波",
        RadioBands.CHANNEL to "频道",
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFE9EFF7))
            .padding(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            options.forEach { (value, label) ->
                val active = currentBand == value
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(25.dp)
                        .then(
                            if (active) {
                                Modifier.shadow(
                                    2.dp,
                                    shape,
                                    clip = false,
                                    ambientColor = Color(0x1F214A88),
                                    spotColor = Color(0x1F214A88),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clip(shape)
                        .background(if (active) Color.White else Color.Transparent)
                        .clickable { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) RadioColors.Brand else Color(0xFF61728A),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

// 渲染流源胶囊
/**
 * 流源胶囊（显示「N 个流源」，点击打开流源管理弹窗）。
 *
 * @param count 流源数量
 * @param onClick 点击回调
 */
@Composable
internal fun RadioSourcePill(count: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(shape)
            .background(Color(0xFFF5F9FE))
            .border(1.dp, Color(0xFFE2EBF6), shape)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_radio_source),
            contentDescription = "查看并切换流源",
            tint = Color(0xFF4C6587),
            modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = "$count 个流源",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF4C6587),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 音波条内部单柱状态（相位与速度随机、当前高度平滑插值）。
 *
 * @param current 当前高度比例（0~1）
 * @param phase 随机相位
 * @param speed 随机速度
 */
private class RadioWaveBarState(
    var current: Float,
    val phase: Float,
    val speed: Float,
)

// 渲染主卡片音波条
/**
 * 主卡片音波条（30 根渐变柱，按定档原型公式逐帧动画并用真实 PCM 电平轻微调制）。
 *
 * @param status 当前播放状态
 * @param volume 当前音量（0~100）
 * @param modifier 修饰符
 */
@Composable
internal fun RadioWaveBars(
    status: RadioStatus,
    volume: Int,
    modifier: Modifier = Modifier,
) {
    val bars = remember {
        List(30) {
            RadioWaveBarState(
                current = 0.08f,
                phase = Random.nextFloat() * (PI.toFloat() * 2f),
                speed = 1.8f + Random.nextFloat() * 2.4f,
            )
        }
    }
    val latestStatus = rememberUpdatedState(status)
    val latestVolume = rememberUpdatedState(volume)
    val resumed = rememberRadioResumed()
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(resumed, status) {
        if (!resumed) return@LaunchedEffect
        val fast = status == RadioStatus.PLAYING || status == RadioStatus.CONNECTING
        while (true) {
            withFrameNanos { nanos ->
                val t = nanos / 1_000_000_000f
                val st = latestStatus.value
                val playing = st == RadioStatus.PLAYING
                val connecting = st == RadioStatus.CONNECTING
                val amp = 0.32f + 0.68f * (latestVolume.value / 100f)
                val realLevel = RadioAudioTap.currentLevel()
                val realFactor = if (realLevel > 0.02f) 0.88f + 0.12f * realLevel else 1f
                for (i in bars.indices) {
                    val b = bars[i]
                    val target = when {
                        playing -> {
                            val s1 = sin(t * b.speed + b.phase)
                            val s2 = sin(t * (b.speed * 1.73f) + b.phase * 1.4f + i * 0.38f)
                            val s3 = sin(t * 0.8f + i * 0.55f)
                            val raw = (0.24f + 0.76f * abs(s1 * 0.58f + s2 * 0.3f + s3 * 0.12f)) *
                                amp * realFactor
                            raw.coerceIn(0.12f, 1f)
                        }

                        connecting -> 0.13f + 0.12f * abs(sin(t * 3.2f + i * 0.34f))

                        else -> 0.13f + 0.11f * abs(sin(i * 0.58f + 0.7f)) +
                            0.02f * abs(sin(t * 1.1f + i * 0.4f))
                    }
                    b.current += (target - b.current) * (if (playing) 0.24f else 0.13f)
                }
                frame += 1
            }
            if (!fast) delay(100L)
        }
    }
    val shape = RoundedCornerShape(10.dp)
    Canvas(
        modifier = modifier
            .clip(shape)
            .background(if (status == RadioStatus.PLAYING) Color(0xFFE8F2FF) else Color(0xFFEDF4FE)),
    ) {
        if (frame < 0) return@Canvas
        val padH = 8.dp.toPx()
        val padV = 3.dp.toPx()
        val gap = 3.dp.toPx()
        val count = bars.size
        val availableWidth = size.width - padH * 2
        val barWidth = ((availableWidth - gap * (count - 1)) / count).coerceAtLeast(1f)
        val maxHeight = (size.height - padV * 2).coerceAtLeast(1f)
        val bottom = size.height - padV
        val alpha = if (status == RadioStatus.PLAYING) 1f else 0.45f
        for (i in 0 until count) {
            val x = padH + i * (barWidth + gap)
            val barHeight = maxHeight * bars[i].current.coerceIn(0.02f, 1f)
            val top = bottom - barHeight
            val brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF69B8FF), Color(0xFF1A6EE8)),
                startY = top,
                endY = bottom,
            )
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(2.dp.toPx()),
                alpha = alpha,
            )
        }
    }
}

// 渲染旋钮列
/**
 * 旋钮列：旋钮 + 主标签 + 副说明。
 *
 * @param label 主标签文案（如「调台」「音量 80」）
 * @param sub 副说明文案（如「拖动旋转」）
 * @param modifier 修饰符
 * @param content 旋钮内容
 */
@Composable
internal fun RadioKnobColumn(
    label: String,
    sub: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        content()
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF33425A),
            style = TnumStyle,
            maxLines = 1,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = sub,
            fontSize = 9.5.sp,
            color = Color(0xFF96A4B7),
            letterSpacing = 0.2.sp,
            maxLines = 1,
        )
    }
}

// 渲染可拖动旋转旋钮
/**
 * 可拖动旋转旋钮（调台 / 音量）。
 *
 * 支持按住拖动旋转（角度累积、指针捕获语义）、鼠标滚轮与方向键；
 * 拖动期间使用本地角度保持视觉连续，释放后回弹到状态派生位置。
 *
 * @param position 归一化位置（0~1，0 对应 -135°，1 对应 +135°）
 * @param isVolume 是否音量旋钮（影响指针/刻度高亮配色与音量进度弧）
 * @param enabled 是否可用（调台列表为空时不可拖动）
 * @param modifier 修饰符
 * @param onDragMove 拖动中回调（归一化位置）
 * @param onDragEnd 拖动结束回调
 * @param onDisabledTap 不可用时按下回调
 * @param onWheel 滚轮回调（原始 deltaY）
 * @param onKeyStep 方向键回调（+1 增大/下一台，-1 减小/上一台）
 */
@Composable
internal fun RadioKnob(
    position: Float,
    isVolume: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onDragMove: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDisabledTap: () -> Unit,
    onWheel: (Float) -> Unit,
    onKeyStep: (Int) -> Unit,
) {
    val latestPosition = rememberUpdatedState(position)
    val latestEnabled = rememberUpdatedState(enabled)
    val latestOnDragMove = rememberUpdatedState(onDragMove)
    val latestOnDragEnd = rememberUpdatedState(onDragEnd)
    val latestOnDisabledTap = rememberUpdatedState(onDisabledTap)
    val latestOnWheel = rememberUpdatedState(onWheel)
    val latestOnKeyStep = rememberUpdatedState(onKeyStep)

    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val effectivePosition = (dragPosition ?: position).coerceIn(0f, 1f)
    val focusRequester = remember { FocusRequester() }
    val pointerColor = if (isVolume) RadioColors.Brand else RadioColors.Amber

    Box(
        modifier = modifier
            .clip(CircleShape)
            .semantics {
                contentDescription = if (isVolume) "音量旋钮" else "调台旋钮"
                stateDescription = if (isVolume) {
                    "音量 ${(position * 100f).roundToInt()}"
                } else {
                    "调台位置 ${(position * 100f).roundToInt()}%"
                }
            }
            .pointerInput(Unit) {
                val boxSize = size
                awaitPointerEventScope {
                    var activeId: PointerId? = null
                    var startAngle = -135f
                    var accum = 0f
                    var lastPointerAngle = 0f
                    val center = Offset(boxSize.width / 2f, boxSize.height / 2f)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val change = event.changes.firstOrNull() ?: continue
                            if (change.isConsumed) continue
                            val dy = change.scrollDelta.y
                            val dx = change.scrollDelta.x
                            val delta = if (abs(dy) >= abs(dx)) dy else dx
                            if (delta != 0f) {
                                latestOnWheel.value(delta)
                                change.consume()
                            }
                            continue
                        }
                        if (activeId == null) {
                            if (event.type != PointerEventType.Press) continue
                            val change = event.changes.firstOrNull { it.pressed } ?: continue
                            if (!latestEnabled.value) {
                                latestOnDisabledTap.value()
                                continue
                            }
                            activeId = change.id
                            val startPos = latestPosition.value.coerceIn(0f, 1f)
                            startAngle = -135f + startPos * 270f
                            accum = 0f
                            lastPointerAngle = Math.toDegrees(
                                atan2(
                                    (change.position.y - center.y).toDouble(),
                                    (change.position.x - center.x).toDouble(),
                                ),
                            ).toFloat()
                            dragPosition = startPos
                            runCatching { focusRequester.requestFocus() }
                            change.consume()
                        } else {
                            val change = event.changes.firstOrNull { it.id == activeId } ?: continue
                            if (!change.pressed) {
                                dragPosition = null
                                activeId = null
                                latestOnDragEnd.value()
                                change.consume()
                                continue
                            }
                            val pointerAngle = Math.toDegrees(
                                atan2(
                                    (change.position.y - center.y).toDouble(),
                                    (change.position.x - center.x).toDouble(),
                                ),
                            ).toFloat()
                            var delta = pointerAngle - lastPointerAngle
                            while (delta > 180f) delta -= 360f
                            while (delta < -180f) delta += 360f
                            accum += delta
                            lastPointerAngle = pointerAngle
                            val newAngle = (startAngle + accum).coerceIn(-135f, 135f)
                            val newPos = (newAngle + 135f) / 270f
                            dragPosition = newPos
                            latestOnDragMove.value(newPos)
                            change.consume()
                        }
                    }
                }
            }
            .focusRequester(focusRequester)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.DirectionRight -> {
                        latestOnKeyStep.value(1)
                        true
                    }

                    Key.DirectionDown, Key.DirectionLeft -> {
                        latestOnKeyStep.value(-1)
                        true
                    }

                    else -> false
                }
            }
            .focusable(),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s = size.minDimension / 88f
            val center = Offset(size.width / 2f, size.height / 2f)
            val activeIndex = (effectivePosition * 10f).roundToInt().coerceIn(0, 10)
            for (i in 0..10) {
                val deg = -135f + i * 27f
                val rad = Math.toRadians((deg - 90f).toDouble())
                val p1 = Offset(
                    center.x + 38f * s * cos(rad).toFloat(),
                    center.y + 38f * s * sin(rad).toFloat(),
                )
                val p2 = Offset(
                    center.x + 33.4f * s * cos(rad).toFloat(),
                    center.y + 33.4f * s * sin(rad).toFloat(),
                )
                val color = when {
                    i == activeIndex -> pointerColor
                    i < activeIndex -> if (isVolume) Color(0xFF4C93F6) else Color(0xFFF0A63A)
                    else -> Color(0xFFC5D0DF)
                }
                val width = (if (i == activeIndex) 2.4f else 1.8f) * s
                drawLine(
                    color = color,
                    start = p1,
                    end = p2,
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )
            }
            if (isVolume) {
                val arcR = 30.2f * s
                val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
                val arcSize = Size(arcR * 2f, arcR * 2f)
                drawArc(
                    color = Color(0xFFDCE6F2),
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 3.2f * s, cap = StrokeCap.Round),
                )
                if (effectivePosition > 0.001f) {
                    drawArc(
                        color = RadioColors.Brand,
                        startAngle = 135f,
                        sweepAngle = 270f * effectivePosition,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2f * s, cap = StrokeCap.Round),
                    )
                }
            }
            val faceR = 26.2f * s
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White, Color(0xFFF2F6FB), Color(0xFFDFE8F3)),
                    start = Offset(center.x - faceR, center.y - faceR),
                    end = Offset(center.x + faceR, center.y + faceR),
                ),
                radius = faceR,
                center = center,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(1f, 1f, 1f, 0.96f),
                        Color(1f, 1f, 1f, 0.18f),
                        Color(1f, 1f, 1f, 0f),
                    ),
                    center = Offset(center.x - 8f * s, center.y - 11.5f * s),
                    radius = 37.7f * s,
                ),
                radius = faceR,
                center = center,
            )
            drawCircle(
                color = Color(0xFFD5E0ED),
                radius = faceR,
                center = center,
                style = Stroke(width = 1.2f * s),
            )
            drawCircle(
                color = Color(0x8CCBD8E8),
                radius = 21.4f * s,
                center = center,
                style = Stroke(width = 1f * s),
            )
            val angle = -135f + effectivePosition * 270f
            rotate(degrees = angle, pivot = center) {
                drawLine(
                    color = pointerColor,
                    start = Offset(center.x, center.y),
                    end = Offset(center.x, center.y - 21f * s),
                    strokeWidth = 2.8f * s,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = pointerColor,
                    radius = 3f * s,
                    center = Offset(center.x, center.y - 22f * s),
                )
            }
        }
    }
}

// 渲染圆形播放控制小按钮
/**
 * 圆形播放控制小按钮（上一台 / 下一台）。
 *
 * @param iconRes 图标资源
 * @param contentDescription 语义描述
 * @param onClick 点击回调
 */
@Composable
internal fun RadioTransportButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(38.dp)
            .shadow(2.dp, shape, ambientColor = Color(0x0D173B70), spotColor = Color(0x0D173B70))
            .clip(shape)
            .background(Color.White)
            .border(1.dp, Color(0xFFE0E9F3), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = Color(0xFF334760),
            modifier = Modifier.size(17.dp),
        )
    }
}

// 渲染中央大播放按钮
/**
 * 中央大播放按钮（播放 / 暂停 / 调谐旋转圈）。
 *
 * @param status 当前播放状态
 * @param onClick 点击回调
 */
@Composable
internal fun RadioPlayButton(status: RadioStatus, onClick: () -> Unit) {
    val shape = CircleShape
    val connecting = status == RadioStatus.CONNECTING
    val playing = status == RadioStatus.PLAYING
    val gradient = if (connecting) {
        listOf(Color(0xFF4C94FF), Color(0xFF2573E6))
    } else {
        listOf(Color(0xFF3F8DFF), Color(0xFF1A6EE8))
    }
    Box(
        modifier = Modifier
            .size(56.dp)
            .shadow(8.dp, shape, ambientColor = Color(0x521A6EE8), spotColor = Color(0x521A6EE8))
            .clip(shape)
            .background(Brush.verticalGradient(gradient))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            connecting -> RadioSpinner()
            playing -> Icon(
                painter = painterResource(R.drawable.ic_radio_pause),
                contentDescription = "暂停",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )

            else -> Icon(
                painter = painterResource(R.drawable.ic_radio_play),
                contentDescription = "播放",
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

// 渲染调谐旋转圈
/**
 * 播放按钮内的调谐旋转圈（21dp 白色缺口环）。
 */
@Composable
internal fun RadioSpinner() {
    val resumed = rememberRadioResumed()
    val rotation: Float = if (resumed) {
        val transition = rememberInfiniteTransition(label = "radioSpinner")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "rotation",
        )
        value
    } else {
        0f
    }
    Canvas(
        modifier = Modifier
            .size(21.dp)
            .graphicsLayer { rotationZ = rotation },
    ) {
        val stroke = 2.4.dp.toPx()
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2f, stroke / 2f)
        drawArc(
            color = Color(0x59FFFFFF),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawArc(
            color = Color.White,
            startAngle = 0f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

// 渲染辅助操作按钮
/**
 * 辅助操作按钮（停止 / 收藏 / 随机听 / 睡眠定时）。
 *
 * @param iconRes 图标资源
 * @param label 按钮文案
 * @param active 是否处于激活态（收藏已选 / 定时开启）
 * @param modifier 修饰符
 * @param activeBg 激活态背景色
 * @param activeBorder 激活态边框色
 * @param activeColor 激活态前景色
 * @param onClick 点击回调
 */
@Composable
internal fun RadioUtilButton(
    iconRes: Int,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    activeBg: Color = RadioColors.BrandSoft,
    activeBorder: Color = Color(0xFFB7D3FF),
    activeColor: Color = RadioColors.Brand,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val contentColor = if (active) activeColor else Color(0xFF51627A)
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(if (active) activeBg else Color(0xFFF7FAFD))
            .border(1.dp, if (active) activeBorder else Color(0xFFE5ECF5), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(12.5.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// 渲染底部三标签
/**
 * 底部三标签（选台 / 唱片架 + 收藏数 / 最近）。
 *
 * @param tab 当前标签
 * @param favoriteCount 收藏数量
 * @param onSelect 切换回调
 */
@Composable
internal fun RadioTabBar(
    tab: RadioTab,
    favoriteCount: Int,
    onSelect: (RadioTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFE8EEF7))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RadioTabItem(
            modifier = Modifier.weight(1f),
            selected = tab == RadioTab.TUNE,
            iconRes = R.drawable.ic_radio_tune,
            label = "选台",
            onClick = { onSelect(RadioTab.TUNE) },
        )
        RadioTabItem(
            modifier = Modifier.weight(1f),
            selected = tab == RadioTab.FAV,
            iconRes = R.drawable.ic_radio_star,
            label = "唱片架",
            count = favoriteCount.takeIf { it > 0 },
            onClick = { onSelect(RadioTab.FAV) },
        )
        RadioTabItem(
            modifier = Modifier.weight(1f),
            selected = tab == RadioTab.RECENT,
            iconRes = R.drawable.ic_radio_clock,
            label = "最近",
            onClick = { onSelect(RadioTab.RECENT) },
        )
    }
}

// 渲染单个标签项
/**
 * 单个标签项（图标 + 文案 + 可选数量徽标）。
 *
 * @param selected 是否选中
 * @param iconRes 图标资源
 * @param label 标签文案
 * @param modifier 修饰符
 * @param count 数量徽标（为空或 0 不显示）
 * @param onClick 点击回调
 */
@Composable
internal fun RadioTabItem(
    selected: Boolean,
    iconRes: Int,
    label: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    val contentColor = if (selected) RadioColors.Brand else Color(0xFF61728A)
    Box(
        modifier = modifier
            .height(34.dp)
            .then(
                if (selected) {
                    Modifier.shadow(
                        2.dp,
                        shape,
                        clip = false,
                        ambientColor = Color(0x1F214A88),
                        spotColor = Color(0x1F214A88),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
            if (count != null && count > 0) {
                Spacer(Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFE8F1FF))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = count.toString(),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RadioColors.Brand,
                        style = TnumStyle,
                    )
                }
            }
        }
    }
}

// 渲染搜索行与范围切换
/**
 * 搜索框 + 精选/全部切换。
 *
 * @param keyword 当前关键词
 * @param scope 当前范围
 * @param showScope 是否显示精选/全部切换（仅选台标签显示）
 * @param focusRequester 搜索输入焦点请求器
 * @param searchHistory 搜索历史
 * @param modifier 修饰符
 * @param onKeywordChange 输入变化回调
 * @param onClear 清空回调
 * @param onScopeChange 范围切换回调
 * @param onSelectHistory 选择搜索历史回调
 * @param onSearchCommit 提交搜索回调（写入历史）
 */
@Composable
internal fun RadioSearchRow(
    keyword: String,
    scope: RadioScope,
    showScope: Boolean,
    focusRequester: FocusRequester,
    searchHistory: List<String> = emptyList(),
    modifier: Modifier = Modifier,
    onKeywordChange: (String) -> Unit,
    onClear: () -> Unit,
    onScopeChange: (RadioScope) -> Unit,
    onSelectHistory: (String) -> Unit = {},
    onSearchCommit: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val boxShape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .shadow(
                        2.dp,
                        boxShape,
                        ambientColor = Color(0x0A173B70),
                        spotColor = Color(0x0A173B70),
                    )
                    .clip(boxShape)
                    .background(Color.White)
                    .border(1.dp, if (focused) Color(0xFF9FC3FF) else Color(0xFFE3EBF5), boxShape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_radio_search),
                    contentDescription = null,
                    tint = Color(0xFF93A3B8),
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                BasicTextField(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 12.5.sp, color = RadioColors.Text),
                    cursorBrush = SolidColor(RadioColors.Brand),
                    interactionSource = interactionSource,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            onSearchCommit()
                            focusManager.clearFocus()
                        },
                    ),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (keyword.isEmpty()) {
                                Text(
                                    text = "搜索台名 / 频率 / 城市",
                                    fontSize = 12.5.sp,
                                    color = Color(0xFF9AA9BC),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                if (keyword.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEDF2F8))
                            .clickable {
                                onClear()
                                runCatching { focusRequester.requestFocus() }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_radio_close),
                            contentDescription = "清空搜索",
                            tint = Color(0xFF76869D),
                            modifier = Modifier.size(10.dp),
                        )
                    }
                }
            }
            if (showScope) {
                RadioScopeToggle(scope = scope, onSelect = onScopeChange)
            }
        }
        if (focused && keyword.isEmpty() && searchHistory.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            RadioChipsRow(
                items = searchHistory.map { it to it },
                selected = "",
                modifier = Modifier.fillMaxWidth(),
                onSelect = onSelectHistory,
            )
        }
    }
}

// 渲染精选与全部范围切换
/**
 * 精选/全部范围切换胶囊。
 *
 * @param scope 当前范围
 * @param onSelect 切换回调
 */
@Composable
internal fun RadioScopeToggle(
    scope: RadioScope,
    onSelect: (RadioScope) -> Unit,
) {
    val options = listOf(RadioScope.FEATURED to "精选", RadioScope.ALL to "全部")
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFE8EEF7))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val active = scope == value
            val shape = RoundedCornerShape(9.dp)
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .then(
                        if (active) {
                            Modifier.shadow(
                                2.dp,
                                shape,
                                clip = false,
                                ambientColor = Color(0x1F214A88),
                                spotColor = Color(0x1F214A88),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clip(shape)
                    .background(if (active) Color.White else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) RadioColors.Brand else Color(0xFF61728A),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

// 渲染横向筛选芯片行
/**
 * 横向筛选芯片行（支持横向拖动 + 鼠标滚轮横向滚动）。
 *
 * @param items 值到文案的选项列表
 * @param selected 当前选中值
 * @param modifier 修饰符
 * @param onSelect 选择回调
 */
@Composable
internal fun RadioChipsRow(
    items: List<Pair<String, String>>,
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val change = event.changes.firstOrNull() ?: continue
                            if (change.isConsumed) continue
                            val dy = change.scrollDelta.y
                            val dx = change.scrollDelta.x
                            if (abs(dy) > abs(dx) && dy != 0f && scrollState.maxValue > 0) {
                                change.consume()
                                coroutineScope.launch { scrollState.scrollBy(dy) }
                            }
                        }
                    }
                }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (value, label) ->
            RadioChip(
                label = label,
                active = selected == value,
                onClick = { onSelect(value) },
            )
        }
    }
}

// 渲染单个筛选芯片
/**
 * 单个筛选芯片。
 *
 * @param label 芯片文案
 * @param active 是否选中
 * @param onClick 点击回调
 */
@Composable
internal fun RadioChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .height(28.dp)
            .then(
                if (active) {
                    Modifier.shadow(
                        3.dp,
                        shape,
                        clip = false,
                        ambientColor = Color(0x381A6EE8),
                        spotColor = Color(0x381A6EE8),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(if (active) RadioColors.Brand else Color.White)
            .border(1.dp, if (active) RadioColors.Brand else Color(0xFFE2EAF4), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) Color.White else Color(0xFF5A6B82),
            maxLines = 1,
            softWrap = false,
        )
    }
}

// 渲染列表标题行
/**
 * 列表标题行：标题 + 计数/排序说明（基线对齐）。
 *
 * @param title 左侧标题
 * @param sub 右侧副标题
 */
@Composable
internal fun RadioListHead(title: String, sub: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.alignByBaseline(),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF27364E),
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = sub,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline(),
            textAlign = TextAlign.End,
            fontSize = 10.5.sp,
            color = Color(0xFF8B99AD),
            maxLines = 2,
        )
    }
}
