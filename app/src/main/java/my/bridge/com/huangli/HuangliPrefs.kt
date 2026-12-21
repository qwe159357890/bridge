package my.bridge.com.huangli

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** 我的安排（日期 + 事项 + 备注 + 可选本地提醒）。 */
data class HuangliPlan(
    val id: String,
    val date: String,
    val activityLabel: String,
    val note: String,
    val reminderAt: Long,
    val notificationId: Int,
    val createdAt: Long,
)

/** 祈愿灯记录。 */
data class HuangliLamp(
    val id: String,
    val type: String,
    val wish: String,
    val createdAt: Long,
    val fulfilled: Boolean,
)

/** 收藏的签文。 */
data class HuangliSignFavorite(val signId: String, val savedAt: Long)

/** 收藏的日期。 */
data class HuangliDateFavorite(val date: String, val savedAt: Long)

/** 梦境手记记录（本地生成解读，非 AI）。 */
data class HuangliDreamEntry(
    val id: String,
    val title: String,
    val date: String,
    val mood: String,
    val dream: String,
    val context: String,
    val readingTitle: String,
    val tradition: String,
    val details: List<Pair<String, String>>,
    val reality: String,
    val createdAt: Long,
)

/**
 * 黄历本地偏好与记录持久化（SharedPreferences + JSON，不依赖数据库）。
 *
 * 包含：主题配色/地区/节气动效/大字模式、我的安排、祈愿灯、收藏签文与日期、梦境手记。
 */
object HuangliPrefs {

    private const val SP_NAME = "huangli_tools"
    private const val KEY_THEME = "theme_key"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_REGION = "region"
    private const val KEY_SEASON_MOTION = "season_motion"
    private const val KEY_LARGE_FONT = "large_font"
    private const val KEY_PLANS = "plans"
    private const val KEY_LAMPS = "lamps"
    private const val KEY_SIGN_FAVS = "sign_favs"
    private const val KEY_DATE_FAVS = "date_favs"
    private const val KEY_DREAMS = "dreams"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    /** 手动主题 key（默认青绿）。 */
    fun themeKey(context: Context): String = sp(context).getString(KEY_THEME, "teal") ?: "teal"

    /** 设置手动主题 key。 */
    fun setThemeKey(context: Context, key: String) {
        sp(context).edit().putString(KEY_THEME, key).apply()
    }

    /** 主题模式：manual（手动固定）或 seasonal（随节气自动切换）。 */
    fun themeMode(context: Context): String = sp(context).getString(KEY_THEME_MODE, "manual") ?: "manual"

    /** 设置主题模式。 */
    fun setThemeMode(context: Context, mode: String) {
        sp(context).edit().putString(KEY_THEME_MODE, mode).apply()
    }

    /** 地区代码：CN/HK/TW（默认内地）。 */
    fun region(context: Context): String = sp(context).getString(KEY_REGION, "CN") ?: "CN"

    /** 设置地区代码。 */
    fun setRegion(context: Context, region: String) {
        sp(context).edit().putString(KEY_REGION, region).apply()
    }

    /** 节气动效开关（默认开启）。 */
    fun seasonMotion(context: Context): Boolean = sp(context).getBoolean(KEY_SEASON_MOTION, true)

    /** 设置节气动效开关。 */
    fun setSeasonMotion(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_SEASON_MOTION, enabled).apply()
    }

    /** 大字模式开关（默认关闭）。 */
    fun largeFont(context: Context): Boolean = sp(context).getBoolean(KEY_LARGE_FONT, false)

    /** 设置大字模式开关。 */
    fun setLargeFont(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_LARGE_FONT, enabled).apply()
    }

    /** 读取我的安排（按日期升序）。 */
    fun loadPlans(context: Context): List<HuangliPlan> {
        val raw = sp(context).getString(KEY_PLANS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<HuangliPlan>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    HuangliPlan(
                        id = o.optString("id"),
                        date = o.optString("date"),
                        activityLabel = o.optString("activityLabel"),
                        note = o.optString("note"),
                        reminderAt = o.optLong("reminderAt"),
                        notificationId = o.optInt("notificationId"),
                        createdAt = o.optLong("createdAt"),
                    ),
                )
            }
            list.sortedWith(compareBy<HuangliPlan> { it.date }.thenBy { it.reminderAt })
        }.getOrDefault(emptyList())
    }

    /** 保存我的安排。 */
    fun savePlans(context: Context, plans: List<HuangliPlan>) {
        val arr = JSONArray()
        for (p in plans) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("date", p.date)
                    .put("activityLabel", p.activityLabel)
                    .put("note", p.note)
                    .put("reminderAt", p.reminderAt)
                    .put("notificationId", p.notificationId)
                    .put("createdAt", p.createdAt),
            )
        }
        sp(context).edit().putString(KEY_PLANS, arr.toString()).apply()
    }

    /** 读取祈愿灯（按创建时间倒序）。 */
    fun loadLamps(context: Context): List<HuangliLamp> {
        val raw = sp(context).getString(KEY_LAMPS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<HuangliLamp>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    HuangliLamp(
                        id = o.optString("id"),
                        type = o.optString("type"),
                        wish = o.optString("wish"),
                        createdAt = o.optLong("createdAt"),
                        fulfilled = o.optBoolean("fulfilled"),
                    ),
                )
            }
            list.sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    /** 保存祈愿灯。 */
    fun saveLamps(context: Context, lamps: List<HuangliLamp>) {
        val arr = JSONArray()
        for (l in lamps) {
            arr.put(
                JSONObject()
                    .put("id", l.id)
                    .put("type", l.type)
                    .put("wish", l.wish)
                    .put("createdAt", l.createdAt)
                    .put("fulfilled", l.fulfilled),
            )
        }
        sp(context).edit().putString(KEY_LAMPS, arr.toString()).apply()
    }

    /** 读取收藏的签文（按收藏时间倒序）。 */
    fun loadSignFavorites(context: Context): List<HuangliSignFavorite> {
        val raw = sp(context).getString(KEY_SIGN_FAVS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<HuangliSignFavorite>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(HuangliSignFavorite(o.optString("signId"), o.optLong("savedAt")))
            }
            list.sortedByDescending { it.savedAt }
        }.getOrDefault(emptyList())
    }

    /** 保存收藏的签文。 */
    fun saveSignFavorites(context: Context, list: List<HuangliSignFavorite>) {
        val arr = JSONArray()
        for (f in list) {
            arr.put(JSONObject().put("signId", f.signId).put("savedAt", f.savedAt))
        }
        sp(context).edit().putString(KEY_SIGN_FAVS, arr.toString()).apply()
    }

    /** 读取收藏的日期（按收藏时间倒序）。 */
    fun loadDateFavorites(context: Context): List<HuangliDateFavorite> {
        val raw = sp(context).getString(KEY_DATE_FAVS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<HuangliDateFavorite>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(HuangliDateFavorite(o.optString("date"), o.optLong("savedAt")))
            }
            list.sortedByDescending { it.savedAt }
        }.getOrDefault(emptyList())
    }

    /** 保存收藏的日期。 */
    fun saveDateFavorites(context: Context, list: List<HuangliDateFavorite>) {
        val arr = JSONArray()
        for (f in list) {
            arr.put(JSONObject().put("date", f.date).put("savedAt", f.savedAt))
        }
        sp(context).edit().putString(KEY_DATE_FAVS, arr.toString()).apply()
    }

    /** 读取梦境手记（按创建时间倒序，最多 50 条）。 */
    fun loadDreams(context: Context): List<HuangliDreamEntry> {
        val raw = sp(context).getString(KEY_DREAMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<HuangliDreamEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val details = ArrayList<Pair<String, String>>()
                val dArr = o.optJSONArray("details")
                if (dArr != null) {
                    for (j in 0 until dArr.length()) {
                        val pair = dArr.optJSONArray(j) ?: continue
                        details.add(pair.optString(0) to pair.optString(1))
                    }
                }
                list.add(
                    HuangliDreamEntry(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        date = o.optString("date"),
                        mood = o.optString("mood"),
                        dream = o.optString("dream"),
                        context = o.optString("context"),
                        readingTitle = o.optString("readingTitle"),
                        tradition = o.optString("tradition"),
                        details = details,
                        reality = o.optString("reality"),
                        createdAt = o.optLong("createdAt"),
                    ),
                )
            }
            list.sortedByDescending { it.createdAt }.take(50)
        }.getOrDefault(emptyList())
    }

    /** 保存梦境手记（最多保留 50 条）。 */
    fun saveDreams(context: Context, list: List<HuangliDreamEntry>) {
        val arr = JSONArray()
        for (d in list.take(50)) {
            val detailArr = JSONArray()
            for (pair in d.details) {
                detailArr.put(JSONArray().put(pair.first).put(pair.second))
            }
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("title", d.title)
                    .put("date", d.date)
                    .put("mood", d.mood)
                    .put("dream", d.dream)
                    .put("context", d.context)
                    .put("readingTitle", d.readingTitle)
                    .put("tradition", d.tradition)
                    .put("details", detailArr)
                    .put("reality", d.reality)
                    .put("createdAt", d.createdAt),
            )
        }
        sp(context).edit().putString(KEY_DREAMS, arr.toString()).apply()
    }

    /** 清空我的记录（安排/祈愿灯/收藏/梦境手记），保留主题与地区设置。 */
    fun clearRecords(context: Context) {
        sp(context).edit()
            .remove(KEY_PLANS)
            .remove(KEY_LAMPS)
            .remove(KEY_SIGN_FAVS)
            .remove(KEY_DATE_FAVS)
            .remove(KEY_DREAMS)
            .apply()
    }
}
