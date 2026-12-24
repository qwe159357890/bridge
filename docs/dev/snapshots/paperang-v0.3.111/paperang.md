# 喵喵打印机（paperang）命令实现文档

> 分类 key = `paperang`，对应 `command_catalog.py` 的 category。喵喵机（Paperang_P1S）通过
> **经典蓝牙串口（SPP）**通信，PC 端排版渲染 1bpp 位图，经安卓服务器中转，由手机蓝牙连接打印机打印。
> 对接约定见 `center-server/docs/喵喵打印机-给安卓作者的对接文档.md`。

## 架构与数据流

```
PC 客户端（喵喵打印机窗口，排版 + 渲染 384 点宽 1bpp 位图）
   │  ① POST /api/commands 下发命令（15160，command 白名单校验）
   ▼
安卓服务器（server/app/core/command_catalog.py）
   │  ② WebSocket 命令通道
   ▼
安卓手机 App（CommandModule → PaperangCommandExecutors）
   │  ③ PaperangSession 蓝牙 SPP 打印
   ▼
喵喵机 Paperang_P1S
```

- **客户端**：`paperang/PaperangCommandExecutors.kt`（命令执行器）+ `PaperangSession.kt`（蓝牙会话/协议探测/打印时序）。
- **服务端**：`core/command_catalog.py` 的 `paperang` 分类与两条命令；下发校验/回执落库复用既有逻辑，无需改动。
- **连接模型**：每条命令独立建会话（connect-per-command），用完即关；与页面内 `PaperangUi` 的会话相互独立。

## 命令语义

### paperang_connect 连接喵喵机
- 参数：无。
- 连接打印机 → `probe()` 探测协议（A5/02）与设备信息 → 查询电量。
- 成功回执为 JSON（键名 snake_case）：`device_name` / `protocol`（`02` 或 `A5`）/
  `firmware`（仅 02 协议） / `serial`（仅 02 协议） / `battery`（int 或 null）。
- `probe()` 返回 false 时按失败回执，PC 端显示失败原因。

### paperang_print 打印
- 参数：
  - `data`（必填）：base64 编码的 1bpp 位图，宽 384 点、每行 48 字节、`1`=黑、最高位=最左像素；不裁剪空白行。
  - `density`（可选，默认 75）：浓度字节 0–255；PC 端浅/标准/深 = 55/75/95（仅 Protocol_02 生效）。
  - `copies`（可选，默认 1）：打印份数 1–20。
- 校验 `data` 长度必须能被 48 整除；连接 → 探测 → `setDensity` → 连续 `printData` N 份 → 关闭会话。
- 成功回执为文本，例如：`已打印 2 份（宽 384 点、高 211 行、约 5.3 厘米）`。

## 实现要点

- `PaperangSession` 补充 `serial` / `firmware` 只读字段，`probe()` 的 Protocol_02 分支填充；
  `probe()` 中默认浓度 75 保留，打印命令在 `probe()` 之后显式 `setDensity` 覆盖。
- `setDensity` 仅 Protocol_02 生效（A5 浓度机制不同，直接忽略）。
- 打印时序复用 `printData` 的节流（`BURST_ROWS` 连发 + `PACE_ROWS_PER_SEC` 匀速），无需改动。
- 命令执行器运行在 `BridgeWebSocketClient` 的 IO 协程中，蓝牙阻塞调用可直接写。
