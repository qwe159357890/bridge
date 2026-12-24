package my.bridge.com.player

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import my.bridge.com.core.common.DiagLog
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.locks.ReentrantLock

/**
 * 播放器本地数据仓库。
 *
 * 负责设置、串流列表、观看历史三类需要落盘的小数据，统一使用 SharedPreferences + JSON，
 * 与 Bridge 其他模块的存储习惯一致，不额外引入数据库。
 */
object PlayerStore {

    private const val TAG = "播放器存储"
    private const val PREFS_NAME = "bridge_player_store"
    private const val KEY_SETTINGS = "settings_json"
    private const val KEY_STREAMS = "streams_json"
    private const val KEY_HISTORY = "history_json"
    private const val MAX_HISTORY = 120

    private val gson = Gson()
    private var appContext: Context? = null
    private val lock = ReentrantLock()

    private val _settings = MutableStateFlow(PlayerSettings())
    private val _streams = MutableStateFlow<List<PlayerStreamItem>>(emptyList())
    private val _history = MutableStateFlow<List<PlayerHistoryEntry>>(emptyList())

    /** 播放设置状态流。 */
    val settings: StateFlow<PlayerSettings> = _settings.asStateFlow()

    /** 串流地址状态流。 */
    val streams: StateFlow<List<PlayerStreamItem>> = _streams.asStateFlow()

    /** 观看历史状态流（最近观看在前）。 */
    val history: StateFlow<List<PlayerHistoryEntry>> = _history.asStateFlow()

    /**
     * 初始化数据仓库并读取磁盘数据，幂等。
     *
     * @param context 任意 Context，内部会转成 applicationContext
     */
    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext === app) return
        lock.lock()
        try {
            appContext = app
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _settings.value = runCatching {
                gson.fromJson(prefs.getString(KEY_SETTINGS, null), PlayerSettings::class.java)
            }.getOrNull() ?: PlayerSettings()
            val streamType = object : TypeToken<List<PlayerStreamItem>>() {}.type
            _streams.value = runCatching {
                gson.fromJson<List<PlayerStreamItem>>(prefs.getString(KEY_STREAMS, null), streamType)
            }.getOrNull() ?: emptyList()
            val historyType = object : TypeToken<List<PlayerHistoryEntry>>() {}.type
            _history.value = runCatching {
                gson.fromJson<List<PlayerHistoryEntry>>(prefs.getString(KEY_HISTORY, null), historyType)
            }.getOrNull() ?: emptyList()
        } finally {
            lock.unlock()
        }
        DiagLog.i(TAG, "初始化完成：串流 ${_streams.value.size} 条，历史 ${_history.value.size} 条")
    }

    /**
     * 更新播放设置并持久化。
     *
     * @param transform 基于旧设置生成新设置的变换函数
     */
    fun updateSettings(transform: (PlayerSettings) -> PlayerSettings) {
        lock.lock()
        try {
            val next = transform(_settings.value)
            if (next == _settings.value) return
            _settings.value = next
            persist(KEY_SETTINGS, gson.toJson(next))
        } finally {
            lock.unlock()
        }
    }

    /**
     * 新增或更新串流地址。
     *
     * @param target 已有条目，传 null 表示新建
     * @param name 名称
     * @param url 地址
     * @return 保存后的条目
     */
    fun saveStream(target: PlayerStreamItem?, name: String, url: String): PlayerStreamItem {
        lock.lock()
        try {
            val cleanName = name.trim().ifBlank { "未命名串流" }
            val cleanUrl = url.trim()
            val saved = if (target == null) {
                PlayerStreamItem(
                    id = (_streams.value.maxOfOrNull { it.id } ?: 0L) + 1L,
                    name = cleanName,
                    url = cleanUrl,
                )
            } else {
                target.copy(name = cleanName, url = cleanUrl)
            }
            val next = if (target == null) {
                _streams.value + saved
            } else {
                _streams.value.map { if (it.id == target.id) saved else it }
            }
            _streams.value = next
            persist(KEY_STREAMS, gson.toJson(next))
            return saved
        } finally {
            lock.unlock()
        }
    }

    /**
     * 删除若干串流地址。
     *
     * @param ids 待删除条目的 id 集合
     */
    fun deleteStreams(ids: Set<Long>) {
        if (ids.isEmpty()) return
        lock.lock()
        try {
            val next = _streams.value.filterNot { it.id in ids }
            if (next.size == _streams.value.size) return
            _streams.value = next
            persist(KEY_STREAMS, gson.toJson(next))
        } finally {
            lock.unlock()
        }
    }

    /**
     * 查找某条视频上次观看记录。
     *
     * @param item 视频条目
     * @return 历史记录，没有返回 null
     */
    fun findHistory(item: PlayerVideoItem): PlayerHistoryEntry? =
        _history.value.firstOrNull { it.videoId == item.id && it.source == item.source }

    /**
     * 记录一条观看历史。
     *
     * 观看不足 3 秒不记录；同一视频只保留一条并移到顶部；最多保留 120 条。
     *
     * @param item 视频条目
     * @param positionMs 当前播放位置
     * @param durationMs 当前总时长
     */
    fun recordHistory(item: PlayerVideoItem, positionMs: Long, durationMs: Long) {
        if (positionMs < MIN_HISTORY_POSITION_MS) return
        val duration = if (durationMs > 0L) durationMs else item.durationMs
        lock.lock()
        try {
            val entry = PlayerHistoryEntry(
                videoId = item.id,
                title = item.title,
                uri = item.uri,
                source = item.source,
                positionMs = positionMs,
                durationMs = duration,
                updatedAt = System.currentTimeMillis(),
                fileName = item.fileName,
                localPath = item.localPath,
                sizeBytes = item.sizeBytes,
                folderName = item.folderName,
                width = item.width,
                height = item.height,
                dateModified = item.dateModified,
            )
            val next = (listOf(entry) + _history.value.filterNot {
                it.videoId == item.id && it.source == item.source
            }).take(MAX_HISTORY)
            _history.value = next
            persist(KEY_HISTORY, gson.toJson(next))
        } finally {
            lock.unlock()
        }
    }

    /**
     * 删除单条观看历史。
     *
     * @param videoId 视频条目 id
     */
    fun removeHistory(videoId: String) {
        lock.lock()
        try {
            val next = _history.value.filterNot { it.videoId == videoId }
            if (next.size == _history.value.size) return
            _history.value = next
            persist(KEY_HISTORY, gson.toJson(next))
        } finally {
            lock.unlock()
        }
    }

    /**
     * 清空全部观看历史。
     */
    fun clearHistory() {
        lock.lock()
        try {
            if (_history.value.isEmpty()) return
            _history.value = emptyList()
            persist(KEY_HISTORY, "[]")
        } finally {
            lock.unlock()
        }
    }

    /**
     * 把 JSON 字符串写回 SharedPreferences。
     *
     * @param key 键名
     * @param value JSON 文本
     */
    private fun persist(key: String, value: String) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(key, value)
            ?.apply()
    }

    /** 观看历史的有效位置门槛：低于 3 秒不记录。 */
    const val MIN_HISTORY_POSITION_MS = 3_000L
}

/**
 * 本地视频库仓库。
 *
 * 通过 MediaStore 扫描全部视频，按视频扩展名白名单过滤，并把旋转角换算成展示宽高，
 * 避免竖屏拍摄的视频进入列表时先横向再纠正。扫描只在 IO 线程执行。
 */
object PlayerLocalRepo {

    private const val TAG = "播放器本地库"

    private val _videos = MutableStateFlow<List<PlayerVideoItem>>(emptyList())
    private val _scanning = MutableStateFlow(false)

    /** 本地视频状态流。 */
    val videos: StateFlow<List<PlayerVideoItem>> = _videos.asStateFlow()

    /** 是否正在扫描。 */
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /**
     * 扫描本地视频。
     *
     * @param context 上下文
     * @param silent 静默扫描不点亮刷新状态，用于进入页面自动加载
     * @return 扫描到的视频数量
     */
    suspend fun scan(context: Context, silent: Boolean = false): Int = withContext(Dispatchers.IO) {
        if (!silent) _scanning.value = true
        try {
            val found = queryMediaStore(context.applicationContext)
            if (found != _videos.value) {
                _videos.value = found
                DiagLog.i(TAG, "扫描完成：${found.size} 个视频")
            }
            found.size
        } catch (e: SecurityException) {
            DiagLog.w(TAG, "扫描被拒绝：${e.message}")
            _videos.value.size
        } catch (t: Throwable) {
            DiagLog.e(TAG, "扫描失败", t)
            _videos.value.size
        } finally {
            if (!silent) _scanning.value = false
        }
    }

    /**
     * 按文件夹分组本地视频。
     *
     * @param source 本地视频列表
     * @return 文件夹分组列表，组内视频保持原有顺序
     */
    fun folders(source: List<PlayerVideoItem>): List<PlayerFolderGroup> {
        return source.groupBy { it.folderKey.ifBlank { "root" } }
            .map { (key, list) ->
                PlayerFolderGroup(
                    key = key,
                    name = list.firstOrNull()?.folderName?.takeIf { it.isNotBlank() } ?: "未命名文件夹",
                    videos = list,
                )
            }
            .sortedByDescending { group -> group.videos.maxOfOrNull { it.dateModified } ?: 0L }
    }

    /**
     * 查询 MediaStore 视频表。
     *
     * @param context 应用上下文
     * @return 过滤后的视频列表
     */
    private fun queryMediaStore(context: Context): List<PlayerVideoItem> {
        val collection: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_MODIFIED)
            add(MediaStore.Video.Media.BUCKET_ID)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.ORIENTATION)
                add(MediaStore.Video.Media.DATE_TAKEN)
            }
        }.toTypedArray()
        val result = ArrayList<PlayerVideoItem>()
        val cursor: Cursor? = context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.Video.Media.DATE_MODIFIED} DESC",
        )
        cursor?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val dateIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
            val bucketIdIdx = c.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
            val bucketNameIdx = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val wIdx = c.getColumnIndex(MediaStore.Video.Media.WIDTH)
            val hIdx = c.getColumnIndex(MediaStore.Video.Media.HEIGHT)
            val dataIdx = c.getColumnIndex(MediaStore.Video.Media.DATA)
            val orientationIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.Video.Media.ORIENTATION)
            } else -1
            val takenIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN)
            } else -1
            while (c.moveToNext()) {
                val name = c.getString(nameIdx) ?: continue
                if (!PlayerFormats.isVideo(name)) continue
                val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                if (size <= 0L) continue
                val mediaId = c.getLong(idIdx)
                val data = if (dataIdx >= 0) c.getString(dataIdx) else null
                val contentUri = ContentUris.withAppendedId(collection, mediaId)
                val bucketId = if (bucketIdIdx >= 0 && !c.isNull(bucketIdIdx)) c.getString(bucketIdIdx) else null
                val bucketName = if (bucketNameIdx >= 0) c.getString(bucketNameIdx) else null
                val folderKey = bucketId ?: data?.substringBeforeLast('/', "") ?: ""
                val folderName = bucketName?.takeIf { it.isNotBlank() }
                    ?: data?.substringBeforeLast('/')?.substringAfterLast('/')
                    ?: ""
                val rawW = if (wIdx >= 0) c.getInt(wIdx) else 0
                val rawH = if (hIdx >= 0) c.getInt(hIdx) else 0
                val rotation = if (orientationIdx >= 0 && !c.isNull(orientationIdx)) {
                    c.getInt(orientationIdx)
                } else 0
                val swap = rotation % 180 != 0 && rawW > rawH
                val width = if (swap) rawH else rawW
                val height = if (swap) rawW else rawH
                val dateModified = if (dateIdx >= 0 && !c.isNull(dateIdx)) c.getLong(dateIdx) * 1000L else 0L
                val dateTaken = if (takenIdx >= 0 && !c.isNull(takenIdx)) c.getLong(takenIdx) else 0L
                val duration = if (durIdx >= 0 && !c.isNull(durIdx)) c.getLong(durIdx) else 0L
                result.add(
                    PlayerVideoItem(
                        id = "local:$mediaId",
                        title = PlayerFormats.stripExtension(name),
                        fileName = name,
                        uri = contentUri.toString(),
                        source = PlayerSource.LOCAL,
                        durationMs = duration,
                        sizeBytes = size,
                        dateModified = dateModified,
                        dateTaken = dateTaken,
                        folderName = folderName,
                        folderKey = folderKey,
                        width = width,
                        height = height,
                        localPath = data,
                    ),
                )
            }
        }
        return result
    }
}

/**
 * 视频缩略图加载器。
 *
 * 使用内存 LRU + 应用缓存目录二级缓存；首次加载优先走系统 [ContentResolver.loadThumbnail]
 * （API 29+ 由系统统一解码，速度快），低版本或失败时退回 [MediaMetadataRetriever]。
 * 所有解码在 IO 线程执行，UI 只订阅结果，避免滚动掉帧。
 */
object PlayerThumbnails {

    private const val TAG = "播放器缩略图"
    /** 内存中最多保留的缩略图张数，按条目淘汰。 */
    private const val MAX_MEMORY_COUNT = 64

    private val memory = LruCache<String, Bitmap>(MAX_MEMORY_COUNT)

    /**
     * 加载视频缩略图。
     *
     * @param context 应用上下文
     * @param item 视频条目
     * @param maxWidth 目标最大宽度
     * @return 缩略图位图；串流视频或加载失败返回 null
     */
    suspend fun load(context: Context, item: PlayerVideoItem, maxWidth: Int = 480): Bitmap? {
        if (item.source != PlayerSource.LOCAL) return null
        val key = item.id
        synchronized(memory) { memory.get(key) }?.let { return it }
        return withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val diskFile = File(File(app.cacheDir, "player_thumbs").apply { mkdirs() }, "${key.hashCode()}.jpg")
            var bitmap: Bitmap? = null
            if (diskFile.exists()) {
                bitmap = BitmapFactory.decodeFile(diskFile.absolutePath)
            }
            if (bitmap == null) {
                bitmap = decodeThumb(app, item, maxWidth)
                if (bitmap != null) {
                    runCatching {
                        FileOutputStream(diskFile).use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                        }
                    }.onFailure { DiagLog.w(TAG, "缩略图写盘失败：${it.message}") }
                }
            }
            if (bitmap != null) {
                synchronized(memory) { memory.put(key, bitmap) }
            }
            bitmap
        }
    }

    /**
     * 真正执行缩略图解码。
     *
     * @param context 应用上下文
     * @param item 视频条目
     * @param maxWidth 目标最大宽度
     * @return 解码结果
     */
    private fun decodeThumb(context: Context, item: PlayerVideoItem, maxWidth: Int): Bitmap? {
        val uri = Uri.parse(item.uri)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val loaded = runCatching {
                context.contentResolver.loadThumbnail(
                    uri,
                    Size(maxWidth, maxWidth * 9 / 16),
                    null,
                )
            }.getOrNull()
            if (loaded != null) return loaded
        }
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.scheme == "content") {
                retriever.setDataSource(context, uri)
            } else {
                val path = item.localPath ?: uri.path ?: return null
                retriever.setDataSource(path)
            }
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime()
                ?: return null
            val width = frame.width.coerceAtLeast(1)
            if (width > maxWidth) {
                val height = (frame.height * maxWidth / width).coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(frame, maxWidth, height, true)
                if (scaled !== frame) frame.recycle()
                scaled
            } else {
                frame
            }
        } catch (t: Throwable) {
            DiagLog.w(TAG, "缩略图解码失败：${item.title} ${t.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 清理全部缩略图缓存。
     *
     * @param context 应用上下文
     */
    fun clear(context: Context) {
        synchronized(memory) { memory.evictAll() }
        runCatching { File(context.cacheDir, "player_thumbs").deleteRecursively() }
    }
}
