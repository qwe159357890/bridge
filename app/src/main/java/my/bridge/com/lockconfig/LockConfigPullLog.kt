package my.bridge.com.lockconfig

import android.content.Context

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

import my.bridge.com.core.common.DiagLog

/** 板子拉取记录单条（时间/设备 ID/板子来源 IP/HTTP 状态码/是否找到/覆盖项数）。 */
data class PullRecord(
    val time: String = "",
    val deviceId: String = "",
    val boardIp: String = "",
    val status: Int = 0,
    val found: Boolean = false,
    val overrideCount: Int = 0,
)

/**
 * 板子拉取记录本地存储（按方案隔离：门锁沿用原 SharedPreferences 名，三轮车独立文件）。
 *
 * 每设备最多保留最近 100 条、总上限 500 条滚动截断，最新在前；
 * 由本地 HTTP 服务器在给板子返回响应之后写入，不依赖 Web 上报是否成功。
 */
object LockConfigPullLog {

    private const val PREFS_BASE = "bridge_lockconfig_pull_log"
    private const val KEY_RECORDS = "records"

    /** 单设备最多保留条数。 */
    const val MAX_PER_DEVICE = 100

    /** 全部设备合计最多保留条数。 */
    const val MAX_TOTAL = 500

    private val lock = Any()

    // 获取指定方案的 SharedPreferences（门锁后缀为空，沿用旧文件名）
    private fun prefs(context: Context, profile: LockConfigProfile) =
        context.applicationContext.getSharedPreferences(
            PREFS_BASE + profile.storageSuffix,
            Context.MODE_PRIVATE,
        )

    // 读取全部拉取记录（最新在前；损坏元素跳过）
    private fun readAllLocked(context: Context, profile: LockConfigProfile): MutableList<PullRecord> {
        val out = mutableListOf<PullRecord>()
        val raw = prefs(context, profile).getString(KEY_RECORDS, null) ?: return out
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return out
        if (!root.isJsonArray) return out
        for (el in root.asJsonArray) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            out.add(
                PullRecord(
                    time = o.get("time")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                    deviceId = o.get("device_id")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                    boardIp = o.get("board_ip")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                    status = o.get("status")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0,
                    found = o.get("found")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false,
                    overrideCount = o.get("override_count")
                        ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0,
                )
            )
        }
        return out
    }

    // 序列化并保存全部拉取记录（同步提交落盘）
    private fun writeAllLocked(context: Context, profile: LockConfigProfile, records: List<PullRecord>) {
        val arr = JsonArray()
        for (r in records) {
            val o = JsonObject()
            o.addProperty("time", r.time)
            o.addProperty("device_id", r.deviceId)
            o.addProperty("board_ip", r.boardIp)
            o.addProperty("status", r.status)
            o.addProperty("found", r.found)
            o.addProperty("override_count", r.overrideCount)
            arr.add(o)
        }
        prefs(context, profile).edit().putString(KEY_RECORDS, arr.toString()).commit()
    }

    // 追加一条拉取记录（最新在前，按每设备 100 条、总上限 500 条滚动截断）
    fun append(context: Context, profile: LockConfigProfile, record: PullRecord) {
        synchronized(lock) {
            val all = readAllLocked(context, profile)
            all.add(0, record)
            val trimmed = mutableListOf<PullRecord>()
            val perDevice = HashMap<String, Int>()
            for (r in all) {
                if (trimmed.size >= MAX_TOTAL) break
                val count = perDevice[r.deviceId] ?: 0
                if (count >= MAX_PER_DEVICE) continue
                perDevice[r.deviceId] = count + 1
                trimmed.add(r)
            }
            writeAllLocked(context, profile, trimmed)
        }
        DiagLog.i(
            "LockCfg",
            "[${profile.displayName}] 板子拉取记录：device_id=${record.deviceId} 板子IP=${record.boardIp.ifEmpty { "-" }} " +
                "状态=${record.status} 覆盖项=${record.overrideCount} 项",
        )
    }

    // 查询指定设备的拉取记录（最新在前）
    fun recordsFor(context: Context, profile: LockConfigProfile, deviceId: String): List<PullRecord> {
        synchronized(lock) {
            return readAllLocked(context, profile).filter { it.deviceId == deviceId }
        }
    }

    // 查询最近一条拉取记录（任意设备；无记录返回 null）
    fun latest(context: Context, profile: LockConfigProfile): PullRecord? {
        synchronized(lock) {
            return readAllLocked(context, profile).firstOrNull()
        }
    }

    // 清空该方案的全部本地拉取记录
    fun clear(context: Context, profile: LockConfigProfile) {
        synchronized(lock) {
            prefs(context, profile).edit().remove(KEY_RECORDS).commit()
        }
    }
}
