package my.bridge.com.aggmonitor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import my.bridge.com.core.common.DiagLog

private const val MSG_TAG = "聚合监控"
private const val MSG_PAGE_SIZE = 30

/** 消息类型中文兜底表（消息 tag_name 缺失时使用，与参考项目 TAG_LABELS 一致）。 */
private val MSG_TAG_LABELS = mapOf(
    "ai_summary" to "AI哨兵", "motion" to "移动", "sound" to "声音", "body" to "人形",
    "car" to "车辆变化", "livestock" to "家畜", "pet" to "宠物", "fire" to "火焰",
    "guard" to "看守异常", "image_abnormal" to "画面异常",
)

/** 管理清理确认动作。 */
private sealed class MsgManageConfirm {
    data class Purge(val minTries: Int, val count: Int) : MsgManageConfirm()
    data class Deep(val days: Int, val est: Int) : MsgManageConfirm()
}

/**
 * 告警消息页面主体（五个告警平台：Wosee/大华/小翼/乔安/和家亲；千里眼不接入）。
 *
 * 数据流对齐参考项目 messages_page.py：
 * - 首次进入：本地先行秒开 → 后台联网增量同步（逐设备回调即时刷新）；
 * - 切换设备/类型筛选 = 纯本地筛选；「加载更多」= 纯本地翻页；
 * - 缩略图本地缓存优先，未命中入队预热器并轮询点亮；
 * - 点击卡片打开发大图查看器（缩放/拖动/查看原图/重新下载/保存/查看事件录像）。
 */
// 解析消息设备显示名（昵称/原名占位符时回退消息体系设备目录真实名称，最后回退设备标识）
private fun resolveMsgDisplayName(
    context: Context,
    platform: AggPlatform,
    deviceId: String,
    original: String,
): String {
    /** 解析告警消息的设备显示名
     *
     * :param context: 应用上下文
     * :param platform: 所属平台
     * :param deviceId: 消息体系设备标识
     * :param original: 消息自带昵称/原名
     * :return: 最终显示名字符串
     */
    val clean = AggPrefs.cleanName(original)
    val base = clean.ifBlank {
        AggMonitorStore.messageDeviceCatalog[platform]
            ?.firstOrNull { it.first == deviceId }?.second.orEmpty()
    }
    return AggPrefs.messageDisplayName(context, platform, deviceId, base).ifBlank { deviceId }
}

@Composable
internal fun MessagesPageContent(context: Context, platformFilter: String) {
    val all = AggMonitorStore.messages
    val loading = AggMonitorStore.messagesLoading
    val revision = AggMonitorStore.messageRevision
    val nicknameVersion = AggMonitorStore.nicknameVersion
    val scope = rememberCoroutineScope()

    var devFilter by rememberSaveable { mutableStateOf(AggPrefs.messageFilterDev(context)) }
    var typeFilter by rememberSaveable { mutableStateOf(AggPrefs.messageFilterType(context)) }
    var shownCount by rememberSaveable { mutableIntStateOf(MSG_PAGE_SIZE) }
    val listState = rememberLazyListState()
    var detailMsg by remember { mutableStateOf<AggMessage?>(null) }
    var warmStats by remember { mutableStateOf(AggMessageWarmer.stats()) }

    // 首次进入：标记页面已打开 + 本地先行加载 + 异步联网同步（仅首次自动同步）
    LaunchedEffect(Unit) {
        val first = !AggMonitorStore.messagesPageOpened
        AggMonitorStore.markMessagesPageOpened()
        AggMonitorStore.loadMessages(context)
        if (first) {
            DiagLog.i(MSG_TAG, "消息页首次进入：本地先行加载完成，开始后台联网增量同步")
            AggMonitorStore.syncMessages(context)
        }
    }
    // 本地数据版本变化（同步落库/轮询新消息/清理后）：短暂防抖合并后重新从本地加载
    LaunchedEffect(revision) {
        if (revision > 0) {
            delay(150)
            AggMonitorStore.loadMessages(context)
        }
    }
    // 后台补图进度文案每 2 秒刷新
    LaunchedEffect(Unit) {
        while (isActive) {
            warmStats = AggMessageWarmer.stats()
            delay(2000)
        }
    }

    // 设备筛选选项：消息体系设备目录（含暂无消息设备）+ 本地已缓存消息设备兜底（含乔安双镜头昵称合并）
    val catalog = AggMonitorStore.messageDeviceCatalog
    val deviceOptions = remember(all, platformFilter, nicknameVersion, catalog) {
        val out = mutableListOf<Pair<String, String>>()
        val order = AggPrefs.platformOrder(context)
        for (p in order) {
            if (platformFilter.isNotBlank() && p.id != platformFilter) continue
            if (!p.hasAlarm) continue
            val seen = LinkedHashMap<String, String>()
            catalog[p]?.forEach { (did, nick) -> if (did.isNotBlank()) seen[did] = nick }
            for (m in all) {
                if (m.platform != p) continue
                if (!seen.containsKey(m.deviceId)) seen[m.deviceId] = m.nickname
            }
            for ((did, nick) in seen) {
                val display = resolveMsgDisplayName(context, p, did, nick)
                out.add("${p.id}:$did" to "${p.label} · $display")
            }
        }
        out
    }
    // 记住的设备筛选：平台筛选切到其他平台时清空；设备已不在当前范围时回退全部
    LaunchedEffect(platformFilter) {
        if (devFilter.isNotBlank() && platformFilter.isNotBlank()) {
            val plat = devFilter.substringBefore(":")
            if (plat != platformFilter) {
                devFilter = ""
                AggPrefs.saveMessageFilterDev(context, "")
            }
        }
    }
    LaunchedEffect(deviceOptions.map { it.first }, platformFilter) {
        if (deviceOptions.isNotEmpty() && devFilter.isNotBlank() && deviceOptions.none { it.first == devFilter }) {
            devFilter = ""
            AggPrefs.saveMessageFilterDev(context, "")
        }
    }

    // 平台 + 设备筛选后的消息（类型统计用未过滤全集）
    val platformFiltered = remember(all, platformFilter, devFilter) {
        all.filter { m ->
            val platOk = platformFilter.isBlank() || m.platform.id == platformFilter
            val devOk = if (devFilter.isBlank()) true else devFilter == "${m.platform.id}:${m.deviceId}"
            platOk && devOk
        }
    }
    // 动态类型统计：按当前范围内消息实际出现的类型，按条数降序
    val typeStats = remember(platformFiltered) {
        val seen = LinkedHashMap<String, String>()
        val freq = HashMap<String, Int>()
        for (m in platformFiltered) {
            val tag = m.tag
            if (tag.isBlank()) continue
            freq[tag] = (freq[tag] ?: 0) + 1
            if (!seen.containsKey(tag)) {
                seen[tag] = m.tagName.ifBlank { MSG_TAG_LABELS[tag] ?: tag }
            }
        }
        seen.entries.sortedByDescending { freq[it.key] ?: 0 }.map { it.key to it.value }
    }
    LaunchedEffect(typeStats.map { it.first }) {
        if (typeStats.isNotEmpty() && typeFilter.isNotBlank() && typeStats.none { it.first == typeFilter }) {
            typeFilter = ""
            AggPrefs.saveMessageFilterType(context, "")
        }
    }
    val filtered = remember(platformFiltered, typeFilter) {
        if (typeFilter.isBlank()) platformFiltered else platformFiltered.filter { it.tag == typeFilter }
    }

    // 分页与视角锚定：过滤器变化重置一页；新消息到达按增量扩大已显示条数（旧卡片不被顶出）
    val filterKey = "$platformFilter|$devFilter|$typeFilter"
    var prevFilterKey by remember { mutableStateOf(filterKey) }
    var prevCount by remember { mutableIntStateOf(filtered.size) }
    LaunchedEffect(filterKey) {
        shownCount = MSG_PAGE_SIZE
        prevFilterKey = filterKey
        prevCount = filtered.size
        // 切换设备/类型筛选后回到列表最顶部，避免保留上一次的滚动位置
        runCatching { listState.scrollToItem(0) }
    }
    LaunchedEffect(filterKey, filtered.size) {
        if (prevFilterKey == filterKey) {
            if (prevCount > 0 && filtered.size > prevCount && shownCount > 0) {
                shownCount += filtered.size - prevCount
            }
            prevCount = filtered.size
        }
    }
    val displayed = remember(filtered, shownCount) { filtered.take(shownCount.coerceAtLeast(MSG_PAGE_SIZE)) }

    // 计数文案（共 N 条（设备 · 类型）· 同步中…）
    val countText = buildString {
        append("共 ${filtered.size} 条")
        val parts = mutableListOf<String>()
        if (devFilter.isNotBlank()) {
            deviceOptions.firstOrNull { it.first == devFilter }?.second?.let { parts.add(it) }
        }
        if (typeFilter.isNotBlank()) {
            typeStats.firstOrNull { it.first == typeFilter }?.second?.let { parts.add(it) }
        }
        if (parts.isNotEmpty()) append("（${parts.joinToString(" · ")}）")
        if (loading) append(" · 同步中…")
    }

    var manageOpen by remember { mutableStateOf(false) }
    var busyText by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<MsgManageConfirm?>(null) }
    var askDays by remember { mutableStateOf(false) }
    var daysInput by remember { mutableStateOf("30") }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：计数 + 刷新 + 管理
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                countText,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (loading) {
                CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
            }
            TextButton(
                onClick = {
                    val selected = devFilter
                    DiagLog.i(MSG_TAG, "用户点击消息页刷新：联网增量同步告警（设备筛选=${selected.ifBlank { "全部" }}）")
                    scope.launch {
                        if (selected.isNotBlank()) {
                            val p = AggPlatform.fromId(selected.substringBefore(":"))
                            val did = selected.substringAfter(":", "")
                            AggMonitorStore.syncMessages(context, onlyPlatform = p, onlyDeviceId = did.ifBlank { null })
                        } else {
                            AggMonitorStore.syncMessages(context)
                        }
                    }
                },
                enabled = !loading,
            ) { Text("刷新", fontSize = 12.sp) }
            TextButton(
                onClick = { manageOpen = true },
                enabled = busyText == null,
            ) { Text("管理", fontSize = 12.sp) }
        }
        // 后台补图进度（白话，2 秒刷新）
        Text(
            warmText(warmStats),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        // 筛选行：设备下拉 + 类型下拉
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterDropdown(
                label = deviceOptions.firstOrNull { it.first == devFilter }?.second ?: "全部设备",
                options = listOf("" to "全部设备") + deviceOptions,
                onSelect = {
                    devFilter = it
                    AggPrefs.saveMessageFilterDev(context, it)
                    DiagLog.i(MSG_TAG, "消息设备筛选变更：${it.ifBlank { "全部设备" }}")
                },
            )
            FilterDropdown(
                label = typeStats.firstOrNull { it.first == typeFilter }?.second ?: "全部类型",
                options = listOf("" to "全部类型") + typeStats,
                onSelect = {
                    typeFilter = it
                    AggPrefs.saveMessageFilterType(context, it)
                    DiagLog.i(MSG_TAG, "消息类型筛选变更：${it.ifBlank { "全部类型" }}")
                },
            )
        }
        // 消息列表区
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                displayed.isEmpty() && !loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                filtered.isNotEmpty() -> "暂无告警消息"
                                devFilter.isNotBlank() || typeFilter.isNotBlank() ->
                                    "当前筛选条件下没有告警消息"
                                else -> "还没有告警消息\n首次同步完成后将自动显示各平台告警（千里眼无告警）"
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp,
                        )
                    }
                }
                displayed.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "正在获取消息…",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = displayed,
                            key = { "${it.platform.id}_${it.deviceId}_${it.msgId}" },
                        ) { msg ->
                            MessageCard(context, msg, nicknameVersion) { detailMsg = msg }
                        }
                        if (shownCount < filtered.size) {
                            item(key = "load_more") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                    TextButton(onClick = {
                                        DiagLog.i(MSG_TAG, "消息页加载更多：当前显示 ${displayed.size}/${filtered.size}")
                                        shownCount += MSG_PAGE_SIZE
                                    }) { Text("加载更多（剩余 ${filtered.size - displayed.size} 条）", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 大图查看器
    detailMsg?.let { msg ->
        MessageBigDialog(
            context = context,
            msgIn = msg,
            onDismiss = { detailMsg = null },
            onMediaUpdated = { scope.launch { AggMonitorStore.loadMessages(context) } },
        )
    }

    // 管理菜单弹窗
    if (manageOpen) {
        ManageDialog(
            context = context,
            onDismiss = { manageOpen = false },
            onPickPurge = { minTries -> manageOpen = false; confirm = MsgManageConfirm.Purge(minTries, -1) },
            onPickCleanupExpired = { manageOpen = false; busyText = "正在清理过期缓存…" },
            onPickDeep = { manageOpen = false; daysInput = "30"; askDays = true },
        )
    }
    // 立即清理过期缓存（单独拉起重活）
    LaunchedEffect(busyText) {
        if (busyText == "正在清理过期缓存…") {
            val n = withContext(Dispatchers.IO) { AggMessageWarmer.cleanupExpired(context) }
            busyText = null
            Toast.makeText(context, "已清理过期缓存 $n 个文件", Toast.LENGTH_LONG).show()
            AggMonitorStore.loadMessages(context)
        }
    }
    // 失败消息清理：异步取数量后弹确认
    LaunchedEffect(confirm) {
        val c = confirm as? MsgManageConfirm.Purge ?: return@LaunchedEffect
        if (c.count < 0) {
            val n = withContext(Dispatchers.IO) { AggMessageStore.thumbFailCount(context, c.minTries) }
            confirm = MsgManageConfirm.Purge(c.minTries, n)
        }
    }
    confirm?.let { c ->
        when (c) {
            is MsgManageConfirm.Purge -> AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text(if (c.minTries == 3) "删除已定论无图的消息" else "删除失败过至少一次的消息", fontSize = 16.sp) },
                text = {
                    Text(
                        if (c.count <= 0) {
                            if (c.minTries == 3) "没有失败满 3 次的已定论无图消息。" else "没有失败记录的消息。"
                        } else {
                            "将删除 ${c.count} 条消息（${if (c.minTries == 3) "失败满 3 次，自动重试已放弃，服务端大概率已删图" else "含仅失败 1~2 次的未定论者"}）。\n" +
                                "联动删除其本体、台账记录与残留缓存，消息列表不再显示它们。此操作不可恢复，确定删除？"
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                },
                confirmButton = {
                    if (c.count > 0) {
                        TextButton(onClick = {
                            confirm = null
                            busyText = "正在删除失败消息及缓存…"
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { AggMessageWarmer.purgeLedgerMsgs(context, c.minTries) }
                                busyText = null
                                Toast.makeText(
                                    context,
                                    "已删除失败消息 ${res.msgs} 条（台账 ${res.ledger} 行、残留缓存 ${res.thumbs} 张一并清理）",
                                    Toast.LENGTH_LONG,
                                ).show()
                                AggMonitorStore.loadMessages(context)
                            }
                        }) { Text("确定删除") }
                    }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
            )
            is MsgManageConfirm.Deep -> AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text("确认深度清理", fontSize = 16.sp) },
                text = {
                    Text(
                        if (c.est <= 0) {
                            "${c.days} 天前没有可清理的消息。"
                        } else {
                            "将删除 ${c.days} 天前的消息 ${c.est} 条（缩略图缓存与台账记录联动清理，水位线同步抬升）。\n此操作不可恢复，确定继续？"
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                },
                confirmButton = {
                    if (c.est > 0) {
                        TextButton(onClick = {
                            confirm = null
                            busyText = "正在深度清理消息/缓存/台账…"
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { AggMessageWarmer.deepCleanup(context, c.days) }
                                busyText = null
                                Toast.makeText(context, "深度清理完成：删除消息 ${res.msgs} 条、缓存 ${res.thumbs} 张", Toast.LENGTH_LONG).show()
                                AggMonitorStore.loadMessages(context)
                            }
                        }) { Text("确定清理") }
                    }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
            )
        }
    }
    if (askDays) {
        AlertDialog(
            onDismissRequest = { askDays = false },
            title = { Text("按天数深度清理", fontSize = 16.sp) },
            text = {
                Column {
                    Text(
                        "保留最近多少天的消息？（1~89，默认 30；更早的消息本体、缩略图缓存、台账记录将一并删除）",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = daysInput,
                        onValueChange = { daysInput = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("保留天数") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val days = daysInput.toIntOrNull()?.coerceIn(1, 89)
                    if (days == null) {
                        Toast.makeText(context, "请输入 1~89 的保留天数", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    askDays = false
                    busyText = "正在统计 ${days} 天前的消息…"
                    scope.launch {
                        val est = withContext(Dispatchers.IO) { AggMessageStore.countOlderThan(context, days) }
                        busyText = null
                        if (est <= 0) {
                            Toast.makeText(context, "${days} 天前没有可清理的消息", Toast.LENGTH_LONG).show()
                        } else {
                            confirm = MsgManageConfirm.Deep(days, est)
                        }
                    }
                }) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { askDays = false }) { Text("取消") } },
        )
    }
    // 管理/清理执行中进度弹窗（不可取消、禁止重复触发）
    busyText?.let { text ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(text, fontSize = 13.sp)
                }
            },
        )
    }
}

/** 内部：把预热器统计翻译为白话补图进度文案。 */
private fun warmText(s: AggMessageWarmer.WarmStats): String = when {
    s.busy -> {
        // 总数始终不小于剩余数，杜绝“剩 2606 / 共 474”的错位展示
        val total = maxOf(s.pending, s.total, s.ok + s.fail + s.pending)
        "正在补历史图片：剩 ${s.pending} 张 / 共 $total 张（已好 ${s.ok}，失败 ${s.fail}）"
    }
    s.fail > 0 -> "后台补图：本轮完成（失败 ${s.fail} 张下会话自动重试；历史累计失败 ${s.perm} 张，满 3 次不再自动重试）"
    s.total > 0 -> if (s.perm > 0) "后台补图：全部完成（另有 ${s.perm} 张历史失败记录）" else "后台补图：全部完成"
    s.missing > 0 -> "后台补图：等待平台就绪后自动开始（缺口 ${s.missing} 张）"
    else -> "后台补图：空闲"
}

/** 下拉筛选控件（设备/类型共用；选中项与下拉选项分离，避免重建触发筛选变化）。 */
@Composable
private fun FilterDropdown(
    label: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { open = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

/**
 * 单条告警卡片：缩略图 + 类型名 + 平台徽标 + 平台·设备显示名 + 时间。
 */
@Composable
private fun MessageCard(
    context: Context,
    msg: AggMessage,
    nicknameVersion: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MessageThumb(context, msg, width = 100, height = 72)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    msg.tagName.ifBlank { MSG_TAG_LABELS[msg.tag] ?: "告警" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    msg.platform.label,
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .background(msg.platform.color, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            val display = resolveMsgDisplayName(context, msg.platform, msg.deviceId, msg.nickname)
            Text(
                "${msg.platform.label} · $display",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                msg.startTime.ifBlank { formatMsgEpoch(msg.startTs) },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 告警缩略图：本地缓存优先（缩略图/大图兜底）；未命中可见卡片立即直下，并轮询点亮。 */
@Composable
private fun MessageThumb(
    context: Context,
    msg: AggMessage,
    width: Int = 100,
    height: Int = 72,
) {
    val cacheName = remember(msg.platform, msg.deviceId, msg.msgId) { AggMessageStore.cacheName(msg) }
    val file = remember(cacheName) { AggPrefs.msgCacheFile(context, cacheName) }
    val bigFile = remember(cacheName) { AggPrefs.msgBigCacheFile(context, cacheName) }
    var bitmap by remember(cacheName) { mutableStateOf<ImageBitmap?>(null) }
    var placeholder by remember(cacheName) { mutableStateOf<String?>(null) }
    var loading by remember(cacheName) { mutableStateOf(true) }
    LaunchedEffect(cacheName, msg.platform) {
        if (!msg.hasMediaHint) {
            placeholder = "暂无图片"
            loading = false
            return@LaunchedEffect
        }
        suspend fun tryLoad(): Boolean {
            for (src in listOf(file, bigFile)) {
                if (!src.exists() || src.length() <= 0L) continue
                val b = withContext(Dispatchers.IO) { decodeSampledBitmap(src, 480) } ?: continue
                bitmap = b.asImageBitmap()
                placeholder = null
                loading = false
                return true
            }
            return false
        }
        if (tryLoad()) return@LaunchedEffect
        val ledgerFull = withContext(Dispatchers.IO) {
            AggMessageStore.thumbFailTries(context, cacheName) >= AggMessageWarmer.FAIL_LEDGER_MAX_TRIES
        }
        if (ledgerFull) placeholder = "图片无法获取"
        loading = true
        // 可见卡片立即直下（与 Python 卡片线程一致，不必排历史补齐长队）
        if (!ledgerFull) {
            val ok = withContext(Dispatchers.IO) { AggMessageWarmer.fetchCardThumb(context, msg) }
            if (ok && tryLoad()) return@LaunchedEffect
        }
        if (tryLoad()) return@LaunchedEffect
        if (ledgerFull || AggMessageWarmer.isFailed(cacheName)) {
            placeholder = "图片无法获取"
            loading = false
        }
        // 落盘轮询：后台预热/大图查看/手动重新下载写盘后 0.9 秒内自动点亮恢复
        while (isActive && bitmap == null) {
            delay(900)
            if (tryLoad()) break
            if (AggMessageWarmer.isFailed(cacheName) || ledgerFull) {
                placeholder = "图片无法获取"
                loading = false
            }
        }
    }
    Box(
        modifier = Modifier
            .size(width = width.dp, height = height.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF10141A)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (placeholder != null) {
            Text(
                placeholder!!,
                fontSize = 9.sp,
                color = Color(0xFF7A8492),
                textAlign = TextAlign.Center,
                lineHeight = 12.sp,
            )
        } else if (loading) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF5B6470),
                )
                Spacer(Modifier.height(4.dp))
                Text("加载中", fontSize = 9.sp, color = Color(0xFF7A8492))
            }
        } else {
            Icon(
                Icons.Filled.Videocam,
                contentDescription = null,
                tint = Color(0xFF5B6470),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** 大图查看器：缩放/拖动/双击复位 + 保存原图 + 查看原图 + 重新下载 + 事件录像。 */
@Composable
private fun MessageBigDialog(
    context: Context,
    msgIn: AggMessage,
    onDismiss: () -> Unit,
    onMediaUpdated: () -> Unit,
) {
    var msg by remember { mutableStateOf(msgIn) }
    var imageBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var displayFile by remember { mutableStateOf<java.io.File?>(null) }
    var placeholder by remember { mutableStateOf<String?>("正在加载…") }
    var statusText by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var canSave by remember { mutableStateOf(false) }
    var isOriginal by remember { mutableStateOf(false) }
    var loadingOriginal by remember { mutableStateOf(false) }
    var redlBusy by remember { mutableStateOf(false) }
    var clipBusy by remember { mutableStateOf(false) }
    var clipProgress by remember { mutableStateOf("") }
    var clipStartedAt by remember { mutableLongStateOf(0L) }
    var clipFile by remember { mutableStateOf<java.io.File?>(null) }
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val adapter = remember(msg.platform) { AggMonitorStore.adapter(msg.platform) }
    val displayName = resolveMsgDisplayName(context, msg.platform, msg.deviceId, msg.nickname)

    // 打开即优先原图：原图缓存秒显；有缩略图先占位预览；任何有图消息自动加载原图并显示可见进度
    LaunchedEffect(msgIn.platform, msgIn.deviceId, msgIn.msgId) {
        msg = msgIn
        placeholder = "正在加载…"
        statusText = ""
        hint = ""
        imageBitmap = null
        displayFile = null
        canSave = false
        isOriginal = false
        loadingOriginal = false
        redlBusy = false
        val name = AggMessageStore.cacheName(msgIn)
        val bigFile = AggPrefs.msgBigCacheFile(context, name)
        val thumbFile = AggPrefs.msgCacheFile(context, name)
        suspend fun applyBitmap(f: java.io.File, original: Boolean): Boolean {
            val bmp = withContext(Dispatchers.IO) { decodeSampledBitmap(f, 4096) } ?: return false
            imageBitmap = bmp.asImageBitmap()
            displayFile = f
            canSave = true
            isOriginal = original
            placeholder = null
            return true
        }
        // 1) 原图缓存优先秒显
        if (bigFile.exists() && bigFile.length() > 0 && applyBitmap(bigFile, true)) {
            hint = "当前为原图"
            return@LaunchedEffect
        }
        // 2) 缩略图先占位预览（原图在后台继续加载）
        var thumbShown = false
        if (thumbFile.exists() && thumbFile.length() > 0 && applyBitmap(thumbFile, false)) {
            thumbShown = true
        }
        if (!msgIn.hasMediaHint) {
            if (!thumbShown) placeholder = "这条消息没有图片"
            hint = if (thumbShown) "当前为缩略图" else ""
            return@LaunchedEffect
        }
        // 3) 所有有图消息打开即自动优先加载原图（大华/Wosee同样直接触发，无需再点按钮）
        loadingOriginal = true
        statusText = "正在加载原图…"
        if (thumbShown) {
            hint = "当前为缩略图 · 正在加载原图…"
        } else {
            placeholder = "正在加载原图…"
        }
        val res = withContext(Dispatchers.IO) { AggMessageWarmer.fetchBigImage(context, msgIn) }
        loadingOriginal = false
        statusText = ""
        val resFile = res.file
        if (resFile != null) {
            if (applyBitmap(resFile, true)) {
                hint = "当前为原图"
                // 原图落盘同时会补写缩略图，通知列表刷新卡片
                if (!thumbShown) onMediaUpdated()
            } else {
                placeholder = "原图解码失败（缓存文件损坏，点「重新下载」重试）"
                hint = ""
            }
        } else {
            if (thumbShown) {
                hint = "当前为缩略图 · 原图加载失败：${res.reason}（可点「查看原图」重试）"
            } else {
                placeholder = res.reason.ifBlank { "原图加载失败" }
                hint = ""
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0E12))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            // 标题行
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text("返回", color = Color.White, fontSize = 13.sp) }
                Text(
                    "${msg.tagName.ifBlank { "消息" }} · $displayName · ${msg.startTime.ifBlank { formatMsgEpoch(msg.startTs) }}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            // 操作按钮行（可横向滚动）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        val src = displayFile
                        if (src == null || !src.exists()) {
                            Toast.makeText(context, "原图还没加载好", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                saveImageCopy(context, src, msg, displayName)
                            }
                            Toast.makeText(context, result, Toast.LENGTH_LONG).show()
                        }
                    },
                    enabled = canSave && displayFile != null,
                ) { Text("保存原图", color = if (canSave) Color.White else Color(0xFF59616D), fontSize = 12.sp) }
                if (msg.platform == AggPlatform.WOSEE || msg.platform == AggPlatform.DAHUA) {
                    val origEnabled = !loadingOriginal && !redlBusy && !isOriginal
                    TextButton(
                        onClick = {
                            if (!origEnabled) return@TextButton
                            loadingOriginal = true
                            statusText = "正在下载原图…"
                            if (imageBitmap != null) hint = "当前为缩略图 · 正在下载原图…" else placeholder = "正在下载原图…"
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { AggMessageWarmer.fetchBigImage(context, msg) }
                                loadingOriginal = false
                                statusText = ""
                                val file = res.file
                                if (file != null) {
                                    val bmp = withContext(Dispatchers.IO) { decodeSampledBitmap(file, 4096) }
                                    if (bmp != null) {
                                        imageBitmap = bmp.asImageBitmap()
                                        displayFile = file
                                        canSave = true
                                        placeholder = null
                                        isOriginal = true
                                        hint = "当前为原图"
                                        Toast.makeText(context, "已加载原图", Toast.LENGTH_SHORT).show()
                                        onMediaUpdated()
                                    } else {
                                        placeholder = "原图解码失败（缓存文件损坏，点「重新下载」重试）"
                                        hint = ""
                                    }
                                } else {
                                    val reason = res.reason.ifBlank { "未知原因" }
                                    if (imageBitmap != null) {
                                        hint = "当前为缩略图 · 原图加载失败：$reason（可重试或重新下载）"
                                    } else {
                                        placeholder = "原图加载失败：$reason"
                                        hint = ""
                                    }
                                    Toast.makeText(context, "原图加载失败：$reason", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = origEnabled,
                    ) {
                        val label = when {
                            isOriginal -> "已显示原图"
                            loadingOriginal -> "加载原图中…"
                            else -> "查看原图"
                        }
                        Text(
                            label,
                            color = if (origEnabled) Color.White else Color(0xFF8A94A3),
                            fontSize = 12.sp,
                        )
                    }
                }
                val redlEnabled = !redlBusy && !loadingOriginal
                TextButton(
                    onClick = {
                        if (!redlEnabled) return@TextButton
                        redlBusy = true
                        statusText = "正在重新下载…"
                        hint = ""
                        if (imageBitmap == null) placeholder = "正在重新下载…"
                        scope.launch {
                            val pair = withContext(Dispatchers.IO) {
                                AggMessageWarmer.resetForRedownload(context, msg)
                                var target = msg
                                var res = AggMessageWarmer.MediaResult(null, "")
                                try {
                                    val fresh = if (msg.platform == AggPlatform.HEJIAQIN) {
                                        runCatching { adapter.invalidateMessageThumbnail(context, msg) }
                                        // 老款 imageUrl 直链重下；GST 仍走 SD 回放
                                        runCatching { adapter.refreshMessageMedia(context, msg) }.getOrNull()
                                    } else {
                                        runCatching { adapter.refreshMessageMedia(context, msg) }.getOrNull()
                                    }
                                    if (fresh != null) {
                                        target = fresh
                                        AggMessageStore.updateItem(
                                            context, msg.platform, msg.deviceId, msg.msgId,
                                            mapOf("thumbnail" to fresh.thumbnail, "image_path" to fresh.imagePath),
                                        )
                                    }
                                    res = AggMessageWarmer.fetchBigImage(context, target)
                                } catch (e: Exception) {
                                    res = AggMessageWarmer.MediaResult(null, "重新下载异常：${e.message}")
                                } finally {
                                    AggMessageWarmer.finishRedownload(context, target, res.file != null)
                                }
                                res to target
                            }
                            val (res, target) = pair
                            if (target.thumbnail != msg.thumbnail || target.imagePath != msg.imagePath) {
                                msg = msg.copy(thumbnail = target.thumbnail, imagePath = target.imagePath)
                            }
                            redlBusy = false
                            statusText = ""
                            val resFile = res.file
                            if (resFile != null) {
                                val bmp = withContext(Dispatchers.IO) { decodeSampledBitmap(resFile, 4096) }
                                if (bmp != null) {
                                    imageBitmap = bmp.asImageBitmap()
                                    displayFile = resFile
                                    canSave = true
                                    placeholder = null
                                    isOriginal = true
                                    hint = "当前为原图"
                                    Toast.makeText(context, "重新下载成功", Toast.LENGTH_SHORT).show()
                                } else {
                                    placeholder = "重新下载完成但解码失败（缓存文件损坏）"
                                    hint = ""
                                }
                            } else {
                                val reason = res.reason.ifBlank { "未知原因" }
                                if (imageBitmap != null) {
                                    hint = "重新下载失败：$reason"
                                } else {
                                    placeholder = "重新下载失败：$reason"
                                    hint = ""
                                }
                                Toast.makeText(context, "重新下载失败：$reason", Toast.LENGTH_SHORT).show()
                            }
                            // 无论成败都通知列表刷新（成功补写缩略图，失败更新失败态）
                            onMediaUpdated()
                        }
                    },
                    enabled = redlEnabled,
                ) {
                    Text(
                        if (redlBusy) "重新下载中…" else "重新下载",
                        color = if (redlEnabled) Color.White else Color(0xFF8A94A3),
                        fontSize = 12.sp,
                    )
                }
                if (adapter.eventClipReady(msg)) {
                    TextButton(
                        onClick = {
                            if (clipBusy) return@TextButton
                            clipBusy = true
                            clipStartedAt = System.currentTimeMillis()
                            clipProgress = "拉取中… 0s"
                            DiagLog.i(MSG_TAG, "开始拉取事件录像：${msg.platform.label} ${msg.msgId}")
                            scope.launch {
                                val t0 = System.currentTimeMillis()
                                val result = withContext(Dispatchers.IO) {
                                    adapter.fetchEventClip(context, msg) { done, need ->
                                        mainHandler.post {
                                            clipProgress = "拉取中… ${"%.0f".format(done)}/${"%.0f".format(need)}s"
                                        }
                                    }
                                }
                                val cost = (System.currentTimeMillis() - t0) / 1000
                                clipBusy = false
                                clipProgress = ""
                                val file = result.first
                                if (file != null && file.exists()) {
                                    DiagLog.i(MSG_TAG, "事件录像已就绪：${file.name} 耗时 ${cost}s")
                                    clipFile = file
                                } else {
                                    val err = result.second.ifBlank { "拉取事件录像失败" }
                                    DiagLog.w(MSG_TAG, "事件录像不可用：$err（耗时 ${cost}s）")
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !clipBusy,
                    ) {
                        Text(
                            if (clipBusy) clipProgress else "▶ 查看事件录像",
                            color = if (!clipBusy) Color.White else Color(0xFFA7B0BC),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            if (hint.isNotBlank()) {
                Text(hint, color = Color(0xFF8A94A3), fontSize = 11.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
            // 图片画布（缩放/拖动/双击复位）
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = imageBitmap
                if (bmp != null) {
                    ZoomableImage(bmp)
                    val busy = loadingOriginal || redlBusy
                    if (busy) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 18.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xCC1A1F26))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    statusText.ifBlank { "加载中…" },
                                    color = Color.White,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        val busy = loadingOriginal || redlBusy
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = Color(0xFF9AA3AF),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            statusText.ifBlank { placeholder ?: "正在加载…" },
                            color = Color(0xFF9AA3AF),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }
    }

    // 事件录像拉取读秒兜底：后台尚未回传进度时按钮也逐秒跳字，避免看似卡死
    LaunchedEffect(clipBusy, clipStartedAt) {
        if (!clipBusy) return@LaunchedEffect
        while (isActive && clipBusy) {
            delay(1000)
            if (clipBusy && !clipProgress.contains("/")) {
                val sec = ((System.currentTimeMillis() - clipStartedAt) / 1000).coerceAtLeast(0)
                clipProgress = "拉取中… ${sec}s"
            }
        }
    }

    clipFile?.let { file ->
        ClipPlayerDialog(
            context = context,
            file = file,
            title = "${msg.tagName.ifBlank { "告警" }} · $displayName · 事件录像",
            onDismiss = { clipFile = null },
        )
    }
}

/** 可缩放平移图片：双指/缩放 1~10x、放大后拖动平移、双击复位铺满。 */
@Composable
private fun ZoomableImage(bitmap: ImageBitmap) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 10f)
        if (newScale <= 1.001f) {
            scale = 1f
            offset = Offset.Zero
        } else {
            scale = newScale
            val maxX = boxSize.width * (scale - 1f) / 2f
            val maxY = boxSize.height * (scale - 1f) / 2f
            offset = Offset(
                (offset.x + panChange.x).coerceIn(-maxX, maxX),
                (offset.y + panChange.y).coerceIn(-maxY, maxY),
            )
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .transformable(state = state)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = 1f
                    offset = Offset.Zero
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                    transformOrigin = TransformOrigin.Center
                },
        )
    }
}

/** 事件录像播放弹窗（ExoPlayer + PlayerView，退出自动释放）。 */
@Composable
private fun ClipPlayerDialog(context: Context, file: java.io.File, title: String, onDismiss: () -> Unit) {
    val exo = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(exo) {
        onDispose {
            runCatching { exo.stop() }
            runCatching { exo.release() }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exo
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x66000000))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("关闭", color = Color.White, fontSize = 13.sp) }
                Text(
                    title,
                    color = Color.White,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 管理菜单弹窗：4 项缓存/台账维护（统计数量异步加载）。 */
@Composable
private fun ManageDialog(
    context: Context,
    onDismiss: () -> Unit,
    onPickPurge: (Int) -> Unit,
    onPickCleanupExpired: () -> Unit,
    onPickDeep: () -> Unit,
) {
    var counts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(Unit) {
        counts = withContext(Dispatchers.IO) {
            val dead = AggMessageStore.thumbFailCount(context, AggMessageWarmer.FAIL_LEDGER_MAX_TRIES)
            val any = AggMessageStore.thumbFailCount(context, 1)
            dead to any
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("消息缓存与台账维护", fontSize = 16.sp) },
        text = {
            val c = counts
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (c == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在读取清理统计…", fontSize = 13.sp)
                    }
                } else {
                    TextButton(onClick = { onPickPurge(AggMessageWarmer.FAIL_LEDGER_MAX_TRIES) }) {
                        Text("删除已定论无图的消息（失败满 3 次，${c.first} 条）", fontSize = 13.sp, textAlign = TextAlign.Start)
                    }
                    TextButton(onClick = { onPickPurge(1) }) {
                        Text("删除失败过至少一次的消息（含未定论，${c.second} 条）", fontSize = 13.sp, textAlign = TextAlign.Start)
                    }
                    TextButton(onClick = onPickCleanupExpired) {
                        Text("立即清理过期缓存（30 天保留期）", fontSize = 13.sp, textAlign = TextAlign.Start)
                    }
                    TextButton(onClick = onPickDeep) {
                        Text(
                            "按天数深度清理（消息本体+缓存+台账联动）",
                            fontSize = 13.sp,
                            textAlign = TextAlign.Start,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 内部：按目标最大边长采样解码图片（IO 线程调用，避免巨图爆内存）。 */
private fun decodeSampledBitmap(file: java.io.File, maxDim: Int): Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()
}

/** 内部：保存原图到相册（Android 10+ MediaStore）或应用图片目录（旧系统），返回提示文案。 */
private fun saveImageCopy(
    context: Context,
    source: java.io.File,
    msg: AggMessage,
    displayName: String,
): String {
    val stamp = msg.startTime.replace(":", "").replace("-", "").replace(" ", "_")
        .ifBlank { System.currentTimeMillis().toString() }
    val safe = "${displayName.ifBlank { "消息" }}_${stamp}.jpg".replace(Regex("[\\\\/:*?\"<>|]"), "_")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safe)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/聚合监控")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                DiagLog.i(MSG_TAG, "消息图片已保存到相册：Pictures/聚合监控/$safe")
                return "已保存到相册：Pictures/聚合监控/$safe"
            }
        } catch (e: Exception) {
            DiagLog.w(MSG_TAG, "保存到相册失败，回退应用图片目录：${e.message}")
        }
    }
    return try {
        val dir = java.io.File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "消息图片").apply { mkdirs() }
        val outFile = java.io.File(dir, safe)
        source.copyTo(outFile, overwrite = true)
        DiagLog.i(MSG_TAG, "消息图片已保存：${outFile.absolutePath}")
        "已保存：${outFile.absolutePath}"
    } catch (e: Exception) {
        DiagLog.w(MSG_TAG, "消息图片保存失败：${e.message}")
        "保存失败：${e.message}"
    }
}

/** 秒级时间戳格式化（本地时区 yyyy-MM-dd HH:mm:ss）。 */
private fun formatMsgEpoch(ts: Long): String =
    if (ts <= 0) "" else java.time.Instant.ofEpochSecond(ts)
        .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
