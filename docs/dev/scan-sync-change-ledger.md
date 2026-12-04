# 快递扫码多端同步 · 改前留档台账

> **约定来源**：`MEMORY.md` ★ 改前留档约定（优先级最高）——任何修改前先逐字固化「改之前」状态，改完回填「改之后」，出错能 100% 完美恢复。
> **权威设计文档**：`docs/research/scan-multidevice-sync-design.md`（v0.3.021）
> **配套现状文档**：`docs/research/scan-storage-architecture.md`

---

## 阶段 1 · 服务端 scan_store + sync/snapshot 端点 + scan_changed 广播

### 改动文件清单

| 文件 | 性质 | 状态 |
|---|---|---|
| `server/app/core/scan_store.py` | 新增 | 已完成（含功能测试） |
| `server/app/api/v1/scan.py` | 新增 | 已完成 |
| `server/app/api/v1/router.py` | 改（挂载 scan 路由） | 已完成 |
| `server/app/main.py` | 改（装配 scan_store） | 已完成 |
| `server/app/api/v1/ws.py` | **不改**（scan 走 REST，广播在 scan.py 端点内调 manager.broadcast） | — |

### 改后结果

- `router.py`：import 加 `scan`；`router.include_router(jikong.router)` 后加 `router.include_router(scan.router)`。
- `main.py` 五处：import 加 `build_scan_store`；装配区加 `scan_store = build_scan_store(...)`；注入 `app.state.scan_store`；startup 加 `scan_store.connect()`；shutdown 加 `scan_store.close()`。
- `scan_store.py`：3 表（scan_sessions / scan_records / scan_meta），幂等 upsert + LWW + 墓碑 + 全局 rev，单事务。
- `scan.py`：`POST /api/scan/sync`（设备鉴权 + 落库 + broadcast scan_changed）、`GET /api/scan/snapshot`（增量拉取）、`GET /api/scan/sessions|records`（管理侧只读）。

### ★ 踩坑记录（MySQL 8.0，必读）

**`ON DUPLICATE KEY UPDATE` 的赋值是「顺序执行」的，裸列名引用的是「当前值」（会被前面赋值改变），`VALUES(col)` 引用 INSERT 新值（固定）。**

后果：若 `updated_at=IF(VALUES(updated_at) > updated_at, ...)` 排在 `deleted=...` **之前**，则 `updated_at` 先被更新成新值，导致后面的 `deleted` 判断 `VALUES(updated_at) > updated_at` 变成 `新值 > 新值 = False`，墓碑删除失效（实测 `deleted` 恒为 0）。

**修复**：所有 LWW 字段的判断都基于旧 `updated_at`，把 `updated_at` 的赋值**放在最后**（`deleted` 之后、`rev` 之前）。已用最小复现 + 正反双向验证（新值覆盖 / 旧值不覆盖）确认正确。

### 改前原文固化

#### 1. `server/app/api/v1/router.py`（改前全文要点）

```python
from app.api.v1 import admin, commands, connections, data, devices, jikong, locations, logs, media, music, push, tts, updates

router = APIRouter(prefix="/api")

router.include_router(admin.router)
router.include_router(devices.router)
router.include_router(push.router)
router.include_router(connections.router)
router.include_router(logs.router)
router.include_router(commands.router)
router.include_router(music.router)
router.include_router(media.router)
router.include_router(updates.router)
router.include_router(locations.router)
router.include_router(data.router)
router.include_router(jikong.router)
router.include_router(tts.router)

__all__ = ["router"]
```

#### 2. `server/app/main.py`（改前关键片段，逐字）

```python
from app.core.expense_store import build_expense_store
```
（位于 import 区块，第 35 行）

```python
    # 极空花费台账（花费统计页同步留档，维修/保养花费不含充电，v0.2.16x）
    expense_store = build_expense_store(settings.locations.mysql)
```
（第 180-181 行）

```python
    app.state.expense_store = expense_store
```
（第 214 行，app.state 注入区）

```python
            expense_store.connect()
```
（第 229 行，startup 预连 `_connect_all` 内）

```python
        expense_store.close()
```
（第 251 行，shutdown 释放内）

### 回滚配方

还原 `router.py` 与 `main.py` 的追加段（删 `scan` import / `scan_store` 装配 5 处）；删除新增文件 `scan_store.py`、`scan.py`。MySQL 新表 `scan_sessions` / `scan_records` / `scan_meta` 可保留（不影响回滚后运行，需彻底清理再手工 DROP）。

### 触发信号

- sync 端点返回 401/503 → 查设备鉴权头 / MySQL 连接（`scan_store` 日志）。
- snapshot 拉不到增量 → 查 `scan_meta.rev` 是否推进、`rev` 列是否赋上。
- 设备收不到 scan_changed → 查 `manager.broadcast` 返回值（active_count）与服务端日志。

---

## 阶段 2-4 · 设备端（已完成，编译通过）

### 改动文件清单

| 文件 | 性质 | 状态 |
|---|---|---|
| `scanner/ScanModels.kt` | 改（记录 id Long→String UUID；加上传状态/回执/LWW/deleted 字段） | 已完成 |
| `scanner/ScanStore.kt` | 改（UUID 生成、墓碑队列、增量合并、迁移归一化、LWW） | 已完成 |
| `scanner/ScanSyncClient.kt` | **新增**（上报/拉取/实时订阅/迁移） | 已完成 |
| `scanner/ScanUploadClient.kt` | 改（上传状态机 + 回执回写 + 超时 FAILED） | 已完成 |
| `ui/ScanPages.kt` | 改（记录列表上传状态徽标 + 待重传标记 + 上报改 upload） | 已完成 |
| `core/network/api/BridgeApi.kt` | 改（scan DTO + sync/snapshot 端点） | 已完成 |
| `core/network/api/BridgeApiClient.kt` | 改（syncScan / getScanSnapshot 封装） | 已完成 |
| `core/network/ws/BridgeWebSocketClient.kt` | 改（加 `addPushListener` 多监听器，不覆盖 `globalPushListener`） | 已完成 |
| `BridgeApplication.kt` | 改（注入 ScanSyncClient） | 已完成 |

### 改前关键原文（固化）

- `ScanModels.kt`：`ScanRecord.id: Long`（本地自增）；`ScanSession` 无 `updatedAt`/`deleted`。
- `ScanStore.kt`：`nextId: Long` 自增分配；`PersistedData` 仅 `sessions`/`seen` 两字段；无墓碑/rev/migrated；`addRecord` 用 `nextId++`。
- `ScanUploadClient.kt`：`upload` 用 `record.id.toString()`；PC 离线 `return` 不标记；回执只回调 `onReceipt` 不回写；无单条超时 FAILED。
- `ScanPages.kt`：`selected = mutableStateListOf<Long>()`；记录行无状态徽标；「上报 PC」/单击/批量用 `uploadText`（随机 id 不入库）。
- `BridgeWebSocketClient.kt`：`globalPushListener` 单实例（`ReportManager` 独占 config_update）。

### 改后结果（要点）

- **模型**：`ScanRecord.id: String`（UUID）；新增 `uploadState/result/receiver/town/updatedAt/deleted`；`ScanSession` 加 `updatedAt/deleted`；新增 `UploadState` 常量对象（PENDING/SENDING/HIT/DUPLICATE/MISS/FAILED + `fromResult` + `isTerminal`）。
- **存储**：墓碑队列 `tombstoneSessions`/`tombstoneRecords`（删除意图）；`localRev`/`migrated` 持久化；`mergeIncremental`（按 id LWW 合并 + 墓碑移除）；`normalizeForMigration`（按 date 合并同日 + Long id 记录重生成 UUID）；`buildSyncPayload`（全量 + 墓碑内嵌）；`writeReceipt`/`markUploadFailed`（回写状态 + 触发同步）。
- **同步客户端**：`ScanSyncClient.attach` 注册 `ScanStore.onLocalChange`（节流 500ms 上报）+ `addPushListener`（scan_changed → pull）+ 首启迁移；`push`（全量 + 墓碑 → `/api/scan/sync` → `markSynced`）；`pull`（`/api/scan/snapshot?since=rev` → `mergeIncremental`）。
- **上传状态机**：`upload` 离线/异常/超时 → `markUploadFailed`（FAILED）；回执 → `writeReceipt`（终态）→ 触发同步（需求 4）。
- **UI**：记录行加状态徽标（FAILED 红「待重传」/ HIT 绿「已签收」/ DUPLICATE 橙 / MISS 灰）；「上报 PC」对 FAILED 显示「重传（待重传）」；单击/批量/菜单上报改用 `upload(session, record)`（回执按 id 回写）。

### 回滚配方

还原 `ScanModels.kt`/`ScanStore.kt`/`ScanUploadClient.kt`/`ScanPages.kt` 改前原文（见 git 或改前备份）；删除 `ScanSyncClient.kt`；还原 `BridgeApi.kt`/`BridgeApiClient.kt`/`BridgeWebSocketClient.kt`/`BridgeApplication.kt` 的追加段。本地 json 因新增字段为增量兼容（旧字段仍在），回滚后旧版可正常读取（新增字段被忽略）。

### 触发信号

- 同步不上报 → 查 `ScanSyncClient` 日志（`ScanSync` tag）、`ScanStore.onLocalChange` 是否注册。
- 拉取不同步 → 查 `/api/scan/snapshot` 返回 rev、`scan_meta.rev` 是否推进。
- 回执不回写 → 查 PC 端回执 `id` 是否等于记录 UUID、`ScanStore.writeReceipt` 是否命中。

---

## 阶段 5 · 启动崩溃修复（v0.3.022，线上致命）

### 崩溃现象（已实锤，非推测）

v0.3.021 升级后进入首页即崩，进程反复重启死循环（线上日志 14:05:33 / 14:06:00 / 14:06:13 / 14:06:27 / 14:06:44 / 14:06:53 共 6 次）。崩溃堆栈：

```
java.lang.NullPointerException: Parameter specified as non-null is null:
  method my.bridge.com.scanner.ScanRecord.copy, parameter uploadState
  at ScanRecord.copy(Unknown Source:25)
  at ScanStore.normalizeForMigration(ScanStore.kt:492)
  at ScanSyncClient.migrateIfNeeded(ScanSyncClient.kt:181)
```

### 根因

旧版 `scan_sessions.json` 里的 `ScanRecord` **没有** v0.3.021 新增的 `uploadState/result/receiver/town` 字段。Gson 反序列化 Kotlin data class 时走 `Unsafe` 实例化、**绕过构造器**，Kotlin 声明的默认参数值（`= UploadState.PENDING` 等）**不生效**，这些缺失字段被置为 `null`。随后迁移逻辑 `normalizeForMigration` 里任何一次 `record.copy(...)`（copy 对非空参数做 `Intrinsics.checkNotNullParameter` 强校验）即抛 NPE。迁移未完成 → 进程重启 → 又迁移 → 又崩，死循环。

**关键**：`r.uploadState ?: UploadState.PENDING` 这类写法救不了——`uploadState` 编译期是非空 `String`，Kotlin 编译器会优化掉 elvis 分支，运行时 null 照样穿透。

### 修复（已本地 JVM 验证通过）

`ScanStore.kt` 的 `gson` 实例从 `Gson()` 改为 `GsonBuilder()` 注册 `InstanceCreator`：

```kotlin
private val gson = GsonBuilder()
    .registerTypeAdapter(ScanRecord::class.java, InstanceCreator<ScanRecord> {
        ScanRecord(id = "", value = "", format = "", timestamp = 0L)
    })
    .registerTypeAdapter(ScanSession::class.java, InstanceCreator<ScanSession> {
        ScanSession(id = null, date = "", name = "", createdAt = 0L, records = emptyList())
    })
    .create()
```

InstanceCreator 让 Gson 先走构造器拿到默认值（`uploadState=PENDING` 等非 null），再按 JSON 逐字段覆盖，缺失字段即保持默认值。JVM 验证：plain Gson 反序列化缺失字段 = `null`（崩溃根因）；加 InstanceCreator 后 = `PENDING`（修复生效），JSON 里存在的字段（id/value）正常覆盖。

### 改前原文

```kotlin
    private val gson = Gson()
```

（`ScanStore.kt` 原第 72 行，本次唯一改动点）

### 回滚配方

将 `gson` 改回 `Gson()`，删除 `GsonBuilder`/`InstanceCreator` 两个 import。

### 触发信号

- 升级后启动即崩、日志 `ScanRecord.copy parameter uploadState` → 即本缺陷。

---

## 阶段 6 · 崩溃红线全量审计加固（v0.3.022 同批，2026-12-04）

### 背景

v0.3.022 装真机后未崩。但用户指出这次踩中了项目「**必须 100% 杜绝崩溃**」红线（`docs/dev/crash-ledger.md` 开头宗旨），要求把快递扫码页面完整梳理一遍，揪出所有潜在崩溃点并加异常捕获。经逐行审计 7 个源文件，确认 InstanceCreator 只堵住了「缺失字段」，仍有 4 处裸奔/残留崩溃向量，本次一并加固。

### 改动清单（4 处，均在设备端，编译通过）

| # | 文件 | 崩溃点 | 加固方式 |
|---|---|---|---|
| 1 | `ScanStore.kt` `ensureLoaded` | 读档后 sanitize + `publish()` 在 `runCatching` 之外；旧档「显式为 null」的字段（date/records）仍可穿透成 null → `copy`/排序/`records.size` NPE，且 `ensureLoaded` 在启动与进页路径（主线程）被调 → 直接崩进程 | 逐条 `mapNotNull` + 单条 `runCatching`（坏条丢弃、好条保留）；整档 `try/catch` 回退空数据（原档保留在磁盘）；`publish()` 兜底 `runCatching` |
| 2 | `ScanStore.kt` `dateFmt` | 共享 `SimpleDateFormat` 非线程安全，`todayKey()` 被 UI 主线程与后台线程并发调用，`format()` 可能抛 `ArrayIndexOutOfBoundsException` | 用既有 `lock` 串行化（`synchronized(lock)`，可重入、调用频率低） |
| 3 | `ScanState.kt` `replace` | `compareByDescending { it.date }` 若 date 为 null → 比较器 NPE；`replace` 由 `publish()` 在 UI 主线程调用 | 改 `it.key ?: ""`（key 本身可空，elvis 不被优化）比较 + `runCatching` 兜底（失败保留原序） |
| 4 | `ScanPages.kt` 手电筒点击 | `enableTorch` 无异常捕获，相机已 unbind 但引用未置 null 时可能抛异常（UI 点击 handler 在 Main 线程） | `runCatching { ... }` + 失败记日志 |

### 崩溃点全量审计结论

| 区域 | 结论 |
|---|---|
| `ScanStore` 反序列化 | InstanceCreator（缺失字段）+ 阶段 6 `ensureLoaded` 兜底（显式 null 字段 / 整档损坏），启动/进页路径闭环 |
| `ScanSyncClient` push/pull/merge | 全链路 `try/catch(Exception)` 包裹（NPE 属 RuntimeException 会被接住），同步失败只重试、不崩 |
| `ScanUploadClient` WS 收发 | `onMessage`/`upload`/`uploadText` 均 `runCatching`；`stop()` 关闭连接也 `runCatching`；回调 `if(stopped) return` 防迟到回调 |
| WS 附加推送 `addPushListener` | `BridgeWebSocketClient` 分发时逐监听 `try/catch` 隔离，业务回调抛异常不崩 |
| `ScanAnalyzer` 相机分析 | `imageProxy.image` null 判空；`rawValue!!` 前已 `isNullOrEmpty` 过滤；`release` runCatching；`analysisExecutor` 走 `safeExecutor`（shutdown 后迟到帧静默丢弃） |
| `exportCsvAndShare` / `ScanFeedback`（音/震/TTS/Toast） | 均 `runCatching` |
| 低风险未动 | `ScanSession.records` 若 null 会被阶段 6 逐条丢弃（可接受）；`PersistedData` 字段访问均有 `?:` 兜底；网络层 DTO null 穿透已被 try/catch 接住 |

### 改前原文固化

#### 1. `ScanStore.kt` ensureLoaded（改前）

```kotlin
    fun ensureLoaded(context: Context) {
        synchronized(lock) {
            if (loaded) return
            runCatching {
                val f = file(context)
                if (f.exists()) {
                    val data = gson.fromJson(f.readText(), PersistedData::class.java)
                    sessions = data?.sessions ?: emptyList()
                    seen = data?.seen ?: emptyMap()
                    tombstoneSessions = (data?.tombstoneSessions ?: emptyMap()).toMutableMap()
                    tombstoneRecords = (data?.tombstoneRecords ?: emptyMap()).toMutableMap()
                    localRev = data?.rev ?: 0L
                    migrated = data?.migrated ?: false
                }
            }.onFailure { Timber.tag(TAG).e(it, "读取扫码存档失败") }
            sessions = sessions.map { s -> if (s.id.isNullOrBlank()) s.copy(id = s.date) else s }
            loaded = true
            publish()
        }
    }
```

#### 2. `ScanStore.kt` dateFmt（改前）

```kotlin
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** 今天的一等键（yyyy-MM-dd）。 */
    fun todayKey(): String = dateFmt.format(Date())
```

#### 3. `ScanState.kt` replace（改前）

```kotlin
    fun replace(sessions: List<ScanSession>, seenCount: Int) {
        _state = ScanUiState(
            sessions = sessions.sortedWith(
                compareByDescending<ScanSession> { it.date }.thenByDescending { it.createdAt }
            ),
            seenCount = seenCount,
        )
    }
```

#### 4. `ScanPages.kt` 手电筒点击（改前）

```kotlin
                    .clickable {
                        torchOn = !torchOn
                        camera?.cameraControl?.enableTorch(torchOn)
                    },
```

### 回滚配方

```bash
git checkout <阶段6前锚点> -- \
  app/src/main/java/my/bridge/com/scanner/ScanStore.kt \
  app/src/main/java/my/bridge/com/scanner/ScanState.kt \
  app/src/main/java/my/bridge/com/ui/ScanPages.kt
```

### 触发信号

- 无（纯防御性加固，不改变任何功能语义；真机回归点见下方待办）。

---

## 阶段 7 · 连接状态横幅（v0.3.023，已发布）

### 背景

用户反馈：扫码时对 SalesRecordSystem 的连接状态（连接中/PC 离线等）只在顶部小圆点徽标显示，太不显眼；要求**异常态醒目、已连接（ONLINE）保持低调**。

### 拍板（用户确认）

1. 横幅位置 = **取景框上方全宽通栏**（会话头下方）。
2. 顺带增强 ①结果卡加「未上报（待重传）」提示 ②横幅点击立即重连。

### 改动清单（2 文件，编译通过）

| 文件 | 改动 |
|---|---|
| `ScanUploadClient.kt` | 新增 `reconnect()`（立即重连，作废 pending 退避协程）；新增 `reconnectEpoch` 代数（scheduleReconnect/stop 时自增，防双建连）；`connect()` 加 `state==CONNECTING` 防重入 |
| `ScanPages.kt` | ①顶部小徽标改为**仅 ONLINE 显示**（其余状态交横幅）；②取景框上方新增 `ScanConnectionBanner`（非 ONLINE 显示，CONNECTING 橙+转圈动画 / OFFLINE 红 / IDLE 灰 / LEGACY 黄，OFFLINE·IDLE 可点击重连）；③结果卡新增 `lastUploadSkipped` 分支（PC 离线时红字「PC离线未上报（待重传）」）；④`handleBarcode` 成功分支记录 `lastUploadSkipped`，Duplicate/Ask 分支重置 |

### 状态 → 横幅映射

| 状态 | 背景 | 文案 | 点击 |
|---|---|---|---|
| CONNECTING | 橙 | 正在连接 PC 销售系统… | 否 |
| OFFLINE | 红 | PC 离线，扫码不上报（自动重连中） | 是（立即重连） |
| IDLE | 灰 | PC 未连接，扫码不上报 | 是（立即重连） |
| LEGACY | 黄 | 已连接（旧版，无签收回执） | 否 |
| ONLINE | 无横幅 | （仅顶部绿点徽标） | — |

### 改前原文关键片段

`ScanUploadClient.kt` `stop()` / `scheduleReconnect()`（改前无 reconnectEpoch、无 reconnect）：

```kotlin
    fun stop() {
        stopped = true
        scope.cancel()
        runCatching { ws?.close(1000, "bye") }
        ws = null
        setState(State.IDLE)
        runCatching { client.dispatcher.executorService.shutdown() }
    }
    private fun scheduleReconnect() {
        scope.launch {
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
            connect()
        }
    }
```

`ScanPages.kt` 顶部徽标（改前为 `if (uploadOn)` 时 when 五态各显示小圆点，现改为 `if (uploadOn && uploadState == ONLINE)` 仅绿点）。

### 回滚配方

```bash
git checkout <阶段7前锚点> -- \
  app/src/main/java/my/bridge/com/scanner/ScanUploadClient.kt \
  app/src/main/java/my/bridge/com/ui/ScanPages.kt
```

### 触发信号

- 无（纯 UI 增强 + 手动重连接口；不改变上报/同步语义）。

---

## 阶段 8 · 会话排序回归修复（v0.3.024，未发版）

### 背景

v0.3.023 发布后真机验证，用户发现会话管理页会话顺序异常（不是「今日在前」）。

### 根因

阶段 6（崩溃红线审计）加固 `ScanState.replace` 排序时，把主键从 `it.date` **误改**成 `it.key`。
`key = id ?: date`，而 v0.3.021 起 `id` 是全局 UUID 随机串——对 UUID 会话按 `key` 倒序 =
按 UUID 字符串字典序倒序 = **乱序**，破坏「按创建日期今日在前」的既有规则。

原始排序（v0.3.021 及之前）本是对的：

```kotlin
sessions.sortedWith(compareByDescending<ScanSession> { it.date }.thenByDescending { it.createdAt })
```

阶段 6 当时以为「date 可能为 null 会 NPE」，实际 `ScanStore.ensureLoaded` 逐条 sanitize 已保证
date 非 null 非空（null 会话丢弃、空串 `ifBlank` 兜底 todayKey），`it.date` 比较是安全的。
当时的「防 null」是过度防御，且选错了替代键。

### 修复（1 文件）

`ScanState.kt` `replace()` 排序主键改回 `it.date`，保留 `runCatching` 兜底（排序失败保留原序、绝不崩）。

### 改前原文（阶段 6 引入的 bug 版）

```kotlin
    fun replace(sessions: List<ScanSession>, seenCount: Int) {
        val ordered = runCatching {
            sessions.sortedWith(
                compareByDescending<ScanSession> { it.key ?: "" }.thenByDescending { it.createdAt }
            )
        }.getOrDefault(sessions)
        _state = ScanUiState(sessions = ordered, seenCount = seenCount)
    }
```

### 回滚配方

```bash
git checkout <阶段8前锚点> -- app/src/main/java/my/bridge/com/scanner/ScanState.kt
```

### 触发信号

- 会话列表顺序与日期无关（今日会话不在最前）→ 即本缺陷。

### 教训

**「防 null」加固选替代键时必须核对键的语义**：`key` 是「合并去重一等键」（UUID），`date`
才是「排序/分组键」（yyyy-MM-dd）。用 key 排序 = 用随机串排序，必乱序。排序键永远选有
序语义的字段（date/createdAt/updatedAt），而不是唯一标识。
