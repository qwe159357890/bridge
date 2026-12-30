package my.bridge.com.lockconfig

import android.content.Context

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

/** 页面背景（与指南针/尺子一致的浅暖纸色）。 */
private val LcBackground = Color(0xFFF7F3EA)

/** 卡片底色。 */
private val LcPaper = Color(0xFFFFFDF8)

/** 卡片描边色。 */
private val LcBorder = Color(0xFFE8E0D2)

/** 主要文字墨色。 */
private val LcInk = Color(0xFF23211D)

/** 次要文字灰色。 */
private val LcSecondary = Color(0xFF8B8478)

/** 品牌蓝强调色。 */
private val LcAccent = Color(0xFF1A6EE8)

/** 浅蓝底（选中态与提示横幅）。 */
private val LcAccentSoft = Color(0xFFE7EFFF)

/** 成功/运行中绿色。 */
private val LcGood = Color(0xFF2E9E6B)

/** 失败/异常红色。 */
private val LcDanger = Color(0xFFD9534F)

/** 提示/启动中橙色。 */
private val LcWarn = Color(0xFFE69138)

/** 钥匙卡片内层底色。 */
private val LcKeyCard = Color(0xFFFBF7EF)

/** 错误提示浅红底。 */
private val LcDangerSoft = Color(0xFFFDECEA)

/** 错误提示浅红描边。 */
private val LcDangerBorder = Color(0xFFF3B7B1)

// 渲染配置从服务器全屏页面
/**
 * 配置从服务器全屏页面（工具页「配置从服务器」宫格进入的全屏覆盖层）。
 *
 * 单入口页内可切换方案（门锁 / 三轮车）：方案决定字段分组与校验、存储命名空间、
 * 本地服务器 /health 服务名与文案。页面分区：方案切换、本地服务器状态卡（启停/端口/
 * 本机地址/最近拉取）、设备与同步卡（设备切换/添加、Web 地址下拉、刷新全部与最近刷新状态）、
 * 板子拉取记录卡、按方案分组展示的配置表单（含蓝牙钥匙编辑）与保存按钮。打开页面不会自动刷新 Web。
 */
@Composable
fun LockConfigPage() {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state = remember { LockConfigPageState(appContext) }
    val serverState by LockConfigServerController.state.collectAsState()
    val spec = LockConfigSchema.of(state.profile)

    var showDeviceDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showAddrDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var showClearPullDialog by remember { mutableStateOf(false) }

    // 首次进入加载本地持久化数据
    LaunchedEffect(Unit) {
        state.load()
    }

    // 页面显示期间每秒刷新一次本地拉取记录，板子拉取后自动出现新条目
    LaunchedEffect(state.currentDevice) {
        while (true) {
            state.reloadPullRecords()
            delay(1000)
        }
    }

    BackHandler {
        LockConfigUiState.close()
    }

    Column(modifier = Modifier.fillMaxSize().background(LcBackground)) {
        // 顶栏：返回 + 标题 + 副标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { LockConfigUiState.close() }) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = LcInk,
                )
            }
            Text(state.profile.displayName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk)
            Spacer(Modifier.width(8.dp))
            Text("本地配置从服务器", fontSize = 12.sp, color = LcSecondary)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            ProfileSwitchRow(
                current = state.profile,
                onSelect = { state.changeProfile(it) },
            )
            Spacer(Modifier.height(12.dp))
            ServerStatusCard(serverState, appContext, state.latestPull, state.profile)
            Spacer(Modifier.height(12.dp))
            DeviceSyncCard(
                state = state,
                scope = scope,
                onPickDevice = { showDeviceDialog = true },
                onAddDevice = { showAddDialog = true },
                onPickAddress = { showAddrDialog = true },
            )
            if (state.message.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                MessageBanner(state.message)
            }
            if (state.currentDevice.isNotEmpty() && state.currentPending) {
                Spacer(Modifier.height(10.dp))
                WarnBanner(
                    "当前设备 ${state.currentDevice} 尚未保存配置：本地服务器暂返回 404（避免默认空蓝牙钥匙误清空板端）。" +
                        "请填好蓝牙钥匙后点击「保存到本地」，或点击「刷新」从 Web 获取配置。",
                )
            }
            if (state.currentDevice.isNotEmpty()) {
                spec.emptyKeysWarning(state.draft)?.let { warn ->
                    Spacer(Modifier.height(10.dp))
                    WarnBanner(warn)
                }
            }
            Spacer(Modifier.height(12.dp))
            PullLogCard(
                state = state,
                onRefresh = { state.reloadPullRecords() },
                onClear = { showClearPullDialog = true },
            )
            Spacer(Modifier.height(12.dp))
            if (state.currentDevice.isEmpty()) {
                SectionCard {
                    Text(
                        "尚未添加设备 ID。请点击上方「添加设备」，添加后即可编辑并保存该设备的本地配置。",
                        fontSize = 13.sp,
                        color = LcSecondary,
                    )
                }
            } else {
                for ((index, groupName) in spec.groups.withIndex()) {
                    GroupCard(
                        title = groupName,
                        groupIndex = index,
                        draft = state.draft,
                        spec = spec,
                        onDraftChange = { state.draft = it },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (state.errors.isNotEmpty()) {
                    ErrorsCard(state.errors)
                    Spacer(Modifier.height(10.dp))
                }
                Button(
                    onClick = { state.saveLocal() },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LcAccent),
                ) {
                    Text("保存到本地（不自动上传 Web）", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "保存后${state.profile.boardLabel}下次上电拉取立即生效；之后点击「刷新」会用 Web 配置覆盖本地修改。",
                    fontSize = 11.sp,
                    color = LcSecondary,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDeviceDialog) {
        DeviceListDialog(
            deviceIds = state.deviceIds,
            pendingIds = state.pendingIds,
            current = state.currentDevice,
            onSelect = {
                state.selectDevice(it)
                showDeviceDialog = false
            },
            onRename = {
                showDeviceDialog = false
                renameTarget = it
            },
            onDelete = {
                showDeviceDialog = false
                deleteTarget = it
            },
            onAdd = {
                showDeviceDialog = false
                showAddDialog = true
            },
            onDismiss = { showDeviceDialog = false },
        )
    }
    if (showAddDialog) {
        DeviceInputDialog(
            title = "添加设备 ID",
            initial = "",
            confirmText = "添加",
            onDismiss = { showAddDialog = false },
            onConfirm = { input -> state.addDevice(input) },
        )
    }
    renameTarget?.let { oldId ->
        DeviceInputDialog(
            title = "重命名设备 ID",
            initial = oldId,
            confirmText = "保存",
            onDismiss = { renameTarget = null },
            onConfirm = { input ->
                val err = state.renameDevice(oldId, input)
                if (err == null) renameTarget = null
                err
            },
        )
    }
    deleteTarget?.let { id ->
        ConfirmDeleteDialog(
            deviceId = id,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                state.deleteDevice(id)
                deleteTarget = null
            },
        )
    }
    if (showAddrDialog) {
        WebAddressDialog(
            current = state.webAddress,
            onSelect = {
                state.changeWebAddress(it)
                showAddrDialog = false
            },
            onDismiss = { showAddrDialog = false },
        )
    }
    if (showClearPullDialog) {
        ConfirmClearPullDialog(
            profileName = state.profile.displayName,
            onDismiss = { showClearPullDialog = false },
            onConfirm = {
                state.clearPullRecords()
                showClearPullDialog = false
            },
        )
    }

    val mismatchMessage = state.platformMismatchMessage
    if (mismatchMessage != null) {
        AlertDialog(
            onDismissRequest = { state.dismissPlatformMismatch() },
            title = {
                Text(
                    "服务器项目不匹配",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LcInk,
                )
            },
            text = {
                Text(mismatchMessage, fontSize = 13.sp, color = LcInk)
            },
            confirmButton = {
                TextButton(onClick = { state.dismissPlatformMismatch() }) {
                    Text("知道了", color = LcAccent, fontSize = 14.sp)
                }
            },
        )
    }
}

// 通用卡片容器（浅纸底 + 圆角 + 描边）
@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LcPaper)
            .border(1.dp, LcBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        content = content,
    )
}

// 方案切换行（门锁 / 三轮车，当前方案蓝底高亮）
@Composable
private fun ProfileSwitchRow(
    current: LockConfigProfile,
    onSelect: (LockConfigProfile) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LockConfigProfile.values().forEach { p ->
            val active = p == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) LcAccent else LcPaper)
                    .border(1.dp, if (active) LcAccent else LcBorder, RoundedCornerShape(10.dp))
                    .clickable { onSelect(p) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    p.shortName,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                    color = if (active) Color.White else LcInk,
                )
            }
        }
    }
}

// 黄色警告横幅（未保存设备 / 空钥匙清空风险等显著提醒）
@Composable
private fun WarnBanner(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFFDF3E4))
            .border(1.dp, Color(0xFFF0D2A8), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(message, fontSize = 12.sp, color = Color(0xFF9A6414))
    }
}

// 本地配置从服务器状态卡（方案归属/运行状态/端口/本机地址/最近拉取/启停按钮）
@Composable
private fun ServerStatusCard(
    state: LockConfigServerState,
    appContext: Context,
    latestPull: PullRecord?,
    profile: LockConfigProfile,
) {
    val active = state.status == LockConfigServerStatus.RUNNING || state.status == LockConfigServerStatus.STARTING
    val servingSame = active && state.profile == profile
    val servingOther = active && state.profile != profile
    val statusText = when {
        servingSame -> if (state.status == LockConfigServerStatus.RUNNING) "本方案运行中 · 端口 ${state.port}" else "本方案启动中…"
        servingOther -> "本方案未运行（端口被${state.profile.shortName}占用）"
        state.status == LockConfigServerStatus.STOPPING -> "停止中…"
        state.status == LockConfigServerStatus.ERROR -> "异常"
        else -> "未运行"
    }
    val statusColor = when {
        servingSame -> if (state.status == LockConfigServerStatus.RUNNING) LcGood else LcWarn
        servingOther -> LcWarn
        state.status == LockConfigServerStatus.STOPPING -> LcWarn
        state.status == LockConfigServerStatus.ERROR -> LcDanger
        else -> LcSecondary
    }
    val servingText = when {
        servingSame && state.status == LockConfigServerStatus.RUNNING ->
            "当前对外服务：${profile.displayName}（/health=${profile.serviceName}）"
        servingSame -> "正在启动：${profile.displayName}…"
        servingOther ->
            "当前对外服务：${state.profile.displayName}（端口 15167 被占用）；本页 ${profile.displayName} 未对外服务"
        state.status == LockConfigServerStatus.STOPPING ->
            "正在停止：${state.profile.displayName}…"
        else -> "当前对外服务：无（未启动）"
    }
    val servingColor = when {
        servingSame && state.status == LockConfigServerStatus.RUNNING -> LcGood
        servingOther || state.status == LockConfigServerStatus.STOPPING -> LcWarn
        servingSame -> LcAccent
        else -> LcSecondary
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("本地配置从服务器", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LcInk)
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(statusColor.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(statusText, fontSize = 11.sp, color = statusColor, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            servingText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = servingColor,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "监听 0.0.0.0:${LockConfigSchema.LOCAL_SERVER_PORT}；本页方案：${profile.displayName}（/health=${profile.serviceName}）；" +
                "${profile.boardLabel}连上本机热点（OnePlus9Pro）后，访问 热点网关 IP:15167 即可拉取当前设备配置。",
            fontSize = 12.sp,
            color = LcSecondary,
        )
        if (active && state.addresses.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "本机无线/热点地址：${state.addresses.joinToString("、")}",
                fontSize = 12.sp,
                color = LcInk,
            )
        }
        if (state.status == LockConfigServerStatus.ERROR) {
            Spacer(Modifier.height(4.dp))
            Text(state.message, fontSize = 12.sp, color = LcDanger)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (latestPull == null) {
                "最近拉取（${profile.shortName}）：暂无"
            } else {
                "最近拉取（${profile.shortName}）：${latestPull.time} / ${latestPull.boardIp.ifEmpty { "-" }} / ${latestPull.status}"
            },
            fontSize = 12.sp,
            color = if (latestPull == null) LcSecondary else LcInk,
        )
        Spacer(Modifier.height(10.dp))
        when {
            state.status == LockConfigServerStatus.STOPPING -> {
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("正在停止…", color = LcSecondary, fontSize = 14.sp)
                }
            }
            servingSame -> {
                OutlinedButton(
                    onClick = { LockConfigServerController.stop(appContext) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("停止${profile.shortName}本地服务", color = LcDanger, fontSize = 14.sp)
                }
            }
            servingOther -> {
                Button(
                    onClick = { LockConfigServerController.start(appContext) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LcAccent),
                ) {
                    Text(
                        "切换为${profile.shortName}并启动（先停止${state.profile.shortName}）",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { LockConfigServerController.stop(appContext) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("仅停止${state.profile.shortName}服务", color = LcDanger, fontSize = 14.sp)
                }
            }
            else -> {
                Button(
                    onClick = { LockConfigServerController.start(appContext) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LcAccent),
                ) {
                    Text("启动${profile.shortName}本地服务", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "开启后以常驻前台服务运行（通知栏可随时停止），离开本页或息屏仍继续响应板子拉取；" +
                "端口 15167 同一时刻只服务一个方案，切换方案会热重启本地服务。",
            fontSize = 11.sp,
            color = LcSecondary,
        )
    }
}

// 设备与同步卡（设备切换/添加、Web 地址下拉、手动刷新与最近刷新状态）
@Composable
private fun DeviceSyncCard(
    state: LockConfigPageState,
    scope: CoroutineScope,
    onPickDevice: () -> Unit,
    onAddDevice: () -> Unit,
    onPickAddress: () -> Unit,
) {
    val deviceLabel = when {
        state.currentDevice.isEmpty() -> "未选择设备（点击选择/添加）"
        state.currentPending -> "${state.currentDevice}（未保存）"
        else -> state.currentDevice
    }
    val deviceColor = when {
        state.currentDevice.isEmpty() -> LcSecondary
        state.currentPending -> LcWarn
        else -> LcInk
    }
    SectionCard {
        Text("设备与同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LcInk)
        Spacer(Modifier.height(10.dp))
        Text("当前设备 ID", fontSize = 11.sp, color = LcSecondary)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .border(1.dp, LcBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onPickDevice)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        deviceLabel,
                        fontSize = 14.sp,
                        color = deviceColor,
                        modifier = Modifier.weight(1f),
                    )
                    Text("▼", fontSize = 9.sp, color = LcSecondary)
                }
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onAddDevice,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("添加设备", color = LcAccent, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Web 同步地址（仅刷新时使用）", fontSize = 11.sp, color = LcSecondary)
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, LcBorder, RoundedCornerShape(10.dp))
                .clickable(onClick = onPickAddress)
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.webAddress, fontSize = 14.sp, color = LcInk, modifier = Modifier.weight(1f))
                Text("▼", fontSize = 9.sp, color = LcSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        val canRefresh = !state.refreshing
        Button(
            onClick = { state.refresh(scope) },
            modifier = Modifier.fillMaxWidth().height(44.dp),
            enabled = canRefresh,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = LcAccent,
                disabledContainerColor = Color(0xFFC9D6EA),
                disabledContentColor = Color.White,
            ),
        ) {
            if (state.refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在刷新全部设备…", color = Color.White, fontSize = 14.sp)
            } else {
                Text("刷新全部设备（从 Web 主服务器拉取）", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "仅手动刷新，不自动轮询；先读取 Web 设备列表（自动发现新设备），再逐个拉取并整份覆盖本地配置（空对象 {} 表示全部恢复出厂默认）；设备列表接口不可用时改为仅刷新本地已保存设备。",
            fontSize = 11.sp,
            color = LcSecondary,
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = LcBorder)
        Spacer(Modifier.height(8.dp))
        Text("最近刷新状态", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = LcInk)
        Spacer(Modifier.height(4.dp))
        Text(
            "上次刷新：${state.refreshStatus.time.ifEmpty { "暂无" }}",
            fontSize = 12.sp,
            color = LcSecondary,
        )
        val resultColor = when {
            state.refreshStatus.time.isEmpty() -> LcSecondary
            state.refreshStatus.ok -> LcGood
            else -> LcDanger
        }
        Text(
            "刷新结果：${state.refreshStatus.message.ifEmpty { "暂无" }}",
            fontSize = 12.sp,
            color = resultColor,
        )
        val sourceText = buildString {
            append(state.refreshStatus.address.ifEmpty { "-" })
            if (state.refreshStatus.deviceId.isNotEmpty()) {
                append(" · 设备 ")
                append(state.refreshStatus.deviceId)
            }
        }
        Text("来源地址：$sourceText", fontSize = 12.sp, color = LcSecondary)
    }
}

// 提示消息横幅（按关键字区分成功蓝与失败红）
@Composable
private fun MessageBanner(message: String) {
    val isBad = message.contains("失败") || message.contains("不合法") ||
        message.contains("已存在") || message.contains("未配置") || message.contains("请先")
    val bg = if (isBad) LcDangerSoft else LcAccentSoft
    val border = if (isBad) LcDangerBorder else Color(0xFFC9DAF5)
    val fg = if (isBad) LcDanger else LcAccent
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(message, fontSize = 12.sp, color = fg)
    }
}

// 板子拉取记录卡（当前设备最近记录、刷新记录与清空本地记录）
@Composable
private fun PullLogCard(
    state: LockConfigPageState,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    val hasAny = state.pullRecords.isNotEmpty() || state.latestPull != null
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("板子拉取记录（${state.profile.shortName}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LcInk)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh) {
                Text("刷新记录", fontSize = 12.sp, color = LcAccent)
            }
            TextButton(onClick = onClear, enabled = hasAny) {
                Text("清空", fontSize = 12.sp, color = if (hasAny) LcDanger else LcSecondary)
            }
        }
        Text(
            if (state.currentDevice.isEmpty()) {
                "请先选择设备查看其板子拉取记录（仅手机本地保存，每设备最多 100 条、总上限 500 条）"
            } else {
                "当前设备：${state.currentDevice} · 共 ${state.pullRecords.size} 条（仅手机本地保存，每设备最多 100 条、总上限 500 条）"
            },
            fontSize = 11.sp,
            color = LcSecondary,
        )
        if (state.currentDevice.isNotEmpty()) {
            val records = state.pullRecords
            if (records.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "暂无拉取记录：${state.profile.boardLabel}上电连上本机热点并请求配置后会显示在这里",
                    fontSize = 12.sp,
                    color = LcSecondary,
                )
            } else {
                Spacer(Modifier.height(4.dp))
                val shown = records.take(30)
                shown.forEachIndexed { i, rec ->
                    if (i > 0) HorizontalDivider(color = LcBorder)
                    PullRecordRow(rec)
                }
                if (records.size > shown.size) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "仅显示最近 30 条，其余 ${records.size - shown.size} 条已保存在本地",
                        fontSize = 11.sp,
                        color = LcSecondary,
                    )
                }
            }
        }
    }
}

// 单条板子拉取记录（时间 + 状态码，第二行板子 IP + 覆盖项数）
@Composable
private fun PullRecordRow(record: PullRecord) {
    val statusLabel = when (record.status) {
        200 -> "200 找到设备"
        404 -> "404 未配置"
        400 -> "400 参数非法"
        else -> "${record.status} 异常"
    }
    val statusColor = when (record.status) {
        200 -> LcGood
        404 -> LcWarn
        400 -> LcDanger
        else -> LcSecondary
    }
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                record.time.ifEmpty { "-" },
                fontSize = 12.sp,
                color = LcInk,
                modifier = Modifier.weight(1f),
            )
            Text(statusLabel, fontSize = 11.sp, color = statusColor, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "板子 IP：${record.boardIp.ifEmpty { "-" }}",
                fontSize = 11.sp,
                color = LcSecondary,
                modifier = Modifier.weight(1f),
            )
            Text("覆盖项 ${record.overrideCount} 项", fontSize = 11.sp, color = LcSecondary)
        }
    }
}

// 清空本地板子拉取记录确认弹窗
@Composable
private fun ConfirmClearPullDialog(
    profileName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("清空本地拉取记录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk) },
        text = {
            Text(
                "确定清空「${profileName}」方案全部设备的本地板子拉取记录吗？仅清空手机本地记录，不影响 Web 主服务器历史。",
                fontSize = 13.sp,
                color = LcSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("清空", color = LcDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = LcSecondary)
            }
        },
    )
}

// 校验错误卡片（列出全部中文错误）
@Composable
private fun ErrorsCard(errors: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LcDangerSoft)
            .border(1.dp, LcDangerBorder, RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Text("校验未通过（未保存）", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LcDanger)
        Spacer(Modifier.height(4.dp))
        errors.forEach { err ->
            Text("• $err", fontSize = 12.sp, color = LcDanger)
        }
    }
}

// 单个配置分组卡片（按方案字段描述渲染输入框/枚举/开关/时间/蓝牙钥匙编辑器）
@Composable
private fun GroupCard(
    title: String,
    groupIndex: Int,
    draft: LockConfigDraft,
    spec: LockConfigSpec,
    onDraftChange: (LockConfigDraft) -> Unit,
) {
    // 重要参数（如蓝牙门锁电机通电时长）先锁定展示，点击弹警告并确认后才允许编辑；取消保持原值
    var unlockedCritical by remember(spec.profile) { mutableStateOf(setOf<String>()) }
    var pendingCritical by remember { mutableStateOf<String?>(null) }
    SectionCard {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LcInk)
        Spacer(Modifier.height(10.dp))
        val fields = spec.fields.filter { it.group == groupIndex }
        fields.forEachIndexed { i, field ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            when (field.kind) {
                LockFieldKind.PASSWORD -> ConfigTextField(
                    spec = field,
                    value = draft.text(field.key),
                    digitKeyboard = true,
                    onChange = { onDraftChange(draft.withText(field.key, it)) },
                )
                LockFieldKind.INT -> {
                    val warning = spec.criticalFieldWarnings[field.key]
                    if (warning != null && field.key !in unlockedCritical) {
                        CriticalFieldLockedField(
                            spec = field,
                            value = draft.text(field.key),
                            onClick = { pendingCritical = field.key },
                        )
                    } else {
                        ConfigTextField(
                            spec = field,
                            value = draft.text(field.key),
                            digitKeyboard = !field.allowNegative,
                            onChange = { onDraftChange(draft.withText(field.key, it)) },
                        )
                    }
                }
                LockFieldKind.TIME -> ConfigTextField(
                    spec = field,
                    value = draft.text(field.key),
                    digitKeyboard = false,
                    onChange = { onDraftChange(draft.withText(field.key, it)) },
                )
                LockFieldKind.ENUM -> ConfigEnumRow(
                    spec = field,
                    selected = draft.text(field.key),
                    onSelect = { onDraftChange(draft.withText(field.key, it)) },
                )
                LockFieldKind.BOOL -> ConfigSwitchRow(
                    spec = field,
                    checked = draft.bool(field.key),
                    onChange = { onDraftChange(draft.withBool(field.key, it)) },
                )
                LockFieldKind.KEYS -> KeysEditor(
                    keys = draft.keys,
                    spec = spec,
                    globalRssiOnText = draft.text("rssi_on"),
                    globalRssiOffText = draft.text("rssi_off"),
                    onChange = { onDraftChange(draft.withKeys(it)) },
                )
            }
        }
    }
    val criticalKey = pendingCritical
    if (criticalKey != null) {
        AlertDialog(
            onDismissRequest = { pendingCritical = null },
            title = {
                Text(
                    "重要参数警告",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LcDanger,
                )
            },
            text = {
                Text(spec.criticalFieldWarnings[criticalKey] ?: "", fontSize = 13.sp, color = LcInk)
            },
            confirmButton = {
                TextButton(onClick = {
                    unlockedCritical = unlockedCritical + criticalKey
                    pendingCritical = null
                }) {
                    Text("确认并允许调整", color = LcAccent, fontSize = 14.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCritical = null }) {
                    Text("取消（保持原值）", color = LcSecondary, fontSize = 14.sp)
                }
            },
        )
    }
}

// 重要参数锁定展示行（点击弹出警告，确认后才切换为可编辑输入框；取消不改动草稿保持原值）
@Composable
private fun CriticalFieldLockedField(
    spec: LockFieldSpec,
    value: String,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text("${spec.label}（${spec.key}）", fontSize = 13.sp, color = LcInk)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, LcBorder, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, fontSize = 14.sp, color = LcInk, modifier = Modifier.weight(1f))
            Text("点击修改（需确认）", fontSize = 11.sp, color = LcAccent)
        }
        Spacer(Modifier.height(4.dp))
        Text(spec.hint, fontSize = 11.sp, color = LcSecondary)
    }
}

// 枚举选项行（如扫描灵敏度 快/中/慢，选中项蓝底白字）
@Composable
private fun ConfigEnumRow(
    spec: LockFieldSpec,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text("${spec.label}（${spec.key}）", fontSize = 13.sp, color = LcInk)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            spec.options.forEach { option ->
                val active = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) LcAccent else Color.White)
                        .border(1.dp, if (active) LcAccent else LcBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelect(option) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        color = if (active) Color.White else LcInk,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(spec.hint, fontSize = 11.sp, color = LcSecondary)
    }
}

// 配置文本输入框（标签带中文字段名与字段键，下方附范围提示）
@Composable
private fun ConfigTextField(
    spec: LockFieldSpec,
    value: String,
    digitKeyboard: Boolean,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("${spec.label}（${spec.key}）", fontSize = 13.sp) },
        supportingText = { Text(spec.hint, fontSize = 11.sp, color = LcSecondary) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 14.sp, color = LcInk),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (digitKeyboard) KeyboardType.Number else KeyboardType.Text,
        ),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = LcAccent,
            unfocusedBorderColor = LcBorder,
            focusedLabelColor = LcAccent,
            unfocusedLabelColor = LcSecondary,
            cursorColor = LcAccent,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
        ),
    )
}

// 配置布尔开关行（左侧中文标签与说明，右侧开关）
@Composable
private fun ConfigSwitchRow(
    spec: LockFieldSpec,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${spec.label}（${spec.key}）", fontSize = 13.sp, color = LcInk)
            Text(spec.hint, fontSize = 11.sp, color = LcSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LcAccent,
            ),
        )
    }
}

// 蓝牙钥匙编辑器（方案启用独立管理窗口时显示摘要 + 管理按钮；否则保留内联卡片编辑器）
@Composable
private fun KeysEditor(
    keys: List<BleKeyDraft>,
    spec: LockConfigSpec,
    globalRssiOnText: String,
    globalRssiOffText: String,
    onChange: (List<BleKeyDraft>) -> Unit,
) {
    if (spec.useKeyManagerDialog) {
        KeyManagerEditorBlock(
            keys = keys,
            spec = spec,
            globalRssiOnText = globalRssiOnText,
            globalRssiOffText = globalRssiOffText,
            onChange = onChange,
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        val maxKeys = spec.maxKeys
        val canAdd = keys.size < maxKeys
        OutlinedButton(
            onClick = { onChange(keys + BleKeyDraft()) },
            enabled = canAdd,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "＋ 添加蓝牙钥匙（${keys.size}/$maxKeys）",
                color = if (canAdd) LcAccent else LcSecondary,
                fontSize = 13.sp,
            )
        }
        if (keys.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
        }
        keys.forEachIndexed { idx, key ->
            KeyEditorCard(
                index = idx,
                key = key,
                namePlaceholder = spec.keyNamePlaceholder,
                uuidPlaceholder = spec.keyUuidPlaceholder,
                onChange = { updated ->
                    val list = keys.toMutableList()
                    list[idx] = updated
                    onChange(list)
                },
                onRemove = {
                    val list = keys.toMutableList()
                    list.removeAt(idx)
                    onChange(list)
                },
            )
            if (idx < keys.lastIndex) {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// 蓝牙钥匙摘要区（展示当前钥匙列表 + 按钮打开独立「管理蓝牙钥匙（增删改查）」窗口）
@Composable
private fun KeyManagerEditorBlock(
    keys: List<BleKeyDraft>,
    spec: LockConfigSpec,
    globalRssiOnText: String,
    globalRssiOffText: String,
    onChange: (List<BleKeyDraft>) -> Unit,
) {
    var showManager by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "已配置 ${keys.size}/${spec.maxKeys} 把蓝牙钥匙",
                fontSize = 13.sp,
                color = LcInk,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = { showManager = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("管理蓝牙钥匙（增删改查）", color = LcAccent, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        if (keys.isEmpty()) {
            Text(
                "暂无蓝牙钥匙：每把至少填写 MAC 或 UUID，名称仅作显示用途",
                fontSize = 12.sp,
                color = LcSecondary,
            )
        } else {
            keys.forEachIndexed { idx, k ->
                val displayName = k.name.trim().ifEmpty { "（未命名）" }
                Spacer(Modifier.height(4.dp))
                Text("${idx + 1}. $displayName", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = LcInk)
                Text(
                    buildString {
                        append("MAC：${k.mac.trim().ifEmpty { "-" }}")
                        append(" · UUID：${k.uuid.trim().ifEmpty { "-" }}")
                        val on = k.rssiOn.trim()
                        val off = k.rssiOff.trim()
                        if (on.isNotEmpty() || off.isNotEmpty()) {
                            append(" · rssi_on：${on.ifEmpty { "-" }} / rssi_off：${off.ifEmpty { "-" }}")
                        }
                    },
                    fontSize = 11.sp,
                    color = LcSecondary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "格式化：MAC 可只填 12 位十六进制（可任意穿插冒号/空格），保存时自动去冒号、转大写并每两位加冒号；" +
                "UUID 自动去空白/去连字符/转小写；修改后需点「应用到表单」再点下方「保存到本地」生效。",
            fontSize = 11.sp,
            color = LcSecondary,
        )
    }
    if (showManager) {
        KeyManagerDialog(
            keys = keys,
            spec = spec,
            globalRssiOnText = globalRssiOnText,
            globalRssiOffText = globalRssiOffText,
            onApply = { updated ->
                onChange(updated)
                showManager = false
            },
            onDismiss = { showManager = false },
        )
    }
}

// 蓝牙钥匙独立管理窗口（对齐 espS3 新版 Web 后台的增删改查弹窗；校验规则按当前方案）
@Composable
private fun KeyManagerDialog(
    keys: List<BleKeyDraft>,
    spec: LockConfigSpec,
    globalRssiOnText: String,
    globalRssiOffText: String,
    onApply: (List<BleKeyDraft>) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxKeys = spec.maxKeys
    val modalList = remember { mutableStateListOf<BleKeyDraft>().apply { addAll(keys) } }
    var editIndex by remember { mutableStateOf(-1) }
    var name by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var uuid by remember { mutableStateOf("") }
    var rssiOn by remember { mutableStateOf("") }
    var rssiOff by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var msgErr by remember { mutableStateOf(false) }

    val showMessage: (String, Boolean) -> Unit = { text, err ->
        msg = text
        msgErr = err
    }
    val resetFields: () -> Unit = {
        editIndex = -1
        name = ""
        mac = ""
        uuid = ""
        rssiOn = ""
        rssiOff = ""
    }
    val resetForm: () -> Unit = {
        resetFields()
        showMessage("", false)
    }
    val loadRow: (Int) -> Unit = { index ->
        if (index in modalList.indices) {
            val k = modalList[index]
            editIndex = index
            name = k.name
            mac = k.mac
            uuid = k.uuid
            rssiOn = k.rssiOn
            rssiOff = k.rssiOff
            showMessage("", false)
        }
    }
    val deleteRow: (Int) -> Unit = { index ->
        if (index in modalList.indices) {
            if (modalList.size <= spec.minKeys) {
                showMessage("蓝牙钥匙至少保留 ${spec.minKeys} 把（防止清空后无法蓝牙开锁）", true)
            } else {
                val removed = modalList.removeAt(index)
                if (editIndex == index) {
                    resetForm()
                } else if (editIndex > index) {
                    editIndex -= 1
                }
                val label = removed.name.trim().ifEmpty { "第 ${index + 1} 把" }
                showMessage("已从列表移除「$label」；点击「应用到表单」后生效。", false)
            }
        }
    }
    val saveForm: () -> Unit = {
        val input = BleKeyDraft(
            name = name,
            mac = mac,
            uuid = uuid,
            rssiOn = rssiOn,
            rssiOff = rssiOff,
        )
        val (normalized, error) = spec.validateKeyInput(
            input = input,
            list = modalList.toList(),
            editIndex = editIndex,
            globalRssiOn = globalRssiOnText.trim().toIntOrNull(),
            globalRssiOff = globalRssiOffText.trim().toIntOrNull(),
        )
        if (error != null || normalized == null) {
            showMessage(error ?: "蓝牙钥匙校验失败", true)
        } else if (editIndex in modalList.indices) {
            modalList[editIndex] = normalized
            val updatedIndex = editIndex + 1
            resetFields()
            showMessage("已更新第 $updatedIndex 把钥匙；点击「应用到表单」后仍需点击「保存到本地」生效。", false)
        } else if (modalList.size >= maxKeys) {
            showMessage("蓝牙钥匙最多 $maxKeys 把（当前 ${modalList.size} 把）", true)
        } else {
            modalList.add(normalized)
            resetFields()
            showMessage("已添加到列表（共 ${modalList.size} 把）；点击「应用到表单」后仍需点击「保存到本地」生效。", false)
        }
    }
    val autoUuid: () -> Unit = {
        val prefix = spec.keyUuidAutoPrefix
        if (prefix != null) {
            var max = 0
            for (k in modalList) {
                val u = k.uuid.trim().lowercase()
                if (u.length == 32 && u.startsWith(prefix)) {
                    val suffix = u.substring(30)
                    if (suffix.length == 2 && suffix.all { it.isDigit() }) {
                        val n = suffix.toInt()
                        if (n > max) max = n
                    }
                }
            }
            val next = max + 1
            if (next > 99) {
                showMessage("现有 UUID 后缀已达 99，无法自动生成", true)
            } else {
                val suffix = next.toString().padStart(2, '0')
                val generated = prefix + suffix
                uuid = generated
                showMessage("已填入下一个 UUID（后缀 $suffix）：$generated", false)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "管理蓝牙钥匙（${modalList.size} / $maxKeys 把）",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = LcInk,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("列表（点击「编辑」载入下方表单修改）", fontSize = 12.sp, color = LcSecondary)
                Spacer(Modifier.height(4.dp))
                if (modalList.isEmpty()) {
                    Text("暂无蓝牙钥匙，请在下方填写并添加到列表", fontSize = 12.sp, color = LcSecondary)
                }
                modalList.forEachIndexed { i, k ->
                    if (i > 0) HorizontalDivider(color = LcBorder)
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "#${i + 1} ${k.name.trim().ifEmpty { "（未命名）" }}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = LcInk,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { loadRow(i) }) {
                                Text("编辑", fontSize = 12.sp, color = LcAccent)
                            }
                            TextButton(onClick = { deleteRow(i) }) {
                                Text("删除", fontSize = 12.sp, color = LcDanger)
                            }
                        }
                        Text("MAC：${k.mac.ifEmpty { "-" }}", fontSize = 11.sp, color = LcSecondary)
                        Text("UUID：${k.uuid.ifEmpty { "-" }}", fontSize = 11.sp, color = LcSecondary)
                        Text(
                            "rssi_on：${k.rssiOn.ifEmpty { "-" }} / rssi_off：${k.rssiOff.ifEmpty { "-" }}",
                            fontSize = 11.sp,
                            color = LcSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = LcBorder)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (editIndex >= 0) "编辑第 ${editIndex + 1} 把蓝牙钥匙" else "添加蓝牙钥匙",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LcInk,
                )
                Spacer(Modifier.height(6.dp))
                KeyTextField(
                    label = if (spec.profile == LockConfigProfile.DOOR) "名称（可选）" else "名称（必填）",
                    placeholder = spec.keyNamePlaceholder,
                    value = name,
                    onChange = { name = it },
                )
                Spacer(Modifier.height(6.dp))
                KeyTextField(
                    label = "MAC（可选）",
                    placeholder = "AA:BB:CC:DD:EE:FF / aabbccddeeff",
                    value = mac,
                    onChange = { mac = it },
                )
                Spacer(Modifier.height(6.dp))
                KeyTextField(
                    label = "UUID（可选）",
                    placeholder = spec.keyUuidPlaceholder,
                    value = uuid,
                    onChange = { uuid = it },
                )
                if (spec.keyUuidAutoPrefix != null) {
                    TextButton(
                        onClick = autoUuid,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    ) {
                        Text("自动下一UUID", fontSize = 12.sp, color = LcAccent)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        KeyTextField(
                            label = "rssi_on（可选）",
                            placeholder = "留空用全局",
                            value = rssiOn,
                            onChange = { rssiOn = it },
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        KeyTextField(
                            label = "rssi_off（可选）",
                            placeholder = "留空用全局",
                            value = rssiOff,
                            onChange = { rssiOff = it },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(spec.keyManagerRuleSummary, fontSize = 11.sp, color = LcSecondary)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = resetForm,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("清空表单", fontSize = 12.sp, color = LcSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = saveForm,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = LcAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            if (editIndex >= 0) "保存修改" else "添加到列表",
                            fontSize = 13.sp,
                            color = Color.White,
                        )
                    }
                }
                if (msg.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(msg, fontSize = 12.sp, color = if (msgErr) LcDanger else LcGood)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "此处修改先作用于当前管理列表，仍需点击「应用到表单」并保存到本地才会提交。",
                    fontSize = 11.sp,
                    color = LcSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(modalList.toList()) }) {
                Text("应用到表单", color = LcAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = LcSecondary)
            }
        },
    )
}

// 单把蓝牙钥匙编辑卡片（名称/MAC/UUID/独立阈值与删除按钮，占位提示按方案变化）
@Composable
private fun KeyEditorCard(
    index: Int,
    key: BleKeyDraft,
    namePlaceholder: String,
    uuidPlaceholder: String,
    onChange: (BleKeyDraft) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LcKeyCard)
            .border(1.dp, LcBorder, RoundedCornerShape(12.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "第 ${index + 1} 把钥匙",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = LcInk,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRemove) {
                Text("删除", color = LcDanger, fontSize = 12.sp)
            }
        }
        KeyTextField(
            label = "名称（name）",
            placeholder = namePlaceholder,
            value = key.name,
            onChange = { onChange(key.copy(name = it)) },
        )
        Spacer(Modifier.height(6.dp))
        KeyTextField(
            label = "MAC（mac）",
            placeholder = "AA:BB:CC:DD:EE:FF",
            value = key.mac,
            onChange = { onChange(key.copy(mac = it)) },
        )
        Spacer(Modifier.height(6.dp))
        KeyTextField(
            label = "UUID（uuid）",
            placeholder = uuidPlaceholder,
            value = key.uuid,
            onChange = { onChange(key.copy(uuid = it)) },
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                KeyTextField(
                    label = "独立 rssi_on",
                    placeholder = "留空用全局",
                    value = key.rssiOn,
                    onChange = { onChange(key.copy(rssiOn = it)) },
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                KeyTextField(
                    label = "独立 rssi_off",
                    placeholder = "留空用全局",
                    value = key.rssiOff,
                    onChange = { onChange(key.copy(rssiOff = it)) },
                )
            }
        }
    }
}

// 钥匙紧凑文本输入框（仅占位提示，无辅助说明，节省纵向空间）
@Composable
private fun KeyTextField(
    label: String,
    placeholder: String,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, fontSize = 12.sp, color = LcSecondary.copy(alpha = 0.7f)) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 13.sp, color = LcInk),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = LcAccent,
            unfocusedBorderColor = LcBorder,
            focusedLabelColor = LcAccent,
            unfocusedLabelColor = LcSecondary,
            cursorColor = LcAccent,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
        ),
    )
}

// 设备选择弹窗（列出本地设备，支持切换/重命名/删除/添加）
@Composable
private fun DeviceListDialog(
    deviceIds: List<String>,
    pendingIds: List<String>,
    current: String,
    onSelect: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择设备", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (deviceIds.isEmpty()) {
                    Text("尚未添加设备 ID", fontSize = 13.sp, color = LcSecondary)
                }
                deviceIds.forEach { id ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (id == current) LcAccentSoft else Color.Transparent)
                            .padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val isPending = pendingIds.contains(id)
                        val displayName = when {
                            id == current && isPending -> "${id}（未保存）  ✓"
                            id == current -> "$id  ✓"
                            isPending -> "${id}（未保存）"
                            else -> id
                        }
                        Text(
                            text = displayName,
                            fontSize = 14.sp,
                            color = if (isPending) LcWarn else LcInk,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelect(id) }
                                .padding(vertical = 10.dp),
                        )
                        TextButton(onClick = { onRename(id) }) {
                            Text("重命名", fontSize = 12.sp, color = LcAccent)
                        }
                        TextButton(onClick = { onDelete(id) }) {
                            Text("删除", fontSize = 12.sp, color = LcDanger)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAdd) {
                Text("添加设备", color = LcAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = LcSecondary)
            }
        },
    )
}

// 设备 ID 输入弹窗（添加与重命名共用，校验失败在弹窗内联提示）
@Composable
private fun DeviceInputDialog(
    title: String,
    initial: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> String?,
) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk) },
        text = {
            Column {
                Text(
                    "设备 ID 为 1~32 位字母/数字/下划线/短横线（与 Web 后台和板子 DEVICE_ID 一致）。",
                    fontSize = 12.sp,
                    color = LcSecondary,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    singleLine = true,
                    label = { Text("设备 ID", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LcAccent,
                        unfocusedBorderColor = LcBorder,
                        cursorColor = LcAccent,
                    ),
                )
                error?.let { err ->
                    Spacer(Modifier.height(4.dp))
                    Text(err, fontSize = 12.sp, color = LcDanger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = onConfirm(text)
                if (err == null) {
                    onDismiss()
                } else {
                    error = err
                }
            }) {
                Text(confirmText, color = LcAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = LcSecondary)
            }
        },
    )
}

// 删除本地设备确认弹窗
@Composable
private fun ConfirmDeleteDialog(
    deviceId: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除本地设备", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk) },
        text = {
            Text(
                "确定删除本地设备 $deviceId 吗？仅删除手机本地记录，不影响 Web 主服务器与板子。",
                fontSize = 13.sp,
                color = LcSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = LcDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = LcSecondary)
            }
        },
    )
}

// Web 同步地址下拉弹窗（固定三项，选中项打 ✓ 高亮）
@Composable
private fun WebAddressDialog(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Web 同步地址", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LcInk) },
        text = {
            Column {
                Text(
                    "仅影响点击「刷新」时请求的 Web 地址，不影响本地服务器为板子提供的服务。",
                    fontSize = 12.sp,
                    color = LcSecondary,
                )
                Spacer(Modifier.height(8.dp))
                LockConfigSchema.WEB_ADDRESSES.forEach { addr ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (addr == current) LcAccentSoft else Color.Transparent)
                            .clickable { onSelect(addr) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(addr, fontSize = 14.sp, color = LcInk)
                            if (addr == LockConfigSchema.WEB_ADDRESSES.first()) {
                                Text("默认地址", fontSize = 11.sp, color = LcSecondary)
                            }
                        }
                        if (addr == current) {
                            Text("✓", fontSize = 15.sp, color = LcAccent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = LcSecondary)
            }
        },
    )
}