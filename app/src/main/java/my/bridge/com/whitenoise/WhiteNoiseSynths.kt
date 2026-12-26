package my.bridge.com.whitenoise

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

import java.util.Random

/**
 * 16 种声音的实时合成器（逐声音移植参考站 Web Audio 合成配方）。
 *
 * 每个合成器保持自己的噪声循环位置、随机游走参数曲线、泊松事件调度器与事件队列，
 * 以 48kHz 立体声逐块生成；所有随机参数、事件时距、滤波与包络均与参考站对应。
 */
internal object SynthFactory {

    // 按声音标识创建合成器
    /**
     * 按声音标识创建对应实时合成器
     *
     * @param id 声音标识（16 种之一）
     * @param env 合成环境（采样率/噪声库/随机数）
     * @return 合成器实例
     */
    fun create(id: String, env: SynthEnv): BaseSynth {
        return when (id) {
            "rain" -> RainSynth(env)
            "thunder" -> ThunderSynth(env)
            "wind" -> WindSynth(env)
            "ocean" -> OceanSynth(env)
            "stream" -> StreamSynth(env)
            "birds" -> BirdsSynth(env)
            "crickets" -> CricketsSynth(env)
            "fire" -> FireSynth(env)
            "clock" -> ClockSynth(env)
            "train" -> TrainSynth(env)
            "keyboard" -> KeyboardSynth(env)
            "bowl" -> BowlSynth(env)
            "chimes" -> ChimesSynth(env)
            "white" -> NoiseLoopSynth(env, NOISE_WHITE)
            "pink" -> NoiseLoopSynth(env, NOISE_PINK)
            "brown" -> NoiseLoopSynth(env, NOISE_BROWN)
            else -> NoiseLoopSynth(env, NOISE_WHITE)
        }
    }
}

// 生成均匀随机双精度
/**
 * 生成 [min, max) 区间随机数
 *
 * @param min 下限
 * @param max 上限
 * @return 随机数
 */
private fun rand(rng: Random, min: Double, max: Double): Double = rng.range(min, max)

/**
 * 雨声合成器（移植参考 ni）。
 *
 * 粉噪经高通 380Hz + 低通 6800Hz 作为雨幕底（增益在 0.38~0.62 间缓慢随机游走），
 * 白噪经带通 5200Hz（Q=0.6）叠高频雨丝；泊松雨滴以 24 次/秒平均速率触发，
 * 86% 为高频细滴、14% 为低频闷滴，各自带随机声像与短噪声爆发包络。
 */
private class RainSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var pinkPos = rng.nextInt(len)
    private var whitePos = rng.nextInt(len)
    private val pinkHp = createFilter(FILTER_HIGHPASS, 380.0, 0.707)
    private val pinkLp = createFilter(FILTER_LOWPASS, 6800.0, 0.707)
    private val whiteBp = createFilter(FILTER_BANDPASS, 5200.0, 0.6)
    private val pinkGain = RandomWalker(rng, 0.5, 0.38, 0.62, 1.5, 4.0, false)
    private val dropScheduler = EventScheduler { 0.0 }

    // 调度随机游走与雨滴事件
    override fun schedule(startTime: Double, endTime: Double) {
        pinkGain.schedule(startTime, endTime)
        dropScheduler.each(startTime, endTime) { at ->
            if (rng.nextDouble() < 0.14) {
                val freq = rand(rng, 260.0, 720.0)
                val q = 3.0
                val peak = rand(rng, 0.12, 0.3).toFloat()
                val decay = rand(rng, 0.015, 0.03)
                val pan = rand(rng, -0.8, 0.8)
                events.add(NoiseBurstEvent(noise, sr, at, peak, decay, FILTER_BANDPASS, freq, q, pan, rng))
            } else {
                val freq = rand(rng, 1800.0, 6200.0)
                val q = rand(rng, 1.5, 5.0)
                val peak = rand(rng, 0.03, 0.16).toFloat()
                val decay = rand(rng, 0.005, 0.018)
                val pan = rand(rng, -0.9, 0.9)
                events.add(NoiseBurstEvent(noise, sr, at, peak, decay, FILTER_BANDPASS, freq, q, pan, rng))
            }
            rng.expInterval(24.0)
        }
    }

    // 渲染雨声底噪与雨滴
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val gain = pinkGain.valueAt(time).toFloat()
            for (j in 0 until count) {
                val outIndex = offset + j
                var pinkSampleL = noise.pinkL[pinkPos]
                var pinkSampleR = noise.pinkR[pinkPos]
                pinkPos += 1
                if (pinkPos >= len) pinkPos = 0
                pinkSampleL = pinkLp.processL(pinkHp.processL(pinkSampleL))
                pinkSampleR = pinkLp.processR(pinkHp.processR(pinkSampleR))
                var whiteSampleL = noise.whiteL[whitePos]
                var whiteSampleR = noise.whiteR[whitePos]
                whitePos += 1
                if (whitePos >= len) whitePos = 0
                whiteSampleL = whiteBp.processL(whiteSampleL)
                whiteSampleR = whiteBp.processR(whiteSampleR)
                outL[outIndex] += pinkSampleL * gain + whiteSampleL * 0.06f
                outR[outIndex] += pinkSampleR * gain + whiteSampleR * 0.06f
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 雷声合成器（移植参考 ii）。
 *
 * 棕噪经低通 120Hz 形成持续低频底（增益 0.06~0.18 随机游走）；每隔 16~42 秒触发一次雷暴：
 * 40% 为近雷（先爆裂 + 3~6 段下扫滚雷，幅度 0.8~1.0 倍），否则为远雷（更闷、延迟更久、0.4~0.7 倍）。
 */
private class ThunderSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var brownPos = rng.nextInt(len)
    private val lowpass = createFilter(FILTER_LOWPASS, 120.0, 0.707)
    private val rumbleGain = RandomWalker(rng, 0.12, 0.06, 0.18, 2.0, 5.0, false)
    private val stormScheduler = EventScheduler { rng.range(2.0, 4.0) }

    // 调度低频游走与雷暴事件
    override fun schedule(startTime: Double, endTime: Double) {
        rumbleGain.schedule(startTime, endTime)
        stormScheduler.each(startTime, endTime) { at ->
            val near = rng.nextDouble() < 0.4
            val strength = if (near) rng.range(0.8, 1.0) else rng.range(0.4, 0.7)
            var rollTime = at + if (near) rng.range(0.25, 0.8) else rng.range(1.4, 3.2)
            if (near) {
                events.add(
                    NoiseBurstEvent(
                        noise, sr, rollTime,
                        peak = 0.55f, decay = 0.09,
                        filterType = FILTER_LOWPASS, filterFreq = 3200.0, filterQ = 0.707,
                        pan = null, rng = rng,
                    ),
                )
            }
            val rollCount = rng.rangeInt(3, 6)
            repeat(rollCount) {
                val freqStart = if (near) rng.range(500.0, 1100.0) else rng.range(220.0, 520.0)
                val peak = rng.range(0.45, 1.0) * strength * 1.6
                val duration = rng.range(2.5, 5.5)
                val attack = rng.range(0.08, 0.5)
                val pan = rng.range(-0.5, 0.5)
                events.add(ThunderRollEvent(noise, sr, rollTime, freqStart, peak, duration, attack, pan, rng))
                rollTime += rng.range(0.25, 1.4)
            }
            rng.range(16.0, 42.0)
        }
    }

    // 渲染低频雷雨底
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val gain = rumbleGain.valueAt(time).toFloat()
            for (j in 0 until count) {
                val outIndex = offset + j
                var sampleL = noise.brownL[brownPos]
                var sampleR = noise.brownR[brownPos]
                brownPos += 1
                if (brownPos >= len) brownPos = 0
                sampleL = lowpass.processL(sampleL) * gain
                sampleR = lowpass.processR(sampleR) * gain
                outL[outIndex] += sampleL
                outR[outIndex] += sampleR
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 风声合成器（移植参考 ai）。
 *
 * 三路噪声叠加：粉噪带通（中心频率 260~1000Hz 指数随机游走、Q 0.5~1.8、增益 0.25~1.1）、
 * 粉噪窄带口哨（1100~2400Hz 指数游走、Q=7、增益 0~0.18）、棕噪低通 220Hz（增益 0.15~0.45）。
 */
private class WindSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var pinkPos1 = rng.nextInt(len)
    private var pinkPos2 = rng.nextInt(len)
    private var brownPos = rng.nextInt(len)
    private val band1 = createFilter(FILTER_BANDPASS, 500.0, 1.0)
    private val band2 = createFilter(FILTER_BANDPASS, 1600.0, 7.0)
    private val low = createFilter(FILTER_LOWPASS, 220.0, 0.707)
    private val walkFreq1 = RandomWalker(rng, 500.0, 260.0, 1000.0, 1.0, 3.0, true)
    private val walkQ1 = RandomWalker(rng, 1.0, 0.5, 1.8, 1.2, 3.0, false)
    private val walkGain1 = RandomWalker(rng, 0.6, 0.25, 1.1, 1.2, 3.5, false)
    private val walkFreq2 = RandomWalker(rng, 1600.0, 1100.0, 2400.0, 2.0, 5.0, true)
    private val walkGain2 = RandomWalker(rng, 0.05, 0.0, 0.18, 1.5, 4.0, false)
    private val walkGain3 = RandomWalker(rng, 0.3, 0.15, 0.45, 2.0, 5.0, false)

    // 调度全部参数游走
    override fun schedule(startTime: Double, endTime: Double) {
        walkFreq1.schedule(startTime, endTime)
        walkQ1.schedule(startTime, endTime)
        walkGain1.schedule(startTime, endTime)
        walkFreq2.schedule(startTime, endTime)
        walkGain2.schedule(startTime, endTime)
        walkGain3.schedule(startTime, endTime)
    }

    // 渲染三路风声
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val freq1 = walkFreq1.valueAt(time)
            val q1 = walkQ1.valueAt(time)
            val gain1 = walkGain1.valueAt(time).toFloat()
            val freq2 = walkFreq2.valueAt(time)
            val gain2 = walkGain2.valueAt(time).toFloat()
            val gain3 = walkGain3.valueAt(time).toFloat()
            band1.set(FILTER_BANDPASS, freq1, q1)
            band2.set(FILTER_BANDPASS, freq2, 7.0)
            for (j in 0 until count) {
                val outIndex = offset + j
                var p1L = noise.pinkL[pinkPos1]
                var p1R = noise.pinkR[pinkPos1]
                pinkPos1 += 1
                if (pinkPos1 >= len) pinkPos1 = 0
                p1L = band1.processL(p1L) * gain1
                p1R = band1.processR(p1R) * gain1
                var p2L = noise.pinkL[pinkPos2]
                var p2R = noise.pinkR[pinkPos2]
                pinkPos2 += 1
                if (pinkPos2 >= len) pinkPos2 = 0
                p2L = band2.processL(p2L) * gain2
                p2R = band2.processR(p2R) * gain2
                var bL = noise.brownL[brownPos]
                var bR = noise.brownR[brownPos]
                brownPos += 1
                if (brownPos >= len) brownPos = 0
                bL = low.processL(bL) * gain3
                bR = low.processR(bR) * gain3
                outL[outIndex] += p1L + p2L + bL
                outR[outIndex] += p1R + p2R + bR
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 海浪合成器（移植参考 ri）。
 *
 * 粉噪低通（400Hz 起步）为浪声主体，白噪高通 2500Hz + 低通 9000Hz 为浪花泡沫，
 * 棕噪低通 240Hz 为深海低频；按 7~12 秒随机周期生成涌浪包络（滤波中心频率从 2.2~3.6kHz
 * 指数扫回 300~450Hz，浪声增益 0.12~0.2 升到 0.7~1.0，浪花增益在浪峰后 0.7 秒达到 0.1~0.18×浪峰）。
 */
private class OceanSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var pinkPos = rng.nextInt(len)
    private var whitePos = rng.nextInt(len)
    private var brownPos = rng.nextInt(len)
    private val surfLow = createFilter(FILTER_LOWPASS, 400.0, 0.5)
    private val foamHigh = createFilter(FILTER_HIGHPASS, 2500.0, 0.707)
    private val foamLow = createFilter(FILTER_LOWPASS, 9000.0, 0.707)
    private val deepLow = createFilter(FILTER_LOWPASS, 240.0, 0.707)
    private val surfFreq = ParamCurve(400.0)
    private val surfGain = ParamCurve(0.2)
    private val foamGain = ParamCurve(0.01)
    private var waveCursor = -1.0

    // 调度涌浪包络曲线
    override fun schedule(startTime: Double, endTime: Double) {
        if (waveCursor < startTime) {
            waveCursor = startTime
            surfFreq.setAt(startTime, surfFreq.valueAt(startTime))
            surfGain.setAt(startTime, surfGain.valueAt(startTime))
            foamGain.setAt(startTime, foamGain.valueAt(startTime))
        }
        while (waveCursor < endTime) {
            val waveLen = rng.range(7.0, 12.0)
            val crest = waveCursor + waveLen * rng.range(0.4, 0.52)
            val peakGain = rng.range(0.7, 1.0)
            val crestFreq = rng.range(2200.0, 3600.0)
            val troughFreq = rng.range(300.0, 450.0)
            val troughGain = rng.range(0.12, 0.2)
            val crestFoam = rng.range(0.1, 0.18) * peakGain
            surfFreq.expTo(crest, crestFreq)
            surfFreq.expTo(waveCursor + waveLen, troughFreq)
            surfGain.linearTo(crest, peakGain)
            surfGain.linearTo(waveCursor + waveLen, troughGain)
            foamGain.linearTo(crest, 0.01)
            foamGain.linearTo(crest + 0.7, crestFoam)
            foamGain.linearTo(waveCursor + waveLen, 0.01)
            waveCursor += waveLen
        }
    }

    // 渲染海浪三路噪声
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val freq = surfFreq.valueAt(time)
            val gainSurf = surfGain.valueAt(time).toFloat()
            val gainFoam = foamGain.valueAt(time).toFloat()
            surfLow.set(FILTER_LOWPASS, freq, 0.5)
            for (j in 0 until count) {
                val outIndex = offset + j
                var sL = noise.pinkL[pinkPos]
                var sR = noise.pinkR[pinkPos]
                pinkPos += 1
                if (pinkPos >= len) pinkPos = 0
                sL = surfLow.processL(sL) * gainSurf
                sR = surfLow.processR(sR) * gainSurf
                var wL = noise.whiteL[whitePos]
                var wR = noise.whiteR[whitePos]
                whitePos += 1
                if (whitePos >= len) whitePos = 0
                wL = foamLow.processL(foamHigh.processL(wL)) * gainFoam
                wR = foamLow.processR(foamHigh.processR(wR)) * gainFoam
                var bL = noise.brownL[brownPos]
                var bR = noise.brownR[brownPos]
                brownPos += 1
                if (brownPos >= len) brownPos = 0
                bL = deepLow.processL(bL) * 0.35f
                bR = deepLow.processR(bR) * 0.35f
                outL[outIndex] += sL + wL + bL
                outR[outIndex] += sR + wR + bR
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 溪流合成器（移植参考 stream 采样循环）。
 *
 * 使用内置 64 秒溪流 PCM 采样（48kHz 立体声），去掉开头极短静音后循环播放，
 * 随机起点并以 0.3 秒时间常数淡入；采样尚未加载完成时输出静音，加载后立即开始。
 */
private class StreamSynth(env: SynthEnv) : BaseSynth(env) {

    private var position = -1
    private var fadeStartFrame = -1L
    private var fadeGain = 0f
    private val fadeCoef = (1.0 - exp(-1.0 / (0.3 * srD))).toFloat()

    // 溪流为采样循环无调度参数
    override fun schedule(startTime: Double, endTime: Double) {
        // 溪流为采样循环，无需参数调度
    }

    // 渲染溪流采样循环
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        val sample = env.streamRef.sample ?: return
        val total = sample.length
        if (total <= 0) return
        val loopStart = sample.loopStart.coerceIn(0, max(0, total - 1))
        val loopEnd = sample.loopEnd.coerceIn(loopStart + 1, total)
        if (position < 0) {
            position = loopStart + rng.nextInt(loopEnd - loopStart)
            fadeStartFrame = blockStartFrame
            fadeGain = 0f
        }
        val left = sample.left
        val right = sample.right
        val scale = 1f / 32768f
        for (i in 0 until frames) {
            fadeGain += (1f - fadeGain) * fadeCoef
            val index = position
            outL[i] += left[index] * scale * fadeGain
            outR[i] += right[index] * scale * fadeGain
            position += 1
            if (position >= loopEnd) position = loopStart
        }
    }
}

/**
 * 鸟鸣合成器（移植参考 oi）。
 *
 * 预置 4 只鸟（各自基频 2200~4200Hz、风格、声像 -0.85~0.85、音量 0.08~0.16），
 * 每隔 1.2~5 秒触发一次；每次按风格生成滑哨（2~4 声）、上啁啾（3~7 声）或颤音（0.6~1.2 秒）。
 */
private class BirdsSynth(env: SynthEnv) : BaseSynth(env) {

    private class Singer(
        val freq: Double,
        val style: Int,
        val pan: Double,
        val amp: Double,
    )

    private val singers: List<Singer> = List(4) {
        Singer(
            freq = rng.range(2200.0, 4200.0),
            style = rng.nextInt(4).let { index -> if (index == 3) 0 else index },
            pan = rng.range(-0.85, 0.85),
            amp = rng.range(0.08, 0.16),
        )
    }
    private val chirpScheduler = EventScheduler { rng.range(0.4, 1.5) }

    // 调度鸟鸣事件序列
    override fun schedule(startTime: Double, endTime: Double) {
        chirpScheduler.each(startTime, endTime) { at ->
            val singer = singers[rng.nextInt(singers.size)]
            var cursor = at
            when (singer.style) {
                0 -> {
                    val count = rng.rangeInt(2, 4)
                    repeat(count) {
                        val dur = rng.range(0.12, 0.3)
                        val high = singer.freq * rng.range(1.05, 1.3)
                        val low = singer.freq * rng.range(0.8, 0.95)
                        val upward = rng.nextDouble() < 0.3
                        val start = cursor
                        val freqFunc: (Double) -> Double = if (upward) {
                            { x -> low + (high - low) * x }
                        } else {
                            { x -> high + (low - high) * x }
                        }
                        events.add(CurveToneEvent(sr, start, singer.amp.toFloat(), singer.pan, dur, freqFunc))
                        cursor += dur + rng.range(0.06, 0.2)
                    }
                }

                1 -> {
                    val count = rng.rangeInt(3, 7)
                    repeat(count) {
                        val dur = rng.range(0.04, 0.07)
                        val base = singer.freq
                        events.add(
                            CurveToneEvent(
                                sr, cursor, (singer.amp * 0.9).toFloat(), singer.pan, dur,
                            ) { x -> base * (1.0 + 0.6 * x * x) },
                        )
                        cursor += dur + rng.range(0.05, 0.09)
                    }
                }

                else -> {
                    val dur = rng.range(0.6, 1.2)
                    val mod = rng.range(18.0, 28.0)
                    val base = singer.freq
                    events.add(
                        CurveToneEvent(
                            sr, cursor, (singer.amp * 0.8).toFloat(), singer.pan, dur,
                        ) { y -> base + 320.0 * sin(2.0 * PI * mod * dur * y) - 200.0 * y },
                    )
                }
            }
            rng.range(1.2, 5.0)
        }
    }

    // 渲染鸟鸣事件
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 虫鸣合成器（移植参考 li）。
 *
 * 轻粉噪底（低通 600Hz、增益 0.05）叠加 3 只蟋蟀：载波 4.3~5.1kHz、
 * 各自随机周期 0.55~0.9 秒（8% 概率延长到 1~3 秒）、每声 3~4 个 19ms 脉冲（间隔 32ms）、
 * 幅度 0.06~0.11、声像 -0.75~0.75。
 */
private class CricketsSynth(env: SynthEnv) : BaseSynth(env) {

    private class Cricket(
        val freq: Double,
        val pan: Double,
        val amp: Float,
        val pulses: Int,
        val period: Double,
        val gate: EventScheduler,
    )

    private val noise = env.noise
    private val len = noise.length
    private var pinkPos = rng.nextInt(len)
    private val lowpass = createFilter(FILTER_LOWPASS, 600.0, 0.707)
    private val crickets: List<Cricket> = List(3) {
        Cricket(
            freq = rng.range(4300.0, 5100.0),
            pan = rng.range(-0.75, 0.75),
            amp = rng.range(0.06, 0.11).toFloat(),
            pulses = rng.rangeInt(3, 4),
            period = rng.range(0.55, 0.9),
            gate = EventScheduler { rng.range(0.0, 0.6) },
        )
    }

    // 调度蟋蟀脉冲串
    override fun schedule(startTime: Double, endTime: Double) {
        for (cricket in crickets) {
            cricket.gate.each(startTime, endTime) { at ->
                for (pulse in 0 until cricket.pulses) {
                    val start = at + pulse * 0.032
                    events.add(PulseToneEvent(sr, start, cricket.freq, cricket.amp, cricket.pan))
                }
                if (rng.nextDouble() < 0.08) rng.range(1.0, 3.0) else cricket.period * rng.range(0.92, 1.08)
            }
        }
    }

    // 渲染底噪与蟋蟀脉冲
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        for (j in 0 until frames) {
            var sampleL = noise.pinkL[pinkPos]
            var sampleR = noise.pinkR[pinkPos]
            pinkPos += 1
            if (pinkPos >= len) pinkPos = 0
            sampleL = lowpass.processL(sampleL) * 0.05f
            sampleR = lowpass.processR(sampleR) * 0.05f
            outL[j] += sampleL
            outR[j] += sampleR
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 篝火合成器（移植参考 ci）。
 *
 * 棕噪低通 360Hz（增益 0.35~0.75 游走）为火焰底，粉噪带通 2000Hz（Q=0.8、增益 0.015~0.07 游走）为火苗声；
 * 噼啪事件平均 5 次/秒：8% 为低频爆点（带通 500~1100Hz、Q=2），14% 为 3~8 连响（高通 1.5~5kHz、间隔 15~60ms），
 * 其余为单次高频噼啪，声像 -0.5~0.5。
 */
private class FireSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var brownPos = rng.nextInt(len)
    private var pinkPos = rng.nextInt(len)
    private val lowpass = createFilter(FILTER_LOWPASS, 360.0, 0.707)
    private val bandpass = createFilter(FILTER_BANDPASS, 2000.0, 0.8)
    private val gainLow = RandomWalker(rng, 0.6, 0.35, 0.75, 0.2, 0.8, false)
    private val gainHigh = RandomWalker(rng, 0.04, 0.015, 0.07, 0.1, 0.4, false)
    private val crackleScheduler = EventScheduler { rng.range(0.0, 0.3) }

    // 调度火焰游走与噼啪事件
    override fun schedule(startTime: Double, endTime: Double) {
        gainLow.schedule(startTime, endTime)
        gainHigh.schedule(startTime, endTime)
        crackleScheduler.each(startTime, endTime) { at ->
            val roll = rng.nextDouble()
            if (roll < 0.08) {
                val freq = rand(rng, 500.0, 1100.0)
                val peak = rand(rng, 0.35, 0.6).toFloat()
                val pan = rand(rng, -0.4, 0.4)
                events.add(NoiseBurstEvent(noise, sr, at, peak, 0.035, FILTER_BANDPASS, freq, 2.0, pan, rng))
            } else if (roll < 0.22) {
                var cursor = at
                val count = rng.rangeInt(3, 8)
                repeat(count) {
                    addCrackle(cursor)
                    cursor += rng.range(0.015, 0.06)
                }
            } else {
                addCrackle(at)
            }
            rng.expInterval(5.0)
        }
    }

    // 添加一次高频噼啪
    /**
     * 向事件队列添加一次高频噼啪
     *
     * @param at 触发时刻（秒）
     */
    private fun addCrackle(at: Double) {
        val freq = rand(rng, 1500.0, 5000.0)
        val peak = (0.05 + rng.nextDouble().pow(3.0) * 0.6).toFloat()
        val decay = rand(rng, 0.003, 0.014)
        val pan = rand(rng, -0.5, 0.5)
        events.add(NoiseBurstEvent(noise, sr, at, peak, decay, FILTER_HIGHPASS, freq, 0.707, pan, rng))
    }

    // 渲染篝火底噪与噼啪
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val lowGain = gainLow.valueAt(time).toFloat()
            val highGain = gainHigh.valueAt(time).toFloat()
            for (j in 0 until count) {
                val outIndex = offset + j
                var bL = noise.brownL[brownPos]
                var bR = noise.brownR[brownPos]
                brownPos += 1
                if (brownPos >= len) brownPos = 0
                bL = lowpass.processL(bL) * lowGain
                bR = lowpass.processR(bR) * lowGain
                var pL = noise.pinkL[pinkPos]
                var pR = noise.pinkR[pinkPos]
                pinkPos += 1
                if (pinkPos >= len) pinkPos = 0
                pL = bandpass.processL(pL) * highGain
                pR = bandpass.processR(pR) * highGain
                outL[outIndex] += bL + pL
                outR[outIndex] += bR + pR
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 时钟合成器（移植参考 hi）。
 *
 * 首次 0.05 秒后开始、每秒一次交替滴答：滴 = 3.3kHz 带通噪声（Q=3）+ 700Hz 带通（Q=2）+ 1900Hz 短音；
 * 答 = 2.5kHz + 560Hz 带通噪声 + 1480Hz 短音；短音衰减参数 0.06 秒、起音 1ms。
 */
private class ClockSynth(env: SynthEnv) : BaseSynth(env) {

    private var ticking = true
    private val tickScheduler = EventScheduler { 0.05 }

    // 调度每秒滴答事件
    override fun schedule(startTime: Double, endTime: Double) {
        tickScheduler.each(startTime, endTime) { at ->
            val highFreq = if (ticking) 3300.0 else 2500.0
            val lowFreq = if (ticking) 700.0 else 560.0
            val pingFreq = if (ticking) 1900.0 else 1480.0
            events.add(NoiseBurstEvent(env.noise, sr, at, 0.55f, 0.006, FILTER_BANDPASS, highFreq, 3.0, null, rng))
            events.add(NoiseBurstEvent(env.noise, sr, at, 0.25f, 0.012, FILTER_BANDPASS, lowFreq, 2.0, null, rng))
            events.add(ToneEvent(sr, at, pingFreq, 0.07f, 0.06, 0.001, null))
            ticking = !ticking
            1.0
        }
    }

    // 渲染时钟事件
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 夜行列车合成器（移植参考 di）。
 *
 * 棕噪低通 160Hz（增益 0.55~0.85 游走）+ 粉噪带通 700Hz（Q=0.9、增益 0.04~0.13 游走）为车厢底噪；
 * 每 1.3 秒一次四连轮轨声（+0/+0.13/+0.5/+0.63 秒，强度 .9/.7/.85/.65），
 * 每次由中频带通噪声（250~420Hz）、高频带通噪声（2200~2800Hz、Q=4）与 62Hz 低音震动组成。
 */
private class TrainSynth(env: SynthEnv) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var brownPos = rng.nextInt(len)
    private var pinkPos = rng.nextInt(len)
    private val lowpass = createFilter(FILTER_LOWPASS, 160.0, 0.707)
    private val bandpass = createFilter(FILTER_BANDPASS, 700.0, 0.9)
    private val gainLow = RandomWalker(rng, 0.7, 0.55, 0.85, 1.0, 3.0, false)
    private val gainMid = RandomWalker(rng, 0.08, 0.04, 0.13, 0.2, 0.6, false)
    private val clackScheduler = EventScheduler { 0.3 }

    // 调度列车游走与轮轨四连击
    override fun schedule(startTime: Double, endTime: Double) {
        gainLow.schedule(startTime, endTime)
        gainMid.schedule(startTime, endTime)
        clackScheduler.each(startTime, endTime) { at ->
            addClack(at, 0.9)
            addClack(at + 0.13, 0.7)
            addClack(at + 0.5, 0.85)
            addClack(at + 0.63, 0.65)
            1.3 * rng.range(0.98, 1.02)
        }
    }

    // 添加一次轮轨撞击
    /**
     * 向事件队列添加一次轮轨撞击（中频 + 高频噪声 + 62Hz 震动）
     *
     * @param at 触发时刻（秒）
     * @param strength 强度系数
     */
    private fun addClack(at: Double, strength: Double) {
        val freqLow = rand(rng, 250.0, 420.0)
        val freqHigh = rand(rng, 2200.0, 2800.0)
        events.add(
            NoiseBurstEvent(
                noise, sr, at, (0.75 * strength).toFloat(), 0.035,
                FILTER_BANDPASS, freqLow, 1.5, null, rng,
            ),
        )
        events.add(
            NoiseBurstEvent(
                noise, sr, at, (0.12 * strength).toFloat(), 0.01,
                FILTER_BANDPASS, freqHigh, 4.0, null, rng,
            ),
        )
        events.add(ToneEvent(sr, at, 62.0, (0.45 * strength).toFloat(), 0.25, 0.003, null))
    }

    // 渲染列车底噪与轮轨声
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        var offset = 0
        while (offset < frames) {
            val count = min(SYNTH_PARAM_SUBBLOCK, frames - offset)
            val time = (blockStartFrame + offset) / srD
            val lowGain = gainLow.valueAt(time).toFloat()
            val midGain = gainMid.valueAt(time).toFloat()
            for (j in 0 until count) {
                val outIndex = offset + j
                var bL = noise.brownL[brownPos]
                var bR = noise.brownR[brownPos]
                brownPos += 1
                if (brownPos >= len) brownPos = 0
                bL = lowpass.processL(bL) * lowGain
                bR = lowpass.processR(bR) * lowGain
                var pL = noise.pinkL[pinkPos]
                var pR = noise.pinkR[pinkPos]
                pinkPos += 1
                if (pinkPos >= len) pinkPos = 0
                pL = bandpass.processL(pL) * midGain
                pR = bandpass.processR(pR) * midGain
                outL[outIndex] += bL + pL
                outR[outIndex] += bR + pR
            }
            offset += count
        }
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 键盘合成器（移植参考 fi）。
 *
 * 无连续底噪，完全由打字突发串事件组成：每串首键为重键并开启 2~7 键突发（键间隔 0.07~0.19 秒），
 * 串间停顿 0.15~0.35 秒（12% 概率长停顿 1.5~4.5 秒）；每次按键由高频键帽噪声（2.4~3.8kHz）、
 * 低频腔体噪声（重键 160~240Hz / 普通 380~650Hz）与 60~100ms 后的回弹高频声组成，统一随机声像 ±0.35。
 */
private class KeyboardSynth(env: SynthEnv) : BaseSynth(env) {

    private var remainingKeys = 0
    private val keyScheduler = EventScheduler { rng.range(0.2, 0.8) }

    // 调度打字突发串
    override fun schedule(startTime: Double, endTime: Double) {
        keyScheduler.each(startTime, endTime) { at ->
            if (remainingKeys <= 0) {
                addKey(at, rng.range(0.8, 1.0), true)
                remainingKeys = rng.rangeInt(2, 7)
                if (rng.nextDouble() < 0.12) rng.range(1.5, 4.5) else rng.range(0.15, 0.35)
            } else {
                addKey(at, rng.range(0.6, 1.0), false)
                remainingKeys -= 1
                rng.range(0.07, 0.19)
            }
        }
    }

    // 添加一次按键声
    /**
     * 向事件队列添加一次按键声（三段时间错开的滤波噪声爆发）
     *
     * @param at 按下时刻（秒）
     * @param level 音量系数（0.6~1）
     * @param heavy 是否重键（空腔低频更低、衰减更长）
     */
    private fun addKey(at: Double, level: Double, heavy: Boolean) {
        val pan = rand(rng, -0.35, 0.35)
        val capFreq = rand(rng, 2400.0, 3800.0)
        events.add(
            NoiseBurstEvent(
                env.noise, sr, at, (0.25 * level).toFloat(), 0.003,
                FILTER_BANDPASS, capFreq, 1.2, pan, rng,
            ),
        )
        val bodyFreq = if (heavy) rand(rng, 160.0, 240.0) else rand(rng, 380.0, 650.0)
        val bodyPeak = (if (heavy) 0.9 else 0.7) * level
        val bodyDecay = if (heavy) 0.03 else 0.018
        events.add(
            NoiseBurstEvent(
                env.noise, sr, at + 0.002, bodyPeak.toFloat(), bodyDecay,
                FILTER_BANDPASS, bodyFreq, 2.5, pan, rng,
            ),
        )
        val bounceDelay = rand(rng, 0.06, 0.1)
        val bounceFreq = rand(rng, 1800.0, 3000.0)
        events.add(
            NoiseBurstEvent(
                env.noise, sr, at + bounceDelay, (0.1 * level).toFloat(), 0.004,
                FILTER_BANDPASS, bounceFreq, 1.5, pan, rng,
            ),
        )
    }

    // 渲染键盘事件
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 颂钵合成器（移植参考 ui）。
 *
 * 每条轨道随机选定一个钵体基频（174.6/196/220Hz），每 14~26 秒敲击一次（首次 0.2 秒）：
 * 四个非谐波泛音（1/2.71/5.15/8.17 倍）各自拆成左右失谐 0.6~2.2Hz 的一对正弦形成拍频，
 * 长衰减参数 16/10/6/3.5 秒，叠加 1500Hz 低通敲击噪声（增益 0.12×敲击强度）。
 */
private class BowlSynth(env: SynthEnv) : BaseSynth(env) {

    private val fundamental = rng.pick(doubleArrayOf(174.6, 196.0, 220.0))
    private val ratios = doubleArrayOf(1.0, 2.71, 5.15, 8.17)
    private val amps = doubleArrayOf(1.0, 0.45, 0.2, 0.08)
    private val decays = doubleArrayOf(16.0, 10.0, 6.0, 3.5)
    private val strikeScheduler = EventScheduler { 0.2 }

    // 调度颂钵敲击事件
    override fun schedule(startTime: Double, endTime: Double) {
        strikeScheduler.each(startTime, endTime) { at ->
            val strength = rng.range(0.65, 1.0)
            for (index in ratios.indices) {
                val ratio = ratios[index]
                val amp = amps[index]
                val decayParam = decays[index]
                val beat = rng.range(0.6, 2.2)
                val mainFreq = fundamental * ratio - beat / 2.0
                val mirrorFreq = fundamental * ratio + beat / 2.0
                val peak = (amp * strength * 0.16 / 2.0).toFloat()
                events.add(ToneEvent(sr, at, mainFreq, peak, decayParam, 0.012, null))
                events.add(ToneEvent(sr, at, mirrorFreq, peak, decayParam * 0.9, 0.012, null))
            }
            events.add(
                NoiseBurstEvent(
                    env.noise, sr, at, (0.12 * strength).toFloat(), 0.03,
                    FILTER_LOWPASS, 1500.0, 0.707, null, rng,
                ),
            )
            rng.range(14.0, 26.0)
        }
    }

    // 渲染颂钵事件
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 风铃合成器（移植参考 pi）。
 *
 * 首次 0.2~1 秒后触发一组（35% 概率 2~5 声连响，否则单声），音符取五声音阶
 * （C6/D6/E6/G6/A6/C7），每声包含 1x/2.756x/5.404x 三个非谐波分音
 * （峰值 .11/.035/.014 × 随机幅度 .3~1、衰减参数 3.6/1.6/0.7 秒），随机声像 ±0.6。
 */
private class ChimesSynth(env: SynthEnv) : BaseSynth(env) {

    private val notes = doubleArrayOf(1046.5, 1174.7, 1318.5, 1568.0, 1760.0, 2093.0)
    private val chimeScheduler = EventScheduler { rng.range(0.2, 1.0) }

    // 调度风铃串响事件
    override fun schedule(startTime: Double, endTime: Double) {
        chimeScheduler.each(startTime, endTime) { at ->
            val count = if (rng.nextDouble() < 0.35) rng.rangeInt(2, 5) else 1
            var cursor = at
            repeat(count) {
                val note = rng.pick(notes)
                val ampScale = rng.range(0.3, 1.0)
                val pan = rng.range(-0.6, 0.6)
                events.add(ToneEvent(sr, cursor, note, (0.11 * ampScale).toFloat(), 3.6, 0.004, pan))
                events.add(ToneEvent(sr, cursor, note * 2.756, (0.035 * ampScale).toFloat(), 1.6, 0.004, pan))
                events.add(ToneEvent(sr, cursor, note * 5.404, (0.014 * ampScale).toFloat(), 0.7, 0.004, pan))
                cursor += rng.range(0.08, 0.35)
            }
            (cursor - at) + rng.range(0.8, 5.0)
        }
    }

    // 渲染风铃事件
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        renderEvents(blockStartFrame, frames, outL, outR)
    }
}

/**
 * 纯噪声合成器（白 / 粉 / 棕）。
 *
 * 直接循环播放 6 秒立体声噪声库（随机起点）；白噪声额外经 12kHz 低通，
 * 粉噪与棕噪原样输出，与参考实现 Oe 完全一致。
 */
private class NoiseLoopSynth(env: SynthEnv, private val kind: Int) : BaseSynth(env) {

    private val noise = env.noise
    private val len = noise.length
    private var position = rng.nextInt(len)
    private val whiteLow = if (kind == NOISE_WHITE) createFilter(FILTER_LOWPASS, 12000.0, 0.707) else null
    private val left = when (kind) {
        NOISE_WHITE -> noise.whiteL
        NOISE_PINK -> noise.pinkL
        else -> noise.brownL
    }
    private val right = when (kind) {
        NOISE_WHITE -> noise.whiteR
        NOISE_PINK -> noise.pinkR
        else -> noise.brownR
    }

    // 无事件调度
    override fun schedule(startTime: Double, endTime: Double) {
        // 纯噪声循环无需调度
    }

    // 渲染噪声循环
    override fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        val filter = whiteLow
        for (i in 0 until frames) {
            var sampleL = left[position]
            var sampleR = right[position]
            position += 1
            if (position >= len) position = 0
            if (filter != null) {
                sampleL = filter.processL(sampleL)
                sampleR = filter.processR(sampleR)
            }
            outL[i] += sampleL
            outR[i] += sampleR
        }
    }
}
