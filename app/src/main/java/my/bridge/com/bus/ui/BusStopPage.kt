package my.bridge.com.bus.ui

import android.widget.Toast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import timber.log.Timber

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusReminder
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusStopInfo
import my.bridge.com.bus.BusTrackingSession
import my.bridge.com.bus.BusUiState
import my.bridge.com.bus.BusWatchTogether
import my.bridge.com.bus.StopLineStatus

/**
 * 站点详情页：多物理站台切换、途经线路实时到站、收藏、一起等多线路与定时提醒。
 */
@Composable
fun BusStopPage(stop: BusStopInfo) {
    val context = LocalContext.current
    var platforms by remember { mutableStateOf(listOf(stop)) }
    var selectedPlatform by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var selectedLineIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showReminderDialog by remember { mutableStateOf(false) }

    val watch = BusRepository.watchTogether.value
    val watchActive = watch != null && watch.stopId == stop.stopId
    val fav = BusRepository.isFavoriteStop(context, stop.stopId)

    // 初始化一起等勾选
    LaunchedEffect(watch?.stopId, watch?.lineIds) {
        if (watchActive && watch != null) {
            selectedLineIds = watch.lineIds.toSet()
        }
    }

    // 站点详情轮询（3 秒）
    LaunchedEffect(stop.stopId, tick) {
        while (isActive) {
            try {
                if (platforms.isEmpty() || platforms.firstOrNull()?.stopId != stop.stopId) loading = true
                val loc = BusUiState.lastLocationWgs
                val list = BusRepository.fetchStopDetail(context, stop, loc?.lat, loc?.lng)
                if (list.isNotEmpty()) {
                    platforms = list
                    if (selectedPlatform >= list.size) selectedPlatform = 0
                }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("[实时公交] 站点详情刷新失败：${e.message}")
                error = e.message ?: "站点数据加载失败"
            } finally {
                loading = false
            }
            delay(3000L)
        }
    }

    val safeIndex = selectedPlatform.coerceIn(0, (platforms.size - 1).coerceAtLeast(0))
    val current = platforms.getOrNull(safeIndex) ?: stop

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(
            title = current.name,
            onBack = { BusUiState.pop() },
            actions = {
                IconButton(onClick = {
                    val added = BusRepository.toggleFavoriteStop(context, current)
                    Toast.makeText(context, if (added) "已收藏站点" else "已取消收藏", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(
                        if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = "收藏站点",
                        tint = if (fav) BusColors.Orange else BusColors.Gray,
                    )
                }
                BusRefreshButton(onClick = { tick++ })
            },
        )
        if (loading && platforms.isEmpty()) {
            BusLoading("正在获取站点实时数据…")
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 站台切换
                if (platforms.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        platforms.forEachIndexed { index, platform ->
                            val sel = index == safeIndex
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) BusColors.BrandBlue else MaterialTheme.colorScheme.surface)
                                    .clickable {
                                        selectedPlatform = index
                                        tick++
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    platform.name + if (platform.subwayLineNames.isNotEmpty()) " 🚇" else "",
                                    fontSize = 13.sp,
                                    color = if (sel) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                // 站点概览
                BusCard {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    current.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val dist = BusGeo.formatDistance(current.distanceMeters)
                                if (dist.isNotBlank()) {
                                    Text("距您约 $dist", fontSize = 12.sp, color = BusColors.Gray)
                                }
                            }
                            if (current.subwayLineNames.isNotEmpty()) {
                                BusTag(
                                    "地铁 " + current.subwayLineNames.joinToString("/"),
                                    BusColors.SubwayColor,
                                    BusColors.SubwayColor.copy(alpha = 0.12f),
                                )
                            }
                        }
                        if (error != null) {
                            Spacer(Modifier.height(6.dp))
                            BusNotice("刷新失败：$error", BusColors.Orange, BusColors.OrangeLight)
                        }
                    }
                }

                // 一起等面板
                if (watchActive) {
                    BusCard {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BusTag("一起等", BusColors.Green, BusColors.GreenLight)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "正在一起等 ${watch?.lineIds?.size ?: 0} 条线路",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            current.lines.filter { it.line.lineId in (watch?.lineIds ?: emptyList()) }
                                .forEach { status ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        BusLineBadge(status.line.lineNo.ifBlank { status.line.name })
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "往 ${status.line.endStop}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val text = lineStatusText(status)
                                        Text(
                                            text,
                                            fontSize = 13.sp,
                                            color = lineStatusColor(text),
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { showReminderDialog = true }) { Text("定时提醒") }
                                TextButton(onClick = {
                                    BusRepository.setWatchTogether(context, null)
                                    selectedLineIds = emptySet()
                                    Toast.makeText(context, "已结束一起等", Toast.LENGTH_SHORT).show()
                                }) { Text("已上车 / 结束一起等", color = BusColors.Red) }
                            }
                        }
                    }
                }

                // 途经线路
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BusSectionTitle("途经线路（${current.lines.size} 条）", Modifier.weight(1f))
                    if (!watchActive && selectedLineIds.isNotEmpty()) {
                        TextButton(onClick = {
                            val city = BusRepository.currentCity.value ?: BusCity("", "")
                            val watchState = BusWatchTogether(
                                cityId = city.cityId,
                                cityName = city.cityName,
                                stopId = current.stopId.ifBlank { stop.stopId },
                                stopName = current.name,
                                physicalStId = current.physicalStId,
                                namesakeStId = current.namesakeStId,
                                lat = current.lat,
                                lng = current.lng,
                                lineIds = selectedLineIds.toList(),
                            )
                            BusRepository.setWatchTogether(context, watchState)
                            Toast.makeText(context, "已开始一起等 ${selectedLineIds.size} 条线路", Toast.LENGTH_SHORT).show()
                        }) { Text("开始一起等（${selectedLineIds.size}）", fontSize = 12.sp) }
                    }
                }
                if (current.lines.isEmpty()) {
                    BusCard {
                        Text(
                            if (error != null) "线路数据获取失败：$error" else "暂未获取到途经线路实时数据",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    current.lines.forEach { status ->
                        StopLineRow(
                            status = status,
                            checked = status.line.lineId in selectedLineIds,
                            showCheck = !watchActive,
                            onCheckChange = { checked ->
                                selectedLineIds = if (checked) {
                                    selectedLineIds + status.line.lineId
                                } else {
                                    selectedLineIds - status.line.lineId
                                }
                            },
                            onClick = {
                                BusUiState.push(
                                    BusNavEntry.Line(
                                        line = status.line,
                                        lineName = status.line.name,
                                        targetStopId = status.targetStopId.ifBlank { current.stopId.ifBlank { stop.stopId } },
                                        targetStopName = status.targetStopName.ifBlank { current.name },
                                        targetOrder = status.targetOrder,
                                    )
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 定时提醒弹窗
    if (showReminderDialog) {
        val firstStatus = current.lines.firstOrNull { it.line.lineId in selectedLineIds }
            ?: current.lines.firstOrNull()
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("一起等 · 定时提醒") },
            text = {
                if (firstStatus == null) {
                    Text("当前站点暂无可追踪线路")
                } else {
                    Column {
                        Text(
                            "将追踪 ${firstStatus.line.name} 往 ${firstStatus.line.endStop}，选择分钟后自动开始：",
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        listOf(5, 10, 15, 30).forEach { minutes ->
                            TextButton(onClick = {
                                val city = BusRepository.currentCity.value ?: BusCity("", "")
                                val session = BusTrackingSession(
                                    cityId = city.cityId,
                                    cityName = city.cityName,
                                    lineId = firstStatus.line.lineId,
                                    lineName = firstStatus.line.name.ifBlank { firstStatus.line.lineNo },
                                    lineNo = firstStatus.line.lineNo,
                                    direction = firstStatus.line.direction,
                                    startStop = firstStatus.line.startStop,
                                    endStop = firstStatus.line.endStop,
                                    targetStopId = firstStatus.targetStopId.ifBlank { current.stopId },
                                    targetStopName = firstStatus.targetStopName.ifBlank { current.name },
                                    targetOrder = firstStatus.targetOrder,
                                    active = true,
                                )
                                BusReminder.scheduleTimedReminder(
                                    context,
                                    System.currentTimeMillis() + minutes * 60_000L,
                                    session,
                                )
                                showReminderDialog = false
                                Toast.makeText(context, "已设置 ${minutes} 分钟后提醒", Toast.LENGTH_SHORT).show()
                            }) { Text("${minutes} 分钟后") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("关闭") }
            },
        )
    }
}

// 站点线路行
@Composable
private fun StopLineRow(
    status: StopLineStatus,
    checked: Boolean,
    showCheck: Boolean,
    onCheckChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { onClick() }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCheck) {
                Checkbox(checked = checked, onCheckedChange = { onCheckChange(it) })
            }
            BusLineBadge(status.line.lineNo.ifBlank { status.line.name }, selected = false)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "往 ${status.line.endStop}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = buildString {
                    if (status.preArrivalTime != null) append("下一班 ${status.preArrivalTime}  ")
                    if (status.line.firstTime.isNotBlank() || status.line.lastTime.isNotBlank()) {
                        append("首末班 ${status.line.firstTime}-${status.line.lastTime}")
                    }
                }
                if (sub.isNotBlank()) {
                    Text(sub, fontSize = 11.sp, color = BusColors.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val text = lineStatusText(status)
            Text(
                text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = lineStatusColor(text),
                maxLines = 2,
            )
        }
    }
}
