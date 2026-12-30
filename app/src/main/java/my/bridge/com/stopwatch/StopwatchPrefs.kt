package my.bridge.com.stopwatch

import android.content.Context

import org.json.JSONArray
import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

/**
 * 秒表本地持久化（SharedPreferences + JSON）。
 *
 * 保存运行状态、累计时长、开始时间戳与计次记录；退出页面或进程重建后
 * 重新读取即可按真实时间恢复计时，不占用后台服务、不申请权限。
 */
object StopwatchPrefs {

    /** 日志标签。 */
    private const val TAG = "秒表"

    /** SharedPreferences 文件名。 */
    private const val PREF_NAME = "bridge_stopwatch_store"

    /** 运行状态键。 */
    private const val KEY_RUNNING = "running"

    /** 累计时长键。 */
    private const val KEY_ACCUMULATED_MS = "accumulated_ms"

    /** 开始时间戳键。 */
    private const val KEY_START_AT = "start_at"

    /** 计次记录 JSON 键。 */
    private const val KEY_LAPS = "laps_json"

    /** 计次记录最多保留条数。 */
    const val MAX_LAPS = 500

    // 读取秒表状态
    /**
     * 从本机读取上次保存的秒表状态（运行中会自动按当前时间延续计时）。
     *
     * 读取异常或数据非法时回退为全新归零状态；若系统时间被回调导致开始时间
     * 晚于当前时间，则把开始时间修正为当前时间避免出现负计时。
     *
     * @param context 任意上下文（内部使用 applicationContext）
     * @return 秒表状态
     */
    fun load(context: Context): StopwatchState {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val accumulated = prefs.getLong(KEY_ACCUMULATED_MS, 0L).coerceAtLeast(0L)
        val savedStartAt = prefs.getLong(KEY_START_AT, 0L)
        val savedRunning = prefs.getBoolean(KEY_RUNNING, false)
        val now = System.currentTimeMillis()
        val running = savedRunning && savedStartAt > 0L
        val startAt = when {
            !running -> 0L
            savedStartAt > now -> now
            else -> savedStartAt
        }
        return StopwatchState(
            running = running,
            accumulatedMs = accumulated,
            startAt = startAt,
            laps = loadLaps(prefs.getString(KEY_LAPS, "") ?: ""),
        )
    }

    // 保存秒表状态
    /**
     * 把秒表状态保存到本机（计次记录自动截断到最多 [MAX_LAPS] 条）。
     *
     * @param context 任意上下文
     * @param state 秒表状态
     */
    fun save(context: Context, state: StopwatchState) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        runCatching {
            val array = JSONArray()
            state.laps.take(MAX_LAPS).forEach { lap ->
                array.put(
                    JSONObject()
                        .put("index", lap.index)
                        .put("lap_ms", lap.lapMs)
                        .put("total_ms", lap.totalMs),
                )
            }
            prefs.edit()
                .putBoolean(KEY_RUNNING, state.running)
                .putLong(KEY_ACCUMULATED_MS, state.accumulatedMs.coerceAtLeast(0L))
                .putLong(KEY_START_AT, if (state.running) state.startAt else 0L)
                .putString(KEY_LAPS, array.toString())
                .apply()
        }.onFailure {
            DiagLog.w(TAG, "[存储] 保存秒表状态失败：${it.message}")
        }
    }

    // 解析计次记录
    /**
     * 解析本地保存的计次记录 JSON，过滤非法条目并保持原顺序（最新在前）。
     *
     * @param raw 计次记录 JSON 字符串
     * @return 计次记录列表，解析失败返回空列表
     */
    private fun loadLaps(raw: String): List<StopwatchLap> {
        if (raw.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<StopwatchLap>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val lapMs = item.optLong("lap_ms", -1L)
                val totalMs = item.optLong("total_ms", -1L)
                if (lapMs < 0L || totalMs < 0L) continue
                val savedIndex = item.optInt("index", 0)
                val lapIndex = if (savedIndex > 0) savedIndex else index + 1
                result.add(StopwatchLap(lapIndex, lapMs, totalMs))
                if (result.size >= MAX_LAPS) break
            }
            result
        } catch (e: Exception) {
            DiagLog.w(TAG, "[存储] 读取计次记录失败：${e.message}")
            emptyList()
        }
    }
}
