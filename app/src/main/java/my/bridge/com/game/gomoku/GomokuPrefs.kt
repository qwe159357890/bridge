package my.bridge.com.game.gomoku

import android.content.Context
import android.content.SharedPreferences

/**
 * 五子棋本地持久化（SharedPreferences）。
 *
 * 仅保存本地设置与战绩：难度、玩家执子、音效开关、
 * 累计胜负和局数、最近一局结果摘要；不联网、不上传。
 */
object GomokuPrefs {

    private const val PREF_NAME = "gomoku_prefs"
    private const val KEY_DIFFICULTY = "difficulty"
    private const val KEY_HUMAN_COLOR = "human_color"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_WINS = "wins"
    private const val KEY_LOSSES = "losses"
    private const val KEY_DRAWS = "draws"
    private const val KEY_GAMES_PLAYED = "games_played"
    private const val KEY_LAST_RESULT = "last_result"

    // 获取偏好存储实例
    /**
     * 获取五子棋偏好存储实例
     *
     * @param context 应用上下文
     * @return SharedPreferences 实例
     */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // 读取难度设置
    /**
     * 读取上次选择的难度档位
     *
     * @param context 应用上下文
     * @return 难度档位，默认普通
     */
    fun loadDifficulty(context: Context): GomokuDifficulty =
        GomokuDifficulty.fromName(sp(context).getString(KEY_DIFFICULTY, null))

    // 保存难度设置
    /**
     * 保存难度档位
     *
     * @param context 应用上下文
     * @param difficulty 难度档位
     */
    fun saveDifficulty(context: Context, difficulty: GomokuDifficulty) {
        sp(context).edit().putString(KEY_DIFFICULTY, difficulty.name).apply()
    }

    // 读取玩家执子
    /**
     * 读取玩家执子方
     *
     * @param context 应用上下文
     * @return 玩家执子方，默认执黑
     */
    fun loadHumanPlayer(context: Context): GomokuPlayer {
        val value = sp(context).getInt(KEY_HUMAN_COLOR, GomokuConstants.BLACK)
        return if (value == GomokuConstants.WHITE) GomokuPlayer.WHITE else GomokuPlayer.BLACK
    }

    // 保存玩家执子
    /**
     * 保存玩家执子方
     *
     * @param context 应用上下文
     * @param player 玩家执子方
     */
    fun saveHumanPlayer(context: Context, player: GomokuPlayer) {
        sp(context).edit().putInt(KEY_HUMAN_COLOR, player.value).apply()
    }

    // 读取音效开关
    /**
     * 读取音效开关
     *
     * @param context 应用上下文
     * @return true 开启音效，默认开启
     */
    fun loadSoundEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_SOUND_ENABLED, true)

    // 保存音效开关
    /**
     * 保存音效开关
     *
     * @param context 应用上下文
     * @param enabled 是否开启音效
     */
    fun saveSoundEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    // 读取累计战绩
    /**
     * 读取累计战绩
     *
     * @param context 应用上下文
     * @return 战绩数据
     */
    fun loadStats(context: Context): GomokuStats {
        val prefs = sp(context)
        return GomokuStats(
            wins = prefs.getInt(KEY_WINS, 0),
            losses = prefs.getInt(KEY_LOSSES, 0),
            draws = prefs.getInt(KEY_DRAWS, 0),
        )
    }

    // 保存累计战绩
    /**
     * 保存累计战绩并累加总对局数
     *
     * @param context 应用上下文
     * @param stats 战绩数据
     */
    fun saveStats(context: Context, stats: GomokuStats) {
        val prefs = sp(context)
        val played = prefs.getInt(KEY_GAMES_PLAYED, 0) + 1
        prefs.edit()
            .putInt(KEY_WINS, stats.wins)
            .putInt(KEY_LOSSES, stats.losses)
            .putInt(KEY_DRAWS, stats.draws)
            .putInt(KEY_GAMES_PLAYED, played)
            .apply()
    }

    // 清空累计战绩
    /**
     * 清空累计战绩
     *
     * @param context 应用上下文
     */
    fun clearStats(context: Context) {
        sp(context).edit()
            .putInt(KEY_WINS, 0)
            .putInt(KEY_LOSSES, 0)
            .putInt(KEY_DRAWS, 0)
            .putInt(KEY_GAMES_PLAYED, 0)
            .remove(KEY_LAST_RESULT)
            .apply()
    }

    // 读取最近一局结果
    /**
     * 读取最近一局结果摘要
     *
     * @param context 应用上下文
     * @return 结果摘要；无记录返回空字符串
     */
    fun loadLastResult(context: Context): String =
        sp(context).getString(KEY_LAST_RESULT, "") ?: ""

    // 保存最近一局结果
    /**
     * 保存最近一局结果摘要
     *
     * @param context 应用上下文
     * @param summary 结果摘要
     */
    fun saveLastResult(context: Context, summary: String) {
        sp(context).edit().putString(KEY_LAST_RESULT, summary).apply()
    }
}
