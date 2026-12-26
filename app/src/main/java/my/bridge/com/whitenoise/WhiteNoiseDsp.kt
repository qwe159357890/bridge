package my.bridge.com.whitenoise

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

import java.util.Random

/** 合成输出采样率（与溪流采样保持一致，覆盖 12kHz 以上高频护栏）。 */
const val SYNTH_SAMPLE_RATE = 48000

/** 单块混音帧数（512 帧 ≈ 10.7ms）。 */
const val SYNTH_BLOCK_FRAMES = 512

/** 参数自动化前瞻时间（秒）：事件与步进提前多久生成。 */
const val SYNTH_LOOKAHEAD_SEC = 0.5

/** 参数子块帧数：缓慢变化的滤波/增益每 64 帧更新一次（≈1.33ms）。 */
const val SYNTH_PARAM_SUBBLOCK = 64

/** 低通滤波器类型。 */
const val FILTER_LOWPASS = 0

/** 高通滤波器类型。 */
const val FILTER_HIGHPASS = 1

/** 带通滤波器类型。 */
const val FILTER_BANDPASS = 2

/** 噪声类型：白噪声。 */
const val NOISE_WHITE = 0

/** 噪声类型：粉噪声。 */
const val NOISE_PINK = 1

/** 噪声类型：棕噪声。 */
const val NOISE_BROWN = 2

// 将秒转换为采样帧号（四舍五入）
/**
 * 将秒转换成最近的采样帧号
 *
 * @param seconds 时间（秒）
 * @param sampleRate 采样率
 * @return 帧号
 */
internal fun secToFrame(seconds: Double, sampleRate: Int): Long {
    return (seconds * sampleRate + 0.5).toLong()
}

// 生成区间随机双精度数
/**
 * 生成 [min, max) 区间内的随机双精度数（对齐参考实现 N(min,max)）
 *
 * @param min 下限
 * @param max 上限
 * @return 随机数
 */
internal fun Random.range(min: Double, max: Double): Double = min + nextDouble() * (max - min)

// 生成闭区间随机整数
/**
 * 生成 [min, max] 闭区间内的随机整数（对齐参考实现 Yt(min,max)）
 *
 * @param min 下限
 * @param max 上限（含）
 * @return 随机整数
 */
internal fun Random.rangeInt(min: Int, max: Int): Int = min + nextInt(max - min + 1)

// 生成指数分布间隔
/**
 * 生成均值为 1/rate 的指数分布间隔（泊松事件，对齐参考实现 Js(rate)）
 *
 * @param rate 事件速率（次/秒）
 * @return 间隔秒数
 */
internal fun Random.expInterval(rate: Double): Double = -ln(1.0 - nextDouble()) / rate

// 从数组中随机取一个元素
/**
 * 从数组中等概率随机取一个元素（对齐参考实现 xe(list)）
 *
 * @param values 候选数组
 * @return 随机元素
 */
internal fun Random.pick(values: DoubleArray): Double = values[nextInt(values.size)]

// 计算立体声声像矩阵系数
/**
 * 计算 Web Audio StereoPannerNode 的立体声 2×2 矩阵系数
 *
 * 返回数组顺序为 [a, b, c, d]：outL = a*L + b*R，outR = c*L + d*R。
 *
 * @param pan 声像（-1~1）
 * @return 4 个矩阵系数
 */
internal fun stereoPanCoeffs(pan: Double): FloatArray {
    val p = pan.coerceIn(-1.0, 1.0)
    return if (p <= 0.0) {
        val x = p + 1.0
        val b = cos(x * PI / 2.0).toFloat()
        val d = sin(x * PI / 2.0).toFloat()
        floatArrayOf(1f, b, 0f, d)
    } else {
        val y = 1.0 - p
        val a = sin(y * PI / 2.0).toFloat()
        val c = cos(y * PI / 2.0).toFloat()
        floatArrayOf(a, 0f, c, 1f)
    }
}

// 计算单声道等功率声像增益
/**
 * 计算单声道源的等功率声像左右增益
 *
 * @param pan 声像（-1~1）
 * @return 数组 [左增益, 右增益]
 */
internal fun monoPanGains(pan: Double): FloatArray {
    val angle = (pan.coerceIn(-1.0, 1.0) + 1.0) * PI / 4.0
    return floatArrayOf(cos(angle).toFloat(), sin(angle).toFloat())
}

/**
 * 6 秒立体声噪声循环库（白 / 粉 / 棕）。
 *
 * 与参考站 Web Audio 实现完全一致的生成配方：每个声道独立生成 6 秒噪声，
 * 经去线性漂移、去直流与峰值归一化到 0.9。三种噪声在播放时按随机起点循环，
 * 为各声音的连续底层提供无限不重复的噪声源。
 */
class NoiseBank(sampleRate: Int) {

    /** 单个声道的采样长度（6 秒）。 */
    val length: Int = sampleRate * 6

    /** 白噪声左声道。 */
    val whiteL: FloatArray

    /** 白噪声右声道。 */
    val whiteR: FloatArray

    /** 粉噪声左声道。 */
    val pinkL: FloatArray

    /** 粉噪声右声道。 */
    val pinkR: FloatArray

    /** 棕噪声左声道。 */
    val brownL: FloatArray

    /** 棕噪声右声道。 */
    val brownR: FloatArray

    init {
        val rng = Random(20261226L)
        whiteL = buildNoise(rng, length, NOISE_WHITE)
        whiteR = buildNoise(rng, length, NOISE_WHITE)
        pinkL = buildNoise(rng, length, NOISE_PINK)
        pinkR = buildNoise(rng, length, NOISE_PINK)
        brownL = buildNoise(rng, length, NOISE_BROWN)
        brownR = buildNoise(rng, length, NOISE_BROWN)
    }

    // 构建单个声道的噪声数据
    /**
     * 按类型生成单声道噪声并完成去趋势、去直流、峰值归一化
     *
     * @param rng 随机数发生器
     * @param length 采样长度
     * @param kind 噪声类型（NOISE_WHITE / NOISE_PINK / NOISE_BROWN）
     * @return 归一化后的浮点采样
     */
    private fun buildNoise(rng: Random, length: Int, kind: Int): FloatArray {
        val data = FloatArray(length)
        when (kind) {
            NOISE_WHITE -> {
                for (i in 0 until length) {
                    data[i] = (rng.nextDouble() * 2.0 - 1.0).toFloat()
                }
            }

            NOISE_PINK -> {
                var o = 0.0
                var d = 0.0
                var l = 0.0
                var f = 0.0
                var u = 0.0
                var m = 0.0
                var y = 0.0
                for (i in 0 until length) {
                    val a = rng.nextDouble() * 2.0 - 1.0
                    o = 0.99886 * o + a * 0.0555179
                    d = 0.99332 * d + a * 0.0750759
                    l = 0.969 * l + a * 0.153852
                    f = 0.8665 * f + a * 0.3104856
                    u = 0.55 * u + a * 0.5329522
                    m = -0.7616 * m - a * 0.016898
                    data[i] = (o + d + l + f + u + m + y + a * 0.5362).toFloat()
                    y = a * 0.115926
                }
            }

            else -> {
                var x = 0.0
                for (i in 0 until length) {
                    val a = rng.nextDouble() * 2.0 - 1.0
                    x = (x + 0.02 * a) / 1.02
                    data[i] = x.toFloat()
                }
            }
        }
        finalizeNoise(data)
        return data
    }

    // 去趋势去直流并峰值归一化
    /**
     * 去线性漂移、去直流并将峰值归一化到 0.9
     *
     * @param data 单声道噪声数据（原地修改）
     */
    private fun finalizeNoise(data: FloatArray) {
        val n = data.size
        if (n <= 1) return
        val slope = (data[n - 1] - data[0]) / (n - 1).toDouble()
        var sum = 0.0
        for (i in 0 until n) {
            val v = data[i] - slope * i
            data[i] = v.toFloat()
            sum += v
        }
        val mean = (sum / n).toFloat()
        var peak = 0f
        for (i in 0 until n) {
            val v = data[i] - mean
            data[i] = v
            val a = abs(v)
            if (a > peak) peak = a
        }
        if (peak <= 0f) return
        val scale = 0.9f / peak
        for (i in 0 until n) {
            data[i] *= scale
        }
    }
}

/**
 * 立体声双二阶滤波器（模拟 Web Audio BiquadFilterNode）。
 *
 * 支持低通 / 高通 / 带通：低通与高通按 Web Audio 规范把 Q 解释为 dB（alpha = sin/(2*10^(Q/20))），
 * 带通使用线性 Q 与 0dB 峰值增益；左右声道独立状态，可随时重算系数实现参数自动化。
 */
class BiquadFilter(private val sampleRate: Int) {

    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var x1L = 0f
    private var x2L = 0f
    private var y1L = 0f
    private var y2L = 0f
    private var x1R = 0f
    private var x2R = 0f
    private var y1R = 0f
    private var y2R = 0f

    // 设置滤波器类型与参数
    /**
     * 按滤波器类型与频率/Q 重新计算双二阶系数（状态保留）
     *
     * @param type 滤波器类型（FILTER_LOWPASS / FILTER_HIGHPASS / FILTER_BANDPASS）
     * @param freq 截止或中心频率（Hz）
     * @param q 品质因数（低通/高通按 dB 解释，带通为线性 Q）
     */
    fun set(type: Int, freq: Double, q: Double) {
        val fc = freq.coerceIn(10.0, sampleRate * 0.49)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW = cos(w0)
        val sinW = sin(w0)
        when (type) {
            FILTER_LOWPASS -> {
                val alpha = sinW / (2.0 * 10.0.pow(q / 20.0))
                val a0 = 1.0 + alpha
                b0 = ((1.0 - cosW) / 2.0 / a0).toFloat()
                b1 = ((1.0 - cosW) / a0).toFloat()
                b2 = b0
                a1 = (-2.0 * cosW / a0).toFloat()
                a2 = ((1.0 - alpha) / a0).toFloat()
            }

            FILTER_HIGHPASS -> {
                val alpha = sinW / (2.0 * 10.0.pow(q / 20.0))
                val a0 = 1.0 + alpha
                b0 = ((1.0 + cosW) / 2.0 / a0).toFloat()
                b1 = (-(1.0 + cosW) / a0).toFloat()
                b2 = b0
                a1 = (-2.0 * cosW / a0).toFloat()
                a2 = ((1.0 - alpha) / a0).toFloat()
            }

            else -> {
                val safeQ = q.coerceAtLeast(0.01)
                val alpha = sinW / (2.0 * safeQ)
                val a0 = 1.0 + alpha
                b0 = (alpha / a0).toFloat()
                b1 = 0f
                b2 = (-alpha / a0).toFloat()
                a1 = (-2.0 * cosW / a0).toFloat()
                a2 = ((1.0 - alpha) / a0).toFloat()
            }
        }
    }

    // 处理左声道样本
    /**
     * 处理左声道一个采样
     *
     * @param input 输入采样
     * @return 滤波后的采样
     */
    fun processL(input: Float): Float {
        val y = b0 * input + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L
        x1L = input
        y2L = y1L
        y1L = y
        return y
    }

    // 处理右声道样本
    /**
     * 处理右声道一个采样
     *
     * @param input 输入采样
     * @return 滤波后的采样
     */
    fun processR(input: Float): Float {
        val y = b0 * input + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R
        x1R = input
        y2R = y1R
        y1R = y
        return y
    }
}

/**
 * 分段自动化参数曲线（模拟 Web Audio AudioParam 的 setValueAtTime / linearRamp / exponentialRamp）。
 *
 * 断点按时间递增追加；查询时间单调递增时可通过游标 O(1) 均摊定位。
 * 段类型由后一个断点决定：SET 表示保持前值到断点时刻跳变，LINEAR 线性插值，EXP 指数插值。
 */
class ParamCurve(private val initial: Double) {

    private var times = DoubleArray(16)
    private var values = DoubleArray(16)
    private var kinds = IntArray(16)
    private var count = 0
    private var cursor = 0

    // 立即设值
    /**
     * 在指定时刻立即把参数设为新值（对应 setValueAtTime）
     *
     * @param time 时刻（秒）
     * @param value 新值
     */
    fun setAt(time: Double, value: Double) = append(time, value, KIND_SET)

    // 线性渐变
    /**
     * 线性渐变到指定时刻的新值（对应 linearRampToValueAtTime）
     *
     * @param time 到达时刻（秒）
     * @param value 目标值
     */
    fun linearTo(time: Double, value: Double) = append(time, value, KIND_LINEAR)

    // 指数渐变
    /**
     * 指数渐变到指定时刻的新值（对应 exponentialRampToValueAtTime）
     *
     * @param time 到达时刻（秒）
     * @param value 目标值（需与当前值同号非零）
     */
    fun expTo(time: Double, value: Double) = append(time, value, KIND_EXP)

    // 追加断点
    /**
     * 追加一个断点（时间不递增时覆盖最后一个断点）
     *
     * @param time 时刻（秒）
     * @param value 数值
     * @param kind 段插值类型
     */
    private fun append(time: Double, value: Double, kind: Int) {
        if (count > 0 && time <= times[count - 1]) {
            times[count - 1] = time
            values[count - 1] = value
            kinds[count - 1] = kind
            return
        }
        if (count >= times.size) {
            val newSize = times.size * 2
            times = times.copyOf(newSize)
            values = values.copyOf(newSize)
            kinds = kinds.copyOf(newSize)
        }
        times[count] = time
        values[count] = value
        kinds[count] = kind
        count += 1
    }

    // 查询指定时刻的参数值
    /**
     * 查询指定时刻的曲线值（按段插值）
     *
     * @param time 时刻（秒）
     * @return 参数值
     */
    fun valueAt(time: Double): Double {
        if (count == 0) return initial
        if (time < times[0]) return initial
        while (cursor + 1 < count && times[cursor + 1] <= time) cursor += 1
        if (cursor + 1 >= count) return values[count - 1]
        val t0 = times[cursor]
        val t1 = times[cursor + 1]
        val v0 = values[cursor]
        val v1 = values[cursor + 1]
        if (t1 <= t0) return v1
        val frac = (time - t0) / (t1 - t0)
        return when (kinds[cursor + 1]) {
            KIND_SET -> v0
            KIND_EXP -> if (v0 > 0.0 && v1 > 0.0) v0 * (v1 / v0).pow(frac) else v0 + (v1 - v0) * frac
            else -> v0 + (v1 - v0) * frac
        }
    }

    companion object {
        private const val KIND_SET = 0
        private const val KIND_LINEAR = 1
        private const val KIND_EXP = 2
    }
}

/**
 * 随机步进参数游走器（对齐参考实现 RandomWalker）。
 *
 * 每隔 [stepMin, stepMax] 秒随机跳到 [min, max] 内的新值，并以线性或指数方式
 * 从前一断点渐变到新值；用于让风声滤波、海浪、火焰等参数持续缓慢漂移不重复。
 */
class RandomWalker(
    private val rng: Random,
    initial: Double,
    private val min: Double,
    private val max: Double,
    private val stepMin: Double,
    private val stepMax: Double,
    private val exp: Boolean,
) {
    private val curve = ParamCurve(initial)
    private var lastValue = initial
    private var lastTime = Double.NaN

    // 向前生成步进断点
    /**
     * 生成覆盖到指定结束时刻的随机步进断点
     *
     * @param start 起始时刻（秒）
     * @param end 结束时刻（秒）
     */
    fun schedule(start: Double, end: Double) {
        if (lastTime.isNaN() || lastTime < start) {
            lastTime = start
            curve.setAt(start, lastValue)
        }
        while (lastTime < end) {
            lastTime += rng.range(stepMin, stepMax)
            lastValue = if (exp) {
                exp(rng.range(ln(min), ln(max)))
            } else {
                rng.range(min, max)
            }
            if (exp) curve.expTo(lastTime, lastValue) else curve.linearTo(lastTime, lastValue)
        }
    }

    // 查询时刻参数值
    /**
     * 查询指定时刻的游走参数值
     *
     * @param time 时刻（秒）
     * @return 参数值
     */
    fun valueAt(time: Double): Double = curve.valueAt(time)
}

/**
 * 泊松事件调度器（对齐参考实现 EventScheduler）。
 *
 * 首次调用在 start + firstDelay 安排第一个事件；后续每次触发回调返回下次间隔。
 */
class EventScheduler(
    private val firstDelay: () -> Double,
) {
    private var next = -1.0

    // 调度窗口内事件
    /**
     * 触发 [start, end) 时间窗口内所有到期事件
     *
     * @param start 窗口起始时刻（秒）
     * @param end 窗口结束时刻（秒）
     * @param body 事件回调，参数为触发时刻，返回距下次事件的间隔（秒）
     */
    fun each(start: Double, end: Double, body: (Double) -> Double) {
        if (next < start) next = start + firstDelay()
        while (next < end) {
            val at = next
            val delay = body(at)
            next += delay
        }
    }
}

/** 合成事件基类：按绝对帧范围向轨道缓冲区叠加声音。 */
abstract class SynthEvent(
    /** 起始帧号。 */
    val startFrame: Long,
    /** 结束帧号（不含）。 */
    val endFrame: Long,
) {
    // 渲染当前块内的重叠部分
    /**
     * 渲染事件与当前混音块重叠的采样到输出缓冲区
     *
     * @param blockStart 当前块起始帧号
     * @param blockEnd 当前块结束帧号
     * @param outL 轨道左声道缓冲
     * @param outR 轨道右声道缓冲
     */
    abstract fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray)
}

/**
 * 噪声爆发事件（对应参考实现 ct）。
 *
 * 从 6 秒白噪声库随机位置截取噪声，经双二阶滤波后施加
 * 「1.5ms 线性起音 + 指数衰减（时间常数 decay）」包络，并可选立体声声像。
 */
class NoiseBurstEvent(
    private val bank: NoiseBank,
    private val sampleRate: Int,
    startTime: Double,
    private val peak: Float,
    private val decay: Double,
    filterType: Int,
    filterFreq: Double,
    filterQ: Double,
    pan: Double?,
    rng: Random,
) : SynthEvent(
    secToFrame(startTime, sampleRate),
    secToFrame(startTime + decay * 7.0 + 0.01, sampleRate),
) {

    private val attackSamples = (0.0015 * sampleRate).toInt().coerceAtLeast(1)
    private val decayFactor: Float = exp(-1.0 / (decay * sampleRate)).toFloat()
    private val filter = BiquadFilter(sampleRate).apply { set(filterType, filterFreq, filterQ) }
    private val panCoeffs: FloatArray? = pan?.let { stereoPanCoeffs(it) }
    private val offset: Int = if (bank.length > sampleRate) rng.nextInt(bank.length - sampleRate) else 0
    private val whiteL = bank.whiteL
    private val whiteR = bank.whiteR
    private val whiteLen = bank.length
    private var active = false
    private var env = 0f

    // 渲染噪声爆发事件
    override fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray) {
        val from = max(startFrame, blockStart)
        val to = min(endFrame, blockEnd)
        if (from >= to) return
        var outIndex = (from - blockStart).toInt()
        var elapsed = (from - startFrame).toInt()
        var index = offset + elapsed
        var localEnv = env
        var started = active
        for (frame in from until to) {
            if (!started) {
                started = true
                if (elapsed < attackSamples) {
                    localEnv = peak * elapsed.toFloat() / attackSamples
                }
            } else if (elapsed < attackSamples) {
                localEnv = peak * elapsed.toFloat() / attackSamples
            } else if (elapsed == attackSamples) {
                localEnv = peak
            } else {
                localEnv *= decayFactor
            }
            val rawL = if (index < whiteLen) whiteL[index] else 0f
            val rawR = if (index < whiteLen) whiteR[index] else 0f
            val fL = filter.processL(rawL) * localEnv
            val fR = filter.processR(rawR) * localEnv
            val coeffs = panCoeffs
            if (coeffs != null) {
                outL[outIndex] += fL * coeffs[0] + fR * coeffs[1]
                outR[outIndex] += fL * coeffs[2] + fR * coeffs[3]
            } else {
                outL[outIndex] += fL
                outR[outIndex] += fR
            }
            outIndex += 1
            elapsed += 1
            index += 1
        }
        active = started
        env = localEnv
    }
}

/**
 * 正弦音事件（对应参考实现 Wt）。
 *
 * 起音 [attackSec] 内线性升到 [peak]，随后按时间常数 [decayParam]/4.5 指数衰减，
 * 持续到 `start + decayParam*1.4 + 0.1` 秒（与参考 OscillatorNode 停止时刻一致）。
 */
class ToneEvent(
    private val sampleRate: Int,
    startTime: Double,
    private val freq: Double,
    private val peak: Float,
    decayParam: Double,
    attackSec: Double,
    pan: Double?,
) : SynthEvent(
    secToFrame(startTime, sampleRate),
    secToFrame(startTime + decayParam * 1.4 + 0.1, sampleRate),
) {

    private val attackSamples = (attackSec * sampleRate).toInt().coerceAtLeast(1)
    private val tauSamples = (decayParam / 4.5) * sampleRate
    private val decayFactor: Float = exp(-1.0 / tauSamples.coerceAtLeast(1.0)).toFloat()
    private val phaseStep = 2.0 * PI * freq / sampleRate
    private val monoGains: FloatArray? = pan?.let { monoPanGains(it) }
    private var phase = 0.0
    private var env = 0f
    private var started = false

    // 渲染正弦音事件
    override fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray) {
        val from = max(startFrame, blockStart)
        val to = min(endFrame, blockEnd)
        if (from >= to) return
        var outIndex = (from - blockStart).toInt()
        var elapsed = (from - startFrame).toInt()
        var localEnv = env
        var localPhase = phase
        var localStarted = started
        for (frame in from until to) {
            if (!localStarted) {
                localStarted = true
                localEnv = 0f
            }
            if (elapsed < attackSamples) {
                localEnv = peak * elapsed.toFloat() / attackSamples
            } else if (elapsed == attackSamples) {
                localEnv = peak
            } else {
                localEnv *= decayFactor
            }
            val sample = sin(localPhase).toFloat() * localEnv
            localPhase += phaseStep
            if (localPhase > 2.0 * PI) localPhase -= 2.0 * PI
            val gains = monoGains
            if (gains != null) {
                outL[outIndex] += sample * gains[0]
                outR[outIndex] += sample * gains[1]
            } else {
                outL[outIndex] += sample
                outR[outIndex] += sample
            }
            outIndex += 1
            elapsed += 1
        }
        phase = localPhase
        env = localEnv
        started = localStarted
    }
}

/**
 * 短脉冲正弦音事件（虫鸣脉冲）。
 *
 * 包络为 4ms 线性上升 + 15ms 线性下降（总 19ms），单声道经等功率声像，
 * 与参考中虫鸣振荡器 19ms 幅度包络一致。
 */
class PulseToneEvent(
    private val sampleRate: Int,
    startTime: Double,
    private val freq: Double,
    private val peak: Float,
    pan: Double,
) : SynthEvent(
    secToFrame(startTime, sampleRate),
    secToFrame(startTime + 0.019 + 0.002, sampleRate),
) {

    private val attackSamples = (0.004 * sampleRate).toInt().coerceAtLeast(1)
    private val sustainSamples = (0.019 * sampleRate).toInt().coerceAtLeast(attackSamples + 1)
    private val phaseStep = 2.0 * PI * freq / sampleRate
    private val gains = monoPanGains(pan)
    private var phase = 0.0

    // 渲染短脉冲正弦音事件
    override fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray) {
        val from = max(startFrame, blockStart)
        val to = min(endFrame, blockEnd)
        if (from >= to) return
        var outIndex = (from - blockStart).toInt()
        var elapsed = (from - startFrame).toInt()
        var localPhase = phase
        for (frame in from until to) {
            val env = if (elapsed < attackSamples) {
                peak * elapsed.toFloat() / attackSamples
            } else if (elapsed < sustainSamples) {
                peak * (1f - (elapsed - attackSamples).toFloat() / (sustainSamples - attackSamples))
            } else {
                0f
            }
            val sample = sin(localPhase).toFloat() * env
            localPhase += phaseStep
            if (localPhase > 2.0 * PI) localPhase -= 2.0 * PI
            outL[outIndex] += sample * gains[0]
            outR[outIndex] += sample * gains[1]
            outIndex += 1
            elapsed += 1
        }
        phase = localPhase
    }
}

/**
 * 曲线正弦音事件（鸟鸣滑音 / 啁啾 / 颤音）。
 *
 * 与参考实现一致：频率曲线取 48 个采样点（`max(80, freqFunc(x/47))`），
 * 在持续时间内线性插值；音量包络为 0 → 峰值（min(12ms, 时长/4)）→ 0.7 峰值（75%）→ 0（结束）。
 */
class CurveToneEvent(
    private val sampleRate: Int,
    startTime: Double,
    private val peak: Float,
    pan: Double,
    private val durationSec: Double,
    freqFunc: (Double) -> Double,
) : SynthEvent(
    secToFrame(startTime, sampleRate),
    secToFrame(startTime + durationSec + 0.02, sampleRate),
) {

    private val durationSamples = (durationSec * sampleRate).toInt().coerceAtLeast(1)
    private val attackSamples = min((0.012 * sampleRate).toInt(), durationSamples / 4).coerceAtLeast(1)
    private val turnSamples = (durationSamples * 0.75).toInt().coerceAtLeast(attackSamples + 1)
    private val gains = monoPanGains(pan)
    private val curve = FloatArray(CURVE_POINTS) { index ->
        max(80.0, freqFunc(index / (CURVE_POINTS - 1).toDouble())).toFloat()
    }
    private var phase = 0.0

    // 渲染曲线正弦音事件
    override fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray) {
        val from = max(startFrame, blockStart)
        val to = min(endFrame, blockEnd)
        if (from >= to) return
        var outIndex = (from - blockStart).toInt()
        var elapsed = (from - startFrame).toInt()
        var localPhase = phase
        for (frame in from until to) {
            val env = when {
                elapsed < attackSamples -> peak * elapsed.toFloat() / attackSamples
                elapsed < turnSamples -> {
                    val frac = (elapsed - attackSamples).toFloat() / (turnSamples - attackSamples)
                    peak * (1f - 0.3f * frac)
                }

                elapsed < durationSamples -> {
                    val frac = (elapsed - turnSamples).toFloat() / (durationSamples - turnSamples).coerceAtLeast(1)
                    peak * 0.7f * (1f - frac)
                }

                else -> 0f
            }
            val curvePos = elapsed.toDouble() / durationSamples * (CURVE_POINTS - 1)
            val index = curvePos.toInt().coerceIn(0, CURVE_POINTS - 2)
            val frac = (curvePos - index).toFloat()
            val freq = curve[index] + (curve[index + 1] - curve[index]) * frac
            val sample = sin(localPhase).toFloat() * env
            localPhase += 2.0 * PI * freq / sampleRate
            if (localPhase > 2.0 * PI) localPhase -= 2.0 * PI
            outL[outIndex] += sample * gains[0]
            outR[outIndex] += sample * gains[1]
            outIndex += 1
            elapsed += 1
        }
        phase = localPhase
    }

    companion object {
        private const val CURVE_POINTS = 48
    }
}

/**
 * 雷声低鸣事件（对应参考实现雷声的棕噪声滚雷）。
 *
 * 从棕噪声库随机位置读取 [durSec] 秒噪声，低通截止从 [freqStart] 指数下扫到 70Hz，
 * 音量从 1e-4 指数升到 [peak]（耗时 [attackSec]）再指数降回 1e-4；带立体声声像。
 */
class ThunderRollEvent(
    private val bank: NoiseBank,
    private val sampleRate: Int,
    startTime: Double,
    private val freqStart: Double,
    private val peak: Double,
    private val durSec: Double,
    attackSec: Double,
    pan: Double,
    rng: Random,
) : SynthEvent(
    secToFrame(startTime, sampleRate),
    secToFrame(startTime + durSec + 0.05, sampleRate),
) {

    private val totalSamples = (durSec * sampleRate).toInt().coerceAtLeast(16)
    private val attackSamples = (attackSec * sampleRate).toInt().coerceIn(1, totalSamples - 1)
    private val filter = BiquadFilter(sampleRate)
    private val panCoeffs = stereoPanCoeffs(pan)
    private val offset: Int = run {
        val margin = (0.1 * sampleRate).toInt()
        val maxOffset = bank.length - totalSamples - margin
        if (maxOffset > 0) rng.nextInt(maxOffset) else 0
    }
    private val logFreqRatio = ln(70.0 / freqStart)
    private val decaySamples = totalSamples - attackSamples
    private val brownL = bank.brownL
    private val brownR = bank.brownR
    private val brownLen = bank.length
    private var lastFilterSweep = -1
    private var active = false
    private var env = 1e-4

    // 渲染滚雷事件
    override fun render(blockStart: Long, blockEnd: Long, outL: FloatArray, outR: FloatArray) {
        val from = max(startFrame, blockStart)
        val to = min(endFrame, blockEnd)
        if (from >= to) return
        var outIndex = (from - blockStart).toInt()
        var elapsed = (from - startFrame).toInt()
        var localEnv = env
        var started = active
        if (!started) {
            started = true
            localEnv = if (elapsed <= 0) {
                1e-4
            } else if (elapsed < attackSamples) {
                1e-4 * (peak / 1e-4).pow(elapsed.toDouble() / attackSamples)
            } else {
                val t = (elapsed - attackSamples).toDouble() / decaySamples
                peak * (1e-4 / peak).pow(t)
            }
        }
        val attackGrowth = (peak / 1e-4).pow(1.0 / attackSamples).toFloat()
        val decayShrink = (1e-4 / peak).pow(1.0 / decaySamples).toFloat()
        for (frame in from until to) {
            if (elapsed > 0) {
                if (elapsed <= attackSamples) {
                    localEnv *= attackGrowth
                } else {
                    localEnv *= decayShrink
                }
            }
            if (elapsed == 0 || elapsed - lastFilterSweep >= 128) {
                lastFilterSweep = elapsed
                val sec = elapsedToSec(elapsed)
                val freq = freqStart * exp(logFreqRatio * min(1.0, sec / durSec))
                filter.set(FILTER_LOWPASS, freq, 0.9)
            }
            val srcIndex = offset + elapsed
            val rawL = if (srcIndex < brownLen) brownL[srcIndex] else 0f
            val rawR = if (srcIndex < brownLen) brownR[srcIndex] else 0f
            val xL = filter.processL(rawL) * localEnv.toFloat()
            val xR = filter.processR(rawR) * localEnv.toFloat()
            outL[outIndex] += xL * panCoeffs[0] + xR * panCoeffs[1]
            outR[outIndex] += xL * panCoeffs[2] + xR * panCoeffs[3]
            outIndex += 1
            elapsed += 1
        }
        active = started
        env = localEnv
    }

    // 将帧偏移换算为秒
    /**
     * 将相对事件起点的采样帧数换算为秒
     *
     * @param frames 帧数
     * @return 秒数
     */
    private fun elapsedToSec(frames: Int): Double = frames.toDouble() / sampleRate
}

/**
 * 单路实时合成器基类。
 *
 * 子类负责连续噪声/振荡层与事件调度：每个混音块前执行 [schedule] 生成到
 * `块结束 + 前瞻` 为止的参数断点与待发事件，[render] 把本块立体声信号叠加到轨道缓冲区。
 */
abstract class BaseSynth(protected val env: SynthEnv) {

    /** 采样率。 */
    protected val sr: Int = env.sampleRate

    /** 采样率（双精度，便于时间换算）。 */
    protected val srD: Double = sr.toDouble()

    /** 本轨道独立随机数发生器。 */
    protected val rng: Random = env.rng

    /** 本轨道待渲染事件列表（含未来事件）。 */
    protected val events = ArrayList<SynthEvent>(32)

    // 调度参数与事件
    /**
     * 生成覆盖到指定时刻的参数断点与事件
     *
     * @param startTime 起始时刻（秒）
     * @param endTime 结束时刻（秒，已含前瞻）
     */
    abstract fun schedule(startTime: Double, endTime: Double)

    // 渲染一个混音块
    /**
     * 把本块立体声信号叠加到轨道输出缓冲区
     *
     * @param blockStartFrame 当前块起始帧号
     * @param frames 本块帧数
     * @param outL 轨道左声道缓冲
     * @param outR 轨道右声道缓冲
     */
    abstract fun render(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray)

    // 渲染事件列表
    /**
     * 渲染事件列表中与当前块重叠的事件并清理已结束事件
     *
     * @param blockStartFrame 当前块起始帧号
     * @param frames 本块帧数
     * @param outL 轨道左声道缓冲
     * @param outR 轨道右声道缓冲
     */
    protected fun renderEvents(blockStartFrame: Long, frames: Int, outL: FloatArray, outR: FloatArray) {
        val blockEnd = blockStartFrame + frames
        var index = 0
        while (index < events.size) {
            val event = events[index]
            if (event.endFrame <= blockStartFrame) {
                events.removeAt(index)
                continue
            }
            if (event.startFrame < blockEnd) {
                event.render(blockStartFrame, blockEnd, outL, outR)
            }
            if (event.endFrame <= blockEnd) {
                events.removeAt(index)
            } else {
                index += 1
            }
        }
    }

    // 创建带默认参数的双二阶滤波器
    /**
     * 创建已设置好类型/频率/Q 的双二阶滤波器
     *
     * @param type 滤波器类型
     * @param freq 频率（Hz）
     * @param q 品质因数
     * @return 滤波器实例
     */
    protected fun createFilter(type: Int, freq: Double, q: Double = 0.707): BiquadFilter {
        return BiquadFilter(sr).apply { set(type, freq, q) }
    }

    /** 释放资源（当前实现无外部资源，保留供扩展）。 */
    open fun stop() {}
}

/** 溪流采样共享引用（多轨共用同一份采样，加载完成后对全部合成器可见）。 */
class StreamSampleRef {
    /** 溪流 PCM 采样；未加载完成时为 null。 */
    @Volatile
    var sample: StreamSample? = null
}

/** 合成环境：采样率、共享噪声库、轨道随机数、共享溪流采样引用。 */
class SynthEnv(
    /** 采样率。 */
    val sampleRate: Int,
    /** 共享 6 秒噪声循环库。 */
    val noise: NoiseBank,
    /** 本轨道随机数发生器。 */
    val rng: Random,
    /** 溪流采样共享引用。 */
    val streamRef: StreamSampleRef,
)

/** 溪流采样数据（立体声 48kHz 16-bit PCM，含首尾循环区间）。 */
class StreamSample(
    /** 左声道采样（16-bit）。 */
    val left: ShortArray,
    /** 右声道采样（16-bit）。 */
    val right: ShortArray,
    /** 有效帧数。 */
    val length: Int,
    /** 循环起点帧（去掉开头极小静音）。 */
    val loopStart: Int,
    /** 循环终点帧。 */
    val loopEnd: Int,
    /** 采样率。 */
    val sampleRate: Int,
)

/**
 * 立体声混响器（近似参考站 3.2 秒暗尾卷积混响）。
 *
 * 采用 4 路并联阻尼梳状滤波器 + 2 级串联全通扩散器：左/右声道使用不同延迟
 * 获得自然声场宽度，反馈回路一阶低通模拟原脉冲响应高频随尾音衰减的特性，
 * 衰减时间按 RT60 ≈ 2.6 秒设定；仅对湿声总线整体处理，开销与原实现共享卷积一致。
 */
class StereoReverb(private val sampleRate: Int) {

    private val combBuffers: Array<FloatArray>
    private val combPositions = IntArray(8)
    private val combLowpass = FloatArray(8)
    private val combFeedback = FloatArray(8)
    private val allpassBuffers: Array<FloatArray>
    private val allpassPositions = IntArray(4)

    init {
        val leftDelaysMs = doubleArrayOf(29.7, 37.1, 41.1, 43.7)
        val rightDelaysMs = doubleArrayOf(31.1, 35.3, 40.7, 45.9)
        val rt60 = 2.6
        combBuffers = Array(8) { index ->
            val ms = if (index < 4) leftDelaysMs[index] else rightDelaysMs[index - 4]
            val delaySec = ms / 1000.0
            val size = max(2, (delaySec * sampleRate).toInt())
            combFeedback[index] = 10.0.pow(-3.0 * delaySec / rt60).toFloat()
            FloatArray(size)
        }
        allpassBuffers = Array(4) { index ->
            val ms = when (index) {
                0 -> 5.0
                1 -> 1.7
                2 -> 5.3
                else -> 1.9
            }
            FloatArray(max(2, ((ms / 1000.0) * sampleRate).toInt()))
        }
    }

    // 处理一个混音块的湿声总线
    /**
     * 对湿声总线输入块做混响处理并输出混响块
     *
     * @param inL 湿声总线左声道输入
     * @param inR 湿声总线右声道输入
     * @param outL 混响输出左声道
     * @param outR 混响输出右声道
     * @param frames 帧数
     */
    fun process(inL: FloatArray, inR: FloatArray, outL: FloatArray, outR: FloatArray, frames: Int) {
        for (i in 0 until frames) {
            val xl = inL[i]
            val xr = inR[i]
            var sumL = 0f
            var sumR = 0f
            for (c in 0 until 8) {
                val buf = combBuffers[c]
                val pos = combPositions[c]
                val read = buf[pos]
                val lp = combLowpass[c] + 0.45f * (read - combLowpass[c])
                combLowpass[c] = lp
                val input = if (c < 4) xl else xr
                buf[pos] = input + lp * combFeedback[c]
                var nextPos = pos + 1
                if (nextPos >= buf.size) nextPos = 0
                combPositions[c] = nextPos
                if (c < 4) sumL += read else sumR += read
            }
            var yL = sumL * 0.25f
            var yR = sumR * 0.25f
            yL = allpassProcess(0, yL)
            yL = allpassProcess(1, yL)
            yR = allpassProcess(2, yR)
            yR = allpassProcess(3, yR)
            outL[i] = yL
            outR[i] = yR
        }
    }

    // 单级全通处理
    /**
     * 执行一级 Schroeder 全通滤波
     *
     * @param index 全通缓冲索引
     * @param input 输入样本
     * @return 输出样本
     */
    private fun allpassProcess(index: Int, input: Float): Float {
        val buf = allpassBuffers[index]
        val pos = allpassPositions[index]
        val delayed = buf[pos]
        val g = 0.7f
        val output = -g * input + delayed
        buf[pos] = input + g * output
        var nextPos = pos + 1
        if (nextPos >= buf.size) nextPos = 0
        allpassPositions[index] = nextPos
        return output
    }
}

/**
 * 主输出压缩器（逼近 Web Audio DynamicsCompressorNode 默认参数）。
 *
 * 阈值 -9 dB、软拐点 12 dB、压缩比 10:1、起音 3ms、释放 300ms；
 * 每 16 帧计算一次峰值并做软拐点增益计算，块内线性插值应用增益。
 */
class MasterCompressor(private val sampleRate: Int) {

    private val thresholdDb = -9.0
    private val kneeDb = 12.0
    private val ratio = 10.0
    private val chunkSize = 16
    private val chunkSec = chunkSize.toDouble() / sampleRate
    private val attackCoef = exp(-chunkSec / 0.003)
    private val releaseCoef = exp(-chunkSec / 0.3)
    private var currentGain = 1.0

    // 重置压缩器状态
    /**
     * 重置压缩器增益状态（释放音频资源后再次启动时调用）
     */
    fun reset() {
        currentGain = 1.0
    }

    // 处理一个混音块
    /**
     * 对立体声混音缓冲原地执行压缩
     *
     * @param bufL 左声道缓冲
     * @param bufR 右声道缓冲
     * @param frames 帧数
     */
    fun process(bufL: FloatArray, bufR: FloatArray, frames: Int) {
        var offset = 0
        while (offset < frames) {
            val count = min(chunkSize, frames - offset)
            var peak = 0f
            for (i in offset until offset + count) {
                val a = abs(bufL[i])
                val b = abs(bufR[i])
                if (a > peak) peak = a
                if (b > peak) peak = b
            }
            val target = computeGain(peak.toDouble())
            val smoothed = if (target < currentGain) {
                target + (currentGain - target) * attackCoef
            } else {
                target + (currentGain - target) * releaseCoef
            }
            val startGain = currentGain.toFloat()
            val endGain = smoothed.toFloat()
            val step = (endGain - startGain) / count
            for (i in 0 until count) {
                val g = startGain + step * i
                bufL[offset + i] *= g
                bufR[offset + i] *= g
            }
            currentGain = smoothed
            offset += count
        }
    }

    // 计算目标增益
    /**
     * 按峰值计算压缩后的目标线性增益（软拐点）
     *
     * @param peak 峰值电平（线性）
     * @return 目标增益（0~1）
     */
    private fun computeGain(peak: Double): Double {
        if (peak <= 1e-7) return 1.0
        val levelDb = 20.0 * log10(peak)
        val over = levelDb - thresholdDb
        if (over <= -kneeDb / 2.0) return 1.0
        val reductionDb = if (over < kneeDb / 2.0) {
            val x = over + kneeDb / 2.0
            (x * x) / (2.0 * kneeDb) * (1.0 / ratio - 1.0)
        } else {
            over * (1.0 / ratio - 1.0)
        }
        return 10.0.pow(reductionDb / 20.0)
    }
}
