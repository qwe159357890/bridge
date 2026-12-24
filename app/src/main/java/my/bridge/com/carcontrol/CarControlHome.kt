package my.bridge.com.carcontrol

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.bridge.com.R

/**
 * 车控助手首页（纯原生 Compose 复刻 HTML 原型首页）。
 *
 * 包含顶部胶囊导航、标语与吉祥物、解锁状态车辆（浮动/轮毂/车灯光斑）、
 * 锁车文字、油量行、三圆按钮、空调卡、提示胶囊、快捷按钮、数据卡。
 */
@Composable
internal fun CarControlHomePage(
    unlocked: Boolean,
    acTemp: Int,
    quickStates: List<Boolean>,
    onToggleLock: () -> Unit,
    onAcMinus: () -> Unit,
    onAcPlus: () -> Unit,
    onToggleQuick: (Int) -> Unit,
    scrollState: androidx.compose.foundation.ScrollState,
    showToast: (String) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        CarControlBackground(page = CarControlTab.Home)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            HomeNavPill()
            HomeHero(unlocked = unlocked)

            // 锁车 / 解锁状态文字
            Text(
                text = if (unlocked) "已解锁" else "已锁车",
                color = if (unlocked) Color(0xFF0A9C62) else Color(0xFF4A4145),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 29.sp,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )

            // 油量提示行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "☆", color = Color(0xFFB9AEA8), fontSize = 13.sp, lineHeight = 16.sp)
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "15% 油 · 还能跑 103 km",
                    color = Color(0xFF7E7679),
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                )
            }

            // 三圆按钮行（定位 / 解锁 / 闪灯鸣笛）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeSideCircleButton(
                    iconRes = R.drawable.cc_ic_pin_home,
                    contentDescription = "定位车辆",
                    onClick = { showToast("正在定位车辆…") },
                )
                Spacer(modifier = Modifier.width(24.dp))
                HomeMainCircleButton(unlocked = unlocked, onClick = onToggleLock)
                Spacer(modifier = Modifier.width(24.dp))
                HomeSideCircleButton(
                    iconRes = R.drawable.cc_ic_dash_home,
                    contentDescription = "闪灯鸣笛",
                    onClick = { showToast("已闪灯鸣笛，方便找车") },
                )
            }

            // 卡片区
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 100.dp),
            ) {
                HomeAcCard(
                    acTemp = acTemp,
                    onMinus = onAcMinus,
                    onPlus = onAcPlus,
                    onClose = { showToast("空调已关闭（原型演示）") },
                    onHandleClick = { showToast("拖动或用加减调整温度") },
                )
                HomeTipPills()
                HomeQuickRow(
                    states = quickStates,
                    onToggle = onToggleQuick,
                    onAllClick = { showToast("全部车控（原型演示）") },
                )
                HomeMetricCard()
            }
        }
    }
}

// 首页顶部胶囊导航（车型 + 离线时间 + 五色点 + 加号）
@Composable
private fun HomeNavPill() {
    val dotColors = listOf(
        Color(0xFF3A5BD9),
        Color(0xFFE86A96),
        Color(0xFF56B8E8),
        Color(0xFF58C37E),
        Color(0xFF4E6BD8),
    )
    Row(
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 5.dp)
            .fillMaxWidth()
            .height(56.dp)
            .shadow(6.dp, RoundedCornerShape(26.dp))
            .background(Color.White.copy(alpha = 0.62f), RoundedCornerShape(26.dp))
            .padding(start = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "瑞虎 5x",
                color = CcColors.Ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 21.sp,
            )
            Row(
                modifier = Modifier.padding(top = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(Color(0xFFF0704E), CircleShape),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "离线 · 12-16 18:15",
                    color = CcColors.TextGrey,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            dotColors.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .background(Color.White.copy(alpha = 0.85f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(color, CircleShape),
                    )
                }
            }
            Spacer(modifier = Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(Color.White, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "＋",
                    color = CcColors.TextBody,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

// 负上边距布局修饰（还原 CSS margin-top:-18px 对后续布局的影响）
private fun Modifier.negativeTopMargin(topDp: Dp): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shift = topDp.roundToPx()
    layout(placeable.width, (placeable.height - shift).coerceAtLeast(0)) {
        placeable.place(0, -shift)
    }
}

// 首页主视觉：标语 + 吉祥物 + 车辆（解锁浮动/轮毂旋转/车灯光斑）
@Composable
private fun HomeHero(unlocked: Boolean) {
    val infinite = rememberInfiniteTransition(label = "homeHero")
    // 车辆上下浮动：0 → -4dp → 0，3.2s 一个来回
    val floatY by infinite.animateFloat(
        initialValue = 0f,
        targetValue = -4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "carFloat",
    )
    // 车灯光斑呼吸：0.45 → 1 → 0.45，1.8s
    val beamPulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "beamPulse",
    )
    // 轮毂旋转：0 → 360°，0.85s 线性无限旋转
    val wheelAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wheelSpin",
    )
    // 车灯光斑显隐：解锁淡入、上锁淡出（0.5s）
    val beamVisible = remember { Animatable(0f) }
    LaunchedEffect(unlocked) {
        beamVisible.animateTo(if (unlocked) 1f else 0f, tween(500))
    }
    // 轮毂显隐：解锁淡入 0.5s，上锁瞬间隐藏
    val wheelVisible = remember { Animatable(0f) }
    LaunchedEffect(unlocked) {
        if (unlocked) {
            wheelVisible.animateTo(1f, tween(500))
        } else {
            wheelVisible.snapTo(0f)
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 10.dp),
        ) {
            // 标语（左）+ 吉祥物（右）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "软软出发\n去见喜欢的人",
                    color = Color(0xFF3A3436),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.8.sp,
                    letterSpacing = 0.5.sp,
                )
                Image(
                    painter = painterResource(R.drawable.cc_mascot),
                    contentDescription = "云朵吉祥物",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.Top)
                        .offset(y = (-2).dp)
                        .width(48.dp)
                        .height(49.7.dp),
                )
            }

            // 车图容器：230dp 宽，向上叠压 18dp
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 0.dp)
                    .width(230.dp)
                    .height(143.24.dp)
                    .negativeTopMargin(18.dp)
                    .graphicsLayer {
                        translationY = if (unlocked) floatY * density else 0f
                    },
            ) {
                // 常驻柔和投影 + 解锁暖色光晕
                Canvas(modifier = Modifier.matchParentSize()) {
                    softGlow(
                        cx = size.width * 0.5f,
                        cy = size.height * 0.84f,
                        rx = size.width * 0.44f,
                        ry = size.height * 0.20f,
                        color = Color(0xFFD66E96),
                        alpha = 0.22f,
                    )
                    if (unlocked) {
                        softGlow(
                            cx = size.width * 0.5f,
                            cy = size.height * 0.58f,
                            rx = size.width * 0.52f,
                            ry = size.height * 0.50f,
                            color = Color(0xFFFFB46E),
                            alpha = 0.35f,
                        )
                    }
                }
                // 车图：锁车 saturate(.95)，解锁 brightness(1.07)
                val colorMatrix = remember(unlocked) {
                    if (unlocked) {
                        ColorMatrix().apply { setToScale(1.07f, 1.07f, 1.07f, 1f) }
                    } else {
                        ColorMatrix().apply { setToSaturation(0.95f) }
                    }
                }
                Image(
                    painter = painterResource(R.drawable.cc_car),
                    contentDescription = "粉色小车",
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.colorMatrix(colorMatrix),
                    modifier = Modifier.fillMaxSize(),
                )
                // 解锁态：叠加旋转轮毂（前轮 + 后轮），上锁立即隐藏
                Canvas(modifier = Modifier.matchParentSize()) {
                    val alpha = wheelVisible.value
                    if (alpha > 0f) {
                        val angle = wheelAngle
                        drawHubWheel(
                            center = Offset(size.width * 0.395f, size.height * 0.858f),
                            diameter = 31.dp.toPx(),
                            angle = angle,
                            alpha = alpha * 0.96f,
                        )
                        drawHubWheel(
                            center = Offset(size.width * 0.90f, size.height * 0.636f),
                            diameter = 29.dp.toPx(),
                            angle = angle,
                            alpha = alpha * 0.85f,
                        )
                    }
                }
            }
        }

        // 解锁态：车头两侧暖色灯光光斑（覆盖在车图上方）
        Canvas(modifier = Modifier.matchParentSize()) {
            val vis = beamVisible.value
            if (vis > 0f) {
                val pulse = beamPulse
                val rx = 46.dp.toPx()
                val ry = 24.dp.toPx()
                val offsetX = 44.dp.toPx() + rx
                val cy = size.height * 0.56f + ry
                // 左侧光斑
                softGlow(offsetX, cy, rx, ry, Color(0xFFFFE496), 0.85f * vis * pulse)
                softGlow(offsetX, cy, rx * 0.55f, ry * 0.55f, Color(0xFFFFD278), 0.45f * vis * pulse)
                // 右侧光斑
                val rxRight = size.width - offsetX
                softGlow(rxRight, cy, rx, ry, Color(0xFFFFE496), 0.85f * vis * pulse)
                softGlow(rxRight, cy, rx * 0.55f, ry * 0.55f, Color(0xFFFFD278), 0.45f * vis * pulse)
            }
        }
    }
}

// 绘制旋转轮毂（12 段明暗相间的辐条 + 中心银盖 + 深色外圈）
private fun DrawScope.drawHubWheel(
    center: Offset,
    diameter: Float,
    angle: Float,
    alpha: Float,
) {
    if (alpha <= 0f) return
    val borderWidth = 3.dp.toPx()
    val outerRadius = diameter / 2f
    val fillRadius = outerRadius - borderWidth * 0.5f
    // 12 段明暗相间的辐条色标（每段 30°，首尾双色标保证硬边）
    val colorStops = Array(24) { index ->
        val segment = index / 2
        val stop = if (index % 2 == 0) segment / 12f else (segment + 1) / 12f
        val color = if (segment % 2 == 0) Color(0xFFB7BEC9) else Color(0xFF4D5058)
        stop to color
    }
    rotate(degrees = angle, pivot = center) {
        drawCircle(
            brush = Brush.sweepGradient(
                *colorStops,
                center = center,
            ),
            radius = fillRadius,
            center = center,
            alpha = alpha,
        )
        // 中心银盖（对应 radial-gradient 中心 20% 高光）
        drawCircle(
            color = Color(0xFFDFE3EA),
            radius = fillRadius * 0.28f,
            center = center,
            alpha = alpha,
        )
    }
    // 外圈深色描边
    drawCircle(
        color = Color(0xFF23222A),
        radius = outerRadius - borderWidth * 0.5f,
        center = center,
        style = Stroke(width = borderWidth),
        alpha = alpha,
    )
}

// 首页侧圆按钮（定位 / 闪灯鸣笛）
@Composable
private fun HomeSideCircleButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .pressClickable(scale = 0.92f, onClick = onClick)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFBF0F3), Color(0xFFF6D6DF))),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = Color.Unspecified,
            modifier = Modifier.size(20.dp),
        )
    }
}

// 首页中央主圆按钮（解锁 / 上锁）
@Composable
private fun HomeMainCircleButton(unlocked: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(100.dp)
            .pressClickable(scale = 0.95f, onClick = onClick)
            .shadow(14.dp, CircleShape)
            .clip(CircleShape)
            .drawBehind {
                // 径向渐变：顶部亮粉 → 中部粉 → 底部玫红
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to Color(0xFFFFB6CB),
                            0.46f to Color(0xFFFF7FA5),
                            1f to Color(0xFFE4517D),
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.30f),
                        radius = size.width * 0.72f,
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (unlocked) "上锁" else "解锁",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 5.sp,
            lineHeight = 22.sp,
            modifier = Modifier.offset(x = 2.5.dp),
        )
    }
}

// 首页空调卡（标题、温度加减、关闭、温度滑块、刻度）
@Composable
private fun HomeAcCard(
    acTemp: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onClose: () -> Unit,
    onHandleClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(4.dp, RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.88f), RoundedCornerShape(22.dp))
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column {
                Text(
                    text = "空调",
                    color = CcColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp,
                )
                Text(
                    text = "已开启 · ${acTemp}°C",
                    color = CcColors.TextGrey,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AcStepButton(text = "−", onClick = onMinus)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "${acTemp}°C",
                    color = CcColors.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 21.sp,
                    modifier = Modifier.width(46.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                AcStepButton(text = "＋", onClick = onPlus)
                Spacer(modifier = Modifier.width(10.dp))
                // 关闭按钮：粉色渐变胶囊
                Box(
                    modifier = Modifier
                        .pressClickable(scale = 0.95f, onClick = onClose)
                        .shadow(4.dp, RoundedCornerShape(999.dp))
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFF9839E), Color(0xFFE4517D))),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 15.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "关闭",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp,
                    )
                }
            }
        }
        HomeAcSlider(acTemp = acTemp, onHandleClick = onHandleClick)
    }
}

// 空调温度步进圆钮（− / ＋）
@Composable
private fun AcStepButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .pressClickable(scale = 0.9f, onClick = onClick)
            .clip(CircleShape)
            .background(Color(0xFFF4E5EC), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = CcColors.TextBody,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 18.sp,
        )
    }
}

// 空调温度滑块（轨道、渐变填充、白色拖柄、三段刻度文字）
@Composable
private fun HomeAcSlider(acTemp: Int, onHandleClick: () -> Unit) {
    val fraction by animateFloatAsState(
        targetValue = (acTemp - 16) / 16f,
        animationSpec = tween(180),
        label = "acFraction",
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(26.dp),
    ) {
        val trackWidth = maxWidth
        // 轨道底色
        Box(
            modifier = Modifier
                .offset(y = 6.dp)
                .fillMaxWidth()
                .height(8.dp)
                .background(Color(0xFFF4DDE4), RoundedCornerShape(5.dp)),
        )
        // 已选温度渐变填充
        Box(
            modifier = Modifier
                .offset(y = 6.dp)
                .width(trackWidth * fraction)
                .height(8.dp)
                .background(
                    Brush.horizontalGradient(listOf(Color(0xFFF9839E), Color(0xFFE4517D))),
                    RoundedCornerShape(5.dp),
                ),
        )
        // 白色圆形拖柄
        Box(
            modifier = Modifier
                .offset(x = trackWidth * fraction - 9.dp)
                .size(18.dp)
                .pressClickable(scale = 0.92f, onClick = onHandleClick)
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
        // 三段刻度文字（顶部 19dp，允许溢出滑块盒）
        Row(
            modifier = Modifier
                .offset(y = 19.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = "16°C 最冷", color = Color(0xFFB8A2AD), fontSize = 10.sp, lineHeight = 12.sp)
            Text(
                text = "24°C 舒适",
                color = CcColors.Pink,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 12.sp,
            )
            Text(text = "32°C 最暖", color = Color(0xFFB8A2AD), fontSize = 10.sp, lineHeight = 12.sp)
        }
    }
}

// 首页提示胶囊行（健康分 / 油量）
@Composable
private fun HomeTipPills() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        listOf("健康 · 80 分", "油量 · 15% 该加油了").forEach { text ->
            Box(
                modifier = Modifier
                    .background(Color(0xFFF4F1F0), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = text,
                    color = Color(0xFF8A8285),
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

// 首页快捷按钮行（空调/通风/尾门/启动/全部）
@Composable
private fun HomeQuickRow(
    states: List<Boolean>,
    onToggle: (Int) -> Unit,
    onAllClick: () -> Unit,
) {
    val icons = listOf(
        R.drawable.cc_ic_snow,
        R.drawable.cc_ic_wind,
        R.drawable.cc_ic_tailgate,
        R.drawable.cc_ic_power,
        R.drawable.cc_ic_grid,
    )
    val labels = listOf("空调", "通风", "尾门", "启动", "全部")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index < states.size && states[index]
            val shape = RoundedCornerShape(18.dp)
            val bgModifier = if (on) {
                Modifier.drawBehind {
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFFFFB0C6), Color(0xFFE4517D)),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height),
                        ),
                        cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                    )
                }
            } else {
                Modifier.background(Color.White.copy(alpha = 0.92f), shape)
            }
            val contentColor = if (on) Color.White else CcColors.TextGrey
            Column(
                modifier = Modifier
                    .weight(1f)
                    .pressClickable(scale = 0.93f) {
                        if (index == 4) onAllClick() else onToggle(index)
                    }
                    .shadow(if (on) 6.dp else 3.dp, shape)
                    .clip(shape)
                    .then(bgModifier)
                    .padding(top = 9.dp, bottom = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    painter = painterResource(icons[index]),
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = label,
                    color = contentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 13.sp,
                )
            }
        }
    }
}

// 首页数据卡（一卡四列：胎压 / 续航 / 里程 / 油耗）
@Composable
private fun HomeMetricCard() {
    val items = listOf(
        Triple(R.drawable.cc_ic_tire, "242" to "kPa", "胎压"),
        Triple(R.drawable.cc_ic_road, "103" to "km", "续航"),
        Triple(R.drawable.cc_ic_odo, "3011" to "km", "里程"),
        Triple(R.drawable.cc_ic_pump, "8.0" to "L/100", "油耗"),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.88f), RoundedCornerShape(22.dp))
            .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
    ) {
        items.forEachIndexed { index, (iconRes, valuePair, label) ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .drawBehind {
                        // 列间 1dp 竖分隔线（左右各缩进 12dp）
                        if (index > 0) {
                            val top = 12.dp.toPx()
                            val bottom = size.height - 12.dp.toPx()
                            if (bottom > top) {
                                drawLine(
                                    color = Color(0xFFF3E3EA),
                                    start = Offset(0f, top),
                                    end = Offset(0f, bottom),
                                    strokeWidth = 1.dp.toPx(),
                                )
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = Color.Unspecified,
                    modifier = Modifier
                        .padding(bottom = 5.dp)
                        .size(24.dp),
                )
                Text(
                    text = buildAnnotatedString {
                        append(valuePair.first)
                        append(" ")
                        withStyle(
                            SpanStyle(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CcColors.TextGrey,
                            ),
                        ) {
                            append(valuePair.second)
                        }
                    },
                    color = Color(0xFF1A1A1A),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 19.sp,
                )
                Text(
                    text = label,
                    color = CcColors.TextGrey,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
