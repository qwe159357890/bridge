package my.bridge.com.aggmonitor

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.sqrt
import my.bridge.com.core.common.DiagLog

private const val TALK_TAG = "聚合监控[对讲]"
private const val MIC_SAMPLE_RATE = 48000
private const val MIC_CHUNK_SAMPLES = 480
private const val NET_SAMPLE_RATE = 8000
private const val RESAMPLE_FACTOR = MIC_SAMPLE_RATE / NET_SAMPLE_RATE

/**
 * G.711 A-law 编码器（8kHz 单声道，电话标准；对讲上行统一编码格式）。
 */
object G711Alaw {

    // 将 16bit PCM 字节串编码为 A-law 字节串
    fun encode(pcm: ByteArray): ByteArray {
        /** 将小端 16bit PCM 字节串按样本编码为 A-law 字节串
         *
         * :param pcm: PCM16 小端字节串（长度应为偶数）
         * :return: A-law 字节串（长度为样本数）
         */
        val samples = pcm.size / 2
        val out = ByteArray(samples)
        for (i in 0 until samples) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            out[i] = encodeSample(sample).toByte()
        }
        return out
    }

    // 编码单个 16bit 样本为 A-law
    private fun encodeSample(sample: Int): Int {
        /** 按 ITU-T G.711 将单个 16bit 有符号样本编码为 A-law
         *
         * :param sample: 16bit 有符号 PCM 样本
         * :return: A-law 编码字节（0~255）
         */
        var pcm = sample
        val sign: Int
        if (pcm >= 0) {
            sign = 0x80
        } else {
            sign = 0x00
            pcm = -pcm - 1
        }
        if (pcm > 32767) pcm = 32767
        val alaw = if (pcm >= 256) {
            var exponent = 7
            var mask = 0x4000
            while (exponent > 0 && (pcm and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (pcm shr (exponent + 3)) and 0x0F
            sign or (exponent shl 4) or mantissa
        } else {
            sign or (pcm shr 4)
        }
        return alaw xor 0x55
    }
}

/** 对讲上行帧格式：ALAW=8kHz G.711 A-law（vnsp/Wosee/和家亲等），PCM16=8kHz 16bit 小端（closeli）。 */
enum class TalkFrameFormat {
    ALAW,
    PCM16,
}

/**
 * 对讲麦克风采集与上行编码：48kHz 采集 → WebRTC APM 降噪/AGC（采集模式）→ 增益 →
 * 降采样 8kHz → 切帧编码（默认 A-law，closeli 用 PCM16），经回调交给各平台协议发送。
 *
 * 说明：按产品定案只做「采集本机麦克风 → 降噪 → 发往摄像头」这一件事，不做本地监听，
 * 不自动暂停下行摄像头声音；用户如需安静可手动调用播放器静音按钮。
 */
class TalkMic(
    private val context: Context,
    private val frameSamples: Int,
    private val gain: Float = 1f,
    private val format: TalkFrameFormat = TalkFrameFormat.ALAW,
    private val onFrame: (ByteArray) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onError: (String) -> Unit,
) {

    private val running = AtomicBoolean(false)
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var apmHandle: Long = 0L

    // 启动采集线程（失败抛异常，由调用方转成中文提示）
    fun start() {
        /** 打开麦克风并启动采集线程
         *
         * :return: 无（打开失败抛 IllegalStateException）
         */
        if (!running.compareAndSet(false, true)) return
        val minBuf = AudioRecord.getMinBufferSize(
            MIC_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufBytes = maxOf(minBuf * 2, MIC_CHUNK_SAMPLES * 2 * 8)
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(MIC_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        // 优先语音通信源（系统级降噪/增益预处理），不可用时回退普通麦克风
        var rec: AudioRecord? = null
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC,
        )) {
            val candidate = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufBytes)
                    .build()
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                rec = candidate
                DiagLog.i(TALK_TAG, "[对讲] 麦克风音源：${if (source == MediaRecorder.AudioSource.VOICE_COMMUNICATION) "VOICE_COMMUNICATION" else "MIC"}")
                break
            }
            if (candidate != null) runCatching { candidate.release() }
        }
        val chosen = rec ?: run {
            running.set(false)
            throw IllegalStateException("麦克风不可用（请检查录音权限或是否被占用）")
        }
        record = chosen
        // WebRTC APM 噪声抑制 + AGC（对麦克风 PCM 复用播放模式的处理链：高通+NS+AGC，
        // 不启用需要回放参考信号的 AEC，避免无参考时产生异常抑制）
        val level = AggPrefs.audioEnhanceLevel(context)
        if (WebRtcApm.loaded && level > AudioEnhanceLevels.OFF) {
            val h = runCatching {
                WebRtcApm.nativeCreate(MIC_SAMPLE_RATE, 1, 0, level)
            }.getOrDefault(0L)
            if (h != 0L) {
                apmHandle = h
                DiagLog.i(TALK_TAG, "[对讲] WebRTC APM 采集降噪已启用：档位=${AudioEnhanceLevels.label(level)}")
            } else {
                DiagLog.w(TALK_TAG, "[对讲] WebRTC APM 采集创建失败，降级为原始麦克风")
            }
        } else {
            DiagLog.i(TALK_TAG, "[对讲] 音频增强关闭或原生库不可用，麦克风原样上行")
        }
        DiagLog.i(TALK_TAG, "[对讲] 麦克风已打开：48kHz 单声道，增益 ${gain}x，帧长 $frameSamples 样本")
        val t = Thread({ loop(chosen) }, "agg-talk-mic").apply {
            isDaemon = true
            start()
        }
        thread = t
    }

    // 采集主循环：读 PCM → APM → 增益 → 降采样 → 切帧编码
    private fun loop(rec: AudioRecord) {
        /** 持续采集并处理麦克风数据
         *
         * :param rec: 已初始化的 AudioRecord
         * :return: 无
         */
        val inShorts = ShortArray(MIC_CHUNK_SAMPLES)
        val inBuf: ByteBuffer = ByteBuffer.allocateDirect(MIC_CHUNK_SAMPLES * 2).order(ByteOrder.nativeOrder())
        val outBuf: ByteBuffer = ByteBuffer.allocateDirect(MIC_CHUNK_SAMPLES * 2 + 64).order(ByteOrder.nativeOrder())
        val pcm8k = ByteArray(8192)
        var pcm8kLen = 0
        var levelCounter = 0
        var lastStatAt = 0L
        val framePcmBytes = frameSamples * 2
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("麦克风启动录音失败")
            }
            while (running.get()) {
                val n = rec.read(inShorts, 0, MIC_CHUNK_SAMPLES, AudioRecord.READ_BLOCKING)
                if (n < 0) throw IllegalStateException("麦克风读取失败 code=$n")
                if (n == 0) continue
                // 写入直接缓冲区供 JNI 访问
                inBuf.clear()
                inBuf.order(ByteOrder.nativeOrder())
                for (i in 0 until n) inBuf.putShort(inShorts[i])
                inBuf.flip()
                var processedSamples = n
                var rawShorts: ShortArray = inShorts
                val h = apmHandle
                if (h != 0L && WebRtcApm.loaded) {
                    outBuf.clear()
                    val written = runCatching {
                        WebRtcApm.nativeProcess(h, inBuf, 0, n * 2, outBuf, 0, outBuf.capacity())
                    }.getOrDefault(-1)
                    if (written > 0) {
                        outBuf.position(0)
                        outBuf.limit(written)
                        processedSamples = written / 2
                        rawShorts = ShortArray(processedSamples)
                        outBuf.order(ByteOrder.nativeOrder())
                        for (i in 0 until processedSamples) {
                            rawShorts[i] = outBuf.getShort(i * 2)
                        }
                    }
                }
                // 增益并统计电平（与送出响度同源）
                var sq = 0.0
                for (i in 0 until processedSamples) {
                    val v = (rawShorts[i] * gain).toInt().coerceIn(-32768, 32767)
                    rawShorts[i] = v.toShort()
                    sq += (v.toDouble() * v.toDouble())
                }
                levelCounter++
                if (levelCounter % 2 == 0 && processedSamples > 0) {
                    val rms = sqrt(sq / processedSamples)
                    onLevel(min(1f, (rms / 8000.0).toFloat()))
                }
                // 每 5 秒输出一次 APM 处理统计，便于核对降噪是否真正生效
                if (h != 0L && SystemClock.elapsedRealtime() - lastStatAt >= 5000) {
                    lastStatAt = SystemClock.elapsedRealtime()
                    val stats = DoubleArray(8)
                    val ok = runCatching { WebRtcApm.nativeGetStats(h, stats) }.isSuccess
                    if (ok) {
                        DiagLog.i(
                            TALK_TAG,
                            String.format(
                                Locale.US,
                                "[对讲] APM统计：帧=%.0f 错误=%.0f 末错误=%d 输入平方和=%.0f 输出平方和=%.0f 残余=%d",
                                stats[0], stats[1], stats[2].toInt(), stats[3], stats[4], stats[7].toInt(),
                            ),
                        )
                    }
                }
                // 48kHz → 8kHz：6 个样本取均值（简单抗混叠抽取）
                var i = 0
                while (i + RESAMPLE_FACTOR <= processedSamples && pcm8kLen + 2 <= pcm8k.size) {
                    var sum = 0
                    for (k in 0 until RESAMPLE_FACTOR) sum += rawShorts[i + k].toInt()
                    val avg = (sum / RESAMPLE_FACTOR).coerceIn(-32768, 32767)
                    pcm8k[pcm8kLen++] = (avg and 0xFF).toByte()
                    pcm8k[pcm8kLen++] = ((avg shr 8) and 0xFF).toByte()
                    i += RESAMPLE_FACTOR
                }
                // 达到目标帧长即按配置编码一帧（默认 A-law；closeli 直接输出 PCM16 小端）
                while (pcm8kLen >= framePcmBytes) {
                    val framePcm = pcm8k.copyOfRange(0, framePcmBytes)
                    val frame = if (format == TalkFrameFormat.PCM16) framePcm else G711Alaw.encode(framePcm)
                    onFrame(frame)
                    val remain = pcm8kLen - framePcmBytes
                    if (remain > 0) System.arraycopy(pcm8k, framePcmBytes, pcm8k, 0, remain)
                    pcm8kLen = remain
                }
            }
        } catch (e: Exception) {
            if (running.get()) {
                DiagLog.w(TALK_TAG, "[对讲] 麦克风采集异常：${e.message}")
                onError(e.message ?: "麦克风采集异常")
            }
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
            destroyApm()
            DiagLog.i(TALK_TAG, "[对讲] 麦克风采集已停止")
        }
    }

    // 销毁 APM 采集实例
    private fun destroyApm() {
        /** 释放 WebRTC APM 采集句柄
         *
         * :return: 无
         */
        val h = apmHandle
        apmHandle = 0L
        if (h != 0L && WebRtcApm.loaded) {
            runCatching { WebRtcApm.nativeDestroy(h) }
        }
    }

    // 停止采集并释放资源（幂等）
    fun stop() {
        /** 停止麦克风采集线程并释放 AudioRecord/APM
         *
         * :return: 无
         */
        if (!running.getAndSet(false)) return
        val t = thread
        thread = null
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(600) }
        }
        val rec = record
        record = null
        if (rec != null) {
            runCatching { rec.stop() }
        }
    }
}

/** 将整型值转为 4 字节小端字节数组（对讲协议帧构造用）。 */
fun intToLe4(v: Long): ByteArray = byteArrayOf(
    (v and 0xFF).toByte(),
    ((v shr 8) and 0xFF).toByte(),
    ((v shr 16) and 0xFF).toByte(),
    ((v shr 24) and 0xFF).toByte(),
)

/** 将整型值转为 2 字节大端字节数组（对讲协议帧构造用）。 */
fun intToBe2(v: Int): ByteArray = byteArrayOf(
    ((v shr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte(),
)

/** 将整型值转为 4 字节大端字节数组（对讲协议帧构造用）。 */
fun intToBe4(v: Int): ByteArray = byteArrayOf(
    ((v shr 24) and 0xFF).toByte(),
    ((v shr 16) and 0xFF).toByte(),
    ((v shr 8) and 0xFF).toByte(),
    (v and 0xFF).toByte(),
)

/** 把多个字节数组顺序拼接为单个数组。 */
fun concatBytes(vararg parts: ByteArray): ByteArray {
    /** 顺序拼接若干字节数组
     *
     * :param parts: 待拼接数组
     * :return: 拼接后的新数组
     */
    val out = ByteArrayOutputStream()
    for (p in parts) out.write(p)
    return out.toByteArray()
}
