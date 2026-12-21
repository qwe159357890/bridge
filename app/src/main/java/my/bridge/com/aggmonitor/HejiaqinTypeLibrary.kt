package my.bridge.com.aggmonitor

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

import my.bridge.com.core.common.DiagLog

private const val TYPE_LIB_TAG = "聚合监控[和家亲]"

/**
 * 和家亲官方设备类型库（hardware.db）加载器。
 *
 * 对齐参考项目 `client/platforms/hejiaqin_adapter.py` 的 `load_type_library()`：
 * 优先读取内置资源 `assets/hejiaqin_hardware.db` 的 `deviceType` 表（3885 条，字段完整），
 * 首次使用时复制到应用私有目录再以只读方式打开 SQLite，并在内存中缓存结果。
 */
object HejiaqinTypeLibrary {

    private const val ASSET_NAME = "hejiaqin_hardware.db"

    /** 一条设备类型记录。 */
    data class Entry(
        val id: String,
        val name: String,
        val defaultName: String,
        val brand: String,
        val cloud: String,
        val protocol: String,
        val mainCategory: String,
        val subCategory: String,
    )

    /** 设备类型库加载结果（source 为来源说明，path 为实际数据文件路径）。 */
    data class Library(
        val source: String,
        val path: String,
        val entries: List<Entry>,
    )

    private val lock = Any()

    @Volatile
    private var cached: Library? = null

    /**
     * 加载设备类型库（内部缓存，仅首次读盘）。
     *
     * @param context 应用上下文
     * @return 类型库加载结果；失败返回空列表
     */
    fun load(context: Context): Library {
        synchronized(lock) {
            cached?.let { return it }
            val lib = runCatching { loadInternal(context.applicationContext) }.getOrElse { e ->
                DiagLog.w(TYPE_LIB_TAG, "[和家亲] 读取设备类型库失败：${e.message}")
                Library("", "", emptyList())
            }
            cached = lib
            DiagLog.i(
                TYPE_LIB_TAG,
                "[和家亲] 设备类型库已加载：来源=${lib.source} 条数=${lib.entries.size} 路径=${lib.path}",
            )
            return lib
        }
    }

    /**
     * 按设备类型 ID 查询官方类型库中的型号名称。
     *
     * @param context 应用上下文
     * @param typeId andlink 条目显式 type 字段（设备类型 ID）
     * @return 型号名称；未命中返回空串
     */
    fun lookupName(context: Context, typeId: String): String {
        val id = typeId.trim()
        if (id.isEmpty()) return ""
        val lib = runCatching { load(context) }.getOrNull() ?: return ""
        return lib.entries.firstOrNull { it.id == id }?.name.orEmpty()
    }

    /** 内部：复制 assets 数据库到私有目录并读取全部 deviceType 记录。 */
    private fun loadInternal(context: Context): Library {
        val dest = File(context.filesDir, ASSET_NAME)
        val assetSize = runCatching {
            context.assets.open(ASSET_NAME).use { it.available().toLong() }
        }.getOrDefault(-1L)
        val needCopy = !dest.exists() || dest.length() <= 0 ||
            (assetSize > 0 && dest.length() != assetSize)
        if (needCopy) {
            val tmp = File(context.filesDir, "$ASSET_NAME.tmp")
            context.assets.open(ASSET_NAME).use { ins ->
                tmp.outputStream().use { outs -> ins.copyTo(outs) }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            DiagLog.i(TYPE_LIB_TAG, "[和家亲] 设备类型库已从内置资源释放：${dest.absolutePath}（${dest.length()}B）")
        }
        val entries = mutableListOf<Entry>()
        val db = SQLiteDatabase.openDatabase(dest.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery(
                "select id, name, brandOwner, cloudName, deviceIoProtocol, " +
                    "mainCategoryId, subCategoryId from deviceType order by id",
                null,
            ).use { c ->
                while (c.moveToNext()) {
                    entries.add(
                        Entry(
                            id = c.getString(0).orEmpty(),
                            name = c.getString(1).orEmpty(),
                            defaultName = "",
                            brand = c.getString(2).orEmpty(),
                            cloud = c.getString(3).orEmpty(),
                            protocol = c.getString(4).orEmpty(),
                            mainCategory = c.getString(5).orEmpty(),
                            subCategory = c.getString(6).orEmpty(),
                        )
                    )
                }
            }
        } finally {
            runCatching { db.close() }
        }
        return Library(
            source = "hardware.db（App 本地类型库）",
            path = "内置资源 assets/$ASSET_NAME",
            entries = entries,
        )
    }
}
