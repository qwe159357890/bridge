package my.bridge.com.paperang

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 喵喵打印机的常驻会话管理器（跨命令共享单例）。
 *
 * 服务于 PC 端下发的 paperang_open / paperang_status / paperang_print / paperang_close：
 * - open：连接 + 探测 + 保持会话 + 启动保活定时器；
 * - status：只读当前状态快照（连接状态实时、电量由保活定时器刷新，最多延迟 10 秒）；
 * - print：复用会话打印，断连自动重连（不关闭连接）；
 * - close：停保活 + 关闭会话。
 *
 * 保活：每 KEEPALIVE_SEC 秒对打印机发一次 queryBattery，防止空闲超时断开（绿灯常亮）。
 * 断连检测：PaperangSession.onDisconnect 回调（reader 线程）实时把状态复位为 disconnected，
 * 并停掉保活定时器；重新 open（或打印时）再重连。
 *
 * 线程安全：所有公开方法用 synchronized(lock) 串行化。open 里的 connect/probe 是建立连接
 * 的必经阻塞，在锁内串行执行（保证同一时刻只有一次建连）；保活定时器里的 queryBattery
 * 在锁外执行，避免长时间持锁。
 */
object PaperangSessionManager {

    private const val KEEPALIVE_SEC = 10L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private var session: PaperangSession? = null
    private var keepaliveJob: Job? = null

    /** 状态：idle 未连接 / connected 已连接 / disconnected 已断开。 */
    @Volatile
    private var state = "idle"

    private var battery: Int? = null
    private var deviceName = ""
    private var protocol = "02"
    private var firmware = ""
    private var serial = ""

    /** 是否已连接（会话存在且 socket 仍开）。 */
    fun isConnected(): Boolean = synchronized(lock) {
        state == "connected" && session?.isOpen == true
    }

    /** 建立并保持连接（幂等：已连接直接返回快照；否则先释放再重建）。返回设备信息。 */
    fun open(context: Context): Map<String, Any?> = synchronized(lock) {
        if (state == "connected" && session?.isOpen == true) {
            return@synchronized snapshotLocked()
        }
        teardownLocked()
        val s = PaperangSession { msg -> Timber.i("paperang: %s", msg) }
        val adapter = PaperangSession.adapter(context)
            ?: throw IllegalStateException("设备不支持蓝牙")
        if (!s.connect(adapter)) {
            throw IllegalStateException("蓝牙连接失败")
        }
        s.onDisconnect = { onDisconnected() }
        if (!s.probe()) {
            try { s.close() } catch (_: Exception) {}
            throw IllegalStateException("打印机未响应（探测失败）")
        }
        session = s
        deviceName = s.deviceName
        protocol = s.protocol
        firmware = s.firmware
        serial = s.serial
        battery = s.queryBattery()
        state = "connected"
        startKeepaliveLocked()
        snapshotLocked()
    }

    /** 只读当前状态快照（不主动查询，避免与保活定时器重复、避免持锁阻塞）。 */
    fun status(): Map<String, Any?> = synchronized(lock) { snapshotLocked() }

    /** 释放会话并停止保活。 */
    fun close() = synchronized(lock) { teardownLocked() }

    /** 取当前会话（供 print 复用）；无连接返回 null。 */
    fun currentSession(): PaperangSession? = synchronized(lock) {
        if (state == "connected" && session?.isOpen == true) session else null
    }

    /** 状态快照（供 open/status 回执）。 */
    private fun snapshotLocked(): Map<String, Any?> = mapOf(
        "status" to state,
        "device_name" to deviceName,
        "protocol" to protocol,
        "firmware" to firmware,
        "serial" to serial,
        "battery" to battery,
    )

    /** 对端断开回调（reader 线程）：复位状态并停保活；不自动后台重连（打印/重新 open 时再连）。 */
    private fun onDisconnected() = synchronized(lock) {
        if (state == "connected") {
            state = "disconnected"
            battery = null
            keepaliveJob?.cancel()
            keepaliveJob = null
            Timber.i("paperang: 打印机连接已断开")
        }
    }

    /** 启动保活定时器：每 KEEPALIVE_SEC 秒发一次 queryBattery，打断空闲超时并刷新电量缓存。 */
    private fun startKeepaliveLocked() {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive) {
                delay(KEEPALIVE_SEC * 1000L)
                val s = synchronized(lock) { if (state == "connected") session else null }
                if (s == null) continue
                try {
                    s.queryBattery()?.let { b -> synchronized(lock) { battery = b } }
                } catch (_: Exception) {
                    // 保活失败通常说明连接已断，onDisconnect 会复位状态
                }
            }
        }
    }

    /** 内部释放：停保活 + 关会话 + 复位状态。调用方需已持有 lock。 */
    private fun teardownLocked() {
        keepaliveJob?.cancel()
        keepaliveJob = null
        session?.let { try { it.close() } catch (_: Exception) {} }
        session = null
        state = "idle"
        battery = null
    }
}
