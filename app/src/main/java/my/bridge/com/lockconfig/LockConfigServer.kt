package my.bridge.com.lockconfig

import android.content.Context

import com.google.gson.JsonObject

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

import my.bridge.com.core.common.DiagLog

/**
 * 配置从服务器本地 HTTP 服务（板子 → 手机，监听 0.0.0.0:15167，按当前方案提供服务）。
 *
 * 与对应方案 PC 主服务器的板子接口 1:1 复刻：
 * - GET /api/config?device_id=<设备ID>：设备已配置返回 200 与覆盖项 settings，不存在/未保存返回 404；
 *   设备 ID 非法返回 400；settings 每次请求实时读取本地持久化，保存修改后下一次拉取立即生效；
 * - GET /health：返回 {"ok":true,"service":<方案服务名>,"platform":<平台标识>}（门锁 espS3-remote-config/espS3_220unlock；三轮车 espAutoUnlock-remote-config/espAutoUnlock）；
 * - 所有 JSON 响应统一注入 platform 字段并写 X-Platform 响应头（对齐多项目平台标识对接说明）；
 * - GET /favicon.ico：返回 204；其余路径返回 404 JSON。
 * 响应统一带 Content-Length、Cache-Control: no-store、Connection: close，UTF-8 JSON。
 * 每次处理板子 GET /api/config 在返回响应后写入该方案本地拉取记录，并异步 POST /api/report/pull
 * 向该方案当前选中的 Web 主服务器上报（5 秒超时，失败只记日志，不阻塞/不影响给板子的响应）。
 */
class LockConfigServer(
    private val context: Context,
    private val profile: LockConfigProfile,
) {

    private val appContext: Context = context.applicationContext

    /** 连接处理线程池（每条连接独立处理，避免慢客户端阻塞板子请求）。 */
    private val executor: ExecutorService = Executors.newCachedThreadPool()

    @Volatile
    private var running = false

    private var serverSocket: ServerSocket? = null

    // 启动本地 HTTP 服务：绑定 0.0.0.0:15167 并开始接受连接（绑定失败抛异常由服务层上报）
    fun start() {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress("0.0.0.0", LockConfigSchema.LOCAL_SERVER_PORT))
        serverSocket = socket
        running = true
        Thread({ acceptLoop(socket) }, "lock-config-accept").apply {
            isDaemon = true
            start()
        }
        DiagLog.i(TAG, "[${profile.displayName}] 本地服务器已启动：0.0.0.0:${LockConfigSchema.LOCAL_SERVER_PORT}")
    }

    // 停止本地 HTTP 服务：关闭监听套接字并释放线程池
    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { executor.shutdownNow() }
        DiagLog.i(TAG, "[${profile.displayName}] 本地服务器已停止")
    }

    // 接受连接循环（持续 accept，异常连接单独记录不中断主循环）
    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client: Socket = try {
                socket.accept()
            } catch (e: SocketException) {
                break
            } catch (e: Exception) {
                if (!running) break
                DiagLog.w(TAG, "接受连接异常：${e.message}")
                continue
            }
            try {
                executor.execute {
                    runCatching { handleClient(client) }
                        .onFailure { DiagLog.w(TAG, "处理请求异常：${it.message}") }
                }
            } catch (e: Exception) {
                runCatching { client.close() }
            }
        }
    }

    // 处理单个 HTTP 连接：解析请求行与查询参数，按板子协议返回 JSON
    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 5000
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLineLimited(input, 8192) ?: return

            // 读取并丢弃请求头直到空行（限制总长度，防止异常客户端占用资源）
            var headerBytes = 0
            while (true) {
                val line = readLineLimited(input, 8192) ?: break
                if (line.isEmpty()) break
                headerBytes += line.length
                if (headerBytes > 32768) break
            }

            val out = socket.getOutputStream()
            val boardIp = runCatching { socket.inetAddress?.hostAddress ?: "" }.getOrDefault("")
            val parts = requestLine.trim().split(" ")
            if (parts.size < 2) {
                sendJson(out, 400, errorJson("请求格式错误"))
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            if (method != "GET") {
                sendJson(out, 404, errorJson("Not Found"))
                return
            }
            when (path) {
                "/health" -> {
                    val body = JsonObject()
                    body.addProperty("ok", true)
                    body.addProperty("service", profile.serviceName)
                    sendJson(out, 200, body)
                }
                "/favicon.ico" -> sendEmpty(out, 204)
                "/api/config" -> handleConfig(out, query, boardIp)
                else -> sendJson(out, 404, errorJson("Not Found"))
            }
        }
    }

    // 读取一行请求文本（以换行结束；连接关闭无内容返回 null，超长截断返回）
    private fun readLineLimited(input: BufferedInputStream, limit: Int): String? {
        val buf = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.isEmpty()) null else buf.toString()
            if (b == '\n'.code) return buf.toString().trimEnd('\r')
            if (b == '\r'.code) continue
            if (buf.length >= limit) return buf.toString()
            buf.append(b.toChar())
        }
    }

    // 处理 /api/config?device_id= 请求（返回状态码与 JSON 与对应方案 PC 主服务器完全一致）
    private fun handleConfig(out: OutputStream, query: String, boardIp: String) {
        val deviceId = parseQueryParam(query, "device_id")
        if (!LockConfigSchema.isValidDeviceId(deviceId)) {
            sendJson(out, 400, errorJson("device_id 格式不合法（1~32 位字母/数字/_/-）"))
            recordPull(deviceId, boardIp, 400, false, 0, reportToWeb = false)
            return
        }
        val settings = LockConfigStore.settingsFor(appContext, profile, deviceId)
        if (settings == null) {
            DiagLog.i(TAG, "[${profile.displayName}] 板子查询配置：device_id=$deviceId 本地未配置该设备（返回 404）")
            val body = JsonObject()
            body.addProperty("found", false)
            body.addProperty("device_id", deviceId)
            body.addProperty("error", "device not configured")
            sendJson(out, 404, body)
            recordPull(deviceId, boardIp, 404, false, 0, reportToWeb = true)
            return
        }
        DiagLog.i(TAG, "[${profile.displayName}] 板子拉取配置：device_id=$deviceId 覆盖项=${settings.size()} 项（返回 200）")
        val body = JsonObject()
        body.addProperty("found", true)
        body.addProperty("device_id", deviceId)
        body.add("settings", settings)
        sendJson(out, 200, body)
        recordPull(deviceId, boardIp, 200, true, settings.size(), reportToWeb = true)
    }

    // 记录板子拉取事件：先写该方案本地记录，再异步上报 Web 主服务器（上报失败不影响本地记录与板子响应）
    private fun recordPull(
        deviceId: String,
        boardIp: String,
        status: Int,
        found: Boolean,
        overrideCount: Int,
        reportToWeb: Boolean,
    ) {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        runCatching {
            LockConfigPullLog.append(
                appContext,
                profile,
                PullRecord(
                    time = now,
                    deviceId = deviceId,
                    boardIp = boardIp,
                    status = status,
                    found = found,
                    overrideCount = overrideCount,
                ),
            )
        }.onFailure { DiagLog.w(TAG, "写入本地拉取记录失败：${it.message}") }
        if (reportToWeb) {
            val address = LockConfigStore.selectedWebAddress(appContext, profile)
            LockConfigWebClient.reportPullAsync(address, deviceId, status, found, overrideCount, boardIp)
        }
    }

    // 从查询字符串中解析指定参数（URL 解码、去空白；不存在返回空串）
    private fun parseQueryParam(query: String, key: String): String {
        if (query.isEmpty()) return ""
        for (pair in query.split("&")) {
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) pair.substring(0, idx) else pair
            if (k == key) {
                val v = if (idx >= 0) pair.substring(idx + 1) else ""
                return runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v).trim()
            }
        }
        return ""
    }

    // 发送 UTF-8 JSON 响应（统一注入 platform 字段与 X-Platform 响应头，带 Content-Length / Cache-Control / Connection）
    private fun sendJson(out: OutputStream, code: Int, body: JsonObject) {
        // 所有 JSON 响应统一携带当前方案平台标识（对齐多项目 platform 对接说明，覆盖 /health、/api/config 200/404/400 与错误响应）
        val payload = JsonObject()
        for ((k, v) in body.entrySet()) {
            payload.add(k, v)
        }
        payload.addProperty("platform", profile.platform)
        val data = payload.toString().toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $code ${reasonPhrase(code)}\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("X-Platform: ${profile.platform}\r\n")
            append("Content-Length: ${data.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        runCatching {
            out.write(head)
            out.write(data)
            out.flush()
        }
    }

    // 发送无响应体状态码（如 204 /favicon.ico）
    private fun sendEmpty(out: OutputStream, code: Int) {
        val head = buildString {
            append("HTTP/1.1 $code ${reasonPhrase(code)}\r\n")
            append("Content-Length: 0\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        runCatching {
            out.write(head)
            out.flush()
        }
    }

    // 状态码对应原因短语
    private fun reasonPhrase(code: Int): String = when (code) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        404 -> "Not Found"
        else -> "Error"
    }

    // 构造 {"ok":false,"error":...} 错误响应体
    private fun errorJson(message: String): JsonObject {
        val o = JsonObject()
        o.addProperty("ok", false)
        o.addProperty("error", message)
        return o
    }

    companion object {
        private const val TAG = "LockCfg"
    }
}
