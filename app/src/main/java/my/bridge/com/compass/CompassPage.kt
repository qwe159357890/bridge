package my.bridge.com.compass

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import my.bridge.com.location.LocationHelper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 页面背景（浅暖纸色）。 */
private val CpBackground = Color(0xFFF7F3EA)

/** 表盘与信息卡底色。 */
private val CpPaper = Color(0xFFFFFDF8)

/** 卡片与描边色。 */
private val CpBorder = Color(0xFFE8E0D2)

/** 主要文字墨色。 */
private val CpInk = Color(0xFF23211D)

/** 次要文字灰色。 */
private val CpSecondary = Color(0xFF8B8478)

/** 品牌蓝强调色。 */
private val CpAccent = Color(0xFF1A6EE8)

/** 浅蓝底。 */
private val CpAccentSoft = Color(0xFFE7EFFF)

/** 功能浅灰暖底。 */
private val CpFuncBg = Color(0xFFEDE7DB)

/** 北向与低精度警示红。 */
private val CpDanger = Color(0xFFD9534F)

/** 中精度与倾斜警示橙。 */
private val CpWarn = Color(0xFFE69138)

/** 低精度提示横幅浅橙底。 */
private val CpWarnSoft = Color(0xFFFDF3E4)

/** 高精度与已放平绿色。 */
private val CpGood = Color(0xFF2E9E6B)

/** 等宽数字文字样式。 */
private val CpTabularStyle = TextStyle(fontFeatureSettings = "tnum")

/** 表盘方位文字布局缓存条目。 */
private data class CompassLabelItem(
    val layout: TextLayoutResult,
    val angle: Float,
)

/** 定位与磁偏角结果。 */
private data class CompassGeo(
    val hasLocation: Boolean = false,
    val declination: Float = 0f,
)

// 渲染指南针全屏页面
/**
 * 指南针全屏页面（工具页「指南针」宫格进入的全屏覆盖层）。
 *
 * 顶部为圆形罗盘（60 个 5° 刻度、北/东/南/西与 30° 数字标注、红色北向箭头），
 * 中心显示真北度数、八方位名称与「真北」标记；下方显示磁力计精度状态、
 * 低精度校准横幅、水平气泡与真北校正/定位状态卡片。
 *
 * 方向传感器优先使用 TYPE_ROTATION_VECTOR，缺失时回退加速度计 + 磁力计；
 * 使用已授权的定位获取磁偏角，把磁北校正为真北；页面关闭时注销全部传感器监听。
 */
@Composable
fun CompassPage() {
    val context = LocalContext.current
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val rotationSensor = remember { sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val magneticSensor = remember { sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) }
    val accelerometerSensor = remember { sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val sensorsSupported = rotationSensor != null || (magneticSensor != null && accelerometerSensor != null)

    var magneticHeading by remember { mutableFloatStateOf(0f) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }
    var tiltDeg by remember { mutableFloatStateOf(0f) }
    var gravityX by remember { mutableFloatStateOf(0f) }
    var gravityY by remember { mutableFloatStateOf(0f) }
    var geo by remember { mutableStateOf(CompassGeo()) }
    var showCalibrateDialog by remember { mutableStateOf(false) }

    // 读取定位并计算磁偏角（用于把磁北校正为真北）
    LaunchedEffect(Unit) {
        if (!LocationHelper.hasPermission(context)) {
            geo = CompassGeo(false, 0f)
            return@LaunchedEffect
        }
        val fix = runCatching {
            withContext(Dispatchers.IO) {
                LocationHelper.getLocation(context, "coarse", 2500L)
            }
        }.getOrNull()
        if (fix != null) {
            val field = GeomagneticField(
                fix.latitude.toFloat(),
                fix.longitude.toFloat(),
                (fix.altitudeMeters ?: 0.0).toFloat(),
                System.currentTimeMillis(),
            )
            geo = CompassGeo(true, field.declination)
        } else {
            geo = CompassGeo(false, 0f)
        }
    }

    // 注册方向与加速度传感器监听，页面销毁时全部注销
    DisposableEffect(Unit) {
        if (sensorManager == null || !sensorsSupported) {
            onDispose { }
        } else {
            val rotationMatrix = FloatArray(9)
            val orientation = FloatArray(3)
            val accelValues = FloatArray(3)
            val magValues = FloatArray(3)
            val hasAccelMag = booleanArrayOf(false, false)
            val gravityFiltered = floatArrayOf(0f, 0f, 9.81f)
            val hasGravity = booleanArrayOf(false)
            val smoothMag = floatArrayOf(0f)

            val listener = object : SensorEventListener {
                // 处理传感器数据变化
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_ROTATION_VECTOR -> {
                            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                            SensorManager.getOrientation(rotationMatrix, orientation)
                            val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                            smoothMag[0] = smoothAngle(
                                smoothMag[0],
                                normalizeAngle(azimuth),
                                0.18f,
                            )
                            magneticHeading = smoothMag[0]
                        }
                        Sensor.TYPE_MAGNETIC_FIELD -> {
                            System.arraycopy(event.values, 0, magValues, 0, 3)
                            hasAccelMag[1] = true
                            accuracy = event.accuracy
                            if (rotationSensor == null && hasAccelMag[0] && hasAccelMag[1]) {
                                if (SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magValues)) {
                                    SensorManager.getOrientation(rotationMatrix, orientation)
                                    val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                                    smoothMag[0] = smoothAngle(
                                        smoothMag[0],
                                        normalizeAngle(azimuth),
                                        0.18f,
                                    )
                                    magneticHeading = smoothMag[0]
                                }
                            }
                        }
                        Sensor.TYPE_ACCELEROMETER -> {
                            System.arraycopy(event.values, 0, accelValues, 0, 3)
                            hasAccelMag[0] = true
                            val alpha = 0.8f
                            if (!hasGravity[0]) {
                                System.arraycopy(event.values, 0, gravityFiltered, 0, 3)
                                hasGravity[0] = true
                            } else {
                                for (i in 0..2) {
                                    gravityFiltered[i] = gravityFiltered[i] * alpha +
                                        event.values[i] * (1f - alpha)
                                }
                            }
                            val gx = gravityFiltered[0]
                            val gy = gravityFiltered[1]
                            val gz = gravityFiltered[2]
                            val magnitude = sqrt(gx * gx + gy * gy + gz * gz)
                            if (magnitude > 0.1f) {
                                val zNorm = (gz / 9.81f).coerceIn(-1f, 1f)
                                tiltDeg = Math.toDegrees(acos(zNorm.toDouble())).toFloat()
                                gravityX = (gx / 9.81f).coerceIn(-1f, 1f)
                                gravityY = (gy / 9.81f).coerceIn(-1f, 1f)
                            }
                            if (rotationSensor == null && hasAccelMag[0] && hasAccelMag[1]) {
                                if (SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magValues)) {
                                    SensorManager.getOrientation(rotationMatrix, orientation)
                                    val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                                    smoothMag[0] = smoothAngle(
                                        smoothMag[0],
                                        normalizeAngle(azimuth),
                                        0.18f,
                                    )
                                    magneticHeading = smoothMag[0]
                                }
                            }
                        }
                    }
                }

                // 处理传感器精度变化
                override fun onAccuracyChanged(sensor: Sensor?, newAccuracy: Int) {
                    if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR ||
                        sensor?.type == Sensor.TYPE_MAGNETIC_FIELD
                    ) {
                        accuracy = newAccuracy
                    }
                }
            }

            val registered = ArrayList<Sensor>()
            if (rotationSensor != null) {
                sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
                registered.add(rotationSensor)
            } else if (magneticSensor != null) {
                sensorManager.registerListener(listener, magneticSensor, SensorManager.SENSOR_DELAY_UI)
                registered.add(magneticSensor)
            }
            if (accelerometerSensor != null) {
                sensorManager.registerListener(listener, accelerometerSensor, SensorManager.SENSOR_DELAY_UI)
                registered.add(accelerometerSensor)
            }
            onDispose {
                registered.forEach { sensorManager.unregisterListener(listener, it) }
            }
        }
    }

    val declination = if (geo.hasLocation) geo.declination else 0f
    val displayHeading = normalizeAngle(magneticHeading + declination)
    val level = tiltDeg <= 2f
    val lowAccuracy = sensorsSupported && accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
    val accuracyLabel = when {
        !sensorsSupported -> "不支持"
        accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "高"
        accuracy == SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "中"
        else -> "低"
    }
    val accuracyColor = when {
        !sensorsSupported -> CpDanger
        accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> CpGood
        accuracy == SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> CpWarn
        else -> CpDanger
    }
    val northStatusText = if (geo.hasLocation) "已用定位校正真北" else "未获取定位，按磁北显示"

    BackHandler {
        CompassUiState.close()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CpBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CompassTopBar(
                onBack = { CompassUiState.close() },
                onCalibrate = { showCalibrateDialog = true },
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val dialSize = minOf(300.dp, maxWidth * 0.84f)
                    CompassDial(
                        heading = displayHeading.toDouble(),
                        dialSize = dialSize,
                    )
                }

                // 精度与真北状态行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accuracyColor),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "磁力计精度 $accuracyLabel",
                        fontSize = 12.sp,
                        color = CpSecondary,
                    )
                    Text(
                        text = " · ",
                        fontSize = 12.sp,
                        color = CpSecondary,
                    )
                    Text(
                        text = northStatusText,
                        fontSize = 12.sp,
                        color = CpSecondary,
                    )
                }

                if (lowAccuracy) {
                    CompassCalibrationBanner(
                        onView = { showCalibrateDialog = true },
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                }

                // 水平气泡与真北校正信息卡
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 18.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(CpPaper)
                            .border(1.dp, CpBorder, RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(CpFuncBg)
                                    .border(1.dp, CpBorder, CircleShape),
                            ) {
                                CompassLevelBubble(
                                    gravityX = gravityX,
                                    gravityY = gravityY,
                                    level = level,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (level) "手机已放平" else "请放平手机",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CpInk,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (level) {
                                        "水平气泡居中，方向读数更准确"
                                    } else {
                                        "倾斜 ${tiltDeg.roundToInt()}°，尽量让手机保持水平"
                                    },
                                    fontSize = 11.sp,
                                    color = CpSecondary,
                                )
                            }
                            Text(
                                text = "${tiltDeg.roundToInt()}°",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CpAccent,
                                style = CpTabularStyle,
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = CpBorder.copy(alpha = 0.75f),
                            thickness = 1.dp,
                        )
                        CompassMetaRow(
                            label = "真北校正",
                            value = if (geo.hasLocation) {
                                "磁偏角 ${"%.1f".format(declination)}°（定位校正）"
                            } else {
                                "未获取定位，按磁北显示"
                            },
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        CompassMetaRow(
                            label = "定位状态",
                            value = if (geo.hasLocation) "已启用" else "未启用",
                            valueColor = if (geo.hasLocation) CpGood else CpSecondary,
                        )
                    }
                    Text(
                        text = "提示：远离磁铁、金属桌面和音箱，方向更准确。",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        fontSize = 11.sp,
                        color = CpSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showCalibrateDialog) {
        CompassCalibrateDialog(onDismiss = { showCalibrateDialog = false })
    }
}

// 渲染指南针顶部标题栏
/**
 * 指南针顶部标题栏（返回按钮、标题与右侧校准入口）。
 *
 * @param onBack 点击返回回调
 * @param onCalibrate 点击校准回调
 */
@Composable
private fun CompassTopBar(onBack: () -> Unit, onCalibrate: () -> Unit) {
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
                tint = CpInk,
            )
        }
        Text(
            text = "指南针",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = CpInk,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = "校准",
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = CpAccent,
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onCalibrate)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

// 渲染圆形罗盘
/**
 * 圆形罗盘：旋转表盘（刻度、方位数字、红色北向箭头）与固定顶部指针，
 * 中心显示真北度数、八方位名称与「真北」标记。
 *
 * @param heading 真北方向角（0~360 度）
 * @param dialSize 表盘直径
 */
@Composable
private fun CompassDial(heading: Double, dialSize: Dp) {
    val textMeasurer = rememberTextMeasurer()
    val unitDp = dialSize.value / 300f
    val labels = remember(dialSize) {
        (0 until 12).map { index ->
            val degree = index * 30
            val cardinal = degree % 90 == 0
            val labelText = when (degree) {
                0 -> "北"
                90 -> "东"
                180 -> "南"
                270 -> "西"
                else -> degree.toString()
            }
            val style = TextStyle(
                color = when {
                    degree == 0 -> CpDanger
                    cardinal -> CpInk
                    else -> CpSecondary
                },
                fontSize = ((if (cardinal) 15f else 10.5f) * unitDp).sp,
                fontWeight = if (cardinal) FontWeight.SemiBold else FontWeight.Medium,
            )
            CompassLabelItem(
                layout = textMeasurer.measure(text = labelText, style = style),
                angle = degree.toFloat(),
            )
        }
    }
    val direction = compassDirectionName(heading)

    Box(
        modifier = Modifier
            .size(dialSize)
            .shadow(elevation = 12.dp, shape = CircleShape, clip = false)
            .background(CpPaper, CircleShape)
            .border(1.dp, CpBorder, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val unit = size.minDimension / 300f
            val center = Offset(size.width / 2f, size.height / 2f)
            val minorColor = Color(0xFFB4AC9F)

            rotate(degrees = -heading.toFloat(), pivot = center) {
                // 外圈 5° 刻度：每 30° 长刻度并标注，15° 中刻度
                for (i in 0 until 72) {
                    val angle = i * 5f
                    val isLabelTick = i % 6 == 0
                    val isMidTick = i % 3 == 0
                    val outer = compassPolar(center, 134f * unit, angle)
                    val inner = compassPolar(
                        center,
                        (if (isLabelTick) 121f else if (isMidTick) 126f else 129f) * unit,
                        angle,
                    )
                    drawLine(
                        color = if (isLabelTick) CpInk else minorColor,
                        start = outer,
                        end = inner,
                        strokeWidth = (if (isLabelTick) 1.9f else if (isMidTick) 1.3f else 0.9f) * unit,
                        cap = StrokeCap.Round,
                    )
                }
                // 方位与角度标注随表盘旋转
                labels.forEach { item ->
                    val pos = compassPolar(center, 103f * unit, item.angle)
                    drawText(
                        textLayoutResult = item.layout,
                        topLeft = Offset(
                            x = pos.x - item.layout.size.width / 2f,
                            y = pos.y - item.layout.size.height / 2f,
                        ),
                    )
                }
                // 北向红色箭头位于表盘 0° 处随表盘旋转
                val northArrow = Path().apply {
                    moveTo(center.x, center.y - 140f * unit)
                    lineTo(center.x + 9f * unit, center.y - 123f * unit)
                    lineTo(center.x - 9f * unit, center.y - 123f * unit)
                    close()
                }
                drawPath(northArrow, color = CpDanger)
            }
        }

        // 固定顶部红色指针
        Canvas(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 2.dp)
                .size(width = 14.dp, height = 12.dp),
        ) {
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2f, size.height)
                close()
            }
            drawPath(path, color = CpDanger)
        }

        // 中心数字读数与方位
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${pad3(heading)}°",
                fontSize = 42.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.SemiBold,
                color = CpInk,
                style = CpTabularStyle,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = direction,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = CpInk,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(CpAccentSoft)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "真北",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CpAccent,
                )
            }
        }
    }
}

// 渲染水平气泡
/**
 * 绘制水平气泡：固定十字准星、虚线目标环与随重力偏移的实心气泡。
 *
 * @param gravityX X 方向重力分量（-1~1）
 * @param gravityY Y 方向重力分量（-1~1）
 * @param level 是否已放平
 * @param modifier 布局修饰符
 */
@Composable
private fun CompassLevelBubble(
    gravityX: Float,
    gravityY: Float,
    level: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val sizePx = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxOffset = sizePx * 0.20f
        val bubbleCenter = Offset(
            x = center.x - gravityX * maxOffset,
            y = center.y + gravityY * maxOffset,
        )
        // 虚线目标环
        drawCircle(
            color = if (level) CpGood else CpWarn,
            radius = sizePx * 0.185f,
            center = center,
            style = Stroke(
                width = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f),
            ),
        )
        // 气泡本体
        drawCircle(
            color = if (level) CpAccent else CpWarn,
            radius = sizePx * 0.125f,
            center = bubbleCenter,
        )
        drawCircle(
            color = CpPaper,
            radius = sizePx * 0.125f,
            center = bubbleCenter,
            style = Stroke(width = 2.dp.toPx()),
        )
        // 固定十字准星覆盖在气泡上方，方便对齐中心
        val inset = 3.dp.toPx()
        val lineColor = CpInk.copy(alpha = 0.48f)
        drawLine(
            color = lineColor,
            start = Offset(center.x, inset),
            end = Offset(center.x, size.height - inset),
            strokeWidth = 1.6.dp.toPx(),
        )
        drawLine(
            color = lineColor,
            start = Offset(inset, center.y),
            end = Offset(size.width - inset, center.y),
            strokeWidth = 1.6.dp.toPx(),
        )
    }
}

// 渲染低精度校准提示横幅
/**
 * 磁力计精度偏低时显示的校准提示横幅。
 *
 * @param onView 点击查看校准方法
 * @param modifier 布局修饰符
 */
@Composable
private fun CompassCalibrationBanner(
    onView: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CpWarnSoft)
            .border(1.dp, Color(0xFFF2D9AE), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(CpWarn),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "!",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        Text(
            text = "磁力计精度偏低，请缓慢画 8 字校准",
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = Color(0xFF8A5A16),
        )
        Text(
            text = "查看",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF8A5A16),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onView)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

// 渲染信息卡的一行
/**
 * 信息卡中的「标签 + 值」单行。
 *
 * @param label 左侧标签
 * @param value 右侧值
 * @param valueColor 右侧值的颜色
 */
@Composable
private fun CompassMetaRow(
    label: String,
    value: String,
    valueColor: Color = CpInk,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, fontSize = 12.sp, color = CpSecondary)
        Text(
            text = value,
            fontSize = 12.sp,
            color = valueColor,
            style = CpTabularStyle,
        )
    }
}

// 渲染指南针校准弹窗
/**
 * 指南针 8 字校准说明弹窗（含无限符号路径示意）。
 *
 * @param onDismiss 关闭弹窗回调
 */
@Composable
private fun CompassCalibrateDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CpPaper,
        title = {
            Text(
                text = "指南针校准",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = CpInk,
            )
        },
        text = {
            Column {
                Text(
                    text = "手持手机，在空中缓慢画 8 字形 3~5 次，让磁力计重新校准。尽量远离磁铁、金属桌面与音箱等干扰源。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = CpSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CpBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(90.dp)
                            .padding(horizontal = 16.dp),
                    ) {
                        val width = size.width
                        val height = size.height
                        val path = Path().apply {
                            moveTo(width * 0.18f, height * 0.5f)
                            cubicTo(
                                width * 0.18f, height * 0.12f,
                                width * 0.44f, height * 0.12f,
                                width * 0.5f, height * 0.5f,
                            )
                            cubicTo(
                                width * 0.56f, height * 0.88f,
                                width * 0.82f, height * 0.88f,
                                width * 0.82f, height * 0.5f,
                            )
                            cubicTo(
                                width * 0.82f, height * 0.12f,
                                width * 0.56f, height * 0.12f,
                                width * 0.5f, height * 0.5f,
                            )
                            cubicTo(
                                width * 0.44f, height * 0.88f,
                                width * 0.18f, height * 0.88f,
                                width * 0.18f, height * 0.5f,
                            )
                            close()
                        }
                        drawPath(
                            path = path,
                            color = CpAccent,
                            style = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(8.dp.toPx(), 6.dp.toPx()),
                                    0f,
                                ),
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "知道了", color = CpAccent)
            }
        },
    )
}

// 归一化角度到 0~360
/**
 * 把角度归一化到 [0, 360) 区间。
 *
 * @param angle 原始角度（度）
 * @return 归一化角度
 */
private fun normalizeAngle(angle: Float): Float {
    val value = angle % 360f
    return if (value < 0f) value + 360f else value
}

// 平滑圆周角度
/**
 * 按最短旋转方向对角度做低通平滑，避免 359° 与 0° 之间跳变。
 *
 * @param current 当前平滑角度
 * @param target 最新传感器角度
 * @param factor 平滑系数（0~1）
 * @return 平滑后的角度
 */
private fun smoothAngle(current: Float, target: Float, factor: Float): Float {
    var diff = target - current
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return normalizeAngle(current + diff * factor)
}

// 计算罗盘表盘圆上坐标
/**
 * 计算罗盘圆上指定角度与半径处的坐标（0 度在顶部，顺时针增加）。
 *
 * @param center 圆心坐标
 * @param radius 半径（像素）
 * @param angleDeg 角度（度，0 度在顶部顺时针）
 * @return 对应坐标
 */
private fun compassPolar(center: Offset, radius: Float, angleDeg: Float): Offset {
    val rad = (angleDeg - 90f) * PI.toFloat() / 180f
    return Offset(
        x = center.x + radius * cos(rad),
        y = center.y + radius * sin(rad),
    )
}

// 角度转八方位中文名
/**
 * 把方位角转换为八方位中文名称。
 *
 * @param heading 方位角（度）
 * @return 北/东北/东/东南/南/西南/西/西北
 */
private fun compassDirectionName(heading: Double): String {
    val names = listOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
    val normalized = ((heading % 360.0) + 360.0) % 360.0
    val index = ((normalized / 45.0).roundToInt() % 8 + 8) % 8
    return names[index]
}

// 三位补零角度文本
/**
 * 把方位角格式化为三位数字字符串（如 035）。
 *
 * @param heading 方位角（度）
 * @return 三位字符串
 */
private fun pad3(heading: Double): String {
    val value = Math.round(((heading % 360.0) + 360.0) % 360.0) % 360
    return if (value >= 100) value.toString() else if (value >= 10) "0$value" else "00$value"
}
