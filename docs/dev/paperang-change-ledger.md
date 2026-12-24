<arg_value># 喵喵机打印（Paperang_P1S）改前留档台账

> 项目铁律：动任何既有文件之前，先在此**逐字固化改前原文**，改完回填改后内容，并附回滚配方与触发信号。
> 模板源自 `docs/dev/heartbeat-inventory.md` §8。
>
> **状态**：最小验证（v0.3.096）——代码完成、编译通过、帧层单元测试 5 项通过，
> 安装包已发布到 mbh 更新通道，**真机验证进行中**（见 §五）。
>
> | 版本 | 内容 | sha256 / 字节数 |
> |---|---|---|
> | 0.3.096（21:26） | 最小验证首版：只做 Protocol_02，注册帧无应答即判失败 | `0F89C51D…22CF6FA` / 167,243,955 |
> | 0.3.097（21:40） | 诊断版：先发 A5 探测帧再定协议，两种协议都支持打印；注册帧重试 3 次；新增「③ 不注册直接打印」 | `D9349DE9…96A1581` / 166,880,994 |
> 协议依据：`O:/pythonWork/NVR/docs/喵喵机/侦察报告-作业帮喵喵机APK静态逆向-打印链路.md`
> 与参考实现 `O:/pythonWork/NVR/scripts/mmq_test/paperang_protocol.py`（均为 NVR 项目产物，不在本仓库）。
>
> **范围（用户 2026-12-22 拍板）**：只适配 Paperang_P1S 一款，只做基础打印。
> 仅经典蓝牙 SPP + 图片打印；BLE 机型、云打印机、文字排版、标签纸均不做。
> 帧协议原定只做 Protocol_02；v0.3.097 起同时支持 Protocol_A5（真机上注册帧无应答后补上，见 §五）。

---

## 一、改动总览

| # | 文件 | 改动性质 | 风险 | 回滚方式 |
|---|---|---|---|---|
| 1 | `app/src/main/java/my/bridge/com/ui/ToolsPage.kt` | 工具列表追加一项 + `when` 追加一个分支 + 追加一行 import | 低（纯追加） | 按下方改前原文还原 |
| 2 | `app/src/main/java/my/bridge/com/ui/MainScreen.kt` | 覆盖层区追加 4 行挂载 | 低（布尔为 false 时零组合） | 删除该 4 行 |
| 3 | `app/build.gradle.kts` | 版本号 0.3.095→0.3.096 + 两行版本注释 | 低 | 按改前原文还原 |
| 4 | `docs/CHANGELOG.md` | 顶部插入一个里程碑小节（纯新增） | 无 | 删除该小节 |
| 5 | `server/data/updates/update.json` | 仓库副本同步为 0.3.096（生效的是 mbh 上那份） | 低 | 从 mbh `.bak/update.json.v095` 还原 |

新增文件（无需回滚，删除即可）：

```
app/src/main/java/my/bridge/com/paperang/PaperangProtocol.kt
app/src/main/java/my/bridge/com/paperang/PaperangSession.kt
app/src/main/java/my/bridge/com/paperang/PaperangPage.kt
app/src/test/java/my/bridge/com/paperang/PaperangProtocolTest.kt   （仓库第一个单元测试）
```

无需新增任何权限：`BLUETOOTH_CONNECT` 清单已声明（SPP 连接在 Android 12+ 只需这一项运行时权限），
不走蓝牙发现（按名称查已配对设备，查不到按已知 MAC 直连），所以不需要 `BLUETOOTH_SCAN`。

### 1.0 回滚配方

触发信号：工具页点击「喵喵机打印」崩溃；进入工具页宫格错乱；手机检查更新后异常。

```bash
git checkout -- app/src/main/java/my/bridge/com/ui/ToolsPage.kt   # 仅当该文件无其它在途改动时使用
```

注意：v0.3.096 改动时工作区有大量在途未提交改动（到 v0.3.095），**不要整文件 checkout**，
按下面 §二 的改前原文手工还原三处即可，然后删除 `paperang` 包。

---

## 二、改前原文（逐字固化）

### 2.1 `ToolsPage.kt` — 三处锚点（2026-12-22 改前）

**锚点 A：import 区末尾**

```kotlin
import my.bridge.com.query.WeatherUiState

/**
 * 「工具」页（v0.2.15x，替换原底部「管理」位置）。
```

**锚点 B：`when (item.name)` 末尾**

```kotlin
                            // 「实时公交」宫格 → 实时公交页（v0.3.091，车来了直连 + 高德 SDK/Web 一体化）
                            "实时公交" -> BusUiState.open()
                            else -> Toast.makeText(context, "「${item.name}」功能开发中", Toast.LENGTH_SHORT).show()
```

**锚点 C：工具列表「实时公交」与「计算器」之间**

```kotlin
    ToolPlaceholder("🚌", "实时公交"),
    ToolPlaceholder("🧮", "计算器"),
```

### 2.2 `MainScreen.kt` — 覆盖层区锚点（2026-12-22 改前）

```kotlin
            // 黄历页（v0.3.088，工具页「黄历」宫格进入）：今日黄历/万年历/择日/生活/我的。
            if (my.bridge.com.huangli.HuangliUiState.showPage) {
                my.bridge.com.huangli.HuangliPage()
            }
            // 退出提醒冒泡（内容区底部居中，自动 2 秒消失）。
```

### 2.3 `app/build.gradle.kts` — 版本段（2026-12-22 改前）

```kotlin
        //   均经高德逆地理编码显示具体地址，失败才降级为“当前位置 纬度,经度”。
        versionCode = 3095
        versionName = "0.3.095"
```

---

## 三、改后回填

### 3.1 `ToolsPage.kt`

- 锚点 A 后新增 `import my.bridge.com.paperang.PaperangUiState`（按字母序放在 `familytree` 与 `huangli` 之间）。
- 锚点 B 的 `else` 之前新增：
  ```kotlin
                            // 「喵喵机打印」宫格 → 喵喵机打印页（v0.3.096，Paperang_P1S，Protocol_02 + SPP）
                            "喵喵机打印" -> PaperangUiState.showPage = true
  ```
- 锚点 C 之间新增 `ToolPlaceholder("🖨️", "喵喵机打印")`（已实现功能排在占位之前）。

### 3.2 `MainScreen.kt`

- 锚点之后新增：
  ```kotlin
            // 喵喵机打印页（v0.3.096，工具页「喵喵机打印」宫格进入）：Paperang_P1S，
            // 经典蓝牙 SPP + Protocol_02 帧协议，客户端直连，不经服务端。
            if (my.bridge.com.paperang.PaperangUiState.showPage) {
                my.bridge.com.paperang.PaperangPage()
            }
  ```

### 3.3 `app/build.gradle.kts`

- 版本注释追加两行 `v0.3.096`；`versionCode = 3096`、`versionName = "0.3.096"`。

### 3.4 实现过程中的两处修正（与设计初稿不同）

- **通道 1 兜底改为反射**：`createInsecureRfcommSocket` 与 `createRfcommSocket` 都不在公开接口里，
  编译报未解析，改为反射调用（先试不安全的，再试加密的）。`PaperangSession.channel1Socket`。
- **`PaperangProtocol.pack` 的 `seq` 默认值为 0**：查询类命令都从 0 开始，省去逐处传参。

---

## 四、实现要点（供后续排查）

- **帧格式**（Protocol_02，多字节字段小端）：`02 | cmd(1) | seq(1) | len(2) | data | crc32(4，仅对 data) | 03`，整帧 = len + 10。
  CRC32 为标准表算法（多项式 0xEDB88320），与 `java.util.zip.CRC32` 一致。
- **P1S 参数**：打印头宽 384 像素、每行 48 字节、每包 40 行（1920 字节）、打印后走纸 280 行、浓度 75、连续纸。
- **连接时序**：连 SPP → 发注册帧（`0x18`，数据 `21 95 76 35`）等应答 → 查序列号 → 设浓度 → 查机型 →
  查电量 → 查固件版本 → 查里程 → 查是否空闲 → 设连续纸。
- **打印时序**：位图转 1bpp（黑 = 1，最高位对应最左像素）→ 按每包 1920 字节切块，每块一帧（`0x00`，包序号从 0 起）
  → 全部写出后发走纸（`0x1A`，280 行）。包与包之间不等应答。
- **找设备**：先在已配对设备里按名称 `Paperang_P1S` 找，找不到用已知 MAC `C8:48:8A:B2:2B:0D` 直连。
  连接方式为免配对的不安全套接字（标准串口服务 UUID），失败时退回通道 1。
- **探针页**：工具页「喵喵机打印」进入，两个按钮——「① 连接并查询」「② 打印测试图」。
  页面上的日志同时写入应用日志，标签为 `Paperang`，格式 `[Paperang] …`。
- **协议探测（v0.3.097 起改为先做）**：连上后先发 A5 协议版本探测帧（命令 1,21），1.5 秒内有 A5 应答即按 Protocol_A5 处理
  （打印：开始 → 分包 → 结束 → 走纸；每包字节数取「不小于单包上限 − 96」的最小整行倍数）；
  没有应答再走 Protocol_02。首版（0.3.096）省略了这一步，真机上注册帧无应答后补上。
- **注册帧**：最多发 3 次，每次等 2 秒；只要收到任何应答就不再重发。3 次都无应答时，不经注册直接查询序列号、机型、是否空闲，
  用来区分「打印机完全不回应」和「只是不应答注册帧」两种情况。

---

## 五、验证记录

### 5.1 离线验证（2026-12-22，已完成）

| 项 | 结果 |
|---|---|
| 编译 | `:app:compileDebugKotlin`、`:app:assembleDebug` 均成功 |
| 帧层单元测试 | `:app:testDebugUnitTest --tests my.bridge.com.paperang.PaperangProtocolTest`：5 项全部通过 |
| 比对依据 | 期望值由参考实现 `paperang_protocol.py` 生成：注册帧、查询帧、走纸帧、1920 字节数据帧（含 CRC）逐字节一致 |
| 拆帧 | 半包、粘包、脏字节三种情形通过；分包序号从 0 起连续 |
| 位图转 1bpp | **未做单元测试**（依赖 Android 位图），逻辑为人工对照；真机测试图的灰阶条和边框用来目视确认 |
| 更新通道 | mbh 上 `bridge-v0.3.096.apk` 的校验值、大小与本地一致 |

### 5.1.1 发布前的两处自查修正（首包因此作废重发）

- **打印前必须先注册**：首版「打印测试图」在未连接时只连接、不走注册帧。打印机靠注册帧登记校验密钥，
  跳过它打印数据可能被丢弃。改为：连上后一律先走查询时序（第一步就是注册帧），注册成功才打印。
- **日志改用整体替换的字符串**：首版用可变列表，后台线程边追加边裁剪，与界面读取并发时可能出错。
- 另外：「① 连接并查询」改为每次都重新连接（首版在已连接时点击没有任何反应）。

比对用的期望值（参考实现输出）：

```
注册帧  02 18 00 04 00 21 95 76 35 0F 77 C4 ED 03
查询帧  02 0A 00 01 00 01 1B DF 05 A5 03
走纸帧  02 1A 00 02 00 18 01 30 BA C5 B4 03
数据帧  长 1930，头 02 00 03 80 07 03 0A 11，尾 7C 70 6E 61 DC 03
```

### 5.2 真机第一轮（v0.3.096，2026-12-22 21:25，用户截图）

| 步骤 | 结果 |
|---|---|
| 找设备 | 成功。打印机会出现在手机的已配对设备列表里，名称 `Paperang_P1S`，地址与侦察报告一致 |
| 串口连接 | **成功**（标准串口服务 UUID，没有用到通道 1 兜底）。这是该协议第一次在真机上建立连接 |
| 注册帧（`0x18`） | 发出后 2 秒内**没有收到任何字节**（日志里没有任何「收到」行，说明不是拆帧问题，而是打印机没回） |

结论：侦察报告「P1S 是经典蓝牙机型」在传输层得到证实；「P1S 使用 Protocol_02」没有得到证实。
待排除的原因（均未验证）：这台打印机实际使用 Protocol_A5；打印机需要别的首条命令；打印机处于某种不回应的状态。

### 5.3 真机第二轮（v0.3.097，2026-12-22 21:42，日志取自服务端日志库 `device_logs`，标签 `Paperang`）

| 步骤 | 结果 |
|---|---|
| 串口连接 | 成功（标准串口 UUID，约 0.5 秒，未用通道 1 兜底） |
| A5 探测帧（1,21） | 1.5 秒内没有收到任何字节 |
| 注册帧（`0x18`）3 次 | 每次 2 秒内没有收到任何字节 |
| 不经注册直接查序列号 / 机型 / 是否空闲 | 每个 2.5 秒内没有收到任何字节 |
| 「③ 不注册直接打印」 | 7 包数据 + 走纸帧共约 13.5 KB，写入只用 15 毫秒。这个速度远超经典蓝牙的实际吞吐，说明数据只进了手机的本地缓冲，不能说明已发到打印机。是否出纸待用户确认 |
| 连接状态 | 全程约 20 秒内没有收到任何字节，也没有被对端断开（读线程一直阻塞在读取上，没有出现「连接已被对端关闭」） |

结论：传输层连通得到复现；两种协议共 5 种命令全部零应答，所以问题不在「用 02 还是 A5」上。
可能原因（均未验证）：打印机当时不响应串口数据（状态异常、被官方 App 占用）；这台打印机的固件协议与反编译出的 SDK 不一致。
下一步：深入逆向官方 APK 的连接与发送代码，确认连上后真实写出的字节和前置动作；仍无法确定时抓取官方 App 的蓝牙数据作对照。

### 5.4 根因定位（2026-12-22 21:50–22:00，手机接入调试通道后）

**结论：帧校验的初值错了。打印机丢弃校验不对的帧，并且不回任何字节，所以两轮测试都是「连得上、零应答」。**

证据链：

1. 手机用数据线接入后，重启官方 App，它自动连上了打印机。官方 App 的收发日志没有开关，会写进系统日志（标签 `Paperang`，格式 `Paperang --> [From] 十六进制`），共录到 22 个应答帧。
2. 这台打印机**使用 Protocol_A5**：查询协议版本（1,21）有应答，协议版本 `00.00.08`，序列号 `P1SWA158161685`，软件版本 `00.00.08`，打印点数 384，DPI 200，纸宽 57。
3. 官方 `Protocol_A5.packData` 的校验用 `CRC32Util.crc32_standard`，它是 `crc32_calc(0x35769521, …)`，初值为 `0x35769521 ^ 0xFFFFFFFF = 0xCA896ADE`，**不是**普通 CRC32 的全 1 初值。`Protocol_02` 的 `packData_02` 用的是同一个函数。
4. 用真实应答帧反推：对内容域用初值 `0xCA896ADE` 计算，22 帧全部吻合；用全 1 初值计算，0 帧吻合。
5. 侦察报告和参考实现 `paperang_protocol.py` 都把它当成了普通 CRC32（`zlib.crc32`），客户端又照参考实现做的，所以一起错了。此前「逐字节比对参考实现一致」的单元测试，只能证明客户端和参考实现一致，不能证明和打印机一致。

**排除掉的原因**：打印机状态异常；官方 App 占用；连接方式不同（官方同样用 `createInsecureRfcommSocketToServiceRecord`，失败退回通道 1）；帧结构与校验覆盖范围（字节码确认只覆盖数据域）。

### 5.5 修正（v0.3.098，经调试通道直接安装，未发布到更新目录）

| 文件 | 改动 |
|---|---|
| `PaperangProtocol.kt` | `crc32` 改为官方算法（初值 `0xCA896ADE`），去掉 `java.util.zip.CRC32` 的引用 |
| `PaperangProtocolTest.kt` | 期望值全部按官方算法重算；新增 `realResponseFrame_crcIsValid`，用真实应答帧做校验；11 项通过 |
| `app/build.gradle.kts` | 版本号 0.3.097 → 0.3.098，加一行版本注释 |

改前原文（`PaperangProtocol.kt`）：

```kotlin
    /** 标准 CRC32（多项式 0xEDB88320），与打印机侧 `CRC32Util.crc32_standard` 一致。 */
    fun crc32(data: ByteArray): Long {
        val c = CRC32()
        c.update(data)
        return c.value
    }
```

改后：

```kotlin
    fun crc32(data: ByteArray): Long {
        var c = CRC_INIT
        for (b in data) {
            c = (c ushr 8) xor CRC_TABLE[((b.toInt() xor c.toInt()) and 0xFF)]
        }
        return (c xor 0xFFFFFFFFL) and 0xFFFFFFFFL
    }

    private const val CRC_INIT = 0xCA896ADEL
    private val CRC_TABLE: LongArray = LongArray(256) { i -> … }
```

回滚：按改前原文还原 `crc32` 并恢复 `import java.util.zip.CRC32`，测试期望值换回 v0.3.097 的值，版本号改回 0.3.097 / 3097。触发回滚的信号：修正后打印机仍然零应答，或日志里出现「应答不符」。

安装方式的变化：手机用数据线接入后，`assembleDebug`（约 69 秒）加 `adb install -r`（约 7 秒）即可，不再需要上传到 mbh，也不用在手机上点「检查更新」。mbh 更新目录里仍是 0.3.097。

真机验证结果：0.3.098 真机通过。A5 探测与设备信息、序列号、机型（`P1S`）、软件版本（`00.00.08`）、单包上限查询全部有应答；测试图经 A5 协议发出并出纸。

### 5.6 出纸过长问题与修正（v0.3.099，经调试通道直接安装，未发布到更新目录）

**现象**（用户反馈，2026-12-22 22:08）：测试图出纸很长，文字只有几行，下面一大截空白。

**原因**（手机上的 `files/logs/bridge.log` 与代码对照）：

1. 测试图画了 280 行高（约 3.5 厘米），文字只占上面一部分，下面本来就是空白。
2. 打印后又追加走纸 280 行（约 3.5 厘米）。日志：`位图：宽 384、高 280 行` → `已发送完毕并走纸 280 行`。合计约 7 厘米。

两处 280 都来自侦察报告和参考实现。对照官方 App 的反编译代码：

| 项目 | 侦察报告 / 参考实现 | 官方 App |
|---|---|---|
| P1S 走纸行数（Protocol_02） | 280 | 262（`CommUtil.getFeedLineByDevType`） |
| 结束走纸（Protocol_A5） | 280 行 | 参数 0（`sendPrintEnd` → `Protocol_A5.feedLine()`） |

另有一处读数错误：单包上限应答 `01 02 00 00 10` 的结构是「结果码 1 字节 + 长度 2 字节 + 值」，值 `00 10` 即 4096；此前取前 2 字节读成 513，数据被拆成 32 小包（每包 432 字节）。不影响结果，但多发了 28 包。

**改动**：

| 文件 | 改动 |
|---|---|
| `PaperangProtocol.kt` | 删除 `FEED_LINES = 280`，改为 `FEED_LINES_02 = 262` 与 `FEED_PARAM_A5 = 0` |
| `PaperangSession.kt` | `print` 按协议取走纸参数；单包上限改读数据域最后 2 字节；`buildTestBitmap` 改为 240 行，内容压缩，右侧加刻度（每格 40 行） |
| `app/build.gradle.kts` | 版本号 0.3.098 → 0.3.099，加两行版本注释 |

改前原文（`PaperangProtocol.kt`）：

```kotlin
    /** P1S 打印后走纸行数。 */
    const val FEED_LINES = 280
```

改前原文（`PaperangSession.kt`，`print` 的 A5 分支收尾与 02 分支收尾）：

```kotlin
            send(PaperangProtocol.packA5Cmd(5, 26))
            val feed = PaperangProtocol.FEED_LINES
            send(PaperangProtocol.packA5Cmd(5, 22, byteArrayOf(feed.toByte(), (feed shr 8).toByte())))
```

```kotlin
            send(PaperangProtocol.packFeed(PaperangProtocol.FEED_LINES))
        }
        log("✓ 已发送完毕并走纸 ${PaperangProtocol.FEED_LINES} 行，用时 ${SystemClock.elapsedRealtime() - t0} 毫秒")
```

改前原文（单包上限读取）：

```kotlin
            queryA5(1, 20, "单包上限")?.let {
                le16(it).takeIf { v -> v > 0 }?.let { v -> a5MaxLen = v }
            }
```

回滚：按改前原文还原三处，`buildTestBitmap` 还原为 280 行版本，版本号改回 0.3.098 / 3098。触发回滚的信号：打印不出纸或出纸异常。

**为什么测试图右侧带刻度**：A5 协议下「走纸参数 0」的确切含义只有官方代码这一个依据，不知道打印机是按默认距离走纸、还是不走纸。所以这次打印同时是一次测量：刻度数字就是行号，看出纸口处最后一个可见的数字，就能算出出纸口到打印头的距离，据此定下最终的走纸行数。

验证结果（2026-12-22 22:24，真机，用户观察）：出纸约 4 厘米出头；测试图完整出纸，最后可见的是「右侧刻度：每格 40 行」和边框底边，其后约 1 厘米空白。日志：`高 240 行 … 每包 4032 字节，分 3 包`，`结束走纸参数 0`。

**结论**：Protocol_A5 下结束走纸参数 0 即官方做法，打印机能把最后一行送出出纸口并留约 1 厘米，内容完整。`FEED_PARAM_A5 = 0` 定档，`a5ChunkBytes` 的大包（4032 字节）真机验证可用。

**未验证**：Protocol_02 下的 262 行（`FEED_LINES_02`）只有官方代码依据，这台打印机不走该协议，没有真机验证。

**对照**：修正前测试图 280 行 + 追加走纸 280，出纸远超 4 厘米（用户反馈，未量具体长度）。

遗留：测试图右侧的刻度和「右侧刻度：每格 40 行」是测量用的，做正式打印页时去掉。

### 5.7 正式打印页（v0.3.100，经调试通道直接安装，未发布到更新目录）

改前文件副本（逐字）：`docs/dev/paperang-snapshots/v0.3.099/`（`PaperangPage.kt`、`PaperangSession.kt`、`PaperangProtocol.kt`）。

| 文件 | 改动 |
|---|---|
| `PaperangPage.kt` | 重写：相册选图 → 黑白预览（所见即所打）→ 打印；「连接 / 断开」；「打印测试页」；抖动开关（默认开）；显示打印长度；日志可展开 |
| `PaperangProtocol.kt` | 新增 `fitForPrint`（适配 384 宽，超过 6000 行时等比缩小居中）、`render`、`trimBlankRows`（裁掉上下全空白行，两端各留 6 行）、`toPreviewBitmap`、`rowsToCm`；`to1bpp` 改为先经 `fitForPrint` |
| `PaperangSession.kt` | `print(bitmap, dither)` 拆为 `render` + `printData(data)`；新增 `printTestPage(withRuler = false)`；`buildTestBitmap` 增加 `withRuler` 参数，默认不带刻度、高 200 行 |
| `PaperangProtocolTest.kt` | 新增 `trimBlankRows_keepsMarginAndInnerBlank`；共 12 项通过 |
| `app/build.gradle.kts` | 版本号 0.3.099 → 0.3.100，加两行版本注释 |

**回归测试用的测试页**（用户要求保留，供以后完善时测试）：打印页上的「打印测试页」按钮，或代码里调用 `PaperangSession.printTestPage()`。看四项：文字清晰；实心条无缺口（缺包）；边框完整；最后一行已送出出纸口。要量走纸距离时调用 `printTestPage(withRuler = true)`，方法见 `buildTestBitmap` 的注释。

**行为约定**：

- 选图后自动裁掉上下的全空白行，两端各留 6 行白边；中间的空白不裁。
- 图片等比缩放到 384 像素宽；特别长的图（超过 6000 行）整张缩小后居中。
- 抖动默认开；纯文字截图关掉更干净。
- 打印前自动连接并完成协议探测；离开页面即断开。

真机验证结果回填在这里。

## 六、界面原型阶段（2026-12-23，只改原型，客户端代码未动）

原型：`docs/dev/paperang-ui-prototype.html`（v3）。v1、v2 留档在 `docs/dev/paperang-snapshots/prototype-v1/`、`prototype-v2/`。

用户已拍板（定稿前不要再问）：
- 打印完成 2 秒自动回首页；新建草稿保留上次内容；字号按「号」计（14 号、15 号即字号数值）；二维码引入现成生成库。
- 进入工具页面自动连接打印机；电量只在页面内定时刷新，离开页面立即停止并断开。

电量接口的依据（来自官方 App 反编译代码，尚未在真机验证）：
- Protocol_A5 有电量查询命令（功能 1、子命令 11，`Protocol_A5.getSystemDeviceBattery`，发送内容 `01 0B 01 00 00`），应答取出一个整数；另有电压查询（功能 1、子命令 12）。
- 官方 App 每次连上打印机后查询一次电量（`BluetoothManager.onBatteryLevelReceived`）。
- 现有客户端的 A5 探测没有发过这条命令（只有 Protocol_02 分支查电量，而 P1S 走 A5）；已录到的官方 App 应答里也没有电量帧。应答的整数是否为百分比未知。

改客户端时的顺序：
1. 先在真机发命令（1,11），把原始应答写进日志，确认数值含义；不应答时界面显示「电量未知」并停用定时刷新。
2. 再做自动连接、定时刷新（默认 30 秒，打印过程中暂停）、低电量提醒（默认 30%，可调 10%–50%）、电量分色（60% 及以上绿、30%–59% 橙、低于 30% 红）。
3. 二维码生成库打包后核对安装包实际增量（预计不到 1 MB）。
- 份数不记忆：每次打印都从 1 份开始（2026-12-23 用户要求，「记住的格式」里不再有默认份数）。
- 默认值确认：电量每 30 秒刷新、30% 提醒、低于 30% 为低电量；打印过程中按返回键不响应（2026-12-23 用户确认）。

---

## 七、按定档原型 v3 落地客户端（v0.3.10x，2026-12-23，改客户端代码）

**定档依据**：`docs/dev/paperang-ui-prototype.html`（v3，用户已拍板）。本次把「工具-喵喵机打印」从
v0.3.100 的极简版（仅相册选图 → 黑白预览 → 打印）升级为原型 v3 定义的完整工具：
首页（打印机卡片 + 新建打印 4 入口 + 常用模板 + 最近打印）、多块编辑器（文字/图片/二维码/边框卡片/清单/分割线/留白）、
记忆系统（记住的格式 + 4 份草稿 + 模板 + 最近打印 20 条）、设置页、自动连接 + 电量定时刷新 + 低电量提醒。

### 7.1 改动总览

| # | 文件 | 改动性质 | 风险 | 回滚方式 |
|---|---|---|---|---|
| 1 | `PaperangPage.kt` | 整体重写（极简版 → 完整版） | 高（整文件替换） | 按 §7.3 改前原文还原 + 删除新增文件 |
| 2 | `PaperangProtocol.kt` | 追加文字排版/二维码/多块渲染 | 中（追加，保留既有帧层） | 按 §7.3 改前锚点还原新增段 |
| 3 | `PaperangSession.kt` | 追加 A5 电量查询 | 低（追加） | 按 §7.3 改前锚点还原新增段 |
| 4 | `app/build.gradle.kts` | 版本号 0.3.100 → 0.3.101 + 注释 | 低 | 按 §7.3 改前原文还原 |
| 5 | `gradle/libs.versions.toml` | 追加 zxing core 依赖 | 低 | 按 §7.3 改前锚点删除 |

新增文件（无需回滚，删除即可）：

```
app/src/main/java/my/bridge/com/paperang/PaperangDoc.kt        （文档块模型 + 排版渲染）
app/src/main/java/my/bridge/com/paperang/PaperangMemory.kt     （DataStore 记忆系统）
app/src/main/java/my/bridge/com/paperang/PaperangUi.kt         （页面内共享状态/连接/电量刷新）
```

### 7.2 改前原文（逐字固化）

**`app/build.gradle.kts` 版本段（2026-12-23 改前）**：

```kotlin
        // v0.3.100：喵喵机打印改为正式页：相册选图、所见即所打的黑白预览、打印；自动裁掉上下空白行；
        //   保留「打印测试页」用于回归（`PaperangSession.printTestPage`）。
        versionCode = 3100
        versionName = "0.3.100"
```

**`gradle/libs.versions.toml` 依赖（datastore 段之后，2026-12-23 改前无 zxing）**：

```toml
mlkit-barcode-scanning = { group = "com.google.mlkit", name = "barcode-scanning", version.ref = "mlkitBarcode" }
```

**`PaperangPage.kt`**：整文件即 §改前，内容已由 `docs/dev/paperang-snapshots/v0.3.099/PaperangPage.kt` 演进到 v0.3.100
（本仓库当前 `app/src/main/java/my/bridge/com/paperang/PaperangPage.kt` 即改前原文，git 可回退）。
本次整文件重写，回滚用 `git checkout -- app/src/main/java/my/bridge/com/paperang/PaperangPage.kt`（若该文件无其它在途改动）。

**`PaperangProtocol.kt`**：改前原文即当前文件（帧层 + 位图渲染），本次**追加**文字排版/二维码/多块渲染，不删既有内容。
**`PaperangSession.kt`**：改前原文即当前文件，本次**追加** A5 电量查询方法，不删既有内容。

### 7.3 落地顺序（改客户端时的执行序）

1. `PaperangProtocol.kt` 追加：文字排版（字号磅→打印点数 `pt*203/72`，行高 1.42 倍，中文字号名映射）、
   Floyd–Steinberg 抖动与阈值二值化复用、二维码生成（zxing core，`QRCodeWriter` → 点阵）。
2. `PaperangSession.kt` 追加 `queryBatteryA5()`：发命令 `packA5Cmd(1, 11)`，应答取整数；无应答返回 null。
3. `PaperangDoc.kt`：文档块模型（text/image/qr/box/list/divider/spacer）+ 布局 + 渲染成 1bpp 数据。
4. `PaperangMemory.kt`：DataStore 持久化（默认格式 / 草稿 / 模板 / 历史 / 设置），Gson 序列化。
5. `PaperangUi.kt`：页面内连接状态机 + 电量定时刷新（默认 30s，打印暂停）+ 低电量提醒。
6. `PaperangPage.kt`：重写为完整 Compose 界面。
7. 编译 + 版本号 + CHANGELOG + update.json 同步。

### 7.4 回滚配方

触发信号：工具页「喵喵机打印」崩溃；进入后首页/编辑器/设置页异常；二维码无法生成；电量刷新卡死。

```bash
git checkout -- app/src/main/java/my/bridge/com/paperang/PaperangPage.kt
git checkout -- app/src/main/java/my/bridge/com/paperang/PaperangProtocol.kt
git checkout -- app/src/main/java/my/bridge/com/paperang/PaperangSession.kt
rm app/src/main/java/my/bridge/com/paperang/PaperangDoc.kt
rm app/src/main/java/my/bridge/com/paperang/PaperangMemory.kt
rm app/src/main/java/my/bridge/com/paperang/PaperangUi.kt
# build.gradle.kts 与 libs.versions.toml 按 §7.2 改前原文还原
```

### 7.5 改后回填（2026-12-23）

| # | 文件 | 实际改动 |
|---|---|---|
| 1 | `PaperangPage.kt` | 整文件重写为完整 Compose 界面：首页 + 编辑器 + 设置页 + 底部面板（ModalBottomSheet） |
| 2 | `PaperangProtocol.kt` | 追加 `SIZE_NAME`/`SIZE_CHIPS`/`ptToPx`/`lineHeightPx`/`wrapText`（文字排版，203dpi 换算） |
| 3 | `PaperangSession.kt` | 追加 `queryBattery()`（A5 命令 1,11 + 02 命令 0x10 兜底）与 `queryBatteryA5()` |
| 4 | `PaperangDoc.kt`（新增） | 文档块模型 `DocBlock`/`PrintDoc`/`DocListItem` + `PaperangDoc` 排版渲染（文字/图片/二维码/边框/清单/分割线/留白 → 1bpp） |
| 5 | `PaperangMemory.kt`（新增） | DataStore 记忆系统：默认格式 + 4 份草稿 + 模板（含内置 5 个）+ 最近打印 20 条 + 设置 |
| 6 | `PaperangUi.kt`（新增） | 连接状态机 + 电量定时刷新（默认 30s，打印暂停）+ 低电量提醒（分色 + 每降 10% 提醒） |
| 7 | `app/build.gradle.kts` | 版本 0.3.100 → 0.3.101；依赖加 `libs.zxing.core` |
| 8 | `gradle/libs.versions.toml` | 新增 `zxing-core = com.google.zxing:core:3.5.3` |

### 7.6 实现要点与取舍

- **二维码生成**：引入 `com.google.zxing:core:3.5.3`（`QRCodeWriter`），仅生成不做识别（识别用现有 ML Kit）。
  打包增量待 `assembleDebug` 后核对（预计 < 1 MB，台账 §六 拍板）。
- **文字排版**：字号按「号」= 磅数，`pt*203/72` 换算打印点数，行高 1.42 倍；中文号名映射与原型一致。
- **多块渲染**：`PaperangDoc.render` 用 Android Canvas 画到 384 宽位图再统一 `to1bpp` 二值化（复用既有 Floyd–Steinberg / 阈值逻辑）。
  **已知局限（待真机阶段完善）**：当前整页统一 `to1bpp(bmp, dither=false)` 阈值二值化，图片块的 `dither` 字段未生效——
  文字/二维码/清单/边框/分割线/留白都正确，但照片类图片会走纯黑白阈值、丢失层次。要让单张图片单独抖动，
  需在 render 时对每个 `IMAGE` 块在灰度阶段单独做误差扩散（原型 v3 是单图级抖动）。
- **记忆系统**：DataStore 单 key 存 JSON；位图以 JPEG(Base64) 内嵌。`runBlocking(Dispatchers.IO)` 做首读与写，
  数据量小（一个 key），首帧加载可接受；如需彻底避免主线程阻塞可改为异步加载。
- **电量查询**：`queryBattery()` 先按当前协议取 A5(1,11) 或 02(0x10)，应答取整数；无应答返回 null → 界面显示「电量未知」。
  A5 应答的整数是否为百分比尚未真机验证（台账 §六），真机需先发命令看原始应答。
- **连接/电量刷新**：只在页面内进行，`DisposableEffect.onDispose` 调 `shutdown()` 断开并停刷新；打印期间暂停刷新，打完后立即刷新一次。

### 7.7 验证记录

- 编译：`:app:compileDebugKotlin` 成功。
- 帧层单元测试：`:app:testDebugUnitTest --tests my.bridge.com.paperang.PaperangProtocolTest` 通过（既有 12 项，未新增）。
- 真机验证：**待进行**。重点：① 电量命令 (1,11) 原始应答是否百分比；② 多块渲染出纸是否与预览一致；
  ③ 二维码能否被扫码识别；④ 模板/草稿/历史记忆在退出重进后是否保留；⑤ 自动连接与电量定时刷新在真机上的表现。
- 更新通道：**已发布到 mbh**（2026-12-23 用户要求「打包推送」）。
  - APK：`bridge-v0.3.101.apk`，sha256 `EF96F71497AE83DBA8D5101443DF063B032D28A07E7E7F455F9115E444E807C2`，size 167388898。
  - update.json 已同步（mbh 更新目录 + 仓库副本 `server/data/updates/update.json` 双份一致）。
  - mbh 上 sha256 与本机一致，传输校验通过。
  - 手机端操作：进入「工具-喵喵机」→ 检查更新即可拉取（服务端实时扫目录，无需重启）。

### 7.8 v0.3.102 真机反馈修复（2026-12-23）

**真机反馈（用户三条）**：
1. 电量正常显示 ✅（无需改）。
2. **最严重**：常用模板 / 新建打印进入编辑器后，内容无法修改；且模板内容字体偏大（内容比标题还大）。
3. 二维码找不到「扫描」入口。

**根因与修复**：

- **无法修改内容（P0）**：`doc` 用 `mutableStateOf<PrintDoc?>` 持有，编辑器原地改 `DocBlock` 的 `var` 字段（`b.text=…`、`b.size=…`）不改变 `PrintDoc` 引用 → Compose 不重组 → 改了看不到。
  - 修复：新增 `onMutate` 回调（Page 层 `doc = deepCopy(doc)`），ToolsBar 每次原地修改后调用；`SheetHost.onDocChange` 改为 `doc = deepCopy(d)`；所有 Sheet 的 `remember(b.xxx)` key 从「块字段」改为 `remember(sel)`，避免输入时 deepCopy 导致输入框状态重建、光标跳动。
- **字体偏大（P0）**：`PaperangDoc.kt` 的 `paintBox`/`paintList`/`boxHeight`/`listHeight` 与 `PaperangPage.kt` 的 `boxRows`/`listRows` 硬编码 30 磅（比模板标题 18 磅还大）。
  - 修复：内容 30→14 磅，标题（BOX 首行 / LIST 标题）→16 磅加粗，与模板标题 18 磅协调。
- **二维码扫描（概念澄清）**：二维码是「打印内容」而非「扫码功能」，打印后用手机相机/微信「扫一扫」识别，工具内无需扫描按钮。已在 QrSheet 补说明文字。

**验证**：`assembleDebug` 成功；编译通过。
**发布**：已推送 mbh（`bridge-v0.3.102.apk`，sha256 `6AB242A6E6E498BC6B64786FCAC1C8AA0C789AC90F3C00524390AF74A653F89E`，size 167388902），update.json 双份同步，传输校验通过。

### 7.9 v0.3.103 补齐「点纸张选中块」（真正根因）

**根因定位**：前两版（0.3.102）只改了状态不可变性，但**漏掉了「点纸张内容块选中」这个交互入口**——纸张预览只是一张静态 `Image`，没有绑定点击命中，导致 `sel` 永远是 -1，底部工具条永远显示「插入」而非「编辑项」，用户无从下手。

**修复**：
- ① 纸张预览 `Box` 加 `pointerInput + detectTapGestures`：点按 y 坐标（dp→点数 `×384/244`）反查 `blockTopRows`/`blockRows` 命中块 → `onSelect(hit)` 选中高亮。
- ② `openNew/openTpl/openHist` 进入编辑器时 `sel = 0`（有内容自动选中第一块），不再是 -1。
- ③ 文字块工具条补「文字」按钮（明确打开 `TextSheet` 输入框改内容），原 A+/加粗/对齐/上移/下移/删除 均已存在。
- ④ 清单勾选、边框文字、留白高度等编辑面板本就齐全，命中选中后即可用。

**验证**：`assembleDebug` 成功；编译通过。
**发布**：已推送 mbh（`bridge-v0.3.103.apk`，sha256 `4337C4083FC0EFB6D3C7CF20002BDF4EB744C96A33B78ACE4E93039219864D27`，size 167388898）。

**交互澄清**：用户实际是在右栏原型 HTML 里点（非手机 App），原型 HTML 的工具条按钮有动态渲染绑事件缺失的演示 bug；正确交互以「点纸张块 → 选中高亮 → 底部工具条编辑 + 点「文字」改内容」为准，已落地到 App。

### 7.10 v0.3.104 点选错位、长内容打印中断（2026-12-23）

**真机反馈**：① 进入编辑器后只能点选中一次，再点别的块或取消后重点都无效；② 打印停在进度页不结束；③ 实际打出的长度只有预览读数的一半左右（预览约 10 厘米，出纸约 5 厘米），测试页正常。

**取证情况**：魔百盒上的 MySQL 未运行、手机未接数据线，这次打印的设备日志没有取到。下面的根因是读代码得出的，其中 ②③ 的判断还没有被日志证实。

**根因与修复**：

- **只能点中一次（已确定）**：`EditorView` 的点击命中把纸张显示宽度 244 当成像素，实际 244 是 dp，在高密度屏上差两三倍，点的位置被算到纸的下方。修复：改用 `pointerInput` 给出的实际宽度换算。
- **高亮位置（已确定）**：原先用内边距把底色往下推，块在纸张下半部时底色高度被挤没。改为先整体偏移到块顶部再设高度。
- **行数计算两份（已确定）**：排版在 `PaperangDoc`、预览在页面里各算一套，二维码和分割线两边不一致。统一为 `PaperangDoc.blockRows`。
- **打印中断、只打出一半（推断）**：`printData` 把全部数据一次性写进蓝牙，没有任何节流。打印机边收边打，内容超过它的缓存后不再接收。测试页短，所以正常。修复：开头 `BURST_ROWS`（240 行，约 3 厘米）连发，之后按 `PACE_ROWS_PER_SEC`（48 行/秒）匀速发送；进度页显示「已发送 x / y 包」；超过 `printBudgetMs` 仍未发完就关闭连接并提示。
- **写盘等待（顺带）**：`PaperangMemory.persist` 原先在调用线程上等写盘，改为单线程后台写。

**验证**：`assembleDebug` 成功；`PaperangProtocolTest` 通过。打印节流和点选都**没有真机验证**。

**待真机确认**：`PACE_ROWS_PER_SEC` 是按 P1S 标称 8 毫米/秒取 6 毫米/秒估的，没有标定。如果长内容仍然打不全，调小它；如果长内容发送明显偏慢，可以调大。

**发布**：已推送 mbh（`bridge-v0.3.104.apk`，sha256 `B07CBFD9740244054671E44EC91F7A9AD0ADFBD`+`BEB31D82E433738FA9A2FF46F`，size 167388898）。

### 7.11 编辑器 v4 重写（v0.3.105，2026-12-23，改客户端代码）

**起因**：真机 v0.3.104 能点选中，但改字号、加粗、对齐、快捷样式没有反应，清单不能勾选。用户要求编辑功能重新设计，不再修补。方案见 `paperang-editor-v4-design.md`（用户已确认：点一下选中就显示输入框和样式；排序用上移、下移）。

**根因（已验证）**：`DocBlock` 字段是 `var`，写法是「原地改字段，再 `doc = deepCopy(doc)`」。界面状态按内容比较新旧值，新副本和已改过的旧文档内容相同，被判定为没有变化，不刷新。临时单元测试两项通过（原地改后赋值副本：状态仍是旧对象；赋值含新内容块的文档：正常接收），测试文件已删。

**改前原文（逐字留档）**：喵喵机目录的文件都未进 Git。本次待改的三个文件共 2192 行，逐字抄进台账无法阅读，改为原样复制到 `docs/dev/snapshots/paperang-v0.3.104/`，并用下面的校验值保证逐字一致（`cp -p` 后已用 `cmp` 核对）：

| 文件 | 行数 | sha256 |
|---|---|---|
| `PaperangDoc.kt` | 337 | `709bdde7210ee2252f9a35c8e589f0f54a9dd8c98d7a44af3b5ae3298377a604` |
| `PaperangMemory.kt` | 489 | `44ec1af6bc0c83e92b2d1f0844d204e60c4dd051b45030e0503d5fb24d5ff46d` |
| `PaperangPage.kt` | 1366 | `a6b1c2c56bdfb480d338f9bdbfb9eb474b0f2adf2bea3d67f5a7f3e0013ceb5b` |

版本注释的改前原文（`app/build.gradle.kts`）：v0.3.104，`versionCode = 3104`、`versionName = "0.3.104"`。

**改动范围**：
- `PaperangDoc.kt`：数据模型改为不可变（每种内容一个只读数据类，文档是只读列表）；渲染改为逐块绘制。
- 新增 `PaperangEditor.kt`：编辑状态与全部修改逻辑（纯函数，带撤销、重做）。
- 新增 `PaperangEditorTest.kt`：修改逻辑的单元测试。
- `PaperangMemory.kt`：模板和存取改为新模型。本机存储格式不变，升级前的模板、草稿、最近打印照常读取。
- `PaperangPage.kt`：编辑器、工具条、各编辑弹窗重写；首页、设置页、菜单、存模板、确认打印、进度页保留。
- 不改：`PaperangProtocol.kt`、`PaperangSession.kt`、`PaperangUi.kt`。

**回滚配方**（触发信号：新编辑器在真机上出现无法选中、无法输入、崩溃，或旧数据打不开）：

```bash
S=docs/dev/snapshots/paperang-v0.3.104
cp $S/PaperangDoc.kt $S/PaperangMemory.kt $S/PaperangPage.kt app/src/main/java/my/bridge/com/paperang/
rm app/src/main/java/my/bridge/com/paperang/PaperangEditor.kt
rm app/src/test/java/my/bridge/com/paperang/PaperangEditorTest.kt
# app/build.gradle.kts 改回 versionCode = 3104、versionName = "0.3.104" 及原注释
```

**改后回填（2026-12-23）**：

- `PaperangDoc.kt`：模型为 `sealed interface Block`，七种只读数据类（`TextBlock`、`ImageBlock`、`QrBlock`、`BoxBlock`、`ListBlock`、`DividerBlock`、`SpacerBlock`），`PrintDoc(name, blocks: List<Block>)`。对齐、线型改用枚举 `Align`、`DividerStyle`。渲染改为 `paintBlock` 逐块绘制：整页 `render` 和单块预览 `renderBlock` 共用它，纸上的每一块和打印结果等高。
- `PaperangEditor.kt`（新增）：`EditorState`（文档、选中序号、撤销与重做历史、修改计数）和 `reduce(state, event, now)` 纯函数；`PaperangEditor` 持有 `StateFlow`。事件覆盖文字、边框卡片标题与内容、清单标题与条目、二维码内容与尺寸、图片、分割线、留白，以及选择、插入、复制、移动、删除、整份替换、撤销、重做。连续输入 1500 毫秒内合并为一步撤销，历史最多 60 步。
- `PaperangEditorTest.kt`（新增）：24 项，对应设计文档第八节 1 到 8 条里可以在电脑上验证的数据结果。每个用例同时断言操作后得到的是不同的新状态、原文档未被改动。
- `PaperangMemory.kt`：模板和新建草稿改为新模型；读写改为按类型分派，本机存储格式不变（对齐方式新旧写法都能读；旧边框卡片按第一个换行拆成标题和内容）。「记住的格式」在改样式时更新，输入文字不更新。`Defaults` 的对齐方式改用 `Align`。
- `PaperangPage.kt`：删除 `EditorView`、`ToolsBar` 和文字、图片、二维码、边框、清单、留白六个编辑弹窗；新增 `EditorView`（顶栏含撤销重做、逐块纸张、`EditorPanel` 及七种内容面板）。文档只在 `PaperangEditor` 里，页面不再保存副本；修改后 600 毫秒保存，离开编辑器前再保存一次。首页、设置页、菜单、存模板、确认打印、进度页的代码未改（设置页的对齐方式显示随 `Align` 调整）。

**与设计文档不同的三处**：

- 图片仍然以位图引用保存在内容块里，没有改成「只存路径加缓存」。位图只被读取不被修改，不影响只读模型；改成路径需要管理文件清理，这次没有做。
- 编辑状态由普通的 `PaperangEditor` 类持有，没有接入 Hilt 的 `ViewModel`，与这个页面现有的写法一致。
- 本机存储格式没有加版本号，因为格式没有变化。

**验证**：

- `assembleDebug` 成功；`PaperangEditorTest` 24 项、`PaperangProtocolTest` 12 项全部通过。
- 测试过程中抓到并修掉一处疏漏：取消选中后「刚添加」标记没有清除，会让键盘再次自动弹出。
- **编辑器的界面部分没有在真机上验证过**，包括：键盘弹出后纸张和面板的布局、输入框光标和中文输入是否稳定、逐块预览的显示、撤销重做的按钮状态。

**待真机确认**：按设计文档第八节 1 到 10 条逐项检查。

**发布**：已推送 mbh（`bridge-v0.3.105.apk`，sha256 `22F2ED3AEEC5F04AAECFE3996A30B23C59B9B74262598602CC95107BF8E95DEF`，size 167405282），传输后校验一致，`update.json` 两份同步。安装包内版本为 0.3.105 / 3105。另：用户反馈 v0.3.104 打印长内容完整。

### 7.12 所有文字都能改样式、输入框样式跟随、打印按钮单行（v0.3.106，2026-12-23，改客户端代码）

**起因**：真机 v0.3.105 上编辑器整体可用。用户反馈三点：留言便签里只有「—— 留于厨房」能改字号、样式、对齐，「给家人的留言」和「饭在锅里…」不能改；待办清单的字号改不了；物品标签的内容同样改不了。另提两点可做可不做的优化：点左对齐、右对齐后输入框里的文字不跟着变；打印按钮下面的「约 4 厘米」折成两行，被固定高度的按钮遮住。用户同时确认 v0.3.105 的编辑方式比原来好。

**根因**：边框卡片（`BoxBlock`）和清单（`ListBlock`）的数据里只有文字，没有字号、加粗、对齐；绘制时字号写死为标题 16、正文 14，并且只靠左对齐。样式修改事件也只对纯文字块生效。「—— 留于厨房」是纯文字块，所以只有它能改。不是界面没把操作传过去。

**改前原文（逐字留档）**：喵喵机目录的文件都未进 Git。五个待改文件共 2928 行，原样复制到 `docs/dev/snapshots/paperang-v0.3.105/`（`cp -p` 后逐个 `cmp` 核对一致）：

| 文件 | 行数 | sha256 |
|---|---|---|
| `PaperangDoc.kt` | 407 | `e5096c80941ddec16a65f2081607bf22aa8d3cdb706ea59108e919916275b1c9` |
| `PaperangEditor.kt` | 235 | `7abe7d4767e9f15df17695685a4c9dcccec72df40372213adcf4afaf92044ae0` |
| `PaperangMemory.kt` | 511 | `b4c1ff93d9c6a15cc3b2f612b7bd64f69f07ad962eacae3d702c5baa90931863` |
| `PaperangPage.kt` | 1462 | `e1464bdec52d803d0ed8cfa46edb58a170f3068ce776005774f34432fdc7db69` |
| `PaperangEditorTest.kt` | 313 | `e6a24f4a359da8516cd615632edd3f5bd243591491acdbdd5fed5c4c75e20da6` |

版本注释的改前原文（`app/build.gradle.kts`）：v0.3.105，`versionCode = 3105`、`versionName = "0.3.105"`。

**改动范围**：

- `PaperangDoc.kt`：新增 `TextStyleSpec`（字号、加粗、对齐）。`BoxBlock` 增加 `titleStyle`、`bodyStyle`，`ListBlock` 增加 `titleStyle`、`itemStyle`，默认值与原来写死的字号一致（标题 16 加粗靠左，正文 14 常规靠左）。标题、内容、清单条目、纯文字块统一经过 `lay`（折行）和 `drawLaid`（按对齐方式绘制）。
- `PaperangEditor.kt`：新增 `Part`（`MAIN` 内容、`TITLE` 标题）。四个样式事件（字号加减、加粗、对齐、快捷样式）增加 `part` 参数，默认值与原行为相同；修改逻辑集中在 `editStyle`，对纯文字块指定标题部分、或对没有文字的块，不做任何事。
- `PaperangMemory.kt`：边框卡片多存 `titleStyle`、`bodyStyle`，清单多存 `titleStyle`、`itemStyle`。升级前保存的内容没有这几项，读取时取默认值；旧版本读到新内容时会忽略多出来的项。
- `PaperangPage.kt`：新增 `StyleRow`（字号、加粗、对齐；纯文字块另带快捷样式）、`FieldLabel`、`fieldStyle`、`placeholderAlign`。边框卡片面板分成「标题」「内容」两栏，清单面板分成「标题」「条目」两栏，每栏有自己的输入框和样式按钮。输入框和提示文字的对齐、加粗随纸上设置变化，字号按比例换算（14 到 24）。打印按钮里「打印」和「约 N 厘米」改为同一行，超出宽度时显示省略号。边框卡片标题输入框取消「单行」限制（标题本来就会折行）。
- `PaperangEditorTest.kt`：新增 4 项（标题与内容样式互不影响、改错部分或改到没有文字的块不产生修改、样式修改可撤销重做），共 28 项。

**与原来显示不同的地方**：边框卡片和清单里的文字位置由固定偏移改为与纯文字块同一套算法（顶边加字号点数的 1.08 倍为基线）。按代码推算，原来标题和条目文字的基线在 21 到 24 点处，而 16 号字的字高约 45 点，文字顶部在绘制区域之上，会被裁掉一截。**这个推算没有在真机上核对过**，请打印留言便签和待办清单各一张，确认标题、条目文字完整。

**回滚配方**（触发信号：升级后旧模板、草稿打不开或样式错乱；边框卡片、清单打印出来文字位置不对）：

```bash
S=docs/dev/snapshots/paperang-v0.3.105
cp $S/PaperangDoc.kt $S/PaperangEditor.kt $S/PaperangMemory.kt $S/PaperangPage.kt app/src/main/java/my/bridge/com/paperang/
cp $S/PaperangEditorTest.kt app/src/test/java/my/bridge/com/paperang/
# app/build.gradle.kts 改回 versionCode = 3105、versionName = "0.3.105" 及原注释
```

回滚后，在 v0.3.106 里改过的标题、内容、条目样式会回到默认值（文字不变）。

**验证**：

- `testDebugUnitTest`：`PaperangEditorTest` 28 项、`PaperangProtocolTest` 12 项全部通过。新增的 4 项第一次运行有 3 项失败，都是用例本身写错（期望值写错、`copy()` 两次生成不同对象却按「同一个对象」断言、撤销步数少算一步），被测逻辑的输出是对的；修正用例后通过。
- `assembleDebug` 成功。
- **界面部分没有在真机上验证过**：边框卡片、清单面板在键盘弹出时需要滚动才能看到第二栏的样式按钮（面板高度上限 232，内容约 300）；输入框居中、靠右时的实际显示；打印按钮单行在小屏或大字号系统设置下是否显示完整。

**发布**：已推送 mbh（`bridge-v0.3.106.apk`，sha256 `444DDC274E80433B6770AC2D5383FFEB0B793A138DC990DEE48CE5C1823356C4`，size 167421666），传输后两端 sha256 一致，`update.json` 两份一致（sha256 `459bfba8…8191e9`）。

**发布过程中的一次失误（已纠正）**：生成 `update.json` 的脚本把文件写到 `/tmp/update.json`。在 Git Bash 里 `/tmp` 指向用户临时目录，而 Windows 版 Python 把 `/tmp` 解析成当前盘根目录下的 `tmp`（`F:/tmp`）。于是新清单写进了 `F:/tmp/`，传输工具发出去的是用户临时目录里 12 月 22 日遗留的旧清单（v0.3.096）。从 14:47:38 到约 14:49，更新通道上的 `update.json` 指向 v0.3.096。发现后立即改用仓库里的 `server/data/updates/update.json` 重新传输，并读回远端内容核对为 v0.3.106。误写的 `F:/tmp/update.json` 已删除。客户端按版本号判断是否更新，这期间检查更新的设备不会被降到旧版（此点按版本比较逻辑推定，未实测）。**以后做法**：`update.json` 只从仓库副本 `server/data/updates/update.json` 生成和传输，不使用 `/tmp`；传完必须读回远端文件核对版本号。

### 7.13 标题与内容的样式按钮分开（v0.3.107，2026-12-23，改客户端代码）

**起因**：真机 v0.3.106 上用户反馈：便签、物品标签「设置内容样式时会一起改变标题的样式」，并问待办清单是否也这样，要求标题和内容的样式必须分开、可以单独设置。

**排查结论**：
- 数据和修改逻辑是分开的：`BoxBlock` 的 `titleStyle`、`bodyStyle`，`ListBlock` 的 `titleStyle`、`itemStyle` 各自保存；`editStyle` 按 `Part` 只改其中一份；绘制时标题和内容各用各的样式。`PaperangEditorTest` 里有用例覆盖（改标题样式后内容样式不变，反过来也一样）。这次通读面板、分发、绘制、预览缓存的代码，没有找到「改一部分、两部分都变」的路径。
- **没有在真机上复现，原因没有坐实。** 最可能的解释是面板排版容易认错：v0.3.106 里标题的样式按钮一行紧挨在「内容」标题的上方，看上去像属于「内容」；内容自己的样式按钮在最下面，紧挨着上移、下移那一行，看上去像通用工具。想改内容样式时点到上面那行，变的就是标题。清单的排版相同。这只是推断。

**改前原文（逐字留档）**：原样复制到 `docs/dev/snapshots/paperang-v0.3.106/`：

| 文件 | 行数 | sha256 |
|---|---|---|
| `PaperangDoc.kt` | 448 | `8bed560c0f8a617e39a3db0c0984526bcc473a7b82c01232a2307eba6c8083fa` |
| `PaperangEditor.kt` | 268 | `9c6dccce6d3f440531b314ab2fcb818251e43e516457b204dd42240182c15022` |
| `PaperangMemory.kt` | 538 | `3ce82f4551bbe0d388d0b6ba55cf3db92ca46175a8612a353c95d1c4cde893ef` |
| `PaperangPage.kt` | 1532 | `af73435713c8d612a5b6cef9f14eda91e76e2d2f626ba900e0ba3902c15ff12c` |
| `PaperangUi.kt`（未改） | 220 | `7a16ae2e2a49cd7839579a8da625f5643d73e03e7184394c631d65600caf4e45` |
| `PaperangEditorTest.kt` | 367 | `f5b6e658e6f16a5973e1304b239b85d8e39641ca3cbf1bd824bb414804683504` |

版本注释的改前原文（`app/build.gradle.kts`）：v0.3.106，`versionCode = 3106`、`versionName = "0.3.106"`。

**改动**：

- `PaperangPage.kt`：新增 `PartCard`。边框卡片面板分成「标题」「内容」两张卡片，清单面板分成「标题」「条目」两张卡片；每张卡片里是这一部分的输入框和它自己的样式按钮，卡片名旁写明「下面的样式按钮只改这部分」。正在输入的那张卡片描边高亮，另一张卡片里的样式按钮调淡。删除不再使用的 `FieldLabel`。每次改样式写一条日志（标签 `Paperang`，内容是 `describeStyles` 的结果）。
- `PaperangEditor.kt`：新增 `describeStyles`，把一块内容里各部分的样式写成一行。
- `PaperangEditorTest.kt`：新增 1 项（`describeStyles` 分开列出标题和条目），共 29 项。
- 数据、存储格式、绘制、修改逻辑都没有改。

**回滚配方**（触发信号：新面板在真机上显示错乱、无法输入）：

```bash
S=docs/dev/snapshots/paperang-v0.3.106
cp $S/PaperangPage.kt $S/PaperangEditor.kt app/src/main/java/my/bridge/com/paperang/
cp $S/PaperangEditorTest.kt app/src/test/java/my/bridge/com/paperang/
# app/build.gradle.kts 改回 versionCode = 3106、versionName = "0.3.106" 及原注释
```

**验证**：`PaperangEditorTest` 29 项、`PaperangProtocolTest` 12 项全部通过，`assembleDebug` 成功。**界面没有在真机上验证过。**

**如果真机上仍然是「改一部分、两部分都变」**：到服务端日志库 `device_logs` 查标签 `Paperang`、内容含「样式」的记录，看改完之后标题和内容的样式是否真的同时变了。两条都变了说明问题在数据或绘制；只有一条变了说明是点到了另一张卡片的按钮。

**发布**：已推送 mbh（`bridge-v0.3.107.apk`，sha256 `66A02FB184C8FC660FABED753B1EC456A2F512D6DFCC21D2C3DD93E2F6E9C5D0`，size 167421666），两端 sha256 一致；`update.json` 从仓库副本生成后传输，读回核对为 v0.3.107（两端 sha256 一致）。

### 7.14 真机验收回填与仓库同步（v0.3.107，2026-12-23）

**真机结果**：用户在 v0.3.107 上反馈「现在测试基本通过」。编辑器的选中、改文字、改样式、边框卡片和清单分标题与内容设置样式，整体可用。

**没有逐条确认的项目**（7.12、7.13 两节列出的待确认项，用户没有分别给出结论）：

- 边框卡片和清单里文字的顶部是否完整（7.12 节按代码推算原来会被裁掉一截）。
- 键盘弹出时，第二张卡片的样式按钮是否容易找到。
- 输入框里的文字对齐是否跟随纸上的设置。
- 打印按钮上的长度是否始终与「打印」在同一行。
- 「改内容样式时标题也变」的原因没有查实（7.13 节）。如果再出现，查服务端日志库里标签 `Paperang`、内容含「样式」的记录。

**遗留**：

- 图片的「抖动」开关不起作用，照片整体按纯黑白处理。
- `PACE_ROWS_PER_SEC`（每秒发送的行数）没有在真机上标定。用户已确认长内容能完整打印。
- 仓库里没有这个功能的单独调研文档；设计、实现、排障过程都在本台账和 `paperang-editor-v4-design.md` 里。

**文档**：

- 新增使用者文档 `docs/guides/喵喵机打印.md`。
- `paperang-editor-v4-design.md` 增加第十一节，记录 v0.3.106、v0.3.107 的修改。
- `docs/INDEX.md` 登记喵喵机相关的六份文档。
- `docs/CHANGELOG.md` 的里程碑条目里增加「仓库同步锚点」。

**仓库同步**：喵喵机目录的文件此前一直没有进 Git。本次推送的提交是 `cd0a302f10cedae23e9dae4ba9432de6ad8f10b3`，共 42 个文件，推送清单见 `docs/CHANGELOG.md` 的「仓库同步锚点（喵喵机编辑器 v0.3.107）」。
- 推送后核对时发现，前两次推送的提交说明误用了旧模板的文字（生成发布脚本时 `MESSAGE` 留下了新旧两行，取到了旧的一行）。两个提交都在 main 最末尾，没有标签、没有触发仓库打包，已用 `tools/release/api_push_v030107_fixmsg.py` 按原文件内容重做成说明正确的新提交（发布提交编号见上，锚点回填提交 `ded59f1af5ffd57f76780ea3144916d37e37c31c`）。
- 核对结果：本地与远程逐文件比对（换行符归一化后），内容不同的文件为 0；远程没有的本地文件只剩 `app/src/main/jniLibs/arm64-v8a/librtcsdk.so`、`todolist.md` 和 `tools/release/` 下 48 个历史发布脚本，都不属于本次改动。
- 以后用旧脚本模板生成新的发布脚本时，替换 `FILES` 和 `MESSAGE` 两个整段，生成后检查 `MESSAGE` 只有一行。

---

## 八、对接 PC 端喵喵打印机工具（2026-12-23，命令通道，未改版本号、未打包）

**依据**：`center-server/docs/喵喵打印机-给安卓作者的对接文档.md`（版本基线 appClient 0.3.107）。
PC 端排版后经安卓服务器下发 `paperang_connect` / `paperang_print` 两条命令，手机端用现有
`PaperangSession` 蓝牙 SPP 打印。**服务端必须同步改**：`command_catalog.py` 是命令白名单
（`ALLOWED_COMMANDS`）的单一事实来源，不加目录则 `POST /api/commands` 直接 400。

### 8.1 改动总览

| # | 文件 | 改动性质 | 风险 | 回滚方式 |
|---|---|---|---|---|
| 1 | `server/app/core/command_catalog.py` | 新增 `paperang` 类别 + 两条命令 | 低（纯追加） | 按 §8.2 改前锚点删除 |
| 2 | `core/core-network/src/main/java/my/bridge/com/core/network/ws/Command.kt` | 新增两个常量 | 低（纯追加） | 删除两行常量与注释 |
| 3 | `app/src/main/java/my/bridge/com/di/CommandModule.kt` | 注册两个执行器 | 低（纯追加） | 删除注册块 |
| 4 | `app/src/main/java/my/bridge/com/paperang/PaperangSession.kt` | 新增 `serial`/`firmware` 字段、`setDensity`，`probe()` 两处日志改为赋值 | 低（追加 + 等价赋值） | 按 §8.2 改前原文还原 |
| 5 | `app/src/main/java/my/bridge/com/paperang/PaperangCommandExecutors.kt` | 新增执行器文件 | 低 | 删除文件 |
| 6 | `docs/api/commands/README.md` / `docs/api/commands/paperang.md` | 命令文档索引 + 实现文档 | 无 | 删除/还原 |

### 8.2 改前原文（逐字固化）

**`command_catalog.py` 类别末尾**：

```python
    _cat("jikong", "极空保护板", "🔋", "极空（JK BMS）保护板：BLE 连接、状态查询、远程控制"),
]
```

**`command_catalog.py` 命令列表末尾**：

```python
    _cmd("ui_clipboard", "剪贴板", "ui", "📋",
         "读/写剪贴板（text 有值则写，否则读）",
         [_param("text", "写入内容", PARAM_TYPE_TEXT, placeholder="留空则读剪贴板")]),
]
```

**`Command.kt` 极空常量末尾**：

```kotlin
        const val JIKONG_DEMO_REFRESH = "jikong_demo_refresh"   // v0.2.105：远程刷新演示模拟数据
```

**`CommandModule.kt` 极空注册末尾**：

```kotlin
        Command.JIKONG_DEMO_REFRESH to CommandExecutor { command ->
            executeJikongDemoRefresh(command)
        },
```

**`PaperangSession.kt` `probe()` 的 Protocol_02 分支（序列号/固件两处原为只记日志）**：

```kotlin
            log("③ 查序列号")
            query02(P02.GET_SN)?.let { log("  序列号：${ascii(it)}") }
            ...
            log("⑦ 查固件版本")
            query02(P02.GET_VERSION)?.let { log("  版本原始数据：${PaperangProtocol.toHex(it)}  文本：${ascii(it)}") }
```

### 8.3 改后回填

| # | 文件 | 实际改动 |
|---|---|---|
| 1 | `command_catalog.py` | `CATEGORIES` 追加 `paperang`（🖨️）；`COMMANDS` 末尾追加 `paperang_connect`、`paperang_print`（参数 `data`/`density`/`copies`） |
| 2 | `Command.kt` | 追加 `PAPERANG_CONNECT` / `PAPERANG_PRINT` |
| 3 | `CommandModule.kt` | 极空注册之后追加两条，委托 `PaperangCommandExecutors.connect/print` |
| 4 | `PaperangSession.kt` | 新增只读字段 `serial`/`firmware` 并在 `probe()` 的 Protocol_02 分支赋值；新增 `setDensity(density)`（仅 `02` 协议发 `SET_DENSITY`）；`probe()` 默认浓度 75 保留 |
| 5 | `PaperangCommandExecutors.kt` | connect-per-command：连接 → `probe()` → 查电量/设浓度 → `printData` N 份 → 关闭；回执格式与对接文档 §五 一致 |
| 6 | 命令文档 | `docs/api/commands/README.md` 增加 `paperang` 索引；新增 `docs/api/commands/paperang.md` |

### 8.4 回滚配方

触发信号：服务端 `/api/commands/meta` 异常、下发 `paperang_*` 报错、命令执行器编译失败。

```bash
rm app/src/main/java/my/bridge/com/paperang/PaperangCommandExecutors.kt
rm docs/api/commands/paperang.md
# 其余 4 个文件按 §8.2 改前原文删除追加块 / 还原赋值行
```

### 8.5 验证记录

- 服务端：`python -c` 导入 `command_catalog` 校验 `paperang_connect`/`paperang_print` 在 `ALLOWED_COMMANDS` 中；已上传魔百盒并重启 `appclient:appclient-server`，`/api/commands/meta` 返回 `paperang` 类别与两条命令。
- 客户端：`:app:compileDebugKotlin` 编译通过；`:app:testDebugUnitTest --tests my.bridge.com.paperang.*` 通过。
- 打包发布（v0.3.108 / 3108）：
  - aapt 验证：`versionCode=3108`、`versionName=0.3.108`。
  - 更新通道产物（mbh）：`bridge-v0.3.108.apk`，sha256 `D0B033A12820755D937E2834D0976134675E6093D2B4A5A0DF881F44678BD360`，167,421,666 字节；传输后远端 sha256 一致。
  - `update.json` 已同步（mbh + 仓库副本 `server/data/updates/update.json`），旧版 `bridge-v0.3.107.apk` 与 `update.json` 备份至 mbh `.bak/`。
  - 服务重启后 `RUNNING`（pid 231131），命令目录校验正常。
- 真机联调：**待进行**（手机检查更新到 0.3.108 后，由 PC 端下发验证）。

---

## 九、连接保持不住：打印 Broken pipe + 绿灯闪烁（v0.3.109，2026-12-24，改客户端代码）

### 9.1 现象（用户反馈）

1. 之前几个版本测试里，我们的工具已经能成功打印多次；现在进入页面显示「已连接」，**停留一段时间后再点打印，报「打印失败：Broken pipe」**。
2. 对比官方 App：官方 App 连上后打印机**绿灯常亮**；我们的工具即使显示「已连接」，打印机**绿灯还是闪烁**。

### 9.2 根因

- 打印机的蓝牙 SPP 连接在**空闲一段时间后会被打印机端自动断开**（省电），断开后指示灯回到闪烁。
- 手机端 `PaperangUi.link` 在 `connect()` 成功后置为 `"on"`，之后**不再随底层 socket 断开而更新**——「已连接」是过期的假状态。
- `startPrint()` 只看 `ui.onConnected`（`link == "on"`），直接复用旧的 `session`，而底层 socket 已断开 → `o.write()` 抛 `IOException("Broken pipe")`。
- **之前能打印、现在不行**的原因：之前是「连接后立即打印」（间隔短，未触发空闲超时）；现在连接后停留（编辑内容、浏览）才打印，超时断开。
- 官方 App 绿灯常亮 = 它持续保活（或让连接不空闲超时），我们的工具 probe 完就没有数据交互（电量刷新默认 30s 一次，且用户可关）。

### 9.3 改动

| 文件 | 改动 |
|---|---|
| `PaperangSession.kt` | 新增 `onDisconnect` 回调字段；reader 线程 `finally` 里「非主动 close」时触发（区分对端断开与主动关闭） |
| `PaperangUi.kt` | 新增保活定时器 `keepaliveSync()`（默认 10s 发一次 `queryBattery`，不更新界面）；接入断开回调 `handleDisconnect()` 把 `link` 复位；新增 `resetIfBroken()`（已连接但底层断开时复位）；`enter`/`shutdown`/`abortPrint` 管理保活定时器 |
| `PaperangPage.kt` | `startPrint`/`printDiag` 打印前调用 `ui.resetIfBroken()`，已断则自动重连 |

### 9.4 改前原文（逐字留档）

复制到 `docs/dev/snapshots/paperang-v0.3.108/`：

| 文件 | sha256 |
|---|---|
| `PaperangPage.kt` | `467d9e372896623a9f4dbb1b3c3618bb88f722bbab48cf2b50d6e2c48a6bf808` |
| `PaperangSession.kt` | `0169f6b5337855c32a470490c81bbae6b88fad5dcf19947a8850af81c9361643` |
| `PaperangUi.kt` | `7a16ae2e2a49cd7839579a8da625f5643d73e03e7184394c631d65600caf4e45` |

版本注释的改前原文（`app/build.gradle.kts`）：v0.3.108，`versionCode = 3108`、`versionName = "0.3.108"`。

### 9.5 回滚配方

触发信号：保活导致打印机异常、连接频繁断开、电量查询报错刷屏。

```bash
S=docs/dev/snapshots/paperang-v0.3.108
cp $S/PaperangSession.kt $S/PaperangUi.kt $S/PaperangPage.kt app/src/main/java/my/bridge/com/paperang/
# app/build.gradle.kts 改回 versionCode = 3108、versionName = "0.3.108" 及原注释
```

### 9.6 真机验证结论（已通过，2026-12-24）

用户真机验证（v0.3.109 连同 v0.3.110 一起验收，见 §10.6）：

- **保活间隔标定：通过**。`keepaliveSec = 10` 无需调整——连接后停留 1 分钟以上再打印，绿灯保持常亮、不再报 Broken pipe。说明每 10 秒发一次查询足以打断打印机的空闲超时，且未观察到对打印机的明显打扰。
- **打印前重连：通过**。`resetIfBroken()` 生效，已断开的连接在打印前被自动重连。
- **断开回调：通过**。`onDisconnect` 生效，底层断开能被上层感知（界面状态复位，不再出现「显示已连接实则已断」的假连接）。

> 注：v0.3.109 单独验收时，因 §十 发现的「生命周期接入丢失」回归，保活定时器其实并未真正运行；§10.6 里补回生命周期后，绿灯常亮才是保活真正生效的标志。两者结论合并记录于此。

---

## 十、v0.3.105 埋下的两个回归修复（v0.3.110，2026-12-24）

### 10.1 现象（用户反馈）

1. 打印完成（打印机已出纸）但进度弹窗**卡在「走纸」步骤**不结束。
2. 用户追问保活生命周期：退出喵喵机工具页后是否还保活、是否释放资源、是否断开蓝牙。

### 10.2 根因（都是 v0.3.105 编辑器重写时埋下的回归）

1. **生命周期接入整段丢失**：v0.3.104 及以前 `PaperangPage.kt` 里有
   `DisposableEffect(Unit) { ui.enter(); onDispose { ui.shutdown() } }`，v0.3.105 重写时被删掉。
   后果：`enter()`/`shutdown()` 谁都没调用 → 自动连接（`autoConnect`）失效、保活定时器不启动（**v0.3.109 的保活修复因此被架空**）、电量定时刷新失效、**退出页面不释放资源、不断开蓝牙**（session 泄漏）。
2. **`goHome()` 漏了 `sheet = null`**，且 `printed` 被重置回 `false`、`printStep` 未复位：
   打印完成 2 秒后自动 `goHome()` 回首页，但进度弹窗 `sheet` 仍为 `"prog"`，`printed=false` + `printStep=2` →
   弹窗继续显示「正在打印 · 走纸 ○ 进行中」，卡死在这一步。

### 10.3 改动

| 文件 | 改动 |
|---|---|
| `PaperangPage.kt` | ① 恢复 `DisposableEffect(Unit) { ui.enter(); onDispose { ui.shutdown() } }`；② `goHome()` 补 `sheet = null` 与 `printStep = 0`、`printDetail = ""` 复位 |

### 10.4 改前原文（v0.3.109 状态）

v0.3.109 的 `PaperangPage.kt` 相对 v0.3.108 快照只多两处 `ui.resetIfBroken()`（见 §9.3）；本次 v0.3.110 改前即该状态。
v0.3.110 改后三文件快照在 `docs/dev/snapshots/paperang-v0.3.110/`：

| 文件 | sha256 |
|---|---|
| `PaperangPage.kt` | `2f28b5f3fdccf30d6c1b47370cb7c616999fe70de0c81d353dbde78000f5c9d9` |
| `PaperangSession.kt` | `6313f67135dc2141d09667e73b726728883021725f120a40e7278c5f76d17c64` |
| `PaperangUi.kt` | `83dbe68bc1016d18df7959f9cb9c9f320cb5657a90bee8672b2632d8f04090c2` |

### 10.5 回滚配方

触发信号：进页面不自动连接、退出后仍占着蓝牙、打印完成弹窗异常。

```bash
# 回滚到 v0.3.109 状态（保留 §九 的保活/重连修复，去掉 §十 的两处恢复）
S=docs/dev/snapshots/paperang-v0.3.108
cp $S/PaperangPage.kt app/src/main/java/my/bridge/com/paperang/
# 再手动加回 §9.3 的两处 ui.resetIfBroken()
# app/build.gradle.kts 改回 versionCode = 3109、versionName = "0.3.109"
```

### 10.6 真机验证结论（已通过，2026-12-24）

用户真机验证（v0.3.110），四条全部通过：

1. **进页面自动连接：通过**。恢复 `DisposableEffect { ui.enter(); onDispose { ui.shutdown() } }` 后，`autoConnect` 生效，进入页面无需手点「连接」。
2. **打印完成进度弹窗自动关闭：通过**。`goHome()` 补 `sheet = null` 后，打印完成约 2 秒自动回首页，不再卡「走纸」。
3. **退出页面释放蓝牙：通过**。退出喵喵机工具页后打印机绿灯回到闪烁（说明蓝牙连接已释放、资源已回收）；重新进入能正常重连。
4. **保活真正生效：通过**。连接后停留 1 分钟以上再打印，绿灯保持常亮、不再报 Broken pipe（此条印证 §9.6 的保活标定结论）。

至此喵喵机打印的连接稳定性（保活 / 断开回调 / 打印前重连 / 生命周期释放 / 进度弹窗复位）全部闭环，功能定档。

### 10.7 仓库同步（v0.3.110 定档）

- 本次定档把喵喵机从远程 v0.3.107 推到 v0.3.110，一次 API 提交 `e24d585f75e1447b76dca13ee23eac4f2c613373`（22 个文件）：喵喵机目录 4 个文件（含新增 `PaperangCommandExecutors.kt`）、PC 命令通道 5 个文件（`Command.kt` / `CommandModule.kt` / `command_catalog.py` / `docs/api/commands/README.md` / `paperang.md`）、版本号与更新清单 2 个、文档 3 个（本台账 / 使用文档 / CHANGELOG）、改前快照 6 个（v0.3.108 与 v0.3.110 各 3 个）、发布脚本 1 个。
- 锚点回填提交（补 CHANGELOG 里 main 同步提交编号）：见 CHANGELOG「仓库同步锚点（喵喵机连接保持 v0.3.110）」。

---

## 十一、对接 PC 端「常驻会话」升级（v0.3.111，2026-12-24，改客户端+服务端）

### 11.1 依据

PC 端（wxhelper 项目）更新了对接文档 v2《喵喵打印机「常驻保活」对接文档》（`center-server/docs/喵喵打印机-给安卓作者的对接文档.md`），
把喵喵机从「每次命令独立连接」（connect-per-command）升级为「常驻会话」（打开即连接并保活、关闭即断开）。

### 11.2 现状问题与目标

- **现状问题**：`paperang_connect` 探测完就释放，绿灯闪烁；`paperang_print` 的 `probe()` 含 1.5 秒 A5 探测 + 多项查询，
  累计空闲可能踩中 P1S 的空闲超时（约 10~15 秒自动断开），导致「回执成功却不出纸」。
- **目标**：PC 打开工具窗口 → 建立并**保持**连接 + 手机端每 10 秒保活（绿灯常亮）；期间 PC 每 10 秒轮询状态
  实时显示绿灯/红灯/电量；打印复用已建立的连接（断连自动重连）；PC 关闭窗口 → 断开并停止保活。

### 11.3 改动总览

| 文件 | 改动 | 性质 |
|---|---|---|
| `server/app/core/command_catalog.py` | 删 `paperang_connect`、加 `paperang_open`/`paperang_status`/`paperang_close`、改 `paperang_print` 描述 | 追加+替换 |
| `core/core-network/.../ws/Command.kt` | `PAPERANG_CONNECT` → `PAPERANG_OPEN`/`PAPERANG_STATUS`/`PAPERANG_CLOSE`（`PAPERANG_PRINT` 保留） | 替换 |
| `app/.../paperang/PaperangSessionManager.kt` | **新建**：跨命令常驻会话单例 + 每 10 秒保活定时器 + `onDisconnect` 断连复位 | 新增 |
| `app/.../paperang/PaperangCommandExecutors.kt` | `connect`/`print` → `open`/`status`/`print`/`close` 四方法；print 复用会话、断连自动重连、不 close | 重写 |
| `app/.../di/CommandModule.kt` | 注册 4 条执行器 | 替换 |
| `docs/api/commands/README.md` / `paperang.md` | 命令索引与实现文档同步为 4 条 | 替换 |

`PaperangSession.kt` **无需改动**（`connect`/`probe`/`queryBattery`/`printData`/`close`/`isOpen`/`onDisconnect`/`setDensity`
与设备信息字段已全部具备）。

### 11.4 改前原文（逐字留档）

复制到 `docs/dev/snapshots/paperang-v0.3.111/`：

| 文件 | sha256 |
|---|---|
| `Command.kt` | `bbea97c1892df42e1e6333c17f40d96165d4c3c6b2c4e333511299385692c12f` |
| `CommandModule.kt` | `1c444350e1612d913ec483669dd961708ba3acb0e79844311a446c43622ea2e3` |
| `PaperangCommandExecutors.kt` | `e59263c78589822609b54f34241e1e8cf6e34a12e142f1c04659e8ec4c53283e` |
| `command_catalog.py` | `e7fa3b2e166a6b6e4f378f3bed175b46cb17e9383a0e4a9642a3f4c7bcf93c0e` |
| `paperang.md` | `cb2f4ca32325ef2acc248be388d5b30b1e26f374c0b6312c14318c3601622dc4` |
| `README.md` | `05ed99053bff698717063928159469f879d75901d239de3539960d24fe391a74` |

### 11.5 关键实现

- **常驻会话**：`PaperangSessionManager` 单例跨命令持有 `PaperangSession`；`open` 幂等（已连接直接返回快照）、
  先释放旧会话再重建；`status` 只读快照不主动查询；`print` 复用 `currentSession()`、断连自动 `open` 重建；`close` 释放。
- **保活**：`open` 后启动每 10 秒 `queryBattery` 的协程定时器（`Dispatchers.IO`），打断打印机空闲超时并刷新电量缓存；
  阻塞的 `queryBattery` 在锁外执行，避免长时间持锁。
- **断连复位**：`PaperangSession.onDisconnect`（reader 线程）实时把状态置 `disconnected`、清电量、停保活；
  不后台无限重连，由 `print` 或重新 `open` 触发重连。
- **并发安全**：`synchronized(lock)` 串行化公开方法；命令执行器跑在 `BridgeWebSocketClient` 的 IO 协程，蓝牙阻塞调用直接写。

### 11.6 回滚配方

触发信号：PC 端 open 后绿灯仍闪烁、status 轮询报错、打印出现「先断后连」反复、close 后连接未释放。

```bash
S=docs/dev/snapshots/paperang-v0.3.111
cp $S/Command.kt core/core-network/src/main/java/my/bridge/com/core/network/ws/Command.kt
cp $S/CommandModule.kt app/src/main/java/my/bridge/com/di/CommandModule.kt
cp $S/PaperangCommandExecutors.kt app/src/main/java/my/bridge/com/paperang/PaperangCommandExecutors.kt
cp $S/command_catalog.py server/app/core/command_catalog.py
cp $S/paperang.md docs/api/commands/paperang.md
cp $S/README.md docs/api/commands/README.md
rm app/src/main/java/my/bridge/com/paperang/PaperangSessionManager.kt
# app/build.gradle.kts 改回 versionCode = 3110、versionName = "0.3.110"
```

### 11.7 待联调验证

PC 端配合联调（对接文档 §9.2 自测清单）：① 打开工具 → 绿灯常亮、关闭 → 回闪烁；② 打印中途断电 → 10 秒内绿灯变红灯；
③ 连上后连续打印多次不「先断后连」；④ 断开后直接打印能自动重连出纸；⑤ 浓度 55/75/95 有差异、份数 2 连出两张；⑥ 图片/二维码打印与预览一致。

### 11.8 电量恒显示 3% 的根因与修复（2026-12-24，v0.3.111 联调）

- **现象**：PC 端电量一直显示 3%。
- **真机原始日志**：电量应答帧 `A5 01 0A 00 01 0B 02 05 00 01 02 00 E8 03 57 01 3E B6 5A`，
  参数域 = `01 02 00 E8 03`，即结果码 `01`（成功）+ 长度 `02 00`（小端 2 字节）+ 值 `E8 03`（小端整数 1000）。
- **根因**：旧代码 `queryBatteryA5` 把参数域最后一个字节 `0x03` 当电量，固定读出 3%；另外保活查询时若
  打印机异步状态帧（子命令 0x16~0x1B）先到，旧代码直接判「应答不符」返回 null。
- **官方依据**：反编译官方 `Protocol_A5.parse` 确认：取 2 字节小端值后 **除以 10** 得百分比
  （真机 1000 / 10 = 100%），与 `DeviceInfo.getDevBattery()` 的 `>=95 → 100` 一致。
- **修复**：`PaperangSession.queryBatteryA5` 改为循环跳过不匹配的异步帧、在 1.5 秒内等待子命令 0x0B 应答；
  校验结果码=1、按长度字段取小端整数并除以 10、钳制到 0~100。
- **验证**：v0.3.112 本地 `assembleDebug` 成功；aapt 验证 `versionCode=3112` / `versionName=0.3.112`；
  已部署魔百盒更新通道（`bridge-v0.3.112.apk`，sha256 `BBEF262AAAEE273AFA924A3F7967BEDA321EDF0419BB075038AE197A61457CE3`，167,421,666 字节，两端一致），
  免鉴权下载入口已切换到 0.3.112。PC 端实测电量显示待用户验证。
