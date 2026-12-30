# 崩溃台账（Crash Ledger）

> 宗旨：崩溃是致命问题，必须 100% 杜绝。本文档是崩溃问题的**唯一权威汇总**：
> 每次崩溃的根因、修复、以及「同类向量全量审计」的结果都记录在此。
> **下次崩溃先查本文档 §4 排障工具链，再对照 §1 时间线定性**；
> 新服务/新前台组件接入前，必须对照 §5 检查清单逐条核对。
> 修复状态总览见 §6。保活专题细节见 `docs/keepalive/design.md`（附录 3/4/5）。

---

## 1. 崩溃事件时间线（v0.1.95 ~ v0.2.01）

「Bridge 已停止运行」，dropbox 签名全部为
`ForegroundServiceDidNotStartInTimeException`（前台服务未按时挂前台）。
同签名，**三个不同根因**——同一签名 ≠ 同一根因，必须逐次实锤。

| # | 根因 | 命中版本 | 触发链 | 修复 |
|---|---|---|---|---|
| 1 | **promote 吞异常**：`startForeground()` 实际失败但异常被 catch 吞掉，5s 倒计时无人理会 | v0.1.95~98（8 次） | 兜底 Job/Receiver 拉起服务 → 挂前台抛异常（后台免疫窗口竞态）被吞 → 超时崩 | v0.1.99：不再吞，DiagLog.e 全栈记录 + 350ms×3 重试 + 耗尽 stopSelf |
| 2 | **冻结饿死**：进程被 ColorOS 冻结，排队的 `Service.onCreate` 在 30s 窗口内永远派发不下来 | v0.1.99（2 次） | onStartJob 返回 false → 任务瞬间结束 → 进程再冻结 → onCreate 饿死 | v0.2.00：JobService 返回 true + 4s 后 jobFinished；Receiver goAsync + 4s 后 finish，撑住解冻窗口 |
| 3 | **重复拉起义务悬空**：服务**已在运行**时再次 `startForegroundService()`，系统只派发 `onStartCommand`（onCreate 跳过），旧代码不补挂前台 → 义务无人履行 | v0.2.00（**8 次**：20:06~20:07 共 2 次 + 20:28~20:31 共 6 次；Frozen=false、进程存活 15.6min/39s 等） | 周期兜底 Job（~15min）到点重复拉起运行中的服务 | v0.2.01：onStartCommand 中 promoted=true 时无条件补挂前台（幂等） |

**崩溃循环机理（v0.2.00 期间 20:28~20:31 实测，每 ~44 秒一崩）**：
根因 3 崩溃后，兜底 Job 标记了「处理中」（返回 true）但进程随即崩溃，`jobFinished()`
没来得及调用 → JobScheduler 判定任务未完成 → 进程一重启**立刻重投递** → 再次义务悬空
→ 再次崩溃 → 无限循环。**止血手段**：`adb shell am force-stop my.bridge.com`
（force-stop 会清掉 JobScheduler 的待投递任务）。「崩溃循环」不是新根因的信号，
看到 40~50 秒间隔的连续同签名崩溃即按此机理理解。

放大因素：**蓝牙焦点拉锯**（v0.1.76~v0.2.00 的旧版监听器永久持有 GAIN 焦点且丢失即重抢），
每次与其它媒体 App 争焦点都把（可能冻结的）进程唤醒一次，显著放大根因 2 的触发概率。
v0.2.01 改「正常补获」：其它媒体播放即让位、停播自动补获（事件驱动零轮询），
该放大因素消除。

## 1.1 崩溃事件（v0.3.021 · 快递扫码多端同步，2026-12-04）

| 根因 | 命中版本 | 触发链 | 修复 |
|---|---|---|---|
| **Gson 反序列化 Kotlin data class 走 Unsafe 绕过构造器，新增字段默认值不生效** | v0.3.021（升级即崩，6 次） | 旧版 `scan_sessions.json` 无 `uploadState/result/receiver/town` 字段 → Gson 反序列化置 null → 迁移 `normalizeForMigration` 里 `ScanRecord.copy(...)` 非空强校验 → NPE → 迁移未完成 → 重启再崩，死循环 | v0.3.022：`ScanStore` 的 Gson 注册 `InstanceCreator`（先走构造器拿默认值再逐字段覆盖），JVM 验证通过 |

**教训**：Kotlin data class 用 Gson 反序列化时，**新增带默认值的字段对「旧存档」是 null，不是默认值**。任何 `data class` 新增字段 + Gson 持久化读旧档，都必须注册 InstanceCreator 或显式迁移兜底。`field ?: default` 对非空类型无效（编译器优化 elvis）。详细台账见 `docs/dev/scan-sync-change-ledger.md` 阶段 5。

**同批全量审计加固（2026-12-04，v0.3.022）**：InstanceCreator 只堵住了「缺失字段→null」，并未堵「字段显式为 null→null」。据此把快递扫码 7 个源文件逐行审一遍，又揪出并加固 4 处残留/裸奔向量：① `ensureLoaded` 的 sanitize + `publish()` 在 runCatching 之外（显式 null 的 date/records 仍会穿透 → copy/排序/`records.size` NPE，且在启动与进页主线程路径）→ 逐条容错 + 整档回退空数据 + publish 兜底；② 共享 `SimpleDateFormat` 并发 `format` 可能抛 `ArrayIndexOutOfBoundsException` → `synchronized(lock)` 串行化；③ `ScanState.replace` 的 `compareByDescending { it.date }` 若 date null → 比较器 NPE（主线程）→ 改 `it.key ?: ""` 比较 + runCatching 兜底；④ 手电筒 `enableTorch` 无捕获（相机已 unbind 但引用未置 null 时抛）→ runCatching。详细台账见 `docs/dev/scan-sync-change-ledger.md` 阶段 6。

## 2. 铁律（每条都有线上崩溃背书）

1. **`startForegroundService()` ≠ 「启动服务」，是「预约一次前台化义务」**：
   - 义务**按次计**——每次调用都要求一次 `startForeground()`，即使服务已在前台；
   - 服务运行中重复拉起**不走 onCreate**，`onStartCommand` 必须履行义务；
   - 义务 ~30s（实测，非文档说的 5s）内无人履行 → 系统直接崩进程。
2. **`startForeground()` 抛异常必须接住**：FGS 类型/权限校验、后台免疫窗口竞态都可能抛；
   接住后 `stopSelf()` 是唯一防崩出口（等下次拉起）。绝不允许裸调用。
3. **兜底组件必须保持「处理中」**：JobService 返回 true + 延迟 jobFinished；
   Receiver goAsync + 延迟 finish。立即返回 = 进程瞬间可被冻结，排队的 onCreate 饿死。
4. **崩溃修复必须先确认「代码到底有没有执行」**：
   - 服务端 DiagLog 缺失本身就是证据（v0.1.99 修错层的直接原因）；
   - dropbox 的 `Frozen:` / `Process-Runtime:` 字段区分「冻结饿死」（Frozen=true）与
     「运行中义务悬空」（Frozen=false、Runtime 长）。
5. **修完一个点 ≠ 修完一类**：必须按 §5 检查清单全量审计同向量调用点。
6. **崩溃循环 = 40~50 秒间隔连续同签名崩溃**：兜底组件「处理中」状态未被正常结束
   （进程在 jobFinished/finish 前崩溃）导致任务重投递。先 force-stop 止血，再修根因。

## 3. 全量审计结果（2026-10-30，v0.2.01）

### 3.1 `startForegroundService` 全部调用点 → 服务映射

| 调用点 | 目标服务 | 后台启动异常防护 | 义务履行 | 状态 |
|---|---|---|---|---|
| `BridgeApplication.onCreate`（启动） | KeepAliveService | try/catch（start 内） | onCreate promoteWithRetry + onStartCommand 补挂（v0.2.01） | ✅ |
| `KeepAliveJobService.onStartJob`（15min 兜底） | KeepAliveService | try/catch | 同上 + 保持处理中 4s（v0.2.00） | ✅ |
| `KeepAliveReceiver.onReceive`（15min 闹钟兜底） | KeepAliveService | try/catch | 同上 + goAsync 4s（v0.2.00） | ✅ |
| `KeepAliveService.refresh`（设置页开关） | KeepAliveService | try/catch | 同上 | ✅ |
| `AudioRelayService.start`（UI「连接」按钮） | AudioRelayService | try/catch（v0.2.01 补） | startRelay 挂前台；**运行中重复拉起补挂（v0.2.01 补）** | ✅ |
| `AudioRelayService.stop/setVolume` | AudioRelayService | 走普通 `startService`，无义务 | 有运行守卫，不误拉起 | ✅ |
| 通知「停止接收」按钮（PendingIntent.getService） | AudioRelayService | 普通 startService | — | ✅ |
| `CommandModule`×4（screenshot/photo/video/audio 命令） | MediaCaptureService | 全部 try/catch | onStartCommand 主路径挂前台；**并发拒绝路径补挂（v0.2.01 补）**；挂前台异常 catch+stopSelf（v0.2.01 补） | ✅ |
| `VntMeshController.start`（组网页「开始组网」+ `vnt_start` 命令 + **`VntAutoStart.tryStart` 冷启动自动组网 v0.2.31**，v0.2.30 起） | VntVpnService（specialUse） | try/catch（start 内，三个入口共用） | **onCreate 挂前台 + onStartCommand 每次幂等补挂**；`startForeground` try/catch + 失败 `stopSelf`；返回 `START_NOT_STICKY`（进程被杀不自动复活）；manifest 四件套齐全 | ✅ 按 §5 清单逐条落实；**v0.2.31 新入口**放在 `MainActivity.onStart`（Activity 已可见，避开 Android 12+ 后台 FGS 限制），每实例仅一次、失败不重试，**不新增义务点**（仍走同一个 `start()`）；**v0.2.32 核心换 1.x 后服务类名 / Manifest / 调用点 / 冷启动入口全部未变**，仅内部启动时序改为 native 回调 `generateTun` 里建 TUN，仍不新增义务点 |
| `LockConfigServerController.start`（APP 工具页「🔐 门锁配置」→「启动本地服务」按钮，v0.09.001 起） | LockConfigServerService（specialUse，通知 ID 2104） | try/catch（start 内） | **onCreate 挂前台 + onStartCommand 每次幂等补挂**；`startForeground` try/catch + 失败 `stopSelf`；返回 `START_STICKY`（意愿 serverEnabled=true 时进程被杀后系统重建服务，onStartCommand null intent 分支自动重启本地 HTTP 服务）；manifest specialUse + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 齐全 | ✅ 按 §5 清单逐条落实；`stop()` 走普通 `startService` 且**未运行不拉起**；通知栏「停止」按钮走 PendingIntent.getService(ACTION_STOP) 无前台义务 |
| `SshServerController.start`（APP「设置→连接→SSH 服务」开关 + `ssh_start` 命令 + **`SshAutoStart.tryStart` 自愈链：BOOT/MY_PACKAGE_REPLACED receiver + MainActivity.onStart + START_STICKY 重建**，v0.2.34 起） | SshServerService（specialUse，通知 ID 2103） | try/catch（start 内，全部入口共用） | **onCreate 挂前台 + onStartCommand 每次幂等补挂**；`startForeground` try/catch + 失败 `stopSelf`；返回 `START_STICKY`（**与 VNT 相反**：意愿 enabled=true 时进程被杀后系统重建服务，onStartCommand null intent 分支据此自动重启 sshd）；manifest specialUse + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 齐全 | ✅ 按 §5 清单逐条落实；自愈链入口 `SshBootReceiver` 在开机广播（系统豁免后台 FGS 限制）+ `MainActivity.onStart`（Activity 已可见）；`stop()` 走普通 `startService` 且**未运行不拉起**（VNT 僵尸服务同款防护），不新增义务点 |

### 3.2 其它已消除/已验证的崩溃向量

| 向量 | 结论 |
|---|---|
| `RejectedExecutionException`（executor shutdown 后迟到回调） | `util/SafeExecutors.kt` 统一包装，静默丢弃（v0.1.98，独立加固） |
| WS 发送异常穿透 | `sendBusinessMessage` 全 try/catch 返回 Boolean；未连接静默丢弃 |
| 协程未捕获异常 | CrashReporter 兜底上报；长生命周期 scope 均为 SupervisorJob |
| FGS 类型/权限声明缺失（Android 14 硬校验） | manifest 已声明齐全：`FOREGROUND_SERVICE` + mediaPlayback/mediaProjection/camera/microphone 全套权限与 `foregroundServiceType` |
| HeadlessSmsSendService / BridgeAccessibilityService | 非 FGS，无此向量 |
| 崩溃上报链路 | CrashReporter v0.1.98 重写后已通：同步落盘 `files/crash/last_crash.txt` + runBlocking 3.5s 上报 + 启动补传；服务端 MySQL 日志库可查 |

## 4. 排障工具链（下次崩溃按此顺序）

0. **正在崩溃循环时先止血**：`adb shell am force-stop my.bridge.com`
   （同时清掉 JobScheduler 待投递任务，打破循环）。
1. **服务端日志库**（首选，已打通）：
   `server/.venv/Scripts/python.exe` +
   `from app.config import get_settings; from app.core.log_store import build_log_store;
   store = build_log_store(get_settings().locations.mysql); store.list('<device_id>', limit=60)`
   设备列表：`store.devices()`。Crash 记录含时间/版本/完整堆栈。
2. **adb dropbox 历史堆栈**（设备在手时）：
   - 列表：`adb shell dumpsys dropbox | grep data_app_crash`
   - 详情：`adb shell dumpsys dropbox --print <YYYY-mm-dd> <HH:MM:SS> data_app_crash`
   - **先看 `Frozen:` 和 `Process-Runtime:` 字段**定根因方向（§2 铁律 4）。
3. **events buffer 时间线**：`am_crash` / `wm_*` / `notification_*` 还原前后事件。
4. adb 走无线（单命令内 `connect 192.168.31.109:5555` + 操作，server 会被回收）。

## 5. 新前台服务接入检查清单（逐条打勾后才准合入）

- [ ] manifest 声明 `foregroundServiceType` + 对应 `FOREGROUND_SERVICE_*` 权限；
- [ ] 所有 `startForegroundService` 调用点 try/catch（后台启动限制会抛异常）；
- [ ] `onCreate` 挂前台，且 `startForeground` 有 try/catch + 失败 stopSelf 防崩；
- [ ] **`onStartCommand` 对每次拉起都履行前台化义务**（promoted 后补挂幂等），
      不依赖「onCreate 一定会执行」；
- [ ] 任何早退分支（拒绝/守卫/STOP）返回前都确认义务已履行；
- [ ] 有后台兜底（Job/Alarm）拉起时：返回 true / goAsync 保持「处理中」≥4s；
- [ ] 新调用点登记到本文档 §3.1 表格。

## 6. 修复状态总览（随版本更新维护）

| 根因 | 修复版本 | 落地验证 |
|---|---|---|
| 1 promote 吞异常 | v0.1.99 | ✅ 该形态未再复现 |
| 2 冻结饿死 | v0.2.00 | ✅ 该形态未再复现 |
| 3 重复拉起义务悬空（含 3 个服务的同款修复） | v0.2.01 | ✅ 已验证（2026-10-30 21:12 装机，观察 27min 跨 2 次周期 Job：dropbox 零新增崩溃（最后一次=20:57:37 v0.2.00），服务端日志库 0 条 Crash/ERROR） |
| 放大因素：蓝牙焦点拉锯 | v0.2.01（改「正常补获」） | ✅ 崩溃维度已随观察期验证；按键行为待日常使用中确认（其它媒体播放不抢停、停播后按键回归） |
| Gson 反序列化新增字段 null 穿透（快递扫码，启动即崩） | v0.3.022（InstanceCreator）+ 同批全量审计加固 4 处 | ⏳ 真机回归待做（升级不崩 / 旧档迁移 / 双设备同步） |

**v0.2.01 一揽子内容**：三服务义务悬空修复（KeepAlive/AudioRelay/MediaCapture）+
蓝牙按键正常补获 + CrashReporter 链路确认可用（服务端 MySQL 已见 Crash 记录）。

**v0.2.30 预防性接入（非崩溃修复）**：新增 `VntVpnService`（`specialUse` 前台服务，VNT 组网）。
接入前按 §5 清单逐条核对：① manifest 声明 `FOREGROUND_SERVICE_SPECIAL_USE` 权限 +
`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` + `BIND_VPN_SERVICE` 四件套；
② 唯一调用点 `VntMeshController.start()` try/catch；③ `onCreate` 挂前台且
`startForeground` try/catch + 失败 `stopSelf()`；④ `onStartCommand` **每次拉起都幂等补挂**
（不依赖 onCreate）；⑤ STOP / intent 为空的早退分支返回前义务已履行；
⑥ 返回 `START_NOT_STICKY`（进程被杀不自动复活，满足「退出即整体结束」最高优先级）；
⑦ 调用点已登记 §3.1。⚠️ native 侧（Rust）崩溃不受 CrashReporter 捕获，真机排障需看 logcat/tombstone。

**v0.2.32 核心替换（非崩溃修复）**：VNT 核心从 2.0.11 换成官方 VntApp `v1.2.9` Java JNI 版。
`VntVpnService` 类名、`specialUse` 四件套、`VntMeshController.start()` 唯一调用点、
`MainActivity.onStart` 冷启动入口**全部未变**，故 §3.1 的义务点结论继续有效。变的只是内部时序：
2.x 是 Java 先建 TUN 再 `startTun(fd)`；1.x 是 `new Vnt(Config, CallBack)` 后由 native 在
`generateTun` 回调里反过来向 Java 要 fd。错误通道从 `nextEvent()` 改为 `CallBack.error(ErrorInfo)`：
构造期错误单独记 `startupError`，`Vnt()` 返回后立刻转 ERROR 并保留原因（沿用 v0.2.31
「`finally` 不吞 ERROR」修复）；native 对象 `close()` 统一放在 worker 的 `finally`，避免另一线程
仍在 `awaitTimeout` 时并发 drop 造成 use-after-free。**未新增任何前台服务义务点。**

## 7. 关联运维事件备忘（非崩溃，但排查时易混淆）

| 事件 | 现象 | 根因与修复 | 教训 |
|---|---|---|---|
| 更新失败误报（2026-10-30 21:05） | 客户端提示版本校验失败，拒绝安装 v0.2.01 | 服务端 `_scan_latest` 用整数元组回拼版本串，"0.2.01"→"0.2.1" 吃掉前导零，触发客户端「改名冒充」防伪校验。修复：服务端保留原始版本串 + 客户端比对数值归一化 | 防伪校验比对的是**字符串相等**，任何格式归一化差异都会误伤；版本语义比较一律走数值归一化 |
| 排查期误杀 8000 端口进程 | 本机另一 main.py 实例（非 Bridge）被停止 | 重启服务器前未先核对端口归属 | 杀进程前必须 `Get-NetTCPConnection` 核对端口→进程映射；Bridge 服务器 = server/.venv python + 端口 **15160**（config.yaml） |
