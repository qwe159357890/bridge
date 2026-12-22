package my.bridge.com.bus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusDiagStep
import my.bridge.com.bus.BusPrefs
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.amap.BusAmapConfig
import my.bridge.com.bus.provider.ChelaileConfig

/**
 * 「我的」页：数据源自检与域名/参数覆盖、高德 Key 状态与绑定信息、缓存与收藏管理、使用说明。
 */
@Composable
fun BusMePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val city = BusRepository.currentCity.value
    val citiesCount = BusRepository.cities.value.size

    var diagSteps by remember { mutableStateOf<List<BusDiagStep>>(emptyList()) }
    var diagRunning by remember { mutableStateOf(false) }

    var showDomainDialog by remember { mutableStateOf(false) }
    var domainInput by remember { mutableStateOf("") }
    var showParamDialog by remember { mutableStateOf(false) }
    var paramV by remember { mutableStateOf("") }
    var paramSrc by remember { mutableStateOf("") }
    var paramScene by remember { mutableStateOf("") }
    var showAndroidKeyDialog by remember { mutableStateOf(false) }
    var showWebKeyDialog by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf("") }

    val androidKey = BusAmapConfig.androidKey(context)
    val webKey = BusAmapConfig.webKey(context)
    val mapReason = BusRepository.mapUnavailableReason(context)

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(title = "实时公交 · 我的", onBack = null)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 当前状态概览
            BusCard {
                Column {
                    Text("当前状态", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "当前城市：${city?.cityName ?: "未选择"}（城市列表 ${citiesCount} 个）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "车来了域名候选：${ChelaileConfig.domains(context).joinToString(", ")}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 数据源（车来了）
            BusSectionTitle("数据源 · 车来了")
            BusCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "接口自检（城市/搜索/附近站/线路/站点/时刻表）",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = !diagRunning,
                            onClick = {
                                scope.launch {
                                    diagRunning = true
                                    try {
                                        val fix = BusRepository.locateOnce(context, precision = "coarse", timeoutMs = 4000)
                                        diagSteps = BusRepository.runDiagnostics(context, fix?.latitude, fix?.longitude)
                                    } catch (e: Exception) {
                                        Timber.w("[实时公交] 自检失败：${e.message}")
                                    } finally {
                                        diagRunning = false
                                    }
                                }
                            },
                        ) { Text(if (diagRunning) "检测中…" else "一键自检", fontSize = 12.sp) }
                    }
                    if (diagRunning) {
                        BusLoading("正在逐步检测车来了接口…")
                    }
                    diagSteps.forEach { step ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BusDot(if (step.ok) BusColors.Green else BusColors.Red, 7.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                step.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.width(70.dp),
                            )
                            Text(
                                "${step.costMs}ms · ${step.detail}",
                                fontSize = 11.sp,
                                color = if (step.ok) MaterialTheme.colorScheme.onSurfaceVariant else BusColors.Red,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            domainInput = BusPrefs.chelaileDomainsOverride(context).joinToString(",")
                            showDomainDialog = true
                        }) { Text("自定义域名", fontSize = 12.sp) }
                        TextButton(onClick = {
                            paramV = BusPrefs.chelaileParamOverride(context, "v")
                            paramSrc = BusPrefs.chelaileParamOverride(context, "src")
                            paramScene = BusPrefs.chelaileParamOverride(context, "scene")
                            showParamDialog = true
                        }) { Text("参数覆盖", fontSize = 12.sp) }
                        TextButton(onClick = {
                            BusRepository.clearMemoryCaches()
                            Toast.makeText(context, "已清理运行期缓存", Toast.LENGTH_SHORT).show()
                        }) { Text("清理缓存", fontSize = 12.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            BusRepository.clearSearchHistory(context)
                            Toast.makeText(context, "已清空搜索历史", Toast.LENGTH_SHORT).show()
                        }) { Text("清空搜索历史", fontSize = 12.sp) }
                        TextButton(onClick = {
                            BusRepository.clearAllFavorites(context)
                            Toast.makeText(context, "已清空全部收藏", Toast.LENGTH_SHORT).show()
                        }) { Text("清空收藏", fontSize = 12.sp) }
                    }
                    Text(
                        "提示：车来了域名/接口变化时，可在此填写新的 API 域名（多个用逗号分隔，按顺序尝试），无需重新安装；参数覆盖留空即使用内置默认值。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 高德状态
            BusSectionTitle("高德 SDK / Web 服务")
            BusCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoRow("Android 平台 Key", BusAmapConfig.maskKey(androidKey).ifBlank { "未配置" })
                    InfoRow("Web 服务 Key", BusAmapConfig.maskKey(webKey).ifBlank { "未配置" })
                    InfoRow(
                        "设备 ABI",
                        "${BusAmapConfig.abisText()}（${if (BusAmapConfig.isAbiSupported()) "支持地图 SDK" else "不支持地图 SDK，自动降级"}）",
                    )
                    InfoRow(
                        "地图状态",
                        if (mapReason == null) "可用（TextureMapView）" else mapReason,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Android 平台 Key 绑定信息（高德控制台填写）", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    InfoRow("包名", BusAmapConfig.PACKAGE_NAME, onCopy = { copyText(context, "包名", BusAmapConfig.PACKAGE_NAME) })
                    InfoRow("SHA-1", BusAmapConfig.SIGN_SHA1, onCopy = { copyText(context, "SHA-1", BusAmapConfig.SIGN_SHA1) })
                    InfoRow("SHA-256", BusAmapConfig.SIGN_SHA256, onCopy = { copyText(context, "SHA-256", BusAmapConfig.SIGN_SHA256) })
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            keyInput = BusPrefs.amapAndroidKeyOverride(context)
                            showAndroidKeyDialog = true
                        }) { Text("改 Android Key", fontSize = 12.sp) }
                        TextButton(onClick = {
                            keyInput = BusPrefs.amapWebKeyOverride(context)
                            showWebKeyDialog = true
                        }) { Text("改 Web Key", fontSize = 12.sp) }
                        TextButton(onClick = {
                            BusPrefs.saveAmapAndroidKeyOverride(context, "")
                            BusPrefs.saveAmapWebKeyOverride(context, "")
                            Toast.makeText(context, "已恢复内置高德 Key", Toast.LENGTH_SHORT).show()
                        }) { Text("恢复内置", fontSize = 12.sp) }
                    }
                    Text(
                        "说明：Android 平台 Key 用于地图/输入提示/SDK 算路（需绑定包名 + 签名 SHA-1）；Web 服务 Key 用于 restapi.amap.com（逆地理、周边站、输入提示与算路兜底）。两者互不通用；SDK 鉴权失败或 ABI 不支持时地图自动降级为矢量示意图，算路仍走 Web 服务。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 使用说明
            BusSectionTitle("使用说明")
            BusCard {
                Column {
                    Text(
                        "1. 首页：自动定位/切换城市，查看附近公交站与实时到站；点击站点查看多站台与一起等；点击线路查看走向图、在途车辆与时刻表。\n" +
                            "2. 搜索：支持汉字/拼音模糊检索线路与站点。\n" +
                            "3. 追踪：在线路或站点页点击「开始追踪/追此车」，首页显示追踪卡片与常驻通知；到站前自动提醒。\n" +
                            "4. 定时提醒：在线路页/站点页设置若干分钟后自动开始追踪并提醒。\n" +
                            "5. 路线：输入起终点（高德输入提示），调用高德公交算路并展示方案与地图（无地图环境自动降级矢量示意）。\n" +
                            "6. 数据异常：先到本页「一键自检」定位失败环节；域名变化可填写自定义域名；车来了协议/字段变化时改动集中在数据源层，便于维护。\n" +
                            "7. 本工具仅用于内部研究与学习使用。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    // 自定义域名弹窗
    if (showDomainDialog) {
        BusTextEditDialog(
            title = "自定义车来了域名",
            label = "API 域名（多个用逗号分隔，留空恢复默认）",
            initial = domainInput,
            placeholder = "https://web.chelaile.net.cn",
            onDismiss = { showDomainDialog = false },
            onConfirm = { value ->
                BusPrefs.saveChelaileDomainsOverride(context, value)
                showDomainDialog = false
                Toast.makeText(context, "已保存域名配置，立即生效", Toast.LENGTH_SHORT).show()
            },
        )
    }

    // 参数覆盖弹窗
    if (showParamDialog) {
        AlertDialog(
            onDismissRequest = { showParamDialog = false },
            title = { Text("车来了参数覆盖") },
            text = {
                Column {
                    Text("留空表示使用内置默认值（仅排障/协议升级时使用）", fontSize = 12.sp, color = BusColors.Gray)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = paramV,
                        onValueChange = { paramV = it },
                        label = { Text("v（协议版本）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = paramSrc,
                        onValueChange = { paramSrc = it },
                        label = { Text("src") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = paramScene,
                        onValueChange = { paramScene = it },
                        label = { Text("scene") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    BusPrefs.saveChelaileParamOverrides(context, paramV, paramSrc, paramScene)
                    showParamDialog = false
                    Toast.makeText(context, "已保存参数覆盖", Toast.LENGTH_SHORT).show()
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showParamDialog = false }) { Text("取消") }
            },
        )
    }

    // Android Key 覆盖弹窗
    if (showAndroidKeyDialog) {
        BusTextEditDialog(
            title = "覆盖高德 Android 平台 Key",
            label = "Android 平台 Key（留空使用内置值）",
            initial = keyInput,
            placeholder = "留空使用构建内置 Key",
            onDismiss = { showAndroidKeyDialog = false },
            onConfirm = { value ->
                BusPrefs.saveAmapAndroidKeyOverride(context, value)
                showAndroidKeyDialog = false
                Toast.makeText(context, "已保存 Android Key 配置", Toast.LENGTH_SHORT).show()
            },
        )
    }

    // Web Key 覆盖弹窗
    if (showWebKeyDialog) {
        BusTextEditDialog(
            title = "覆盖高德 Web 服务 Key",
            label = "Web 服务 Key（留空使用内置值）",
            initial = keyInput,
            placeholder = "留空使用构建内置 Key",
            onDismiss = { showWebKeyDialog = false },
            onConfirm = { value ->
                BusPrefs.saveAmapWebKeyOverride(context, value)
                showWebKeyDialog = false
                Toast.makeText(context, "已保存 Web Key 配置", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

// 信息行
@Composable
private fun InfoRow(label: String, value: String, onCopy: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = BusColors.Gray,
            modifier = Modifier.width(96.dp),
        )
        Text(
            value,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (onCopy != null) {
            TextButton(onClick = onCopy) { Text("复制", fontSize = 11.sp) }
        }
    }
}

// 复制文本到剪贴板
private fun copyText(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }.onFailure { Timber.w("[实时公交] 复制失败：${it.message}") }
}

// 通用单行文本编辑弹窗
@Composable
private fun BusTextEditDialog(
    title: String,
    label: String,
    initial: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label, fontSize = 12.sp) },
                placeholder = { Text(placeholder, fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
