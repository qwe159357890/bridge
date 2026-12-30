# Bridge 文档索引

> 本文档是 Bridge 项目**所有文档的唯一导航入口**。新增文档后必须在此登记。

## ★ 模块使用文档约定

每个功能模块在以下两个时机，必须在 `guides/` 目录总结一篇**面向使用者**的功能使用文档（功能概览 / 如何启动 / 连接参数 / 使用说明 / 能做与不能做 / 配置项 / FAQ）：

1. **阶段性**——功能主干可用、经过真机验证时；
2. **完全完成**——功能模块整体收尾时。

使用文档与开发文档（`dev/` 台账、`research/` 调研）分工：guides 写「怎么用」，dev/research 写「怎么做的」。

## ★ 工具页资源占用与清理规范（强制）

**所有工具页面（`showPage` 全屏覆盖层、内嵌 WebView、原生 Compose 页）都必须显式管理资源生命周期，禁止「退出页面后仍占用资源」。**

1. **默认规则**：页面 `DisposableEffect.onDispose`（或覆盖层关闭）必须释放本页占用：音频线程/AudioTrack/ExoPlayer、协程 Job 与定时器、WakeLock、传感器/定位/BLE 扫描、相机/麦克风/录屏、WebView（`destroy()` 并清引用）、前台服务与通知、BroadcastReceiver/ContentObserver、动画等。
2. **后台播放类工具（收音机、白噪音等）**：
   - 仅「正在播放」时允许保留后台播放（前台服务 + 通知栏控制）；暂停/停止后必须立即停止音频线程、退出前台服务并移除通知。
   - 页面必须提供页面内「停止」入口（不能只依赖通知栏）；点击停止后立即清空播放/混音状态、音频缓冲与大块内存资源，定时任务一并取消。
   - 「点击停止 → 按返回键退出页面」后该工具必须零常驻资源（无线程、无服务、无定时任务、无大块缓存）；若退出时仍在播放，须在 UI/日志明示「后台播放中」，并可从通知栏暂停/停止。
3. **退出验证清单**：返回键/顶栏返回 → 检查线程/Job/服务/通知/缓存/大块采样内存全部释放；再次进入页面可正常重新初始化。
4. **新工具接入检查**：实现页面前先列出资源清单与释放路径；验收必测「停止 → 返回 → 资源占用归零」。

## 📚 文档清单

### 模块使用文档（guides/）
| 文档 | 说明 |
|---|---|
| [automation.md](guides/automation.md) | **自动化模块使用文档**（面向小白：这是什么、一次性授权配置、连接手机三步、Hello World、能力全景、能做与不能做、配置项、FAQ；功能怎么用见本文，怎么实现见 research/） |
| [ssh-server.md](guides/ssh-server.md) | **SSH 服务器使用文档**（SFTP 文件管理 + 远程终端：启动方式、连接参数、快捷目录/内置 alias、存储档、能做与不能做（含为何装不了 zsh/oh-my-zsh）、配置项、FAQ） |
| [jikong.md](guides/jikong.md) | **极空（JK BMS）保护板使用文档**（扫描连接/实时数据/语音播报/里程统计/靠近自动连接/连接提示音/演示模式：怎么连、四页怎么用、各设置项、能做与不能做、FAQ；功能怎么用见本文，怎么实现见 research/） |
| [ble-key.md](guides/ble-key.md) | **蓝牙钥匙（BLE iBeacon 广播）使用文档**（这是什么/防什么不防什么、原理、手机侧四步开启、对端登记（Qt 工具 vs 手打命令的三条硬规矩）、四个档位与省电（快速/宽限/慢速/静默）、界面说明、FAQ 排障、配置项一览、排障命令（dumpsys/logcat）、8 条已知限制；功能怎么用见本文，怎么实现见 research/） |
| [实时公交.md](guides/实时公交.md) | **实时公交使用文档**（工具页入口、公交首页/搜索/线路/站点/路线规划/地图选点/追踪与分级提醒/已过站/未发车/我的诊断、配置项、能做与不能做、高德 SDK 与 Web 来源日志排查 FAQ；功能怎么用见本文，怎么实现见 research/实时公交工具集成设计.md） |
| [喵喵机打印.md](guides/喵喵机打印.md) | **喵喵机打印使用文档**（适配机型 Paperang_P1S、启动与连接、首页四块、编辑器的选中与样式、每种内容能改什么、标题和内容分别设置样式、打印步骤与长内容等待、能做与不能做、设置项、常见问题、日志；功能怎么用见本文，怎么实现见 dev/paperang-change-ledger.md） |
| [收音机.md](guides/收音机.md) | **收音机使用文档**（v0.3.117：工具页入口、主界面与双旋钮/音波/频段/流源、后台播放与通知/锁屏/耳机/蓝牙控制、音频焦点与视频/聚合监控互斥、睡眠定时、源管理测速与排序、收藏/最近/随机听、拼音搜索与历史、自定义电台、M3U/PLS 导入导出、远程目录更新、响度统一与 ICY 曲名、持久化、FAQ；设计实现见 research/收音机工具全量优化实施设计.md） |
| [游戏.md](guides/游戏.md) | **游戏中心与五子棋使用文档**（v0.3.122：工具页「🎮 游戏」入口、九宫格游戏中心、五子棋 15 路无禁手连五胜、执黑/执白、悔棋/认输/新局/设置、三档难度说明、五子棋页内屏幕方向（跟随系统/竖屏/横屏，退出即恢复且不持久化）与横屏布局、落子/点击/胜利/失败/和棋/认输独立内置音效满音量播放、本地战绩持久化、能做与不能做、FAQ；设计实现见 research/游戏中心与五子棋原生实现设计.md） |
| [计算器.md](guides/计算器.md) | **简易计算器使用文档**（v0.04.004：工具页「计算器」入口为蓝紫描边白底黄角四则符号 PNG 图标；四则 + 括号 + 小数 + 一元负号 + 隐式乘法、BigDecimal 精确十进制、实时预览与中文错误提示；等号后数字开新算式 / 运算符沿用结果继续算；计算区占满顶栏与键盘之间全部空间（已移除与计算过程重复的纸带历史卡片），最顶部显示最近计算过程（无小标题，样式同实时计算：22sp 墨色算式 + 34sp 蓝色结果，按可用高度尽可能多显示并等分填满，浅色虚线分割当前算式，点击复用结果）；完整历史页（按今天/昨天/月日/年月日分组、单条删除、清空确认）；长按结果复制；草稿与历史本机持久化、无网络无权限无后台资源；能做与不能做、FAQ） |
| [白噪音.md](guides/白噪音.md) | **白噪音混音台使用文档**（v0.3.131：工具页「🎧 白噪音」入口、声境全屏页、声场光球拖拽音量/声像、16 种声音按参考站算法原生实时合成（48kHz 立体声：噪声底层 + 随机 LFO 游走 + 泊松随机事件 + 双二阶滤波 + 共享湿声混响 + 主压缩器，听多久不重复；溪流为 64 秒采样循环）、光球长按移除确认、顶栏「■ 停止」与暂停保留通知语义、停止/退出全量释放音频资源、音频焦点退避/duck/自动恢复（700ms 探测、约 1.4 秒安静后恢复）、4 预设场景（安眠自动 45 分钟定时）+ 自定义场景 + 随机组合、漂移、定时 15/30/45/60/90 与渐隐、分享摘要、与收音机一致的 Media3 媒体通知（ColorOS 同款五键卡片：上一首/播放暂停/下一首/定时/■ 停止，定时按钮可切换 45 分钟睡眠定时）、与收音机·视频互斥、持久化、能做与不能做、FAQ；一加 ColorOS 真机验收通过，设计实现见 research/白噪音混音台工具集成设计.md §3.6） |
| [秒表.md](guides/秒表.md) | **秒表使用文档**（v0.05.001：工具页「秒表」入口为蓝紫描边橙色表圈圆形秒表 PNG 图标；顶部圆形模拟表盘（60 个秒刻度与 5~60 数字、30 分钟子表盘、蓝色百分秒平滑秒针）+ 表盘内数字读数（MM:SS.cc，满 1 小时 HH:MM:SS.cc）；状态圆点与「本圈」实时用时；76dp 高双大按钮（计次/归零、开始/暂停/继续）；计次记录卡片（最新在前、最快绿/最慢红、次数与平均用时，最多 500 条）；基于墙钟时间戳计时并本机持久化，退出页面/切后台/进程重建后按真实时间续计，无后台服务、无通知、无权限、无网络；能做与不能做、FAQ） |
| [指南针.md](guides/指南针.md) | **指南针使用文档**（v0.06.001，随 v0.07.001 一并发布：工具页「指南针」入口为浅蓝底白盘红北针图标；圆形罗盘 72 个 5° 刻度与北东南西/30° 数字标注、红色北箭头随表盘旋转、固定顶部红指针、中心三位角度+八方位+真北标记；方向传感器优先 TYPE_ROTATION_VECTOR 否则加速度计+磁力计回退并圆周平滑；复用定位计算磁偏角校正真北、精度高/中/低状态行、低精度自动校准横幅与 8 字校准弹窗；水平气泡十字准星+目标环+倾斜角；页面关闭注销传感器、完全离线；能做与不能做、FAQ） |
| [尺子.md](guides/尺子.md) | **尺子使用文档**（v0.07.001：工具页「尺子」入口为浅蓝底橙色刻度尺图标；双模式——屏幕尺（L 形横竖刻度、厘米/英寸、1 元硬币 25mm 校准弹窗 70%~130% 比例与持久化）；摄像头测距（CameraX 实时预览与按需相机权限、参照物横排可滑动预设银行卡 85.6mm/A4 短边 210mm/硬币 25mm + 自定义名称尺寸 mm/cm 校验与持久化、两步标定测量、端点实心圆点+十字标刻线、端点大小 14~46dp 可调、水平参考线、吸附范围 0~16dp 可调可关闭、估算结果实时显示与误差提示）；配置项 `bridge_ruler_store`；能做与不能做、FAQ） |
| [配置从服务器.md](guides/配置从服务器.md) | **配置从服务器（门锁/三轮车/蓝牙门锁三方案）使用文档**（v0.11.002：工具页「🔐 配置从服务器」单入口页内切换方案（门锁 espS3 24 项 / 三轮车 espAutoUnlock 14 项，含快中慢枚举、HH:MM 夜间时段、两套钥匙校验规则与逐字中文错误文案）；本地 HTTP 从服务器 0.0.0.0:15167（/health 按方案返回 espS3-remote-config / espAutoUnlock-remote-config，/api/config 200/404/400）；三轮车预置 jinpengsanlunche 未保存返回 404 + 空 keys 清空风险警告；刷新全部设备（/api/admin/devices 自动发现 + 逐个整份覆盖）；板子拉取记录按方案隔离 + POST /api/report/pull 异步中转上报；方案热切换热重启、门锁数据升级零迁移；能做与不能做、配置项、FAQ） |
| [斗地主.md](guides/斗地主.md) | **斗地主使用文档**（v0.08.002：游戏中心第 2 格斗地主专用扑克牌图标、点击即锁定固定横屏与退出恢复方向；经典叫地主/抢地主×2/加倍/出牌完整流程与 13 类牌型；AI 简单/普通/困难三档；顶部 15 档记牌条、中央大字报牌、精确念牌语音（对三/对四/三个五带一等）、不要语音、AI 剩余牌提醒、B 站角色语音包 28 条、CC0 纸牌音效、原创爆炸/飞机特效、B 站 BGM 循环；点击/拖动连选与 AI 回合预选；规则/战绩/记牌器/设置试听/结算弹窗、本地战绩与未完成对局自动恢复；能做与不能做、FAQ） |

### 架构类（architecture/）
| 文档 | 说明 |
|---|---|
| [directory-convention.md](architecture/directory-convention.md) | **项目目录组织规范（宪法）** |
| [terminology.md](architecture/terminology.md) | **术语约定（三端叫法：客户端/服务端/管理后台）** |
| [live-screen-research.md](architecture/live-screen-research.md) | 投屏实时直播调研（方案/延迟评估/实现排期，未实现） |
| overview.md | 总体架构设计（待补充） |
| module-map.md | 模块依赖关系图（待补充） |

### 保活专题（keepalive/）
| 文档 | 说明 |
|---|---|
| design.md | 保活方案设计（借鉴归纳） |
| integration.md | 保活模块集成说明 |

### 开发规范（dev/）
| 文档 | 说明 |
|---|---|
| [CHANGELOG.md](CHANGELOG.md) | **变更记录（版本里程碑与关键修复脉络）** |
| [release-pipeline.md](dev/release-pipeline.md) | **构建与发布链路**（git 推送 + GitHub Actions 打包 + 签名密钥管理 + **现行版本号编号规则**：`大版本.功能号两位.功能内流水三位`，如 `0.04.001`，`versionCode = 大版本*100000000 + 功能号*1000000 + 流水号`；+ **严格打包下载铁律**：APK 唯一留存、`update.json` 的 sha/size 与留存包一致、本地=远程） |
| [deploy-defaults-ledger.md](dev/deploy-defaults-ledger.md) | **部署默认值改前留档台账**（三处默认值 / nginx conf 改前原文逐字固化 + 改后回填 + 回滚配方 + 触发信号 + 编译与生产验收；§7 为里程碑收尾修订留档） |
| [log-governance-ledger.md](dev/log-governance-ledger.md) | **全项目日志治理台账**（v0.2.130：`LogThrottle` 重连风暴节流 + 网络回调日志删除 + BLE hex dump 开关 + 智能控制启动汇总；含「为什么不是只记错误」） |
| [heartbeat-inventory.md](dev/heartbeat-inventory.md) | **心跳与周期任务台账**（6 条长连接的心跳/传输 ping/判死/重连全景，含 VNT 黑盒保活与 **v0.2.38 监督重连**（可重试失败不停服务 + 退避 + NetworkCallback 立即重试）+ 各连接周期硬约束 + 耗电量级模型 + 优化点与实测方法；调任何周期前先查这里） |
| [仓库同步差异总结_v0.3.131至v0.11.001.md](dev/仓库同步差异总结_v0.3.131至v0.11.001.md) | **仓库全量同步差异落盘（v0.3.131→v0.11.001）**（基线远程 main `8add6e6`；182 新增 + 14 实质修改清单、计算器/秒表/指南针/尺子/斗地主/配置从服务器三方案版本脉络、13 个仅换行符差异与 librtcsdk.so/gradlew/ddz 原型重复音频等排除清单、同步验证与锚点回填） |
| [crash-ledger.md](dev/crash-ledger.md) | **崩溃台账**（三次根因时间线 + `startForegroundService` 义务按次计铁律 + 全量审计表 + 排障工具链 + **新前台服务接入检查清单 §5**；新服务接入前对照） |
| [vnt-integration-change-ledger.md](dev/vnt-integration-change-ledger.md) | **VNT 集成改前留档台账**（§一~四 = v0.2.30 P1+P2 全部既有文件改前原文逐字固化 + 回滚配方 + 触发回滚信号 + 新增文件删除清单 + 改后回填；**§五 = v0.2.31** 诊断证据链、改前原文/哈希、新增文件、回滚配方；**§六 = v0.2.32** A1 纯替换 1.x 全量改前留档 + 删除清单 + 回滚配方 + 改后回填；**§七 = v0.2.38** 断线自动重连的改前原文/哈希、监督循环改造、回滚配方与真机验收清单；**§八 = v0.2.131** 1.x→2.x（v2.0.12）反向升级的改前基线/指纹、改动清单、断线重连错误重映射、回滚配方、触发信号与验收清单） |
| [jikong-change-ledger.md](dev/jikong-change-ledger.md) | **极空（JK BMS）改前留档台账**（§一 = 当前生效回退锚点：**v0.2.82 对齐官方握手序列**（HIGH 优先级 + 80ms 发现服务 + CCCD 后 40ms 官方 21B 握手帧 + MTU 517），回退标记 = git 快照 `cacc8f5`（=v0.2.81），一条命令回滚配方 + 触发回滚信号；§二 = 历史改动登记。**极空相关改动前先更新此台账**） |
| [ble-key-change-ledger.md](dev/ble-key-change-ledger.md) | **蓝牙钥匙改前留档台账**（4 处既有文件改动点 + 插入锚点 + 回滚配方 + 触发回滚信号 + 发布面；**改前原文待 P0/P1 动手时逐字回填**，设计见 `research/ble-key-broadcast.md`） |
| [蓝牙钥匙息屏断连修复里程碑.md](dev/蓝牙钥匙息屏断连修复里程碑.md) | **蓝牙钥匙息屏断连修复里程碑（v0.3.009→v0.3.012）**（问题→观测工具链→ColorOS 节流实锤→误断电实锤→深睡验证→250ms 根治→2.6 小时 soak 统计→经验沉淀；ESP 端零改动） |
| [新手机ADB一次性装机清单.md](dev/新手机ADB一次性装机清单.md) | **新手机 ADB 一次性装机清单**（v0.3.015：连一次 ADB 跑完装机全流程——安装 / WRITE_SECURE_SETTINGS / appops 防杀放行 / 未知来源 / 运行时权限批量预授 / 验证；附 adb 做不了的手动项与诊断命令；换新机先看这里） |
| [paperang-change-ledger.md](dev/paperang-change-ledger.md) | **喵喵机打印改前留档台账**（§一~五 = v0.3.096~0.3.104 打印协议、A5 探测、出纸长度与打印页；§六 = 界面原型阶段；§七 = 按原型 v3 落地与编辑器重写：7.11 编辑器 v4、7.12 所有文字可改样式、7.13 标题与内容样式按钮分开、7.14 真机验收回填与遗留；**喵喵机相关改动前先看此台账**） |
| [paperang-editor-v4-design.md](dev/paperang-editor-v4-design.md) | **喵喵机编辑器 v4 设计方案**（要解决的问题、根因、参考产品、设计原则、交互规格、技术方案、验收清单；第十一节 = v0.3.106、v0.3.107 的后续修改与验收情况） |
| [paperang-ui-prototype.html](dev/paperang-ui-prototype.html) | **喵喵机工具界面原型 v3（定档）**：首页、编辑器、设置页的可操作原型 |
| [paperang-editor-v4-prototype.html](dev/paperang-editor-v4-prototype.html) | **喵喵机编辑器 v4 交互原型**：点纸上的内容选中、底部面板即时修改、撤销重做 |
| [paperang-edit-interaction-note.html](dev/paperang-edit-interaction-note.html) | **喵喵机编辑交互问题标注页**：在原型上标出「选中有高亮但样式改不动」的现象，用于定位根因 |
| coding-style.md | 代码规范（待补充） |
| git-workflow.md | Git 协作规范（待补充） |
| commit-convention.md | 提交信息规范（待补充） |

### 接口文档（api/）
| 文档 | 说明 |
|---|---|
| [ws-client.md](api/ws-client.md) | **客户端 WebSocket 对接设计**（握手/心跳/重连/唯一连接 + ANDROID_ID 设备标识 + 设备昵称 + 命令下发执行 + 诊断日志上传） |
| [command-catalog.md](api/command-catalog.md) | **命令目录与下发页设计**（命令元数据规范：后端单一事实来源 + 分类树/卡片墙/参数面板交互 + 三端对齐 + 命令实现文档组织规则） |
| [commands/](api/commands/README.md) | **命令实现文档**（按命令分类聚合：control/data/media/interact/system，README 为命令级索引 + 缺文档台账；INDEX 只登记目录级入口；`system.md` 含 **v0.2.33 组网命令状态联动 / 幂等守卫 / 强制下发二次确认**） |

### 后端服务（server/）
| 文档 | 说明 |
|---|---|
| [design.md](server/design.md) | **后端服务设计**（WebSocket 连接管理：心跳/断线/重连/唯一连接/顶旧连接 + 消息推送 + 设备鉴权/昵称 + 命令下发 + 日志上传读取 + REST 管理接口 + 路由包组织） |
| [bridge-supervisor.conf](server/bridge-supervisor.conf) | **supervisord 进程配置模板**（后端 `uv run main.py` 守护 + 一次性 TTS 预热任务 + 测试机 Vite dev 可选段；去 `sudo`、进程组杀、日志切割、部署前置与回滚） |
| [aurelay-relay-troubleshooting.md](server/aurelay-relay-troubleshooting.md) · [aurelay-relay-reconnect-troubleshooting.md](server/aurelay-relay-reconnect-troubleshooting.md) | 音频中继排障 / WiFi↔蜂窝切换重连时序证据专档（历史） |

### 调研报告（research/）
| 文档 | 说明 |
|---|---|
| [esp32-relay-integration.md](research/esp32-relay-integration.md) | **ESP32 继电器项目集成调研**（参考项目结构/功能清单、与 Bridge 现状对照、集成方案 A/B/C 对比、推荐「客户端直连参考中继服务器」落地设计；**已落地实现**：`switch/` 包 + `ui/RelaySwitchPages.kt` + `ui/RelaySwitchIcons.kt`，含连接生命周期/按钮配色/图标还原/窗格网格等细化决策） |
| [ble-key-broadcast.md](research/ble-key-broadcast.md) | **★ 蓝牙钥匙（BLE iBeacon 广播）集成设计 v1.8（SSOT，实现以此为准）**（手机当 peripheral 广播 iBeacon 供 espAutoUnlock ESP32 识别；**P0 已于 2026-11-18 真机通过**（ESP32 扫到 UUID），P1 起保活/状态机/自愈未实现；**§2 决策台账 40 项逐条可追溯**（四轮对话全过程）、§3 对端 12 条硬约定源码实锤 + 原对接文档 3 错 4 漏纠正 + **夜间模式已废止的实锤链**、**§4 定稿复核修正**（Android 无"自定义名字进广播"API→`setName` 需显式确认；首次编号必填防撞号；**静默期直接沉睡、已撤销运动安全阀并记录否决理由**）、§7 生命周期状态机（前台/极空→250ms，宽限 5 分钟，之后 1000ms 慢速保底永不自动停；静默只关 SLOW 且默认 21:00–05:00，夜间用车须保前台或连极空）、§8 自愈（事件驱动 + 60 秒巡检，因「15 秒判 FAR + 60 秒断电 ≈ 75 秒断电门」）、`connectedDevice` FGS、功耗三档 ≤2%/天、验收 8+5+静默专项+72h、P0 卡点分期、**§14.2 v1.3 更正：`-` 占位会被存成真实 mac 导致多手机互相覆盖**；已发 v0.3.007 / code 3007；**v1.6：P0/P1/P2 + 亮屏提速 + 自检四档诊断全部落地**，新增 §11.3 设备名落地形态、§11.4 记录 P2 修掉的两个既有 bug（通知构建误置 showPage 导致落错页 / 「点击去开启蓝牙」不兑现）、**§7.5 亮屏提速（BOOST 100ms/2 分钟：走近通电从 ~8 秒降到 ~1.5 秒，+3 mAh/天）**、§十九 补本项目实现源码索引、**§8.3 巡检真自愈（v0.3.007：原 60 秒巡检读乐观标志位恒判在播、自 P1 起一直空转 → 改为每 60 秒无条件重建 + 蓝牙 STATE_ON 强制重建，并修掉已播时长被清零/通知刷 1440 次）**、**§11.5 自检改为四档诊断**（实测 ESP32 能扫到且车在通电，本机自检却报错 → BLE 单天线不上报自发包，`扫不到自己`不再是失败，并修掉 binder 线程回调 UI / 计数器可见性两个缺陷）、**§二十 运行观测（v0.3.008）**：50 项验收改为「挂机跑 + 上传日志」判读——补齐 3 个取证盲区（服务生命周期零日志 / 巡检无结论 / 无 Doze 上下文）、新增 `BleKeyHealth` 跨进程台账与上传摘要行 `[BleKeySummary]`、日志 4320→1584 条/天、并纠正「上传 5000 行覆盖 3 天」的口径错误（实测全机每天 3600~7500 行，单次上传只覆盖约 1 天、服务端 20000 行只保留 3~4 天）） |
| [esp32-ble-key-integration.md](research/esp32-ble-key-integration.md) | ⚠️ **已被 `ble-key-broadcast.md` 取代（2026-11-18）**：对端作者按经验撰写的对接文档，§一 对端硬约定仍有效，代码/参数/字节账**不得照抄**（错误与遗漏见新档 §1.2） |
| [ble-key-acceptance.html](research/ble-key-acceptance.html) | **★ 蓝牙钥匙统一验收单（v0.3.008，可勾选 HTML）**（**50 项**分 9 组：A 升级安装 / B 基础广播 / C 生命周期与档位 / D 静默失效自愈 / E 通知交互（含 E5 专测 P2 修的误跳页 bug）/ F 静默时段 / G 界面与其他 / H 对端联调 / I 长时间稳定；每项带操作步骤 + 预期 + 通过/不通过/跳过 + 备注，可一键复制结果回传） |
| [ble-key-decision-sheet.html](research/ble-key-decision-sheet.html) | **蓝牙钥匙决策确认单（v0.3.001，可点选 HTML）**（第一轮：已定 27 项方案总览 + 待拍板 19 项逐条选项/自定输入/「再具体讲解」；含 **B8 生命周期策略的可用性失效分析**、versionCode 不可降、iBeacon 字节预算纠正（27+3=30/31，非原文 25）；**第二轮 `ble-key-decision-sheet-r2.html`**：19 项已收口，仅剩 7 项——含**巡检周期必须卡在 75 秒断电门内**（15 秒判 FAR + 60 秒断电）、自检按钮耗电澄清（手动 5 秒 ≠ 常驻扫描）、对端扫描去重"一台手机多行"判断的撤回与更正；**待第二轮勾选后出 `ble-key-broadcast.md` 正稿**） |
| [espauto-unlock-change-request.md](research/espauto-unlock-change-request.md) | **espAutoUnlock 钥匙管理修改要求单（直接交作者执行，非建议稿）**（**19 条**，每条单一方案 + 单一验收，**不设二选一、不设请作者核实**：工具侧钥匙列表可编辑/添加必弹命名框/删除入口+删到0高危确认/已登记标记；固件 `KEY ADD` 只新增（**同名一律拒绝，与 mac/uuid 无关**）、`-` 归一化为空、新增 `KEY SET`（改名/清空字段）、`KEY DEL` 支持 UUID/序号且重名报错、上限可见（ 拒绝只有名字的记录）；**匹配「凭据唯一化」——名字彻底退出匹配**（uuid > mac，名字永不参与），关闭「同型号手环互通」漏洞（荣耀手环 3 名 `honor Band 3-042` 即为例证）、兜底条目不可命中、UUID 归一化；**不新增任何运行时逻辑（开发板省内存）：升级时由作者手工改一次 `config.json` 补 mac**；`SCAN` 按 UUID 去重、短码列、用法常量；**§六 每钥匙独立阈值（未设回落全局）+ 多设备聚合（任一近即通电、全部远离才断电）+ 显示「触发通电的那把」带 RSSI**；附实施顺序（按依赖）+ **§七 名称与参数解析：`KEY ADD` 参数个数校验 + 名称空白校验 + 工具命名框空格替换（防出厂名带空格拼出死记录）**；附 20 条整体验收 + 我方规避现状；基准对端 v0.7.5 / 2026-11-18 定稿） |
| [espauto-unlock-change-request-for-author.md](research/espauto-unlock-change-request-for-author.md) | **★ 同上，给作者的纯净交付版（直接发这个）**（去掉全部内部语境与「我方现状与规避」，新增「五条必须先读通的背景结论」（名字不能当凭据/手环有固定 MAC/手机地址随机/广播名=系统名/ESP32 零常驻开销）+ 改动影响面速查表 + 术语与命令速查 + 反馈格式；19 条技术要求与 20 项整体验收与内部版逐字一致） |
| [barcode-scanner-integration.md](research/barcode-scanner-integration.md) | **快递扫码功能集成调研**（Barcode to PC 参考项目：协议层完整还原 helo/ping-pong/putScanSessions-ACK/离线对账、扫描准确率手段、集成方案对比→推荐自研三端（CameraX+ML Kit 多帧投票）、需要实现的清单与坑；**已实现 v0.1.94**（纯本地闭环）→ v0.2.02 起扫码结果实时上行 PC 端，存储/上传架构见 `research/scan-storage-architecture.md`，原型见 `assets/design/ui-mockup-barcode-scanner.html`） |
| [scan-storage-architecture.md](research/scan-storage-architecture.md) | **快递扫码存储与上传架构（结论文档）**（会话/记录本地 `scan_sessions.json` 权威 + 扫码结果 WebSocket 单向上行 PC 端；回答「本地存储 vs 多端同步」= **本地权威 + 单向推送，非同步**；对照参考项目真同步三件套，给出改造成多端同步的方向；**v0.3.021 起已升级为服务端权威多端同步，见下一行**） |
| [scan-multidevice-sync-design.md](research/scan-multidevice-sync-design.md) | **快递扫码多端同步设计方案（v0.3.021 已实现）**（服务端权威 + 本地缓存 + 实时订阅；scan_store 三表幂等 upsert + LWW + 墓碑 + 全局 rev；设备端记录 id 改全局 UUID、上传状态机 PENDING/SENDING/HIT/DUPLICATE/MISS/FAILED + 待重传标记、结果随同步广播到其他设备；存量迁移同日会话按日期合并；PC 端零改动。改前留档台账 `dev/scan-sync-change-ledger.md`） |
| [salesrecord-remote-integration.md](research/salesrecord-remote-integration.md) | **SalesRecordRemote 售后管理系统集成调研**（参考项目三端结构/服务端 REST+WS 契约实锤/客户端功能清单/与 Bridge 现状对照/集成方案：客户端直连参考服务器+底部导航插「销售」Tab+桌面交互→触屏映射表/语言差异防 bug 清单；**已实现 v0.2.09**，`app/.../sales/`+`ui/SalesPages.kt`，交互原型见 `assets/design/ui-mockup-sales-page.html`） |
| [vnt-mesh-integration.md](research/vnt-mesh-integration.md) | **VNT 组网（虚拟局域网 / SD-WAN）集成调研**（三仓库全景 + 2.x `com.vnt` 绑定 API 面与调用时序 + Android VPN 硬约束 + **官方预编译 so 产物方案与校验** + 运行期刷新机制源码实锤 + Bridge 现状对照 + 方案对比（推荐 JNI 内嵌）+ 落地设计/坑清单/9 项决策/开工核对清单；**v0.2.30 曾实现 2.x（§十三 记录，历史）**：`com/vnt/*.java` + `my/bridge/com/vnt/` + `ui/VntPages.kt` + 主页第 5 Tab + `vnt_start/vnt_stop/vnt_status` 三条命令；**★ v0.2.131 起核心升级为 2.x（vnt-dev v2.0.12），接入自建 vnts2（`quic://039039.xyz:31008` + `tcp://039039.xyz:31008`）**；v0.2.32~v0.2.130 的 1.x（官方 VntApp v1.2.9 Java JNI 版）实现**已作废，仅作历史记录**（§十三 的 1.x 差异说明保留为回滚参照）；**真机互通验证待做**，原型见 `assets/design/ui-mockup-vnt-mesh.html`，改前留档见 `docs/dev/vnt-integration-change-ledger.md` §八） |
| [center-server-wechat-integration.md](research/center-server-wechat-integration.md) | **微信中心服务器（center-server）前端集成调研**（参考项目结构/前端真实功能与实例账号上下文/REST+WS 契约实锤/与 Bridge 现状对照与保活·工具箱取舍/推荐 `wechat/` 包与「主页·微信·销售·设置」导航方案/风险与分期；**已拍板形态：微信页沉浸 + 页内底部二级 Tab + 状态条仅断线显示 + 账号选择移入输入栏 + 后台常驻收消息（进程级连接、不新增前台服务）+ 工具箱占位 + 附件存 `/sdcard/bridge/wechat/` + 提示音与通知**；**已实现 v0.2.20**：`app/.../wechat/` 全套（进程级常驻连接/通知与提示音/富媒体与下载器）+ `ui/WechatPages.kt` + `ui/WechatMedia.kt` + 底部导航「主页·微信·销售·设置」；仅**真机验证待做**，交互原型见 `assets/design/ui-mockup-wechat-page.html`） |
| [sshd-integration.md](research/sshd-integration.md) | **客户端 SSH 服务器（sshd）集成调研**（需求=SFTP 文件管理+远程终端、UI 开关+命令体系控制；平台硬约束盘点（minSdk 24 vs NIO2 API 26、BC provider、W^X、scoped storage、Doze）；四方案对比——**推荐方案 A：Apache MINA SSHD 2.20.x 纯 Java 内嵌 + sshd-mina 传输层**（零 NDK 零安装），Dropbear NDK / Termux 搬运 / Go gomobile 作废或备选；替代协议对照（FTP/WebDAV/SMB/ADB over WiFi）SFTP 全优；落地设计：`ssh/` 包 + `specialUse` 前台服务（照 VNT 模式）+ `ssh_start/stop/status` 三命令（v0.2.33 状态联动全套）+ VNT 虚拟网协同 + 双档存储暴露面 + 11 条坑清单 + 分期 P0/P1/P2 + 决策清单；**决策已全部拍板（2026-11-02）**：端口 8022 / 首启随机密码可改可持久化 / P0 直接申请全盘 / P0 完整 sh / `ssh_start,ssh_stop,ssh_status`；交互原型见 `assets/design/ui-mockup-ssh-page.html`；**未实现，可开工**） |
| [accessibility-enrichment.md](research/accessibility-enrichment.md) | **无障碍能力丰富化调研：对标 AutoX.js**（动作层移植 + 耗电评估 + 实施方案；**已落地**：`access/automator/` 24 文件 + `BridgeAccessibilityService` + `BridgeKeyboard` + 7 条 ui_* 命令） |
| [automation-benchmark.md](research/automation-benchmark.md) | **流程自动化对比评估：Droidline vs AutoX.js**（两者分别是什么流程自动化 + 工程能力借鉴优先级 P0/P1/P2） |
| [automation-roadmap.md](research/automation-roadmap.md) | **自动化平台两阶段路线图**（① 控件探查工具 + ② Python RPC；**已实施 A/C 阶段**：点击三级降级/选择器 DSL/IME 兜底 + rpc_start/stop/status + 10 端点 HTTP server + token 鉴权 + Python SDK） |
| [droidline-feature-inventory.md](research/droidline-feature-inventory.md) | **自动化功能全量清单（Droidline + AutoX 逐行梳理）**（逐行读两个项目源码：Droidline 48 主源码文件 + AutoX runtime/api + inputevent + image 全能力；Droidline「脑+神经+眼睛」全收、AutoX「手+感官」补缺（devices/APP/按键模拟/图像找色/Shell/Media/Files/Sensors）；~100 项能力全景 + 明确取舍；自动化模块实施总蓝本。**已按本清单实施 v0.2.40**） |
| [automation-directory-separation.md](research/automation-directory-separation.md) | **自动化模块目录分离方案**（第一步：三端自动化代码收敛到 `com/automation` 包，11 子包 a11y/automator/query/input/device/notification/rpc/commands；服务端/前端拆分 + 迁移步骤 + 命名约定 + ColorFinder 去 OpenCV 坑。**批次 0 已迁移完成**） |
| [automation-implementation-plan.md](research/automation-implementation-plan.md) | **自动化模块实施路线**（第三步：批次 0 目录分离 → 批次 1 关系查询+错误码 → 批次 2 动作层 ~30 命令 → 批次 3 设备+应用 → 批次 4 输入+找色+传感器+文件+媒体 → 批次 5 通知子域+RPC 端点 → 批次 6 SDK 视觉 → 批次 7 P2 后置。**批次 0-6 已实施（v0.2.40），批次 7 P2 暂不做**） |
| [automation-summary.md](research/automation-summary.md) | **自动化模块阶段性总结**（已交付物总览、能力全景、与 Droidline/AutoX 对照结论、待真机验证清单 §五、遗留 TODO、下一步；功能怎么用见 `guides/automation.md`） |
| [jikong-bms-integration.md](research/jikong-bms-integration.md) | **极空（JK BMS）保护板集成调研**（极空是什么、BLE 协议/UUID 反编译实证、官方 APP 界面、复刻+远程中转方案、命令清单、分期落地；**已实现 v0.2.55**：`jikong/` 全套 + `ui/JikongPages.kt` + 服务端/后台极空页） |
| [jikong-proximity-autoconnect.md](research/jikong-proximity-autoconnect.md) | **极空「靠近自动连接」需求与调研**（需求最终版 V2、autoConnect 挂起方案选型、省电量化 <0.5%/天、实现设计 §三、握手剖析 §四；**已实现 v0.2.107→109**：`JikongProximityService` + 半死链直连重建自愈） |
| [jikong-handshake-fix.md](research/jikong-handshake-fix.md) | **极空「半死链唤醒」握手修复专档**（问题冻结、基线锚点、单变量实验纪律、实验①~④矩阵与卡片、兜底方向；结论见 `jikong-summary.md` §四） |
| [jikong-summary.md](research/jikong-summary.md) | **极空功能阶段性总结**（交付物总览、能力全景、真机验证结论、遗留 TODO、下一步；**功能阶段性完成**，功能怎么用见 `guides/jikong.md`） |
| [nvr-monitor-integration.md](research/nvr-monitor-integration.md) | **监控功能集成调研（NVR 8200 统一控制台）**（四大功能实时预览/事件/云端/延时摄影 + hub 代理 vs 单节点直连的路径前缀语义 + 客户端直连 `86.74.128.68:8200` REST API；**已实现 v0.2.140→v0.2.160**，里程碑见 `CHANGELOG.md` 顶部「监控功能里程碑」） |
| [tailscale-integration.md](research/tailscale-integration.md) | **Tailscale 组网集成调研**（tsnet + gomobile 路线、userspace/SOCKS5 vs TUN 模式硬约束、与 VNT 互斥性分析；**v0.2.156 曾接入后因「与 VNT 互斥 + 单向互通」完全回退（v0.2.157 出包），本档仅作「未采用方案」存档**，回退脉络见 `CHANGELOG.md` 监控里程碑「脉络六」） |
| [immich-integration.md](research/immich-integration.md) | **Immich 相册集成调研**（自托管 Google Photos 替代品：仓库含安卓端源码 `mobile/` Flutter 版 + REST/OpenAPI 协议（鉴权三体系、核心端点 Stable 状态逐一核实、timeline 端点 Internal 警示）；嵌入方案对比→**推荐原生 Compose 复刻 + 客户端直连**（同监控模式，Bridge 服务端零改动），可复用 ZoomableImageView/MonitorPlayer；部署门槛 Docker+6GB RAM、AGPLv3 许可证纪律、坑清单与 6 项决策清单；**已实现（2026-11-16，`app/.../immich/` 16 文件约 5670 行，随 v0.3.008 同批入库）**） |
| [familytree-integration.md](research/familytree-integration.md) | **家谱（familytree）集成调研**（三端系统 FastAPI + SQLite 后端 / Vue3 Web 前端 / PyQt5 PC 客户端；前端已做移动端适配 + baseURL 相对路径 `/api` 同域托管，一个 URL 拿页面+接口；后端接口契约逐一核实（读公开 / 写 admin / 用户 super_admin）；方案对比→**推荐 WebView 内嵌**（复用 AdminWebPage 范式）；**已实现 v0.3.020**：`my.bridge.com.familytree` 包 + 工具页宫格「家谱」入口（第二位、复用 favicon 图标），登录态走 localStorage + domStorageEnabled 过渡，真机验证双指缩放正常） |
| [news-aggregator.md](research/news-aggregator.md) | **★ 新闻聚合（纯文字）集成定档 v0.3.026→v0.3.029（SSOT）**（工具页宫格「📰 新闻」→ 原生 Compose 全屏页；**纯客户端直连公开接口，零服务端/零音频/零 API Key**；借鉴 wxhelper PC 端同名工具的「数据源清单 + 解析口径」不照搬 UI；12 源（热榜 6 百度/头条/微博/B站/掘金/HN + 资讯 6 知乎日报/IT之家/少数派/Solidot/人民网/中新网）；8 类 JSON 解析 + RSS/Atom 解析（XmlPullParser + 编码检测）+ 协程并发单源隔离；UI：左侧可收缩边栏（宽度 IntrinsicSize 自适应 + 状态持久化 NewsPrefs）+ 聚合榜单交错合并去重 + 内嵌 WebView 打开原文；音频版 v0.3.025 曾落地后**完全回退**，本文档含需求演进与坑/边界） |
| [聚合监控集成设计.md](research/聚合监控集成设计.md) | **★ 聚合监控集成设计（SSOT，参考项目 NVR/client，2026-12-17 定档，v1.49/v0.3.076 真机验收：云台控制大类定档（Wosee/乔安/小翼旋转正常 + 面板自由拖动按摄像头记忆 + 和家亲/千里眼全平台入口置灰，偶发超时/CLOSE/切流已归因）；v0.3.075 真机验收云对讲定档）**（主页顶部新增独立 Tab「聚合监控」，与现有「监控」页零关系；六平台分期直连：Wosee/大华/小翼/乔安/和家亲/千里眼；P1 骨架 + 千里眼登录/设备/封面/RTSP 直播；仅 64 位 Android；仅免费功能；云对讲Wosee/乔安/和家亲/千里眼已实装，千里眼事件仍不接入） |
| [聚合监控消息告警页面设计.md](research/聚合监控消息告警页面设计.md) | **★ 聚合监控消息告警页面移植设计（v1.4，2026-12-19 v0.3.068 体验优化）**（逐行梳理参考 Python 客户端消息页/存储/预热器/五平台告警接口与踩坑；含锚点模型、本地先行、视角锚定、缩略图解密与缓存、管理清理、大华图片解密、GST/CM2P-S 事件录像、补图统计/卡片直下/原图优先、筛选回顶/播放器双击返回等优化记录） |
| [聚合监控功能进度表.md](聚合监控功能进度表.md) | **★ 聚合监控六平台功能进度台账**（对标参考 Python 客户端四分文档表：音视频/消息/云对讲/云台控制；逐平台标记已打通/部分打通/待完善/待开发/不支持；含参考原表基线与逐版本更新记录；每修复一项立即更新） |
| [query-tools.md](research/query-tools.md) | **★ 信息查询工具集集成定档 v0.3.030→v0.3.032（SSOT）**（工具页宫格 5 入口：📅历史今天/💰今日金价/📈金价趋势/⛽今日油价/🌦️天气预报；借鉴 wxhelper nonebot `query/`+`history_today/` 的「数据源 + 解析口径 + 参数语义」不照搬 matplotlib；**纯客户端直连公开接口**（历史今天本地 assets 4.26MB 零网络，仅天气需 key）；数据源 6 类（jijinhao 实时/东方财富日 K/百度油价/和风天气/本地历史 JSON）；共享 `QueryChart.kt` Canvas 自绘折线/阶梯线（**涨红跌绿** + 点选看数值 + 双指缩放/拖动平移/双击复位）；天气多天预报 10/15/30 付费档自动降级 7 天；`QueryPrefs.kt` 记忆城市） |
| [黄历工具集成设计.md](research/黄历工具集成设计.md) | **★ 黄历工具集成定档 v0.3.088（SSOT）**（参考 `references/huangli-0.7.0.apk` 黄历查查 0.7.0 原生重绘；参考应用未开源，其 JS 内嵌 6tail lunar-javascript，本项目采用同源开源库 **lunar-java 1.7.9（MIT）**；工具页「📜 黄历」→ 原生 Compose 全屏页：首页今日黄历/万年历 1901-2100/择日 15 项×30/60/90 天+天气防雨/生活 8 子页（每日小历·五行穿衣·节气节日·祈愿抽签·日期工具·术语百科 439 条·时辰养生·梦境手记）/我的（安排+本地提醒·祈愿·收藏·10 套主题）；本地 assets 提取 8 份参考数据约 350KB，仅天气联网；含算法口径/代码结构/边界说明） |
| [实时公交工具集成评估报告.md](research/实时公交工具集成评估报告.md) | **实时公交（Trackr/车来了/高德）工具页集成评估（未实施，仅内部研究学习前提）**（文章基于 Trackr v0.1.x：当前上游 v0.2.x 已移除内置车来了数据源，但旧版 v0.1.13 保留完整 `ChelaileCrypto/ChelaileApiClient/ChelaileTransitProvider` 可参考重写；已核查文章事实、Bridge 工具页匹配度、方案 A 原生轻量重写+可插拔数据源 / B 旧版车来了协议直连 / C 整包移植 / D 静态查询 / E WebView 对比、高德 SDK Key 与 ABI 影响、风险与分期；结论：采用方案 A+B 组合，先做旧协议冒烟验证再在工具页原生实现） |
| [实时公交工具集成设计.md](research/实时公交工具集成设计.md) | **★ 实时公交工具集成设计（SSOT，定档 v1.0：2026-12-22 用户确认定档，实施唯一依据）**（工具页「🚌 实时公交」一步到位：车来了直连数据源（旧版 v0.1.13 协议：域名/端点/默认参数/请求头/MD5 签名/AES 解密/信封解析；已实测城市列表与搜索接口当前可用，旧兜底城市 ID 已失效需用线上快照；含域名轮换、自定义域名覆盖、协议解析容错、缓存降级、诊断自检设计）；高德 SDK + Web 一体化（3dmap-location-search 11.3.100 + Web 算路兜底；Web Key 已实测可用；Android 平台 Key 已提供并确认平台类型，待真机验证绑定与降级）；功能清单（首页/搜索/线路横纵走向图+车队雷达/站点多站台+一起等/高德路线规划+地图/收藏/追踪/到站与定时提醒/常驻通知/我的诊断）；已确认不做桌面小组件/长辈版/乘车码/小米焦点通知；架构、文件清单、轮询缓存、错误降级、实施顺序与验收标准） |
| [视频播放器工具集成评估报告.md](research/视频播放器工具集成评估报告.md) | **视频播放器（MyPurePlayer v1.1.5）工具页集成与默认播放器评估（未实施）**（核查上游：MIT、107 文件/约 6.29 万行、Kotlin 2.4.21/AGP 9.5.1/compileSdk 37/Media3 1.11.1、仅 arm64、官方 APK 10.8MB；源码缺 `.tmp/ffmpeg-build` 与 `libmppffmpeg.so` 构建输入；对照 Bridge 工具链代差/Media3 1.4.1/三 ABI/依赖冲突/生命周期；方案 A 整包合并 / B 独立 APK+工具页入口 / C 裁剪核心移植 / D 自建轻量播放器对比；默认播放器机制：RoleManager 无媒体播放器角色、无法代码强制设为默认，只能 VIEW intent-filter 成候选 + 用户「始终」确认，MyPurePlayer 已具备 filter；结论：原推荐方案 B；用户追加「单 APK、不额外安装 APP」约束后，§九 改为推荐方案 C-1：Bridge 内新增 `my/bridge/com/player/` 精简播放器（沿用 Media3 1.4.1）+ 工具页入口 + 导出 `PlayerActivity` 承接默认播放器，仍由用户选「始终」确认） |
| [收音机工具集成评估报告.md](research/收音机工具集成评估报告.md) | **收音机（wxhelper 在线收音机 × 找Tab 电台随身听 × 开源同类）工具页集成评估（前期调研；v0.3.116 已落地页内原型实现，后续全量优化见下方 SSOT）**（拆解自有 PyQt5 版 1588 台多源/测速切源/音波控件与 zhaotab 407 台复古面板/归一化搜索/睡眠定时/冻结静音检测/自动换台/空 Referer 兼容；归纳两者共性：内置台库开箱即用、地区+类别+搜索、多源兜底与格式兼容、收藏/最近/续听、拟物化电平反馈、状态可见、免费直连；开源对照 Tune Roam（MIT，镜像探测/离线快照/只读响应头探活/12s 看门狗/MediaSessionService/onMetadata 曲名/AudioProcessor 响度统一）、Transistor（MIT）、RadioDroid（GPLv3 仅功能对照）、AMARadio/WRadio/Shiyin-Player/net-redio、Radio Browser 公共域目录；评估 Bridge 可复用 Media3 1.4.1 + OkHttpDataSource + AudioEnhance AudioProcessor + SharedPreferences 与 manifest 已声明前台服务权限；推荐工具页「📻 收音机」原生 Compose 全屏页，找Tab 407 + 自有 wxhelper 1588 合并清洗去重为 1643 台（data/radio/stations.json，脚本 tools/radio/build_radio_catalog.py；精选 31 台；FM 369 / AM 32 / 双频 6 / 频道 1248；山东 107 台），支持全部 / FM 调频 / AM 中波 / 频道 四档（频率升序、首尾回跳）与双频副标记，一期页内播放 + 多源自愈 + 睡眠定时 + 音波/VU，二期 MediaSessionService 后台/通知/锁屏/耳机/蓝牙；含 JSON 结构、播放状态机、阈值、文件清单、接线点、分期验收、风险与待拍板事项） |
| [收音机工具全量优化实施设计.md](research/收音机工具全量优化实施设计.md) | **★ 收音机全量优化实施设计（SSOT，2026-12-25 定档，不再区分一期/二期与 P0/P1/P2；实施唯一依据）**（基线 v0.3.116 页内原生原型实现已上传魔百盒；全量 R-01~R-40 优化项落盘：MediaSessionService 后台播放与前台通知/锁屏/耳机/蓝牙/车机控制、通知权限与通知点击导航、音频焦点/来电/拔耳机与视频/聚合监控/蓝牙媒体键监听互斥矩阵、睡眠定时服务化与持久化、源健康持久化/测速排序/下一台预探测/断网恢复、响度统一与 ICY 曲名、远程目录服务端接口与客户端增量更新、自定义电台 CRUD、M3U/PLS 导入导出、拼音搜索与历史、动画省电/LazyColumn/旋钮重组/无障碍、日志与真机验收矩阵、发布收尾与 guides/收音机.md；**v0.3.117 已按本文完成 R-01~R-40 代码实施、本地编译通过、服务端目录接口上线并上传魔百盒（sha256 校验一致）；v0.3.118 修复响度统一杂音；v0.3.119 修复划掉任务误停播、增加上次成功流源记忆与音频打断自动恢复；R-38/R-39 真机验收待设备连接执行**；含目标架构、D-01~D-09 决策、R 项逐条验收、实施记录表与严格按序实施步骤） |
| [斗地主游戏集成可行性报告.md](research/斗地主游戏集成可行性报告.md) | **斗地主游戏集成可行性评估（原型定稿；v0.08.001 已严格按 HTML 原型落地 Android 原生实现，v0.08.002 修正专用图标与点击即强制横屏，均已上传魔百盒）**（分析找Tab 网页版斗地主：三座位/叫分 1-3 分/完整牌型/提示/炸弹倍数/春天/战绩/本地存档/规则弹窗；调研 DouZero、songjian-doudizhu、busun/doudizhu、ratel、权重 AI、RLCard 等开源项目与技术资料；结论：可行，推荐放在游戏中心第 2 格替换占位、不在工具页重复加入口，原生 Compose + 纯 Kotlin 规则引擎 + 轻量启发式 AI，不引入 WebView/DouZero 模型/版权素材；**强制横屏**（进入切横屏、退出恢复，放大双 AI 角色/牌数/底牌/出牌区/手牌；出牌区改为与手牌同款清晰牌面）；**成熟开源借鉴**：规则/牌型/测试以 MIT 的 decklet 斗地主插件为蓝本移植，功能参考 new985211/fight-the-landlord（GPL-3.0 只参考不拷码）与 TiezMind/Landlords（无 LICENSE 仅参考流程，不拷源码/素材）；**经典腾讯玩法 1:1 机制**已升级为叫地主→抢地主→加倍→出牌（明牌/超级加倍待确认）；**音效不爬取腾讯原版**（版权限制），改用原创合成音效包或 CC0 素材；功能号 08 → 建议首个版本 0.08.001/8000001；含入口与返回层级、文件清单、资源生命周期、一期范围与不做边界、风险对策、验收清单与待确认项；交互原型 [ui-mockup-doudizhu.html](../assets/design/ui-mockup-doudizhu.html) 为横屏可玩原型：重构为找Tab 风格深绿绒布金框牌桌/木牌座位/清晰奶油牌面；手牌动态间距+选中不遮挡+10px阈值单击不误触+拖动连选；出牌区完整清晰牌面；经典叫地主→抢地主→加倍流程；AI 三档难度（简单/普通/困难，设置持久化）与启发式算法说明（见报告 §5.4）；记牌器/本地存档续玩/快捷键；音效与交互：借鉴 B站 BV1Yy4y1N7Fb 新增顶部常驻 15 档记牌条、中央大字报牌动画、精确念牌名（67 条按牌点语音：对三/对四/三个五带一等）、不出随机念（不出/要不起/不要/过）、AI 剩 1/2 张提醒、AI 回合预选牌；音效体系含 23 条动作语音 + B站 BV1Ksng6bEqK p1 BGM + p2 AI 切分 28 条角色台词 + 原创“嘣”爆炸/飞机引擎特效 + Kenney CC0 纸牌音效；当前仅本地个人学习研究、不上传仓库；来源见 assets/design/sounds/音效来源与许可.md 与 voice_pack/AI切分清单.md）） |
| [游戏中心与五子棋原生实现设计.md](research/游戏中心与五子棋原生实现设计.md) | **★ 游戏中心（九宫格）与五子棋原生实现设计（SSOT，2026-12-25 定档并已实施发布 v0.3.120）**（工具页新增「🎮 游戏」→ 原生 Compose 全屏九宫格游戏中心 → 首个内置游戏五子棋；不引入 WebView/新依赖；五子棋一档到底做全低/中/高优化：9 格窗口棋形查表（活四/冲四/跳四/活三/跳活三/眠三/活二等）、增量评估、候选生成排序、必赢/必防/活四/双四前置、Alpha-Beta 迭代加深 + 置换表 + 杀手/历史启发 + 威胁延伸 + 时间预算、VCF/VCT 威胁搜索、开局库、三档难度与拟人扰动；后台单线程 + 代次令牌防过期落子；完整交互（15 路无禁手连五胜、执黑执白、悔棋、认输、新局、计时、战绩持久化、胜负连线高亮）；含架构/文件清单/接口接入点/G-01~G-29 实施记录/验收标准/风险与默认决策；`bridge-v0.3.120.apk` 已上传魔百盒） |
| [白噪音混音台工具集成设计.md](research/白噪音混音台工具集成设计.md) | **★ 白噪音混音台（声境）工具集成设计（SSOT，2026-12-26 定档，现行 v0.3.131 阶段完成）**（参考找Tab `/white-noise`：16 种声音/4 预设场景/声场光球拖动/漂移/定时/自定义场景/随机组合/分享/持久化；v0.3.123 初版方案二离线 48 个 WAV 采样试听差距大 → v0.3.124 按用户拍板改为**方案一原生实时合成全量移植**：提取参考站 Web Audio 合成器算法，新增 `WhiteNoiseDsp.kt`/`WhiteNoiseSynths.kt` 实现 48kHz 立体声 16 声音实时合成（6 秒噪声库 + 随机 LFO 游走 + 泊松随机事件 + 双二阶滤波 + 立体声声像 + 共享混响 + 主压缩器）、溪流 64 秒 PCM 采样、重写 AudioTrack 引擎（详见 §3.6 与 §10）；前台服务 + 通知栏控制 + 音频焦点与收音机/视频互斥；**v0.3.124 实时合成重做、v0.3.125 顶栏停止与光球长按移除、v0.3.126 停止/退出页面全量释放音频资源、v0.3.127 MediaSession + MediaStyle 音频类通知与焦点退避/自动恢复（对齐收音机）、v0.3.128 通知停止动作修复、v0.3.129 通知改用 Media3 MediaSessionService（标准播放/暂停切换暂停与恢复 + 自定义「■ 停止」）、v0.3.130 强制通知按钮布局、v0.3.131 自定义动作对齐收音机「定时 + 停止」双按钮修复 ColorOS 媒体卡片不显示停止均已编译打包并上传魔百盒（sha256 校验一致）；使用文档见 guides/白噪音.md**） |

### 管理后台（admin/）
| 文档 | 说明 |
|---|---|
| [design.md](admin/design.md) | **管理后台设计**（Vue3 + Element Plus Web 前端：设备管理/命令下发/日志查看/消息推送/连接监控/仪表盘 + 简单管理员鉴权 + 对接服务端 REST 接口） |
| [client-embed-admin.md](admin/client-embed-admin.md) | **客户端内嵌管理后台设计**（形态 A：admin 由 nginx / 开发机托管、`VITE_API_BASE` 留空走同源相对路径、App WebView 加载可配置 URL、返回键与移动端/横屏适配） |
| [environment-matrix.md](admin/environment-matrix.md) | **生产 / 测试环境配置对照（白话版 · SSOT）**（三处地址取值、Mermaid 链路图、端口地图、15080/301 实测结论、改前改后、生产/测试步骤、界面位置纯文字路径、只读验收命令） |
| [bridge-admin.conf](admin/bridge-admin.conf) | **nginx 站点配置模板**（15443 静态 dist + `/api` `/ws` `/d` `/download` `/static` `/health` 反代、WebSocket Upgrade 头、`X-Forwarded-Host $http_host`、SPA fallback、缓存策略；末尾附验证清单，与 `wxhelper.conf` 同 server_name 时二选一） |

### 跨项目通用引用（不在本仓库内）
| 文档 | 说明 |
|---|---|
| **通用机器台账** | **跨项目通用基础设施台账**（机器命名/组网 IP 分配/凭据/SSH 免密/链路优先级），物理文件存于用户级公共目录 `C:\Users\Administrator\.workbuddy\通用机器台账.md`，不在本 git 仓库内。涉及 VNT 组网服务端（mbh/魔百盒）、写代码机（zaomai/早买）、SSH 免密、Tailscale/VNT 组网地址等**跨机器信息时，先查此台账** |

---

## 📁 目录速查

| 目录 | 用途 |
|---|---|
| `app/` `core/` `feature/` | 代码（应用模块架构，Android 客户端） |
| `server/` | Python 后端服务（FastAPI + WebSocket，独立服务） |
| `admin/` | 管理后台（Vue3 + Element Plus Web 前端，独立服务） |
| `docs/` | 项目文档 |
| `assets/` | 静态资源源文件 |
| `data/` | 数据类文件 |
| `references/` | 参考源码（只读） |
| `tools/` | 工具脚本 |

---

*目录组织规则详见 [architecture/directory-convention.md](architecture/directory-convention.md)。*