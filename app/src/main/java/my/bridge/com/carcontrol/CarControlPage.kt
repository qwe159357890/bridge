package my.bridge.com.carcontrol

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import my.bridge.com.R

/**
 * 车控助手页顶层 UI 状态（项目惯例：无 NavHost，状态驱动覆盖层）。
 *
 * 工具页「车控助手」宫格点击时置 [showPage] = true，由 MainScreen 内容区以覆盖层方式
 * 组合本页；页内 BackHandler 后组合、优先接管返回键。
 */
object CarControlUiState {
    /** 是否显示车控助手页。 */
    var showPage by mutableStateOf(false)
}

/** 车控助手三个页面：首页 / 车辆状态 / 设置（我的） */
enum class CarControlTab {
    Home,
    Vehicle,
    Settings,
}

/**
 * 「车控助手」页面（工具页宫格进入，纯原生 Compose 实现）。
 *
 * 与定档 HTML 原型逐像素对齐：
 * - 三页切换带 280ms 淡入淡出；
 * - 承载首页解锁/上锁、空调温度、快捷按钮、主题色板等跨页面保持的状态；
 * - 首页独享底部悬浮导航与底部指示条；
 * - 硬件返回键：非首页先回首页，首页再关闭车控助手。
 */
@Composable
fun CarControlPage() {
    var page by remember { mutableStateOf(CarControlTab.Home) }

    // ===== 首页跨页保持的状态 =====
    var unlocked by remember { mutableStateOf(false) }
    var acTemp by remember { mutableIntStateOf(24) }
    // 5 个快捷按钮的选中态（默认仅「空调」开启；「全部」不参与切换）
    val quickStates = remember { mutableStateListOf(true, false, false, false, false) }
    // 主题色板选中项（默认第 2 个「噜噜」）
    var selectedTheme by remember { mutableIntStateOf(1) }

    // ===== 三页各自滚动的滚动位置（切换页面时保持） =====
    val homeScroll = rememberScrollState()
    val vehicleScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()

    // ===== Toast 状态 =====
    var toastMessage by remember { mutableStateOf("") }
    var toastVisible by remember { mutableStateOf(false) }
    var toastNonce by remember { mutableIntStateOf(0) }
    val showToast: (String) -> Unit = { msg ->
        toastMessage = msg
        toastNonce += 1
    }
    LaunchedEffect(toastNonce) {
        if (toastNonce > 0) {
            toastVisible = true
            delay(1800)
            toastVisible = false
        }
    }

    // 返回键：非首页先回首页，首页再按一次关闭车控助手
    BackHandler {
        if (page != CarControlTab.Home) {
            page = CarControlTab.Home
        } else {
            CarControlUiState.showPage = false
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF7E5E9))) {
        // 三页淡入淡出切换
        Crossfade(
            targetState = page,
            animationSpec = tween(280),
            label = "carControlPage",
        ) { target ->
            when (target) {
                CarControlTab.Home -> CarControlHomePage(
                    unlocked = unlocked,
                    acTemp = acTemp,
                    quickStates = quickStates,
                    onToggleLock = {
                        unlocked = !unlocked
                        showToast(if (unlocked) "车辆已解锁" else "已重新上锁")
                    },
                    onAcMinus = { acTemp = (acTemp - 1).coerceIn(16, 32) },
                    onAcPlus = { acTemp = (acTemp + 1).coerceIn(16, 32) },
                    onToggleQuick = { index ->
                        if (index in quickStates.indices) {
                            quickStates[index] = !quickStates[index]
                        }
                    },
                    scrollState = homeScroll,
                    showToast = showToast,
                )
                CarControlTab.Vehicle -> CarControlVehiclePage(
                    onBack = { page = CarControlTab.Home },
                    scrollState = vehicleScroll,
                )
                CarControlTab.Settings -> CarControlSettingsPage(
                    selectedTheme = selectedTheme,
                    onSelectTheme = { selectedTheme = it },
                    onBack = { page = CarControlTab.Home },
                    scrollState = settingsScroll,
                    showToast = showToast,
                )
            }
        }

        // 首页专属：悬浮底部导航 + 底部指示条
        if (page == CarControlTab.Home) {
            CarControlBottomBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                onGoHome = { page = CarControlTab.Home },
                onGoVehicle = { page = CarControlTab.Vehicle },
                onGoMe = { page = CarControlTab.Settings },
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .width(120.dp)
                    .height(5.dp)
                    .background(Color(0x59B496AA), RoundedCornerShape(3.dp)),
            )
        }

        // 底部悬浮 Toast
        CarControlToast(
            visible = toastVisible,
            message = toastMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 150.dp),
        )
    }
}

// 首页底部悬浮导航（左首页 / 中凸起车辆圆钮 / 右我的）
@Composable
private fun CarControlBottomBar(
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit,
    onGoVehicle: () -> Unit,
    onGoMe: () -> Unit,
) {
    val shape = RoundedCornerShape(32.dp)
    Box(
        modifier = modifier
            .padding(bottom = 16.dp)
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(64.dp),
    ) {
        // 白色半透明悬浮底板
        Box(
            modifier = Modifier
                .matchParentSize()
                .shadow(10.dp, shape)
                .background(Color.White.copy(alpha = 0.92f), shape),
        )
        Row(
            modifier = Modifier.matchParentSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 首页 Tab
            CarControlTabItem(
                label = "首页",
                iconRes = R.drawable.cc_ic_home,
                active = true,
                modifier = Modifier.weight(1f),
                onClick = onGoHome,
            )
            // 中间给凸起圆钮留出 64dp 宽度
            Spacer(modifier = Modifier.width(64.dp))
            // 我的 Tab
            CarControlTabItem(
                label = "我的",
                iconRes = R.drawable.cc_ic_user,
                active = false,
                modifier = Modifier.weight(1f),
                onClick = onGoMe,
            )
        }
        // 中央凸起车辆圆钮
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-30).dp)
                .size(64.dp)
                .pressClickable(scale = 0.95f, onClick = onGoVehicle)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .drawBehind {
                    // 径向渐变：顶部亮粉 → 中部粉 → 底部玫红
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0f to Color(0xFFFBA8C1),
                                0.52f to Color(0xFFF9839E),
                                1f to Color(0xFFE4517D),
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.26f),
                            radius = size.width * 0.78f,
                        ),
                    )
                }
                .border(3.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(R.drawable.cc_ic_car_w),
                    contentDescription = "车辆状态",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "车辆",
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 11.sp,
                )
            }
        }
    }
}

// 底部导航单个 Tab（图标 + 文字，选中粉色、未选中灰紫）
@Composable
private fun CarControlTabItem(
    label: String,
    iconRes: Int,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = if (active) Color(0xFFE4517D) else Color(0xFF8E7F9A)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .pressClickable(scale = 0.95f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 12.sp,
        )
    }
}
