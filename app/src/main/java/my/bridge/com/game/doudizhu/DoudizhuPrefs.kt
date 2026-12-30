package my.bridge.com.game.doudizhu

import android.content.Context
import android.content.SharedPreferences

import com.google.gson.Gson

/**
 * 斗地主本地持久化（SharedPreferences）。
 *
 * 键名与 HTML 原型 localStorage 键保持一致：
 * bridge_ddz_stats_v1 / bridge_ddz_save_v1 / bridge_ddz_difficulty_v1 / bridge_ddz_music_v1。
 */
object DoudizhuPrefs {

    private const val PREF_NAME = "doudizhu_prefs"
    private const val KEY_STATS = "bridge_ddz_stats_v1"
    private const val KEY_SAVE = "bridge_ddz_save_v1"
    private const val KEY_DIFFICULTY = "bridge_ddz_difficulty_v1"
    private const val KEY_MUSIC = "bridge_ddz_music_v1"

    private val gson = Gson()

    // 获取偏好存储实例
    /**
     * 获取斗地主偏好存储实例
     *
     * @param context 应用上下文
     * @return SharedPreferences 实例
     */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // 读取战绩
    /**
     * 读取本地累计战绩
     *
     * @param context 应用上下文
     * @return 战绩数据；无记录或解析失败返回默认值
     */
    fun loadStats(context: Context): DdzStats {
        val raw = sp(context).getString(KEY_STATS, null) ?: return DdzStats()
        return runCatching {
            val parsed = gson.fromJson(raw, DdzStats::class.java) ?: return DdzStats()
            DdzStats(
                score = parsed.score,
                total = parsed.total,
                wins = parsed.wins,
                streak = parsed.streak,
                bestStreak = parsed.bestStreak,
            )
        }.getOrDefault(DdzStats())
    }

    // 保存战绩
    /**
     * 保存本地累计战绩
     *
     * @param context 应用上下文
     * @param stats 战绩数据
     */
    fun saveStats(context: Context, stats: DdzStats) {
        runCatching {
            sp(context).edit().putString(KEY_STATS, gson.toJson(stats)).apply()
        }
    }

    // 读取 AI 难度
    /**
     * 读取上次选择的 AI 难度
     *
     * @param context 应用上下文
     * @return 难度档位，默认普通
     */
    fun loadDifficulty(context: Context): DdzDifficulty =
        DdzDifficulty.fromKey(sp(context).getString(KEY_DIFFICULTY, "normal"))

    // 保存 AI 难度
    /**
     * 保存 AI 难度
     *
     * @param context 应用上下文
     * @param difficulty 难度档位
     */
    fun saveDifficulty(context: Context, difficulty: DdzDifficulty) {
        val key = when (difficulty) {
            DdzDifficulty.EASY -> "easy"
            DdzDifficulty.HARD -> "hard"
            else -> "normal"
        }
        sp(context).edit().putString(KEY_DIFFICULTY, key).apply()
    }

    // 读取背景音乐开关
    /**
     * 读取背景音乐开关（默认开启）
     *
     * @param context 应用上下文
     * @return true 开启音乐
     */
    fun loadMusicOn(context: Context): Boolean {
        val raw = sp(context).getString(KEY_MUSIC, null) ?: return true
        return raw == "1"
    }

    // 保存背景音乐开关
    /**
     * 保存背景音乐开关
     *
     * @param context 应用上下文
     * @param on 是否开启
     */
    fun saveMusicOn(context: Context, on: Boolean) {
        sp(context).edit().putString(KEY_MUSIC, if (on) "1" else "0").apply()
    }

    // 保存未完成对局
    /**
     * 保存未完成对局快照
     *
     * @param context 应用上下文
     * @param saved 存档快照
     */
    fun saveGame(context: Context, saved: DdzSavedGame) {
        runCatching {
            sp(context).edit().putString(KEY_SAVE, gson.toJson(saved)).apply()
        }
    }

    // 读取未完成对局
    /**
     * 读取未完成对局快照
     *
     * @param context 应用上下文
     * @return 存档快照；无存档或解析失败返回 null
     */
    fun loadGame(context: Context): DdzSavedGame? {
        val raw = sp(context).getString(KEY_SAVE, null) ?: return null
        return runCatching {
            gson.fromJson(raw, DdzSavedGame::class.java)
        }.getOrNull()
    }

    // 清除未完成对局存档
    /**
     * 清除未完成对局存档
     *
     * @param context 应用上下文
     */
    fun clearGame(context: Context) {
        sp(context).edit().remove(KEY_SAVE).apply()
    }
}
