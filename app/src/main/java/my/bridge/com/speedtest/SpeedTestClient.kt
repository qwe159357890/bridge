package my.bridge.com.speedtest

import android.os.SystemClock

import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

import kotlin.random.Random

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import timber.log.Timber

/**
 * 测速参数默认值（集中在文件顶部，不在方法内硬编码，按需统一调整）。
 *
 * 流量克制是硬约束：公共测速节点是高校公益资源，默认下载 30MB + 上传 15MB，
 * 且传输阶段 10 秒双闸截止（快线路按时间截断、慢线路按字节截断）。
 */
object SpeedTestDefaults {

    /** 单次下载请求的字节数（LibreSpeed ckSize 单位是 MB，须整 MB）。 */
    const val DOWNLOAD_CHUNK_BYTES = 4L * 1024 * 1024

    /** 单次上传请求的字节数（1MB，与官方 worker 的 1.25MB 量级一致）。 */
    const val UPLOAD_CHUNK_BYTES = 1024L * 1024

    /** 下载阶段总字节预算（流量闸）。 */
    const val DOWNLOAD_BUDGET_BYTES = 30L * 1024 * 1024

    /** 上传阶段总字节预算（流量闸）。 */
    const val UPLOAD_BUDGET_BYTES = 15L * 1024 * 1024

    /** 下载/上传阶段时长上限（毫秒，时间闸），与预算先到者为准。 */
    const val TRANSFER_MAX_MS = 10_000L

    /** 传输阶段并行流数（官方 worker 亦为多流并行，避免单 TCP 流喂不满高带宽线路）。 */
    const val PARALLEL_STREAMS = 3

    /** 延迟采样次数（首样本含建连开销，统计时丢弃）。 */
    const val PING_SAMPLES = 8

    /** 延迟样本间隔（毫秒）。 */
    const val PING_GAP_MS = 60L
}

/**
 * LibreSpeed 协议测速客户端（按 references/librespeed-speedtest-tmp 后端源码 1:1 复刻）。
 *
 * 协议三件套（详见 backend/garbage.php、backend/empty.php、backend/getIP.php）：
 * - 下载：GET {dl 路径}?ckSize=N（N 单位 MB）→ 返回 N MB 随机字节流
 * - 上传：POST {ul 路径} 任意字节 → 服务端接收即丢弃
 * - 延迟：GET {ping 路径} → 立即 200，测完整往返
 * Cloudflare 端点为同构适配（__down?bytes= / __up / meta），无任何私有协议。
 *
 * 瞬时速率的采样职责不在本类：传输循环只把累计字节累加进调用方持有的
 * [AtomicLong]，由 ViewModel 每 200ms 采样一次计算瞬时速率。
 *
 * :param baseClient: 项目 Hilt 单例 OkHttpClient（本类通过 newBuilder 派生专用超时）
 */
class SpeedTestClient(baseClient: OkHttpClient) {

    /** 延迟/信息探测专用客户端（短超时，快速判定节点不可达）。 */
    private val pingClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    /** 传输专用客户端（超时放宽适配慢线路；关闭连接失败重试避免污染速率统计）。 */
    private val transferClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // 探测节点延迟：连续发若干次小请求，返回每次往返毫秒
    /**
     * 探测节点延迟。
     *
     * 连续发送若干次小请求（LibreSpeed 走 ping 路径，Cloudflare 用 bytes=0），
     * 记录每次完整往返毫秒数；单次超时/失败只丢弃该样本，全部失败返回空表
     * （由调用方视为节点不可达）。
     *
     * :param node: 目标节点
     * :param samples: 采样次数
     * :return: 成功样本的往返毫秒列表（可能少于 samples 个；空表 = 节点不可达）
     */
    suspend fun measurePingLatencies(
        node: SpeedNode,
        samples: Int = SpeedTestDefaults.PING_SAMPLES,
    ): List<Long> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Long>()
        repeat(samples) { index ->
            try {
                val request = Request.Builder().url(node.pingUrl()).build()
                val t0 = SystemClock.elapsedRealtime()
                pingClient.newCall(request).execute().use { resp ->
                    // 必须把响应体读完，否则 keep-alive 连接作废（不影响计时，包体极小）
                    resp.body?.bytes()
                }
                result += SystemClock.elapsedRealtime() - t0
            } catch (e: Exception) {
                Timber.w(e, "延迟样本失败（节点 ${node.name}）：${e.message}")
            }
            if (index != samples - 1) delay(SpeedTestDefaults.PING_GAP_MS)
        }
        result
    }

    // 拉取节点侧 IP/ISP 信息（仅展示用）
    /**
     * 拉取节点侧看到的 IP/ISP 信息（仅结果页展示，失败由调用方忽略）。
     *
     * LibreSpeed getIP.php 返回 processedString（IP）；
     * Cloudflare /meta 返回 ip 与 asOrganization（ISP）。
     *
     * :param node: 目标节点
     * :return: 展示字符串（如「112.10.x.x｜China Telecom」）；节点无该路径或解析失败返回 null
     */
    suspend fun fetchIpInfo(node: SpeedNode): String? = withContext(Dispatchers.IO) {
        val url = node.ipInfoUrl() ?: return@withContext null
        try {
            val request = Request.Builder().url(url).build()
            pingClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val o = JSONObject(body)
                when (node.kind) {
                    SpeedNodeKind.LIBRESPEED -> o.optString("processedString").takeIf { it.isNotBlank() }
                    SpeedNodeKind.CLOUDFLARE -> {
                        val ip = o.optString("ip").takeIf { it.isNotBlank() } ?: return@withContext null
                        val isp = o.optString("asOrganization").takeIf { it.isNotBlank() }
                        if (isp != null) "$ip｜$isp" else ip
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "拉取 IP 信息失败（节点 ${node.name}）：${e.message}")
            null
        }
    }

    // 下载测速主循环（并行多流，字节/时长双闸）
    /**
     * 下载测速主循环。
     *
     * 并行多个工作协程反复发起 4MB 下载请求并流式读入（不落盘），实收字节
     * 累加进 counter；字节预算或时长上限任一触发即停，读取循环逐块检查
     * 协程活跃保证「停止测速」及时生效。
     *
     * :param node: 目标节点
     * :param budgetBytes: 总字节预算（以 counter 当前值为准判定）
     * :param maxDurationMs: 时长上限（毫秒）
     * :param parallel: 并行流数
     * :param counter: 累计字节计数器（调用方持有，供速率采样）
     */
    suspend fun runDownload(
        node: SpeedNode,
        budgetBytes: Long,
        maxDurationMs: Long,
        parallel: Int = SpeedTestDefaults.PARALLEL_STREAMS,
        counter: AtomicLong,
    ) {
        val deadline = SystemClock.elapsedRealtime() + maxDurationMs
        coroutineScope {
            repeat(parallel) {
                launch(Dispatchers.IO) {
                    while (
                        isActive &&
                        counter.get() < budgetBytes &&
                        SystemClock.elapsedRealtime() < deadline
                    ) {
                        val request = Request.Builder()
                            .url(node.downloadUrl(SpeedTestDefaults.DOWNLOAD_CHUNK_BYTES))
                            .build()
                        transferClient.newCall(request).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                throw IOException("下载请求失败：HTTP ${resp.code}（节点 ${node.name}）")
                            }
                            val input = resp.body?.byteStream()
                                ?: throw IOException("下载响应无实体（节点 ${node.name}）")
                            val buf = ByteArray(64 * 1024)
                            while (isActive) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                counter.addAndGet(n.toLong())
                                if (counter.get() >= budgetBytes) break
                                if (SystemClock.elapsedRealtime() >= deadline) break
                            }
                        }
                    }
                }
            }
        }
    }

    // 上传测速主循环（并行多流，字节/时长双闸）
    /**
     * 上传测速主循环。
     *
     * 并行多个工作协程反复 POST 1MB 随机数据块（服务端 empty.php/__up 接收即丢弃），
     * 每次请求完成后把整块字节累加进 counter；预算/时长/协程取消任一触发即停。
     *
     * :param node: 目标节点
     * :param budgetBytes: 总字节预算（以 counter 当前值为准判定）
     * :param maxDurationMs: 时长上限（毫秒）
     * :param parallel: 并行流数
     * :param counter: 累计字节计数器（供速率采样）
     */
    suspend fun runUpload(
        node: SpeedNode,
        budgetBytes: Long,
        maxDurationMs: Long,
        parallel: Int = SpeedTestDefaults.PARALLEL_STREAMS,
        counter: AtomicLong,
    ) {
        val deadline = SystemClock.elapsedRealtime() + maxDurationMs
        val chunk = ByteArray(SpeedTestDefaults.UPLOAD_CHUNK_BYTES.toInt())
        Random.nextBytes(chunk)
        val contentType = "application/octet-stream".toMediaType()
        coroutineScope {
            repeat(parallel) {
                launch(Dispatchers.IO) {
                    while (
                        isActive &&
                        counter.get() < budgetBytes &&
                        SystemClock.elapsedRealtime() < deadline
                    ) {
                        val request = Request.Builder()
                            .url(node.uploadUrl())
                            .post(chunk.toRequestBody(contentType))
                            .build()
                        transferClient.newCall(request).execute().use { resp ->
                            if (!resp.isSuccessful) {
                                throw IOException("上传请求失败：HTTP ${resp.code}（节点 ${node.name}）")
                            }
                        }
                        counter.addAndGet(chunk.size.toLong())
                    }
                }
            }
        }
    }
}
