package my.bridge.com.scanner

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.bridge.com.core.network.api.BridgeApi
import my.bridge.com.core.network.api.BridgeApiClient
import my.bridge.com.core.network.ws.BridgeWebSocketClient
import my.bridge.com.core.network.ws.WsMessageListener
import my.bridge.com.core.storage.DeviceStore
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 快递扫码多端同步器（v0.3.021：服务端权威 + 本地缓存 + 实时订阅）。
 *
 * 职责：
 * - **上报** [push]：本地变更（建/删/改会话、加/删/改记录、回写上传状态）后，把
 *   全量存活实体 + 待上行墓碑序列化成 `POST /api/scan/sync` 上报（服务端幂等 upsert
 *   + LWW + 墓碑）；成功即 [ScanStore.markSynced] 清墓碑。
 * - **拉取** [pull]：`GET /api/scan/snapshot?since=本地rev` 拉增量，[ScanStore.mergeIncremental]
 *   按 id + LWW 合并进本地缓存。
 * - **实时订阅**：注册到主 WS 的附加推送监听（`addPushListener`，与上报配置的
 *   `globalPushListener` 并存），收到 `scan_changed` 即拉增量。
 * - **存量迁移** [migrateIfNeeded]：首启把旧档 Long id 记录重生成 UUID + 同日多会话
 *   按 date 合并，随后 push + 标记已迁移。
 *
 * 语义约定（与 JikongExpenseSync 同款）：
 * - 同步是**静默自动**的：本地录入永远成功，同步失败只打日志、保留墓碑下次重试，不打扰用户；
 * - 上报用**节流**（500ms 合并高频录入），拉取用 in-flight 互斥，避免并发冲突；
 * - 同步只依赖与 center-server 的网络，与 PC 端（SalesRecordSystem）连接无关。
 */
object ScanSyncClient {

    private const val TAG = "ScanSync"

    @Volatile
    private var apiClient: BridgeApiClient? = null

    @Volatile
    private var deviceStore: DeviceStore? = null

    @Volatile
    private var appContext: Context? = null

    private val pushInFlight = AtomicBoolean(false)
    private val pullInFlight = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pushJob: Job? = null

    /** 应用启动时注入（BridgeApplication.onCreate）。注册本地变更回调 + scan_changed 订阅 + 触发迁移。 */
    fun attach(
        apiClient: BridgeApiClient,
        deviceStore: DeviceStore,
        webSocketClient: BridgeWebSocketClient,
        appContext: Context,
    ) {
        this.apiClient = apiClient
        this.deviceStore = deviceStore
        this.appContext = appContext.applicationContext

        // 本地变更 → 节流上报
        ScanStore.onLocalChange = { ctx -> onLocalChanged(ctx) }

        // 服务端 scan_changed 广播 → 拉增量（走附加监听，不覆盖上报配置的 globalPushListener）
        webSocketClient.addPushListener(WsMessageListener { data ->
            if (data?.get("event")?.asString == "scan_changed") {
                onRemoteChanged()
            }
        })

        // 首启迁移 + 拉取对齐（异步，不阻塞启动）
        scope.launch { migrateIfNeeded(appContext.applicationContext) }
        Timber.tag(TAG).i("扫码同步器已就绪")
    }

    // ------------------------------------------------------------------
    // 触发入口
    // ------------------------------------------------------------------

    /** 本地变更（ScanStore 回调）：500ms 节流合并后上报。 */
    private fun onLocalChanged(context: Context) {
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(500)
            push(context)
        }
    }

    /** 服务端广播（scan_changed）：拉增量对齐。 */
    private fun onRemoteChanged() {
        val ctx = appContext ?: return
        scope.launch { pull(ctx) }
    }

    // ------------------------------------------------------------------
    // 上报 / 拉取
    // ------------------------------------------------------------------

    /** 把本地全量 + 墓碑上报服务端。成功返回 true。 */
    private suspend fun push(context: Context): Boolean {
        val api = apiClient ?: return false
        val ds = deviceStore ?: return false
        if (!pushInFlight.compareAndSet(false, true)) return false
        try {
            val payload = ScanStore.buildSyncPayload()
            if (payload.isEmpty()) return true
            val dto = payload.map { toSessionIn(it) }
            val resp = api.syncScan(ds.deviceId(), runCatching { ds.token() }.getOrNull(), dto)
            ScanStore.markSynced(context)
            Timber.tag(TAG).i("扫码同步成功：received=%d rev=%d", resp.received, resp.rev)
            return true
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "扫码同步失败（保留待同步标记）")
            return false
        } finally {
            pushInFlight.set(false)
        }
    }

    /** 拉服务端增量（since=null 时用本地 rev）合并到本地缓存。 */
    private suspend fun pull(context: Context, since: Long? = null): Boolean {
        val api = apiClient ?: return false
        val ds = deviceStore ?: return false
        if (!pullInFlight.compareAndSet(false, true)) return false
        try {
            val s = since ?: ScanStore.localRev()
            val resp = api.getScanSnapshot(ds.deviceId(), runCatching { ds.token() }.getOrNull(), s)
            if (resp.rev <= s) return true  // 无增量
            val sessions = resp.sessions.map {
                ScanSession(
                    id = it.session_id, date = it.date, name = it.name,
                    createdAt = it.created_at, updatedAt = it.updated_at, deleted = it.deleted,
                    records = emptyList(),
                )
            }
            val records = resp.records.map {
                it.session_id to ScanRecord(
                    id = it.record_id, value = it.value, format = it.format,
                    timestamp = it.ts, manual = it.manual, uploadState = it.upload_state,
                    result = it.result, receiver = it.receiver, town = it.town,
                    updatedAt = it.updated_at, deleted = it.deleted,
                )
            }
            ScanStore.mergeIncremental(context, sessions, records, resp.rev)
            Timber.tag(TAG).i("扫码拉取成功：rev=%d sessions=%d records=%d", resp.rev, resp.sessions.size, resp.records.size)
            return true
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "扫码拉取失败")
            return false
        } finally {
            pullInFlight.set(false)
        }
    }

    // ------------------------------------------------------------------
    // 存量迁移（一次性）
    // ------------------------------------------------------------------

    /**
     * 存量迁移：旧档 Long id 记录 → 全局 UUID，同日多会话按 date 合并（用户拍板），
     * 随后上报服务端。迁移前先拉服务端全量（若有，与其他已迁移设备数据合并）。
     */
    private suspend fun migrateIfNeeded(context: Context) {
        ScanStore.ensureLoaded(context)
        if (ScanStore.isMigrated()) {
            // 已迁移：进入页面级拉取对齐即可
            pull(context)
            return
        }
        // 未迁移：先拉服务端全量（容错：服务端空/不可达都不阻断本地迁移）
        try {
            pull(context, since = 0L)
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "迁移前拉取服务端失败（继续本地迁移）")
        }
        val merged = ScanStore.normalizeForMigration(context)
        val ok = if (merged.isEmpty()) true else push(context)
        if (ok) {
            ScanStore.markMigrated(context)
            Timber.tag(TAG).i("存量迁移完成（%d 个会话）", merged.size)
        } else {
            Timber.tag(TAG).w("存量迁移上报失败，下次启动重试")
        }
    }

    // ------------------------------------------------------------------
    // 模型转换
    // ------------------------------------------------------------------

    private fun toSessionIn(s: ScanSession): BridgeApi.ScanSessionIn =
        BridgeApi.ScanSessionIn(
            session_id = s.key,
            name = s.name,
            date = s.date,
            created_at = s.createdAt,
            updated_at = s.updatedAt,
            deleted = s.deleted,
            records = s.records.map { toRecordIn(it) },
        )

    private fun toRecordIn(r: ScanRecord): BridgeApi.ScanRecordIn =
        BridgeApi.ScanRecordIn(
            record_id = r.id,
            value = r.value,
            format = r.format,
            manual = r.manual,
            ts = r.timestamp,
            upload_state = r.uploadState,
            result = r.result,
            receiver = r.receiver,
            town = r.town,
            updated_at = r.updatedAt,
            deleted = r.deleted,
        )
}
