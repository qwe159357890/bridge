package my.bridge.com.paperang

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 喵喵机打印页内的共享运行时状态：连接状态机 + 电量定时刷新 + 低电量提醒。
 *
 * 对应原型 v3 的 `connectPrinter` / `pollBattery` / `checkLow` / `enterTool` / `leaveTool`。
 * 连接与电量刷新只在工具页面内进行，离开页面立即停止并断开（由页面 onDispose 调用 [shutdown]）。
 */
class PaperangUi(val context: Context, val memory: PaperangMemory) {

    /**
     * 保活间隔（秒）：每隔这么久给打印机发一条轻量查询，防止它在空闲一段时间后自动断开
     * （断开后指示灯回到闪烁、打印时报 Broken pipe）。官方 App 连上后绿灯常亮就是靠持续保活。
     *
     * 这个值是保守估计，还没有在真机上标定：如果真机上绿灯仍然会闪、打印仍偶发 Broken pipe，
     * 把它调小（例如 5）；如果对打印机打扰明显，可以调大。
     */
    private val keepaliveSec = 10L

    /** 连接状态：idle 未连接 / connecting 连接中 / on 已连接 / fail 连接失败。 */
    var link by mutableStateOf("idle")
        private set

    var battery by mutableStateOf<Int?>(null)
        private set

    var batteryAt by mutableStateOf(0L)
        private set

    var deviceName by mutableStateOf("")
        private set

    var firmware by mutableStateOf("")
        private set

    var serial by mutableStateOf("")
        private set

    /** 是否正在打印（打印期间暂停电量刷新）。 */
    var printing by mutableStateOf(false)

    /** 是否忙（连接/查询/打印进行中）。 */
    var busy by mutableStateOf(false)
        private set

    /** 连接流水号：离开页面后让未完成的连接作废。 */
    private var linkSeq = 0

    /** 本次进入页面后已提醒到的电量。 */
    private var warned = -1

    private var timerJob: Job? = null

    private var keepaliveJob: Job? = null

    private val scope = CoroutineScope(Dispatchers.Default)

    var session: PaperangSession? = null
        private set

    val append: (String) -> Unit = { line ->
        try { Timber.tag("Paperang").i("[Paperang] %s", line) } catch (_: Exception) {}
    }

    val onConnected: Boolean get() = link == "on"

    fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** 进入工具页面：按设置自动连接，并启动电量刷新与保活。 */
    fun enter() {
        warned = -1
        timerSync()
        keepaliveSync()
        if (memory.state.value.settings.autoConnect) {
            connect()
        }
    }

    /** 离开工具页面：停止刷新、断开连接、让未完成连接作废。 */
    fun shutdown() {
        linkSeq++
        timerJob?.cancel()
        timerJob = null
        keepaliveJob?.cancel()
        keepaliveJob = null
        printing = false
        busy = false
        link = "idle"
        battery = null
        session?.let { try { it.close() } catch (_: Exception) {} }
        session = null
    }

    /** 连接打印机（未连接或连接失败时）。返回是否已连上。 */
    fun connect(): Boolean {
        if (link == "on" || link == "connecting") return link == "on"
        val seq = ++linkSeq
        link = "connecting"
        busy = true
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    val s = PaperangSession(append)
                    val adapter = PaperangSession.adapter(context)
                    if (adapter == null || !adapter.isEnabled) {
                        append("✗ 蓝牙没有开启，请先打开蓝牙")
                        return@withContext false
                    }
                    if (!s.connect(adapter)) return@withContext false
                    s.onDisconnect = { handleDisconnect(s) }
                    val probed = s.probe()
                    session = s
                    probed
                }
                if (seq != linkSeq) return@launch   // 期间离开页面，作废
                if (ok) {
                    link = "on"
                    deviceName = session?.deviceName ?: ""
                    pollBattery()
                } else {
                    link = "fail"
                    battery = null
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq == linkSeq) {
                    link = "fail"
                    battery = null
                }
            } finally {
                if (seq == linkSeq) busy = false
            }
        }
        return false
    }

    /** 查询一次电量。 */
    fun pollBattery() {
        if (link != "on" || printing) return
        val s = session ?: return
        scope.launch {
            try {
                val b = withContext(Dispatchers.IO) { s.queryBattery() }
                if (b != null) {
                    battery = b
                    batteryAt = System.currentTimeMillis()
                    checkLow()
                } else {
                    // 不应答：界面显示「电量未知」，定时刷新自动停用
                    battery = null
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 查询失败不打断
            }
        }
    }

    private fun checkLow() {
        val b = battery ?: return
        val t = memory.state.value.settings.lowWarn
        if (b > t) { warned = -1; return }
        if (warned < 0 || b <= warned - 10) {
            warned = b
            toast("打印机电量 $b%，请及时充电")
        }
    }

    /** 打印回调：打印前暂停刷新，打完后立刻刷新一次。 */
    fun onPrintStarted() { printing = true }

    fun onPrintFinished() {
        printing = false
        pollBattery()
    }

    /**
     * 打印长时间没有结束时强制中断。关闭连接会让卡住的写操作立刻失败，
     * 之后界面显示未连接，下次打印时重新连接。
     */
    fun abortPrint() {
        linkSeq++
        timerJob?.cancel()
        timerJob = null
        keepaliveJob?.cancel()
        keepaliveJob = null
        session?.let { try { it.close() } catch (_: Exception) {} }
        session = null
        link = "fail"
        battery = null
    }

    /** 按设置启动/停止电量刷新定时器。 */
    fun timerSync() {
        timerJob?.cancel()
        timerJob = null
        val interval = memory.state.value.settings.battInterval
        if (interval <= 0) return
        timerJob = scope.launch {
            while (isActive) {
                delay(interval * 1000L)
                pollBattery()
            }
        }
    }

    /**
     * 保活定时器：每隔 [keepaliveSec] 秒给打印机发一条轻量查询，防止它空闲超时断开。
     * 只在「已连接且未打印」时发；结果不更新界面（电量刷新走 [timerSync]），纯粹是让连接保持活跃。
     */
    private fun keepaliveSync() {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive) {
                delay(keepaliveSec * 1000L)
                if (link != "on" || printing) continue
                val s = session ?: continue
                try {
                    withContext(Dispatchers.IO) { s.queryBattery() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 保活失败通常说明连接已断，断开回调会负责把状态复位
                }
            }
        }
    }

    /**
     * 打印前调用：界面显示「已连接」，但底层 socket 其实已经断开（打印机空闲超时）时，
     * 把状态复位成「未连接」，这样 [startPrint] 会重新连接，而不是拿一个已断的会话去写导致 Broken pipe。
     */
    fun resetIfBroken() {
        if (link == "on" && session?.isOpen != true) {
            session?.let { try { it.close() } catch (_: Exception) {} }
            session = null
            link = "idle"
            battery = null
        }
    }

    /** 对端意外断开（reader 线程回调）：把界面状态从「已连接」改回「未连接」。 */
    private fun handleDisconnect(s: PaperangSession) {
        if (session === s && link == "on") {
            link = "idle"
            battery = null
            append("打印机连接已断开（空闲超时或被抢占）")
        }
    }

    var toastText by mutableStateOf<String?>(null)
        private set

    private fun toast(t: String) {
        toastText = t
        scope.launch {
            delay(2200)
            if (toastText == t) toastText = null
        }
    }
}
