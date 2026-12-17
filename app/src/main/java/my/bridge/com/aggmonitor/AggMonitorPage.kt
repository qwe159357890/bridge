package my.bridge.com.aggmonitor

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "聚合监控"
private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)

/**
 * 「聚合监控」独立页面（主页顶部 Tab id=9，与旧「监控」页完全无关）。
 *
 * P1 功能：
 * - 平台筛选芯片（全部 + 六平台）；
 * - 设备列表按平台分组展示（卡片含封面/平台角标/在线点/设备名/型号）；
 * - 账号面板（六平台行：状态、脱敏账号、登录/退出）+ 账号密码登录弹窗；
 * - 实时直播覆盖层（AggLivePlayer，首帧自动存封面）；
 * - 消息页 P1 占位（后续平台阶段接入告警）。
 *
 * 返回键梯子：直播覆盖层 → 返回设备 Tab → 二次确认回主页（对齐旧监控页范式）。
 */
@Composable
fun AggMonitorPage(onExitToHome: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 初始化六平台状态快照（无网络）
    AggMonitorStore.init(context)

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(AggPrefs.platformFilter(context)) }
    var showAccounts by remember { mutableStateOf(false) }
    var loginPlatform by remember { mutableStateOf<AggPlatform?>(null) }
    var playingDevice by remember { mutableStateOf<AggDevice?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    // 首次进入自动登录已保存凭据的平台（各平台并发、互不阻塞）
    LaunchedEffect(Unit) {
        AggMonitorStore.startup(context)
    }

    // 返回键梯子（与旧监控页一致的「再按一次返回主页」体验）
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler {
        if (playingDevice != null) {
            playingDevice = null
            return@BackHandler
        }
        if (currentTab != 0) {
            currentTab = 0
            return@BackHandler
        }
        val now = System.currentTimeMillis()
        if (now - lastBackAt < my.bridge.com.ui.BackPressPrefs.homeWindowMs(context)) {
            onExitToHome()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回主页", Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：标题 + 刷新 + 账号
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "聚合监控",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (refreshing || AggMonitorStore.loadingPlatforms.isNotEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                IconButton(onClick = {
                    if (!refreshing) {
                        refreshing = true
                        scope.launch {
                            try {
                                AggMonitorStore.refreshAll(context)
                            } finally {
                                refreshing = false
                            }
                        }
                    }
                }) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新设备",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                IconButton(onClick = { showAccounts = true }) {
                    Icon(
                        Icons.Filled.AccountCircle,
                        contentDescription = "账号管理",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            // 平台筛选芯片（全部 + 六平台）
            val order = AggPrefs.platformOrder(context)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChipItem("全部", selected = filter.isBlank(), color = BrandBlue) {
                    filter = ""
                    AggPrefs.savePlatformFilter(context, "")
                }
                order.forEach { p ->
                    FilterChipItem(p.label, selected = filter == p.id, color = p.color) {
                        filter = p.id
                        AggPrefs.savePlatformFilter(context, p.id)
                    }
                }
            }

            // 二级 Tab：设备 / 消息
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("设备", "消息").forEachIndexed { index, title ->
                    val selected = currentTab == index
                    Column(
                        modifier = Modifier
                            .clickable { if (currentTab != index) currentTab = index }
                            .padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            title,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) BrandBlue else InactiveColor,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(3.dp)
                                .background(
                                    if (selected) BrandBlue else Color.Transparent,
                                    RoundedCornerShape(2.dp),
                                ),
                        )
                    }
                }
            }

            // 内容区
            Box(modifier = Modifier.weight(1f)) {
                when (currentTab) {
                    0 -> DeviceListContent(
                        context = context,
                        filter = filter,
                        onPlay = { dev ->
                            if (AggMonitorStore.adapter(dev.platform).supportsLive) {
                                playingDevice = dev
                            } else {
                                Toast.makeText(
                                    context,
                                    "${dev.platform.label} 实时观看将在后续阶段接入",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                    1 -> MessagesContent(context = context, filter = filter, scope = scope)
                }
            }
        }

        // 全屏直播覆盖层（盖住本页全部内容）
        val pd = playingDevice
        if (pd != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .background(Color.Black),
            ) {
                AggLivePlayer(device = pd, onClose = { playingDevice = null })
            }
        }
    }

    // 账号面板弹窗
    if (showAccounts) {
        AccountPanelDialog(
            context = context,
            onDismiss = { showAccounts = false },
            onLogin = { p ->
                showAccounts = false
                loginPlatform = p
            },
        )
    }

    // 登录弹窗
    loginPlatform?.let { p ->
        AggLoginDialog(
            context = context,
            platform = p,
            onDismiss = { loginPlatform = null },
            onSuccess = { loginPlatform = null },
        )
    }
}

/** 平台筛选芯片（自定义轻量样式，避免依赖额外组件）。 */
@Composable
private fun FilterChipItem(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(
                    if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    CircleShape,
                ),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 设备列表页：按平台分组展示设备卡片。
 *
 * - 无筛选时只展示有设备的平台分组（附总设备数/在线数）；
 * - 筛选到具体平台时，无设备/未登录/待接入显示对应引导文案；
 * - 点击设备卡片进入实时直播。
 */
@Composable
private fun DeviceListContent(
    context: Context,
    filter: String,
    onPlay: (AggDevice) -> Unit,
) {
    val order = AggPrefs.platformOrder(context)
    val devicesMap = AggMonitorStore.devices
    val snapshots = AggMonitorStore.snapshots
    val loading = AggMonitorStore.loadingPlatforms
    val coverVersion = AggMonitorStore.coverVersion
    val shown = if (filter.isBlank()) order else order.filter { it.id == filter }
    val allDevices = shown.flatMap { devicesMap[it].orEmpty() }
    val onlineCount = allDevices.count { it.online }

    Column(Modifier.fillMaxSize()) {
        if (filter.isBlank()) {
            Text(
                "共 ${allDevices.size} 台设备 · 在线 $onlineCount 台",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        if (allDevices.isEmpty() && loading.isEmpty()) {
            // 空态：区分「全部无设备」与「筛选平台无设备/未登录/待接入」
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        Icons.Filled.Videocam,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    if (filter.isNotBlank()) {
                        val p = AggPlatform.fromId(filter)
                        val snap = p?.let { snapshots[it] }
                        Text(
                            snap?.message ?: "暂无设备",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (p != null && snap != null &&
                            snap.state == AggAccountState.NONE && !AggMonitorStore.isPlaceholder(p)
                        ) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "点击右上角「账号」登录 ${p.label} 账号后拉取设备",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        Text("还没有设备", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点击右上角「账号」登录平台账号后拉取设备",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                shown.forEach { p ->
                    val list = devicesMap[p].orEmpty()
                    if (list.isEmpty()) return@forEach
                    item(key = "header_${p.id}", span = { GridItemSpan(maxLineSpan) }) {
                        PlatformHeader(
                            platform = p,
                            count = list.size,
                            snapshot = snapshots[p],
                            loading = p in loading,
                        )
                    }
                    items(items = list, key = { "${p.id}_${it.deviceId}" }) { dev ->
                        AggDeviceCard(
                            context = context,
                            device = dev,
                            coverVersion = coverVersion,
                            onClick = { onPlay(dev) },
                        )
                    }
                }
            }
        }
    }
}

/** 平台分组抬头：平台色点 + 平台名 + 设备数 + 非在线状态提示 + 加载指示。 */
@Composable
private fun PlatformHeader(
    platform: AggPlatform,
    count: Int,
    snapshot: AggAccountSnapshot?,
    loading: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(platform.color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(platform.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("$count 台", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (snapshot != null && snapshot.state != AggAccountState.ONLINE) {
            Spacer(Modifier.width(8.dp))
            Text(
                snapshot.message,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (loading) {
            Spacer(Modifier.width(8.dp))
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
        }
    }
}

/**
 * 设备卡片：封面图（本地首帧缓存）+ 平台角标 + 在线点 + 设备名/型号。
 *
 * 封面文件发生变化（coverVersion 自增）时重新解码，实现直播首帧回填。
 */
@Composable
private fun AggDeviceCard(
    context: Context,
    device: AggDevice,
    coverVersion: Int,
    onClick: () -> Unit,
) {
    val coverFile = remember(device.platform, device.deviceId) {
        AggPrefs.coverFile(context, device.platform, device.deviceId)
    }
    // 依赖 coverVersion 与文件修改时间去重触发解码
    val lastMod = remember(coverVersion, coverFile.path) {
        if (coverFile.exists()) coverFile.lastModified() else 0L
    }
    val cover by produceState<ImageBitmap?>(initialValue = null, coverFile.path, lastMod) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (coverFile.exists()) {
                    BitmapFactory.decodeFile(coverFile.absolutePath)?.asImageBitmap()
                } else {
                    null
                }
            }.getOrNull()
        }
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF10141A)),
        ) {
            val bmp = cover
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = device.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无封面", color = Color(0xFF8A919F), fontSize = 12.sp)
                }
            }
            // 左上平台角标
            Text(
                device.platform.label,
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(device.platform.color, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            // 右上在线状态点
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(8.dp)
                    .background(
                        if (device.online) Color(0xFF34C77B) else Color(0xFF9AA1AC),
                        CircleShape,
                    ),
            )
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                device.name,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (device.model.isNotBlank()) {
                Text(
                    device.model,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 消息类型筛选定义（value 为空 = 全部；other = 其余语义 tag）。 */
private val MessageTypeFilters = listOf(
    "全部" to "",
    "移动" to "motion",
    "人形" to "body",
    "声音" to "sound",
    "其他" to "other",
)

/**
 * 告警消息页：本地消息列表 + 平台/类型筛选 + 同步按钮。
 *
 * 消息按时间倒序展示（平台角标 + 类型 + 设备名 + 时间 + 缩略图），
 * 缩略图首次显示时按 URL 下载并缓存到本地；点击可查看大图与详情。
 */
@Composable
private fun MessagesContent(context: Context, filter: String, scope: CoroutineScope) {
    val allMessages = AggMonitorStore.messages
    val loading = AggMonitorStore.messagesLoading
    var typeFilter by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<AggMessage?>(null) }

    // 首次进入加载本地已缓存消息（不主动联网，联网由用户点「同步消息」触发）
    LaunchedEffect(Unit) {
        if (AggMonitorStore.messages.isEmpty()) AggMonitorStore.loadMessages(context)
    }

    val filtered = remember(allMessages, filter, typeFilter) {
        allMessages.filter { m ->
            val platformOk = filter.isBlank() || m.platform.id == filter
            val typeOk = if (typeFilter.isBlank()) {
                true
            } else if (typeFilter == "other") {
                m.tag !in setOf("motion", "body", "sound")
            } else {
                m.tag == typeFilter
            }
            platformOk && typeOk
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "共 ${filtered.size} 条",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
            TextButton(
                onClick = { scope.launch { AggMonitorStore.syncMessages(context) } },
                enabled = !loading,
            ) { Text("同步消息", fontSize = 12.sp) }
        }
        // 类型筛选芯片
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MessageTypeFilters.forEach { (label, value) ->
                FilterChipItem(label, selected = typeFilter == value, color = BrandBlue) {
                    typeFilter = value
                }
            }
        }
        if (filtered.isEmpty() && !loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "暂无告警消息\n点击「同步消息」拉取各平台告警（千里眼无告警）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = filtered, key = { "${it.platform.id}_${it.deviceId}_${it.msgId}" }) { msg ->
                    MessageCard(context, msg) { detail = msg }
                }
            }
        }
    }

    detail?.let { msg ->
        MessageDetailDialog(context, msg, onDismiss = { detail = null })
    }
}

/** 单条告警卡片：缩略图 + 平台角标 + 类型/设备名/时间。 */
@Composable
private fun MessageCard(context: Context, msg: AggMessage, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AggMessageThumb(context, msg, width = 96, height = 60)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    msg.platform.label,
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .background(msg.platform.color, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    msg.tagName.ifBlank { "告警" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                msg.nickname.ifBlank { msg.deviceId },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                msg.startTime.ifBlank { formatEpochSec(msg.startTs) },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 告警缩略图：本地缓存优先，首次按 URL 下载（信任全部证书客户端）后缓存。 */
@Composable
private fun AggMessageThumb(
    context: Context,
    msg: AggMessage,
    width: Int = 96,
    height: Int = 60,
) {
    val file = remember(msg.platform, msg.msgId) {
        AggPrefs.thumbFile(context, msg.platform, msg.msgId)
    }
    val url = msg.thumbnail
    val bmp by produceState<ImageBitmap?>(initialValue = null, file.path, url) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists() && url.isNotBlank()) {
                    val bytes = AggHttp.getBytes(
                        url,
                        mapOf("User-Agent" to "okhttp/4.9.3"),
                        AggHttp.trustAllClient,
                    )
                    if (bytes.isNotEmpty()) {
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                    }
                }
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(width = width.dp, height = height.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF10141A)),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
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

/** 告警详情弹窗：大图 + 平台/类型/设备/时间。 */
@Composable
private fun MessageDetailDialog(context: Context, msg: AggMessage, onDismiss: () -> Unit) {
    val file = remember(msg.platform, msg.msgId) {
        AggPrefs.thumbFile(context, msg.platform, msg.msgId)
    }
    val bmp by produceState<ImageBitmap?>(initialValue = null, file.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "${msg.platform.label} · ${msg.tagName.ifBlank { "告警" }}",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val b = bmp
                if (b != null) {
                    Image(
                        bitmap = b,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(Modifier.height(8.dp))
                } else if (msg.thumbnail.isNotBlank()) {
                    Text(
                        "缩略图加载失败或为加密图片",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    "设备：${msg.nickname.ifBlank { msg.deviceId }}\n时间：${msg.startTime.ifBlank { formatEpochSec(msg.startTs) }}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 秒级时间戳格式化（本地时区 yyyy-MM-dd HH:mm:ss）。 */
private fun formatEpochSec(ts: Long): String =
    if (ts <= 0) "" else java.time.Instant.ofEpochSecond(ts)
        .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

/**
 * 账号面板弹窗：六平台分行展示状态、脱敏账号、登录/退出/退出全部。
 *
 * 占位平台显示「后续阶段接入」并禁用登录；已接入平台可登录/重登/退出。
 */
@Composable
private fun AccountPanelDialog(
    context: Context,
    onDismiss: () -> Unit,
    onLogin: (AggPlatform) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val order = AggPrefs.platformOrder(context)
    val snapshots = AggMonitorStore.snapshots
    val loading = AggMonitorStore.loadingPlatforms

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("账号管理", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                order.forEach { p ->
                    val snap = snapshots[p] ?: AggAccountSnapshot(p)
                    val placeholder = AggMonitorStore.isPlaceholder(p)
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).background(p.color, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (placeholder) "待接入" else stateLabel(snap.state),
                                        fontSize = 11.sp,
                                        color = if (placeholder) InactiveColor else stateColor(snap.state),
                                    )
                                }
                                val sub = when {
                                    placeholder -> "后续阶段接入"
                                    snap.username.isNotBlank() -> "${snap.username} · ${snap.message}"
                                    else -> snap.message
                                }
                                Text(
                                    sub,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (p in loading) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else if (!placeholder) {
                                if (snap.state == AggAccountState.ONLINE || snap.username.isNotBlank()) {
                                    TextButton(
                                        onClick = { scope.launch { AggMonitorStore.logout(context, p) } },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    ) { Text("退出", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                                TextButton(
                                    onClick = { onLogin(p) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) { Text(if (snap.state == AggAccountState.ONLINE) "重登" else "登录", fontSize = 12.sp) }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = { AggMonitorStore.logoutAll(context) }) {
                Text("退出全部", color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

/** 平台状态中文名。 */
private fun stateLabel(state: AggAccountState): String = when (state) {
    AggAccountState.ONLINE -> "在线"
    AggAccountState.OFFLINE -> "已失效"
    AggAccountState.ERROR -> "异常"
    AggAccountState.NONE -> "未登录"
}

/** 平台状态配色（对齐参考项目四态色）。 */
private fun stateColor(state: AggAccountState): Color = when (state) {
    AggAccountState.ONLINE -> Color(0xFF2E9E5B)
    AggAccountState.OFFLINE -> Color(0xFFEFAA17)
    AggAccountState.ERROR -> Color(0xFFE8463A)
    AggAccountState.NONE -> InactiveColor
}

/**
 * 账号登录弹窗：账号 + 密码 + 记住密码，登录走后端 IO 并在弹窗内显示错误。
 */
@Composable
private fun AggLoginDialog(
    context: Context,
    platform: AggPlatform,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val savedCred = remember(platform) { AggPrefs.loadCred(context, platform) }
    var username by remember { mutableStateOf(savedCred["username"].orEmpty()) }
    var password by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("登录 ${platform.label}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("账号") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("记住密码", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = remember, onCheckedChange = { remember = it }, enabled = !busy)
                }
                val err = error
                if (err != null) {
                    Text(err, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (busy) return@TextButton
                    if (username.isBlank() || password.isBlank()) {
                        error = "请输入账号和密码"
                        return@TextButton
                    }
                    busy = true
                    error = null
                    scope.launch {
                        val err = AggMonitorStore.login(context, platform, username, password, remember)
                        busy = false
                        if (err == null) onSuccess() else error = err
                    }
                },
                enabled = !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text("登录")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        },
    )
}
