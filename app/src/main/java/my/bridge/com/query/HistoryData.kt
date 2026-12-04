package my.bridge.com.query

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 历史今天 · 数据层（读 assets 本地 JSON，懒加载 + 常驻缓存，零网络）
 *
 * 数据源：中文维基百科（CC BY-SA 4.0），覆盖 366 个日期（含 2-29）。
 * 文件：app/src/main/assets/history_in_today.json（4.26MB），结构：
 *   {"MM-DD": {"events": [...], "births": [...], "deaths": [...]}}
 */
object HistoryData {

    /** 某日期一天的三类条目。 */
    data class DayData(
        val events: List<String>,
        val births: List<String>,
        val deaths: List<String>,
    )

    private var cache: Map<String, DayData>? = null

    /** 懒加载并解析全量数据（同步，首次调用较重，须在 IO 线程执行）。 */
    fun load(context: Context): Map<String, DayData> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val raw = context.assets
                .open("history_in_today.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val root = JSONObject(raw)
            val map = mutableMapOf<String, DayData>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val day = root.getJSONObject(k)
                map[k] = DayData(
                    events = day.optJSONArray("events").toStrings(),
                    births = day.optJSONArray("births").toStrings(),
                    deaths = day.optJSONArray("deaths").toStrings(),
                )
            }
            cache = map
            return map
        }
    }
}

/** JSONArray 转字符串列表（缺失返回空列表）。 */
private fun JSONArray?.toStrings(): List<String> {
    if (this == null) return emptyList()
    val list = mutableListOf<String>()
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) list.add(s)
    }
    return list
}
