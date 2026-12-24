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

    /** 进入工具页面：按设置自动连接，并启动电量刷新。 */
    fun enter() {
        warned = -1
        timerSync()
        if (memory.state.value.settings.autoConnect) {
            connect()
        }
    }

    /** 离开工具页面：停止刷新、断开连接、让未完成连接作废。 */
    fun shutdown() {
        linkSeq++
        timerJob?.cancel()
        timerJob = null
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
