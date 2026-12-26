package my.bridge.com.whitenoise

import android.content.Context
import android.content.SharedPreferences

import com.google.gson.Gson

import my.bridge.com.core.common.DiagLog

/** 从本地恢复的混音配置（已校验过滤）。 */
data class WhiteNoiseLoadedMix(
    /** 声场声音列表。 */
    val items: List<MixItem>,
    /** 总音量（0~1）。 */
    val masterVolume: Float,
    /** 是否静音。 */
    val muted: Boolean,
    /** 是否开启漂移。 */
    val drift: Boolean,
    /** 上次选中的场景标识。 */
    val sceneId: String,
)

/**
 * 白噪音本地持久化（SharedPreferences + Gson JSON）。
 *
 * 仅保存用户产生的状态：当前声场（声音与坐标）、总音量/静音/漂移、当前场景标识、
 * 自定义场景列表（最多 12 个）与通知权限询问标记；播放状态与定时结束时间不持久化。
 * 加载时对未知声音标识、重复标识、非法坐标做过滤与裁剪，避免脏数据导致崩溃。
 */
object WhiteNoisePrefs {

    private const val TAG = "白噪音存储"
    private const val PREF_NAME = "whitenoise_prefs"
    private const val KEY_MIX = "mix_json"
    private const val KEY_MY_SCENES = "my_scenes_json"
    private const val KEY_NOTIFY_ASKED = "notify_permission_asked"

    private val gson = Gson()

    /** 持久化用声场条目（字段全部可空，兼容旧数据/Gson 反序列化细节）。 */
    private data class SavedItem(
        /** 声音标识。 */
        val id: String? = null,
        /** 横坐标。 */
        val x: Float? = null,
        /** 纵坐标。 */
        val y: Float? = null,
    )

    /** 持久化用混音配置。 */
    private data class SavedMix(
        /** 声场声音列表。 */
        val items: List<SavedItem>? = null,
        /** 总音量。 */
        val masterVolume: Float? = null,
        /** 是否静音。 */
        val muted: Boolean? = null,
        /** 是否开启漂移。 */
        val drift: Boolean? = null,
        /** 当前场景标识。 */
        val sceneId: String? = null,
    )

    /** 持久化用自定义场景。 */
    private data class SavedScene(
        /** 场景标识。 */
        val id: String? = null,
        /** 场景名称。 */
        val name: String? = null,
        /** 声场声音列表。 */
        val items: List<SavedItem>? = null,
    )

    // 获取偏好存储实例
    /**
     * 获取白噪音偏好存储实例
     *
     * @param context 任意上下文（内部使用 applicationContext）
     * @return SharedPreferences 实例
     */
    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    // 读取混音配置
    /**
     * 读取上次保存的混音配置并做合法性校验
     *
     * @param context 任意上下文
     * @return 已校验的混音配置；从未保存或解析失败返回 null
     */
    fun loadMix(context: Context): WhiteNoiseLoadedMix? {
        val raw = sp(context).getString(KEY_MIX, "") ?: ""
        if (raw.isBlank()) return null
        return runCatching {
            val saved = gson.fromJson(raw, SavedMix::class.java) ?: return null
            val items = sanitizeItems(saved.items)
            val volume = (saved.masterVolume ?: WhiteNoiseModels.DEFAULT_VOLUME).takeIf { it.isFinite() }
                ?.coerceIn(0f, 1f) ?: WhiteNoiseModels.DEFAULT_VOLUME
            val sceneId = saved.sceneId?.trim().orEmpty()
            WhiteNoiseLoadedMix(
                items = items,
                masterVolume = volume,
                muted = saved.muted ?: false,
                drift = saved.drift ?: false,
                sceneId = sceneId,
            )
        }.onFailure {
            DiagLog.w(TAG, "[存储] 读取混音配置失败：${it.message}")
        }.getOrNull()
    }

    // 保存混音配置
    /**
     * 保存当前混音配置到本地
     *
     * @param context 任意上下文
     * @param items 声场声音列表
     * @param masterVolume 总音量（0~1）
     * @param muted 是否静音
     * @param drift 是否开启漂移
     * @param sceneId 当前场景标识
     */
    fun saveMix(
        context: Context,
        items: List<MixItem>,
        masterVolume: Float,
        muted: Boolean,
        drift: Boolean,
        sceneId: String,
    ) {
        runCatching {
            val saved = SavedMix(
                items = items.map { SavedItem(it.id, it.x, it.y) },
                masterVolume = masterVolume,
                muted = muted,
                drift = drift,
                sceneId = sceneId,
            )
            sp(context).edit().putString(KEY_MIX, gson.toJson(saved)).apply()
        }.onFailure {
            DiagLog.w(TAG, "[存储] 保存混音配置失败：${it.message}")
        }
    }

    // 读取自定义场景
    /**
     * 读取自定义场景列表并做合法性校验（最多 12 个、名称截断 16 字）
     *
     * @param context 任意上下文
     * @return 自定义场景列表；从未保存或解析失败返回空列表
     */
    fun loadMyScenes(context: Context): List<WhiteNoiseScene> {
        val raw = sp(context).getString(KEY_MY_SCENES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = gson.fromJson(raw, Array<SavedScene>::class.java) ?: return emptyList()
            val result = ArrayList<WhiteNoiseScene>()
            val seenIds = HashSet<String>()
            for (saved in array) {
                if (saved == null) continue
                val id = saved.id?.trim().orEmpty()
                val name = saved.name?.trim().orEmpty().take(WhiteNoiseModels.MAX_SCENE_NAME)
                if (id.isEmpty() || name.isEmpty()) continue
                if (!seenIds.add(id)) continue
                val items = sanitizeItems(saved.items)
                if (items.isEmpty()) continue
                result.add(
                    WhiteNoiseScene(
                        id = id,
                        name = name,
                        subtitle = WhiteNoiseModels.summarizeItems(items),
                        items = items,
                        builtIn = false,
                        emoji = "✨",
                    ),
                )
                if (result.size >= WhiteNoiseModels.MAX_MY_SCENES) break
            }
            result
        }.onFailure {
            DiagLog.w(TAG, "[存储] 读取自定义场景失败：${it.message}")
        }.getOrDefault(emptyList())
    }

    // 保存自定义场景
    /**
     * 保存自定义场景列表到本地
     *
     * @param context 任意上下文
     * @param scenes 自定义场景列表
     */
    fun saveMyScenes(context: Context, scenes: List<WhiteNoiseScene>) {
        runCatching {
            val saved = scenes.take(WhiteNoiseModels.MAX_MY_SCENES).map { scene ->
                SavedScene(
                    id = scene.id,
                    name = scene.name,
                    items = scene.items.map { SavedItem(it.id, it.x, it.y) },
                )
            }
            sp(context).edit().putString(KEY_MY_SCENES, gson.toJson(saved)).apply()
        }.onFailure {
            DiagLog.w(TAG, "[存储] 保存自定义场景失败：${it.message}")
        }
    }

    // 读取通知权限询问标记
    /**
     * 是否已询问过通知权限（Android 13+ 只主动询问一次）
     *
     * @param context 任意上下文
     * @return 已询问返回 true
     */
    fun loadNotifyPermissionAsked(context: Context): Boolean {
        return sp(context).getBoolean(KEY_NOTIFY_ASKED, false)
    }

    // 保存通知权限询问标记
    /**
     * 记录已询问过通知权限
     *
     * @param context 任意上下文
     */
    fun saveNotifyPermissionAsked(context: Context) {
        sp(context).edit().putBoolean(KEY_NOTIFY_ASKED, true).apply()
    }

    // 校验并清洗声场条目
    /**
     * 校验声场条目：过滤未知/重复声音与非法坐标，坐标裁剪到单位圆内，数量不超过 16
     *
     * @param raw 持久化条目列表
     * @return 清洗后的声场条目列表
     */
    private fun sanitizeItems(raw: List<SavedItem>?): List<MixItem> {
        if (raw == null) return emptyList()
        val result = ArrayList<MixItem>()
        val seen = HashSet<String>()
        for (entry in raw) {
            if (entry == null) continue
            val id = entry.id?.trim().orEmpty()
            if (!WhiteNoiseModels.isValidSound(id)) continue
            if (!seen.add(id)) continue
            val x = entry.x ?: 0f
            val y = entry.y ?: 0f
            if (!x.isFinite() || !y.isFinite()) continue
            val (cx, cy) = WhiteNoiseModels.clampToField(x, y)
            result.add(MixItem(id, cx, cy))
            if (result.size >= WhiteNoiseModels.MAX_TRACKS) break
        }
        return result
    }
}
