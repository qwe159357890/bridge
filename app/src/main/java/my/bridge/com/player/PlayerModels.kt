package my.bridge.com.player

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 视频来源类型。
 *
 * 本地视频走 MediaStore / 文件 URI，串流视频走 http / https / rtsp / rtsps 地址。
 * 一期只支持这两类，SMB 局域网共享在后续阶段再接入。
 */
enum class PlayerSource { LOCAL, STREAM }

/**
 * 统一的视频条目。
 *
 * 本地文件与串流地址都归一成这一份结构，播放页、队列、历史记录、面包屑列表共用，
 * 避免每个入口各自拼一套字段。
 *
 * @param id 条目稳定标识：本地为 MediaStore 行 id，串流为原始地址
 * @param title 展示标题，已去掉扩展名
 * @param fileName 原始文件名
 * @param uri 播放地址：本地为 content:// 或 file://，串流为原始 URL
 * @param source 来源类型
 * @param durationMs 媒体时长（毫秒，列表扫描时能拿到就填）
 * @param sizeBytes 文件大小（字节）
 * @param dateModified 修改时间（毫秒）
 * @param dateTaken 拍摄/创建时间（毫秒，API 29+）
 * @param folderName 所在文件夹名称
 * @param folderKey 文件夹分组键
 * @param width 展示宽度（已按旋转角修正）
 * @param height 展示高度（已按旋转角修正）
 * @param localPath 本地文件真实路径，用于查找同目录外挂字幕与兜底播放
 * @param hasSubtitle 同目录是否存在同名外挂字幕
 */
data class PlayerVideoItem(
    val id: String,
    val title: String,
    val fileName: String,
    val uri: String,
    val source: PlayerSource = PlayerSource.LOCAL,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val dateModified: Long = 0L,
    val dateTaken: Long = 0L,
    val folderName: String = "",
    val folderKey: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val localPath: String? = null,
    val hasSubtitle: Boolean = false,
)

/**
 * 本地视频文件夹分组。
 *
 * @param key 文件夹分组键
 * @param name 文件夹显示名
 * @param videos 该文件夹下的视频列表
 */
data class PlayerFolderGroup(
    val key: String,
    val name: String,
    val videos: List<PlayerVideoItem>,
)

/**
 * 串流地址条目。
 *
 * @param id 自增主键
 * @param name 用户起的名字
 * @param url 完整播放地址
 */
data class PlayerStreamItem(
    val id: Long,
    val name: String,
    val url: String,
)

/**
 * 观看历史条目。
 *
 * 自己保存一份元信息快照，保证文件被移动或媒体库行号变化后历史页仍能显示标题、
 * 时长、封面占位与上次进度。
 *
 * @param videoId 对应 [PlayerVideoItem.id]
 * @param title 标题快照
 * @param uri 播放地址快照
 * @param source 来源类型快照
 * @param positionMs 上次播放位置（毫秒）
 * @param durationMs 视频总时长（毫秒）
 * @param updatedAt 最近观看时间（毫秒时间戳）
 * @param fileName 文件名快照
 * @param localPath 本地路径快照
 * @param sizeBytes 文件大小快照
 * @param folderName 文件夹名快照
 * @param width 视频宽度快照
 * @param height 视频高度快照
 * @param dateModified 修改时间快照
 */
data class PlayerHistoryEntry(
    val videoId: String,
    val title: String,
    val uri: String,
    val source: PlayerSource,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val fileName: String = "",
    val localPath: String? = null,
    val sizeBytes: Long = 0L,
    val folderName: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val dateModified: Long = 0L,
)

/**
 * 播放器设置。
 *
 * 所有字段都持久化在 SharedPreferences，设置页修改后立即生效。
 *
 * @param autoSubtitle 播放本地视频时自动加载同目录同名外挂字幕
 * @param rememberProgress 是否记忆上次播放进度
 * @param autoNext 播完当前视频后自动播放队列下一集
 * @param playMode 播放顺序：0 顺序 / 1 列表循环 / 2 单曲循环 / 3 随机
 * @param orientationMode 屏幕方向：0 自动随视频 / 1 跟随系统 / 2 始终竖屏 / 3 始终横屏
 * @param gridMode 本地视频默认以宫格还是列表展示
 * @param browseFolders 本地首页默认先显示文件夹还是铺平全部视频
 * @param sortKey 本地排序字段：date / name / duration / size
 * @param sortAscending 本地排序是否升序
 */
data class PlayerSettings(
    val autoSubtitle: Boolean = true,
    val rememberProgress: Boolean = true,
    val autoNext: Boolean = true,
    val playMode: Int = PlayerPlayModes.SEQUENCE,
    val orientationMode: Int = PlayerOrientModes.AUTO,
    val gridMode: Boolean = true,
    val browseFolders: Boolean = true,
    val sortKey: String = PlayerSortKeys.DATE,
    val sortAscending: Boolean = false,
)

/**
 * 播放顺序常量。
 */
object PlayerPlayModes {
    const val SEQUENCE = 0
    const val REPEAT_ALL = 1
    const val REPEAT_ONE = 2
    const val SHUFFLE = 3

    /**
     * 取播放顺序的中文名称。
     *
     * @param mode 播放顺序编号
     * @return 中文名称
     */
    fun label(mode: Int): String = when (mode) {
        REPEAT_ALL -> "列表循环"
        REPEAT_ONE -> "单曲循环"
        SHUFFLE -> "随机播放"
        else -> "顺序播放"
    }
}

/**
 * 屏幕方向设置常量。
 *
 * 播放入口默认仍为「自动（随视频）」；用户可改为跟随系统、始终竖屏或始终横屏。
 * 播放页内的手动旋转按钮只在当前视频上临时覆盖设置，切集后回到设置值。
 */
object PlayerOrientModes {
    const val AUTO = 0
    const val SYSTEM = 1
    const val PORTRAIT = 2
    const val LANDSCAPE = 3

    /**
     * 取屏幕方向模式的中文名称。
     *
     * @param mode 方向模式编号
     * @return 简洁中文名称
     */
    fun label(mode: Int): String = when (mode) {
        SYSTEM -> "跟随系统"
        PORTRAIT -> "竖屏"
        LANDSCAPE -> "横屏"
        else -> "自动"
    }
}

/**
 * 本地视频排序字段常量。
 */
object PlayerSortKeys {
    const val DATE = "date"
    const val NAME = "name"
    const val DURATION = "duration"
    const val SIZE = "size"

    /**
     * 取排序字段的中文名称。
     *
     * @param key 排序字段键
     * @return 中文名称
     */
    fun label(key: String): String = when (key) {
        NAME -> "按名称"
        DURATION -> "按时长"
        SIZE -> "按大小"
        else -> "按时间"
    }
}

/**
 * 播放器界面状态。
 *
 * 进度 [positionMs] 单独存放在 [PlayerPlayback.positionMs]，避免每 200ms 的进度刷新
 * 触发整页重组；这里只保留播放状态、队列、错误等低频变化字段。
 *
 * @param item 当前播放条目
 * @param playing 是否正在播放
 * @param buffering 是否处于重新缓冲
 * @param preparing 是否处于起播/切台等待首帧阶段
 * @param durationMs 当前媒体总时长
 * @param ended 是否已播放到结尾
 * @param error 播放错误文案
 * @param queueIndex 当前条目在队列中的下标
 * @param queueSize 队列总长度
 * @param playMode 当前使用的播放顺序
 * @param playbackRate 当前播放倍速
 * @param videoWidth 解码得到的视频宽度
 * @param videoHeight 解码得到的视频高度
 * @param muted 是否静音
 * @param orientationLock 手动朝向：0 自动 / 1 锁定横屏 / 2 锁定竖屏
 * @param resizeMode 画面比例模式：0 适应 / 1 填充 / 2 裁剪
 * @param subtitleEnabled 字幕总开关
 * @param subtitleName 当前字幕名称，空表示没有选中字幕
 * @param videoEffectLabel 当前特殊画面效果文案（本期只展示自动/无）
 */
data class PlayerPlaybackState(
    val item: PlayerVideoItem? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val preparing: Boolean = false,
    val durationMs: Long = 0L,
    val ended: Boolean = false,
    val error: String? = null,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val playMode: Int = PlayerPlayModes.SEQUENCE,
    val playbackRate: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val muted: Boolean = false,
    val orientationLock: Int = 0,
    val resizeMode: Int = 0,
    val subtitleEnabled: Boolean = true,
    val subtitleName: String = "",
    val videoEffectLabel: String = "原片",
)

/**
 * 视频与字幕格式、文本格式化工具。
 *
 * 视频白名单与接口诊断口径借鉴 MyPurePlayer，去掉其中已不支持 TS 系列的原因保持相同，
 * 字幕只保留 Media3 能直接解析的 SRT / ASS / SSA / VTT 四种。
 */
object PlayerFormats {

    /** 支持显示与播放的视频扩展名。 */
    val VIDEO_EXTS: Set<String> = hashSetOf(
        "mp4", "m4v", "mkv", "webm", "avi", "mov", "wmv", "flv", "f4v",
        "mpg", "mpeg", "mpe", "m2v", "m1v", "vob", "ogv", "ogm", "3gp", "3g2",
        "asf", "rm", "rmvb", "divx", "xvid", "dat", "mxf", "dv", "amv", "mj2",
        "mjpeg", "h264", "h265", "hevc", "vp9", "av1", "f4p", "wtv", "dvr-ms",
    )

    /** 支持自动发现与外挂加载的字幕扩展名。 */
    val SUBTITLE_EXTS: Set<String> = hashSetOf("srt", "ass", "ssa", "vtt")

    private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val shortDateTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    /**
     * 获取小写扩展名。
     *
     * @param name 文件名或路径
     * @return 不带点的小写扩展名；没有扩展名返回空串
     */
    fun extensionOf(name: String): String {
        val idx = name.lastIndexOf('.')
        if (idx <= 0 || idx == name.length - 1) return ""
        return name.substring(idx + 1).lowercase(Locale.ROOT)
    }

    /**
     * 判断文件名是否为支持的视频。
     *
     * @param name 文件名
     * @return 是否为视频
     */
    fun isVideo(name: String): Boolean = extensionOf(name) in VIDEO_EXTS

    /**
     * 判断文件名是否为支持的字幕。
     *
     * @param name 文件名
     * @return 是否为字幕
     */
    fun isSubtitle(name: String): Boolean = extensionOf(name) in SUBTITLE_EXTS

    /**
     * 去掉扩展名作为展示标题。
     *
     * @param name 文件名
     * @return 去掉末尾扩展名后的名称
     */
    fun stripExtension(name: String): String {
        val idx = name.lastIndexOf('.')
        return if (idx > 0) name.substring(0, idx) else name
    }

    /**
     * 取路径最后一段。
     *
     * @param path 文件路径或 URL
     * @return 最后一段名称
     */
    fun baseName(path: String): String {
        val clean = path.trimEnd('/', '\\')
        val idx = maxOf(clean.lastIndexOf('/'), clean.lastIndexOf('\\'))
        return if (idx >= 0) clean.substring(idx + 1) else clean
    }

    /**
     * 判断字幕是否与视频同名（前缀匹配）。
     *
     * 例如 `movie.mp4` 与 `movie.chs.srt`、`movie2.srt` 都算同名，
     * `other.mp4` 与 `movie.srt` 不算。
     *
     * @param videoName 视频文件名
     * @param subtitleName 字幕文件名
     * @return 是否匹配
     */
    fun matchesVideo(videoName: String, subtitleName: String): Boolean {
        val video = stripExtension(videoName).lowercase(Locale.ROOT)
        val subtitle = stripExtension(subtitleName).lowercase(Locale.ROOT)
        if (video.isEmpty()) return false
        return subtitle.startsWith(video)
    }

    /**
     * 计算候选字幕优先级。
     *
     * 完全同名优先，其次中文标记，再看数字序号，其余最后。
     *
     * @param videoName 视频文件名
     * @param subtitleName 字幕文件名
     * @return 数字越小优先级越高
     */
    fun subtitlePriority(videoName: String, subtitleName: String): Int {
        val base = stripExtension(subtitleName).lowercase(Locale.ROOT)
        val video = stripExtension(videoName).lowercase(Locale.ROOT)
        if (base == video) return 0
        if (listOf("chs", "chi", "zh", "zhcn", "sc", "simplified").any { base.endsWith(".$it") }) return 1
        val tail = base.removePrefix(video).trim('.', '_', '-')
        return if (tail.toIntOrNull() != null) 2 else 3
    }

    /**
     * 格式化播放时长。
     *
     * @param ms 毫秒数
     * @return `mm:ss` 或 `h:mm:ss`
     */
    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        if (ms < 1000L) return "00:01"
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%02d:%02d", m, s)
    }

    /**
     * 格式化文件大小。
     *
     * @param bytes 字节数
     * @return 带单位的可读大小
     */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var i = 0
        while (value >= 1024 && i < units.lastIndex) {
            value /= 1024
            i++
        }
        return if (i == 0) "${bytes} B" else String.format(Locale.ROOT, "%.1f %s", value, units[i])
    }

    /**
     * 格式化相对时间。
     *
     * @param timestamp 毫秒时间戳
     * @return 刚刚 / N 分钟前 / N 小时前 / N 天前 / 具体日期
     */
    fun formatAgo(timestamp: Long): String {
        val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        return when {
            diff < minute -> "刚刚"
            diff < hour -> "${diff / minute} 分钟前"
            diff < day -> "${diff / hour} 小时前"
            diff < 30 * day -> "${diff / day} 天前"
            else -> formatDate(timestamp)
        }
    }

    /**
     * 格式化完整日期时间。
     *
     * @param ms 毫秒时间戳
     * @return `yyyy-MM-dd HH:mm`
     */
    fun formatDateTime(ms: Long): String = synchronized(dateTimeFormat) { dateTimeFormat.format(Date(ms)) }

    /**
     * 格式化日期。
     *
     * @param ms 毫秒时间戳
     * @return `yyyy-MM-dd`
     */
    fun formatDate(ms: Long): String = synchronized(dateFormat) { dateFormat.format(Date(ms)) }

    /**
     * 格式化短日期时间。
     *
     * @param ms 毫秒时间戳
     * @return `MM-dd HH:mm`
     */
    fun formatShortDateTime(ms: Long): String = synchronized(shortDateTimeFormat) { shortDateTimeFormat.format(Date(ms)) }

    /**
     * 根据字幕扩展名映射 Media3 需要的 MIME 类型。
     *
     * @param fileName 字幕文件名
     * @return 字幕 MIME 类型
     */
    fun subtitleMimeOf(fileName: String): String = when (extensionOf(fileName)) {
        "ass", "ssa" -> "text/x-ssa"
        "vtt" -> "text/vtt"
        else -> "application/x-subrip"
    }
}
