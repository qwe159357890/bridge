package my.bridge.com.aggmonitor

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.PlayerView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import my.bridge.com.R
import my.bridge.com.core.common.DiagLog
import java.io.FileOutputStream

private const val TAG = "聚合监控"

/** 后台清理作用域：离开播放页时的 stopLive 放到 IO 线程，避免主线程被管理器锁/网络阻塞。 */
private val liveCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * 六平台统一 PCM16 音频增强处理器（播放侧，对所有音源生效）。
 *
 * 虽然六平台音频来源不同（AAC-ADTS 8k/16k、A-law→AAC 8k、RTSP 直出等），
 * 但经 ExoPlayer 解码后统一是 PCM16，因此在 AudioSink 前做一次统一处理即可：
 * - 90Hz 一阶高通：去直流/低频风噪与桌面震动；
 * - 300~2800Hz 人声频段轻微增强（presence mix）；
 * - 慢速自适应噪声底估计 + 噪声门（低于噪声底约 8dB 衰减，保留少量底噪避免抽吸感）；
 * - AGC 自动增益（目标 RMS 0.08，最大 +26dB，最小 -6dB），适配乔安老款极低电平，同时对
 *   正常音量平台不进行大幅放大；
 * - 末尾限幅到 int16，防破音。
 */
private class AudioEnhanceProcessor : BaseAudioProcessor() {

    private var sampleRate = 16000
    private var channels = 1
    private var hpAlpha = 0f
    private var lpLowA = 0f
    private var lpHighA = 0f
    private var envAttack = 0f
    private var envRelease = 0f
    private var noiseDown = 0f
    private var noiseUp = 0f
    private var gateAttack = 0f
    private var gateRelease = 0f
    private var gainAttack = 0f
    private var gainRelease = 0f

    private var hpX = FloatArray(0)
    private var hpY = FloatArray(0)
    private var lpLow = FloatArray(0)
    private var lpHigh = FloatArray(0)
    private var env = FloatArray(0)
    private var noise = FloatArray(0)
    private var gate = FloatArray(0)
    private var gain = FloatArray(0)

    // AGC 与频段参数（可后续按平台微调）
    private val targetRms = 0.08f
    private val maxGain = 20f       // ≈ +26dB（覆盖乔安 TUTK 约 -50dBFS 极低电平）
    private val minGain = 0.5f      // ≈ -6dB
    private val presenceMix = 0.30f

    /** 根据采样率/声道数初始化滤波器与平滑系数。 */
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channels = inputAudioFormat.channelCount.coerceIn(1, 2)
        val fs = sampleRate.toFloat()
        hpAlpha = 1f / (1f + (2f * Math.PI.toFloat() * 90f / fs))
        lpLowA = smoothCoef(fs, 300f)
        lpHighA = smoothCoef(fs, minOf(2800f, fs * 0.42f))
        envAttack = coefByMs(10f)
        envRelease = coefByMs(200f)
        noiseDown = coefByMs(300f)
        noiseUp = coefByMs(5000f)
        gateAttack = coefByMs(8f)
        gateRelease = coefByMs(120f)
        gainAttack = coefByMs(20f)
        gainRelease = coefByMs(400f)
        resetState()
        return inputAudioFormat
    }

    /** 计算一阶低通平滑系数（截止频率越低系数越小）。 */
    private fun smoothCoef(fs: Float, cutoff: Float): Float =
        1f - exp(-2f * Math.PI.toFloat() * cutoff / fs)

    /** 计算时间常数（毫秒）对应的一阶平滑系数。 */
    private fun coefByMs(tauMs: Float): Float =
        1f - exp(-1f / (sampleRate * (tauMs / 1000f)))

    /** 重置全部滤波器与包络状态。 */
    private fun resetState() {
        hpX = FloatArray(channels)
        hpY = FloatArray(channels)
        lpLow = FloatArray(channels)
        lpHigh = FloatArray(channels)
        env = FloatArray(channels)
        noise = FloatArray(channels) { 0.0008f }
        gate = FloatArray(channels) { 1f }
        gain = FloatArray(channels) { 1f }
    }

    /** 音频流 flush 时重置状态，避免跨段残留包络造成突变。 */
    override fun onFlush() {
        resetState()
    }

    /** 音频处理器重置时清空状态。 */
    override fun onReset() {
        resetState()
    }

    /** 逐样本处理 PCM16：高通→人声增强→噪声门→AGC→限幅。 */
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        inputBuffer.order(ByteOrder.nativeOrder())
        val out = replaceOutputBuffer(inputBuffer.remaining())
        out.order(ByteOrder.nativeOrder())
        var ch = 0
        while (inputBuffer.remaining() >= 2) {
            val x = inputBuffer.short.toFloat() / 32768f
            // 90Hz 高通
            val hp = hpAlpha * (hpY[ch] + x - hpX[ch])
            hpX[ch] = x
            hpY[ch] = hp
            // 300~2800Hz 人声频段估计
            lpLow[ch] += (hp - lpLow[ch]) * lpLowA
            lpHigh[ch] += (hp - lpHigh[ch]) * lpHighA
            val s = hp + (lpLow[ch] - lpHigh[ch]) * presenceMix
            // 快速峰值包络
            val ae = abs(s)
            env[ch] += (ae - env[ch]) * (if (ae > env[ch]) envAttack else envRelease)
            // 慢速噪声底跟踪
            noise[ch] += (env[ch] - noise[ch]) * (if (env[ch] < noise[ch]) noiseDown else noiseUp)
            // 噪声门：低于噪声底约 2.6 倍时衰减到 0.2，平滑开关
            val gateThresh = maxOf(noise[ch] * 2.6f, 0.0006f)
            val targetGate = if (env[ch] < gateThresh) 0.2f else 1f
            gate[ch] += (targetGate - gate[ch]) *
                (if (targetGate > gate[ch]) gateAttack else gateRelease)
            // AGC 自动增益
            val desired = (targetRms / maxOf(env[ch] * gate[ch], 0.0006f)).coerceIn(minGain, maxGain)
            gain[ch] += (desired - gain[ch]) *
                (if (desired < gain[ch]) gainAttack else gainRelease)
            var y = s * gain[ch] * gate[ch]
            if (y > 1f) y = 1f else if (y < -1f) y = -1f
            out.putShort((y * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            ch++
            if (ch >= channels) ch = 0
        }
        if (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()
    }
}

/**
 * 统一音频增强渲染器工厂：六个平台全部启用 AudioEnhanceProcessor（ExoPlayer PCM 阶段统一处理）。
 */
private class AudioEnhanceRenderersFactory(context: android.content.Context) :
    DefaultRenderersFactory(context) {

    /** 构建带统一音频增强处理器的 AudioSink（固定 PCM16 输出以便处理器生效）。 */
    override fun buildAudioSink(
        context: android.content.Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val builder = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(AudioEnhanceProcessor()))
        return builder.build()
    }
}

/**
 * 聚合监控全屏直播播放器（P1：千里眼 relay RTSP）。
 *
 * 流程：
 * 1. 后台向适配器取实时播放地址（千里眼 = vnplayer BFF relay RTSP）；
 * 2. Media3 ExoPlayer + RtspMediaSource（强制 RTP over TCP）播放；
 * 3. 首帧渲染后从 TextureView 抓取一帧保存为设备封面，并通知设备列表刷新；
 * 4. 失败/断开显示错误与重试按钮（重新取址重建媒体源）；
 * 5. 离开组合时释放播放器（保证设备单路观看会话释放）。
 */
@Composable
fun AggLivePlayer(device: AggDevice, title: String = device.name, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("正在获取云端播放地址…") }
    var connected by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableIntStateOf(0) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    // 播放器随组合创建，离开组合立即释放（设备单路观看流约束）
    val exoPlayer = remember {
        // 六平台统一在 ExoPlayer PCM 阶段做高通+人声增强+噪声门+AGC
        ExoPlayer.Builder(context, AudioEnhanceRenderersFactory(context))
            .build()
            .apply { playWhenReady = true }
    }

    // 返回键优先关闭播放器
    BackHandler { onClose() }

    // 释放播放器与适配器直播会话（GST 本地 TS 转发需显式停止 relay/编码器）
    DisposableEffect(Unit) {
        DiagLog.i(TAG, "聚合直播页面打开：${device.platform.label} $title（${device.deviceId}，型号=${device.model}）")
        onDispose {
            // 关键：stopLive 可能等待 LiveManager 锁/网络/ICE（最长数十秒），必须放后台线程执行，
            // 否则返回/桌面时主线程阻塞会触发 ANR 崩溃（历史“加载中返回崩溃”根因）
            val plat = device.platform
            val did = device.deviceId
            liveCleanupScope.launch {
                runCatching { AggMonitorStore.adapter(plat).stopLive(did) }
            }
            runCatching { exoPlayer.release() }
            DiagLog.i(TAG, "聚合直播已释放：${plat.label} $title")
        }
    }

    // 播放事件监听
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "IDLE"
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> "READY"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "UNKNOWN($playbackState)"
                }
                DiagLog.i(TAG, "聚合直播状态 $stateName：${device.platform.label} $title")
                when (playbackState) {
                    Player.STATE_BUFFERING -> if (error == null) status = "正在缓冲…"
                    Player.STATE_READY -> {
                        connected = true
                        status = "已连接"
                    }
                    Player.STATE_ENDED -> {
                        connected = false
                        status = "连接已断开"
                        error = "连接已断开，请重试"
                    }
                    else -> {}
                }
            }

            override fun onRenderedFirstFrame() {
                connected = true
                status = "已连接"
                DiagLog.i(TAG, "聚合直播首帧已渲染：${device.platform.label} $title")
                // 首帧后稍作延迟再抓取纹理画面（等画面真正上屏），保存为设备封面
                scope.launch {
                    delay(180)
                    val tv = playerView?.videoSurfaceView as? android.view.TextureView
                    val bmp = runCatching { tv?.bitmap }.getOrNull() ?: return@launch
                    val saved = withContext(Dispatchers.IO) {
                        runCatching {
                            val file = AggPrefs.coverFile(context, device.platform, device.deviceId)
                            file.parentFile?.mkdirs()
                            FileOutputStream(file).use { out ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                        }.getOrDefault(false)
                    }
                    if (saved) {
                        AggMonitorStore.onCoverSaved()
                        DiagLog.i(TAG, "聚合直播首帧已保存为封面：${device.platform.label} $title")
                    }
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                connected = false
                error = err.message ?: "播放失败"
                status = "播放失败"
                DiagLog.e(TAG, "聚合直播错误（${device.platform.label} $title）：${err.errorCodeName} ${err.message}", err)
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // 取播放地址并装载媒体源（retryKey 变化 = 重新取址重连）
    LaunchedEffect(retryKey) {
        error = null
        connected = false
        status = "正在获取云端播放地址…"
        val adapter = AggMonitorStore.adapter(device.platform)
        try {
            DiagLog.i(TAG, "聚合直播开始取址：${device.platform.label} $title（${device.deviceId}）")
            // 重试前先停掉可能残留的旧直播会话
            withContext(Dispatchers.IO) { runCatching { adapter.stopLive(device.deviceId) } }
            val src = withContext(Dispatchers.IO) { adapter.liveSource(context, device) }
                ?: throw IllegalStateException("${device.platform.label} 实时观看将在后续阶段接入")
            if (src.url.isBlank()) throw IllegalStateException("播放地址为空")
            status = "正在连接设备…"
            val host = runCatching { java.net.URI(src.url).host ?: "" }.getOrDefault("")
            DiagLog.i(TAG, "聚合直播取址成功：${device.platform.label} $title（类型=${src.kind} 主机=$host 地址长度=${src.url.length}）")
            val source = when (src.kind) {
                AggLiveKind.RTSP -> RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .createMediaSource(MediaItem.fromUri(src.url))
                AggLiveKind.MPEG_TS -> {
                    // 和家亲直播券为 HTTP MPEG-TS 流；云接口证书校验关闭，沿用信任客户端
                    val dsFactory = OkHttpDataSource.Factory(AggHttp.trustAllClient)
                        .setUserAgent("Mozilla/5.0")
                    val extractors = DefaultExtractorsFactory()
                    // 不强制 MIME：Extractor 会按流内容自动识别 MPEG-TS/FLV
                    val item = MediaItem.fromUri(src.url)
                    ProgressiveMediaSource.Factory(dsFactory, extractors).createMediaSource(item)
                }
            }
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: CancellationException) {
            // 返回/离开组合导致取址协程取消：静默退出，不当作错误
            throw e
        } catch (e: Exception) {
            error = e.message ?: "获取播放地址失败"
            status = "连接失败"
            DiagLog.e(TAG, "聚合直播取址失败（${device.platform.label} $title）：${e.message}", e)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 视频画面（TextureView 便于首帧抓取位图存封面）
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                // XML 里已配置 surface_type=texture_view / use_controller=false（PlayerView 无公开 setter）
                (LayoutInflater.from(ctx).inflate(R.layout.agg_player_view, null) as PlayerView).apply {
                    keepScreenOn = true
                    playerView = this
                    player = exoPlayer
                }
            },
            update = { pv ->
                pv.player = exoPlayer
                playerView = pv
            },
        )
        // 顶部栏：返回 + 设备名 + 平台角标
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color(0x66000000))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                )
            }
            Text(
                title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                device.platform.label,
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .background(device.platform.color, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        // 中央状态 / 错误提示
        val err = error
        if (err != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { retryKey += 1 }) { Text("重试") }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onClose) { Text("返回设备列表", color = Color(0xFFCCD3DD)) }
            }
        } else if (!connected) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.height(10.dp))
                Text(status, color = Color.White, fontSize = 13.sp)
            }
        } else {
            Text(
                status,
                color = Color(0xCCFFFFFF),
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
    }
}

/**
 * 单台设备封面刷新器（卡片左上角刷新按钮触发，对齐参考项目 refresh_one_cover）。
 *
 * 透明覆盖层：后台起与直播相同的 ExoPlayer 会话，用 1% 透明度 TextureView 接收首帧，
 * 首帧渲染后抓取位图写入设备封面并通知列表刷新；完成后回调 onDone 关闭覆盖层。
 */
@Composable
fun AggCoverRefresher(device: AggDevice, title: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("正在截取「$title」封面…") }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    var finished by remember { mutableStateOf(false) }
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }

    // 完成收尾（幂等）
    fun finish() {
        if (!finished) {
            finished = true
            onDone()
        }
    }

    // 释放播放器与直播会话
    DisposableEffect(Unit) {
        onDispose {
            val plat = device.platform
            val did = device.deviceId
            liveCleanupScope.launch {
                runCatching { AggMonitorStore.adapter(plat).stopLive(did) }
            }
            runCatching { exoPlayer.release() }
        }
    }

    // 首帧渲染即抓图保存封面
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                scope.launch {
                    delay(200)
                    val tv = textureView
                    val bmp = runCatching { tv?.bitmap }.getOrNull()
                    if (bmp != null) {
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = AggPrefs.coverFile(context, device.platform, device.deviceId)
                                file.parentFile?.mkdirs()
                                FileOutputStream(file).use { out ->
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                                }
                            }.getOrDefault(false)
                        }
                        if (saved) {
                            AggMonitorStore.onCoverSaved()
                            DiagLog.i(TAG, "刷新封面成功：${device.platform.label} $title（${bmp.width}x${bmp.height}）")
                        } else {
                            DiagLog.w(TAG, "刷新封面保存失败：${device.platform.label} $title")
                            status = "封面保存失败"
                            delay(1200)
                        }
                    } else {
                        DiagLog.w(TAG, "刷新封面抓帧为空：${device.platform.label} $title")
                        status = "封面截取失败"
                        delay(1200)
                    }
                    finish()
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                DiagLog.e(TAG, "刷新封面播放错误（${device.platform.label} $title）：${err.message}", err)
                scope.launch {
                    status = "刷新封面失败：${err.message ?: "播放失败"}"
                    delay(1800)
                    finish()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // 取播放地址并启动隐藏播放器
    LaunchedEffect(Unit) {
        try {
            DiagLog.i(TAG, "开始刷新单台封面：${device.platform.label} $title（${device.deviceId}）")
            val adapter = AggMonitorStore.adapter(device.platform)
            withContext(Dispatchers.IO) { runCatching { adapter.stopLive(device.deviceId) } }
            val src = withContext(Dispatchers.IO) { adapter.liveSource(context, device) }
                ?: throw IllegalStateException("该平台暂不支持实时观看")
            val source = when (src.kind) {
                AggLiveKind.RTSP -> RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .createMediaSource(MediaItem.fromUri(src.url))
                AggLiveKind.MPEG_TS -> {
                    val dsFactory = OkHttpDataSource.Factory(AggHttp.trustAllClient)
                        .setUserAgent("Mozilla/5.0")
                    ProgressiveMediaSource.Factory(dsFactory, DefaultExtractorsFactory())
                        .createMediaSource(MediaItem.fromUri(src.url))
                }
            }
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.e(TAG, "刷新封面取址失败（${device.platform.label} $title）：${e.message}", e)
            status = "刷新封面失败：${e.message ?: "获取播放地址失败"}"
            delay(1800)
            finish()
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // 隐藏 TextureView（1% 透明度保留解码绘制，不遮挡页面）
        AndroidView(
            modifier = Modifier
                .size(320.dp, 180.dp)
                .align(Alignment.BottomEnd)
                .alpha(0.01f),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            surface = Surface(st)
                            exoPlayer.setVideoSurface(surface)
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            exoPlayer.clearVideoSurface()
                            runCatching { surface?.release() }
                            surface = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                    textureView = this
                }
            },
        )
        // 顶部提示胶囊
        Row(
            modifier = Modifier
                .padding(top = 16.dp)
                .background(Color(0xCC000000), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(status, color = Color.White, fontSize = 12.sp)
        }
    }
}
