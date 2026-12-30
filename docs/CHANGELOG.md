> **⚠️ 锚点铁律（必须百分之百遵守）：所有锚点描述必须使用汉语，包括文档中的锚点内容与推送到仓库时的提交描述（commit message），一律禁止使用英文或其他语言。**

# Bridge 变更记录（CHANGELOG）

> 记录版本里程碑与关键修复脉络。细节见对应专题文档，工作日志见 `.workbuddy/memory/`。

---

## 📐 里程碑记录规范（新增条目照此执行，源自 v0.1.83→v0.1.93 梳理经验）

1. **先对齐事实源，再动笔**：以 git 提交 + 工作日志（`.workbuddy/memory/` 当日文件）逐版核对；
   本地历史断档时以工作日志为准（其中逐版记录了提交 sha 与改动内容）。
2. **按脉络组织，不按版本堆砌**：一个里程碑 = 一条完整脉络（问题 → 演进 → 收敛），
   版本号只是脉络上的节点；并行多条主线时合并为一个里程碑，开头「节点意义」点明几条脉络，
   各设「脉络N · 名称（版本区间）」小节。
3. **逐版本一条精炼记录**：每版一行「**版本 + 定位短语**：根因 → 修复/决策」；
   是补丁就标「（仍是补丁）」，是根治就标「根治」，让收敛路径一眼可见。
4. **提炼不照搬**：日志是全量细节，CHANGELOG 只留「以后还会用到的」——根因结论、
   方案取舍、验证结果与边界；文件清单、命令、临时坑留给专题文档和日志。
5. **结尾必有「关键经验沉淀」**：每条 = **结论加粗** + 一句根因/证据 + 一句可复用做法；
   禁止写成流水账，只收跨版本、跨场景仍成立的教训。
6. **写完自查**：每个版本区间是否都有对应条目（不许跳版）；每条是否回答了
   「当时为什么坏、现在为什么好、以后怎么避免」。

---

## 2026-12-30 · ⚙️ 蓝牙门锁新增电机时序参数 open_ms/close_ms 与重要警告交互（v0.11.002）

**节点意义**：对接项目 esp32BleUnlockAdapter 更新需求：`open_ms`/`close_ms` 由只读调整为可远程配置（默认均 1000ms，范围 200~3000ms），字段数 11→13，要求 APP 端用户点击/尝试调节这两个字段时必须弹出重要警告，确认后才允许修改、取消保持原值。

**现在做什么**：
- **字段与默认值对齐**（`LockConfigBleLockSchema.kt`）：`BLE_LOCK_FIELDS`、`EDITABLE_FIELDS` 新增 `open_ms`、`close_ms`（顺序 keys…scan_cycle_ms, open_ms, close_ms, lock_delay_s, remote_auto_lock_s），`INT_RANGES` 均 200..3000，`factoryDefaults()` 默认 1000/1000，`FIELD_LABELS` 使用「电机开锁通电时长 open_ms」「电机上锁通电时长 close_ms」；validateSettings/diffFromDefaults/displayDraft 自动生效。
- **重要参数警告机制**（`LockConfigSchema.kt`、`LockConfigPage.kt`、门锁/三轮车 Schema）：`LockConfigSpec` 新增 `criticalFieldWarnings: Map<String, String>`（门锁/三轮车 emptyMap；蓝牙门锁为 open_ms/close_ms 两条完整警告文案）；页面 `GroupCard` 对critical 字段默认渲染 `CriticalFieldLockedField`（点击修改（需确认）锁定行），点击弹出「重要参数警告」AlertDialog：确认「确认并允许调整」后才切换为可编辑 ConfigTextField，取消「取消（保持原值）」不改动草稿保持原值；警告明确说明过短可能导致开锁/上锁不到位、过长可能电机堵转发热甚至损坏、默认 1000ms、范围 200~3000ms、保存后需板子重新上电/复位拉取生效。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（版本头、三方案对比表 13 项、7.3 字段表新增两行与警告交互说明）、`docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.11.002` / `11000002`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=11000002` / `versionName=0.11.002`，APK 189,032,260 字节，sha256 `FC629C53D7EC7B2A6BA74DA72EA40C25003FDFA2927717017BF9CCC18BDABBE9`；上传魔百盒更新通道（旧 0.11.001 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.11.002，两端 sha256 一致）。

**关键经验沉淀**：
- **危险参数用「锁定行 + 确认后才解锁」比可编辑框焦点拦截更可靠**：OutlinedTextField 点击/聚焦与编辑态耦合，直接做成只读点击行 → 警告弹窗 → 确认后才渲染输入框，天然满足「点击必弹、取消保持原值、确认后才能改」，不依赖焦点事件且不会误改草稿。
- **字段清单交给方案集中声明**：把警告字段与文案做成 `LockConfigSpec.criticalFieldWarnings`，门锁/三轮车返回空表零影响，后续其它方案要加危险参数只需补 map 与字段/范围/默认值。

### 仓库同步锚点（蓝牙门锁 v0.11.002）

| 项 | 值 |
|---|---|
| main 同步提交 | `1d28e5fbeeca10ac196440e40e9056cb98e1c3bb`（GitHub API 通道，10 个文件，一次提交；锚点回填为后续文档小提交） |
| 更新通道产物（mbh） | `bridge-v0.11.002.apk`，sha256 `FC629C53D7EC7B2A6BA74DA72EA40C25003FDFA2927717017BF9CCC18BDABBE9`，189,032,260 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=11000002` / `versionName=0.11.002` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.11.002.apk` 与 `update.json`（version 0.11.002 / versionCode 11000002） |
| 真机验收 | 待用户检查更新安装后实测：蓝牙门锁页面 open_ms/close_ms 锁定展示、点击弹警告、确认后可改/取消保持原值、越界校验、保存与板子拉取 |

---

## 2026-12-30 · 📦 仓库全量同步落盘：补推 v0.3.132→v0.11.001 全部功能与差值总结（182 新增 + 14 修改）

**节点意义**：上一次 GitHub 仓库推送停留在 v0.3.131（2026-12-26，提交 `1f70052bd5354ae34e57c288db9eb9069c347871` + 锚点提交 `8add6e6c9d149f3afa099d8411ac757f97bf6a8f`）；此后本地连续完成了计算器、秒表、指南针、尺子、斗地主、配置从服务器（门锁/三轮车/蓝牙门锁三方案）等全部功能但均只上传魔百盒更新通道未推仓库。本次按用户要求：比对远程 main 与当前工作区全部差值 → 形成完整中文落盘文档 → 补充详细中文锚点 → 通过 GitHub API 一次推送到 main。

**差值比对结论（GitHub API 递归 tree vs 本地原始 blob SHA-1）**：
- 基线远程 main：`8add6e6c9d149f3afa099d8411ac757f97bf6a8f`（1103 个 blob），对比范围覆盖 app/core/server/docs/assets/design/tools 等可同步范围共 1117 个候选；
- **新增 182 个**、**实质修改 14 个**、内容未变 777 个；另有 13 个仅 CRLF/LF 换行差异文件按 LF 归一后内容完全一致，不纳入推送；
- 每次推送前先与远程 tree 做原始 SHA 比对，避免把远程 CRLF 存量文件误判为修改（首次按 LF 归一比对曾误报 158 个修改，改用原始字节 SHA 后仅剩 27 个，再剔除 13 个纯换行差异得 14 个真实修改）。

**新增功能脉络（182 新增文件）**：
- **计算器**（v0.3.132→v0.04.004，6 文件）：BigDecimal 精确十进制引擎、按键输入状态机、纸感界面、计算过程高度自适应与完整历史（200 条）；专用 PNG 图标。
- **秒表**（v0.05.001，4 文件）：模拟表盘/30 分钟子表盘/平滑秒针/76dp 大按钮/计次最快最慢/墙钟时间戳续计；专用 PNG 图标。
- **指南针 + 尺子**（v0.06.001/v0.07.001，5 文件）：真北校正指南针与 8 字校准/水平气泡；屏幕尺硬币校准 + CameraX 双步参照物测距、可调端点与水平吸附；矢量图标。
- **斗地主**（v0.08.001/002，9 文件源码 + 129 条 res/raw 音频 + 图标 + 原型 HTML + 指南/报告）：13 类牌型规则、三档 AI、完整叫抢加倍出牌结算、精确报牌语音与 BGM、强制横屏牌桌、Gson 存档；ProGuard 补 6 条 keep。
- **配置从服务器**（v0.09.001→v0.11.001，15 文件 + 指南）：本地 15167 HTTP 从服务器与前台服务（通知 ID 经 2104→2106 避开极控冲突）、门锁/三轮车/蓝牙门锁三方案抽象（Profile + Spec）、刷新全部与两阶段平台标识校验（platform/X-Platform）、板子拉取记录与中转上报、蓝牙钥匙独立管理窗口与输入格式化、三轮车默认值同步、蓝牙门锁 11 项/5 把默认钥匙/至少保留 1 把。
- 其余新增：6 篇使用文档、1 份可行性报告、1 份服务端收音机目录 `server/data/radio/stations.json`。

**实质修改（14 个）**：`app/build.gradle.kts`（版本号 0.3.131→0.11.001 与全量版本注释）、`proguard-rules.pro`、`AndroidManifest.xml`（LockConfigServerService）、`GameHubPage.kt`/`GameUiState.kt`（斗地主入口/图标/横屏）、`MainScreen.kt`（六个新页面覆盖层）、`ToolsPage.kt`（新工具入口与排序）、`docs/CHANGELOG.md`、`docs/INDEX.md`、`docs/dev/crash-ledger.md`、`docs/dev/release-pipeline.md`（新版本号规则与映射公式）、`docs/guides/游戏.md`、`server/data/updates/update.json`、`tools/release/release.py`（新版本号校验/映射/递增）。另新增本同步落盘文档与同步脚本。

**完整落盘文档**：[docs/dev/仓库同步差异总结_v0.3.131至v0.11.001.md](dev/仓库同步差异总结_v0.3.131至v0.11.001.md)（含逐模块文件清单、13 个仅换行差异、未推送排除清单与同步锚点）。

**未推送 / 排除**：`librtcsdk.so`（20MB 密钥扫描约定）、`gradlew`/`gradlew.bat`（避免 Windows CRLF 覆盖 Linux 可执行权限）、`assets/design/sounds` 131 个原型重复 mp3、`data/radio/stations.json` 中间产物、`docs/dev/snapshots`、token/本地配置/构建产物/历史 API 发布脚本等；斗地主 129 条 `res/raw/ddz_*.mp3` 因原生代码直接引用必须随代码推送（约 3.69MB）。

**关键经验沉淀**：
- **API 同步前必须用远程 tree 的原始 blob SHA 比对本地原始字节**：先前对文本做 LF 归一后再比 SHA，会把远程存量 CRLF 文件（约 130 个）误判为已修改并引入无意义 blob；改为原始 SHA 比对后再单独判断纯换行差异，才能得到真实修改集（14 个）。
- **本地 git refs 与远程 API 提交是两套状态**：历史推送走 GitHub API 直写 main，本地分支落后/分叉属预期，判断同步差值必须以远程 API tree 为准而不是 `git status`；同时旧锚点里「未推送」的说明由本条总锚点统一接管。
- **代码与资源必须成对推送否则仓库不可编译**：斗地主原生代码引用 129 个 raw mp3，虽然原型音频可省，但 `res/raw/ddz_*.mp3` 必须随代码同步，避免日后手动触发 CI 构建失败。

### 仓库同步锚点（全量补推 v0.3.132→v0.11.001）

| 项 | 值 |
|---|---|
| 同步前远程 main | `8add6e6c9d149f3afa099d8411ac757f97bf6a8f`（v0.3.131 锚点提交，代码提交 `1f70052bd5354ae34e57c288db9eb9069c347871`） |
| 本次同步提交 | `be77fe06a8707ce03cfcee9bdbd73c0efbcea18b`（GitHub API 通道，198 个文件：184 新增 + 14 修改，一次提交；本条锚点回填为后续文档小提交） |
| 推送方式 | GitHub Git Data API（blob→tree→commit→PATCH main），只推 main，不建标签、不触发 Actions（workflow 仅 `v*` 标签触发） |
| 推送脚本 | `tools/release/api_push_v0_11_001_sync.py` |
| 推送范围 | 198 个文件：新增 184 个（基础差值 182 个 + 落盘文档 + 同步脚本）+ 实质修改 14 个（含 CHANGELOG/INDEX 锚点与索引登记） |
| 落盘文档 | `docs/dev/仓库同步差异总结_v0.3.131至v0.11.001.md`（已在 `docs/INDEX.md` 登记） |
| 排除清单 | `librtcsdk.so`、`gradlew/gradlew.bat`、`assets/design/sounds`、`data/radio/stations.json`、`docs/dev/snapshots`、敏感/本地产物、历史发布脚本等（详见落盘文档第七节） |
| 验证 | 推送后再次对远程 main 递归 tree 与本地做原始 SHA 比对，除排除项外应无待同步文件 |

---

## 2026-12-30 · 🔐 配置从服务器新增第三方案：蓝牙门锁（esp32BleUnlockAdapter，v0.11.001）

**节点意义**：第三个智能家居项目 esp32BleUnlockAdapter（ESP32-C3 蓝牙电机智能锁）提出对接需求（docs/调研/手机APP配置从服务器需求方案_蓝牙门锁.md），复用既有配置从服务器框架新增第三方案 BLE_LOCK（门锁/三轮车/蓝牙门锁三方案并行、单端口独立存储互不串扰）。

**现在做了什么**：
- **第三方案 Profile**（`LockConfigProfile.kt`）：新增 `BLE_LOCK`（storageSuffix=`_blelock`，displayName=蓝牙门锁配置，shortName=蓝牙门锁，boardLabel=蓝牙门锁板，serviceName=`esp32BleUnlockAdapter-remote-config`，platform=`esp32BleUnlockAdapter`，notificationTitle=蓝牙门锁配置从服务器运行中，defaultDeviceId=`ruhumen302`）；Store 预置默认设备与添加设备 pending 逻辑推广为 `defaultDeviceId != null`；平台不匹配文案新增 esp32BleUnlockAdapter（蓝牙门锁）。
- **新增 Schema**（`LockConfigBleLockSchema.kt`）：11 项全小写字段/3 组，默认值与板端 config_store.py 1:1（keys 默认 5 把含阈值、rssi_on=-80、rssi_off=-90、hit_frames=1、far_frames=3、far_hold_s=8、loss_timeout_s=15、scan_mode=快、scan_cycle_ms=2000、lock_delay_s=5、remote_auto_lock_s=30）；validateSettings 逐字对齐 PC 校验与中文错误文案（整数范围、全局 rssi_on > rssi_off、far_hold_s < loss_timeout_s、keys 最多 10 且至少 1 把、名称必填禁空白 ≤32、MAC 规范化去冒号/短横线/空格转大写分组、UUID 8~32 位十六进制允许末尾单个 `*`、名称/MAC/UUID 去重、单钥匙生效阈值与全局阈值交叉校验 on > off）；`emptyKeysWarning` 返回「蓝牙钥匙至少保留 1 把，否则板子无法蓝牙开锁，请先填好钥匙并保存」；`diffFromDefaults` 钥匙按规范化签名比较。
- **弹窗与校验接口增强**（`LockConfigSchema.kt`、`LockConfigPage.kt`、门锁/三轮车 Schema）：`LockConfigSpec` 新增 `minKeys`（蓝牙门锁=1，删除最后一把时弹窗内拒绝并提示）；`validateKeyInput` 增加当前表单全局 `rssi_on/rssi_off` 参数以支持蓝牙门锁单边阈值交叉校验；共享 `normalizeMacInput` 同时支持短横线分隔；蓝牙门锁启用钥匙管理弹窗与「自动下一UUID」前缀。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（版本头、三方案对比表、三方案切换文案、新增 7.3 蓝牙门锁方案、七-补平台标识映射）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.11.001` / `11000001`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=11000001` / `versionName=0.11.001`，APK 189,015,880 字节，sha256 `5797DD8452BA290665DA6901FCDB552A4A8F294D9A4D7515EC43E87EC115A368`；上传魔百盒更新通道（旧 0.10.007 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.11.001，两端 sha256 一致）。

**关键经验沉淀**：
- **第三方案几乎零框架改动**：得益于此前把字段/校验/钥匙规则抽成 `LockConfigSpec` 与 Profile 属性驱动，本次只需新增 Profile + Schema，并在接口补两个小能力（minKeys、单钥匙校验带全局阈值参数），HTTP 服务/刷新平台校验/拉取记录/中转上报/存储隔离/UI 表单自动适配。
- **先读对面 config_store.py 再写 Schema**：不同项目校验细节与文案差异大（蓝牙门锁 keys 至少 1 把、单边阈值与全局交叉校验、MAC 支持短横线、UUID 8~32+*），逐条对照源码移植可避免默认值与错误文案漂移。

### 仓库同步锚点（配置从服务器 v0.11.001）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.11.001.apk`，sha256 `5797DD8452BA290665DA6901FCDB552A4A8F294D9A4D7515EC43E87EC115A368`，189,015,880 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=11000001` / `versionName=0.11.001` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.11.001.apk` 与 `update.json`（version 0.11.001 / versionCode 11000001） |
| 真机验收 | 待用户检查更新安装后实测：三方案切换、蓝牙门锁默认设备 ruhumen302 未保存 404、钥匙管理窗口与校验、平台不匹配弹窗、板子上电蓝灯快闪拉取 |

---

## 2026-12-30 · 🏷️ 配置从服务器对接多项目平台标识 platform 校验（v0.10.007）

**节点意义**：门锁项目新增 `espS3_220unlock/docs/12_多项目平台标识对接说明.md`：两项目共用 15167 端口，要求 App 刷新时校验服务器 `platform` 标识，不匹配或缺失则整次拒绝并弹窗，防止门锁/三轮车设备与配置互相污染。

**现在做了什么**：
- **方案平台标识**（`LockConfigProfile.kt`）：新增 `platform` 属性，门锁 `espS3_220unlock`、三轮车 `espAutoUnlock`。
- **Web 客户端严格校验**（`LockConfigWebClient.kt`、`LockConfigModels.kt`）：新增 `extractPlatform`（优先 JSON 顶层 `platform` 字符串，缺失用响应头 `X-Platform` 兜底）；`fetchDeviceList` 与 `fetch` 均在解析业务数据前校验（含 404/400 等错误响应），不匹配或缺失返回 `DeviceListOutcome.PlatformMismatch` / `RefreshOutcome.PlatformMismatch`。
- **刷新两阶段与弹窗**（`LockConfigPageState.kt`、`LockConfigPage.kt`）：刷新全部设备时设备列表平台不匹配立即中止；单设备阶段先全部拉取并校验平台，全部一致后才写本地，任一不匹配整次取消且不修改任何本地数据/设备列表；设置 `platformMismatchMessage` 并弹出 AlertDialog（区分连错项目与缺失标识两种文案），最近刷新结果记录「平台不匹配，本次刷新已取消（本地配置未修改）」。
- **手机本地服务器同步增加标识**（`LockConfigServer.kt`）：`sendJson` 统一向所有 JSON 响应注入 `platform` 字段并写 `X-Platform` 响应头（覆盖 `/health`、`/api/config` 200/404/400 与所有错误 JSON）；板子忽略多余字段不受影响。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（新增「七-补」平台标识校验章节）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.007` / `10000007`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000007` / `versionName=0.10.007`，APK 188,999,496 字节，sha256 `19077D4E3454957370151A3113B9831BD2BDE693B03CD568051FB2373DE14960`；上传魔百盒更新通道（旧 0.10.006 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.007，两端 sha256 一致）。

**关键经验沉淀**：
- **平台校验必须先于业务状态码**：404/400 等错误响应也可能来自错误项目服务器，若先按状态码判断会把平台不匹配误报为「未配置该设备」；校验顺序必须先提取 `platform`（JSON 字段优先、响应头兜底），缺失同样视为拒绝。
- **整批刷新采用两阶段（先全部校验再落盘）**：先在内存收集全部设备响应并校验平台，全部通过后才写入本地存储，从根上避免「前半批已写、后半批发现平台不匹配」导致本地数据被部分污染。
- **上线顺序约束**：严格校验要求两台 PC 主服务器先返回 `platform`（门锁已完成、三轮车待其作者按第四节更新）；旧版无标识服务器会被 App 拒绝并弹窗提示，不会破坏本地数据。

### 仓库同步锚点（配置从服务器 v0.10.007）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.007.apk`，sha256 `19077D4E3454957370151A3113B9831BD2BDE693B03CD568051FB2373DE14960`，188,999,496 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000007` / `versionName=0.10.007` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.007.apk` 与 `update.json`（version 0.10.007 / versionCode 10000007） |
| 真机验收 | 待用户检查更新安装后实测：同项目刷新正常、错项目/缺失标识弹窗且本地不变、门锁板与三轮车板本地拉取正常 |

---

## 2026-12-30 · 🔧 三轮车方案出厂默认值同步（v0.10.006）

**节点意义**：espAutoUnlock 项目在需求方案新增第八节，要求 App 同步 2026-12-30 出厂默认值调整（协议、字段名、校验规则均不变）：`rssi_on -60→-80`、`rssi_off -75→-90`、`log_level 2→0`，使默认值与实车板/Web 主服务器一致，避免保存时误判覆盖项。

**核查结果**：对照 `espAutoUnlock/src/config.py` 确认仅上述三项默认值变化（`log_level: LOG_DEBUG = 0`），config_store 校验、config_server 协议（`/api/config`、`/api/admin/*`、`/api/report/pull`、`/health`）均未变；App 端只需改动三轮车 `factoryDefaults()`，`validateSettings`/`diffFromDefaults`/`displayDraft` 已统一以 `factoryDefaults()` 为基准，无需其它逻辑改动。

**现在做了什么**：
- `LockConfigTricycleSchema.factoryDefaults()`：`rssi_on=-80`、`rssi_off=-90`、`log_level=0`（其余字段默认值不变；跨字段约束 `rssi_on > rssi_off` 仍成立 -80 > -90）；未修改这三项保存时差量覆盖项 JSON 不包含它们；门锁方案不受影响。
- **文档与发布**：更新 `docs/guides/配置从服务器.md` §7.2 默认值表三行与说明、`docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.006` / `10000006`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000006` / `versionName=0.10.006`，APK 188,999,496 字节，sha256 `AAACEA8ACFC462471811D90936F5CAAD2F666ECB42EBCF54544888C41E027211`；上传魔百盒更新通道（旧 0.10.005 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.006，两端 sha256 一致）。

**关键经验沉淀**：
- **默认值变更只动 `factoryDefaults()` 即可全链路生效**：因为显示草稿（默认+覆盖项合并）、校验基准、差量计算（与默认比较）都引用同一默认值来源，改一处即可同时满足「新设备显示新默认」「不改默认保存不产生覆盖项」「与 Web/板子差量语义一致」。

### 仓库同步锚点（配置从服务器 v0.10.006）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.006.apk`，sha256 `AAACEA8ACFC462471811D90936F5CAAD2F666ECB42EBCF54544888C41E027211`，188,999,496 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000006` / `versionName=0.10.006` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.006.apk` 与 `update.json`（version 0.10.006 / versionCode 10000006） |
| 真机验收 | 待用户检查更新安装后实测：三轮车新设备/默认显示 -80/-90/0，未修改三项保存覆盖项 JSON 不含三项 |

---

## 2026-12-30 · 🔑 三轮车方案同步蓝牙钥匙优化：通用钥匙管理窗口 + 方案化校验/格式化（v0.10.005）

**节点意义**：用户要求三个关联项目保持最新：espAutoUnlock（三轮车）后续也会同步蓝牙钥匙管理窗口与格式化优化，因此 App 端提前把三轮车方案也升级到同一套交互。

**现在做了什么**：
- **通用化钥匙管理窗口**：`LockConfigSpec` 新增 `keyManagerRuleSummary` 与 `validateKeyInput(input, list, editIndex)`（返回规范化钥匙 + 中文错误）；页面 `DoorKeyEditorBlock/DoorKeyManagerDialog` 重构为通用 `KeyManagerEditorBlock/KeyManagerDialog`，门锁/三轮车共用，占位提示、规则提示、上限与自动下一 UUID 按钮均由方案配置驱动。
- **三轮车启用独立管理窗口**：`TricycleConfigSchema` 开启 `useKeyManagerDialog = true`（`keyUuidAutoPrefix = null` 不显示自动下一 UUID）；校验/规范化规则：名称必填且禁空白、MAC/UUID 不能同时为空、UUID 必须 32 位十六进制（去空白/去连字符/转小写、不允许 `*`）、名称/MAC/UUID 列表内去重（编辑跳过自身）、可选阈值 -120~0 且 on>off、最多 10 把；MAC 支持无冒号/空白输入自动转大写分组。
- **提交前规范化**：`TricycleConfigSchema.draftToCandidateJson` 同样在生成候选前规范化名称/MAC/UUID；共享 `normalizeMacInput` 上移至 `LockConfigSchema.kt` 供两方案与提交候选复用；门锁行为保持不变。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（7.1 调整 + 7.2 三轮车管理窗口与格式化）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.005` / `10000005`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000005` / `versionName=0.10.005`，APK 188,999,496 字节，sha256 `434B49E2D7FE251AA58F56CDA8B3074D1735D1AE7CD1ECECF29FBDFA3AE9C4D9`；上传魔百盒更新通道（旧 0.10.004 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.005，两端 sha256 一致）。

**关键经验沉淀**：
- **跨项目同构能力用「方案接口」承载差异**：把单把钥匙的校验/规范化抽成 `LockConfigSpec.validateKeyInput`，管理窗口 UI 只写一份，两个项目各自不同的规则（门锁可选名称+通配 UUID vs 三轮车必填名称+精确 UUID+去重）通过实现隔离，后续三轮车工程升级只需对齐规则/前缀配置。
- **提前适配但不臆造项目约定**：三轮车暂未定义 UUID 自动生成前缀，移动端只预留 `keyUuidAutoPrefix` 开关（null 不显示按钮），不擅自编造前缀；待三项目后续对接时补配置即可。

### 仓库同步锚点（配置从服务器 v0.10.005）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.005.apk`，sha256 `434B49E2D7FE251AA58F56CDA8B3074D1735D1AE7CD1ECECF29FBDFA3AE9C4D9`，188,999,496 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000005` / `versionName=0.10.005` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.005.apk` 与 `update.json`（version 0.10.005 / versionCode 10000005） |
| 真机验收 | 待用户检查更新安装后实测：三轮车管理窗口增删改查、名称必填/禁空格、MAC 去冒号转大写、UUID 去连字符转小写且 32 位、重复提醒、保存生效 |

---

## 2026-12-30 · 🔑 门锁方案对齐 espS3 新版 Web 后台：蓝牙钥匙独立管理窗口 + 输入格式化（v0.10.004）

**节点意义**：espS3_220unlock 更新了外部服务端（tools/config_server.py、tools/remote_config_admin.html、src/config.py）：新增蓝牙钥匙增删改查独立管理窗口、自动下一 UUID、MAC 去冒号转大写分组与 UUID 小写化等输入格式化。逐项阅读其源码后对齐到移动端门锁方案（协议 /api/config、/api/admin/devices、/api/report/pull、健康服务名与默认值未变化，无需其它改动）。

**对齐确认（对比结果）**：
- 服务端板子协议与默认值未变：`/api/config`、`/api/admin/devices`、`/api/report/pull`、`/health=espS3-remote-config` 一致；config.py 的 BLUETOOTH_KEYS 默认 5 把及阈值与现有 DoorConfigSchema 一致；config_store.py 校验规则（MAC 严格 `AA:BB:CC:DD:EE:FF`、UUID 8~32 可带 `*`、最多 12 把）未变。
- 新增能力集中在 Web 管理页前端与 `POST /api/admin/history/clear`（Web 端历史清空，非手机 App 职责）；手机端需对齐的是「蓝牙钥匙管理窗口」与「输入格式化/自动下一 UUID」。

**现在做了什么**：
- **字段模式扩展**（`LockConfigSchema.kt`、`LockConfigDoorSchema.kt`、`LockConfigTricycleSchema.kt`）：`LockConfigSpec` 新增 `useKeyManagerDialog` 与 `keyUuidAutoPrefix`（门锁 true + 前缀 `627269646765000000000000000000`；三轮车 false + null）；门锁新增 `normalizeMac()`（去空白冒号、转大写、12 位十六进制校验、每两位加冒号）、`normalizeUuidInput()`（去空白/连字符/小写并保留末尾单个 `*`）、`isValidUuidInput()`；`draftToCandidateJson` 在生成候选前按 Web `normalizeKeysArray` 语义自动规范化 MAC/UUID/名称。
- **独立蓝牙钥匙管理窗口**（`LockConfigPage.kt`）：门锁钥匙字段改为摘要列表 + 「管理蓝牙钥匙（增删改查）」按钮，弹出 `DoorKeyManagerDialog`：钥匙列表（序号/名称/MAC/UUID/rssi_on/rssi_off + 编辑/删除）、添加/编辑表单（名称/MAC/UUID/阈值/清空表单/添加到列表或保存修改）、「自动下一UUID」（扫描当前列表固定前缀 32 位 UUID 后缀 01~99 取最大 +1 两位补零，超 99 提示）、成功/错误内联消息、底部「应用到表单 / 取消」；所有文案与规则对齐 Web 后台并兼容 `*` 前缀钥匙；三轮车方案内联编辑器保持不变。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（门锁 7.1 节管理窗口与格式化规则）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.004` / `10000004`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000004` / `versionName=0.10.004`，APK 188,999,496 字节，sha256 `0AF8E5B88AD28295A1298D4DD410A0461E7E5B6E534C0C3CAE8D0FC3100DBA97`；上传魔百盒更新通道（旧 0.10.003 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.004，两端 sha256 一致）。

**关键经验沉淀**：
- **「格式化」要在 UI 与提交候选两处都做**：Web 端在输入失焦（normalizeMacInput）、弹窗校验、JSON 格式化与 collectSettings 提交前（normalizeKeysArray）四处规范化；移动端在管理窗口保存时规范化并在 `draftToCandidateJson` 再兜底规范化，既与 Web 行为 1:1，又保证手动输入无冒号小写 MAC 也能直接保存成功；服务端严格校验保持不变。
- **对齐时保留比 Web 更宽松的兼容点要明示**：Web 弹窗要求 UUID 精确 32 位且不接受 `*`，但默认钥匙「其他App手机」本身是 30 位前缀 + `*`（且服务端 config_store 允许 8~32+`*`）；移动端管理窗口沿用 8~32+`*` 校验并在文档注明，避免默认钥匙无法编辑。

### 仓库同步锚点（配置从服务器 v0.10.004）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.004.apk`，sha256 `0AF8E5B88AD28295A1298D4DD410A0461E7E5B6E534C0C3CAE8D0FC3100DBA97`，188,999,496 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000004` / `versionName=0.10.004` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.004.apk` 与 `update.json`（version 0.10.004 / versionCode 10000004） |
| 真机验收 | 待用户检查更新安装后实测：管理窗口增删改查、MAC 去冒号转大写、UUID 小写化、自动下一UUID、应用并保存后生效 |

---

## 2026-12-30 · 🔧 配置从服务器通知残留二次修复：修正通知 ID 冲突 + 前台化刷新 + 延迟兜底取消（v0.10.003）

**节点意义**：用户实测 v0.10.002 后反馈：点击通知栏「停止」与页面「停止本地服务」服务均确实停止，但通知栏的配置从服务器通知仍未自动清除。排查发现通知 ID 2104 与既有 JikongProximityService 冲突，且通知刷新用 NotificationManager.notify 更新、移除与在途刷新存在竞争，部分 ROM 下停止后仍残留。

**现在做了什么**：

- **通知 ID 冲突修正**（`LockConfigServerService.kt`）：`NOTIFICATION_ID 2104 → 2106`（原 2104 已被 JikongProximityService 使用；现登记顺序：保活 2001、中继 2002、媒体采集 2101、VNT 2102、SSH 2103、极控靠近 2104、蓝牙钥匙 2105 → 配置从服务器 2106）。
- **通知刷新保持前台归属**：`refreshNotification` 改用 `startForeground(2106, notification)` 更新（失败退回 `notify`），避免 notify() 更新后被部分 ROM 视为独立通知导致 `stopForeground(STOP_FOREGROUND_REMOVE)` 移除不彻底。
- **移除通知加固**：新增 `notifLock` 互斥锁与 `notificationAllowed` 标志，`promoteForeground` / `refreshNotification` / `removeForegroundNotification` 全程互斥；移除时同时执行 `stopForeground(STOP_FOREGROUND_REMOVE)`、`NotificationManager.cancel`、`NotificationManagerCompat.cancel`，并 `Handler.postDelayed(400ms)` 再兜底 cancel 一次，防止停止瞬间在途刷新或系统延迟把通知贴回；`shutdown` 调整为先摘除通知再做停服务器/释放唤醒锁等收尾。
- **文档与发布**：更新 `docs/guides/配置从服务器.md`（通知 ID 2106、FAQ）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.003` / `10000003`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000003` / `versionName=0.10.003`，APK 188,966,728 字节，sha256 `D149C9210EDD044BF3F55A78D6F2F7113D55E669D1E8470A9BBFA03B94BA425F`；上传魔百盒更新通道（旧 0.10.002 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.003，两端 sha256 一致）。

**关键经验沉淀**：

- **新增前台服务前必须先全局扫描通知 ID**：本项目通知 ID 已占用到 2105（极控 2104、蓝牙钥匙 2105），配置从服务器此前误用 2104 与极控冲突；接入新服务时应 grep 全工程 `NOTIFICATION_ID` 再分配，并在注释中维护占用表。
- **前台服务通知更新优先走 startForeground**：保持通知与前台服务的系统归属关系，停止时 `stopForeground(STOP_FOREGROUND_REMOVE)` 才能真正移除；再叠加 notify/cancel 双通道与延迟兜底 cancel 对抗 ROM 延迟与在途刷新竞态。

### 仓库同步锚点（配置从服务器 v0.10.003）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.003.apk`，sha256 `D149C9210EDD044BF3F55A78D6F2F7113D55E669D1E8470A9BBFA03B94BA425F`，188,966,728 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000003` / `versionName=0.10.003` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.003.apk` 与 `update.json`（version 0.10.003 / versionCode 10000003） |
| 真机验收 | 待用户检查更新安装后实测：页面停止与通知栏停止后通知立即消失 |

---

## 2026-12-30 · 🔧 配置从服务器修复通知残留与双方案状态区分（v0.10.002）

**节点意义**：用户实测 v0.10.001 反馈两个问题：① 停止服务（页面或通知栏）后通知栏仍残留「三轮车配置从服务器运行中」/「端口等待三轮车拉取配置」；② 门锁页启动服务后切到三轮车页仍显示「运行中」且共用同一状态与「停止本地服务」，无法感知当前对外服务的是哪个方案、方案独有字段/状态未区分。

**现在做了什么**：

- **通知彻底移除**（`LockConfigServerService.kt`）：`onCreate` 不再无条件挂前台，改为 `onStartCommand` 按动作处理；`ACTION_STOP` 分支不补挂前台通知、直接 `shutdown()` 并返回 `START_NOT_STICKY`；新增 `removeForegroundNotification()` 统一执行 `stopForeground(STOP_FOREGROUND_REMOVE)` + `NotificationManager.cancel(2104)`，在 `shutdown`、`onDestroy`、`runServer` 启动失败与 `promoteForeground` 失败路径调用；`runServer` 刷新通知前校验代次与 `serverRunning`，避免停止/切换后异步 resurrect；START_STICKY 重建且意愿为关时不挂通知直接收尾。
- **方案状态区分**（`LockConfigServerController.kt`、`LockConfigPageState.kt`、`LockConfigPage.kt`）：页面切换方案**不再静默热重启**正在运行的服务（`activeProfile` 仅记录页面选择，服务保持启动时的方案继续对外服务）；状态卡以 `serverState.profile` 判定归属——运行本方案显示「本方案运行中 · 端口 15167」+「当前对外服务：X（/health=…）」，端口被另一方案占用显示「本方案未运行（端口被X占用）」+「当前对外服务：X（端口 15167 被占用）；本页 Y 未对外服务」；按钮区分「停止X本地服务」/「切换为X并启动（先停止Y）」+「仅停止Y服务」/「启动X本地服务」，停止中状态禁用展示；`Controller.start` 在运行方案与当前激活方案不同时下发热切换 `ACTION_SWITCH`，移除原 `restart`；「最近拉取（门锁/三轮车）」「板子拉取记录（门锁/三轮车）」「清空确认弹窗」均标明所属方案，清空提示按方案区分；门锁/三轮车各自的设备列表、未保存标记、Web 地址、刷新状态、拉取记录沿用独立存储互不串扰。
- **文档与发布**：同步更新 `docs/guides/配置从服务器.md`（方案切换交互、启动/停止与通知行为、能做与不能做、配置项、FAQ Q1/Q1-1）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.10.002` / `10000002`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000002` / `versionName=0.10.002`，APK 188,966,724 字节，sha256 `93C0535133B552D023C67A9A61F225CD112A086DC9E4D0FA82B0C10ED8265730`；上传魔百盒更新通道（旧 0.10.001 移入 `.bak/`，`update.json` 回填，服务重启后仅保留 0.10.002，两端 sha256 一致）。

**关键经验沉淀**：

- **前台服务停止必须显式移除通知**：`onStartCommand` 开头无条件 `startForeground` 会覆盖旧通知（例如停止时被改成「等待拉取配置」），仅靠 `stopSelf()` 在部分 ROM（一加 ColorOS）不会立刻清掉通知；停止动作应跳过补挂，并在 shutdown/onDestroy/失败路径显式 `stopForeground(STOP_FOREGROUND_REMOVE)` + `cancel(id)`，同时异步启动任务写通知前要校验代次与运行态防止 resurrect。
- **共享端口的服务状态必须区分「页面方案」与「实际服务方案」**：`activeProfile` 是页面意图，`ServerState.profile` 是运行事实；二者分离并显式展示归属、提供明确的切换/停止按钮，比切换标签时静默重启更安全、也避免用户误以为服务归属混乱。

### 仓库同步锚点（配置从服务器 v0.10.002）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.002.apk`，sha256 `93C0535133B552D023C67A9A61F225CD112A086DC9E4D0FA82B0C10ED8265730`，188,966,724 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000002` / `versionName=0.10.002` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.002.apk` 与 `update.json`（version 0.10.002 / versionCode 10000002） |
| 真机验收 | 待用户检查更新安装后实测：页面与通知栏停止后通知立即消失、门锁/三轮车页面状态与按钮归属清晰、切换并启动热重启 |

---

## 2026-12-29 · 🔐 配置从服务器多方案适配：新增三轮车方案（espAutoUnlock），工具页合并为单入口（v0.10.001）

**节点意义**：对接工程 espAutoUnlock（ESP32 三轮车无钥匙启动板）提出同框架、不同字段的配置从服务器需求。按用户选定的「方案 A：原模块抽象方案」将 lockconfig 模块拆成通用框架层 + 项目方案层，在同一套本地服务器/刷新/拉取记录/上报机制上新增三轮车方案，并与门锁配置合并为工具页单入口「🔐 配置从服务器」，页内顶部切换方案（新功能号 10 → `0.10.001` / `versionCode 10000001`）。

**方案取舍 / 设计要点**：
- **单端口单实例 + 方案热切换**：两个项目均要求监听 `0.0.0.0:15167`，同一时刻只能服务一个方案；前台服务新增 `ACTION_SWITCH`，切换方案时不结束服务与通知，内部关闭旧 ServerSocket 后按新方案重新绑定并更新通知标题，未运行时仅切换页面数据。
- **存储按方案隔离且门锁零迁移**：门锁沿用旧 `bridge_lockconfig_store` / `bridge_lockconfig_pull_log` 文件名与结构，升级后设备、配置、Web 地址、刷新状态、拉取记录全部保留；三轮车使用 `*_tricycle` 独立存储；全局仅 `bridge_lockconfig_runtime` 保存当前激活方案与服务开关（`server_enabled` 兼容回退读取旧门锁键）。
- **三轮车空 keys 防护**：espAutoUnlock 出厂默认 `keys = []`，若新增设备直接返回 200 + `{}` 会清空板端钥匙。因此三轮车首次进入自动预置 `jinpengsanlunche` 与新增设备一律置为「未保存（pending）」状态，本地服务器对其返回 404，直到用户保存到本地或刷新成功才转为已配置返回 200；草稿 keys 为空时持续显示黄色警告条。
- **校验逐字移植**：三轮车 14 项字段名小写、3 组、`scan_mode` 快/中/慢、`night_start/night_end` HH:MM、钥匙名称必填禁空白、UUID 精确 32 位十六进制（无 `*` 通配）、名称/MAC/UUID 去重、未填独立阈值不写入 JSON、三条跨字段约束与全部中文错误文案均照 `espAutoUnlock/src/config_store.py` 逐字实现；`/health` 按方案返回 `espS3-remote-config` 或 `espAutoUnlock-remote-config`。

**现在做了什么**：
- **新增/重构 lockconfig 文件**：`LockConfigProfile.kt`（DOOR/TRICYCLE 方案定义）、`LockConfigSchema.kt`（`LockFieldKind` 新增 ENUM/TIME、`LockFieldSpec` 新增 options/allowNegative、`LockConfigSpec` 接口、公共常量与 `of(profile)` 注册、共享 JSON 解析工具）、`LockConfigDoorSchema.kt`（原 24 项门锁校验逻辑原样迁移）、`LockConfigTricycleSchema.kt`（新 14 项三轮车校验）、`LockConfigModels.kt`（通用草稿 texts/bools/keys + 读写辅助方法）、`LockConfigStore.kt`（按方案选 prefs + pending 未保存设备 + 全局 activeProfile/serverEnabled）、`LockConfigPullLog.kt`（按方案隔离）、`LockConfigServer.kt`（按方案 /health、settings、拉取记录与上报）、`LockConfigServerService.kt` / `LockConfigServerController.kt`（方案热切换 ACTION_SWITCH、按方案通知标题、restart）、`LockConfigPageState.kt` / `LockConfigPage.kt`（方案切换行、按 spec 通用渲染表单与新增枚举选项行/HH:MM 输入、未保存标记与黄色警告、两套钥匙占位提示与上限）。
- **接入**：`ToolsPage` 入口更名为「配置从服务器」；`MainScreen` 覆盖层注释同步；`AndroidManifest` 服务声明不变仍复用 `LockConfigServerService`；版本升至 `0.10.001` / `10000001`。
- **文档与发布**：新增 `docs/guides/配置从服务器.md`（统一双方案使用文档，替换并删除原 `门锁配置.md`）并更新 `docs/INDEX.md`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=10000001` / `versionName=0.10.001`，APK 188,966,728 字节，sha256 `FF6244DC6198AB7A2B353CC73BB3D046A52721977F263C12CBEFF72E48D442B9`；上传魔百盒更新通道（旧 0.09.003 移入 `.bak/`，`update.json` 回填，服务重启后更新目录仅保留 0.10.001，两端 sha256 一致）。

**关键经验沉淀**：

- **同构协议多项目优先抽「方案接口」而不是复制模块**：把字段模式/校验/服务名/存储命名空间/预置设备策略收进 profile + spec，HTTP 服务、保活、刷新发现、拉取记录与上报全部复用；单端口冲突通过单服务热切换解决，避免两份保活与重复维护。
- **空配置语义必须先于功能确认风险**：`{}` 在不同项目默认值下含义不同（门锁默认 5 把钥匙安全，三轮车默认空钥匙会清空板端）；用「未保存设备返回 404 + 保存/刷新成功才转正 + 显著警告」即可同时满足「默认设备可直接使用」与安全语义，且与 PC Web 只有保存后才存在设备的行为一致。
- **升级零迁移依赖存储命名兼容**：旧方案继续使用原 prefs 文件名/键名、新方案加后缀，全局运行偏好单独文件并兼容回退旧键，是老用户数据与自愈链不断档的最省事做法。

### 仓库同步锚点（配置从服务器 v0.10.001）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.10.001.apk`，sha256 `FF6244DC6198AB7A2B353CC73BB3D046A52721977F263C12CBEFF72E48D442B9`，188,966,728 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=10000001` / `versionName=0.10.001` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.10.001.apk` 与 `update.json`（version 0.10.001 / versionCode 10000001） |
| 真机验收 | 待用户检查更新安装后实测：门锁旧数据保留、三轮车预置未保存 404 与保存后 200、方案切换服务热重启、/health 服务名切换、拉取记录与中转上报 |

---

## 2026-12-29 · 🔐 门锁配置新增板子拉取记录与手机中转上报（v0.09.003）

**节点意义**：对接工程更新需求文档（第 5.1 节接口 3 `POST /api/report/pull` 与第 6.6 节「板子拉取记录」）：手机本地服务器处理完板子拉取后要写入可查看、可持久化的本地记录，并异步向 Web 主服务器上报中转拉取历史，使 Web 管理页能显示「手机中转拉取」。

**现在做了什么**：

- **新增 `LockConfigPullLog.kt`**：`PullRecord`（时间/设备 ID/板子来源 IP/HTTP 状态码/是否找到/覆盖项数）与本地存储（SharedPreferences `bridge_lockconfig_pull_log` 键 `records` JSON 数组，最新在前；每设备最多 100 条、总上限 500 条滚动截断；支持按设备查询、最近一条、清空）。
- **`LockConfigServer.kt`**：取 Socket 来源地址作为 `boardIp`；每次处理板子 `GET /api/config` 在 `sendJson` 返回响应之后调用 `recordPull`——先写本地记录（200/404/400 均记，400 非法设备 ID 只记本地不上报），再对 200/404 异步调用 `LockConfigWebClient.reportPullAsync` 向当前选中 Web 地址上报，失败/超时只记日志不阻塞板子响应。
- **`LockConfigWebClient.kt`**：新增 `reportPullAsync`（独立 OkHttp 客户端 5 秒超时，`enqueue` 异步 POST `/api/report/pull`，JSON 含 `device_id/status/found/override_count/board_ip`，成功/失败均记 `LockCfg` 日志）。
- **`LockConfigPageState.kt` / `LockConfigPage.kt`**：新增 `latestPull` 与 `pullRecords` 状态、`reloadPullRecords()`、`clearPullRecords()`；服务状态卡显示「最近拉取：时间 / 板子 IP / 200 或 404（无则暂无）」；新增「板子拉取记录」卡片——当前设备共 N 条、最多展示最近 30 条（时间 + 200/404/400 着色结果，第二行板子 IP + 覆盖项数）、「刷新记录」与「清空」（二次确认）；页面显示期间每秒自动重读本地记录，板子拉取后自动出现。
- **文档与发布**：同步更新 `docs/guides/门锁配置.md`（接口 3、新增「板子拉取记录与手机中转上报」章节、配置项、FAQ）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.09.003` / `9000003`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=9000003` / `versionName=0.09.003`，APK 188,933,956 字节，sha256 `EF88C87BD7DB2A08F7666A349D3ADB666BBD10E166882C66F31F49050311648C`；上传魔百盒更新通道（旧 0.09.002 移入 `.bak/`，`update.json` 回填，服务重启后更新目录仅保留 0.09.003，两端 sha256 一致）。

**关键经验沉淀**：

- **本地服务器里的“异步上报”必须与响应发送严格解耦**：先在 `sendJson` 全部写出并 flush 后再写本地记录、再 `enqueue` 出站上报，上报客户端使用独立超时（5 秒）与异步回调，任何异常只记日志，才能保证慢网/Web 不可达时板子拉取毫秒级返回。
- **被动记录类 UI 要做自动更新**：服务器线程写 SharedPreferences、页面线程读，采用页面可见期间 1 秒轮询 + 数据类相等去重（不变不赋值不重组），即可在不动 Compose 全局状态线程安全的前提下让“板子拉取后立即出现条目”稳定成立。

### 仓库同步锚点（门锁配置 v0.09.003）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.09.003.apk`，sha256 `EF88C87BD7DB2A08F7666A349D3ADB666BBD10E166882C66F31F49050311648C`，188,933,956 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=9000003` / `versionName=0.09.003` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.09.003.apk` 与 `update.json`（version 0.09.003 / versionCode 9000003） |
| 真机验收 | 待用户检查更新安装后实测板子拉取记录显示与 Web 管理页「手机中转拉取」 |

---

## 2026-12-29 · 🔐 门锁配置刷新改进：一键刷新全部设备 + 自动发现新设备（v0.09.002）

**节点意义**：用户反馈 v0.09.001 的刷新只作用于当前选中设备，多设备需逐个切换；改为一次刷新覆盖 Web 主服务器与本地全部设备，并自动发现 Web 上新增的设备。

**现在做了什么**：

- `LockConfigModels.kt`：新增 `DeviceListOutcome`（Success/Failure）表示 Web 设备列表拉取结果。
- `LockConfigWebClient.kt`：新增 `fetchDeviceList(address)` 请求 `GET /api/admin/devices`，解析 `devices` 数组中的 `device_id`（兼容对象与字符串元素，过滤非法 ID 去重，10 秒超时）。
- `LockConfigPageState.kt`：重写 `refresh()`——先拉 Web 设备列表（成功时刷新目标 = Web 设备 ∪ 本地设备，本地缺少的设备在拉取成功后自动加入本地；接口失败时回退为仅刷新本地已保存设备并注明原因），再逐个请求 `/api/config?device_id=` 整份覆盖本地；单个设备 404 计入「Web 未配置（保留本地）」、异常计入「失败」且不影响其他设备；刷新结束后汇总「刷新完成（共 N 台）：成功 X 台（新增 A 台），Web 未配置 M 台，失败 K 台；首条失败原因」，最近刷新状态设备标签记为「全部设备（共 N 台）」；无本地设备时亦可刷新（首次发现 Web 设备后自动选中第一台）。
- `LockConfigPage.kt`：按钮文案改为「刷新全部设备（从 Web 主服务器拉取）」、加载态「正在刷新全部设备…」，无本地设备时也可点击；说明文案补充自动发现与接口回退逻辑。
- **文档与发布**：同步更新 `docs/guides/门锁配置.md`（5.2 节、能做与不能做、FAQ）与 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.09.002` / `9000002`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=9000002` / `versionName=0.09.002`，APK 188,917,572 字节，sha256 `C7450BB9079F93017E2A77DDA7A5AA91AD5147F72091F2C39202BD6B504F950E`；上传魔百盒更新通道（旧 0.09.001 移入 `.bak/`，`update.json` 同步回填，服务重启后更新目录仅保留 0.09.002，两端 sha256 一致）。

**关键经验沉淀**：

- **工具脚本内联写文件时，模板字符串插值会在逐条语句执行中途才报错**：先前一次脚本在构造文本时抛异常，导致前半段已执行的 Edit 生效、后半段未执行，重跑同一脚本产生重复定义；涉及脚本化批量改代码时应先构造全部字符串再执行写入，或在重跑前先检查重复。
- **「全部刷新」要做列表发现与回退**：Web 主服务器的板子接口只支持按 device_id 查询，批量刷新必须借助 `/api/admin/devices` 发现列表；该管理接口不可用时回退本地设备列表，保证功能不因服务器版本差异失效。

### 仓库同步锚点（门锁配置 v0.09.002）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.09.002.apk`，sha256 `C7450BB9079F93017E2A77DDA7A5AA91AD5147F72091F2C39202BD6B504F950E`，188,917,572 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=9000002` / `versionName=0.09.002` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；更新目录仅 `bridge-v0.09.002.apk` 与 `update.json`（version 0.09.002 / versionCode 9000002） |
| 真机验收 | 待用户检查更新安装后实测「刷新全部设备 + 自动发现」 |

---

## 2026-12-29 · 🔐 门锁配置：手机本地配置从服务器 + 原生后台（v0.09.001）

**节点意义**：按其他工程对接文档 `espS3_220unlock/docs/11_手机APP配置从服务器需求与实施步骤.md` 的要求，在工具页新增「🔐 门锁配置」（功能号 09 → `0.09.001` / `versionCode 9000001`）：手机 App 作为从服务器在热点局域网内监听 `0.0.0.0:15167`，向 ESP32-C3 门锁板提供与 PC 主服务器 1:1 的拉取接口，板子改为访问热点网关 IP 即可绕开公网不可达问题；App 同时提供复刻 PC Web 后台的原生 Compose 页面（设备管理、24 项配置、手动刷新、本地保存）。

**当时为什么这样改 / 方案取舍**：
- 需求明确「Web 永远为主、手机只做从系统镜像、仅手动刷新才同步」：因此不做自动同步/推送/上传，刷新成功整份覆盖本地，404 与失败保留本地；
- 本地 HTTP 服务不走第三方库，直接用 `ServerSocket` 自写精简 HTTP/1.1 解析与响应（仅 GET、限定请求行/头长度、每连接独立线程池），状态码/JSON/响应头与 PC `config_server.py` 逐项对齐（含 400 非法 device_id 与 404 JSON 文案）；
- 校验与存储语义直接照 `config_store.py` 1:1 移植到 Kotlin：24 项字段名大小写敏感、默认值、整数范围、跨字段约束、蓝牙钥匙校验与中文错误文案全部一致，保存时差量写入覆盖项 `settings`，`{}` 表示全部默认；
- 前台服务完全复用 VNT/SSH 已跑通的范式（`specialUse` 四件套 + onCreate 挂前台 + onStartCommand 幂等补挂 + START_STICKY 按意愿自愈 + partial WakeLock），避免引入新的崩溃向量。

**现在做了什么**：
- **新增包 `my.bridge.com.lockconfig`**：
  - `LockConfigModels.kt`：草稿模型（24 项界面态）、刷新状态、刷新结果三种类型；
  - `LockConfigSchema.kt`：出厂默认值（含 5 把默认钥匙）、字段分组/控件描述、`validateSettings` / `validateOneKey` / `validateKeys` / `diffFromDefaults` / `displayDraft` / `draftToCandidateJson`，错误文案与 PC 端逐字一致；
  - `LockConfigStore.kt`：SharedPreferences `bridge_lockconfig_store` 持久化设备→覆盖项、Web 地址选择、上次设备、服务意愿、最近刷新状态；
  - `LockConfigServer.kt`：`0.0.0.0:15167` 本地 HTTP 从服务器（`/api/config`、`/health`、`/favicon.ico`、其它 404；实时读本地配置；响应带 `Content-Length` / `no-store` / `Connection: close`）；
  - `LockConfigServerService.kt` / `LockConfigServerController.kt`：前台服务（通知 ID 2104、渠道 `lockConfigServerChannel`、通知栏停止按钮、本机返回/404 日志、START_STICKY 自愈）与状态机（STOPPED/STARTING/RUNNING/STOPPING/ERROR）；
  - `LockConfigWebClient.kt`：OkHttp 手动刷新（10 秒超时；200+found=true 返回覆盖项、404/found=false 提示未配置、网络/HTTP 异常提示失败）；
  - `LockConfigPageState.kt` / `LockConfigPage.kt` / `LockConfigUiState.kt`：原生 Compose 后台页——本地服务器状态卡（启停/端口/本机无线地址）、设备与同步卡（设备选择/添加、Web 地址下拉、刷新按钮与加载态、最近刷新时间/结果/来源）、四组 24 项表单（文本/数字/开关/蓝牙钥匙编辑器）、校验错误中文列表、保存到本地按钮；添加/重命名/删除/地址选择弹窗。
- **接入**：`ToolsPage` 已在实现区末尾新增「🔐 门锁配置」入口；`MainScreen` 挂载全屏覆盖层并隐藏底部工具栏；`AndroidManifest.xml` 声明 `LockConfigServerService`（specialUse + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`）；崩溃台账 §3.1 登记新调用点。
- **文档与发布**：新增 `docs/guides/门锁配置.md` 并登记 `docs/INDEX.md`；`app/build.gradle.kts` 升至 `0.09.001` / `9000001`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=9000001` / `versionName=0.09.001`，APK 188,917,572 字节，sha256 `33274AB9BC63142E9015B2A5E8C34117A9F24196D8C724F4BC1059A97239C4E7`；上传魔百盒更新通道（旧 0.08.002 移入 `.bak/`，`update.json` 同步回填，`supervisorctl restart` 后 `/download` 页面已显示 `v0.09.001`，两端 sha256 一致）。

**关键经验沉淀**：

- **协议 1:1 要从源码逐项核对而不是只看文档表格**：需求文档只列了 200/404，核对 PC `config_server.py` 后发现还有 400（非法 device_id）与具体中文错误文案，照源码补齐才能与主服务器行为一致。
- **校验逻辑移植要连「错误后清理值」一起移植**：PC `validate_settings` 在校验失败时会把该项回落为出厂默认，界面展示复用同一函数即可让 Web 下发的非法字段安全回落默认，避免表单崩溃或存下脏值。
- **前台服务新增一律照抄已验收范式**：specialUse 四件套 + 每次拉起补挂前台 + 失败 stopSelf + 未运行不拉起停止，再逐条对照崩溃台账 §5 清单，可避免重现历史 FGS 崩溃。

### 仓库同步锚点（门锁配置 v0.09.001）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（本次按用户要求仅本地打包并上传魔百盒更新通道，未推 GitHub、未建标签） |
| 更新通道产物（mbh） | `bridge-v0.09.001.apk`，sha256 `33274AB9BC63142E9015B2A5E8C34117A9F24196D8C724F4BC1059A97239C4E7`，188,917,572 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=9000001` / `versionName=0.09.001` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；`/download` 页面显示 `v0.09.001`；`/api/updates/latest` 需设备鉴权（App 内检查更新自带设备头） |
| 真机验收 | 待用户更新后按验收清单实测（本地服务启动 / 板子直连手机 / 刷新覆盖 / 404 与失败保留 / 后台息屏） |

---

## 2026-12-27 · 🃏 斗地主体验修正：专用图标 + 点击即强制横屏（v0.08.002）

**节点意义**：按用户真机反馈修正 v0.08.001 两处体验问题——游戏中心斗地主图标不用 emoji，改为专用图标；去掉「请将手机横屏使用」手动提示，进入即强制横屏。

**现在做了什么**：

- **专用图标**：新增 `app/src/main/res/drawable-nodpi/ic_doudizhu.png`（256×256，深绿金边牌背 + 奶油牌面 + 金色皇冠 + 红色“斗”字）；`GameHubItem` 增加 `iconRes: Int?`，`GameHubPage` 有自定义图标时用 `Image(painterResource)` 渲染，斗地主第 2 格改用新图标。
- **强制横屏**：新增 `DdzOrientation`（`DoudizhuPage.kt`）记录进入前方向并锁定固定横屏 `SCREEN_ORIENTATION_LANDSCAPE`（不依赖系统自动旋转开关）；`GameHubPage` 点击斗地主卡片时即提前锁定横屏，`DoudizhuPage` 再兜底锁定，退出恢复原方向；移除竖屏「请将手机横屏使用」遮罩，切换瞬间仅显示「正在进入牌桌…」过渡加载。
- **发布**：`app/build.gradle.kts` → `0.08.002` / `8000002`；本地 `assembleDebug` 通过，aapt 验证 `versionCode=8000002` / `versionName=0.08.002`，APK 188,786,388 字节，sha256 `91AEC20D3A478764F305C55D957D5AAC87EB89A690C9CEDB768957DBD3D107D0`；上传魔百盒（旧 0.08.001 移入 `.bak/`，服务重启后 `/api/download/app` 返回 `bridge-v0.08.002.apk`，sha256 一致）。同步更新 `docs/guides/斗地主.md`、`docs/guides/游戏.md`、`docs/INDEX.md`、`docs/research/斗地主游戏集成可行性报告.md`。

### 仓库同步锚点（斗地主 v0.08.002）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（仅本地打包并上传魔百盒更新通道） |
| 更新通道产物（mbh） | `bridge-v0.08.002.apk`，sha256 `91AEC20D3A478764F305C55D957D5AAC87EB89A690C9CEDB768957DBD3D107D0`，188,786,388 字节；两端 sha256 一致 |
| aapt 验证 | `versionCode=8000002` / `versionName=0.08.002` |
| 更新接口验证 | `supervisorctl` RUNNING；`/api/download/app` 返回 `bridge-v0.08.002.apk`、`content-length=188786388` |
| 真机验收 | 待用户更新后确认图标与强制横屏效果 |

---

## 2026-12-27 · 🃏 斗地主：游戏中心第 2 格原生横屏牌桌，严格按定稿 HTML 原型落地（v0.08.001）

**节点意义**：按用户「严格按 HTML 原型修改代码、本地打包并上传远程让用户直接检查更新」的要求，把 `assets/design/ui-mockup-doudizhu.html` 定稿原型完整移植为 Android 原生实现（功能号 08 → `0.08.001` / `versionCode 8000001`）；不复用 WebView，改为纯 Kotlin 规则引擎 + Compose 自绘牌桌 + 内置音频资源，游戏中心第 2 格从占位改为正式开放。

**当时为什么这样改 / 方案取舍**：
- 原型经过多轮真机前期打磨（横屏、清晰大牌面、动态间距与拖动选牌防连环误触、经典叫抢加倍、三档 AI、顶部记牌条、精确报牌语音、B 站 BGM/角色语音包、原创爆炸/飞机特效），已具备可交付行为，因此 Android 端以原型为唯一行为基准逐条对齐，而非另起炉灶。
- 音频不引入网络/授权依赖：把原型 `sounds/` 下 129 个 mp3 复制到 `res/raw`（文件名统一 `ddz_` 前缀），脚本生成 `DoudizhuSoundRes.kt` 映射；短音效走 `SoundPool`，BGM 走循环 `MediaPlayer`（音量 0.3）；语音/台词/特效全本地离线可用。
- 与五子棋共用同一套页面接入范式（`GameUiState` 状态开关 + `MainScreen` 覆盖层 + 独立控制器 + `DisposableEffect` 强制横屏与释放），避免新架构。

**现在做了什么**：
- **入口与生命周期**：`GameUiState` 新增 `showDoudizhu`，`GameHubItems` 第 2 格改为「🃏 斗地主」；`MainScreen` 挂载 `DoudizhuPage()` 并隐藏底部工具栏；进入切 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`，退出恢复原方向；竖屏兜底显示旋转提示；页面在前台/后台切换时暂停/恢复 BGM；返回键优先关闭弹窗、再退出并释放音频。
- **规则与 AI**（`my.bridge.com.game.doudizhu`）：`DoudizhuModels.kt` / `DoudizhuRules.kt` 移植 `findType` / `canBeat` / `generateMoves` 全部 13 类牌型与拆炸/拆王惩罚、精确语音键、牌名念法、记牌统计；`DoudizhuAi.kt` 移植 `evaluateBid` 与三档 `chooseAiMove`（简单漏压/乱出、普通代价排序/农民配合、困难抢叫/一把出完/残局顶牌与炸弹阈值），并给 AI 领出加最低代价兜底防止无牌可出卡死；JVM 临时单测验证牌型识别、压制、候选合法性与三档 AI 各 30 局均正常结束（测试文件验证后删除）。
- **状态机与持久化**：`DoudizhuController.kt` 完整移植叫地主→抢地主×2→加倍→出牌→结算（炸弹/王炸/春天/反春天倍数、双方加倍结算、战绩积分/连胜、AI 剩余 1/2 张语音提醒、长牌型捧场/炸弹接梗/9 秒催促/结算台词）；`DoudizhuPrefs.kt` 用 SharedPreferences + Gson，键名对齐原型 `bridge_ddz_stats_v1` / `bridge_ddz_save_v1` / `bridge_ddz_difficulty_v1` / `bridge_ddz_music_v1`；未完成对局自动存档恢复，结算清除；proguard 增加 Gson 模型 keep。
- **原生界面**（`DoudizhuPage.kt` / `DoudizhuComponents.kt`）：木纹顶栏（标题金匾、4 项统计、新一局/记牌器/战绩/玩法/设置/音效，窄屏自动隐藏徽章并压缩字号）；绒布牌桌（15 档常驻记牌条、中央大字报牌 1.05 秒动画、底牌翻开、左右 AI 木牌座位与剩余牌数/气泡、自己座位条）；手牌动态间距与点击/横向拖动连选（10px 阈值、选中上浮不遮挡、AI 回合可预选）、与手牌同款清晰出牌区（按张数自适应重叠，对子并排）；规则/战绩/记牌器/设置（三档难度、音乐开关、28 条角色语音与 17 项音效试听）/结算/重置确认弹窗。
- **音效**（`DoudizhuSound.kt` + `DoudizhuSoundRes.kt`）：129 个 `ddz_*` raw 资源（基础动作/牌型语音 23 + 按牌点精确报牌 67 + 不要/提醒 6 + 角色语音包 28 + CC0 纸牌 2 + 爆炸/飞机 2 + BGM 1）。
- **文档与发布**：新增 `docs/guides/斗地主.md`，更新 `docs/INDEX.md`、`docs/guides/游戏.md`、`docs/research/斗地主游戏集成可行性报告.md`（状态与实施记录）；`app/build.gradle.kts` 升至 `0.08.001` / `8000001`；本地 `assembleDebug` 通过，`aapt` 验证 `versionCode=8000001` / `versionName=0.08.001`，APK 188,981,945 字节，sha256 `75FBC6BFD7EFD46079CE3B6CEE2A74F51A651DD4E2DEB5DF00CEA27BA29A435D`；更新通道上传魔百盒（旧版 APK 移入 `.bak/`，`supervisorctl restart` 后 `/api/download/app` 返回 `bridge-v0.08.001.apk`，两端 sha256 一致）。

**关键经验沉淀**：

- **原型移植以「行为对齐」为验收而非界面相似**：语音键映射、AI 代价函数、记牌统计、存档字段与键名逐项对照原型移植，能最大限度避免「看起来一样但玩起来不同」；规则与 AI 用纯 Kotlin 写在同一包内，可用 JVM 单测快速验证牌型与对局收敛。
- **内置大量音频优先用 res/raw + SoundPool/MediaPlayer**：`res/raw` 由资源系统管理生命周期，`SoundPool.load(context, resId, 1)` 无需关心 AssetFileDescriptor 压缩与关闭；BGM 单独 `MediaPlayer` 循环并跟随页面前后台暂停恢复。
- **强制横屏页面沿用现有 GomokuPage 范式最稳**：进入保存原 `requestedOrientation`、退出恢复；`MainActivity` 已声明 configChanges，旋转不重建页面；返回键需先消费弹窗再退出。
- **持久化模型在 R8 release 下必须 keep**：Gson 按字段名反序列化，release 开启 minify 时需 `-keep` 存档/战绩模型，否则 CI 产物会静默丢存档。

### 仓库同步锚点（斗地主 v0.08.001）

| 项 | 值 |
|---|---|
| main 同步提交 | 未推送（本次按用户要求仅本地打包并上传魔百盒更新通道，未推 GitHub、未建标签） |
| 更新通道产物（mbh） | `bridge-v0.08.001.apk`，sha256 `75FBC6BFD7EFD46079CE3B6CEE2A74F51A651DD4E2DEB5DF00CEA27BA29A435D`，188,981,945 字节；传输后两端 sha256 一致；旧版 0.04.002~0.07.001 已移入 `.bak/` |
| aapt 验证 | `versionCode=8000001` / `versionName=0.08.001` |
| 更新接口验证 | 魔百盒 `supervisorctl status` 为 RUNNING；`/api/download/app` 返回 `bridge-v0.08.001.apk`、`content-length=188981945`；`/api/updates/latest` 需设备鉴权（App 内检查更新自带设备头） |
| 真机验收 | 未连接真机（adb devices 为空），仅完成编译、JVM 规则/AI 临时单测与 aapt 验证；待手机端检查更新安装后实测 |

---

## 2026-12-26 · 🎧 白噪音混音台：工具页原生「声境」实时合成、多轨混音与媒体通知全阶段落地（v0.3.123 → v0.3.131）

**节点意义**：按用户「在工具页原生复刻找Tab 声境白噪音混音台、离线可用、低耗电稳定」的要求，从零新增白噪音混音台工具；期间经历音源路线一次彻底换向（离线预渲染采样 → 参考站同款 Web Audio 算法原生实时合成），并补齐页面内停止与光球长按移除、停止/退出全量资源释放、音频焦点退避与自动恢复、与收音机一致的 Media3 媒体通知（ColorOS 同款五键卡片含停止），最终在一加 ColorOS 真机确认通知栏停止按钮正常显示，本阶段收尾。

**当时为什么需要改 / 方案演进**：
- 参考站是 48kHz 立体声 Web Audio 实时合成（噪声底层 + 随机参数游走 + 泊松事件 + 双二阶滤波 + 共享卷积混响 + 主压缩器），最初按「离线预渲染采样 + 多段/多变体/随机起点/无缝循环」方案落地，但手写离线合成与参考算法差距明显，用户反馈听感完全不同 ⇒ 必须换思路全量移植参考合成器算法，而非继续优化采样。
- 播放交互上用户依次反馈：只能从通知栏停止、光球只能回声音库移除、停止后退出页面是否释放全部资源、其他音频播放时一律停止不恢复、通知栏只有系统三键没有停止按钮、点击播放/暂停直接退出而不是暂停切换 ⇒ 逐项定位根因并收敛到与收音机同一套后台播放与媒体通知架构。
- 关键排障结论：小米/一加 ColorOS 系统「媒体播放」卡片按「系统标准传输三键 + 应用自定义动作」渲染，收音机因注册了「收藏 + 停止」两个自定义动作而显示五键，白噪音只注册一个停止动作时卡片只显示三键并吞掉自定义按钮 ⇒ 必须对齐收音机双自定义动作结构，而不是继续在 Media3 通知动作上叠加隐藏样式。

**现在做了什么（按版本脉络）**：

- **v0.3.123 首版落盘与页面**：设计 SSOT 落盘 `docs/research/白噪音混音台工具集成设计.md` 并登记 `docs/INDEX.md`；工具页「📻 收音机」后新增「🎧 白噪音」入口、`MainScreen` 挂载全屏 `WhiteNoisePage` 并隐藏底部栏；实现深色沉浸声场（`WhiteNoiseFieldView` Canvas 光球拖拽，公式 `gain=0.06+0.94*(1-min(1,r))^1.5`、`pan=clamp(x)*0.9`，越靠中心越响、左右决定声像）、16 种声音库（自然/居家/冥想/噪声四组）、4 预设场景（安眠自动 45 分钟定时）、自定义场景（最多 12 个、重名/重复组合检测）、随机组合（主底噪 + 点缀池）、漂移公转、定时 15/30/45/60/90 到点渐隐、分享摘要、本机持久化；初版音源为 48 个离线 WAV + Python 生成脚本。
- **v0.3.124 音源路线重做（实时合成）**：提取参考站真实合成参数，新增 `WhiteNoiseDsp.kt`（6 秒立体声白/粉/棕噪声库、Web Audio 风格双二阶滤波器、参数曲线、随机步进游走器、泊松事件调度、爆发/正弦/脉冲/曲线/滚雷事件、立体声混响、软拐点压缩器）与 `WhiteNoiseSynths.kt`（16 种声音独立合成器：雨滴 24 次/秒、雷暴 16~42 秒滚雷、鸟鸣滑哨/啁啾/颤音、蟋蟀脉冲、篝火噼啪、钟表秒滴答、列车四连轮轨、键盘打字突发、颂钵泛音、风铃音符、风/海浪/溪流等）；重写 `WhiteNoiseAudio.kt` 为 48kHz 立体声 `AudioTrack` 实时合成混音引擎（最多 16 轨、独立音量/等功率声像、增益声像平滑、共享湿声混响总线、主压缩器、RMS 电平回调）；溪流改为内置 64 秒采样 `assets/whitenoise/stream.wav`，删除旧 48 个 WAV 与 Python 脚本，APK 体积由 190.6MB 降至 184.4MB；本地 JVM 冒烟验证 16 种声音均非静音、无 NaN。
- **v0.3.125 页面交互补齐**：顶栏新增「■ 停止」按钮（播放中/有定时时显示），一次停止播放、取消定时、退出通知；声场光球支持约 0.5 秒长按（震动反馈）弹出「移除声音」确认弹窗，长按与拖动互不冲突，底部声音库再次点击移除保留。
- **v0.3.126 资源占用与清理审计**：修复停止后引擎仍驻留合成器、6.9MB 噪声库、混响器与 12MB 溪流 PCM 缓存的问题；`haltPlayback()` 统一取消溪流加载/保存/定时/漂移协程、落盘配置并调用 `WhiteNoiseEngine.releaseAudioResources()` 清空轨道/合成器/噪声库/混响/溪流引用/压缩器状态；`WhiteNoiseStreamLoader.clear()` 换代防竞态；`leave()` 在未播放（含暂停态）时停止媒体服务、归还焦点、释放资源与通知，只有正在播放退出才保留后台播放；`WhiteNoiseService.onDestroy()` 补齐移除通知；在 `docs/INDEX.md` 新增强制章节「★ 工具页资源占用与清理规范」（所有工具页退出必须释放线程/音频/服务/定时/缓存/WebView，「停止 → 返回 → 资源归零」列为必测项）。
- **v0.3.127 音频焦点退避与自动恢复**：对照 `RadioPlayback.kt` 路线实现不抢占、可恢复的焦点策略——`LOSS/LOSS_TRANSIENT` 时让出焦点并暂停引擎，保留服务与「已暂停」媒体通知，标记打断等待；700ms 监听 `AudioManager.mode == MODE_NORMAL && !isMusicActive`，连续 2 次（约 1.4 秒）安静且冷却 ≥3 秒后重新申请焦点自动恢复，失败每 3 秒重试；`CAN_DUCK` 仅把主音量压到 20% 再还原；手动暂停/停止/清空/视频抢占取消自动恢复；与收音机、视频播放器互斥。
- **v0.3.128 通知停止动作修复**：在 `PlaybackState` 增加 `CustomAction(ACTION_STOP, "停止", ic_radio_stop)` 并在 `onCustomAction` 处理停止，同时保留通知的暂停/播放与停止动作。
- **v0.3.129 后台通知全面改用 Media3**：`WhiteNoiseService` 重写为与收音机同款的 Media3 `MediaSessionService`；新增 `WhiteNoiseMediaPlayer : SimpleBasePlayer`（把白噪音状态适配成播放器状态，可用命令只有播放暂停/停止/读取元数据，不暴露上一首/下一首；`STATE_READY + playWhenReady` 表示播放/暂停，媒体项带标题、场景与声音摘要）与 `WhiteNoiseNotificationProvider : DefaultMediaNotificationProvider`（通知 ID 1002、渠道 `white_noise_playback`、新增 `R.string.white_noise_notification_channel_name`）；修正暂停语义——`pauseInternal(keepSession=true)` 暂停引擎与漂移、归还焦点并保留暂停态通知，通知/页面再次播放即恢复；`stopFromService`/`haltPlayback`/定时到点/划掉任务才彻底停止并释放；`WhiteNoiseState` 新增 `sessionActive` 标记，暂停保留会话时页面顶栏仍可点停止；`pauseIfPlaying()`（视频抢占）与未播放离开页面会停服务并清通知；`startPlaybackInternal` 服务存活时只刷新，避免后台重复启动服务。
- **v0.3.130 强制通知按钮显式化**：对照 Media3 源码确认默认紧凑视图只容纳上一首/播放暂停/下一首，自定义布局按钮默认只在展开视图且依赖控制器下发；`WhiteNoiseNotificationProvider` 覆写 `getMediaButtons()` 过滤上一首/下一首并强制补入自定义停止按钮，覆写 `addNotificationActions()` 把播放/暂停与停止同时放入紧凑视图索引；`AndroidManifest.xml` 为白噪音服务补齐 `androidx.media3.session.MediaSessionService` intent-filter 并 `exported="true"`，与 `RadioPlaybackService` 声明完全对齐。
- **v0.3.131 对齐收音机五键结构（真机验收通过）**：用户提供一加 ColorOS 上收音机（五键：上一台/播放暂停/下一台/收藏/停止）与白噪音（三键）截图对比，确认 ColorOS 媒体卡片按「系统标准三键 + 两个自定义动作」渲染；本次将自定义布局改为「定时 + ■ 停止」两个按钮，`onConnect` 注册 `ACTION_TIMER`、`ACTION_STOP` 两条自定义会话命令，`onCustomCommand` 处理定时按钮（已有定时则取消，否则设置 45 分钟睡眠定时）；通知按钮过滤与紧凑视图保留播放暂停、定时、停止，服务状态收集新增 `hasTimer` 维度；更新后用户在一加 ColorOS 真机确认通知栏与停止按钮正常显示，白噪音阶段完成。
- **文档与发布**：同步更新 `docs/guides/白噪音.md`、`docs/research/白噪音混音台工具集成设计.md`（§3.6 实时合成架构、§5 媒体通知与焦点策略、§10 S-01~S-16 实施记录）、`docs/INDEX.md`；各版本均编译通过并按更新通道上传魔百盒，当前有效版本 `v0.3.131` / `versionCode 3131`，`server/data/updates/update.json` 与 `bridge-v0.3.131.apk` 一致（APK 184,479,517 字节，sha256 `4DB658A773E33C77B12F4BD114E866D85AFEDA0E19FF14C4372D8CEBDB1A92F9`）。

**关键经验沉淀**：

- **听感复刻要对齐产生声音的算法而不是声音的容器格式**：离线预渲染采样无论怎么加变体/随机起点都难贴近参考实时合成；把参考合成器的噪声层、滤波、随机游走、泊松事件、包络与混响参数逐项移植为原生实时合成，才从根上解决听感差异。
- **后台播放类工具必须复用已跑通的同一套系统架构**：白噪音最终全面对齐收音机的 Media3 `MediaSessionService` + 音频焦点退避/自动恢复路线，避免自造平台 `MediaSession` 在系统媒体卡片上出现占位按钮、暂停变退出、焦点一失不恢复等碎片问题。
- **资源清理要审计到引擎内部的大块缓存与竞态**：只停线程/服务不够，还必须释放噪声库、混响、12MB 溪流采样等引擎内缓存，并用会话代次防止在途加载/预热回调把资源重新占住；把规范写入 INDEX 让后续每个工具页按同一清单验收。
- **系统媒体卡片按钮数量与样式由「标准动作 + 自定义动作集合」决定**：ColorOS 等系统会按应用暴露的 `PlaybackState` 标准动作与自定义动作渲染卡片，参照同设备上正常工作的同类功能（收音机五键 = 标准三键 + 收藏/停止两个自定义动作）逐项对齐，比在通知构建层猜测样式更可靠；排障时优先让用户提供同设备对照截图。
- **页面内停止入口与暂停语义必须区分清楚**：暂停保留媒体会话/暂停通知供再次播放，停止才释放服务、定时与全部缓存；页面顶栏始终提供停止入口，避免只能去通知栏操作。

### 仓库同步锚点（白噪音混音台 v0.3.131）

| 项 | 值 |
|---|---|
| main 同步提交 | `1f70052bd5354ae34e57c288db9eb9069c347871`（GitHub API 通道，113 个文件，一次提交） |
| 更新通道产物（mbh） | `bridge-v0.3.131.apk`，sha256 `4DB658A773E33C77B12F4BD114E866D85AFEDA0E19FF14C4372D8CEBDB1A92F9`，184,479,517 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3131` / `versionName=0.3.131` |
| 真机验收 | 一加 ColorOS 真机验收通过：后台媒体通知显示播放暂停与「■ 停止」按钮，点击播放/暂停正常切换暂停与恢复，点击停止可退出并释放资源；白噪音阶段完成 |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包 |
| 推送范围 | 见发布脚本 `tools/release/api_push_v03131.py`、`tools/release/api_push_v03131_anchor.py`；包含白噪音混音台全部原生代码与资源（含溪流采样 `assets/whitenoise/stream.wav`）、收音机与游戏中心完整代码、相关文档/索引/更新清单，以及此前未同步的 29 个既有改动文件与车控原型图片资源 |
| 没有推送的本地文件 | `app/src/main/jniLibs/arm64-v8a/librtcsdk.so`（约 20MB 第三方动态库，含云端密钥特征被 GitHub 密钥扫描拦截，与本次改动无关，沿用 v0.3.107 台账不推送约定）、`todolist.md`、`tools/release/` 下 v0.3.095 及更早的历史发布脚本（共 47 个） |

---

## 2026-12-25 · 🚗 车控助手：工具页内置原生 Compose 三页复刻（v0.3.115）

**节点意义**：按用户要求把定档的「车控助手」HTML 原型（首页 / 车辆状态 / 设置三页）以纯原生 Jetpack Compose 方式集成到工具页，供真机直接使用；先期 WebView 内嵌方案已按用户指示彻底删除重做，不在安装包内保留任何 HTML 页面。

**现在做了什么**：

- **工具页入口**：`ToolsPage.kt` 新增「🚗 车控助手」宫格；`MainScreen.kt` 挂载 `CarControlPage()` 状态驱动覆盖层，并在打开期间隐藏 Bridge 底部工具栏，避免与首页悬浮底栏形成双底栏。
- **原生三页复刻**（`app/src/main/java/my/bridge/com/carcontrol/`）：
  - `CarControlPage.kt`：三页 280ms 淡入淡出切换；跨页保持解锁、空调温度、快捷按钮、主题色板状态；自定义底部 Toast、首页悬浮底栏与中央凸起车辆圆钮；硬件返回键在子页先回首页、首页再关闭工具。
  - `CarControlHome.kt`：顶部胶囊、标语与吉祥物、车图解锁浮动（0→-4dp）、Canvas 绘制 12 段辐条旋转轮毂（上锁瞬时隐藏）、车头两侧暖色灯光光斑呼吸、锁车文字/油量行/三圆按钮、空调卡（±调温、渐变滑块、三段刻度）、提示胶囊、五个快捷按钮、四列数据卡。
  - `CarControlVehicle.kt`：双行导航胶囊（返回、标题、卡徽章、五色圆点白胶囊、数据时间）、健康分圆环卡、四轮胎压卡（四块胎压 + 居中白色俯视 SUV + 冷态说明）、车身状态六项与四门线性图标。
  - `CarControlSettings.kt`：磨砂头部胶囊、外观/连接方式/账号信息/快捷切换/自动化/智能提醒分组、52dp 行高与细分隔线、手绘粉色线性图标、主题色板选中环与对勾、无图标「长时间没锁车」行。
  - `CarControlCommon.kt`：三页渐变与柔光斑背景、按压缩放交互、Toast 公共组件。
- **资源**：`res/drawable/cc_ic_*.xml` 共 23 个原生 VectorDrawable 图标；`res/drawable-nodpi/` 存放车图、吉祥物与俯视车辆透明 PNG（均由自绘原型素材生成）。
- **删除 WebView 方案**：移除 `assets/carcontrol/` HTML 与图片、`WebView`/`JavascriptInterface` 页面代码及对应混淆规则。
- **验证与版本**：`:app:compileDebugKotlin` 与 `:app:assembleDebug` 通过；aapt 验证 `versionCode=3115` / `versionName=0.3.115`；更新通道 `bridge-v0.3.115.apk` 已部署魔百盒并校验 sha256 一致。
- **版本**：`versionCode=3115` / `versionName=0.3.115`，`server/data/updates/update.json` 已同步。

**关键经验沉淀**：

- **UI 定档原型集成为原生时不要用 WebView 偷懒**：用户要的是可随 APK 演进的 Android 原生代码，原型只作视觉与交互的调试蓝本；按 CSS 尺寸/色值/动画语义逐项翻译为 Compose，才能拿到原生手势、返回键与主题适配。
- **跨页面状态必须提升到页面容器**：三页淡入淡出会销毁子树，解锁、温度、快捷按钮、色板选中态须由父级持有，才能在切页后保持原型表现。
- **复杂装饰元素直接用 Canvas 复刻数学语义**：轮毂的 repeating-conic-gradient 用 sweepGradient 双色标硬边实现，光斑用等比缩放后的径向渐变绘制，比贴图更清晰且可跟随状态动画。

### 仓库同步锚点（车控助手 v0.3.115）

| 项 | 值 |
|---|---|
| main 同步提交 | `20c08bc49757babcbf2a377490d403254a842b47`（GitHub API 通道，一次提交） |
| 更新通道产物（mbh） | `bridge-v0.3.115.apk`，sha256 `1A055D456292412DCA020CF7779FDEE2EFDEC5FFC0775D9B0AF8A4058BCD9859`，170,131,590 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3115` / `versionName=0.3.115` |
| 真机验收 | 待真机验收 |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包 |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030115.py` |

---

## 2026-12-24 · 🎬 视频播放：屏幕方向设置与系统导航栏联动（v0.3.114）

**节点意义**：v0.3.113 内置播放器上线后，按用户反馈补齐两项体验：屏幕方向可关闭自动旋转、播放页返回键/侧滑返回随时可用。

**当时为什么需要改**：
- 横屏分辨率的视频打开时默认按视频比例旋转，用户希望可选永远竖屏/永远横屏/跟随系统，或保留自动。
- 播放页先前采用沉浸式隐藏系统栏，导致三键导航的返回键被遮挡、无法按下；上一版改为导航栏常驻，但用户希望保持沉浸感：系统导航栏与底部控制栏同步显隐，隐藏时侧滑返回手势仍保留。

**现在做了什么**：

- **屏幕方向设置（`PlayerSettings.orientationMode`）**：新增四档——`自动`（随视频比例，默认，保持原行为）/ `跟随系统` / `竖屏` / `横屏`；在「视频播放 → 更多 → 设置 → 屏幕方向」与播放页「更多」面板均可循环切换；播放页手动旋转按钮只临时覆盖当前视频，切集后回到设置值；在播放页切换设置时同步清除临时方向锁定。
- **导航栏与底部控制栏同步显隐（`PlayerScreen`）**：播放页状态栏常隐；系统导航栏按 `controlsVisible && !locked && !modalOpen` 与底部控制栏一起显示/隐藏——控制栏显示导航栏显示，约 4 秒自动隐藏或点击隐藏时导航栏一起隐藏；底部控制栏用 `navigationBarsPadding()` 在导航栏显示时整体抬到其上方、隐藏时贴底；打开字幕/队列等面板与锁定态按控制栏状态隐藏导航栏。
- **保留侧滑返回手势**：隐藏导航栏时保持 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`；手势层左右各 64dp 边缘横滑（含锁定态）均不消费事件、直接交还系统；控制栏隐藏时 `BackHandler` 仍保持启用，系统返回仍可直接退出播放页。三键导航点一下屏幕唤出控制栏与导航栏后即可按返回键。
- **退出恢复**：退出播放页恢复状态栏与导航栏、方向重置为 `UNSPECIFIED`；`PlayerActivity` 显式开启 edge-to-edge。
- **验证与版本**：`:app:compileDebugKotlin` 与 `:app:assembleDebug` 通过，aapt 验证 `versionCode=3114` / `versionName=0.3.114`；真机验收待用户执行。
- **版本**：`versionCode=3114` / `versionName=0.3.114`，`server/data/updates/update.json` 已同步。

**关键经验沉淀**：

- **沉浸式播放的返回可达性要依赖「控制栏 + 导航栏联动」**：常驻导航栏破坏沉浸感、完全隐藏导航栏又挡住三键返回；把导航栏显隐绑定到底部控制栏，并在隐藏时把左右边缘手势让给系统，可同时保住沉浸与返回。
- **手势层不要吞掉系统边缘返回**：凡是起手落在屏幕左右系统返回区内的横滑（包括锁定态）都应不消费事件直接退出当前手势循环，否则会把系统返回手势吃掉。
- **方向设置要区分「全局默认」与「当前视频临时覆盖」**：设置页/更多面板写全局默认，播放页旋转按钮只改当前视频临时锁，切集重置；否则会出现竖屏视频被上一条横屏锁死。

### 仓库同步锚点（播放器方向与导航栏联动 v0.3.114）

| 项 | 值 |
|---|---|
| main 同步提交 | `87c0bbda486ca02117b35d6cd42ca834d10ed48c`（GitHub API 通道，8 个文件，一次提交） |
| 发布标签 | `v0.3.114` 指向锚点回填提交 `fe82d057784f7c669c4e99b115868f85359ee9a2`；仓库自动打包流水线运行 `51525563025` 结论为成功，Release 产物 `app-debug.apk`（147,466,430 字节，sha256 `E55DA696DA5EAF6787D0C6C674C1C9660F249FAE64ED20D348BE2943DC086561`），aapt 复核 `versionCode=3114` / `versionName=0.3.114` |
| 更新通道产物（mbh） | `bridge-v0.3.114.apk`，sha256 `AA6F2AB707A9B8241BF6DFDCEF61BEBA2C0AF763B12CA55E5D4B4BF059DD65F2`，167,766,302 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3114` / `versionName=0.3.114` |
| 真机验收 | 待真机验收（本机 adb 无连接设备） |
| 推送方式 | GitHub API 通道；代码与锚点只推送 main，后续按用户指令创建 `v0.3.114` 标签并触发仓库打包（流水线运行 `51525563025` 成功，Release 已发布） |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030114.py`、`tools/release/api_push_v030114_tag.py` |

---

## 2026-12-24 · 🎬 视频播放：单 APK 内置播放器工具（v0.3.113）

**节点意义**：按用户「不安装多个 APK、在 Bridge 内集成」的要求，依据 `docs/research/视频播放器工具集成评估报告.md` §九 方案 C-1，把视频播放器作为 Bridge 内置工具落地；界面设计、播放状态机与交互逻辑认真借鉴 MyPurePlayer（MIT），保持单 APK、现有工具链与三 ABI 不变。

**为什么采用内置精简实现**：MyPurePlayer 是独立完整应用（107 个 Kotlin 文件、约 6.29 万行，Kotlin 2.4.21 + AGP 9.5.1 + compileSdk 37 + Media3 1.11.1，仅 arm64），整包合并会牵动 Bridge 全局工具链升级并引发既有播放器回归，且其源码缺少 FFmpeg 构建输入。按评估结论，采用 Bridge 现有 Compose BOM 2024.10 + Media3 1.4.1 做内置精简实现，不引入 FFmpeg/libass 原生库与额外依赖。

**现在做了什么**：

- **新增内置播放器模块**（`app/src/main/java/my/bridge/com/player/`，8 个文件）：`PlayerModels`（模型/格式工具）、`PlayerTheme`（冰蓝浅色玻璃主题）、`PlayerComponents`（卡片/缩略图/玻璃面板/弹窗/输入框）、`PlayerRepository`（设置/串流/历史持久化 + MediaStore 扫描 + 缩略图两级缓存）、`PlayerPlayback`（ExoPlayer 状态机：队列、上下集、播放顺序、倍速、字幕/音轨、续播、历史、错误重试）、`PlayerShellPage`（四标签壳层）、`PlayerScreen`（沉浸式播放页）、`PlayerActivity`（外部打开入口）。
- **工具页入口**：`ToolsPage.kt` 新增「🎬 视频播放」宫格；`MainScreen.kt` 挂载全屏覆盖层并隐藏 Bridge 底部栏；打开工具页时主界面取消根系统栏 padding，由页内自管 inset，保证播放页隐藏系统栏后真正全屏。
- **界面借鉴参考项目**：本地视频页（文件夹宫格、视频宫格/列表、搜索、排序与布局面板）、网络视频页（串流卡片 + 蓝色圆角 FAB + 新建/编辑/删除弹窗）、播放列表页（正在播放/历史入口）、更多页（应用信息卡、设置/默认播放器指引/历史/串流/关于）、浅蓝玻璃卡片与底部四标签导航；播放页顶部标题与倍速/字幕/队列/更多、底部时间进度条与自绘圆点滑块、上一集/播放/下一集/旋转/静音/信息、横屏右侧栏/竖屏底部面板。
- **播放与交互借鉴参考项目**：单击显隐控制栏、双击暂停/继续、横滑快进快退（满屏 120 秒）、左半屏上下滑亮度、右半屏上下滑音量、长按临时 2 倍速、自动隐藏控制栏与暂停自动展开、加载等待圈延迟显示、锁定防误触（3 秒内连按两次返回退出）、续播位置提示、自动加载同目录同名字幕（SRT/ASS/SSA/VTT）、SAF 手动选字幕、音轨切换、播放队列/倍速/画面比例/静音/播放顺序/视频信息面板、播完自动下一集。
- **默认播放器**：`AndroidManifest.xml` 新增导出的 `my.bridge.com.player.PlayerActivity`，注册 `ACTION_VIEW + video/*`，用户从文件管理器/相册打开视频并选「始终」后 Bridge 即可作为默认播放器；Activity 独立绕过首次服务器配置引导页与无界面锁，外部播放走临时模式不写历史；「更多 → 设为默认播放器」提供步骤说明与系统默认应用设置入口。
- **持久化**：设置、串流列表、观看历史保存到本机 SharedPreferences（`bridge_player_store`）+ JSON；缩略图使用内存 LRU + 应用缓存目录两级缓存。
- **验证**：`:app:compileDebugKotlin` 与 `:app:assembleDebug` 通过，aapt 验证 `versionCode=3113` / `versionName=0.3.113`；本机 `adb devices` 无连接设备，真机播放/默认播放器/手势与系统打开方式验收待用户执行。
- **版本**：`versionCode=3113` / `versionName=0.3.113`，`server/data/updates/update.json` 已同步。

**关键经验沉淀**：

- **借鉴成熟播放器优先复用状态机与交互范式，不必整包合并**：Bridge 与独立播放器在工具链、ABI、原生库、许可与生命周期上差异巨大；按「宿主工具链 + 参考交互/状态机」裁剪实现，能以零回归风险快速落地。
- **全屏播放页必须让宿主根布局退出系统栏 padding**：`MainScreen` 在播放器工具打开时取消根 padding，由页内 `statusBarsPadding`/`navigationBarsPadding` 自管，否则隐藏系统栏后仍会残留状态栏/导航栏白边，视频无法铺满整屏。
- **高频进度刷新必须隔离重组域**：把进度条与底部控制栏拆成独立子组件订阅 `positionMs`，避免 250ms 刷新带动整页与 `PlayerView` 重组。
- **默认播放器只能「成为候选 + 用户确认」**：Android 无媒体播放器 `RoleManager` 角色，不能由代码静默设置；导出独立 Activity 承接 `video/*`，并绕过首次配置与无界面锁，是单 APK 形态下的正确落点。
- **外部打开与内部队列要隔离**：外部视频按临时播放处理、不污染历史与队列；切集前先保存上一条进度并清理上一条手动挂载的外挂字幕。

### 仓库同步锚点（视频播放工具 v0.3.113）

| 项 | 值 |
|---|---|
| main 同步提交 | `527b54662ff1b9f64473ea7bc1d9398c968af24a`（GitHub API 通道，18 个文件，一次提交） |
| 更新通道产物（mbh） | `bridge-v0.3.113.apk`，sha256 `0FC453DFD296899CB8D2D76257A1192D37D3C08C8DB2A814CD53676A14EA77D3`，167,766,302 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3113` / `versionName=0.3.113` |
| 真机验收 | 待真机验收（本机 adb 无连接设备） |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包（沿用 v0.3.086 到 v0.3.112 惯例） |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030113.py` |

---

## 2026-12-24 · 🖨️ 喵喵机打印：修复 PC 端电量恒显示 3%（v0.3.112）

**节点意义**：v0.3.111 常驻会话联调通过后，PC 端电量一直显示 3%。排查确认是 A5 电量应答解析错误。

**当时为什么坏**：真机电量应答帧参数域为 `01 02 00 E8 03`（结果码 1 成功 + 2 字节长度 + 小端值 1000），旧代码 `queryBatteryA5` 误取最后一个字节 `0x03` 当电量，故恒显示 3%；另外保活查询时若打印状态异步帧（子命令 0x16~0x1B）先到，旧代码直接判「应答不符」返回 null。

**现在做了什么**：

- **修复解析（`PaperangSession.queryBatteryA5`）**：1.5 秒内循环跳过非 0x0B 的异步帧；校验结果码=1，按长度字段取小端整数并除以 10（对照官方 `Protocol_A5.parse` 反编译），钳制 0~100。
- **服务端命令目录同步**：排查时发现魔百盒 central-server 仍是 v0.3.110 旧命令目录（缺 `paperang_open`），已将 `server/app/core/command_catalog.py` 同步并重启服务。
- **版本**：`versionCode=3112` / `versionName=0.3.112`。

**关键经验沉淀**：

- **协议多字节字段一律按长度字段小端解析，禁止猜落单字节**：官方 `Protocol_A5.parse` 先读 2 字节长度再取长度字节的小端整数（电量还需 /10），只取尾字节必然恒错。
- **轮询应答要容忍异步帧**：打印机在空闲/打印中会主动上报状态帧，查询类命令必须跳过不匹配帧继续在超时窗口内等待，不能一见子命令不符就判失败。

### 仓库同步锚点（喵喵机电量修复 v0.3.112）

| 项 | 值 |
|---|---|
| main 同步提交 | `92d7ad9c24e3ed860182250194dee543a2a9a768`（GitHub API 通道，6 个文件，一次提交） |
| 更新通道产物（mbh） | `bridge-v0.3.112.apk`，sha256 `BBEF262AAAEE273AFA924A3F7967BEDA321EDF0419BB075038AE197A61457CE3`，167,421,666 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3112` / `versionName=0.3.112` |
| 真机/联调验收 | 待 PC 端实测电量显示 |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包 |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030112.py` |

---

## 2026-12-24 · 🖨️ 喵喵机打印：对接 PC 端常驻会话（v0.3.111）

**节点意义**：PC 端（wxhelper 项目）更新对接文档 v2，把喵喵机从「每次命令独立连接」升级为「常驻会话」。安卓端相应把 `paperang_connect`/`paperang_print` 两条命令重构为 `paperang_open`/`paperang_status`/`paperang_print`/`paperang_close` 四条，新增跨命令的常驻会话管理器。改动明细见 `docs/dev/paperang-change-ledger.md` §十一。

**当时为什么坏**：connect-per-command 每次命令独立 `connect → probe → 用完即关`，带来两个问题——① 探测完就释放连接，打印机绿灯一直闪烁；② `probe()` 含 1.5 秒 A5 探测 + 多项查询，累计空闲可能踩中 P1S 的空闲超时（约 10~15 秒自动断开），导致「回执成功却不出纸」。

**现在做了什么**：

- **命令 2 条改 4 条**：`paperang_open`（连接+探测+保持+启动保活）、`paperang_status`（PC 每 10 秒轮询状态/电量）、`paperang_print`（复用会话、断连自动重连、不 close）、`paperang_close`（断开并停保活）；删除 `paperang_connect`。
- **新增 `PaperangSessionManager` 单例**：跨命令持有常驻会话，`open` 幂等、每 10 秒 `queryBattery` 保活打断空闲超时（绿灯常亮）、`onDisconnect` 实时复位为 disconnected 并停保活；不后台无限重连，由打印/重新 open 触发。
- **`PaperangSession` 零改动**：复用既有 connect/probe/queryBattery/printData/onDisconnect 能力。

**关键经验沉淀**：

- **连接的生命周期要和「使用节奏」对齐**：connect-per-command 适合一次性探测，但打印机有空闲超时，长驻场景必须由「谁需要保持」的一方周期保活，并让「状态显示」与「保活」分开（保活在手机端定时器、状态显示在 PC 端轮询），职责清晰才不会互相打架。
- **跨命令共享的状态要落到单例管理器**：命令执行器是无状态的（每次命令新建），跨命令的连接/保活/断连状态必须抽到单例里，否则每个命令各建各的连接，永远「保持不住」。

### 仓库同步锚点（喵喵机常驻会话 v0.3.111）

| 项 | 值 |
|---|---|
| main 同步提交 | `d59c7a7ed7a8198a351eceef32c2de7ccf0f8199`（GitHub API 通道，18 个文件，一次提交） |
| 更新通道产物（mbh） | `bridge-v0.3.111.apk`，sha256 `5D88BE3CCE02AE49129BC550EFF7695043BF0828E7FE48BFF0FC7B4CA7CB5B26`，167,421,662 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3111` / `versionName=0.3.111` |
| 真机/联调验收 | 待 PC 端配合联调（对接文档 §9.2 自测清单六项） |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包（沿用惯例） |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030111.py` |

---

## 2026-12-24 · 🖨️ 喵喵机打印：连接保持与两个回归修复（v0.3.108→v0.3.110）

**节点意义**：v0.3.107 编辑器定档后，接 PC 端命令通道（v0.3.108）时暴露连接保持不住的问题，v0.3.109 修连接、v0.3.110 修 v0.3.105 编辑器重写时埋下的两个回归。三条脉络在本里程碑收敛：命令通道、连接保持、生命周期与弹窗复位。改动明细见 `docs/dev/paperang-change-ledger.md` §八、§九、§十。

**当时为什么坏**：

- **连接保持不住（v0.3.109 修）**：打印机的蓝牙在空闲一段时间后自己断开，但 App 的「已连接」状态不跟着变，打印时直接往已断开的连接写数据 → `Broken pipe`。官方 App 连上后持续保活所以绿灯常亮；我们的工具探测完就没有数据交互（电量刷新默认 30 秒一次、还可关），打印机空闲超时后断开、绿灯回到闪烁。之前能多次打印，是「连上就立刻打印」间隔短、没触发空闲超时——不是连接方式不对，是「保持不住」。
- **卡走纸（v0.3.110 修）**：`goHome()` 漏了 `sheet = null`，且 `printed` 被重置回 `false`、`printStep` 未复位——打印完成 2 秒后自动回首页，但进度弹窗仍显示「走纸 ○ 进行中」卡死。
- **生命周期丢失（v0.3.110 修）**：v0.3.105 编辑器重写时把 `DisposableEffect { ui.enter(); onDispose { ui.shutdown() } }` 整段删了。后果：自动连接失效、保活定时器不启动（把 v0.3.109 的保活修复架空）、电量定时刷新失效、退出页面不释放资源不断开蓝牙（session 泄漏）。

**现在做了什么**：

- **v0.3.108 · PC 命令通道**：新增 `paperang_connect` / `paperang_print` 两条命令（PC 排版 → 安卓服务器下发 → 手机蓝牙 SPP 打印），服务端命令目录同步新增 paperang 类别。
- **v0.3.109 · 连接保持**：`PaperangSession` 增加 `onDisconnect` 断开回调；`PaperangUi` 增加保活定时器（默认每 10 秒发一条查询，打断打印机空闲超时）、断开时把界面复位、`resetIfBroken()`；打印前先 `resetIfBroken()`，已断则自动重连。
- **v0.3.110 · 两个回归修复**：恢复 `DisposableEffect` 生命周期接入；`goHome()` 补 `sheet = null` 与 `printStep`/`printDetail` 复位。

**关键经验沉淀**：

- **BLE/SPP 外设长连接，保活是刚需不是可选项**：打印机有空闲超时，光连上不够，必须周期性发查询「养」着连接，否则过一会儿就静默断开。保活间隔（10 秒）以能打断超时、又不过度打扰为准。
- **界面连接状态必须由底层断开事件驱动复位**：不能只在「连上时」置位。底层 socket 断开要能通知上层，否则就会出现「显示已连接、实则已断」的假连接，写数据才报 Broken pipe。
- **重构时别整段删生命周期接入**：`DisposableEffect` 一删，`enter()`/`shutdown()` 谁都不调，自动连接、保活、资源释放全部静默失效且不报错，极隐蔽。重写页面时先核对「进入/退出」两端的生命周期是否还在。
- **状态机弹窗每个分支都要复位全部状态字段**：进度弹窗的 `sheet`/`printed`/`printStep` 必须一起复位，漏一个就会「卡在最后一步」。

### 仓库同步锚点（喵喵机连接保持 v0.3.110）

| 项 | 值 |
|---|---|
| main 同步提交 | `e24d585f75e1447b76dca13ee23eac4f2c613373`（GitHub API 通道，22 个文件，一次提交；其后 main 上另有锚点回填提交 `77d154d850f3593a6ba66d329904e0fb8b12adab`） |
| 更新通道产物（mbh） | `bridge-v0.3.110.apk`，sha256 `9EBB7EDCD380B9C6ED7246F74DBECBF39C4A634932B257C20E7A6B8E5A068D1B`，167,421,666 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3110` / `versionName=0.3.110` |
| 真机验收 | 2026-12-24 用户验证四条全部通过：进页面自动连接、打印完成弹窗约 2 秒自动关闭、退出页面释放蓝牙（绿灯回闪烁）、停留 1 分钟以上再打印绿灯常亮不再报错。详见 `docs/dev/paperang-change-ledger.md` §9.6、§10.6 |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包（沿用 v0.3.086 到 v0.3.107 的做法） |
| 推送范围 | 见发布脚本 `tools/release/api_push_v030110.py` |

---

## 2026-12-23 · 🖨️ 喵喵机打印：编辑器重新设计（v0.3.102→v0.3.107）

**节点意义**：v0.3.101 落地完整工具后，真机上「内容改不动」。v0.3.102 到 v0.3.104 先后按状态写法、点选入口、坐标换算去修，各修掉一部分；v0.3.105 查到真正的原因，并把编辑器按新方案重写；v0.3.106 按真机反馈把样式修改补到所有文字上。方案见 `docs/dev/paperang-editor-v4-design.md`，改动明细见 `docs/dev/paperang-change-ledger.md` §7.11、§7.12。

**当时为什么坏**：内容块的字段可以原地修改，写法是「先原地改字段，再把整份文档复制一份赋给界面状态」。界面按新旧值是否相同来决定要不要刷新，新副本和已经改过的旧文档内容相同，被判成没有变化，于是纸上的预览和按钮高亮都不更新；要再点一下别的块才显示出来。这个原因用临时单元测试验证过。

**现在做了什么**：

- **数据只读**：每种内容块是一个只读数据类，文档的块列表也是只读的。修改一律生成新的块和新的文档。
- **修改逻辑集中**：新增 `PaperangEditor.kt`，所有修改是不依赖界面的事件，带撤销和重做；连续输入合并成一步撤销。
- **编辑方式重做**：纸张上每一块内容是独立元素，点哪块选中哪块；底部面板随选中的内容变化，文字输入和样式按钮在同一处，改完立即显示，不再弹出编辑窗口；清单每一项有勾选框；每种内容都有上移、下移、复制、删除。
- **旧数据兼容**：本机存储格式没有变，升级前的模板、草稿、最近打印照常读取。
- **v0.3.106 · 所有文字都能改样式**：真机上只有纯文字块能改字号、加粗、对齐，留言便签、物品标签的标题和内容、待办清单的标题和条目都改不了。原因是边框卡片和清单的数据里只有文字，没有样式，绘制时字号写死。现在这两类内容的标题和内容各带一份样式，可以分别修改；输入框里的文字对齐、加粗和字号随纸上的设置变化；打印按钮上的长度改为单行显示。边框卡片和清单里的文字位置改为与纯文字块同一套算法。按代码推算，原来这两类内容里文字的顶边在绘制区域之上，顶部会被裁掉一截（这一点没有在真机上核对过，是顺带修正）。
- **v0.3.107 · 标题和内容的样式按钮分开放**：真机反馈「改内容样式时标题样式也跟着变」。数据和修改逻辑里两者本来就是分开的，通读代码没有找到同时改变的路径，真机上没有复现；最可能是面板排版让人点错行（标题的样式按钮紧挨在「内容」上方）。现在边框卡片和清单的面板按「标题」「内容/条目」分成两张卡片，样式按钮各在自己的卡片里，正在输入的那部分高亮，每次改样式记一条日志。原因未坐实，见台账 §7.13。

**关键经验沉淀**：

- **可变对象不能当界面状态**：原地改字段后，界面拿到的还是同一个对象，看不到变化。要么每次生成新对象，要么用可观察容器，不要再用「改完再复制一份」的办法补救。
- **改不动的问题先用最小测试把原因坐实**：这个原因前两轮都判断错了，第三轮用一个十行的单元测试才确认。界面问题的根因在数据层时，测试比读界面代码可靠。
- **让修改逻辑脱离界面**：修改集中在纯函数里，单元测试覆盖改文字、改样式、清单、顺序、撤销重做的数据结果，其中一项测试还抓到了「刚添加」标记未清除的疏漏。
- **「某种内容改不了样式」先查数据里有没有这个样式**：边框卡片和清单改不了字号，不是界面没把操作传过去，而是这两种内容的数据里根本没有样式字段。界面按钮只能改数据里有的东西。

### 仓库同步锚点（喵喵机编辑器 v0.3.107）

| 项 | 值 |
|---|---|
| main 同步提交 | `cd0a302f10cedae23e9dae4ba9432de6ad8f10b3`（GitHub API 通道，42 个文件。其后 main 上依次有：锚点回填提交 `ded59f1a`、说明文字修正提交。前两次推送的提交说明误用了旧模板的文字，已按原文件内容重做成说明正确的新提交，出错的那两个提交不再在 main 上） |
| 更新通道产物（mbh） | `bridge-v0.3.107.apk`，sha256 `66A02FB184C8FC660FABED753B1EC456A2F512D6DFCC21D2C3DD93E2F6E9C5D0`，167,421,666 字节；传输后两端 sha256 一致 |
| aapt 验证 | `versionCode=3107` / `versionName=0.3.107` |
| 构建 | `gradlew :app:testDebugUnitTest --tests my.bridge.com.paperang.* :app:assembleDebug`：`PaperangEditorTest` 29 项、`PaperangProtocolTest` 12 项全部通过，`BUILD SUCCESSFUL` |
| 更新通道清单 | `update.json` 从仓库副本 `server/data/updates/update.json` 生成并传输，读回远端核对为 v0.3.107（两端文件 sha256 一致） |
| 真机验收 | 2026-12-23 用户在 v0.3.107 上反馈「测试基本通过」；设计文档第八节的十条没有逐条给出结论，未单独确认的项目见 `docs/dev/paperang-change-ledger.md` 7.14 节 |
| 推送方式 | GitHub API 通道；只推送 main，不建标签、不触发仓库打包（沿用 v0.3.086 到 v0.3.095 的做法） |
| 推送范围 | 喵喵机功能的全部文件（此前没有进过仓库）：`app/src/main/java/my/bridge/com/paperang/` 下 7 个文件、`app/src/test/java/my/bridge/com/paperang/` 下 2 个测试文件；工具页入口 `ToolsPage.kt`、`MainScreen.kt`；依赖 `gradle/libs.versions.toml`（二维码库 zxing）；`app/build.gradle.kts`、`server/data/updates/update.json`；文档 `docs/guides/喵喵机打印.md`、`docs/INDEX.md`、本文件、`docs/dev/` 下喵喵机的设计文档、台账、三份原型和各版本的改前快照；本次发布脚本 |
| 没有推送的本地文件 | `app/src/main/jniLibs/arm64-v8a/librtcsdk.so`（约 20MB，不属于本次改动）、`todolist.md`、`tools/release/` 下 v0.3.095 及更早的 48 个历史发布脚本。本地其余文件与远程内容一致，只有换行符不同 |

---

## 2026-12-23 · 🖨️ 喵喵机打印：按定档原型 v3 落地完整工具（v0.3.100→v0.3.101）

**节点意义**：打印链路（A5 协议 + 出纸定档）已经打通，本版把「选图打印」的极简页升级为原型 v3 定义的完整工具——首页、多块编辑器、记忆系统、设置页，并补上自动连接与电量刷新。

**当时为什么缺**：v0.3.100 只做了「相册选图 → 黑白预览 → 打印」，是打印链路的验证页；原型 v3（`docs/dev/paperang-ui-prototype.html`）已经拍板了完整交互（新建 4 入口、多块排版、记忆、设置、电量），客户端尚未落地。

**现在做了什么**：

- **首页**：打印机卡片（状态/电量分色 + 更新时刻 + 重试/连接）、新建打印 4 入口（文字/图片/图文/二维码）、常用模板、最近打印（每条带「修改」「再打印」）。
- **多块编辑器**：文字（字号/加粗/对齐，字号按「号」计）、图片（宽度/对齐/抖动）、二维码（zxing 生成）、边框卡片、清单（勾选）、分割线、留白；预览所见即所打。
- **记忆系统**（DataStore + Gson）：记住的格式（改过即记）、4 份草稿、模板（含 5 个内置，可恢复原样）、最近打印 20 条（带完整内容）、设置项。
- **自动连接 + 电量**：进入页面自动连接；电量只在页面内定时刷新（默认 30 秒，打印暂停，打后立即刷）；低电量分色（≥60 绿 / 30–59 橙 / <30 红）+ 每降 10% 提醒一次。
- **设置页**：记住的格式（可恢复）、打印浓度、默认抖动、自动连接/电量刷新/低电量提醒、打印机信息、工具与诊断（测试页/走纸测量页）、关于。

**关键经验沉淀**：

- **字号是「磅数」，预览要按打印机 dpi 换算**：14 号就是 14 磅，按 203dpi 换 `pt*203/72` 点，行高 1.42 倍，才能保证预览和出纸一致。
- **电量命令 (A5 1,11) 的应答整数是否为百分比尚未真机验证**：落地时先在真机发命令看原始应答，不应答则显示「电量未知」并停用定时刷新，不阻塞打印。
- **多块渲染统一到一张 384 宽位图再二值化**：文字/图片/二维码都画到同一 Canvas，最后 `to1bpp` 一次性出 1bpp 数据，避免逐块拼接的错位。

---

## 2026-12-22 · 🖨️ 喵喵机打印：出纸过长修正与正式打印页（v0.3.099→v0.3.100）

**节点意义**：真机打通后暴露两个问题并解决——出纸过长、单包上限读错；探针页换成正式的选图打印页，测试页保留为回归工具。

**当时为什么坏**：

1. **出纸过长**：测试图画了 280 行高、打完又走纸 280 行，两处都照搬侦察报告和参考实现；对照官方 App，P1S 在 Protocol_02 下走纸 262 行，在 Protocol_A5 下结束走纸参数是 0。
2. **单包上限读错**：应答结构是「结果码 1 字节 + 长度 2 字节 + 值」，此前取了前 2 字节，4096 读成 513，数据被拆成 32 个小包（结果正确，多发了 28 包）。
3. **没有量过就报数**：曾按「每行 0.125 毫米」估算出纸「约 7 厘米」，实际远超。A5 走纸参数的单位在官方代码里没有依据，只能实测。

**现在为什么好**：

- v0.3.099 把测试图压到 240 行并在右侧加刻度（数字即行号），走纸参数发 0，用一张纸量出：内容完整出纸（含边框底边），其后约 1 厘米空白。**定档：A5 结束走纸参数 0**。
- 每包 4032 字节（3 包）真机可用。
- v0.3.100 正式页：相册选图 → 黑白预览（所见即所打）→ 打印。选图后自动裁掉上下的全空白行（两端各留 6 行），显示预计打印长度；特别长的图整张缩小居中；抖动开关默认开。

**以后怎么避免**：长度、距离这类结论没有实测就不要给数字，用带刻度的测试图量。回归方法：打印页上的「打印测试页」按钮，或 `PaperangSession.printTestPage()`；量走纸距离用 `printTestPage(withRuler = true)`。

**留档**：`docs/dev/paperang-change-ledger.md` §5.6–5.7；改前文件副本 `docs/dev/paperang-snapshots/v0.3.099/`。

**安装方式**：v0.3.098 起经调试通道直接安装手机（`assembleDebug` + `adb install -r`），**未发布到 mbh 更新目录**（那里仍是 0.3.097，校验有误，连不上打印机）。

---

## 2026-12-22 · 🖨️ 喵喵机打印：定位并修正真机零应答的根因（v0.3.098）

**节点意义**：前两版真机「连得上、零应答」的原因找到了——**帧校验的初值错了**。

- **当时为什么坏**：官方 APK 的 `CRC32Util.crc32_standard` 初值是 `0xCA896ADE`（`0x35769521 ^ 0xFFFFFFFF`），
  不是普通 CRC32 的全 1 初值。侦察报告和参考实现 `paperang_protocol.py` 都按普通 CRC32 处理，客户端又照参考实现实现，
  所以发出的每一帧校验都不对；打印机丢弃校验不对的帧，并且不回任何字节。
- **怎么定位的**：手机接入调试通道后重启官方 App，它自动连上打印机；官方 App 的收发日志没有开关，从系统日志里录到
  22 个应答帧。用这些真实帧反推校验：初值 `0xCA896ADE` 时 22 帧全部吻合，全 1 初值时 0 帧吻合。
  同时确认了这台打印机使用 **Protocol_A5**（协议版本 00.00.08，序列号 `P1SWA158161685`，打印点数 384）。
- **现在为什么好**：`PaperangProtocol.crc32` 改为官方算法；单元测试期望值全部按官方算法重算，并新增一项用真实应答帧
  做校验（11 项通过）。**修正后尚未在真机上复测。**
- **以后怎么避免**：「与参考实现逐字节一致」只能证明两边一样，不能证明和设备一致。协议类改动要尽量拿到真实设备的
  收发数据做对照；优先找设备或官方 App 自己的日志，而不是只依赖静态逆向。
- **排除掉的原因**：打印机状态异常、官方 App 占用、连接方式不同、帧结构与校验覆盖范围。
- **安装方式**：本版经调试通道直接安装到手机（打包约 69 秒，安装约 7 秒），没有发布到 mbh 更新目录（那里仍是 0.3.097）。
- **待办**：真机复测「① 连接并查询」与「② 打印测试图」；通过后把探针页换成正式的选图打印界面；
  NVR 项目的参考实现 `paperang_protocol.py` 和侦察报告有同样的校验错误，尚未修正。

---

## 2026-12-22 · 🖨️ 喵喵机打印诊断版：真机串口已连上，改为先探测协议（v0.3.097）

**节点意义**：v0.3.096 真机第一轮——**串口连接成功**（打印机出现在已配对列表里，标准串口服务 UUID 一次连上，
是该协议首次在真机上建立连接），但**注册帧发出后打印机没有任何回应**。
这说明侦察报告里「P1S 使用 Protocol_02」的推断没有得到证实；首版省略了官方流程的第一步（A5 协议探测），本版补上。

**改动**

- 连上后先发 A5 协议版本探测帧，有应答按 Protocol_A5 处理，没有应答再走 Protocol_02；**两种协议都支持打印**。
- 注册帧最多发 3 次；3 次都无应答时，不经注册直接查询序列号、机型、是否空闲，用来区分「打印机完全不回应」和「只是不应答注册帧」。
- 探针页新增「③ 不注册直接打印」，用来判断注册帧是不是打印的前提。
- 单元测试扩到 10 项：新增 A5 命令帧、A5 数据包（含 CRC）、两种协议的应答解析与混合拆帧，期望值均由参考实现生成。

**踩坑**

| 现象 | 原因 | 处理 |
|---|---|---|
| 日志文案编译报未解析 | 字符串模板里变量名后紧跟中文，被当成变量名的一部分 | 写成 `${title}` |
| 测试期望值写错（自查发现） | 手算的单包上限整行倍数算错、手写的应答帧长度不对 | 重新推导：不小于 4000 的最小 48 的倍数是 4032；应答帧改由打包函数生成 |

**更新通道产物**：`bridge-v0.3.097.apk`，sha256 `D9349DE906694CEB3C12770C6AF41BA9B0F8CEE899553BE12A755AA1796A1581`，166,880,994 字节；
旧配置备份为 `.bak/update.json.v096`。

**待真机回答**：打印机用的是哪种协议；注册帧是否必需。结果见 `docs/dev/paperang-change-ledger.md` §五。

---

## 2026-12-22 · 🖨️ 工具页新增「喵喵机打印」最小验证版（v0.3.096）

**节点意义**：工具页宫格新增「🖨️ 喵喵机打印」，只适配 Paperang_P1S 一款、只做基础打印（用户 2026-12-22 拍板）。
**本版是最小验证版**：用来第一次在真机上验证打印协议——协议来自对「作业帮喵喵机」7.61.00 的静态逆向，
此前只做过离线自检，**从未在真机上打印成功过**。

**决策与边界**

| 项 | 结论 |
|---|---|
| 范围 | 仅 Protocol_02 帧协议 + 经典蓝牙串口 + 图片打印；A5 协议、BLE 机型、云打印机、文字排版、标签纸均不做 |
| 鉴权 | P1S 不需要云端鉴权，打印机本体只认帧协议；官方 App 的设备登录只是它自己的业务闸门 |
| 找设备 | 先按名称查已配对设备，查不到按已知地址直连；**不走蓝牙发现**，所以不需要扫描权限 |
| 找不到时的兜底 | 标准串口服务 UUID 连不上时，用反射走通道 1（按通道号建套接字的方法都不在公开接口里） |
| 兜底机型 | 固定按 P1 参数（384 像素宽、每包 40 行、走纸 280 行），不用参考实现里的 P2 兜底 |
| 验证顺序 | 先做探针（连接 + 查询 + 打印自带测试图），通过后再做正式的选图打印界面 |

**本版内容**

- 新增包 `my.bridge.com.paperang`：`PaperangProtocol.kt`（帧编解码、位图转 1bpp）、`PaperangSession.kt`（串口连接、查询与打印时序）、
  `PaperangPage.kt`（探针页）。
- 探针页两个按钮：「① 连接并查询」走注册帧 → 查序列号 → 设浓度 → 查机型 → 电量 → 固件版本 → 里程 → 是否空闲 → 设连续纸；
  「② 打印测试图」打印一张自带测试图（文字 + 16 级灰阶条 + 实心条 + 边框）。
- 页面日志同时写入应用日志，标签 `Paperang`，可远程查看。
- 新增仓库第一个单元测试 `PaperangProtocolTest`：用参考实现（NVR 项目 `paperang_protocol.py`）生成期望值，
  逐字节比对帧编码，并覆盖半包、粘包、脏字节三种拆帧情形；5 项全部通过。

**未验证（等真机）**：串口能否连上、注册帧有无应答、机型是否上报 P1S、电量与版本数据的格式、
连续写出时打印机缓冲是否够用、与蓝牙钥匙广播和极空连接能否共存。

**踩坑**

| 现象 | 原因 | 处理 |
|---|---|---|
| `createInsecureRfcommSocket` 编译报未解析 | 按通道号建套接字的方法不在公开接口里 | 反射调用，先试不安全再试加密 |
| `byteArrayOf(0x95)` 报类型不符 | 该字面量超出 Byte 范围 | 写成 `0x95.toByte()` |
| 拆帧测试首项断言失败 | 测试写错：首次喂入的数据里本来就有一整帧 | 改正断言，协议代码无误 |
| 打印前可能跳过注册帧（自查发现，未到真机） | 「打印测试图」在未连接时只连接不注册 | 连上后一律先走查询时序（含注册帧），注册成功才打印 |

**更新通道产物**：`bridge-v0.3.096.apk`，sha256 `0F89C51D8F6A3364C632B389826713FD9FFDB9901D7AEF5545A4D9AF022CF6FA`，
167,243,955 字节；mbh 更新目录已切换，旧配置备份为 `.bak/update.json.v095`。

留档：`docs/dev/paperang-change-ledger.md`。

### 关键经验沉淀

- **协议移植先做逐字节比对再上真机**：真机验证需要用户配合，成本远高于离线检查；用参考实现生成期望值写成单元测试，
  把帧格式问题挡在离线阶段。
- **Android 蓝牙按通道号建套接字没有公开接口**：`createRfcommSocket` 与 `createInsecureRfcommSocket` 都要反射；
  公开的只有按 UUID 建立的两类套接字。

---

## 2026-12-22 · 🚌 实时公交阶段性完成与真机基础测试通过（v0.3.091→v0.3.095）

**节点意义**：实时公交（车来了直连 + 高德 Android SDK/Web 一体化）已按定档设计一次性实施完毕，经 v0.3.091~v0.3.095 五轮真机反馈修正，**2026-12-22 用户真机基础测试通过**，可作为后续迭代稳定基线。

### 功能全景

- **数据源**：车来了直连协议（城市目录 493 城市快照内置兜底、搜索、附近站、线路详情+在途车辆、站点多站台、时刻表）；域名/协议参数集中在 `ChelaileConfig`，支持「我的」页覆盖并热生效、多域名重试、解析容错、缓存防白屏、`BusProvider` 可替换。
- **高德地图与算路**：Android 平台 SDK 地图（`TextureMapView`）与算路优先，失败/不可用自动回落高德 Web 服务（逆地理、周边公交站、输入提示、公交算路）；地图不可用时降级为 Canvas 矢量示意图；算路日志明确输出来源（SDK/Web 兜底及失败原因）；Android Key 已注入并实测 SDK 算路返回 4 套方案。
- **页面**：工具页「🚌 实时公交」入口；底部公交/路线/我的三 Tab；首页（城市定位切换/搜索/追踪卡片/收藏/附近站 3 秒轮询）、搜索联想、城市选择、线路详情（横向全景轨道/纵向时间轴、车队雷达、时刻表、换向、追此车、收藏、定时提醒）、站点详情（多站台、地铁换乘、途经线路、一起等）、路线规划（输入提示、高德算路方案、路线地图/矢量图、收藏路线）、地图选点弹窗（关键词搜索定位、地图点选/拖动/缩放、快速当前位置、逆地理回显）、我的（车来了一键自检、域名/参数覆盖、高德 Key 状态与包名/SHA-1 复制、缓存/历史/收藏清理）。
- **追踪与提醒**：前台 3 秒、追踪退后台复用保活进程 10~15 秒轮询并更新常驻通知；未发车不提醒；剩余 ≥2 站每少一站提醒一次；剩余 ≤1 站每 60 秒提醒一次；到站只提醒一次；已过站自动结束追踪并提示「已过站点，请重新追踪」；定时提醒走 AlarmManager。
- **状态准确性**：线路“等待发车”兼容 `line.shortDesc/desc` 与 `textTip`，显示“未发车 · 预计 HH:mm 发车”；路线规划当前位置显示逆地理具体地址，失败才降级经纬度。

### 关键经验沉淀

- **字符串模板缺花括号**：线路详情“下一班”模板缺 `${}` 导致整对象 `BusLineDetail(...)` 打印成页面内容；Kotlin 模板属性访问一律显式加花括号。
- **卡片容器用 Column**：`BusCard` 用 Box 承载多子节点导致追踪卡片按钮叠压线路名；多行内容卡片必须用 Column 纵向排布。
- **Material3 最小触控宽度**：页面排序用 `TextButton` 即使缩小 padding 仍受约 48dp 最小宽度限制挤掉名称；紧凑行内操作需用 clickable Text 自定义。
- **车来了未发车字段位置**：K72 实测“等待发车”不在 `depDesc` 而在 `line.shortDesc/desc`，发车时间在 `preArrivalTime`/`textTip.firstTip`；未发车判定优先于过站判定。
- **高德算路来源可观测**：输入提示协程取消会被误判为 SDK 失败；取消异常正常上抛并新增显式来源日志（`高德算路来源=Android平台SDK/Web服务Key`）。
- **当前位置要具体化**：路线规划起点自动定位与地图选点“使用当前位置”均经高德逆地理编码显示具体地址，失败才降级“当前位置 纬度,经度”。

### 真机验收

- 用户真机基础测试通过（搜索→站点→途经线路、线路详情、路线规划与地图选点、当前位置具体地址、追踪未发车/提醒、主页页面排序显示）。
- 高德验证：日志 `高德 SDK 隐私合规声明完成` / `高德 Android Key 已注入（****85eb）` / `高德 SDK 算路返回方案数=4`，地图底图与路线正常渲染，Android Key 与包名 `my.bridge.com` + 签名 SHA-1 绑定生效；Web Key 的 geocode/place/inputtips 实测正常。
- 文档落盘：[实时公交工具集成设计.md](research/实时公交工具集成设计.md)（定档 v1.0 → 实施完成 v1.1，新增 §11 实施与验收记录）、[实时公交使用文档](guides/实时公交.md)（新增并于 docs/INDEX.md 登记）、[实时公交工具集成评估报告.md](research/实时公交工具集成评估报告.md)。

### 仓库同步锚点（实时公交阶段性完成）

| 项 | 值 |
|---|---|
| main 文档同步提交 | `c93dae2b5897391350757f1ab45de14e24a96831`（发布提交，GitHub API 通道；仅推送 main 不建 tag） |
| 代表版本更新通道产物（mbh） | `bridge-v0.3.095.apk`，sha256 `87EA871D48FB29AD24B1261746069E55A0CFFB53CE704E97FFC4E05F928E30C9`，166,848,226 字节 |
| aapt 验证 | v0.3.095：`versionCode=3095` / `versionName=0.3.095` |
| 构建 | v0.3.095：`gradlew :app:assembleDebug` 成功（6m 32s） |
| 真机验收 | 2026-12-22 用户真机基础测试通过 |

---

## 2026-12-22 · 📍 路线规划当前位置改为显示具体地址（v0.3.095）

**需求**：路线规划起点不再固定显示“我的位置”，改为展示具体当前位置信息。

### 修改内容

- [BusRoutePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusRoutePage.kt)：
  - 自动定位获取 GCJ02 坐标后调用高德逆地理编码 `BusRepository.reverseGeocodeAddress`，起点名称显示具体地址；失败时降级为“当前位置 纬度,经度”；
  - 起点输入框初始为空，占位符改为“起点（自动定位当前位置）”；地图选点初始关键词过滤逻辑不再依赖固定“我的位置”文案。
- [BusMapPickerDialog.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusMapPickerDialog.kt)：
  - 点击“使用当前位置”后先显示“正在解析当前位置…”，逆地理成功回填具体地址名，失败降级为“当前位置 纬度,经度”。

### 仓库同步锚点（v0.3.095 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `4b4895d3c1104f9c5fec4a3ff7766587a152a4ba`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~094 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.095.apk`，sha256 `87EA871D48FB29AD24B1261746069E55A0CFFB53CE704E97FFC4E05F928E30C9`，166,848,226 字节 |
| aapt 验证 | `versionCode=3095` / `versionName=0.3.095` |
| 构建 | `BUILD SUCCESSFUL in 6m 32s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.095；待真机验证路线规划起点显示具体地址 |

---

## 2026-12-22 · 🚏 修复实时公交「等待发车」被误判为「运行中」（v0.3.094）

**根因（实测 K72 车来了线路详情原始字段）**：
- `depDesc` = “上一班16分钟前发车”；真正的未发车标识在 `line.shortDesc` / `line.desc` = “等待发车”，以及 `textTip.firstTip` = “预计 13:40 发车”、`preArrivalTime` = “13:40”。
- 旧逻辑只检查 `depDesc` 是否含“等待发车”，因此漏判为“运行中”。

### 修复内容

- [ChelaileProvider.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/provider/ChelaileProvider.kt)：
  - 未发车判定扩展为同时检查 `depDesc`、`line.shortDesc`、`line.desc`、`textTip.firstTip`、`predictionText`（含“等待发车/未发车/尚未发车/发车/发车时间”）；
  - 发车时间优先取 `preArrivalTime`，缺失时从 `textTip`/`predictionText` 正则提取 `HH:mm`；
  - 未发车时 `statusDescription` 使用 `line.shortDesc/desc`（如“等待发车”）。
- [BusRepository.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/BusRepository.kt)：
  - 追踪刷新时“未发车”判定优先于“已过站/在途车”判定；未发车状态显示“未发车 · 预计 HH:mm 发车 · 车牌”，且不触发到站提醒。

### 仓库同步锚点（v0.3.094 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `db1218fcdf8aa82857fc5623c326ede1b0b6cf17`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~093 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.094.apk`，sha256 `EDD8D371472821366279989F58C5B20BF1160D48FCC8A4C6AAE42A02693D629A`，166,848,226 字节 |
| aapt 验证 | `versionCode=3094` / `versionName=0.3.094` |
| 构建 | `BUILD SUCCESSFUL in 5m 3s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.094；待真机验证等待发车线路显示“未发车 + 预计发车时间” |

---

## 2026-12-22 · 🗺️ 实时公交二轮优化：地图选点 + 分级提醒/已过站/未发车 + 主页排序真正紧凑（v0.3.093）

**需求与日志结论**：
- 真机日志（设备 `f2c38ebee251a196`）显示 `高德 SDK 隐私合规声明完成`、`高德 Android Key 已注入（****85eb）`、`高德 SDK 算路返回方案数=4`（2 次），确认 Android 平台 Key（`c4bca...85eb`）正确、包名+调试 SHA-1 绑定生效且 SDK 算路成功；唯一警告 `高德 SDK 输入提示失败，回落 Web：The coroutine scope left the composition` 是协程取消被误判为失败，已修复。
- 主页排序按钮此前仍被 Material3 `TextButton` 的 48dp 最小触控宽度撑宽，本次改为自定义 clickable Text。

### 实现与修复内容

- **路线规划地图选点**（新增 [BusMapPickerDialog.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusMapPickerDialog.kt)，修改 [BusRoutePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusRoutePage.kt)）：
  - 起点/终点输入框右侧改为地图图标按钮，点击弹出全屏地图选点框；
  - 弹框内搜索框输入地点关键词（高德输入提示 SDK 优先 / Web 兜底），搜索后自动定位第一条并展示候选；
  - 地图支持点击选点、拖动红色标记、`+ / −` 缩放；选点后逆地理编码回显地址名；
  - 提供「📍 使用当前位置」快速定位（含权限申请与提示）；地图不可用时降级为搜索/当前位置选点；
  - 高德层新增 `reverseGeocodeDetail`（Web 入口）、`BusRepository.reverseGeocodeAddress` 与 `BusAddress` 模型。
- **追踪提醒分级策略**（[BusRepository.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/BusRepository.kt)、[BusModels.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/BusModels.kt)）：
  - 新增 `lastNotifiedRemaining` / `lastNotifyAtMillis` 会话字段；
  - 未发车不提醒；剩余 ≥2 站时每减少一站提醒一次；剩余 0~1 站每 60 秒提醒一次；已到站仅提醒一次；换车/新车首次提醒一次。
  - 已过站处理：指定车辆已超过目标站或全线车辆均已超过目标站时，结束追踪（active=false）、取消常驻通知、首页卡片红色提示「已过站点（XX），请重新追踪」并发送一次性高优先级通知。
- **未发车状态**（[ChelaileProvider.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/provider/ChelaileProvider.kt)、[BusLinePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusLinePage.kt)、[BusHomePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusHomePage.kt)）：
  - 线路详情根据 `depDesc`（等待发车/未发车）、当前北京时间早于首班时间、末班已过且无在途车，判定「未发车 / 已结束 / 运行中」；
  - 线路头部显示「未发车 · 预计 HH:mm 发车」；追踪状态显示「未发车 · 预计 HH:mm 发车 · 车牌」且不发到站提醒；首页追踪卡片按未发车/已过站显示橙/红色。
- **主页页面排序按钮真正紧凑**（[SettingsPages.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/SettingsPages.kt)）：
  - 新增 `CompactOrderAction`（clickable Text，3dp 左右内边距，无 48dp 最小宽度）；缩小序号列宽与行内边距，名称列显著加宽并单行省略。
- **输入提示协程取消修复**（[AmapRouteGateway.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/amap/AmapRouteGateway.kt)、[BusRoutePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusRoutePage.kt)、各轮询页）：
  - 捕获 `CancellationException` 时直接上抛，不再当成失败回落 Web / 记录错误日志。

### 仓库同步锚点（v0.3.093 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `d8d9a6f87a1435a2f067d720c8b6b69e095558e9`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~092 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.093.apk`，sha256 `86195BEA21C26CAF186F44B109334A394DEE5CA67C6AABDCF6210B021A8B2571`，166,848,226 字节 |
| aapt 验证 | `versionCode=3093` / `versionName=0.3.093` |
| 构建 | `BUILD SUCCESSFUL in 7m 45s`（`gradlew :app:assembleDebug`；先 `compileDebugKotlin` 通过） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.093；待真机验证地图选点、分级提醒、已过站、未发车及设置页按钮排布 |

---

## 2026-12-22 · 🔧 实时公交首轮真机反馈修复 + 高德算路来源日志 + 主页排序按钮紧凑化（v0.3.092）

**背景**：v0.3.091 真机测试反馈 5 个问题（截图见 `immich-20261222_102214`）；同时补充高德算路 SDK/Web 来源区分日志便于拉取日志分析。

### 修复内容

- [BusLinePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusLinePage.kt)：
  - 修复 `"下一班 $d.nextDepartureFromStart"` 字符串模板被 Kotlin 解析为 `$d.toString() + ".nextDepartureFromStart"` 导致线路头部直接打印整个 `BusLineDetail(...)` 对象的问题，改为 `${d.nextDepartureFromStart}`；全目录排查无同类写法。
- [BusComponents.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusComponents.kt) / [BusHomePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusHomePage.kt)：
  - `BusCard` 内容容器由 `Box` 改为 `Column`，修复追踪卡片多个子节点互相重叠（按钮覆盖 K72 线路名/文字挤在一起）；追踪卡片按钮行改为右对齐、紧凑内边距，标题与状态分行并限制行数省略，同时消除其他多子节点卡片的潜在重叠。
- [BusRoutePage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/ui/BusRoutePage.kt)：
  - 路线规划起点位置图标点击补齐权限检查与交互反馈：无权限时提示并拉起权限申请；有权限时提示“正在定位…”，成功提示“已选择当前位置：我的位置”，失败提示检查定位服务或手动输入地点。
- [SettingsPages.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/SettingsPages.kt)：
  - 设置→通用→主页页面排序每项按钮改为紧凑样式（`defaultMinSize(0.dp,32.dp)` + 4dp 内边距 + 12sp），缩小行左右内边距；页面名称、原名/已隐藏提示均单行 `Ellipsis`，避免按钮挤掉名称或换行撑高行距。
- [AmapRouteGateway.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/amap/AmapRouteGateway.kt) / [AmapSdkService.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/bus/amap/AmapSdkService.kt)：
  - 新增明确的算路来源日志（走 Timber→DiagLog，可在诊断日志上传/拉取中查看）：
    - `[实时公交] 高德算路来源=Android平台SDK，方案数=N`
    - `[实时公交] 高德算路完成：来源=Web服务Key，方案数=N`
    - `[实时公交] 高德算路来源=Web服务兜底（Android平台SDK调用失败：…）` / `（Android平台SDK不可用：…）`
    - 保留 SDK 内部 `高德 SDK 算路返回方案数=N（Android平台SDK）`。
- 高德真机验证结论：v0.3.091 截图已出现高德底图、道路、路线折线与起终点标记，说明 Android 平台 Key 与包名/调试签名 SHA-1 绑定生效；后续按上述日志区分算路来源。

### 仓库同步锚点（v0.3.092 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `cfb9d3a87ce11f979d61948f95fe7288b03b6810`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~091 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.092.apk`，sha256 `340781CCE3C50B51D41344DA637E26DBEAB019446F60B701F50CCC8427856E76`，166,799,074 字节 |
| aapt 验证 | `versionCode=3092` / `versionName=0.3.092` |
| 构建 | `BUILD SUCCESSFUL in 7m 34s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.092；待真机验证 5 项修复与高德算路来源日志 |

---

## 2026-12-22 · 🚌 工具页新增「实时公交」一步到位：车来了直连 + 高德 SDK/Web 一体化（v0.3.091）

**需求与调研**：
- 参考文章《国产实时公交 App：车来了数据 + 高德，国内直接能用》与上游 `5151561/Trackr`；核查发现文章基于旧版 v0.1.x，当前上游已移除内置车来了数据源，但旧版 v0.1.13 仍保留完整 `ChelaileCrypto/ChelaileApiClient/ChelaileTransitProvider` 可参考重写（MIT）。
- 2026-12-22 冒烟验证：车来了城市列表（493 个城市）与加密搜索接口当前可用；旧版兜底城市 ID 已失效，改为内置线上快照。
- 高德双 Key：Web 服务 Key `173183ffcef8212ba55b26c0222826fa` 实测可用；Android 平台 Key `c4bca683ad9d66efd74cc9b3ae2485eb`（Web 接口返回 `USERKEY_PLAT_NOMATCH` 属平台隔离正常；控制台绑定包名 `my.bridge.com` + 调试签名 SHA-1）。
- 定档文档：[实时公交工具集成设计.md](file:///f:/pythonWork/appClient/docs/research/实时公交工具集成设计.md)（v1.0）；评估报告：[实时公交工具集成评估报告.md](file:///f:/pythonWork/appClient/docs/research/实时公交工具集成评估报告.md)。

### 安卓端实现内容

- **数据层**（`app/src/main/java/my/bridge/com/bus/`）：
  - `BusModels.kt` / `BusGeo.kt` / `BusPrefs.kt`：领域模型、WGS84↔GCJ02、距离/ETA/投影、SharedPreferences 持久化（城市、收藏、历史、域名/参数覆盖、高德 Key 覆盖、追踪会话、一起等）。
  - `provider/ChelaileConfig/ChelaileCrypto/ChelaileClient`：车来了集中协议配置（域名/端点/默认参数/请求头/签名盐/AES 双密钥）；MD5 签名、AES/ECB/PKCS5 解密、`**YGKJ` 信封解析；OkHttp 直连、域名轮换重试、自定义域名与 `v/src/scene` 覆盖。
  - `provider/ChelaileProvider.kt` / `BusProvider.kt`：城市、搜索（拼音/汉字）、附近站、站点多站台、线路详情+在途车辆、时刻表解析；纯地铁过滤、多物理站台并发补全、同源经纬度就近兜底、缓存与并发上限。
  - `assets/bus/chelaile_cities.json`：线上抓取的 493 城市离线快照。
  - `BusRepository.kt`：仓库调度、2 秒短缓存、收藏（线路/站点/路线、分组/排序）、搜索历史、追踪会话轮询（前台 3 秒 / 后台 10 秒）、到站提醒判定、一键自检诊断。
- **高德层**（`bus/amap/`）：
  - `gradle/libs.versions.toml` + `app/build.gradle.kts` + `AndroidManifest.xml`：新增 `com.amap.api:3dmap-location-search:11.3.100_loc11.3.101_sea9.8.1`（16 KB 页对齐）、Android/Web Key 内置默认值与运行期覆盖、高德 meta-data 与定位 service、提醒 Receiver。
  - `BusAmapConfig/BusAmapManager`：双 Key 分离、隐私合规声明、Key 注入、ABI 检查与失败降级。
  - `AmapSdkService/AmapWebClient/AmapRouteGateway`：SDK 优先的输入提示与公交算路 + Web 服务兜底；逆地理、周边公交站；最快/少换乘/少走路标签。
- **界面层**（`bus/ui/`）：
  - `BusPage.kt`：底部 3 Tab（公交/路线/我的）+ 子页栈 + 统一返回键；`ToolsPage.kt` 新增「🚌 实时公交」入口；`MainScreen.kt` 挂载覆盖层并隐藏底部栏；`MainActivity.kt` 通知点击打开公交页并初始化仓库。
  - `BusHomePage.kt`：天气无关的城市定位/切换、搜索入口、追踪卡片、收藏（线路/站点/路线）、附近站 3 秒轮询。
  - `BusSearchPage.kt` / `BusCityPickerPage.kt`：搜索防抖、历史、城市拼音/汉字搜索。
  - `BusLinePage.kt`：横/纵双模式走向图、车队雷达（距候车站排序/ETA/速度/距离/追此车）、时刻表、换向、收藏、开始/结束追踪、定时提醒。
  - `BusStopPage.kt`：多物理站台切换、地铁换乘标签、途经线路实时到站、一起等（勾选/开始/已上车结束/定时提醒）、收藏。
  - `BusRoutePage.kt` / `BusRouteMap.kt`：高德输入提示、算路、方案卡片、分段详情、收藏路线、查看关联线路；`TextureMapView` 地图绘制折线/标记，地图不可用时降级 Canvas 矢量示意。
  - `BusMePage.kt` / `BusFavoritesEditPage.kt`：一键自检、自定义域名/参数、清理缓存/历史/收藏、高德双 Key 状态与包名/SHA-1/SHA-256 复制、收藏分组/排序/删除。
  - `BusReminder.kt`：常驻追踪通知、到站提醒通知、AlarmManager 定时提醒、`BusReminderReceiver`。
- 已确认不纳入：桌面小组件、长辈版、乘车码跳转、小米焦点通知（D2）。

### 仓库同步锚点（v0.3.091 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `29138afc40833916424bfcd12ca48487aa661263`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~090 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.091.apk`，sha256 `11A6100AD915FBE387BACC1DD36439390A06ADE97AFE022B449EC32E053C4F39`，166,799,074 字节（新增高德 SDK 原生库致体积较上版增加约 70 MB） |
| aapt 验证 | `versionCode=3091` / `versionName=0.3.091` |
| 构建 | `BUILD SUCCESSFUL in 12m 11s`（`gradlew :app:assembleDebug`；先 `compileDebugKotlin` 修复 5 处编译错误后通过） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.091；待真机验证实时公交各功能与高德真机 SDK 鉴权 |

---

## 2026-12-22 · 🙈 设置→通用·主页页面排序新增「隐藏/显示」切换：可隐藏主页顶部不显示的页面（v0.3.090）

**需求**：设置 → 通用 → 「主页页面排序」每项在「下移」后新增「隐藏」按钮，用户选中后该页面不再显示在主页顶部导航。

### 安卓端实现内容

- [TabOrderPrefs.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/TabOrderPrefs.kt)：
  - 新增 `loadHidden(context)` / `saveHidden(context, hidden)`，隐藏页面 id 集合以逗号分隔持久化至 `ui_prefs` 的 `home_tab_hidden`，读取时过滤非法 id、缺省/异常回空集合；
- [SettingsPages.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/SettingsPages.kt)：
  - `GeneralSettings` 新增 `homeTabHidden` 与 `onHomeTabHiddenChange` 参数；
  - 页面排序列表每项在「下移」按钮后新增「隐藏/显示」切换按钮：点击后切换该页面隐藏状态；已隐藏页面名称置灰并显示红色「已隐藏（主页不显示）」标注，按钮文字变为「显示」；
  - 至少保留一个可见页面：仅剩最后一个可见页面时其「隐藏」按钮禁用；卡片底部增加操作说明文字；
- [MainScreen.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/MainScreen.kt)：
  - 新增 `homeTabHidden` 状态并接入设置页回调与持久化；
  - 主页顶部 Tab 改为渲染过滤隐藏页面后的 `visibleTabOrder`，标题同步按可见列表解析；
  - 当前主页 Tab 索引通过 `safeHomeTab` 钳制到可见范围，并在可见页面数量变化时自动复位越界索引；极空页返回跳转、极空/相册/聚合监控沉浸判定同步改用可见列表。

### 仓库同步锚点（v0.3.090 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `e92bc2ab60313a917d22b6958787b58211860e11`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086~089 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.090.apk`，sha256 `51A8319DEF8000865251B4CD2C85397DB53E0455DD604F13E2C9588F70AD6156`，96,873,885 字节 |
| aapt 验证 | `versionCode=3090` / `versionName=0.3.090` |
| 构建 | `BUILD SUCCESSFUL in 6m 54s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.090；待真机验证主页页面隐藏/显示与排序联动 |

---

## 2026-12-21 · 📹 和家亲 T242MC 适配跟进 Python 客户端：对讲音频收敛 PCMA + 告警 1011/1014 自动重登（v0.3.089）

**参考端更新**（`O:\pythonWork\NVR\docs\和家亲\和家亲T242MC对讲适配与告警1014自愈实录-2026-12-21.md`）：
- 新接入智能摄像头-4（宇视 T242MC，类型 ID `2320507`，CM2P 云栈）暴露对讲“能听提示音但无人声”：模板 INVITE 音频 offer 首选 `opus/16000(122)`，T242MC 应答 `106 122`，客户端却固定推 PCMA；
- 旧 200OK 音频块判断用前 6 字节是否含字符 `8`，视频块 PT=`98` 也误命中，把音频推到视频端口；
- 修复：发起侧把音频 offer 收敛为仅 `8 106`（PCMA + telephone-event），200OK 改为按 PT 词元精确匹配 `"8"`；
- 告警 `getAlarmList` 遇 `code=1011/1014`（videoToken 登录态失效）自动重登并重试当前单日请求；区域 JWT 现签遇登录失效同样自动重登重签。

### 安卓端跟进内容

- [HejiaqinTalk.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinTalk.kt)：
  - `buildInvite` 读取模板后收敛音频媒体块：端口列表改为 `8 106`，删除 Opus(122) rtpmap/fmtp、G729(18)、reed-solomon-fec(127) 与多余 PCMU 编码树，仅保留 PCMA(8) + telephone-event(106)；
  - `findAudioMedia` 改为按空白分词后精确匹配词元 `"8"`，消除视频 PT=`98` 误命中；
  - 已用等价脚本校验变换后的模板：音频块为 `8 106`，`122`/`G729`/`reed-solomon` 均清除。
- [HejiaqinAdapter.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinAdapter.kt)：
  - 新增 `needsRelogin`（识别 `1011`/`1014`/`USER_NEED_RE_LOGIN`/`TOKEN_AUTH_ERROR`）与 `relogin`（内存密码兜底、互斥锁 + 5 秒节流、失败回滚旧会话快照）；
  - `fetchMessages` 逐日告警请求遇登录态失效自动重登并重试当前单日一次，失败日志补充日期与设备 SN；
  - `jwtFor` 区域 JWT 现签遇登录态失效自动重登重签一次。
- 设备类型库已内置 `2320507`（宇视 T242MC），T242MC 按非 GST 路由走 CM2P 云栈 8887 对讲与 komect 直播链路，无需新增型号兜底。

### 仓库同步锚点（v0.3.089 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `772b99d320c67c8726118969544cb0d4e8d4f34b`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086/087/088 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.089.apk`，sha256 `D89D48C3AADAC071F92A422316838CEDB900A30A0D2C11E5A99D7E6BC994A56E`，96,873,885 字节 |
| aapt 验证 | `versionCode=3089` / `versionName=0.3.089` |
| 构建 | `BUILD SUCCESSFUL in 7m 4s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，免鉴权下载入口返回新 APK 96,873,885 字节；待真机用智能摄像头-4（T242MC）验证对讲人声与告警自动重登 |

---

## 2026-12-21 · 📜 工具页新增「黄历」：参考黄历查查 0.7.0 原生重绘（v0.3.088）

**需求与调研结论**：
- 参考 `references/huangli-0.7.0.apk`（黄历查查 0.7.0，包名 `info.laohuangli.app`）：开发者明确回复暂未开源；APK 为 Capacitor WebView 壳，JS 内嵌 **6tail/lunar-javascript** 算法（`getDayYi` / `getDayChong` / `getTimeTianShen` / `getEightChar` 等）。
- 采用同源开源库 **6tail/lunar-java 1.7.9（MIT）**，经 `gh-proxy` 下载至 `references/lunar-java-master`，源码纳入 `app/src/main/java/com/nlf/calendar/`（31 个 Java 文件，许可证存 `assets/lunar_java_license.txt`）。
- 从参考 APK 本地资产提取 8 份数据到 `app/src/main/assets/huangli_*.json`（术语词典 439 条、签文 12 支、24 节气说明、12 时辰养生、15 项择日规则、内地/香港/台湾 2025-2027 节假日、4 篇梦境示例、32 条祝愿语，共约 350KB）。

### 安卓端实现内容

- 新增 `app/src/main/java/my/bridge/com/huangli/`（13 个 Kotlin 文件）：`HuangliTheme`（10 套宣纸色系 + 随节气配色）、`HuangliModels`、`HuangliData`（assets 解析缓存）、`HuangliEngine`（lunar-java 封装：单日/月历/择日/节气节日/公农历换算/生肖/五行穿衣/每日祝愿）、`HuangliPrefs`、`HuangliReminder`（AlarmManager 单次提醒 + 通知接收器）、`HuangliPoster`（Canvas 绘制 1080×1440 日签/签面/祈愿灯海报 + FileProvider 分享 + MediaStore 存相册）、`HuangliComponents`、`HuangliPage`（根页面 + 首页）、`HuangliCalendarPage`（万年历 + 择日）、`HuangliLifePages`（生活 + 每日小历/今日穿衣/节气节日/时辰养生）、`HuangliRitualPages`（祈愿抽签/日期工具/术语百科/梦境手记）、`HuangliMinePage`。
- 功能：首页今日黄历（渐变主视觉 + 季节粒子动效 / 宜忌 / 每日小历 / 天气与穿衣 / 五行穿衣 / 十二时辰 / 黄历详情含神煞方位八字 / 生肖参考 / 分享日签）；万年历 1901-2100（周一首日固定 6 行、休/班角标、年月选择、选中日摘要与收藏/安排/分享）；择日（15 项活动 × 未来 30/60/90 天匹配 + 近 15 天天气防雨）；生活 8 子页（每日小历、五行穿衣、节气与节日、祈愿与签语含摇签动效/3 种祈愿灯、公农历换算、439 条术语百科、时辰养生、梦境手记含 4 篇示例 + 离线关键词意象参考）；我的（安排+本地提醒、祈愿灯、收藏签文/日期、主题配色/地区/动效/大字/清空记录、关于）。
- 接线与配套：[ToolsPage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/ToolsPage.kt) 新增「📜 黄历」宫格；[MainScreen.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/ui/MainScreen.kt) 挂载黄历覆盖层并在打开时隐藏 APP 底部工具栏；[WeatherApi.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/query/WeatherApi.kt) 的 `DailyWeather` 增加 `precip` 字段供择日防雨提示；AndroidManifest 注册 `HuangliReminderReceiver`；`app/build.gradle.kts` 版本升至 v0.3.088。
- 设计文档：[黄历工具集成设计.md](file:///f:/pythonWork/appClient/docs/research/黄历工具集成设计.md)（已登记 `docs/INDEX.md`）。

### 仓库同步锚点（v0.3.088 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `a978c6aa43d86c1f6c938c5307f78d2e0c61fc95`（发布提交，GitHub API 通道；仅推送 main 不建 tag，沿用 v0.3.086/087 做法） |
| 更新通道产物（mbh） | `bridge-v0.3.088.apk`，sha256 `9DFCB1622630D90F9D62A1B9A313C489E23D2EB5E18A38E9EA9678ECDA7BA6E4`，96,873,885 字节 |
| aapt 验证 | `versionCode=3088` / `versionName=0.3.088` |
| 构建 | `BUILD SUCCESSFUL in 3m 6s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160，`/download` 页面已显示 0.3.088 / `bridge-v0.3.088.apk`；待真机验证黄历各分区与海报分享 |
| 边界说明 | 参考应用未开源；节假日数据覆盖 2025-2027；AI 解梦改为离线本地意象参考；提醒为本地单次 AlarmManager 提醒；历法/宜忌/择日/生肖/穿衣/梦境解读均仅供民俗文化参考 |

---

## 2026-12-21 · 🎙️ 和家亲对讲跟进 Python 客户端优化：动态虚拟号 OPP + 提示音延迟转绿 + 开启中可取消（v0.3.087）

**参考端更新**（`O:\pythonWork\NVR\docs\和家亲\和家亲对讲报错排查与启动提速实录-2026-12-21.md`）：
- 智能摄像头-3（SN `5402802000038271`，类型 ID `2320241`，型号 `ZXHN K746`，CM2P 云栈）首次暴露对讲旧实现写死旧设备 OPP（`1457243908464898048_ims_Talk`）的问题；
- 改为按设备查询对讲虚拟号接口 `aicall.komect.com/fy/phone/device/public/vnum`，入参用 AES/ECB/PKCS5Padding 加密 **andlink 完整 ID**（`cmcc-<type>-<SN>`），返回 `vNum + "_ims_Talk"`；适配器输出 `andlink_id` 并透传给对讲模块；
- INVITE 模板支持 `opp_number` 参数替换 `^\d+_ims_Talk$` 叶子并断言替换计数；
- 握手阶段改为增量读帧命中即返回、心跳等待 0.15 秒、BYE 等待 0.5 秒，新增握手耗时日志与 200OK 诊断日志；
- ACK 后新增 `TONE_DELAY = 1.5` 秒提示音等待（可被取消立即打断），等待结束才启动麦克风推流与界面转绿。

### 安卓端跟进内容

- [HejiaqinAdapter.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinAdapter.kt)：新增 `andlinkId(deviceId)`，返回并持久化 andlink 完整条目 ID；
- [HejiaqinTalk.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinTalk.kt)：
  - 新增 `encryptDeviceId` / `queryVirtualNum` / `urlEnc`，对讲开始时按 `andlinkId`（缺省回退纯 SN）查询设备级虚拟号，`oppNumber` 改为动态字段，ACK / BYE / INVITE 全部使用动态 OPP；
  - `buildInvite(callId, keys, opp)` 增加 `^\d+_ims_Talk$` 叶子替换并校验替换命中（未命中抛错）；
  - ACK 后新增 1.5 秒提示音等待（50ms 粒度检查停止位，可打断），等待结束才启动麦克风推流与 `onEvent(true)` 转绿；取消后照常发送 BYE 收尾；
  - 登录①/登录②/200OK 等待与收尾增加停止位判断；心跳后等待 150ms、BYE 等待 500ms；新增握手耗时日志（虚拟号+连接 / 登录① / 登录② / 200OK）与 200OK 失败诊断日志（OPP / frames / lens）；
- [AggLivePlayer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggLivePlayer.kt)：对讲「开启中」状态允许再次点击取消（此前忽略），取消后立即复位界面并通知协议侧中断、走 BYE 收尾。

### 仓库同步锚点（v0.3.087 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.087.apk`，sha256 `2698DF157BFE7B5E50CF8353040B55CFE825F39CDC37221F126638A7A1597025`，96,062,589 字节 |
| aapt 验证 | `versionCode=3087` / `versionName=0.3.087` |
| 构建 | `BUILD SUCCESSFUL in 4m 28s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160；待真机用智能摄像头-3 验证对讲握手约 1 秒级、提示音后转绿、开启中可取消 |

---

## 2026-12-21 · 🏠 和家亲跟进 Python 客户端更新：设备类型库 + 真实型号识别 + 设备信息/类型库弹窗（v0.3.086）

**参考端更新**（`O:\pythonWork\NVR\docs\和家亲\和家亲设备型号识别与设备信息弹窗实录-2026-12-21.md`）：
- 新增摄像头（智能摄像头-3，SN `5402802000038271`）暴露旧逻辑硬编码问题：固定 SN 判 GST、andlink id 第二段判类型、非 GST 全部回落 CM2P-S；
- 改为 andlink 显式 `type` 字段 + 官方设备类型库 `hardware.db`（3885 条）+ DCS `fullInfo` 真实型号覆盖，按型号动态判定 GST / CM2P 云栈；
- 新增 DCS `fullInfo` / `macCap` / `jwt_status` 与 nhe `token_status`；
- 和家亲「设备信息与凭证」改为 5 分组弹窗（基本信息 / 共享与绑定 / 设备信息 fullInfo / 能力集 macCap / 接入与凭证），新增右键「查看设备类型库」搜索弹窗。

### 安卓端跟进内容

- 新增 [HejiaqinTypeLibrary.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinTypeLibrary.kt)：内置 `assets/hejiaqin_hardware.db`（655,360 字节，3885 条），首次使用释放到私有目录只读查询并缓存，支持类型 ID → 型号候选查询；
- [HejiaqinAdapter.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinAdapter.kt)：
  - 删除固定 SN / 类型段硬编码，`rememberEntry` 按显式 `type` + 官方类型库 + `fullInfo` 真实型号判定，维护并持久化 models / stacks / devEntries / devNames；
  - 新增 `dcsGet`、`fetchFullInfo`、`fetchMacCap`、`jwtStatus`、`jwtExp`、`fmtTs`、`jsonValueText`，fullInfo/macCap 缓存成功 600 秒、失败 120 秒；
  - 新增 `deviceInfo(context, sn)` 输出 5 个分组（基本信息含自定义昵称 / 共享与绑定 / 设备信息 fullInfo / 能力集 macCap / 接入与凭证），凭证只展示状态与到期时间；
  - 直播、录像、对讲、告警、缩略图、事件录像、媒体提示全部改用动态 `isGstDeviceId`；
  - 新摄像头按真实型号/云栈自动接入（非 GST 走 komect 链路，每设备独立 JWT/DCS）。
- [GstCloud.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/GstCloud.kt)：新增 `registerGstSn` / `clearGstRegistry` 动态登记、`tokenStatus(context)`，nhe 缓存补充 uid / did / clientId / mobile。
- 新增 [HejiaqinDialogs.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/HejiaqinDialogs.kt)：分组滚动设备信息弹窗（复制全部按「【分组】+ 标签：值」格式）、设备类型库弹窗（默认筛选安防监控类分类 12 / 协议 5，搜索全库 3885 条，列表最多显示前 1500 条，复制全部命中）。
- [AggMonitorPage.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggMonitorPage.kt)：和家亲长按菜单新增「查看设备类型库」；「设备信息与凭证」改为后台查询后展示分组弹窗。
- [AggPrefs.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggPrefs.kt) / [AggPlatform.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggPlatform.kt) / [AggMonitorStore.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggMonitorStore.kt)：设备识别元数据持久化/恢复，`hasMediaHint` 改用动态 GST 判断。
- 说明：Python 弹窗位置大小记忆与标题固定高度属桌面 Qt 行为，安卓端使用系统弹窗（可滚动），无对应概念未移植。

### 仓库同步锚点（v0.3.086 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.086.apk`，sha256 `9273F341A1C15C7CC6DBA59B611196721943C215F018301E5EC7D5A645DD0502`，96,046,205 字节 |
| aapt 验证 | `versionCode=3086` / `versionName=0.3.086`；`assets/hejiaqin_hardware.db` 已打包进 APK |
| 构建 | `BUILD SUCCESSFUL in 4m 15s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160；待真机确认和家亲 3 台设备型号/云栈识别、设备信息分组弹窗与类型库搜索 |

---

## 2026-12-20 · 🏆 阶段性胜利锚点：直播录像 + 截图 + 读秒全平台对齐 Python 客户端（v0.3.085 真机验收）

**里程碑结论**：聚合监控「直播录像 + 截图 + 录像读秒」阶段收尾。六大平台（Wosee、大华云联、小翼管家、乔安智联、和家亲、千里眼）直播录像与截图均已打通，用户真机逐平台测试确认功能正常，客户端此阶段已对齐 Python 客户端并定档。

**六平台直播录像实现与验收**：

| 平台 | 录像实现路径 | 真机验收结论 |
|---|---|---|
| Wosee（爱国者） | `LiveFrameRecorder`（HEVC 帧级旁路 + 补 VPS/SPS/PPS）→ 独立 `GstTsMuxer` 写 TS → `Media3TsRemuxer` 无损转 MP4 | ✅ 已打通（v0.3.083 电脑可播，v0.3.084 修复手机卡 1 秒与点击卡顿） |
| 大华云联 | DHAV 解密出 HEVC → `LiveFrameRecorder` → TS → MP4 | ✅ 已打通（用户真机确认可正常播放） |
| 小翼管家 | HEVC AU 组装 → `LiveFrameRecorder` → TS → MP4 | ✅ 已打通（用户真机确认可正常播放） |
| 乔安智联 | 老款 TUTK H.264（双镜头只录选中通道 `selectedCh`）/ 新款 OVT H.264 → `LiveFrameRecorder` → TS → MP4 | ✅ 已打通（用户真机确认可正常播放） |
| 和家亲 | 新款 GST：`LiveFrameRecorder`；老款 CM2P-S：`GstStreamBuffer` 旁路写 TS → 同一重封装器 | ✅ 已打通（用户真机确认可正常播放） |
| 千里眼 | closeli 直播会话旁路写独立 TS / vnsp 另取 `urlType=6` WSS cflv 流写 TS → `LiveRecorder.finalizeFile` 统一转 MP4 | ✅ 已打通（用户真机确认可正常播放） |

**关键修复脉络（v0.3.077 → v0.3.085）**：

- **v0.3.077/078**：六平台截图/录像全量补齐；设置页支持自定义截图/录像目录；录像中锁定控制栏；`LiveFrameRecorder` 帧级旁路避免从半路切 TS 黑屏与播放卡顿。
- **v0.3.079**：新增 `Media3TsRemuxer`（Media3 `TsExtractor` 拆 H.264/H.265/AAC → `MediaFormatUtil` → `MediaMuxer`），替代无法识别 HEVC TS 的系统 `MediaExtractor`。
- **v0.3.080**：修复 `TsExtractor` 先 `endTracks()` 后 `format()` 导致未建轨的问题（延迟到音视频 Format 就绪再启动 `MediaMuxer`）；PMT 从首个关键帧起声明音频轨。
- **v0.3.081**：视频样本统一 4 字节起始码，修复 `MPEG4Writer::addLengthPrefixedSample_l` 原生崩溃。
- **v0.3.082**：CSD 拆分跳过起始码识别 NAL 类型。
- **v0.3.083**：HEVC 的 VPS+SPS+PPS（AVC 为 SPS+PPS）合并写入 `csd-0`，修复视频轨 `codec=none`、VLC 无画面。
- **v0.3.084**：剔除 Media3 `H265Reader` 提取 CSD 时带入的尾部多余 `0x00`（修复 hvcC 的 PPS 9 字节 vs 码流内 8 字节，手机硬件解码器卡在 1 秒）；`LiveFrameRecorder` 改为独立写盘线程 + 事件队列，消除点击录像时直播 `BUFFERING` 卡顿。
- **v0.3.085**：顶部栏新增红点 + `录像中 m:ss` 读秒（250ms 采样），对齐 Python 客户端。

**与 Python 客户端的对照结论**：画面未就绪禁止录像、等待关键帧起录并补参数集、录像中锁定控制栏、录像读秒显示、停止后自动收尾保存、六平台目录/文件命名与格式均已对齐。仅保留两项不影响功能的体验差异（列为后续可选优化）：Python 对不足 1 秒的超短录像自动删除并提示“录像时间太短，未保存”；Python 保存成功提示可点击打开录像，安卓当前保存成功 Toast 不可点击、极短录像仅删除空文件。

### 仓库同步锚点（直播录像 + 截图 + 读秒阶段定档）

| 项 | 值 |
|---|---|
| 锚点性质 | 阶段性胜利锚点：聚合监控「直播录像 + 截图 + 读秒」阶段全平台对齐 Python 客户端 |
| main 同步提交 | 本条锚点提交（GitHub API 通道，仅更新文档，不触发重新打包） |
| 对应版本 | v0.3.085（`versionCode=3085`，sha256 `12610567C54EF1F785927729A8D7CC88A876007168D90336A6E5A09CC4D2B901`，95,798,804 字节） |
| 更新通道产物（mbh） | `bridge-v0.3.085.apk`，已部署并重启服务，15160 端口监听正常 |
| aapt 验证 | `versionCode=3085` / `versionName=0.3.085` |
| 构建 | `BUILD SUCCESSFUL in 8m 49s`（`gradlew :app:assembleDebug`） |
| 真机验收 | 用户逐平台测试确认六平台录像功能正常；v0.3.085 读秒显示已对齐 Python 客户端 |
| 定档文档 | `docs/聚合监控功能进度表.md`（新增里程碑锚点与 v0.3.081~085 更新记录）；`docs/research/聚合监控集成设计.md`（v1.51） |

---

## 2026-12-20 · ⏱️ 直播录像读秒显示补齐（v0.3.085）

**需求对照**：Python 客户端点击录像后在顶部状态栏追加 `· 录像中 m:ss`（250ms 采样避免跳格），停止/退出时清除；安卓客户端此前只有录像图标变红和“开始录像”Toast，没有时长显示。

### 修复内容

- [AggLivePlayer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/AggLivePlayer.kt)：
  - 新增 `recordStartAt` / `recordElapsed` 状态，开始录像成功时记录 `SystemClock.elapsedRealtime()` 基准；
  - 新增 `LaunchedEffect(recording)` 每 250ms 刷新已录秒数，停止录像后清零；
  - 录像中顶部栏显示红点 + `录像中 m:ss`（替换平台角标），停止后恢复平台角标。

### 仓库同步锚点（v0.3.085 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `514c8d8e724a41900f5739c8e85dc3b77e82c89e` |
| 更新通道产物（mbh） | `bridge-v0.3.085.apk`，sha256 `12610567C54EF1F785927729A8D7CC88A876007168D90336A6E5A09CC4D2B901`，95,798,804 字节 |
| aapt 验证 | `versionCode=3085` / `versionName=0.3.085` |
| 构建 | `BUILD SUCCESSFUL in 8m 49s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160；用户确认六平台录像功能正常、读秒已对齐 Python 客户端 |

---

## 2026-12-20 · 📱 手机硬件解码卡 1 秒修复 + 录像写盘异步化（v0.3.084）

**现场排查结论**：v0.3.083 爱国者录像 MP4 用 ffmpeg 已能识别 `hevc (Main) hvc1 640x360 8fps 120 帧 + AAC 8kHz 单声道 92 帧`，电脑可播，但手机自带播放器黑屏卡在约 1 秒：
- 手机 logcat 显示高通硬件解码器 `hevcD_1135` 停在 `Q:31/Done 29 Pending(4)`，输出帧率 `0.000/s`（解码器卡死）；
- 解析 MP4 `hvcC` 发现 PPS 为 9 字节，比码流内实际 PPS（8 字节）多一个尾部 `0x00`：Media3 `H265Reader` 提取 CSD 时把下一个起始码的首个 `0x00` 带入了 NAL 尾部；
- 点击录像后日志出现 `聚合直播状态 BUFFERING`，约 5.3 秒后才恢复 `READY`：旧实现把旁路录像的文件打开/TS 复用/写盘都放在收流线程并持锁执行，与直播播放竞争。

### 对照实验

在手机同目录放置 4 个对照文件：ffmpeg 重封装、仅修正 `hvcC` 的 PPS 长度、转码 H.264、仅视频无音频。真机手动播放结果：测试 1/2/4 与原视频均可正常播放。选择改动最小的方案：**剔除 CSD 参数集尾部多余零字节**。

### 修复内容

- [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：
  - `normalizeNalAnnexB4` 在规范为 4 字节 Annex-B 前剔除 NAL 尾部多余 `0x00`（RBSP 以 `rbsp_trailing_bits` 的非零字节结尾），使 `hvcC` 的 PPS 与码流内一致（8 字节）；
- [LiveRecorder.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/LiveRecorder.kt)：
  - `LiveFrameRecorder` 改为「收流/编码线程只入队 + 独立写盘线程 `agg-record-writer` 顺序处理」的事件队列模型；
  - 文件打开、TS 复用、刷盘关闭全部移出收流线程，`onVideoFrame`/`onAudioAdts` 不再持锁做文件 IO，消除点击录像时直播卡顿与 BUFFERING；
  - 参数集缓存仍由收流线程更新，开始录像时快照传给写盘线程；`stop()` 等待写盘线程处理完队列并刷盘后再返回路径。

### 仓库同步锚点（v0.3.084 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | `7a9203b4227fb6a6b2ecce44b795834f60b033ee` |
| 更新通道产物（mbh） | `bridge-v0.3.084.apk`，sha256 `7F65B0188999C4138E75B8194E35FFDB42C76081635D4594FBB74E890EEE7354`，95,782,420 字节 |
| aapt 验证 | `versionCode=3084` / `versionName=0.3.084` |
| 构建 | `BUILD SUCCESSFUL in 8m 7s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启并监听 15160；待真机复测点击录像不卡顿、手机可正常播放新录像 |

---

## 2026-12-20 · 📹 录像 MP4 视频轨 codec=none 修复：CSD 合并写入 csd-0（v0.3.083）

**现场排查结论**：v0.3.082 不再崩溃，但录出的 MP4 手机不能播、VLC 只能播声音无画面；ffmpeg 检查：
- `Stream #0:0: Video: none, none, 90k tbr...`（视频轨 codec 无法识别）；
- 日志显示 `HEVC CSD 已拆分：VPS=29B SPS=46B PPS=13B`，但 MP4 无有效 hvcC。

根因（对照 AOSP `MPEG4Writer.cpp`）：
- `getCodecSpecificDataFromInputFormatIfPossible()` 从 `kKeyHVCC`（即 `csd-0`）读取数据；
- `makeHEVCCodecSpecificData()` 要求 `csd-0` 以 `00 00 00 01` 开头，并包含按顺序拼接的 VPS+SPS+PPS，内部 `parseHEVCCodecSpecificData` 才能构造 hvcC；
- 之前拆成 `csd-0/1/2` 后，`csd-0` 只有 VPS，缺少 SPS/PPS，导致视频轨 codec 识别为 none；AVC 同理需要 `csd-0` 为 SPS+PPS 拼接。

### 修复内容

- [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：
  - HEVC：VPS/SPS/PPS 统一规范为 4 字节 Annex-B 后按顺序合并写入 `csd-0`；
  - AVC：SPS/PPS 统一规范为 4 字节 Annex-B 后合并写入 `csd-0`；
  - 视频样本继续统一 4 字节起始码，避免 MPEG4Writer 长度计算崩溃。

### 仓库同步锚点（v0.3.083 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.083.apk`，sha256 `64BC7D3B3B32B0115B180C5BA0673AE5782FA626FCDCB574E0DBFE9ABEF9F98C`，95,782,420 字节 |
| aapt 验证 | `versionCode=3083` / `versionName=0.3.083` |
| 构建 | `BUILD SUCCESSFUL in 6m 22s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务重启；待真机复测 MP4 视频轨 codec=hvc1 且画面正常 |

---

## 2026-12-20 · 🛡️ 停止录像崩溃修复：视频样本 3 字节起始码统一为 4 字节 + CSD 类型识别修正（v0.3.082）

**现场排查结论**：v0.3.081 爱国者录制 17 秒正常，点击停止时崩溃。日志与 tombstone 显示：
- 崩溃位置：`libstagefright.so MPEG4Writer::addLengthPrefixedSample_l` → `writeOrPostError`，`FORTIFY: write: count 18446744073709551615 > SSIZE_MAX`（count=-1）；
- 同次日志：`HEVC CSD 参数集不完整：VPS=null SPS=null PPS=null`（CSD 拆分时从起始码首字节读 NAL 类型，误判为 0）；
- 分析 AOSP `MPEG4Writer.cpp`：`addMultipleLengthPrefixedSamples_l` 按 **4 字节起始码** 计算 NAL 长度（`nextNalStart - currentNalStart - 4`），而 TS 视频样本使用 3 字节起始码，导致长度计算异常触发原生崩溃。

### 修复内容

- [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：
  - 新增 `normalizeAnnexB4`：写入 MediaMuxer 前把视频样本中所有 3 字节起始码统一替换为 4 字节起始码；
  - 新增 `nalHeaderOffset` / `normalizeNalAnnexB4`：CSD 拆分时跳过起始码再读取 NAL 类型，VPS/SPS/PPS 分别以 4 字节 Annex-B 写入 `csd-0/1/2`；同时兼容 4 字节长度前缀 CSD。

### 仓库同步锚点（v0.3.082 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.082.apk`，sha256 `49D0F585CBC75644928A7285A28A8A2FA32C76E0793B9B6C6D64A4DF40DB78AD`，95,782,424 字节 |
| aapt 验证 | `versionCode=3082` / `versionName=0.3.082` |
| 构建 | `BUILD SUCCESSFUL in 7m 12s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务重启；待真机复测停止录像不再崩溃且 MP4 画面正常 |

---

## 2026-12-20 · 🎞️ 录像 MP4 视频帧丢失修复：Media3 sampleMetadata offset 语义 + HEVC CSD 拆分（v0.3.081）

**现场排查结论**：v0.3.080 爱国者 17 秒录像 MP4 只有声音没有画面；拉取日志与文件分析：
- 日志显示 `Media3重封装 统计：视频=4（关键帧=4） 音频=134`，即 196 帧视频只写入了 4 个关键帧；
- ffmpeg 检查 MP4 视频轨为 `Video: none, none`（codec 无法识别）。

根因：
1. Media3 `TrackOutput.sampleMetadata(timeUs, flags, size, offset)` 的 `offset` 是**尾部属于后续样本的字节数**，样本位于已写入数据末尾往前 `offset` 处；旧实现从头部按 `offset` 切片并在 `offset=0` 时清空整个缓冲，而 `H265Reader` 会先把整段 PES `sampleData` 写入再逐个 `sampleMetadata`，导致后续视频帧数据被丢弃，只剩关键帧。
2. Media3 对 HEVC 把 VPS/SPS/PPS 合并在一个 `csd-0`（87B）里，系统 `MediaMuxer` 需要 `csd-0/1/2` 分别放 VPS/SPS/PPS，导致视频轨 codec 为 none。

### 修复内容

- [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：
  - 按 Media3 语义重写样本切片：`sampleEnd = pendingSize - offset`、`sampleStart = sampleEnd - size`，写入后仅保留尾部 `offset` 字节给后续样本；
  - 新增 `fixVideoCsd` / `splitInitializationNals`：HEVC 拆分 VPS/SPS/PPS 分别写入 `csd-0/1/2`，AVC 整理 SPS/PPS 写入 `csd-0/1`。

### 仓库同步锚点（v0.3.081 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.081.apk`，sha256 `F1A16A1EEE79761507CCE01C79037E30F7F126D9B03A1BF0ED2586EAC35BC7A5`，95,782,420 字节 |
| aapt 验证 | `versionCode=3081` / `versionName=0.3.081` |
| 构建 | `BUILD SUCCESSFUL in 6m 12s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务重启；待真机复测爱国者及其他平台录像 MP4 画面正常 |

---

## 2026-12-20 · 🔧 录像重封装启动时机修复：Media3 先 endTracks 后 format 导致未建轨回退 TS（v0.3.080）

**现场排查结论**：v0.3.079 录制后五个平台仍全部回退为 `.ts`。拉取应用日志 `聚合监控[Media3重封装]` 发现顺序为：
`未发现可用音视频轨` → 之后才出现 `轨道[256] ... video/hevc`。即 Media3 `TsExtractor` 先回调 `endTracks()`，再回调各轨 `format()`；旧逻辑在 `endTracks()` 里创建并启动 `MediaMuxer`，此时所有轨道 Format 仍为 null，导致未添加任何轨道、重封装失败回退 TS。

### 修复内容

- [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：`endTracks()` 不再直接建轨；新增 `ensureStarted(force)`，等所有已知音视频轨 `format()` 就绪后再创建并启动 `MediaMuxer`（启动后不可再 `addTrack`），样本先缓存、起轨后补写；收尾时强制起轨兜底。
- [LiveRecorder.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/LiveRecorder.kt)：录像复用器从首个关键帧起就声明音频轨（PMT 含 AAC 音频轨），避免首帧 PMT 无音频导致重封装只认到视频轨；录像音频起始时间戳钳制为不早于视频首个关键帧。

### 仓库同步锚点（v0.3.080 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.080.apk`，sha256 `E27A0DB8D31621EF26116BBB7CE38BBFACCF52AAF41B97E8BC760397475AF433`，95,782,420 字节 |
| aapt 验证 | `versionCode=3080` / `versionName=0.3.080` |
| 构建 | `BUILD SUCCESSFUL in 12m 35s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务重启；待真机复测五平台录像输出 MP4 并可正常播放 |

---

## 2026-12-20 · 🛠️ 录像 MP4 重封装根因修复：改用 Media3 TsExtractor 支持 HEVC 视频轨（v0.3.079）

**现场排查结论**（通过无线 ADB 拉取一加9 Pro 实际录像并用 ffmpeg 分析）：
- 大华 / 爱国者 / 小翼 三个 HEVC 平台录出的 `.mp4` 均**只有 AAC 音频轨、没有视频轨**（大华其中一条时长 0）；
- 乔安 H.264 录像有音视频轨，但时间基/同步标记异常，手机播放器只出首帧、VLC 容错可播；
- 根因：一加9 Pro 系统 `MediaExtractor` 无法识别本应用 MPEG-TS 中的 HEVC 视频轨，旧重封装只写出音频轨仍被当作成功。

### 修复内容

- 新增 [Media3TsRemuxer.kt](file:///f:/pythonWork/appClient/app/src/main/java/my/bridge/com/aggmonitor/Media3TsRemuxer.kt)：使用工程已有的 Media3 `TsExtractor`（与 ExoPlayer 直播播放同一套 TS/H.265 解析器）拆出 H.264/H.265 视频与 AAC 音频，经 `MediaFormatUtil` 转为系统 `MediaFormat` 后交给 `MediaMuxer` 写 MP4。
- 关键帧与时间戳：首个视频样本强制标记 `BUFFER_FLAG_KEY_FRAME`，所有样本时间戳统一归零并强制单调，解决乔安手机只显示首帧。
- 强制校验视频轨：未识别到视频轨或视频样本数为 0 时判定失败，不再产出纯音频 MP4，保留原始 TS 并打印原因。
- 诊断日志：`聚合监控[直播录像]` 与 `聚合监控[Media3重封装]` 记录参数集缓存大小、轨道 mime/分辨率/CSD、样本数、关键帧数、首尾 PTS、时间戳修正次数等。

### 仓库同步锚点（v0.3.079 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.079.apk`，sha256 `5B069059C68A6E053063D73D6697708DB8BF38D0D5AA896882FB54EA5933F95B`，95,782,420 字节 |
| aapt 验证 | `versionCode=3079` / `versionName=0.3.079` |
| 构建 | `BUILD SUCCESSFUL in 11m 14s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务重启后免鉴权下载接口返回 `bridge-v0.3.079.apk`（206）；待真机复测大华/爱国者/小翼/乔安录像可正常播放 |

---

## 2026-12-20 · 🎬 直播录像体验优化：帧级旁路录像防黑屏/防卡顿 + 录像中锁定控制栏 + 截图/录像目录可选（v0.3.078）

**问题与根因**：大华平台录像时播放经常卡顿，且录出的录像黑屏。排查根因：
1. 五平台（Wosee/大华/小翼/乔安/和家亲 GST）此前把直播 TS 字节在 `GstStreamBuffer` 内直接落盘，从直播中途切出的 TS 缺少开头 VPS/SPS/PPS 参数集且未必从关键帧起录，导致录像黑屏；
2. 在直播缓冲锁内同步写磁盘，阻塞 TS 复用器与 ExoPlayer 拉流线程，导致播放卡顿。

### 优化内容

- **帧级旁路录像器 `LiveFrameRecorder`（`LiveRecorder.kt`）**：
  - 会话启动起持续缓存 H.265 的 VPS/SPS/PPS 或 H.264 的 SPS/PPS（仅复制参数集 NAL，不复制每帧全部载荷）；
  - 开始录像时新建独立 `GstTsMuxer`，等下一个关键帧起写，并把缓存参数集补到首个关键帧前，录像文件自带 PAT/PMT 与完整解码配置；
  - 录像文件输出使用 256KB `BufferedOutputStream`，完全脱离直播缓冲锁，不再与播放竞争。
- **五平台接入**：Wosee/大华/小翼/乔安/和家亲 GST 会话全部改走帧级旁路；`GstAudioEncoder` 新增 `onAdts` 旁路回调转发录像音频；乔安 TUTK 老款与 OVT 新款（`I420H264Encoder.onFrame`）均接入；千里眼 closeli/vnsp 录像输出改缓冲流；和家亲老款 CM2P-S 本地中转录像缓冲改 256KB 缓冲写盘。
- **录像中锁定控制栏（`AggLivePlayer.kt`）**：与对讲模式一致——禁止 4 秒自动隐藏、点屏不隐藏、底部「隐藏」按钮置灰，开始录像强制显示控制栏，结束恢复。
- **截图/录像存放目录可选**：新增 `MediaStorage.kt`（SAF `OpenDocumentTree` 目录选择与权限持久化）；`AggSettingsPage.kt` 新增「截图与录像存放目录」卡片（选择目录/恢复默认）；截图直接写入所选目录，录像收尾转封装后拷贝到所选目录并删除临时文件；`AggPrefs.kt` 新增 `shot_dir_uri` / `record_dir_uri`；`AggAdapter.stopRecord` 增加 `context` 参数用于发布到所选目录。

### 仓库同步锚点（v0.3.078 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.078.apk`，sha256 `26B472232436AB155631F2C401D1B8D9419EEDA32E2E04E3756D1866EBE36046`，95,766,036 字节 |
| aapt 验证 | `versionCode=3078` / `versionName=0.3.078` |
| 构建 | `BUILD SUCCESSFUL in 11m 13s`（`gradlew :app:assembleDebug`） |
| 验证 | mbh 上传 sha256 一致，服务已重启，免鉴权下载接口返回 `bridge-v0.3.078.apk`（206）；待真机复验大华录像无黑屏/播放不卡顿、录像中控制栏锁定、设置页目录选择与落盘 |

---

## 2026-12-20 · 📺 千里眼跟进参考端最新更新（closeli 协议栈 E437 + SD 卡回放双栈）+ 六平台直播录像/截图全量对齐（v0.3.077）

**节点意义**：对照参考项目 `O:\pythonWork\NVR` 最新千里眼更新，补齐安卓端缺失能力；同时把六平台直播录像/截图与 Python 客户端全部对齐（满足「只能比 Python 客户端更完美，不能比它缺少」）。千里眼新增 closeli 协议栈（IPC-CMCC-E437）、SD 卡回放（vnsp C4651 + closeli E437 双栈）、在线状态同步、直播录像与截图；其余五平台补齐直播录像，截图已为通用顶栏能力。

### 新增与修改

- **closeli 协议栈（`QlyCloseli.kt` / `QlyCloseliLive.kt`）**：
  - `QlyClient.deviceList` 解析 `playParams.token/productKey/videoPlatform` 并写回凭据 `device_product_keys`；对 `onlineStatus` 缓存离线的设备调 `/hoa-api-proxy/v3/qly/fdms/device/online/status/sync` 后重取列表，修复 E437 实际在线却显示离线。
  - open api 签名（`md5(secret + 按键名排序 k=v 串联)`）、`/h5player/api/open/config` 混淆串解码（JS unescape→对半轮转→反转→逐字符差分）、`deviceDetail` / `getRelayIp`、直播与回放 WS 目标、自定义 FLV 解复用、`[100]` 时间轴查询、H.265 Annex B 关键帧判定。
  - closeli 直播：`wss://<host>/h5player/live` 首条文本查询串 → FLV tag99 H.265 / tag98 G.711a → `GstTsMuxer`+`GstAudioEncoder` 本地 TS → ExoPlayer；断线按 1/2/4/8/15/30 秒退避重连；封面刷新复用同一直播链路。
  - closeli 对讲：复用直播 WS，上行 `类型1 + 8kHz PCM16LE`（300ms/4800B），结束发 `类型2`；`TalkMic` 新增 PCM16 输出格式。
  - closeli 设备隐藏「获取 RTSP 地址」菜单；设备信息弹窗展示协议栈。
- **SD 卡回放（`QlyClient.kt` / `QlyPlayback.kt` / `QlyPlaybackPage.kt`）**：
  - vnsp：`record/list`（`hasMore` 翻页 + 重叠/相邻合并）与 `record/address/time` → WSS `login/playBackStart` → cflv 解复用（tag9 视频带 dataType 关键帧标记 / tag8 音频）。
  - closeli：WS `[100]` 时间轴查询 + `isSDCardPlayback=true` 回放 WS，tag88 六字节绝对毫秒时间戳作为播放位置。
  - 回放页：日期切换（不超今天）、24 小时 Canvas 时间轴（录像分段/点击拖动跳转/当前位置线）、片段列表、播放/暂停按当前位置重建会话、播完间隔 ≤60 秒自动连播、右上角回放时刻时钟、竖屏/横屏布局。
  - `AggMonitorPage` 设备长按菜单新增「SD 卡回放」，进入前停掉同设备直播/对讲/封面会话。
- **直播录像与截图（六平台对齐）**：
  - `AggAdapter` 新增 `supportsRecord/startRecord/stopRecord` 默认实现；`AggLivePlayer` 顶栏新增截图（TextureView 位图保存 JPEG）与录像按钮（录像中红色停止图标），退出直播自动结束录像并保存提示。
  - 千里眼：closeli 在直播会话内旁路写独立 TS 复用器；vnsp 另取 `live/url urlType=6` WSS cflv 流经 `QlyVnspRecorder` 写 TS。
  - Wosee/大华/小翼/乔安/和家亲 GST：`GstStreamBuffer` 新增录像旁路，把送往本地 TS HTTP 服务的字节同步落盘；五平台会话/管理器新增 `startRecord/stopRecord`。
  - 和家亲老款 CM2P-S：新增 `HejiaqinOldLiveRelay.kt` 本地中转（上游直播券 HTTP 流→本地 TS 服务，录像复用同一缓冲，不另开上游连接）。
  - 新增 `LiveRecorder.kt` 统一路径生成（`Movies/聚合监控/录像`）、FLV 头检测（保留 `.flv`）与 TS→MP4 无损重封装（失败保留 TS）。
  - 适配器 Wosee/Dahua/Xiaoyi/Qiaoan/Hejiaqin/Qly 全部实现录像接口，`AggLivePlayer` 录像按钮自动对六平台显示。

### 仓库同步锚点（v0.3.077 发布）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条发布提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.077.apk`，sha256 `AEBACE7A06483B0975046E96D2E407CCAB88C485ED4F9B4D7896B090381461D8`，95,749,652 字节 |
| aapt 验证 | `versionCode=3077` / `versionName=0.3.077` |
| 构建 | `BUILD SUCCESSFUL in 11m 23s`（`gradlew :app:assembleDebug`，仅既有 warning） |
| 验证 | mbh 上传 sha256 一致，服务重启后 RUNNING，免鉴权下载接口返回 `bridge-v0.3.077.apk`（206，content-range 0-0/95749652）；待真机复验 E437 在线/直播/封面/对讲、双栈 SD 回放、六平台录像/截图 |

---

## 2026-12-19 · 🏆 里程碑锚点：云台控制大类定档（Wosee/乔安/小翼真机验收通过；和家亲/千里眼全平台入口置灰）（v0.3.076 真机验收）

**节点意义**：聚合监控继「音视频直播」「云对讲」之后第三个大类功能——**云台控制**正式定档。Wosee（爱国者）、乔安智联（TUTK 球机推特与 OVT 室内39）、小翼管家（客厅）三平台真机旋转云台正常并通过用户人眼验收；和家亲、千里眼下全部设备入口置灰，大华云联、乔安枪机单看同样置灰并 Toast 说明原因。产品定案：显示样式先在 HTML 原型确认后 1:1 落地；底部第 6 键「云台」+ 可自由拖动浮层面板（浅色圆盘 + 四向箭头），按住转动/松手即停，标题栏拖动并按「平台+设备+横竖屏」记忆位置；面板打开锁定控制栏、与对讲互斥（对讲优先）、返回键先收面板。

**真机验收记录（用户安装 v0.3.076 实测）**
- 用户结论：爱国者、乔安、小翼管家三平台都能正常旋转云台；和家亲/千里眼入口置灰符合预期。
- 服务端日志复核（0.3.076 共 1485 条，20:39~20:44:32）：

| 平台 | 日志证据 | 结论 |
|---|---|---|
| Wosee 爱国者 | 20:41:02~20:42:38 多次 4096 命令（`h=±5 v=0`，结果=true，含 500ms 心跳），20:41:36/49、20:42:38 继续操作正常 | ✅ 旋转正常 |
| 乔安 OVT 室内39 | 20:44:01.518 左转 → 20:44:01.547 `control=6 ret=0` → 20:44:01.616 `control=0 ret=0`；画面正常输出至 104 帧 | ✅ 旋转正常 |
| 小翼管家 客厅 | 20:43:26~20:43:47 三次 3428 帧（seq=210001~210006，右/左/下 control=4/3/2 + 全零停止）全部发送成功 | ✅ 旋转正常 |
| 千里眼 C4651 | 20:44:14 点击云台提示「千里眼平台下全部设备无云台（当前机型不支持）」 | ✅ 入口置灰 |
| 和家亲 | 平台下全部设备入口置灰（Toast 说明） | ✅ 符合预期 |

**偶发事件归因（已排查定案，无代码缺陷、无需改动）**
- **爱国者 20:40:39 超时**：`Wosee登录后 30 秒仍未收到视频`。发生在任何云台命令之前（首条云台命令 20:41:02.592），20:40:47 重试 3 秒恢复；依据参考端文档属 Wosee 设备单客户端占用/虚弱态下的偶发无响应，与云台无关，无害。
- **爱国者 20:41:20 设备发送 CLOSE**：距最后云台命令 1.3 秒，播放器 ENDED 提示「连接已断开，请重试」，20:41:26 重连成功并稳定约 100 秒，期间 20:41:36/49、20:42:38 又操作云台无异常。参考端 Wosee 云台定案：唯一硬性致死诱因是 800×4096，Android 全程只发 32770/768/511/4096、**从不发 800**，4096 载荷/470ms 节流/500ms 心跳与参考端一致；判定为设备固件偶发云台脆弱性（叠加前一次无响应后的易感态），非实现缺陷，影响仅一次短暂断开、重连即恢复。
- **乔安“断线”复核**：该会话全程无 `ENDED`/ExoPlayer 错误记录；唯一扰动是 20:44:00.348 OVT 分辨率 640×360 → 1920×1080 重建编码器（约 0.2 秒），发生在按云台（20:44:01.518）之前，属 SDK 首帧后切主码流正常过程，可能引起瞬时缓冲，非断线、无害。
- 综合：无崩溃、无泄漏、无持续异常，所有偶发均可自动或手动重试恢复，云台大类验收通过。

### 关键经验沉淀（云台大类）

- **复杂交互先确认原型再改代码**：云台浮层样式、拖动、记忆、置灰策略先在 `聚合监控云台控制交互演示.html` 经用户两轮确认，Android 端 1:1 落地，省去反复返工。
- **各平台云台协议逐字段对齐参考端**：Wosee `4096` 五字段小端 `[h,v,0,0,0]`（±5、无停止命令、470ms 节流）；乔安 `0x11001 [control,1,0,0]`（0停/1下/2上/3右/6左，TUTK 发球机 ch0、OVT 走 SDK）；小翼 `3428` AES-128-CBC 加密帧走 TURN 通道（0停/1上/2下/3左/4右）；方向码、停止语义与心跳节拍（500/300/500ms）平台各不相同。
- **把设备固件脆弱性当运行环境约束**：Wosee 已知 800×4096 硬性冲突与偶发 PTZ CLOSE；客户端靠“永不发 800 + 与参考端一致的按住节拍 + 干净关闭会话 + 可重试”规避，勿把设备偶发误判为协议实现错误。
- **浮层位置按摄像头归一化持久化**：存 `x/(可用宽)`、`y/(可用高)` 并按横竖屏分开，旋转/重启/换设备均不越界；拖动只绑定标题栏，避免与圆盘按压手势冲突。
- **日志要能自证归因**：云台开始/停止记录方向、平台命令与结果，拖动结束记录记忆位置；事后可直接用时间线区分设备/网络偶发与客户端代码缺陷。

### 仓库同步锚点（云台控制大类定档 · 仅文档推送，不重新打包）

| 项 | 值 |
|---|---|
| 验收版本 | v0.3.076（`bridge-v0.3.076.apk`，95,618,580 字节，sha256 `69C1667F464D9F9093BB4937C9D652250D92CA623A46DB187BBA037A0172F684`） |
| 真机验收 | 用户人眼观察：Wosee/乔安/小翼云台旋转正常，和家亲/千里眼入口置灰符合预期 |
| 日志复核 | 0.3.076 共 1485 条（20:39~20:44:32）：Wosee/乔安/小翼命令与结果正常；爱国者超时（云台前）、爱国者设备 CLOSE、乔安 640→1920 切流均已归因为偶发/正常行为，无代码缺陷 |
| main 同步提交 | 本条锚点提交（GitHub API 通道，仅文档，不重新打包） |

---

## 2026-12-19 · 🕹️ 云台控制首版落地：Wosee/乔安/小翼四向圆盘 + 自由拖动记忆 + 入口置灰（v0.3.076）

**定案依据**：按已确认的云台交互原型 [聚合监控云台控制交互演示.html](../assets/design/聚合监控/聚合监控云台控制交互演示.html) 实现：底部新增第 6 键「云台」，浮层面板（浅色圆形云盘 + 四向蓝色箭头 + 状态区），按住方向键转动、松手即停；标题栏可自由拖动并按「平台 + 设备 + 横竖屏」记忆位置；面板打开时锁定控制栏、与对讲互斥（对讲优先）；和家亲、千里眼下全部设备云台入口置灰。

### 新增与修改
- **云台协议接入（`AggAdapter.supportsPtz/sendPtz`）**：
  - **Wosee**（`WoseeLive.kt`）：DRW ch0 IOCTRL 4096 短命令，载荷 5×int32 小端 `[h,v,0,0,0]`（±5，+h 右 / +v 上）；内置 470ms 节流（对齐参考端），界面按住 500ms 心跳，松手停发后设备自动停转（无停止命令）；会话未就绪返回 false。
  - **乔安智联**（`QiaoanLive.kt`）：0x11001 控制指令，payload `[control,1,0,0]`（0 停 / 1 下 / 2 上 / 3 右 / 6 左）；TUTK 恒发球机 ch0（`tutkSendIoctrl`），OVT 走 `ovtSendUserData(0x11001)`；界面按住 300ms 心跳，松手发 control=0 显式停止；TUTK 枪机单看 `#1` 无云台置灰。
  - **小翼管家**（`XiaoyiLive.kt`）：3428 加密 JSON 帧（0x3428 帧头 + AES-128-CBC mkey/miv，PKCS7）经 TURN/直连通道发送；方向码 0 停（Speed/Step 全零）/ 1 上 / 2 下 / 3 左 / 4 右（Speed=7/Step=360）；界面按住 500ms 心跳，松手发全零停止帧；仅 ICE 连通且密钥就绪后允许发送。
  - **置灰平台**：和家亲、千里眼下全部设备入口置灰；大华云联（参考端挂起等设备）与乔安枪机单看同样置灰；点击 Toast 说明具体原因，不发起任何命令。
- **播放器 UI（`AggLivePlayer.kt`）**：
  - 底部工具栏扩展为六键等分（复位/隐藏/横屏/静音/云台/对讲），云台按钮面板打开时蓝色高亮，不支持平台置灰但保留点击说明。
  - 新增 `AggPtzPanel` / `PtzDirButton`：深色磨砂浮层卡片、浅色径向渐变圆盘 + 四向箭头、按住方向高亮放大、右侧状态区（待机/向上转动…/已停止）+ 平台停止语义与心跳提示。
  - 浮层位置：竖屏默认控制栏上方居中、横屏默认右侧；按住标题栏（⠿）拖动并限制在播放器边界内；松手以归一化坐标持久化到 `AggPrefs.ptzPanelPos/savePtzPanelPos`（键 `ptz_panel_pos_<平台>_<设备ID>_<portrait|landscape>`），收起重开/切换设备/横竖屏各自恢复。
  - 锁定与互斥：云台面板打开时控制栏保持显示、点屏不隐藏、「隐藏」按钮置灰；点击「对讲」自动收起云台（对讲优先），对讲中不可开云台；返回键先收起云台面板；直播断开/出错自动收起并停止转动。
  - 命令发送走单线程执行器串行执行（保证方向心跳与停止命令顺序），带中文诊断日志（开始/停止方向、平台命令与结果、拖动记忆位置）。
- **持久化（`AggPrefs.kt`）**：新增 `ptzPanelPos` / `savePtzPanelPos`（约 35 行）。

### 仓库同步锚点（v0.3.076 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.076.apk`，sha256 `69C1667F464D9F9093BB4937C9D652250D92CA623A46DB187BBA037A0172F684`，95,618,580 字节 |
| aapt 验证 | `versionCode=3076` / `versionName=0.3.076` |
| 构建 | `BUILD SUCCESSFUL in 8m 43s`（compileDebugKotlin 先行通过；assembleDebug 通过） |
| 验证 | mbh 服务重启后 RUNNING，`/d` 返回 206；待真机复验 Wosee/乔安球机/小翼云台转动、拖动记忆、置灰提示与锁定/互斥 |

---

## 2026-12-19 · 🏆 里程碑锚点：云对讲大类定档（Wosee/乔安/和家亲/千里眼 四平台真机验收通过）（v0.3.075 真机验收）

**节点意义**：聚合监控继「音视频直播」之后第二个大类功能——**云对讲**正式定档收尾。四个免费可用平台全部打通并通过真机人眼验收：**Wosee、乔安智联（TUTK 老款 / OVT 新款）、和家亲（GST-G360-CM / CM2P-S）、千里眼**；大华云联、小翼管家按参考端现状保持入口置灰并提示原因（不引导付费、不占位）。

**产品定案（简单纯粹）**：对讲只做一件事——手机麦克风采集 → WebRTC APM 降噪/AGC → 发送给摄像头播放。不做本地监听、不自动暂停摄像头下行声、不做回灌处理；底部「静音」仅控制本机播放。对讲中锁定控制栏（禁止自动/点屏隐藏，「隐藏」按钮置灰），结束恢复。

### 验收证据

| 平台 | 上行形态 | 真机验收结论 |
|---|---|---|
| Wosee | 复用直播 UDP 会话：32818 → 818[5][0] 启流，ch5 44ms/352B A-law，849×3 收尾；降噪用 `VOICE_COMMUNICATION` + 无 AEC 的 APM 链 | ✅ 摄像头出声清晰，人眼/人耳确认通过 |
| 乔安智联 | 老款 TUTK：848 + 20ms/160B A-law `avSendAudioData`；新款 OVT：真实 `WebRtcAudioRecord` 采集 + `getSampleRate`、848 + `EnableMicrophone` + 8s 保活 | ✅ 崩溃修复、对讲建立与出声正常 |
| 和家亲 | GST-G360-CM：独立 relay cid + BeginAudioTalk 40ms/320B，结束包发出后保持连接 3 秒播完提示音；CM2P-S：8887 CMCC 全链 INVITE + RTP PT=8 20ms/160B + BYE | ✅ GST 结束不再断直播、提示音完整；CM2P-S 正常 |
| 千里眼 | vnsp WSS 长链 + mini-FLV 包裹 G.711A（首帧 157+640 / 后续 16+640，80ms/640B）；v0.3.075 放宽 talkStart 回执兼容并补服务端文本帧日志 | ✅ 0.3.075 日志两次对讲：login / playLiveStart / talkStart / talkStop 回执均 `000000`，麦克风打开→上行→收尾正常，无崩溃 |

**0.3.075 真机日志复核**：19:47:51、19:49:40 两次千里眼 C4651-V10s 对讲，`talkStart` 回执均在发出后约 0.03~0.06s 返回成功并打印“回执成功（000000）”，麦克风 `VOICE_COMMUNICATION` 打开、80ms/640B 上行、用户点击结束后 `talkStop` 回执 `000000`。Wosee 日志已切换为 `[Wosee]`，设备列表 1 台（爱国者）正常，卡片长按日志 `Wosee 爱国者`。仅有小翼管家告警接口 HTTP 500（参考端已知问题，非对讲范围）与 19:41 服务端重启窗口 502，不影响本大类验收。

### 关键经验沉淀

- **对讲语义越简单越稳定**：只做“手机上麦→降噪→摄像头播放”，不做本地监听/自动静音/回灌处理；把复杂留在协议层，UI 与状态机（开启中/对讲中/结束）才可预测。
- **语音会话连接必须按用途隔离**：GST 对讲复用直播 `localCid` 会被中继连带踢掉直播；对讲使用独立 cid，并在结束包后延迟 3 秒再关连接，才能让设备播完提示音。
- **平台回执按参考端语义兼容，不把“没收到回执”等同于“被拒绝”**：千里眼 talkStart 超时曾误报失败；正确做法是明确 `resultCode != 000000` 才判拒绝，超时记录完整文本帧日志并按参考端策略继续。
- **音频封帧参数必须逐字节对齐参考实现**：mini-FLV 头/元数据/时间戳、CMCC INVITE 模板、各平台 A-law 帧长与节拍（80ms/640B、44ms/352B、40ms/320B、20ms/160B），差一个字节设备就不出声。

### 仓库同步锚点（云对讲大类定档 · 仅文档推送，不重新打包）

| 项 | 值 |
|---|---|
| 验收版本 | v0.3.075（`bridge-v0.3.075.apk`，sha256 `5664087B9251B4B97A7632A865790CC7A25A12EA0684BEB5E4D30DB096CE07B1`） |
| 真机验收 | 用户 0.3.075 人眼观察全部通过；服务端日志复核千里眼两次对讲全链 000000、无崩溃；Wosee 改名与设备名称/型号显示正常 |
| main 同步提交 | 本条锚点提交（GitHub API 通道，仅文档） |

---

## 2026-12-19 · 🧹 千里眼对讲回执超时修复 + Wosee 平台改名与设备名称显示修复（v0.3.075）

**日志定位**：拉取 0.3.074 日志（19:11:41 点击 C4651-V10s 云对讲），WSS 取址/登录/playLiveStart 均正常，发送 talkStart 后 5 秒内未匹配到 `cmd=talkStart` 回执 → `talkStart 等待回执超时`；Python 参考端 `client/qly/talk.py` 对 talkStart 回执并不强制校验 `cmd`，仅在 `resultCode != 000000` 时判拒绝。同时对照 Python 参考端，Wosee 平台显示名已改为 `Wosee`；Android 列表模式卡片元信息行显示 `—`，根因是 Wosee `/v2/device/list` 未返回顶层 `model`，实际型号嵌在 `ext_attrs` JSON 内（`model=CloudCam`）。

### 修复
- **千里眼对讲 talkStart 兼容（`QlyTalk.kt`）**：回执等待由 5 秒放宽到 8 秒；明确收到 `cmd=talkStart` 且 `resultCode != 000000` 时仍报“talkStart 被拒”（`004` 提示其他客户端正在对讲）；超时不再直接判失败，按参考端兼容策略记录告警日志后继续启动麦克风上行；新增服务端文本帧（非 `mediaQualityMetrics`）中文诊断日志，便于后续定位。
- **Wosee 平台显示名统一改名**：`AggPlatform.WOSEE.label` 由旧称改为 `Wosee`；同步更新 `WoseeAdapter.kt`、`WoseeLive.kt`、`AggMessagePage.kt`、`AggMessageWarmer.kt`、`AggMonitorStore.kt`、`AggAdapter.kt`、`AggDefaults.kt`、`build.gradle.kts` 注释/日志/错误提示，以及三个交互演示 HTML 原型与 `docs/` 相关文档（保留参考端真实目录路径 `docs/爱国者/`）。
- **Wosee 设备名称/型号显示修复**：`WoseeAdapter.parseModel` 优先读取顶层 `model`，缺失时解析 `ext_attrs` JSON 中 `model`（Wosee 实测为 `CloudCam`）；列表模式设备卡片元信息行空型号时回退显示设备名不再显示 `—`；`AggPrefs.cleanName` 统一过滤空白与 `-`/`—`/`--`/`null` 占位符，设备显示名与告警消息显示名在昵称为占位符时回退消息体系设备目录真实名称，避免出现 “-”。

### 仓库同步锚点（v0.3.075 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.075.apk`，sha256 `5664087B9251B4B97A7632A865790CC7A25A12EA0684BEB5E4D30DB096CE07B1`，95,585,812 字节 |
| aapt 验证 | `versionCode=3075` / `versionName=0.3.075` |
| 构建 | `BUILD SUCCESSFUL in 4m 14s`（assembleDebug 通过） |
| 验证 | 0.3.074 设备日志定位 talkStart 无回执超时；Python 参考端实测 WSS 回执 `{"resultCode":"000000","cmd":"talkStart","resultMsg":"成功"}` 约 31ms 返回；Wosee 接口实测 `device_name=爱国者`、`ext_attrs.model=CloudCam`；更新通道文件已上传 mbh 且 sha256 一致，服务 RUNNING，`/d` 返回 206 |

---

## 2026-12-19 · 🧪 GST 缩略图 HEVC 解码改 ByteBuffer 输出（彻底去掉 Surface/ImageReader）（v0.3.074）

**0.3.073 复测结论**：拉取 0.3.073 日志，仍在新 GST 事件缩略图 HEVC 解码后进程消失（无 Java Crash）：
- 17:49:31 解码器启动 → 17:49:31.693 跳过第 30 帧 → 17:49:37.4 重启；
- 17:49:52 解码器启动 → 17:50:00.3 重启。
说明 0.3.073 的“仅目标帧渲染 + 收尾等待/清队列”仍未避开该机型 `MediaCodec + Surface/ImageReader` 收尾原生崩溃。

### 修复
- **废弃 Surface + ImageReader + HandlerThread 解码链路**：`GstSdThumbnail.decodeHevcToJpeg` 改为 `MediaCodec.configure(fmt, null, null, 0)` **ByteBuffer 输出模式**：
  - 优先尝试系统软件 HEVC 解码器（`*.android.hevc.decoder` / `*.google.hevc.decoder`，避开该机型硬件解码器收尾崩溃），失败再回退默认解码器；
  - 同一线程内 `dequeueInputBuffer` / `dequeueOutputBuffer` 边送边泵出输出，输入缓冲不足时先泵输出释放缓冲并重试，不再大段丢帧；
  - 命中目标帧（`presentationTimeUs >= targetPts-20ms`）时直接 `getOutputImage(outIdx)` 转 JPEG；若解码器只给原始缓冲，支持 NV12（`COLOR_FormatYUV420SemiPlanar`）按 stride/slice-height 转 NV21→JPEG 兜底；
  - 输出格式/解码器名称/失败原因写入日志；
  - 收尾不再有 ImageReader、Surface、回调线程或跨线程释放，只同步 `codec.stop()/release()`。
- 保留 0.3.073 的 SD 回放独立 cid 修复。

### 仓库同步锚点（v0.3.074 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.074.apk`，sha256 `F69546074AA29EF7F5C509ED53A3B64E5F53577B630A1C9660648F863102F013`，95,585,812 字节 |
| aapt 验证 | `versionCode=3074` / `versionName=0.3.074` |
| 构建 | `BUILD SUCCESSFUL`（assembleDebug 通过） |
| 验证 | 0.3.073 日志确认仍崩在 Surface/ImageReader 收尾；本版已移除该链路；待真机复验不崩溃且缩略图生成成功 |

---

## 2026-12-19 · 🧵 修复 GST SD 缩略图 HEVC 解码原生崩溃（v0.3.073）

**日志定位结论**：并非 v0.3.072 三项改动直接导致；通过服务端下发 `upload_log` 拉取 0.3.072 运行日志，发现设备在 17:20~17:22 反复启动/连接，每次崩溃都紧随 GST 事件 `3631238844820922597_296975976`（17:19:01 新产生）的后台缩略图链路：`[GST] HEVC 解码器已启动 → HEVC 解码输入缓冲不足，跳过第 X 帧` 后约 4~6 秒进程消失，且无 Crash 日志（属 MediaCodec/ImageReader 原生崩溃）。每次重启消息缓存都重试同一条未成功事件，形成重启循环，看起来像“多次进入后崩溃”。0.3.071 未触发是因为该事件当时尚未产生/未被后台重试。

### 修复
- **GstSdThumbnail 解码性能与收尾竞态**：
  - 原逻辑把 0~idx 每帧都 `releaseOutputBuffer(..., true)` 渲染到 ImageReader 并由单线程逐帧做 2304×1296 YUV→NV21→JPEG，转换慢导致 ImageReader 缓冲占满、解码器输入缓冲耗尽（日志“跳过第 X 帧”），EOS 5 秒超时进入 finally 时 HandlerThread 仍在处理图像，与 `codec.stop/release`、`reader.close` 并发触发原生崩溃。
  - 改为**仅目标帧渲染**：根据输出 `presentationTimeUs >= targetPts - 20ms` 才 `render=true`，其余帧 `render=false` 只解码输出，不再每帧转 JPEG；输入缓冲不再耗尽，EOS 快速返回。
  - 收尾严格串行：置 released → 移除监听 → `quitSafely` 并等待 HandlerThread 退出 → `drainImages` 关闭残留 Image → `codec.stop/release` → 再清残留 Image → `reader.close`；避免任何跨线程并发释放。
  - 回调内 `acquireNextImage/img.close` 加 released 判定与 runCatching 保护。
- **GST SD 回放/缩略图独立 cid**：日志发现 SD 回放与直播共用 `GstRelay.localCid` 导致同一 cid 双连接；`openRelaySocket` 改用 `newCid()`，每次 SD 回放/缩略图/事件录像使用独立 ANDRC cid，避免互相踢线。

### 仓库同步锚点（v0.3.073 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.073.apk`，sha256 `A24F53AADE4107AA015C0E401306F856B1B8F2D34544F672AF33E1AE9D61F9AA`，96,376,371 字节 |
| aapt 验证 | `versionCode=3073` / `versionName=0.3.073` |
| 构建 | `BUILD SUCCESSFUL in 3m 26s` |
| 验证 | 设备日志定位 6 次重启均命中 GST 缩略图解码收尾；更新接口 206 校验文件名/大小；待真机复验不再崩溃且该 GST 事件缩略图成功缓存 |

---

## 2026-12-19 · 🎛️ GST 结束对讲 3 秒收尾 + 对讲锁定控制栏 + 设备页网格/列表模式（v0.3.072）

**里程碑结论**：按真机反馈完成三项体验改进：GST 结束对讲不再截断设备提示音；对讲模式全程锁定控制栏；设备页新增网格/列表双视图并跨进程持久化记忆。

### 改进
- **GST 结束对讲提示音完整播放**：`GstTalkSession` 发送空载荷结束包后，不再立刻关闭 relay TLS，而是启动延迟关闭线程保持连接 3 秒再关闭；直播使用独立 cid 不受影响。用户主动结束时不再回调 `onEvent(false)`，避免收尾回调误清新一轮对讲状态。
- **对讲模式锁定控制栏**：`AggLivePlayer` 在 `talkState != "idle"`（开启中/对讲中）时强制 `controlsVisible = true`，自动隐藏协程不执行；点屏只保持显示不隐藏；底部「隐藏」按钮置灰禁用（`PlayerToolButton.enabled=false`，透明 0.4 + 不可点击）；结束对讲后恢复自动隐藏与按钮可用。
- **设备页网格 / 列表模式**：
  - 二级 Tab 行右侧新增两段式图标切换按钮（`DeviceViewSwitch`：网格 `Icons.Filled.GridView` / 列表 `Icons.Filled.ViewList`，选中品牌蓝底白图标），仅「设备」Tab 显示，切到「消息」Tab 自动隐藏；
  - 网格模式维持每行 2 个；列表模式用 `LazyColumn` 每行 1 个横向卡片（左侧 132dp 16:10 封面，右侧设备名/平台角标+型号/在线状态），抽取共用 `DeviceCoverBox` 保留封面、离线遮罩、刷新按钮与时间角标；点击/长按菜单/刷新封面行为与网格一致；
  - 持久化：新增 `AggPrefs.deviceViewMode/saveDeviceViewMode`，键 `device_view_mode` 写入 `agg_monitor_prefs` 并 `commit()` 落盘；页面打开读取，切换即保存，退出页面/重启 APP/重启进程后均恢复上次网格或列表选择（默认网格）。
  - 交互原型：[聚合监控设备页网格列表模式交互演示.html](assets/design/聚合监控/聚合监控设备页网格列表模式交互演示.html)（双机并排，已浏览器验证切换与隐藏逻辑）。

### 仓库同步锚点（v0.3.072 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.072.apk`，sha256 `32B5AB9779E2332AB41220E091C251A04DD061A4CC1C79E8714686F5F868BC66`，95,569,428 字节 |
| aapt 验证 | `versionCode=3072` / `versionName=0.3.072` |
| 构建 | `BUILD SUCCESSFUL in 8m 53s` |
| 验证 | Kotlin 编译通过；更新接口 206 校验文件名与大小；待真机复验 GST 提示音、对讲锁定控制栏、网格/列表持久化 |

---

## 2026-12-19 · 🐞 修复和家亲 GST 结束对讲断直播 + 千里眼 RTSP Source error（v0.3.071）

**里程碑结论**：根据真机上传日志定位两处根因——GST 对讲复用了直播的 relay ANDRC cid 导致结束对讲时被中继连带踢线；千里眼 relay 的 RTSP `Range: npt=61.61` 缺少尾部 `-`，Media3 严格正则拒收抛 ParserException（ffmpeg/VLC 宽容所以参考端未暴露）。两项均已根治。

### 修复
- **和家亲 GST-G360-CM 结束对讲导致直播断开/无结束提示音**：`GstTalkSession` 与直播共用 `GstRelay.localCid`（lazy 单例）；对讲建立独立 relay 连接时使用同一 cid，结束关闭连接被中继联动踢掉直播（日志：结束云对讲后直播立刻 `ENDED` → 界面“连接已断开，请重试”）。新增 `GstRelay.newCid()`，对讲会话每次生成独立 ANDRC cid；发送结束包后增加 120ms 送达等待再关闭 TLS，确保设备收到结束包并播放结束提示音。
- **千里眼直播 Source error**：日志显示 `RtspPlaybackException: ParserException: npt=61.61{contentIsMalformed=true}`，来源 `RtspMessageUtil.checkManifestExpression`——Media3 1.4.1 的 `RtspSessionTiming` 正则要求 `npt=xx-`，而千里眼 relay 的 RTSP `Range` 头/SDP `a=range` 返回 `npt=61.61` 缺 `-`。新增 `QlyRtsp.kt` 透明 `SocketFactory`：包装 socket 输入流，按 RTSP 消息边界解析文本响应，对 `Range:` 头与 SDP `a=range:` 行补齐 `-` 并同步修正 `Content-Length`，`$` 开头 TCP 交织 RTP 帧原样透传；已同时应用到直播与封面刷新两条 RTSP 链路（仅千里眼启用，不影响大华等其它 RTSP 平台）。

### 仓库同步锚点（v0.3.071 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.071.apk`，sha256 `C6C1F3B77A48D9D1BFBA6609C56FFF59AE8DA4B55497B15A064E648060B6CE29`，95,553,044 字节 |
| aapt 验证 | `versionCode=3071` / `versionName=0.3.071` |
| 构建 | `BUILD SUCCESSFUL in 8m 40s` |
| 验证 | 编译通过；根因由设备上传日志确认；待真机复验 GST 结束对讲与千里眼直播 |

---

## 2026-12-19 · 🔧 云对讲真机问题修复 + 千里眼云对讲补齐（v0.3.070）

**里程碑结论**：按用户真机反馈修复云对讲三处关键问题，并补齐参考端已实现的千里眼云对讲（千里眼仅事件不接入，对讲正常支持）。Wosee/乔安/和家亲/千里眼四平台云对讲均已上线。

### 修复与新增
- **乔安 OVT 新款崩溃 + 无上行**：根因是 `org.webrtc.audio.WebRtcAudioRecord` 仅占位实现（`startRecording` 直接返回 true 不采集，且缺少 JNI 必需的 `getSampleRate` 导致 RTCFATAL 崩溃）。改为完整真实采集：VOICE_COMMUNICATION（回退 MIC）创建 AudioRecord → 采集线程读 10ms PCM → `nativeDataIsRecorded` 送入 SDK；补齐 `getSampleRate`；OVT 对讲线程所有等待改为可中断分段等待，停止/销毁时不再操作已释放句柄，消除退出崩溃。
- **和家亲 CM2P-S 握手超时**：原实现登录①固定等 3 秒、登录②固定等 4 秒、心跳固定等 1 秒、收到 200OK 再固定等 3 秒，累计超过 UI 12 秒超时导致摄像头刚提示对讲即被 BYE 结束。改为 `CmccRx` 流式收包器：收到 Nonce/登录通过/200OK 音频媒体块立即进入下一步，心跳不再空等，ACK 后立即开始上行；总握手缩短到约 1~2 秒。
- **Wosee杂音大、静音无效**：静音只影响本机下行播放，杂音来自摄像头上行的麦克风声音。改进 `TalkMic`：优先 `VOICE_COMMUNICATION` 音源（系统预处理，失败回退 MIC）；去掉额外 4x 增益（WebRTC APM 已有 AGC，叠加放大导致削波）；对讲上行改用不带 AEC 的 APM 降噪/AGC 处理链（高通+NS+AGC，避免无参考信号时 AEC 异常）；新增每 5 秒 APM 统计日志便于核对降噪生效。
- **对讲“开启中…”瞬间跳过**：`AggLivePlayer` 增加最短 650ms 预热展示，协议受理再快也会先显示“开启中…”，随后进入对讲中。
- **千里眼云对讲（`QlyTalk.kt` + `QlyAdapter`）**：移植参考端 `client/qly/talk.py`：vnplayer BFF 取 `wss/address` → OkHttp WebSocket 登录(vnspType=media) → playLiveStart → talkStart → 麦克风经 TalkMic 降噪转 8k A-law → mini-FLV 首帧(157+640)/后续帧(16+640) 80ms 上行（首帧 onMetaData 模板及封帧与 Python 逐字节一致）→ talkStop；15 秒 JSON ping 保活。千里眼对讲入口解除置灰；原型同步更新。

### 仓库同步锚点（v0.3.070 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.070.apk`，sha256 `FD349D63E6B136C714D1A30318A712AE3527EF801E3A252F40E2502A12BDAAA0`，95,553,044 字节 |
| aapt 验证 | `versionCode=3070` / `versionName=0.3.070` |
| 构建 | `BUILD SUCCESSFUL in 6m 48s` |
| 验证 | Kotlin+Java 编译通过；千里眼 mini-FLV 封帧与 Python 逐字节一致；待真机复验乔安 OVT/和家亲/Wosee降噪/千里眼对讲 |

---

## 2026-12-19 · 🎙️ 云对讲上线：Wosee/乔安/和家亲三平台实装（v0.3.069）

**里程碑结论**：按“简单纯粹”定案实现云对讲——对讲只做一件事：采集手机麦克风 → WebRTC APM 降噪/AGC → 发送给摄像头播放；不做本地监听、不自动暂停摄像头下行声音，用户如需安静可手动点底部「静音」（仅影响本机播放）。Wosee、乔安（TUTK+OVT）、和家亲（GST-G360-CM+CM2P-S）已接入，大华/小翼/千里眼入口置灰并提示原因。

### 主要变更
- **播放器交互**：底部工具栏改为五键竖排等分（复位/隐藏/横屏/静音/对讲）；对讲三态（待机“对讲”→ 开启中“开启中…”琥珀态 12 秒超时兜底 → 对讲中“结束对讲”绿色呼吸态）；对讲中顶部常驻横幅显示红点脉冲、“对讲中”、计时、麦克风电平驱动波形与「结束」；首次点击申请麦克风权限；离开页面/直播断开/出错/返回关闭自动结束并发出结束包；不支持平台置灰并 Toast 原因。
- **统一采集与降噪（`TalkAudio.kt`）**：48kHz 单声道 AudioRecord → WebRTC APM 采集模式（沿用音频增强档位）→ 增益 → 降采样 8kHz → 按平台帧长编码 G.711 A-law；A-law 编码与 Python `audioop.lin2alaw` 逐样本比对完全一致。
- **Wosee（`WoseeLive.kt`）**：复用直播 UDP 会话，32818 → 250ms → 818[5][0] 启流，ch5 每 44ms 上行 352B A-law，seq 会话内延续、会话相对毫秒时间戳，退出 849 重发 3 次收尾。
- **乔安（`QiaoanLive.kt` + `qiaoan_jni.cpp`）**：TUTK 老款走 848/849 起停流 + 每 20ms/160B A-law `avSendAudioData`（JNI 新增桥接与 -20006 缓冲重置，NDK r27c 重编 `libqiaoan_jni.so`）；OVT 新款按官方两步序 `848 + EnableMicrophone(1)`、8 秒 848 保活、延迟补发 `EnableSpeaker` 保持下行播放，采集/编码由 SDK 内部完成。
- **和家亲（`HejiaqinTalk.kt` + `assets/hejiaqin_invite_tree.json`）**：GST-G360-CM 独立 relay 连接登录+StartLive+BeginAudioTalk，40ms/320B A-law 上行 + 15s Ping + 结束包；老款 CM2P-S 移植 8887 CMCC 全链（登录①→Nonce→登录②→心跳→INVITE→200OK 解析音频媒体块→ACK→RTP PT=8 160B/20ms→BYE），INVITE 模板固化资产并与 Python 生成结果逐字节一致。
- **适配接口（`AggAdapter.kt`）**：新增 `supportsTalk / startTalk / stopTalk`，三平台适配器接入；`AggLivePlayer` 在离开/断开时先停对讲再停直播。

### 仓库同步锚点（v0.3.069 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.069.apk`，sha256 `8676E640AF570321BEFC86E170BAB853DA8B14BCAA663132855FFA9F0B63F7D8`，95,536,660 字节 |
| aapt 验证 | `versionCode=3069` / `versionName=0.3.069` |
| 构建 | `BUILD SUCCESSFUL in 6m 52s` |
| 验证 | Kotlin 编译通过；A-law 与 Python audioop 逐样本一致；CM2P-S INVITE 模板与 Python 逐字节一致；待真机逐平台复验对讲出声 |

---

## 2026-12-19 · 🎯 交互细节：消息筛选回顶 + 直播竖屏双击返回（v0.3.068）

### 修复与优化
- **消息页筛选回顶**：设备/类型筛选切换时 `LazyListState.scrollToItem(0)`，自动回到列表最顶部，不再保留上一次的滚动位置。
- **直播播放器返回确认**：横屏返回仍先退回竖屏；竖屏返回改为两次确认——第一次底部 Toast 提示“再按一次返回设备列表”，在系统返回窗口内再次返回才真正关闭播放器；放大状态先复位缩放并同样进入二次确认；左上角返回按钮与系统返回键一致。

### 仓库同步锚点（v0.3.068 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.068.apk`，sha256 `953ED8E6F1B26A86520ACDD5A890C2274F10E445AEC3B3E3B2DA16B14C17AB30`，95,486,410 字节 |
| aapt 验证 | `versionCode=3068` / `versionName=0.3.068` |
| 构建 | `BUILD SUCCESSFUL in 6m 5s` |
| 验证 | Kotlin 编译通过；待真机复验筛选回顶与双击返回提示 |

---

## 2026-12-19 · 🧹 消息告警页体验细节优化：补图统计/缩略图联动/原图优先（v0.3.067）

**里程碑结论**：按真机反馈逐项对照 Python 客户端并做出更优处理——深度清理与补图队列彻底联动，卡片缩略图即时加载与回填，大图查看统一“原图优先 + 可见进度 + 明确状态”。

### 修复与优化
- **补图统计与清理彻底联动**：`deepCleanup`/`purgeLedgerMsgs` 清理时同步排空快慢队列中已删消息的残留任务、重置本轮补图统计并按清理后的库重新核算缺口；文案防线保证“共 ≥ 剩”，彻底消除“剩 2606 张 / 共 474 张”；修复队列任务完成后未移除已入队标记的问题。
- **列表卡片缩略图即时加载与联动刷新**：新增 `AggMessageWarmer.fetchCardThumb`，可见卡片立即直下（不必排历史补齐长队，与 Python 卡片线程对齐），显示“加载中”状态；支持缩略图损坏时用大图缓存兜底；原图加载成功后同步补写缩略图（缺失或损坏时），列表卡片 0.9 秒内自动点亮；重新下载清缓存→下载→回填全链路联动，不再出现查看器里成功、列表仍缺图。
- **大图查看器原图优先与反馈强化**：打开查看器只要有原图能力就立即后台加载原图（Wosee/大华同样自动发起，无需先点按钮）；有缩略图时先秒显缩略图并在画布底部显示“正在加载原图…”进度胶囊，加载完成显示“当前为原图”、按钮变为“已显示原图”，失败则保留缩略图并明确失败原因可重试；「查看原图」/「重新下载」均有可见加载态、完成 Toast 与状态刷新；重新下载期间保留旧图不闪空。
- **原图过期自动重签**：`fetchBigImage` 对Wosee/大华/乔安/小翼失败后自动重签一次再取并回写本地，与参考端对齐并补齐乔安/小翼；大华大图重签后仍失败给出解密/版本原因。
- **其他体验细节**：GST 缩略图被前台事件录像抢占后自动回队重试且不记失败台账；事件录像拉取按钮增加逐秒读秒兜底；封面截取提示胶囊移至底部避免遮挡标题与页签。

### 仓库同步锚点（v0.3.067 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.067.apk`，sha256 `D5A25B7F1715068E7ACFDB21CC3079B3CE46673AC1A4A73C7549CAE7B9B198B7`，95,486,410 字节 |
| aapt 验证 | `versionCode=3067` / `versionName=0.3.067` |
| 构建 | `BUILD SUCCESSFUL in 6m 39s` |
| 验证 | Kotlin 编译通过；详情待真机复验 |

---

## 2026-12-19 · 📡 消息告警页面完整上线：大华图片解密打通 + 双机型事件录像补齐（v0.3.066）

**里程碑结论**：聚合监控「消息告警」页面已完成五平台（Wosee、大华云联、小翼管家、乔安智联、和家亲）全功能实现并打包上传；大华告警图片 DHAV/HSEncrypt 解密、和家亲两款机型（GST-G360-CM / 老款 CM2P-S）事件录像均已补齐。

### 主要变更
- **消息页整套能力**：五平台增量拉取与锚点双判停、本地先行秒开、设备/动态类型筛选记忆、本地分页加载更多、缩略图预热器（快慢队列/120秒超时/失败台账/30天清理/历史缺口补齐）、大图查看器（缩放拖动/查看原图/重新下载/保存/事件录像）、管理四项清理（含锚点修复与按天数深度清理）、45 秒前台轮询与应用内新告警横幅。
- **大华告警图片解密**：逆向 `LCOpenSDKmd.dll` 旧版头 0x95 记录实现纯 Kotlin 解密（`DahuaDhavDecrypt.kt`）：密钥 = `Base64(MD5_HEX("HS:" + MD5_HEX(SN)))[:16]` 的 ASCII 字节，AES-128-ECB 解密前 `encLen` 字节，其余明文直存；缩略图与原图分档获取，已接入预热器/历史补齐/大图查看/重新下载，并用样本逐字节验证通过。
- **和家亲事件录像全覆盖**：
  - GST-G360-CM：relay SD 回放收集 HEVC + A-law → 本地 TS（含 AAC）→ 应用内 ExoPlayer 播放；
  - 老款 CM2P-S：`HejiaqinOldClipRecorder.kt` 移植区域 DCS 卡回放链路（getDeviceTFInfo 查分段 → getTFLiveAddress/playTFLive seek → 按 TS PTS 计数拉流 → 本地 TS），含 ±5 秒补边、进度读秒、无卡 5 分钟负缓存、无录像单条单飞、缓存命中与清理接入。
- **细节补齐**：GST 前台事件录像抢占后台缩略图（取消后可重试且不记失败台账）；轮询遇到「长期未登录/令牌」自动止损暂停，重新登录或手动刷新后恢复；设备筛选下拉补全各平台消息体系设备目录（含暂无消息设备，Wosee使用数字设备 ID）。

### 仓库同步锚点（v0.3.066 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.066.apk`，sha256 `A33E8152B09C9E66D055AF0282E6F9B974E4583842CEDCA90CDF24B6D6360E2A`，95,470,026 字节 |
| aapt 验证 | `versionCode=3066` / `versionName=0.3.066` |
| 构建 | `BUILD SUCCESSFUL in 7m 57s` |
| 真机/样本验证 | 大华解密算法已用缩略图与原图双样本逐字节比对通过；消息告警五平台与双机型事件录像待真机逐项复验 |

---

## 2026-12-19 · 🏆 阶段性胜利锚点：六大平台音视频全部打通（v0.3.065 真机验收）

**里程碑结论**：六大平台（千里眼、和家亲、小翼管家、Wosee、大华云联、乔安智联）的**音视频直播功能全部打通**，这是聚合监控首个完整收尾的大类功能，特立此锚点定档。

**六平台音视频打通证据**：

| 平台 | 实时观看实现路径 | 真机验收结论 |
|---|---|---|
| 千里眼 | 中转直播地址（relay RTSP，H.265 + G.711A） | ✅ 已打通（画面与声音正常） |
| 和家亲 | 老款 HTTP TS + GST-G360-CM 中转+自研 TS/事件 | ✅ 已打通（本地 TS 含音频，日志已见就绪） |
| 小翼管家 | 纯协议 ICE/TURN 直拉 HEVC + G.711A，189 账密登录与令牌自动维护 | ✅ 已打通（v0.3.055 真机验收，用户确认音画正常；令牌自动续期待 12-25 观察） |
| Wosee | PPCS UDP 直连 + cs2pppp 中转兜底，HEVC + G.711 | ✅ 已打通（直连日志已就绪；中转兜底已实现，待对称型网络环境实测） |
| 大华云联 | 云端取流地址 + DHAV 解密 + 标准 RTSP | ✅ 已打通（日志已见就绪，本地 TS 播放） |
| 乔安智联 | 老款 TUTK + 新款 JaRTC/OVT 原生库（双镜头、I420→H264、音频 AAC） | ✅ 已打通并定档（v0.3.053 真机验收，用户确认老款与新款音画均正常） |

**同时收尾**：v0.3.065 已修复直播播放器横屏返回竖屏后右侧白边及底部工具栏与系统导航栏重叠问题，用户真机复测确认已修复；横屏返回、控制栏显隐、音频增强（WebRTC APM）、乔安快速重开不崩溃等均保持在位。

**后续待办（不属于音视频大类）**：消息页逐平台真机复验、六平台云对讲移植、六平台云台控制移植、Wosee对称型网络中转实测、小翼令牌自动续期观察。

### 仓库同步锚点（六大平台音视频全打通里程碑）

| 项 | 值 |
|---|---|
| 锚点性质 | 阶段性胜利锚点：聚合监控「音视频」大类六平台全部打通 |
| main 同步提交 | 本条锚点提交（GitHub API 通道，仅更新文档，不触发重新打包） |
| 对应版本 | v0.3.065（`versionCode=3065`，sha256 `2FD5E44B12BDE6A9AD68B82D6244DE8A2A0EB9C0984C4AB473471556DDB20F70`，95,289,802 字节） |
| 真机验收 | 用户确认 v0.3.065 白边与重叠问题已修复；六平台音视频均已完成真机验证 |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.36，单一事实来源）；`docs/聚合监控功能进度表.md` 已同步里程碑记录 |

---

## 2026-12-19 · 📐 竖屏系统栏高度缓存修复横屏返回白边与底部重叠（v0.3.065）

针对 v0.3.064 真机复现的「横屏返回竖屏后右侧白边、APP 底部工具栏与系统三键导航重叠，回桌面再进 APP 可消失、再横屏又出现」问题：

- **根因**：横屏直播通过 `WindowInsetsControllerCompat.hide(systemBars())` 隐藏系统栏并让 Compose 收到方向切换后的 WindowInsets；返回竖屏恢复系统栏时，Compose 侧仍残留横屏方向的导航栏 inset（位于右侧而非底部），`requestApplyInsets` 无法可靠纠正，于是右侧出现白边、底部缺失导航栏 padding 与三键重叠。
- **修复**：改为「缓存竖屏真实 inset + 显式留白」规避旧方向残留：
  - `MainActivity` 新增 `capturePortraitInsets()`：仅在竖屏且非横屏全屏时读取 `ViewCompat.getRootWindowInsets(decor)` 的 `statusBars().top` 与 `navigationBars().bottom`，写入 `AggMonitorUiState.portraitTopInsetPx / portraitBottomInsetPx`；在 `onCreate`（post + 延迟 300ms）、`onResume`、`onWindowFocusChanged(true)` 时采集。
  - `MainScreen` 竖屏且缓存值均 > 0 时，根 `Column` 使用 `Modifier.padding(top = 缓存状态栏高度, bottom = 缓存导航栏高度)` 替代 `statusBarsPadding()/navigationBarsPadding()`；横屏全屏（`fullscreenLandscape=true`）仍为 0 padding 铺满全屏；缓存未就绪时回退原 Compose insets。

### 仓库同步锚点（v0.3.065 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.065.apk`，sha256 `2FD5E44B12BDE6A9AD68B82D6244DE8A2A0EB9C0984C4AB473471556DDB20F70`，95,289,802 字节 |
| aapt 验证 | `versionCode=3065` / `versionName=0.3.065` |
| 构建 | `BUILD SUCCESSFUL in 3m 41s` |
| 待办验证 | 用户真机验证：横屏直播→返回竖屏后右侧白边消失、APP 底部工具栏不再与系统三键导航重叠；反复横竖屏切换及回桌面重进均正常 |

---

## 2026-12-19 · 🛠 直播播放器交互/Insets 修复 + 乔安 OVT 快速重开原生崩溃修复（v0.3.064）

针对 v0.3.063 真机反馈的 6 项问题：

- **底部按钮样式**：`PlayerToolButton` 改为图标在左、文字在右单行布局（高度 38dp，`maxLines=1 / softWrap=false`），不再占两行/文字被裁剪；顺序仍为 复位 / 隐藏 / 横屏 / 静音，状态高亮不变。
- **横屏返回先退竖屏**：新增 `handleBackAction()`，横屏时左上角返回箭头与系统返回键先 `toggleLandscape()` 回竖屏；之后才按「放大→复位，否则关闭」处理。
- **回竖屏右侧白边 / APP 底部工具栏与系统导航栏重叠**：
  - 根因：横竖屏/系统栏显隐后 Compose 仍保留横屏方向的 WindowInsets（右侧导航栏 inset），导致右侧白边且底部缺少导航栏 padding；
  - 修复：`applySystemBarsHidden()` 后 `ViewCompat.requestApplyInsets + requestLayout`；回竖屏延迟 120ms 再补一次；退出释放也刷新；`MainActivity.onConfigurationChanged` 主动重新分发 insets；回竖屏/退出时复位 `fullscreenLandscape=false`。
- **点击控制栏先隐藏再显示**：`detectTapGestures` 增加 `onPress`，按下时根据 `onGloballyPositioned` 记录的顶部栏/底部控制栏边界判断是否落在控制栏区域；落在控制栏则忽略 `onTap/onDoubleTap`，避免点击隐藏按钮/控制栏穿透到画面手势层延迟触发 `onTap` 又切回显示。现在显示时点画面隐藏、隐藏时点画面显示、点隐藏按钮立即收起。
- **崩溃日志核查与修复**：云端日志 `上次 OVT 原生诊断：CRASH sig=6` 发生在 `RtcForappInitiate` 阶段，且前后有旧会话 stop/release 与约 1 秒后重新打开；根因是 `QiaoanLiveManager.stop()` 锁外停止旧会话，新 `start()` 与旧 `ovtTerminate` 并发调用 `RtcForappInitiate` 触发 OVT 原生 SIGABRT。已在 `QiaoanLiveManager` 增加 `lifecycleLock`，将 `start/stop` 全生命周期串行化，确保旧会话完全结束后再初始化新会话。

### 仓库同步锚点（v0.3.064 定档）

| 项 | 值 |
|---|---|
| 更新通道产物（mbh） | `bridge-v0.3.064.apk`，sha256 `B37463A6152AE84CAAE11EBF52377BEC638AA8ADFD06C911248D69FB07B913B6`，95,289,802 字节 |
| aapt 验证 | `versionCode=3064` / `versionName=0.3.064` |
| 构建 | `BUILD SUCCESSFUL in 4m 59s` |
| 待办验证 | 用户真机验证 6 项修复：底部四按钮单行、横屏返回退竖屏、右侧白边/底部重叠、点屏控制栏显隐、横屏切换及快速重开不崩溃 |

---

## 2026-12-19 · 🎛 直播播放器底部工具条优化 + 横屏系统栏沉浸（v0.3.063）

按用户确认的 HTML 原型（`assets/design/聚合监控/聚合监控直播播放器交互演示.html`）同步修改：

- **底部工具条**：`AggLivePlayer` 底部仅保留「复位 / 隐藏 / 横屏 / 静音」四个图标+文字按钮：
  - 复位（`CenterFocusStrong`）：放大后蓝色高亮；
  - 隐藏（`VisibilityOff`）：点击立即主动收起控制栏，不再只能等待 4 秒自动隐藏；
  - 横屏（`ScreenRotation`）：横屏时蓝色高亮、文案切为「竖屏」；由顶栏移到底部；
  - 静音（`VolumeUp/VolumeOff`）：静音时红色高亮、文案切为「取消静音」；
  - 第二行保留音量滑块 + 百分比；顶栏移除横屏按钮，仅保留返回/标题/音频增强设置/平台标签。
- **缩放**：移除 −/+ 缩放按钮与固定倍率文字；保留双指捏合 1~6x、双击 1x/2x、放大后单指拖动；放大时顶部显示倍率小提示（`2.0x` 样式），复位/放大倍率 ≤1x 自动隐藏。
- **横屏系统栏沉浸**：
  - 横屏播放时通过 `WindowInsetsControllerCompat` 隐藏系统状态栏与底部导航栏（`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`），`AggMonitorUiState.fullscreenLandscape=true` 让 `MainScreen` 取消 `statusBarsPadding/navigationBarsPadding`，窗口真正铺满全屏；
  - 竖屏时恢复系统状态栏/导航栏；退出直播时恢复 `SCREEN_ORIENTATION_UNSPECIFIED` 与系统栏显示；
  - 横屏/竖屏按钮改为按 `LocalConfiguration.orientation` 实际方向判断；切回竖屏使用 `SCREEN_ORIENTATION_PORTRAIT` 确保立即转回。

### 仓库同步锚点（v0.3.063 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.063.apk`，sha256 `37C35B78071CA94B17A75AF9FF61318EBD34900A05EAF9D0CBA3176DE2353689`，95,289,802 字节 |
| aapt 验证 | `versionCode=3063` / `versionName=0.3.063` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.33，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（底部四按钮样式/隐藏按钮/缩放提示/横屏隐藏系统栏） |

---

## 2026-12-19 · 🎬 聚合监控沉浸式 + 播放器手势/音量/横屏 + 在线状态修复 + 设置页（v0.3.062）

**一、聚合监控沉浸式模式**
- 新增 `AggMonitorUiState.immersive`：进入聚合监控页自动隐藏主页顶部 Tab 与 APP 底部工具栏；
- 返回键梯子：设置页 → 直播播放层 → 消息 Tab 切回设备 Tab → 双击退出沉浸（恢复工具栏）→ 双击返回主页；
- 点击设备进入直播强制恢复沉浸，直播覆盖层铺满内容区；
- `MainScreen.kt` 底部工具栏与 `HomePage` 顶部 Tab 栏均接入 `AggMonitorUiState.immersive`。

**二、直播播放器手势 / 音量 / 横屏**
- `AggLivePlayer.kt`：
  - 画面数字缩放：双指捏合 1~6x、放大后单指拖动平移（`clampOffset` 限制边界）、双击 1x/2x 切换、底部 −/+ 每次 0.5x 与「复位」按钮；
  - 音量：底部滑块 0~100% + 静音/取消静音，映射 `ExoPlayer.setVolume`；新增 `AggPrefs.playerVolume/savePlayerVolume` 按平台+设备ID 独立持久化记忆（默认 100%）；
  - 点屏显隐顶部/底部控制栏，连接成功后 4 秒无操作自动隐藏；返回键优先复位缩放再关闭播放器；
  - 横竖屏切换：顶栏「横屏/竖屏」按钮调用 `ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE/UNSPECIFIED`，退出直播恢复方向；`AndroidManifest.xml` 的 `MainActivity` 增加 `configChanges=orientation|screenSize|screenLayout|keyboardHidden|smallestScreenSize`，避免旋转重建 Activity 中断直播。
- 交互原型：`assets/design/聚合监控/聚合监控直播播放器交互演示.html`。

**三、和家亲 / 千里眼在线离线状态修复（非状态文件存储问题）**
- 核查结论：设备在线状态只保存在 `AggMonitorStore.devices` 内存中，无本地状态文件；重装 App 清空 prefs 并重启进程，看起来“自动修好”。
- 和家亲 `HejiaqinAdapter.listDevices`：andlink 查询失败回退凭据默认设备时原来写死 `online = true`，导致 CM2P-S 实际离线仍显示在线；现改为 `online = false` 并输出“在线状态未知按离线展示”警告日志。
- 千里眼 `QlyClient.deviceList` 的 `onlineStatus == 1` 映射本身正确；问题在 `AggMonitorStore.startup()` 有 `if (started) return`，进程长期驻留后不再刷新；现增加 `lastRefreshAt` / `refreshingAll` / `refreshVersion`，`startup` 二次进入与 `ON_RESUME` 时调用 `refreshIfStale`，自动刷新六平台真实在线状态。

**四、聚合监控设置页（移植 Python `settings_page.py`）**
- 新增 `AggSettingsPage.kt`，聚合监控顶栏齿轮按钮改为打开设置页：
  1. **封面**：「自动截取在线设备封面」开关（默认关）；开启后刷新完成后自动排队逐台截取在线设备封面，手动顶栏刷新也排队（对齐 Python `_queue_covers`），直播播放时暂停队列；关闭时仅手动刷新/卡片刷新按钮触发；
  2. **设备在线状态刷新**：节流时长设置默认 60 秒，范围 10~600 秒，步进 10 秒，支持「恢复默认 60 秒」；新增「立即刷新」按钮，点击立即调用 `refreshAll` 跳过节流等待，刷新中显示“正在刷新…”并禁用；
  3. **音频增强**：降噪强度入口（当前档位 + 打开既有弹窗）；
  4. **平台排序**：上移/下移六平台顺序，即时持久化并通过 `platformOrderVersion` 同步筛选芯片/设备分组/账号面板。
- 设置页交互原型：`assets/design/聚合监控/聚合监控设置页交互演示.html`；两个聚合监控 HTML 原型已统一归档到 `assets/design/聚合监控/`。

### 仓库同步锚点（v0.3.062 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.062.apk`，sha256 `4478A342C6D2FDB262A344D66DAE9157C1A2240252990B6EE3F6EE8F93A63B75`，95,289,806 字节 |
| aapt 验证 | `versionCode=3062` / `versionName=0.3.062`，含 `lib/arm64-v8a/libapm_jni.so`、`libqiaoan_jni.so` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.32，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（沉浸式/双击返回、缩放/拖动/音量记忆/横屏、在线状态刷新、设置页各开关） |

---

## 2026-12-19 · 🎥 乔安双镜头枪机（ch1）一直缓冲修复 + v0.3.060 音频日志核实（v0.3.061）

**一、音频增强 0.3.060 真机日志核实（正常）**：
- `APM自检`：低 底噪 -8.6dB / 人声 -1.1dB；中 底噪 -17.1dB / 人声 +5.4dB；高 底噪 -17.2dB / 人声 +9.1dB；
  三档 `错误=0 末错误=0`，证明 WebRTC APM 在设备上正常初始化且处理生效。
- `APM统计`（真机播放）：16k/8k 流均 `错误=0 末错误=0`，输入 RMS 8~1531 → 输出 RMS 16~7488，
  波形变化率 1.5~6.1，残余始终 < 单帧字节数（16k mono 帧 320B 时残余 256B），说明样本无丢失。
- 微调：低档人声自检略降 1.1dB，因此把档位补偿增益改为 低 1.15x / 中 1.25x / 高 1.5x（末尾限幅）。

**二、乔安老款双镜头枪机（前楼-枪机 `6LDBWA2GNXBGYRRL111A#1`）一直「正在缓冲」**：
- 云端日志：`开始建立直播会话 … 通道=1` → `TUTK 已连接设备 sid=0` → `ch0 已打开 ai=0`、
  `ch1 已打开 ai=1` → 所有 `66336/511/768` 均返回 0 → 之后仅见
  `TUTK 收帧返回异常 ret=-1006（ch1）`，会话累计 `TUTK 视频=0 音频=0`。
- 代码根因：`app/src/main/cpp/qiaoan_jni.cpp` 中
  `static VideoBuf g_vbufs[8] = {{-1, nullptr, 0}};` 只初始化了第 0 个元素为 `ai=-1`，
  C++ 聚合初始化把其余 7 个槽位零初始化为 `ai=0, buf=nullptr`。`get_vbuf(ai)` 依次判断
  `ai==目标` / `ai==-1 可分配`：ch0 的 ai=0 能命中 0 号槽并分配成功；ch1 的 ai=1 找不到
  `ai==1`，也找不到任何 `ai==-1` 的空槽，返回 `nullptr` → JNI 返回自定义错误 `-1006`
  （根本到不了 TUTK SDK 收帧），因此枪机线程永远收不到帧，而同一会话球机 ch0 正常。
- 修复：将 8 个槽位全部显式初始化为 `{-1, nullptr, 0}`。参考项目文档确认该双镜头设备
  本就是单会话同时推 ch0（球机+音频）与 ch1（枪机纯视频，无音频），因此无需修改开流协议，
  修复槽位后 ch1 视频即可进入 TS；音频仍取 ch0（与参考一致）。

### 仓库同步锚点（v0.3.061 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.061.apk`，sha256 `8C31BCDDB0CE48F430AFDB38A327BF5AB2F59A35D4915F53D80981428E0B6E37`，95,224,262 字节 |
| aapt 验证 | `versionCode=3061` / `versionName=0.3.061`，含 `lib/arm64-v8a/libqiaoan_jni.so`、`libapm_jni.so` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.31，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（乔安老款前楼-枪机正常出画面、球机仍正常；音频档位差异） |

---

## 2026-12-18 · 🎚 密码显示切换 + 音频增强排查加强（v0.3.060）

**背景**：① 用户反馈小翼登录失败是自己在密码框输错（密码一直隐藏无法核对），要求密码框支持显示/隐藏；
② v0.3.059 实测降噪强度开关有反应但「关闭/高」听感差异很小，要求从代码层面核查。

**代码核查与修复**：
- **登录密码显示/隐藏**：`AggMonitorPage.AggLoginDialog` 密码框新增 `showPassword` 状态与
  trailingIcon「显示/隐藏」文字按钮，切换 `VisualTransformation.None / PasswordVisualTransformation()`；
  六平台登录弹窗统一生效。
- **音频增强排查**：
  1. 发现并修复 `apm_jni.cpp` `nativeProcess` 残余帧处理 bug：当 `outCap` 小于「残余帧+本批输入」
     输出总量时，尾部未入 carry 会被直接丢弃（8k AAC 128ms 缓冲下每批可能丢 16~32ms 样本）；
     改为原生侧 `out_pending` 待输出队列 + `carry` 输入残余队列，确保输出容量受限时样本不丢、
     时间线不漂移；切换档位时清空残余避免旧档位串音。
  2. 档位映射加强：
     - 低：NS `kLow`，AGC target 9dBFS / compression 9dB，补偿增益 1.0x；
     - 中（默认）：NS `kHigh`，AGC target 6dBFS / compression 15dB，补偿增益 1.2x；
     - 高：NS `kVeryHigh`，AGC target 3dBFS / compression 24dB，补偿增益 1.5x；
     - 补偿增益后 int16 限幅；`set_stream_analog_level(127)` 修复 adaptive digital AGC 起点。
  3. 新增诊断能力（写入云端日志，便于确认 APM 是否真正生效）：
     - 原生 `nativeSelfTest(profile)`：合成 8k 底噪段+440Hz 人声段各若干 10ms 帧，返回底噪/人声
       输入输出 RMS 与错误码；首次配置时后台线程跑低/中/高三档，输出
       `[音频增强] APM自检(档位)：底噪RMS x→y（-zdB） 人声RMS a→b（+cdB） 错误=...`；
     - 原生 `nativeGetStats`：累计帧数/ProcessStream 错误数/末错误码/输入输出平方和/波形差异/
       残余字节；Kotlin 每约 2 秒输出 `[音频增强] APM统计：档位=... 帧=... 错误=... 输入RMS=...
       输出RMS=... 波形变化率=... 残余=...`。
     - 若 APM 处理失败仍原样输出，避免无声；日志错误计数会暴露 ProcessStream 错误码。

### 仓库同步锚点（v0.3.060 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.060.apk`，sha256 `20D8FC0383E881A71405FD72CF24E84F2B4AB60D6B45B806C68CA4D9E756133A`，95,691,177 字节 |
| aapt 验证 | `versionCode=3060` / `versionName=0.3.060`，含 `lib/arm64-v8a/libapm_jni.so` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.30，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（密码显示切换；降噪关闭/低/中/高听感差异与 `[音频增强] APM自检/APM统计` 日志） |

---

## 2026-12-18 · 🐞 小翼 189 账密登录返回 -17 修复（v0.3.059）

**现象**：v0.3.057 删除小翼默认静态 ehomeToken 强制走 189 账密登录后，真机报错
「小翼管家 eHomeToken 获取失败（账号密码登录/刷新均失败）」；云端日志显示：
- `encryptConf.do` 200（长度 298）、`needcaptcha.do` 200 返回 `0`、`oAuth2SdkLoginByPassword.do`
  HTTP 200 但响应 `result=-17 msg=账户名或密码错误`（请求体 1156 字符与参考一致）；
- 本机用参考 Python `e189_login.py` 和同账号默认密码 `Wzs951753+` 实测登录成功；
- 用 JVM/OkHttp 逐行复刻 Kotlin 请求（RSA-PKCS1v15、表单编码、deviceInfo XXTea、请求头）也成功。

**根因定位**：189 登录表单/加密/HTTP 链路本身正确，差异来自 Android 本地保存的小翼密码
——历史版本 `phoneToToken` 仅用手机号换 token，不校验密码，导致登录弹窗/旧安装中与内置默认
不一致的密码长期未被发现；v0.3.057 首次真正调用 189 账密登录后才暴露 `-17`。

**修复（v0.3.059）**：
- `XiaoyiAuth.e189Login` 抛出带 `result/msg` 的 `E189LoginException`；
- `loginByPassword` 在 `-17` 时输出脱敏诊断日志（账号脱敏、当前密码长度、是否等于内置默认密码、
  result/msg），若账号为内置默认手机号且当前密码与 `AggDefaults.password(XIAOYI)` 不一致，
  自动用内置默认密码重试一次；成功则写回本地凭据并记录「已用内置默认密码登录成功，并纠正本地保存的小翼密码」；
- 仍失败时日志继续打印密码长度/是否默认，便于区分「凭据错误」与「网络/风控」；
- 错误提示改为「请到账号面板重新登录小翼管家或查看日志」。

### 仓库同步锚点（v0.3.059 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.059.apk`，sha256 `DFC2DCDF9BF5DDF52FDEF4EC197D1369D1AD836952051085F996A9BB17C787E3`，95,224,262 字节 |
| aapt 验证 | `versionCode=3059` / `versionName=0.3.059`，包含 `lib/arm64-v8a/libapm_jni.so` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.29，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（小翼删默认 token 后 189 账密登录成功、六平台 WebRTC APM 音质/档位切换） |

---

## 2026-12-18 · 🎧 音频增强改为成熟开源 WebRTC APM + 设置档位（v0.3.058）

**背景**：v0.3.057 手写的高通/噪声门/AGC 链只是轻量 DSP，不是真正降噪器，用户要求
改用经得起考验的开源成熟方案，并明确：① 后续云对讲需要麦克风采集，AEC 能力必须保留/预留；
② 降噪强度在设置里可调，默认统一。

**方案与实现**：
- 选型 **WebRTC APM**（`webrtc-audio-processing 0.3.1`，BSD-3，Google WebRTC 音频处理模块）。
- 用 NDK r27c + `ndk-build` 将 APM + JNI 封装编译为 `libapm_jni.so`（arm64-v8a，1.64MB），
  新增 `docs/licenses/webrtc-audio-processing-COPYING.txt` 保存 BSD-3 许可原文。
- 新增 `AudioEnhance.kt`：
  - `WebRtcApm`：JNI 桥接（`nativeCreate/Destroy/SetProfile/Reset/Process/AnalyzeReverse`），
    支持任意长度 PCM16 缓冲（原生侧处理不足 10ms 的尾部拼接），内置互斥锁保证播放/设置线程安全；
  - `AudioEnhanceProcessor`：Media3 `BaseAudioProcessor`，六平台统一在 AudioSink 前处理；
    支持 8k/16k/32k/48k（APM 原生帧率），其他采样率安全旁路；原生库加载/创建失败自动旁路；
  - 播放模式（mode=0）：`HighPassFilter + NoiseSuppressor + AGC(kAdaptiveDigital + limiter)`；
  - 采集模式（mode=1，供后续云对讲）：额外启用 `EchoCancellation`，并已提供
    `nativeAnalyzeReverse` 接口，届时把回放 PCM 作为参考信号送入 AEC；
  - `AudioEnhanceRenderersFactory` 替换旧手写 `AudioEnhanceProcessor`/`AudioEnhanceRenderersFactory`。
- 设置档位（六平台统一）：`关闭 / 低 / 中（默认）/ 高`，对应 APM NS `kLow/kModerate/kHigh`
  与不同 AGC target/compression 参数；`AggPrefs` 新增 `audio_enhance_level` 持久化（默认 2=中）。
- UI：聚合监控页顶栏新增设置按钮；全屏直播页顶栏新增设置按钮，播放中切换档位立即生效，
  无需重进页面/重建播放器；日志前缀 `[音频增强]`。
- 修复/说明：APM 0.3.1 支持 8k/16k/32k/48k；若将来出现 44.1k 音源，在 Kotlin 侧旁路或后续
  加 ResamplingAudioProcessor 重采样到 48k；对讲编码在六平台各异，但 AEC/NS/AGC 位于编码前，
  仍可统一复用本模块。

### 仓库同步锚点（v0.3.058 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.058.apk`，sha256 `27F77D72255A2F718902B21F963F1815157E563B5A1700A80F6200A5A67A8681`，95,224,262 字节 |
| aapt 验证 | `versionCode=3058` / `versionName=0.3.058`，已包含 `lib/arm64-v8a/libapm_jni.so` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.28，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（六平台音质/降噪档位切换、设置是否持久化、弱网返回不崩溃、小翼强登验证） |

---

## 2026-12-18 · 🛠 小翼强登验证 + 弱网返回崩溃修复 + 六平台统一音频增强（v0.3.057）

**背景**：三项反馈——① 小翼账号面板退出再登录时因仍有缓存 token 不会走
`loginWithPasswordAndSave`，需删除默认静态 token 强制真机验证 189 账密链路；
② 弱网时卡在「正在获取云端播放地址… / 加载中」阶段返回或直接回桌面会崩溃；
③ 确认 6 平台播放音频有无降噪/人声放大。

**根因与修复**：
- **小翼强制登录**：删除 `AggDefaults.XIAOYI_EHOME_TOKEN` 及 `cred()` 注入；
  `AggPrefs.seedDefaultsIfMissing` 移除补默认 token 逻辑，新增一次性迁移标志
  `xiaoyi_auth_reset_v1`，升级后首次启动清空 XIAOYI 凭据中的
  `ehomeToken/ehomeExpireAt/ehomeRefreshToken/ehomeRefreshExpireAt/ehomeLastFailMs`，
  强制 `XiaoyiAuth.ensureToken()` 走 189 账号密码登录链路。
- **加载中返回崩溃（ANR）**：日志证据显示返回时 `请求停止直播会话` 与 OVT
  `SetShouldReceive` 45s 等待并发，随后进程被杀重启（无 Java 异常栈）。根因是
  5 个 `LiveManager.start()` 在 `synchronized(lock)` 内阻塞执行底层 start，
  `AggLivePlayer`/`AggCoverRefresher` 的 `onDispose` 又在**主线程**调
  `adapter.stopLive()` → `stop()` 阻塞等同一把锁 → 主线程冻结触发 ANR。
  修复：① `onDispose` 的 `stopLive` 改为后台 `liveCleanupScope`（IO）执行，主线程只
  释放 ExoPlayer；② `LaunchedEffect` 单独透传 `CancellationException`；
  ③ Qiaoan/Xiaoyi/Gst/Wosee/Dahua 五个 Manager 改为锁内仅替换 session 引用、
  锁外启动/停止旧会话，Session 增加 `isStopped()`，start 返回后若已取消则清理 session。
- **六平台音频增强**：原仅乔安老款 TUTK 有固定 +24dB 增益，其余无处理。6 平台音频
  来源不同（AAC-ADTS 8k/16k、A-law→AAC、TS 内 AAC/PCM 等），但 ExoPlayer 解码后进入
  `AudioSink` 前统一为 PCM16，因此在同一阶段统一处理、无需分叉：
  新增 `AudioEnhanceProcessor : BaseAudioProcessor`（90Hz 一阶高通 → 300~2800Hz 人声
  频段增强 → 快/慢包络噪声门 → 自适应 AGC 最大 +26dB → int16 限幅）与
  `AudioEnhanceRenderersFactory`，`AggLivePlayer` 六平台统一使用；移除旧
  `PcmGainAudioProcessor`/`GainRenderersFactory`。

### 仓库同步锚点（v0.3.057 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.057.apk`，sha256 `5A8B62EF8B9F7D8D3034ACF2446BA2D556553B255F6DD14A372B2793A0B4AD14`，93,553,021 字节 |
| aapt 验证 | `versionCode=3057` / `versionName=0.3.057` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.27，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（小翼 `[小翼认证]` 189 账密登录；弱网加载中返回/回桌面不崩溃；六平台音频听感） |

---

## 2026-12-18 · ✨ 小翼管家 ehomeToken 自动获取/续期移植（v0.3.056）

**背景**：参考 Python 作者已完成完整账号密码链路（`e189_login.py` + 新版 `ehome_creds.py`），
安卓不再只依赖静态 token。

**改动（v0.3.056）**：
- 新增 `XiaoyiAuth.kt`：
  - 189 账密登录：`encryptConf.do`（RSA 公钥/pre）→ `needcaptcha.do` 风控探测 →
    `oAuth2SdkLoginByPassword.do`（deviceInfo XXTea）→ XXTea 解密 `returnParas`；
  - 续期主链：189 `refreshToken.do`（clientId=8015486604）换 accessToken → 主 API
    `rest/openapi/3.0/user/login`（loginMode=2，AES-ECB-PKCS5 + MD5 签名）校验换 tyToken；
  - 保存 `ehomeToken/ehomeExpireAt/ehomeRefreshToken/ehomeRefreshExpireAt/ehomeLastFailMs`，
    剩余不足 3 天自动续期、失败冷却 10 分钟、refreshToken 临期优先账密重登；
  - 老安装静态 token 首次自动用主 API 补齐 refreshToken 与到期时间。
- 接入：`XiaoyiAdapter.login`（189 账密直登 + 兜底）、`autoLogin`、`XiaoyiLiveSession.start`
  均调用 `XiaoyiAuth.ensureToken()`，日志前缀 `[小翼认证]`。
- 真机日志验证（同日）：`[小翼认证] 已从主 API 补齐 refreshToken（到期=2026-12-28 09:06:40）`，
  证明主 API 签名/AES/解密链路生效并已保存 refreshToken；随后直播正常（ICE 8094ms、READY、
  600 包丢包 0、音频编码 86 帧）。剩余 >3 天未触发 189 刷新，预计 12-25 自动续期。

### 仓库同步锚点（v0.3.056 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.056.apk`，sha256 `DE450BC0DF79B4BC64E77AD79BF3091D018C85CB82905695FFDCE40A1E2C3C7D`，93,553,021 字节 |
| aapt 验证 | `versionCode=3056` / `versionName=0.3.056` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.26，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（升级后查看 `[小翼认证]` 日志：是否补齐 refreshToken/续期成功、直播正常） |

---

## 2026-12-18 · 🏁 小翼管家音视频真机验收通过（v0.3.055）+ ehomeToken 自动获取方向

**验收日志**：`e_appRegister` 200 → 6213 → 6422 → `ICE 打洞结束 connected=true（耗时 8014ms）` →
`音频编码器已启动（A-law→AAC 8000Hz mono）` → `聚合直播首帧已渲染` → `聚合直播状态 READY`；
持续 80s `直播流结束：累计处理 15894 包（丢包=0）`、音频编码累计 637 帧；用户人眼确认音画正常。
进度表小翼管家音视频标记 ✅。

**待优化（非阻塞）**：停流瞬间有一条 `[GST] 音频编码线程异常：null`（停止竞态，可后续清理）；
静态 ehomeToken 约 2026-12-28 09:07 到期，需按下方方向实现账号密码自动获取/续期。

**ehomeToken 方向（给参考 Python 作者）**：
- 现状：安卓/参考均固化 `9015201c…`；AI 侧 `phoneToToken` 的 token 与 ehome `tyToken` 不互通。
- 目标接口：`get_ehome_token(phone, password) -> (tyToken, expiresIn)` 并更新 `ehome_creds.json`。
- 路线：189 通行证 `appConf.do(appId=8015486604)` → `oAuth2SdkLoginByPassword.do`
  （`{NRP}` RSA-2048 加密 userName/password）→ `accountMsg.do` → 主 API
  `/rest/openapi/3.0/user/login`（`xygj_client.py` 签名/AES 已破）→ 响应含 tyToken/tyAtExpiresIn。
- 待补钥匙：`{NRP}` RSA-2048 公钥（APK/189 SDK 提取）、accountMsg 响应 RSA 块私钥（189 SDK native）。

---

## 2026-12-18 · 🐞 小翼管家直播修复续：postSigned 去掉手动 Accept-Encoding 恢复 gzip 解压（v0.3.055）

**节点意义**：v0.3.054 真机 e_appRegister 已从 HTTP 500 变为 HTTP 200（AES 密钥修复生效），
但随即报 `JSONException: Value ... of type java.lang.String cannot be converted to JSONObject`。

**根因**：`XiaoyiCloud.postSigned` 手动设置了 `Accept-Encoding: gzip`，OkHttp 在请求已带该头时
不做透明解压，响应体是原始 gzip 字节（开头 `1f 8b`）；Python requests 会自动解压故参考正常。

**改动（v0.3.055）**：删除手动 `Accept-Encoding: gzip` 头，OkHttp 自动协商并解压 gzip。

### 仓库同步锚点（v0.3.055 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.055.apk`，sha256 `D0A212FD8DF2B6670DC5348B2A1396B56113026B877D0A7C059521277381C88A`，93,536,637 字节 |
| aapt 验证 | `versionCode=3055` / `versionName=0.3.055` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.24，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.055：小翼管家客厅直播取址应继续通过 e_appRegister 并进入 6213/6422/ICE） |

---

## 2026-12-18 · 🐞 小翼管家直播取址 HTTP 500 修复：e_appRegister AES 密钥截断（v0.3.054）

**节点意义**：乔安智联音视频定档后处理下一项——日志发现小翼管家直播取址
`HTTP 500 {"http_code":"error code"}`；本机参考脚本用同一 ehomeToken 实测 6211 成功，
说明不是 token 过期而是安卓端请求构造错误。

**根因**：`XiaoyiLive.kt` 的 `XiaoyiCloud.postSigned` 写成 `val key = secret.copyOfRange(0,16)`，
把 32 字节 `SECRET` 截成了 16 字节；参考 `self_register.py` 为 `AES(SECRET)`（完整 32 字节 AES-256）
且 IV=`SECRET[16:32]`。密钥错误导致网关无法解密 `params`，返回 HTTP 500。

**改动（v0.3.054）**：`key = secret`（完整 32 字节）；重打包上传。

### 仓库同步锚点（v0.3.054 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.054.apk`，sha256 `4790E8F2ED3F6F6506B9B3D2B1E95D19D3DA23649199A0B857A262DD3AA5DAF3`，93,536,637 字节 |
| aapt 验证 | `versionCode=3054` / `versionName=0.3.054` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.23，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.054：点小翼管家客厅，确认直播取址成功并出画面） |

---

## 2026-12-18 · 🏁 乔安智联平台音视频定档锚点（v0.3.053 真机验收）

**定档结论**：乔安智联（老款 TUTK + 新款 OVT/JaRTC）音视频功能经真机验证通过，正式定档。

**日志验收证据（0.3.053 真机）**：
- 新款 OVT 视频：`OVT 音频首帧到达，启用 TS 音频轨` 后首个关键帧 `OVT 编码输出 frames=1 key=true size=23644/55677`，
  `聚合直播首帧已渲染`、`聚合直播状态 READY`，640x360→1920x1080 切换正常，停流累计输出 **625 帧**。
- 新款 OVT 音频：`OVT 音频首帧：ADTS 273B 采样率=16000Hz 声道=1`，`RTP包=707 输出帧=700`，
  `hook[unprotect=3363 pt100=0 入队=656 丢弃=0 首非100PT=125 自动ADTS=656]` —— 实测 Android 端
  OVT 下行音频 RTP PT=**125**（Windows 参考为 100），已通过 ADTS 兜底自动识别，丢弃 0。
- 老款 TUTK：画面 READY + 播放侧 +24dB 增益后有声，用户人眼确认音画均正常。

**定档状态**：
- 进度表：乔安智联音视频单元格标 **✅ 已定档**；消息 🟡 待复验，云对讲/云台 🔴 待开发。
- 典藏文档：`docs/research/聚合监控集成设计.md` v1.22；`docs/聚合监控功能进度表.md` 已记录定档行。
- 远程同步：本条锚点文档提交已推送 GitHub `main`。

---

## 2026-12-18 · 🐞 乔安 OVT 修复 PMT 过早声明音轨致永久缓冲 + 音频 PT 兜底（v0.3.053）

**节点意义**：v0.3.052 真机编码器已正常输出 538 帧（640x360 28 帧 → 1920x1080 508 帧，
SPS/PPS + 首个关键帧正常），但播放器仍「正在缓冲中」——首个 PMT 在音频数据到达前
就声明了 AAC 音轨（`audioHookReady=true`），而 hook `pt100=0` 永远无音频 PES。

**改动（v0.3.053）**：
- OVT 音频轨默认关闭（`muxer.audioEnabled=false`），音频线程提前启动，仅在解析到首个真实
  ADTS 帧时才 `muxer.enableAudio(true)`；无音频时首个 PMT 仅含 H.264，视频可正常起播。
- C hook 对非 PT=100 但载荷含合法 ADTS 帧的 RTP 兜底入队（防 Android 端音频 PT 不同），
  JNI 计数器扩到 6 个，日志新增 `首非100PT=` 与 `自动ADTS=` 诊断。

### 仓库同步锚点（v0.3.053 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.053.apk`，sha256 `D04EAEFAF2873C15BDE00860B284126020C209DDF2BA8679F47A166E4D53127D`，93,536,637 字节 |
| aapt 验证 | `versionCode=3053` / `versionName=0.3.053` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.21，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.053：新款 OVT 画面是否出来、音频日志 PT 值） |

---

## 2026-12-18 · 🎉 乔安新款 OVT 不再崩溃并收到 I420 帧 + 修复编码器零输出（v0.3.052）

**节点意义**：v0.3.051 真机点击新款 OVT **不再崩溃**，StartP2P 约 2 秒成功、`SetShouldReceive` 就绪，
收到 I420 首帧/主码流帧（640x360→1920x1080）并启动 `I420H264Encoder`；但编码器累计输出 0 帧，
播放器一直「正在缓冲中」。

**改动（v0.3.052）**：
- 视频：`I420H264Encoder.encode` 的 `getInputImage` 分支调用 `queueInputBuffer(inIdx, 0, 0, ...)`
  size 传 0 被编码器当作空帧，改为传 `w*h*3/2`（`getInputBuffer` 分支同样兜底传有效长度）。
- 音频：`ovtEnableSpeaker(handle, true)` 开启 SDK 音频 RTP 接收/解密（原先 false 导致 hook 只看到
  视频包 `pt100=0`）；本地放音仍由 TS+ExoPlayer 负责（WebRtcAudioTrack 为无声桩）。
- 诊断：`hook_unprotect` 首次遇到每种 RTP PT 时记录 `OVT RTP 新 PT=<n> len=<n> head=<20B hex>` 到
  `ovt_native_diag.txt`，便于确认 Android 侧音频 PT 是否为 100。

### 仓库同步锚点（v0.3.052 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.052.apk`，sha256 `7835FAE2E7FA2D6223683ACAAEF0F91F54F3CB739B2F74AB56C81497F7002F32`，93,536,637 字节 |
| aapt 验证 | `versionCode=3052` / `versionName=0.3.052` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.20，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.052：新款 OVT 是否出画面+音频） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 WebRtcAudioTrack 缺失方法 getBufferSizeInFrames 等（v0.3.051）

**节点意义**：v0.3.050 致命断言钩子 + 桩类追踪精准定位 OVT 启动失败点——`NativeCapturerObserver`
创建成功后，音频播放轨 JNI 对 `WebRtcAudioTrack` 查 `getBufferSizeInFrames()I` 抛 NoSuchMethodError。

**改动（v0.3.051）**：
- `WebRtcAudioTrack` 补齐 `getBufferSizeInFrames()I`、`getInitialBufferSizeInFrames()I`、
  `getStreamMaxVolume()I`、`getStreamVolume()I`、`setStreamVolume(I)Z` 五个 JNI 查询方法。

### 仓库同步锚点（v0.3.051 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.051.apk`，sha256 `9CF03BE9D138673D1E665F2C30D67419C09E86678AD9AC041E0F072C6E470522`，93,536,637 字节 |
| aapt 验证 | `versionCode=3051` / `versionName=0.3.051` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.19，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.051：点新款 OVT，看是否继续按 RTCFATAL/findclass 推进或已能出画面） |

---

## 2026-12-18 · ✅ 乔安老款 TUTK 音频确认出声 + OVT 启动异常精确定位钩子（v0.3.050）

**节点意义**：v0.3.049 真机确认乔安老款 TUTK 画面+声音均可用（播放侧 +24dB 增益生效）；
新款 OVT 类查找已通过 `NativeCapturerObserver`，但崩溃点从 `class_loader.cc` 移至
`jni_generator_helper.cc` 的 RTC 断言，需要精确定位哪个 JNI 调用抛出 Java 异常。

**改动（v0.3.050）**：
- 进度表：乔安老款 TUTK 音视频状态更新为 **✅ 已打通**（画面 READY + 真机确认有声）。
- OVT 诊断：`qiaoan_jni.cpp` 新增 RTC 致命断言钩子（`sub_b63220` base+0xb63220 16B 跳板），
  追加 `RTCFATAL file=... line=... cond=... a3..a7` 到 `ovt_native_diag.txt`（仅读取 librtcsdk 映射内指针防二次崩溃）；
  新增 `org.webrtc.StubTrace`（ContextUtils 取 filesDir 追加写诊断文件）并在
  JEglBase/EglBase/SurfaceTextureHelper/Camera2Capturer/NativeCapturerObserver 桩方法内埋点，
  下次崩溃日志可直接看到最后成功执行的桩方法与 RTC 断言详情。

### 仓库同步锚点（v0.3.050 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.050.apk`，sha256 `9DA775C03B81BF6E5BAD93EDD5A423409B77ADE8F830AD685FC6F9BDF96A143C`，93,536,637 字节 |
| aapt 验证 | `versionCode=3050` / `versionName=0.3.050` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.18，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.050：老款应有声；新款点 OVT 触发诊断后上传日志，读取 RTCFATAL 与 stub 行） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 NativeCapturerObserver + TUTK 播放侧 +24dB 增益（v0.3.049）

**节点意义**：v0.3.048 真机日志确认老款 TUTK 首个 PMT 含音频轨且 AudioTrack 已激活（READY 时
`isMusicActive` 变 true），但摄像头原生电平极低（ffmpeg 解码实测 max −49.6dB / 均值 −69.6dB）；
新款 OVT 已通过 JEglBase/EglBase/SurfaceTextureHelper/Camera2Capturer，崩溃推进到 `NativeCapturerObserver`。

**改动（v0.3.049）**：
- TUTK 老款音频：新增 `PcmGainAudioProcessor`（BaseAudioProcessor）与 `GainRenderersFactory`，
  仅对乔安老款 TUTK 在 ExoPlayer 音频链路上做 +24dB PCM16 线性放大并限幅，避免低电平听不见；
  其它平台播放器保持原样。
- OVT：新增 `org.webrtc.NativeCapturerObserver`（构造 `(J)V`、实现 `CapturerObserver`
  三回调空实现），proguard `org.webrtc.**` 已覆盖。

### 仓库同步锚点（v0.3.049 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.049.apk`，sha256 `E352B1FFC33226F6E8AC89F73231BD686343C1F5AB331763D13285785B9903AA`，93,536,637 字节 |
| aapt 验证 | `versionCode=3049` / `versionName=0.3.049` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.17，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.049：老款应能听到放大后的声音；新款点 OVT 看是否越过 NativeCapturerObserver 或继续按 `findclass` 补类） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 JEglBase 视频源类链 + TUTK 首 PMT 含音频轨（v0.3.048）

**节点意义**：v0.3.047 真机日志确认老款 TUTK 音频帧已恢复合法 ADTS 且音频帧计数正常，但
ExoPlayer 无声；新款 OVT 已越过 `WebRtcAudioRecord`/`WebRtcAudioTrack`，`ovtInitiate=0`、
`ovtInstallAudioHook=1`，崩溃推进到 `ovtStartP2P` 的 `org/webrtc/JEglBase`。

**改动（v0.3.048）**：
- TUTK 音频无声修复：根因是视频首帧先写入首个 PMT（`audioEnabled=false` 仅视频轨），9ms 后
  音频首帧才动态重发含音频 PMT，ExoPlayer 准备阶段已忽略后补音频轨。改为音频/视频线程并行启动，
  视频首个关键帧起播前最多等待 800ms 至 `tutkAudioReady`（音频线程先 `enableAudio(true)` 再置位），
  首个 PMT 即同时含 H.264+AAC；音频早到帧先缓存 64 帧，起播后立即补写。
- OVT 类链补齐：用 craft-anything 反汇编 `JavaWrapperVideoSourceController` 构造函数确认需
  `JEglBase.create()`、`EglBase.getEglBaseContext()/release()`、
  `SurfaceTextureHelper.create(String,EglBase$Context)/dispose()`、
  `Camera2Capturer` 构造与 initialize/startCapture/stopCapture/changeCaptureFormat/dispose/isScreencast；
  新增 `JEglBase/EglBase/EglBase10/EglBase14/SurfaceTextureHelper/Camera2Capturer/
  CameraVideoCapturer/CapturerObserver/VideoFrame` 最小同签名实现类，proguard 改为
  `-keep class org.webrtc.** { *; }`。

### 仓库同步锚点（v0.3.048 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.048.apk`，sha256 `1B03B79361F818AFE58F4288E043E058952E7BC57BDB2C53D6FC87D5A7C825F4`，93,536,637 字节 |
| aapt 验证 | `versionCode=3048` / `versionName=0.3.048` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.16，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.048：老款球机应出画面+有声；新款点 OVT 看是否越过 JEglBase 链路或继续按 `findclass` 补类） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 WebRtcAudioRecord/Track + TUTK 音频参数错位根治（v0.3.047）

**节点意义**：v0.3.046 真机日志确认 OVT 下一个缺失类为 `org/webrtc/audio/WebRtcAudioRecord`；
老款 TUTK 音频原始包 12B 头 + 非 ADTS 载荷的长期疑团用 craft-anything 反汇编官方 APK 彻底定案——
是 `avRecvAudioData` 参数错位导致 frameInfo 越界覆盖 `abuf` 头部，而不是编码/加密问题。

**改动（v0.3.047）**：
- OVT：新增官方同签名最小实现类 `org/webrtc/audio/WebRtcAudioRecord`（JNI 所需 2 参构造与
  setNativeAudioRecord/initRecording/startRecording/stopRecording/回声消除与降噪查询/静音/设备/校验方法
  + native 声明）与 `org/webrtc/audio/WebRtcAudioTrack`（2 参构造与 setNativeAudioTrack/initPlayout/
  startPlayout/stopPlayout/setSpeakerMute/GetPlayoutUnderrunCount + native 声明），proguard 全量 keep。
- TUTK 音频：反汇编官方 `com.tutk.IOTC.t.run()` 确认官方调用为
  `avRecvAudioData(avIndex, buf, 0x500, frameInfo[24], 0x18, int[1])`；此前 JNI 按
  `(ai, abuf, 4096, &frameNo, 80, ts)` 传参，SDK 会把 24B frameInfo 写到 4B `&frameNo` 并越界覆盖
  紧邻的 `abuf` 头部（前 12B 为 frameInfo 残留，其后是被截头的 AAC 载荷）。`qiaoan_jni.cpp` 改为
  官方参数序 `(ai, abuf, 4096, frameInfo[24], 24, &frameNo)`（`fn_av_recv_audio` 签名同步改正），
  重编 `libqiaoan_jni.so`；`abuf` 从 0 字节即为 AAC-ADTS 真帧，既有扫描与写 TS 链路直接生效。

### 仓库同步锚点（v0.3.047 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.047.apk`，sha256 `E84925CDDF2043D067164C656AD8586CF974DCF902F1ABB627AB94863684D174`，93,536,637 字节 |
| aapt 验证 | `versionCode=3047` / `versionName=0.3.047` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.15，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.047：老款球机应出画面+有声；新款点 OVT 看是否越过音频类或继续按 `findclass` 补类） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 WebRtcAudioManager + TUTK 大音频包采集（v0.3.046）

**节点意义**：v0.3.045 类名追踪确认 `ApplicationContextProvider` 已通过，下一缺失类为
`org/webrtc/audio/WebRtcAudioManager`（SDK 取 AudioManager/采样率/缓冲参数）；TUTK 音频前 3 包均为
13B（12B 头 + 1B 载荷），需采集大包判断真实音频编码。

**改动（v0.3.046）**：
- OVT：新增官方同签名 `org/webrtc/audio/WebRtcAudioManager`（`getAudioManager` / `getInputBufferSize` /
  `getOutputBufferSize` / `getSampleRate` / `isLowLatencyInputSupported` / `isLowLatencyOutputSupported`），
  proguard keep。
- TUTK 音频：改为记录前 5 个 `len > 16` 的大音频包完整 hex（≤640B），跳过 13B 小包；结合本机 ffmpeg
  验证载荷是否原始 AAC（自封 ADTS）。

### 仓库同步锚点（v0.3.046 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.046.apk`，sha256 `E387B390D845289C72F7B31DA9F5609470B2D95ADBC0EC8457A21885BDD459F3`，93,536,633 字节 |
| aapt 验证 | `versionCode=3046` / `versionName=0.3.046` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.14，SSOT）；`docs/聚合监控功能进度表.md` 已更新记录 |
| 真机装机 | 待用户真机验证（检查更新 v0.3.046 后点 OVT 触发类名诊断；TUTK 打开球机 10s 采集大音频包） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 ApplicationContextProvider + TUTK 音频三包 hex + 功能进度表（v0.3.045）

**节点意义**：v0.3.044 类加载追踪钩子命中 OVT 缺失类 `org/webrtc/ApplicationContextProvider`；
TUTK 音频原始包确认 8B 头（4B 零 + 4B Unix 秒时间戳）+ 非 ADTS 载荷；同步建立六平台功能进度台账。

**改动（v0.3.045）**：
- OVT：新增官方同款 `org/webrtc/ApplicationContextProvider`（静态 `getApplicationContext()` 委托
  `ContextUtils.getApplicationContext()`），proguard keep。
- TUTK 音频：改为记录前 3 个原始包的完整 hex（最多 640B），供本机 ffmpeg 验证 8B 头后是否为原始 AAC
  （若成立则自封 ADTS 写入 TS）；当前仍保持音频轨关闭以保证画面。
- 文档：新建 [聚合监控功能进度表.md](聚合监控功能进度表.md)（六平台 × 音视频/消息/云对讲/云台控制
  状态表 + 参考 Python 客户端原表基线 + 逐版本更新记录），并在 docs/INDEX.md 登记。

### 仓库同步锚点（v0.3.045 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.045.apk`，sha256 `41EA0A40862465A29E3AAD21F0361323D15A3769AAB628F04C71405D74274986`，93,536,578 字节 |
| aapt 验证 | `versionCode=3045` / `versionName=0.3.045` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.13，SSOT）；`docs/聚合监控功能进度表.md`（新增台账） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.045 后点 OVT 触发类名诊断；TUTK 打开球机约 10s 采集 3 个完整音频包） |

---

## 2026-12-18 · 🐞 乔安 TUTK 音频首包完整诊断 + OVT 类加载追踪钩子（v0.3.044）

**节点意义**：v0.3.043 真机验证 TUTK 球机/枪机均 **READY 出画面**（H.264 AUD 方案生效）；但同时确认
**TUTK 音频仍不正常**（`音频帧=0`、原始包 8B 头+非 ADTS 载荷）。OVT 补 ContextUtils 后继续崩溃，
信号现场推进到 `class_loader.cc` 的 `!env->ExceptionCheck()`。

**改动（v0.3.044）**：
- OVT：在 `librtcsdk` 的 `FindClassFromClassLoader`（0x105e4e0）入口写 16B 绝对跳转，裸汇编跳板
  保存 `x0~x8/x30` → 记录类名到 `ovt_native_diag.txt` → 执行被覆盖 4 条原指令 → 跳回 +16；
  下次崩溃诊断即可直接看到缺失的 Java 类名（`findclass xxx`）。
- TUTK 音频：首个原始包改为输出完整 hex（最多 512B）并统计 `音频原始包=N`；暂不启用音频轨以保视频。

### 仓库同步锚点（v0.3.044 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.044.apk`，sha256 `DC823F338C214311495513570FEA538E811F0D3234D189384E2DA2042AFFF53C`，93,536,578 字节 |
| aapt 验证 | `versionCode=3044` / `versionName=0.3.044` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.12，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.044 后点 OVT 触发类名诊断；TUTK 保持验证画面） |

---

## 2026-12-18 · 🐞 乔安 OVT 补 ContextUtils 修复 InitAndroid 崩溃 + TUTK H.264 AUD（v0.3.043）

**节点意义**：v0.3.042 信号现场日志（`CRASH sig=6`，x22 指向 `helpers_android.cc`）反汇编定位到
`qax::jni::InitAndroid`（0xcb405c）内部 `FindClass("org/webrtc/ContextUtils")` 失败触发 RTC_CHECK 致命中止。

**修复（v0.3.043）**：
- 新增官方同签名 `org/webrtc/ContextUtils`（`initialize(Context)` / `getApplicationContext()`），
  `proguard-rules.pro` keep；SDK 通过 JNI 调用 `ContextUtils.initialize(context)` 传入应用 Context。
- TUTK 视频：`GstTsMuxer.writeVideo` 在 `videoH264=true` 时每帧 PES 负载前插入 AUD NAL
  `00 00 00 01 09 F0`，帮助 ExoPlayer H264Reader 正常切分访问单元（v0.3.042 已收 415 帧合法
  Annex-B H.264 但 ExoPlayer 一直 BUFFERING）。

### 仓库同步锚点（v0.3.043 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.043.apk`，sha256 `A63A955A7BB4807DB5D90708A0197451F8FAD20D22D315CC4150AE664DD776A3`，93,536,578 字节 |
| aapt 验证 | `versionCode=3043` / `versionName=0.3.043` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.11，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.043 后重试乔安新款/老款） |

---

## 2026-12-18 · 🐞 乔安 OVT 崩溃信号级诊断 + TUTK 视频裁剪/音频 ADTS 扫描（v0.3.042）

**节点意义**：v0.3.041 原生诊断确认 OVT 工厂钩子已成功安装但**未被调用**（`initiate begin` 后无
`hook_enc/hook_dec`），崩溃在 ClientApp::Initiate 进入 PeerClientFactory 工厂创建之前；同时 TUTK
已恢复 227 帧视频（首帧 key=true 83378B）但仍 BUFFERING，音频首包头部非 ADTS 同步（len=199）。

**修复与诊断（v0.3.042）**：
- OVT：`qiaoan_jni.cpp` 在 `ovtInitiate` 安装致命信号处理器（SIGSEGV/SIGBUS/SIGILL/SIGABRT/SIGFPE），
  把 `si_addr / pc / pc_off(librtcsdk 相对偏移) / lr / sp / x0/x1/x19~x22` 写入 `ovt_native_diag.txt`
  后恢复默认处理并重新触发，供下次启动 CrashReporter 上传云端，精确定位崩溃指令。
- 从官方 APK 提取 `assets/https/qacloud_client.cer` 为 App 资产 `qiaoan_qacloud_client.cer`，
  OVT 启动时落到 `XQSdkCer/qacloud_client.cer`（官方 CertHelper 合并证书目录需要）。
- TUTK：视频帧先裁剪到首个 Annex-B 起始码再写入 TS，首帧日志增加 head 十六进制；音频改为
  全包扫描 `FF F1/F9` ADTS 同步字解析（兼容帧前头部），首包日志输出 48B 十六进制与 `adtsSync` 下标。

### 仓库同步锚点（v0.3.042 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.042.apk`，sha256 `3D0553B5D3C3CDF31573A799563408F8C12552DF320A9BBF23BDAD156BE9B4C1`，93,536,578 字节 |
| aapt 验证 | `versionCode=3042` / `versionName=0.3.042` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.10，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.042 后重试乔安新款/老款） |

---

## 2026-12-18 · 🐞 乔安 TUTK 恢复双通道同开 + OVT 钩子 W^X/原生诊断（v0.3.041）

**节点意义**：v0.3.040 日志确认 OVT 崩溃仍在 `ovtInitiate`（RtcForappInitiate）内，怀疑 Android SELinux
拒绝 RWX 匿名映射导致工厂钩子未安装；老款 TUTK 持续 `-20012` 无帧，对照参考 puller 发现双镜头机必须
同会话打开 ch0+ch1（上次改成单开导致设备不推流）。

**修复（v0.3.041）**：
- OVT 钩子 `qiaoan_jni.cpp`：跳板改 `mmap(RW)` 写完代码再 `mprotect(RX)`；代码页优先 RWX、失败回退 RW 再恢复 RX；
  新增 `<filesDir>/qiaoan_ovt/ovt_native_diag.txt` 原生诊断（记录 prepare、工厂钩子安装结果/是否被调用、
  RtcForappInitiate 返回、音频 hook 结果），由 `CrashReporter.install` 下次启动读取写入 DiagLog 并上传云端。
- TUTK `QiaoanLive.kt`：恢复双镜头（deviceId 含 `#`）同时打开 ch0+ch1（ch0 先），选定通道写 TS、
  另一路仅排空收帧；单镜头仅 ch0；ch0 首帧到达后再启动音频接收线程，避免干扰视频收帧。

### 仓库同步锚点（v0.3.041 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.041.apk`，sha256 `F274C22CE888948375997425B4FCCA608229597FE96DFB9F9BC4AB1864A83776`，93,535,668 字节 |
| aapt 验证 | `versionCode=3041` / `versionName=0.3.041` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.9，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.041 后重试乔安新款/老款） |

---

## 2026-12-18 · 🐞 乔安 OVT 原生工厂钩子绕过 WebRTC Java 层 + TUTK 线程时序（v0.3.040）

**节点意义**：v0.3.039 真机日志显示 OVT 已通过 `libja-rtc.so` 加载（WebRtcClassLoader 生效），崩溃点推进到
`ovtInit` 内部；反汇编定位为 `RtcForappInitiate` 内 `WrapperCreateEncoderFactory/DecoderFactory` 要加载
`org/webrtc/DefaultVideoEncoderFactory` 等 Java 类（App 无 WebRTC Java 层）。本次用原生工厂钩子绕过。

**OVT 修复（`qiaoan_jni.cpp` + `QiaoanNative.kt` + `QiaoanLive.kt`）**：
- 反汇编确认：`WrapperCreateEncoderFactory`(0x6408d0) / `WrapperCreateDecoderFactory`(0x640a20) 的返回值通过
  隐藏 x8 指针回写 8 字节工厂指针；librtcsdk 自带原生 `Java_org_webrtc_SoftwareVideoEncoderFactory_nativeCreateFactory`
  返回 `webrtc::BuiltinVideoEncoderFactory`（实现 webrtc::VideoEncoderFactory，含 OpenH264/VP8/VP9/FFmpegH265），
  `Java_org_webrtc_SoftwareVideoDecoderFactory_nativeCreateFactory` 返回 `webrtc::InternalDecoderFactory`。
- 在两个工厂函数入口写 16 字节绝对跳转桩（`ldr x16,#8; br x16; .quad island`），跳板 `mov x0,x8` 后跳 C 钩子，
  直接把原生软件工厂指针写回隐藏返回位置，彻底绕过 `org/webrtc/DefaultVideo*Factory` Java 类。
- OVT 初始化拆成 4 个 JNI 步骤并逐级 `DiagLog + flushToFile`：`ovtPrepare(certDir,logDir)`（配置+回调表）→
  `ovtInitiate(context)`（装工厂钩子 + 调 `RtcForappInitiate`）→ `ovtSetLogLevel(1)` → `ovtInstallAudioHook()`；
  去掉显式 `QaWakeupGlobalInit`（由 `ClientApp::Initiate` 内部用正确 0x208 配置调用）。

**TUTK 修复（`QiaoanLive.kt`）**：
- v0.3.039 日志显示单通道启动后 13 秒零帧（无错误日志）；改为视频线程先启动（对齐参考 puller），
  首个视频帧到达后再启动音频接收线程（避免 `avRecvAudioData` 先于视频收帧干扰 AVAPI），补 5 秒无帧轮询日志
  （输出最近一次返回码），视频轨依然优先播放。

### 仓库同步锚点（v0.3.040 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.040.apk`，sha256 `2129E198EF4BCAFC196CF78BDCFC86C49A23FDCC03660B954007BBC093B4C55A`，93,535,668 字节 |
| aapt 验证 | `versionCode=3040` / `versionName=0.3.040` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.8，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.040 后重试乔安新款/老款） |

---

## 2026-12-18 · 🐞 修复乔安 OVT 加载崩溃（WebRtcClassLoader）+ TUTK 缓冲/音频轨（v0.3.039）

**节点意义**：v0.3.038 真机验证：老款 TUTK 已成功连接出 800 帧视频（但音频=0、ExoPlayer 停在 BUFFERING），
新款 OVT 精确崩溃在 `正在加载原生库 libja-rtc.so ...`。本次分别定位两条链路根因并修复。

**新款 OVT（`org.webrtc.WebRtcClassLoader`）**：
- 云端同步日志显示 OVT 已通过 `librtcsdk.so` 加载，停在 `libja-rtc.so` 加载；其 JNI_OnLoad 调
  `qax::jni::InitGlobalJniVariables`（0x590f90→0x105e27c），内部 `FindClass("org/webrtc/WebRtcClassLoader")`
  失败后走原生 fatal 分支导致崩溃。
- 新增与官方 APK 同签名的 `org/webrtc/WebRtcClassLoader`（`public static Object getClassLoader()` 返回
  应用 ClassLoader），`proguard-rules.pro` 增加 keep 规则；`librtcsdk` 后续缓存 `java/lang/ClassLoader.loadClass`。

**老款 TUTK（`QiaoanLive.kt` + `GstTsMuxer`）**：
- 双镜头设备仅打开当前选定通道（`#0`/`#1` 单开），避免同时开两路 AV 会话冲突导致音频无数据。
- 音频轨默认不写进 PMT，等首个有效 ADTS 帧到达再 `muxer.enableAudio(true)`（已开始时强制重发 PAT/PMT），
  避免“PMT 声明音频但无音频包”导致 ExoPlayer 永久 BUFFERING。
- `avRecvFrameData2/avRecvAudioData` 的 `-20012` 按「暂无数据」静默 4ms 重试（原每帧刷一条警告造成日志刷屏），
  其他错误 5 秒限频告警；补 66336/511/768 返回值与首个音频原始包 hex 日志。

### 仓库同步锚点（v0.3.039 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.039.apk`，sha256 `60A2DC2ECAF2857D5BE9B75CA38020FDE78EEBADC345F70EFED2D9FF56FC83D2`，93,519,280 字节 |
| aapt 验证 | `versionCode=3039` / `versionName=0.3.039` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.7，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.039 后重试乔安新款/老款） |

---

## 2026-12-18 · 🐞 修复乔安新旧机型点击崩溃：JNI 依赖缺失 + 分层加载（v0.3.038）

**节点意义**：v0.3.037 真机复测乔安新旧机型点击仍崩溃；云端日志（触发 upload_log 后）显示 `0.3.037` 下
每次点击均停在 `[乔安智联] 启动实时观看` 后无任何后续日志、无 Java `Crash` 上报，进程 ~4 秒后离线重启。
排查发现 `libqiaoan_jni.so` 动态依赖了未打包的 `libc++_shared.so`，且两条链路共用一次性全量加载。

**问题与修复（v0.3.038）**：
- `libqiaoan_jni.so` 此前用 `clang++` 默认链接 `libc++_shared.so`，APK 未打包该库导致 `System.loadLibrary("qiaoan_jni")` 失败；
  改为 `-static-libstdc++` 重新编译，`NEEDED` 仅剩 `liblog/libdl/libm/libc`（不再依赖 `libc++_shared.so`）。
- `QiaoanNative` 原生库加载拆分为 `ensureTutkLoaded()`（TUTK 三库+json-c）/ `ensureOvtLoaded()`（rtcsdk+ja-rtc）/
  `ensureJniLoaded()`，避免某一套 SDK 加载问题波及另一条链路；每个库加载前后 `DiagLog + flushToFile()` 同步落盘。
- `QiaoanLiveSession.start()` 改为先完成 `liveParams` 日志再按 `p2pType` 加载对应原生库，并补 `tutkInit`/`ovtInit`/
  `ovtStartP2P` 调用前后同步日志，若仍崩溃可在云端直接定位到最后一条日志。`start()` 捕获 `Throwable` 记录异常后重抛。

### 仓库同步锚点（v0.3.038 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道） |
| 更新通道产物（mbh） | `bridge-v0.3.038.apk`，sha256 `9BC036DAE3FA23B300B4D08D64EBF3E6A07CCD644AEEB0BF1DC5A648472C72BE`，93,519,280 字节 |
| aapt 验证 | `versionCode=3038` / `versionName=0.3.038` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.6，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.038 后重试乔安新旧机型卡片） |

---

## 2026-12-18 · 🐞 修复乔安 OVT 点击崩溃 + Wosee日志复核（v0.3.037）

**节点意义**：v0.3.036 真机验证暴露乔安 OVT 新款点击卡片即原生崩溃；经云端日志 + 官方 Android arm64 库
反汇编定位为 `RtcForappInitiate` 参数签名与 Windows 版不同（Android 为 5 参），本次修复并复核Wosee播放链路。

**问题排查（云端日志实证）**：
- 08:08:38 点击乔安 OVT 卡片（`0VTDTO0STH0NGN4RY11B`，型号 `JA-J12`）→ 08:08:42 设备离线/进程重启（`version=0.3.036`），无 Java `Crash` 上报，判定为原生 SIGSEGV。
- 反汇编 Android `librtcsdk.so` 的 `RtcForappInitiate`（0x590fe0）与官方 `libja-rtc.so` 的 `rtcInitiate`（0x80f8）：
  Android arm64 签名为 **5 参** `(JavaVM* vm, jobject Context, RtcInitArgs*, RtcEventCb*, void* ctx)`；
  旧封装沿用 Windows 3 参 `(cfg, cbs, 0x0BADF00D)`，SDK 把 `0x0BADF00D` 当配置指针解引用直接崩溃。
- 同步复核 Android `_RtcInitArgs`（0x534）与 `_RtcConnectArgs`（0x4A0）字段偏移、21 槽回调表：
  slot[8]=onReceiveFrame 与 `RtcVideoFrame` 布局（width/height/Y/U/V 指针与 stride）均与现实现一致。

**修复内容（v0.3.037）**：
- `qiaoan_jni.cpp`：`fn_ovt_initiate` 改 5 参；`ovtInit` 新增 `Context` 入参，`env->GetJavaVM` 取 JavaVM，
  调用 `RtcForappInitiate(vm, context, cfg, g_cbs, nullptr)`；按 Android 默认补齐配置字段
  `log_enable_console=1 / enable_ulpfec=1 / fec_rate=80 / max_fec_frames=4 / disable_lan_detect=0` 等。
- `QiaoanNative.kt` / `QiaoanLive.kt`：`ovtInit(context, certDir, logDir)` 透传应用 Context。
- Wosee日志复核：07:29 与 08:08 两次播放均为**直连成功**（`对称NAT=false`，`通道=direct`，
  首帧渲染 READY，视频包 547/163、音频包 829/282），`relay 兜底`未触发（当前网络为锥型 NAT，直连即可）。

### 仓库同步锚点（v0.3.037 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，含修复源码、JNI 库与文档） |
| 更新通道产物（mbh） | `bridge-v0.3.037.apk`，sha256 `91D177332CD491D69468985015811A5AB6A9646AAB3EE35B11EEF5AB52D76FA6`，93,502,900 字节 |
| aapt 验证 | `versionCode=3037` / `versionName=0.3.037` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.5，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.037 后重试乔安 OVT 卡片） |

---

## 2026-12-18 · 🔧 聚合监控兜底补齐：Wosee relay + 乔安 OVT 音频（v0.3.036）

**节点意义**：补上 v0.3.035 首版两处已知限制——魔百盒等对称 NAT 下Wosee直连打洞失败时自动走 cs2pppp
relay 兜底；乔安 OVT 新款从「仅视频」升级为视频 + AAC 音频。小翼管家 ehomeToken 经核对参考客户端
同样没有账号密码自动续期（仅 tyToken 可切），按用户决定跳过。

**Wosee cs2pppp relay 兜底（`WoseeLive.kt`）**：
- `WoseeUdpClient` 增加 `openAny(directMs=6000, relayMs=25000)`：先走原直连打洞（含对称 NAT 端口预测），
  失败后自动转 relay 路径；记录 `via`（direct/relay）与 `loopback`。
- 移植 `cs2pppp_src/session.py`：HELLO 取公网映射 → P2P_REQ 唤醒设备 → LIST_REQ1/LIST_REQ 获取 relay 列表
  → 逐个 relay 发 RLY_HELLO/RLY_PORT 取 magic+aport → 向目录发 RLY_REQ（含 aport 变体）→ 等 RLY_REQ_ACK 与
  RLY_RDY → client/loopback 两阶段 RLY_PKT 探测 → relay 对端握手收敛（RLY_RDY/P2P_RDY/PUNCH_PKT/加密
  REPORT_SESSION_RDY/ALIVE 8 连发，6 秒收敛并识别自己 marker 的 loopback 回声）。
- 新增资产 `app/src/main/assets/wosee_prop_table.bin`（256B，来自参考 `docs/爱国者/prop_table.bin`），
  实现 `prop_select4key/prop_enc/prop_dec` 与 `REPORT_SESSION_RDY(0xF9)` 加密；relay 会话跳过直连 `hello()`。
- 失败时明确报错：`Wosee P2P 建链失败：全部 relay 建链失败…` 或 `relay 会话是回声（loopback），非真实设备会话`。

**乔安 OVT 音频（`qiaoan_jni.cpp` + `QiaoanLive.kt` + `GstLive.kt`）**：
- 反汇编 Android arm64 `librtcsdk.so` 定位 SRTP 音频的解密出口：`0xed15b4` 内 `0xed1720: bl 0xed4e1c`
  （`SrtpSession::UnprotectRtp(this, data, len, &outlen)`，内部 `0xedb2fc → srtp_unprotect` 原地解密并
  回写 `*outlen`）。native 在 `ovtInit` 时校验指令字 `0x94000DBF`，在目标 ±120MB 内 mmap 一页 RX 跳板，
  把该 `bl` 改指 `hook_unprotect`；包装函数先调原函数，成功（返回非 0）后读 `*outlen`，筛 `data[1]&0x7F==100`
  的 RTP 包拷入 256 槽环形队列（JNI 暴露 `ovtReadAudioRtp/ovtAudioHookReady/ovtAudioHookCounters`）。
- `QiaoanLiveSession` OVT 分支：`ovtInit` 后即按 hook 就绪决定 `muxer.audioEnabled`（确保首帧写入前 PMT 就带
  AAC 音轨）；新增 `ovtAudioLoop` 线程轮询 RTP 包，按 RTP seq（大端 16bit 回绕比较）排序去重、64 包/300ms
  超时跳洞，从 offset≥12 找 ADTS 同步字 `FF F1/F9` 解析帧长提取完整 ADTS；按 ADTS 采样率索引计算
  `frameTicks = 1024*90000/sr`（16kHz 为 5760），`GstTsMuxer.writeAudioAdts` 增加 `frameTicks` 参数
  （默认仍 11520，兼容现有 8kHz 链路）。
- 诊断日志：`QiaoanJNI` 记录 hook 安装/失败原因；`聚合监控[乔安]` 每 5 秒输出 RTP 包数、输出帧数与 hook
  计数（unprotect/pt100/入队/丢弃）。

**关键经验沉淀**：
- **对称 NAT 场景下直连打洞必败是物理限制**：官方 App 靠 directory relay 兜底；relay 协议不仅需要
  RLY_REQ/RLY_PKT 建立通道，还必须在成功后完成加密 REPORT_SESSION_RDY + ALIVE 收敛，否则设备不回媒体流。
- **Android arm64 原生库 hook 可用「同签名 call 点替换 + 近地址跳板」**：目标 CE 库内函数参数签名与 Windows
  32 位不同（本处 UnprotectRtp 为 4 参）；只需替换单个 `bl` 指令并保留原函数包装调用，即可规避 PAC 返回地址
  覆盖问题，同时用 `mprotect` 临时 RWX + `__builtin___clear_cache` 完成自修改代码。
- **OVT 音频在 SDK 内是半成品**：WebRTC 已解密但 AAC→NetEq 输出未接线，必须从 SRTP 出口抓 PT=100 明文并
  自行按 seq 排序提取 ADTS；采样率步长必须按 ADTS 头实际值算，不能沿用 8kHz 固定 11520 tick。

### 仓库同步锚点（v0.3.036 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，含全部源码、arm64 原生库、prop_table 资产与文档） |
| 更新通道产物（mbh） | `bridge-v0.3.036.apk`，sha256 `2952C09BFA5C79529D543250C7408407FF12B5C81E07CF8B4C1B484C6F400AEB`，93,502,896 字节 |
| aapt 验证 | `versionCode=3036` / `versionName=0.3.036` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（v1.4，SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.036 后验证Wosee relay / 乔安 OVT 音频） |

---

## 2026-12-18 · 📹 聚合监控六平台直播全接入（v0.3.035）

**节点意义**：聚合监控完成参考 Python 客户端全平台对照——六平台实时观看全部接入（千里眼、和家亲老款+GST、
小翼管家、Wosee、大华云联、乔安智联），设备卡片交互/布局与参考客户端对齐，并首次将乔安官方 arm64
原生 SDK 通过自研 JNI 桥接纳入 Android 客户端。

**设备卡片与昵称对齐（v0.3.035）**：
- 卡片封面左上角新增刷新按钮（在线显示；透明抓帧刷新单台封面）；封面左下角新增时间角标
  （近 5 分钟绿色「实时画面 HH:mm:ss」，否则「上次画面 MM-dd HH:mm:ss」）。
- 平台名从封面左上移至封面下方信息行：`平台简称角标 + 昵称/原名 + ● 在线/● 离线`，移除卡片型号行。
- 内置参考客户端 `nicknames.json` 当前映射（大华 3、乔安 3、小翼 1、千里眼 1、和家亲 2），首次自动补缺失，
  不覆盖用户自定义；消息列表/详情同步应用昵称。

**新增四平台实时观看（v0.3.035）**：
- **小翼管家**（`XiaoyiLive.kt`）：自签注册 6210→6213 信令→6415 P2P→TURN Allocate/SRFLX/CreatePermission→
  6422/6424 SDP/媒体密钥→ICE 打洞→5010 媒体解密（AES/参数集缓存/首 IDR 对齐/音频 320B 块）→
  HEVC AnnexB AU 组装 + G.711A→MediaCodec AAC→本地 TS；默认凭据补齐 `ehomeToken`（参考当前值 2026-12-28 到期）。
- **Wosee**（`WoseeLive.kt`）：`/v2/device/connection` XOR 解密密钥/ppcs.p2pid→PPCS UDP HELLO/P2P_REQ/
  PUNCH_TO/顺序型对称 NAT 端口预测→32770 登录/768/511→DRW 收包 20ms 批量 ACK + ALIVE + 帧重组/音频重组→TS。
  当前仅直连打洞，随机端口对称 NAT 无 relay 兜底（日志会明确提示）。
- **大华云联**（`DahuaLive.kt`）：St_ 票据缓存/失败重登→乐橙开放平台 getRtspUrl（HMAC-SHA256 信封）→
  媒体节点伪 RTSP（PLAY `&method=0`、10 秒 `&method=2` 保活、剥离穿插 HTTP 头）→`$` 交织 RTP→DHAV 帧重组→
  I 帧 0x95 密区 + 音频 AES-128-ECB 解密→TS；无音频设备 2 秒后 G.711A 静音兜底。
- **乔安智联（arm64 JNI）**：
  - 新增 `app/src/main/cpp/qiaoan_jni.cpp`，NDK r27c 编译 `libqiaoan_jni.so`；官方 arm64 库纳入
    `app/src/main/jniLibs/arm64-v8a/`：TUTK `libTUTKGlobalAPIsT/libIOTCAPIsT/libAVAPIsT/libjson-c`、
    JaRTC `librtcsdk/libja-rtc`；TUTK license 放 `assets/qiaoan_tutk_license.key`。
  - TUTK 老款（`QiaoanLive.kt`）：4 次重试连接→双镜头自动开 ch0+ch1→66336→511→768→H.264 直写 TS +
    ch0 AAC-ADTS 拆帧写 TS→停止 769→767→关通道/会话。
  - JaRTC/OVT 新款：0x534 配置 + 21 槽回调表（槽 8 按反汇编确认的 arm64 `RtcVideoFrame` 布局拷贝 I420）→
    StartP2P/SetShouldReceive→START→STOP→SET_STREAM→START 切主码流→MediaCodec I420→H.264（AVCC 自动转
    AnnexB、SPS/PPS 随关键帧下发、分辨率变化重建编码器）→TS。当前 OVT 仅视频（音频需另行研究 SDK 接口）。
  - `GstTsMuxer` 支持 `videoH264` 模式（PMT H.264 0x1B），原 HEVC 路径不变。

**关键经验沉淀**：
- **Android arm64 结构体布局必须按 64 位指针重算**：TUTK `InConfig` 指针字段在 arm64 下自然为 64B；OVT
  `RtcVideoFrame` 需从 `libja-rtc.so` 的 `onReceiveFrame` 反汇编确认为 width/height + Y/U/V 指针（+8/+24/+40）
  与 stride（+16/+32/+48），不能照搬 32 位 Windows ctypes 布局。
- **TUTK 双镜头设备要求主通道先开**：ch0 必须先 open+START，再开 ch1；停止必须按 769→767→关通道顺序。
- **OVT 切主码流必须 STOP→SET_STREAM→START**，直接发 66336 不生效；H264 MediaCodec 输出需兼容 AVCC/AnnexB。
- **JNI 大帧接收避免逐次拷贝**：TUTK 收帧在原生侧维护每通道 4MB 缓冲，按实际长度回填 Java byte[]。

### 仓库同步锚点（v0.3.035 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，含全部源码、arm64 原生库、license 资产与文档） |
| 更新通道产物（mbh） | `bridge-v0.3.035.apk`，sha256 `2EB5E602A24C3E940CA6BBB8FCCF276465C657AA099B51F12D96AEAA8961D888`，93,502,523 字节 |
| aapt 验证 | `versionCode=3035` / `versionName=0.3.035` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.035 后逐平台测试六平台直播与卡片样式） |

---

## 2026-12-17 · 📹 聚合监控落地与完善（v0.3.033~034）

**节点意义**：主页顶部新增独立「聚合监控」页（与旧「监控」页**完全无关**，旧页代码/配置零改动），
对照参考项目 `O:\pythonWork\NVR\client` 六平台聚合客户端完成账号、设备、告警与实时观看移植；
v0.3.034 补齐和家亲新款 GST-G360-CM 直播/告警/缩略图、设备卡片交互与全链路诊断日志。

**v0.3.033 · 聚合监控独立页首包（根治）**：
- 新增 `app/.../aggmonitor/` 包与主页顶部 Tab（id=9，默认排在「监控」后，旧排序自动迁移）：
  六平台账号登录/自动登录/设备列表（Wosee、大华云联、小翼管家、乔安智联、和家亲、千里眼）；
- 五平台告警消息（SQLite 幂等落库 + 增量水位线 + 筛选 + 缩略图缓存；千里眼按免费原则不接告警）；
- 实时观看：千里眼 relay RTSP（Media3 RTSP TCP）、和家亲老款 HTTP MPEG-TS；
- 直播首帧抓取保存为设备封面并回填卡片。

**v0.3.034 · 聚合监控完善 + GST 新款完整移植（根治）**：
- **默认账号**：`AggDefaults` 内置六平台默认账号密码，首次启动预置并自动登录/登录框预填（含小翼管家 `Wzs951753+`）；
  顶部平台筛选芯片登录成功后显示平台色浅底 + 描边 + ✓ 高亮。
- **卡片交互**：长按设备卡片弹出对齐参考 `contextMenuEvent` 的菜单（刷新状态/查看封面/大华 Web 管理页说明/
  千里眼获取 RTSP/设备信息与凭证/设置昵称/显示实际名称）；在线绿色描边、离线灰框+封面遮罩+最后离线时间差异化。
- **日志**：全链路 `DiagLog`（`聚合监控` / `聚合监控[HTTP]` / `聚合监控[GST]`），HTTP 查询参数脱敏。
- **和家亲 GST-G360-CM**：
  - 新包 `GstProtocol/GstCloud/GstLive/GstSdThumbnail`：nhe oauth token 缓存/续期/third-auth、
    relay TLS 登录 + StartLive + 15s Ping、MediaPackage 解析、自研 MPEG-TS 复用（PAT/PMT/PCR/PES）、
    A-law→PCM→MediaCodec AAC→ADTS、本地 `127.0.0.1` HTTP TS → ExoPlayer；
  - 告警改走 nhe `recently/list` + `timeline/event/list` 补齐真实时长；
  - 缩略图走 relay SD 远程回放（ClientCmd type=1 → 收帧到目标时间 → type=2 停播排空）+
    MediaCodec HEVC 解码 + ImageReader→JPEG（替代 PC 端 ffmpeg），全局串行 + 5 分钟失败负缓存；
  - 修复点击「智能摄像头-2」误走 komect `getCameraRegionInfo` 报 `BIND_RELATION_IS_NOT_EXIST`（GST 不走该链）。

**关键经验沉淀**：
- **GST 新款与老款是两套链路，不能只看设备名**：GST-G360-CM 在 komect 区域接口会报 `9207 BIND_RELATION_IS_NOT_EXIST`，
  必须按型号/SN 分流到 relay + nhe 栈；设备列表来自 andlink，真实在线/型号以 andlink 字段为准。
- **自研 MPEG-TS 必须音视频统一 PTS 基准**：relay `f6` 毫秒时间戳为同一时钟；AAC 有 1024 样本编码前置延迟，
  音频首帧 PTS 需补偿一帧，否则音画越播越不同步；PAT/PMT 每 0.5s 重发保证后接入播放器拿到节目表。
- **Android 无 ffmpeg 的等价替代**：A-law 编码用 MediaCodec AAC-LC + 手拼 ADTS；HEVC 缩略图用 MediaCodec 解码 +
  ImageReader YUV_420_888→NV21→JPEG；编码器/解码器失败要能自动降级并打日志。
- **relay SD 回放并发会被拒**：同一设备必须串行（全局锁），停止后发送 type=2 并排空残留包，否则下次 `start_play:false`。
- **对照参考客户端要逐字段移植签名与握手**：Accept-Sign 是 `hmac(key=raw, msg=sk)` 再 `hmac(key=inner, msg=sha256(body))`，
  顺序与常规相反；relay 必须用独立 `ANDRC_` 标识防与手机 App 互斥。

### 仓库同步锚点（v0.3.034 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，含 v0.3.033~v0.3.034 全部聚合监控代码与文档） |
| 更新通道产物（mbh） | `bridge-v0.3.034.apk`，sha256 `2BE4B5A57548E9E35E4514811C4F7E64020284A90BA5EA4F43EA5800730D9253`，65,468,646 字节 |
| aapt 验证 | `versionCode=3034` / `versionName=0.3.034` |
| 定档文档 | `docs/research/聚合监控集成设计.md`（SSOT） |
| 真机装机 | 待用户真机验证（检查更新 v0.3.034 后测试六平台与 GST） |

---

## 2026-12-04 · 🔎 信息查询工具集落地（v0.3.030~032）

**节点意义**：工具页新增 5 个信息查询工具——历史今天、今日金价、金价趋势、今日油价、天气预报，
一次性落地 + 统一打包。借鉴 wxhelper 中心服务 nonebot 插件的查询类工具（`query/` + `history_today/`），
纯客户端直连公开接口（历史今天为本地 assets 零网络），零服务端改动、零第三方图表库（Canvas 自绘）。

**v0.3.030 · 5 工具一次性落地（根治）**：
- 新增 `app/.../query/` 包 11 文件：`HistoryData/HistoryPage`（历史今天）、`GoldApi/GoldPage`（今日金价）、
  `GoldTrendPage`（金价趋势）、`OilApi/OilPage`（今日油价）、`WeatherApi/WeatherPage`（天气预报）、
  `QueryChart`（共享 Canvas 折线/阶梯线）、`QueryPrefs`（记忆城市）。
- 数据源：历史今天 = 本地 assets `history_in_today.json`（4.26MB 中文维基，366 天）；金价 = jijinhao 实时 + 东方财富日 K；
  油价 = 百度 faster.pae.baidu.com POST；天气 = 和风天气（唯一需 key）。配色按中国惯例**涨红跌绿**。
- `app/src/main/assets/history_in_today.json` 从 wxhelper 拷贝打进 APK；工具页宫格 5 入口 + MainScreen 覆盖层 + 版本号 3029→3030。

**v0.3.031 · 三优化（应需求）**：
- 历史今天事件/出生/逝世 Tab 切换滚动复位：列表 `key(category)` 强制重建，切 Tab 回第 1 条。
- 金价/油价走势图点选看数值：`detectTapGestures` 按 x 坐标映射最近节点，顶部信息条显示「日期 + 各序列数值」+ 竖线 + 白心高亮。
- 天气多天预报：3/7/10/15/30 天预设 + 自定义 1-30 天输入；**和风每日预报只有 3/7/10/15/30 五档，10/15/30 为付费档位**（免费订阅仅 3/7），付费档失败自动降级 7 天 + 红字提示。

**v0.3.032 · 两修复（应需求）**：
- 修天气自定义输入框 placeholder 底部遮挡：`OutlinedTextField` 显式 `height(48.dp)` 太矮（Material3 按 56dp 设计），去高度限制。
- 金价/油价走势图手势缩放：`detectTransformGestures`（双指捏合 1~20x / 单指拖动平移 / 双击复位），与点选两个 `pointerInput` 叠加互不干扰；Y 轴随可视窗口重算。

**关键经验沉淀**：
- **`$变量` 后紧跟中文会被 Kotlin 当整段标识符**：`"$location最新油价"` 编译报错，必须 `"${location}..."`。
- **多序列图表选「点选」不逐点标注**：金价 2 线/油价 3 线叠标不可读，点选（竖线 + 顶部信息条）既清晰又不挤。
- **图表缩放后 Y 轴须随可视窗口重算**，否则放大后曲线压扁；X 轴刻度/点选坐标反算都带 scale/offset 映射。
- **LazyColumn 复用致切 Tab 滚动残留**，用 `key()` 强制重建列表而非手动 scrollTo。
- **`OutlinedTextField` 别显式 `height(48.dp)`**，默认 56dp 内容区才不裁 placeholder。
- **公开数据源直连需带 referer/UA 防拒**（jijinhao referer=quote.cngold.org、百度油价 Origin/Referer=baidu.com）。

### 仓库同步锚点（v0.3.032 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，补齐 v0.3.030～v0.3.032） |
| 更新通道产物（mbh） | `bridge-v0.3.032.apk`，sha256 `DEE55A2EE6E47D1456F6FCC6A1255CFF7085FA14B367CD6318665AFD6946ECDC`，65,074,875 字节 |
| 定档文档 | `docs/research/query-tools.md`（SSOT） |
| 真机装机 | 已真机验证通过（5 工具数据源连通 + 历史今天 Tab 复位 + 图表点选/缩放手势 + 天气多天预报降级） |

---

## 2026-12-04 · 📰 新闻聚合（纯文字）落地（v0.3.026）

**节点意义**：工具页新增「新闻」聚合页——纯文字版，客户端 OkHttp 直连公开接口，
无音频、无服务端代理、无 API Key。借鉴 wxhelper 中心服务 PC 端同名工具的数据源与解析口径。

**v0.3.026 · 客户端直连 + 纯文字聚合（根治）**：
- `app/.../news/NewsSource.kt`：NewsSource/NewsItem 数据模型 + 源注册表（热榜 6 +
  资讯 6 共 12 源）+ stripHtml/truncate/formatHot/normalizeTitle/hotValue 工具函数。
- `app/.../news/NewsFetcher.kt`：独立 OkHttpClient（PC UA）直连；8 类 JSON 解析器
  （百度/头条/B站/掘金/HN/知乎日报/微博 60s）+ RSS/Atom 解析（XmlPullParser，编码检测）；
  协程并发抓取、单源失败隔离。
- `app/.../news/NewsPage.kt`：NewsUiState 单例 + 全屏页（返回/标题/去重开关/刷新 +
  源 Tab 横滑 + LazyColumn 排名徽章列表 + 点击打开原文 + 加载/空/错误态 + 聚合榜单交错合并去重）。
- 工具页宫格第三位「📰 新闻」入口；MainScreen 覆盖层挂载。

**数据源实测（2026-12-04，curl PC UA）**：百度/头条/B站/掘金/HN 热榜与 IT之家/少数派/
Solidot/人民网/中新网 RSS 全部 HTTP 200；微博热搜（60s API）200；知乎/抖音热榜 429 限流
（与 PC 端注释一致，未纳入）；60s 简报为独立卡片视图未纳入。

**v0.3.027 · 左侧边栏 + 内嵌打开（UI 改版，应需求）**：
- 顶部横滑「源 Tab」改为左侧源边栏（`NewsPage.SourceSidebar`）：聚合榜单 + 分类分组
  （热榜/资讯）+ 源列表，对齐 PC 端 SourceListWidget 语义；顶部 ☰ 按钮收缩/展开
  （AnimatedVisibility expandHorizontally/shrinkHorizontally 动画）。
- 点击新闻由系统浏览器跳转改为内嵌 WebView 打开原文（新增 `NewsReader.kt`，复用家谱页
  FamilyTreeWebPage 范式）：顶部栏返回/标题/刷新/「浏览器」兜底；返回键 WebView 后退栈优先，
  否则关闭详情回列表。
- 详情为覆盖层（`reader?.let { NewsReader(...) }`），列表页状态始终保留、切换不丢缓存。

**v0.3.028 · 边栏宽度自适应（UI 优化，应需求）**：
- 左侧边栏由固定 200dp 改为按内容自适应：`SourceSidebar` 用 `width(IntrinsicSize.Max)` +
  `widthIn(max = 176.dp)`，宽度精确贴合最宽源名（「Hacker News」/「人民网·时政」约 116dp），
  窄屏手机不再被边栏占据大半屏幕。

**v0.3.029 · 记忆边栏折叠/展开状态（应需求）**：
- 新增 `NewsPrefs`（SharedPreferences，`news_aggregate` / `news_sidebar_expanded`），
  边栏折叠/展开状态持久化，下次进入新闻页自动恢复用户上次的选择。

**关键经验沉淀**：
- **借鉴跨端工具重在「数据源清单 + 解析口径」，不在照搬 UI**：解析逻辑 1:1 对齐（字段名/
  热度格式化/去重归一化），UI 形态按端自决（PC 左右分栏 → 手机左侧可收缩边栏）。
- **详情覆盖层优于 early-return 切换**：用覆盖层渲染详情，列表页 remember 状态（缓存/选中源）
  始终在组合中不丢；若用 if/else early-return 切换，详情开关会重建列表页状态导致缓存丢失。
- **第三方公开接口直连需 PC UA**：部分接口对非浏览器 UA 返回 403，客户端独立 OkHttpClient
  固定 PC Chrome UA + Accept 头；RSS 编码用 XML 声明检测（gb2312/gbk → GB18030）。
- **边栏/侧栏宽度优先自适应而非固定 dp**：固定宽度在窄屏（手机）必然挤压内容区；用
  `IntrinsicSize.Max` 让宽度贴合最宽子项内容，必要时 `widthIn(max)` 兜底上限（配合
  expandHorizontally 的 scaleX 缩放动画无测量冲突）。

### 仓库同步锚点（v0.3.029 定档）

| 项 | 值 |
|---|---|
| main 同步提交 | 本条锚点提交（GitHub API 通道，补齐 v0.3.023～v0.3.029） |
| 更新通道产物（mbh） | `bridge-v0.3.029.apk`，sha256 `9102264D0FF396C3B96FC0BF67B544413F97A9138CA66069EF7AB91FC2CD72E2`，63,352,981 字节 |
| 定档文档 | `docs/research/news-aggregator.md`（SSOT） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit |

---

## 2026-12-04 · 🐛 会话列表排序回归修复（v0.3.024）

**节点意义**：v0.3.023 崩溃红线加固时，把 `ScanState.replace` 排序主键从 `date` 误改成
`key`（= id ?: date），而 v0.3.021 起 id 是全局 UUID 随机串，导致会话列表按 UUID 乱序、
破坏「今日在前」。

**v0.3.024 · 排序主键改回 date（根治）**：`ScanState.replace` 排序主键从 `it.key` 改回
`it.date`（创建日期 yyyy-MM-dd 倒序，同日按 createdAt 倒序）。date 经 `ScanStore.ensureLoaded`
逐条 sanitize 已保证非 null 非空，无需防 null；保留 runCatching 兜底（排序失败保留原序、绝不崩）。

**关键经验沉淀**：
- **加固选替代键必须核对语义**：`key` 是「合并去重一等键」（UUID，无序），`date` 才是
  「排序/分组键」（yyyy-MM-dd，有序）。用唯一标识排序必乱序，排序键永远选有序字段
  （date/createdAt/updatedAt）。

### 仓库同步锚点（v0.3.024 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `03ccc95f1fb042a1e03084983eec27f9330f575e` |
| 发布标签 | `v0.3.024` → CI run `47292742926` success（CI 产物 aapt 复核 3024/0.3.024 一致；push 触发 run `47292743173` 因 KSP 插件仓库解析瞬时失败，属网络抖动，无害） |
| 更新通道产物（mbh） | `bridge-v0.3.024.apk`，sha256 `FFD298BA…A6AEAF`，63,271,002 字节（本地编译，aapt 验证 3024/0.3.024；远程 sha256 校验一致；CI 版 sha256 `D6FBE86E…507BD9` 环境差异，版本号+签名一致可覆盖安装） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit |

---

## 2026-12-04 · 🛡️ 扫码页崩溃红线全量加固 + 连接状态横幅（v0.3.023）

**节点意义**：v0.3.022 崩溃暴露「必须 100% 杜绝崩溃」这条红线在新代码边界上失守。
本次两条脉络：①崩溃红线全量审计扫码页，逐行揪出 4 处残留崩溃点并加固；②连接状态
从右上角不起眼的小圆点升级为取景框上方全宽横幅（异常态醒目、已连接保持低调）。

**v0.3.023 · 扫码页崩溃点加固（防御性）**：
- `ScanStore.ensureLoaded`：读档后的 sanitize + publish 原在 runCatching 之外 → 逐条
  mapNotNull 容错（坏条丢弃、好条保留）+ 整档 try/catch 回退空数据（原档保留）+ publish 兜底。
- `ScanStore.dateFmt`：共享 SimpleDateFormat 非线程安全 → 用既有 lock 串行化。
- `ScanState.replace`：`compareByDescending { it.date }` 的 date 为 null 会 NPE（主线程）→
  改 `it.key ?: ""` 比较 + runCatching 兜底。
- `ScanPages` 手电筒 `enableTorch` 无捕获 → runCatching + 记日志。

**v0.3.023 · 连接状态横幅（体验）**：SalesRecordSystem PC 端无「手机是否连上」提示，
连接状态只能靠手机端醒目展示。原右上角小圆点徽标升级为取景框上方全宽横幅——ONLINE
保持低调（仅绿点徽标），CONNECTING 橙+转圈 / OFFLINE 红 / IDLE 灰 / LEGACY 黄；
OFFLINE/IDLE 可点击立即重连（`ScanUploadClient` 加 `reconnect()` + `reconnectEpoch`
代数作废 pending 退避协程防双建连）；结果卡扫一条但 PC 离线时红字「未上报（待重传）」。

**关键经验沉淀**：
- **「绝不崩溃」红线必须落到每一次新增字段/读旧档的边界**：crash-ledger §2 铁律全是
  前台服务向，没有覆盖「Kotlin data class + Gson 反序列化新增字段」这一盲区。凡涉及
  持久化数据模型变更，反序列化边界必须兜底。
- **共享非线程安全的工具对象（SimpleDateFormat 等）是并发崩溃雷**：`todayKey()` 被主线程
  与后台并发调用，共享实例 `format` 会抛 ArrayIndexOutOfBoundsException。串行化或 ThreadLocal。
- **UI 主线程上的排序/比较器必须对 null 免疫**：数据来自外部（旧档/网络），字段可能为
  null，比较器要 null-safe。

### 仓库同步锚点（v0.3.023 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `bf8a5957ef77a9c02f56b53cc8bf75ff0b819d6c` |
| 发布标签 | `v0.3.023` → CI run `47289533040` success（CI 产物 aapt 复核 3023/0.3.023 一致；另有 push 触发 run `47289533347` 同 commit 双触发，无害） |
| 更新通道产物（mbh） | `bridge-v0.3.023.apk`，sha256 `C67715F5…F03BBD`，63,271,002 字节（本地编译，aapt 验证 3023/0.3.023；远程 sha256 校验一致；CI 版 sha256 `70EA9F07…28FC59` 环境差异，版本号+签名一致可覆盖安装） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit |

---

## 2026-12-04 · 🐛 快递扫码升级启动崩溃修复（v0.3.022）

**节点意义**：v0.3.021 多端同步升级后，带旧扫码存档的设备启动即崩、反复重启。
根因是 Gson 反序列化 Kotlin data class 时走 Unsafe 绕过构造器，新增字段的默认值
不生效、被置 null，迁移时 `ScanRecord.copy` 非空校验抛 NPE。

**v0.3.022 · Gson 反序列化旧档字段 null 崩溃（根治）**：`ScanStore` 的 Gson 实例
从 `Gson()` 改为 `GsonBuilder()` 注册 `InstanceCreator`（ScanRecord/ScanSession 各一），
让反序列化先走构造器拿到默认值（`uploadState=PENDING` 等），再按 JSON 逐字段覆盖，
缺失字段保持默认值而非 null。本地 JVM 验证：plain Gson 缺失字段 = null（崩溃根因），
加 InstanceCreator 后 = 默认值，JSON 既有字段正常覆盖。

**关键经验沉淀**：
- **Kotlin data class 用 Gson 读旧存档，新增带默认值的字段对旧档是 null，不是默认值**：
  Gson 用 Unsafe 绕过构造器，Kotlin 默认参数值不生效。任何 data class 新增字段 + Gson
  持久化读旧档，必须注册 InstanceCreator 或做显式迁移兜底。
- **`field ?: default` 救不了非空类型的 null 穿透**：字段编译期是非空类型时，Kotlin
  编译器会优化掉 elvis 分支，运行时 null 照样穿透、直接触发 copy 的非空强校验 NPE。
  正确的兜底在反序列化边界（InstanceCreator / TypeAdapter），不在使用处。

### 仓库同步锚点（v0.3.022 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `71dca1f4786978f5d981e1a83fb7603eb4e93e84` |
| 发布标签 | `v0.3.022` → CI run `47281852662` success（CI 产物 aapt 复核 3022/0.3.022 一致） |
| 更新通道产物（mbh） | `bridge-v0.3.022.apk`，sha256 `D25CEFA2…A9EA106B`，63,254,618 字节（本地编译，aapt 验证 3022/0.3.022；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-04 · 📦 快递扫码多端同步 + 上传回写（v0.3.021）

**节点意义**：快递扫码从「本地单机 + 单向推 PC」升级为「**服务端权威 + 多端实时同步 +
上传回写 + 结果同步**」，同一 center-server 下任意设备打开扫码页 UI 与数据完全一致。
这是 Bridge 首次实现「设备↔设备」共享（此前所有同步都是设备→服务端单向、按 device_id 隔离）。

**v0.3.021 · 服务端权威 + 实时同步 + 上传状态机（根治）**：新增 `scan_store`（MySQL 三表
scan_sessions/scan_records/scan_meta，幂等 upsert + LWW + 墓碑 + 全局 rev 单事务）与
`POST /api/scan/sync` / `GET /api/scan/snapshot` 端点，落库后 `broadcast scan_changed` 给
所有在线设备。设备端记录 id 由本地自增 Long 改全局 UUID；`ScanSyncClient` 上报（全量 +
墓碑，500ms 节流）+ 拉增量（since=rev）+ 订阅 scan_changed；上传状态机 PENDING/SENDING/
HIT/DUPLICATE/MISS/FAILED——PC 回执按 id 回写终态，PC 离线/发送异常/超时无回执标 FAILED
「待重传」，记录列表加状态徽标 + 重传入口（针对已有记录回写）。存量迁移：同日多会话按
date 合并、旧 Long id 记录重生成 UUID。PC 端（SalesRecordSystem）零改动。

**关键经验沉淀**：
- **「多端共享」的正确模型是「服务端权威 + 本地缓存 + 版本号增量」**：主键用全局 UUID
  （跨设备唯一，本地自增必撞）、冲突用 LWW（updated_at 最新赢）、删除打墓碑不物理删、
  增量用全局单调 rev 作游标（无时钟漂移）。设备端只做缓存 + 订阅，任何一端离线再上线
  都靠「进页拉增量 + 广播拉增量」收敛到一致。
- **上传回执要闭环到记录级状态机**：单向上行不回写，用户无法知道「这条到底送达/命中没」；
  给记录加状态机 + 失败「待重传」标记 + 手动重传入口，且结果字段天然随同步广播到其他设备
  （需求 4 无需额外通道）。
- **全局推送监听要支持多路复用**：`globalPushListener` 是单实例，多业务组件（上报配置 +
  扫码同步）共用主 WS 时，用「附加监听集合」追加而非覆盖，避免互相踩掉推送。

### 仓库同步锚点（v0.3.021 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `f5d80e13e1ebb33c5148291172fbf22a88ca0274` |
| 发布标签 | `v0.3.021` → CI run `47268663505` success（CI 产物 aapt 复核 3021/0.3.021 一致） |
| 更新通道产物（mbh） | `bridge-v0.3.021.apk`，sha256 `3F74301D…54D1B6`，63,254,618 字节（本地编译，aapt 验证 3021/0.3.021；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-04 · 🌳 工具页新增「家谱」入口（v0.3.020）

**节点意义**：把独立的族谱系统（familytree，FastAPI + Vue3 + PyQt5 三端）以
WebView 内嵌方式集成进 Bridge 工具页，成为族谱的「第四个端」。家谱前端已自备
移动端适配（900px 断点、单指平移/双指缩放/长按菜单），故零改造直接复用。

**v0.3.020 · 家谱入口（WebView 内嵌）**：工具页宫格在「网络测速」之后新增
「家谱」入口（第二位，复用借鉴项目 favicon 图标），点击进入沉浸式 WebView 页
（复用 AdminWebPage 范式：顶部返回/刷新/改地址、URL 可配置）。登录态走
「客户端记住 token」过渡——WebView 开 domStorageEnabled，家谱 token 存其自身
origin 的 localStorage，浏览器自动持久化，客户端零额外存取。家谱后端为独立
部署（nginx 同域托管 dist + /api），默认地址 https://familytree.039039.xyz:15443，
与 Bridge server 完全解耦。新增包 `my.bridge.com.familytree`（FamilyTreePrefs +
FamilyTreeWebPage），工具页宫格支持图片图标（与 emoji 图标并存）。

**关键经验沉淀**：
- **「已移动端适配的 Web 系统」接入 APP 首选 WebView 内嵌**：前端已做 900px 断点
  与触屏手势，无需原生重写；复用现有 WebView 范式（domStorageEnabled + viewport +
  URL 可配置）即可，成本约半天，风险几乎为零。
- **独立系统集成用「入口 + 可配置 URL」解耦**：家谱是独立部署（独立域名/账号），
  客户端只存「访问地址」一个配置项，登录态交给浏览器 localStorage，不污染
  Bridge 的账户与设备体系。

### 仓库同步锚点（v0.3.020 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `9c27e62a0415d2d7abadcc5e35aadd7760f153f1` |
| 发布标签 | `v0.3.020` → CI run `47255687524` success（CI 产物 aapt 复核 3020/0.3.020 一致） |
| 更新通道产物（mbh） | `bridge-v0.3.020.apk`，sha256 `CAF412BF…A7A8897`，63,221,850 字节（本地编译，aapt 验证 3020/0.3.020；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-02 · 💰 花费统计「其他」类别自定义类型名 + 图标替换（v0.3.019）

**节点意义**：花费统计录入的「其他」类别此前固定展示、无法区分具体维修项目，
本节点补上自定义类型名输入；同时把花费统计 Tab 的自绘「¥」图标替换为用户提供的
钱包 + ¥ SVG。

**v0.3.019 · 「其他」类别自定义类型名（根治）**：录入卡类别 chips 中「其他」原为兜底
类别，录入后台账只能显示「其他」，用户无法区分（如换轴承/换后视镜都记成「其他」）→
选中「其他」时在 chips 下方动态展示「花费类型名称（必填）」输入框（限长 20 字），录入时
以用户输入名称为准存入 `category`，台账行直接展示该名称（自定义类型沿用灰色徽标，与
预设类别区分）；输入为空则 Toast 拦截不落账。同步链无需改动——`category` 为自由字符串，
本地存储/同步器/服务端全程透传。图标：`ic_jk_cost.xml` 由自绘「¥」字形替换为用户提供的
钱包 + ¥ 双 path SVG（viewBox 1024，fillColor 黑色走 Icon tint 着色）。

**关键经验沉淀**：
- **「兜底类别」要能自描述**：固定「其他」会让多类零散维修在台账里无法区分，给兜底项配
  一个可选的自定义名称输入框（预设项零成本、自定义项必填），比硬塞一堆低频预设类别更省。
- **自由字符串字段天然可扩展**：`category` 从一开始就是自由字符串而非枚举，服务端/同步器
  透传即可，本次只需改录入 UI 与校验，不动存储与协议。

### 仓库同步锚点（v0.3.019 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `a20e35e66afc0958588128db133f754867786f73`（5 文件：3 源码 + 2 文档/配置） |
| 发布标签 | `v0.3.019` → CI run **#46775902976 completed / success**，Release 资产 `app-debug.apk` 63,202,445 字节（gh-proxy 下载 aapt 复核 3019/0.3.019 后删除副本） |
| 更新通道产物（mbh） | `bridge-v0.3.019.apk`，sha256 `4EFAAB8E…25816A2`，63,202,445 字节（本地编译，aapt 验证 3019/0.3.019；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-01 · 🚀 网络测速修复收口 + 工具宫格置顶（v0.3.017→v0.3.018）

**节点意义**：v0.3.016 网络测速真机首测暴露三个显示缺陷，本节点收口；
同时按用户要求把「网络测速」宫格置顶第一位（首个已实现功能排首位，图标 📡→🚀，
名称同步对齐语义）。

**v0.3.017 · 测速显示三缺陷修复（根治）**：真机截图实锤 —— 结果四宫格显示
`98613232 Mbps`（物理不可能值）→ 根因 = 速率换算 `字节×8000÷毫秒` 算出的是 **bps**
却被当 Mbps 显示（放大 1e6 倍，98613232 → 实际 98.6 Mbps）→ 修正为
`字节×8÷(毫秒×1000)`；测速中读数 0.00 空窗 → 根因 = 预热期用一次性丢弃计数器
（最长 5 秒仪表收不到字节）→ 预热与正式流量共用同一计数器；读数闪跳（0.00↔巨值）→
根因 = 200ms 差分瞬时速率对块间隙/块到达敏感 → 改**累计均值速率**（起点累计字节÷累计
时长，平滑单调，结束值即最终均值）；完成后仪表归 0.00 → 完成态**定格最终下载均值**，
手动停止也保留当前读数。

**v0.3.018 · 宫格名称对齐**：用户指出「改了图标没改名称」→ 宫格名「网络」→
「网络测速」（与功能实际语义对齐，点击判断条件同步更新）。

**关键经验沉淀**：
- **速率换算先写清量纲再写系数**：`字节×8000÷毫秒` = bits/秒 = bps，差 1e6 才到 Mbps；
  写换算时逐项标注量纲（字节→bit→秒），系数自检一遍。
- **真机截图是显示缺陷的第一证据**：「物理不可能值」一眼定性为换算错误，方向比数值
  重要（放大 1e6 = 单位错位，不是测量错）。
- **预热期也要喂仪表**：丢弃式预热会让仪表出现 0.00 空窗，用户感知为「功能缺陷」；
  预热流量进展示计数器、统计另起基线，两不误。

### 仓库同步锚点（v0.3.017 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `094137595a0e04ae1d2c088fe0c8d0d4cb15cd5c`（6 文件：3 源码 + 3 文档/配置） |
| 发布标签 | `v0.3.017` → CI run **#46609152473 completed / success**，Release 资产 `app-debug.apk` 63,200,841 字节（gh-proxy 下载 aapt 复核 3017/0.3.017 后删除副本） |
| 更新通道产物（mbh） | `bridge-v0.3.017.apk`，sha256 `A04B332C…72CAF`，63,200,841 字节（本地编译，aapt 验证 3017/0.3.017；`/api/download/app` 实测同字节数；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

### 仓库同步锚点（v0.3.018 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `cc2f4c957c0d6d041edf9c3e5fc782a24f0bca7e`（5 文件：2 源码 + 3 文档/配置） |
| 发布标签 | `v0.3.018` → CI run **#46626596919 completed / success**，Release 资产 `app-debug.apk` 63,200,841 字节（gh-proxy 下载 aapt 复核 3018/0.3.018 后删除副本） |
| 更新通道产物（mbh） | `bridge-v0.3.018.apk`，sha256 `6C28F3D9…71767E`，63,200,841 字节（本地编译，aapt 验证 3018/0.3.018；`/api/download/app` 实测同字节数；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-01 · 📶 网络测速上线 + 打包流程定版三步法（v0.3.016）

**节点意义**：工具页占位符第一个落成真功能「网络测速」；同时把多套混乱的打包口径收敛为
唯一权威三步流程并固化进 `docs/dev/release-pipeline.md`（旧三分话术自本版废止）。

**v0.3.016 · 网络测速（LibreSpeed 协议）**：需求 = 工具页「📡 网络」占位落地 → 选型推翻
mbh 自建（家庭宽带上行仅 30 兆撑不起测速服务端），改走 LibreSpeed 协议 + 国内高校公共节点
（清单来源 `references/librespeed-china-education.json`）→ 新增 `speedtest` 包：
SpeedNodes（8 节点：南航/上交/中科大/东北/东南/上海大学/浙大 + Cloudflare 兜底，LibreSpeed
ckSize / Cloudflare bytes 双协议 URL 适配）+ SpeedTestClient（延迟/下载/上传/IP 信息，流量双闸：
下载 30MB / 上传 15MB / 10 秒时间闸 / 3 并行流，常量集中文件顶部）→ UI 圆环仪表 + 节点选择 +
三阶段指示 + 结果四宫格 + 移动数据流量确认弹窗（NetworkSpeedPage / SpeedTestViewModel，
ToolsPage 宫格接入跳转）→ 本地 clean 编译 + aapt 3016/0.3.016 验证 → mbh 部署实测
`/api/download/app` 返回 63200837 字节与本地一致。

**打包流程定版（根治）**：用户拍板三步流程（① 本地编译测试+打包 → ② 推魔百盒远程部署 →
③ 总结归纳文档+锚点+推 GitHub+触发仓库打包）→ `docs/dev/release-pipeline.md` 全文重写为唯一
权威流程，贯穿铁律收敛 8 条（版本号唯一来源 / aapt 验证 / APK+update.json 同步 / 唯一留存 /
gh-proxy 代理 / token 磁盘直读 / 同步排除集 / 失败必 clean）。

**关键经验沉淀**：
- **公共测速节点必须流量克制**：高校公益节点不是自家资源，默认 30MB+15MB 双闸 + 10 秒时间闸；
  流量常量集中文件顶部统一可调，不在方法内硬编码。
- **自建测速服务端前先算上行带宽**：家庭宽带 30 兆上行无法支撑真实下行测速，选公共节点比自建
  更接近真实线路质量。
- **流程文档的唯一权威性靠「废止旧口径」维持**：多套口径并存必然混乱；重写时写明旧口径废止
  时间点 + 锚点表记录每次发版可核查事实（sha256 / CI run / 字节数）。

### 仓库同步锚点（v0.3.016 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `8c9e7ded7bdbb95a2f3ae2c47d6ae523a363cd26`（10 文件：7 源码 + 3 文档/配置） |
| 发布标签 | `v0.3.016` → CI run **#46602210514 completed / success**，Release 资产 `app-debug.apk` 63,200,837 字节（gh-proxy 下载 aapt 复核 3016/0.3.016 后删除副本） |
| 更新通道产物（mbh） | `bridge-v0.3.016.apk`，sha256 `DF50D2F9…FF1F051`，63,200,837 字节（本地编译，aapt 验证 3016/0.3.016；`/api/download/app` 实测同字节数；远程 sha256 校验一致） |
| 真机装机 | 待真机验证 |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-12-01 · 🔋 极空花费统计 + 保活防杀加固（v0.3.014→v0.3.015）

**节点意义**：极空从「车况监控」扩展出独立的「花费」主线（与里程/充电花费分家）；保活体系对照
ServerBox 实测文章补齐最后一块硬缺口（appops 防杀层）。

**v0.3.014 · 极空花费统计**：需求 = 三轮车维修保养花费（换轮胎/刹车/电池/保养/其他，不含充电，
充电花费里程统计页已按电费算）→ 完整复刻里程台账四层模式（SharedPreferences 幂等+墓碑 →
JikongExpenseSync 静默自动同步 → `POST api/jikong/expense/sync` 设备鉴权 → MySQL
`jk_expense_records` 自动建表 + 管理后台 Tab）→ 未连接保护板也能记（扫描界面入口）→
服务端全链路联调通过（幂等 `updated=1` / 墓碑软删 / 管理端汇总 / 伪造设备 401）。
原「统计」页改名「里程统计」，极空底部导航扩为 5 Tab。

**v0.3.015 · appops 防杀加固（根治）**：对照 ServerBox 组合拳发现项目唯一缺失 =
`cmd appops set RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND allow`（绕过 Android 12+
幽灵进程杀手与厂商后台限制，ColorOS 后台杀进程有实际缓解；重启不掉、卸载重装失效）→
手机直接执行放行 ✓ → 保活设置页新增「防杀加固」引导卡（一键复制命令）→ 蓝牙钥匙页电池优化
按钮升级为一键豁免系统对话框（保活设置页原本就有，此处拉平）→ 全部 ADB 装机步骤收口为
`docs/dev/新手机ADB一次性装机清单.md`（连一次 ADB 跑完装机全流程）。

**关键经验沉淀**：
- **对照成熟同域产品找保活缺口**：自查视角容易漏（自以为都做了）；ServerBox 三层组合拳
  （豁免对话框/appops/两把锁）逐条对照，一眼定位缺 appops 层。做法：引入新能力前先做
  「竞品拆解 → 逐条对照 → 缺什么补什么」。
- **Android 12+ 杀的是子进程**：Phantom Process Killer 只砍 fork/exec 子进程（ffmpeg 拉流等），
  进程内 Kotlin 服务不吃这刀；评估保活需求先分清自己的进程形态，别盲补。
- **普通 App 无法自改 appops**：需 shell 权限，只能电脑 adb 一次性执行或引导用户复制命令；
  设计引导卡而非幻想 App 内自愈。

### 仓库同步锚点（v0.3.015 收尾）

| 项 | 值 |
|---|---|
| main 同步提交 | `b7a28189008cddc1118a01f96791316803de3541`（17 更新 / 31 新增 / 26 删除；推送后复验 0 差异） |
| 发布标签 | `v0.3.015` → CI run **#367 completed / success** |
| 更新通道产物（mbh） | `bridge-v0.3.015.apk`，sha256 `6D74065C…5DB61C`，63,135,305 字节（本地编译，aapt 验证 3015/0.3.015；`/api/updates/latest` 已切 0.3.015） |
| 真机装机 | 一加 9Plus（`f2c38ebee251a196`）adb 直装，dumpsys 实证 versionCode=3015；appops 防杀放行（RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND / SYSTEM_ALERT_WINDOW / REQUEST_INSTALL_PACKAGES = allow） |
| 本条锚点提交 | 见本文件本节所在 commit（锚点登记提交） |

---

## 2026-11-19 · 🔑 蓝牙钥匙息屏断连收尾里程碑（v0.3.009→v0.3.012）

**节点意义**：上一里程碑遗留的「息屏后 ESP 显示钥匙不在」在本节点**根治并关闭**。一条完整的
「观测 → 定位 → 实验 → 根治」脉络，ESP 接收端**零改动**。细节与全套数据见
[蓝牙钥匙息屏断连修复里程碑.md](dev/蓝牙钥匙息屏断连修复里程碑.md)。

| 脉络 | 版本区间 | 一句话 |
|---|---|---|
| 一 · 观测 | v0.3.009→010 | 挂机观测发现问题；ESP 串口墙钟观测器双侧取证 |
| 二 · 兜底 | v0.3.011 | 疑深睡杀广播，加 10 分钟精确闹钟拉活（后证非主因，保留兜底） |
| 三 · 实验根治 | v0.3.012 | 实锤 ColorOS 节流，息屏 SLOW 档 1000ms→250ms，零断连 |

- **v0.3.011（仍是兜底）**：疑似深睡停播 → `setExactAndAllowWhileIdle` 10 分钟闹钟强制重建广播会话
  + 服务拉活；挂机发现「巡检 60 秒在 CPU suspend 期间不触发」→ 闹钟补深睡期盲区。
- **v0.3.012（根治）**：台架 55 分钟实测实锤 **ColorOS 只对 LOW_POWER(1000ms) 广播做周期性启停节流**
  （OFF 相最长 97.4 秒 → 07:45:08 **真实误断电一次**，点火=待机 继电器=断开）；亮屏 0 黑窗、RSSI 稳定排除射频；
  客户端 60 秒重建与黑窗恢复无因果（07:39:45 无重建自愈、07:36:56 重建落在黑窗中不提前恢复）→ **重建救不了，
  唯一解法换档**。SLOW 改 BALANCED 后：40 分钟实验 + 98 分钟 soak = **累计 2.6 小时息屏零黑窗**
  （帧间隔 P99=2.09 秒、5 秒以上 0 帧，信号均值 -60.9 dBm）。
- **深睡单独验证（消除误判）**：BLE 广播由蓝牙芯片自主完成、不依赖 CPU——深睡窗口（App 日志停摆期）
  ESP 仍 135/189 行「匹配=近」；该窗口 41 秒黑窗是 1000ms 档节流所致，非深睡造成。

**关键经验沉淀**

- **ColorOS 的广播节流只针对 1000ms 档，换档是唯一解法，重建无用**——55 分钟 24 次黑窗 vs
  换档后 2.6 小时零黑窗的对照数据实锤；「更勤快的重建」只是碰运气。
- **对端收包实况是唯一可信判据**：该 ROM 的 dumpsys 看不到广播注册（两态相同无判别力）、
  bt 栈日志被精简；且深睡不停播（芯片自主）——App 日志停摆 ≠ 广播停止。
- **串口双侧日志必须墙钟对齐**：ESP 只有 uptime，用「首行时刻 − 首行 uptime」推 boot 后全程对齐手机侧，
  才能定位「黑窗起点与重建无因果」这类关键关系。
- **断电门（60 秒无帧断电）对「在场但被节流」无免疫**：差 1.6 秒 + 真实误断电双实锤；本次换档根治未动
  ESP，备选方案（ESP 侧「RSSI 衰减到远档后才启动断电计时」）留档在里程碑文档。
- **修正上一里程碑结论**：「唯一可靠手段是周期重新提交」不再成立——重建只能救会话死亡，救不了 ROM 节流；
  SLOW 档间隔不再是 1000ms。



## 2026-11-18 · 🔑 蓝牙钥匙里程碑（BLE iBeacon 广播，v0.3.001→v0.3.008）

**节点意义**：让手机变成车钥匙——手机作为 BLE **peripheral** 持续广播 iBeacon，车上 ESP32
（`espAutoUnlock`，MicroPython v0.7.5 纯蓝牙版）扫到 UUID 匹配即通电。这是本项目**第一个「手机主动广播」
的能力**（此前所有 BLE 都是 central：极空是连保护板、GATT 是连车机），也是一条典型的
「先做通 → 再省电 → 再自愈 → 最后可观测」的完整脉络：

| 脉络 | 版本区间 | 一句话 |
|---|---|---|
| 一 · 报文定案 | v0.3.001 | 证明手机能播出对端认得的 legacy iBeacon（31 字节预算） |
| 二 · 服务与状态机 | v0.3.002 | 前台服务 + 六态机 + 5 分钟宽限 + 通知 |
| 三 · 修 P1 遗留 bug | v0.3.003 | 通知构建副作用、蓝牙跳转、静默前提醒、设备名 |
| 四 · 亮屏提速 | v0.3.004 | 走近通电 8 秒 → 1.5 秒，边际耗电可忽略 |
| 五 · 自检纠偏 | v0.3.005→006 | 「自己扫不到自己」不是故障，改四档诊断 |
| 六 · 巡检真自愈 | v0.3.007 | 巡检自 P1 起一直空转，改为无条件重建 |
| 七 · 运行观测 | v0.3.008 | 50 项验收不做手测，改「挂机跑 + 上传日志」 |

**关键架构结论（贯穿全程）**

- **对端零改代码即可用**：espAutoUnlock 本就有 iBeacon 扫描 + 钥匙匹配，手机只需播出格式正确的包。
  对端需要的改造另出**修改要求单**（`docs/research/espauto-unlock-change-request.md` 19 条 +
  给作者的纯净版 `...-for-author.md`），单独立项，不阻塞本里程碑。
- **身份靠 UUID 不靠名字**：UUID = 30 字符前缀（`627269646765000000000000000000`）+ 2 位编号（00~99），
  minor 同步放编号便于串口日志辨认。对端把 `name` 也当凭据参与三路 OR 匹配 → **同型号设备会互通**，
  这是对端的已知安全边界，已在要求单第 11 条要求「名字彻底退出匹配」。
- **广播档位只有 3 档**：Android 只给 `LOW_POWER`(1000ms) / `BALANCED`(250ms) / `LOW_LATENCY`(100ms)，
  **设不了 500ms**；想要自定义间隔必须用 `startAdvertisingSet`（扩展广播），而对端解不出扩展 PDU，
  所以永远不用——三档已够覆盖「保底 / 活动 / 提速」三种语义。
- **没有任何 API 能查「广播是否真的在发」**：`BluetoothLeAdvertiser` 没有状态查询，`onStartFailure`
  在被 ROM 静默停播时也不会回调。唯一可靠手段是**周期重新提交**，周期由对端的断电门决定（见脉络六）。

---

### 脉络一 · 报文定案与 P0 卡点（v0.3.001 / code 3001）

- **P0 目标**：不写服务、不做状态机，只证明「手机播出去的包，ESP32 能认」。真机实测通过——
  对端串口 `SCAN` 打出与手机完全一致的 UUID。
- **报文**：iBeacon 标准，company ID `0x004C`（Apple）+ 23 字节 payload（`02 15` + UUID 16B + major 2B +
  minor 2B + tx 1B）。字节预算 **27 + Flags 3 = 30 / 上限 31**，因此
  `setIncludeDeviceName(false)` 与 `setIncludeTxPowerLevel(false)` **必须关**，多一个字段就
  `ADVERTISE_FAILED_DATA_TOO_LARGE`。设备名放扫描响应里（用系统蓝牙名，Android 无「自定义名进广播」API）。
- **三个定案**：`setTimeout(0)`（默认非 0 会自己停）；`setConnectable(false)`（iBeacon 标准就是不可连接）；
  `ADVERTISE_TX_POWER_HIGH` 起步（后由用户改为 MEDIUM，理由是车旁近距离够用、省电）。
- **踩坑（必须记住）**：`AdvertiseSettings.Builder` **没有** `setLegacyMode()` —— 它只存在于
  `AdvertisingSetParameters.Builder`。而 `startAdvertising(settings, data, cb)` 这套老 API
  **本身只产 legacy PDU**，所以既不需要也无法设置；**禁用 `startAdvertisingSet`**（会产生扩展广播，对端解不出）。
  这个坑在 v1.0 设计文档里写错了，v1.1 才纠正。

### 脉络二 · 前台服务与生命周期状态机（v0.3.002 / code 3002）

- **服务形态**：`connectedDevice` 类型前台服务 + `START_STICKY`（Android 14+ 后台做 BLE 广播必须有 FGS）。
  铁律：`startForeground` 失败立即 `stopSelf` 撤销前台义务（照 KeepAlive「义务按次计」）。
- **六态机**（`BleKeyMode`）：
  | 档位 | 触发条件 | 广播间隔 |
  |---|---|---|
  | `FAST` | App 在前台 或 极空已连接 | `BALANCED` 250ms |
  | `SLOW` | 失去活动态且超过 5 分钟宽限、非静默时段 | `LOW_POWER` 1000ms，**永不自动停** |
  | `BOOST` | 亮屏后 2 分钟窗口内（优先级最高） | `LOW_LATENCY` 100ms |
  | `QUIET` | 静默时段（默认 21:00–05:00）且后台且未连极空 | 停播 |
  | `BLOCKED` | 未设编号 / 蓝牙未开 / 无权 / 不支持 / 启动失败 | 停播 + 中文原因 |
  | `OFF` | 总开关关闭 | 停播并撤前台 |
- **5 分钟宽限**的设计理由：下车搬东西又回来，不该立刻掉到 1000ms。宽限期内仍 `FAST`。
- **事件驱动重算**：蓝牙开关、亮灭屏、服务重建、UI 开关、通知按钮，全部走同一个 `evaluateNow()`。
- **通知**：档位 + 人读原因 + 「停止」按钮 + 点击进详情页；独立小图标 `ic_ble_key`。
- **手动自检**：边播边扫 5 秒（此版判据还是错的，见脉络五）。
- **UI**：设置 → 连接 → 「蓝牙钥匙」分区卡片 + 覆盖页（`BleKeyUiState.showPage`，照 SSH 范式）。

### 脉络三 · 修 P1 遗留的两个高频 bug（v0.3.003 / code 3003）

- **bug①（最值得记）**：`buildNotification()` 里直接置 `BleKeyUiState.showPage = true`。
  构建通知是**高频动作**（状态刷新就调），于是每次刷新都在用户毫无操作时把详情页挂起来，
  下次打开 App 直接落错页。**改成点击时带 extra（`EXTRA_OPEN`），由 MainActivity 消费。**
  → 通用教训：**通知构建阶段的任何副作用，都会变成高频副作用。**
- **bug②**：通知文案承诺「点击去开启蓝牙」，但 `contentIntent` 只开 App。改为蓝牙关闭时指向
  `Settings.ACTION_BLUETOOTH_SETTINGS`。承诺和实现必须一致。
- **新增**：静默生效前 5 分钟一次性提醒（独立通知 ID + 独立渠道，每天最多一次）——砍掉「运动安全阀」
  之后，这是唯一让用户知道「今晚后台不再广播」的手段，否则夜里到车边不通电会被当成故障。
- **新增**：设备名管理（`BleKeyDeviceName`）。`BluetoothAdapter.setName()` 是**异步 + 需二次确认**的，
  改完立刻读会读到旧值；出厂名带空格的机型（`OPPO Reno9`）还会让对端 Qt 工具拼命令行错位——
  必须先按编号改成无空格名再登记，否则对端报「已发送」却永不通电。

### 脉络四 · 亮屏提速（v0.3.004 / code 3004）

- **问题**：后台 `SLOW` 1000ms + 对端基档「中」（扫描占空比 25%）+ `hit_frames=3` → 「走近 → 通电」
  约 **8 秒**，体验上像没反应。
- **决策**：亮屏 → 切 `BOOST`（100ms）维持 **2 分钟**。依据是「亮屏」是唯一免费且准确的「人可能正在用车」
  信号（屏幕本来就亮着，边际功耗可忽略），且优先级**压过静默时段**（夜里亮屏 = 要用车）。
- **效果推算**：100ms ÷ 25% 窗口首帧 0.4s，再 2 帧约 0.3s，加对端升档等待 0~2s ≈ **1.5 秒**。
- **能耗**：100 次/天 × 2 分钟 ≈ **+3.0 mAh ≈ 0.07%/天**（4500mAh 电池），可忽略。
- **灭屏不打断窗口**：覆盖「灭屏后揣兜走两步」；窗口用 `postDelayed` 精确到期回落，不靠 60 秒巡检
  （否则实际窗口会变成 2~3 分钟）。

### 脉络五 · 自检四档诊断（v0.3.005→v0.3.006 / code 3005、3006）

- **现象**：真机「ESP32 能扫到、车正在通电」，但手机点自检却报「5 秒内没扫到自己，距离太远/遮挡太强」。
- **根因**：**BLE 是单天线 + own-address filter，手机扫不到自己发出的广播。** 原判据（「必须扫到自己才算通过」）
  从物理上就不成立，于是这个功能只会稳定误报。
- **改法：四档诊断**，把「无法自检」定为唯一红色：
  ①扫到自己 → 强证据（部分机型可行，作为加分项而非必要条件）；
  ②扫到别的 iBeacon → 扫描链路正常，本机广播需靠对端确认；
  ③只扫到别的普通设备 → 周边无信标，无结论；
  ④一包未收到 → 无结论（可能无信标）；
  ⑤无法自检（权限/蓝牙关/不支持）→ **唯一标红**。
- **顺带修两个线程缺陷**：扫描回调在 binder 线程，改状态必须 `handler.post` 回主线程；跨线程计数用
  `AtomicInteger` / `ConcurrentHashMap`，不能直接用 `var`。

### 脉络六 · 巡检真自愈（v0.3.007 / code 3007）

- **ADR 实测先给出好数据**：蓝牙 `STATE_ON`(15:08:49.082) → 广播已启动(15:08:49.258) = **176ms**，
  说明「手机侧开播」没有延迟；真正慢的是对端节奏（1000ms × 25% 窗口 × `hit_frames=3` + 遮挡丢包，
  10~30 秒恢复属正常）。→ **结论：不要在手机侧再加缓冲或提速，问题不在这里。**
- **同时暴露一个一直存在的严重缺陷**：60 秒巡检自 P1 起**一直空转**。巡检读 `isAdvertising()`，
  而那只是本类的**乐观标志位**（`startAdvertising` 返回 true 就置 `ADVERTISING`），
  在「期望在播 + 实际已被 ROM 停掉」时恒为 true → 巡检永远认为一切正常，
  详情页「巡检修复 N 次」恒为 0。
- **根治**：巡检**无条件** `stop → start` 重建会话，不再做任何「是否在播」的判断；蓝牙重新打开
  （`STATE_ON`）也强制重建（底层会话已被系统丢弃，而 `onStartFailure` 不会回调）。
  周期 60 秒的依据是对端「15 秒判 FAR + 60 秒断电 ≈ **75 秒断电门**」，重建空窗仅 30~100ms，对端无感。
- **连带修两个问题**：
  ①「已播时长」每 60 秒被清零 ← `onAdvertisingStarted()` 无条件重置起点；改为**只在
  `advertisingSince == 0` 时记录**（档位切换也不该重置）。
  ②通知被刷 1440 次/天 ← 例行重建文案不变却每次都 `notify()`；改为按「档位 / 错误 / 倒计时分钟」
  三维去重，UI 侧 `BleKeyRuntime` 仍然每次更新。
- **修复后实测**：`15:26:34.847 → 15:27:34.965`，间隔 **60.118 秒**，重建耗时 **10~33ms**。
- **C4 验证通过**：上滑清任务后 60 秒内服务自动回来。

### 脉络七 · 运行观测（v0.3.008 / code 3008）

- **问题**：验收单 50 项，用户明确「无法手动测试这么多项」。本质上多数项（「后台挂 8 小时还灵不灵」
  「被 ROM 杀掉后多久复活」）只能靠时间验证，不能靠手点。
- **核查后发现 3 个取证盲区 + 1 个量级问题**：

  | # | 盲区 | 后果 |
  |---|---|---|
  | B1 | `onCreate`/`onDestroy`/START_STICKY 重建**零日志** | 服务被杀过没、断了多久，查不到 |
  | B2 | 巡检每轮只打「强制重建」，没有成功/失败结论 | 1440 次巡检里失败几次看不出来 |
  | B3 | 无屏幕 / Doze / 省电状态 | 广播停了分不清「ROM 压制」还是「我们自己不播」 |
  | Q1 | 每 60 秒 3 条 I 级 ≈ **4320 条/天** | 上传上限 5000 行只够 1.2 天，磁盘 5MB 与他人争抢 |

  另外 `BleKeySelfCheck` 只有「自检开始」没有「自检结果」——用户报「自检报错」时日志里查不到结论。

- **新增 `BleKeyHealth`（跨进程健康台账）**：SharedPreferences `blekey_health`，每 60 秒 `apply()` 一次。
  记 服务创建次数 / 巡检轮数 / 广播失败次数 / 失败原因 / 累计广播毫秒 / 各档位轮数 /
  最后巡检时刻 / 上次断档间隔 / 上次销毁原因。
  **断档判定**：服务重建时 `now - lastWatchdogAt > 150s`（2.5 个巡检周期）→ W 级「疑似被杀/设备重启」。
- **上传摘要 `[BleKeySummary]`**：`ConnectionViewModel.uploadLog()` 在 `dumpLines()` **之前**调
  `BleKeyHealth.appendSummary()`，于是上传流最后一行就是结论（版本/钥匙号/功率/静默窗口 +
  服务创建次数/巡检轮数/失败次数/累计广播/档位分布/上次断档）。后台按 tag 过滤即可判读，不必翻 5000 行。
- **UI**：详情页新增「运行概况」卡片（每 10 秒读一次 SP，不每秒读盘）。
- **降噪**：例行重建（force 且 UUID+档位都没变）把「已停止 + 已启动」两条 I 合并成一条 D；
  同一失败码连续出现只第一次 E，其余 D；巡检常态 D 级、每 10 轮一条 I 级汇总。
  **4320 → 1584 条/天**（1440 D + 144 I），磁盘 6MB 覆盖从约 12 天提升到约 30 天。
- **★ 口径纠正（同日实测推翻初期估算）**：`MAX_DUMP_LINES=5000`、磁盘 6MB、服务端 20000 行都是
  **全机所有模块共享**，不能按单一模块算窗口。生产机实测 tag 占比：微信 28.1% / 微信WS 23.8% /
  Bridge 15.7% / 组网 12.4% / 相册 9.5% / 蓝牙钥匙约 8%；每天总量 **3600~7500 行**。
  因此真实窗口是「单次上传 ≈ 覆盖 1 天」「服务端 20000 行 ≈ 保留 3~4 天」（不是 12 天，也不是配置里的
  30 天——条数上限先到）。→ **结论：每天点一次上传**，不要攒到第 3 天。
- **清理全自动**（用户关心点）：内存 600 条环形 / 磁盘 1MB×5 轮转（约 6MB）/ 服务端每次入库后
  `DELETE ... OFFSET 20000` + 每小时最多一次删 30 天前。实测真机恰好 20000 行、超龄记录 0 条，
  两套清理都在正常工作。**用户无需任何手动删除**；唯一主动删除是后台「清除全部日志」按钮（下发
  `clear_log`，连手机磁盘一起清，防删库后又被重新上传）。

### 关键经验沉淀

1. **Android 没有任何 API 能查「广播是否真的在发」，所以「读自己的标志位」等于自欺** ——
   v0.3.007 之前 60 秒巡检空转 6 个版本，根因是 `isAdvertising()` 读的是乐观置位。
   做法：需要「确认外部世界状态」时，只能靠**周期性重新提交**，不要相信自己写的状态机。
2. **通知构建阶段的任何副作用都会变成高频副作用** —— 在 `buildNotification()` 里改 UI 状态，
   等于每次状态刷新都改一次；通知是「渲染」，不能承载「意图」。意图要放在点击 extra 里。
3. **BLE 单天线 + own-address filter ⇒ 手机扫不到自己** —— 自检的通过条件不能建立在物理上不成立的前提。
   做法：把「无法自检」定为唯一红色，其余档位只作为环境证据（四档诊断）。
4. **对端是 ESP32，RAM 极小 ⇒ 任何对它提出的要求必须「零常驻开销」** —— 不加自检、不加白名单扫描、
   不加新字段、不写兼容分支；宁可让作者升级时手工改一次 `config.json`。
5. **`name` 一旦参与匹配，就等于把安全边界降级成「同型号即通」** —— 钥匙身份必须只认 UUID；
   名字只用于人读。这条已写进对端要求单第 11 条，未落地前属已知漏洞（手环侧无法用后缀规避）。
6. **日志要「两级」而不是「一刀切」** —— 常态 D 级（落盘不上 logcat）、聚合 I 级（每 10 轮一条），
   才能既保住事后追溯、又不撑爆缓冲。但**上限是全机共享的**，做容量规划必须用全机总量算，不能按单模块。
7. **可观测性要从「事件流」升级到「台账 + 摘要」** —— 5000 行日志里找结论成本极高，且「没打日志」
   与「一切正常」无法区分。做法：累计计数落 SharedPreferences（永不被轮转）、上传前插一行摘要。
8. **Qt/串口工具拼命令时，任何含空格的字段都会让参数错位** —— 出厂名 `OPPO Reno9` 会让
   `KEY ADD %s %s %s` 拆错，且对端仍回「已发送」不报错（静默失败最难查）。做法：先改名去空格再登记。
9. **「本地打包」不等于「手机能装」** —— 调试期分发必须走 `mbh:/updates/` + `update.json`
   （sha256 用大写、size 必填、version 与 APK 清单逐字一致），手机点「检查更新」才拿得到。

### 配套提交说明（同批入库，非蓝牙钥匙功能）

- **`immich/` 模块（16 文件 / 约 5670 行）一并入库**：该模块自 2026-11-16 起已存在于工作区，
  且**已被跟踪文件引用**（`BridgeApplication.kt` / `MainScreen.kt` / `SettingsPages.kt` 均 `import
  my.bridge.com.immich.*`）。若只提交蓝牙钥匙，远程仓库将**无法编译**，故同批入库。
  调研与决策见 `docs/research/immich-integration.md`、交互原型 `assets/design/ui-mockup-immich.html`。
- **根目录卫生**：清理 1492 个 `pythonWorkappClient_*` 展平垃圾（49MB）与一次性 `poll_*/push_*/sync_*`
  脚本，移至 `build/_root_cleanup_20261118/`（`build/` 已在 `.gitignore`），并补 `.gitignore` 规则防再犯。
  展平成因：某次从 `references/immich/` 拷贝时把完整路径当文件名，路径里的 `\r` 被当成回车吃掉，
  `references` → `eferences`，所有分隔符消失。**此类文件从未进入 git**，远程仓库一直是干净的。

---



## 2026-11-18 · 🔌 VNT 冷启动不组网修复（v0.3.009 / code 3009）

**节点意义**：一处**架构级漏网**的收口。Bridge 各后台模块（极空、蓝牙钥匙、SSH、微信、相册…）在
进程冷启动后都能自动拉起，唯独 **VNT 组网不拉起**——用户只能在「手动点一下 APP 恢复前台」后才会组网。
根因是 VNT 当初为规避 Android 12+ 后台前台服务（FGS）启动限制，把自动拉起**只挂在了
`MainActivity.onStart`** 这一条链上，漏掉了开机/覆盖安装/杀进程重开这条「进程级」冷启动链。
本版补上一条 `VntBootReceiver` 自启链，与 SSH 同范式，修复闭环（日志实锤 + 真机覆盖安装验证通过）。

**关键架构结论**：

- **「规避 FGS 限制」不能牺牲「冷启动自愈」**：`MainActivity.onStart` 只在 Activity 可见时触发，
  开机自启 / 覆盖安装（`MY_PACKAGE_REPLACED`）/ 完全杀进程后重开且从未进前台时，`onStart` 永远不跑。
  而 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` 广播启动前台服务属**系统豁免场景**，不撞 FGS 限制——
  所以正确做法不是「只留 onStart」，而是「onStart 负责前台恢复 + BootReceiver 负责进程冷启动」两条链并存。
- **自启链的守卫要「纯意愿判定」，与触发点解耦**：`VntAutoStart.tryStart` 的三道守卫（记忆开 +
  未运行 + VPN 授权有效）本就与「谁触发的」无关，所以新增 BootReceiver 只需原样调 `tryStart`，
  守卫逻辑零改动、无行为回归。

### 修复记录（v0.3.009）

- **问题定位**：用户真机复现「覆盖安装后 2 分多钟，极空/钥匙广播正常拉起，VNT 主网不拉」。
  下发 `upload_log` 命令查日志，实锤：`17:20:36` 新进程冷启动（`BridgeApplication 初始化完成` +
  `MY_PACKAGE_REPLACED` 广播）后，「组网」tag 0 条新日志、`VntVpnService` 0 条日志——VNT 彻底没被触发。
- **根因**：三模块对比——极空/钥匙走 `Application.onCreate → evaluate()`、SSH 走 `SshBootReceiver`、
  VNT 只有 `MainActivity.onStart`。唯独 VNT 缺开机/更新自启链。
- **状态残留排查（定性为「假象」）**：日志里 17:19:14 的「已在运行/启动中/重连中，跳过」发生在
  旧进程仍存活时（当时 VNT 服务确实还在跑），是正确行为；`VntMeshState` 默认 status 为 `STOPPED`
  且是单例内存对象，进程被杀即重置——不存在需要单独修的状态残留。
- **修复**：新增 `VntBootReceiver.kt`（照 `SshBootReceiver` 范式，监听 `BOOT_COMPLETED` /
  `LOCKED_BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`）+ `AndroidManifest.xml` 注册（exported=true，
  三 action 同 SSH）。`VntAutoStart.tryStart` 零改动。
- **验证（日志实锤）**：覆盖安装后 `组网 收到广播：MY_PACKAGE_REPLACED → 自动组网：记忆已开启，
  冷启动自动开始组网 → VNT 已连接：86.74.128.88/24`，修复生效；通知栏同步出现 VNT 组网通知。

### 关键经验沉淀

1. **「后台服务能自动拉起」不等于「每个后台服务都自动拉起」** —— 同一个 APP 里不同模块的自愈链
   可能各不相同（onCreate / BootReceiver / onStart / STICKY），排查「某模块没起来」时先**横向对比**
   其它正常模块走的是哪条链，缺哪条就补哪条，而不是在模块内部找 bug。
2. **`onStart` 是「前台恢复」入口，不是「冷启动」入口** —— 凡「进程一起来就该跑」的能力，触发点
   必须放在进程级（`Application.onCreate` 或 `BootReceiver`），`Activity.onStart` 只能做「回前台兜底」。
3. **排查「是不是状态残留」先看对象默认值** —— 单例内存状态（如 `VntMeshState` 默认 `STOPPED`）会随
   进程销毁而重置，所谓「残留」往往是「旧进程还没死」的误读；定性前先确认状态对象的默认值与生命周期。
4. **覆盖安装（`MY_PACKAGE_REPLACED`）与开机（`BOOT_COMPLETED`）是同一条自启链** —— 加 BootReceiver
   时两类广播一起收，一次补链覆盖两类冷启动场景。

---

## 2026-11-20 · ⏱️ 对账触发 30 秒节流「丢弃触发」修复（v0.3.013 / code 3013）

**节点意义**：v0.3.010 之外的一个**独立新缺口**——对账触发的 30 秒节流（v0.2.179 引入，防 REPLACE
打断运行中 Worker）在「Worker 秒级完成后短时间内又拍照」时会**直接丢弃触发且无任何补跑**，积压
只能等 15 分钟周期兜底。日志实锤：第 1 张 12:31:33 传完，第 2 张 12:31:58（仅隔 26 秒）被节流
丢弃，空窗 **14 分钟**。修复：节流命中不再丢弃，挂 CATCHUP 延迟补跑 Worker。

### 修复记录（v0.3.013）

- **现象**：用户 12:20 前后截第 1 张图秒传；几分钟后截第 2 张不触发；直到 ~12:45（感知为熄屏再
  亮屏后）才传出，间隔 10~20 分钟。
- **排查（日志实锤）**：下发 `upload_log` 拉取日志还原时间线：12:31:32 第 1 张触发 → 秒传完成；
  12:31:58 第 2 张触发 →「对账触发节流：30 秒内已触发过，跳过」→ 此后无任何触发链活动；
  12:45:44 周期兜底才扫描传出。**触发链完全正常，是节流把触发丢弃了**。
- **根因（原设计假设错误）**：v0.2.179 节流 docstring 写「节流窗口内新拍的照片由同一次对账覆盖
  （扫描在窗口内必然包含）」——该假设只在「Worker 还在运行时拍照」成立。而网络约束为空（OnePlus
  故障规避，v0.2.175 起）后 Worker 入队即跑、**常为秒级完成**，扫描结束后窗口内的新触发被丢弃，
  不存在任何「未来的扫描」。设计时只考虑了「Worker 运行中连拍」，漏了「秒级跑完后再拍」这条
  **最常见路径**。
- **对抗性检查（推翻前结论的依据）**：①节流与 REPLACE 语义必须保留——REPLACE 有历史教训（KEEP
  曾致取消后唯一名被占、后续触发全部无效），且节流防的「相册页回前台频繁 REPLACE 打断上传」仍
  真实存在；②补跑不能用内存协程 delay——进程冻结（本例熄屏）时协程被暂停，必须用 WorkManager
  `setInitialDelay`（系统级调度，冻结/熄屏不丢）；③KEEP 策略幂等——窗口内连拍多张只需窗口结束
  后对账一次；④补跑与主 Worker 极小概率并发——checksum 去重 + 水位幂等，与 wifi_wait 同级已
  接受风险。
- **修复**：`triggerSyncNow` 节流分支改为挂起 CATCHUP Worker（唯一名 `immich_upload_catchup`，
  `setInitialDelay(剩余窗口+1s)` + 空约束 + KEEP）——窗口结束后强制补一次对账，最坏延迟从
  15 分钟降为 ~31 秒；`unregister` 同步取消。
- **验证**：编译 aapt 3013/0.3.013；CI #365 成功；CI 产物 aapt + dex 双验证（`immich_upload_catchup`
  与新日志文案均在 classes16.dex）；全量核对 main 无落后（262 文件仅本次 2 文件差异）后推送部署。

### 关键经验沉淀

1. **节流丢弃 ≠ 节流合并** —— 节流的正确语义是「合并到未来的执行」，不是「丢弃」。丢弃的前提
   是「已排队的执行必然覆盖本次事件」，该前提必须随架构演进而复核：网络约束清空后 Worker 从
   「分钟级等待」变成「秒级跑完」，原前提悄悄失效。
2. **性能优化（空约束提速）会反向制造时序漏洞** —— v0.2.175 为规避 OnePlus 故障清空网络约束，
   让 Worker 秒级完成是收益；但「完成得快」意味着「覆盖窗口内新事件」的假设更容易落空。改动
   执行时序的优化，必须重新审计所有依赖旧时序的防御逻辑。
3. **防打断类节流要配「补跑」而不是「信任窗口」** —— 与 v0.3.010 的门禁修复同构：拦截/节流
   类检查失败时，把「稍后必须再干一次」落在持久化任务（WorkManager delay）上，而不是寄希望于
   下一个不存在的触发。
4. **用户感知时间与日志时间是两套坐标** —— 本次用户报「12:20 截图、12:40 亮屏后触发」，日志
   实为 12:31/12:45；以日志为准还原链路，感知偏差不影响定性，但汇报时要点明差异避免误判。

---

## 2026-11-18 · 📶 仅 Wi-Fi 备份「蜂窝拍照回 Wi-Fi 不续传」修复（v0.3.010 / code 3010）

**节点意义**：相册自动备份「仅 Wi-Fi」门禁的一个**链路级缺口**收口。蜂窝下拍照被门禁拦截后，
此前没有任何机制在切回 Wi-Fi 时唤醒对账——照片一直积压到「恰好有新媒体事件」或「15 分钟周期
兜底」或「手动进相册页」才传出去。日志实锤空窗 11 分钟（18:55 拍照被拦 → 19:07 恰逢媒体事件
才传出）。本版把「拦截即终结」改为「拦截即挂起」，三层触发冗余，真机实测切回 Wi-Fi 后 **2 秒**
自动续传。

### 修复记录（v0.3.010）

- **问题**：用户反馈「蜂窝下拍照，回 Wi-Fi 后不自动上传，要手动打开 APP 进相册页才传」。
- **排查（日志实锤）**：下发 `upload_log` 拉取设备日志，还原完整时间线：18:03 Wi-Fi 下最后一张
  正常上传 → 18:24/18:39/18:54 三次 15 分钟周期兜底全被门禁拦（手机在蜂窝下）→ 18:55:55 蜂窝下
  拍照，ContentObserver 正常触发但 Worker 被门禁跳过 → 19:07:36 恰逢一次媒体变更事件才把积压
  照片传出，空窗 11 分 41 秒。
- **根因（双重）**：①门禁拦截分支 `return Result.success()` 直接终结 Worker——不重试、不等待、
  不留任何挂起任务；②全项目没有 `registerNetworkCallback`，网络切回 Wi-Fi 时无人被唤醒。此时
  ContentObserver（只在新媒体产生时触发）与 15 分钟周期兜底（粒度太粗）都不足以覆盖。
- **修复一（UNMETERED 等待 Worker）**：门禁拦截时改调 `enqueueWifiWaitWork`——入队一个带
  `NetworkType.UNMETERED` 约束的 OneTime Worker（唯一名 `immich_upload_wifi_wait`，KEEP 幂等），
  WorkManager 在网络切回不计费网络时由系统自动唤醒执行。任务+约束持久化在 WorkManager 自带
  Room 库，**跨进程死亡与设备重启**。
- **修复二（进程内 NetworkCallback 边沿监听）**：`ensureRegistered` 新增
  `registerDefaultNetworkCallback`，边沿检测「不计费网络从无→有」（蜂窝→Wi-Fi、断网重连、
  冷启动已在 Wi-Fi）即时 `triggerSyncNow`；Wi-Fi 内信号波动（恒满足）不重复触发，`onLost` 只更新
  边沿状态。挂靠 `BridgeApplication.onCreate → ensureRegistered`，进程拉起即重注册，规避
  OnePlus 对 JobScheduler 网络约束的跟踪故障（v0.2.175 实锤），零轮询。
- **三层冗余**：进程内 NetworkCallback（秒级）→ UNMETERED 等待 Worker（系统唤醒）→ 15 分钟周期
  兜底（原有）。任意一层失效仍有下一层。
- **验证（真机 + 日志双实锤）**：20:17:48 Wi-Fi 拍第一张秒传；20:18:17 蜂窝拍第二张被拦（新日志
  「挂起等待 Wi-Fi 恢复自动续传」）；20:19:59 切回 Wi-Fi 触发「网络恢复为 Wi-Fi（不计费）→ 触发
  对账」，20:20:01 上传完成——**续传延迟 2 秒**。
- **边界场景代码确认（未实测，理论闭环）**：①无网拍照→门禁拦截挂起，恢复 Wi-Fi 续传；②蜂窝
  拍照后设备重启→wifi_wait 在系统侧持久保留；③无网拍照后重启→水位/记账（DataStore）从未推进
  被拦照片，15 分钟周期 Worker（同样持久化）任何一次有网执行即补传。核心保证：**门禁拦截发生在
  一切持久化状态变更之前**，被拦照片对增量扫描而言永远是「新候选」。

### 关键经验沉淀

1. **「门禁拦截」不能等于「任务终结」** —— 拦截类检查（网络/权限/开关）失败时若直接 `return
   success()`，等于把「等待条件满足再干」的责任丢给了不存在的下一步；正确做法是入队一个带相反
   条件约束的任务（如 UNMETERED），把唤醒交给 WorkManager 的系统级约束机制。
2. **「挂起等待」必须落在磁盘而不是内存** —— WorkManager 任务 + 约束天然持久化（Room 库），
   跨进程死亡与设备重启；而 ContentObserver / NetworkCallback 这类监听器是进程内存，只能负责
   「触发时机」，且必须在 `Application.onCreate` 重注册——「监听器可丢，任务不可丢」。
3. **可靠性靠「拦截前无副作用」而不是「拦截后补偿」** —— 水位只在真正处理过文件后才推进，
   被拦照片永远留在待扫区间，这让任何一条触发链（含重启后的全新进程）都能凭同一次扫描兜底，
   无需为「中断恢复」设计任何专门状态。
4. **OnePlus/ColorOS 对 JobScheduler 网络约束不可信，进程内回调可信** —— v0.2.175 实锤网络约束
   跟踪故障后，本次的 UNMETERED Worker 仍可能在该机型上卡住，故主路径用 `registerDefaultNetworkCallback`
   （保活进程常驻，回调直接可编程判断），约束 Worker 降级为兜底层。

---

## 2026-11-13~15 · 🎥 监控功能里程碑（NVR 集成，v0.2.140→v0.2.161）

**节点意义**：Bridge APP 在「主页」后新增「监控」Tab，原生（Kotlin+Compose）重做 NVR 8200 统一控制台的
四大功能——实时预览 / 事件 / 云端 / 延时摄影。这是一条「从零落地 → 真机逐批收敛 → 手势/交互打磨 → 导航
收口」的完整脉络：v0.2.140 一次性落地 P0~P6，随后 15 个版本全部是真机反馈驱动的修复与体验打磨，最终在
v0.2.154 收敛手势交互、v0.2.155 完成导航收口（管理页移入主页顶部 Tab + 底部换工具页）。
随后有两条并行暗线把本里程碑延长到 v0.2.159：⑥探索引入 Tailscale 组网（冗余兜底引擎）但因「与 VNT 互斥、
无法真正全向互通」而**完全回退**；⑦事件页两轮体验打磨（摄像头昵称映射、窗口去重、快照状态轮换）；
⑧事件补图（v0.2.160，对接后端按需补图能力）；
⑨事件快照磁盘缓存（v0.2.161，跨离开监控页命中本地，省流量减服务端压力）。
核心决策与背景见专题文档 `docs/research/nvr-monitor-integration.md`（v1.2，已拍板），本文档只收
「以后还会用到的」根因结论与经验沉淀。

**关键架构结论（贯穿全程）**：监控是**纯客户端**实现——APP 通过既有 VNT 组网直连 hub（`86.74.128.68:8200`）
的 REST API，**服务端（NVR）零改动**。唯一一处跨服务端改动是延时摄影频率（改 NVR `.env`，见脉络四）。

### 脉络一 · 落地与骨架（v0.2.140→v0.2.141）

- **v0.2.140 一次性落地 P0~P6**：新增 `monitor/` 包 9 文件（MonitorPrefs/NvrApiClient/MonitorViewModel/
  MonitorPages/LiveView/EventListView/CloudBrowserView/TimelapseView/MonitorPlayer），底部导航 5→6 Tab
  （监控插主页后第 2 位），引入 Media3 ExoPlayer 播 fMP4 音视频流（H.264+AAC 有声音），设置页加「监控」
  分区（服务地址/令牌/自动轮询开关）。
- **v0.2.141 补日志**：首版真机排查发现监控包**零日志**（无任何 DiagLog），无法定位问题 → 统一 tag「监控」、
  9 文件全量补 DiagLog.i/w/e 上传链路。**经验**：新功能落地首版就该带日志，否则真机问题无从排查。

### 脉络二 · 真机逐批 bug 收敛（v0.2.142→v0.2.148）

- **v0.2.142 首批 8 bug 根治**：全部是「hub 代理 vs 单节点直连」的**路径/前缀语义错乱**——
  ①全部节点下 `/api/live/cameras` 被 hub 误当 node=api → 404（effectiveNode 回退首个在线节点）；
  ②单节点事件快照 URL 缺节点前缀 → 404；③心跳写死缺节点前缀 → 404；④⑤云端/事件录像点播 Source error
  （remote 缺 `/NVR备份/` 前缀，需先 locate 再 stream）；⑥切 Tab 协程未取消 → CancellationException 风暴
  （静默 rethrow）；⑦云端 path 同源；⑧首连 hub 超时无重试（连接类 IOException 重试一次）。
- **v0.2.143 复测 4 项**：①实时预览「全部节点」真正聚合（`fetchAllCameras` 并发逐在线节点合并，快照键
  `node|cameraId` 隔离）；②事件合并（同节点+同摄像头、时间差 ≤2s 去重，优先留快照）；③云端昵称映射
  （node_nick/cam_nicks）；④实时预览布局可选（1/2/3 列）。
- **v0.2.144 复测 4 项**：①事件去重时间戳带微秒解析失败 → 改 6 位微秒格式、阈值 ≤1s；②刷新防抖
  （withTimeoutOrNull 15s + 按钮禁用）；③云端类别汉字（human/motion → 人形事件/普通运动）；④云端路径记忆
  （SharedPreferences 按节点视图记前缀，因切 Tab 会销毁重建）。
- **v0.2.145 复测 3 项**：①首次进入「全部节点」误判无在线摄像头（根因 LaunchedEffect key 只绑 selectedNode，
  节点清单异步就绪后不重触发 → key 加 onlineNodeKeys）；②单路刷新按钮视觉+位置（移到底部名称后）；③云端
  切走再回来报 `coroutine scope left the composition`（CancellationException 被当业务错误，需单独 rethrow）。
- **v0.2.146→v0.2.147 方向纠正**：v0.2.146 误解用户意图（把「组网」移到底部），v0.2.147 纠正为
  **监控+组网都回主页顶部 Tab**——监控放组网之后（主页 7 页：短信/中继/控制/扫码/组网/监控/极空），
  底部工具栏回 5 项。**经验**：涉及「哪个 Tab 放哪」的布局调整，先复述确认再动手，避免方向性返工。
- **v0.2.148 收尾 6 项**：①播放器 back 先隐藏控制器（PlayerView.isControllerFullyVisible）；②事件时间短格式
  （设备自定义 `2026-11-14T0:9:16:30.034390` 四段冒号无法标准解析 → 字符串截取）；③back 判断实时预览 tab；
  ④首次启动无摄像头回归（nodesLoading 透传 + 800ms 重试）；⑤延时摄影昵称；⑥延时摄影频率改 5 分钟（见脉络四）。

### 脉络三 · 图片/视频查看与子页切换（v0.2.149→v0.2.154）

- **v0.2.149 图片查看器缩放 + 子 Tab 常驻**：①新增 `ZoomableImageView`（事件快照大图双指缩放 1~5 倍 +
  平移 + 双击复位）；②监控四个子 View 由 `when(currentTab)` 条件渲染改为**常驻叠加 + zIndex 切换**，避免
  切子 Tab 时销毁重建导致重新拉取。**核心洞察**：四个子 View 的 LaunchedEffect 都是「数据 key 驱动」而非
  「进入组合驱动」，所以不销毁组合即不重跑。
- **v0.2.150 紧急修复子 Tab 画面重叠**：v0.2.149 常驻叠加引入**严重 bug**——四个子 View 根节点透明，
  活动 Tab 虽 zIndex 最高但透明区域透出下层（延时摄影组合顺序最后、非活动 Tab 里绘制层级最高，故其画面
  「盖住」其它页）。修法：给每个子 View 包裹 Box 加不透明背景。**经验**：常驻叠加切换可见性时，子 View 根
  节点必须不透明，这是「when 条件渲染」换「常驻叠加」最易踩的坑。
- **v0.2.151 视频缩放 + 实时预览流式显示**：①MonitorPlayer 加双指缩放（原生 ScaleGestureDetector 1~4 倍）；
  ②实时预览改流式——摄像头清单到手立即出网格，快照并发逐路点亮（不再等全部返回才显示）。数据层本就是
  并发逐路累加（流式存储），此版把显示层也改流式。
- **v0.2.152 播放器手势+控制器重构**：用户三点需求——①点屏呼出「暂停/播放」键（进度条上方，3 秒自动隐藏）
  替代 Media3 自带控制器；②双指缩放 + 单指平移；③返回键三级优先级（设置面板→复位缩放→关闭播放器）。
  关闭 useController，自绘底部控制条 + 底部设置抽屉（速度/音频/画质），缩放上限定 6 倍。
- **v0.2.153 修复触摸全失效 + 画质移到顶栏**：v0.2.152 的 `setOnTouchListener` 返回 `isInProgress`，
  缩放未进行时返回 false → Android 判定「该 View 不处理手势」→ 后续 MOVE/UP 不再分发 → 点按/缩放/平移全失效。
  修法：始终返回 true 完整接管。画质从设置抽屉移到顶栏「设置」按钮左侧。
- **v0.2.154 根治「缩放一次后第二次失效」**：原生 `ScaleGestureDetector` + `GestureDetector` 在
  setOnTouchListener 里共享事件，状态机在连续多次手势时互相干扰、状态残留 → 第二次缩放无法重新开始、平移失效。
  **彻底方案**：放弃原生 detector，改用**纯 Compose 手势**（`detectTransformGestures` + `detectTapGestures`），
  通过透明覆盖层接收手势，与图片查看器 ZoomableImageView 同套。最终收敛。

### 脉络四 · 延时摄影频率（跨服务端，v0.2.148）

- 延时摄影抓帧频率由**服务端** NVR（盒子2 `86.74.128.68`）`.env` 的 `TIMELAPSE_SNAPSHOT_SECONDS` 决定，
  v0.2.148 由 1800（30 分钟）改为 300（5 分钟）。**时长是派生值**：`时长 = 当天帧数 ÷ TIMELAPSE_FPS（10fps）`，
  原来 30 分钟/帧 → 48 帧/天 → 4.8 秒；改 5 分钟/帧 → 288 帧/天 → 28.8 秒。客户端说明文案同步改「约 29 秒」。
  **经验**：客户端显示的「时长」可能是服务端参数的派生结果，改参数前先算清派生链再同步文案。

### 脉络五 · 导航收口（v0.2.155）

- **v0.2.155 导航结构调整**：①底部「管理」移到主页顶部 Tab 最后一位（id=7）；②底部原「管理」位置换成
  「工具」页（4×4=16 占位图标，点击 Toast「功能开发中」）；③主页 TabOrderPrefs 迁移简化为「旧 7 页末尾
  追加 id=7」（无需整体重排）。**经验**：把「管理」这类低频但重要的页面从底部工具栏挪到主页顶部 Tab，
  用「末尾追加 id + 简单迁移」即可，不必整体重排既有 id；设置页排序编辑器靠 `PAGE_TITLES` 动态取值自动带出。

### 脉络六 · Tailscale 组网探索与完全回退（v0.2.156→v0.2.157）

- **v0.2.156 引入 Tailscale（已废弃回退）**：探索「冗余兜底组网引擎」，走 tsnet + gomobile 交叉编译成
  AAR（`app/libs/Tailscale.aar`，60.5MB）+ 组网页切换式卡片接入。**真机验证暴露两个致命问题**：①通知栏
  无 Tailscale 信息（VNT 有）；②单向互通——本机可 ping 手机，手机连不到其它 Tailscale 设备。根因：tsnet
  采用 **userspace 模式**，进程自己应答入站但出站需显式走 SOCKS5 代理 `127.0.0.1:1055`；若改 TUN 模式则占
  唯一 VPN 槽位与 VNT 互斥，且 tsnet 的 TUN 是半成品（UDP 转发不完整）。**结论**：与 VNT 无法共存、也无法
  真正实现全向互通 → 放弃，完全回退。
- **v0.2.157 回退出包（版本号跳号）**：手机已装 156（code 356），服务器回退到 155（code 355）后 check_update
  因 356>355 判定「无更新」，手机不触发安装。**做法**：版本 bump 到 357（跳过被废弃的 356），代码内容 =
  回退后的纯净 v0.2.155。产物 size 与 155 完全一致，APK 内只有 `libvnt_jni.so`、无 `libgojni.so`（证明彻底回退）。
  **经验**：回退时若已发布过更高版本号，必须出新版本号（跳过被废弃版本）才能让已装新版的手机触发更新；
  回退正确性的判据是「git diff 为空 + 编译通过 + 产物 size 一致」，而非对比 APK MD5（同一代码两次打包 MD5
  必不同，因签名时间戳不同）。残留调研稿 `docs/research/tailscale-integration.md` 保留为「未采用方案」存档。

### 脉络七 · 事件页打磨收口（v0.2.158→v0.2.159）

- **v0.2.158 两项修复**：①事件页摄像头显示原始 ID（`cam_2`）→ 补 `camNick(ev)` 昵称映射（
  `nodes.find{id==node}.camNicks[cameraId] ?: cameraId`，对齐 TimelapseView/CloudBrowserView 既有范式）；
  ②事件去重从「相邻比较 + 1 秒」升级为「**窗口去重 + 3 秒**」（用户拍板方案 B）——按「节点|cameraId」各自
  维护最近一条下标，与该摄像头最近一条时间差 ≤3 秒即合并、保留优先级高者（有快照>人形>运动），**不依赖
  hub 返回排序**。去重是**纯客户端**实现（hub 只返回原始事件、客户端「拉全量再内存剔除」，非「拉取时挑选」）。
- **v0.2.159 快照状态轮换**：事件页快照「无快照/下载中/下载失败」此前混为同一种占位（转圈直到下载成功才
  切换真实图），用户难区分。引入 `ThumbState` sealed class（`Loading`/`Success(bitmap)`/`Failed`），`thumbs`
  从 `Map<String,Bitmap>` 改 `Map<String,ThumbState>`。四态视觉区分：🈳 无快照（灰占位）、🔵 下载中（蓝转圈+文字）、
  ⚠️ 失败（琥珀色 +「加载失败·点按重试」可点击重试，`loadThumb(force=true)` 绕过「已有状态即跳过」守卫）、
  🖼 成功（真实 Bitmap）。**经验**：异步下载类占位要显式建模「无数据 / 加载中 / 失败 / 成功」四态，失败态
  提供重试入口，避免「下载中=失败=无数据」混为一体让用户无从判断。

### 脉络八 · 事件补图（v0.2.160）

- **背景**：后端 NVR 新增「按需补图」能力（无图事件从本地录像段→点播缓存→云端封面三级降级补救快照并回填
  `snapshot_exists`）。后端作者提供《APP补图改造说明.md》，但**其 APP 建议需结合本端调研修正**：①文档建议
  `eventId: Long` 是错的——服务端 `event_id` 为 `TEXT PRIMARY KEY`，必须用 **String**；②本端 `NvrEvent` 此前
  根本未解析 `event_id`，是补图前提缺口，需先补上；③前端 Web 已做「自动补图」，但用户拍板 APP 走**纯手动**
  （点按触发，不主动发请求，省电流量）。
- **实现**：`NvrEvent` 新增 `eventId`/`canRegen`；`NvrApiClient` 新增 `regenSnapshot(node, eventId): RegenResult`
  （POST `/api/events/{id}/regen_snapshot`，解析 `status/message/snapshot_path`）；`EventListView` 新增
  `ThumbState.RegenLoading/RegenFailed` 两态 + `regenThumb()`。无图事件按 `canRegen` 分流：可补 → 「⟳ 补图」按钮
  （点击 → 补图中 → 成功显示真图 / 失败点按重试）；不可补 → 沿用「无快照」占位。**补图成功后直接用服务端返回的
  `snapshot_path` 下载缩略图**（不再复用 `loadThumb`，因其会因 `snapshotExists` 仍为 false 提前 return），并同步
  更新事件对象 `snapshotExists=true` 触发有图分支渲染，无需刷新列表。
- **状态键设计**：补图过程态用 `node|eventId`，成功后图落到 `node|snapshotPath`（新路径），渲染时无图可补走
  regenKey、有图走 snapKey，互不干扰。

**关键经验沉淀**：
- **hub 代理 vs 单节点直连的路径前缀是监控 bug 的主源头**：`/api/...`（单节点直连）与 `/<节点ID>/api/...`
  （hub 代理）两种形态，列表条目是否含 `node` 字段、心跳/点播 URL 是否要补节点前缀，都要按「当前视图是
  全部节点还是单节点」区分。**可复用做法**：凡涉及「聚合 vs 直连」双形态的 API 客户端，集中封装一个
  `effectiveNode` / `nodeBase` 路由函数，所有 URL 组装走它，避免散落各处的裸拼前缀。
- **`CancellationException` 必须单独 rethrow，不能当业务错误吞掉**：协程取消（切 Tab/退页）会抛
  CancellationException，若被 `catch(Exception)` 捕获并写 state，会引发「coroutine scope left the composition」
  风暴或状态错乱。**可复用做法**：所有 `catch` 前先 `catch(CancellationException) { throw it }`。
- **AndroidView 里做多点手势，用 Compose `detectTransformGestures` 而非原生 detector**：原生
  `ScaleGestureDetector`/`GestureDetector` 组合在 setOnTouchListener 共享事件时状态机易在连续手势时卡死；
  且 setOnTouchListener 返回 false 会让系统中断后续事件分发。**可复用做法**：PlayerView 等 AndroidView 上做
  自定义手势，用透明 Compose 覆盖层 + `detectTransformGestures`/`detectTapGestures`，与纯 Compose 组件（如
  图片查看器）保持同一套手势逻辑，稳定且可复用。
- **「子 Tab 切换不刷新」用常驻叠加 + zIndex，但子 View 根节点必须不透明**：`when(currentTab)` 切 Tab 会
  销毁重建导致重新拉取；改常驻叠加 + zIndex 切换可见性可保留状态，但透明根节点会透出下层画面。
  **可复用做法**：常驻叠加方案下，每个子 View 包裹 Box 显式 `background(MaterialTheme.colorScheme.background)`。
- **非标准时间戳/字段优先字符串处理而非标准解析**：设备事件时间是自定义格式
  `2026-11-14T0:9:16:30.034390`（四段冒号 + 微秒），`LocalDateTime.parse` 必失败。**可复用做法**：来源不可控的
  时间/字段，先确认实际格式，能用字符串截取就用字符串截取，别硬套标准解析器。
- **引入第二套组网引擎前，先确认与现有引擎的「互斥性」与「全向互通性」**：Tailscale tsnet 的 userspace
  模式入站可达但出站需显式走本地 SOCKS5 代理，改 TUN 模式又占唯一 VPN 槽位与 VNT 互斥、且 UDP 转发不完整。
  **可复用做法**：评估冗余组网方案时，先厘清「占不占 VPN 槽位」「入站/出站是否都通」「能否与现有引擎并存」
  三条硬约束，任一不满足（尤其「无法真正全向互通」）即应止损回退，别在单向互通上继续投入。
- **回退的正确判据是「git diff 为空 + 编译通过 + 产物 size 一致」，不是对比 APK MD5**：同一份代码两次打包
  MD5 必然不同（debug 签名时间戳不同）。且若已发布过更高版本号，回退后必须出新版本号（跳过被废弃版本），
  否则 check_update 因「本机版本号 > 服务器版本号」判定无更新，已装新版的手机永远收不到回退包。
  **可复用做法**：回退三件套——核对 git tree 干净、编译产物 size 与锚点一致、版本号递增跳号出新包。
- **异步下载占位要显式四态建模，失败态给重试入口**：「无数据 / 加载中 / 失败 / 成功」是四种不同状态，
  若只用「转圈直到成功才换图」一种占位，用户无法区分「正在下」「下失败了」「本来就没图」。**可复用做法**：
  用 sealed class 显式枚举状态，加载中带进度反馈、失败态醒目并支持点按重试（重试用 force 参数绕过
  「已有状态即跳过」的缓存守卫），无数据用独立灰色占位而非套用加载样式。

### 脉络九 · 事件快照磁盘缓存（v0.2.161）

- **背景**：事件快照 `thumbs` 此前是 `remember` 内存缓存，生命周期仅限 `EventListView` composition 存续期。
  「二级 Tab 内切换」早已由 v0.2.150「常驻叠加 + zIndex」解决（不销毁、不重拉），但**离开整个监控页再回来**
  时 `MonitorPage` 被主页 `when(tabOrder)` 销毁，`thumbs` 全丢，重拉全部缩略图——快照约 345KB/张，首屏数 MB
  经 VNT 隧道重拉，浪费流量 + 增加 hub 代理压力。
- **实现**：新增 `NvrSnapshotCache`（单例 object），封装磁盘缓存读/写/淘汰，键 = `md5(node|snapshotPath)`
  （区分不同节点同路径），存 `cacheDir/nvr_snapshots/`。`loadThumb`/`regenThumb` 两处下载改为「先查磁盘缓存 →
  未命中网络下载 + 写缓存」。淘汰用**容量 LRU 50MB + 时间 7 天**双重策略，**懒清理**（写入时触发，按最后
  访问时间淘汰，读命中 `setLastModified` 刷新访问时间保证 LRU 语义），未命中自动回退网络。
- **复用范式**：沿用 `JikongSpeaker` 的 TTS 缓存范式（`cacheDir/{md5}` + 容量上限 + 最后访问时间淘汰），
  风格与既有代码一致，不引入额外依赖。

**关键经验沉淀**：
- **`remember` 缓存的生命周期判断，关键是「离不离开 composition」，不是「切不切 Tab」**：`when` 分发会销毁
  子树，常驻叠加 + zIndex 不会。要判断某状态会不会丢，先追「谁持有它、谁的 composition 会在什么条件下销毁」，
  别只看表面交互。**可复用做法**：跨页面/跨 Tab 需要持久化的缓存，用磁盘（`cacheDir`）而非 `remember`；
  `remember` 只承载「当前可见子树」的临时态。
- **展示类缩略图缓存用「容量 LRU + 时间」双重淘汰，且懒清理足够**：快照是「看一眼」的展示缓存，无长期价值，
  按容量淘汰自然控制磁盘占用、按时间兜底清理陈旧项；写入时触发清理即可，无需独立后台定时任务（省服务开销）。
  **可复用做法**：缓存键要含「命名空间 + 唯一标识」且对可能冲突的维度（如节点）取 md5，避免不同来源同 key 串味。

---

## 2026-11-13 · 🔊 v0.2.137 极空播报音量提升：排除音频中继误判

**节点意义**：极空播报「提升音量」的智能检测本意是「无**其他程序**播放才提升」，但音频中继的
AudioTrack 用 `USAGE_MEDIA` 且只要开始收流就常驻播放（对端静音也输出低频底噪），被
`isOtherAppPlaying` 遍历 `activePlaybackConfigurations` 时命中 `USAGE_MEDIA`，误判为「其他程序在播放」，
导致中继开着时极空播报**永不提升音量**。v0.2.124 的排除机制只排除了极空自己的播报 MediaPlayer，
未覆盖中继。

**修复（用户拍板简化方案「只判中继」）**：在 `shouldBoostProvider` 的 `otherPlaying` 判断里追加
`&& !AudioRelayService.isRunning()`——中继开着就把它当「咱们自己」、不算「其他程序」，照常提升；
即使中继与第三方同时播放也提升（用户确认可接受此边缘场景）。理由：「其他程序」的「其他」指
Bridge App 之外的程序，中继是 Bridge 自身功能，不该算「其他」。

**发版**：升 `versionName` 0.2.136→0.2.137、`versionCode` 6→7。

**关键经验沉淀**：
- **`activePlaybackConfigurations` 拿不到 uid/包名，无法直接区分「自己 vs 第三方」**：遍历结果只有
  usage/contentType，`getClientUid` 是 @hide 隐藏 API。要排除「自己的播放」，只能靠「自己知道自己在不在播」
  的内部状态（如 `AudioRelayService.isRunning()`）做减法。可复用做法：凡要「排除自己播放」的场景，优先
  复用现有服务的对外状态量，而不是去反射隐藏 API。
- **「其他程序」的语义要用户拍板**：智能检测的「其他」到底指「本 App 之外」还是「本功能之外」，是产品
  语义而非纯技术问题；本次用户明确「其他 = Bridge 之外」，且接受「中继+第三方同时播也提升」的边缘场景。
  可复用做法：涉及「是否打断用户当前音频」的判断，先和用户对齐「其他程序」的边界，再决定排除范围。

---

## 2026-11-13 · 🔌 v0.2.136 极空靠近自动连接：蓝牙关闭→重开失效修复

**节点意义**：用户确认「关闭蓝牙系统通知不消失、但关闭蓝牙重开必须不影响靠近自动连接」的期望后，
代码推演发现 `JikongProximityService` 的蓝牙开关广播 `btReceiver` **只处理 `STATE_ON`、漏了 `STATE_OFF`**：
蓝牙关闭时系统只把底层 GATT 断开（`setConnected(false)`），`autoConnectAttached` 标记**残留为 true**，
重开后 `evaluateInPlace` 命中「已挂起」判断直接 return，**永不重挂**，靠近自动连接静默失效。

**修复**：`btReceiver` 补 `STATE_OFF` 分支——`detachAutoConnect()` 清残留标记 + `updateNotificationText()`
刷新通知文案（通知保留、仅文案切到「等待条件满足（蓝牙未开）」）；`STATE_ON` 分支补刷新通知
（重挂成功后文案从「等待条件满足」切回「监听默认保护板中」）。

**发版**：升 `versionName` 0.2.135→0.2.136、`versionCode` 5→6。

**部署**：2026-11-13 已按 v0.2.135 流程部署到魔百盒（mbh，LAN 192.168.31.30）
`/home/qwe159357/software/appClient/server/data/updates/`：旧 135 APK 备份至 `.bak/`、`update.json` 同步
（sha256 `fcabba0e…c76a`、size 58805084），`supervisorctl restart appclient:appclient-server` 后服务 RUNNING，
远程 sha256 与本地逐字节一致。真机「关闭蓝牙→重开靠近自动连接」场景待用户验证。
并据此把「部署到远程服务器 = v0.2.135 流程 = 部署到魔百盒」固化为打包话术约定
（`docs/dev/release-pipeline.md` §一）。

**关键经验沉淀**：
- **「走远断开」与「蓝牙被关闭」两种断开必须区分对待**：前者是 autoConnect 的核心场景（标记必须保持 true
  让系统后台持续重试），后者才是标记残留需要清理；清理只能放 `btReceiver` 的 `STATE_OFF`，**不能**放
  `STATE_DISCONNECTED` 回调。**可复用做法**：凡「标记残留导致重开失效」类 bug，先定位「该标记的清理入口
  是否覆盖了所有让它失效的触发源」，再对号入座补分支。
- **广播只处理开、不处理关，是「重开后失效」类 bug 的典型根因**：`STATE_ON` 重评估但 `STATE_OFF` 不清理，
  造成「开时以为自己还挂着」的错觉。可复用做法：成对的系统状态广播（蓝牙/网络/定位等），开关两侧要么都处理、
  要么明确注释「另一侧为何不需要」。

---

## 2026-11-15 · 💡 v0.2.162 极空靠近连接三态触发 + 亮屏直连 + 来源分音

**节点意义**：用户想优化「靠近自动连接」平均约 30s 的命中延迟——保护板广播间隔不可控、提高控制器扫描
占空比又耗电（是最后手段），于是提出「用亮屏动作替代被动等待」：用户一亮屏（电源键/指纹/抬手/双击唤醒）
就主动直连，把 30s 压缩到秒级。为可验证、可回退，落地为**三态触发方式**设置 + **连接来源标记**（日志可排查）+
**按来源分音蜂鸣**（靠耳朵就能分辨连接方式）。

**实现**（三块，耦合在「连接来源」标记上）：
1. **三态触发方式**（`JikongPrefs` 新增 `MODE_AUTO/BROADCAST/SCREEN_ON`，默认 AUTO）：
   - 广播 = 纯原模式，只挂 autoConnect 监听（亮屏不触发）；
   - 亮屏 = 只靠亮屏直连，**完全不挂 autoConnect**（纯净测试环境，连上即证明亮屏机制生效）；
   - 自动 = 两者都有（亮屏直连 + autoConnect 兜底）。
   设置页开关下加三态循环点击，总开关关时置灰，切换即 `evaluateInPlace` 重评估（切亮屏摘挂起、切广播/自动挂起）。
2. **亮屏直连**：`JikongProximityService` 动态注册 `ACTION_SCREEN_ON` 接收器 + 10s 冷却；亮屏回调判断 mode
   （广播模式忽略）后调 `JikongController.triggerScreenOnConnect`（controller 自有 scope 异步直连，复用抢占式
   `connect()`——入口 `cancelPendingConnect` 自动清残留挂起，失败后 `finally` 回退挂起，几乎零新增代码）。
3. **来源标记 + 分音**：`connect()` 加 `source` 参数（`SOURCE_MANUAL/SCREEN_ON/AUTO_CONNECT`），companion 存
   `lastConnectSource`；三条成功路径日志统一带「来源=xxx」；`JikongSpeaker.beepConnected` 加双参重载，固定映射
   亮屏→清脆叮(id4)、广播→叮咚(id5)、手动→用户配置音。

**发版**：升 `versionName` 0.2.161→0.2.162、`versionCode` 361→362。

**关键经验沉淀**：
- **「被动等待的随机延迟」可用「高频零成本的用户动作」作加速触发器**：autoConnect 低占空比扫描的命中延迟不可控
  （广播间隔 × 扫描占空比共同决定），而「亮屏」是用户自己主动、本身就在耗电的动作，顺带触发一次 direct connect
  （autoConnect=false，秒级）几乎零额外成本。可复用做法：凡「后台被动监听命中慢」的场景，找「用户必然触发的
  前台动作」当触发器，把被动等待转成主动抢跑，同时保留原被动机制作兜底、两者不互斥。
- **可验证性要靠「排他模式」而非「开关叠加」**：若只做「自动=亮屏+广播」，连上后无法区分是哪个来源连的。
  引入「亮屏」排他模式（完全不挂广播）后，连上即 100% 证明亮屏机制生效；再叠加来源日志 + 分音蜂鸣，三重手段
  隔离变量。可复用做法：调试/验证型功能要提供「能隔离单一变量的开关」，而不是只能「开/关叠加」的开关。
- **`const val` 只能放 companion object**：`JikongController` 是普通 `class`，`const val` 放类体内编译报错，
  必须移入 `companion object` 才能被 `JikongController.SOURCE_XXX` 静态引用。

---

## 2026-11-15 · 🎵 v0.2.163 极空连接提示音按来源分别自选（替代固定映射）

**节点意义**：v0.2.162 的「按来源分音」用的是**固定映射**（亮屏→清脆叮、广播→叮咚，写死不可改），
用户希望三种连接方式（手动/亮屏/广播）的提示音**都各自可自选**，体验更好、也符合「用户可控」的一贯偏好。

**实现**：把 `JikongPrefs` 的单一 `beepSoundId` 拆成三个独立键——`beepManualId`(默认2=双嘀)、
`beepScreenOnId`(默认4=清脆叮)、`beepBroadcastId`(默认5=叮咚)，各加 getter/setter；默认值保留
v0.2.162 固定映射的分音语义（即「固定映射变成可改的默认值」，老用户无感）。`JikongSpeaker.beepConnected(ctx,source)`
的 `when` 从「返回写死 id」改成「按 source 查对应 Prefs 键」。设置页把单组 5 选 1 改成三个独立小节
（手动/亮屏/广播各一组），抽 `BeepSoundRow` 私有 Composable 复用，点选即试听 + forceReport。

**发版**：升 `versionName` 0.2.162→0.2.163、`versionCode` 362→363。

**关键经验沉淀**：
- **「固定映射」升级为「用户可配」时，用「默认值=原映射值 + 独立键」做无缝迁移**：把原来写死的
  when 分支值变成新键的默认值，老用户升上去配置不变、新用户拿到有区分的默认值，无需数据迁移。
  **可复用做法**：任何「先固定、后放开配置」的功能，第一步就把映射值当默认值固化，而不是直接改语义。
- **旧 key 保留为别名可避免破坏兼容**：`beepSoundId`/`setBeepSoundId` 保留为 `beepManualId` 的别名，
  旧调用点（远程同步、其它模块）零改动。可复用做法：拆分配置键时，旧键重定向到新键而非直接删除。

---

## 2026-11-15 · 🔊 v0.2.164 极空快速熄屏播报电量/时速（锁屏双击的替代方案）

**节点意义**：用户想要「锁屏双击屏幕播报电量/时速」，但 App 拿不到双击手势本身（系统私有能力），只能
拿到副作用「亮屏」。方案演进暴露一个**方向性教训**：把「高频动作（亮屏）绑定到常态状态（已连接）上的
有感知输出（语音）」，必然高频打扰——已连接是疾风附近的常态、亮屏是高频动作，「亮屏即播」会让用户每次
正常解锁刷手机都被播报打断（且这不是「绕过静音」引入的，是「亮屏触发播报」组合本身的固有缺陷）。

**方案（用户拍板，多轮收敛）**：把播报挂在**熄屏**（`ACTION_SCREEN_OFF`）而非亮屏，判据=「亮屏→熄屏」
间隔 ≤ 阈值（默认 5 秒、可设置 0~3600，**0=关闭**）。用户连按两次电源键（先亮后熄，间隔越短越快）即主动
触发；正常使用手机时亮屏到熄屏间隔远超阈值，**天然不误播**。曾考虑「摇一摇」方案被否——挂加速度传感器
显著增能耗（与「不增能耗」硬前提冲突）+ 走路/坐车抖动误触难控。

**实现**：
- `JikongProximityService`：`screenReceiver` 增监听 `ACTION_SCREEN_OFF`，新增 `onScreenOff()`——阈值≤0 返回、
  算「亮屏→熄屏」间隔、已连接才 `speakDashboardNow()` 播报电量/时速/续航；**未连接时静默跳过、不触发连接**；
  companion 内新增 `lastScreenOnAt` 记录亮屏时刻。零新增传感器/轮询，复用既有广播监听。
- `JikongPrefs`：新增 `quickScreenoffSpeakSec()`/`setQuickScreenoffSpeakSec()`（键 `jikong_quick_screenoff_speak_sec`，
  默认 5，coerce 0~3600）。
- `JikongPages`：设置页「连接成功提示音」后加「快速熄屏播报」小节（OutlinedTextField 输整数秒 + 0=已关闭提示）。

**发版**：升 `versionName` 0.2.163→0.2.164、`versionCode` 363→364。

**关键经验沉淀**：
- **「高频动作 × 常态状态 × 有感知输出」必高频打扰**：判断一个自动触发是否可接受，先看触发动作的频率
  与被触发输出的打扰程度，再看它是否落在「常态状态」上。亮屏做「连接」没事（已连接后静默 no-op），做
  「播报」就灾难（已连接是常态、亮屏是高频）。**可复用做法**：自动语音/提示类输出，触发点应放在「用户
  已主动收尾」的动作（如熄屏）而非「用户即将操作」的动作（如亮屏），用时间间隔做意图过滤器。
- **拿不到「意图手势」时，用「手势副作用 + 时间间隔」逆向推断**：双击拿不到，但「亮屏后很快熄屏」这个
  可观测的副作用能高置信度区分「快速查一眼」vs「正常使用」。可复用做法：系统不暴露的意图，找它的可观测
  副作用 + 一个可调阈值，让用户自己控制灵敏度（0=关）。

---

## 2026-11-13 · 🎯 v0.2.135 探活方向纠偏（服务器断连 ≠ 实例死亡，根治死循环）

**节点意义**：v0.2.133/134 的探活虽然加了「连续确认」，但**方向错了**——它把「与 VNTS 服务器
断连」误判成「VNT 实例死亡」而 stop 重连。真机实测（v0.2.134 仍刷屏）：蜂窝网络正常、tun0 接口
CONNECTED、实例其实**活着**（已拿 VIP 86.74.128.88），只是 VNTS 服务器（039039.xyz:31008）连不上；
此时 `getServerList().connected=false` 反映的是「服务器断连」而非「实例死亡」，探活据此 stop 重连，
重连后服务器依然连不上 → 又 stop，**死循环本质未变**。叠加探活 sleep 被 VPN 接口建立的 `onAvailable`
打断（`networkJustRecovered` 置 true），探活变成 ~250ms 疯狂轮询，「连续 3 次」1 秒内凑齐。

**修复（用户拍板「探活只更新通知不 stop」）**：
- 探活**只更新通知**：连续 3 次（约 15s）服务端全失联 → 通知「服务器连接中断 · 等待服务端恢复」；
  恢复则改回「已连接」。**不再 `net.stop()`**，实例死亡交给 `nextEvent()` 的 `instance_stopped`
  走既有监督重连（正确机制）。
- 探活**独立 sleep**（`probeSleep`）：不响应 `networkJustRecovered`，稳定固定周期。
- 通知标题增「服务器连接中断」分支。

**发版**：升 `versionName` 0.2.134→0.2.135、`versionCode` 4→5。

**部署**：2026-11-13 已上传魔百盒（mbh，LAN 192.168.31.30）`/home/qwe159357/software/appClient/server/data/updates/`，
旧 134 APK 备份至 `.bak/`，`update.json` 同步，supervisor 重启 `appclient:appclient-server` 后真机验证通过：
通知断线时稳定显示「服务器连接中断 · 等待服务端恢复」（约 15s 确认后出现，服务端恢复前持续保持，不刷屏）；
系统层「已激活 VPN」/顶部 VPN 图标始终存在（探活不 stop 实例、tun0 存活）。

**关键经验沉淀**：
- **「服务器断连」≠「实例死亡」，探活不能据此 stop 实例**：VNT 2.x 中 `getServerList().connected=false`
  反映的是与 VNTS 服务器的实时连接断开，而实例仍活着（已拿 VIP、tun0 正常）；实例是否真正死亡只有
  `nextEvent()` 的 `instance_stopped` 是权威信号。把「服务器断连」当「实例死」去 stop 重连，只会
  重连后服务器仍连不上 → 又 stop 的死循环。**可复用做法**：探活只负责「更新状态展示（通知）」，把
  「是否重连实例」的决策权交还给 native 的 instance_stopped 事件。
- **探活线程的 sleep 必须与网络回调解耦**：VPN 接口（tun0）一建立就触发 `onAvailable` → 置
  `networkJustRecovered=true`，若探活复用带该标志打断的 sleep，等待会被瞬间打断成 ~250ms 疯狂轮询，
  把「连续 N 次确认」压到 1 秒内凑齐、防抖失效。**可复用做法**：探活用独立纯时间片 sleep，只响应
  代次变更与线程中断。

---

## 2026-11-13 · ⚡ v0.2.134 探活误判抖动修复（连续确认 + 退避递增）

**节点意义**：v0.2.133 的探活线程解决了「断线不更新」，但真机又暴露新问题——连不到 VNTS
服务器时，通知在「断线重连中/已连接」之间**高频闪烁**（几百毫秒一轮），且永远「第 1 次」，
组网页也疯狂刷新。根因有二：① `getServerList()` 在连接刚建立/实例重建瞬间会返回「全失联」的
**过渡态**，探活「单次失联即 stop」误判为真断线 → stop → 重连 → 又误判，死循环；② `runSupervisor`
里 `if (hadConnected) attempt = 0`，每次 stop 前其实都连上过，退避计数被反复归零，永远第 1 档。

**修复（用户拍板「连续 3 次失联」阈值）**：
- 探活加**连续确认**：`DOWN_CONFIRM_COUNT = 3`，连续 3 次（约 15s）持续失联才判真断线；任一次
  「仍连」即清零计数。
- 探活**首查延迟一个周期**（5s），避开连接建立瞬间的过渡态。
- 退避计数修正：新增 `stable` 判定（曾连上且存活 ≥ 一个探活周期），只有稳定连接才重置 `attempt`，
  「连上即断」的抖动不再归零，退避逐步 2→4→8s 拉大。

**发版**：升 `versionName` 0.2.133→0.2.134、`versionCode` 3→4。

---

## 2026-11-13 · 🔍 v0.2.133 通知断线不更新修复（探活缺失）

**节点意义**：v0.2.132 修复了「卡正在启动」，但真机又暴露反向 bug——断网后界面已显示
「未连上服务端」，通知却**一直停在「已连接」不更新**。根因是通知与界面用了两套不对称的断线
感知：界面每 5 秒主动 RPC 探活（立即感知），通知却只靠 `nextEvent()` 被动等 native 心跳超时
（有延迟），期间 worker 卡在阻塞的 `nextEvent`，走不到重连分支。

**修复**：`VntVpnService.kt` 新增探活线程 `startProbe`/`stopProbe`——连接成功后每 5 秒查
`getServerList()`，服务端全部 `connected=false` 即判定断线，主动 `net.stop()` 让阻塞的
`nextEvent` 立即返回，复用既有监督循环重连链路（更新通知 + 退避重连）。代次校验防误停新实例。

**发版**：升 `versionName` 0.2.132→0.2.133、`versionCode` 2→3。

---

## 2026-11-13 · 🔔 v0.2.132 通知修复发版（VNT 切网重连后通知卡「正在启动」）

**节点意义**：v0.2.131 首次发版（含 VNT 2.x 升级）后发现通知 bug——切网自动重连成功后，
通知栏 VNT 通知仍卡在「正在启动」，未及时更新为「已连接」。根因是 `promoteForeground` 全程
`startForeground`，国产 ROM 对重复 `startForeground` 不刷新通知，导致第二次及以后的状态更新失效。

**修复**：`VntVpnService.kt` 拆分通知更新 API——首次 `startForeground`，后续走
`NotificationManager.notify`（用 `foregroundStarted` 标志区分）；`onDestroy` 补
`stopForeground(STOP_FOREGROUND_REMOVE)` + 复位标志。

**发版**：因 v0.2.131 的 APK 已手动上传过一次（检查更新会判「已是最新」而失效），本次
**升版本号到 v0.2.132**（`versionName` 0.2.131→0.2.132，`versionCode` 1→2），保证手机端
「检查更新」能正确识别到新版本。判定逻辑见 `server/app/api/v1/updates.py`（比对 versionName）。

---

## 2026-11-13 · 🕸️ v0.2.131 VNT 组网 1.x → 2.x 升级（vnt-dev v2.0.12）

**节点意义**：1.x 组网服务端（31007）永久下线，服务端开发者把 VNTS 升级到 VNT 2.0
（`quic://039039.xyz:31008` + `tcp://039039.xyz:31008`），Bridge 客户端同步从 1.x（VntApp v1.2.9）
反向升级到 2.x（vnt-dev v2.0.12）。本次是**「反向恢复」而非「从零新写」**——v0.2.30/31 时代本就是
2.x 实现（v0.2.32 才因「存量客户端全 1.x 必须互通」回退 1.x），2.x 代码完好保存在 git 历史 `0f7f5098`
（tag v0.2.31），本次把它反向切回并叠加 v0.2.38 断线自动重连。

**核心改动**：
- **核心库层**：删 `top/wherewego/vnt/jni/*`（1.x 14 类）、恢复 `com/vnt/*`（2.x 11 类）、换
  v2.0.12 三套 so（arm64/armeabi-v7a/x86_64，sha256+ELF+符号三重校验 PASS，23 个 `Java_com_vnt_*`
  符号与 v2.0.11 完全一致）、proguard keep 改 `com.vnt.**`、abiFilters 2→3 套。
- **业务层**：`VntMeshState`/`VntMeshPrefs`/`VntConfigBuilder`/`VntMeshController`/`VntVpnService`
  重写为 2.x 模型（`networkCode`/`password`/`compress`/`fec`/`rtx`/`noPunch`），保留 v0.2.38 的
  `RECONNECTING` + 断线监督重连循环；默认配置指向新服务端（31008 双地址 + `wzsvnttoken`/`qwe951753`），
  Prefs 做反向迁移（旧 `token`→`networkCode`、旧 31007→新地址）。
- **命令/UI/admin**：`vnt_start` 参数改 `network_code`（兼容 token）+ `password` + `protocol`（废弃），
  `command_catalog.py`、`VntResultDetailDialog.vue` 同步；组网页补 RECONNECTING 状态卡。
- **断线重连错误分类重映射**（唯一新写点）：1.x `CallBack.error` 通道 → 2.x `nextEvent()` 事件循环；
  致命 = init 失败 / createNetwork null / getNetwork 抛异常 / establish null（VPN 被抢），
  可重试 = nextEvent 异常 / instance_stopped（断线）。

**文档同步**：`system.md`（命令语义 1.x→2.x）、`vnt-mesh-integration.md`（新增 §十四 2.x 权威记录）、
`INDEX.md`（台账/调研索引更新）、本文档；台账 `vnt-integration-change-ledger.md` §八（改前基线
`c7ff577`/指纹/回滚配方/验收清单）与 §八.8（虚拟 IP 归属 + 29873 端口澄清）。

**本地验证**：`:app:compileDebugKotlin` BUILD SUCCESSFUL、`command_catalog.py` py_compile PASS、
admin `vue-tsc -b` PASS。**真机回归待做**（v2 核心收益 = 断线自动重连 + 服务端 29873 可见设备）。

**⭐ 发版基线**：v0.2.131 已发版（VNT 2.x 升级），通知 bug 修复走 v0.2.132（见上一条）。

**节点意义**：极空「阶段性完成」之后进入收尾打磨期，三条脉络并行——①语音播报音量提升从「引用计数」暴露三处深层 bug（stop 不触发 onCompletion 泄漏、connectHold 与计数语义不对称、半死链重建提前释放窗口），逐一根治到「纯抑制标记 + 补偿 + 守卫」的最终形态；②管理后台从「独立 Web 服务」进化为「客户端底部导航第 4 Tab 嵌入式集成」（WebView 加载可配置 URL），并补齐移动端/横屏适配与「播报音量提升」镜像同步缺口；③体验增强——定位结果一键拉起高德/百度/腾讯地图导航、管理页横屏开关。另有日志治理暗线：删掉「不播」刷屏日志、调大日志窗口 2000→20000。后续两条脉络把本里程碑延长到 v0.2.130：④全项目日志治理（脉络6，砍过程性重复、保状态骨架）；⑤**从测试环境切换到生产环境并完成全链路验收**（脉络8）——项目首次以公网 `https://appclient.039039.xyz:15443` 为默认运行环境，测试值从此只留在注释与界面提示里，切环境必须手动改三处。

**⭐ 恢复锚点（本次收尾基线）**：
- tag **`v0.2.127`**（→ 代码提交 `696b225` + 版本号 `bdc4176` + update.json `b977c39`）＝ 音量根治 + 管理后台集成 + 移动端/横屏适配 + 导航拉起全部最新代码。
- 恢复命令：`git checkout v0.2.127` 即回到本次收尾基线。
- 分发：APK `bridge-v0.2.127.apk`（sha256 `8ba89a12…`），versionCode 327，手机「检查更新」升级。

### 脉络1 · 播报音量引用计数三连根治（v0.2.121→122→123→124→125b→126）

- **v0.2.121 · 日志刷屏降噪**：删 `JikongController` `maybeAnnounce`「不播」分支的 INFO 日志（每 0x02 帧约 400ms 一条，10 分钟 1500 条把建链关键日志挤出 2000 条窗口）。全客户端 474 处 Timber 审计确认这是唯一循环内高频刷屏点。
- **v0.2.122 · connectHold 音量保持窗口 + 日志窗口调大**：beep（0.12~0.34s）与首帧播报（0.85s~几十秒）之间有 gap，v0.2.120 的引用计数只管「声音重叠」管不了「时间 gap」→ 新增 `beginConnectHold`/`releaseConnectHold`（连接成功起窗口、首帧 3s/无数据 8s 兜底释放）。同版服务端 `max_entries_per_device` 2000→20000。
- **v0.2.123 · Bug A 半死链重建提前释放窗口**：半死链主动重建的 `disconnect()` 触发 `onConnectionChanged(false)` → 断开回调 `releaseConnectHold` 把窗口提前释放，重建中间音量从 30 掉回 11 → 断开回调加 `!dataRecyclePending` 守卫。
- **v0.2.123 · Bug B 引用计数泄漏（主因）**：`JikongSpeaker.playMp3` 复用单实例 `player`，`stop()` 不触发 `onCompletion` → 上一段未播完的 `end()` 泄漏 → `boostCount` 永久 >0 → 音量卡满回不去。修复：stop 上一段前补一次 `end()`。
- **v0.2.124 · 重叠播报误判排除自身**：`isOtherAppPlaying` 把自己 app 上一段未播完的 mp3 误判为「其他程序」→ 第二段不提升。方案 A：`JikongSpeaker.isSelfPlaying()` + shouldBoostProvider 里 `isOtherAppPlaying && !isSelfPlaying()`。
- **v0.2.125b · connectHold 与计数语义不对称（根治）**：`beginConnectHold` 接管分支不 +1、`releaseConnectHold` 的 else 却 `boostCount--`，两边矛盾 → 半死链 connected 反复翻转两次 beginConnectHold + 两次 beep + 播报穿插时错减计数卡满。修复：**connectHold 改纯抑制标记不占 boostCount**（begin 幂等只 forceMax/记 original/置 flag；release 去掉 else 减计数、仅 boostCount<=0 才补恢复；begin 在 hold 激活时不覆盖 original）。

### 脉络2 · 管理后台嵌入式集成（v0.2.124b→125→126→127）

- **v0.2.124b · 补「播报音量提升」镜像/同步缺口**：客户端 v0.2.115 新增的 `volume_boost_enabled`/`volume_boost_force` 两字段，admin 后台既没展示也不能远程改 → `CommandModule.kt` 命令执行器补处理 + `admin` 前端加两开关镜像。
- **v0.2.125 · 客户端嵌入管理后台（方案4 形态A）**：调研定「admin 由 nginx/开发机托管（VITE_API_BASE 空=相对路径同源）+ 客户端 WebView 加载可配置 URL」。新增 `AdminPrefs` + `AdminWebPage`（domStorageEnabled 保登录态 + 返回键），底部导航加第 4 Tab「管理」（index 3）。权威文档 `docs/admin/client-embed-admin.md`。
- **v0.2.126 · 返回键对齐销售页 + admin 移动端适配加强**：`AdminWebPage` 改「再按一次返回主页」；删 `layout/index.vue` onMounted 覆盖 initCollapse 的 localStorage 逻辑（这是之前适配没生效的根因）。
- **v0.2.127 · 移动端/横屏适配全面修复 + 导航拉起**：用 Chrome headless + CDP 模拟 390px 逐页截图实测，定位「适配没生效」三处根因——登录页 `.login-card` 写死 400px 溢出、各页卡片头类名不统一（`.card-header`/`.toolbar`/`.top-bar` 等私有类横排 flex 挤成竖排）、表格横滚姿势错（`min-width` 撑破卡片而非 `.el-card__body` 容器滚动）。修复：global.css `@media(max-width:768px)` 全局 `!important` 覆盖 + 横屏断点 `@media(orientation:landscape) and (max-height:500px)`（手机壳 scale 0.5 + 负 margin 补偿）。

### 脉络3 · 定位导航拉起 + 管理页横屏开关（v0.2.127）

- **v0.2.127 · 定位结果一键导航**：`LocationResultCard`（单点定位）+ `LocationDialog`（位置历史）加「导航」下拉（高德/百度/腾讯/系统地图）；客户端 WebView `shouldOverrideUrlLoading` 拦截 `androidamap/baidumap/qqmap/geo` scheme → `Intent.ACTION_VIEW` 拉起地图 App（未装 Toast 提示）。坐标用 GCJ-02（高德/腾讯直吃、百度 App 内部自动纠偏）。
- **v0.2.127 · 管理页横屏开关**：工具条加「横屏/退出横屏」按钮，`AdminPrefs` 持久化，锁定 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`/恢复 `UNSPECIFIED`，离开管理页自动恢复不污染其它 Tab。

### 脉络4 · connectHold 释放任务被数据帧无限取消重排（v0.2.128）

- **v0.2.128 · 首帧调度音量窗口释放（根治）**：v0.2.122 起的「首帧数据到达时重排 3s 释放任务」写在 `FRAME_DATA`（0x02）分支里、每收一帧（约 400ms）都 `scheduleConnectHoldRelease` 一次，而该函数每次先 `cancel` 旧任务再重排 → 数据流持续时 3s 任务被下一帧无限取消、永远不到期，`releaseConnectHold` 永不执行，音量从原值拉到 30 后卡满不回（用户 11-10 14:29 靠近自动连接实证：两次成功蜂鸣 + 播报后音量卡 30，直至手动按音量键才变）。修复：以 `hasDataFrame` 的 false→true 跳变识别首帧，只在首帧调度一次 `HOLD_AFTER_DATA_MS` 释放。

**⭐ v0.2.128 恢复锚点**：tag `v0.2.128`（代码提交 `2b1afce` + 版本号 `2b1afce` + update.json `f0331d6`）＝ 首帧调度音量释放修复。APK `bridge-v0.2.128.apk`（sha256 `e726edef…`），versionCode 328，手机「检查更新」升级。

### 脉络5 · 「假恢复」：恢复方向缺三段兜底（v0.2.129，根治）

- **v0.2.129 · 恢复方向补三段兜底（真正的末环）**：v0.2.128 实测（用户 11-10 16:10）发现修复仍不够——日志打出「后台静默播报音量恢复：30 → 5」但用户实测音量仍卡 30（「假恢复」）。根因：`restoreOriginal` 恢复原音量时**裸调一次 `setStreamVolume` 即完**，而同一台一加 9Plus 的提升方向日志铁证（16:10:18.725/734）：裸调 + FLAG_SHOW_UI 均被 ColorOS 静默忽略、只有 `adjustStreamVolume` 逐步调整生效——同一设备恢复方向裸调同样被忽略。**v0.2.118 给提升方向加三段兜底时，漏掉了恢复方向这个对称位置**；恢复日志只打印目标值无回读校验，导致 v0.2.122~128 四轮修复均被「日志已恢复」假象误导。修复：`restoreOriginal` 补对称三段兜底（裸调 → FLAG_SHOW_UI → adjust 逐步逼近，方向自适应 LOWER/RAISE），日志改打「恢复前 → 目标 → 回读」终值；`before == target` 时跳过。

### 脉络6 · 全项目日志治理（v0.2.130）

用户 16:51 实测后提问「42 分钟 299 条日志是不是需要精简」，数据画像：7 条/分钟总量不高，但 **VNT 组网 95 条（32%）+ 微信 WS 61 条（20%）全是同一网络抖动根因的反复重写**，E/W 级大半是重连失败。用户拍板按 4 条执行（权威台账 `docs/dev/log-governance-ledger.md`）：

1. **重连风暴降频**：新增通用 `LogThrottle`（core-common）。相同归一化签名连续重复 → 静默计数**不产生日志行**；签名变化 → 先打上一段汇总再详记新状态；恢复成功 → 打收尾汇总并清「失败类」键；兜底心跳（8 轮/60s）防长时间零日志被误判成服务已死。接入 VNT / 微信 WS 两个组件。
2. **「默认网络可用」删除**：42 分钟 18 条，只说明置了个布尔标志，恢复结果由「VNT 已连接」体现；微信侧同款「网络可用，检查连接」一并删除。
3. **BLE hex dump 改开关**：`JikongPrefs.KEY_BLE_HEX_DUMP` 默认关，`notifyLogBudget` 默认 0；设置页新增「诊断 → BLE 原始报文日志」开关，排障时显式打开（每次连接记前 3 条）。
4. **智能控制启动汇总**：2.5s 启动窗口内 REST 列表 ×2 + WS 列表 + 逐台 status ×N 静默累计，窗口结束打一条汇总；窗口外运行期状态变更仍逐条记录。

**★ 关键前提（决定实现形态）**：`DiagLogTree.isLoggable()` 恒 true，**D 级日志仍进环形缓冲+落盘+上传**，只是不刷 Logcat——「降为 D 级」不减少服务端日志量，②③ 必须做成真正不产生日志行的开关/删除。

**★ 为什么不是「只记错误」**：v0.2.129 假恢复问题靠 I 级「回读=8」破案，`setStreamVolume` 静默忽略不抛异常——只记 E/W 会让「达不到目标但不报错」的问题永远无解。本次只砍过程性重复，**状态变更骨架（VNT 已连接 / WS 已连接 / 音量回读）一条不删**。

预期：42 分钟 299 → 约 120 条（-60%），服务端 20000 条窗口从存约 2 天延长到约 4 天。编译通过 + 状态机等价验证通过，真机日志量待装机复核。

### 脉络7 · 生产部署默认值收敛 + 服务地址带协议（v0.2.130）

用户把 `admin/dist/` 上传服务器、弃用本机 `npm run dev` 改 nginx 托管后，拍板三处默认值统一到生产地址，并要求每处标明测试环境取值（权威表 `docs/admin/environment-matrix.md`，台账 `docs/dev/deploy-defaults-ledger.md`）：

| 配置项 | 生产 | 测试（本机 `npm run dev`） |
|---|---|---|
| 二维码 `updates.public_base_url` | `https://appclient.039039.xyz:15443` | `http://039039.xyz:15160` / `http://192.168.31.226:15160` |
| admin URL `AdminPrefs.DEFAULT_ADMIN_URL` | `https://appclient.039039.xyz:15443` | `http://192.168.31.226:5173` |
| 设备端服务地址 `WsConfig.BASE_URL_DEFAULT` | `https://appclient.039039.xyz:15443` | `http://039039.xyz:15160` |

- **服务地址从「裸 host:port 双框」改为「完整 URL 单框」**（用户拍板）：`ServerAddress` 改存 `scheme://host[:port]` 单值，`wsUrl()` 按 https→wss / http→ws 推导，`restBaseUrl()` 直接作 Retrofit baseUrl；`validate()` 强制带协议、禁止路径/参数/片段/用户信息。设置页弹窗与首次配置引导页双输入框合并为一个，预填生产默认值。
- **老数据零风险迁移**：`DeviceStore` 新增 `server_base_url` key，读不到时把老 `server_host`+`server_port` 补 `http://` 拼回，`_isFirstRun = saved == null` 不误判 → 升级后不弹首次引导页；过渡态 `appclient.039039.xyz:15080` 一次性收敛到 `https://…:15443`；老 key 保留不清除（可回滚）。
- **顺带修正**：`testServerConnection()` 探测失败时恢复原 `ServerAddress`，避免失败地址污染运行时。

**★ 实测修订（推翻早期判断）**：证书实测为 Let's Encrypt 签发的 `*.039039.xyz` 受信任证书（非自签）；15080 的 server 级 301 实测对**所有路径**（含 `/api/`、`/ws`、POST）生效，但用户 18:07 实证设备端填 `:15080` 时 tts 播报命令回执 `success` —— OkHttp 跟随 301 到 `wss://…:15443/ws` 且 TLS 握手成功，链路本就可用。改带协议直连 15443 **是收敛而非救火**：去掉每次重连多一跳、不再依赖客户端重定向行为（OkHttp 对 301/302 会把非 GET 改为 GET，POST 类上报可能静默失败）。

**⭐ 分发锚点（v0.2.130）**：
- tag `v0.2.130` → CI run `42806943481`（Build Internal Test APK，success），Release 资产 `app-debug.apk` 由 Actions 自动上传。
- 分发：唯一留存 `server/data/updates/bridge-v0.2.130.apk`（sha256 `5e50d4d7…`，46,195,621 字节）；`update.json` = v0.2.130 / versionCode 330，手机「检查更新」即可升级。
- 同期把 `docs/admin/environment-matrix.md` 改成白话版（Mermaid 链路图 + 图标 + 改前改后 + 生产/测试步骤 + **纯文字界面路径速查，不使用截图**）；docs 不进 APK，故 tag 后补的纯文档措辞提交不影响产物。

**★ 关键经验沉淀**：**「多一跳能用」不等于「设计正确」**——依赖重定向会把 GET/POST 语义、证书信任、WebSocket 升级行为全交给客户端实现细节；地址配置直接带协议、由客户端自己决定 ws/wss 才可预测。且**实证优先于推演**：本轮三次判断修正（自签证书、301 必然断链、POST 必挂）均被 curl 实测与用户服务端日志推翻，涉及网络部署的结论必须先测再下。


### 脉络8 · 从测试环境切换到生产环境并完成全链路验收（v0.2.130 部署落地，无新增 APK）

**节点意义**：此前所有验证都在「本机 `npm run dev` + 局域网 15160 / 5173」的测试环境完成；本脉络把三处默认值、nginx 托管、APK 分发、进程托管逐项落到公网生产 `https://appclient.039039.xyz:15443`，并用「只读外部体检 + 服务端回执日志 + 真机界面」三层证据确认切换成功。**从这一版起，生产是默认环境，测试值只保留在注释与界面提示里**，切环境必须手动改三处。

- **v0.2.130 · 默认值与实际部署分开做**：仓库三处默认值统一为直连 15443（脉络7）；但**默认值改了不等于服务器生效**——用户另行在服务器上手动更新 `config.yaml`（`public_base_url`）、nginx 站点 conf、重新 build 并上传 `admin/dist`，重启后端 + reload nginx。仓库副本与服务器运行副本是两份文件，必须分别改。
- **v0.2.130 · nginx 反代补齐**：`docs/admin/bridge-admin.conf` 模板补 `/api/`、`/ws`、`/d`、`/download`、`/static/`、`/health`、WebSocket `Upgrade` 头、`X-Forwarded-Host $http_host`（含端口，写成 `$host` 会让二维码丢 `:15443`）、SPA `try_files`、index.html 禁缓存 + assets 长缓存、200m 上传上限。与 `wxhelper.conf` 同 `server_name` + 端口时须二选一，不能整份丢进 `conf.d/`。
- **v0.2.130 · 分发**：CI run `42806943481` success；唯一留存 `server/data/updates/bridge-v0.2.130.apk`（sha256 `5e50d4d7…`，46,195,621 字节），`update.json` = 0.2.130 / versionCode 330。按「严格打包下载铁律」清掉 `releases/` 副本、Gradle 产物与 v0.2.129 旧包。
- **v0.2.130 · 进程托管**：参照桌面 `autoxServer.conf` 新增 `docs/server/bridge-supervisor.conf`；去掉 `sudo` 与无效的 `username`、`startsecs` 55→5，补 `stopasgroup`/`killasgroup`（`uv run` 派生子进程，防「stop 成功但 15160 仍被占」）、`stopwaitsecs=30`、日志切割。用户已部署：`supervisorctl status` 显示 `appclient:appclient-server RUNNING`；`appclient-tts-prewarm` 是一次性 TTS 预热任务（106 段），`STOPPED / Not started` 是设计预期、非故障。

**★ 验收证据（三层，2026-11-10 19:42~19:57）**：

1. **只读外部体检**（未登录服务器）：`/health` → `{"status":"ok","active_connections":1,"registered_devices":2}`；`/api/download/info` → `apk_url = https://…:15443/d`；首页 `200` 且 `Cache-Control: no-cache, no-store, must-revalidate`；深层路由 `/some/deep/route` → `200`（SPA fallback）。四项全过，切换 supervisor 后复验仍 ok。
2. **服务端回执日志**（19:44:51~52）：`POST /api/commands` 登记 `speak` → 1.18 秒后设备回执 `success（已播报 3 字）` → 事件总线广播 `command_result` 给 5 个管理连接。⚠️ `/api/admin/ws` 是管理侧事件总线，设备端主通道是另一条 `/ws`（`app/api/ws.py`），别把前者的 `connection open` 当成设备在线证据。
3. **真机界面**：升级后服务地址自动变 `https://…:15443`（15080 特例收敛命中）、**不弹首次配置引导页**（老 key 保留使 `saved != null`）。

**★ 边界（仍未取到的证据，不影响可用性）**：设备端主 WS 走 `wss://…:15443` 的**握手行 / nginx 101 记录**尚未抓取（需设备重连时看 nginx access log）；日志治理后的**真机日志量**未复核；TTS 预热任务未跑（可选）；服务器上 `config.yaml` 与 nginx conf 的**文件本体**未逐行核对，只验了外部行为。生产长期稳定性（蜂窝切换、重启后自拉起）仍需观察。

**⭐ 生产落地锚点**：tag `v0.2.130`（分发锚点见脉络 7）、`update.json` 仍指向 0.2.130；本轮收尾后本地与远端 **Git 树已校验一致**（API 通道重建 commit 的 hash 与本地不同属正常，判同步要比对 tree/blob sha，不能只比对工作区文件）。回滚配方见 `docs/dev/deploy-defaults-ledger.md` §4/§7。

### 关键经验沉淀


- **Android 音量引用计数要警惕「stop 不回调 + 语义不对称」两处泄漏**：`MediaPlayer.stop()` 不触发 `onCompletion`，复用单实例时上一段未播完的 `end()` 会永久泄漏计数；「接管分支不 +1 但释放分支减 1」这类不对称是卡满/卡低的高发源。根治：把「窗口/抑制标记」与「引用计数」彻底解耦，标记只置位不占计数。
- **管理后台适配「没生效」要逐页实测、不能只写通用规则**：各页用不同私有类名（`.card-header`/`.toolbar`/`.top-bar`），`@media` 里只写通用类覆盖不到；且登录页这类「入口页」最容易被漏。用 Chrome headless + CDP 模拟真实视口逐页截图，是验证响应式适配最可靠的手段（无需装 puppeteer/playwright）。
- **表格横向滚动的滚动容器是 `.el-card__body` 而非 table 自身**：给 table 加 `min-width` 会让它撑破卡片造成页面级溢出，正确做法是让卡片 body `overflow-x:auto`、table 保持 min-width 在容器内滚。
- **transform:scale 不改变布局占位**：缩固定尺寸元素（如手机壳 390×844）需负 margin 补偿多余高度，且缩放后视觉溢出仍需外层容器 overflow 滚动兜底。
- **WebView 拉起外部 App 必须在 `shouldOverrideUrlLoading` 拦截非 http scheme 并 `startActivity`**：WebView 无法处理 `androidamap://` 等 scheme 会静默失败，只有显式拦截 + ACTION_VIEW 才能真正调起地图 App。
- **升级判断只看 versionName 不看 versionCode**：服务端 `_scan_latest` 从文件名/update.json 解析版本、`available = current < latest_version`（段比较），客户端也只比对 versionName；versionCode 是遗留字段不参与判断。
- **「改默认值」不等于「切环境」**：仓库里的 `config.yaml` 与服务器上正在跑的那份是两份文件；二维码 / admin URL / 服务地址三处互不联动，且**已保存值不会被新默认值覆盖**。切生产要逐处改 + 重启后端 + reload nginx + 真机确认，切回测试同理，没有一键开关。
- **切换进程托管前先停旧进程、启动器要按进程组杀**：supervisor 接管已在运行的服务时，不清掉手工 / nohup 进程必然端口冲突；`uv run` 这类会派生子进程的启动器必须 `stopasgroup`/`killasgroup`，否则出现「显示已停、端口仍被占」的假停止。
- **通过 API 通道推文件会绕过 Git 行尾归一化**：本机 `core.autocrlf=true`、无 `.gitattributes` 时，API 上传的是工作区 CRLF 字节，本地 Git 树是 LF 版 —— 文本相同但 blob sha 不同、两棵树不相等。做「本地=远程」校验必须比对 Git tree / blob sha，只比对工作区文件会漏掉这类差异。

---

## 2026-11-08 · 🏁 极空（JK BMS）功能阶段性完成里程碑（v0.2.110→v0.2.120）

**节点意义**：极空保护板功能从「可用」收敛到「阶段性完成」——用户 2026-11-08 拍板「功能已阶段性胜利，后续只做细小优化」。四条脉络：①握手唤醒从「多轮 12s 超时重建近 1 分钟」收敛到「首连 + 1 次直连重建 ≈2~3s 稳定成功」（比官方「一次交互」仍差一步重建，但已稳定、判定完成）；②播报音量从「锁屏/后台拉不上去」根治到「三段兜底 + 引用计数，后台锁屏也能拉满」；③数据正确性加 CRC 校验，杜绝半死链苏醒首帧错位导致的电量误报；④体验增强（连接成功提示音 5 选 1 + 试听、首连短戳 0.1~1.0s 可配置）。

**⭐ 恢复锚点（阶段性完成基线）**：
- tag **`v0.2.120`**（→ 代码提交 `0feadc9`）＝ 极空全部功能最新代码（连接/播报/音量兜底/CRC/连接提示音/短戳/统计/靠近自动连接）；收尾 `cd3a380`（台账 + update.json）。
- 恢复命令：`git checkout v0.2.120` 即回到「阶段性完成」基线。
- 分发：APK `bridge-v0.2.120.apk`（sha256 `abb750e2…`），versionCode 320，手机「检查更新」升级。

### 脉络1 · 握手唤醒收敛（v0.2.110→111→114→117）

- **v0.2.110 · 实验① requestConnectionPriority(HIGH)**：连接后 HIGH 优先级（11.25~15ms 连接间隔）→ 直连重建从 3~4 轮降为 1 轮，14s 出数据。**半命中**：直连重建成功率大增，但 autoConnect 首建链仍是半死链（BMS 休眠只回 AT 不出数据）。
- **v0.2.111 · 实验②a 重建阈值 12s→20s**：放宽阈值让首建链直接等到 BMS 苏醒 → **未命中且更差**（97s / 5 次连接）。关键发现：BMS 苏醒延迟有随机性（14s~>23s），「固定等待 + 重建」本质是赌苏醒时机。
- **v0.2.114 · 实验④ 反射 requestLeConnectionUpdate 强制 7.5ms**：反射 @hide 方法被 hidden API 限制阻断（`NoSuchMethodException`），真 7.5ms 未生效；但 12s 阈值回退后稳定 ~14s / 1 次重建。**结论：不再追 7.5ms（性价比低），12s 阈值固化**。
- **v0.2.117 · 阶梯式唤醒超时（收敛关键）**：超时从固定 12s 改阶梯——前两次 1s 短戳快速戳醒，第三次起可配置长等待（默认 12s）；加握手日志（用户设置值 + 实际连接时长）供反推最优参数。
- **★ 最终收敛（真机 v0.2.118/120 验证）**：每次靠近 =「autoConnect 首连（半死链）+ 1 次直连重建」即成功，**约 2~3s、5/5 复现**；阶梯里「第 2 次短戳 + 长等待」实际从不触发。**结论：不是「前两次+第三次」，而是「首连 + 1 次直连重建」就够**。官方「1 条链直接成功」仍差一步重建，但已稳定可接受，判定完成。

### 脉络2 · 播报音量根治（v0.2.112→115→116→118→120）

- **v0.2.112 · 锁屏播报音量临时提升**：锁屏/未解锁状态播报前临时拉满媒体音量、播完恢复。
- **v0.2.115 · 所有播报都调 + 智能检测**：删锁屏判断，改为所有播报都调音量（主开关默认开=无其他程序播放才调；强制开关=无条件拉满）。
- **v0.2.116 · 锁屏/后台音量不生效修复**：setStreamVolume 在音频流未活跃时被系统静默忽略 → `MediaPlayer.start()`/TTS `onStart()` 后 reapply 重申。
- **v0.2.118 · 三段兜底根治**：与命令下发 `VolumeController` 同款 `setStreamVolume` → `FLAG_SHOW_UI` → `adjustStreamVolume` 三步逼近，每步回读验证。真机实证「三段兜底后回读=30」彻底修复后台/锁屏音量。**根因：裸调 setStreamVolume(max,0) 在后台被 ROM 静默忽略，后两段兜底才能生效**。
- **v0.2.120 · 引用计数**：`SpeakVolumeBoost` 从布尔幂等改 `boostCount` 引用计数，防连接提示音 beep 与电量播报背靠背重叠时 beep 的 end 提前把还在播的播报音量拉低。

### 脉络3 · 数据正确性（v0.2.118）

- **v0.2.118 · 0x02 帧 CRC 校验**：`extractFrame` 切帧后校验 CRC（`d[299]` = 前 299 字节累加和低 8 位，真机 30+ 帧逐字节验证 100% 匹配），坏帧丢弃。根治「半死链苏醒首帧字节错位 → SOC 误报 10%」。纯防御只增不减，正常帧走原路照常解析，不影响已验证功能。

### 脉络4 · 体验增强（v0.2.113→120）

- **v0.2.113 · 锁屏/息屏回执文案去歧义 + 管理后台「查看详情」弹窗**：get_lock_state/get_screen_state 回执与「屏幕点亮」语义对齐，后台加详情弹窗。
- **v0.2.120 · 连接成功提示音 + 首连短戳可配置**：5 个提示音（短嘀/双嘀/低嘟/清脆叮/叮咚）默认双嘀、5 选 1 可试听；连接成功 beep 一声（复用三段兜底），配合首帧「播报电量」听出「连接成功→首帧数据」耗时，不用看日志。首连短戳时长 0.1~1.0s 可配置（默认 1.0）。

### 关键经验沉淀

- **半死链唤醒 =「断开 + 立即直连重建」1 次就够，无需多轮短戳**：BMS 休眠后 autoConnect 首建链必然收不到 0x02，主动断开换直连（connectGatt(autoConnect=false)）这一下就戳醒它立即吐数据；阶梯超时的「第 2 次短戳 + 长等待」实为冗余（从没触发），保留作兜底即可。
- **Android 后台/锁屏调媒体音量必须走三段兜底**：裸调 setStreamVolume(stream, max, 0) 会被 ROM 静默忽略（日志回读仍=原值），FLAG_SHOW_UI 重试 + adjustStreamVolume 逐步逼近才能真正生效；命令下发 VolumeController 早有此兜底，播报此前缺。
- **半死链苏醒首帧会字节错位，靠 CRC 兜底而不是信任首帧**：苏醒瞬间的首帧 0x02 可能错位导致 SOC 误报（54/58→10 是字节级错乱非比例误差），帧尾 CRC（累加和低 8 位）校验 + 坏帧丢弃是唯一稳妥防误报手段。
- **强制 7.5ms 连接间隔走不通（hidden API 阻断），性价比低**：requestLeConnectionUpdate 是 @hide，Android 9+ 反射被 blacklist 拦截；公开 requestConnectionPriority(HIGH) 只能到 11.25~15ms，但已足够——收敛主要靠「直连重建」而非连接间隔。

---

## 2026-11-08 · 📡 v0.2.107→v0.2.109 极空「靠近自动连接」里程碑（免进页后台自动连 + 省电挂起 + 半死链自愈）

**节点意义**：把极空从「必须手动进极空页才连」升级为「人带着手机靠近默认保护板就自动连、走远就断、回来又连」，全程无需打开极空页。三条脉络——①需求从语音转文字逐条拍板到最终版 V2（设置开关控制、默认关、省电第一及时性可放宽、手动断开才抑制）；②落地选型 **GATT autoConnect 挂起**（控制器级 3.75% 占空比监听、零 CPU、零流量、<0.5%/天，比 APP 层周期扫描省一个数量级）而非周期扫描，配套 connectedDevice 四件套前台服务承载「被杀后也要」；③真机两连反馈暴露「半死链自愈失效」→「直连重建仍多轮才成功」的握手疑难（**未根治，见下**）。

**⭐ 恢复锚点（功能已完全跑通，用户 2026-11-08 13:49 拍板固化）**：
- **`0f16419`**（v0.2.109 代码修复提交，已在 `origin/main`）＝ v0.2.107+108+109 全部代码改动；
- tag **`v0.2.109`** → `3904f68`；本地 HEAD `d847111`（分发收尾，update.json/台账/调研文档，领先远端待推送）。
- 恢复命令：`git checkout 0f16419` 即回到「功能完全跑通」基线（靠近自动连+播报+后台适配+半死链直连重建全部生效，仅握手多轮才成功这一体验问题存在）。

### 脉络1 · 需求与调研（无 APK，v0.2.107 前）

- **需求最终版 V2（用户逐条拍板）**：设置页新增「靠近自动连接」开关（**默认关**，关=完全现状）；开后对**仅默认设备**靠近自动连（覆盖前台/后台/被杀重启，依赖 keepalive 链路）；连上播报电量+后台收数据不变；**走远自然断开不抑制**（回来照常重连播报）；**只有极空页手动断开才抑制**（重进页/重启 APP 解除）；省电第一、及时性 30s 内可接受、必要时可再放宽。
- **调研定案（`docs/research/jikong-proximity-autoconnect.md`）**：弃 APP 层周期扫描（费电 4~7%/天 + 受系统节流），选 **GATT autoConnect 挂起**——蓝牙控制器 48ms/1280ms 占空比监听（≈3.75%），命中无线层建链、建链成功才唤醒 APP，Android 从未限制；PendingIntent 扫描作二期「进程被杀保险丝」。后台连上也播报（开放问题用户拍板「①后台也播」）。

### 脉络2 · 核心落地（v0.2.107）

- **v0.2.107 · autoConnect 挂起 + 前台服务承载**：新 `JikongProximityService`（connectedDevice 四件套 + START_STICKY + 蓝牙重启重挂）；`JikongBleClient` +`attachAutoConnect`/`detachAutoConnect`（detach 必须 close 防系统复活）；`JikongController` 4 触点分流（建链成功初始化/断开重挂/手动断开抑制/重进页解除抑制）+ 播报 gate 放开（后台也播，受静音拦截）。**实现修正**：手动直连的 GATT 断开后不会自动重试，触点②改为断开时 evaluateInPlace 重挂；补 `attachContext()` 兜 autoConnect 建链早于手动连接的上下文缺失。
- **8 文件改动**（7 改 1 新），`compileDebugKotlin` BUILD SUCCESSFUL（3m19s）；APK 46,054,402 字节，versionCode 307，sha256 `47aeda75…`。

### 脉络3 · 后台适配（v0.2.108）

- **v0.2.108 · 档一+档二**：客户端已上报 `proximity_auto_connect`/`proximity_suppressed` 两字段（服务端 JikongStore 原样整存透传，无白名单过滤）；档一=后台只读状态卡；档二=可编辑镜像开关 `jikong_set_proximity`（服务端 `jikong.py` action + `command_catalog` 登记 + 客户端 `Command.kt`/`CommandModule` + `JikongController.setProximityAutoConnect` 单入口）。**关键设计**：后台镜像开关与手机设置页**共用 setProximityAutoConnect 单入口**，保证两端语义永不漂移；开关切换不解除抑制（抑制仍只由极空页断开置位、重进页/重启解除）。⚠ 服务端需重启、后台 dist 需重新部署。

### 脉络4 · 半死链自愈修复 + 握手疑难未解（v0.2.109，仍未根治）

- **v0.2.109 · 半死链自愈失效修复**：真机日志（12:18~12:23）实证 autoConnect 建链后 BMS 只回 `AT\r\n`/0x01 不进 0x02（半死链），12s 自愈走 evaluateInPlace 重挂起**唤醒不了休眠的 BMS 模块**→ 反复死循环。修复：触点②断开分流 `dataRecyclePending=true`（半死链自愈）改走新增 `startProximityReconnect()`（立即直连 connectGatt(autoConnect=false) 复刻手动连接已实证的唤醒路径）。APK 46,054,402 字节，versionCode 309。
- **⚠ 真机反馈（2026-11-08 13:49）——握手仍未根治**：v0.2.109 靠近能播报，但耗时近 1 分钟＝3~4 轮 12s 超时直连重建后才收到数据；期间保护板发出 3~4 次「滴滴滴」蜂鸣（每次=一轮唤醒）。而**官方 APP 一次交互即成功**。这与 v0.2.84「官方也时通时不通」的旧结论矛盾，说明官方链路存在我们尚未复刻的**一次性唤醒/握手帧**——**待剖析，握手链路暂存**（详见 `docs/research/jikong-proximity-autoconnect.md` 握手剖析章节与参考资料 `references/极空保护板资料/`）。

### 关键经验沉淀

- **autoConnect 挂起是省电与可达性的最优解**：控制器级 3.75% 占空比监听、零 CPU 零流量、<0.5%/天，比 APP 层周期扫描（4~7%/天）省一个数量级；「走远断/回来连」由系统天然自愈，APP 层状态机几乎零新增。
- **半死链唤醒必须「断开后立即直连重建」，重挂 autoConnect 无用**：BMS 休眠后广播在、连接能建、数据不出（半死链）；唤醒它的唯一已实证路径是手动直连的 connectGatt(autoConnect=false) 时序，autoConnect 重挂起唤不醒休眠模块。
- **「官方一次交互成功 vs 我们多轮」是握手未对齐的铁证**：蜂鸣次数即唤醒轮数，官方 1 次、我们 3~4 次，说明官方存在尚未复刻的一次性唤醒/握手帧——协议争议的唯一裁判是设备字节流（拉 device_logs hex 重建逐帧对比官方与我们的时序）。

---

## 2026-11-07~08 · 🔊📱 v0.2.88→v0.2.106 语音播报体系从零到连读 + 演示模式数值自洽 + 后台↔手机双向同步全面打通

**节点意义**：三条脉络——①语音播报从「无」到「edge-tts 在线人声 + 分段缓存本地拼接连读」的十一版演进（缓存键版本化是贯穿始终的暗线）；②演示模式作为联调工具被补齐到「数值全部自洽」（注入值与积分协程/GPS/退出清理的三路打架）；③管理后台极空页从「只读镜像」进化为「与手机双向实时同步的遥控器」（命令族 jikong_* 六连发）。另有仓库治理暗线：git 直连抖动常态化，API 备用通道三次造成本地/远程 SHA 分叉又三次对齐。

### 脉络1 · 语音播报体系（v0.2.88→98）

- **v0.2.88 · 播报/昵称/默认设备三功能**：连接后自动播报电量（首帧判一次）+ 低电预警；设备昵称与默认设备记忆（点扫描先直连默认设备最长 10s 再回退扫描——「扫描慢」由此而来，是设计非 bug）。
- **v0.2.89 · 每帧持续判定 + 预警重复提醒**：播报从「连接内只判一次」改为每帧判定（变化即播/超间隔重播/跌破阈值按预警间隔重复提醒）；`prevAnnounceSoc` 在可见性 gate 之前推进（真实前帧语义）。
- **v0.2.90 · 九项大版：edge-tts 在线人声落地**：服务端 `GET /api/tts`（edge-tts + ffmpeg loudnorm -12 LUFS 不削波）+ 客户端 cacheDir 二级缓存 LRU 50MB + 失败回退本地引擎；同版落电耗单位切换/续航估算链（行程平均>生命周期>EMA>参考 20）/平均时速/静音/里程折扣/花费卡。**坑：BridgeApiClient 是逐方法包装类，BridgeApi 加方法必须同步加委托，否则 app 模块 Unresolved**。
- **v0.2.91 · 双击播报 + 演示台账 + 阶段统计**：仪表盘双击播报（显式手势绕过静音）；演示模式内存台账；阶段统计四 chip；蓝牙扫描防僵尸（connect 成功清缓存+10 分钟过期）。
- **v0.2.92 · 提响 + 自定义时间段 + 返回键死循环首修**：loudnorm -12→-8 LUFS + 缓存键升 v2；DateRangePicker（本地零点防 UTC+8 错日）；返回键 bug 首次暴露——极空排第 1 位时 `exitToken→homeTab=0` 永远退不出。**坑：material3 1.3.1 无 DateRangePickerDefaults.colors（javap 实证）**。
- **v0.2.93 · 连接竞态治理（本轮最硬核）**：三根因全中——①陈旧 GATT 回调无守卫（旧连接迟到 DISCONNECTED 掐死新连接）②disconnect 丢 waiter（新请求 mutex 排队 10~50s）③connect 不抢占。修复：全回调 `isStale` 守卫、立即 resume、`cancelPendingConnect` 抢占、数据帧硬保证（0x02 帧本身=链路活着最高证据，强制恢复已连接）。
- **v0.2.94 · 返回键方案 A 统一梯子**：先画状态机/梯子两张示意图核对再动手——back①弹提示→back②显示工具栏→back③跳第一个非极空页→主页双击退 APP，与极空排位彻底解耦。
- **v0.2.95 · 分段 TTS 本地组合（架构关键步）**：服务端 seg=1 段级合成（apad 尾垫）+ 预热 107 段全落盘；客户端 `speakSegs` 段全命中→本地字节拼接→零网络即时播；缺段逐个补拉、失败回退整句。
- **v0.2.96 · 播报无声真因 = 服务端没重启**：分段请求全命中旧代码（旧键格式 md5 反查实证）→ 客户端键升 v3 强制重拉；时速卡 24dp 大空隙真因=`DividerV()` 竖线放行间（改横向 1dp）。**服务端改代码必须重启，从此每轮发布固定检查项**。
- **v0.2.97 · 平均时速恒 0 真因 = 单位错**：`km/s ÷ 秒` 当 km/h 用，少乘 3600（v0.2.90 起一直如此，前两轮都修偏了）。教训：**显示恒 0.0 而非 -- = 计算路径有正数输出，先查单位换算**。同版双向裁首尾静音（v3seg）+ 首页预取。
- **v0.2.98 · 连读化 + 演示模拟数据**：areverse+silenceremove+areverse 双向裁静音≈连读、段序去「百分之」；`injectDemo`/`refreshDemoData` 仪表盘全字段可控+随机联动；演示自动退出（dispose/ON_PAUSE→disconnect）+ **进演示先掐在飞连接**（否则自动连稍后成功会踢出演示）。
- **v0.2.99 · 预取并行化**：换键致 106 段缓存整批失效，串行重拉 10~30s 窗口内播报有延时→每批 6 路 async/awaitAll（**Semaphore.withLock 的 lambda 不支持 suspend**）；演示值被 tickLoop 每秒覆盖（4993km/h+一闪即消）→ 循环头 demoMode continue。

### 脉络2 · 演示模式数值自洽收口（v0.2.100）

- **v0.2.100 · 三处残留一次清完**：①onFix 仍会拿真实 GPS 覆盖注入时速（99 只挡了 tickLoop 没挡 onFix）→ 双路径都加演示守卫；②真机 262.8km/h 真因=退出演示不清注入值（演示里程 1.47km ÷ 真机 20s 移动时间，截图自洽反推实锤）→ `clearDemoInjection()` 挂三处退出路径，只清演示写过字段、GPS 口径对自洽归零；③「公里」前停顿=手机本地缓存滞留旧滤链段（服务端 21:01 已修、手机 19:22 拉的旧段永在）→ 客户端键 v6seg。**铁律：服务端换滤链必须同时升客户端缓存键——客户端缓存命中永不重拉**。

### 脉络3 · 后台↔手机双向同步全面打通（v0.2.101→106）

- **v0.2.101 · 对齐复核打底**：后台极空页与客户端逐项核对；`buildReportStatus` 扩 dash/app 块（后台看不到的数据先让手机报上来）。
- **v0.2.102 · 三条远程命令落地**：`jikong_speak`/`jikong_set_theme`/`jikong_set_speak` 经 /control→CommandModule→`JkUiState.remoteTick++`→LaunchedEffect 即时生效+forceReport 回报；演示台账迁 Controller 上报 demo_stats；压差 3 位小数；自动刷新频率可设。**双向同步的骨架模式就此定型**。
- **v0.2.103 · 八项修复收尾**：演示切内部 Tab 误退出（DisposableEffect 上移根层）；主题/静音改动 forceReport（reportStatus 按 JSON 去重不含 app 块，扩字段必须手动 force）；后台区间里程负数恒 --（升序相减）；进页立即 loadState；同轮修 admin 白屏（**watch 引用未声明的 const 命中 TDZ，vue-tsc 查不出**）。
- **v0.2.104 · 设置镜像全面可编辑**：小喇叭从侧栏卡移到首页连接栏（与手机同位置同交互）；新增 `jikong_set_config`（仪表盘开关/电耗单位/电费/折扣四字段可选下发，执行器同步启停 SpeedDash）；手机端 9 处设置控件改动立即 forceReport；后台 cfg* 镜像带独立 6s 回声窗口。**同款 TDZ 第二次踩：ref 必须声明在 watch 之前（immediate 同步执行）**。
- **v0.2.105 · 远程刷新演示数据 + 播报单位修正**：后台「刷新模拟数据」从占位变可点（`jikong_demo_refresh`→复用 refreshDemoData→forceReport→后台成功后立即 loadState）；播报时速「6公里」→「6公里每小时」（**新词组 md5 独立、旧段零变化 → 无需升 seg 键，prefetchAll 幂等补拉即可**——与 0.2.100 旧段内容坏必须升键的场景区分）。
- **v0.2.106 · 对齐细节**：时速卡行 1 中列去 CenterHorizontally，两行「平均」列与后台一致左对齐（后台 dash-col 默认左对齐，仅此一处不一致）。

### 仓库治理暗线 · git 通道与对齐（贯穿全程，无 APK）

- 直连 github.com:443 持续抖动（fetch/push 随机 Connection reset），API 通道（`api_push.py`）成为常规备用：以远端 main 为 parent、按 PUSH_BASE..HEAD 差异建 blob/tree/commit。**固有副作用：API 建的 commit 与本地内容相同但 SHA 不同，每次使用后留下分叉**。
- 三次分叉三次对齐：v0.2.94/95（rebase+mixed reset）、v0.2.96（reset origin/main 终结）、v0.2.106 后（直连恢复 fetch，树 diff 为空实证后 `reset --hard origin/main`）。**对齐前必做 `git diff origin/main HEAD` 空校验，非空禁 reset**。
- 附带坑：`release.py` 不支持 --help（传参被当 tag 执行）；`server/data/tts_cache/` 运行时缓存曾被 `git add -A` 误收入库，v0.2.106 后 `.gitignore` 排除并 `git rm -r --cached`。

### 关键经验沉淀

- **缓存键版本化是服务端音频链路与客户端缓存的一致性契约**：服务端改合成参数/滤链 → 必须同时升客户端键（v2→v6 五次）；反过来，纯新增词组（md5 独立）不必升键。判定标准=旧段内容是否变化。
- **服务端改代码必须重启**：v0.2.96 播报无声的真因不是任何一端代码，是服务端进程跑了 6 小时旧代码；「手机请求的键格式与新旧代码都不同」这类哈希反查是定位铁证。
- **演示模式注入值有三路天敌**：积分协程 tickLoop、GPS onFix、退出不清理——进入掐在飞连接、运行双路径守卫、退出 clearDemoInjection 三件套缺一不可；数值是否自洽（时长=里程÷均速）是快速验尸工具。
- **后台↔手机同步的标准模式**：命令 params 透传 → 执行器写 Prefs + remoteTick++ → LaunchedEffect 重读即时生效 + forceReport 回报 → 后台镜像带 6s 回声窗口防回声抖动。反向（手机改）靠各控件立即 forceReport。
- **声明顺序 TDZ 三连坑**：script setup 的 watch（immediate 同步执行）引用未声明 ref、Compose LaunchedEffect 前置引用后置声明——编译期或运行期炸且 vue-tsc 查不出，**一切 Effect/watch 只能写在它引用的声明之后**。
- **git 直连抖动的标准处置**：push 失败→api_push.py 兜底；恢复后 fetch+空 diff 校验+reset --hard 对齐；运行时缓存目录（tts_cache 等）一律进 .gitignore，提交显式 add 改动文件。

---

## 2026-11-06 · 🔋⚡ v0.2.76→v0.2.87 极空连接稳定性攻坚 + 官方握手证伪回退 + 时速仪表盘 + 统计页 + 后台手机壳复刻

**节点意义**：五条脉络并行——①连接稳定性从「概率性不出数」到「自动重连+断流自愈」的六版攻坚（真机日志实证驱动）；②「官方握手帧」假设从逆向→实施→真机证伪→二次逆向定论→回退定基线的完整闭环（改前留档纪律首次实战大放异彩）；③时速仪表盘 EV 功能（GPS 1Hz+续航估算）从调研到红蓝对抗落地；④自研「统计」页三端落地（里程台账/能耗曲线/MySQL 留档）；⑤管理后台极空页重写为手机壳 1:1 复刻并补齐数据上报。

### 脉络1 · 数据排障与连接稳定性（v0.2.76→81）

- **v0.2.76 · 0x02 断流自愈 + demo 重置 + 偏移实证纠正**：真机「容量 50/剩余 72、SOC 0%」三因叠加——①0x02 不来而守护判据 `lastUpdateAt` 被 0x01/0x03 刷新致 0x96 永不补发→改只看 0x02 时间戳（>4s 补发、限频 3s）；②退出演示只清部分字段→`JikongStatus()` 整体重置；③内阻实位 **@80+2i**（v0.2.64 按 32S 文档改 96 反而错了）、平均电压实位 **@74**（@90 读出垃圾）→单体重算。**排查方法=拉 MySQL device_logs hex 流重建字节流逐帧实证，比猜偏移快且准**。
- **v0.2.77 · 启动加速 + 自动重连**：拉日志实证三次会话均 GATT status=8（连接监督超时=信号丢失，存活 16/25/97s）→「1 分钟断开」是射频层问题；无 0x02 时 1.2s 重发 0x96（最坏 ~2.4s 出数）；意外断开 3s 重连、180s 窗口成功归零（`autoReconnectEnabled` 状态机，手动断开/离开页面不重连）；首页底部卡 `hasDataFrame` 门控（无数据显示 `--` 非 0.00）。
- **v0.2.78 · 重连原因分档**：status=8 触发 800ms 快档、其它 3s 常规档（`lastDisconnectStatus` 断开时定档）。
- **v0.2.79 · 首连无数据根治（GATT 时序竞争）**：requestMtu 与 discoverServices 背靠背+CCCD 静默失败→MTU 完成后再发现服务（串行+1.5s 兜底）、CCCD 失败重订阅 ≤3 次、写忙短重试 20×100ms；同轮修「均衡灯/底部卡不同步」=**Compose 强跳过对 unstable 参数按引用比较**，收可变对象（JikongStatus）的组件被冻结在旧帧→高频刷新组件全部改基元传参。
- **v0.2.80 · 12s 半死链自愈**：蓝牙闲置 ~10 分钟首连数据通道打不通（BMS 休眠+链路质量差），12s 仍无 0x02 主动断开重建（1min→~15s），`datalessRecycles` 限 3 次防死循环；12s=工程推导（健康最坏 3s×4 倍余量），可校准。
- **v0.2.81 · 日志降噪**：逐包 hex 打日志灌爆缓冲（一次上传 1937 条通知 vs 1 条诊断）→`notifyLogBudget` 每会话只记前 3 条，连接建立期关键日志不再被挤掉。

### 脉络2 · 官方握手假设：逆向→证伪→回退定基线（v0.2.82→84）

- **v0.2.82 · dexdump 逆向官方 APK 对齐时序**：BleMessage 字节码实证 STATE_CONNECTED→requestConnectionPriority(HIGH)→80ms→discoverServices→CCCD→40ms→**21B 握手帧**（AA5590EB97+15×00+CRC 0x11）→requestMtu(517)；照抄实施（回退锚点 `cacc8f5`=v0.2.81）。
- **真机证伪**：官方时序完全生效（握手帧发送成功+CCCD+MTU 303）但 BMS 一帧不吐（0x02=0）→「半死链路=缺激活帧」假设不成立；「无限 12s 循环」实为 status=8 链路寿命仅 13s+800ms 快档重连的循环。
- **二次逆向定论**：官方无独立激活帧（第 3 声蜂鸣=0x6C 时间同步帧、0xC8=OTA、监控平台 0x01 激活是 4E57 GPS 版帧不适用）；官方 CONNECT_TIMEOUT 10s 报错不重连——**半死链路官方 APP 也有**。
- **v0.2.83 · 时速仪表盘（并行脉络）**：三轮调研（evkx/科普中国/EMA 论文/距离加权专利/两轮车 10~28 Wh/km）→SpeedDash.kt（GPS 1Hz+行程积分，续航=剩余能量÷预测电耗，EMA+20 Wh/km 暖启动+防乐观下限）；红蓝对抗 3 处命中修复（未连接白开 GPS/设置页无重组订阅/作用域引用）。
- **v0.2.84 · 回退定基线（用户真机确认）**：握手 3 文件回退至 `cacc8f5`、保留 SpeedDash；真机确认「官方链路也时通时不通，本版偶发重连（约 1 分钟间隔）但至少能通」→**定为当前基线**，握手链路暂存留待剖析；遗留嫌疑=800ms 快档重连致 BMS 未清旧链路的恶性循环、双 GATT 已连接并发竞争。

### 脉络3 · 统计页三端落地（v0.2.85）

- **原型定档**（HTML 原型先行→逐点确认）：口径=区间里程取基准→最新（顶卡总账、台账行小字「距上次 +N km」看单段）；台账最新在上、基准垫底、固定高度内部滑动；段电耗=Δ循环容量×两记录平均电压÷Δ里程（充电不影响循环容量所以中间充电不算错账）。
- **同步语义（用户逐条拍板）**：本地永远为准（XML JSON 数组，synced 标记）；录入后静默自动同步一次+手动按钮兜底；失败透传服务端错误、标记保留可无限重试；服务端按 (device_id, record_id) 幂等 upsert；删已同步行走 deleted=1 墓碑软删、删未同步行仅动本地。
- **落地**：客户端 StatsStore/StatsSync/StatsView + 底部导航第 3 位（用户自备统计图标）；服务端 `jk_mileage_records` 表自动创建 + `POST /api/jikong/odometer/sync`（改前锚点 `3d09eb7`）。

### 脉络4 · 管理后台 1:1 手机壳复刻（v0.2.86→87）

- **v0.2.86 · 后台重写为居中一台手机（390px）**：四 Tab 1:1 复刻（首页 SVG 仪表盘/实时网格/统计只读/设置镜像）+ 底部导航同款图标 + 管理台专属（远程控制/保护告警/设备信息）放壳外；补齐客户端从未上报的数据——`jikong_state` 附带 dash 快照（时速/续航/电耗/里程）与 app 配置（主题/开关）；服务端新增 `GET /api/jikong/{id}/odometer`（段电耗与手机同口径，公式单测验证）；统计台账零上报（已在 MySQL）。
- **补丁**：目标设备接全局 store（与命令下发/自动化台一致的记忆）；演示模式数据上报（后台可看演示画面联调）。
- **v0.2.87 · 重发版**：0.2.86 同版本号覆盖 APK 不触发手机端升级（check_update 按版本比较）→升 0.2.87 重发，sha256 入 update.json。
- **排版修复**：复刻时漏映射的 Compose 卡片内边距/卡间 Spacer（累计统计贴左缘、说明贴边、曲线/台账紧挨）→补 padding 12px 14px + `.content > * + *` 统一 12px 间距。
- **陈旧数据修复（用户拍板原则）**：**获取不到就显示未知，禁止拿上一次成功值兜底**——loadState 失败即清空、远程控制 MOS 三态断开显示「未知」、设置页保护板参数/累计统计 gate connected→`--`。

### 脉络5 · 仓库治理：历史重写剔除超限文件 + 本地远程拉平（无 APK 版本，2026-11-06 22:15）

- **问题定位**：核查发现远程 main 实为 v0.2.56（11-05 经 API 通道推的，本地 origin/main 缓存因 fetch 长期失败停在 v0.2.44 时代）；blob 级比对 513 个文件证实**本地是远程严格超集**（483 个逐字节一致，其余为本地已演进旧版）。
- **推送被堵与根治**：强推被 GitHub pre-receive 拒收——v0.2.81 快照误收 dexdump 产物 `tools/dd1/2/3.txt`（130/140/54 MB，GitHub 单文件上限 100 MB，本地全程无感）；经用户拍板 `git filter-branch` 从历史剔除后强推，**全部回退锚点 SHA 换新**（`0b03027`→`cacc8f5`、`3342e91`→`a4f5404`、`ae48fa9`→`3d09eb7`、`6305354`→`3fd7bb0`，重写只删 3 个文件其余逐字节不变，对照公告见极空台账头部）。
- **tools/ 清理**：删除全部逆向调试产物（dexdump 输出/抽取的 classes*.dex/重复官方 APK——原件存 `references/极空保护板资料/05_应用软件/JK_BMS_6.4.04.apk`）并补 `.gitignore`；保留 debug_pull_*.py 供暂存的握手链路剖析复用。
- **最终状态**：本地 = 远程 = `b1390c2`（无 ahead/behind），后续推送恢复普通 fast-forward；实测环境变量代理 CONNECT 502，`env -u` 清代理直连 GitHub 完全可用。

### 关键经验沉淀

1. **协议争议的最终裁判是设备字节流**：v0.2.64「三源交叉验证」仍错 2 处偏移（内阻/平均电压），拉 device_logs hex 重建字节流一锤定音；协议问题直接走此路，不猜偏移。
2. **GATT status=8 是射频层监督超时，软件无法根治**：正确应对=自动重连（180s 窗口+原因分档）+断流自愈；12s 阈值为工程推导待校准。
3. **Compose 强跳过对 unstable 参数按引用比较**：被原地修改的同一可变实例传给子组件必冻结在旧帧；高频刷新组件一律传基元/不可变参数。
4. **改前留档纪律让证伪成本趋近于零**：握手改动从实施到回退仅 75 分钟且回退即恢复可用基线——git 快照锚点+台账回滚配方+触发信号三件套缺一不可。
5. **「对齐官方」不等于正确假设**：官方时序照抄后 BMS 一帧不吐，二次逆向证明官方本无激活帧；单变量真机验证之前不轻易推翻可工作基线。
6. **发版后不得对同版本号覆盖 APK**：手机端按版本号比较判断更新，覆盖内容不触发升级。
7. **数据显示必须绑定连接/新鲜度状态**：获取不到即「--/未知」；同时后台复刻页面要把 Compose 的内边距与卡间距完整映射，否则观感全错。
8. **快照/批量 add 提交前必查大文件**：GitHub 只在 push 时拒收 >100MB，本地无感，事后只能 filter-branch 重写（锚点 SHA 全部作废）；`git rev-list --objects <range> | git cat-file --batch-check` 过滤 >50MB 一分钟就能避免。

> **下一阶段预告**：极空自动连接——靠近极空保护板附近时自动连接（用户已提出，具体需求待明确后实施）。

---

## 2026-11-05~06 · 🔋 v0.2.51→v0.2.75 五项运维能力落地 + 极空 BMS 三端集成 + 官方 UI 复刻收敛

**节点意义**：四条脉络并行——①五项运维需求（无障碍/权限/协助安装/微信释放开关/无界面模式）与统计命令三轮迭代；②极空保护板（JK BMS）从零三端集成与 BLE 协议攻坚（时序+偏移两轮真机修正）；③官方 APP UI 复刻从「能看」到「定档」的 15 版收敛（确立「HTML 原型先行→确认→Kotlin 复刻」工作流）；④发布链路治理（GitHub 同步、补历史 Release、话术与留存铁律，无 APK 版本）。

### 脉络1 · 五项运维需求 + 统计命令（v0.2.51→v0.2.54）

- **v0.2.51 · 五项需求一次落地**：无障碍 status/enable/disable 三命令（幂等守卫+unknown 禁用+强制下发二次确认）+ ADB 一键全量授权（41 项 pm grant + 6 项 appops + manual 清单）+ check_update mode=assist_install 无障碍自动点安装 + 微信离开释放开关（pageActive+isInteractive 双条件）+ 无界面模式（方案 B 全屏遮挡层 UiLockController，锁定不组合页面→各页 onDispose 自动释放资源）。
- **v0.2.52 · 设备统计 + 无界面首配破局**：get_device_stats 聚合电量/活跃时长/流量（`NetworkStatsManager` 在 `android.app.usage` 包不是 android.net）；「默认连不上→进不了界面填服务器」真死循环用 FirstRunSetupScreen 首次配置引导页破局；PIN 改服务端权威（config.yaml ui_lock.pin）经 config_update 下发本地缓存，离线可解锁。
- **v0.2.53 · PIN 解锁卡死根治**：解锁原走「半锁定」中间态（只渲染设置页+底部导航未渲染+back 逻辑错乱），改 grantPinUnlock 直接解除锁定=完整正常界面。
- **v0.2.54 · 统计命令收官**：命令改名「电/流量统计」+ 按命令分治详情弹窗（沿用 VNT 范式）；无障碍安装按钮「继续安装」识别不到（精确全等→contains+否定词排除）；流量口径双重错误修复（`querySummary` 按自然日归档没有「开机以来」语义→改 TrafficStats；UID_ALL 混入本 App 统计虚高）。

### 脉络2 · 极空 BMS 三端集成与协议攻坚（v0.2.55→v0.2.60）

- **v0.2.55 · 三端集成首版**：客户端 `jikong/` 包（0xDD 帧编解码 / BLE UUID ffe0/ff10/ff80 运行时自适应探测 / Controller 单例两段式注入 WS）+ 主页「极空」Tab + 服务端 jikong_store/api + 管理后台复刻页。
- **v0.2.56 · 首次真机反馈修复**：连接约 1 分钟必崩=NPE（GlobalScope 默认线程无 Looper 直接 Toast）——Toast 切主线程+全链路 try-catch 兜底（与密码鉴权无关）；扫描改按官方 service UUID 白名单过滤（设备名是一串数字不可依赖）+ 扫描结果进程级暂存。
- **v0.2.57→58 · 调试底座**：BLE 通信 hex 日志落盘 bridge.log（真机经 VNT adb 拉取分析的前提，后续两轮协议修正都靠它）。
- **v0.2.59 · 协议时序根因**：BMS 从不推 0x02 实时帧的真因=0x96+0x97 背靠背连发命令冲突（BMS 只循环回 0x01+0x03）；改「0x97→500ms→0x96 触发 burst，之后仅 5s 兜底轮询」；0x02 偏移改 pippofo JK02_32S（下一版被推翻）。
- **v0.2.60 · 偏移校准 + UI 重构**：真机字节逐字段反推证明 BHP1000 偏移才对（总压@150/电流@158/SOC@173…与官方截图全对上）；六 Tab→三页底部导航（首页/实时状态/参数设置）；JikongPrefs 主题三态（AUTO 按时间 6-18 点浅色/LIGHT/DARK，LocalJkColors 两套配色 CompositionLocal）。

### 脉络3 · 官方 UI 复刻收敛（v0.2.61→v0.2.75）

- **v0.2.61 · 实时刷新根治**：UI 读普通 data class 字段 mutate 不触发重组→`statusVersion = mutableStateOf(0L)` 版本号方案（mergeFrame 末尾自增，IO 线程可写，snapshot 线程安全）；配色对齐官方纯黑#000+荧光绿#00E050；最高/最低电压动态计算（maxByOrNull/minByOrNull，非固定 01 号）。
- **v0.2.62 · 断开/超时 + 字段补全**：断开无反应=connected 普通字段不触发重组（onConnectionChanged 里 statusVersion++）；connect 无超时→withTimeoutOrNull(10s)+connectWaiter「先取 null 再 resume」防二次 resume 崩溃；字段补全确立 JK02_32S offset=32 布局（syssi/fl4p/mpp-solar 三源一致：循环容量@186/加热@215/加热电流@236/充电器@245/电池类型@275）。
- **v0.2.63 · 演示模式**：enterDemoMode 灌真机实测示例数据（67.5V/7.8A/SOC72%/20 串微差），保护板不在身边也能验证 UI；真机连接或断开自动退出。
- **v0.2.64 · 三源防御性核查**：协议文档(PDF 只含 CAN/RS485)+官方 APK+5 开源项目三源交叉验证，发现并修复 2 处重大偏移错（内阻 80→**96+i\*2**、平均电压 74→**90**）；充放电状态改电流方向判断（非 MOS 导通态）、功率现场算 totalVoltage×current、剩余时间本地算、单体最高红/最低蓝。
- **v0.2.65→66 · 首页定档复刻**：HTML 原型迭代 v1→v14 定档（300° 弧缺口朝下+0~100 三级刻度带+外围数字+三胶囊功率实心+双向进度条充电/0/放电+**去全部发光特效**）→ Kotlin `JkGauge` 按 viewBox 320 等比 1:1；release.py 卡 push 后走本地打包通道兜底（v0.2.66 由脚本自动递增）。
- **v0.2.67 · 体验八连修**：极空页沉浸态（隐藏主页顶部 Tab 栏+APP 底部工具栏，状态驱动照微信/销售范式）+ 双击返回主页 + 连接栏压单行并移入首页随滚动消失 + 主题点击即时切换（根因=读 SharedPreferences 而非 Compose 状态）+ 双向进度条对齐修复（**Alignment.CenterStart 是垂直居中+水平左缘，不是中心**）+ 演示模式断开修复（demoMode 标记手动复位）。
- **v0.2.68→69 · 空间压缩与图标化**：进入首页默认滚过连接栏（等效上滑一下）+ 卡片间隔 12/10→6dp；底部导航去文字只留图标（17dp），AI 临时设计三图标。
- **v0.2.70 · 用户自备图标接入**：三个用户 SVG（主页/实时状态/设置，1024 填充风）转 VectorDrawable——**path 必须带 fillColor 否则不渲染**（tint 只换色不提供填充）；`Icon(painterResource, tint=)` 选中绿/未选中灰。
- **v0.2.71→73 · 高度与露边微调**：顶部/底部间距省 14dp 全给图标（21→35dp 过大，回调 28→24dp）；初始滚动改 `connBarHeight−peek` 露出连接栏一条边（8→6dp）；连接栏内边距 9→4dp；默认滚动偏移必须与页面间隔联动改（否则露边错位）。
- **v0.2.74→75 · 实时状态页定档**：电池电压/电流合并一行卡片（标签+数值同行 alignByBaseline，借鉴首页功率行）；单体电压/均衡线电阻改**单卡片 3 列×8 行列优先竖排**（左 1-8/中 9-16/右 17-24，对齐官方）+ 序号徽标大字小边距（12sp/1×4dp/最小宽 24dp）+ 最低电压琥珀黄（JkColors.amber，与最高红对比明显）；实时数据双列保持；页面边距与首页统一。原型 `assets/design/ui-mockup-jikong-realtime.html` 用户「确认」后才动 Kotlin。

### 脉络4 · 发布链路治理（无 APK 版本，2026-11-05）

- **本地/远程对齐**：git 协议不通（代理 502/直连超时）时走 GitHub REST Git Data API 一次性提交对齐（远程=c721a1a8，43 文件回读 0 不一致）；补 0.2.45~0.2.50 六个历史 Release（**资产上传 uploads.github.com 必须直连禁代理**）。
- **打包话术约定（用户确立）**：「打包」=全链路（本地构建→push→Actions→下载校验）/「本地打包」=仅 assembleDebug /「远程打包」=Actions 产物下载；铁律=任何打包前本地=远程。
- **唯一留存铁律**：打包完成立即落地 `server/data/updates/bridge-vX.Y.Z.apk` + update.json，并删除其它所有 APK 副本，全项目只留一份。
- **只建 tag 不 dispatch**：建 tag 自动触发 release.yml，额外 dispatch 造成双 run 浪费（两次实战教训后定论）。
- **APK 下载必须走 gh-proxy**：资产 API 直拉大文件超时 SIGTERM。

### 关键经验沉淀

- **Compose 实时刷新的通用解=版本号 mutableStateOf**——普通 data class 字段 mutate 不触发重组；数据持有者在变化末尾自增版本号、UI 读一次建立订阅（IO 线程可写）。断开不刷新、主题不即时切都是同根因变体（后者是读了存储没走状态）。
- **BLE 命令有时序，偏移必须真机反推**——背靠背连发=命令冲突，BMS 永不进数据流；「触发对+间隔+低频兜底」才对。协议偏移分型号（JK02_32S vs 24S），文档不能照抄，真机字节逐字段验证是唯一标准；测试成本高时先三源交叉验证再打包（v0.2.64 用此法抓出 2 处错）。
- **「测试成本极高」的功能先做演示模式 + HTML 原型先行**——演示模式离板验证逻辑与交互；HTML 原型把「打包→装机→看效果」的长反馈环变成「刷新浏览器」短环，用户确认后再 Kotlin 1:1 复刻，一次到位。
- **UI 复刻收敛靠像素级事实源**——以官方截图为基准把弧度/刻度/间距全部换算成具体数值进原型，特效（发光/Blur）果断全删（费资源且晃眼）；「用户自备素材」优先于 AI 自创（图标）。
- **Compose 布局反直觉点要记死**——`Alignment.CenterStart` 是左缘非中心；`scrollTo` 参数是 Int 而 `dp.toPx()` 是 Float；VectorDrawable path 无 fillColor 渲染为空；TextButton 自带最小高度会撑爆单行。
- **发布链路每个环节都有唯一正解**——gh-proxy 下载、资产直连上传、只建 tag、APK 唯一留存、编译失败时不拷产物（先核对 versionName 再拷贝）。

---

## 2026-11-05 · 🩸 v0.2.48→v0.2.50 微信页流量大户根治 + 磁盘缓存 + 连接状态一致性收敛

**节点意义**：两条独立主线并行——①微信页 ~200 KB/s 流量大户的最终根治（根因在 center-server 的 uvicorn Ping 风暴，不在客户端）；②客户端磁盘缓存落地 + 连接状态一致性的两次连发修复。前者是服务器端一行修复（用户手动），后者是三个客户端版本递进收敛。

### 脉络1 · 微信页 200 KB/s 流量大户根治（center-server Ping 风暴，无 APK 版本）

- **根因（决定性质证）**：`center-server/main.py` 为「关掉 uvicorn 层 ping」写了 `ws_ping_interval=0.0`，但 websockets 16.0 判断是 `is not None`（`0.0 is not None`=True）⇒ 启动 keepalive 死循环，`sleep(0.0 - latency)` = `sleep(0)` 零延迟疯狂发 Ping 帧（每秒几百个），经 VNT 封装 6 字节→90 字节 UDP（15 倍放大），手机 wlan0 呈现 ~200 KB/s，center-server CPU 99.7% 满载。
- **修复**：`ws_ping_interval=0.0` → `None`（uvicorn 官方类型 `float | None` 支持 None 关闭；None 时 `is not None`=False 不启动 keepalive，既无风暴也不触发 10-29 的 `_drain_helper` 断言 bug）。**用户手动改服务器并重启**。
- **验证**：修复后实测「主 WS + VNT + 微信后台」稳态 1364 B/s，与「无微信」基线 1363 B/s 几乎一致（差 <1 B/s），Ping 风暴彻底消失。详见 `docs/dev/traffic-measurement.md` §六/§七。

### 脉络2 · 客户端磁盘缓存 + 小 bug（v0.2.48）

- **磁盘缓存落地**：`WechatImageLoader` 从「仅内存 LRU」升级为三级缓存（内存→磁盘→服务器）。磁盘目录 `getExternalFilesDir(null)/bridge/wechat/cache/{avatars,media}`（App 私有，无需权限/不污染相册/卸载自动清）；缓存 key = URL 的 SHA-256（换 token 也命中）；失败去重 30min TTL；pending 去重（同 URL 并发只下一次）；过期清理 7 天（惰性，照 pc-client cleanup_manager）。头像走 `avatars`、缩略图/封面走 `media`。
- **Emoji 乱码**：`WechatEmoji.kt` `"[汗]" to "�"`（U+FFFD 坏字符，源数据 emoji_data.py 本身就是坏字符）→ `"[汗]" to "💦"`。
- **连接池泄漏**：`WechatRuntime` 高频渲染路径 `attachmentUrl`/`avatarUrl`/`apiKey` 及低频业务动作原每次 `new WechatApiClient(context)`（建 OkHttpClient 线程池用完不 close 泄漏），统一改 `(api ?: WechatApiClient(context))` 复用进程级单例。

### 脉络3 · 连接状态一致性连发修复（v0.2.49 → v0.2.50）

- **v0.2.49 · 状态卡「连接中」**：`WechatWsClient.isConnected()` 用 `socket != null` 冒充「已连接」（`newWebSocket` 后立即非 null，握手尚未完成），导致重连循环提前退出、`scheduleReconnect` 被 `isActive` 竞态跳过、状态永久卡 CONNECTING。**修复**：新增 `opened` 标记（握手成功才置 true），`isConnected() = opened && socket != null`；`onConnected`/`onDisconnected` 状态更新无条件执行；重连循环 `try/finally` 退出时清空 `reconnectJob`。
- **v0.2.50 · 会话列表不刷新**：连接状态能刷新了，但会话列表仍不刷新——`refreshSessions()` 的防重入 `if (loadingSessions) return` 在「首拉因服务器不可达挂起 8s」期间卡为 true，连接恢复触发的刷新被挡住，且失败路径无重试。**修复**：`refreshSessions(force=true)` 突破防重入；`onConnected` 里 `refreshAgents() + refreshSessions(force=true)` 强制刷新。

### 关键经验沉淀

- **websockets 16.0 关 ping 必须传 `None`，传 `0.0` 反而触发 keepalive 死循环**——判断是 `is not None` 而非 `> 0`；凡「想关掉某个 keepalive/ping」都先查库的判空写法，别用 `0`/`0.0` 兜底。
- **「已连接」不能用 `socket != null` 判断**——异步库的句柄在握手完成前就非 null；连接状态必须用明确的 `onOpen`/`onClosed` 回调维护标志位，否则重连/防重入逻辑全在握手窗口上出竞态。
- **防重入 flag 会卡死数据刷新**——「首拉因网络不可达挂起」会把 `loading` 卡 true，后续所有刷新被挡；关键时机（重连成功）必须给「强制刷新」入口突破防重入，且失败路径要么重试、要么保证有下一次触发。
- **流量定位要分清「服务器→客户端透传」与「客户端主动下载」**——微信后台只被动收 WS 推送 JSON（文字全量、图片只含 attachment 元数据），媒体下载只在 UI 渲染时发生；判断「某流量来自谁」先追推送链路的原样透传点（`agent.py:204`）。

---

## 2026-11-04 · ✨ v0.2.43 自动化调试台坐标级操作 + 滑动 + 设备记忆

**节点意义**：真机反馈调试台「只针对控件、没有针对坐标」——有些图标无 `longClickable` 标记（长按灰）无法调试，但手动在任意坐标本来就能点/长按；且控件和坐标都没有滑动；目标设备每次刷新/切页都要重选。三条一并补齐，让调试台还原「手动在屏幕上的任意操作」。

- **坐标级操作**：截图上方加「截图操作工具」切换（选中控件 / 坐标点击 / 坐标长按 / 坐标滑动）。坐标工具直接在截图任意位置操作，不依赖控件：点击/长按单击触发（长按时长用顶部长按时长，精确可控），滑动按住拖拽起终点（拖拽中橙色箭头预览）。
- **滑动（控件 + 坐标）**：控件右栏加「滑动测试」，基于选中控件 bounds 自动生成起终点，可选方向/距离/时长；坐标滑动走截图拖拽。两者均下发 `ui_gesture`（`action=swipe`）。
- **目标设备自动记忆**：调试台设备选择改接全局 `targetDevice` store（`bridge_target_device` localStorage），与命令下发等页面共享同一目标设备，刷新/切页自动恢复，无需每次重选。
- **后端微调**：`ui_gesture` 的 `long_click` 分支改为 `longClick(x1, y1, duration)`，让坐标长按也精确带时长（此前该分支忽略时长）。

### 关键经验沉淀

- **「控件级」和「坐标级」是两类正交的自动化能力**：控件级靠选择器定位（对无障碍暴露的控件更稳），坐标级还原「手动任意位置操作」（覆盖无 `clickable`/`longClickable` 标记的图标/Canvas/游戏画面）。调试工具要两者都提供，否则遇到「不可点/不可长按」控件就无路可走。
- **跨页面状态持久化统一走全局 store**：目标设备、侧栏折叠等「全局共享、刷新不丢」的状态，用 Pinia store + localStorage 单一来源，别在单页面各自 `ref` 一份导致每次重选。

---

## 2026-11-04 · 🗑️ 设备管理新增「删除设备」（仅删列表，历史数据保留）

**节点意义**：设备列表里堆积了不用的设备（如客厅手机/卧室平板/一加 9plus），需要删除清理，但**不能误删历史数据**（位置轨迹等）。改服务端 + 管理后台前端，不涉及 APK、不升版本。

- **后端**：新增 `DELETE /api/devices/{device_id}`，调用既有 `DeviceRegistry.remove()`（删内存 + `device_tokens` 表）；不存在返回 404；在线设备顺带断开活跃连接。
- **前端**：设备列表操作列加「删除」按钮，二次确认弹窗明确提示「仅移除列表，位置/短信/通话等历史数据完整保留」。
- **历史数据不受影响**：位置、短信、通话、命令、日志等各自独立 store、按 device_id 关联，删除设备只清 `device_tokens`，不级联删这些历史数据。

### 关键经验沉淀

- **「设备注册记录」与「设备历史数据」是两套独立存储**：删除设备只需清注册记录（`DeviceRegistry.remove`），历史数据各 store 天然不受影响——前提是删除端点**只调 remove、不去碰其它 store**。
- **删除在线设备无法彻底（客户端会自动重注册）**：客户端有「连接前自动注册（`onBeforeHello`）+ 4004 自动重注册（`onAuthFailure`）」双机制，删掉在线设备的注册记录后，其重连会重新注册回来。故删除**离线**设备才彻底；对在线设备只能做到「本次列表移除 + 断开连接」。这是客户端自愈机制决定的，非删除端点能单独解决——若要「彻底禁止某设备」，需另做设备黑名单。

---

## 2026-11-04 · 🔐 管理后台「记住账号 + 自动登录」（纯前端，不升版本）

**节点意义**：登录页只支持单次输入，用户要「类 QQ」的记住账号、自动登录、多账号下拉管理。**只改管理后台前端，不动服务端 / APK、不升版本、不打包**（同「unknown 一律禁用」先例）。

- **账号记忆**：新增 `admin/src/utils/accountMemory.ts`，localStorage 存多组账号（`bridge_admin_accounts`，密码 base64 混淆）、自动登录开关（`bridge_admin_auto_login`）、上次登录用户（`bridge_admin_last_user`）、一次性跳过标记（`bridge_admin_skip_auto_login`）。
- **登录页交互**：账号输入框改为可搜索下拉（filterable + allow-create，可输入新账号），选中已记住账号自动带密码；「记住密码」「自动登录」两个勾选（勾自动登录强制勾记住密码）；下拉每项可 ✕ 删除。
- **自动登录**：登录页 `onMounted` 时若开关开启且能取到密码，静默换新 token 跳 dashboard；失败则关开关、回填账号密码停留手动登录。token 默认 24h 过期后 401 会自动无感续期。
- **退出与自动登录**（关键约束）：`auth store` 的 `logout()` 打「一次性跳过」标记（`markSkipAutoLoginOnce`），登录页本次加载不自动登录并清除标记；**「自动登录」勾选偏好原样保留**——用户退出后账号密码回填、勾选仍勾着，可直接手动登回，下次打开又恢复自动登录。

### 关键经验沉淀

- **「自动登录偏好」与「退出动作」要解耦，用一次性跳过标记衔接**：不能退出时直接清除「自动登录」勾选（否则用户勾的偏好被误改，下次还得重勾）；也不能退出后照常自动登录（否则退不出去）。正确做法 = 退出时打「一次性跳过」标记，登录页本次不自动登录并消费该标记，勾选偏好原样保留。这是类 QQ 自动登录最容易漏掉的边界。
- **自动登录的价值在 token 过期续期**：token 本地未过期时路由守卫直接放行、根本到不了登录页；只有 24h 过期后 401 跳登录页时，自动登录才「用记住的密码换新 token」无感续期。所以开关必须持久化、且失败要优雅降级到手动登录（回填账号密码）。

---

## 2026-11-04 · 🔧 v0.2.41 / v0.2.42 长按修复（桌面图标弹菜单而非拖动态）

**节点意义**：真机反馈「代码长按和手动长按结果不一致」。v0.2.41 先误判为「时长问题」——把 `duration_ms` 从 800 调到可调、并让它贯穿手势降级；但用户反馈「调时长完全没效果」，提示读借鉴项目。v0.2.42 才定位到真正根因并根治。

- **v0.2.41（仍误判）**：`duration_ms` 参数此前只传到 `longClickVia(n, ms)` 但手势路径被忽略（硬编码 `getLongPressTimeout()+200`），先让时长贯穿；调试台加长按时长输入框。**未解决**——因为命中的是 `ACTION_LONG_CLICK`，该动作无时长概念。
- **v0.2.42（根治，已验证正常）**：读完 Droidline/AutoX 源码确认三者长按实现**完全一致**（三级降级：节点 `ACTION_LONG_CLICK` → 祖先 → 坐标手势 `dispatchGesture`）。根因是桌面图标节点 `longClickable=true`，命中第一级 `ACTION_LONG_CLICK`（`performLongClick()`），该动作①无时长概念、读不到 `duration_ms`（故调时长无效）②在 Launcher 上触发「拖动态」而非「弹菜单」。修复 = **调整降级顺序：坐标手势优先、节点动作兜底**，手势注入真实按压走完整触摸流触发 `onLongClick` 弹菜单。默认时长 550ms（贴近 `getLongPressTimeout()`）。

### 关键经验沉淀

- **无障碍 `ACTION_LONG_CLICK` 与 `dispatchGesture` 长按语义不同**：前者走 `View.performLongClick()`（`longClickable=true` 的桌面图标会进拖动态、且读不到时长参数）；后者走完整触摸事件流（DOWN→持续→UP，更接近手动，正常触发 `onLongClick` 弹菜单）。**要「弹菜单」必须手势优先；Droidline/AutoX 默认节点优先，同样踩坑。**
- **「调参数无效果」往往意味着参数没被读到**：排查时先确认命令实际走的是哪条执行路径（降级链哪一级命中），别只盯参数本身。

---

## 2026-11-03 · 🔧 v0.2.40 自动化调试台增强（状态栏控件 + 选择器多选 + 可拖动分割线 + 刷新频率可选）

**节点意义**：真机反馈五连修。①「长按测试」报「不支持的命令 ui_long_click」——根因是运行中的 central-server 用旧代码（`reload=False`），`ALLOWED_COMMANDS` 还停在旧 44 条白名单，重启后加载 111 条即修复（手机端代码本就完整）。② 状态栏图标（信号/电池/时间）不可见——根因是 `ui_dump` 只遍历 `rootInActiveWindow`（单活动窗口），状态栏是 SystemUI 独立窗口；改为遍历所有窗口（`allWindowRootsWithType()`）+ 加 `flagIncludeNotImportantViews`。③ 选择器从自动单选改为可勾选多字段组合。④ 属性/选择器区加可拖动分割线。⑤ 自动刷新频率可选。**最新客户端 v0.2.40。**

### 关键经验沉淀

- **server `reload=False` 的坑**：改 `command_catalog.py` 后必须重启 central-server，否则白名单不生效，前端下发新命令报「不支持的命令」。这是「长按报错」的根因，不是代码缺失。
- **状态栏控件不在 `rootInActiveWindow` 里**：Android 无障碍的 `rootInActiveWindow` 只返回当前活动窗口；信号/电池/时间图标属于 SystemUI 的状态栏独立窗口，须遍历 `getWindows()`（`flagRetrieveInteractiveWindows`）才能拿到，且需 `flagIncludeNotImportantViews` 让「不重要」视图也被报告。

---

## 2026-11-03 · 🤖 v0.2.39 自动化模块全量落地（无障碍执行器 + Python RPC + 管理后台调试台）

**节点意义**：对标 Droidline + AutoX 的自动化能力一次性铺开——逐行阅读两个借鉴项目源码后，按「目录分离 → 关系查询引擎 → 动作/设备/输入/通知执行器 → RPC + Python SDK → 管理后台可视化调试台」六批次实施。**能力与交互分两层**：底层无障碍执行器（66 条 `ui_*` 命令）供 Python 脚本程序化驱动；上层「自动化调试台」页面（对标 Appium Inspector）供人可视化探查控件、一键复制选择器。两层共用同一套执行器，调试台验证通过的选择器粘进脚本行为完全一致。**最新客户端 v0.2.39。**

### 脉络1 · 自动化能力移植（Droidline 全量 + AutoX 独有，v0.2.39）

- **调研纠偏**：不能只读 `spec/commands.json`，须逐行读 Droidline + AutoX 全部源码；Droidline 能实现的都实现，AutoX 独有的（devices/APP/按键模拟/找色/传感器/文件/通知）一并集成，界面/多线程/Java 调用桥不要。
- **目录分离**：`access/` → `automation/a11y/`，`rpc/` → `automation/rpc/`，automator/query/commands/input/notification 各归其位；Manifest 类名、COMPONENT 常量、IME id 同步改。
- **关系查询引擎**（`automation/query/`）：`Query.kt` 关系查询（row/below/above/left_of/right_of/has/inside/bounds）、`Matcher.kt`（clickableAncestor/editableTarget）、`SelectorParser.kt` 链式 DSL + 对象 JSON 双入口、`AutomationError.kt` 11 种结构化错误码。
- **执行器**（`automation/commands/`）：Ui/Device/Input/FileMedia/Notification 五类，共 66 条命令；纯 Java 找色去 OpenCV（`ColorDetector`/`ColorFinder`）。
- **RPC + SDK**：手写 ServerSocket HTTP server（Android 无 com.sun.net.httpserver），监听 `0.0.0.0`、默认端口 **15161**（支持局域网/VNT 连入，非 127.0.0.1 随机端口）；`/exec` 端点 67 命令白名单 + token 鉴权；Python SDK 补 ~60 语义化方法 + Vision（找图/OCR）。

### 脉络2 · 管理后台「自动化调试台」（阶段①探查工具补全，v0.2.39）

- 此前阶段①只做了 B3「复制选择器」，B1 截图高亮/B2 可视化选坐标留待后续；本次补齐为完整可视化探查台（独立页面，对标 Appium Inspector）。
- 三栏布局：左控件树（`ui_dump` 解析+搜索+折叠）、中截图 canvas（叠加 bounds 高亮框，点树/点框双向联动）、右属性+操作（复制选择器/参数 JSON、点击/长按/输入测试、5s 自动刷新）。
- 复用「命令下发 + WS 回执 + media 截图」现有链路，手机端/服务端零改动，纯后台新增页面。

### 关键经验沉淀

- **底层执行器与上层交互解耦**：能力先备齐（66 命令），再补给人用的交互外壳（调试台），两层共用一套执行器，避免「调试时通过、脚本里行为不一致」。
- **Android 无障碍截屏 + 控件树 bounds 联动完全可行**：`/screenshot` 返回 JPEG、`ui_dump` 节点带 `bounds`，无需改手机端即可做截图高亮。

---

## 2026-11-02 · 🌐 v0.2.38 VNT 断线自动重连 + SSH 终端/SFTP 完整主线

**节点意义**：两条主线同日收敛——① 用户实测 VNT 切网/断网恢复后不自动组网，只能手动点「开始组网」；根因是移植官方 1.x 时删掉 `START_STICKY` 恢复链后未补应用层替代，以**进程内监督重连**根治。② SSH 内嵌 sshd（MINA SSHD）从 v0.2.34 上线后，经五轮真机迭代把「能连」收敛成「终端/SFTP 能用」。**最新客户端 v0.2.38。**

### 脉络1 · VNT 断线自动重连（问题 → 根因 → 收敛）

- **根因链**：网络切换 → native 1.x 回调 `ErrorInfo(Disconnect)` → 旧 worker 一见错误即 `throw` → `onError("组网失败：Disconnect")` → 释放 native/TUN 并 `stopSelf()` → 全链路无补偿（`vnt/` 包无 NetworkCallback，冷启动自动组网也不会触发）。
- **为什么官方能恢复**：官方 VntApp = `START_STICKY + null intent` 自动拉回；v0.2.30 为「退出即整体结束」删掉 STICKY 时，漏了这条断线自恢复路径。
- **修复（进程内监督重连，不恢复 STICKY）**：`VntVpnService` worker 改为监督重连循环——可重试失败**不 stopSelf**、释放本轮实例后退避重建（2/4/8/16/30/60s 封顶，成功过一次即重置）+ `registerDefaultNetworkCallback` 网络恢复立即重试；`TokenError`/`InvalidIp`/VPN 授权被抢（establish 返回 null）仍判致命转 ERROR，不无限重试。进程内重建天然绕开 Android 12+ 后台启动前台服务限制（不新增 FGS 义务点）。
- **新增 `RECONNECTING` 状态**：UI 橙色「断线，正在自动重连…（第 N 次）」、主按钮仍显示「停止组网」；`vnt_start` 幂等守卫、`VntAutoStart` 守卫、admin `VNT_STATE_RULES`/`parseVntStatus`/详情弹窗全链路登记（避免「unknown 一律禁用」误禁）。
- **竞态防护**：generation 校验 + `running` 重入判定 + AtomicReference 跨线程可见性，防 stop→快速 start 时旧 worker 误关新连接。

### 脉络2 · SSH 内嵌 sshd 终端/SFTP（v0.2.34 → v0.2.38）

- **v0.2.34 集成**：MINA SSHD 内嵌，SFTP 文件管理 + 远程终端；`ssh/` 包（Service/Controller/Prefs/HostKeyStore/AutoStart/BootReceiver）+ `SshPages` + `ssh_start/ssh_stop/ssh_status` 三条命令 + admin `SshResultDetailDialog`。
- **v0.2.35 启动修复**：真机首验 sshd 静态初始化失败——`PathUtils user.home` 为 null（Android 无 user.home 属性）→ 显式传 home 目录 + `setAndroid` 签名。
- **v0.2.36 五层真机迭代（当日）**：① exec 通道卡死（sshd 2.20 `ProcessShellFactory.resolveEffectiveCommand` 无视传入 elements、非 Windows 硬编码 `/bin/sh -c`）→ 绕开 OS 推断直接 `InvertedShellWrapper(ProcessShell(...))`；② 终端无回显（管道无 PTY、行规程缺失）→ 自研 `SshLineDiscipline`；③ 行规程与泵死锁（`available()` 整行缓冲时恒 0）→ 改推送式泵 + OS 层合并 stderr；④ mksh `-i` 拿到整行不执行 → 放弃 `-i`、`sh -c` 读取-执行循环；⑤ 输出阶梯缩进 + SFTP/终端落点 `/`（无 PTY 缺 ONLCR；`defaultDir=进程工作目录` 在 Android 恒 `/`）→ 补 `\r` + `HomeSftpSubsystemFactory` 钉到 `/sdcard`。
- **v0.2.37 快捷目录语义（用户拍板）**：补设 HOME 环境变量（cd ~ / 裸 cd 原先失效），裸 cd → App 私有目录、cd ~ → /sdcard、cd - → 上一目录。
- **v0.2.38 内置美化**：彩色路径提示符、常用 alias、h 帮助；不引入 zsh/oh-my-zsh 等不可行依赖。

**关键经验沉淀**：
- **删掉系统的自动恢复机制时，必须同步补上应用层替代**：STICKY 不是唯一方案，但「错误 → 自停 → 无人拉起」的半成品移植会在网络抖动场景必现。
- **重连循环放服务 worker 内比反复 startService 更稳**：进程内重建天然绕开 Android 12+ 后台启动前台服务限制，也更容易做退避、错误分类和竞态防护。
- **无 PTY 的伪终端要自己补行规程与换行转换**：管道拿到的字节缺内核 PTY 的回显/`\r`→`\n`/ONLCR/退格处理，`available()` 判断会因整行缓冲而饿死泵；`/bin/sh -c` 读取-执行循环比 mksh `-i` 从管道取整行更可靠。
- **Android 上 Java 标准库的 `user.home` 可能为 null、`File("").toAbsolutePath()` 恒为 `/`**：依赖这两者推导「家目录 / 初始目录」的第三方库（sshd、SftpSubsystem）都要显式覆写，否则 SFTP/终端落点会钉死在根目录。

---

## 2026-11-02 · 🚦 组网状态「未知」时禁用下发（v0.2.33 后续，**无 APK 发版**）

**节点意义**：用户实测发现，管理后台在组网状态为「未知」时，`vnt_start` / `vnt_stop` 的「下发命令」按钮仍可点。v0.2.33 当初为照顾「快照失真」而放行 unknown，用户判定该取舍不合理 ⇒ 改为 **unknown 一律禁用**。仅改管理后台前端一处判定 + 提示文案，服务端、APK 均不涉及。

**脉络（问题 → 收敛）**：
- 根因：`isStateBlocked()` 末尾有 `if (vntState.value === 'unknown') return false` 特判，直接跳过 `VNT_STATE_RULES` 判定。
- 改动：删掉该特判（`VNT_STATE_RULES` 本就不含 `unknown` ⇒ `!includes()` 自然返回 `true` ⇒ 禁用）；同步改块注释、`parseVntStatus` 注释、`showForceSend` 注释与 `blockHint` unknown 分支文案（「下发按钮已禁用，请先点刷新状态」）。
- 覆盖三种 unknown 来源：从未查询（徽标「未查询」）、探测回执超时/下发失败、回执文案解析失败。
- **关键自洽**：unknown 时命令被禁用 ⇒ `forceSendDisabled = !isStateBlocked = false` ⇒ 强制下发**可勾选**，配合二次确认仍是唯一出口；`watch(forceSendDisabled)` 只在置灰变 true 时复位 `forceSend`，unknown 下恒为 false，不会误清勾选 ⇒ 不违反「必可达（可接受延迟、不可永远访问不到）」硬约束。音乐 3 条 / 采集互斥不受影响。
- 校验：`vue-tsc -b && vite build` 通过。

**关键经验沉淀**：
- **「状态未知」不等于「允许下发」**：快照失真时正确做法是先逼用户确认（刷新状态），而不是放行；只要保留一个需二次确认的强制出口，就不会把设备锁死。
- **改动状态联动规则时先核对「禁用 ⇄ 强制置灰」这对互反逻辑**：把 unknown 从放行改为禁用，恰好让上一轮「命令可用时强制下发置灰」自动变成「unknown 时强制下发可用」，无需额外改开关代码。

## 2026-11-02 · 🧾 命令下发页三项修订（v0.2.33 后续，**无 APK 发版**）

**节点意义**：v0.2.33 状态联动上线后，用户提出三个体验问题——自动探测污染命令历史、回执信息看不全且需按命令分治、命令本来可用时强制下发多余。本轮**只改管理后台前端 + 服务端一处下发参数**，不动 APK、不升版本、不打包。

**脉络（问题 → 拍板 → 收敛）**：
- 经「对时」两轮确认后开工：① 4 个自动探测全静默；② 服务端 `silent` 跳过入库（方案①）；③ 仅 VNT 三条加「查看详情」且三套弹窗各自设计；④ 命令可用时强制下发**置灰**（不隐藏）；⑤ 只改 VNT 两条，音乐/采集保持原状。
- **自动探测静默**：`sendCommand(..., silent=true)` → `CommandRequest.silent` → `commands.py` 跳过 `store.create()`；回执仍经 `admin_event_bus` 广播 ⇒ 状态联动不受影响。手动选中「组网状态」点下发仍正常入库。
- **三套详情弹窗**：新增 `VntResultDetailDialog.vue`，`vnt_status` 做状态快照 KV、`vnt_start` 做下发参数 + 结果解读、`vnt_stop` 做停止前状态 + 自动组网记忆影响；密码脱敏、pending 不显示、媒体「查看」保留。
- **强制下发置灰**：拆出不受 `forceSend` 影响的 `isStateBlocked()`，`forceSendDisabled` 只在 VNT 两条且命令可用时生效；watch 复位残留勾选，避免误触发二次确认。
- 校验：`vue-tsc -b && vite build` 通过；`pytest tests/test_commands.py` **7 passed**（新增 `test_send_command_silent_not_recorded`）。

**关键经验沉淀**：
- **「状态查询」不等于「用户命令」**：内部自动探测复用下发通道时，必须在协议层加静默标记，而不是靠前端过滤显示——否则刷新页面/换浏览器就会复现，且清空历史会把它算进去。
- **静默只跳过入库、不跳过送达与回执广播**：服务端 `set_result` 找不到记录打 warning 属预期，前端状态联动依赖的是 SSE 事件而非 store 记录，二者解耦才能安全加 `silent`。
- **「命令可用时禁用强制」要拆开纯状态判定与含 force 的判定**：直接用 `commandBlocked` 会因 `forceSend` 已勾选而自相矛盾，必须单独 `isStateBlocked()`，并复位残留勾选。
- **每个命令的详情需要单独设计**（用户确立的约定）：不同命令返回的参数与数据结构不同，通用回执文本框会丢失语义，本期按三条 VNT 命令分治。

## 2026-11-02 · 🛡️ v0.2.33 组网命令状态联动与重复下发幂等收口

**节点意义**：v0.2.32 的三条 VNT 命令已能正常启停，但「开始/停止」都**不判断当前状态**，重复下发不是无害空操作。本版把状态判断同时落在**管理后台 UI**（按钮禁用 + 强制下发二次确认）和**客户端执行器**（幂等守卫），并修掉两个实测会伤到「虚拟网必可达」硬约束的副作用。

**脉络（问题 → 决策 → 收敛）**：
- 起因：用户提出「已组网再点开始 / 未组网再点停止会发生什么」，并要求先判断状态、重复时按钮不可用；另问是否要加「强制下发」及是否需二次确认。
- 调研：`vnt_status` 本就是现成的状态入口（按需查询命令，回执经 `command_result` 广播带 `command`/`message`），缺的只是后台 UI 没消费回执；项目已有「选中音量命令自动下发 `get_volume` 拉快照」的同款范式可复用。
- 结论：不新建上报通道、不改服务端、不动 APK 的协议面 —— 纯前端联动即可；**强制下发需要**，因为状态是快照不是事实（设备端手动操作 / 冷启动自动组网 / VPN 授权被撤 / 回执丢失都会让缓存失真），硬禁用会变成「想开开不了」，与「可接受延迟、不可永远访问不到」冲突，且必须二次确认。
- 客户端两个副作用（用户拍板「1 2 一起」一并修）：① `executeVntStart` 在状态守卫**之前**写 Prefs ⇒ 配置漂移 + 迟到 start 重写 `autoStart`；② `executeVntStop` 无守卫 ⇒ 未组网时 `startService(ACTION_STOP)` 会新建一个空前台服务（`worker` 为 null ⇒ 无人 `onStopped()/stopSelf()`，通知常驻、状态卡 `STOPPING`），且无条件清 `autoStart` 会让下次冷启动不再自动组网。

**落地**：
- 后台 `admin/src/views/command/index.vue`：`vnt_status` 回执按设备缓存快照 + 固定前缀解析（running/starting/stopping/stopped/error/unknown）；选中命令 / 换设备 / 手动刷新 / 回执后 1.5s 自动探测；`VNT_STATE_RULES` 驱动卡片置灰 + 按钮禁用 + 状态条 + 顶栏徽标 + `blockHint`；**unknown 不硬禁用**；`forceSend` 对两条命令显示并在 `handleSend` 里弹二次确认。
- 客户端 `CommandModule.kt`：守卫提到最前（含 `STOPPING`），重复命令回 `success=false`「重复下发被忽略」，参数覆盖只在真正启动前写；`vnt_stop` 未组网直接返回、不清记忆。`VntMeshController.stop()` 与 `VntVpnService.shutdown()` 双重收口空服务。
- 命令目录描述、`docs/api/commands/system.md` 新增「状态联动、幂等守卫与强制下发」小节、工作日志「改前留档」段全部同步。
- 校验：`:app:compileDebugKotlin` BUILD SUCCESSFUL；`admin` 的 `vue-tsc -b && vite build` 通过。

**经验沉淀**：
- **「重复下发不崩」不等于「重复下发无害」**：状态守卫必须放在**所有写操作之前**，否则只读的「已在运行」分支照样会改配置 / 改记忆；回执也应明确「未执行」而非 `success=true`，否则后台会误判。
- **按需查询命令可以当状态通道用**，不必新建上报链路：复用回执广播 + 现成的自动探测范式即可，零协议改动、零发版依赖；但必须承认它是**快照**，留 unknown 出口与强制通道。
- **`startService` 不是纯信号**：服务不存在时它会**创建**服务，`onCreate` 的前台化义务与 `worker.finally` 的 `stopSelf()` 一旦对不上就会留下僵尸前台服务；任何「停止」入口都要能在无连接时自收尾。
- **状态联动放 UI 层、幂等守卫放设备端**：后台缓存可能失真（故要强制下发），设备端本地状态才可信（故能兜底），两层不能互相替代。

---

## 2026-11-02 · 🔁 v0.2.32 VNT 核心整体替换为 1.x（协议互通 · A1 纯替换）

**节点意义**：v0.2.31 落地后确认了一条此前被忽略的硬约束——**用户自建 VNTS 与全部存量客户端都是 1.x，且服务端不能升级**（升级会打断存量设备）。VNT 2.0 官方明写与 1.0 不兼容（`vnt-main/README.md:167`），2.x 服务端也只支持 `tcp(tls)/wss/quic`、没有普通 UDP 监听 ⇒ **不存在「兼容 1.x 客户端的 2.x 服务端」这个两全版本**。因此 v0.2.30/31 的 2.0.11 集成方向整体推翻，Bridge 客户端核心改为官方 VntApp `v1.2.9`（最后一个 Java JNI 版），与全 1.x 生态互通。

**脉络**：
- 起因：真机点「开始组网」报 `Unknown protocol in server address: udp://039039.xyz:31007`（MySQL `device_logs` 拉到 11 条）。
- 定位：2.0.11 `parse_server()` 无 `Udp`；本机 TLS 握手 0.01s EOF ⇒ 端口后面是 1.x UDP 服务；用户真机 1.2.13 原生 APK 填「协议 UDP」可正常连。
- 决策：先拍板「按最新规则实现」→ 补充「服务端与存量客户端全 1.x、必须互通」→ 改为「集成 1.x so」→ 核实架构差异后拍板 **A1 纯替换**（放弃双栈），版本号 `v0.2.32`。
- 版本选型：官方 15 个 tag + 3 个维护分支逐个枚举 `.so`，锁定 `v1.2.9`（1.2.10.1 起转 Flutter，用户真机 1.2.13 是 Dart FFI、`Java_*` 符号为 0 不可用）；**所有 Java JNI 版都无 armeabi-v7a**，接受 2 套 ABI。

**落地**：删 `com/vnt/*` 11 类 + 3 套 2.x so → 拷入 `top/wherewego/vnt/jni/*` 14 类（`Vnt.java` 补 `System.loadLibrary`）+ 2 套官方 so（存档 `tools/vnt/artifacts/v1.2.9/`）→ 重写 6 个核心文件（`generateTun` 时序反转、`token`/裸地址/`tcp` 布尔配置、`Vnt.list()→PeerRouteInfo[]`）→ 重写 `VntPages.kt` → 命令三步法与全量文档登记 → `verify_so.py` 适配 1.x（6 符号 / 2 ABI / 4KB 页对齐）。

**经验沉淀**：
- **「官方原生 APK 能连」不能反推「同仓库最新 so 也能连」**——必须先锁定用户实际跑的二进制版本，再核对协议解析源码与官方兼容性声明。
- **架构代际 ≠ 协议代际**：1.x 早期是 Java JNI、后期是 Flutter Dart FFI、2.x 又回到 Java JNI，但包名 / JNI 符号 / 配置模型全不同；「换个 .so」几乎从不成立，要连绑定层一起换。
- **ABI 交集要按「接口 × 协议」二维核对**：有 v7a 的版本要么接口不对（Flutter）、要么协议不对（2.x），没有交集。
- **推翻式重写必须靠改前留档兜底**：台账 §六 逐字固化改前原文 + 未跟踪文件删除清单 + 回滚配方；git 只兜得住已跟踪文件。
- 官方 1.x so 是 **4KB 页对齐**，Android 15+ 16KB 页设备可能加载失败（固有限制，如实登记）。

**仍待真机**：与存量 1.x 客户端互 ping（`token/password/cipherModel/serverEncrypt/finger` 逐项一致）、两套 ABI 加载、冷启动自动组网 / 停止后不自动开始、开关省电对照。详见 `docs/research/vnt-mesh-integration.md` §十三、`docs/dev/vnt-integration-change-ledger.md` §六。

---

## 2026-11-01 · 🔧 v0.2.31 VNT 真机反馈修订里程碑（universal ABI · 协议代际 · 自动组网记忆）

**节点意义**：v0.2.30 上真机后用户提出 4 项修订，并补了一张 **VNT 1.2.13 原生 APK**
（「协议 UDP」单选 + `039039.xyz:31007`）的配置截图，拍板「既然集成最新的 so，就按最新规则实现」。
一条主脉络：**客户端按 v2.0.11 规则收敛**，不降级 so、不加旧协议兼容层。

**v0.2.31 · 根治**：真机点击「开始组网」报错 → 从 MySQL 客户端日志拉到 11 条
`Unknown protocol in server address: udp://039039.xyz:31007`，回源码逐 tag 核对
`parse_server()`（v2.0.2~v2.0.11 一致）确认合法前缀只有 `tcp:// / wss:// / quic:// / dynamic://`、
裸 `host:port` 默认 **TlsTcp**、`ProtocolType` 枚举无 `Udp`；本机实测 31007 端口
TLS 握手 0.01s 即 EOF，判定是 **1.2.x 旧 UDP 服务端 × 2.0.11 新核心的协议代际不匹配**，
而非打包或 so 版本错误 → 纠正误导文案（原写「裸 host:port 默认 UDP」）、保存前白名单校验、
native 前防线、ERROR 状态不再被 `finally.onStopped()` 吞掉、状态卡如实显示
「未连上服务端」橙色警示卡。

**同版 3 项**：① 对齐官方 universal，收录 `arm64-v8a / armeabi-v7a / x86_64` 三套官方 so
（`tools/vnt/verify_so.py` 升级为多 ABI 校验），显式排除官方无 so 的 x86（32 位）；
② 「设置→关于」页根 `Column` 补 `verticalScroll`，修复小屏够不到底部「退出」；
③ 自动组网记忆：开始/停止（及 `vnt_start`/`vnt_stop`）写 `VntMeshPrefs.autoStart`，
`MainActivity.onStart` 一次性自动开始，三道守卫 + 失败不重试。

**关键经验沉淀**：
- **协议代际 ≠ 版本兼容**：官方「原生 APK 能连」不等于「同仓库最新 so 也能连」——
  用户跑的是 1.2.13（旧 UDP 核心），我们集成的是 v2.0.11（`ProtocolType` 已无 `Udp`）。
  排查这类问题必须**先锁定用户实际运行的二进制版本**，再逐 tag 核对解析函数，
  别用「官方能连」反推我们的实现有误。
- **错误提示文案是配置契约的一部分**：一句错误的「裸 host:port 默认 UDP」直接把用户导向
  `udp://` 非法前缀，引发 11 次 native 异常。凡暴露给用户填的协议/格式，必须**以底层解析源码为准**，
  并在保存入口做白名单校验，把晦涩的 native 异常挡在 UI 之外。
- **`catch` 里发的 ERROR 会被 `finally` 覆盖**：服务启动失败时 `finally` 无条件 `onStopped()`
  会冲掉 `onError()` 的文案，用户只看到按钮变回去、永远不知道为什么失败。
  状态机的终态写入必须区分成功/失败路径。
- **ABI universal 要「按官方有 so 的集合」对齐**：官方 4 个 APK = 3 套 ABI 分包 + universal；
  x86（32 位）官方无 so，若不限定会打出「装上了但 VNT 加载不到」的假成功。

---

## 2026-11-01 · 🕸️ v0.2.30 VNT 组网集成里程碑（主页第 5 Tab · JNI 内嵌 · 官方预编译产物 · 三条命令）

**节点意义**：把开源 VNT（虚拟局域网 / SD-WAN）集成进 Bridge，在「快递扫码」之后新增「组网」Tab。
四条脉络：**调研与决策收敛**（三仓库源码实读 + 9 项拍板 + 两轮追问）、**产物路线纠偏**
（原判「必须自编 Rust+NDK」→ 查官方 Release 改为下载预编译 so，本地零安装）、**P1 落地**
（JNI 绑定 + 前台服务 + Compose 页面 + Tab 迁移 + 退出流程）、**P2 命令与全量文档登记**。

**逐版记录**：

- **v0.2.30（本次）**：**根治**「组网能力缺失」——新增 `com/vnt/*.java` 官方绑定（11 个类，包名不可改）、
  `my/bridge/com/vnt/` 五件套（`VntVpnService` / `VntMeshController` / `VntMeshState` /
  `VntMeshPrefs` / `VntConfigBuilder`）、`ui/VntPages.kt`、主页第 5 Tab（含 `TabOrderPrefs` 4→5
  **旧值迁移**）、`AppExit.kill` 显式停服务、`vnt_start/vnt_stop/vnt_status` 三条命令；
  `app/src/main/jniLibs/arm64-v8a/libvnt_jni.so` 直接取官方 v2.0.11 预编译产物并校验 PASS。

**关键经验沉淀**：

1. **「有源码」≠「有产物」**：Java 层 23 个 `native` 声明全是空壳，必须配 `.so`；但**编译不必在本地做**——
   先查上游 Release（官方按 ABI 分发 + sha256），能省掉整套 Rust/NDK 工具链。**本地安装任何程序前必须先经用户同意**，
   下载/复制文件不算安装。
2. **Tab 数量变化必须做迁移**：`isValid()` 硬编码长度时，老用户存的值会被静默回退默认，
   丢掉自定义排序与改名；识别旧值 → 保留原顺序 → 末尾追加新页 id → 回写，是最低成本的兼容。
3. **基础设施不能照抄页面级生命周期**：ESP32/销售/扫码用 `DisposableEffect{start; onDispose{stop}}`，
   组网是常驻连接，必须「前台服务 + 显式开关」，页面只订阅（照 `AudioRelayPage`）。
4. **`getClientList()` 是主动 RPC 且最多阻塞 3 秒**：绝不上主线程；设备上下线底层实时推但
   `RuntimeEvent` 没有对应变体，UI 只能轮询；速率底层只有累计字节数，需自行差分并在
   页面隐藏→显示时**重置采样基准**，否则出现虚假尖峰。
5. **路由红线**：Android `VpnService.Builder.addAddress()` 不自动生成路由，必须显式加虚拟网段，
   且**绝不加 `0.0.0.0/0`**（会劫持整机流量，把 Bridge 自己的长连接卷进隧道）。

> 真机组网联调与省电实测**仍待做**（需 VNTS 实体与多设备环境）。改前留档与回滚配方见
> `docs/dev/vnt-integration-change-ledger.md`；完整调研见 `docs/research/vnt-mesh-integration.md`。

---

## 2026-11-01 · 🧭 v0.2.22→v0.2.29 微信页真机收敛里程碑（五批真机问题 · 进程退出 · 通知跳转根治）

**节点意义**：v0.2.21 微信页上线后，用户在真机上连续五轮反馈（每批 6~9 项），把「能跑」收敛成「能用」。
四条主脉络：**实时链路真正打通**（WS 从未连上的根因）、**真机体验逐批收敛**（分页/未读/通知/返回键/头像）、
**新增进程退出能力**、**根治通知跳转**。方法论上最值钱的三条：**客户端不猜服务端**（发图两条真因在 Agent 端）、
**一次性事件令牌必须配守卫**（两次栽在 `LaunchedEffect`）、**自杀前先停 sticky 服务并回桌面**。
逐版细节见下方各版条目；改前原文/改后/回滚配方见 `docs/dev/` 下同名台账。

### 脉络1 · 实时链路（先修「从未连上」，再谈体验）

- **v0.2.22**：首批 8 项（搜索框高度、通讯录、返回键四级优先级、连接状态误报、分页、进入会话不刷新、
  微信资源释放「退出微信 / 离开即释放」）。
- **v0.2.23**：**WS 从未连上的根因**——OkHttp `HttpUrl` 只支持 http/https，`toHttpUrlOrNull("ws://…")` 恒 null，
  连接卡在 CONNECTING 且无回调；改返回 String 交 `Request.Builder.url(String)`，并补失败回退 DISCONNECTED。
  同批修分页/角标/退出/输入框/滚动/表情/提示音共 9 项。

### 脉络2 · 真机体验五批收敛（v0.2.24 → v0.2.26）

- **v0.2.24**：触底只加载一次（`snapshotFlow` 替代布尔量 `derivedStateOf`）、刷新后列表变少（按已加载条数回拉）、
  未读口径（按模式过滤 + `max(本地累计, 服务端)`）、发送重复、提示音音量滑杆。
- **v0.2.25**：`LaunchedEffect(token)` **重新进入组合时也执行** → 销售页误弹未读 / 退出后误跳，加「已消费守卫」；
  双击「聊天」只滚顶部不进详情；未读跳转非免打扰优先；全局单一通知 id；公众号默认静默；
  去返回箭头 + 返回键双击退出。
- **v0.2.26**：通知与保活常驻通知分离（**不是 id 撞号**，是保活渠道 `IMPORTANCE_HIGH+PRIORITY_MAX` 抢位 → 降为 LOW，
  微信侧独立渠道组 + id 2301）；确认免打扰不提醒（早已实现，补入口兜底）；**撤回**客户端 2s 折叠去重；
  返回键 2 秒改为设置可调（1~5s）；销售页返回键对齐微信；头像首字母压图（`cached(url)` 只在组合时求值一次）。
- **发图两条（跨仓库根治）**：真因在 **Agent 端** `_handle_upload_and_send` 未写 EXIF 去重标志
  （PC 端走的 `send_image` 会写 ⇒ 只有它不重复）。已在真实仓库 `F:\pythonWork\wxhelper\center-server` 打补丁
  并本地提交（`agent/core/agent_client.py`）；客户端应急开关保留但默认关，待 Agent 验证后可删。

### 脉络3 · 进程退出（v0.2.27 → v0.2.28）

- **v0.2.27**：新增 `AppExit.kill` + 通用「切到后台立即结束」（默认关）+ 关于页「退出」。
  顺序是关键：`stopService ×3`（三个 START_STICKY）→ `WechatRuntime.stopAll()` → `finishAffinity()` →
  延迟 300ms → `killProcess + exitProcess`（**有可见 Activity 时直接 kill 会被 AMS 为恢复可见任务而重启**）。
  同时确认「微信离开后立即结束」= 销毁 WS / 60s 心跳 / 重连 Job / OkHttp 池 / 内存数据。
- 边界更正：杀进程前 `stopService` → 服务 `onDestroy` → `ResourceHolder.releaseAll()` 已取消双兜底 Alarm/Job，
  **不需要用户手动关双兜底**；真正还会拉起进程的只剩开机静态广播与无障碍服务绑定。
- **v0.2.28**：补 `cancelUniqueWork("bridge_location_report")`（否则十几分钟后 WorkManager 会新建进程复活）；
  退出只清**运行时登记**、不写任何持久化开关 ⇒ 手动重启后保活照旧全部重新布防。

### 脉络4 · 通知跳转根治（v0.2.29）

- 复现路径：APP 切到主页/销售/设置 → 切到别的 APP → 来通知 → 点通知 → **有时进主页**。三处根因：
  ① 通知 Intent 用 `getLaunchIntentForPackage()`，与 task 的 launcher intent **完全相同**
  （`Intent.filterEquals()` 不比较 extras）⇒ 后台恢复时 AMS 只把 task 带前台、**不回调 `onNewIntent`**，
  deep link 根本没送达；② `exitToHomeToken` 缺「已消费守卫」，Activity 重建时把微信页打回主页；
  ③ 同一会话连续两条通知，`openWechatSession` 同值写入、key 不变 ⇒ 第二次点了没反应。
- 修法：专用 action + `bridge://wechat/session/<wxid>` 唯一 data + `NEW_TASK|CLEAR_TOP|SINGLE_TOP`；
  `exitToHome` 补守卫；改用自增 `openToken` 作 `LaunchedEffect` key；全链路加日志（关键字 `通知跳转`）。

### 脉络5 · 工程与发布链路（贯穿）

- 每版固定动作：台账（**改前逐字留档**）→ 改 → 回填改后/回滚 → `compileDebugKotlin` → 提交 → 打 tag → CI →
  APK 同步 `server/data/updates/`（走 check_update）。
- `chore` 提交（7fc93b2 / e7eef04 / 33ec1dd / 1b6a954）：每版同步 `update.json` 包清单。
- `de28c8a`：发布链路文档补三个致命坑（含 `release.py` 重跑会重复 bump）。
- **v0.2.28 踩坑**：`tools/release/api_push.py` 的 `PUSH_BASE=HEAD~1` **只推最后一个提交的 diff** ⇒
  连续多次本地提交必须用 `HEAD~N`，且推完**必须校验远端文件内容**（不能只看 CI 绿）。

### 关键经验沉淀

1. **通知 PendingIntent 不要复用 launcher intent**：`getLaunchIntentForPackage()` 的
   `ACTION_MAIN+CATEGORY_LAUNCHER` 与 task base intent 相同（extras 不参与比较），从后台恢复时 AMS 不回调
   `onNewIntent` ⇒ 用专用 action + 唯一 data，并保留 `SINGLE_TOP`。
2. **`LaunchedEffect(key)` 重新进入组合时也执行**：凡「一次性事件令牌」都要配「已消费守卫」
   （本项目两栽：`jumpUnreadToken`、`exitToHomeToken`）；且 key 用**值**会漏掉同值重复事件 ⇒ 用**自增令牌**。
3. **客户端不猜服务端**：「某端表现正常」只证明**那条路径**正常（PC `send_image` vs 手机 `upload_and_send`），
   定位必先比端点；在客户端折叠「疑似双写」是补丁不是根治。
4. **自杀会被复活**：START_STICKY 服务要显式 `stopService`；有可见 Activity 时 `killProcess` 会被 AMS 重启
   ⇒ 先 `finishAffinity()` 再延迟杀；登记在系统里的 WorkManager 任务要一并取消。
5. **通知展示位置由渠道 importance 决定，与前台服务存活无关**：改 importance 只影响展示，不影响保活。
6. **OkHttp 不支持 `ws://`**：`toHttpUrlOrNull("ws://…")` 恒 null 且静默失败，WS 地址必须以 String 交给 `url(String)`。
7. **推送后必须校验远端文件内容**：CI 绿 ≠ 代码上去了（diff 基线取错会漏提交）。

## 2026-11-01 · 🔧 v0.2.28 进程退出补强（取消 WorkManager 兜底 + 说明更正）

- **补强**：`AppExit.kill` 增加 `cancelUniqueWork(ReportManager.WORK_NAME)`。该周期任务登记在系统里，
  不取消的话会在 ≥15 分钟后新建进程执行 Worker，APP 会自己「复活」；下次冷启动 `applyConfig` 自动重排，功能不丢。
- **更正说明**：双兜底无需手动关（`stopService` → `onDestroy` → `releaseAll` 已取消 Alarm/Job）。
- **边界澄清**：退出只清**运行时登记**，不写任何持久化开关 ⇒ 手动重新启动后保活照旧全部重新布防。

## 2026-11-01 · 🐞 v0.2.29 通知点击「有时落到主页」（根治）

**节点意义**：用户复现路径明确（APP 切到主页/销售/设置 → 切到别的 APP → 来通知 → 点通知 → 有时进主页）。
排查出一个**平台级坑**和两个**Compose effect 坑**。
台账（改前/改后/回滚配方、真机验证方法）：`docs/dev/wechat-notification-jump-ledger-v0.2.29.md`。

- **① 通知 Intent 不能复用 launcher Intent（根治，平台级）**：`getLaunchIntentForPackage()` 返回的
  `ACTION_MAIN + CATEGORY_LAUNCHER` 与 task 的 base intent **完全相同**（`Intent.filterEquals()`
  不比较 extras），APP 从后台恢复时 AMS 只把 task 带前台、**不回调 `onNewIntent`** ⇒ deep link
  根本没送达、UI 停在原页面；冷启动走 `onCreate` 则必然送达 ⇒ 这正是「有时行有时不行」。
  改为显式 `Intent(ctx, MainActivity::class)` + 专用 action + `bridge://wechat/session/<wxid>` 唯一 data。
- **② `exitToHomeToken` 缺「已消费守卫」**：`LaunchedEffect(key)` **重新进入组合时也执行**，
  Activity 重建时会重放一次，把 pending 分支刚切好的 `selectedBottom=1` 打回 `0` 并清空会话。
  补守卫（与 v0.2.25 的 `jumpUnreadToken` 同款）。
- **③ 同一会话连续两条通知 ⇒ 第二次点了没反应**：`openWechatSession` 同值写入（State 不变、
  不重组），`LaunchedEffect` 的 key 也不变 ⇒ 不重启。改用自增 `openToken` 作 key，并强制 `subTab=0`。
- **可观测性**：全链路加日志（`通知跳转 → onCreate / onNewIntent / UI 消费 / 打开会话`），
  缺哪一条就定位到哪一段。

## 2026-11-01 · ✨ v0.2.27 进程退出能力（切后台即结束 / 关于页「退出」）

**节点意义**：用户要求「能主动把 APP 整个杀掉」。核心坑是**自杀会被系统复活**——三个服务是
START_STICKY、且**有可见 Activity 时 killProcess，AMS 会为恢复可见任务而重启进程**，
故固定顺序 `stopService ×3 → finishAffinity → 延迟 300ms → killProcess + exitProcess`。
台账（改前/改后/回滚配方）：`docs/dev/app-exit-ledger-v0.2.27.md`。

- **① 确认「微信离开后立即结束」**：开关打开后离开微信页即销毁 WS 连接、60s 心跳、重连 Job、
  OkHttp 连接池/线程池、语音、内存数据（唯一未注销的是 NetworkCallback，有 `stopped` 守卫兜住，本次不动）。
- **② 通用 →「切到后台立即结束」**（默认关）：`AppExit` + `AppExitPrefs`，用
  `ActivityLifecycleCallbacks` 计数判定后台（不引 `lifecycle-process`，且它 ON_STOP 有 700ms 延迟）。
  **熄屏/锁屏也会触发**（Android 会 stop 前台 Activity），已在设置项说明写明。
- **③ 关于 →「退出」**：检查更新下方红色按钮 + 二次确认，走同一个 `AppExit.kill`。
- **边界（改后更正）**：原以为杀进程后双兜底会把 APP 拉回来，**核对代码后不成立**——
  `stopService` → 服务 `onDestroy` → `ResourceHolder.releaseAll()` 会 `cancelAlarm` + `cancelJob`，
  两个 15 分钟兜底随服务一起取消。真正还会复活进程的只有三条：开机静态广播（关「开机自启」）、
  WorkManager 位置上报兜底（v0.2.27 起 kill 时 `cancelUniqueWork` 取消，下次冷启动自动重排）、
  已开启的无障碍服务被系统绑定（只能去系统设置关）。

## 2026-11-01 · 🐞 v0.2.26 微信页第五批真机问题修复（6 项）

**节点意义**：v0.2.25 装上真机后用户再反馈 6 项。两条最值得记：**①「发图两条」的真凶定位到了 Agent 端**
（`upload_and_send` 路径没写 EXIF 去重标志，而 PC 客户端走的 `send_image` 会写 ⇒ 只有它不重复），
v0.2.25 的客户端折叠规则因此**撤回**（属「在客户端猜服务端」，可能误伤且不可靠）；
**②通知混在一起**不是 id 撞号，而是保活常驻渠道 `IMPORTANCE_HIGH + PRIORITY_MAX` 抢位，
降级为 LOW 后消息通知自然独立（前台服务的存活与通知重要性无关）。
台账（改前/改后/回滚配方）：`docs/dev/wechat-fix-ledger-v0.2.26.md`。

- **① 微信消息通知与保活常驻通知分离**：微信通知 id 2101→**2301**（2101 与 `MediaCaptureService` 撞号）、
  渠道升 `_v3` 并归入独立渠道组、开提示音时重要性提到 **IMPORTANCE_HIGH**、显式 `setGroup` 防折叠；
  对侧 `KeepAliveService` 渠道降为 **IMPORTANCE_LOW**（`keep_alive_channel_v2`）。**根治**。
- **② 免打扰会话**：结论是**早已实现**（`onIncomingMessage` 里 `if (isSelf || muted) return` 在
  `remind()` 之前），本次只在 `remind()` 入口补一道 `session.isMuted` 兜底 + 日志，防后续改动绕过。
- **③ 撤回 v0.2.25 的客户端折叠**：`wechatDedupe(foldSent = false)`，折叠改为设置项
  「自家发送去重（服务端双写兜底）」**默认关**；真实修法在 Agent 端（台账 §3 附补丁）。
- **④ 返回键窗口不再硬编码**：新增 `ui/BackPressPrefs`（`ui_prefs`），设置 → 通用 → 返回键
  两个滑杆（1~5 秒，默认 2 秒），分别管「再按一次返回主页」与「再按一次返回退出 Bridge」。
- **⑤ 销售页返回键与微信对齐**：`SalesPage` 新增 `onExitToHome`，在最前注册 `BackHandler`
  （Compose 后进先出 ⇒ 优先级最低，阅读模式/浮层仍优先接管），舍弃「第 1 次显示底部工具栏」。
- **⑥ 头像上叠着昵称首字**：`WechatAvatar` 用 `WechatImageLoader.cached(url)` 判断是否画首字，
  而该判断只在组合时求值一次、图片异步加载完成不会触发重组 ⇒ 首字一直压在图上。
  改为组件自持 `bmp` 状态，`bmp == null` 才画首字。**根治**。

**关键经验沉淀**：
- **「某端表现正常」不等于「服务端没问题」**：PC 客户端发图不重复，是因为它走 `send_image`
  （写 EXIF 标志）；手机端被迫走 `upload_and_send`（无标志）——**同一现象的两条不同代码路径**，
  定位时必须先比端点，再下结论。
- **客户端猜服务端的兜底要有退出条件**：时间窗折叠这类启发式既可能误伤（2 秒内连发不同图），
  也不可靠（数据库监控有轮询延迟），应做成可关闭，并在找到根因后删除。
- **常驻前台服务通知不需要高优先级**：`startForeground` 之后 importance 只影响展示位置；
  把它降到 LOW 是让业务通知「独立显示」成本最低的办法。

---

## 2026-11-01 · 🐞 v0.2.25 微信页第四批真机问题修复（8 项）

**节点意义**：v0.2.24 装上真机后用户再反馈 8 项。最要害的一条是 **`LaunchedEffect(令牌)` 在首次进入
组合时也会执行**——从别的页切回微信页 = 重新组合，令牌还是上次双击留下的非 0 值 ⇒ 平白弹
「没有未读会话」（没未读时）或直接跳进会话详情（有未读时）。它同时解释了问题 1 与 5。
台账（改前/改后/回滚配方）：`docs/dev/wechat-fix-ledger-v0.2.25.md`。

- **① 从其它页（销售）进微信会弹「没有未读会话」**：跳转 effect 改为**已消费令牌守卫**
  （`consumedJumpToken` 以当前值初始化，只有令牌真变了才动作）。
- **② 双击「聊天」不再进详情**：只把目标会话**滚到列表顶部**（`LazyListState` 提升到页面级）。
- **③ 未读跳转优先级**：新增 `WechatUiState.unreadJumpTargets` = **非免打扰未读（按列表顺序）
  + 免打扰未读（按列表顺序）**，每次双击递进一条、到尾回绕（例：第 2 → 第 4 → 第 3 条）。
- **④ 通知只保留一条**：`WechatNotifier` 改**全局单一 id**（`NOTIFICATION_ID=2101`），
  后到的消息直接顶替前一条，`setNumber` 显示累计未读、`setOnlyAlertOnce` 防连环响动。
- **⑤ 退出微信后再进入落到会话详情**：同 ① 的令牌守卫（真凶不是 `openWechatSession` 残留）。
- **⑥ 发一张图本端显示两条**：客户端确认只发一次，是服务端/agent 对同一次发送写了两条记录。
  参考仓库不含消息表 INSERT，无法从服务端根治 ⇒ 客户端兜底 `wechatDedupe()`：
  同会话 + **双方都是自己发的** + 同 `msgType` + `|Δts| ≤ 2s` ⇒ 保留后到的（id 更大）。
  应用于首次加载 / 增量合并 / afterSend / 翻页四处。
- **⑦ 公众号默认静默**：新增开关「公众号消息提醒」（**默认关**，照参考项目 web/PC/外部端口径）——
  关时公众号消息照常入库、更新列表与未读，但**不通知、不响铃**。
- **⑧ 去掉左下角返回箭头**（那叫**底部导航栏 / Bottom Navigation Bar**，APP 主导航）：
  主界面按返回键 → 第 1 次冒泡「再按一次返回主页」，2 秒内第 2 次 → 回主页。
  返回键链改为**先注册①主界面回主页（最低优先级），后注册②表情③详情④子 Tab**（Compose BackHandler 后进先出）。

---

## 2026-11-01 · 🐞 v0.2.24 微信页第三批真机问题修复（6 项，分页/未读口径/发送重复）

**节点意义**：v0.2.23 装上真机后用户再反馈 6 项。三类根因：①**布尔量边沿触发**导致触底加载只生效一次；
②**未读总数未按模式过滤 + 刷新覆盖未读**（照参考前端 `stores/session.ts` 口径修正）；
③**发送后本地占位气泡与服务端真实消息各算一条**。
台账（改前/改后/回滚配方）：`docs/dev/wechat-fix-ledger-v0.2.24.md`。

- **① 触底加载只生效一次**：`derivedStateOf` 布尔量 + `LaunchedEffect(布尔量)` 只在 false→true **边沿**触发，
  加载完成后若用户仍在底部（或该页全是重复项、列表长度没变），布尔量不再跳变 ⇒ 再也不加载。
  改为 `snapshotFlow { listState.layoutInfo }` 订阅（每次滚动/布局都发射，可重复触发）；
  并补上「整页 added==0 ⇒ 判定已到底」，避免同一 offset 反复请求却永远不出新内容。
- **② 有新消息时列表变少**：`refreshSessions()` 每次都拉 `limit=50, offset=0` 并**整体覆盖**，
  用户翻到第 3 页后来一条消息就缩回 50 条。改为按已加载条数取回（`max(50, 当前条数)`，上限 500）。
- **③ Tab 角标 54、列表无角标**：未读总数对**全部会话**求和，而列表只渲染当前模式（好友/公众号）的会话。
  照参考前端 `totalUnreadCount` 改为**只统计当前模式的非免打扰会话**；
  且 `setSessions` 未读取 `max(本地累计, 服务端)`——服务端 `unread_count` 是**客户端写回**的
  （服务端收到新消息不自增），直接覆盖会把进页面时看到的角标抹成 0。
- **④ 退出微信后再进入直接进聊天详情**：`openWechatSession` 是 `rememberSaveable`，
  退出只切了 Tab 没清旧 wxid。观察 `exitToHomeToken` 时一并置 null。
- **⑤ 发一张图出现两条**：占位气泡 key 是 `msgId="" + id=0`，服务端真实消息带真实 `msg_id` ⇒
  被判成新消息再追加一条（一条「[文件] xxx」+ 一条真实图片）。改为发送成功后**轮询等服务端落库**
  （8 × 500ms），拿到真实消息就展示它；超时才退回占位气泡。
- **⑥ 提示音电平**：音源实测已是 0 dBFS 满幅、SoundPool 系数 1.0（App 侧上限）；
  缺的是可调项——照快递扫码 `ScanFeedback`/`ScanPrefs.volume` 加「提示音音量」滑杆 + 试听按钮，
  默认 100%（拉满），实际音量 = 本系数 × 系统媒体音量。

---

## 2026-11-01 · 🐞 v0.2.23 微信页第二批真机问题修复（9 项，含一个「从未连上」的根因）

**节点意义**：v0.2.22 装上真机后用户又反馈 9 项。其中 **WS 从未连接过**是根因级 bug——
一次修复同时解决了「实时消息不刷新 / 不弹通知 / 不响提示音」三个现象（问题 1、3、9 同源）。
台账（改前/改后/回滚配方）：`docs/dev/wechat-fix-ledger-v0.2.23.md`。

- **① WS 地址永远推导失败（根治，问题 1/3/9 同源）**：`WechatWsClient.toWsUrl()` 拼出 `ws://…` 后
  直接调 OkHttp 的 `toHttpUrlOrNull()`，而 **OkHttp 的 `HttpUrl` 只支持 http/https**
  （jar 里 `HttpUrl.class` 搜不到 `wss`，只有 `Request$Builder` 有 `ws→http` 静默转换）→ **恒为 null**
  → `connect()` 首行 return false，**从未发起过握手**；且无任何回调，状态永远卡在 CONNECTING
  （连 2s 重连循环都进不去）。改为**返回字符串**交给 `Request.Builder.url(String)` 由 OkHttp 内部转换；
  并发起失败时把状态打回 DISCONNECTED（不再假装在连接）。
- **② 会话/通讯录分页 + 「已经加载全部」**：原先一次性拉 200 条会话 / 100 条联系人，**之后滑动不再请求**，
  也没有终点提示。改为 50 条一页、滑到接近底部追加（`loadMoreSessions` / `loadMoreContacts`），
  底部状态条区分「加载中 / 滑动加载更多 / **已经加载全部 · 共 N 条**」。
- **③ 未读角标 + 双击跳未读**：会话行头像**右上角**补 `BadgedBox` 未读角标（免打扰灰点）；
  新增 `tabClickable`（400ms 内连击判定），双击页内「聊天」Tab 或底部「微信」Tab →
  跳到最新一条未读会话并播「叮一声」（照参考 PC 客户端的跳未读交互）。
- **④ 退出微信回主页**：原来只释放资源、仍停在微信页。`logout()` 现在自增 `exitToHomeToken`，
  MainScreen 观察后切到「主页」Tab。
- **⑤ 聊天输入框高度（补漏）**：v0.2.22 只改了两处搜索框，漏了聊天输入框（仍是
  `OutlinedTextField` + `heightIn(min=36.dp)`，被 M3 的 56dp 最小高度顶住）。新增
  `WechatChatInputField`（BasicTextField 自绘，36dp）替换。
- **⑥ 发送后自动滚到底部**：发送文本/文件成功后 `listState.animateScrollToItem(messages.lastIndex)`。
- **⑦ 表情全集（148 个）**：新增 `wechat/WechatEmoji.kt`，从参考项目
  `pc-client/gui/utils/emoji_data.py`（web 端 `emoji.ts` 同源）1:1 生成；面板改为可滚动 8 列网格；
  并照前端 `replaceEmojiCodes` 在消息/会话摘要渲染时把 `[微笑]` 这类代码**渲染成 emoji**。
- **⑧ 提示音（照 PC 客户端）**：原先播系统默认通知铃声（多数 ROM 上是「无」⇒ 完全无声）。
  改为 SoundPool 播放自带音源 `res/raw/wechat_msg.wav`（= PC 端 `MSN消息.wav`），
  跳未读播 `wechat_jump.wav`（= `叮一声.wav`）；**通知渠道改为静音**（`_v2` 换 id 规避渠道属性不可变），
  避免「通知声 + 自播声」双响。
- **⑨ 通知**：随 ① 修复后 `onIncomingMessage` 正常回调，通知与提示音链路才真正被触发。

### 关键经验沉淀

- **「连接状态显示异常」要优先怀疑地址推导，而不是服务端**：本次设置页已经打印了
  「地址无效，无法推导 WS 地址」，但被当成显示瑕疵；真相是 WS **一次都没连过**。
  **结论：状态文案里的「无效/失败」是硬信号，不是文案问题。**
- **OkHttp 用 ws 只认 `Request.Builder.url(String)`**：`HttpUrl` 与 `toHttpUrlOrNull()` 不支持 ws/wss，
  任何「先拼 ws 再 toHttpUrl」的写法都会静默返回 null。
- **连接发起失败必须显式回退状态**：没有回调 ⇒ 状态机卡死 ⇒ 连重连都不会触发；
  凡是「发起即失败」的路径都要自己把状态置回 DISCONNECTED。
- **分页要给终点提示**：没有「已经加载全部」时，用户无法区分「到顶了」和「卡住了」，
  会把正常行为报成 bug。

---

## 2026-11-01 · 🐞 v0.2.22 微信页首批真机问题修复（8 项，用户逐条反馈）

**节点意义**：v0.2.21 首次装上真机后，用户逐条反馈了 8 类问题。本里程碑按「一个一个解决」全部修复，
其中**消息顺序反向**是根因级 bug（一次修复同时解决「点进会话看不到最新消息」和「下滑不加载更多」两个现象）。

- **① 搜索框高度（全项目统一）**：微信页两个搜索框原本用 `OutlinedTextField` + `heightIn(min=34.dp)`，
  M3 的 OutlinedTextField 自带 **minHeight 56dp** 且 contentPadding 上下各 16dp，`heightIn(min)` 压不下去
  （最小尺寸约束优先），于是比右侧「好友」按钮高一大截。**复用销售页 v0.2.19 已验证的解法**：
  改用 `BasicTextField` 自绘边框，新增 `WechatSearchField` 统一组件 + `WechatFieldHeight = 32.dp`，
  搜索框与同行按钮高度严格一致。
- **② 通讯录「暂无联系人」**：`refreshContacts()` 带 `account_wxid` 过滤，而 contacts 表里的
  account_wxid 未必回填完整 → 永远空列表。改为**空结果时回退不带账号再拉一次全局联系人**。
- **③ 返回键四级优先级链（新增 BackHandler）**：微信页此前**完全没有** BackHandler，返回键只能靠左上角箭头。
  现按 ①收起表情面板 → ②聊天详情返回会话列表 → ③页内 Tab（通讯录/实例/工具箱/设置）切回聊天
  → ④交给外层切换底部主导航栏显隐。**④ 是最低优先级**（用户拍板：「显示/隐藏底部工具栏最高级应该是最低级的」）。
  表情面板状态为此提升到 `WechatPage` 页面级。
- **④ 聊天详情返回键**：同上 ②，不必非得点左上角返回箭头。
- **⑤ 设置页连接状态误报**：原先只判 `CONNECTED`，其余一律显示「未连接」，于是 REST 已能拉到聊天内容、
  但 WS 仍在 CONNECTING 时用户看到「未连接」以为是 bug。现细分三态，并**新增显示实际 WS 端点**
  （`WechatRuntime.wsEndpoint()`），便于排查「REST 通但 WS 连不上」。
- **⑥ ⑦ 消息顺序反向（根因）**：服务端 SQL 是 `ORDER BY timestamp DESC, id DESC`（**最新在前**），
  而聊天面板按微信习惯「最新在底部」渲染，两者相反 → 进入会话滚到底部看到的其实是最早的消息。
  修复：加载后 `asReversed()` 转升序；分页 `offset` 越大约早，取回后同样反转插入顶部并保持视口不跳；
  **新增滚到顶部自动加载更早**（原先只有手动按钮）；新增 `messageVersion` 让会话内收到新消息时
  增量合并（原先「正看着该会话就 return」，只更新会话摘要、详情列表不动）。
- **⑧ 退出微信 + 离开即释放**：
  · 微信页设置新增「退出微信」（二次确认）：释放 WS 连接、HTTP 连接池与线程池、语音、内存数据，
    与销售/智能控制/快递扫码的 `stop()` 彻底释放模式一致；再次进入自动重连。
  · 主页 设置→保活 新增开关「微信离开后立即结束」：打开后微信连接从**进程级常驻**降级为**页面级**，
    离开微信页立即释放（代价：离开期间收不到消息）；关闭（默认）保持常驻以保证实时收消息。
  · 内部：`WechatRuntime.stopAll()` + `stopped` 标志，并确保**已释放时不被重连机制/网络回调撤销**。

---

## 2026-11-01 · ⚡ 心跳放宽与去冗余（Bridge 主 WS 20s→60s、微信 15s→60s、双端相位对齐）

**节点意义**：v0.2.21 微信集成后进程级长连接增至 2 条、且各自开了「应用层 + 传输层」双层心跳，
无线唤醒错相叠加约 600 次/小时。本里程碑把 heartbeat 全项目盘了一遍并把进程级唤醒压到约 60 次/小时。

- **全项目心跳台账化（新 SSOT）**：新增 `docs/dev/heartbeat-inventory.md`，把 5 条长连接的心跳/传输 ping/
  判死/重连、生命周期证据、周期硬约束、耗电量级模型、实测方法、保活三锁语义全部落到一处，并在 `docs/INDEX.md` 登记。
- **纠正一条错误结论**：此前记的「微信心跳放宽需服务端同步调 Pong 超时」是错的——center-server 的 WS 主循环
  `while True: await websocket.receive_text()` **没有读超时**，唯一约束是 `CLIENT_HEARTBEAT_TIMEOUT=300`，
  故 15s/30s/60s/120s 全部合法且服务端零改动。真正卡上限的是运营商 NAT 空闲超时。
- **去双层冗余（根治）**：微信 WS 移除 OkHttp `pingInterval(20s)`。关键证据是 WS 协议 ping 帧由 uvicorn
  在协议层自动回 pong、**传不到 ASGI 应用层**，不刷新 center-server 的 `last_ping`（`api/routes/client.py:635`）——
  所以该保留的是应用层 ping，而非传输层那个。
- **修掉一个会静默停跳的缺陷**：`WechatWsClient.sendPing()` 原写法 `if (!send(...)) return`，
  发送失败时 `heartbeat` 已被 `removeCallbacks` 且不再重排 → 心跳永久停止。改前有传输层 ping 掩盖，
  去冗余后必须修（改为无论成败都重排下一栅格）。
- **相位对齐（新增能力）**：新增 `WsConfig.delayToNextGrid()`，Bridge 主 WS 与微信 WS 的 ping 统一落在
  Unix 毫秒时间的 60s 整数倍，共用一次无线唤醒；每次按当前时间重算，可自我纠正漂移。
- **服务端同步放宽**：`server/config.yaml` 与 `config.py` 的 `heartbeat.interval` 20→60、
  `server_read_timeout` 45→150（保留 2.5 倍余量）；`tests/test_config.py` 断言同步更新（5 passed）。
  用户已确认**不需考虑版本兼容**（大版本强制升级 + 服务端同步）。
- **顺带零风险优化**：`SilentPlayer.nextFrame()` 由每 tick `new ByteArray(1920)` 改为复用缓冲区，
  消除约 96 KB/s（≈8.3 GB/天）的短命对象分配。**tick 间隔未动**（仍 20ms）——见下条经验。

**关键经验沉淀**：
- **耗电结论完全取决于网络类型**：单次孤立无线唤醒 LTE ≈ 2.5 J、WiFi ≈ 0.05–0.3 J。
  **WiFi 常驻下把 15s 放宽到 60s 只省约 10–100 mAh/天（0.2%–2%），基本无意义**；只有移动数据下间隔才是关键变量。
- **合并/对齐心跳的收益大于放宽间隔**：3 个计时器错相 600 次/小时 → 对齐后 60 次/小时（−90%），且零可靠性损失。
- **WifiLock 在 Android 14+ 已经失效**：`WIFI_MODE_FULL_HIGH_PERF` 于 API 34 废弃并被平台自动替换为
  `WIFI_MODE_FULL_LOW_LATENCY`，后者仅在「已连 AP + 屏幕亮 + App 前台」生效 ⇒ 后台灭屏场景下这把锁是 no-op。
- **WakeLock 只管"CPU 睡不睡"，不管"能不能联网"**：入站包由射频固件唤醒 AP，下行推送仍可达；
  但取消后 CPU suspend 会让主动心跳发不出 → NAT 过期 → **连接静默半死（自认在线、收不到、且不知道）**；
  能否收包取决于 Doze 与电池白名单，而非 WakeLock（持锁反而顺带挡住了 Doze）。
- **SilentPlayer 调 tick 收益有限**：AudioFlinger mixer 按 HAL 周期自己跑、与写入 cadence 无关，
  音频通路常开（15–50 mA）占其成本 75–90% 且调 tick 省不掉；调 tick 最多省 10–25%。
  且**单独改 TICK_MS 会 underrun**（缓冲区 80ms、每 tick 仅写 20ms 音频），必须联动放大 FRAME_SAMPLES 与 bufferBytes。
- **改前状态必须逐字留档**：本次按新约定在 `heartbeat-inventory.md` §8 先固化改前原文（含 git 兜不住的
  未跟踪文件 `WechatWsClient.kt`），再动手，改后回填，附回滚配方与回滚触发信号。

---

## 2026-11-01 · 💬 v0.2.21 微信页集成里程碑（center-server 前端吞并 + 进程级常驻连接）

**节点意义**：把参考项目 `references/center-server/web-frontend`（Vue3 远程控制面板）的能力搬进 Bridge，
在**主页与销售之间**新增底部导航「微信」页（沉浸 + 页内底部二级 Tab）；客户端直连中心服务器（参考服务端零改动）。
辅线是**实时性架构**：与销售页/智能控制的「页面级连接」不同，微信要求离开页面也能收到消息并通知，
因此连接抬到进程级常驻。

### 脉络1 · 实时收消息（本功能与其它集成最大的不同）

- **v0.2.21**：`WechatRuntime` 进程级单例持连接（App 启动即连、**常开不设关闭开关**）；页面只订阅/退订，
  退出不断连。进程存活复用既有 `KeepAliveService` 常驻 FGS + 电池白名单 + 开机自启 + 双兜底，
  **不新增前台服务**（避免触碰 `docs/dev/crash-ledger.md` §5 崩溃高危面）→ 根治「离开页面就收不到」的根因。
- 断线感知三重：心跳 15s / Pong 60s / OkHttp ping 20s + **网络恢复即刻重连**（不等超时）；重连固定 2s（照参考项目，不做指数退避）；
  重连成功后拉 `unread_total` 校准，防断线期间漏计。

### 脉络2 · 契约实锤（避免凭空想象）

- 会话列表**没有账号维度**（服务端 SQL 与前端 `SessionItem` 均无 `account_wxid`）→ 全局不过滤；账号上下文只用于发送。
- 手机端发送只能走 multipart `wechat/upload_and_send`：`send_image/send_file/send_video` 的参数是**服务器文件路径**。
- 附件字段：图片 `thumb_path`/`image_path`、视频 `movie_cover`/`movie_path`、语音 `voice_path`+`duration`、文件 `path`、
  表情 `emoji_object`、位置 `map_object`/`poiname`/`coordinate`。
- **语音发送不做**：`wechat/upload_and_send_voice` 服务端是空实现（注释「微信DLL不支持发送语音…直接返回成功」），
  加了就是假功能。

### 脉络3 · 取舍（照 Bridge 现状）

- 参考 `utils/keepAlive.ts`（H5+ 通知栏/CPU·WiFi 锁/蜂鸣/隐藏最近任务）**整段不移植**，Bridge 已有 `core-keepalive`。
- 工具箱**只占位**（与 Bridge 现有命令重复的拍照/流式录音录像/短信/GPS 不做）。
- 不引 Coil/Glide：自实现 `WechatImageLoader`（OkHttp + LruCache + 采样解码），附件需带 token/Bearer。
- 通知 id **2101+**（`NotificationPoster` 与 `KeepAliveService` 都占用 2001，复用会顶掉保活前台通知）。

### 待办（遗留）

- **真机验证**：需可用的中心服务器地址与 API Key；无微信/Agent 实体环境，测试由用户手动。
- 心跳 15s 的耗电需实测评估（若要放宽到 30s，服务端 Pong 超时必须同步调整）。

## 2026-10-31 · 🛒 v0.2.09 销售页集成里程碑（售后管理系统吞并 + 沉浸导航）

**节点意义**：把参考项目 `references/SalesRecordRemote`（售后管理系统）的**客户端功能**完整移植进 Bridge，
在主页与设置之间新增底部导航「销售」页，客户端直连参考服务器（Bridge 服务端零改动）；
辅线是移动端沉浸导航适配（销售表格多列需要更多横向空间）。

### 脉络1 · 销售页功能移植（客户端直连参考服务器）

- **调研与原型先行**：通读参考项目三端（FastAPI 后端 + Vue3 前端 + uniapp H5Plus 打包产物），
  产出集成调研 `docs/research/salesrecord-remote-integration.md` 与可交互原型
  `assets/design/ui-mockup-sales-page.html`，经用户核验后落地。
- **数据层自研**：新增独立 `app/.../sales/` 包——`SalesModels`（15 列模型 + 角色权限 admin/manager/operator
  + 列配置）、`SalesPrefs`（登录态/token/服务器地址/产品类型/列配置持久化）、
  `SalesApiClient`（OkHttp 直连，Bearer 鉴权 + 409 强登 + 智能填充 + 物流查询）、
  `SalesWsClient`（心跳 30s/判死 60s/重连 3s + 编辑锁 + 他人操作通知 + 强制下线）、
  `SalesState`/`SalesController`（状态容器 + 业务编排）。
- **UI 复刻**：`ui/SalesPages.kt` 复刻登录/产品切换/搜索筛选/表格/双击单元格编辑/长按行菜单/
  签收取件切换/物流查询与智能提示/新增（智能自动填充）/列配置/导出/阅读模式/权限差异。
- **移动适配**：表格移动端默认 4 列、阅读模式 5 列；双击=编辑、长按=行菜单（参考 APK 未实现长按，
  Bridge 补做）；阅读模式进入锁横屏/退出恢复原方向；REF- 电话前缀仅展示剥离；编辑锁义务按次释放。

### 脉络2 · 沉浸导航（销售页专属，不影响现有页面）

- 底部导航由「主页·设置」扩为「主页·销售·设置」，销售页进入即隐藏底部导航、表格区自动增高；
- 销售页顶栏与登录页提供「返回导航」，点击仅恢复导航、不退出销售页、不清空产品类型/筛选/分页/表格数据；
- 再次点击「销售」重新沉浸；主页 4 页面排序（TabOrder id 0..3）与设置页逻辑零改动；
- 返回键：销售页沉浸时走「再按一次退出」，导航已恢复时按返回重新沉浸。

### 关键经验沉淀

- **参考项目只读，移植自成体系**：`references/` 全程零改动；Vue 源码做业务依据、
  APK 打包产物做移动行为校准；移植用 Kotlin/Compose 复刻语义而非照搬 Web 技术，避免影响 Bridge 保活/权限体系。
- **语言差异是 bug 高发点**：表格横向滚动/双击与长按手势分层/409 强登文案/编辑锁释放路径，
  均需在移植时显式处理而非假设等价。
- **大功能分层推进、逐层编译**：先数据层（编译通过）→ UI 层（编译通过）→ 导航接入（编译通过），
  每步 `compileDebugKotlin` 兜底，避免一次性大改引入难定位问题。

### 脉络3 · 表格空白修复（v0.2.10→v0.2.17，约 10 轮排查）

- **v0.2.10 竞态根因（第一层）**：进入销售页 `enterPage` 并发触发 `refreshMe`（`GET /auth/me`）
  与 `refreshAll`（拉列表）。`refreshMe` 复用 `loginSuccess` 把 `records` 清空为 `emptyList`；
  当 `me` 比列表晚返回时，刚填充的记录被清空 → 表格空白。修复：新增 `SalesState.refreshUser`
  （只更新 user/登录态/产品类型，不清列表），`refreshMe` 改用它。
- **v0.2.11~v0.2.12 数据层定位**：加诊断日志确认「loadList 成功 total=1018 records=100」数据已进 state，
  ADB 截图 + uiautomator dump 铁证表格数据区零节点（表头、分页栏正常）。曾误判为 LazyColumn 在
  horizontalScroll 内测不出有界视口，改普通 `Column+verticalScroll+horizontalScroll`（仍是补丁）。
- **v0.2.13~v0.2.14 视口塌缩**：数据体 `fillMaxHeight`/`matchParentSize` 在 horizontalScroll 容器内
  高度测出≈0，LazyColumn 只 compose 1 个 item（id 固定 1052）且不绘制（仍是补丁）。
- **v0.2.15~v0.2.16 高度链诊断**：四处 `onGloballyPositioned` 打印整条高度链，
  锁定 `数据体 Box(weight) h=0`。
- **v0.2.17 真凶（根治）**：表头 Row 用 `heightIn(min=44.dp)`（只有 min 无 max）+ 内部
  `Row(fillMaxHeight)` + 每列 `Column(fillMaxHeight)`，在 Column 测量时把表头撑满整个剩余空间，
  `weight(1f)` 的数据体分到 0。修复：表头 Row 改固定 `height(44.dp)`，数据体正确分到高度，100 行正常显示。

### 脉络4 · 交互与省电收尾（v0.2.18→v0.2.20）

- **v0.2.18 四项优化**：①返回键适配——销售页沉浸态按返回=点左上角退回箭头（显示底部导航栏），
  再按=隐藏导航栏（重新沉浸），替代原「再按一次退出」；②搜索框高度调低；③分页栏「每页」防换行
  （换行会撑高分页栏挤占表格高度）；④删除设置→通用中的纯占位符（深色模式/消息免打扰/语言/清理缓存）。
- **v0.2.19 对照参考项目修正**：搜索框弃用 OutlinedTextField（默认 minHeight 56dp + contentPadding
  上下 16dp，height(36dp) 硬压导致文字垂直裁剪），改 `BasicTextField` 自绘边框（对照 `.search-row input`
  height 32px/padding 0 10px）；分页栏 TextButton 默认 contentPadding 左右 12dp + minWidth 58dp 太宽，
  把「100/页」挤出屏幕，压缩到左右 4dp、字号 12sp（对照 `.pager` height 32px/gap 6px）。
- **v0.2.20 退出资源释放省电加固**：对照智能控制/快递扫码 `stop()` 彻底释放模式，补齐销售页退出释放——
  `SalesApiClient.close()`（`connectionPool.evictAll` + `dispatcher.executorService.shutdown` 回收空闲连接、
  停线程池），`exitPage()` 调用 `api?.close(); api=null` 并清残留 loading 状态，`ensureInit` 懒重建。

---

### 关键经验沉淀（销售页空白 10 轮排查的最终教训）

- **`weight(1f)` 分到 0 高度，先看排在前面的兄弟节点**：别只盯着 `weight` 那一层——要先查同一 Column 里
  排它前面的兄弟是否用 `heightIn(min=xx)`（无 max）+ 内部 `fillMaxHeight` 把剩余空间全吃掉。固定高度的
  兄弟必须用 `height(固定值)` 而非 `heightIn(min)`。排查顺序：先看「谁吃掉高度」再看「谁没分到高度」。
- **LazyColumn 只 compose 1 个 item = 视口高度塌缩**（不是数据问题）；用 `onGloballyPositioned` 打印
  各层真实尺寸可一次锁定塌缩层。
- **横向/纵向滚动必须分离**：`Row(horizontalScroll)` 包 `Column(verticalScroll)`，绝不能同一 Column 叠加
  双 scroll（maxHeight=0），也不能 horizontalScroll 包 LazyColumn（视口塌缩）。
- **Material3 输入框要紧凑高度须自绘**：OutlinedTextField 有默认 minHeight 56dp + contentPadding 上下 16dp，
  用 `height()` 硬压会垂直裁剪文字，必须改 BasicTextField 自绘边框。
- **省电对照检查法**：新页面接入时对照已有页面的 `stop()/onDispose` 释放清单逐项核对（WS 断开、连接池回收、
  线程池 shutdown、监听器置空、残留状态清理），避免「主体正确但漏一处」的隐性耗电。

---

## 2026-10-31 · 📦 v0.2.03→v0.2.07 扫码 PC 协同里程碑（音效对齐 + 上报通路多样化 + 服务器状态识别）

**节点意义**：一条主脉络贯穿——快递扫码从「本地闭环」升级为「与 PC 端销售记录系统深度协同」：
音效/播报与 PC 一一对齐 → 上报通路从单一扫码扩展到四处 → PC 端新旧状态可视可判；
辅线为扫码模块省电审计收敛。**最新客户端 v0.2.07。**

### 脉络1 · PC 协同深化（v0.2.03→v0.2.07）

- **v0.2.03 音效四路对齐**：本地重复→warning、回执 duplicate→重复录入（改由回执触发重播）、
  miss→取消、hit→新增系统 TTS 播报「receiver town」（文案与 PC 端 text2speech 一致，
  QUEUE_FLUSH 连续扫码只播最新）；TTS 随 SoundPool 进页预热防首播无声。
- **v0.2.04 上报通路多样化**：①扫码页重复提示卡点击补报（不入库不重复自动上报，点卡片才报）；
  ②记录列表单击=上报；③长按多选 + 全选/全取消切换 + 全部发送(N) 批量上报；
  回执分发统一 `dispatchScanReceipt`（四条路径同构），新增 `uploadText()` 免记录补报。
- **v0.2.05 音量治理**：设置新增「提示音音量」滑杆（SoundPool+TTS 同源系数 0~100%）；
  实测揭穿 v0.1.96「音源已满幅」的错误注释——5 个 wav 实为 -2.7~-12.6 dBFS，全部归一化
  到 0dBFS；省电审计：相机/WS/分析器释放链路复核通过，补上唯一漏网 TTS 引擎释放。
- **v0.2.06 旧版识别（回执特征）**：新增 `LEGACY` 状态——上传后 6s 无 scanResult 回执即判
  「PC旧版·无回执」（新版每条上传必回、旧版只回空确认，纯行为特征零版本维护）；
  回执迟到自愈回 ONLINE；LEGACY 下上报仍放行（旧版也能收单）。
- **v0.2.07 旧版识别提速（连接即判）**：v0.2.06 需上传一次才能判定 → PC 端 pong 附加固定
  能力标志 `server:'SalesRecordSystem'`（能力标志非版本号，App 只判字段存在性，一次改动
  永久有效）；Bridge 连接即发应用层 ping，3s 内无标志 pong 即判 LEGACY。

### 脉络2 · 事故复盘驱动的可观测性（贯穿）

用户实测「PC 播音手机不响」→ 排查发现 PC 端跑的是 7 月编译的旧 exe（源码已升级但进程
未更新）。此事故直接催生 v0.2.06/07 的服务器状态识别体系（OFFLINE/LEGACY/ONLINE 三态）。

**关键经验沉淀**
- **音量天花板三段相乘**：最终响度 = 音源电平 × App 音量 × 系统媒体音量；「播放参数拉满」
  ≠「实际响度拉满」，音源电平要用实测（PCM 峰值）验证而非信注释；16bit 硬顶 0dBFS，
  突破即削波失真——调响只能向下（滑杆）或向上（系统音量），App 无法超越物理极限。
- **识别远端版本用「行为特征/能力标志」，不用版本号**：版本号需要两端同步维护必腐化；
  行为差异（回不回 scanResult）零维护但需触发一次，能力标志（pong 带字段）零维护且
  连接即判——两者叠加互为兜底是最优解。
- **打包产物与源码脱节是隐形事故源**：桌面程序「平时 exe、开发时源码」双运行方式下，
  排查先核对进程启动时间 vs 代码修改时间（本例差 3 个半月）。
- **回执分发要一开始就抽公共函数**：四条上报路径共用 `dispatchScanReceipt`，
  v0.2.03→07 五次音效/判定演进每版只改一处。

---

## 2026-10-30 · 📷 v0.1.94→v0.2.02 扫码功能里程碑（快递扫码闭环 + 崩溃清零 + PC 上报）

**节点意义**：三条脉络交汇——①快递扫码功能从零到闭环；②保活崩溃三根因连环排查清零；
③扫码结果上报 PC（扩展 Barcode to PC 协议）。

### 脉络1 · 快递扫码（v0.1.94→v0.1.97，v0.2.02 补完）
- **v0.1.94**：CameraX 720p + ML Kit 连续 2 帧投票 + 1080p 单帧救援；会话按自然日管理、5 种去重策略、码制白名单。
- **v0.1.95**：真机 11 条反馈全落地（同码冷却 2500ms、单次扫完停相机、会话/记录管理、返回键入口逻辑等）。
- **v0.1.96/97**：音效切 USAGE_MEDIA + 用户成品 WAV（扫描咻/重复录入）；返回键统一 goToEntry。
- **v0.2.02**：扫码成功动画（取景框四角闪色外扩 + 中央绿勾描画徽章 overshoot + 结果卡上滑/重复轻摇）；PC 上报。

### 脉络2 · 保活崩溃清零（v0.1.95→v0.2.01，同签名三根因）
- **v0.1.98**（弯路）：CrashReporter 上报时序修复（runBlocking 3.5s + 启动补传）——上报链路自此打通，但根因判断错误。
- **v0.1.99**：根因①promote 吞异常（DiagLog + 350ms×3 重试 + stopSelf）。仍崩。
- **v0.2.00**：根因②ColorOS 冻结饿死（兜底 goAsync/返回 true 保持「处理中」4s 撑解冻窗口）。仍崩。
- **v0.2.01**：根因③运行中重复拉起义务悬空（onStartCommand 无条件补挂前台，幂等）+ 同款修复推广到 AudioRelayService/MediaCaptureService + 蓝牙焦点改「正常补获」消除唤醒放大器。**27 分钟观察期（跨 2 次周期 Job）三路证据零崩溃，闭环**。权威文档 `docs/dev/crash-ledger.md`。

### 脉络3 · PC 上报（v0.2.02）
- 调研 `SalesRecordSystem`（PyQt5 桌面退货系统）：WS 0.0.0.0:57891 收 Barcode to PC 协议，业务=退货签收登记（匹配→已签收+√+xiu+TTS / 重复=chongfuluru / 未匹配=quxiao）。文档 `docs/research/salesrecord-upload-flow.md`。
- **协议扩展（向后兼容，Barcode to PC 旧客户端零影响）**：服务端 `barcode_received` 信号加回执闭包参数 + 业务槽上报 `scanResult{hit|duplicate|miss}`；Bridge 端 `ScanUploadClient`（OkHttp WS + 15s 心跳 + 指数退避重连）逐条实时上报，扫码页 PC 在线徽标，miss 回执播「取消」+卡片提示。离屏冒烟测试全链路通过。

**关键经验沉淀**
- **startForegroundService 是「预约一次前台化义务」，按次计**：运行中服务被重复拉起只走 onStartCommand，onCreate 的挂前台覆盖不了；义务 ~30s 无人履行必崩。修崩溃先看 dropbox `Frozen:`/`Process-Runtime:` 区分「冻结饿死」vs「运行中义务悬空」，同签名≠同根因。
- **崩溃修复必须先确认代码是否执行**：服务端 DiagLog 缺失本身就是证据（v0.1.99 修错层的直接原因）。
- **兜底组件保持「处理中」4s**（JobService 返回 true/Receiver goAsync）：立即返回=进程瞬间可被冻结，onCreate 饿死；jobFinished 未调会引发 ~44s 崩溃循环，force-stop 止血。
- **第三方桌面系统集成先全链路读实现再动手**：协议、信号链、音效映射（Bridge 两个音效与服务端 xiu/chongfuluru 同源）都是读源码实锤的，不是猜的。
- **改共享协议只做「新增」**：信号加参用缺省值兜底、新 action 旧端不读即无感——旧客户端兼容性有测试兜底。

---

## 2026-10-29→10-30 · 🚀 v0.1.83→v0.1.93 双脉络里程碑（音频中继重连自愈 + 智能控制上线）

**节点意义**：两天内两条主线先后收敛——①音频中继「切网必卡死」的历史顽疾经四版（83→86）
根治；②ESP32 继电器控制（智能控制）从调研到命令确认层七版（87→93）从零上线。
**最新客户端 v0.1.93。**

### 脉络一 · 音频中继「切网重连」自愈（v0.1.83→v0.1.86）

问题本质：手机放音走 Aurelay 第三方中转（与 Bridge 主服务是两套独立连接体系），
切网络后出现「正在接收但无声」甚至永久卡死。四版递进，确立「不点停止就永远尝试接收」：

- **v0.1.83 自愈骨架**：网络监听（onLost/onAvailable 秒级触发）+ 心跳 60s 超时判死 +
  重连前重新上报（清服务端旧会话让 PC 重新撮合）。
- **v0.1.84 两个重连 bug**：① Aurelay 重连是「一次性退避循环」，重试用尽后网络恢复也无人
  再触发 → 改**常驻 watchdog**（1/2/4/8/16/30s 退避，绝不因重连次数退出）；② 主连接退避
  指数溢出（2^63 → Long.MIN_VALUE → 负 delay 疯狂空转 1.7 万次）→ 改 `1L shl coerceIn(0,6)`。
- **v0.1.85 切网竞态**：三路网络回调密集并发 forceReconnect，留下「TCP 已连但 hello 未送达」
  的半死连接 → generation 递增作废在途回调 + 500ms 防抖 + interrupt 唤醒 watchdog 立即重连。
- **v0.1.86 半死连接判死（收敛版）**：日志证明 pingLoop 心跳判死从未触发过，判死下沉到
  watchdog：onOpen 后 **10s 未收到 ready 强制重连** + 就绪后 60s 失联判死。实测多次切网
  1 分钟内自愈，剩余延迟来自 PC 端握手超时 + 服务器 90s 空闲期的「慢循环」，可接受。

### 脉络二 · 智能控制（ESP32 继电器）从零上线（v0.1.87→v0.1.93）

方案 A：客户端主动直连参考中继服务器（`references/server/` 零改动）。新增 `switch/` 包
（与 `relay/` 音频中继严格命名隔离），主页「发现」Tab →「智能控制」。七版演进：

- **v0.1.87 初版**：单设备卡 + 窗格模式 + 二次确认 + 设置分区 + 自动重连；
  图标 `PathParser` 1:1 还原参考项目手写 SVG；连接生命周期页面级（进入 start、离开 stop）。
- **v0.1.88 体验补齐**：设备下拉选昵称；onOpen 补 subscribe+get_status（此前不订阅就永远
  收不到状态广播）；窗格补粒子特效；「执行中」置灰转圈中间态；针对 ESP32 休眠（2~10s）
  加 2s×8 次状态轮询。
- **v0.1.89 诊断先行**：revision 版本号补丁 + DiagLog「智能控制」埋点，打通「客户端上报日志
  + API 查询」远程排障链路——为后续定位立功。
- **v0.1.90 日志实证**：数据链路全通（set/轮询/收到 status 全有日志），问题在 UI 重组层；
  LazyVerticalGrid 的 items diff 陷阱 → `key(revision)` 强制重建内容区（仍是补丁）。
- **v0.1.91 根治**：逐行对照参考项目揪出四处硬伤——服务器地址未归一化（用户填 `http://`
  前缀 → `Unable to resolve host "http"`）、窗格持久化后永不订阅、device_online 未补订阅、
  离线闪烁加宽限；状态层重写为单一不可变快照 `SwitchUiState` + 全参数化。
- **v0.1.92 照参考完全重写**：砍掉自研「执行中/轮询/离线宽限」，状态仅由
  `connected + device.online + statusCache` 三量推导；点击只发 set + Toast 纯等广播；
  固定 3s 重连；窗格点卡片=选中切单卡。
- **v0.1.93 命令确认层**：按「设备+端口」登记 pending 禁用按钮（防重复点击），15s 未确认
  自动补 get_status 再等 10s；仍无回应按钮变「重试开启/关闭」，按原目标值重发**绝对 set**
  （幂等，不误反转）。

### 关键经验沉淀

- **半死连接治理三板斧**：① 判死不能只依赖单一心跳线程（pingLoop 判死日志证明从未触发）；
  ② 所有「可能半死」连接的 send/close 必须带超时；③ 网络回调会密集并发，必须 generation
  + 防抖，否则留下「连上但握手未达」的假活连接。
- **重连退避防溢出**：`2.0.pow(attempt)` 在 attempt 大时会溢出 Long 为负 → 负 delay 疯狂
  空转；用 `1L shl coerceIn(0, 6)`。
- **Compose 漏刷的根治法是「不可变快照 + 参数化」**，revision/key() 打补丁都是徒劳；
  LazyVerticalGrid 的 items diff 不受 lambda 捕获值变化影响。
- **远程排障链路是攻坚底座**：DiagLog 埋点 → upload_log → 服务端 API 查询，v0.1.90 正是
  靠它把「猜 UI」变成「日志实证」。
- 参考项目服务器地址默认带协议前缀，客户端拼接前必须归一化；状态更新唯一可靠途径是
  `subscribe` + 服务端广播，`get_status` 只是转发等回报；继电器 `set` 是绝对状态，重发天然幂等。

---

## 2026-10-29 · 🏁 日志系统重构 + 数据库可靠性治理 + 侧边栏 UI 里程碑（v0.1.82）

**节点意义**：自 10-28「阶段性功能完善总结」以来，围绕「日志可追溯」「数据库可靠性」
「管理后台体验」三大主线连续多轮攻坚（v0.1.76 → v0.1.82），全部落地并经用户实测确认。
**最新客户端 v0.1.82，服务端/管理后台持续演进。**

### 一、日志系统彻底重构（Timber 桥接 → 落盘轮转 → 按行存储 → 去重 → 分页）

- **链路打通**：新增 `DiagLogTree` 桥接，让全项目 50+ 模块的 Timber 日志统一进 DiagLog 环形缓冲，
  release 包也不再「无日志可查」；后台下发 `upload_log` 即可拉到网络层/无障碍/媒体/短信等关键日志。
- **落盘 + 轮转**：DiagLog 从「内存 600 条不落盘」升级为「单文件 1MB × 5 份落盘 + 单线程异步写 + 自动清理」，
  重启/崩溃后历史可追溯；崩溃上报前 `flushToFile()` 尽力刷盘。
- **按行存储重构**：日志从「整块 dump 文本一条」重构为「结构化 LogLine 行（ts/level/tag/message）」，
  支持按级别/模块/关键词过滤 + 分页；MySQL `device_logs` 表唯一索引 `(device_id, ts, line_hash)` + `INSERT IGNORE` 去重。
- **多行堆栈防御性收口**：反编译 Timber 确认「Throwable 完整堆栈用 `\n` 拼进 message」根因，
  客户端 `flattenNewlines` 转义 + `parseFileLine` 解析失败即归并（无条件兜底，非针对单一异常）。
- **服务端持久化**：日志 MySQL 落库（`retention_days=30` 按天清理 + `max_entries_per_device=2000` 兜底），
  分页接口 + 昵称优先 + 日志倒序 + 三路并集（日志表∪注册表∪在线连接）设备列表。

### 二、数据库可靠性治理（三类报错根治）

- **每操作独立连接**：12 个 store 中 8 个（location/contacts/calllog/sim/admin_token/connection_event/media/log）
  统一改为「每操作独立连接」contextmanager 模式，根治 pymysql 单例连接被线程池并发复用导致的
  `Packet sequence number wrong` / `Lost connection` 协议错乱。
- **事件循环阻塞根治**：`logs.py` 端点 MySQL 读写改 `run_in_executor` 转线程池；`add()` 逐行 INSERT 改 `executemany` 批量，
  彻底解决「upload_log 后设备 20 秒断连重连」。
- **设备 token 持久化**：新增 `DeviceTokenStore`（仿 `AdminTokenStore`），设备 token 落库 + 启动预热，
  根治「服务端重启后内存注册表清空 → 客户端 401」；客户端配套「4004 自动重注册」兜底（双保险）。

### 三、蓝牙按键监听恢复（零额外功耗版）

- 复用常驻 `KeepAliveService` 语境，创建 MediaSession + 申请一次 AUDIOFOCUS_GAIN，**零定时巡检/额外功耗**；
  目标收窄为「其它 App 不出声时能收到按键」，焦点回调被动重抢；Toast 单实例复用、后台展示改全局弹窗。
- 音频中继「播放几秒就崩」根治：真实根因是 `startForegroundService` 未同步 `startForeground()`
  （前台化断链），非 AudioTrack 竞态。

### 四、管理后台侧边栏 UI 重构

- 收缩态：宽度自适应（图标 24px + 左右对称留白）、图标正方形撑满、菜单项高度/间距收紧、外壁 2px 空隙；
- 展开态：宽度**按最长菜单项文字自动测量**（JS 动态计算，非固定 220px）、内容靠左、右侧贴合；
- 修复多个 Element Plus 菜单高优先级样式覆盖导致的「左侧大空白」「图标盒内偏右」等错位问题。

### 关键工程教训沉淀

- 依赖唯一索引做去重，建索引失败**必须显式告警**，绝不能 `except: pass` 静默吞（否则功能静默失效）。
- `startForegroundService` 必须在 onStartCommand 内尽快 `startForeground()`，绝不能只 notify。
- 任何走 MySQL 的端点：async def 就要 `run_in_executor`，否则改同步 def（反复栽的坑）。
- 有真机必抓 `adb logcat`，别靠猜 native 崩溃。
- Element Plus 菜单收缩态宽度写死 64px、非收缩态 `padding-left` 高优先级，自定义样式需针对性覆盖。

---

## 2026-10-28 · 音频中继（集成 Aurelay 中继模式）✅ 功能落地

**节点意义**：调研 Aurelay 开源源码后，将其「中继模式」（手机放音）合理精简并
集成进 Bridge，作为主页「音频中继」页 + 设置「连接 → 音频中继」分区。**后端零改动**
——复用 Aurelay 中心服务器（`039039.xyz:15151`），Bridge 与 Aurelay 原版可同时接入。

### 集成范围（只保留中继模式）

| 保留 | 砍掉 |
|---|---|
| 中继内核：`RelayProtocol`（ARLY 帧）+ `RelayClient`（OkHttp WS 出站）+ `OpusDecoder`（统一 CSD 83 字节） | 电脑放音（OpusEncoder / AudioCaptureService / DeviceStore） |
| AURL 流解析 + AudioTrack 播放（含 stop 不改 state、会话代次、魔数扫描坑） | 局域网直连 / TLS / auto 链路切换 |
| 24 柱波形 + 中继音量（AudioTrack 软增益，不改系统音量） | 广告内购（AdsManager / BillingManager） |

### 文件落点

| 文件 | 说明 |
|---|---|
| `app/.../relay/RelayProtocol.kt` | ARLY 帧协议（与 Aurelay 逐字节一致） |
| `app/.../relay/RelayClient.kt` | 中转出站 WS（JSON hello 握手 + 二进制音频帧 + 退避重连） |
| `app/.../relay/OpusDecoder.kt` | 系统 Opus 解码（统一 CSD 防永久静音） |
| `app/.../relay/AudioRelayService.kt` | mediaPlayback 前台服务（AURL 解析 + AudioTrack + 24 柱波形） |
| `app/.../relay/RelayPrefs.kt` | 配置持久化（服务器 / 自动重连 / 音量 / token） |
| `app/.../ui/RelayPages.kt` | 主页「音频中继」页（状态卡 + 波形 + 音量 + 启停） |
| `app/.../ui/SettingsPages.kt` | 连接页新增「音频中继」分区（服务器编辑 + 自动重连二次确认） |
| `app/.../ui/MainScreen.kt` | 主页「通讯录」tab →「音频中继」 |

### 关键技术决策

1. **后端零改动**：复用 Aurelay 中转服务器 `039039.xyz:15151` + `/api/aurelay/relay` 路径，
   握手发 JSON `hello`（device_id/token/role），与原版完全兼容。
2. **复用 Bridge 已有能力**：`core-keepalive` 的 SilentPlayer（播放时让位）、OkHttp 4.12.0、
   DiagLog 诊断日志、DataStore device_id（ANDROID_ID）。
3. **交互自服务**：客户端本地自服务（用户手动开始/停止），非管理后台下发。
4. **音量语义**：中继音量 = `AudioTrack.setVolume(0~1)` 软增益，仅调中继播放流，不碰系统音量。
5. **自动重连二次确认**：默认开，关闭时复用核心项确认样式（⚠️ + 红色「确认关闭」）。

---

## 2026-10-28 · v0.1.69 ✅ 蓝牙耳机按键监听功能彻底剥离（里程碑：功能放弃 + 经验沉淀）

**节点意义**：蓝牙耳机按键监听功能历经多轮实现与排障（v0.1.60→v0.1.68）后，
确认目标在 Android 系统机制下**物理上不可达成**，最终彻底剥离。这是一次
「技术方案验证 → 触及系统硬边界 → 果断止损 + 经验沉淀」的完整闭环，值得记录
为工程决策里程碑。

### 剥离原因（核心结论）

> Android 蓝牙媒体按键（AVRCP）是**一对一的音频焦点竞争**：耳机按键永远只发给
> 「当前持有音频焦点」的那个 App。当另一个媒体 App（如 Aurelay）正在**出声播放**
> 时，它持有焦点，`requestAudioFocus(AUDIOFOCUS_GAIN)` 会被系统**拒绝或延迟**
> （返回 `FAILED` / `DELAYED`），系统不允许一个 App 强行打断正在出声的 App。
>
> 因此「无论何时 Bridge 都拿得到按键」这一目标，在系统级焦点仲裁规则下无法达成
> ——这是平台硬限制，不是代码缺陷。

### 剥离清单

| 层 | 改动 |
|---|---|
| 客户端 | 删除 `BluetoothHeadsetObserver.kt`（整文件）；`BridgeApplication.kt` 移除注入 + `start()` |
| 服务端 | `ws.py` 删除 `_handle_media_button()` + `event=="media_button"` 分支 |
| 文档 | `docs/keepalive/design.md` 新增附录沉淀经验；`TodoList.md` 标记已剥离 |

### 明确保留（与蓝牙按键无关，未触碰）

- **`SilentPlayer`**（保活「无声播放」锚点，受「后台资源占用·细化」开关控制，默认开）
- **`ResourceHolder`** 中的 BLE 扫描（保活资源锚点）
- **`app_version`** 版本上报（hello 握手 / 日志 / 崩溃上报通用机制）

### 经验教训（详见 `docs/keepalive/design.md` 附录）

1. 收到媒体按键的三条件缺一不可：`MediaSession.setActive(true)` + 持久音频焦点
   （`AUDIOFOCUS_GAIN`，瞬时焦点会被静默收回）+ `PlaybackState.setState(STATE_PLAYING)`
   （只 `setActions` 不 `setState` 会停在 STATE_NONE，系统不路由按键）。
2. 保活的「无声播放」锚点（`SilentPlayer`）**不申请 AudioFocus**，与「抢焦点」
   是两套独立机制，不能混用；「抢过正在出声的 App」必须让 MediaSession 真正占用
   音频输出，单靠 requestAudioFocus 抢不过。
3. 排查神器：`adb shell dumpsys media_session`（看 `Media button session` 指向）+
   `adb shell input keyevent KEYCODE_MEDIA_PLAY_PAUSE` 模拟按键。

---

## 2026-10-28 · 🏁 阶段性功能完善总结（三端功能清单）

**节点意义**：自 v0.1.55 流式链路稳定里程碑以来，连续多轮 UI/UX 与数据链路打磨
（v0.1.55→v0.1.59 + 多轮未打 tag 改进）全部落地并经用户实测确认，三端功能形态
达到一个小阶段完备状态。**最新客户端 v0.1.59（此后 APK 零改动），服务端/管理后台
持续演进。**

### 客户端 APK（v0.1.59）

- **连接与保活**：WS 长连接 + 自研轻量保活（前台服务 > 电池白名单 > 开机自启 >
  双兜底）；「后台资源占用·细化」弹窗开关实时生效
- **命令执行**：全量命令目录（截屏/录屏/拍照/录像/录音/音量/SIM/网络/位置/应用/
  文件/媒体控制等），见 `docs/api/commands/`
- **实时流**：投屏直播（FLV）+ 流式录像/录音；二进制 WS 帧（省 33% 上行）；
  画质档位 hd/smooth；低延迟模式；CBR 码率（失控根治）；静止时重发上一帧；
  不限时采集（duration=0）
- **短信**：**聚合模式默认开启**（服务端存档所有设备，会话列表+聊天气泡详情+
  游标分页，本机标绿）；「聚合/本机」切换；已读 Bridge 内部映射（免默认身份）；
  默认短信应用一键切换
- **主动上报**：位置周期上报（WorkManager 兜底）+ 新短信即推（ContentObserver）
- **体验**：返回键 Toast 美化；应用内自动更新（走服务器更新目录）

### 服务端 server（Python FastAPI）

- **命令通道**：WS 下发/回执，文本与二进制帧双兼容（向后兼容旧 APK）
- **流转发**：StreamHub 实时转发（不缓存）→ `/api/admin/stream/{device_id}` 二进制
  直播流，mpegts.js 直播源
- **MySQL 持久化**：短信（累积去重+跨设备聚合）、通话记录（覆盖快照）、通讯录
  （覆盖快照）、位置、**上下线记录**（`retention_days` 默认 90 天自动清理，
  MySQL 不可用自动降级内存）
- **设备认证端点**：`/api/device/sms_threads`、`/api/device/sms_messages`（APK 聚合）
- **配套**：更新目录扫描（check_update 不依赖 GitHub）、媒体文件自动清理
  （默认 100 条/7 天）、音乐共享目录、命令目录 catalog 单一权威源

### 管理后台 admin（Vue3 + Element Plus）

- **九大页面**：仪表盘 / 设备管理 / 连接监控 / 命令下发 / 短信 / 通话记录 /
  通讯录 / 媒体文件 / 消息推送（+日志查看）
- **命令下发**：分类+命令卡片按浏览器记忆（localStorage）；参数下发成功后持久化
  记忆并自动回填；目标设备全局 store 跨页面保持；**停止采集四入口同流程**
  （⏹ 按钮 / 切卡 / 切页 / 播放中点 ✕，均 stream_stop+断 WS+15min 封锁）
- **实时画面卡片**：追帧策略（默认/低延迟双档）、画中画 Document PiP（窗口自由
  调大小+内容铺满跟随缩放）、全屏铺满、自绘音量控件、tooltip 美化
- **数据页**：短信聚合模式（全部设备+来源列+按行分组标记/删除）；通话记录/通讯录
  「🔄 从设备刷新」（直发命令+轮询回执+自动重查）；已读/未读双向标记
- **体验**：tab 按浏览器记忆自动跳回；侧边栏导航稳定；深色风格统一

### 关键工程教训沉淀

- 往 PiP/iframe 搬 DOM 后覆盖 scoped 样式必须 `!important`（[data-v] 特异性更高）
- 路由守卫做「首跳恢复」时 redirect 先于守卫解析；默认页记忆恢复必须收窄到根路径首跳
- MySQL 连接禁止跨线程共享（FastAPI 线程池并发 → 协议错乱），高频端点逐操作独立连接
- 功能按钮别用 `v-if` 静默隐藏（置灰+说明）；给用户的说明文案别只放原生 title
- 暴露组件方法前核对 `defineExpose` 清单（路由守卫里调用未暴露方法 = 导航中止）

---

## 2026-10-28 · v0.1.59 ✅ 保活细化弹窗开关实时刷新

- **APK**：「后台资源占用 · 细化」弹窗开关点击后**立即切换**（此前要点开关写盘
  不触发重组、重开弹窗才刷新——组合期直读 SharedPreferences 无重组订阅，改为
  `mutableStateMapOf` 可观察状态；核心项「二次确认关闭」路径经 refreshKey 联动）。

---

## 2026-10-28 · v0.1.58 ✅ APK 短信聚合模式 + 管理后台 UI 六项修复

- **APK**：短信页**聚合模式**（默认聚合）——显示服务端存档里**所有设备**的短信
  （会话键=设备+号码），本机会话标绿「本机」；聚合详情聊天气泡+「加载更早」游标分页；
  顶部「聚合/本机」切换条，本机视图保留原有能力；聚合存档只读。
  服务端配套新增设备认证端点 `GET /api/device/sms_threads`、`/api/device/sms_messages`。
- **APK**：返回键「再按一次退出」Toast 美化（品牌蓝图标圆徽+深蓝渐变胶囊+投影）。
- **admin 六项**：①切命令卡片即销毁实时画面控件（断 WS+移除，自动预连不弹回）
  ②全屏画面铺满（根因 `.stream-video` max-height 420px 未在全屏态解除）
  ③画中画 Document PiP（含音量控件整体搬入，窗口自由调大小）④停止采集按钮
  仅采集中可用 ⑤tooltip 美化 ⑥**侧边栏导航卡死修复**（hide 未进 defineExpose →
  路由守卫 TypeError 导航中止；Playwright 复现实证）。
- **admin**：短信页聚合模式（全部设备+来源设备列+按行设备分组标记/删除）。
- **server**：短信 `list_sms` device_id 改可选；**上下线记录 MySQL 持久化**
  （`connection_events` 表，`retention_days` 默认 90，MySQL 不可用自动降级内存）。

---

## 2026-10-28 · v0.1.56~v0.1.57 ✅ 码率失控闭环 + 短信已读方案落定

- **v0.1.56**：投屏码率失控根治（显式 `KEY_BITRATE_MODE=CBR`，VBR 下 KEY_BIT_RATE 只是
  均值导致实测 22Mbps）；编码器 start 后 request-sync 立即出首帧；二进制 WS 帧
  （省 33% 上行）+ 画质档位 + GOP 1s + 低延迟模式；流式不限时 + 停止采集；回执上传开关。
- **v0.1.57**：短信已读 **Bridge 内部映射**方案落定（ColorOS 拒绝第三方写系统短信库，
  三级回退实测全 0 行 → `SmsReadStore` 本地 JSON 展示层叠加，免默认短信身份）；
  停止采集即断 WS + 手动停止 15min 封锁；音量控件；tooltip 限宽换行。
- v0.1.55 遗留待办「码率失控」「启动黑屏」均已闭环（CBR + request-sync 首帧）。

---

## 2026-10-27 · v0.1.55 ✅ 流式实时链路稳定里程碑（投屏/流式录像不卡顿）

**节点意义**：投屏直播与流式录像的实时播放终于稳定不卡顿。这是自流式功能上线以来
持续多轮排障（TS 转封装 → FLV 对齐器 → 追帧策略 → 静止断流）的收敛节点。

### 本轮关键修复

| 问题 | 根因 | 修复 |
|---|---|---|
| 流式录像只出首帧后停滞 | Android MediaMuxer 的 MPEG-2 TS 时间戳缺陷（PCR/boottime、dts 非单调）→ mpegts.js 解码停滞 | 服务端 `ts_to_flv.py` 统一 TS→FLV 转封装（PTS/DTS 归一化） |
| 卡住→刷新恢复→再卡住死循环 | 512KB 盲缓存任意字节截断/中途加入者字节断层 → `Invalid PrevTagSize` | `flv_aligner.py`：流头+关键帧对齐接入；StreamHub 订阅原子化 |
| 投屏首次无实时画面 | 首次下发时 videoEl 未渲染，attachMediaElement 抛异常被吞 | nextTick + 会话守卫 + 三重预连保险 |
| 追帧跳变（每隔几秒卡一下） | 落后 2.5s 猛 seek = 冻结攒够→瞬跳循环 | 平滑变速追帧 v3：缓冲垫 1.2~3.5s |
| 屏幕静止时周期性卡顿 | ① 上游静止断流十几秒→数据爆发→硬跳；② 解码帧不增被误判卡死→4s 重建循环 | 冻结即时追尾 + 停滞检测区分「上游无帧」+ 重建 12s 冷却 |
| 静止时浏览器旋转 spinner 误导「加载中」 | Chrome 原生 controls 在 waiting 态显示 spinner | video 去掉原生 controls + 卡片头部全屏按钮 |
| **静止期上游断流（治本）** | 设备 Surface 无新帧时编码器不出帧，时间轴断流 | APK：`KEY_REPEAT_PREVIOUS_FRAME_AFTER` 500ms 重复帧（静止期重编上一帧，时间轴连续） |

### 待办（遗留）

- 投屏编码器码率失控（实测 ≈22Mbps vs 配置 2.5Mbps）：静止期重复帧已解决静止断流，
  活动画面的码率爆发（KEY_BIT_RATE 不生效？）仍需单独排查。
- 启动黑屏 ~14s（下发→出画）：设备端编码器启动 + 关键帧对齐等待，属 APK 侧优化项。

---

## 2026-10-27 · v0.1.53

- 投屏直播 FLV sequence header 剥起始码（mpegts FormatError 根因）、首帧不再丢弃、TS 播放追帧自愈。
- 持久镜像幕布稳定复用；宽高清零运算优先级 bug 修复（v0.1.52）。

## 2026-10-27 · v0.1.50~v0.1.51

- 投屏直播（screen_live）上线：MediaCodec + 自研 FlvMuxer，FLV 复用流式通道。
- 音量控制（set_volume 5 流 + get_volume）、流式录像/录音（stream=true + stream_stop）。

## 2026-10-26 · v0.1.41~v0.1.45

- 持久镜像幕布（解决 Android 14+ 投屏令牌一次性）。
- 主动上报默认开（位置周期 + 新短信即推）；媒体文件自动清理。
