package my.bridge.com.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel

import kotlin.math.min

import my.bridge.com.speedtest.BuiltinSpeedNodes
import my.bridge.com.speedtest.SpeedNode

/**
 * 网络测速页顶层 UI 状态（项目惯例：无 NavHost，状态驱动覆盖层）。
 *
 * 工具页「🚀 网络测速」宫格点击时置 [showPage] = true，由 MainScreen 内容区
 * 以覆盖层方式组合本页；页内 BackHandler 后组合、优先接管返回键。
 */
object SpeedUiState {
    /** 是否显示网络测速页。 */
    var showPage by mutableStateOf(false)
}

/**
 * 网络测速页：圆环仪表 + 节点选择 + 三阶段流程 + 结果四宫格。
 *
 * 测速走公共 LibreSpeed 高校节点（协议见 my.bridge.com.speedtest 包），
 * 流量双闸（下载 30MB / 上传 15MB / 各 10 秒）；移动数据网络下开始前先弹
 * 流量提醒确认（传输层优先判定免流量，与 ImmichBackup 同口径）。
 */
@Composable
fun NetworkSpeedPage() {
    val vm: SpeedTestViewModel = hiltViewModel()
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    // 移动数据确认弹窗（Wi-Fi/以太网直接开测，不弹）
    var showMeteredDialog by remember { mutableStateOf(false) }

    // 返回键：停止测速并关闭测速页
    BackHandler {
        vm.stopTest()
        SpeedUiState.showPage = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶部标题栏（与工具页/其他页一致的 48dp 标题行）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.stopTest(); SpeedUiState.showPage = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                "网络测速",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // 节点选择区（标签 + 重新探测入口）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "测速节点（默认自动选最快，可点选切换）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.probeNodes() }) {
                    Text("重新探测", fontSize = 12.sp)
                }
            }
            // 节点横向选择条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                BuiltinSpeedNodes.ALL.forEachIndexed { index, node ->
                    if (index > 0) Spacer(Modifier.width(8.dp))
                    SpeedNodeChip(
                        node = node,
                        selected = state.node?.id == node.id,
                        latencyMs = state.nodeProbe[node.name],
                        probing = state.phase == SpeedPhase.PROBING,
                        onClick = { vm.selectNode(node) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // 圆环仪表 + 中央大数字（阶段说明与进度）
            SpeedGaugeSection(state = state)

            Spacer(Modifier.height(16.dp))

            // 三阶段流程指示（延迟 → 下载 → 上传）
            SpeedPhaseChips(state = state)

            Spacer(Modifier.height(12.dp))

            // 阶段进度条（传输阶段字节/时长双闸综合进度）
            if (state.phase == SpeedPhase.DOWNLOADING || state.phase == SpeedPhase.UPLOADING) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.height(12.dp))
            }

            // 开始/停止按钮
            val testing = state.phase.let {
                it == SpeedPhase.PINGING || it == SpeedPhase.DOWNLOADING || it == SpeedPhase.UPLOADING
            }
            Button(
                onClick = {
                    if (testing) {
                        vm.stopTest()
                    } else if (isUnmeteredNetwork(context)) {
                        vm.startTest()
                    } else {
                        showMeteredDialog = true
                    }
                },
                enabled = !testing && state.phase != SpeedPhase.PROBING,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Text(
                    when {
                        testing -> "停止测速"
                        state.phase == SpeedPhase.PROBING -> "正在探测节点…"
                        else -> "开始测速"
                    },
                    fontSize = 15.sp,
                )
            }

            Spacer(Modifier.height(16.dp))

            // 结果四宫格（下行 / 上行 / 延迟 / 抖动）
            SpeedResultGrid(state = state)

            // 节点侧 IP/ISP 信息（探测到才展示）
            state.ipInfo?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    "节点侧观测：$it",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }

            // 错误提示（失败/停止时的说明）
            state.error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // 移动数据流量提醒（非 Wi-Fi/以太网时开始测速前确认）
    if (showMeteredDialog) {
        MeteredConfirmDialog(
            onConfirm = {
                showMeteredDialog = false
                vm.startTest()
            },
            onDismiss = { showMeteredDialog = false },
        )
    }
}

// 单个节点选择胶囊（名称 + 延迟小字）
/**
 * 单个节点选择胶囊。
 *
 * :param node: 节点定义
 * :param selected: 是否当前选中
 * :param latencyMs: 探测延迟（毫秒；null = 不可达或未探测）
 * :param probing: 是否探测中（显示占位）
 * :param onClick: 点击回调（选定该节点）
 */
@Composable
private fun SpeedNodeChip(
    node: SpeedNode,
    selected: Boolean,
    latencyMs: Long?,
    probing: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            node.name,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            when {
                probing -> "…"
                latencyMs == null -> "未探测"
                else -> "${latencyMs} ms"
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// 圆环仪表区（半圆弧 + 中央大数字 + 单位与阶段说明）
/**
 * 圆环仪表区。
 *
 * 半圆弧按速率与量程比值填充；中央大数字在延迟阶段显示当前延迟，
 * 传输阶段显示累计均值速率，完成态显示最终下载均值。
 *
 * :param state: 当前 UI 状态快照
 */
@Composable
private fun SpeedGaugeSection(state: SpeedTestUiState) {
    // 量程档位（100/250/500/1000 Mbps，瞬时速率越大档位自动上调）
    val gaugeSteps = listOf(100f, 250f, 500f, 1000f)
    val gaugeMax = gaugeSteps.firstOrNull { it > state.rateMbps * 1.15f } ?: gaugeSteps.last()
    val ratio = (state.rateMbps / gaugeMax).coerceIn(0f, 1f)

    Box(
        modifier = Modifier.fillMaxWidth().height(160.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 弧线配色（取自主题色，避免硬编码）
        val trackColor = MaterialTheme.colorScheme.surfaceVariant
        val arcColor = MaterialTheme.colorScheme.primary
        // 半圆弧背景轨道 + 实测弧（Canvas 绘制）
        Canvas(modifier = Modifier.fillMaxWidth().height(160.dp)) {
            val strokePx = 12.dp.toPx()
            val cx = size.width / 2f
            val baseline = size.height - 4.dp.toPx()
            val radius = min(cx, baseline) - strokePx / 2f - 2.dp.toPx()
            val topLeft = Offset(cx - radius, baseline - radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            // 背景轨道（浅色全量程半圆）
            drawArc(
                color = trackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            // 实测弧（按当前速率占量程的比例）
            drawArc(
                color = arcColor,
                startAngle = 180f,
                sweepAngle = 180f * ratio,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
        // 中央数字 + 单位 + 阶段说明
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 延迟阶段显示延迟值，传输阶段显示瞬时速率
            val number: String
            val unit: String
            when (state.phase) {
                SpeedPhase.PINGING -> {
                    number = state.pingMs?.let { "%.0f".format(it) } ?: "…"
                    unit = "ms"
                }
                SpeedPhase.IDLE, SpeedPhase.PROBING -> {
                    number = "0"
                    unit = "Mbps"
                }
                else -> {
                    number = formatRate(state.rateMbps)
                    unit = "Mbps"
                }
            }
            Text(
                number,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                unit,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                phaseDescription(state.phase),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// 三阶段流程指示（延迟 → 下载 → 上传，进行中高亮、已完成打勾）
/**
 * 三阶段流程指示。
 *
 * :param state: 当前 UI 状态快照
 */
@Composable
private fun SpeedPhaseChips(state: SpeedTestUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        // 三阶段定义：名称 + 是否完成 + 是否进行中
        val chips = listOf(
            Triple("延迟", state.pingMs != null, state.phase == SpeedPhase.PINGING),
            Triple("下载", state.downMbps != null, state.phase == SpeedPhase.DOWNLOADING),
            Triple("上传", state.upMbps != null, state.phase == SpeedPhase.UPLOADING),
        )
        chips.forEachIndexed { index, (name, done, active) ->
            if (index > 0) Spacer(Modifier.width(12.dp))
            Text(
                if (done) "$name ✓" else name,
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    done -> MaterialTheme.colorScheme.primary
                    active -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            done -> MaterialTheme.colorScheme.primaryContainer
                            active -> MaterialTheme.colorScheme.surfaceVariant
                            else -> Color.Transparent
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

// 结果四宫格（下行 / 上行 / 延迟 / 抖动）
/**
 * 结果四宫格。
 *
 * :param state: 当前 UI 状态快照（未测项显示「—」）
 */
@Composable
private fun SpeedResultGrid(state: SpeedTestUiState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SpeedMetricCard("下行速率", state.downMbps?.let { formatRate(it) + " Mbps" } ?: "—", Modifier.weight(1f))
            SpeedMetricCard("上行速率", state.upMbps?.let { formatRate(it) + " Mbps" } ?: "—", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SpeedMetricCard("延迟", state.pingMs?.let { "%.0f".format(it) + " ms" } ?: "—", Modifier.weight(1f))
            SpeedMetricCard("抖动", state.jitterMs?.let { "%.1f".format(it) + " ms" } ?: "—", Modifier.weight(1f))
        }
    }
}

// 单个结果指标卡（标签 + 数值）
/**
 * 单个结果指标卡。
 *
 * :param label: 指标签（如「下行速率」）
 * :param value: 指标值（如「86.4 Mbps」；未测显示「—」）
 * :param modifier: 布局修饰（外部传入 weight 平分宽度）
 */
@Composable
private fun SpeedMetricCard(label: String, value: String, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
    ) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// 移动数据流量提醒弹窗
/**
 * 移动数据流量提醒弹窗。
 *
 * :param onConfirm: 用户确认继续测速
 * :param onDismiss: 用户取消
 */
@Composable
private fun MeteredConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("流量提醒") },
        text = {
            Text("当前使用移动数据网络，测速约消耗 45 MB 流量（下载 30MB + 上传 15MB）。是否继续？")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("仍要测速") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// 阶段文案（仪表下方的阶段说明）
/**
 * 阶段文案。
 *
 * :param phase: 当前阶段
 * :return: 中文阶段说明（如「下载测速中」）
 */
private fun phaseDescription(phase: SpeedPhase): String = when (phase) {
    SpeedPhase.IDLE -> "点击「开始测速」"
    SpeedPhase.PROBING -> "正在探测节点延迟…"
    SpeedPhase.PINGING -> "延迟测试中"
    SpeedPhase.DOWNLOADING -> "下载测速中"
    SpeedPhase.UPLOADING -> "上传测速中"
    SpeedPhase.DONE -> "测速完成"
}

// 速率数字格式化（按量级自适应精度）
/**
 * 速率数字格式化。
 *
 * ≥100 取整、≥10 保留 1 位小数、其余保留 2 位小数。
 *
 * :param rateMbps: 速率（Mbps）
 * :return: 格式化后的数字字符串（不带单位）
 */
private fun formatRate(rateMbps: Float): String = when {
    rateMbps >= 100f -> "%.0f".format(rateMbps)
    rateMbps >= 10f -> "%.1f".format(rateMbps)
    else -> "%.2f".format(rateMbps)
}

// 判断当前是否不计费网络（传输层优先，与 ImmichBackup 同口径）
/**
 * 判断当前是否不计费网络。
 *
 * Wi-Fi / 以太网传输层直接视为免流量；其余回退 NOT_METERED 能力位
 * （规避 NET_CAPABILITY_NOT_METERED 偶发缺失的误判，2026-11-17 教训）。
 *
 * :param context: 应用上下文
 * :return: true = 免流量网络；无活动网络返回 false
 */
private fun isUnmeteredNetwork(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    ) {
        return true
    }
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
