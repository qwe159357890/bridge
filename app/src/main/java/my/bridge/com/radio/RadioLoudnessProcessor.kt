package my.bridge.com.radio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor

/**
 * 收音机音频运行时配置（由控制器按持久化开关更新）。
 */
object RadioAudioConfig {
    /** 是否启用响度统一（默认开启）。 */
    @Volatile
    var loudnessEnabled: Boolean = true
}

/**
 * 收音机响度统一处理器（PCM16 旁路慢速 AGC）。
 *
 * 修复 v0.3.117 两种问题：未消费输入缓冲导致音频重复/杂音，以及按缓冲硬切增益
 * 造成的“滴滴滴”拉链噪声。当前策略：
 * - 目标 RMS：约 -20dBFS（0.1）；
 * - 增益范围：0.7x ~ 1.6x（约 -3dB ~ +4dB）；
 * - 静音门限：RMS 低于 -48dBFS 时保持当前增益，不抬升底噪；
 * - 跨缓冲平滑：每缓冲最多调整 0.04，且缓冲内逐样本线性过渡到新增益；
 * - 峰值限幅：输出限制在 ±0.98 后写回 PCM16；
 * - 正确处理输入缓冲消费与奇数长度旁路。
 */
class RadioLoudnessProcessor : BaseAudioProcessor() {

    private companion object {
        const val TARGET_RMS = 0.1f
        const val GATE_RMS = 0.004f
        const val MIN_GAIN = 0.7f
        const val MAX_GAIN = 1.6f
        const val SMOOTH = 0.15f
        const val MAX_GAIN_STEP = 0.04f
        const val LIMIT = 0.98f
    }

    private var currentGain = 1f
    private var wasEnabled = true

    // 配置音频格式
    /**
     * 配置响度处理器格式（仅处理 PCM16）
     *
     * @param inputAudioFormat 输入格式
     * @return 原样透传格式；非 PCM16 返回 NOT_SET
     */
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        currentGain = 1f
        wasEnabled = RadioAudioConfig.loudnessEnabled
        return inputAudioFormat
    }

    // 流刷新时重置增益
    /**
     * 音频流 flush 时重置平滑增益
     */
    override fun onFlush() {
        currentGain = 1f
    }

    // 重置处理器
    /**
     * 处理器重置时恢复初始增益
     */
    override fun onReset() {
        currentGain = 1f
    }

    // 处理 PCM16 并应用响度统一
    /**
     * 计算缓冲 RMS 并在缓冲内线性平滑增益后写回输出
     *
     * @param inputBuffer 输入 PCM16 缓冲
     */
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        inputBuffer.order(ByteOrder.nativeOrder())
        val start = inputBuffer.position()
        val end = inputBuffer.limit()
        val remaining = end - start
        val enabled = RadioAudioConfig.loudnessEnabled
        if (!enabled || remaining % 2 != 0) {
            if (wasEnabled) {
                wasEnabled = false
                currentGain = 1f
            }
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }
        wasEnabled = true
        var sum = 0.0
        var samples = 0
        var index = start
        while (index + 1 < end) {
            val sample = inputBuffer.getShort(index).toDouble() / 32768.0
            sum += sample * sample
            samples += 1
            index += 2
        }
        val startGain = currentGain
        var endGain = startGain
        if (samples > 0) {
            val rms = sqrt(sum / samples).toFloat()
            if (rms > GATE_RMS) {
                val target = (TARGET_RMS / rms).coerceIn(MIN_GAIN, MAX_GAIN)
                val desired = startGain + (target - startGain) * SMOOTH
                endGain = startGain + (desired - startGain).coerceIn(-MAX_GAIN_STEP, MAX_GAIN_STEP)
            }
        }
        val out = replaceOutputBuffer(remaining)
        out.order(ByteOrder.nativeOrder())
        index = start
        var sampleIndex = 0
        while (index + 1 < end) {
            val sample = inputBuffer.getShort(index).toFloat() / 32768f
            val ratio = if (samples > 1) sampleIndex.toFloat() / (samples - 1) else 1f
            val gain = startGain + (endGain - startGain) * ratio
            var processed = sample * gain
            if (processed > LIMIT) processed = LIMIT
            if (processed < -LIMIT) processed = -LIMIT
            val encoded = (processed * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            out.putShort(encoded)
            index += 2
            sampleIndex += 1
        }
        currentGain = endGain
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
