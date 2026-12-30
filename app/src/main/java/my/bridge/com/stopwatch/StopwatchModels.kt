package my.bridge.com.stopwatch

/**
 * 秒表单次计次记录。
 *
 * @property index 第几次计次（从 1 开始递增）
 * @property lapMs 本圈用时（毫秒）
 * @property totalMs 计次时的总计用时（毫秒）
 */
data class StopwatchLap(
    val index: Int,
    val lapMs: Long,
    val totalMs: Long,
)

/**
 * 秒表运行状态（基于墙钟时间戳计算，退出页面或进程重建后可恢复）。
 *
 * @property running 是否正在计时
 * @property accumulatedMs 之前已累计的毫秒数（暂停时保存）
 * @property startAt 本次开始/继续时的墙钟时间戳（毫秒，仅 running 时有效）
 * @property laps 计次记录列表（最新在前）
 */
data class StopwatchState(
    val running: Boolean = false,
    val accumulatedMs: Long = 0L,
    val startAt: Long = 0L,
    val laps: List<StopwatchLap> = emptyList(),
) {
    // 计算当前已计时毫秒数
    /**
     * 根据当前墙钟时间计算已计时毫秒数。
     *
     * 运行中按「已累计 + 当前时间 - 开始时间」实时计算，暂停时直接返回累计时长；
     * 若系统时间被回调导致差值为负，按 0 处理避免出现负数。
     *
     * @param nowMs 当前墙钟时间（毫秒）
     * @return 已计时毫秒数
     */
    fun elapsedMs(nowMs: Long): Long {
        if (!running) return accumulatedMs.coerceAtLeast(0L)
        val delta = (nowMs - startAt).coerceAtLeast(0L)
        return (accumulatedMs + delta).coerceAtLeast(0L)
    }
}

/**
 * 秒表时间格式化工具（时、分、秒与百分秒）。
 */
object StopwatchFormat {

    // 两位补零
    /**
     * 把整数补零到至少两位。
     *
     * @param value 待格式化整数
     * @return 两位字符串（超过两位原样输出）
     */
    private fun pad2(value: Long): String {
        return if (value < 10L) "0$value" else value.toString()
    }

    // 取百分秒部分
    /**
     * 取毫秒的百分秒部分（0~99）。
     *
     * @param ms 毫秒数
     * @return 两位百分秒字符串
     */
    fun centis(ms: Long): String {
        val whole = ms.coerceAtLeast(0L)
        return pad2((whole / 10L) % 100L)
    }

    // 取小时部分
    /**
     * 取毫秒对应的小时数。
     *
     * @param ms 毫秒数
     * @return 小时数
     */
    fun hour(ms: Long): Long {
        return ms.coerceAtLeast(0L) / 3_600_000L
    }

    // 格式化短时间主读数
    /**
     * 格式化为分:秒（MM:SS），用于不足 1 小时的主读数。
     *
     * @param ms 毫秒数
     * @return 分:秒字符串
     */
    fun shortMain(ms: Long): String {
        val totalSec = ms.coerceAtLeast(0L) / 1000L
        val sec = totalSec % 60L
        val min = (totalSec / 60L) % 60L
        return "${pad2(min)}:${pad2(sec)}"
    }

    // 格式化长时间主读数
    /**
     * 格式化为时:分:秒（HH:MM:SS），用于满 1 小时后的主读数。
     *
     * @param ms 毫秒数
     * @return 时:分:秒字符串
     */
    fun longMain(ms: Long): String {
        val totalSec = ms.coerceAtLeast(0L) / 1000L
        val sec = totalSec % 60L
        val min = (totalSec / 60L) % 60L
        val hour = totalSec / 3600L
        return "${pad2(hour)}:${pad2(min)}:${pad2(sec)}"
    }

    // 格式化完整时间
    /**
     * 格式化为完整时间（HH:MM:SS.cc），用于计次列表与平均用时。
     *
     * @param ms 毫秒数
     * @return 完整时间字符串
     */
    fun full(ms: Long): String {
        return "${longMain(ms)}.${centis(ms)}"
    }
}
