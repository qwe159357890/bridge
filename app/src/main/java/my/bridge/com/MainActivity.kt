package my.bridge.com

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dagger.hilt.android.AndroidEntryPoint
import my.bridge.com.core.ui.theme.BridgeTheme
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusUiState
import my.bridge.com.keepalive.KeepAlivePrefs
import my.bridge.com.vnt.VntAutoStart
import my.bridge.com.keepalive.KeepAliveUtils
import my.bridge.com.ui.MainScreen
import timber.log.Timber

/**
 * 应用主入口。
 *
 * 首次进入时：
 * 1. 全量批量申请「所有安卓可申请的危险权限」——借鉴 Aurelay，原则：申请权限只是「资格」、
 *    本身不耗电（真正耗电的是持有资源，已由保活开关控制），故全量申请。
 * 2. 引导关闭电池优化（保活最有效手段，一次性，用户取消后不再打扰）。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        /**
         * 全量可申请的危险权限（单一事实来源：KeepAliveUtils.runtimePermissions）。
         */
        val RUNTIME_PERMISSIONS: List<String> = KeepAliveUtils.runtimePermissions()
    }

    /** v0.2.31：自动组网每个 Activity 实例只尝试一次，避免旋转/回前台重复触发。 */
    private var vntAutoStartAttempted = false

    /** v0.2.34：SSH 服务冷启动恢复，同上每实例只尝试一次。 */
    private var sshAutoStartAttempted = false

    /** 批量申请危险权限（返回 Map<权限, 是否授予>）。 */
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val granted = results.values.count { it }
            Timber.i("权限申请结果：已授予 $granted / ${results.size}")
            // 二次单独申请「后台定位 / 后台传感器」（与前台权限同批会被系统直接拒绝）
            requestBackgroundPermissions()
        }

    /** 后台定位 / 后台传感器需二次单独申请。 */
    private val backgroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Timber.i("后台定位权限申请结果：$granted")
        }
    private val backgroundSensorLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Timber.i("后台传感器权限申请结果：$granted")
        }

    /**
     * 处理微信消息通知的 deep link。
     *
     * ⚠️ App 已在前台时，通知 PendingIntent 走 [onNewIntent]，`intent` 属性不会自动更新，
     * 必须 `setIntent()`；且 Compose 不会因此重组，故写入 [WechatState.pendingOpenSession]
     * 由 UI 侧消费（见 `MainScreen` 的 LaunchedEffect）。
     */
    /**
     * 处理微信消息通知的 deep link。
     *
     * ⚠️ App 已在前台时，通知 PendingIntent 走 [onNewIntent]，`intent` 属性不会自动更新，
     * 必须 `setIntent()`；且 Compose 不会因此重组，故写入 [WechatState.pendingOpenSession]
     * 由 UI 侧消费（见 `MainScreen` 的 LaunchedEffect）。
     *
     * v0.2.29：除 extra 外**再从 data 兜底取一次**（`bridge://wechat/session/<wxid>`）——
     * 部分 ROM 的 AMS 会保留 action/data 但裁剪 extras；有日志后能一眼看出
     * 「intent 到底有没有送达」（见台账 §6 验证方法）。
     */
    private fun handleWechatDeepLink(intent: Intent?, from: String) {
        val wxid = intent?.getStringExtra(my.bridge.com.wechat.WECHAT_EXTRA_OPEN_SESSION)
            ?.takeIf { it.isNotBlank() }
            ?: intent?.data?.lastPathSegment?.takeIf { it.isNotBlank() }
        Timber.i("通知跳转 → $from: ${wxid ?: "(无会话)"}")
        if (!wxid.isNullOrBlank()) {
            setIntent(intent)
            my.bridge.com.wechat.WechatState.setPendingOpenSession(wxid)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleWechatDeepLink(intent, "onNewIntent")
        handleBleKeyIntent(intent)
        handleBusIntent(intent)
        handleRadioIntent(intent)
        handleWhiteNoiseIntent(intent)
    }

    // 处理公交通知点击跳转（打开实时公交覆盖层）
    private fun handleBusIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(my.bridge.com.bus.BusReminder.EXTRA_OPEN_BUS, false) == true) {
            intent.removeExtra(my.bridge.com.bus.BusReminder.EXTRA_OPEN_BUS)
            BusUiState.open()
        }
    }

    // 处理收音机通知点击跳转（打开收音机覆盖层）
    /**
     * 处理收音机媒体通知点击：打开收音机页（覆盖其它页面由页面组合顺序保证）
     *
     * @param intent 启动或新到达的 Intent
     */
    private fun handleRadioIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(
                my.bridge.com.radio.RadioPlaybackService.EXTRA_OPEN_RADIO,
                false,
            ) != true
        ) return
        intent.removeExtra(my.bridge.com.radio.RadioPlaybackService.EXTRA_OPEN_RADIO)
        my.bridge.com.radio.RadioUiState.showPage = true
        Timber.i("通知跳转 → 收音机页")
    }

    // 处理白噪音通知点击跳转（打开白噪音覆盖层）
    /**
     * 处理白噪音前台服务通知点击：打开白噪音混音台页
     *
     * @param intent 启动或新到达的 Intent
     */
    private fun handleWhiteNoiseIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(
                my.bridge.com.whitenoise.WhiteNoiseService.EXTRA_OPEN_WHITE_NOISE,
                false,
            ) != true
        ) return
        intent.removeExtra(my.bridge.com.whitenoise.WhiteNoiseService.EXTRA_OPEN_WHITE_NOISE)
        my.bridge.com.whitenoise.WhiteNoiseUiState.showPage = true
        Timber.i("通知跳转 → 白噪音页")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleWechatDeepLink(intent, "onCreate")
        handleBleKeyIntent(intent)
        handleBusIntent(intent)
        handleRadioIntent(intent)
        handleWhiteNoiseIntent(intent)
        // 初始化实时公交仓库（恢复上次追踪会话与轮询）
        BusRepository.init(applicationContext)
        enableEdgeToEdge()

        // 全量申请尚未授予的危险权限（任何一条被拒都只记日志，绝不阻断主流程）
        requestRuntimePermissions()
        // 引导关闭电池优化（一次性）
        guideBatteryOptimization()
        // 按存储状态应用「在最近任务中隐藏」（默认开：防上滑/一键清理误杀，见 docs/keepalive/design.md）
        KeepAliveUtils.setExcludeFromRecents(
            this,
            KeepAlivePrefs.getBoolean(this, KeepAlivePrefs.KEY_KEEP_ALIVE_HIDE_RECENTS),
        )

        setContent {
            BridgeTheme {
                MainScreen()
            }
        }
        // 启动后抓取一次竖屏系统栏高度并缓存（供横屏返回竖屏后稳定布局使用）
        window.decorView.post { capturePortraitInsets() }
        window.decorView.postDelayed({ capturePortraitInsets() }, 300)
    }

    // 缓存竖屏正常状态下的状态栏/导航栏高度（避开横屏隐藏系统栏后的 Compose 旧方向 inset）
    private fun capturePortraitInsets() {
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        if (my.bridge.com.aggmonitor.AggMonitorUiState.fullscreenLandscape) return
        val decor = window?.decorView ?: return
        val insets = ViewCompat.getRootWindowInsets(decor) ?: return
        val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())
        val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
        val state = my.bridge.com.aggmonitor.AggMonitorUiState
        if (status.top > 0 && state.portraitTopInsetPx != status.top) {
            state.portraitTopInsetPx = status.top
            my.bridge.com.core.common.DiagLog.i(
                "聚合监控",
                "[系统栏] 缓存竖屏状态栏高度=${status.top}px",
            )
        }
        if (nav.bottom > 0 && state.portraitBottomInsetPx != nav.bottom) {
            state.portraitBottomInsetPx = nav.bottom
            my.bridge.com.core.common.DiagLog.i(
                "聚合监控",
                "[系统栏] 缓存竖屏导航栏高度=${nav.bottom}px",
            )
        }
    }

    override fun onResume() {
        super.onResume()
        window?.decorView?.post { capturePortraitInsets() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window?.decorView?.post { capturePortraitInsets() }
    }

    /**
     * v0.2.31：冷启动自动组网。
     *
     * 放在 `onStart`（而非 `Application.onCreate`）：此时 Activity 已可见，
     * `startForegroundService` 不会撞 Android 12+ 后台启动限制；同时每个实例只试一次。
     * 具体守卫（记忆 / VPN 授权 / 失败不重试）见 [VntAutoStart.tryStart]。
     */
    // 横竖屏/系统栏变化后主动请求重发 WindowInsets，避免 Compose 残留旧方向的导航栏 inset
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window?.decorView?.post {
            ViewCompat.requestApplyInsets(window.decorView)
            window.decorView.requestLayout()
        }
    }

    override fun onStart() {
        super.onStart()
        if (!vntAutoStartAttempted) {
            vntAutoStartAttempted = true
            VntAutoStart.tryStart(this)
        }
        if (!sshAutoStartAttempted) {
            sshAutoStartAttempted = true
            my.bridge.com.ssh.SshAutoStart.tryStart(this)
        }
        // 蓝牙钥匙：每次回到前台都重算一次档位。
        // 不加「只试一次」守卫——这里同时兜底「服务被 ROM 杀掉但总开关仍开」，
        // 且 Activity 已在可见态，startForegroundService 不撞 Android 12+ 后台启动限制。
        my.bridge.com.blekey.BleKeyBroadcastService.evaluate(this)
    }

    /**
     * 蓝牙钥匙通知点击 → 直达详情页。
     *
     * 用 extra 而不是「服务里直接置 UI 标志」：构建通知在状态每变一次都会跑，
     * 那样会在用户毫无操作时把详情页挂起来（v0.3.002 实际存在的 bug）。
     */
    private fun handleBleKeyIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(my.bridge.com.ui.BleKeyUiState.EXTRA_OPEN, false) != true) return
        intent.removeExtra(my.bridge.com.ui.BleKeyUiState.EXTRA_OPEN)
        my.bridge.com.ui.BleKeyUiState.showPage = true
        Timber.i("通知跳转 → 蓝牙钥匙详情页")
    }

    /** 申请尚未授予的危险权限；若无待申请项则跳过。 */
    private fun requestRuntimePermissions() {
        val pending = RUNTIME_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (pending.isEmpty()) {
            Timber.d("所有权限已授予，无需申请")
            return
        }
        try {
            permissionLauncher.launch(pending.toTypedArray())
            Timber.i("已发起权限申请：${pending.size} 项")
        } catch (e: Exception) {
            Timber.e(e, "批量权限申请失败")
        }
    }

    /** 二次单独申请后台定位 + 后台传感器（与前台权限同批会被系统直接拒绝）。 */
    private fun requestBackgroundPermissions() {
        // 后台定位（Android 10+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } catch (e: Exception) {
                Timber.e(e, "后台定位权限申请失败")
            }
        }
        // 后台传感器（Android 13+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS_BACKGROUND) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                backgroundSensorLauncher.launch(Manifest.permission.BODY_SENSORS_BACKGROUND)
            } catch (e: Exception) {
                Timber.e(e, "后台传感器权限申请失败")
            }
        }
    }

    /** 引导关闭电池优化（已加入白名单则跳过；用户拒绝后系统会阻止再次弹窗）。 */
    private fun guideBatteryOptimization() {
        if (!KeepAliveUtils.isIgnoreBatteryOptimization(this)) {
            KeepAliveUtils.requestIgnoreBatteryOptimization(this)
        }
    }
}
