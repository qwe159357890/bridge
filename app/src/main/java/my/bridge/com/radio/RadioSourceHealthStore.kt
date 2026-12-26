package my.bridge.com.radio

import java.io.File
import java.util.Locale

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

import my.bridge.com.core.common.DiagLog

/**
 * 流源健康与测速缓存（持久化到本地 JSON）。
 *
 * 记录每个流源 2 分钟失败窗口、最近成功时间、最近失败原因与首字节延迟，
 * 重启后仍能按健康度排序与优先选择备用源；容量上限 200 条，自动裁剪最旧记录。
 */
object RadioSourceHealthStore {

    private const val TAG = "收音机源健康"
    private const val DIR_NAME = "radio"
    private const val FILE_NAME = "source_health.json"
    private const val FAILURE_WINDOW_MS = 120_000L
    private const val FAILURE_THRESHOLD = 2
    private const val MAX_ENTRIES = 200

    /**
     * 单个流源的健康记录。
     *
     * @param url 流源地址
     * @param fails 2 分钟窗口内的失败时间戳（毫秒）
     * @param lastSuccessAt 最近成功时间（毫秒）
     * @param lastFailAt 最近失败时间（毫秒）
     * @param lastReason 最近失败原因
     * @param latencyMs 最近测速延迟（毫秒，-1 表示未知）
     */
    data class Record(
        val url: String,
        var fails: MutableList<Long>,
        var lastSuccessAt: Long,
        var lastFailAt: Long,
        var lastReason: String,
        var latencyMs: Int,
    )

    private var appContext: Context? = null
    private val records = HashMap<String, Record>()
    private var loaded = false

    // 配置文件
    /**
     * 获取源健康缓存文件
     *
     * @param context 应用上下文
     * @return JSON 文件
     */
    private fun fileOf(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, FILE_NAME)
    }

    // 初始化加载
    /**
     * 绑定上下文并加载持久化健康记录（幂等）
     *
     * @param context 应用上下文
     */
    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext != null && loaded) return
        appContext = app
        synchronized(this) {
            if (loaded) return
            loaded = true
            val file = fileOf(app)
            if (!file.isFile) return
            runCatching {
                val root = JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
                val obj = root.getAsJsonObject("records") ?: return
                obj.entrySet().forEach { (url, value) ->
                    if (!value.isJsonObject) return@forEach
                    val item = value.asJsonObject
                    val fails = ArrayList<Long>()
                    item.getAsJsonArray("fails")?.forEach { el ->
                        if (el.isJsonPrimitive) {
                            runCatching { el.asLong }.getOrNull()?.let { fails.add(it) }
                        }
                    }
                    records[url] = Record(
                        url = url,
                        fails = fails,
                        lastSuccessAt = item.get("lastSuccessAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
                        lastFailAt = item.get("lastFailAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L,
                        lastReason = item.get("lastReason")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                        latencyMs = item.get("latencyMs")?.takeIf { it.isJsonPrimitive }?.asInt ?: -1,
                    )
                }
                records.values.forEach { prune(it) }
                DiagLog.i(TAG, "[健康] 已加载 ${records.size} 条流源健康记录")
            }.onFailure {
                DiagLog.w(TAG, "[健康] 读取失败，忽略缓存：${it.message}")
            }
        }
    }

    // 清理单条过期失败
    /**
     * 清理单条记录 2 分钟窗口之外的失败时间戳
     *
     * @param record 健康记录
     */
    private fun prune(record: Record) {
        val cutoff = System.currentTimeMillis() - FAILURE_WINDOW_MS
        record.fails.removeAll { it < cutoff }
    }

    // 判断流源是否不健康
    /**
     * 判断流源在失败窗口内是否超过失败阈值
     *
     * @param url 流源地址
     * @return 不健康返回 true
     */
    fun isUnhealthy(url: String): Boolean {
        if (url.isBlank()) return true
        val record = records[url] ?: return false
        prune(record)
        return record.fails.size > FAILURE_THRESHOLD
    }

    // 记录流源失败
    /**
     * 记录一次流源失败并持久化
     *
     * @param url 流源地址
     * @param reason 失败原因
     */
    fun recordFailure(url: String, reason: String) {
        if (url.isBlank()) return
        val now = System.currentTimeMillis()
        val record = records.getOrPut(url) { Record(url, ArrayList(), 0L, 0L, "", -1) }
        prune(record)
        record.fails.add(now)
        record.lastFailAt = now
        record.lastReason = reason.take(120)
        DiagLog.w(TAG, "[健康] 失败记录：${url.take(72)} → 2 分钟内 ${record.fails.size} 次（$reason）")
        save()
    }

    // 记录流源成功
    /**
     * 记录一次流源成功（清空失败窗口并更新延迟）
     *
     * @param url 流源地址
     * @param latencyMs 首字节延迟（毫秒，未知传 -1）
     */
    fun recordSuccess(url: String, latencyMs: Int = -1) {
        if (url.isBlank()) return
        val now = System.currentTimeMillis()
        val record = records.getOrPut(url) { Record(url, ArrayList(), 0L, 0L, "", -1) }
        record.fails.clear()
        record.lastSuccessAt = now
        if (latencyMs >= 0) record.latencyMs = latencyMs
        save()
    }

    // 取流源延迟
    /**
     * 读取流源最近测速延迟
     *
     * @param url 流源地址
     * @return 延迟（毫秒）；未知返回 null
     */
    fun latencyOf(url: String): Int? {
        val value = records[url]?.latencyMs ?: -1
        return if (value >= 0) value else null
    }

    // 清空全部缓存
    /**
     * 清空全部健康与测速缓存（管理面板调用）
     */
    fun clearAll() {
        records.clear()
        appContext?.let { ctx ->
            runCatching { fileOf(ctx).delete() }
        }
        DiagLog.i(TAG, "[健康] 已清空测速与源健康缓存")
    }

    // 持久化健康记录
    /**
     * 将当前健康记录原子写入本地 JSON
     */
    private fun save() {
        val ctx = appContext ?: return
        runCatching {
            val sorted = records.values.sortedByDescending { maxOf(it.lastFailAt, it.lastSuccessAt) }
            if (sorted.size > MAX_ENTRIES) {
                sorted.drop(MAX_ENTRIES).forEach { records.remove(it.url) }
            }
            val obj = JsonObject()
            records.forEach { (url, record) ->
                val item = JsonObject()
                val fails = JsonArray()
                record.fails.forEach { fails.add(it) }
                item.add("fails", fails)
                item.addProperty("lastSuccessAt", record.lastSuccessAt)
                item.addProperty("lastFailAt", record.lastFailAt)
                item.addProperty("lastReason", record.lastReason)
                item.addProperty("latencyMs", record.latencyMs)
                obj.add(url, item)
            }
            val root = JsonObject()
            root.addProperty("updatedAt", System.currentTimeMillis())
            root.add("records", obj)
            val file = fileOf(ctx)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            DiagLog.w(TAG, "[健康] 保存失败：${it.message}")
        }
    }

    // 格式化延迟文案
    /**
     * 格式化延迟展示文案
     *
     * @param latencyMs 延迟毫秒数
     * @return 展示文案（如 86ms / 超时）
     */
    fun formatLatency(latencyMs: Int): String =
        if (latencyMs < 0) "-- ms" else String.format(Locale.US, "%dms", latencyMs)
}
