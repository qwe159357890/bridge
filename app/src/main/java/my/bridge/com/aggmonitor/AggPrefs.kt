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
    private const val KEY_AUDIO_ENHANCE = "audio_enhance_level"
    private const val KEY_REFRESH_THROTTLE_SEC = "refresh_throttle_sec"
    private const val KEY_DEVICE_VIEW_MODE = "device_view_mode"
    private const val KEY_SHOT_DIR_URI = "shot_dir_uri"
    private const val KEY_RECORD_DIR_URI = "record_dir_uri"
    private const val CRED_PREFIX = "cred_"
    private const val KEY_XIAOYI_AUTH_RESET = "xiaoyi_auth_reset_v1"

    /** 内部：取 SharedPreferences。 */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    /**
     * 首次启动预置六平台默认账号凭据与参考客户端昵称映射（仅补缺失项，不覆盖用户自定义）。
     */
    fun seedDefaultsIfMissing(context: Context) {
        val prefs = sp(context)
        AggPlatform.entries.forEach { p ->
            val key = CRED_PREFIX + p.id
            if (!prefs.contains(key)) {
                saveCred(context, p, AggDefaults.cred(p))
            }
        }
        // v0.3.057 一次性清理小翼旧静态 ehomeToken/缓存，强制走 189 账密登录自动获取并验证链路
        if (!prefs.getBoolean(KEY_XIAOYI_AUTH_RESET, false)) {
            val cur = loadCred(context, AggPlatform.XIAOYI).toMutableMap()
            listOf(
                "ehomeToken", "ehomeExpireAt", "ehomeRefreshToken",
                "ehomeRefreshExpireAt", "ehomeLastFailMs",
            ).forEach { cur.remove(it) }
            saveCred(context, AggPlatform.XIAOYI, cur)
            prefs.edit().putBoolean(KEY_XIAOYI_AUTH_RESET, true).apply()
        }
        seedNicknamesIfMissing(context)
    }

    /** 补入参考客户端的昵称映射（已有同名键保留用户设置，仅补缺失项）。 */
    private fun seedNicknamesIfMissing(context: Context) {
        val raw = sp(context).getString(KEY_NICKNAMES, null)
        val root = runCatching { if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw) }
            .getOrDefault(JSONObject())
        var changed = false
        AggDefaults.NICKNAMES.forEach { (platform, mapping) ->
            val plat = root.optJSONObject(platform.id) ?: JSONObject()
            mapping.forEach { (deviceId, nick) ->
                if (!plat.has(deviceId) || plat.optString(deviceId).isBlank()) {
                    plat.put(deviceId, nick)
                    changed = true
                }
            }
            root.put(platform.id, plat)
        }
        if (changed) {
            sp(context).edit().putString(KEY_NICKNAMES, root.toString()).apply()
        }
    }

    /** 读取指定平台的凭据字典（缺失时回退内置默认凭据，损坏返回空字典按未配置处理）。 */
    fun loadCred(context: Context, platform: AggPlatform): Map<String, String> {
        val raw = sp(context).getString(CRED_PREFIX + platform.id, null)
            ?: return AggDefaults.cred(platform)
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

    /** 读取在线状态刷新节流时长（秒，默认 60，范围 10~600）。 */
    fun refreshThrottleSec(context: Context): Int =
        sp(context).getInt(KEY_REFRESH_THROTTLE_SEC, 60).coerceIn(10, 600)

    /** 保存在线状态刷新节流时长（秒，自动夹取到 10~600）。 */
    fun saveRefreshThrottleSec(context: Context, sec: Int) {
        sp(context).edit().putInt(KEY_REFRESH_THROTTLE_SEC, sec.coerceIn(10, 600)).apply()
    }

    /** 读取音频增强降噪档位（0=关闭 1=低 2=中 3=高，默认中）。 */
    fun audioEnhanceLevel(context: Context): Int =
        sp(context).getInt(KEY_AUDIO_ENHANCE, AudioEnhanceLevels.MEDIUM)
            .coerceIn(AudioEnhanceLevels.OFF, AudioEnhanceLevels.HIGH)

    /** 保存音频增强降噪档位。 */
    fun saveAudioEnhanceLevel(context: Context, level: Int) {
        val safe = level.coerceIn(AudioEnhanceLevels.OFF, AudioEnhanceLevels.HIGH)
        sp(context).edit().putInt(KEY_AUDIO_ENHANCE, safe).apply()
    }

    /** 读取设置页选择的截图存放目录 URI（未选择返回 null，使用默认目录）。 */
    fun shotDirUri(context: Context): String? =
        sp(context).getString(KEY_SHOT_DIR_URI, null)?.takeIf { it.isNotBlank() }

    /** 保存/清除截图存放目录 URI（传 null 或空串恢复默认目录）。 */
    fun saveShotDirUri(context: Context, uri: String?) {
        if (uri.isNullOrBlank()) {
            sp(context).edit().remove(KEY_SHOT_DIR_URI).apply()
        } else {
            sp(context).edit().putString(KEY_SHOT_DIR_URI, uri).apply()
        }
    }

    /** 读取设置页选择的录像存放目录 URI（未选择返回 null，使用默认目录）。 */
    fun recordDirUri(context: Context): String? =
        sp(context).getString(KEY_RECORD_DIR_URI, null)?.takeIf { it.isNotBlank() }

    /** 保存/清除录像存放目录 URI（传 null 或空串恢复默认目录）。 */
    fun saveRecordDirUri(context: Context, uri: String?) {
        if (uri.isNullOrBlank()) {
            sp(context).edit().remove(KEY_RECORD_DIR_URI).apply()
        } else {
            sp(context).edit().putString(KEY_RECORD_DIR_URI, uri).apply()
        }
    }

    /** 读取设备页视图模式（"grid"=网格每行2个（默认），"list"=列表每行1个；跨进程/重启持久化）。 */
    fun deviceViewMode(context: Context): String =
        if (sp(context).getString(KEY_DEVICE_VIEW_MODE, "grid") == "list") "list" else "grid"

    /** 保存设备页视图模式（写入 SharedPreferences 文件，重启 APP 后仍恢复上次选择）。 */
    fun saveDeviceViewMode(context: Context, mode: String) {
        val safe = if (mode == "list") "list" else "grid"
        sp(context).edit().putString(KEY_DEVICE_VIEW_MODE, safe).commit()
    }

    /** 读取指定摄像头的播放音量（0~1，未保存默认 1.0；按平台+设备ID 分开记忆）。 */
    fun playerVolume(context: Context, platform: AggPlatform, deviceId: String): Float =
        sp(context).getFloat(
            "player_volume_${platform.id}_${safeId(deviceId)}",
            1f,
        ).coerceIn(0f, 1f)

    /** 保存指定摄像头的播放音量（0~1，按平台+设备ID 分开记忆）。 */
    fun savePlayerVolume(context: Context, platform: AggPlatform, deviceId: String, volume: Float) {
        sp(context).edit()
            .putFloat("player_volume_${platform.id}_${safeId(deviceId)}", volume.coerceIn(0f, 1f))
            .apply()
    }

    /** 读取云台面板记忆位置（归一化 0~1；按平台+设备+横竖屏记忆，无记录返回 null）。 */
    fun ptzPanelPos(context: Context, platform: AggPlatform, deviceId: String, mode: String): Pair<Float, Float>? {
        val key = "ptz_panel_pos_${platform.id}_${safeId(deviceId)}_${if (mode == "landscape") "landscape" else "portrait"}"
        val raw = sp(context).getString(key, null) ?: return null
        return runCatching {
            val parts = raw.split(",")
            val rx = parts[0].trim().toFloat()
            val ry = parts[1].trim().toFloat()
            if (rx.isFinite() && ry.isFinite()) rx.coerceIn(0f, 1f) to ry.coerceIn(0f, 1f) else null
        }.getOrNull()
    }

    /** 保存云台面板位置（归一化 0~1，按平台+设备+横竖屏分别记忆，重启 APP 后恢复）。 */
    fun savePtzPanelPos(
        context: Context,
        platform: AggPlatform,
        deviceId: String,
        mode: String,
        rx: Float,
        ry: Float,
    ) {
        val key = "ptz_panel_pos_${platform.id}_${safeId(deviceId)}_${if (mode == "landscape") "landscape" else "portrait"}"
        sp(context).edit()
            .putString(key, "${rx.coerceIn(0f, 1f)},${ry.coerceIn(0f, 1f)}")
            .apply()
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

    /** 告警事件录像剪辑缓存目录（filesDir/aggmonitor/clips）。 */
    fun clipDir(context: Context): File =
        File(context.applicationContext.filesDir, "aggmonitor/clips").apply { mkdirs() }

    /** 取指定告警消息缩略图缓存文件（按统一缓存名，与预热器/台账同构）。 */
    fun msgCacheFile(context: Context, cacheName: String): File =
        File(thumbDir(context), "$cacheName.jpg")

    /** 取指定告警消息原图缓存文件（_big.jpg，缩略图同源或独立原图档）。 */
    fun msgBigCacheFile(context: Context, cacheName: String): File =
        File(thumbDir(context), "${cacheName}_big.jpg")

    // ---- 消息页筛选记忆（对齐参考项目 state.json 的 msg_filter_dev / msg_filter_type） ----

    /** 读取上次记住的消息设备筛选（格式 平台标识:设备ID；空串表示全部设备）。 */
    fun messageFilterDev(context: Context): String =
        sp(context).getString("msg_filter_dev", "") ?: ""

    /** 保存消息设备筛选。 */
    fun saveMessageFilterDev(context: Context, value: String) {
        sp(context).edit().putString("msg_filter_dev", value).apply()
    }

    /** 读取上次记住的消息类型筛选（tag；空串表示全部类型）。 */
    fun messageFilterType(context: Context): String =
        sp(context).getString("msg_filter_type", "") ?: ""

    /** 保存消息类型筛选。 */
    fun saveMessageFilterType(context: Context, value: String) {
        sp(context).edit().putString("msg_filter_type", value).apply()
    }

    /**
     * 消息列表显示名：自定义昵称优先，乔安双镜头按 uid#0/uid#1 去缀合并，其余回退原名。
     */
    fun messageDisplayName(
        context: Context,
        platform: AggPlatform,
        deviceId: String,
        original: String,
    ): String {
        // 乔安双镜头昵称合并：昵称键为 uid#0（球机）/ uid#1（枪机），消息 device_id 为裸 uid
        if (platform == AggPlatform.QIAOAN) {
            val base = deviceId.substringBefore("#")
            val n0 = nickname(context, platform, "$base#0")
            val n1 = nickname(context, platform, "$base#1")
            if (n0.isNotBlank() || n1.isNotBlank()) {
                val strip = { x: String -> Regex("[\\-\\s_]*(球机|枪机)$").replace(x, "") }
                val s0 = strip(n0)
                val s1 = strip(n1)
                return when {
                    n0.isNotBlank() && n1.isNotBlank() ->
                        if (s0 == s1) s0 else "${s0.ifBlank { n0 }}/${s1.ifBlank { n1 }}"
                    s0.isNotBlank() -> s0
                    s1.isNotBlank() -> s1
                    else -> n0.ifBlank { n1 }
                }
            }
        }
        return displayName(context, platform, deviceId, original)
    }

    // ---- 自定义设备昵称（对齐参考项目 nicknames.py：键 = 平台 + 稳定设备标识） ----

    private const val KEY_NICKNAMES = "device_nicknames"

    /** 读取自定义昵称（未设置返回空串）。 */
    fun nickname(context: Context, platform: AggPlatform, deviceId: String): String {
        val raw = sp(context).getString(KEY_NICKNAMES, null) ?: return ""
        return runCatching {
            JSONObject(raw).optJSONObject(platform.id)?.optString(deviceId).orEmpty()
        }.getOrDefault("")
    }

    /** 设置/清除自定义昵称（空串 = 清除，恢复实际名称）。 */
    fun setNickname(context: Context, platform: AggPlatform, deviceId: String, nicknameIn: String) {
        val raw = sp(context).getString(KEY_NICKNAMES, null)
        val root = runCatching { if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw) }
            .getOrDefault(JSONObject())
        val plat = root.optJSONObject(platform.id) ?: JSONObject()
        val nick = nicknameIn.trim()
        if (nick.isNotEmpty()) {
            plat.put(deviceId, nick)
        } else {
            plat.remove(deviceId)
        }
        root.put(platform.id, plat)
        sp(context).edit().putString(KEY_NICKNAMES, root.toString()).apply()
    }

    /** 清洗名称文本：去首尾空白，并把常见占位符（-、—、--、null 等）视为空串。 */
    fun cleanName(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || s == "-" || s == "—" || s == "--" || s.equals("null", ignoreCase = true)) return ""
        return s
    }

    /** 设备显示名：自定义昵称优先，其次原名，再兜底设备 ID（对齐参考项目 display_name）。 */
    fun displayName(context: Context, platform: AggPlatform, deviceId: String, original: String): String {
        val nick = cleanName(nickname(context, platform, deviceId))
        return nick.ifBlank { cleanName(original).ifBlank { deviceId } }
    }

    // ---- GST nhe 会话缓存（对齐参考项目 session_cache.json：防频繁重登顶掉手机 App） ----

    private const val KEY_GST_NHE = "gst_nhe_cache"

    /** 读取 GST nhe 会话缓存（缺失/损坏返回 null）。 */
    fun gstNheCache(context: Context): JSONObject? {
        val raw = sp(context).getString(KEY_GST_NHE, null) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    /** 保存 GST nhe 会话缓存（token/refreshToken/expireAt/unifiedId）。 */
    fun saveGstNheCache(context: Context, obj: JSONObject) {
        sp(context).edit().putString(KEY_GST_NHE, obj.toString()).apply()
    }

    /** 清除 GST nhe 会话缓存（和家亲退出登录/换账号时调用）。 */
    fun clearGstNheCache(context: Context) {
        sp(context).edit().remove(KEY_GST_NHE).apply()
    }

    // ---- 和家亲设备识别结果持久化（SN -> 型号 / 云栈 / andlink 原始条目） ----

    private const val KEY_HEJIAQIN_META = "hejiaqin_device_meta"

    /** 读取和家亲设备识别元数据（重启后恢复型号与云栈判定，避免消息页误判 GST）。 */
    fun hejiaqinDeviceMeta(context: Context): JSONObject? {
        val raw = sp(context).getString(KEY_HEJIAQIN_META, null) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    /** 保存和家亲设备识别元数据。 */
    fun saveHejiaqinDeviceMeta(context: Context, obj: JSONObject) {
        sp(context).edit().putString(KEY_HEJIAQIN_META, obj.toString()).apply()
    }

    /** 清除和家亲设备识别元数据（退出登录/换账号时调用）。 */
    fun clearHejiaqinDeviceMeta(context: Context) {
        sp(context).edit().remove(KEY_HEJIAQIN_META).apply()
    }
}
