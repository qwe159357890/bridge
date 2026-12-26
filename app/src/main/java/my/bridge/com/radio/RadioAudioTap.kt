package my.bridge.com.radio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * 收音机音波电平采集器（无麦克风权限）。
 *
 * 播放链路中的 [RadioTapAudioProcessor] 在 PCM16 输出经过时计算 RMS 电平，
 * 这里保存平滑后的 0~1 电平供主卡片音波条实时调制；超过 1.5 秒无新数据
 * 自动归零，避免暂停/停台后音波仍按旧电平跳动。
 */
object RadioAudioTap {

    /** 平滑后的实时电平（0~1）。 */
    @Volatile
    private var level: Float = 0f

    /** 最近一次收到 PCM 数据的时间（elapsedRealtime 毫秒）。 */
    @Volatile
    private var lastUpdateAt: Long = 0L

    // 更新音波电平
    /**
     * 使用最新的 RMS 原始电平更新平滑电平
     *
     * @param rawLevel 原始电平（0~1）
     */
    fun update(rawLevel: Float) {
        val smoothed = (level * 0.55f + rawLevel * 0.45f).coerceIn(0f, 1f)
        level = smoothed
        lastUpdateAt = SystemClock.elapsedRealtime()
    }

    // 重置音波电平
    /**
     * 重置电平与时间戳（停止播放/切换流源时调用）
     */
    fun reset() {
        level = 0f
        lastUpdateAt = 0L
    }

    // 读取当前音波电平
    /**
     * 读取当前可用于音波展示的电平
     *
     * @return 0~1 电平；超过 1.5 秒无新 PCM 数据时返回 0
     */
    fun currentLevel(): Float {
        val at = lastUpdateAt
        if (at == 0L) return 0f
        if (SystemClock.elapsedRealtime() - at > 1500L) return 0f
        return level
    }
}

/**
 * 收音机 PCM16 旁路处理器。
 *
 * 只读取输入缓冲计算 RMS 电平并原样输出，不改变音频内容；不申请录音权限。
 */
class RadioTapAudioProcessor : BaseAudioProcessor() {

    // 配置输出音频格式
    /**
     * 配置音频处理器输入输出格式
     *
     * 仅处理 PCM16；其他编码返回 NOT_SET 让 Media3 安全旁路。
     *
     * @param inputAudioFormat 输入音频格式
     * @return 原样透传的音频格式
     */
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    // 流刷新时重置电平
    /**
     * 音频流 flush 时重置音波电平
     */
    override fun onFlush() {
        RadioAudioTap.reset()
    }

    // 释放处理器时重置电平
    /**
     * 处理器重置时清理电平状态
     */
    override fun onReset() {
        RadioAudioTap.reset()
    }

    // 采集 PCM 电平并透传音频
    /**
     * 逐缓冲计算 PCM16 RMS 电平并原样透传音频数据
     *
     * @param inputBuffer 输入 PCM16 缓冲
     */
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        inputBuffer.order(ByteOrder.nativeOrder())
        val remaining = inputBuffer.remaining()
        val start = inputBuffer.position()
        val end = inputBuffer.limit()
        var sum = 0.0
        var samples = 0
        var index = start
        while (index + 1 < end) {
            val low = inputBuffer.get(index).toInt() and 0xFF
            val high = inputBuffer.get(index + 1).toInt()
            val sample = ((high shl 8) or low).toShort().toDouble()
            sum += sample * sample
            samples += 1
            index += 2
        }
        if (samples > 0) {
            val rms = sqrt(sum / samples) / 32768.0
            val rawLevel = (rms * 4.0).toFloat().coerceIn(0f, 1f)
            RadioAudioTap.update(rawLevel)
        }
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }
}

/**
 * 收音机渲染器工厂：固定 PCM16 输出并挂载音波电平采集处理器。
 */
class RadioRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    // 构建带音波采集处理器的音频输出
    /**
     * 构建带音波采集处理器的 AudioSink
     *
     * @param context 上下文
     * @param enableFloatOutput 是否启用浮点输出（收音机固定关闭，保持 PCM16）
     * @param enableAudioTrackPlaybackParams 是否启用播放参数
     * @return 音频输出实例
     */
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(RadioLoudnessProcessor(), RadioTapAudioProcessor()))
            .build()
    }
}
