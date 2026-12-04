package my.bridge.com.core.network.ws

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import android.os.Process
import android.os.SystemClock
import timber.log.Timber
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.pow
import kotlin.random.Random

/**
 * Bridge WebSocket 客户端。
 *
 * 负责与服务端 `/ws` 的长连接全生命周期，与后端协议一一对应：
 *   - 握手：连接后首条消息 hello（携带 device_id + 可选 token + 可选昵称）；
 *   - 心跳：每 [WsConfig.HEARTBEAT_INTERVAL_MS] 发 ping，超时未收 pong 判断线；
 *   - 断线检测 + 指数退避重连（含 ±20% 抖动）；
 *   - 顶旧/踢下线：收到 close 且 reason=replaced/server_kick 时停止重连；
 *   - 命令：收到 command 消息 → 查注册表执行 → command_result 回执。
 *
 * 对外暴露 [state]（连接状态）与 [listener]（推送回调）。
 *
 * @param okHttpClient 共享的 OkHttpClient（统一超时/日志策略）
 * @param gson JSON 序列化器
 * @param deviceIdProvider 设备标识提供者（ANDROID_ID，惰性读取避免初始化时序耦合）
 * @param tokenProvider token 提供者（可为空，auth.enabled=false 时允许无 token）
 * @param deviceNameProvider 设备昵称提供者（可为空，缺省用 device_id）
 * @param uptimeSecondsProvider 进程运行时长提供者（秒，可为空，缺省用系统计算）
 * @param onBeforeHello 每次连接成功、发送 hello 之前调用的钩子（挂起）。用于「注册设备」
 *   确保服务端注册表与连接同步——服务端重启后注册表清空，重连时借此自动补注册。
 * @param onAuthFailure 收到 close code=4004（unauthorized，token 失效）时调用的钩子（挂起）。
 *   用于「token 失效后主动重新注册」——返回 true 表示已刷新 token，本轮连接会立即用新 token
 *   重连；返回 false 表示重注册失败，按普通断线退避重连（下次 onBeforeHello 再尝试）。
 *   服务端重启后内存注册表清空，旧 token 全部失效，靠此钩子显式自愈而非隐式依赖重连兜底。
 * @param listener 推送回调（可选）
 * @param commandExecutors 命令执行器表（command 名 -> 执行器）
 */
class BridgeWebSocketClient(
    private val okHttpClient: OkHttpClient,
    private val gson: Gson,
    private val deviceIdProvider: () -> String,
    private val tokenProvider: () -> String?,
    private val deviceNameProvider: () -> String? = { null },
    private val uptimeSecondsProvider: () -> Long? = { null },
    /** 本机所有局域网 IPv4 列表提供者（供服务端 adb 匹配与用户交叉确认；缺省为空）。 */
    private val localIpsProvider: () -> List<String> = { emptyList() },
    /** 客户端版本号提供者（写入 hello，供服务端日志/后台展示；缺省为空）。 */
    private val appVersionProvider: () -> String? = { null },
    private val onBeforeHello: (suspend () -> Unit)? = null,
    private val onAuthFailure: (suspend () -> Boolean)? = null,
    private val listener: WsMessageListener? = null,
    private val commandExecutors: Map<String, CommandExecutor> = emptyMap(),
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 全局推送监听（TYPE_MESSAGE 通道）：应用层组件（如上报配置同步）经此接收
     * 服务端推送，与构造注入的 [listener] 并存。客户端为进程级单例，
     * 组件在应用启动时赋值一次即可。
     */
    @Volatile
    var globalPushListener: WsMessageListener? = null

    /**
     * 附加推送监听集合（TYPE_MESSAGE 通道）。与 [globalPushListener]（单实例，
     * 供上报配置同步独占）并存——多业务组件各注册一个，互不覆盖。
     */
    private val additionalPushListeners = CopyOnWriteArrayList<WsMessageListener>()

    /** 追加一个推送监听（不覆盖 [globalPushListener]）。 */
    fun addPushListener(listener: WsMessageListener) {
        if (!additionalPushListeners.contains(listener)) {
            additionalPushListeners.add(listener)
        }
    }

    private val _state = MutableStateFlow(WsConnectionState.DISCONNECTED)
    val state: StateFlow<WsConnectionState> = _state.asStateFlow()

    /**
     * 握手完成信号：hello 已发出、服务端接受连接后为 true。
     *
     * 协议约定服务端首条消息必须是 hello，任何业务上行（音乐状态补报等）必须等到
     * 本信号为 true 才允许发送——否则会在握手前抢跑，被服务端判 4002 断开，
     * 造成「连接→拒绝→重连」死循环。每次发起新连接时重置为 false，重连后会重新发出。
     */
    private val _handshakeReady = MutableStateFlow(false)
    val handshakeReady: StateFlow<Boolean> = _handshakeReady.asStateFlow()

    @Volatile
    private var webSocket: WebSocket? = null

    /** 当前等待 pong 的 CompletableDeferred（收到 pong 时 complete）。 */
    private val pongSignal = AtomicReference<CompletableDeferred<Unit>?>(null)

    @Volatile
    private var reconnectAttempt: Int = 0

    private var connectJob: Job? = null

    /** 是否被顶旧/踢下线/主动停止（停止自动重连）。 */
    @Volatile
    private var shouldStop: Boolean = false

    /** 启动连接（幂等：已连接或正在连接则忽略）。 */
    fun start() {
        if (connectJob?.isActive == true) return
        shouldStop = false
        reconnectAttempt = 0
        connectJob = scope.launch { connectLoop() }
    }

    /** 主动停止：关闭当前连接并停止重连。 */
    fun stop() {
        shouldStop = true
        connectJob?.cancel()
        connectJob = null
        try {
            webSocket?.close(1000, "client stop")
        } catch (e: Exception) {
            Timber.w(e, "关闭 WebSocket 失败")
        }
        webSocket = null
        pongSignal.getAndSet(null)?.complete(Unit)
        _state.value = WsConnectionState.STOPPED
    }

    /** 服务地址变更后重连：关闭当前连接，按新地址重新连接。 */
    fun reconnect() {
        Timber.i("服务地址已更新，触发重连：${ServerAddress.wsUrl()}")
        // 关闭旧连接（不设 shouldStop，允许自动重连）
        connectJob?.cancel()
        connectJob = null
        try {
            webSocket?.close(1000, "server address changed")
        } catch (e: Exception) {
            Timber.w(e, "关闭旧 WebSocket 失败")
        }
        webSocket = null
        pongSignal.getAndSet(null)?.complete(Unit)
        // 重置退避，重新开始连接循环
        shouldStop = false
        reconnectAttempt = 0
        connectJob = scope.launch { connectLoop() }
    }

    /**
     * 连接主循环：连接 → 读消息直到断线 → 按退避重连。
     *
     * 若服务端以 4004（token 失效）拒绝，先执行 [onAuthFailure] 重新注册，
     * 成功后立即用新 token 重连（不等待退避）；失败则按普通断线退避，交由
     * 下次连接的 [onBeforeHello] 兜底再试。
     */
    private suspend fun connectLoop() {
        while (scope.isActive && !shouldStop) {
            val unauthorized = connectOnce()
            if (shouldStop) break

            // token 失效：先重注册，成功则立即重连（本轮 backoff 置零，快速自愈）
            if (unauthorized) {
                val refreshed = try {
                    onAuthFailure?.invoke() ?: false
                } catch (e: Exception) {
                    Timber.w(e, "token 失效重注册钩子异常（按普通断线退避）")
                    false
                }
                if (refreshed) {
                    reconnectAttempt = 0
                    continue
                }
                // 重注册失败：退避后重连，onBeforeHello 会再次尝试注册
                Timber.w("token 失效且自动重注册失败，退避后重试")
            }

            // 指数退避 + 抖动
            val backoff = backoffDelay(reconnectAttempt)
            _state.value = WsConnectionState.RECONNECTING
            Timber.d("重连等待 ${backoff}ms（第 ${reconnectAttempt + 1} 次）")
            delay(backoff)
            reconnectAttempt++
        }
    }

    /**
     * 单次连接尝试：阻塞直到连接结束（onClosed / onFailure）。
     *
     * 返回值：服务端主动以鉴权失败（code=4004）关闭时为 true，其余为 false。
     * 由 [connectLoop] 据此决定是否先执行「token 失效重注册」再重连。
     */
    private suspend fun connectOnce(): Boolean {
        _state.value = WsConnectionState.CONNECTING
        // 新连接开始：先关闭握手信号，杜绝上一条连接残留的 true 让业务消息抢跑
        _handshakeReady.value = false

        val request = Request.Builder().url(ServerAddress.wsUrl()).build()
        val closed = CompletableDeferred<Unit>()
        // 本次连接是否被服务端以「鉴权失败」拒绝（close code=4004）
        val unauthorized = AtomicBoolean(false)

        val listenerImpl = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                this@BridgeWebSocketClient.webSocket = webSocket
                _state.value = WsConnectionState.CONNECTED
                reconnectAttempt = 0
                // 连接成功：先执行「注册设备」钩子（幂等），确保服务端注册表与本连接同步，
                // 再发送 hello 握手。注册失败不阻断连接（auth 关闭时允许无 token）。
                scope.launch {
                    try {
                        onBeforeHello?.invoke()
                    } catch (e: Exception) {
                        Timber.w(e, "连接前注册钩子失败（继续握手）")
                    }
                    sendHello(webSocket)
                    // hello 已发出，此后才允许业务消息（音乐状态补报等）上线
                    _handshakeReady.value = true
                    launchHeartbeat(webSocket)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // 服务端拒绝：4004 表示 token 失效（unauthorized），标记为鉴权失败
                if (code == 4004) {
                    unauthorized.set(true)
                    Timber.w("鉴权失败：token 失效或未注册（close code=4004），将触发自动重注册")
                }
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Timber.i("WebSocket 已关闭：code=$code reason=$reason")
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Timber.w("WebSocket 连接失败/断开：${t.message}")
                closed.complete(Unit)
            }
        }

        okHttpClient.newWebSocket(request, listenerImpl)
        closed.await()
        this@BridgeWebSocketClient.webSocket = null
        pongSignal.getAndSet(null)?.complete(Unit)
        return unauthorized.get()
    }

    /** 发送 hello 握手消息。 */
    private fun sendHello(webSocket: WebSocket) {
        val data = JsonObject().apply {
            addProperty("device_id", deviceIdProvider())
            tokenProvider()?.let { addProperty("token", it) }
            deviceNameProvider()?.let { addProperty("device_name", it) }
            // 上报进程运行时长（秒），供管理后台展示「APP 已运行 XX」
            val uptime = uptimeSecondsProvider() ?: defaultUptimeSeconds()
            addProperty("uptime_seconds", uptime)
            // 上报本机全部 IPv4（WiFi/蜂窝/热点等）：服务端 adb 匹配任一命中即可，
            // 同时在管理后台展示，供用户二次确认 adb 操作的是这台手机
            val ips = localIpsProvider()
            if (ips.isNotEmpty()) {
                add("ips", gson.toJsonTree(ips))
            }
            // 上报客户端版本号：服务端日志/后台可直接确认设备运行版本，避免版本怀疑
            appVersionProvider()?.let { addProperty("app_version", it) }
        }
        val envelope = WsEnvelope.make(WsEnvelope.TYPE_HELLO, data)
        webSocket.send(envelope.toJson(gson))
        Timber.i("已发送 hello（device=${data["device_id"]}）")
    }

    /** 默认的进程运行时长：基于进程启动到现在的耗时（秒）。 */
    private fun defaultUptimeSeconds(): Long {
        // Process.getStartElapsedRealtime() 返回进程启动时刻的 elapsedRealtime（API 24+）
        return (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000
    }

    /** 心跳循环：周期发 ping，超时未收 pong 则主动断开触发重连。 */
    private fun launchHeartbeat(webSocket: WebSocket) {
        scope.launch {
            while (isActive && !shouldStop && webSocket == this@BridgeWebSocketClient.webSocket) {
                // 对齐到心跳栅格：与微信 WS 共用一次无线唤醒（见 WsConfig.delayToNextGrid）
                delay(WsConfig.delayToNextGrid())
                if (webSocket != this@BridgeWebSocketClient.webSocket) break

                val deferred = CompletableDeferred<Unit>()
                pongSignal.set(deferred)
                // 心跳携带当前保活时长，供服务端实时刷新「保活时长」（握手快照会冻结，故心跳同步上报）
                val pingData = JsonObject().apply {
                    val uptime = uptimeSecondsProvider() ?: defaultUptimeSeconds()
                    addProperty("uptime_seconds", uptime)
                }
                webSocket.send(WsEnvelope.make(WsEnvelope.TYPE_PING, pingData).toJson(gson))

                val gotPong = withTimeoutOrNull(WsConfig.PONG_TIMEOUT_MS) {
                    deferred.await()
                } != null

                if (!gotPong && webSocket == this@BridgeWebSocketClient.webSocket) {
                    Timber.w("ping 超时未收到 pong，主动断开重连")
                    webSocket.close(1000, "pong timeout")
                    break
                }
                pongSignal.compareAndSet(deferred, null)
            }
        }
    }

    /** 处理入站消息。 */
    private fun handleMessage(text: String) {
        val envelope = WsEnvelope.fromJson(gson, text) ?: run {
            Timber.d("忽略非法消息：$text")
            return
        }
        when (envelope.type) {
            WsEnvelope.TYPE_PONG -> {
                pongSignal.getAndSet(null)?.complete(Unit)
            }
            WsEnvelope.TYPE_CLOSE -> {
                val reason = envelope.data?.get("reason")?.asString
                Timber.i("收到服务端 close：reason=$reason")
                // 被顶旧或踢下线 → 停止重连
                if (reason == "replaced" || reason == "server_kick") {
                    shouldStop = true
                }
                webSocket?.close(1000, "server close")
            }
            WsEnvelope.TYPE_MESSAGE -> {
                Timber.d("收到推送：${envelope.data}")
                try {
                    listener?.onMessage(envelope.data)
                } catch (e: Exception) {
                    Timber.w(e, "推送回调异常")
                }
                try {
                    // 全局推送监听（config_update 等）：应用层组件经此接收服务端推送
                    globalPushListener?.onMessage(envelope.data)
                } catch (e: Exception) {
                    Timber.w(e, "全局推送回调异常")
                }
                // 附加推送监听（scan_changed 等多业务组件）：逐个分发，异常隔离
                for (l in additionalPushListeners) {
                    try {
                        l.onMessage(envelope.data)
                    } catch (e: Exception) {
                        Timber.w(e, "附加推送回调异常")
                    }
                }
            }
            WsEnvelope.TYPE_COMMAND -> {
                handleCommand(envelope.data)
            }
            else -> {
                Timber.d("忽略消息类型：${envelope.type}")
            }
        }
    }

    /** 处理服务端下发的命令：查注册表执行 → 回执。 */
    private fun handleCommand(data: JsonObject?) {
        val command = Command.fromData(data)
        if (command == null) {
            Timber.w("收到非法命令消息：$data")
            return
        }
        val executor = commandExecutors[command.command]
        if (executor == null) {
            Timber.w("未注册的命令：${command.command}")
            sendCommandResult(
                CommandResult(command.commandId, command.command, false, "不支持的命令：${command.command}")
            )
            return
        }
        scope.launch {
            val result = try {
                executor.execute(command)
            } catch (e: Exception) {
                Timber.e(e, "命令执行异常：${command.command}")
                CommandResult(command.commandId, command.command, false, "执行异常：${e.message}")
            }
            sendCommandResult(result)
        }
    }

    /** 发送命令执行回执。 */
    private fun sendCommandResult(result: CommandResult) {
        val envelope = WsEnvelope.make(WsEnvelope.TYPE_COMMAND_RESULT, result.toJsonObject())
        webSocket?.send(envelope.toJson(gson))
        Timber.i("命令回执：${result.command} success=${result.success} ${result.message}")
    }

    /**
     * 发送业务上行消息（TYPE_MESSAGE 通道，如音乐播放状态上报）。
     *
     * @return 是否已投递给 OkHttp 队列（未连接返回 false，调用方自行决定是否重试）
     */
    fun sendBusinessMessage(data: JsonObject): Boolean {
        val ws = webSocket ?: return false
        // 握手未完成前静默丢弃：协议要求服务端首条消息必须是 hello
        if (!_handshakeReady.value) return false
        return try {
            ws.send(WsEnvelope.make(WsEnvelope.TYPE_MESSAGE, data).toJson(gson))
        } catch (e: Exception) {
            Timber.w(e, "发送业务消息失败")
            false
        }
    }

    /**
     * 发送二进制业务帧（媒体流分片专用，v0.1.56）：替代 base64 文本通道，
     * 省 33% 上行流量（base64 膨胀 +1/3，2.5Mbps 实际占 3.3Mbps → 回到 2.5Mbps）。
     *
     * 帧格式：`[2B 大端头长][头 JSON（即 envelope.data，event=media_stream）][原始负载]`。
     * WS text/binary 是独立 opcode，服务端按帧类型区分，与既有 JSON 文本协议共存。
     *
     * @return 是否已投递给 OkHttp 队列（未连接返回 false，调用方自行决定是否重试）
     */
    fun sendBusinessBinary(header: JsonObject, payload: ByteArray): Boolean {
        val ws = webSocket ?: return false
        if (!_handshakeReady.value) return false
        return try {
            val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
            if (headerBytes.size > 0xFFFF) return false
            val frame = ByteArray(2 + headerBytes.size + payload.size)
            frame[0] = (headerBytes.size shr 8).toByte()
            frame[1] = (headerBytes.size and 0xFF).toByte()
            headerBytes.copyInto(frame, 2)
            payload.copyInto(frame, 2 + headerBytes.size)
            ws.send(frame.toByteString(0, frame.size))
        } catch (e: Exception) {
            Timber.w(e, "发送二进制业务帧失败")
            false
        }
    }

    /** 计算指数退避 + 抖动。
     *
     * 关键修复（负数退避的根因）：旧实现 `RECONNECT_BASE_MS * 2.0.pow(attempt)` 在
     * `attempt` 累积过大（连接长期连不上时 `reconnectAttempt` 无限自增）时，
     * `2.0.pow(63)` 溢出为 Long.MIN_VALUE，乘以 base 后仍是负数；而 `coerceAtMost(60s)`
     * 对负数无效（负数 < 60s 恒成立），最终 `delay(负数)` 变成**立即返回的空转**，
     * 形成「重连等待 -883ms」的疯狂重连死循环（手机日志里 1.7 万次重连即此）。
     *
     * 修复：把指数先对「能产生最大退避的指数上界」做 coerceAtMost，彻底杜绝溢出。
     * base=1000ms，max=60000ms，2^n 到 60 秒时 n≈6，故指数上界取 6 即可封顶且不溢出。
     */
    private fun backoffDelay(attempt: Int): Long {
        // 指数上界：2^6 = 64 > 60000/1000 = 60，取 6 保证 exp 最大 64000ms，随后 coerce 到 60s。
        // 即便 attempt 传进超大值（Integer 上限），也只会安全封顶，不再溢出为负数。
        val maxExp = 6
        val safeAttempt = attempt.coerceIn(0, maxExp)
        val exp = WsConfig.RECONNECT_BASE_MS * (1L shl safeAttempt)
        val capped = exp.coerceAtMost(WsConfig.RECONNECT_MAX_MS)
        val jitter = 1 + Random.nextDouble(-WsConfig.RECONNECT_JITTER, WsConfig.RECONNECT_JITTER)
        return (capped * jitter).toLong()
    }
}
