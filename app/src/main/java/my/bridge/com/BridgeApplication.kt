package my.bridge.com

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import my.bridge.com.core.network.api.BridgeApiClient
import my.bridge.com.core.network.ws.BridgeConnectionManager
import my.bridge.com.core.storage.DeviceStore
import my.bridge.com.keepalive.KeepAliveService
import my.bridge.com.scanner.ScanSyncClient
import timber.log.Timber
import javax.inject.Inject

/**
 * Bridge 应用入口。
 *
 * 职责：
 * 1. 初始化 Hilt DI 容器；
 * 2. 初始化日志（Timber）；
 * 3. 无条件拉起常驻保活服务（保活与业务解耦，借鉴 Aurelay）；
 * 4. 启动后端连接（设备标识初始化 → 注册 → WebSocket 长连接）；
 * 5. 安装崩溃自动上报。
 */
@HiltAndroidApp
class BridgeApplication : Application() {

    @Inject
    lateinit var connectionManager: BridgeConnectionManager

    @Inject
    lateinit var deviceStore: DeviceStore

    @Inject
    lateinit var apiClient: BridgeApiClient

    @Inject
    lateinit var musicStateReporter: my.bridge.com.media.MusicStateReporter

    @Inject
    lateinit var reportManager: my.bridge.com.report.ReportManager

    @Inject
    lateinit var bluetoothMediaButtonListener: my.bridge.com.media.BluetoothMediaButtonListener

    @Inject
    lateinit var webSocketClient: dagger.Lazy<my.bridge.com.core.network.ws.BridgeWebSocketClient>

    override fun onCreate() {
        super.onCreate()

        // 日志：先初始化落盘目录（files/logs/），再桥接 Timber → DiagLog 内存缓冲
        // （release 也必须 plant，否则后端拉日志看不到网络层/无障碍/媒体等关键模块的日志）；
        // debug 额外 plant DebugTree 刷 Logcat，便于本地开发。
        my.bridge.com.core.common.DiagLog.init(this)
        Timber.plant(DiagLogTree())
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        // 安装崩溃自动上报（在连接/保活之前，尽早覆盖）
        CrashReporter(this, deviceStore, apiClient).install(enabled = true)

        // v0.2.27：前台/后台计数监听。开关「设置 → 通用 → 切到后台立即结束」打开时，
        // 一旦所有 Activity 都 stop 就结束整个进程（AppExit）。默认关闭，这里只装监听不杀进程。
        AppExit.install(this)

        // v0.2.47：自动恢复无障碍服务。退出应用时（AppExit.kill）为真正杀进程会先
        // disableInSettings 移除无障碍绑定；此处冷启动时无感恢复（系统自动绑定，无需用户
        // 手动到系统设置开启）。未授予 WRITE_SECURE_SETTINGS 时静默跳过（降级为手动开启）。
        my.bridge.com.automation.a11y.BridgeAccessibilityService.enableInSettings(this)

        // 无条件拉起常驻保活服务
        KeepAliveService.start(this)

        // 启动后端长连接（设备注册 + WebSocket）
        connectionManager.start()

        // 音乐播放状态上报（状态变化 → WS message 通道 → 管理后台实时展示/按钮联动）
        musicStateReporter.start()

        // 蓝牙耳机媒体按键监听（正常补获模式：其它媒体没在播时才持有焦点接按键，
        // 有媒体开播即让位、停播自动补获，事件驱动零轮询）。按键 → Toast + WS 上报后台。
        my.bridge.com.media.BridgeApplicationContextHolder.init(this)
        bluetoothMediaButtonListener.start(this)

        // 提示音预热（v0.2.23）：SoundPool 解码是异步的，启动时 load 好，
        // 避免第一条新消息「无声」（音源照参考 PC 客户端 MSN消息.wav）。
        my.bridge.com.wechat.WechatSound.init(this)

        // 微信（center-server）**进程级**运行时：连接常开，不随页面销毁而断。
        // 离开微信页仍要实时收消息并通知，因此这里就启动；未配置服务器时内部自行跳过。
        // 不新增前台服务——进程存活复用上面的 KeepAliveService 保活体系。
        my.bridge.com.wechat.WechatRuntime.start(this)

        // 主动上报总管：周期位置上报（服务定时+WorkManager 兜底）+ 新短信即推 +
        // 接收服务端 config_update 推送（后台远程开关，默认双开）
        reportManager.start()

        // 极空 BMS 控制器：注入 WS 客户端，供状态上报（jikong_state）与管理后台远程控制
        my.bridge.com.jikong.JikongController.attach(webSocketClient.get())

        // 极空里程台账同步器（统计页 v0.2.85）：注入 REST 客户端 + 设备凭据
        my.bridge.com.jikong.JikongStatsSync.attach(apiClient, deviceStore)

        // 极空花费台账同步器（花费统计页 v0.2.16x）：注入 REST 客户端 + 设备凭据
        my.bridge.com.jikong.JikongExpenseSync.attach(apiClient, deviceStore)

        // 快递扫码多端同步器（v0.3.021）：注入 REST 客户端 + 设备凭据 + 主 WS（订阅 scan_changed）
        ScanSyncClient.attach(apiClient, deviceStore, webSocketClient.get(), this)

        // 极空语音播报（v0.2.90）：注入 REST 客户端 + 设备凭据（在线 edge-tts 合成 + 缓存）
        my.bridge.com.jikong.JikongSpeaker.attach(apiClient, deviceStore)

        // 极空靠近自动连接（v0.2.107）：开关开则拉起监听服务。覆盖三条链路：
        // 用户开开关（设置页即时 evaluate）、进程被杀重建（Application 重建走这里）、
        // 开机（BootReceiver → KeepAliveService → 进程创建 → Application.onCreate）。
        // evaluate 内部查开关，关时不启动（幂等，无脑调用安全）。
        my.bridge.com.jikong.JikongProximityService.evaluate(this)

        // 相册自动备份（Immich 集成）：开关开则注册 MediaStore 内容触发 Observer
        // （幂等 KEEP 重排；关闭时内部直接跳过，不注册零消耗）
        my.bridge.com.immich.ImmichBackup.ensureRegistered(this)

        // 蓝牙钥匙广播（v0.3.001）：开关开则拉起前台服务。覆盖三条链路：
        // 用户开开关（页面即时调用）、进程被杀重建（Application 重建走这里）、
        // 开机（BootReceiver → KeepAliveService → 进程创建 → Application.onCreate）。
        // evaluate 内部查开关，关时不启动（幂等，无脑调用安全）。
        my.bridge.com.blekey.BleKeyBroadcastService.evaluate(this)

        Timber.i("BridgeApplication 初始化完成")
    }
}
