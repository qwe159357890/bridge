# 快递扫码存储与上传架构（本地权威 + 单向上行，非多端同步）

> 结论文档。回答「快递扫码的会话管理 / 扫描数据是本地存储还是多端同步」。
> 调研日期：2026-12-04。代码基准：`app/src/main/java/my/bridge/com/scanner/` + `ui/ScanPages.kt`（截至 v0.2.07）。
> 集成调研（协议还原 / 扫描准确率 / 方案对比）见 `docs/research/barcode-scanner-integration.md`，本文只聚焦**存储与同步架构**。

---

## 〇、结论速览

| 维度 | 结论 |
|---|---|
| 会话 + 扫描记录（权威数据） | **本地文件** `filesDir/scan/scan_sessions.json`（Gson） |
| 配置项 | **本地 SharedPreferences**（`scan_config`） |
| 扫码结果 | 入库本地后**实时单向上行**到 PC 端（WebSocket），PC 只回命中回执，**不回写** |
| 是否多端同步 | **否**。是「本地为权威 + 扫码结果单向推送上报」，非双向/多端一致性同步 |
| center-server 是否存扫码数据 | **否**（服务端无任何 `putScanSessions`/扫码会话端点） |

**一句话**：会话管理（建 / 改名 / 删 / 清空）和扫描数据 **100% 在本地**，换设备 / 卸载即丢；扫码结果会**实时推送一份副本给 PC 端**供出库命中匹配，但 PC 端不反向同步会话与记录，也没有「同步状态」「离线补传」「双向对账」。

---

## 一、本地存储（权威，`ScanStore.kt`）

### 1.1 持久化位置与格式

- 文件：`context.filesDir/scan/scan_sessions.json`（`ScanStore.file()`，第 57–58 行）。
- 序列化：Gson，根对象 `PersistedData`（第 42–46 行）：

```kotlin
data class PersistedData(
    val sessions: List<ScanSession> = emptyList(),
    val seen: Map<String, String> = emptyMap(),   // 全局已见值：value → 首见日期(yyyy-MM-dd)
)
```

- 写入：单线程执行器 `scan-store`，先写 `.tmp` 再 `renameTo` 原子替换（第 292–306 行）。
- 全局已见值上限 `MAX_SEEN = 50_000`，超限按首见日期裁最旧（第 215–219 行）。

### 1.2 数据模型（`ScanModels.kt`，**无任何同步字段**）

```kotlin
data class ScanSession(
    val id: String?,          // 会话一等键（UUID）；v0.1.94 旧档缺失时迁移为 date
    val date: String,         // 创建日期 yyyy-MM-dd
    val name: String,         // 可编辑名称
    val createdAt: Long,
    val records: List<ScanRecord>,
)

data class ScanRecord(
    val id: Long,             // 本地自增 id
    val value: String,
    val format: String,       // CODE_128 / QR_CODE / MANUAL…
    val timestamp: Long,
    val manual: Boolean = false,
)
```

> **关键**：`ScanSession` / `ScanRecord` 都没有 `synced` / `serverId` / `syncedWith` 之类的字段，说明本地根本不追踪「这条记录有没有同步到远端」。

### 1.3 会话生命周期（全在本地）

- 会话一等键 = **UUID**，支持自由增删改 / 重命名（`createSession` / `renameSession` / `deleteSessionById`，第 110–142 行）。
- 扫码自动落「今日最新会话」，跨天 0 点分界自动切会话（`addRecord` 第 187–198 行）。
- 删除 / 清空会话后按剩余记录重建全局已见集合 `rebuildSeen()`（第 261–263 行）。
- CSV 导出（`exportCsv`，第 269–282 行）：`单号,码制,时间,来源` 四列，纯本地。

---

## 二、配置（`ScanPrefs.kt`，SharedPreferences）

`scan_config`，全部本地：入口模式（直接扫码 / 会话列表）、同码冷却窗口、去重策略、码制白名单、提示音 / 震动 / 音量、**上传开关 + 目标地址**。

---

## 三、上行机制（`ScanUploadClient.kt`，单向推送，非同步）

### 3.1 是什么

v0.2.02 起，把「刚入库的一条记录」通过 **明文 WebSocket**（默认端口 57891）实时推给 **PC 端 SalesRecordSystem**，协议 = Barcode to PC 超集：`helo` / `ping` / `putScanSessions` + 扩展回执 `scanResult`。

### 3.2 单向性证据（为什么不是同步）

1. **下行只有两种**：`onMessage`（第 144–174 行）只处理 `pong`（能力标志）和 `scanResult`（回执）。**没有任何「拉取会话 / 记录」的 action**。
2. **PC 不回写**：`scanResult` 只回 `hit`（命中首扫）/ `duplicate`（重复）/ `miss`（未匹配），供 UI 反馈，**不会把 PC 端的会话 / 记录写回手机**。
3. **断线不影响本地**：注释明写「断线自动重连（指数退避 5s→60s 封顶），**不影响本地扫码闭环**」「上报失败（不影响本地闭环）」（第 26、228 行）。
4. **补报不入库**：`uploadText()`（第 240–267 行）是「把任意单号发送，**不入本地库**」的纯推送路径。
5. **逐条实时，非批量**：`upload(session, record)`（第 203–229 行）扫一条发一条，与参考项目「按会话批量 + ACK」不同。

### 3.3 与参考项目「真同步」的差距（重点）

参考项目 Barcode to PC（`barcode-scanner-integration.md` §2.5）有**完整双向对账**：

- `ScanSession.syncedWith: serverUUID[]` 记录已同步到的服务端；
- 删除未同步 → `unsynced deleted` 列表，重连后补发 `deleteScanSession`；
- 断网期间扫的码不丢，重连后 `putScanSessions(sendKeystrokes=false)` 补传；
- `putScanAck` 逐条确认送达。

**Bridge 实际实现（v0.2.02）做了大幅简化**：没有 `syncedWith`、没有离线补传队列、没有删除对账、没有 ACK 补发。断网期间扫的码**只在本地**，重连后**不会自动补传**（只有手动补报入口）。这是「单向推送」与「真同步」的本质区别。

---

## 四、UI 联动（`ScanPages.kt`）

- **会话管理页** `ScanSessionListPage`（第 1368 行起）：全部会话列表（今日标签）、增删改、进入扫码；记录页头部菜单「重命名 / 清空 / 删除 / 导出 CSV」，记录行菜单「复制 / 编辑 / 删除」——全部走 `ScanStore`，纯本地。
- **上传开关**（第 652–661 行）：设置里「上传到 PC」开关 + 地址，`remember(uploadOn, uploadHostText)` 键变化即重建 `ScanUploadClient`。
- **入库后实时上报**（第 737–751 行）：`ScanStore.addRecord(...)` 成功 → `uploadClient?.upload(it, record)`。
- **上传状态徽标**（第 801–808 行）：ONLINE=PC 在线 / CONNECTING=连接中 / OFFLINE=PC 离线 / LEGACY=PC 旧版·无回执 / IDLE=未连接。

---

## 五、若要改造成「真多端同步」（方向，未实施）

当前架构下换设备 / 卸载即丢数据，且 PC 端是纯消费方。若要真同步，需补齐参考项目已验证的三件套：

1. **服务端持久化**：`server/` 新增 `scan_store`（照 `sms_store` 模式落盘 + 上限清理）+ REST 上报 / 查询端点。
2. **同步状态字段**：`ScanRecord` / `ScanSession` 增加 `syncedWith` / 服务端 id，本地记录「是否已同步」。
3. **双向对账**：离线补传队列 + 删除对账 + ACK 确认，重连后自动补差。

工作量集中在服务端存储 + 客户端对账状态机，与 Bridge 现有 `sms` 同步链同构，可复用模式。

---

## 六、版本演进脉络（存储 / 上传相关）

| 版本 | 变更 |
|---|---|
| v0.1.94 | 纯本地闭环（`scanner/` 包 + `ScanStore` json 持久化），无服务端通道 |
| v0.1.95 | 会话自由增删改（UUID 一等键）、记录级编辑 / 删除、同码冷却、入口设置 |
| v0.2.02 | 新增 `ScanUploadClient`：扫码结果实时单向上行 PC 端（Barcode to PC 协议超集） |
| v0.2.04 | 补报 / 手动上报（`uploadText`，不入本地库） |
| v0.2.06/0.2.07 | 旧版 PC 识别（LEGACY 无回执自愈）、pong 能力标志 |

> 更完整的版本脉络见 `docs/CHANGELOG.md` 快递扫码相关里程碑。
