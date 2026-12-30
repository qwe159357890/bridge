package my.bridge.com.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.bridge.com.R
import my.bridge.com.bus.BusUiState
import my.bridge.com.calculator.CalculatorUiState
import my.bridge.com.carcontrol.CarControlUiState
import my.bridge.com.compass.CompassUiState
import my.bridge.com.familytree.FamilyTreeUiState
import my.bridge.com.game.GameUiState
import my.bridge.com.huangli.HuangliUiState
import my.bridge.com.lockconfig.LockConfigUiState
import my.bridge.com.news.NewsUiState
import my.bridge.com.paperang.PaperangUiState
import my.bridge.com.query.GoldTrendUiState
import my.bridge.com.query.GoldUiState
import my.bridge.com.query.HistoryUiState
import my.bridge.com.query.OilUiState
import my.bridge.com.query.WeatherUiState
import my.bridge.com.radio.RadioUiState
import my.bridge.com.ruler.RulerUiState
import my.bridge.com.stopwatch.StopwatchUiState
import my.bridge.com.whitenoise.WhiteNoiseUiState

/**
 * 「工具」页（v0.2.15x，替换原底部「管理」位置）。
 *
 * 4 列宫格工具入口（图标 + 名称），「网络测速」「家谱」已实现，其余占位点击统一
 * Toast「功能开发中」，具体功能以后再逐个实现。
 *
 * 返回键：沿用管理后台页范式——第 1 次 Toast「再按一次返回主页」，窗口内第 2 次回主页。
 */
@Composable
fun ToolsPage(onExitToHome: () -> Unit = {}) {
    val context = LocalContext.current

    // 返回键：第 1 次提示、窗口内第 2 次回主页（与销售页/管理后台页一致）
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler {
        val now = System.currentTimeMillis()
        if (now - lastBackAt < BackPressPrefs.homeWindowMs(context)) {
            onExitToHome()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回主页", Toast.LENGTH_SHORT).show()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 顶部标题栏（与其它页一致）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "工具",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // 4 列宫格
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(ToolPlaceholderItems) { _, item ->
                ToolGridItem(
                    emoji = item.emoji,
                    name = item.name,
                    iconRes = item.iconRes,
                    onClick = {
                        when (item.name) {
                            // 「网络测速」宫格 → 进入网络测速页（v0.3.015，LibreSpeed 公共高校节点）
                            "网络测速" -> SpeedUiState.showPage = true
                            // 「家谱」宫格 → 进入家谱内嵌页（v0.3.020，WebView 打开 familytree 前端）
                            "家谱" -> FamilyTreeUiState.showPage = true
                            // 「新闻」宫格 → 进入新闻聚合页（v0.3.026，纯文字热榜+RSS 聚合，客户端直连）
                            "新闻" -> NewsUiState.showPage = true
                            // 「历史今天」宫格 → 本地 JSON，零网络（v0.3.030）
                            "历史今天" -> HistoryUiState.showPage = true
                            // 「今日金价」宫格 → jijinhao + 东方财富（v0.3.030）
                            "今日金价" -> GoldUiState.showPage = true
                            // 「金价趋势」宫格 → 东方财富日 K（v0.3.030）
                            "金价趋势" -> GoldTrendUiState.showPage = true
                            // 「今日油价」宫格 → 百度公开接口（v0.3.030）
                            "今日油价" -> OilUiState.showPage = true
                            // 「天气预报」宫格 → 和风天气（v0.3.030）
                            "天气预报" -> WeatherUiState.showPage = true
                            // 「黄历」宫格 → 黄历页（v0.3.088，参考黄历查查 0.7.0 原生重绘）
                            "黄历" -> {
                                HuangliUiState.initialTab = "home"
                                HuangliUiState.pendingDate = null
                                HuangliUiState.showPage = true
                            }
                            // 「实时公交」宫格 → 实时公交页（v0.3.091，车来了直连 + 高德 SDK/Web 一体化）
                            "实时公交" -> BusUiState.open()
                            // 「喵喵机打印」宫格 → 喵喵机打印页（v0.3.096，Paperang_P1S，Protocol_02 + 蓝牙串口）
                            "喵喵机打印" -> PaperangUiState.showPage = true
                            // 「视频播放」宫格 → 内置播放器页（本地视频 + 串流 + 字幕 + 默认播放器入口）
                            "视频播放" -> my.bridge.com.player.PlayerUiState.showPage = true
                            // 「车控助手」宫格 → 车控助手页（内嵌本地 HTML 原型，三页交互百分百复刻）
                            "车控助手" -> CarControlUiState.showPage = true
                            // 「收音机」宫格 → 收音机页（按定档原型原生实现，内置 1643 台在线电台）
                            "收音机" -> RadioUiState.showPage = true
                            // 「白噪音」宫格 → 白噪音混音台页（v0.3.123，离线多轨混音 + 声场光球 + 后台播放）
                            "白噪音" -> WhiteNoiseUiState.showPage = true
                            // 「游戏」宫格 → 游戏中心九宫格页（首个内置五子棋，原生实现 + 完整 AI 优化）
                            "游戏" -> GameUiState.openHub()
                            // 「计算器」宫格 → 简易计算器页（v0.3.132，四则/括号/连续计算 + 纸带历史）
                            "计算器" -> CalculatorUiState.open()
                            // 「秒表」宫格 → 秒表页（v0.05.001，模拟表盘 + 计次 + 退出后按时间戳续计）
                            "秒表" -> StopwatchUiState.open()
                            // 「指南针」宫格 → 指南针页（v0.06.001，真北罗盘 + 校准提示 + 水平气泡）
                            "指南针" -> CompassUiState.open()
                            // 「尺子」宫格 → 尺子页（v0.07.001，屏幕尺校准 + 摄像头参照物测距）
                            "尺子" -> RulerUiState.open()
                            // 「配置从服务器」宫格 → 配置从服务器页（v0.10.001，门锁/三轮车双方案，本地从服务器 + Web 刷新 + 原生后台）
                            "配置从服务器" -> LockConfigUiState.open()
                            else -> Toast.makeText(context, "「${item.name}」功能开发中", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }
}

/** 工具项（emoji 图标 或 图片资源 + 名称）。 */
private data class ToolPlaceholder(val emoji: String, val name: String, val iconRes: Int? = null)

/** 工具入口列表；「网络测速」「家谱」「新闻」为已实现功能，置顶前三位。 */
private val ToolPlaceholderItems = listOf(
    ToolPlaceholder("🚀", "网络测速"),
    ToolPlaceholder("", "家谱", R.drawable.ic_familytree),
    ToolPlaceholder("📰", "新闻"),
    ToolPlaceholder("📅", "历史今天"),
    ToolPlaceholder("💰", "今日金价"),
    ToolPlaceholder("📈", "金价趋势"),
    ToolPlaceholder("⛽", "今日油价"),
    ToolPlaceholder("🌦️", "天气预报"),
    ToolPlaceholder("📜", "黄历"),
    ToolPlaceholder("🚌", "实时公交"),
    ToolPlaceholder("🎬", "视频播放"),
    ToolPlaceholder("🚗", "车控助手"),
    ToolPlaceholder("📻", "收音机"),
    ToolPlaceholder("🎧", "白噪音"),
    ToolPlaceholder("🖨️", "喵喵机打印"),
    ToolPlaceholder("🎮", "游戏"),
    ToolPlaceholder("", "计算器", R.drawable.ic_calculator),
    ToolPlaceholder("", "秒表", R.drawable.ic_stopwatch),
    ToolPlaceholder("", "指南针", R.drawable.ic_compass),
    ToolPlaceholder("", "尺子", R.drawable.ic_ruler),
    ToolPlaceholder("🔐", "配置从服务器"),
    ToolPlaceholder("📝", "记事本"),
    ToolPlaceholder("⏰", "闹钟"),
    ToolPlaceholder("📷", "相机"),
    ToolPlaceholder("🎙️", "录音"),
    ToolPlaceholder("🖼️", "相册"),
    ToolPlaceholder("📄", "文件"),
    ToolPlaceholder("🔦", "手电筒"),
    ToolPlaceholder("🧾", "二维码"),
    ToolPlaceholder("🌐", "翻译"),
    ToolPlaceholder("🛠️", "设置"),
    ToolPlaceholder("❓", "更多"),
)

/** 单个宫格：图片图标（圆角）或 emoji 图标（浅蓝圆底）+ 名称。 */
@Composable
private fun ToolGridItem(emoji: String, name: String, iconRes: Int? = null, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (iconRes != null) {
            // 图片图标（家谱等，复用借鉴项目图标）：圆角显示，无浅蓝圆底
            Image(
                painter = painterResource(iconRes),
                contentDescription = name,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            // emoji 图标：浅蓝圆底 + emoji
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(Color(0xFFEAF1FB), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(emoji, fontSize = 26.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            name,
            fontSize = 12.sp,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
