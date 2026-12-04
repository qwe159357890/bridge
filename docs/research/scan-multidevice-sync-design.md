# 快递扫码多端同步 · 设计方案（v0.3.021）

> 状态：**已实现（v0.3.021）** · 2026-12-04
> 配套现状文档：`scan-storage-architecture.md`（本地权威+单向上行的现状结论）
> 上游调研：`barcode-scanner-integration.md`
> 改前留档台账：`docs/dev/scan-sync-change-ledger.md`

## 0. 需求总纲（用户拍板，唯一验收标准）

> **同一 center-server 下，无论哪一台设备打开「快递扫码」页，它的 UI 和数据都一模一样。**

分解为四条递进需求：

1. **多端同步（数据）**：设备 A 建会话/加记录，设备 B 打开页面能看到同一份数据。
2. **实时同步（时序）**：A、B 同时打开时，A 一变更，B 短延迟（秒级）内收到。
3. **上传回写 + 状态标记**：扫码结果（hit/miss/duplicate）回写记录并加明显标志；PC 离线/发送失败/无回执 → 标「待重传」，用户手动重传。
4. **结果同步**：重传得到的结果（成功/失败）也同步到其他设备。

## 1. 现状（已 100% 核实）

| 层 | 现状 | 关键文件 |
|---|---|---|
| 设备端存储 | 纯本地 json `filesDir/scan/scan_sessions.json`，会话 id=UUID(可空)、记录 id=**本地自增 Long**，无任何同步/上传状态字段 | `scanner/ScanStore.kt`、`ScanModels.kt` |
| 扫码上行 | **独立 WS** 直连 PC 端（`ScanPrefs.uploadUrl`），协议 `helo/ping/putScanSessions/scanResult`，单向上行+回执，**无回写** | `scanner/ScanUploadClient.kt` |
| PC 端 | PyQt5，`update_return_express_status` 已完整回 `scanResult{id,result,receiver,town}`，**具备完整回执能力** | `SalesRecordSystem/ui/main_window.py:858` |
| center-server | MySQL + 一批 store（expense/odometer 幂等 upsert + 墓碑）；`connection_manager.broadcast()` 全设备广播已存在；`ws.py` message 事件分发已存在 | `server/app/core/*` |
| 设备端网络 | REST 走 `core/network/api/BridgeApiClient`（Retrofit）；主 WS 走 `core/network/ws/BridgeWebSocketClient`；上报范式见 `JikongExpenseSync` | `core/network/*`、`jikong/JikongExpenseSync.kt` |

**三个关键结论：**

1. 现有「同步」全是 **设备→服务端单向 push、按 `device_id` 隔离**，从无「设备↔设备共享」——本次是全新范式。
2. 服务端地基已齐（幂等 upsert + 墓碑 + 全设备广播），**不需要动地基，只新增一个 `scan_store` + 复用广播**。
3. **PC 端本次零改动**（回执能力已完整）。

## 2. 目标架构

```
                     center-server（唯一权威 SSOT）
  ┌──────────────┐        ┌─────────────────────┐
  │ 设备 A       │  REST  │ scan_store（MySQL）  │
  │ 本地缓存     │◄──────►│  scan_sessions 表    │
  │ + 实时订阅   │        │  scan_records 表     │
  └──────────────┘        └─────────────────────┘
  ┌──────────────┐  WS broadcast「scan_changed」
  │ 设备 B/C…    │◄─────── 服务端广播给所有在线设备
  │ 本地缓存     │
  │ + 实时订阅   │
  └──────────────┘
        │
        │ 独立 WS（现状，不改）
        ▼
  PC 端 SalesRecordSystem（回 scanResult，设备端回写）
```

**核心语义**：服务端是扫码数据的**唯一权威**；设备端是「本地缓存（离线兜底）+ 实时订阅 + 进入页面拉取对齐」。

## 3. 数据模型

### 3.1 服务端 MySQL（`scan_store.py`，照 expense_store 范式）

```sql
CREATE TABLE scan_sessions (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_id VARCHAR(64) NOT NULL,          -- 全局 UUID
  name VARCHAR(128) NOT NULL,
  date VARCHAR(16) NOT NULL,                -- yyyy-MM-dd
  created_at BIGINT NOT NULL,               -- epoch ms
  updated_at BIGINT NOT NULL,               -- LWW 依据
  deleted TINYINT NOT NULL DEFAULT 0,       -- 墓碑
  UNIQUE KEY uk_session (session_id),
  INDEX idx_date (date)
);

CREATE TABLE scan_records (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  record_id VARCHAR(64) NOT NULL,           -- 全局 UUID（由 Long 改）
  session_id VARCHAR(64) NOT NULL,          -- 归属会话 UUID
  value VARCHAR(255) NOT NULL,
  format VARCHAR(32) NOT NULL,
  manual TINYINT NOT NULL DEFAULT 0,
  ts BIGINT NOT NULL,                       -- 扫码时刻 epoch ms
  upload_state VARCHAR(16) NOT NULL DEFAULT 'PENDING',  -- 见 §5 状态机
  result VARCHAR(16) NOT NULL DEFAULT '',   -- hit/duplicate/miss
  receiver VARCHAR(128) NOT NULL DEFAULT '',
  town VARCHAR(255) NOT NULL DEFAULT '',
  source_device VARCHAR(64) NOT NULL DEFAULT '',  -- 审计用，不参与同步语义
  updated_at BIGINT NOT NULL,               -- LWW 依据
  deleted TINYINT NOT NULL DEFAULT 0,       -- 墓碑
  UNIQUE KEY uk_record (record_id),
  INDEX idx_session (session_id),
  INDEX idx_value (value)
);
```

要点：
- **全局共享**：不分 `device_id`，主键就是 `session_id` / `record_id`（UUID 全局唯一）。
- **幂等 upsert**：`ON DUPLICATE KEY UPDATE`，唯一键 `session_id` / `record_id`，设备重复上传安全。
- **墓碑软删**：删除 = 置 `deleted=1`，不物理删。
- **LWW**：`updated_at` 最新赢，解决并发改同一条。

### 3.2 设备端模型（`ScanModels.kt` 改造）

```kotlin
data class ScanRecord(
    val id: String,              // Long → String 全局 UUID（改造）
    val value: String,
    val format: String,
    val timestamp: Long,
    val manual: Boolean = false,
    val uploadState: UploadState = UploadState.PENDING,  // 新增
    val receiver: String = "",    // 新增（hit 时地址）
    val town: String = "",        // 新增
    val updatedAt: Long = timestamp,  // 新增（LWW）
)
```

## 4. 同步协议

### 4.1 三条路径

| 路径 | 通道 | 方向 | 用途 |
|---|---|---|---|
| 上报变更 | REST `POST /api/scan/sync`（`BridgeApiClient`） | 设备→服务端 | 增删改会话/记录/状态，幂等 upsert |
| 实时通知 | 主 WS `message`，`event=scan_changed` | 服务端→所有设备 | 有变更就广播（含 rev） |
| 拉取对齐 | REST `GET /api/scan/snapshot?since=<rev>` | 设备→服务端 | 进入页面 / 收到广播后拉增量 |

### 4.2 版本号 rev

服务端维护**全局单调递增 `rev`**（每次变更 +1，落在记录/会话的写入事务里）。
- 设备端本地记住「已同步到的 rev」。
- 拉取：`GET /api/scan/snapshot?since=<本地rev>` → 返回 `since` 之后新增/变更的会话+记录 + 最新 rev。
- 实时：服务端收到变更 → 落库 + `broadcast(scan_changed{rev})` → 设备收到后带 `since` 拉增量。
- 「拉取对齐」和「实时推送」统一到**同一个增量拉取接口**，逻辑只有一处。

### 4.3 增量合并（设备端）

收到增量后，本地 `ScanStore` 按 `session_id` / `record_id` 合并：
- 新 id → 追加；
- 已存在且 `updated_at` 更新 → 覆盖；
- `deleted` → 移除（本地也打墓碑或直接删）。
- 合并后 `rebuildSeen()` 重建全局已见集合（跨设备去重自然生效）。

### 4.4 并发与冲突

- **追加为主**（加记录），冲突少。
- **LWW**：`updated_at` 最新赢。手机时钟 NTP 同步，够用。
- **「今日会话」自动创建**是唯一的并发敏感点：服务端权威下，`addRecord` 自动建会话也要先查服务端「今日会话」，没有才建（全局 UUID），A/B 同时打开只会有一个今日会话。

## 5. 上传状态机（需求 3）

```
PENDING ──上传发送──► SENDING ──收到回执──► HIT / MISS / DUPLICATE（终态）
   │                    │
   │                    └──发送失败/超时无回执/PC离线──► FAILED（待重传）
   └─────────────────────────────────────────────────► FAILED（PC离线，未发送）
```

- `uploadState` 取值：`PENDING`（未上传）/ `SENDING`（已发待回执，瞬时）/ `HIT` / `MISS` / `DUPLICATE` / `FAILED`（待重传）。
- 回写：`dispatchScanReceipt` 收到回执 → 按 `receipt.id`（=记录 UUID）定位记录 → 写 `uploadState + result + receiver + town` → 上报中心（触发同步）。
- **FAILED 标记**：PC 离线（state != ONLINE）、发送异常、`SENDING` 后超时（沿用现有 6s legacy 判定改为结果超时）→ 置 `FAILED`。
- **手动重传**：记录列表 FAILED 记录显示红色「待重传」+ 点击重传（复用 `uploadText` 语义，但改为**针对已有记录重传并回写**）。
- **不做自动补传**（用户拍板）：只标待重传等手动点。

## 6. 结果同步（需求 4）

结果字段（`uploadState + result + receiver + town`）就是记录的一部分，**天然随 §4 的同步机制走**：
A 手动重传拿到结果 → 回写本地 + 上报中心 → 广播 → B 的记录也显示同一结果。

## 7. 存量迁移（需求 5，重点：撞数据）

### 7.1 迁移策略

新版本首启：读本地 `scan_sessions.json` → 逐条生成全局 UUID（记录）+ 补 `updatedAt` → 全量 `POST /api/scan/sync` 幂等 upsert → 成功后清本地标记（进入「服务端权威」模式）。

### 7.2 「撞数据」的三种场景与处理

| 场景 | 撞法 | 处理 |
|---|---|---|
| **记录 id 撞** | 各设备 Long 自增从 1 开始，A 的 1 ≠ B 的 1 | 迁移时**重新生成全局 UUID**，旧 Long id 丢弃（CSV 导出不依赖 id） |
| **会话 id 撞** | UUID 概率极低 | 原样保留，服务端按 `session_id` 幂等 upsert |
| **单号内容撞** | A、B 都扫了同一单号 X | **默认保留不去重**（可能是有意义的重复；全局去重是「录入时」策略，不追溯历史） |

### 7.3 同日多会话（用户拍板：按日期合并）

现状单机下 A、B 同一天可能各建了「今日会话」（UUID 不同、可能同名）。迁移时**按 `date` 合并成一个**。

**合并算法（迁移一次性执行）**：
1. 迁移前先拉服务端全量快照（若有），与本地会话合并成一个待合并集；
2. 按 `date` 分组，每组取 `createdAt` 最小的会话为主会话（保留其 `session_id` 与 `name`）；
3. 组内所有会话的记录并入主会话，按 `ts` 升序；
4. 每条记录迁移时**新生成全局 UUID**（解决 Long 撞 id）；
5. 全量 `POST /api/scan/sync` 幂等 upsert。

结果：迁移后每个 `date` 仅一个会话，跨设备同日记录归并到同一会话。

## 8. 分阶段实现计划

| 阶段 | 内容 | 独立验证 | 回退点 |
|---|---|---|---|
| 1 | 服务端 `scan_store` + `POST /api/scan/sync` + `GET /api/scan/snapshot` + WS `scan_changed` 广播 | curl 上报/拉取 | 独立新文件，不动旧逻辑 |
| 2 | 设备端模型改造（UUID + 上传状态字段）+ `ScanStore` 本地缓存改造 + 迁移逻辑 | 编译 + 单机本地闭环 | 改前留档原文 |
| 3 | 设备端同步客户端（上报/拉取/实时订阅）+ `ScanPage` 接线 | 双设备手动验证 | 改前留档原文 |
| 4 | 上传状态机 + 回写 + 待重传 UI | 真机对 PC 验证 | 改前留档原文 |
| 5 | 存量迁移 + 多设备全链路验证 | 双设备同 server 对齐 | 迁移脚本可回退 |
| 6 | 编译 + 打包 + 发布（三步法） | aapt 复核 | — |

## 9. 决策点结论（2026-12-04 全部拍板）

1. **配置同步**：**不同步**，`ScanPrefs`（入口模式/音量/码制/去重策略/上传地址）保持各设备本地，仅数据同步。
2. **同日多会话**：**按日期合并**（见 §7.3 合并算法）。
3. **单号内容重复**：**保留不去重**（§7.2）。

其余决策点（见对话）：同 server 全设备共享一份数据；记录 id 改全局 UUID；上传失败只标待重传、不做自动补传；存量数据必须同步（撞数据按 §7.2/§7.3 处理）；PC 端零改动。
