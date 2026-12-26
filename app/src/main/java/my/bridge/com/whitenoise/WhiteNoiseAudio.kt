package my.bridge.com.whitenoise

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process

import java.util.Random

import my.bridge.com.core.common.DiagLog

/** 混音引擎轨道入参（声音标识 + 响度系数 + 湿声比例 + 声场位置）。 */
class SynthTrackSpec(
    /** 声音标识。 */
    val id: String,
    /** 响度平衡系数（元数据 level）。 */
    val level: Float,
    /** 预烘焙湿声发送比例（元数据 wet）。 */
    val wet: Float,
    /** 声场归一化横坐标。 */
    val x: Float,
    /** 声场归一化纵坐标。 */
    val y: Float,
)

/**
 * 溪流内置采样加载器。
 *
 * 从 `assets/whitenoise/stream.wav` 读取 48kHz 立体声 16-bit PCM 溪流循环采样
 * （由构建阶段从参考站原始 m4a 解码为 WAV 入库，避免运行期解码器差异），
 * 解析后按参考实现规则计算循环起点（前 8192 帧中首个幅度超过 1e-4 的位置）与
 * 64 秒循环终点，缓存结果供所有溪流轨道共享。
 */
object WhiteNoiseStreamLoader {

    private const val TAG = "白噪音溪流"
    private const val ASSET_PATH = "whitenoise/stream.wav"
    private const val LOOP_SECONDS = 64

    @Volatile
    private var cached: StreamSample? = null

    /** 缓存代次：clear() 自增，用于丢弃清理后仍在途的加载结果，避免重复驻留 12MB 采样。 */
    private var epoch = 0L

    // 获取已缓存的溪流采样
    /**
     * 获取已加载完成的溪流采样（未加载返回 null，不阻塞）
     *
     * @return 溪流采样或 null
     */
    fun cachedSample(): StreamSample? = cached

    // 释放溪流采样缓存
    /**
     * 清空已缓存的溪流采样并递增代次（使在途加载完成后自动丢弃，不重新占用内存）
     */
    fun clear() {
        synchronized(this) {
            epoch += 1
            cached = null
        }
    }

    // 加载溪流采样
    /**
     * 从安装包资产加载溪流采样（幂等，应在后台线程调用）
     *
     * @param context 任意上下文（内部使用 applicationContext）
     * @return 溪流采样；失败或加载期间已被 clear() 返回 null
     */
    fun load(context: Context): StreamSample? {
        cached?.let { return it }
        val startEpoch = synchronized(this) {
            cached?.let { return it }
            epoch
        }
        val app = context.applicationContext
        val result = runCatching {
            val bytes = app.assets.open(ASSET_PATH).use { it.readBytes() }
            parseWav(bytes)
        }.onFailure {
            DiagLog.e(TAG, "[溪流] 采样加载失败", it)
        }.getOrNull() ?: return null
        synchronized(this) {
            if (epoch != startEpoch) return null
            cached = result
        }
        DiagLog.i(
            TAG,
            "[溪流] 采样加载完成：frames=${result.length} 采样率=${result.sampleRate} " +
                "循环区间=${result.loopStart}~${result.loopEnd}",
        )
        return result
    }

    // 解析 48kHz 立体声 16-bit WAV
    /**
     * 解析 16-bit 立体声 WAV 为溪流采样对象并计算循环区间
     *
     * @param bytes WAV 文件字节
     * @return 溪流采样；格式不符或损坏返回 null
     */
    private fun parseWav(bytes: ByteArray): StreamSample? {
        if (bytes.size < 44) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        var pos = 12
        var channels = 2
        var sampleRate = SYNTH_SAMPLE_RATE
        var bits = 16
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = leInt(bytes, pos + 4)
            val body = pos + 8
            if (chunkId == "fmt " && body + 16 <= bytes.size) {
                channels = leShort(bytes, body + 2).coerceAtLeast(1)
                sampleRate = leInt(bytes, body + 4)
                bits = leShort(bytes, body + 14)
            } else if (chunkId == "data") {
                dataOffset = body
                dataSize = min(size, bytes.size - body)
                break
            }
            pos = body + size + (size and 1)
        }
        if (dataOffset < 0 || dataSize <= 0 || bits != 16) return null
        if (sampleRate != SYNTH_SAMPLE_RATE) {
            DiagLog.w(TAG, "[溪流] 采样率不匹配：$sampleRate（期望 $SYNTH_SAMPLE_RATE）")
            return null
        }
        val frameBytes = 2 * channels
        val frames = dataSize / frameBytes
        if (frames <= 0) return null
        val left = ShortArray(frames)
        val right = ShortArray(frames)
        var cursor = dataOffset
        for (i in 0 until frames) {
            val l = (bytes[cursor].toInt() and 0xFF) or (bytes[cursor + 1].toInt() shl 8)
            left[i] = l.toShort()
            if (channels >= 2) {
                val r = (bytes[cursor + 2].toInt() and 0xFF) or (bytes[cursor + 3].toInt() shl 8)
                right[i] = r.toShort()
            } else {
                right[i] = l.toShort()
            }
            cursor += frameBytes
        }
        var loopStart = 0
        val scan = min(frames, 8192)
        while (loopStart < scan && kotlin.math.abs(left[loopStart].toInt()) <= 3) {
            loopStart += 1
        }
        if (loopStart >= scan) loopStart = 0
        val loopEnd = min(frames, loopStart + LOOP_SECONDS * SYNTH_SAMPLE_RATE)
        return StreamSample(left, right, frames, loopStart, loopEnd, sampleRate)
    }

    // 读取小端 32 位整数
    /**
     * 读取小端序 32 位整数
     *
     * @param bytes 字节数组
     * @param offset 起始偏移
     * @return 整数值
     */
    private fun leInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    // 读取小端 16 位整数
    /**
     * 读取小端序 16 位无符号整数
     *
     * @param bytes 字节数组
     * @param offset 起始偏移
     * @return 无符号整数值（0~65535）
     */
    private fun leShort(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }
}

/**
 * 原生多轨实时合噪引擎（AudioTrack 48kHz 立体声输出）。
 *
 * 与参考站 Web Audio 引擎结构对齐：
 * - 每路声音对应一个实时 [BaseSynth] 合成器，在音频线程按 512 帧分块调度并合成；
 * - 通道增益 = 声场增益 × 声音响度系数，通道声像使用 Web Audio StereoPanner 算法，
 *   增益/声像/主音量每块指数逼近（时间常数 60ms / 60ms / 120ms）并在块内线性插值；
 * - 各通道按需把声像后信号乘以湿声比例送入共享立体声混响（湿声返回 ×0.9 汇入主输出）；
 * - 主输出经 -9dB 阈值 10:1 软拐点压缩器后输出 16-bit PCM；
 * - 每 8 块（约 85ms）回调一次各轨与主输出 RMS 电平驱动界面；
 * - 移除轨道按 150ms 时间常数淡出后回收，暂停时主音量快速淡出后释放 AudioTrack。
 */
class WhiteNoiseEngine {

    companion object {
        /** 输出采样率。 */
        const val SAMPLE_RATE = SYNTH_SAMPLE_RATE

        /** 单块帧数。 */
        const val BLOCK_FRAMES = SYNTH_BLOCK_FRAMES

        /** 每多少块回调一次电平。 */
        private const val LEVEL_CALLBACK_BLOCKS = 8

        private const val TAG = "白噪音引擎"
    }

    /** 单路轨道运行时状态。 */
    private class TrackState(
        /** 声音标识。 */
        val id: String,
        /** 响度平衡系数。 */
        var level: Float,
        /** 湿声发送比例。 */
        var wet: Float,
        /** 目标增益（声场增益 × 响度系数，不含主音量）。 */
        var targetGain: Float,
        /** 目标声像。 */
        var targetPan: Float,
    ) {
        /** 实时合成器（噪声库就绪后创建）。 */
        var synth: BaseSynth? = null

        /** 当前平滑增益。 */
        var currentGain: Float = 0f

        /** 当前平滑声像（初始与目标一致）。 */
        var currentPan: Float = targetPan

        /** 平滑后的轨道 RMS 电平。 */
        var rms: Float = 0f

        /** 是否正在淡出移除。 */
        var removing: Boolean = false
    }

    /** 各轨与主输出 RMS 回调（在音频线程调用，参数为归一化 0~1 电平）。 */
    @Volatile
    var onLevels: ((Map<String, Float>, Float) -> Unit)? = null

    private val lock = Any()
    private val tracks = LinkedHashMap<String, TrackState>()
    private val streamRef = StreamSampleRef()
    private val rngSeeds = Random()

    @Volatile
    private var noiseBankRef: NoiseBank? = null
    @Volatile
    private var reverb: StereoReverb? = null
    private val compressor = MasterCompressor(SYNTH_SAMPLE_RATE)

    private var targetMaster: Float = WhiteNoiseModels.DEFAULT_VOLUME
    private var muted: Boolean = false
    private var currentMaster: Float = 0f
    private var masterRms: Float = 0f
    private var blocksSinceLevel = 0

    @Volatile
    private var running: Boolean = false
    @Volatile
    private var pauseRequested: Boolean = false
    private var audioThread: Thread? = null
    private var totalFrames: Long = 0L

    private val trackL = FloatArray(BLOCK_FRAMES)
    private val trackR = FloatArray(BLOCK_FRAMES)
    private val dryL = FloatArray(BLOCK_FRAMES)
    private val dryR = FloatArray(BLOCK_FRAMES)
    private val wetL = FloatArray(BLOCK_FRAMES)
    private val wetR = FloatArray(BLOCK_FRAMES)
    private val revL = FloatArray(BLOCK_FRAMES)
    private val revR = FloatArray(BLOCK_FRAMES)
    private val mixL = FloatArray(BLOCK_FRAMES)
    private val mixR = FloatArray(BLOCK_FRAMES)

    // 预热噪声库与混响器
    /**
     * 预先在后台线程生成 6 秒噪声库与混响器（避免首次播放卡顿）
     */
    fun warmup() {
        ensureNoiseBank()
        ensureReverb()
    }

    // 注入溪流采样
    /**
     * 注入已加载的溪流采样（加载完成后由后台线程调用）
     *
     * @param sample 溪流采样；null 表示清空
     */
    fun setStreamSample(sample: StreamSample?) {
        streamRef.sample = sample
    }

    // 获取已加载的溪流采样
    /**
     * 获取当前注入的溪流采样（避免重复加载）
     *
     * @return 溪流采样或 null
     */
    fun streamSample(): StreamSample? = streamRef.sample

    // 同步轨道列表
    /**
     * 将当前声场声音列表同步到引擎（新增创建合成器并淡入、移除淡出、已有更新目标）
     *
     * 噪声库与合成器在音频线程或预热完成后的主线程创建；暂停状态下移除的轨道立即清理。
     *
     * @param specs 轨道参数列表
     */
    fun syncTracks(specs: List<SynthTrackSpec>) {
        synchronized(lock) {
            val activeIds = HashSet<String>(specs.size * 2)
            specs.forEach { activeIds.add(it.id) }
            val iterator = tracks.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (!activeIds.contains(entry.key)) {
                    if (!running) {
                        entry.value.synth?.stop()
                        iterator.remove()
                    } else {
                        entry.value.removing = true
                        entry.value.targetGain = 0f
                    }
                }
            }
            val bank = noiseBankRef
            for (spec in specs) {
                val existing = tracks[spec.id]
                if (existing != null) {
                    existing.level = spec.level
                    existing.wet = spec.wet
                    existing.removing = false
                    existing.targetGain = WhiteNoiseModels.fieldGain(spec.x, spec.y) * spec.level
                    existing.targetPan = WhiteNoiseModels.fieldPan(spec.x)
                    continue
                }
                val track = TrackState(
                    id = spec.id,
                    level = spec.level,
                    wet = spec.wet,
                    targetGain = WhiteNoiseModels.fieldGain(spec.x, spec.y) * spec.level,
                    targetPan = WhiteNoiseModels.fieldPan(spec.x),
                )
                if (bank != null) track.synth = createSynth(spec.id, bank)
                tracks[spec.id] = track
                DiagLog.i(TAG, "[混音] 加入实时合成轨道：${spec.id}（level=${spec.level} wet=${spec.wet}）")
            }
        }
    }

    // 更新单轨位置
    /**
     * 更新单路声音的声场位置（只改目标值，由音频线程平滑过渡）
     *
     * @param id 声音标识
     * @param x 归一化横坐标
     * @param y 归一化纵坐标
     */
    fun updatePosition(id: String, x: Float, y: Float) {
        synchronized(lock) {
            val track = tracks[id] ?: return
            track.targetGain = WhiteNoiseModels.fieldGain(x, y) * track.level
            track.targetPan = WhiteNoiseModels.fieldPan(x)
        }
    }

    // 设置主音量与静音
    /**
     * 设置主音量与静音状态（平滑生效）
     *
     * @param volume 主音量（0~1）
     * @param muted 是否静音
     */
    fun setMaster(volume: Float, muted: Boolean) {
        synchronized(lock) {
            targetMaster = volume.coerceIn(0f, 1f)
            this.muted = muted
        }
    }

    // 启动音频线程
    /**
     * 启动音频线程与 AudioTrack（幂等；从 0 主音量淡入）
     */
    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            pauseRequested = false
            currentMaster = 0f
            masterRms = 0f
            blocksSinceLevel = 0
            val thread = Thread({ runAudioLoop() }, "WhiteNoiseSynthAudio")
            thread.isDaemon = true
            audioThread = thread
            thread.start()
        }
    }

    // 暂停音频线程
    /**
     * 请求主音量快速淡出并释放 AudioTrack（保留轨道与合成器状态供恢复）
     */
    fun pause() {
        val thread: Thread?
        synchronized(lock) {
            if (!running || pauseRequested) return
            pauseRequested = true
            thread = audioThread
        }
        runCatching { thread?.join(600) }
        synchronized(lock) {
            if (running) {
                running = false
            }
            pauseRequested = false
            audioThread = null
        }
        runCatching { thread?.interrupt() }
        DiagLog.i(TAG, "[混音] 音频线程已停止")
    }

    // 释放音频资源（保留引擎实例与电平回调）
    /**
     * 停止音频线程并清空全部轨道、噪声库、混响器与溪流采样引用，释放全部内存占用
     *
     * 停止播放或离开页面且未在播放时调用；再次播放会重新预热噪声库并重建合成器。
     */
    fun releaseAudioResources() {
        pause()
        synchronized(lock) {
            tracks.values.forEach { it.synth?.stop() }
            tracks.clear()
            noiseBankRef = null
            reverb = null
            streamRef.sample = null
            compressor.reset()
            totalFrames = 0L
            masterRms = 0f
            currentMaster = 0f
            blocksSinceLevel = 0
        }
        DiagLog.i(TAG, "[混音] 已释放噪声库、混响器、合成器与溪流采样占用")
    }

    // 释放引擎资源
    /**
     * 停止播放并清空全部轨道、噪声库、混响器、溪流采样与电平回调
     */
    fun release() {
        releaseAudioResources()
        synchronized(lock) {
            onLevels = null
        }
    }

    // 生成共享噪声库
    /**
     * 懒生成共享 6 秒噪声循环库（线程安全，幂等）
     *
     * @return 噪声库
     */
    private fun ensureNoiseBank(): NoiseBank {
        noiseBankRef?.let { return it }
        synchronized(this) {
            noiseBankRef?.let { return it }
            DiagLog.i(TAG, "[混音] 生成噪声循环库（白/粉/棕各 6 秒立体声）")
            val bank = NoiseBank(SYNTH_SAMPLE_RATE)
            noiseBankRef = bank
            return bank
        }
    }

    // 生成共享混响器
    /**
     * 懒生成共享立体声混响器（线程安全，幂等）
     *
     * @return 混响器
     */
    private fun ensureReverb(): StereoReverb {
        reverb?.let { return it }
        synchronized(this) {
            reverb?.let { return it }
            val instance = StereoReverb(SYNTH_SAMPLE_RATE)
            reverb = instance
            return instance
        }
    }

    // 创建声音合成器
    /**
     * 为指定声音创建实时合成器（独立随机种子与环境）
     *
     * @param id 声音标识
     * @param bank 共享噪声库
     * @return 合成器
     */
    private fun createSynth(id: String, bank: NoiseBank): BaseSynth {
        val seed = rngSeeds.nextLong()
        val env = SynthEnv(SYNTH_SAMPLE_RATE, bank, Random(seed), streamRef)
        return SynthFactory.create(id, env)
    }

    // 音频线程主循环
    /**
     * 音频线程主循环：确保噪声库与合成器就绪、创建 AudioTrack、逐块合成并阻塞写入
     */
    private fun runAudioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val bank = ensureNoiseBank()
        val reverbInstance = ensureReverb()
        synchronized(lock) {
            if (reverb == null) reverb = reverbInstance
            for (track in tracks.values) {
                if (track.synth == null) track.synth = createSynth(track.id, bank)
            }
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            SYNTH_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            DiagLog.e(TAG, "[混音] 无法获取最小缓冲区（$minBuffer），停止播放")
            running = false
            return
        }
        val bufferBytes = maxOf(minBuffer, BLOCK_FRAMES * 4 * 4)
        val audioTrack = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SYNTH_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure {
            DiagLog.e(TAG, "[混音] AudioTrack 创建失败", it)
        }.getOrNull()
        if (audioTrack == null) {
            running = false
            return
        }
        val outShorts = ShortArray(BLOCK_FRAMES * 2)
        try {
            audioTrack.play()
            DiagLog.i(
                TAG,
                "[混音] 开始实时合成输出：采样率=$SYNTH_SAMPLE_RATE 缓冲=${bufferBytes}B 轨道数=${trackCount()}",
            )
            while (running) {
                var snapshot: Map<String, Float>? = null
                var masterLevel = 0f
                synchronized(lock) {
                    if (noiseBankRef != null && tracks.values.any { it.synth == null }) {
                        val currentBank = noiseBankRef ?: bank
                        for (track in tracks.values) {
                            if (track.synth == null) track.synth = createSynth(track.id, currentBank)
                        }
                    }
                    val master = renderBlock(BLOCK_FRAMES, outShorts)
                    blocksSinceLevel += 1
                    if (blocksSinceLevel >= LEVEL_CALLBACK_BLOCKS) {
                        blocksSinceLevel = 0
                        snapshot = snapshotLevels()
                        masterLevel = min(1f, master * 3f)
                    }
                }
                val levels = snapshot
                if (levels != null) {
                    runCatching { onLevels?.invoke(levels, masterLevel) }
                }
                val written = audioTrack.write(outShorts, 0, outShorts.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    DiagLog.e(TAG, "[混音] 写入失败，错误码=$written")
                    break
                }
                if (!running) break
            }
        } catch (t: Throwable) {
            DiagLog.e(TAG, "[混音] 输出线程异常", t)
        } finally {
            runCatching { audioTrack.pause() }
            runCatching { audioTrack.flush() }
            runCatching { audioTrack.stop() }
            runCatching { audioTrack.release() }
            DiagLog.i(TAG, "[混音] AudioTrack 已释放")
        }
    }

    // 统计当前轨道数
    /**
     * 统计当前轨道数量
     *
     * @return 轨道数量
     */
    private fun trackCount(): Int {
        synchronized(lock) { return tracks.size }
    }

    // 渲染一个混音块
    /**
     * 渲染一个完整混音块并写成 16-bit 立体声 PCM（调用方需持有锁）
     *
     * @param frames 帧数
     * @param outShorts 立体声交错输出缓冲区（长度 frames*2）
     * @return 本块主输出平滑 RMS 电平（0~1 量级）
     */
    private fun renderBlock(frames: Int, outShorts: ShortArray): Float {
        java.util.Arrays.fill(dryL, 0, frames, 0f)
        java.util.Arrays.fill(dryR, 0, frames, 0f)
        java.util.Arrays.fill(wetL, 0, frames, 0f)
        java.util.Arrays.fill(wetR, 0, frames, 0f)
        val blockStartFrame = totalFrames
        val blockStartTime = blockStartFrame.toDouble() / SYNTH_SAMPLE_RATE
        val blockEndTime = (blockStartFrame + frames).toDouble() / SYNTH_SAMPLE_RATE
        val scheduleEnd = blockEndTime + SYNTH_LOOKAHEAD_SEC
        val blockSec = frames.toDouble() / SYNTH_SAMPLE_RATE
        val channelCoef = (1.0 - exp(-blockSec / 0.06)).toFloat()
        val removeCoef = (1.0 - exp(-blockSec / 0.15)).toFloat()
        var removeIds: MutableList<String>? = null
        var hasWet = false
        for (track in tracks.values) {
            val synth = track.synth ?: continue
            java.util.Arrays.fill(trackL, 0, frames, 0f)
            java.util.Arrays.fill(trackR, 0, frames, 0f)
            synth.schedule(blockStartTime, scheduleEnd)
            synth.render(blockStartFrame, frames, trackL, trackR)
            val gainStart = track.currentGain
            val gainTarget = if (track.removing) 0f else track.targetGain
            val gainEnd = gainStart + (gainTarget - gainStart) * (if (track.removing) removeCoef else channelCoef)
            val panStart = track.currentPan
            val panEnd = panStart + (track.targetPan - panStart) * channelCoef
            val matrixStart = stereoPanCoeffs(panStart.toDouble())
            val matrixEnd = stereoPanCoeffs(panEnd.toDouble())
            var a = matrixStart[0] * gainStart
            var b = matrixStart[1] * gainStart
            var c = matrixStart[2] * gainStart
            var d = matrixStart[3] * gainStart
            val aEnd = matrixEnd[0] * gainEnd
            val bEnd = matrixEnd[1] * gainEnd
            val cEnd = matrixEnd[2] * gainEnd
            val dEnd = matrixEnd[3] * gainEnd
            val invFrames = 1f / frames
            val aStep = (aEnd - a) * invFrames
            val bStep = (bEnd - b) * invFrames
            val cStep = (cEnd - c) * invFrames
            val dStep = (dEnd - d) * invFrames
            val wet = track.wet
            if (wet > 0f) hasWet = true
            var energy = 0.0
            for (frame in 0 until frames) {
                val left = trackL[frame]
                val right = trackR[frame]
                val outLeft = left * a + right * b
                val outRight = left * c + right * d
                dryL[frame] += outLeft
                dryR[frame] += outRight
                if (wet > 0f) {
                    wetL[frame] += outLeft * wet
                    wetR[frame] += outRight * wet
                }
                energy += (outLeft * outLeft + outRight * outRight) * 0.5
                a += aStep
                b += bStep
                c += cStep
                d += dStep
            }
            track.currentGain = gainEnd
            track.currentPan = panEnd
            val instantRms = sqrt(energy / frames).toFloat()
            track.rms = track.rms * 0.6f + instantRms * 0.4f
            if (track.removing && gainEnd < 0.0005f) {
                if (removeIds == null) removeIds = ArrayList()
                removeIds.add(track.id)
            }
        }
        if (removeIds != null) {
            removeIds.forEach { id ->
                val removed = tracks.remove(id)
                removed?.synth?.stop()
                DiagLog.i(TAG, "[混音] 轨道已淡出移除：$id")
            }
        }
        val reverbInstance = reverb
        if (reverbInstance != null && hasWet) {
            reverbInstance.process(wetL, wetR, revL, revR, frames)
        } else {
            java.util.Arrays.fill(revL, 0, frames, 0f)
            java.util.Arrays.fill(revR, 0, frames, 0f)
        }
        val masterStart = currentMaster
        val masterEffectiveTarget = if (pauseRequested) 0f else if (muted) 0f else targetMaster
        val masterCoef = if (pauseRequested) {
            (1.0 - exp(-blockSec / 0.03)).toFloat()
        } else {
            (1.0 - exp(-blockSec / 0.12)).toFloat()
        }
        val masterEnd = masterStart + (masterEffectiveTarget - masterStart) * masterCoef
        val masterStep = (masterEnd - masterStart) / frames
        for (frame in 0 until frames) {
            val master = masterStart + masterStep * frame
            mixL[frame] = (dryL[frame] + revL[frame] * 0.9f) * master
            mixR[frame] = (dryR[frame] + revR[frame] * 0.9f) * master
        }
        currentMaster = masterEnd
        compressor.process(mixL, mixR, frames)
        var outEnergy = 0.0
        for (frame in 0 until frames) {
            val left = mixL[frame].coerceIn(-1f, 1f)
            val right = mixR[frame].coerceIn(-1f, 1f)
            outShorts[frame * 2] = (left * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            outShorts[frame * 2 + 1] = (right * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            outEnergy += (left * left + right * right) * 0.5
        }
        totalFrames += frames
        val instantMaster = sqrt(outEnergy / frames).toFloat()
        masterRms = masterRms * 0.6f + instantMaster * 0.4f
        if (pauseRequested && currentMaster < 0.003f) {
            running = false
        }
        return masterRms
    }

    // 生成电平快照
    /**
     * 生成当前各轨与主输出电平快照（调用方需持有锁）
     *
     * @return 声音标识 → 归一化电平（0~1）
     */
    private fun snapshotLevels(): Map<String, Float> {
        if (tracks.isEmpty()) return emptyMap()
        val result = HashMap<String, Float>(tracks.size * 2)
        for (track in tracks.values) {
            result[track.id] = min(1f, track.rms * 4f)
        }
        return result
    }
}
