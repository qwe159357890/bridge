package my.bridge.com.aggmonitor

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 聚合监控告警消息本地存储（SQLite，独立于旧监控页与参考项目 Python 库）。
 *
 * 表结构：
 * - messages：以 (platform, device_id, msg_id) 为主键幂等落库；
 * - anchors：每设备增量水位线（last_ts 秒级时间戳）。
 *
 * 所有方法均为同步阻塞调用，调用方需在 IO 线程执行。
 */
object AggMessageStore {

    private const val DB_NAME = "agg_monitor_messages.db"
    private const val DB_VERSION = 1

    /** 轻量 SQLiteOpenHelper（仅两张表，无迁移历史）。 */
    private class Helper(context: Context) : SQLiteOpenHelper(
        context.applicationContext, DB_NAME, null, DB_VERSION
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS messages (" +
                    "platform TEXT NOT NULL, device_id TEXT NOT NULL, msg_id TEXT NOT NULL, " +
                    "start_ts INTEGER NOT NULL, start_time TEXT, tag TEXT, tag_name TEXT, " +
                    "thumbnail TEXT, nickname TEXT, " +
                    "PRIMARY KEY (platform, device_id, msg_id))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS anchors (" +
                    "platform TEXT NOT NULL, device_id TEXT NOT NULL, last_ts INTEGER NOT NULL, " +
                    "PRIMARY KEY (platform, device_id))"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_ts ON messages(start_ts DESC)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // 初版无升级逻辑
        }
    }

    /** 幂等写入一批消息，并抬升各设备水位线到该批最大 start_ts。 */
    fun saveMessages(context: Context, messages: List<AggMessage>) {
        if (messages.isEmpty()) return
        val db = Helper(context).writableDatabase
        try {
            db.beginTransaction()
            try {
                val anchorMax = mutableMapOf<Pair<AggPlatform, String>, Long>()
                for (m in messages) {
                    val cv = ContentValues().apply {
                        put("platform", m.platform.id)
                        put("device_id", m.deviceId)
                        put("msg_id", m.msgId)
                        put("start_ts", m.startTs)
                        put("start_time", m.startTime)
                        put("tag", m.tag)
                        put("tag_name", m.tagName)
                        put("thumbnail", m.thumbnail)
                        put("nickname", m.nickname)
                    }
                    db.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                    val key = m.platform to m.deviceId
                    anchorMax[key] = maxOf(anchorMax[key] ?: 0L, m.startTs)
                }
                for ((key, ts) in anchorMax) {
                    raiseAnchor(db, key.first.id, key.second, ts)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    /** 内部：水位线只增不减。 */
    private fun raiseAnchor(db: SQLiteDatabase, platformId: String, deviceId: String, ts: Long) {
        val cur = db.rawQuery(
            "SELECT last_ts FROM anchors WHERE platform=? AND device_id=?",
            arrayOf(platformId, deviceId),
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        if (ts <= cur) return
        val cv = ContentValues().apply {
            put("platform", platformId)
            put("device_id", deviceId)
            put("last_ts", ts)
        }
        db.insertWithOnConflict("anchors", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** 读取指定设备增量水位线（无记录返回 0）。 */
    fun lastTs(context: Context, platform: AggPlatform, deviceId: String): Long {
        val db = Helper(context).readableDatabase
        try {
            db.rawQuery(
                "SELECT last_ts FROM anchors WHERE platform=? AND device_id=?",
                arrayOf(platform.id, deviceId),
            ).use { c -> return if (c.moveToFirst()) c.getLong(0) else 0L }
        } finally {
            db.close()
        }
    }

    /** 读取最近消息（按时间倒序，默认最多 500 条）。 */
    fun loadMessages(context: Context, limit: Int = 500): List<AggMessage> {
        val db = Helper(context).readableDatabase
        try {
            val out = mutableListOf<AggMessage>()
            db.rawQuery(
                "SELECT platform, device_id, msg_id, start_ts, start_time, tag, tag_name, thumbnail, nickname " +
                    "FROM messages ORDER BY start_ts DESC LIMIT ?",
                arrayOf(limit.toString()),
            ).use { c ->
                while (c.moveToNext()) {
                    val platform = AggPlatform.fromId(c.getString(0)) ?: continue
                    out.add(
                        AggMessage(
                            platform = platform,
                            deviceId = c.getString(1),
                            msgId = c.getString(2),
                            startTs = c.getLong(3),
                            startTime = c.getString(4) ?: "",
                            tag = c.getString(5) ?: "",
                            tagName = c.getString(6) ?: "",
                            thumbnail = c.getString(7) ?: "",
                            nickname = c.getString(8) ?: "",
                        )
                    )
                }
            }
            return out
        } finally {
            db.close()
        }
    }
}
