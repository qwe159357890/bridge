package my.bridge.com.ruler

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

import my.bridge.com.core.common.DiagLog

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 页面背景（浅暖纸色）。 */
private val RlBackground = Color(0xFFF7F3EA)

/** 卡片与标尺底色。 */
private val RlPaper = Color(0xFFFFFDF8)

/** 卡片与描边色。 */
private val RlBorder = Color(0xFFE8E0D2)

/** 主要文字墨色。 */
private val RlInk = Color(0xFF23211D)

/** 次要文字灰色。 */
private val RlSecondary = Color(0xFF8B8478)

/** 品牌蓝强调色。 */
private val RlAccent = Color(0xFF1A6EE8)

/** 浅蓝底。 */
private val RlAccentSoft = Color(0xFFE7EFFF)

/** 功能浅灰暖底。 */
private val RlFuncBg = Color(0xFFEDE7DB)

/** 次要深灰色（读数提示等）。 */
private val RlMeta = Color(0xFF6F685D)

/** 橙色（参照物端点与提示）。 */
private val RlWake = Color(0xFFE69138)

/** 绿色（水平对齐与已校准）。 */
private val RlGood = Color(0xFF2E9E6B)

/** 浅绿底。 */
private val RlGoodSoft = Color(0xFFE7F5EE)

/** 红色（最慢/错误提示）。 */
private val RlDanger = Color(0xFFD9534F)

/** 等宽数字样式。 */
private val RlTabularStyle = TextStyle(fontFeatureSettings = "tnum")

/** 参照物预设项。 */
private data class RulerRefPreset(val name: String, val label: String, val mm: Double)

/** 参照物预设列表（横排可滑动，末尾追加自定义）。 */
private val RulerRefPresets = listOf(
    RulerRefPreset("银行卡", "银行卡 85.6mm", 85.6),
    RulerRefPreset("A4 短边", "A4 短边 210mm", 210.0),
    RulerRefPreset("1 元硬币", "硬币 25mm", 25.0),
)

/** 摄像头测距状态（坐标使用 0~1000 归一化，便于适配不同屏幕尺寸）。 */
private data class RulerCameraState(
    val step: Int = 1,
    val refA: Offset = Offset(170f, 320f),
    val refB: Offset = Offset(530f, 320f),
    val targetA: Offset = Offset(580f, 640f),
    val targetB: Offset = Offset(900f, 640f),
    val activeHandle: String? = null,
    val snapHighlight: Boolean = false,
)

// 读取状态中指定手柄的坐标
/**
 * 根据手柄名称读取其归一化坐标。
 *
 * @param name 手柄名称（refA/refB/targetA/targetB）
 * @return 归一化坐标（0~1000）
 */
private fun RulerCameraState.pointOf(name: String): Offset {
    return when (name) {
        "refA" -> refA
        "refB" -> refB
        "targetA" -> targetA
        "targetB" -> targetB
        else -> refA
    }
}

// 更新状态中指定手柄的坐标
/**
 * 根据手柄名称替换其归一化坐标。
 *
 * @param name 手柄名称（refA/refB/targetA/targetB）
 * @param point 新的归一化坐标
 * @return 更新后的摄像头状态
 */
private fun RulerCameraState.withPoint(name: String, point: Offset): RulerCameraState {
    return when (name) {
        "refA" -> copy(refA = point)
        "refB" -> copy(refB = point)
        "targetA" -> copy(targetA = point)
        "targetB" -> copy(targetB = point)
        else -> this
    }
}

// 渲染尺子全屏页面
/**
 * 尺子全屏页面（工具页「尺子」宫格进入的全屏覆盖层），包含屏幕尺与摄像头测距双模式。
 *
 * 屏幕尺：L 形横竖刻度、厘米/英寸切换、用 1 元硬币（直径 25 mm）校准并持久化；
 * 摄像头测距：实时相机预览 + 参照物（预设/自定义）两点标定 + 目标两点测量，
 * 支持端点大小调节、十字标刻线、水平参考线与可调水平吸附范围。
 */
@Composable
fun RulerPage() {
    val context = LocalContext.current
    val systemDpPerMm = remember { resolveSystemDpPerMm(context) }
    var settings by remember { mutableStateOf(RulerPrefs.load(context)) }
    var mode by rememberSaveable { mutableStateOf("screen") }
    var cameraState by remember { mutableStateOf(RulerCameraState()) }
    var showCalibrateDialog by remember { mutableStateOf(false) }
    var showCustomRefDialog by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    // 同步尺子配置到界面并持久化
    /**
     * 更新尺子配置到内存并保存到本机。
     *
     * @param next 新的尺子配置
     */
    fun updateSettings(next: RulerPrefs.Settings) {
        settings = next
        RulerPrefs.save(context, next)
    }

    BackHandler {
        RulerUiState.close()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RlBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            RulerTopBar(onBack = { RulerUiState.close() })
            RulerModeTabs(
                mode = mode,
                onModeChange = { mode = it },
            )
            if (mode == "screen") {
                RulerScreenMode(
                    settings = settings,
                    systemDpPerMm = systemDpPerMm,
                    onUnitChange = { unit ->
                        updateSettings(settings.copy(unit = unit))
                    },
                    onOpenCalibrate = { showCalibrateDialog = true },
                )
            } else {
                RulerCameraMode(
                    settings = settings,
                    cameraState = cameraState,
                    onCameraStateChange = { cameraState = it },
                    onSettingsChange = { updateSettings(it) },
                    hasCameraPermission = hasCameraPermission,
                    onRequestCameraPermission = {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onCustomRefClick = { showCustomRefDialog = true },
                )
            }
        }
    }

    if (showCalibrateDialog) {
        RulerCalibrateDialog(
            initialScale = settings.calibrationScale,
            systemDpPerMm = systemDpPerMm,
            onSave = { newScale ->
                updateSettings(
                    settings.copy(
                        calibrationScale = newScale,
                        calibrated = true,
                    ),
                )
                showCalibrateDialog = false
            },
            onDismiss = { showCalibrateDialog = false },
        )
    }

    if (showCustomRefDialog) {
        RulerCustomRefDialog(
            initialName = settings.customRefName,
            initialMm = settings.customRefMm,
            onSave = { name, mm ->
                updateSettings(
                    settings.copy(
                        refName = name,
                        refMm = mm,
                        customRefName = name,
                        customRefMm = mm,
                    ),
                )
                cameraState = cameraState.copy(step = 1)
                showCustomRefDialog = false
            },
            onDismiss = { showCustomRefDialog = false },
        )
    }
}

// 渲染尺子顶部标题栏
/**
 * 尺子页面顶部标题栏（返回按钮与标题）。
 *
 * @param onBack 点击返回回调
 */
@Composable
private fun RulerTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = RlInk,
            )
        }
        Text(
            text = "尺子",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = RlInk,
        )
    }
}

// 渲染模式切换标签
/**
 * 模式切换分段标签（屏幕尺 / 摄像头测距）。
 *
 * @param mode 当前模式（"screen" 或 "camera"）
 * @param onModeChange 切换模式回调
 */
@Composable
private fun RulerModeTabs(mode: String, onModeChange: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RlFuncBg)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RulerModeTab(
            text = "屏幕尺",
            selected = mode == "screen",
            onClick = { onModeChange("screen") },
            modifier = Modifier.weight(1f),
        )
        RulerModeTab(
            text = "摄像头测距",
            selected = mode == "camera",
            onClick = { onModeChange("camera") },
            modifier = Modifier.weight(1f),
        )
    }
}

// 渲染单个模式标签
/**
 * 单个分段模式标签。
 *
 * @param text 标签文字
 * @param selected 是否选中
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun RulerModeTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) RlPaper else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) RlInk else RlSecondary,
        )
    }
}

// 渲染屏幕尺模式
/**
 * 屏幕尺模式：L 形横竖刻度、厘米/英寸切换、校准入口与校准状态提示。
 *
 * @param settings 尺子配置
 * @param systemDpPerMm 系统默认 dp/mm 比例
 * @param onUnitChange 切换单位回调
 * @param onOpenCalibrate 点击校准回调
 */
@Composable
private fun RulerScreenMode(
    settings: RulerPrefs.Settings,
    systemDpPerMm: Float,
    onUnitChange: (String) -> Unit,
    onOpenCalibrate: () -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val dpPerMm = systemDpPerMm * settings.calibrationScale

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(RlFuncBg)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RulerUnitButton(
                    text = "厘米",
                    selected = settings.unit == "cm",
                    onClick = { onUnitChange("cm") },
                )
                RulerUnitButton(
                    text = "英寸",
                    selected = settings.unit == "inch",
                    onClick = { onUnitChange("inch") },
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(RlPaper)
                    .border(1.dp, RlBorder, RoundedCornerShape(18.dp))
                    .clickable(onClick = onOpenCalibrate)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (settings.calibrated) RlGood else RlWake),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "校准",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = RlInk,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(RlPaper)
                .border(1.dp, RlBorder, RoundedCornerShape(18.dp)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val originX = 34.dp.toPx()
                val hHeight = 56.dp.toPx()
                val pxPerMm = dpPerMm.dp.toPx()
                val minorColor = Color(0xFFA9A296)
                val labelStyle = TextStyle(
                    color = RlInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                val smallLabelStyle = TextStyle(
                    color = RlInk,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                // 水平刻度（顶部，从 x=34dp 的 0 刻度开始）
                val maxLenH = (size.width - originX - 10.dp.toPx()).coerceAtLeast(0f)
                if (settings.unit == "cm") {
                    val maxMm = floor(maxLenH / pxPerMm).toInt()
                    for (mm in 0..maxMm) {
                        val x = originX + mm * pxPerMm
                        val major = mm % 10 == 0
                        val mid = mm % 5 == 0
                        val tickLen = if (major) 18.dp.toPx() else if (mid) 12.dp.toPx() else 7.dp.toPx()
                        drawLine(
                            color = if (major) RlInk else minorColor,
                            start = Offset(x, 0f),
                            end = Offset(x, tickLen),
                            strokeWidth = if (major) 1.6.dp.toPx() else 1.dp.toPx(),
                        )
                        if (major && mm > 0) {
                            val layout = textMeasurer.measure(text = (mm / 10).toString(), style = labelStyle)
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(
                                    x = x - layout.size.width / 2f,
                                    y = 28.dp.toPx(),
                                ),
                            )
                        }
                    }
                } else {
                    val pxPerInch = pxPerMm * 25.4f
                    val maxEighths = floor(maxLenH / pxPerInch * 8f).toInt()
                    for (i in 0..maxEighths) {
                        val x = originX + (i / 8f) * pxPerInch
                        val major = i % 8 == 0
                        val half = i % 4 == 0
                        val quarter = i % 2 == 0
                        val tickLen = when {
                            major -> 18.dp.toPx()
                            half -> 14.dp.toPx()
                            quarter -> 10.dp.toPx()
                            else -> 7.dp.toPx()
                        }
                        drawLine(
                            color = if (major) RlInk else minorColor,
                            start = Offset(x, 0f),
                            end = Offset(x, tickLen),
                            strokeWidth = if (major) 1.6.dp.toPx() else 1.dp.toPx(),
                        )
                        if (major && i > 0) {
                            val layout = textMeasurer.measure(text = (i / 8).toString(), style = labelStyle)
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(
                                    x = x - layout.size.width / 2f,
                                    y = 28.dp.toPx(),
                                ),
                            )
                        }
                    }
                }
                // 垂直刻度（左侧，位于顶部水平尺下方）
                val vStartY = hHeight + 6.dp.toPx()
                val maxLenV = (size.height - vStartY - 10.dp.toPx()).coerceAtLeast(0f)
                if (settings.unit == "cm") {
                    val maxMm = floor(maxLenV / pxPerMm).toInt()
                    for (mm in 0..maxMm) {
                        val y = vStartY + mm * pxPerMm
                        val major = mm % 10 == 0
                        val mid = mm % 5 == 0
                        val tickLen = if (major) 18.dp.toPx() else if (mid) 12.dp.toPx() else 7.dp.toPx()
                        drawLine(
                            color = if (major) RlInk else minorColor,
                            start = Offset(0f, y),
                            end = Offset(tickLen, y),
                            strokeWidth = if (major) 1.6.dp.toPx() else 1.dp.toPx(),
                        )
                        if (major && mm > 0) {
                            val layout = textMeasurer.measure(
                                text = (mm / 10).toString(),
                                style = smallLabelStyle,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(
                                    x = 23.dp.toPx(),
                                    y = y - layout.size.height / 2f,
                                ),
                            )
                        }
                    }
                } else {
                    val pxPerInch = pxPerMm * 25.4f
                    val maxEighths = floor(maxLenV / pxPerInch * 8f).toInt()
                    for (i in 0..maxEighths) {
                        val y = vStartY + (i / 8f) * pxPerInch
                        val major = i % 8 == 0
                        val half = i % 4 == 0
                        val quarter = i % 2 == 0
                        val tickLen = when {
                            major -> 18.dp.toPx()
                            half -> 14.dp.toPx()
                            quarter -> 10.dp.toPx()
                            else -> 7.dp.toPx()
                        }
                        drawLine(
                            color = if (major) RlInk else minorColor,
                            start = Offset(0f, y),
                            end = Offset(tickLen, y),
                            strokeWidth = if (major) 1.6.dp.toPx() else 1.dp.toPx(),
                        )
                        if (major && i > 0) {
                            val layout = textMeasurer.measure(
                                text = (i / 8).toString(),
                                style = smallLabelStyle,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(
                                    x = 23.dp.toPx(),
                                    y = y - layout.size.height / 2f,
                                ),
                            )
                        }
                    }
                }
            }
            // 左上角单位角标
            Box(
                modifier = Modifier
                    .size(width = 34.dp, height = 34.dp)
                    .background(Color(0xFFF1EBDE))
                    .border(1.dp, RlBorder),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (settings.unit == "cm") "cm" else "in",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RlSecondary,
                )
            }
            // 中央提示
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 50.dp, top = 56.dp)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 52.dp, height = 28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.5.dp, Color(0xFFD5CCBC), RoundedCornerShape(6.dp)),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "把物体从 0 刻度对齐",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = RlMeta,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "贴紧上方或左侧刻度，从 0 刻度开始比对物体长度",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = RlSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Text(
            text = if (settings.calibrated) {
                "刻度已校准 · 与实物比对更准确"
            } else {
                "尚未校准 · 当前为系统默认比例，建议用 1 元硬币校准"
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            fontSize = 11.sp,
            color = if (settings.calibrated) RlSecondary else Color(0xFFB0761F),
            textAlign = TextAlign.Center,
        )
    }
}

// 渲染屏幕尺单位切换按钮
/**
 * 单个单位切换按钮（厘米 / 英寸）。
 *
 * @param text 按钮文字
 * @param selected 是否选中
 * @param onClick 点击回调
 */
@Composable
private fun RulerUnitButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) RlPaper else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) RlInk else RlSecondary,
        )
    }
}

// 渲染摄像头测距模式
/**
 * 摄像头测距模式：实时相机预览、参照物横排滑动选择（预设 + 自定义）、
 * 两步标定/测量流程、可拖拽十字线端点（大小可调、支持水平参考线与自动吸附）。
 *
 * @param settings 尺子配置
 * @param cameraState 摄像头测距状态
 * @param onCameraStateChange 状态更新回调
 * @param onSettingsChange 配置更新回调
 * @param hasCameraPermission 是否已有相机权限
 * @param onRequestCameraPermission 请求相机权限
 * @param onCustomRefClick 点击自定义参照物
 */
@Composable
private fun RulerCameraMode(
    settings: RulerPrefs.Settings,
    cameraState: RulerCameraState,
    onCameraStateChange: (RulerCameraState) -> Unit,
    onSettingsChange: (RulerPrefs.Settings) -> Unit,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onCustomRefClick: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val snapRangeState = rememberUpdatedState(settings.snapRangeDp)
    val cameraStateState = rememberUpdatedState(cameraState)
    val onCameraStateChangeState = rememberUpdatedState(onCameraStateChange)
    val stageHeight = 330.dp

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availableWidth = maxWidth - 32.dp
        val widthPx = with(density) { availableWidth.toPx() }
        val heightPx = with(density) { stageHeight.toPx() }
        val minRefPx = with(density) { 12.dp.toPx() }
        val minCalibrationPx = with(density) { 24.dp.toPx() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            // 参照物横排（LazyRow 支持滑动）
            val presetSelected = RulerRefPresets.any {
                it.name == settings.refName && abs(it.mm - settings.refMm) < 0.0001
            }
            val customSelected = !presetSelected
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RulerRefPresets) { preset ->
                    RulerRefChip(
                        text = preset.label,
                        selected = preset.name == settings.refName && abs(preset.mm - settings.refMm) < 0.0001,
                        onClick = {
                            onSettingsChange(
                                settings.copy(
                                    refName = preset.name,
                                    refMm = preset.mm,
                                ),
                            )
                            onCameraStateChange(cameraStateState.value.copy(step = 1))
                        },
                    )
                }
                item {
                    RulerRefChip(
                        text = if (customSelected && settings.customRefMm > 0.0) {
                            "自定义 ${formatRulerMm(settings.refMm)}"
                        } else {
                            "自定义"
                        },
                        selected = customSelected,
                        onClick = onCustomRefClick,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            // 取景框
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(stageHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, RlBorder, RoundedCornerShape(18.dp))
                    .background(Color(0xFFD8D0C0)),
            ) {
                if (hasCameraPermission) {
                    RulerCameraPreview(modifier = Modifier.fillMaxSize())
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            val hitRadius = 34.dp.toPx()
                            var draggingHandle: String? = null

                            fun endDrag() {
                                val cur = cameraStateState.value
                                onCameraStateChangeState.value(
                                    cur.copy(activeHandle = null, snapHighlight = false),
                                )
                                draggingHandle = null
                            }

                            detectDragGestures(
                                onDragStart = { position ->
                                    val cur = cameraStateState.value
                                    val names = if (cur.step == 1) {
                                        listOf("refA", "refB")
                                    } else {
                                        listOf("targetA", "targetB")
                                    }
                                    var hit: String? = null
                                    names.forEach { name ->
                                        val p = cur.pointOf(name)
                                        val px = Offset(
                                            p.x / 1000f * size.width,
                                            p.y / 1000f * size.height,
                                        )
                                        if ((px - position).getDistance() <= hitRadius) {
                                            hit = name
                                        }
                                    }
                                    draggingHandle = hit
                                    if (hit != null) {
                                        onCameraStateChangeState.value(
                                            cur.copy(activeHandle = hit, snapHighlight = false),
                                        )
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    val handle = draggingHandle ?: return@detectDragGestures
                                    change.consume()
                                    val cur = cameraStateState.value
                                    val prev = cur.pointOf(handle)
                                    var nx = (prev.x + dragAmount.x / size.width * 1000f)
                                        .coerceIn(10f, 990f)
                                    var ny = (prev.y + dragAmount.y / size.height * 1000f)
                                        .coerceIn(10f, 990f)
                                    val otherName = if (handle.endsWith("A")) {
                                        handle.dropLast(1) + "B"
                                    } else {
                                        handle.dropLast(1) + "A"
                                    }
                                    val anchorY = cur.pointOf(otherName).y
                                    val pixelDiff = abs(ny - anchorY) / 1000f * size.height
                                    var snapped = false
                                    val snapThresholdPx = snapRangeState.value.dp.toPx()
                                    if (snapThresholdPx > 0f && pixelDiff <= snapThresholdPx) {
                                        ny = anchorY
                                        snapped = true
                                    }
                                    onCameraStateChangeState.value(
                                        cur.withPoint(handle, Offset(nx, ny))
                                            .copy(snapHighlight = snapped),
                                    )
                                },
                                onDragEnd = { endDrag() },
                                onDragCancel = { endDrag() },
                            )
                        },
                ) {
                    val cur = cameraState
                    val stepOne = cur.step == 1
                    val refColor = RlWake
                    val targetColor = RlAccent
                    val dash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()), 0f)

                    fun toPx(p: Offset): Offset {
                        return Offset(p.x / 1000f * size.width, p.y / 1000f * size.height)
                    }

                    // 参照物连线与目标连线
                    val refA = toPx(cur.refA)
                    val refB = toPx(cur.refB)
                    val targetA = toPx(cur.targetA)
                    val targetB = toPx(cur.targetB)
                    drawLine(
                        color = refColor,
                        start = refA,
                        end = refB,
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = if (stepOne) null else dash,
                        alpha = if (stepOne) 1f else 0.7f,
                    )
                    if (!stepOne) {
                        drawLine(
                            color = targetColor,
                            start = targetA,
                            end = targetB,
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }

                    // 水平参考线：拖动时穿过另一端点，帮助两端保持水平
                    val activeGroup = if (stepOne) "ref" else "target"
                    val activeA = if (stepOne) cur.refA else cur.targetA
                    val activeB = if (stepOne) cur.refB else cur.targetB
                    val draggingInGroup = cur.activeHandle != null && cur.activeHandle.startsWith(activeGroup)
                    val guideYNorm = if (draggingInGroup) {
                        val otherName = if (cur.activeHandle!!.endsWith("A")) {
                            activeGroup + "B"
                        } else {
                            activeGroup + "A"
                        }
                        cur.pointOf(otherName).y
                    } else {
                        (activeA.y + activeB.y) / 2f
                    }
                    val aligned = abs(activeA.y - activeB.y) <= 12f
                    val guideColor = when {
                        aligned -> RlGood
                        stepOne -> RlWake
                        else -> RlAccent
                    }
                    val guideY = guideYNorm / 1000f * size.height
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, guideY),
                        end = Offset(size.width, guideY),
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = dash,
                        alpha = 0.92f,
                    )
                    val guideText = when {
                        aligned && cur.snapHighlight && cur.activeHandle != null -> "已吸附 · 两端水平"
                        aligned -> "两端已水平"
                        else -> "水平参考线"
                    }
                    val guideLabelStyle = TextStyle(
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val guideLayout = textMeasurer.measure(text = guideText, style = guideLabelStyle)
                    val padH = 7.dp.toPx()
                    val padV = 2.dp.toPx()
                    val labelW = guideLayout.size.width + padH * 2f
                    val labelH = guideLayout.size.height + padV * 2f
                    val labelX = 10.dp.toPx()
                    val labelY = (guideY - labelH / 2f).coerceIn(0f, size.height - labelH)
                    drawRoundRect(
                        color = guideColor,
                        topLeft = Offset(labelX, labelY),
                        size = Size(labelW, labelH),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    )
                    drawText(
                        textLayoutResult = guideLayout,
                        topLeft = Offset(labelX + padH, labelY + padV),
                    )

                    // 端点手柄（实心圆点 + 十字标刻线）
                    fun drawHandle(center: Offset, color: Color) {
                        val dotRadius = settings.handleSizeDp.dp.toPx() / 2f
                        val crossLen = (settings.handleSizeDp + 18f).dp.toPx()
                        // 十字标刻线（白线加暗色描边，确保深浅背景都清晰）
                        val half = crossLen / 2f
                        drawLine(
                            color = Color.Black.copy(alpha = 0.35f),
                            start = Offset(center.x - half, center.y),
                            end = Offset(center.x + half, center.y),
                            strokeWidth = 3f.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.Black.copy(alpha = 0.35f),
                            start = Offset(center.x, center.y - half),
                            end = Offset(center.x, center.y + half),
                            strokeWidth = 3f.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(center.x - half, center.y),
                            end = Offset(center.x + half, center.y),
                            strokeWidth = 1.8.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(center.x, center.y - half),
                            end = Offset(center.x, center.y + half),
                            strokeWidth = 1.8.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        // 实心圆点
                        drawCircle(color = color, radius = dotRadius, center = center)
                        drawCircle(
                            color = Color.White.copy(alpha = 0.95f),
                            radius = dotRadius,
                            center = center,
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                    if (stepOne) {
                        drawHandle(refA, refColor)
                        drawHandle(refB, refColor)
                    } else {
                        drawHandle(targetA, targetColor)
                        drawHandle(targetB, targetColor)
                    }
                }

                // 步骤角标
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x9E23211D))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (cameraState.step == 1) "第 1 步 · 对准参照物两端" else "第 2 步 · 对准物体两端",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                }

                if (!hasCameraPermission) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(20.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(RlPaper)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "需要相机权限才能实时测距",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RlInk,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "跳过相机也可先体验拖动端点流程",
                            fontSize = 11.sp,
                            color = RlSecondary,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(RlAccent)
                                .clickable(onClick = onRequestCameraPermission)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "允许使用相机",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // 端点大小滑块
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "端点大小",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = RlSecondary,
                )
                Slider(
                    value = settings.handleSizeDp,
                    onValueChange = { value ->
                        onSettingsChange(
                            settings.copy(
                                handleSizeDp = value.coerceIn(
                                    RulerPrefs.MIN_HANDLE_SIZE_DP,
                                    RulerPrefs.MAX_HANDLE_SIZE_DP,
                                ),
                            ),
                        )
                    },
                    valueRange = RulerPrefs.MIN_HANDLE_SIZE_DP..RulerPrefs.MAX_HANDLE_SIZE_DP,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    colors = RulerSliderColors(),
                )
                Text(
                    text = handleSizeLabel(settings.handleSizeDp),
                    modifier = Modifier.width(44.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RlInk,
                    textAlign = TextAlign.End,
                )
            }
            // 吸附范围滑块
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "吸附范围",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = RlSecondary,
                )
                Slider(
                    value = settings.snapRangeDp,
                    onValueChange = { value ->
                        onSettingsChange(
                            settings.copy(
                                snapRangeDp = value.coerceIn(
                                    RulerPrefs.MIN_SNAP_RANGE_DP,
                                    RulerPrefs.MAX_SNAP_RANGE_DP,
                                ),
                            ),
                        )
                    },
                    valueRange = RulerPrefs.MIN_SNAP_RANGE_DP..RulerPrefs.MAX_SNAP_RANGE_DP,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    colors = RulerSliderColors(),
                )
                Text(
                    text = if (settings.snapRangeDp <= 0f) "关闭" else "${settings.snapRangeDp.roundToInt()} dp",
                    modifier = Modifier.width(44.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RlInk,
                    textAlign = TextAlign.End,
                )
            }

            // 操作与结果卡片
            val refPx = distanceNormalizedPx(cameraState.refA, cameraState.refB, widthPx, heightPx)
            val targetPx = distanceNormalizedPx(cameraState.targetA, cameraState.targetB, widthPx, heightPx)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(RlPaper)
                    .border(1.dp, RlBorder, RoundedCornerShape(18.dp))
                    .padding(16.dp),
            ) {
                if (cameraState.step == 1) {
                    Text(
                        text = "拖动橙色圆点，对齐参照物两端",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RlInk,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "当前参照物：${settings.refName}（${formatRulerMm(settings.refMm)}），" +
                            "把圆点十字线中心对准两端；物体较小或距离较远时可调小端点",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = RlSecondary,
                    )
                    val canProceed = refPx >= minCalibrationPx
                    Spacer(modifier = Modifier.height(14.dp))
                    RulerActionButton(
                        text = "完成标定，开始测量",
                        primary = true,
                        enabled = canProceed,
                        onClick = {
                            onCameraStateChange(cameraStateState.value.copy(step = 2))
                        },
                    )
                } else {
                    Text(
                        text = "物体长度（估算）",
                        fontSize = 11.sp,
                        color = RlSecondary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (refPx < minRefPx) {
                        Text(
                            text = "--",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RlAccent,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "参照物两点过近，请重新标定",
                            fontSize = 12.sp,
                            color = RlSecondary,
                        )
                    } else {
                        val resultMm = targetPx / refPx * settings.refMm
                        Text(
                            text = "约 ${"%.1f".format(resultMm / 10.0)} cm",
                            fontSize = 36.sp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RlAccent,
                            style = RlTabularStyle,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "≈ ${resultMm.roundToInt()} mm · 参照物：${settings.refName} " +
                                formatRulerMm(settings.refMm),
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = RlSecondary,
                            style = RlTabularStyle,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "拖动蓝色圆点可微调物体两端，以十字线中心对准物体端点，结果实时更新",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = RlSecondary,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    RulerActionButton(
                        text = "重新标定参照物",
                        primary = false,
                        enabled = true,
                        onClick = {
                            onCameraStateChange(cameraStateState.value.copy(step = 1))
                        },
                    )
                }
            }

            Text(
                text = "相机测距为估算值：请正对物体，保持参照物与物体在同一平面，斜拍会带来误差。",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, start = 6.dp, end = 6.dp),
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = RlSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// 渲染参照物芯片
/**
 * 可横向滑动的参照物选择芯片。
 *
 * @param text 芯片文字
 * @param selected 是否选中
 * @param onClick 点击回调
 */
@Composable
private fun RulerRefChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) RlAccentSoft else RlPaper)
            .border(1.dp, if (selected) Color.Transparent else RlBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) RlAccent else RlSecondary,
            maxLines = 1,
        )
    }
}

// 渲染操作按钮
/**
 * 摄像头测距操作按钮（52dp 高全圆角）。
 *
 * @param text 按钮文字
 * @param primary 是否主按钮
 * @param enabled 是否可用
 * @param onClick 点击回调
 */
@Composable
private fun RulerActionButton(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(
                when {
                    !enabled -> (if (primary) RlAccent else RlFuncBg).copy(alpha = 0.38f)
                    primary -> RlAccent
                    else -> RlFuncBg
                },
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.55f)
                primary -> Color.White
                else -> RlInk
            },
        )
    }
}

// 返回滑块配色
/**
 * 尺子滑块统一配色（品牌蓝强调）。
 *
 * @return 滑块配色对象
 */
@Composable
private fun RulerSliderColors() = SliderDefaults.colors(
    thumbColor = RlAccent,
    activeTrackColor = RlAccent,
    inactiveTrackColor = RlFuncBg,
)

// 渲染相机预览
/**
 * CameraX 实时预览组件，绑定到当前生命周期并在销毁时解绑。
 *
 * @param modifier 布局修饰符
 */
@Composable
private fun RulerCameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                )
            }.onFailure {
                DiagLog.w("尺子", "相机预览绑定失败：${it.message}")
            }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching {
                if (future.isDone) future.get().unbindAll()
            }
        }
    }
    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}

// 渲染屏幕尺校准弹窗
/**
 * 屏幕尺校准弹窗：以 1 元硬币直径 25 mm 为标准，拖动滑块调整刻度比例。
 *
 * @param initialScale 当前校准比例
 * @param systemDpPerMm 系统默认 dp/mm 比例
 * @param onSave 保存回调，返回新的校准比例
 * @param onDismiss 取消关闭回调
 */
@Composable
private fun RulerCalibrateDialog(
    initialScale: Float,
    systemDpPerMm: Float,
    onSave: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftScale by remember { mutableFloatStateOf(initialScale.coerceIn(0.7f, 1.3f)) }
    val coinDiameterDp = (25f * systemDpPerMm * draftScale).dp
    val percent = (draftScale * 100f).roundToInt()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RlPaper,
        title = {
            Text(
                text = "校准屏幕尺",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = RlInk,
            )
        },
        text = {
            Column {
                Text(
                    text = "把 1 元硬币（直径 25 mm）放在屏幕上的示意圆上，拖动滑块直到圆的大小与硬币一致。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = RlSecondary,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                        .height(230.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(RlBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(coinDiameterDp)
                            .clip(CircleShape)
                            .background(RlAccentSoft)
                            .border(2.dp, RlAccent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "1 元硬币\n25 mm",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = RlAccent,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(RlFuncBg)
                            .clickable {
                                draftScale = (draftScale - 0.05f).coerceIn(0.7f, 1.3f)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "−", fontSize = 19.sp, color = RlInk)
                    }
                    Slider(
                        value = draftScale,
                        onValueChange = { draftScale = it.coerceIn(0.7f, 1.3f) },
                        valueRange = 0.7f..1.3f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                        colors = RulerSliderColors(),
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(RlFuncBg)
                            .clickable {
                                draftScale = (draftScale + 0.05f).coerceIn(0.7f, 1.3f)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "+", fontSize = 19.sp, color = RlInk)
                    }
                }
                Text(
                    text = "当前刻度比例 $percent%",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    fontSize = 12.sp,
                    color = RlSecondary,
                    textAlign = TextAlign.Center,
                    style = RlTabularStyle,
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { draftScale = 1f }) {
                    Text(text = "恢复默认", color = RlSecondary)
                }
                TextButton(onClick = onDismiss) {
                    Text(text = "取消", color = RlSecondary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(Math.round(draftScale * 100f) / 100f) }) {
                Text(text = "保存", color = RlAccent)
            }
        },
    )
}

// 渲染自定义参照物弹窗
/**
 * 自定义参照物弹窗：输入名称与尺寸（mm/cm 可切换），校验后应用并持久化。
 *
 * @param initialName 上次自定义名称
 * @param initialMm 上次自定义尺寸（毫米）
 * @param onSave 保存回调（名称，毫米）
 * @param onDismiss 取消关闭回调
 */
@Composable
private fun RulerCustomRefDialog(
    initialName: String,
    initialMm: Double,
    onSave: (String, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var sizeText by remember {
        mutableStateOf(if (initialMm > 0.0) trimDouble(initialMm) else "")
    }
    var useCm by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RlPaper,
        title = {
            Text(
                text = "自定义参照物",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = RlInk,
            )
        },
        text = {
            Column {
                Text(
                    text = "输入参照物名称与已知尺寸，例如手机短边 71 mm、桌面宽度 120 cm 等。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = RlSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(12) },
                    label = { Text("参照物名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = sizeText,
                        onValueChange = {
                            sizeText = it
                            errorText = ""
                        },
                        label = { Text("参照物尺寸") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(RlFuncBg)
                            .padding(3.dp),
                    ) {
                        RulerMiniUnitButton(
                            text = "mm",
                            selected = !useCm,
                            onClick = { useCm = false },
                        )
                        RulerMiniUnitButton(
                            text = "cm",
                            selected = useCm,
                            onClick = { useCm = true },
                        )
                    }
                }
                if (errorText.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorText,
                        fontSize = 12.sp,
                        color = RlDanger,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = RlSecondary)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val finalName = name.trim().ifEmpty { "自定义参照物" }.take(12)
                    val raw = sizeText.toDoubleOrNull()
                    if (raw == null || raw <= 0.0) {
                        errorText = "请输入大于 0 的参照物尺寸"
                        return@TextButton
                    }
                    var mm = if (useCm) raw * 10.0 else raw
                    mm = Math.round(mm * 10.0) / 10.0
                    if (mm < 0.1 || mm > 100000.0) {
                        errorText = "尺寸需在 0.1 mm ~ 100000 mm 之间"
                        return@TextButton
                    }
                    onSave(finalName, mm)
                },
            ) {
                Text(text = "保存并使用", color = RlAccent)
            }
        },
    )
}

// 渲染自定义参照物单位按钮
/**
 * 自定义参照物弹窗中的单位切换小按钮。
 *
 * @param text 按钮文字
 * @param selected 是否选中
 * @param onClick 点击回调
 */
@Composable
private fun RulerMiniUnitButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) RlPaper else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) RlInk else RlSecondary,
        )
    }
}

// 解析系统默认 dp/mm 比例
/**
 * 根据屏幕 xdpi 与 density 计算系统默认每毫米对应多少 dp。
 *
 * @param context 应用上下文
 * @return 系统默认 dp/mm，异常时回退 2.6
 */
private fun resolveSystemDpPerMm(context: Context): Float {
    val dm = context.resources.displayMetrics
    val xdpi = if (dm.xdpi > 0f) dm.xdpi else dm.densityDpi.toFloat()
    val value = xdpi / 25.4f / dm.density
    return if (value.isFinite() && value > 0.5f) value else 2.6f
}

// 计算归一化两点像素距离
/**
 * 计算归一化坐标系中两点在实际像素下的欧氏距离。
 *
 * @param a 端点 A（0~1000 归一化坐标）
 * @param b 端点 B（0~1000 归一化坐标）
 * @param widthPx 取景框宽度（像素）
 * @param heightPx 取景框高度（像素）
 * @return 像素距离
 */
private fun distanceNormalizedPx(a: Offset, b: Offset, widthPx: Float, heightPx: Float): Float {
    val dx = (a.x - b.x) / 1000f * widthPx
    val dy = (a.y - b.y) / 1000f * heightPx
    return sqrt(dx * dx + dy * dy)
}

// 格式化参照物尺寸
/**
 * 把毫米尺寸格式化为最多一位小数的文本。
 *
 * @param mm 尺寸（毫米）
 * @return 例如 85.6 mm / 210 mm
 */
private fun formatRulerMm(mm: Double): String {
    val rounded = Math.round(mm * 10.0) / 10.0
    return "${trimDouble(rounded)} mm"
}

// 去除浮点末尾零
/**
 * 把浮点数格式化为不带多余末尾零的字符串。
 *
 * @param value 数值
 * @return 文本
 */
private fun trimDouble(value: Double): String {
    return if (value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        "%.1f".format(value)
    }
}

// 端点大小档位文字
/**
 * 把端点大小 dp 映射为档位文字（很小/小/中/大/很大）。
 *
 * @param sizeDp 端点视觉直径（dp）
 * @return 档位文字
 */
private fun handleSizeLabel(sizeDp: Float): String {
    return when {
        sizeDp <= 18f -> "很小"
        sizeDp <= 24f -> "小"
        sizeDp <= 30f -> "中"
        sizeDp <= 38f -> "大"
        else -> "很大"
    }
}
