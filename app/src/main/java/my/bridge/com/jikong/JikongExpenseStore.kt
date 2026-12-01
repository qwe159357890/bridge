package my.bridge.com.jikong

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条花费台账记录（花费统计页 v0.2.16x）。
 *
 * 录入语义：用户手动记录三轮车使用过程中的维修/保养花费（换轮胎、刹车等），
 * **不含充电**（充电花费在里程统计页按电费单价自动计算）。
 *
 * @param id      唯一 id（录入时刻毫秒 + 随机后缀），同步幂等键，录制后不变
 * @param ts      录入时刻（epoch 毫秒）
 * @param category 类别（[CATEGORIES] 预设之一：换轮胎/刹车/电池相关/电机控制器/其他）
 * @param amountY 金额（元，>0）
 * @param note    备注（可空：如「前轮真空胎」）
 * @param synced  是否已同步到服务端（false=待同步；服务端/MySQL 离线时保持 false 可重试）
 */
data class JkExpenseRecord(
    val id: String,
    val ts: Long,
    val category: String,
    val amountY: Float,
    val note: String,
    val synced: Boolean,
)

/**
 * 花费台账本地存储（SharedPreferences + org.json 数组，JikongStatsStore 同款范式）。
 *
 * 设计要点（与里程台账一致）：
 * - **本地为准**：录入永远成功（标 synced=false），服务端/MySQL 离线不丢数；
 * - **删除联动**：删「待同步」行仅删本地；删「已同步」行 → 本地删除 + record_id
 *   进待删除队列（墓碑），随下次同步上行（服务端软删 deleted=1）；
 * - 存量上限 [MAX_RECORDS]，超出丢最旧（台账有服务端留档兜底）；
 * - 花费记录与保护板连接无关，未连接时同样可录入（同步只依赖网络）。
 */
object JikongExpenseStore {

    private const val SP_NAME = "jikong_config"          // 与 JikongPrefs 同文件
    private const val KEY_RECORDS = "jikong_expense_records"
    private const val KEY_PENDING_DELETES = "jikong_expense_pending_deletes"

    /** 台账存量上限（超出丢最旧；服务端留档兜底）。 */
    const val MAX_RECORDS = 2000

    /** 预设类别（用户拍板：chips 单选录入，避免每次手打字；统计页按类别汇总）。 */
    val CATEGORIES = listOf("换轮胎", "刹车", "电池相关", "电机控制器", "其他")

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------------
    // 读取
    // ------------------------------------------------------------------

    /** 全部记录（按录入顺序，最旧在前）。解析失败静默清空重来（防脏数据卡死页面）。 */
    fun records(context: Context): List<JkExpenseRecord> {
        val raw = sp(context).getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                JkExpenseRecord(
                    id = o.getString("id"),
                    ts = o.getLong("ts"),
                    category = o.getString("category"),
                    amountY = (o.getDouble("amount")).toFloat(),
                    note = o.optString("note", ""),
                    synced = o.getBoolean("synced"),
                )
            }
        }.getOrElse { emptyList() }
    }

    /** 待同步记录（synced=false）。 */
    fun pendingSync(context: Context): List<JkExpenseRecord> =
        records(context).filter { !it.synced }

    /** 待删除墓碑（已同步后被本地删除的 record_id，等待上行）。 */
    fun pendingDeletes(context: Context): List<String> {
        val raw = sp(context).getString(KEY_PENDING_DELETES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrElse { emptyList() }
    }

    /** 未同步条数（记录 + 墓碑），驱动同步按钮可用性。 */
    fun unsyncedCount(context: Context): Int =
        pendingSync(context).size + pendingDeletes(context).size

    // ------------------------------------------------------------------
    // 写入
    // ------------------------------------------------------------------

    /** 追加一条记录（synced=false）。返回新记录。 */
    fun add(context: Context, category: String, amountY: Float, note: String): JkExpenseRecord {
        val list = records(context).toMutableList()
        val rec = JkExpenseRecord(
            id = "${System.currentTimeMillis()}_${(100..999).random()}",
            ts = System.currentTimeMillis(),
            category = category,
            amountY = amountY,
            note = note.trim(),
            synced = false,
        )
        list.add(rec)
        if (list.size > MAX_RECORDS) list.subList(0, list.size - MAX_RECORDS).clear()
        saveRecords(context, list)
        return rec
    }

    /**
     * 删除一条记录。
     * @return true = 该记录已同步过、需上行删除墓碑（调用方把它加入待删除队列）；
     *         false = 仅删本地即可。
     */
    fun delete(context: Context, id: String): Boolean {
        val list = records(context).toMutableList()
        val target = list.firstOrNull { it.id == id } ?: return false
        list.removeAll { it.id == id }
        saveRecords(context, list)
        return target.synced
    }

    /** 同步成功后翻转标记（仅置 synced=true，不动其它字段）。 */
    fun markSynced(context: Context, ids: List<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        saveRecords(context, records(context).map {
            if (it.id in idSet) it.copy(synced = true) else it
        })
    }

    /** 墓碑上行成功后清出待删除队列。 */
    fun markDeletesSynced(context: Context, ids: List<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        val remain = JSONArray()
        pendingDeletes(context).forEach { if (it !in idSet) remain.put(it) }
        sp(context).edit().putString(KEY_PENDING_DELETES, remain.toString()).apply()
    }

    /** 删除墓碑入队（删「已同步」行时调用）。 */
    fun enqueueDelete(context: Context, id: String) {
        val arr = JSONArray()
        pendingDeletes(context).forEach { arr.put(it) }
        arr.put(id)
        sp(context).edit().putString(KEY_PENDING_DELETES, arr.toString()).apply()
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private fun saveRecords(context: Context, list: List<JkExpenseRecord>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("ts", r.ts)
                    .put("category", r.category)
                    .put("amount", r.amountY.toDouble())
                    .put("note", r.note)
                    .put("synced", r.synced)
            )
        }
        sp(context).edit().putString(KEY_RECORDS, arr.toString()).apply()
    }
}
