package my.bridge.com.ui

import android.content.res.Configuration

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import my.bridge.com.core.common.DiagLog
import my.bridge.com.bus.BusUiState
import my.bridge.com.bus.ui.BusPage
import my.bridge.com.admin.AdminWebPage
import my.bridge.com.familytree.FamilyTreeUiState
import my.bridge.com.familytree.FamilyTreeWebPage
import my.bridge.com.news.NewsPage
import my.bridge.com.news.NewsUiState
import my.bridge.com.query.GoldPage
import my.bridge.com.query.GoldTrendPage
import my.bridge.com.query.GoldTrendUiState
import my.bridge.com.query.GoldUiState
import my.bridge.com.query.HistoryPage
import my.bridge.com.query.HistoryUiState
import my.bridge.com.query.OilPage
import my.bridge.com.query.OilUiState
import my.bridge.com.query.WeatherPage
import my.bridge.com.query.WeatherUiState

// 品牌色 / 未选中色（与界面原型 ui-mockup.html 对齐）
private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
/** 微信 Tab 选中色（用户拍板：微信绿 #07C160）。 */
private val WechatTabGreen = Color(0xFF07C160)

/**
 * 应用主界面：底部导航（主页 / 销售 / 设置）+ 各页二级 Tab。
 *
 * 返回键全局策略（v0.1.36）：
 * - 非首 tab（通讯录/发现/连接/保活/关于）→ 切回当前页首 tab；
 * - 首 tab 第 1 次按 → 底部冒泡提醒「再按一次返回退出」；2 秒内再按 → 退出应用；
 * - 二级页面（短信会话详情）由页内 BackHandler 处理（注册更晚，优先级更高）；
 * - 页内弹窗（material3 AlertDialog）系统默认返回键关闭，无需处理。
 *
 * 销售页沉浸导航（v0.2.09）：
 * - 点击底部「销售」→ 隐藏底部导航，销售页顶栏/登录页提供「返回导航」恢复；
 * - 恢复导航不退出销售页、不清空产品类型/筛选/分页/表格数据；再点「销售」重新沉浸。
 */
@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // 首次配置引导（v0.2.51）：从未配置过服务器地址时强制进入引导页，测试连接成功才放行；
    // 本页不受无界面模式拦截（属「初始化」而非「无界面」），解决「默认无界面 + 连不上」的死循环。
    val setupViewModel: ConnectionViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val isFirstRun by setupViewModel.isFirstRun.collectAsStateWithLifecycle()
    if (isFirstRun) {
        FirstRunSetupScreen(
            onDone = { setupViewModel.markConfigured() },
        )
        return
    }
    // 无界面模式（v0.2.51）：组合时读一次持久化锁定状态（冷启动/进程重建后仍保持锁定）。
    // load 内部仅在 Prefs=true 时才覆盖内存态，避免每次重组重复写。
    remember { UiLockController.load(context) }
    // 通知点击「微信消息」进来时直接落在微信页并打开对应会话（deep link）
    var openWechatSession by rememberSaveable { mutableStateOf<String?>(null) }
    /**
     * 「打开会话」令牌（v0.2.29，台账 §3 条件 ③）：每次通知点击都自增。
     *
     * 改前只把 wxid 当 `WechatPage` 的 `LaunchedEffect` key：同一会话连来两条消息时，
     * 第二次 `openWechatSession = "A"` 是**同值写入**（State 不变、不重组），
     * key 也不变 ⇒ `LaunchedEffect` 不重启 ⇒ 点了通知仍停在会话列表。
     * 用 `remember`（**不是** rememberSaveable）：Activity 重建后归 0，
     * 避免用恢复出来的旧态误开会话。
     */
    var openWechatToken by remember { mutableIntStateOf(0) }
    // 底部导航当前选中项：0=主页 1=微信 2=销售 3=管理 4=设置
    // （v0.2.147 监控/组网回归主页顶部 Tab，底部工具栏回 5 Tab）
    var selectedBottom by rememberSaveable { mutableIntStateOf(0) }
    // 各页二级 Tab 当前选中项
    var homeTab by rememberSaveable { mutableIntStateOf(0) }
    var settingsTab by rememberSaveable { mutableIntStateOf(0) }
    // 销售页沉浸模式：进入销售页即隐藏底部导航；页内「返回导航」置 true 重新显示，
    // 再次点击「销售」则重新沉浸（不退出销售页、不丢表格状态）。
    var salesNavVisible by rememberSaveable { mutableStateOf(false) }
    // 微信页沉浸（v0.2.10）：与销售页同构——进入即隐藏底部导航，页内「⇤」/返回键恢复。
    var wechatNavVisible by rememberSaveable { mutableStateOf(false) }
    // 通知点击（含 App 已在前台的 onNewIntent 场景）：切到微信 Tab 并打开指定会话
    val pendingWechat = my.bridge.com.wechat.WechatState.state.pendingOpenSession
    LaunchedEffect(pendingWechat) {
        if (pendingWechat.isNotBlank()) {
            DiagLog.i("通知跳转", "UI 消费：$pendingWechat")
            selectedBottom = 1
            wechatNavVisible = false
            openWechatSession = pendingWechat
            // 令牌自增：保证「同一会话连续两条通知」也能再次打开（见 openWechatToken 注释）
            openWechatToken++
            my.bridge.com.wechat.WechatState.clearPendingOpenSession()
        }
    }
    // 「退出微信」后回主页（v0.2.23）：微信页设置里点「确认退出」会自增该令牌，
    // 这里观察到变化就切到「主页」Tab（令牌为 0 是首次组合，跳过）。
    //
    // ⚠️ v0.2.29 加「已消费令牌」守卫（台账 §3 条件 ②）：`LaunchedEffect(key)` 在
    // **重新进入组合时也执行**（Activity 后台被回收后重建、配置变更等），
    // 改前的 `if (exitToHome > 0)` 会在重建时**重放**一次：
    // 先被 pending 分支切成微信页（selectedBottom=1），紧接着被这里打回主页（0），
    // 且把 openWechatSession 清空 ⇒ 点通知落到主页。与 jumpUnreadToken 同一套守卫。
    val exitToHome = my.bridge.com.wechat.WechatState.state.exitToHomeToken
    var consumedExitToHome by remember { mutableIntStateOf(exitToHome) }
    LaunchedEffect(exitToHome) {
        if (exitToHome == consumedExitToHome) return@LaunchedEffect
        consumedExitToHome = exitToHome
        selectedBottom = 0
        wechatNavVisible = true
        // v0.2.24：必须清掉上次打开的会话，否则「退出微信 → 再点微信」
        // 会带着旧 wxid 直接落进聊天详情（用户期望停在微信主页/会话列表）。
        openWechatSession = null
    }

    // 主页页面显示顺序（v0.2.08，设置→通用可调）：homeTabOrder[位置]=页面 id。
    // 持有在顶层使设置页改动即时反映到主页 Tab（HomePage 与设置页共享此状态）。
    var homeTabOrder by remember { mutableStateOf(TabOrderPrefs.load(context)) }
    // 主页页面自定义名称（v0.2.08）：homeTabNames[页面id]，空串=用默认名。
    var homeTabNames by remember { mutableStateOf(TabOrderPrefs.loadNames(context)) }
    // 已隐藏的主页页面 id 集合（设置→通用可隐藏）：隐藏后主页顶部导航不显示该页面。
    var homeTabHidden by remember { mutableStateOf(TabOrderPrefs.loadHidden(context)) }
    // 可见页面顺序 = 完整顺序过滤掉已隐藏项（兜底：极端情况全部隐藏时退回完整顺序）
    val visibleTabOrder = homeTabOrder.filter { it !in homeTabHidden }.ifEmpty { homeTabOrder }
    // 显示标题 = 可见顺序表翻译 + 名称表解析（HomePage 只管渲染，计算收敛在此）
    val homeTitles = visibleTabOrder.map { TabOrderPrefs.displayName(homeTabNames, it) }
    // 当前主页 Tab 位置钳制到可见范围内（隐藏页面后旧索引可能越界）
    val safeHomeTab = homeTab.coerceIn(0, visibleTabOrder.size - 1)
    // 可见页面数量变化（隐藏/显示页面）后，越界的当前 Tab 位置归零
    LaunchedEffect(visibleTabOrder.size) {
        if (homeTab >= visibleTabOrder.size) homeTab = 0
    }
    // 退出提醒冒泡 + 二次退出时间窗
    var showExitHint by remember { mutableStateOf(false) }
    var lastBackAt by remember { mutableLongStateOf(0L) }

    // 极空页沉浸态（v0.2.67，微信/销售页同款状态驱动）：
    // JkUiState.immersive=true 时隐藏主页顶部 Tab 栏 + APP 底部工具栏；
    // exitToken 自增 = 极空页内返回键上退一级（页面销毁自动退出沉浸）。
    // v0.2.94 方案A统一梯子（用户拍板）：exitToken 不再关心极空排第几位，
    // 以 immersive 为梯级标志——true→显示工具栏（退沉浸）；false→跳第一个非极空页面。
    // 即 back①弹提示（JikongPages）→ back②显示工具栏 → back③跳主页 → 双击back退出APP（微信式逐级）。
    val jkExitToken = JkUiState.exitToken
    var consumedJkExit by remember { mutableIntStateOf(jkExitToken) }
    LaunchedEffect(jkExitToken) {
        if (jkExitToken == consumedJkExit) return@LaunchedEffect
        consumedJkExit = jkExitToken
        if (JkUiState.immersive) {
            JkUiState.immersive = false
        } else {
            homeTab = visibleTabOrder.indexOfFirst { it != 6 }.coerceAtLeast(0)
        }
    }

    // 注意：本 BackHandler 必须先于内容区注册（组合顺序靠前 = 优先级最低），
    // 这样页内 BackHandler（短信详情）在其启用时优先接管
    BackHandler {
        // 微信页 / 销售页（v0.2.26）：返回键由**页内**自己的 BackHandler 接管——
        // 第 1 次冒泡提示「再按一次返回主页」，窗口内第 2 次回 APP 主页。
        // 这里保留只是兜底（页面未组合时才会落到这），正常情况下不会触发。
        if (selectedBottom == 1) {
            selectedBottom = 0
            wechatNavVisible = true
            return@BackHandler
        }
        if (selectedBottom == 2) {
            selectedBottom = 0
            salesNavVisible = true
            return@BackHandler
        }
        // v0.2.15x：工具页（原管理后台位置）返回键由页内 BackHandler 接管（「再按一次返回主页」），
        // 正常组合时不会落到这里；此分支仅作页面未组合时的极兜底。
        if (selectedBottom == 3) {
            selectedBottom = 0
            return@BackHandler
        }
        val onLanding = if (selectedBottom == 0) safeHomeTab == 0 else settingsTab == 0
        if (!onLanding) {
            // 非首 tab：切回当前页的首 tab
            if (selectedBottom == 0) homeTab = 0 else settingsTab = 0
        } else {
            // v0.2.26：改前是硬编码 2000ms，现为设置 → 通用 → 返回键可调（默认 2 秒）。
            // 每次按都现读配置，改完设置立即生效（不必重启页面）。
            val window = BackPressPrefs.exitWindowMs(context)
            val now = System.currentTimeMillis()
            if (now - lastBackAt < window) {
                (context as? android.app.Activity)?.finishAffinity()
            } else {
                lastBackAt = now
                showExitHint = true
            }
        }
    }
    LaunchedEffect(showExitHint) {
        if (showExitHint) {
            kotlinx.coroutines.delay(BackPressPrefs.exitWindowMs(context))
            showExitHint = false
        }
    }

    // 聚合监控直播横屏全屏时系统栏已隐藏：MainScreen 取消系统栏 padding，让播放窗口铺满整个屏幕。
    // 竖屏正常状态优先使用启动时缓存的真实竖屏 inset，避免横屏隐藏系统栏后 Compose 残留
    // 横屏方向的导航栏 inset（表现为右侧白边 + 底部工具栏与系统导航栏重叠）。
    val fullscreenPlayer = my.bridge.com.aggmonitor.AggMonitorUiState.fullscreenLandscape
    // 视频播放工具页采用参考项目的边缘到边缘全屏布局：页内自行处理状态栏/导航栏 inset，
    // 这样播放页隐藏系统栏时可铺满整块屏幕，不会在顶部/底部残留主界面缓存的系统栏白边。
    val playerOpen = my.bridge.com.player.PlayerUiState.showPage
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val density = LocalDensity.current.density
    val cachedTopPx = my.bridge.com.aggmonitor.AggMonitorUiState.portraitTopInsetPx
    val cachedBottomPx = my.bridge.com.aggmonitor.AggMonitorUiState.portraitBottomInsetPx
    val rootModifier = modifier
        .fillMaxSize()
        .then(
            when {
                fullscreenPlayer || playerOpen -> Modifier
                isPortrait && cachedTopPx > 0 && cachedBottomPx > 0 -> Modifier.padding(
                    top = (cachedTopPx / density).dp,
                    bottom = (cachedBottomPx / density).dp,
                )
                else -> Modifier.statusBarsPadding().navigationBarsPadding()
            },
        )
    // 视频播放页打开时暂停收音机与白噪音，避免多路音频同时出声。
    LaunchedEffect(playerOpen) {
        if (playerOpen) {
            my.bridge.com.radio.RadioController.pauseIfPlaying()
            my.bridge.com.whitenoise.WhiteNoiseController.pauseIfPlaying()
        }
    }
    Column(modifier = rootModifier) {
        // 无界面模式（v0.2.51）：锁定态渲染全屏遮挡层，不组合任何页面（页面级资源随组合
        // 销毁自动释放），并吞掉返回键防误触退出。主 WS / 保活 / 组网均不受影响。
        // PIN 自愈（v0.2.52）：连续点 5 次锁图标 → 校验本地 PIN → grantPinUnlock 真正解锁
        // （写 Prefs + locked=false），此处判断自然为 false，直接落到下方完整界面渲染。
        if (UiLockController.locked) {
            UiLockOverlay(message = UiLockController.lockedMessage)
            return@Column
        }
        // 内容区：根据底部导航显示对应页面（占据剩余全部空间）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when (selectedBottom) {
                0 -> HomePage(
                    titles = homeTitles,
                    currentTab = safeHomeTab,
                    tabOrder = visibleTabOrder,
                    onTabChange = { homeTab = it },
                )
                1 -> WechatPage(
                    initialSessionWxid = openWechatSession,
                    // v0.2.29：令牌变化即重新打开（含「同一会话连来两条」的场景）
                    openToken = openWechatToken,
                )
                2 -> SalesPage(
                    onShowBottomBar = { salesNavVisible = true },
                    // v0.2.26：销售页主界面返回键 = 第 1 次提示、窗口内第 2 次回主页
                    // （改前是「第 1 次显示底部工具栏」，与微信页不一致）
                    onExitToHome = {
                        selectedBottom = 0
                        salesNavVisible = true
                    },
                )
                3 -> ToolsPage(
                    // 工具页（v0.2.15x 替换原「管理」位置）：占位宫格，返回键默认回主页。
                    onExitToHome = { selectedBottom = 0 },
                )
                4 -> SettingsPage(
                    currentTab = settingsTab,
                    homeTabOrder = homeTabOrder,
                    homeTabNames = homeTabNames,
                    homeTabHidden = homeTabHidden,
                    onHomeTabOrderChange = { order ->
                        homeTabOrder = order
                        TabOrderPrefs.save(context, order)
                    },
                    onHomeTabNameChange = { names ->
                        homeTabNames = names
                        TabOrderPrefs.saveNames(context, names)
                    },
                    onHomeTabHiddenChange = { hidden ->
                        homeTabHidden = hidden
                        TabOrderPrefs.saveHidden(context, hidden)
                    },
                    onTabChange = { settingsTab = it },
                )
            }
            // 实时公交工具页（v0.3.091）：工具页「🚌 实时公交」进入的全屏覆盖层。
            // 页内自带底部 3 Tab、子页路由栈与 BackHandler，进入时隐藏 Bridge 底部工具栏。
            if (BusUiState.showPage) {
                BusPage()
            }
            // SSH 服务状态页（v0.2.34）：设置→连接页卡片进入的独立覆盖层（无 NavHost，
            // 照项目状态驱动惯例）。SSH 页内注册的 BackHandler 后组合、优先接管返回键。
            if (SshUiState.showPage) {
                SshServerPage()
            }
            // 蓝牙钥匙详情页（v0.3.001）：设置→连接分区进入，或点通知直达。
            if (BleKeyUiState.showPage) {
                BleKeyPage()
            }
            // 网络测速页（工具页「📡 网络」宫格进入）：LibreSpeed 公共高校节点，
            // 下载/上传/延迟全流程，流量双闸克制。
            if (SpeedUiState.showPage) {
                NetworkSpeedPage()
            }
            // 家谱内嵌页（v0.3.020，工具页「家谱」宫格进入）：WebView 打开 familytree 前端。
            if (FamilyTreeUiState.showPage) {
                FamilyTreeWebPage()
            }
            // 新闻聚合页（v0.3.026，工具页「新闻」宫格进入）：纯文字热榜+RSS 聚合，客户端直连。
            if (NewsUiState.showPage) {
                NewsPage()
            }
            // 历史今天页（v0.3.030，工具页「历史今天」宫格进入）：本地 JSON，零网络。
            if (HistoryUiState.showPage) {
                HistoryPage()
            }
            // 今日金价页（v0.3.030，工具页「今日金价」宫格进入）。
            if (GoldUiState.showPage) {
                GoldPage()
            }
            // 金价趋势页（v0.3.030，工具页「金价趋势」宫格进入）。
            if (GoldTrendUiState.showPage) {
                GoldTrendPage()
            }
            // 今日油价页（v0.3.030，工具页「今日油价」宫格进入）。
            if (OilUiState.showPage) {
                OilPage()
            }
            // 天气预报页（v0.3.030，工具页「天气预报」宫格进入）。
            if (WeatherUiState.showPage) {
                WeatherPage()
            }
            // 黄历页（v0.3.088，工具页「黄历」宫格进入）：今日黄历/万年历/择日/生活/我的。
            if (my.bridge.com.huangli.HuangliUiState.showPage) {
                my.bridge.com.huangli.HuangliPage()
            }
            // 喵喵机打印页（v0.3.096，工具页「喵喵机打印」宫格进入）：Paperang_P1S，
            // 蓝牙串口 + Protocol_02 帧协议，客户端直连，不经服务端。
            if (my.bridge.com.paperang.PaperangUiState.showPage) {
                my.bridge.com.paperang.PaperangPage()
            }
            // 视频播放工具页（工具页「🎬 视频播放」宫格进入）：内置于 Bridge 的媒体库 +
            // 播放页，界面与交互借鉴 MyPurePlayer；全屏覆盖并自带底部四标签导航。
            if (my.bridge.com.player.PlayerUiState.showPage) {
                my.bridge.com.player.PlayerPage()
            }
            // 车控助手页（工具页「🚗 车控助手」宫格进入）：内嵌本地 HTML 原型，
            // 首页 / 车辆状态 / 设置三页交互百分百复刻原型。
            if (my.bridge.com.carcontrol.CarControlUiState.showPage) {
                my.bridge.com.carcontrol.CarControlPage()
            }
            // 收音机页（工具页「📻 收音机」宫格进入）：按定档原型原生实现，
            // 内置 1643 台在线电台，页内前台播放 + 多源自愈 + 睡眠定时 + 收藏/最近。
            if (my.bridge.com.radio.RadioUiState.showPage) {
                my.bridge.com.radio.RadioPage()
            }
            // 白噪音混音台页（工具页「🎧 白噪音」宫格进入）：深色沉浸声场 + 离线多轨混音，
            // 打开时隐藏 APP 底部工具栏。
            if (my.bridge.com.whitenoise.WhiteNoiseUiState.showPage) {
                my.bridge.com.whitenoise.WhiteNoisePage()
            }
            // 游戏中心九宫格页（工具页「🎮 游戏」宫格进入）：3×3 卡片，首个内置五子棋。
            if (my.bridge.com.game.GameUiState.showHub) {
                my.bridge.com.game.GameHubPage()
            }
            // 计算器页（工具页「🧮 计算器」宫格进入）：四则 + 括号 + 连续计算 + 纸带与完整历史。
            if (my.bridge.com.calculator.CalculatorUiState.showPage) {
                my.bridge.com.calculator.CalculatorPage()
            }
            // 秒表页（工具页「秒表」宫格进入）：圆形模拟表盘 + 大按钮 + 计次记录，
            // 运行状态与计次本机持久化，退出后按真实时间续计。
            if (my.bridge.com.stopwatch.StopwatchUiState.showPage) {
                my.bridge.com.stopwatch.StopwatchPage()
            }
            // 指南针页（工具页「指南针」宫格进入）：真北罗盘 + 8 字校准提示 + 水平气泡。
            if (my.bridge.com.compass.CompassUiState.showPage) {
                my.bridge.com.compass.CompassPage()
            }
            // 尺子页（工具页「尺子」宫格进入）：屏幕尺（硬币校准）+ 摄像头参照物两点测距。
            if (my.bridge.com.ruler.RulerUiState.showPage) {
                my.bridge.com.ruler.RulerPage()
            }
            // 配置从服务器页（工具页「配置从服务器」宫格进入）：单入口页内切换门锁/三轮车方案，
            // 本地配置从服务器（0.0.0.0:15167）+ Web 手动刷新 + 按方案渲染的配置原生后台。
            if (my.bridge.com.lockconfig.LockConfigUiState.showPage) {
                my.bridge.com.lockconfig.LockConfigPage()
            }
            // 五子棋对局页（游戏中心「五子棋」进入）：原生 Canvas 棋盘 + 完整优化 AI；
            // 组合顺序在游戏中心之后，保证对局页 BackHandler 优先接管返回键。
            if (my.bridge.com.game.GameUiState.showGomoku) {
                my.bridge.com.game.gomoku.GomokuPage()
            }
            // 斗地主对局页（游戏中心「斗地主」进入）：强制横屏 + 原生 Compose 牌桌，
            // 组合顺序在游戏中心之后，保证对局页 BackHandler 优先接管返回键。
            if (my.bridge.com.game.GameUiState.showDoudizhu) {
                my.bridge.com.game.doudizhu.DoudizhuPage()
            }
            // 退出提醒冒泡（内容区底部居中，自动 2 秒消失）。
            // v0.1.57 美化：品牌蓝图标圆徽 + 深色渐变胶囊 + 投影（用户要求美观，
            // 旧版是纯色块白字毫无设计感）
            androidx.compose.animation.AnimatedVisibility(
                visible = showExitHint,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
                enter = androidx.compose.animation.fadeIn() +
                    androidx.compose.animation.slideInVertically { it / 2 },
                exit = androidx.compose.animation.fadeOut() +
                    androidx.compose.animation.slideOutVertically { it / 2 },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .shadow(10.dp, RoundedCornerShape(24.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xF0243348), Color(0xF01A6EE8)),
                            ),
                            RoundedCornerShape(24.dp),
                        )
                        .padding(start = 7.dp, end = 18.dp, top = 7.dp, bottom = 7.dp),
                ) {
                    // 图标圆徽：品牌蓝底 + 白色退出图标
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Color(0xFF1A6EE8), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "再按一次返回退出 Bridge",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        // 底部导航：销售页沉浸时隐藏（selectedBottom==3 且未点「返回导航」）。
        // 点击任意 Tab 时重置 salesNavVisible，保证再次进入销售页回到沉浸态。
        // v0.2.67：极空页沉浸（主页顶部 Tab 选中「极空」且 JkUiState.immersive）时同样隐藏。
        // v0.2.171：相册页沉浸（用户拍板，销售页同款语义）——隐藏 APP 底部导航栏
        //（主页/微信/销售/工具/设置），相册自己的底部导航保持显示。
        val jkImmersive = selectedBottom == 0 &&
            visibleTabOrder.getOrElse(safeHomeTab) { 0 } == 6 &&
            JkUiState.immersive
        val immichImmersive = selectedBottom == 0 &&
            visibleTabOrder.getOrElse(safeHomeTab) { 0 } == 8 &&
            my.bridge.com.immich.ImmichUiState.immersive
        // 聚合监控沉浸（v0.3.062）：进入聚合监控页即隐藏 APP 底部工具栏，双击返回退出沉浸
        val aggImmersive = selectedBottom == 0 &&
            visibleTabOrder.getOrElse(safeHomeTab) { 0 } == 9 &&
            my.bridge.com.aggmonitor.AggMonitorUiState.immersive
        // 黄历页（v0.3.088）自带底部 5 分区导航：打开时隐藏 APP 底部工具栏，避免双底栏。
        val huangliOpen = my.bridge.com.huangli.HuangliUiState.showPage
        // 车控助手页自带底部导航（首页），打开时隐藏 APP 底部工具栏，避免双底栏。
        val carControlOpen = my.bridge.com.carcontrol.CarControlUiState.showPage
        // 收音机页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val radioOpen = my.bridge.com.radio.RadioUiState.showPage
        // 白噪音混音台页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val whiteNoiseOpen = my.bridge.com.whitenoise.WhiteNoiseUiState.showPage
        // 游戏中心/五子棋/斗地主页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val gameOpen = my.bridge.com.game.GameUiState.showHub ||
            my.bridge.com.game.GameUiState.showGomoku ||
            my.bridge.com.game.GameUiState.showDoudizhu
        // 计算器页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val calculatorOpen = my.bridge.com.calculator.CalculatorUiState.showPage
        // 秒表页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val stopwatchOpen = my.bridge.com.stopwatch.StopwatchUiState.showPage
        // 指南针页与尺子页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val compassOpen = my.bridge.com.compass.CompassUiState.showPage
        val rulerOpen = my.bridge.com.ruler.RulerUiState.showPage
        // 配置从服务器页为全屏覆盖页，打开时隐藏 APP 底部工具栏。
        val lockConfigOpen = my.bridge.com.lockconfig.LockConfigUiState.showPage
        if (!((selectedBottom == 1 && !wechatNavVisible) || (selectedBottom == 2 && !salesNavVisible) || jkImmersive || immichImmersive || aggImmersive || huangliOpen || carControlOpen || radioOpen || whiteNoiseOpen || gameOpen || calculatorOpen || stopwatchOpen || compassOpen || rulerOpen || lockConfigOpen || BusUiState.showPage || playerOpen)) {
            BridgeBottomBar(
                selected = selectedBottom,
                unreadWechat = my.bridge.com.wechat.WechatState.state.unreadTotal,
                onSelect = { idx ->
                    // 点击「微信」/「销售」→ 重新沉浸；点其它 Tab → 复位，下次进入仍是沉浸
                    selectedBottom = idx
                    wechatNavVisible = idx != 1
                    salesNavVisible = idx != 2
                },
                onDoubleTap = { idx ->
                    // 双击「微信」→ 跳到最新一条未读会话（与页内「聊天」Tab 同一语义）
                    if (idx == 1) my.bridge.com.wechat.WechatState.requestJumpUnread()
                },
            )
        }
    }
}

// ============ 底部导航（自定义紧凑版，对齐原型 60px 高、选中蓝/未选中灰） ============
private data class BottomTab(val label: String, val icon: ImageVector)

private val bottomTabs = listOf(
    BottomTab("主页", Icons.Filled.Home),
    BottomTab("微信", Icons.AutoMirrored.Filled.Chat),
    BottomTab("销售", Icons.Filled.Store),
    BottomTab("工具", Icons.Filled.Dashboard),
    BottomTab("设置", Icons.Filled.Settings),
)

@Composable
private fun BridgeBottomBar(
    selected: Int,
    unreadWechat: Int = 0,
    onSelect: (Int) -> Unit,
    onDoubleTap: (Int) -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(MaterialTheme.colorScheme.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bottomTabs.forEachIndexed { index, tab ->
            val isSelected = selected == index
            // 微信 Tab 选中用微信绿（用户拍板），其余沿用品牌蓝
            val color = when {
                isSelected && index == 2 -> WechatTabGreen
                isSelected -> BrandBlue
                else -> InactiveColor
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    // 双击「微信」Tab → 跳到最新一条未读会话（v0.2.23）
                    .tabClickable(index = index, onSelect = onSelect, onDoubleTap = onDoubleTap),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (index == 2 && unreadWechat > 0) {
                    BadgedBox(badge = { Badge { Text(if (unreadWechat > 99) "99+" else unreadWechat.toString()) } }) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = color,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = color,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = tab.label,
                    color = color,
                    fontSize = 10.sp,
                )
            }
        }
    }
}

// ============ 主页（顶部页面 Tab，顺序与名称可由设置→通用调整） ============
@Composable
fun HomePage(
    titles: List<String>,
    currentTab: Int,
    tabOrder: List<Int>,
    onTabChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // v0.2.67：极空页沉浸时隐藏顶部页面 Tab 栏（回主页 = 极空页内双击返回键）
        // v0.2.167：相册页同款沉浸式（双击时间线切换，ImmichUiState.immersive）
        val isImmersive = (tabOrder.getOrElse(currentTab) { 0 } == 6 && JkUiState.immersive) ||
            (tabOrder.getOrElse(currentTab) { 0 } == 8 && my.bridge.com.immich.ImmichUiState.immersive) ||
            (tabOrder.getOrElse(currentTab) { 0 } == 9 && my.bridge.com.aggmonitor.AggMonitorUiState.immersive)
        if (!isImmersive) {
            BridgeTabRow(
                // titles 已按显示顺序解析好（自定义名/默认名）
                titles = titles,
                currentTab = currentTab,
                onTabChange = onTabChange,
            )
        }
        // currentTab 语义=「位置」，经顺序表翻译成页面 id 再分发。
        // coerceIn 兜底：rememberSaveable 恢复的旧索引恒在 0..8，此处防御性钳制。
        when (tabOrder.getOrElse(currentTab) { 0 }) {
            0 -> SmsConversationsPage() // 真实短信页（v0.1.34，原假数据骨架）
            1 -> AudioRelayPage() // 音频中继页（手机放音，原通讯录占位已移除）
            2 -> RelaySwitchPage() // 智能控制页（ESP32 继电器，原「发现」假数据占位已替换）
            3 -> ScanPage() // 快递扫码页（v0.1.94 新增，CameraX + ML Kit 纯本地闭环）
            4 -> VntPage(onExitToHome = { onTabChange(0) }) // 组网页（v0.2.30 新增，VNT 虚拟局域网）
            5 -> my.bridge.com.monitor.MonitorPage(onExitToHome = { onTabChange(0) }) // 监控页（v0.2.140 新增）
            6 -> JikongPage() // 极空保护板页（v0.2.55 新增，BLE 连接 + 状态上报 + 远程控制）
            7 -> AdminWebPage(onExitToHome = { onTabChange(0) }) // 管理后台页（v0.2.15x 从底部工具栏移入，末尾）
            8 -> my.bridge.com.immich.ImmichPage(onExitToHome = { onTabChange(0) }) // 相册页（v0.2.164 新增，Immich 复刻 UI）
            9 -> my.bridge.com.aggmonitor.AggMonitorPage(onExitToHome = { onTabChange(0) }) // 聚合监控（独立页，与旧监控页无关）
        }
        // v0.2.169：自动备份成功横幅（顶层浮层，3 秒自动消失）
        ImmichSuccessBanner()
    }
}

/**
 * 自动备份成功横幅：顶部悬浮胶囊，3 秒后自动消失（用户需求 2026-11-16）。
 * 文案由 ImmichUiState.banner 提供（备份 Worker / 手动上传成功时设置）。
 */
@Composable
private fun ImmichSuccessBanner() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(my.bridge.com.immich.ImmichUiState.banner) {
        val text = my.bridge.com.immich.ImmichUiState.banner ?: return@LaunchedEffect
        visible = true
        kotlinx.coroutines.delay(3000)
        visible = false
        kotlinx.coroutines.delay(300)
        my.bridge.com.immich.ImmichUiState.banner = null
    }
    val bannerText = my.bridge.com.immich.ImmichUiState.banner
    androidx.compose.animation.AnimatedVisibility(
        visible = visible && bannerText != null,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = androidx.compose.ui.Alignment.TopCenter,
        ) {
            androidx.compose.material3.Surface(
                color = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                shadowElevation = 6.dp,
            ) {
                Text(
                    bannerText.orEmpty(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ============ 设置页（五个二级 Tab） ============
@Composable
fun SettingsPage(
    currentTab: Int,
    homeTabOrder: List<Int>,
    homeTabNames: List<String>,
    homeTabHidden: Set<Int>,
    onHomeTabOrderChange: (List<Int>) -> Unit,
    onHomeTabNameChange: (List<String>) -> Unit,
    onHomeTabHiddenChange: (Set<Int>) -> Unit,
    onTabChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BridgeTabRow(
            titles = listOf("通用", "连接", "保活", "上报", "关于"),
            currentTab = currentTab,
            onTabChange = onTabChange,
        )
        when (currentTab) {
            0 -> GeneralSettings(
                homeTabOrder = homeTabOrder,
                homeTabNames = homeTabNames,
                homeTabHidden = homeTabHidden,
                onHomeTabOrderChange = onHomeTabOrderChange,
                onHomeTabNameChange = onHomeTabNameChange,
                onHomeTabHiddenChange = onHomeTabHiddenChange,
            )
            1 -> ConnectionSettings()
            2 -> KeepAliveSettings()
            3 -> ReportSettings()
            4 -> AboutPage()
        }
    }
}

// ============ 二级 Tab 栏（标题不换行；空间不足时可左右滑动） ============
@Composable
private fun BridgeTabRow(
    titles: List<String>,
    currentTab: Int,
    onTabChange: (Int) -> Unit,
) {
    // v0.1.95：4 个 Tab 后均分宽度不够导致文字换行。改为自定义行：
    // 标题 maxLines=1 不换行；Row 横向可滚动（窄屏/超长标题时左右滑动）。
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(scrollState),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        titles.forEachIndexed { index, title ->
            val isSelected = currentTab == index
            Column(
                modifier = Modifier
                    .clickable { onTabChange(index) }
                    .padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = title,
                    fontSize = 15.sp,
                    maxLines = 1,
                    softWrap = false,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) BrandBlue else InactiveColor,
                )
                Spacer(Modifier.height(6.dp))
                // 选中下划线
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(3.dp)
                        .background(
                            if (isSelected) BrandBlue else Color.Transparent,
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
    }
}

// ============ 无界面模式遮挡层（v0.2.51：儿童锁 / 防误触） ============

/**
 * 全屏遮挡层：锁定态下盖住一切内容，拦截所有交互，吞掉返回键防误触退出。
 * 设备端无退出入口（靠管理后台 ui_lock_stop 解除）；但提供「连续点 5 次锁图标」
 * 的隐蔽 PIN 自愈入口——服务器改地址连不上时，可输本地缓存 PIN 临时解锁进设置页改地址。
 */
@Composable
private fun UiLockOverlay(message: String) {
    val context = LocalContext.current
    // 吞掉返回键：锁定态下设备端按返回/Home 都不解除（防误触；Home 只是切后台，
    // 再次点图标仍回到遮挡层）。
    BackHandler { /* 吞掉，不退出 */ }

    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapAt by remember { mutableLongStateOf(0L) }
    var showPinDialog by remember { mutableStateOf(false) }

    // 连续点 5 次（间隔 < 2 秒）触发 PIN 输入
    LaunchedEffect(tapCount) {
        if (tapCount >= 5) {
            showPinDialog = true
            tapCount = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 锁图标（品牌蓝圆徽，与退出提醒冒泡风格一致）；连续点 5 次触发 PIN 自愈入口
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(Color(0xFF1A6EE8), CircleShape)
                    .clickable {
                        val now = System.currentTimeMillis()
                        if (now - lastTapAt > 2000) tapCount = 0
                        lastTapAt = now
                        tapCount++
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "🔒",
                    fontSize = 32.sp,
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = message.ifBlank { "界面已锁定" },
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "当前设备处于无界面模式，操作已暂停\n如需恢复请通过管理后台解除",
                color = Color(0xFF8A919F),
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 20.sp,
            )
        }
    }

    // PIN 输入弹窗（自愈入口）
    if (showPinDialog) {
        UiLockPinDialog(
            onDismiss = { showPinDialog = false },
            onVerified = {
                showPinDialog = false
                UiLockController.grantPinUnlock(context)
            },
        )
    }
}

/** PIN 输入弹窗：本地校验（读缓存 PIN，不依赖服务端在线）。 */
@Composable
private fun UiLockPinDialog(
    onDismiss: () -> Unit,
    onVerified: () -> Unit,
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val hasCachedPin = remember { UiLockController.cachedPin(context).isNotBlank() }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("解锁设备") },
        text = {
            Column {
                Text(
                    text = if (hasCachedPin) {
                        "请输入解锁 PIN（用于临时进入设置页修改服务器地址）"
                    } else {
                        "本设备尚未缓存解锁 PIN（从未成功连接过服务器）。\n请先通过首次配置或管理后台解除无界面模式。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hasCachedPin) {
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            pin = it
                            error = false
                        },
                        label = { Text("PIN") },
                        singleLine = true,
                        isError = error,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            if (hasCachedPin) {
                androidx.compose.material3.TextButton(
                    onClick = {
                        if (UiLockController.verifyPin(context, pin)) {
                            onVerified()
                        } else {
                            error = true
                        }
                    },
                ) { Text("解锁") }
            } else {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("知道了") }
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
