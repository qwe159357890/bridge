package my.bridge.com.bus

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * 实时公交本地持久化（SharedPreferences）：
 * 当前城市、收藏（线路/站点/路线）、搜索历史、车来了域名与参数覆盖、高德 Key 覆盖、追踪会话、定时提醒。
 */
object BusPrefs {

    private const val PREF_NAME = "bus_prefs"
    private const val KEY_CITY = "current_city"
    private const val KEY_FAV_LINES = "fav_lines"
    private const val KEY_FAV_STOPS = "fav_stops"
    private const val KEY_FAV_ROUTES = "fav_routes"
    private const val KEY_SEARCH_HISTORY = "search_history"
    private const val KEY_DOMAIN_OVERRIDE = "chelaile_domain_override"
    private const val KEY_PARAM_V = "chelaile_param_v"
    private const val KEY_PARAM_SRC = "chelaile_param_src"
    private const val KEY_PARAM_SCENE = "chelaile_param_scene"
    private const val KEY_AMAP_ANDROID_OVERRIDE = "amap_android_key_override"
    private const val KEY_AMAP_WEB_OVERRIDE = "amap_web_key_override"
    private const val KEY_TRACKING = "tracking_session"
    private const val KEY_TIMED_REMINDER = "timed_reminder_session"
    private const val KEY_TIMED_REMINDER_AT = "timed_reminder_at"
    private const val KEY_WATCH_TOGETHER = "watch_together"

    private val gson = Gson()

    // 获取偏好实例
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // 读取字符串
    /**
     * 读取字符串配置项
     *
     * @param context 应用上下文
     * @param key 配置键
     * @param def 缺省值
     * @return 读取到的字符串或缺省值
     */
    fun getString(context: Context, key: String, def: String = ""): String =
        sp(context).getString(key, def) ?: def

    // 写入字符串
    /**
     * 写入字符串配置项
     *
     * @param context 应用上下文
     * @param key 配置键
     * @param value 待写入字符串
     */
    fun putString(context: Context, key: String, value: String) {
        sp(context).edit().putString(key, value).apply()
    }

    // 读取当前城市
    /**
     * 读取上次选择的城市
     *
     * @param context 应用上下文
     * @return 城市；未设置返回 null
     */
    fun loadCurrentCity(context: Context): BusCity? {
        val raw = getString(context, KEY_CITY, "")
        if (raw.isBlank()) return null
        return runCatching { gson.fromJson(raw, BusCity::class.java) }.getOrNull()
    }

    // 保存当前城市
    /**
     * 保存当前选择的城市
     *
     * @param context 应用上下文
     * @param city 城市
     */
    fun saveCurrentCity(context: Context, city: BusCity?) {
        if (city == null) {
            putString(context, KEY_CITY, "")
        } else {
            putString(context, KEY_CITY, gson.toJson(city))
        }
    }

    // 读取收藏线路列表
    /**
     * 读取收藏线路列表
     *
     * @param context 应用上下文
     * @return 收藏线路列表
     */
    fun loadFavoriteLines(context: Context): MutableList<BusFavoriteLine> {
        val raw = getString(context, KEY_FAV_LINES, "")
        if (raw.isBlank()) return mutableListOf()
        return runCatching {
            val type = object : TypeToken<MutableList<BusFavoriteLine>>() {}.type
            gson.fromJson<MutableList<BusFavoriteLine>>(raw, type) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    // 保存收藏线路列表
    /**
     * 保存收藏线路列表
     *
     * @param context 应用上下文
     * @param list 收藏线路列表
     */
    fun saveFavoriteLines(context: Context, list: List<BusFavoriteLine>) {
        putString(context, KEY_FAV_LINES, gson.toJson(list))
    }

    // 读取收藏站点列表
    /**
     * 读取收藏站点列表
     *
     * @param context 应用上下文
     * @return 收藏站点列表
     */
    fun loadFavoriteStops(context: Context): MutableList<BusFavoriteStop> {
        val raw = getString(context, KEY_FAV_STOPS, "")
        if (raw.isBlank()) return mutableListOf()
        return runCatching {
            val type = object : TypeToken<MutableList<BusFavoriteStop>>() {}.type
            gson.fromJson<MutableList<BusFavoriteStop>>(raw, type) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    // 保存收藏站点列表
    /**
     * 保存收藏站点列表
     *
     * @param context 应用上下文
     * @param list 收藏站点列表
     */
    fun saveFavoriteStops(context: Context, list: List<BusFavoriteStop>) {
        putString(context, KEY_FAV_STOPS, gson.toJson(list))
    }

    // 读取收藏路线列表
    /**
     * 读取收藏换乘路线列表
     *
     * @param context 应用上下文
     * @return 收藏路线列表
     */
    fun loadFavoriteRoutes(context: Context): MutableList<BusFavoriteRoute> {
        val raw = getString(context, KEY_FAV_ROUTES, "")
        if (raw.isBlank()) return mutableListOf()
        return runCatching {
            val type = object : TypeToken<MutableList<BusFavoriteRoute>>() {}.type
            gson.fromJson<MutableList<BusFavoriteRoute>>(raw, type) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    // 保存收藏路线列表
    /**
     * 保存收藏换乘路线列表
     *
     * @param context 应用上下文
     * @param list 收藏路线列表
     */
    fun saveFavoriteRoutes(context: Context, list: List<BusFavoriteRoute>) {
        putString(context, KEY_FAV_ROUTES, gson.toJson(list))
    }

    // 读取搜索历史
    /**
     * 读取搜索历史
     *
     * @param context 应用上下文
     * @return 搜索历史列表（最新在前）
     */
    fun loadSearchHistory(context: Context): MutableList<String> {
        val raw = getString(context, KEY_SEARCH_HISTORY, "")
        if (raw.isBlank()) return mutableListOf()
        return runCatching {
            val type = object : TypeToken<MutableList<String>>() {}.type
            gson.fromJson<MutableList<String>>(raw, type) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    // 保存搜索历史
    /**
     * 保存搜索历史
     *
     * @param context 应用上下文
     * @param list 搜索历史列表
     */
    fun saveSearchHistory(context: Context, list: List<String>) {
        putString(context, KEY_SEARCH_HISTORY, gson.toJson(list))
    }

    // 读取车来了域名覆盖（逗号分隔）
    /**
     * 读取用户自定义的车来了域名列表（逗号分隔，空表示用内置）
     *
     * @param context 应用上下文
     * @return 域名列表
     */
    fun chelaileDomainsOverride(context: Context): List<String> {
        val raw = getString(context, KEY_DOMAIN_OVERRIDE, "")
        if (raw.isBlank()) return emptyList()
        return raw.split(",", "\n").map { it.trim().trimEnd('/') }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
    }

    // 保存车来了域名覆盖
    /**
     * 保存自定义车来了域名列表
     *
     * @param context 应用上下文
     * @param domains 域名列表（可含协议前缀）
     */
    fun saveChelaileDomainsOverride(context: Context, domains: String) {
        putString(context, KEY_DOMAIN_OVERRIDE, domains.trim())
    }

    // 读取车来了参数覆盖值
    /**
     * 读取车来了自定义参数覆盖（v/src/scene），空表示用内置默认
     *
     * @param context 应用上下文
     * @param key 参数键（v/src/scene）
     * @return 覆盖值或空串
     */
    fun chelaileParamOverride(context: Context, key: String): String {
        val prefKey = when (key) {
            "v" -> KEY_PARAM_V
            "src" -> KEY_PARAM_SRC
            "scene" -> KEY_PARAM_SCENE
            else -> return ""
        }
        return getString(context, prefKey, "").trim()
    }

    // 保存车来了参数覆盖
    /**
     * 保存车来了参数覆盖（v/src/scene）
     *
     * @param context 应用上下文
     * @param v 协议版本参数覆盖
     * @param src 来源参数覆盖
     * @param scene 场景参数覆盖
     */
    fun saveChelaileParamOverrides(context: Context, v: String, src: String, scene: String) {
        val edit = sp(context).edit()
        edit.putString(KEY_PARAM_V, v.trim())
        edit.putString(KEY_PARAM_SRC, src.trim())
        edit.putString(KEY_PARAM_SCENE, scene.trim())
        edit.apply()
    }

    // 读取高德 Android Key 覆盖
    /**
     * 读取运行期覆盖的高德 Android 平台 Key（空表示用 BuildConfig 内置值）
     *
     * @param context 应用上下文
     * @return Key 字符串
     */
    fun amapAndroidKeyOverride(context: Context): String =
        getString(context, KEY_AMAP_ANDROID_OVERRIDE, "").trim()

    // 保存高德 Android Key 覆盖
    /**
     * 保存运行期覆盖的高德 Android 平台 Key
     *
     * @param context 应用上下文
     * @param key Key 字符串（空表示恢复内置值）
     */
    fun saveAmapAndroidKeyOverride(context: Context, key: String) {
        putString(context, KEY_AMAP_ANDROID_OVERRIDE, key.trim())
    }

    // 读取高德 Web Key 覆盖
    /**
     * 读取运行期覆盖的高德 Web 服务 Key（空表示用 BuildConfig 内置值）
     *
     * @param context 应用上下文
     * @return Key 字符串
     */
    fun amapWebKeyOverride(context: Context): String =
        getString(context, KEY_AMAP_WEB_OVERRIDE, "").trim()

    // 保存高德 Web Key 覆盖
    /**
     * 保存运行期覆盖的高德 Web 服务 Key
     *
     * @param context 应用上下文
     * @param key Key 字符串（空表示恢复内置值）
     */
    fun saveAmapWebKeyOverride(context: Context, key: String) {
        putString(context, KEY_AMAP_WEB_OVERRIDE, key.trim())
    }

    // 读取追踪会话
    /**
     * 读取持久化的追踪会话
     *
     * @param context 应用上下文
     * @return 追踪会话；无则返回 null
     */
    fun loadTrackingSession(context: Context): BusTrackingSession? {
        val raw = getString(context, KEY_TRACKING, "")
        if (raw.isBlank()) return null
        return runCatching { gson.fromJson(raw, BusTrackingSession::class.java) }.getOrNull()
    }

    // 保存追踪会话
    /**
     * 保存追踪会话
     *
     * @param context 应用上下文
     * @param session 追踪会话；null 表示清除
     */
    fun saveTrackingSession(context: Context, session: BusTrackingSession?) {
        putString(context, KEY_TRACKING, if (session == null) "" else gson.toJson(session))
    }

    // 读取定时提醒会话
    /**
     * 读取待触发的定时提醒会话
     *
     * @param context 应用上下文
     * @return 定时提醒会话；无则返回 null
     */
    fun loadTimedReminderSession(context: Context): BusTrackingSession? {
        val raw = getString(context, KEY_TIMED_REMINDER, "")
        if (raw.isBlank()) return null
        return runCatching { gson.fromJson(raw, BusTrackingSession::class.java) }.getOrNull()
    }

    // 保存定时提醒会话
    /**
     * 保存定时提醒会话及其触发时间
     *
     * @param context 应用上下文
     * @param session 追踪会话
     * @param triggerAtMillis 触发时间戳（毫秒）；0 表示清除
     */
    fun saveTimedReminderSession(context: Context, session: BusTrackingSession?, triggerAtMillis: Long) {
        val edit = sp(context).edit()
        edit.putString(KEY_TIMED_REMINDER, if (session == null) "" else gson.toJson(session))
        edit.putLong(KEY_TIMED_REMINDER_AT, triggerAtMillis)
        edit.apply()
    }

    // 读取定时提醒触发时间
    /**
     * 读取定时提醒触发时间戳
     *
     * @param context 应用上下文
     * @return 时间戳（毫秒），无则返回 0
     */
    fun timedReminderAt(context: Context): Long = sp(context).getLong(KEY_TIMED_REMINDER_AT, 0L)

    // 读取一起等状态
    /**
     * 读取一起等（站点多线路合等）状态
     *
     * @param context 应用上下文
     * @return 一起等状态；无则返回 null
     */
    fun loadWatchTogether(context: Context): BusWatchTogether? {
        val raw = getString(context, KEY_WATCH_TOGETHER, "")
        if (raw.isBlank()) return null
        return runCatching { gson.fromJson(raw, BusWatchTogether::class.java) }.getOrNull()
    }

    // 保存一起等状态
    /**
     * 保存一起等状态
     *
     * @param context 应用上下文
     * @param watch 一起等状态；null 表示清除
     */
    fun saveWatchTogether(context: Context, watch: BusWatchTogether?) {
        putString(context, KEY_WATCH_TOGETHER, if (watch == null) "" else gson.toJson(watch))
    }
}
