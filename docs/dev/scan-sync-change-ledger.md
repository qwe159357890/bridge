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
