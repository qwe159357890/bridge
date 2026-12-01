package my.bridge.com.ui

import android.os.SystemClock

import javax.inject.Inject

import kotlin.math.abs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import my.bridge.com.speedtest.BuiltinSpeedNodes
import my.bridge.com.speedtest.SpeedNode
import my.bridge.com.speedtest.SpeedTestClient
import my.bridge.com.speedtest.SpeedTestDefaults
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import okhttp3.OkHttpClient
import timber.log.Timber

/** 测速阶段（UI 状态机）。 */
enum class SpeedPhase {
    /** 空闲（未开始 / 已结束）。 */
    IDLE,

    /** 节点探测中（并行测各节点延迟）。 */
    PROBING,

    /** 延迟测试中。 */
    PINGING,

    /** 下载测速中。 */
    DOWNLOADING,

    /** 上传测速中。 */
    UPLOADING,

    /** 全部完成（含用户主动停止 / 出错终止）。 */
    DONE,
}

/**
 * 测速页 UI 状态快照。
 *
 * :param phase: 当前阶段
 * :param node: 当前节点（null = 尚未选择/探测）
 * :param nodeProbe: 节点探测结果（节点名 → 延迟毫秒；null = 不可达）
 * :param pingMs: 延迟中位数（毫秒）
 * :param jitterMs: 抖动（毫秒）
 * :param rateMbps: 仪表当前读数（传输阶段 = 累计均值速率；完成态 = 最终下载均值）
 * :param progress: 当前阶段进度（0..1，字节/时长双闸综合）
 * :param downMbps: 下载均值（Mbps）
 * :param upMbps: 上传均值（Mbps）
 * :param ipInfo: 节点侧看到的 IP/ISP 信息
 * :param error: 错误提示（null = 无）
 */
data class SpeedTestUiState(
    val phase: SpeedPhase = SpeedPhase.IDLE,
    val node: SpeedNode? = null,
    val nodeProbe: Map<String, Long?> = emptyMap(),
    val pingMs: Float? = null,
    val jitterMs: Float? = null,
    val rateMbps: Float = 0f,
    val progress: Float = 0f,
    val downMbps: Float? = null,
    val upMbps: Float? = null,
    val ipInfo: String? = null,
    val error: String? = null,
)

/**
 * 网络测速 ViewModel：状态机 + 瞬时速率采样。
 *
 * 测速流程 = 节点探测（可选）→ 延迟 → 下载 → 上传 → 完成；
 * 传输阶段的速率由本类每 200ms 采样一次字节计数器、按「累计字节 ÷ 累计时长」
 * 计算均值速率后推入 UI 状态（读数稳定，结束值即最终均值），
 * 全程 IO 协程执行、状态仅经 StateFlow 更新，不触碰主线程（铁律：异步不堵塞 UI）。
 *
 * :param okHttpClient: 项目 Hilt 单例 OkHttpClient（经 newBuilder 派生测速专用超时）
 */
@HiltViewModel
class SpeedTestViewModel @Inject constructor(
    okHttpClient: OkHttpClient,
) : ViewModel() {

    /** 测速协议客户端。 */
    private val client = SpeedTestClient(okHttpClient)

    /** UI 状态流（页面 collectAsState 渲染）。 */
    private val _state = MutableStateFlow(SpeedTestUiState())
    val state = _state.asStateFlow()

    /** 进行中的测速/探测任务（停止测速 = cancel 整棵任务树）。 */
    private var testJob: Job? = null

    // 并行探测全部内置节点延迟，自动选择最快节点
    /**
     * 并行探测全部内置节点延迟。
     *
     * 每节点 3 次小请求取中位数；全部完成后把结果表推入 UI 状态，
     * 并在当前未选节点时自动选中延迟最低的可达节点。
     */
    fun probeNodes() {
        if (testJob?.isActive == true) return
        testJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(phase = SpeedPhase.PROBING, nodeProbe = emptyMap(), error = null) }
            val probes = probeAllNodes()
            val fastest = probes.entries
                .filter { it.value != null }
                .minByOrNull { it.value!! }
                ?.key
            _state.update { s ->
                s.copy(
                    phase = SpeedPhase.IDLE,
                    nodeProbe = probes.mapKeys { it.key.name },
                    node = s.node ?: fastest,
                )
            }
            Timber.i("节点探测完成：${probes.entries.joinToString { "${it.key.name}=${it.value ?: "不可达"}ms" }}")
        }
    }

    // 手动选择节点
    /**
     * 手动选择测速节点。
     *
     * :param node: 用户在节点选择器点选的节点
     */
    fun selectNode(node: SpeedNode) {
        _state.update { it.copy(node = node) }
        Timber.i("手动选择测速节点：${node.name}")
    }

    // 开始测速（节点未定时先自动探测选最快）
    /**
     * 开始测速。
     *
     * 当前未选节点时先并行探测全部节点并自动选最快者，再依状态机跑
     * 延迟 → 下载 → 上传 → 完成；任何阶段异常终止到 DONE 并带错误提示。
     * 传输阶段字节/时长双闸保证流量克制（下载 30MB / 上传 15MB / 10 秒）。
     */
    fun startTest() {
        if (testJob?.isActive == true) return
        testJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                var node = _state.value.node
                if (node == null) {
                    _state.update { it.copy(phase = SpeedPhase.PROBING, error = null) }
                    val probes = probeAllNodes()
                    node = probes.entries
                        .filter { it.value != null }
                        .minByOrNull { it.value!! }
                        ?.key
                        ?: BuiltinSpeedNodes.ALL.first()
                    _state.update { s ->
                        s.copy(
                            nodeProbe = probes.mapKeys { it.key.name },
                            node = s.node ?: node,
                        )
                    }
                    Timber.i("自动选择测速节点：${node.name}")
                }
                runTest(node!!)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 用户主动停止：状态已由 stopTest 置为 DONE，这里只安静退场
                Timber.i("测速任务被取消（用户停止）")
            } catch (e: Exception) {
                Timber.e(e, "测速失败")
                _state.update { s ->
                    s.copy(phase = SpeedPhase.DONE, error = "测速失败：${e.message ?: "网络异常"}")
                }
            }
        }
    }

    // 停止测速（取消整棵任务树，保留已测出的部分结果）
    /**
     * 停止测速。
     *
     * 取消测速任务树（传输循环逐块检查协程活跃，停止延迟低于 300ms），
     * 已完成的阶段结果保留展示。
     */
    fun stopTest() {
        if (testJob?.isActive == true) {
            testJob?.cancel()
            // 保留仪表当前读数与已测阶段结果，只切阶段状态
            _state.update { s -> s.copy(phase = SpeedPhase.DONE) }
            Timber.i("用户停止测速（已完成阶段的结果保留展示）")
        }
    }

    // 探测全部节点（3 次小请求取中位数）
    /**
     * 并行探测全部内置节点。
     *
     * :return: 节点 → 延迟毫秒（中位数）；null = 该节点不可达
     */
    private suspend fun probeAllNodes(): Map<SpeedNode, Long?> = coroutineScope {
        BuiltinSpeedNodes.ALL.map { node ->
            async {
                val samples = runCatching { client.measurePingLatencies(node, 3) }.getOrDefault(emptyList())
                node to samples.takeIf { it.isNotEmpty() }?.let { medianOf(it).toLong() }
            }
        }.map { it.await() }.toMap()
    }

    // 按状态机执行完整测速（延迟 → 下载 → 上传）
    /**
     * 按状态机执行完整测速：延迟 → 下载 → 上传。
     *
     * :param node: 目标节点
     */
    private suspend fun runTest(node: SpeedNode) {
        // 重置历史结果，进入延迟阶段
        _state.update {
            it.copy(
                node = node,
                phase = SpeedPhase.PINGING,
                pingMs = null,
                jitterMs = null,
                rateMbps = 0f,
                progress = 0f,
                downMbps = null,
                upMbps = null,
                ipInfo = null,
                error = null,
            )
        }

        // 阶段 1：延迟（首样本含建连开销，统计时丢弃）
        val samples = client.measurePingLatencies(node)
        if (samples.size < 3) {
            throw IOException("节点「${node.name}」不可达，请换节点重试")
        }
        val ping = medianOf(samples.drop(1))
        val jitter = jitterOf(samples.drop(1))
        _state.update { it.copy(pingMs = ping, jitterMs = jitter) }
        Timber.i("延迟测试完成（${node.name}）：ping=${ping}ms jitter=${jitter}ms")

        // IP/ISP 信息（仅展示，失败忽略）
        client.fetchIpInfo(node)?.let { info ->
            _state.update { it.copy(ipInfo = info) }
        }

        // 阶段 2：下载（先单流预热建立连接、张开 TCP 窗口，不计入统计）
        val downAvg = runTransferPhase(node, SpeedPhase.DOWNLOADING, SpeedTestDefaults.DOWNLOAD_BUDGET_BYTES)
        _state.update { it.copy(downMbps = downAvg) }
        Timber.i("下载测速完成（${node.name}）：均值 ${"%.1f".format(downAvg)} Mbps")

        // 阶段 3：上传（同样先预热）
        val upAvg = runTransferPhase(node, SpeedPhase.UPLOADING, SpeedTestDefaults.UPLOAD_BUDGET_BYTES)
        _state.update { it.copy(upMbps = upAvg) }
        Timber.i("上传测速完成（${node.name}）：均值 ${"%.1f".format(upAvg)} Mbps")

        // 全部完成（仪表定格最终下载均值，不归零——「测速完成」时用户要看的是结果值）
        _state.update { it.copy(phase = SpeedPhase.DONE, rateMbps = downAvg, progress = 1f) }
    }

    // 执行一个传输阶段（预热 + 并行传输 + 200ms 采样均值速率 + 汇总均值）
    /**
     * 执行一个传输阶段。
     *
     * 先单流预热一小段（建立连接、张开 TCP 窗口）；再并行传输跑满
     * 字节/时长双闸，期间每 200ms 采样字节计数器计算**累计均值速率**推入 UI
     * （累计均值从阶段起点起算，读数稳定不闪跳，结束值即最终均值）；
     * 结束后按预热后的基线字节与耗时汇总正式均值速率（排除慢启动失真）。
     *
     * 预热流量与正式流量共用同一计数器：仪表从预热期就有读数（避免 0.00 空窗），
     * 仅最终均值统计以预热结束为基线。
     *
     * :param node: 目标节点
     * :param phase: 传输阶段（DOWNLOADING / UPLOADING）
     * :param budget: 字节预算
     * :return: 该阶段均值速率（Mbps）
     */
    private suspend fun runTransferPhase(
        node: SpeedNode,
        phase: SpeedPhase,
        budget: Long,
    ): Float {
        _state.update { it.copy(phase = phase, rateMbps = 0f, progress = 0f) }

        val counter = AtomicLong()
        val t0 = SystemClock.elapsedRealtime()
        var avgMbps = 0f
        coroutineScope {
            val ticker = launch { sampleLoop(counter, budget, t0) }
            try {
                // 预热：单流拉/推一个数据块即止（流量计入展示计数器，仪表预热期就有读数）
                runCatching {
                    if (phase == SpeedPhase.DOWNLOADING) {
                        client.runDownload(
                            node = node,
                            budgetBytes = SpeedTestDefaults.DOWNLOAD_CHUNK_BYTES,
                            maxDurationMs = 5_000,
                            parallel = 1,
                            counter = counter,
                        )
                    } else {
                        client.runUpload(
                            node = node,
                            budgetBytes = SpeedTestDefaults.UPLOAD_CHUNK_BYTES,
                            maxDurationMs = 3_000,
                            parallel = 1,
                            counter = counter,
                        )
                    }
                }.onFailure { Timber.w(it, "预热失败（忽略，正式测速阶段会再报错）") }

                // 正式传输：并行多流；均值统计以预热结束为基线（排除慢启动）
                val baseBytes = counter.get()
                val baseT = SystemClock.elapsedRealtime()
                if (phase == SpeedPhase.DOWNLOADING) {
                    client.runDownload(
                        node = node,
                        budgetBytes = budget,
                        maxDurationMs = SpeedTestDefaults.TRANSFER_MAX_MS,
                        counter = counter,
                    )
                } else {
                    client.runUpload(
                        node = node,
                        budgetBytes = budget,
                        maxDurationMs = SpeedTestDefaults.TRANSFER_MAX_MS,
                        counter = counter,
                    )
                }
                val formalBytes = counter.get() - baseBytes
                val formalMs = (SystemClock.elapsedRealtime() - baseT).coerceAtLeast(1)
                // Mbps = 字节 × 8 ÷ 秒 ÷ 1e6 = 字节 × 8 ÷ (毫秒 × 1000)
                avgMbps = formalBytes * 8f / (formalMs * 1000f)
                // 阶段收尾把均值同步到仪表，避免结束瞬间读数回落
                _state.update { it.copy(rateMbps = avgMbps, progress = 1f) }
            } finally {
                ticker.cancel()
            }
        }
        return avgMbps
    }

    // 采样循环（每 200ms 按累计字节算均值速率推入 UI）
    /**
     * 速率采样循环。
     *
     * 每 200ms 读一次字节计数器，按「自阶段起点累计字节 ÷ 累计时长」计算
     * **累计均值速率**（Mbps）推入 UI；累计均值读数稳定（无块间隙 0.00 闪跳、
     * 无瞬时尖峰），且随传输进行逐步逼近最终均值。
     *
     * :param counter: 累计字节计数器
     * :param budget: 本阶段字节预算
     * :param t0: 本阶段起始时刻（elapsedRealtime 基准）
     */
    private suspend fun sampleLoop(counter: AtomicLong, budget: Long, t0: Long) {
        // delay 本身可被取消：协程取消时在 delay 处自然退出
        while (true) {
            delay(200)
            val now = SystemClock.elapsedRealtime()
            val cur = counter.get()
            val elapsed = now - t0
            if (elapsed > 0) {
                // Mbps = 字节 × 8 ÷ (毫秒 × 1000)；counter 自 t0 起从 0 计数
                val rate = cur * 8f / (elapsed * 1000f)
                val progress = minOf(
                    cur.toFloat() / budget,
                    elapsed.toFloat() / SpeedTestDefaults.TRANSFER_MAX_MS,
                )
                _state.update { it.copy(rateMbps = rate, progress = progress.coerceIn(0f, 1f)) }
            }
        }
    }

    // 取中位数
    /**
     * 取中位数。
     *
     * :param v: 样本列表
     * :return: 中位数（偶数个样本取中间两数均值）
     */
    private fun medianOf(v: List<Long>): Float {
        val sorted = v.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid].toFloat()
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2f
        }
    }

    // 计算抖动（相邻样本差绝对值的均值）
    /**
     * 计算抖动。
     *
     * :param v: 样本列表
     * :return: 相邻样本差的绝对值平均（毫秒）
     */
    private fun jitterOf(v: List<Long>): Float {
        if (v.size < 2) return 0f
        return v.zipWithNext { a, b -> abs(a - b) }.average().toFloat()
    }
}
