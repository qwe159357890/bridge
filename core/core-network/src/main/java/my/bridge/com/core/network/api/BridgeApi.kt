package my.bridge.com.core.network.api

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/**
 * Bridge 后端 REST 接口（Retrofit）。
 *
 * 客户端对接的 REST 能力（管理侧接口不在此列）：
 *   - 设备注册（POST /api/devices/register）→ device_id + token
 *   - 日志上传（POST /api/logs）→ code=0
 *   - 音乐下载（GET /api/music/{filename}）→ 音频二进制（play_music 裸文件名音源）
 *
 * 字段与后端 schemas/ws.py、schemas/logs.py 对齐。
 */
interface BridgeApi {

    /** 设备注册请求体。 */
    data class RegisterRequest(val device_id: String, val device_name: String? = null)

    /** 设备注册响应体。 */
    data class RegisterResponse(val device_id: String, val token: String)

    /** 日志上传请求体（结构化日志行数组）。 */
    data class LogUploadRequest(
        val device_id: String,
        val logs: List<LogLine> = emptyList(),
        val content: String = "",
        val device_name: String = "",
        val app_version: String = "",
    )

    /** 一行结构化日志（与服务端 schemas/logs.py 的 LogLine 对齐）。 */
    data class LogLine(
        val ts: Long,
        val level: String = "I",
        val tag: String = "",
        val message: String = "",
    )

    /** 日志上传响应体。 */
    data class LogUploadResponse(
        val code: Int,
        val message: String,
        val device_id: String,
        val stored: Int = 0,
    )

    /** 位置上报请求体（对应服务端 LocationReportRequest，get_location 持久化）。 */
    data class LocationReportRequest(
        val device_id: String,
        val latitude: Double,
        val longitude: Double,
        val accuracy: Double = 0.0,
        val provider: String = "",
        val altitude: Double? = null,
        val speed: Double? = null,
        val fix_time_ms: Long = 0L,
    )

    /** 位置上报响应体（action: merged=静止合并 / inserted=新建行）。 */
    data class LocationReportResponse(
        val action: String,
        val id: Long,
        val distance_m: Double? = null,
        val report_count: Int = 1,
    )

    /** 通讯录上报请求体（对应服务端 ContactsReportRequest，get_contacts 持久化）。 */
    data class ContactsReportRequest(val contacts: List<ContactItem>)

    /** 一个联系人（号码/邮箱为原始字符串列表）。 */
    data class ContactItem(
        val contact_key: String,
        val name: String,
        val phones: List<String>,
        val emails: List<String>,
    )

    /** 快照类上报响应体（通讯录/通话记录共用：total=入库条数）。 */
    data class SnapshotReportResponse(val total: Int, val sync_time: String = "")

    /** 短信上报请求体（对应服务端 SmsReportRequest，get_sms 持久化）。 */
    data class SmsReportRequest(val messages: List<SmsItem>)

    /** 一条短信（type: 1收件 2已发 3草稿 4发送中 5失败 6队列）。 */
    data class SmsItem(
        val sms_key: String,
        val address: String,
        val body: String,
        val type: Int,
        val date_ms: Long,
        val read: Boolean,
        val sim_slot: Int = -1,
        val sim_number: String = "",
    )

    /** 短信上报响应体。 */
    data class SmsReportResponse(val received: Int, val inserted: Int, val updated: Int)

    /** 通话记录上报请求体（对应服务端 CallLogReportRequest，get_call_log 持久化）。 */
    data class CallLogReportRequest(val records: List<CallLogItem>)

    // ---- 极空里程台账同步（统计页，v0.2.85；服务端 POST /api/jikong/odometer/sync） ----

    /** 一条里程台账记录（deleted=true 时为删除墓碑，仅 record_id 有业务意义）。 */
    data class OdometerRecord(
        val record_id: String,
        val ts: Long,
        val odo_km: Double,
        val cycle_ah: Double,
        val volt: Double? = null,
        val deleted: Boolean = false,
    )

    /** 里程台账批量同步请求体（服务端按 (device_id, record_id) 幂等 upsert）。 */
    data class OdometerSyncRequest(val records: List<OdometerRecord>)

    /** 里程台账同步响应体。 */
    data class OdometerSyncResponse(val received: Int, val inserted: Int, val updated: Int)

    // ---- 极空花费台账同步（花费统计页，v0.2.16x；服务端 POST /api/jikong/expense/sync） ----

    /** 一条花费台账记录（deleted=true 时为删除墓碑，仅 record_id 有业务意义）。 */
    data class ExpenseRecord(
        val record_id: String,
        val ts: Long,
        val category: String,
        val amount: Double,
        val note: String = "",
        val deleted: Boolean = false,
    )

    /** 花费台账批量同步请求体（服务端按 (device_id, record_id) 幂等 upsert）。 */
    data class ExpenseSyncRequest(val records: List<ExpenseRecord>)

    /** 花费台账同步响应体。 */
    data class ExpenseSyncResponse(val received: Int, val inserted: Int, val updated: Int)

    /** 一条通话记录（type: 1呼入 2呼出 3未接 4语音信箱 5拒接 6已拦截）。 */
    data class CallLogItem(
        val call_key: String,
        val number: String,
        val name: String,
        val type: Int,
        val duration: Int,
        val date_ms: Long,
        val location: String,
        val sim_slot: Int = -1,
        val sim_number: String = "",
    )

    /** SIM 卡上报请求体（get_sim_info，按设备覆盖快照）。 */
    data class SimReportRequest(val sims: List<SimItem>)

    /** 一张 SIM 卡（slot_index: 0 基卡槽序号；carrier: 运营商名称）。 */
    data class SimItem(
        val slot_index: Int,
        val subscription_id: Int,
        val number: String,
        val carrier: String,
    )

    /** 媒体上传响应体（screenshot/take_photo/record_screen 成功后服务端返回）。 */
    data class MediaUploadResponse(
        val code: Int,
        val message: String,
        val id: Long = 0,
        val filename: String = "",
        val size: Long = 0,
    )

    /** 更新检查响应体（check_update；服务端扫描 updates 目录并比对版本）。 */
    data class LatestUpdateResponse(
        val found: Boolean,
        val available: Boolean = false,
        val current_version: String = "",
        val version: String = "",
        val filename: String = "",
        val size_bytes: Long = 0,
        /** 服务端现算的 APK md5（缓存命中判定 + 下载完整性校验；老服务端可能不返回）。 */
        val md5: String? = null,
        val notes: String = "",
    )

    /** 注册设备，返回 device_id + token。 */
    @POST("api/devices/register")
    suspend fun registerDevice(@Body body: RegisterRequest): RegisterResponse

    /** 上传诊断日志。 */
    @POST("api/logs")
    suspend fun uploadLog(@Body body: LogUploadRequest): LogUploadResponse

    /** 上报一次位置（get_location 成功后调用，设备鉴权头同音乐下载）。 */
    @POST("api/locations")
    suspend fun reportLocation(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: LocationReportRequest,
    ): LocationReportResponse

    /** 上报通讯录快照（get_contacts，整体覆盖服务端该设备快照）。 */
    @POST("api/contacts")
    suspend fun reportContacts(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: ContactsReportRequest,
    ): SnapshotReportResponse

    /** 上报一批短信（get_sms，服务端按 (device_id, sms_key) 去重）。 */
    @POST("api/sms")
    suspend fun reportSms(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: SmsReportRequest,
    ): SmsReportResponse

    /** 上报通话记录快照（get_call_log，整体覆盖服务端该设备快照）。 */
    @POST("api/calllogs")
    suspend fun reportCallLogs(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: CallLogReportRequest,
    ): SnapshotReportResponse

    /** 上报 SIM 卡信息快照（get_sim_info，整体覆盖该设备）。 */
    @POST("api/sims")
    suspend fun reportSims(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: SimReportRequest,
    ): SnapshotReportResponse

    /** 极空里程台账批量同步（统计页；服务端幂等 upsert，删除=墓碑行）。 */
    @POST("api/jikong/odometer/sync")
    suspend fun syncOdometer(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: OdometerSyncRequest,
    ): OdometerSyncResponse

    /** 极空花费台账批量同步（花费统计页；服务端幂等 upsert，删除=墓碑行）。 */
    @POST("api/jikong/expense/sync")
    suspend fun syncExpense(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: ExpenseSyncRequest,
    ): ExpenseSyncResponse

    /**
     * edge-tts 在线语音合成（极空播报 v0.2.90）：服务端合成 mp3（响度归一化后返回）。
     * 设备鉴权头与 odometer/music 同一套；失败由调用方回退本地 TTS。
     */
    @Streaming
    @GET("api/tts")
    suspend fun synthTts(
        @Query("text") text: String,
        @Query("voice") voice: String,
        @Query("seg") seg: Int,
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
    ): ResponseBody

    /**
     * 下载服务器共享目录里的音乐文件（404 = 服务器无此文件）。
     * 设备鉴权头：与 WS hello 同一套注册表校验（auth 关闭时服务端忽略）。
     */
    @Streaming
    @GET("api/music/{filename}")
    suspend fun downloadMusic(
        @Path("filename") filename: String,
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
    ): ResponseBody

    /**
     * 上传媒体文件（截屏 PNG / 拍照 JPEG / 录屏 MP4）。
     * kind 为表单文本字段（screenshot/photo/screen_record），file 为二进制分片。
     */
    @Multipart
    @POST("api/media")
    suspend fun uploadMedia(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Part("kind") kind: RequestBody,
        @Part file: MultipartBody.Part,
    ): MediaUploadResponse

    /** 检查更新（服务端扫描指定目录取最高版本并与 currentVersion 比对）。 */
    @GET("api/updates/latest")
    suspend fun getLatestUpdate(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Query("current_version") currentVersion: String,
    ): LatestUpdateResponse

    // ---- 短信聚合（APK 短信页聚合模式，2026-10-28） ----

    /** 聚合会话条目（会话键 = 设备+号码，来自服务端短信存档）。 */
    data class SmsThreadItem(
        val device_id: String,
        val address: String,
        val last_body: String = "",
        val last_type: Int = 1,
        val last_type_name: String = "",
        val last_date: String = "",
        val read: Boolean = false,
        val unread: Int = 0,
        val total: Int = 0,
    )

    data class SmsThreadsResponse(
        val total: Int = 0,
        val items: List<SmsThreadItem> = emptyList(),
    )

    /** 存档消息（服务端 sms_messages 表一行）。 */
    data class SmsArchiveMessage(
        val id: Long = 0,
        val device_id: String = "",
        val sms_key: String = "",
        val address: String = "",
        val body: String = "",
        val sms_type: Int = 1,
        val sms_type_name: String = "",
        val read: Boolean = false,
        val sim_slot: Int = -1,
        val sim_number: String = "",
        val sms_date: String = "",
        val sync_time: String = "",
    )

    data class SmsMessagesResponse(
        val total: Int = 0,
        val items: List<SmsArchiveMessage> = emptyList(),
    )

    /** 跨设备聚合会话列表（按最新消息倒序）。 */
    @GET("api/device/sms_threads")
    suspend fun getSmsThreads(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Query("keyword") keyword: String?,
        @Query("limit") limit: Int,
    ): SmsThreadsResponse

    /** 某聚合会话（设备+号码）的消息分页（倒序，before_ms 时间游标）。 */
    @GET("api/device/sms_messages")
    suspend fun getSmsMessages(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Query("device_id") threadDeviceId: String,
        @Query("address") address: String,
        @Query("before_ms") beforeMs: Long?,
        @Query("limit") limit: Int,
    ): SmsMessagesResponse

    /**
     * 下载更新 APK（check_update 自动更新，服务器自身直链，不依赖 GitHub）。
     * 404 = 服务端 updates 目录无此文件；调用方负责关闭响应体并写盘。
     */
    @Streaming
    @GET("api/updates/{filename}")
    suspend fun downloadUpdate(
        @Path("filename") filename: String,
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
    ): ResponseBody

    // ---- 快递扫码多端同步（v0.3.021；服务端 POST /api/scan/sync、GET /api/scan/snapshot） ----

    /** 一条扫码记录（上报载荷，snake_case 与服务端 scan.py 对齐）。 */
    data class ScanRecordIn(
        val record_id: String,
        val value: String = "",
        val format: String = "",
        val manual: Boolean = false,
        val ts: Long = 0,
        val upload_state: String = "PENDING",
        val result: String = "",
        val receiver: String = "",
        val town: String = "",
        val updated_at: Long = 0,
        val deleted: Boolean = false,
    )

    /** 一个扫码会话（上报载荷，内嵌 records）。 */
    data class ScanSessionIn(
        val session_id: String,
        val name: String = "",
        val date: String = "",
        val created_at: Long = 0,
        val updated_at: Long = 0,
        val deleted: Boolean = false,
        val records: List<ScanRecordIn> = emptyList(),
    )

    /** 扫码批量同步请求体。 */
    data class ScanSyncRequest(val sessions: List<ScanSessionIn> = emptyList())

    /** 扫码批量同步响应体。 */
    data class ScanSyncResponse(val received: Int = 0, val rev: Long = 0)

    /** 快照中的会话（平铺）。 */
    data class ScanSnapshotSession(
        val session_id: String,
        val name: String = "",
        val date: String = "",
        val created_at: Long = 0,
        val updated_at: Long = 0,
        val deleted: Boolean = false,
    )

    /** 快照中的记录（平铺，带 session_id 归属）。 */
    data class ScanSnapshotRecord(
        val record_id: String,
        val session_id: String,
        val value: String = "",
        val format: String = "",
        val manual: Boolean = false,
        val ts: Long = 0,
        val upload_state: String = "PENDING",
        val result: String = "",
        val receiver: String = "",
        val town: String = "",
        val updated_at: Long = 0,
        val deleted: Boolean = false,
    )

    /** 扫码增量快照响应体。 */
    data class ScanSnapshotResponse(
        val rev: Long = 0,
        val sessions: List<ScanSnapshotSession> = emptyList(),
        val records: List<ScanSnapshotRecord> = emptyList(),
    )

    /** 扫码批量同步（服务端幂等 upsert + LWW + 墓碑，落库后广播 scan_changed）。 */
    @POST("api/scan/sync")
    suspend fun syncScan(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Body body: ScanSyncRequest,
    ): ScanSyncResponse

    /** 扫码增量拉取（since = 本地 rev，返回 rev > since 的会话+记录平铺 + 当前 rev）。 */
    @GET("api/scan/snapshot")
    suspend fun getScanSnapshot(
        @Header("X-Device-Id") deviceId: String,
        @Header("X-Device-Token") token: String?,
        @Query("since") since: Long,
    ): ScanSnapshotResponse
}
