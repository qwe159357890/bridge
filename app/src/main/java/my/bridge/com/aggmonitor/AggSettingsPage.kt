package my.bridge.com.aggmonitor

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import my.bridge.com.core.common.DiagLog

private const val SETTINGS_TAG = "聚合监控"
private const val DEFAULT_THROTTLE_SEC = 60
private const val MIN_THROTTLE_SEC = 10
private const val MAX_THROTTLE_SEC = 600
private const val THROTTLE_STEP = 10

/**
 * 聚合监控设置页（移植参考 Python 客户端 settings_page.py）：
 * - 封面：自动截取在线设备封面开关（默认关）；
 * - 设备在线状态刷新：节流时长设置（默认 60 秒，范围 10~600 秒）；
 * - 音频增强：当前降噪档位入口（打开既有音频增强弹窗）；
 * - 平台排序：上移/下移六平台显示顺序，立即持久化并同步筛选芯片/设备分组/账号面板。
 */
@Composable
fun AggSettingsPage(context: Context, onBack: () -> Unit) {
    var autoCover by remember { mutableStateOf(AggPrefs.autoCover(context)) }
    var order by remember { mutableStateOf(AggPrefs.platformOrder(context)) }
    var throttleSec by remember { mutableIntStateOf(AggPrefs.refreshThrottleSec(context)) }
    var audioLevel by remember { mutableIntStateOf(AggPrefs.audioEnhanceLevel(context)) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var shotDirUri by remember { mutableStateOf(AggPrefs.shotDirUri(context)) }
    var recordDirUri by remember { mutableStateOf(AggPrefs.recordDirUri(context)) }
    val scope = rememberCoroutineScope()
    var refreshingNow by remember { mutableStateOf(false) }

    // 系统目录选择器：截图存放目录（SAF 授权并持久化）
    val shotPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (MediaStorage.persistDirPermission(context, uri)) {
                val s = uri.toString()
                AggPrefs.saveShotDirUri(context, s)
                shotDirUri = s
                Toast.makeText(context, "截图存放目录已更新", Toast.LENGTH_SHORT).show()
                DiagLog.i(
                    SETTINGS_TAG,
                    "设置页选择截图存放目录：${MediaStorage.dirDisplay(context, s, MediaStorage.defaultShotDir(context))}",
                )
            } else {
                Toast.makeText(context, "无法获得该目录写入权限", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 系统目录选择器：录像存放目录（SAF 授权并持久化）
    val recordPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (MediaStorage.persistDirPermission(context, uri)) {
                val s = uri.toString()
                AggPrefs.saveRecordDirUri(context, s)
                recordDirUri = s
                Toast.makeText(context, "录像存放目录已更新", Toast.LENGTH_SHORT).show()
                DiagLog.i(
                    SETTINGS_TAG,
                    "设置页选择录像存放目录：${MediaStorage.dirDisplay(context, s, MediaStorage.defaultRecordDir(context))}",
                )
            } else {
                Toast.makeText(context, "无法获得该目录写入权限", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 调整平台顺序并持久化，通知主页面/账号面板按新顺序重组。 */
    fun movePlatform(index: Int, delta: Int) {
        val j = index + delta
        if (index !in order.indices || j !in order.indices) return
        val next = order.toMutableList()
        val firstLabel = next[index].label
        val secondLabel = next[j].label
        val tmp = next[index]
        next[index] = next[j]
        next[j] = tmp
        order = next
        AggPrefs.savePlatformOrder(context, next)
        AggMonitorStore.onPlatformOrderChanged()
        DiagLog.i(
            SETTINGS_TAG,
            "设置页调整平台顺序：${next.joinToString(" > ") { it.label }}（${firstLabel} 与 ${secondLabel} 交换）",
        )
    }

    /** 修改在线状态刷新节流时长（单位秒），夹取范围并即时持久化。 */
    fun applyThrottle(value: Int) {
        val safe = value.coerceIn(MIN_THROTTLE_SEC, MAX_THROTTLE_SEC)
        if (safe == throttleSec) return
        throttleSec = safe
        AggPrefs.saveRefreshThrottleSec(context, safe)
        DiagLog.i(SETTINGS_TAG, "设置页调整在线状态刷新节流时长 -> ${safe} 秒")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶栏：返回 + 标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回设备列表",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                "设置",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // 封面分组（对齐 Python 设置页「自动截取在线设备封面」）
            SettingsCard(title = "封面") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "自动截取在线设备封面",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "启动登录、刷新设备列表后，自动逐台截取在线设备此刻的画面作为卡片封面" +
                                "（每台约 7~10 秒）。关闭后不自动截取，仅手动点「刷新」或卡片上的刷新按钮时截取，" +
                                "卡片继续显示已有封面。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = autoCover,
                        onCheckedChange = { on ->
                            autoCover = on
                            AggPrefs.saveAutoCover(context, on)
                            DiagLog.i(SETTINGS_TAG, "设置页切换自动截取在线设备封面 -> $on")
                        },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 媒体存储：截图/录像存放目录（支持系统目录选择，未选择回退应用外部默认目录）
            SettingsCard(title = "截图与录像存放目录") {
                MediaDirRow(
                    label = "截图存放目录",
                    display = MediaStorage.dirDisplay(context, shotDirUri, MediaStorage.defaultShotDir(context)),
                    hasCustom = shotDirUri != null,
                    onPick = { shotPicker.launch(null) },
                    onReset = {
                        AggPrefs.saveShotDirUri(context, null)
                        shotDirUri = null
                        Toast.makeText(context, "截图目录已恢复默认", Toast.LENGTH_SHORT).show()
                        DiagLog.i(SETTINGS_TAG, "设置页恢复默认截图存放目录")
                    },
                )
                Spacer(Modifier.height(12.dp))
                MediaDirRow(
                    label = "录像存放目录",
                    display = MediaStorage.dirDisplay(context, recordDirUri, MediaStorage.defaultRecordDir(context)),
                    hasCustom = recordDirUri != null,
                    onPick = { recordPicker.launch(null) },
                    onReset = {
                        AggPrefs.saveRecordDirUri(context, null)
                        recordDirUri = null
                        Toast.makeText(context, "录像目录已恢复默认", Toast.LENGTH_SHORT).show()
                        DiagLog.i(SETTINGS_TAG, "设置页恢复默认录像存放目录")
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "未选择时使用应用外部默认目录；选择后截图/录像会保存到所选目录（系统文件管理器可见）。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(14.dp))

            // 设备在线状态刷新节流时长（默认 60 秒）
            SettingsCard(title = "设备在线状态刷新") {
                Text(
                    "在线状态刷新节流时长",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "再次进入聚合监控页或 App 回到前台时，距上次刷新超过该时长会自动重新拉取各平台" +
                        "真实在线状态，避免长期停留显示过期的「在线」。默认 60 秒，范围 10~600 秒（步进 10 秒）。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepButton("−", enabled = throttleSec > MIN_THROTTLE_SEC) {
                        applyThrottle(throttleSec - THROTTLE_STEP)
                    }
                    Text(
                        "$throttleSec 秒",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.width(86.dp),
                    )
                    StepButton("+", enabled = throttleSec < MAX_THROTTLE_SEC) {
                        applyThrottle(throttleSec + THROTTLE_STEP)
                    }
                    Spacer(Modifier.weight(1f))
                    if (throttleSec != DEFAULT_THROTTLE_SEC) {
                        PillButton("恢复默认 60 秒") {
                            applyThrottle(DEFAULT_THROTTLE_SEC)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton(
                        if (refreshingNow) "正在刷新…" else "立即刷新",
                        enabled = !refreshingNow,
                    ) {
                        refreshingNow = true
                        DiagLog.i(SETTINGS_TAG, "设置页点击立即刷新在线状态（跳过节流等待）")
                        Toast.makeText(context, "开始刷新在线状态…", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            try {
                                AggMonitorStore.refreshAll(context)
                                DiagLog.i(SETTINGS_TAG, "设置页立即刷新在线状态完成")
                                Toast.makeText(context, "在线状态刷新完成", Toast.LENGTH_SHORT).show()
                            } finally {
                                refreshingNow = false
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "点击后立即重新登录并拉取六平台真实在线状态（不受节流时长限制）",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 音频增强入口（复用既有弹窗，六平台统一降噪强度）
            SettingsCard(title = "音频增强") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAudioDialog = true
                            DiagLog.i(SETTINGS_TAG, "设置页打开音频增强设置")
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "降噪强度",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "六平台统一：当前「${AudioEnhanceLevels.label(audioLevel)}」；点击调整关闭/低/中/高",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "调整 ›",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 平台排序分组（对齐 Python 设置页「平台排序」：上移/下移，即时持久化）
            SettingsCard(title = "平台排序") {
                Text(
                    "调整平台在设备列表分组、平台筛选芯片、账号面板中的显示顺序（即时生效并保存）。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                order.forEachIndexed { index, p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(p.color, CircleShape),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${index + 1}. ${p.label}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        StepButton("↑", enabled = index > 0) { movePlatform(index, -1) }
                        Spacer(Modifier.width(8.dp))
                        StepButton("↓", enabled = index < order.size - 1) { movePlatform(index, 1) }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // 音频增强弹窗（关闭后刷新当前档位展示）
    if (showAudioDialog) {
        AudioEnhanceSettingsDialog(context) {
            showAudioDialog = false
            audioLevel = AggPrefs.audioEnhanceLevel(context)
        }
    }
}

/** 设置页分组卡片：小标题 + 1px 分隔线 + 内容插槽。 */
@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            )
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** 圆形步进按钮（缩放/节流/平台上下移共用），禁用态半透明。 */
@Composable
private fun StepButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(
                MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.10f else 0.04f),
                CircleShape,
            )
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.35f),
        )
    }
}

/** 设置页媒体目录一行：标题 + 当前目录描述 + 选择目录/恢复默认按钮。 */
@Composable
private fun MediaDirRow(
    label: String,
    display: String,
    hasCustom: Boolean,
    onPick: () -> Unit,
    onReset: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            display,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("选择目录", onClick = onPick)
            if (hasCustom) {
                Spacer(Modifier.width(8.dp))
                PillButton("恢复默认目录", onClick = onReset)
            }
        }
    }
}

/** 胶囊文字按钮（恢复默认 / 立即刷新等），支持禁用态。 */
@Composable
private fun PillButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 0.14f else 0.07f),
                RoundedCornerShape(16.dp),
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.45f),
            fontWeight = FontWeight.Medium,
        )
    }
}
