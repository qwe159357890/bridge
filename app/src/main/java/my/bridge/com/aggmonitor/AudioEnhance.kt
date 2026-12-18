package my.bridge.com.aggmonitor

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import my.bridge.com.core.common.DiagLog

private const val TAG = "聚合监控"

/**
 * 六平台统一音频增强档位定义。
 *
 * 默认「中」：WebRTC APM 噪声抑制（NS）+ 高通滤波 + AGC；「关闭」完全旁路处理。
 */
object AudioEnhanceLevels {
    const val OFF = 0
    const val LOW = 1
    const val MEDIUM = 2
    const val HIGH = 3

    /** 返回全部可选档位（值到中文名称）。 */
    val all: List<Pair<Int, String>> = listOf(
        OFF to "关闭",
        LOW to "低",
        MEDIUM to "中（默认）",
        HIGH to "高",
    )

    /** 取档位对应的中文名称。 */
    fun label(level: Int): String = all.firstOrNull { it.first == level }?.second ?: "中"
}

/**
 * WebRTC AudioProcessing（webrtc-audio-processing 0.3.1，BSD-3）JNI 桥接封装。
 *
 * - 播放模式（mode=0）：高通滤波 + 噪声抑制 NS + AGC（自适应数字增益/限幅）；
 * - 采集模式（mode=1，后续云对讲使用）：额外启用 AEC，并通过 [nativeAnalyzeReverse] 输入回放参考流；
 * - 六平台音频来源不同，但 ExoPlayer 解码后统一为 PCM16，故全部走同一处理链。
 */
object WebRtcApm {

    /** 原生库是否加载成功。 */
    var loaded: Boolean = false
        private set

    init {
        loaded = runCatching { System.loadLibrary("apm_jni") }
            .onFailure { DiagLog.e(TAG, "[音频增强] WebRTC APM 原生库加载失败：${it.message}", it) }
            .isSuccess
    }

    /** 创建 APM 实例（sampleRate/channels 决定 10ms 帧大小，mode 0=播放 1=采集，profile 1/2/3=低/中/高）。 */
    external fun nativeCreate(sampleRate: Int, channels: Int, mode: Int, profile: Int): Long

    /** 销毁 APM 实例。 */
    external fun nativeDestroy(handle: Long)

    /** 动态切换降噪档位（0=关闭旁路，1=低，2=中，3=高）。 */
    external fun nativeSetProfile(handle: Long, profile: Int)

    /** 重置 APM 内部状态与残余帧缓冲（flush/reset 时调用）。 */
    external fun nativeReset(handle: Long)

    /**
     * 处理任意长度 PCM16 数据（直通 ByteBuffer）。
     *
     * 不足 10ms 的尾部会暂存在原生侧，下次调用拼接；返回实际写入输出缓冲区的字节数。
     */
    external fun nativeProcess(
        handle: Long,
        inBuf: ByteBuffer,
        inOffset: Int,
        inLen: Int,
        outBuf: ByteBuffer,
        outOffset: Int,
        outCap: Int,
    ): Int

    /** 向 APM 输入采集侧的回放参考帧（AEC 用，后续云对讲启用）。 */
    external fun nativeAnalyzeReverse(handle: Long, buf: ByteBuffer, offset: Int, len: Int)
}

/**
 * 六平台统一 PCM16 音频增强处理器（ExoPlayer AudioSink 前执行）。
 *
 * 用 WebRTC APM 替换原先手写的高通/噪声门/AGC：
 * - 采样率仅支持 8k/16k/32k/48k（APM 原生帧率），其余采样率自动旁路避免异常；
 * - 档位变化时实时调用 nativeSetProfile，无需重建播放器；
 * - 原生库不可用或创建失败时安全旁路（原样输出），不阻塞播放。
 */
class AudioEnhanceProcessor(private val appContext: Context) : BaseAudioProcessor() {

    private var sampleRate = 16000
    private var channels = 1
    private var handle = 0L
    private var activeLevel = -1
    private var supported = false
    private var loggedUnsupported = false
    private var loggedFallback = false

    /** 判断 APM 是否原生支持该采样率/声道组合。 */
    private fun isSupportedRate(rate: Int): Boolean =
        rate == 8000 || rate == 16000 || rate == 32000 || rate == 48000

    /** 初始化采样率/声道并按当前档位创建 APM 实例。 */
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channels = inputAudioFormat.channelCount.coerceIn(1, 2)
        supported = isSupportedRate(sampleRate) && channels in 1..2
        destroyHandle()
        activeLevel = AggPrefs.audioEnhanceLevel(appContext)
        if (!supported) {
            if (!loggedUnsupported) {
                loggedUnsupported = true
                DiagLog.w(TAG, "[音频增强] 采样率/声道不受 APM 支持，已旁路：${sampleRate}Hz/${channels}ch")
            }
            return inputAudioFormat
        }
        if (activeLevel > AudioEnhanceLevels.OFF) {
            createHandle(activeLevel)
        } else {
            DiagLog.i(TAG, "[音频增强] 当前档位=关闭，APM 旁路（${sampleRate}Hz/${channels}ch）")
        }
        return inputAudioFormat
    }

    /** 创建原生 APM 实例并记录启用的档位。 */
    private fun createHandle(level: Int) {
        if (!WebRtcApm.loaded) return
        val h = runCatching {
            WebRtcApm.nativeCreate(sampleRate, channels, 0, level)
        }.getOrDefault(0L)
        if (h != 0L) {
            handle = h
            DiagLog.i(
                TAG,
                "[音频增强] WebRTC APM 已启用：采样率=${sampleRate}Hz 声道=$channels 档位=${AudioEnhanceLevels.label(level)}",
            )
        } else {
            DiagLog.e(TAG, "[音频增强] WebRTC APM 创建失败，降级为原样输出（采样率=${sampleRate}Hz 声道=$channels）", null)
        }
    }

    /** 销毁原生 APM 实例。 */
    private fun destroyHandle() {
        val h = handle
        handle = 0L
        if (h != 0L && WebRtcApm.loaded) {
            runCatching { WebRtcApm.nativeDestroy(h) }
        }
    }

    /** 音频流 flush 时重置 APM 状态与残余帧，避免跨段残留。 */
    override fun onFlush() {
        val h = handle
        if (h != 0L && WebRtcApm.loaded) {
            runCatching { WebRtcApm.nativeReset(h) }
        }
    }

    /** 释放处理器时销毁原生实例。 */
    override fun onReset() {
        destroyHandle()
        loggedUnsupported = false
        loggedFallback = false
    }

    /** 逐缓冲处理 PCM16：按当前档位调用 APM 降噪/AGC，异常时安全旁路。 */
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        inputBuffer.order(ByteOrder.nativeOrder())
        val remaining = inputBuffer.remaining()
        val out = replaceOutputBuffer(remaining)
        out.order(ByteOrder.nativeOrder())

        // 实时检查设置档位变化（播放中调整设置立即生效）
        val level = AggPrefs.audioEnhanceLevel(appContext)
        if (level != activeLevel) {
            val old = activeLevel
            activeLevel = level
            if (supported && WebRtcApm.loaded) {
                if (level == AudioEnhanceLevels.OFF) {
                    if (handle != 0L) runCatching { WebRtcApm.nativeSetProfile(handle, 0) }
                } else if (handle == 0L) {
                    createHandle(level)
                } else {
                    runCatching { WebRtcApm.nativeSetProfile(handle, level) }
                }
            }
            DiagLog.i(TAG, "[音频增强] 档位切换：${AudioEnhanceLevels.label(old)} -> ${AudioEnhanceLevels.label(level)}")
        }

        val bypass = !supported || level <= AudioEnhanceLevels.OFF || handle == 0L || !WebRtcApm.loaded
        if (bypass) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val inPos = inputBuffer.position()
        val written = runCatching {
            WebRtcApm.nativeProcess(handle, inputBuffer, inPos, remaining, out, 0, remaining)
        }.getOrDefault(-1)
        if (written < 0) {
            // 非直接缓冲等异常：回退为原样拷贝
            if (!loggedFallback) {
                loggedFallback = true
                DiagLog.w(TAG, "[音频增强] APM 处理缓冲失败（written=$written），降级旁路")
            }
            out.position(0)
            out.limit(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }
        inputBuffer.position(inputBuffer.limit())
        out.position(0)
        out.limit(written.coerceIn(0, remaining))
    }
}

/**
 * 统一音频增强渲染器工厂：六平台全部启用 WebRTC APM 处理器（固定 PCM16 输出）。
 */
class AudioEnhanceRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    private val appContext: Context = context.applicationContext

    /** 构建带 WebRTC APM 处理器的 AudioSink。 */
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val builder = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(AudioEnhanceProcessor(appContext)))
        return builder.build()
    }
}

/**
 * 音频增强设置弹窗（聚合监控页与直播页共用）：降噪强度 关闭/低/中/高，默认中。
 */
@Composable
fun AudioEnhanceSettingsDialog(context: Context, onDismiss: () -> Unit) {
    var level by remember { mutableIntStateOf(AggPrefs.audioEnhanceLevel(context)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("音频增强", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "降噪强度（六平台统一）",
                    fontSize = 13.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                AudioEnhanceLevels.all.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (value != level) {
                                    level = value
                                    AggPrefs.saveAudioEnhanceLevel(context, value)
                                    DiagLog.i(TAG, "[音频增强] 用户切换降噪强度 -> $label（level=$value）")
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = level == value, onClick = null)
                        Spacer(Modifier.padding(start = 4.dp))
                        Text(label, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "默认「中」。由 WebRTC APM 统一执行高通滤波、噪声抑制与自动增益；选择「关闭」则完全旁路处理。",
                    fontSize = 11.sp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}
