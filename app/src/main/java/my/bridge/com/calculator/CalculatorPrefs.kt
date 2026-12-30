package my.bridge.com.calculator

import android.content.Context

import org.json.JSONArray
import org.json.JSONObject

import my.bridge.com.core.common.DiagLog

/**
 * 计算器本地持久化（SharedPreferences + JSON）。
 *
 * 保存历史记录（最多 [MAX_HISTORY] 条，超出丢弃最旧）与未完成算式草稿；
 * 数据仅存本机，不联网、不申请权限。
 */
object CalculatorPrefs {

    /** 日志标签。 */
    private const val TAG = "计算器"

    /** SharedPreferences 文件名。 */
    private const val PREF_NAME = "bridge_calculator_store"

    /** 历史记录 JSON 键。 */
    private const val KEY_HISTORY = "history_json"

    /** 草稿算式键。 */
    private const val KEY_DRAFT_EXPRESSION = "draft_expression"

    /** 草稿结果键。 */
    private const val KEY_DRAFT_RESULT = "draft_result"

    /** 历史记录最多保留条数。 */
    const val MAX_HISTORY = 200

    // 读取历史记录
    /**
     * 读取本地历史记录（按存储顺序，最新在前）。
     *
     * @param context 任意上下文（内部使用 applicationContext）
     * @return 历史记录列表，读取失败返回空列表
     */
    fun loadHistory(context: Context): List<CalcEntry> {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, "") ?: return emptyList()
        if (raw.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<CalcEntry>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optLong("id", 0L)
                val expression = item.optString("expression", "")
                val value = item.optString("result", "")
                val timestamp = item.optLong("timestamp", 0L)
                if (expression.isNotEmpty() && value.isNotEmpty()) {
                    result.add(CalcEntry(id, expression, value, timestamp))
                }
            }
            result
        } catch (e: Exception) {
            DiagLog.w(TAG, "[存储] 读取历史失败：${e.message}")
            emptyList()
        }
    }

    // 保存历史记录
    /**
     * 保存历史记录到本地（自动截断到最多 [MAX_HISTORY] 条）。
     *
     * @param context 任意上下文
     * @param history 历史记录列表（最新在前）
     */
    fun saveHistory(context: Context, history: List<CalcEntry>) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        runCatching {
            val array = JSONArray()
            history.take(MAX_HISTORY).forEach { entry ->
                array.put(
                    JSONObject()
                        .put("id", entry.id)
                        .put("expression", entry.expression)
                        .put("result", entry.result)
                        .put("timestamp", entry.timestamp),
                )
            }
            prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
        }.onFailure {
            DiagLog.w(TAG, "[存储] 保存历史失败：${it.message}")
        }
    }

    // 读取草稿算式
    /**
     * 读取上次未完成算式与结果草稿。
     *
     * @param context 任意上下文
     * @return 草稿算式与结果（默认空算式、"0"）
     */
    fun loadDraft(context: Context): Pair<String, String> {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val expression = prefs.getString(KEY_DRAFT_EXPRESSION, "") ?: ""
        val savedResult = prefs.getString(KEY_DRAFT_RESULT, "0") ?: "0"
        val result = savedResult.ifEmpty { "0" }
        return expression to result
    }

    // 保存草稿算式
    /**
     * 保存当前算式与结果草稿，便于退出页面后再次进入恢复。
     *
     * @param context 任意上下文
     * @param expression 当前算式
     * @param result 当前结果区文本
     */
    fun saveDraft(context: Context, expression: String, result: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_DRAFT_EXPRESSION, expression)
            .putString(KEY_DRAFT_RESULT, result)
            .apply()
    }
}
