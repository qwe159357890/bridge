package my.bridge.com.bus.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.StopLineStatus

/**
 * 实时公交界面配色（亮色导向，沿用品牌蓝）。
 */
object BusColors {
    val BrandBlue = Color(0xFF1A6EE8)
    val BrandBlueLight = Color(0xFFEAF1FB)
    val Green = Color(0xFF2E9E5B)
    val GreenLight = Color(0xFFE8F6EE)
    val Orange = Color(0xFFE8862E)
    val OrangeLight = Color(0xFFFDF1E5)
    val Red = Color(0xFFE5484D)
    val RedLight = Color(0xFFFDECEC)
    val Gray = Color(0xFF8A919F)
    val GrayLight = Color(0xFFF4F6F9)
    val Border = Color(0xFFE6E9EE)
    val WalkColor = Color(0xFF8A919F)
    val SubwayColor = Color(0xFF7A4CE0)
}

// 实时公交顶部标题栏
/**
 * 实时公交页面顶部标题栏（返回按钮可选，右侧可放操作按钮）
 *
 * @param title 标题
 * @param onBack 返回回调；null 时不显示返回按钮
 * @param actions 右侧操作区
 */
@Composable
fun BusTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

// 通用卡片容器
/**
 * 实时公交通用圆角卡片
 *
 * @param modifier 外部修饰
 * @param padding 内边距
 * @param content 内容
 */
@Composable
fun BusCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(14.dp),
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        // 统一用 Column 承载内容，避免同行内多子节点在 Box 中重叠
        Column(modifier = Modifier.padding(padding)) {
            content()
        }
    }
}

// 分区标题
/**
 * 分区小标题
 *
 * @param text 标题文本
 * @param modifier 外部修饰
 */
@Composable
fun BusSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 10.dp, bottom = 6.dp),
    )
}

// 线路徽标
/**
 * 线路号徽标（圆角块，点击可选）
 *
 * @param text 线路号/线路名
 * @param selected 是否选中态（深底白字）
 * @param onClick 点击回调，null 时不可点击
 */
@Composable
fun BusLineBadge(text: String, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val bg = if (selected) BusColors.BrandBlue else BusColors.BrandBlueLight
    val fg = if (selected) Color.White else BusColors.BrandBlue
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// 小标签
/**
 * 小号圆角标签（方案标签/状态标签）
 *
 * @param text 标签文本
 * @param color 文字色
 * @param background 背景色
 * @param modifier 外部修饰
 */
@Composable
fun BusTag(
    text: String,
    color: Color = BusColors.BrandBlue,
    background: Color = BusColors.BrandBlueLight,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text = text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

// 加载中
/**
 * 加载中占位（居中）
 *
 * @param text 提示文案
 * @param modifier 外部修饰
 */
@Composable
fun BusLoading(text: String = "正在加载…", modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = BusColors.BrandBlue)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// 空态
/**
 * 空数据占位
 *
 * @param text 提示文案
 * @param modifier 外部修饰
 */
@Composable
fun BusEmpty(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// 错误态
/**
 * 错误占位（含重试按钮）
 *
 * @param message 错误文案
 * @param onRetry 重试回调
 * @param modifier 外部修饰
 */
@Composable
fun BusError(message: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⚠️", fontSize = 26.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

// 圆形小色点
/**
 * 状态圆点
 *
 * @param color 圆点颜色
 * @param size 直径
 */
@Composable
fun BusDot(color: Color, size: Dp = 8.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

// 轻提示条
/**
 * 顶部提示条（绿/橙/红）
 *
 * @param text 提示文案
 * @param color 文字与圆点色
 * @param background 背景色
 * @param modifier 外部修饰
 */
@Composable
fun BusNotice(
    text: String,
    color: Color = BusColors.Orange,
    background: Color = BusColors.OrangeLight,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BusDot(color, 7.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.sp, color = color, lineHeight = 17.sp)
    }
}

// 刷新按钮
/**
 * 刷新图标按钮
 *
 * @param onClick 点击回调
 * @param enabled 是否可用
 */
@Composable
fun BusRefreshButton(onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            Icons.Filled.Refresh,
            contentDescription = "刷新",
            tint = if (enabled) BusColors.BrandBlue else BusColors.Gray,
        )
    }
}

// 格式化当前时间为 HH:mm:ss
/**
 * 格式化时间戳为 HH:mm:ss
 *
 * @param millis 时间戳（毫秒）
 * @return 时间文本
 */
fun formatBusTime(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(millis))
}

// 站点线路实时状态文案
/**
 * 生成站点下某条线路的实时到站展示文案
 *
 * @param status 站点线路状态
 * @return 中文状态文案
 */
fun lineStatusText(status: StopLineStatus): String {
    val bus = status.approachingBuses.firstOrNull()
    if (bus != null) {
        if (bus.isArrived) return "已到站"
        val eta = bus.expectedArrivalTimeText ?: BusGeo.formatEta(bus.etaSeconds, bus.isArrived)
        val remainText = if (bus.order > 0 && status.targetOrder > 0) {
            " · 距本站${(status.targetOrder - bus.order).coerceAtLeast(0)}站"
        } else {
            ""
        }
        return "$eta$remainText"
    }
    val fallback = status.statusText.ifBlank {
        status.preArrivalTime?.let { "下一班 $it" } ?: ""
    }
    return fallback.ifBlank { "暂无车辆信息" }
}

// 判断站点线路状态颜色
/**
 * 根据状态文案返回展示颜色
 *
 * @param text 状态文案
 * @return 颜色
 */
fun lineStatusColor(text: String): Color {
    return when {
        text.contains("到站") || text.contains("进站") || text.contains("即将") -> BusColors.Green
        text.contains("等待") || text.contains("末班") || text.contains("停运") || text.contains("暂无") -> BusColors.Orange
        else -> BusColors.BrandBlue
    }
}

// 顶部渐变小横幅（实时到站提示）
/**
 * 公交首页绿色提示横幅（当前追踪/到站提示）
 *
 * @param text 提示文案
 * @param modifier 外部修饰
 */
@Composable
fun BusHintBanner(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = BusColors.BrandBlueLight,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = text,
            color = BusColors.BrandBlue,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

// 无内容的占位（用于图标按钮位置）
@Composable
fun BusSpacer() {
    Spacer(Modifier.size(0.dp))
}

// 忽略未使用告警的占位组件（保留引入的 fillMaxSize 供页面使用）
private fun unusedFillMaxSize(): Modifier = Modifier.fillMaxSize()
