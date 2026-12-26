package my.bridge.com.radio

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 收音机本地持久化（SharedPreferences）。
 *
 * 仅保存用户产生的状态：上次选中电台、收藏、最近收听、音量、各电台流源选择；
 * 筛选条件与播放状态每次进入页面按原型默认值初始化。
 */
object RadioPrefs {

    private const val PREF_NAME = "radio_prefs"
    private const val KEY_SELECTED = "selected_id"
    private const val KEY_FAVORITES = "favorites"
    private const val KEY_RECENT = "recent"
    private const val KEY_VOLUME = "volume"
    private const val KEY_SOURCE_INDEX = "source_index"
    private const val KEY_SLEEP_END_AT = "sleep_end_at"
    private const val KEY_SLEEP_MINUTES = "sleep_minutes"
    private const val KEY_SEARCH_HISTORY = "search_history"
    private const val KEY_LOUDNESS_ENABLED = "loudness_enabled"
    private const val KEY_CATALOG_LAST_CHECK = "catalog_last_check"
    private const val KEY_NOTIFY_PERMISSION_ASKED = "notify_permission_asked"
    private const val KEY_PENDING_OPEN_RADIO = "pending_open_radio"
    private const val KEY_LAST_SUCCESS_SOURCES = "last_success_sources"

    // 获取偏好存储实例
    /**
     * 获取收音机偏好存储实例
     *
     * @param context 应用上下文
     * @return SharedPreferences 实例
     */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // 读取上次选中电台
    /**
     * 读取上次选中的电台标识
     *
     * @param context 应用上下文
     * @return 电台标识；从未保存时返回 null
     */
    fun loadSelectedId(context: Context): String? {
        val value = sp(context).getString(KEY_SELECTED, "") ?: ""
        return value.ifBlank { null }
    }

    // 保存上次选中电台
    /**
     * 保存上次选中的电台标识
     *
     * @param context 应用上下文
     * @param id 电台标识
     */
    fun saveSelectedId(context: Context, id: String) {
        sp(context).edit().putString(KEY_SELECTED, id).apply()
    }

    // 读取收藏列表
    /**
     * 读取收藏电台标识列表
     *
     * @param context 应用上下文
     * @return 收藏列表；从未保存时返回 null（用于区分用户主动清空收藏）
     */
    fun loadFavorites(context: Context): List<String>? {
        val prefs = sp(context)
        if (!prefs.contains(KEY_FAVORITES)) return null
        val raw = prefs.getString(KEY_FAVORITES, "") ?: return null
        return runCatching {
            val array = JsonParser.parseString(raw).asJsonArray
            val result = ArrayList<String>()
            array.forEach { element ->
                if (element.isJsonPrimitive) result.add(element.asString)
            }
            result
        }.getOrNull()
    }

    // 保存收藏列表
    /**
     * 保存收藏电台标识列表
     *
     * @param context 应用上下文
     * @param favorites 收藏列表
     */
    fun saveFavorites(context: Context, favorites: List<String>) {
        val array = JsonArray()
        favorites.forEach { array.add(it) }
        sp(context).edit().putString(KEY_FAVORITES, array.toString()).apply()
    }

    // 读取最近收听列表
    /**
     * 读取最近收听记录
     *
     * @param context 应用上下文
     * @return 最近收听列表；从未保存时返回 null
     */
    fun loadRecent(context: Context): List<RadioRecentEntry>? {
        val prefs = sp(context)
        if (!prefs.contains(KEY_RECENT)) return null
        val raw = prefs.getString(KEY_RECENT, "") ?: return null
        return runCatching {
            val array = JsonParser.parseString(raw).asJsonArray
            val result = ArrayList<RadioRecentEntry>()
            array.forEach { element ->
                val obj = element.asJsonObject
                val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
                val at = obj.get("at")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrDefault(0L) }
                    ?: 0L
                result.add(RadioRecentEntry(id, at))
            }
            result
        }.getOrNull()
    }

    // 保存最近收听列表
    /**
     * 保存最近收听记录
     *
     * @param context 应用上下文
     * @param recent 最近收听列表
     */
    fun saveRecent(context: Context, recent: List<RadioRecentEntry>) {
        val array = JsonArray()
        recent.forEach { entry ->
            val obj = JsonObject()
            obj.addProperty("id", entry.id)
            obj.addProperty("at", entry.at)
            array.add(obj)
        }
        sp(context).edit().putString(KEY_RECENT, array.toString()).apply()
    }

    // 读取音量
    /**
     * 读取上次保存的音量
     *
     * @param context 应用上下文
     * @return 音量（0~100）；从未保存时返回 null
     */
    fun loadVolume(context: Context): Int? {
        val prefs = sp(context)
        if (!prefs.contains(KEY_VOLUME)) return null
        return prefs.getInt(KEY_VOLUME, 80).coerceIn(0, 100)
    }

    // 保存音量
    /**
     * 保存音量
     *
     * @param context 应用上下文
     * @param volume 音量（0~100）
     */
    fun saveVolume(context: Context, volume: Int) {
        sp(context).edit().putInt(KEY_VOLUME, volume.coerceIn(0, 100)).apply()
    }

    // 读取流源选择记录
    /**
     * 读取各电台的流源选择记录
     *
     * @param context 应用上下文
     * @return 电台标识到流源下标的映射；未保存或解析失败返回空映射
     */
    fun loadSourceIndex(context: Context): Map<String, Int> {
        val raw = sp(context).getString(KEY_SOURCE_INDEX, "") ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val result = HashMap<String, Int>()
            obj.entrySet().forEach { entry ->
                if (entry.value.isJsonPrimitive) {
                    result[entry.key] = runCatching { entry.value.asInt }.getOrDefault(0)
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    // 保存流源选择记录
    /**
     * 保存各电台的流源选择记录
     *
     * @param context 应用上下文
     * @param sourceIndex 电台标识到流源下标的映射
     */
    fun saveSourceIndex(context: Context, sourceIndex: Map<String, Int>) {
        val obj = JsonObject()
        sourceIndex.forEach { (id, index) -> obj.addProperty(id, index) }
        sp(context).edit().putString(KEY_SOURCE_INDEX, obj.toString()).apply()
    }

    // 读取睡眠定时
    /**
     * 读取睡眠定时结束时间与分钟数
     *
     * @param context 应用上下文
     * @return Pair(结束时间戳, 分钟数)；未设置返回 null
     */
    fun loadSleepTimer(context: Context): Pair<Long, Int>? {
        val prefs = sp(context)
        val endAt = prefs.getLong(KEY_SLEEP_END_AT, 0L)
        val minutes = prefs.getInt(KEY_SLEEP_MINUTES, 0)
        if (endAt <= 0L || minutes <= 0) return null
        return endAt to minutes
    }

    // 保存睡眠定时
    /**
     * 保存睡眠定时结束时间与分钟数
     *
     * @param context 应用上下文
     * @param endAt 结束时间戳（毫秒）
     * @param minutes 分钟数
     */
    fun saveSleepTimer(context: Context, endAt: Long, minutes: Int) {
        sp(context).edit()
            .putLong(KEY_SLEEP_END_AT, endAt)
            .putInt(KEY_SLEEP_MINUTES, minutes)
            .apply()
    }

    // 清除睡眠定时
    /**
     * 清除已保存的睡眠定时
     *
     * @param context 应用上下文
     */
    fun clearSleepTimer(context: Context) {
        sp(context).edit()
            .putLong(KEY_SLEEP_END_AT, 0L)
            .putInt(KEY_SLEEP_MINUTES, 0)
            .apply()
    }

    // 读取搜索历史
    /**
     * 读取搜索历史列表
     *
     * @param context 应用上下文
     * @return 搜索历史（最新在前）
     */
    fun loadSearchHistory(context: Context): List<String> {
        val raw = sp(context).getString(KEY_SEARCH_HISTORY, "") ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JsonParser.parseString(raw).asJsonArray
            val result = ArrayList<String>()
            array.forEach { el ->
                if (el.isJsonPrimitive) {
                    val text = el.asString.trim()
                    if (text.isNotEmpty()) result.add(text)
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    // 保存搜索历史
    /**
     * 保存搜索历史列表
     *
     * @param context 应用上下文
     * @param history 搜索历史
     */
    fun saveSearchHistory(context: Context, history: List<String>) {
        val array = JsonArray()
        history.forEach { array.add(it) }
        sp(context).edit().putString(KEY_SEARCH_HISTORY, array.toString()).apply()
    }

    // 读取响度统一开关
    /**
     * 读取响度统一开关状态
     *
     * @param context 应用上下文
     * @return 是否开启（默认开启）
     */
    fun loadLoudnessEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_LOUDNESS_ENABLED, true)

    // 保存响度统一开关
    /**
     * 保存响度统一开关状态
     *
     * @param context 应用上下文
     * @param enabled 是否开启
     */
    fun saveLoudnessEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_LOUDNESS_ENABLED, enabled).apply()
    }

    // 读取目录上次检查时间
    /**
     * 读取目录上次检查更新时间
     *
     * @param context 应用上下文
     * @return 上次检查时间戳（毫秒，未检查返回 0）
     */
    fun loadCatalogLastCheck(context: Context): Long =
        sp(context).getLong(KEY_CATALOG_LAST_CHECK, 0L)

    // 保存目录上次检查时间
    /**
     * 保存目录上次检查更新时间
     *
     * @param context 应用上下文
     * @param timestamp 时间戳（毫秒）
     */
    fun saveCatalogLastCheck(context: Context, timestamp: Long) {
        sp(context).edit().putLong(KEY_CATALOG_LAST_CHECK, timestamp).apply()
    }

    // 读取通知权限是否已请求
    /**
     * 读取是否已请求过通知权限
     *
     * @param context 应用上下文
     * @return 已请求返回 true
     */
    fun loadNotifyPermissionAsked(context: Context): Boolean =
        sp(context).getBoolean(KEY_NOTIFY_PERMISSION_ASKED, false)

    // 保存通知权限已请求
    /**
     * 标记已请求过通知权限
     *
     * @param context 应用上下文
     */
    fun saveNotifyPermissionAsked(context: Context) {
        sp(context).edit().putBoolean(KEY_NOTIFY_PERMISSION_ASKED, true).apply()
    }

    // 设置待打开收音机标记
    /**
     * 设置/清除通知点击待打开收音机页标记
     *
     * @param context 应用上下文
     * @param pending 是否待打开
     */
    fun setPendingOpenRadio(context: Context, pending: Boolean) {
        sp(context).edit().putBoolean(KEY_PENDING_OPEN_RADIO, pending).apply()
    }

    // 读取待打开收音机标记
    /**
     * 读取是否有待打开的收音机页标记
     *
     * @param context 应用上下文
     * @return 待打开返回 true
     */
    fun consumePendingOpenRadio(context: Context): Boolean {
        val prefs = sp(context)
        val pending = prefs.getBoolean(KEY_PENDING_OPEN_RADIO, false)
        if (pending) prefs.edit().putBoolean(KEY_PENDING_OPEN_RADIO, false).apply()
        return pending
    }

    // 读取各电台上次成功流源
    /**
     * 读取各电台上次成功播放的流源 URL 映射
     *
     * @param context 应用上下文
     * @return 电台标识到流源 URL 的映射；未保存返回空映射
     */
    fun loadLastSuccessSources(context: Context): Map<String, String> {
        val raw = sp(context).getString(KEY_LAST_SUCCESS_SOURCES, "") ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val result = HashMap<String, String>()
            obj.entrySet().forEach { entry ->
                if (entry.value.isJsonPrimitive) {
                    val url = entry.value.asString
                    if (url.isNotBlank()) result[entry.key] = url
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    // 保存各电台上次成功流源
    /**
     * 保存各电台上次成功播放的流源 URL 映射
     *
     * @param context 应用上下文
     * @param map 电台标识到流源 URL 的映射
     */
    fun saveLastSuccessSources(context: Context, map: Map<String, String>) {
        val obj = JsonObject()
        map.forEach { (stationId, url) -> obj.addProperty(stationId, url) }
        sp(context).edit().putString(KEY_LAST_SUCCESS_SOURCES, obj.toString()).apply()
    }
}
