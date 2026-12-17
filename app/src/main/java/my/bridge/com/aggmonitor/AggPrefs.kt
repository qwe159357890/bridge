package my.bridge.com.aggmonitor

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File

/**
 * 聚合监控配置持久化（独立于旧监控页的 monitor_prefs）。
 *
 * 存储内容：
 * - 每平台独立凭据 JSON（键 cred_<平台标识>），字段与参考项目凭据文件同源；
 * - 平台筛选（空串 = 全部平台）；
 * - 平台显示顺序（id 逗号分隔，空 = 默认顺序）；
 * - 自动截取在线设备封面开关（参考项目同款偏好，默认关，供后续阶段使用）。
 *
 * 封面文件放 filesDir/aggmonitor/covers/<平台>_<设备ID>.jpg，重启后仍可复用。
 */
object AggPrefs {

    private const val SP_NAME = "agg_monitor_prefs"
    private const val KEY_FILTER = "platform_filter"
    private const val KEY_ORDER = "platform_order"
    private const val KEY_AUTO_COVER = "auto_cover"
    private const val CRED_PREFIX = "cred_"

    /** 内部：取 SharedPreferences。 */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    /** 读取指定平台的凭据字典（缺失或损坏返回空字典，按未配置处理）。 */
    fun loadCred(context: Context, platform: AggPlatform): Map<String, String> {
        val raw = sp(context).getString(CRED_PREFIX + platform.id, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val out = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optString(k, "")
            }
            out
        }.getOrDefault(emptyMap())
    }

    /** 保存指定平台凭据字典（空值字段不写，避免无意义占位）。 */
    fun saveCred(context: Context, platform: AggPlatform, cred: Map<String, String>) {
        val obj = JSONObject()
        cred.forEach { (k, v) -> if (v.isNotEmpty()) obj.put(k, v) }
        sp(context).edit().putString(CRED_PREFIX + platform.id, obj.toString()).apply()
    }

    /** 清除指定平台的全部凭据。 */
    fun clearCred(context: Context, platform: AggPlatform) {
        sp(context).edit().remove(CRED_PREFIX + platform.id).apply()
    }

    /** 账号脱敏显示（前 3 后 4，长度不足 8 原样返回）。 */
    fun maskedUser(username: String): String =
        if (username.length >= 8) {
            username.substring(0, 3) + "****" + username.takeLast(4)
        } else {
            username
        }

    /** 读取平台筛选（空串表示全部平台）。 */
    fun platformFilter(context: Context): String =
        sp(context).getString(KEY_FILTER, "") ?: ""

    /** 保存平台筛选。 */
    fun savePlatformFilter(context: Context, platformId: String) {
        sp(context).edit().putString(KEY_FILTER, platformId).apply()
    }

    /** 读取平台显示顺序（未配置项自动按默认顺序补齐）。 */
    fun platformOrder(context: Context): List<AggPlatform> {
        val raw = sp(context).getString(KEY_ORDER, "") ?: ""
        val known = raw.split(",").mapNotNull { AggPlatform.fromId(it.trim()) }.distinct()
        return known + AggPlatform.entries.filter { it !in known }
    }

    /** 保存平台显示顺序（空列表时回退默认顺序）。 */
    fun savePlatformOrder(context: Context, order: List<AggPlatform>) {
        val ids = order.map { it.id }.joinToString(",")
        sp(context).edit().putString(KEY_ORDER, ids).apply()
    }

    /** 是否开启自动截取在线设备封面（默认关）。 */
    fun autoCover(context: Context): Boolean =
        sp(context).getBoolean(KEY_AUTO_COVER, false)

    /** 保存自动封面开关。 */
    fun saveAutoCover(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_AUTO_COVER, enabled).apply()
    }

    /** 封面根目录（filesDir/aggmonitor/covers，不存在则创建）。 */
    fun coverDir(context: Context): File =
        File(context.applicationContext.filesDir, "aggmonitor/covers").apply { mkdirs() }

    /** 文件名安全化：设备 ID 含冒号/斜杠等字符时替换为下划线。 */
    private fun safeId(deviceId: String): String =
        deviceId.replace(Regex("[^0-9A-Za-z._-]"), "_")

    /** 取指定设备封面文件（不保证已存在）。 */
    fun coverFile(context: Context, platform: AggPlatform, deviceId: String): File =
        File(coverDir(context), "${platform.id}_${safeId(deviceId)}.jpg")

    /** 告警缩略图缓存目录（filesDir/aggmonitor/thumbs）。 */
    fun thumbDir(context: Context): File =
        File(context.applicationContext.filesDir, "aggmonitor/thumbs").apply { mkdirs() }

    /** 取指定告警消息缩略图缓存文件（不保证已存在）。 */
    fun thumbFile(context: Context, platform: AggPlatform, msgId: String): File =
        File(thumbDir(context), "${platform.id}_${safeId(msgId)}.jpg")
}
