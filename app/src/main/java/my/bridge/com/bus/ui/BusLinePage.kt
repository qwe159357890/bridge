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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLineDetail
import my.bridge.com.bus.BusLineDirection
import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusReminder
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusTimetable
import my.bridge.com.bus.BusTrackingSession
import my.bridge.com.bus.BusUiState
import my.bridge.com.bus.LiveBus

/**
 * 线路详情页：横/纵走向图、车队雷达、时刻表、收藏、追踪、定时提醒。
 */
@Composable
fun BusLinePage(entry: BusNavEntry.Line) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var currentLine by remember { mutableStateOf(entry.line) }
    var targetOrder by remember { mutableIntStateOf(entry.targetOrder.takeIf { it > 0 } ?: 1) }
    var detail by remember { mutableStateOf<BusLineDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var horizontal by remember { mutableStateOf(true) }
    var showTimetable by remember { mutableStateOf(false) }
    var timetable by remember { mutableStateOf<BusTimetable?>(null) }
    var timetableLoading by remember { mutableStateOf(false) }
    var timetableError by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var showReminderDialog by remember { mutableStateOf(false) }

    val city = BusRepository.currentCity.value

    // 车辆与站表轮询（3 秒）
    LaunchedEffect(currentLine.lineId, targetOrder, tick) {
        while (isActive) {
            try {
                if (detail == null) loading = true
                val loc = BusUiState.lastLocationWgs
                val d = BusRepository.fetchLineDetailCurrentCity(
                    context = context,
                    lineId = currentLine.lineId,
                    targetOrder = targetOrder.takeIf { it > 0 },
                    stationId = null,
                    lat = loc?.lat,
                    lng = loc?.lng,
                    force = true,
                )
                detail = d
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("[实时公交] 线路详情刷新失败：${e.message}")
                error = e.message ?: "线路数据加载失败"
            } finally {
                loading = false
            }
            delay(3000L)
        }
    }

    // 目标候车站名称
    val targetStop = detail?.stops?.firstOrNull { it.order == targetOrder }
    val targetStopName = targetStop?.name ?: entry.targetStopName
    val tracking = BusRepository.trackingSession.value
    val isTracking = tracking != null && tracking.active && tracking.lineId == currentLine.lineId
    val fav = BusRepository.isFavoriteLine(context, currentLine.lineId)

    // 构造追踪会话
    fun buildSession(targetBusId: String = "", targetStopOverride: Int = targetOrder): BusTrackingSession {
        val c = city ?: BusCity("", "")
        val stop = detail?.stops?.firstOrNull { it.order == targetStopOverride }
            ?: detail?.stops?.firstOrNull { it.order == targetOrder }
        return BusTrackingSession(
            cityId = c.cityId,
            cityName = c.cityName,
            lineId = currentLine.lineId,
            lineName = currentLine.name.ifBlank { currentLine.lineNo },
            lineNo = currentLine.lineNo,
            direction = currentLine.direction,
            startStop = currentLine.startStop,
            endStop = currentLine.endStop,
            targetStopId = stop?.stopId ?: entry.targetStopId,
            targetStopName = stop?.name ?: targetStopName,
            targetOrder = stop?.order ?: targetStopOverride,
            targetBusId = targetBusId,
            remindAheadMinutes = 2,
            remindAheadStops = 1,
            active = true,
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(
            title = currentLine.name.ifBlank { entry.lineName.ifBlank { currentLine.lineNo } },
            onBack = { BusUiState.pop() },
            actions = {
                IconButton(onClick = {
                    val added = BusRepository.toggleFavoriteLine(
                        context,
                        currentLine,
                        targetStop,
                    )
                    Toast.makeText(context, if (added) "已收藏线路" else "已取消收藏", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(
                        if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = "收藏",
                        tint = if (fav) BusColors.Orange else BusColors.Gray,
                    )
                }
                BusRefreshButton(onClick = { tick++ })
            },
        )
        when {
            loading && detail == null -> BusLoading("正在获取线路实时数据…")
            error != null && detail == null -> BusError(error ?: "加载失败", onRetry = { tick++ })
            detail != null -> {
                val d = detail!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 线路头部卡片
                    BusCard {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BusLineBadge(d.line.lineNo.ifBlank { d.line.name }, selected = true)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${d.line.startStop} → ${d.line.endStop}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val info = buildString {
                                        if (d.line.firstTime.isNotBlank() || d.line.lastTime.isNotBlank()) {
                                            append("首末班 ${d.line.firstTime}-${d.line.lastTime}  ")
                                        }
                                        if (d.line.price.isNotBlank()) append("票价 ${d.line.price}")
                                    }
                                    if (info.isNotBlank()) {
                                        Text(info, fontSize = 12.sp, color = BusColors.Gray)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            val nextDepartureText = d.nextDepartureFromStart?.takeIf { it.isNotBlank() }
                                ?: d.line.firstTime.takeIf { it.isNotBlank() }
                            val statusLine = if (d.operatingState == "未发车") {
                                buildString {
                                    append("未发车")
                                    if (!nextDepartureText.isNullOrBlank()) append(" · 预计 ${nextDepartureText} 发车")
                                }
                            } else {
                                d.statusDescription.ifBlank { d.operatingState }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BusDot(
                                    when (d.operatingState) {
                                        "运行中" -> BusColors.Green
                                        "未发车" -> BusColors.Orange
                                        else -> BusColors.Gray
                                    }
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(statusLine, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (d.operatingState != "未发车" && !d.nextDepartureFromStart.isNullOrBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text("下一班 ${d.nextDepartureFromStart}", fontSize = 12.sp, color = BusColors.BrandBlue)
                                }
                            }
                            Text(
                                "候车站：${targetStopName.ifBlank { "点击下方站点选择" }}（点击走向图中的站点可切换）",
                                fontSize = 12.sp,
                                color = BusColors.BrandBlue,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = {
                                    if (isTracking) {
                                        BusRepository.stopTracking(context)
                                    } else {
                                        BusRepository.startTracking(context, buildSession())
                                        Toast.makeText(context, "已开始追踪，可在首页查看", Toast.LENGTH_SHORT).show()
                                    }
                                }) { Text(if (isTracking) "结束追踪" else "开始追踪", fontSize = 13.sp) }
                                if (d.reverseDirection != null) {
                                    TextButton(onClick = {
                                        currentLine = d.reverseDirection!!
                                        targetOrder = 1
                                        detail = null
                                        showTimetable = false
                                        timetable = null
                                        tick++
                                    }) { Text("换向", fontSize = 13.sp) }
                                }
                                TextButton(onClick = { showReminderDialog = true }) {
                                    Text("定时提醒", fontSize = 13.sp)
                                }
                                TextButton(onClick = {
                                    showTimetable = !showTimetable
                                    if (showTimetable && timetable == null) {
                                        timetableLoading = true
                                        timetableError = null
                                        scope.launch {
                                            try {
                                                timetable = BusRepository.fetchTimetable(context, currentLine)
                                            } catch (e: Exception) {
                                                timetableError = e.message ?: "时刻表加载失败"
                                            } finally {
                                                timetableLoading = false
                                            }
                                        }
                                    }
                                }) { Text(if (showTimetable) "收起时刻表" else "时刻表", fontSize = 13.sp) }
                            }
                        }
                    }

                    // 提示条
                    error?.let { msg ->
                        BusNotice("刷新失败：$msg", BusColors.Orange, BusColors.OrangeLight)
                    }

                    // 时刻表
                    if (showTimetable) {
                        BusCard {
                            Column {
                                Text("首站发车时刻表", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                when {
                                    timetableLoading -> BusLoading("正在加载时刻表…")
                                    timetableError != null -> BusError(timetableError ?: "时刻表加载失败")
                                    timetable != null -> {
                                        val tt = timetable!!
                                        if (!tt.nextDeparture.isNullOrBlank()) {
                                            Text(
                                                "下一班：${tt.nextDeparture}（${tt.nextDepartureSource}）",
                                                fontSize = 13.sp,
                                                color = BusColors.BrandBlue,
                                                modifier = Modifier.padding(top = 4.dp),
                                            )
                                        }
                                        if (tt.depDesc.isNotBlank()) {
                                            Text(tt.depDesc, fontSize = 12.sp, color = BusColors.Gray)
                                        }
                                        tt.segments.forEach { seg ->
                                            Spacer(Modifier.height(6.dp))
                                            val head = buildString {
                                                append(seg.fromTime)
                                                if (seg.toTime.isNotBlank()) append(" - ${seg.toTime}")
                                                if (seg.intervalMinutes > 0) append(" · 约${seg.intervalMinutes}分钟一班")
                                            }
                                            Text(head, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (seg.departures.isNotEmpty()) {
                                                Text(
                                                    seg.departures.joinToString("、"),
                                                    fontSize = 12.sp,
                                                    lineHeight = 18.sp,
                                                )
                                            } else if (seg.intervalTips.isNotBlank()) {
                                                Text(seg.intervalTips, fontSize = 12.sp, color = BusColors.Gray)
                                            }
                                        }
                                        if (tt.segments.isEmpty() && tt.todayDepartures.isEmpty()) {
                                            Text("暂无时刻表数据", fontSize = 12.sp, color = BusColors.Gray)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 走向图切换
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BusSectionTitle("线路走向（共 ${d.stops.size} 站）", Modifier.weight(1f))
                        BusTag(
                            "横排",
                            if (horizontal) Color.White else BusColors.BrandBlue,
                            if (horizontal) BusColors.BrandBlue else BusColors.BrandBlueLight,
                            Modifier.clickable { horizontal = true },
                        )
                        BusTag(
                            "纵排",
                            if (!horizontal) Color.White else BusColors.BrandBlue,
                            if (!horizontal) BusColors.BrandBlue else BusColors.BrandBlueLight,
                            Modifier.clickable { horizontal = false },
                        )
                    }

                    if (horizontal) {
                        BusCard(padding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.Top,
                            ) {
                                d.stops.forEach { stop ->
                                    val selected = stop.order == targetOrder
                                    val busCount = d.buses.count { it.order == stop.order }
                                    Column(
                                        modifier = Modifier
                                            .width(68.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { targetOrder = stop.order }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(
                                            "${stop.order}",
                                            fontSize = 11.sp,
                                            color = if (selected) BusColors.BrandBlue else BusColors.Gray,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) BusColors.BrandBlue else BusColors.Gray.copy(alpha = 0.5f)),
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            stop.name,
                                            fontSize = 11.sp,
                                            color = if (selected) BusColors.BrandBlue else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (busCount > 0) {
                                            Text("🚌×$busCount", fontSize = 10.sp, color = BusColors.Green)
                                        }
                                        if (stop.metroTransfers.isNotEmpty()) {
                                            Text("🚇", fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        BusCard(padding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                            Column {
                                d.stops.forEach { stop ->
                                    val selected = stop.order == targetOrder
                                    val busCount = d.buses.count { it.order == stop.order }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) BusColors.BrandBlueLight else MaterialTheme.colorScheme.surface)
                                            .clickable { targetOrder = stop.order }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "${stop.order}",
                                            fontSize = 12.sp,
                                            color = if (selected) BusColors.BrandBlue else BusColors.Gray,
                                            modifier = Modifier.width(26.dp),
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                stop.name,
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) BusColors.BrandBlue else MaterialTheme.colorScheme.onSurface,
                                            )
                                            if (stop.metroTransfers.isNotEmpty()) {
                                                Text(
                                                    "地铁：" + stop.metroTransfers.joinToString("/"),
                                                    fontSize = 10.sp,
                                                    color = BusColors.SubwayColor,
                                                )
                                            }
                                        }
                                        if (busCount > 0) {
                                            Text("🚌×$busCount", fontSize = 11.sp, color = BusColors.Green)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 车队雷达
                    BusSectionTitle("在途车辆（${d.buses.size} 辆）")
                    if (d.buses.isEmpty()) {
                        BusCard {
                            Text(
                                if (d.statusDescription.isNotBlank()) {
                                    "暂无在途车辆 · ${d.statusDescription}"
                                } else {
                                    "暂无在途车辆信息"
                                },
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        // 按距候车站远近排序：已过站/无站序放后面
                        val sortedBuses = d.buses.sortedWith(
                            compareBy<LiveBus> {
                                if (it.etaSeconds >= 0) it.etaSeconds else Int.MAX_VALUE
                            }.thenBy { it.order }
                        )
                        sortedBuses.forEach { bus ->
                            BusCard(padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                bus.plateOrFleetNo.ifBlank { bus.busId },
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            if (bus.isArrived) {
                                                BusTag("已到站", BusColors.Green, BusColors.GreenLight)
                                            } else if (bus.order > 0) {
                                                val stopName = d.stops.firstOrNull { it.order == bus.order }?.name
                                                BusTag(
                                                    if (stopName != null) "在 $stopName" else "第${bus.order}站",
                                                    BusColors.BrandBlue,
                                                    BusColors.BrandBlueLight,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        val etaText = bus.expectedArrivalTimeText
                                            ?: BusGeo.formatEta(bus.etaSeconds, bus.isArrived)
                                        val remain = if (bus.order > 0 && targetOrder > 0) {
                                            (targetOrder - bus.order).coerceAtLeast(0)
                                        } else {
                                            -1
                                        }
                                        val parts = ArrayList<String>()
                                        parts.add("到候车站：$etaText")
                                        if (remain >= 0) parts.add("还有${remain}站")
                                        if (bus.speedKmh > 0.0) parts.add("${"%.0f".format(bus.speedKmh)}km/h")
                                        bus.distanceToTargetMeters?.let { parts.add("距离${it}米") }
                                        Text(
                                            parts.joinToString(" · "),
                                            fontSize = 12.sp,
                                            color = BusColors.BrandBlue,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        if (!bus.nextStopName.isNullOrBlank()) {
                                            Text(
                                                "下一站：${bus.nextStopName}",
                                                fontSize = 11.sp,
                                                color = BusColors.Gray,
                                            )
                                        }
                                    }
                                    TextButton(onClick = {
                                        BusRepository.startTracking(
                                            context,
                                            buildSession(targetBusId = bus.busId),
                                        )
                                        Toast.makeText(context, "已开始追踪 ${bus.plateOrFleetNo}", Toast.LENGTH_SHORT).show()
                                    }) { Text("追此车", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
            else -> BusLoading()
        }
    }

    // 定时提醒选择弹窗
    if (showReminderDialog) {
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("定时提醒") },
            text = {
                Column {
                    Text("选择多少分钟后自动开始追踪该线路并提醒：", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    listOf(5, 10, 15, 30).forEach { minutes ->
                        TextButton(onClick = {
                            val session = buildSession()
                            val triggerAt = System.currentTimeMillis() + minutes * 60_000L
                            BusReminder.scheduleTimedReminder(context, triggerAt, session)
                            showReminderDialog = false
                            Toast.makeText(context, "已设置 ${minutes} 分钟后提醒", Toast.LENGTH_SHORT).show()
                        }) { Text("${minutes} 分钟后") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("关闭") }
            },
        )
    }
}
