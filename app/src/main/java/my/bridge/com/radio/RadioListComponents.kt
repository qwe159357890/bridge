package my.bridge.com.radio

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.R

// 计算空状态内容
/**
 * 根据标签、频段与关键词计算空状态图标/标题/说明
 *
 * @param tab 当前标签
 * @param band 当前频段档
 * @param keyword 搜索关键词
 * @return Triple(图标资源, 标题, 说明)
 */
internal fun radioEmptyStateContent(
    tab: RadioTab,
    band: String,
    keyword: String,
): Triple<Int, String, String> {
    return when {
        tab == RadioTab.FAV -> Triple(
            R.drawable.ic_radio_star,
            "唱片架还是空的",
            "点击电台右侧的星标，收藏常听的电台",
        )

        tab == RadioTab.RECENT -> Triple(
            R.drawable.ic_radio_timer,
            "还没有收听记录",
            "播放任意电台后，会出现在这里",
        )

        keyword.trim().isNotEmpty() -> Triple(
            R.drawable.ic_radio_search,
            "没有找到匹配的电台",
            "试试更换关键词，或切换「全部」电台后再搜索",
        )

        band != RadioBands.ALL -> Triple(
            R.drawable.ic_radio_radio,
            "这个频段下没有电台",
            "换个地区或类别，或切回「全部」频段看看",
        )

        else -> Triple(
            R.drawable.ic_radio_radio,
            "这个筛选下还没有电台",
            "换个地区或类别看看，也可以切回「全部地区」",
        )
    }
}

// 渲染电台列表区域
/**
 * 电台列表区域：空状态、电台行列表与「显示更多」按钮。
 *
 * @param stations 当前筛选后的全量可见电台（分页在内部按 listLimit 截取）
 * @param listLimit 当前分页渲染数量
 * @param tab 当前标签
 * @param band 当前频段档
 * @param selectedId 当前选中电台标识
 * @param status 当前播放状态
 * @param favorites 收藏列表
 * @param recent 最近收听列表
 * @param keyword 搜索关键词（用于空状态判断）
 * @param trackTitle 当前 ICY 曲名
 * @param onStationClick 电台行点击回调
 * @param onToggleFav 星标收藏回调
 * @param onLoadMore 加载更多回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioStationList(
    stations: List<RadioStation>,
    listLimit: Int,
    tab: RadioTab,
    band: String,
    selectedId: String,
    status: RadioStatus,
    favorites: List<String>,
    recent: List<RadioRecentEntry>,
    keyword: String,
    trackTitle: String? = null,
    onStationClick: (RadioStation) -> Unit,
    onToggleFav: (String) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (stations.isEmpty()) {
        val empty = radioEmptyStateContent(tab, band, keyword)
        RadioEmptyState(
            iconRes = empty.first,
            title = empty.second,
            sub = empty.third,
            modifier = modifier,
        )
        return
    }
    val recentTimeMap = HashMap<String, String>()
    if (tab == RadioTab.RECENT) {
        recent.forEach { entry -> recentTimeMap[entry.id] = RadioCatalog.formatRelative(entry.at) }
    }
    val rendered = stations.take(listLimit)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rendered.forEach { station ->
            val badgeBand = if (tab == RadioTab.TUNE) band else RadioBands.ALL
            key(station.id) {
                RadioStationRow(
                    station = station,
                    badge = RadioCatalog.frequencyBadge(station, badgeBand),
                    timeText = if (tab == RadioTab.RECENT) recentTimeMap[station.id] ?: "" else null,
                    trackTitle = if (station.id == selectedId && status == RadioStatus.PLAYING) {
                        trackTitle
                    } else {
                        null
                    },
                    active = station.id == selectedId,
                    playing = station.id == selectedId && status == RadioStatus.PLAYING,
                    favorite = station.id in favorites,
                    onClick = { onStationClick(station) },
                    onToggleFav = { onToggleFav(station.id) },
                )
            }
        }
        if (stations.size > rendered.size) {
            RadioLoadMoreButton(
                remain = stations.size - rendered.size,
                onClick = onLoadMore,
            )
        }
    }
}

// 渲染单个电台行
/**
 * 单个电台行：频率徽章 + 台名/元信息 + 播放迷你均衡条 + 收藏星标。
 *
 * @param station 电台
 * @param badge 频率徽章
 * @param timeText 最近收听相对时间（非最近标签传 null）
 * @param trackTitle 当前 ICY 曲名（仅播放中电台传入）
 * @param active 是否当前选中
 * @param playing 是否正在播放（选中且播放中）
 * @param favorite 是否已收藏
 * @param onClick 行点击回调
 * @param onToggleFav 星标点击回调
 */
@Composable
internal fun RadioStationRow(
    station: RadioStation,
    badge: RadioFreqBadge,
    timeText: String?,
    trackTitle: String? = null,
    active: Boolean,
    playing: Boolean,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFav: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val borderColor = if (active) Color(0xFF9FC5FF) else Color(0xFFE8EEF7)
    val shadowColor = if (active) Color(0x1F1A6EE8) else Color(0x09173B70)
    val baseMeta = if (timeText != null) {
        "${station.region} · ${station.category} · $timeText"
    } else {
        "${station.region} · ${station.category} · ${station.sources.size} 个流源"
    }
    val meta = trackTitle?.takeIf { it.isNotBlank() }?.let { "$baseMeta · 正在播放：$it" } ?: baseMeta
    val badgeShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (active) 4.dp else 2.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .then(
                if (active) {
                    Modifier.background(
                        Brush.verticalGradient(listOf(Color(0xFFF7FBFF), Color(0xFFEEF6FF))),
                        shape,
                    )
                } else {
                    Modifier.background(Color.White, shape)
                },
            )
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .then(
                    if (active) {
                        Modifier.shadow(
                            3.dp,
                            badgeShape,
                            ambientColor = Color(0x401A6EE8),
                            spotColor = Color(0x401A6EE8),
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(badgeShape)
                .then(
                    if (active) {
                        Modifier.background(
                            Brush.verticalGradient(listOf(Color(0xFF3F8DFF), Color(0xFF1A6EE8))),
                        )
                    } else {
                        Modifier.background(Color(0xFFF2F6FC))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = badge.unit,
                    fontSize = 8.5.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp,
                    color = if (active) Color.White.copy(alpha = 0.96f) else Color(0xFF8AA0BC),
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = badge.value,
                    fontSize = if (badge.unit == "频道") 12.sp else 12.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = if (badge.unit == "频道") 0.2.sp else 0.sp,
                    color = if (active) Color.White.copy(alpha = 0.96f) else RadioColors.Brand,
                    style = TnumStyle,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = station.name,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) Color(0xFF0F58C4) else Color(0xFF1B2B42),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = meta,
                fontSize = 10.5.sp,
                lineHeight = 15.sp,
                color = Color(0xFF7F8EA3),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (playing) {
                RadioMiniEqualizer(modifier = Modifier.padding(end = 1.dp))
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleFav),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        if (favorite) R.drawable.ic_radio_star_fill else R.drawable.ic_radio_star,
                    ),
                    contentDescription = if (favorite) "取消收藏" else "收藏",
                    tint = if (favorite) Color(0xFFF59E0B) else Color(0xFFB4C0D0),
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

// 渲染播放中迷你均衡条
/**
 * 播放中迷你均衡条（4 根蓝柱上下跳动）。
 *
 * @param modifier 修饰符
 */
@Composable
internal fun RadioMiniEqualizer(modifier: Modifier = Modifier) {
    val resumed = rememberRadioResumed()
    val heights: List<Float> = if (!resumed) {
        List(4) { 0.42f }
    } else {
        val transition = rememberInfiniteTransition(label = "miniEq")
        val delays = listOf(250, 550, 100, 400)
        delays.mapIndexed { index, delayMillis ->
            transition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 450, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(delayMillis % 900),
                ),
                label = "miniEqBar$index",
            ).value
        }
    }
    Row(
        modifier = modifier.size(15.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        heights.forEach { height ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(height)
                    .background(RadioColors.Brand, RoundedCornerShape(2.dp)),
            )
        }
    }
}

// 渲染空状态卡片
/**
 * 空状态卡片（虚线边框 + 圆徽图标 + 标题 + 说明）。
 *
 * @param iconRes 图标资源
 * @param title 标题
 * @param sub 说明
 * @param modifier 修饰符
 */
@Composable
internal fun RadioEmptyState(
    iconRes: Int,
    title: String,
    sub: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFFFBFDFF), shape)
            .drawBehind {
                val stroke = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        intervals = floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                        phase = 0f,
                    ),
                )
                drawRoundRect(
                    color = Color(0xFFDBE6F3),
                    topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                    size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    style = stroke,
                )
            }
            .padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color(0xFFEDF4FE)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color(0xFF6BA2F0),
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF33465F),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = sub,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = Color(0xFF8A99AD),
            textAlign = TextAlign.Center,
        )
    }
}

// 渲染加载更多按钮
/**
 * 「显示更多电台」按钮。
 *
 * @param remain 还有多少台未渲染
 * @param onClick 点击回调
 */
@Composable
internal fun RadioLoadMoreButton(remain: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, Color(0xFFE0E9F3), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "显示更多电台（还有 $remain 台）",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF5A6B82),
            maxLines = 1,
        )
    }
}

// 渲染底部弹窗通用容器
/**
 * 底部弹窗通用容器（白色顶部圆角 + 上滑阴影 + 吞掉内部空白点击）。
 *
 * @param modifier 修饰符
 * @param content 弹窗内容
 */
@Composable
internal fun RadioSheetContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(16.dp, shape, ambientColor = Color(0x29152A46), spotColor = Color(0x29152A46))
            .clip(shape)
            .background(Color.White)
            .pointerInput(Unit) {
                detectTapGestures { }
            }
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
        content = content,
    )
}

// 渲染弹窗标题区
/**
 * 弹窗标题区：标题 + 副标题 + 右上角关闭按钮。
 *
 * @param title 标题
 * @param sub 副标题
 * @param onClose 关闭回调
 */
@Composable
internal fun RadioSheetHeader(title: String, sub: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = RadioColors.Text,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = sub,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = Color(0xFF7B8BA1),
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color(0xFFF1F5FA))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_radio_close),
                contentDescription = "关闭",
                tint = Color(0xFF61728A),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

// 渲染弹窗底部说明条
/**
 * 弹窗底部说明条。
 *
 * @param text 说明文案
 */
@Composable
internal fun RadioSheetHint(text: String) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(shape)
            .background(Color(0xFFF6F9FD))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        fontSize = 10.5.sp,
        lineHeight = 16.sp,
        color = Color(0xFF8191A6),
    )
}

// 渲染睡眠定时弹窗
/**
 * 睡眠定时底部弹窗。
 *
 * @param state 页面状态（读取定时剩余与当前分钟数）
 * @param onSelectMinutes 选择分钟数回调（0 表示关闭）
 * @param onClose 关闭弹窗回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioTimerSheet(
    state: RadioState,
    onSelectMinutes: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val remain = state.sleepRemainingMs
    val activeMinutes = if (state.sleepEndAt != null) state.sleepMinutes else 0
    val sub = if (remain > 0L) {
        val minutes = ((remain + 59_999L) / 60_000L).coerceAtLeast(1L)
        "剩余约 $minutes 分钟，到点自动停止"
    } else {
        "到点自动停止播放，伴您入睡"
    }
    RadioSheetContainer(modifier = modifier) {
        RadioSheetHeader(title = "睡眠定时", sub = sub, onClose = onClose)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0, 15, 30, 60, 90).forEach { minutes ->
                RadioTimerOption(
                    minutes = minutes,
                    active = activeMinutes == minutes,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMinutes(minutes) },
                )
            }
        }
        RadioSheetHint("定时期间可以继续选台、浏览电台；到点后自动停止播放并轻提示「定时到了，晚安」。")
    }
}

// 渲染单个睡眠定时选项
/**
 * 单个睡眠定时选项。
 *
 * @param minutes 分钟数（0 表示关闭）
 * @param active 是否当前选中
 * @param modifier 修饰符
 * @param onClick 点击回调
 */
@Composable
internal fun RadioTimerOption(
    minutes: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .height(58.dp)
            .then(
                if (active) {
                    Modifier.shadow(
                        4.dp,
                        shape,
                        ambientColor = Color(0x401A6EE8),
                        spotColor = Color(0x401A6EE8),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(if (active) RadioColors.Brand else Color(0xFFF8FAFD))
            .border(1.dp, if (active) RadioColors.Brand else Color(0xFFE3EBF5), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (minutes == 0) {
            Text(
                text = "关闭",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = if (active) Color.White else Color(0xFF1B2B42),
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = minutes.toString(),
                    fontSize = 16.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.White else Color(0xFF1B2B42),
                    style = TnumStyle,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "分钟",
                    fontSize = 10.5.sp,
                    color = if (active) Color.White.copy(alpha = 0.9f) else Color(0xFF33465F),
                )
            }
        }
    }
}

// 计算流源排序健康等级
/**
 * 计算流源排序用健康等级（0 健康、1 不健康、2 测速中）
 *
 * @param source 流源
 * @param probes 当前测速结果
 * @return 健康等级
 */
private fun sourceHealthRank(source: RadioSource, probes: Map<String, RadioProbeResult>): Int {
    val probe = probes[source.url]
    if (probe?.probing == true) return 2
    return if (RadioSourceHealthStore.isUnhealthy(source.url)) 1 else 0
}

// 计算流源排序延迟
/**
 * 计算流源排序用延迟（未知/失败排后）
 *
 * @param source 流源
 * @param probes 当前测速结果
 * @return 延迟毫秒数
 */
private fun sourceLatencyRank(source: RadioSource, probes: Map<String, RadioProbeResult>): Int {
    val probe = probes[source.url]
    if (probe != null) {
        if (probe.probing) return Int.MAX_VALUE
        return if (probe.ok && probe.latencyMs >= 0) probe.latencyMs else Int.MAX_VALUE - 1
    }
    return RadioSourceHealthStore.latencyOf(source.url) ?: Int.MAX_VALUE
}

// 渲染流源管理弹窗
/**
 * 流源管理底部弹窗（含测速、按延迟排序与恢复默认顺序）。
 *
 * @param station 当前电台
 * @param selectedIndex 当前选中流源下标
 * @param sourceProbes 流源测速结果
 * @param sortByLatency 是否按延迟排序
 * @param onMeasure 测速回调
 * @param onToggleSort 切换按延迟排序回调
 * @param onRestoreOrder 恢复默认顺序回调
 * @param onSelectSource 选择流源回调
 * @param onClose 关闭弹窗回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioSourceSheet(
    station: RadioStation,
    selectedIndex: Int,
    sourceProbes: Map<String, RadioProbeResult>,
    sortByLatency: Boolean,
    onMeasure: () -> Unit,
    onToggleSort: (Boolean) -> Unit,
    onRestoreOrder: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RadioSheetContainer(modifier = modifier) {
        RadioSheetHeader(
            title = "流源管理",
            sub = "${station.name} · 共 ${station.sources.size} 个流源",
            onClose = onClose,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioSmallActionChip(label = "测速", onClick = onMeasure)
            RadioSmallActionChip(
                label = if (sortByLatency) "恢复默认顺序" else "按延迟排序",
                onClick = {
                    if (sortByLatency) onRestoreOrder() else onToggleSort(true)
                },
            )
        }
        val indexed = station.sources.mapIndexed { index, source -> index to source }
        val displaySources = if (sortByLatency) {
            indexed.sortedWith(
                compareBy<Pair<Int, RadioSource>> { sourceHealthRank(it.second, sourceProbes) }
                    .thenBy { sourceLatencyRank(it.second, sourceProbes) }
                    .thenBy { it.first },
            )
        } else {
            indexed
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            displaySources.forEach { (index, source) ->
                RadioSourceItem(
                    source = source,
                    selected = index == selectedIndex,
                    probe = sourceProbes[source.url],
                    onClick = { onSelectSource(index) },
                )
            }
        }
        RadioSheetHint("按顺序优先使用主源；播放失败时会自动依次尝试其他流源，也可以在这里手动切换。")
    }
}

// 渲染小操作胶囊
/**
 * 弹窗内小号文字操作按钮
 *
 * @param label 按钮文案
 * @param onClick 点击回调
 */
@Composable
internal fun RadioSmallActionChip(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(RadioColors.BrandSoft)
            .border(1.dp, Color(0xFFB7D3FF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = RadioColors.Brand,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// 渲染单个流源项
/**
 * 单个流源项（单选圆点 + 名称/角色/格式 + 地址 + 测速结果 + 使用中/切换）。
 *
 * @param source 流源
 * @param selected 是否当前使用
 * @param probe 测速结果（可空）
 * @param onClick 点击回调
 */
@Composable
internal fun RadioSourceItem(
    source: RadioSource,
    selected: Boolean,
    probe: RadioProbeResult? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val baseFormat = if (source.bitrate > 0) {
        "${source.format} · ${source.bitrate} kbps"
    } else {
        source.format
    }
    val probeText = when {
        probe?.probing == true -> "测速中…"
        probe != null && probe.ok -> RadioSourceHealthStore.formatLatency(probe.latencyMs)
        probe != null && !probe.ok -> probe.message.ifBlank { "不可用" }.take(12)
        else -> RadioSourceHealthStore.latencyOf(source.url)?.let {
            RadioSourceHealthStore.formatLatency(it)
        }.orEmpty()
    }
    val formatText = if (probeText.isNotBlank()) "$baseFormat · $probeText" else baseFormat
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Color(0xFFF0F7FF) else Color(0xFFFBFDFF))
            .border(1.dp, if (selected) Color(0xFF9FC5FF) else Color(0xFFE6EDF6), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(1.5.dp, if (selected) RadioColors.Brand else Color(0xFFC2D0E2), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(RadioColors.Brand),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = source.label,
                        modifier = Modifier.weight(1f, fill = false),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1F3048),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) Color(0xFFE4F0FF) else Color(0xFFEEF3F9))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = source.tag,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) RadioColors.Brand else Color(0xFF5B708C),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatText,
                    fontSize = 10.sp,
                    color = Color(0xFF8191A6),
                    style = TnumStyle,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = source.url,
                fontSize = 10.sp,
                color = Color(0xFF94A2B5),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (selected) "使用中" else "切换",
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) RadioColors.Brand else Color(0xFF8B99AD),
            maxLines = 1,
            softWrap = false,
        )
    }
}

// 渲染轻提示气泡
/**
 * 轻提示气泡（深色圆角胶囊 + 白字）。
 *
 * @param message 提示文案
 * @param modifier 修饰符
 */
@Composable
internal fun RadioToastBubble(message: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .shadow(8.dp, shape, ambientColor = Color(0x3D0F2346), spotColor = Color(0x3D0F2346))
            .clip(shape)
            .background(Color(0xEB162234))
            .padding(horizontal = 15.dp, vertical = 9.dp),
    ) {
        Text(
            text = message,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}
