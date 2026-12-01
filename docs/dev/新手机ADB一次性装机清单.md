# 新手机 ADB 一次性装机清单

> **目的**：新手机从裸机到「全功能、防杀加固」只连一次 ADB，把下面一段脚本整段粘贴执行即可。
> 依据 `docs/server/design.md` §20（无障碍 ADB 方案）与 `docs/keepalive/design.md`（保活资源层）
> 汇总；v0.3.015 新增 appops 防杀放行层。清单变更历史见文末。

## 〇、前置铁律（先看再动）

1. **adb 版本**：必须用 `D:\Tool\androidsdk\platform-tools\adb.exe`（≥ 30）。
   `C:\Windows\adb.exe` 是 1.0.32 古董版且抢占 PATH 和 5037 端口，不支持 `adb pair` / mDNS 发现。
   下文 `$adb` 变量统一指向新版绝对路径。
2. **一条命令跑完全程**：每开一个新 shell，adb daemon 都会重启，无线连接会掉。
   **把「连接 + 全部操作」写在同一条命令 / 同一个脚本里**，不要分多次执行。
3. ColorOS（一加）实测：`adb tcpip 5555` 通道不通（连接超时），但**无线调试**（Android 11+，
   mDNS 自动发现 `adb-b<序列号>-…._adb-tls-connect._tcp`）可用——新 shell 后稍等几秒
   设备会自动重新上线，脚本里带轮询即可。

## 一、建立无线 ADB（新机首次，两种方式二选一）

**方式 A：无线调试（推荐，ColorOS 可用）**
1. 手机 开发者选项 → 无线调试 → 开（首次可先 USB 连一次：`adb pair <IP:配对端口>` 输入手机上的配对码）；
2. 电脑端新版 adb 会经 mDNS 自动发现已配对设备，无需手动 connect；
3. 之后每次新 shell 等待几秒设备自动出现（脚本已内置轮询）。

**方式 B：tcpip 5555（部分 ROM 可用）**
```
adb usb                      # USB 插线状态
adb tcpip 5555               # 切到网络端口
adb connect <手机IP>:5555    # 拔线后连接
```
若 connect 报 10060 超时（ColorOS 常见），改用方式 A。

## 二、一键装机脚本（连接成功后整段执行）

```powershell
# ============ Bridge 新手机 ADB 一键装机（整段复制到 PowerShell 执行） ============
$adb = "D:\Tool\androidsdk\platform-tools\adb.exe"
& $adb start-server | Out-Null

# 0) 等待设备上线（无线调试设备需要几秒 mDNS 握手，最多等 1 分钟）
$target = $null
foreach ($i in 1..20) {
    Start-Sleep -Seconds 3
    $line = (& $adb devices | Select-String "device`$")
    if ($line) { $target = ($line -split "`t")[0]; break }
}
if (-not $target) { "未发现设备，请检查连接"; exit 1 }
"目标设备: $target"

# 1) 安装 APK（已有旧版时 -r 覆盖安装，保留数据；换新脚本时先 adb uninstall my.bridge.com）
& $adb -s $target install -r f:\pythonWork\appClient\app\build\outputs\apk\debug\app-debug.apk

# 2) 签名级权限：无障碍可程序内直写开关（重启不掉；卸载重装才需重做）
& $adb -s $target shell pm grant my.bridge.com android.permission.WRITE_SECURE_SETTINGS

# 3) appops 防杀放行（v0.3.015 新增）：绕过 Android 12+ 幽灵进程杀手与厂商后台限制
& $adb -s $target shell cmd appops set my.bridge.com RUN_IN_BACKGROUND allow
& $adb -s $target shell cmd appops set my.bridge.com RUN_ANY_IN_BACKGROUND allow

# 4) 应用内自动更新免手动开「未知来源」（多数 ROM 有效；个别 ROM 无此 appop 则手动开）
& $adb -s $target shell appops set my.bridge.com REQUEST_INSTALL_PACKAGES allow

# 4b) 悬浮窗预授（命令弹窗 OverlayDialog 用；免手动到「显示在其他应用上层」里开）
& $adb -s $target shell appops set my.bridge.com SYSTEM_ALERT_WINDOW allow

# 5) （可选）运行时权限预授——免得 App 首次启动逐个弹窗；失败不影响（App 内仍会申请）
foreach ($p in @(
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.CAMERA",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.BLUETOOTH_ADVERTISE",
    "android.permission.READ_MEDIA_IMAGES",
    "android.permission.READ_MEDIA_VIDEO"
)) { & $adb -s $target shell pm grant my.bridge.com $p 2>$null }
# 后台定位必须在前台定位之后单独授（系统规定）
& $adb -s $target shell pm grant my.bridge.com android.permission.ACCESS_BACKGROUND_LOCATION 2>$null

# 6) 验证段（全部应显示 allow / granted）
& $adb -s $target shell cmd appops get my.bridge.com RUN_IN_BACKGROUND
& $adb -s $target shell cmd appops get my.bridge.com RUN_ANY_IN_BACKGROUND
& $adb -s $target shell dumpsys package my.bridge.com | Select-String "versionName"
& $adb -s $target shell dumpsys deviceidle whitelist | Select-String "bridge"
# ============ 脚本结束 ============
```

## 三、逐条说明（为什么 / 生效范围 / 何时失效）

| # | 命令 | 作用 | 失效条件 |
|---|------|------|---------|
| 1 | `install -r` | 装包；`-r` 保留数据覆盖升级 | 不失效（注意 aapt 验证 versionCode） |
| 2 | `pm grant … WRITE_SECURE_SETTINGS` | 签名级权限，授予后 App 可直写无障碍开关、自动开启「锁屏/静默截屏」辅助服务（design.md §20） | **重启不掉，仅卸载重装失效** |
| 3 | `cmd appops set … RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND allow` | **防杀加固**（v0.3.015）：绕过 Android 12+ Phantom Process Killer 与厂商后台执行限制；ColorOS 等激进 ROM 的后台杀进程有实际缓解 | **重启不掉，仅卸载重装失效** |
| 4 | `appops set … REQUEST_INSTALL_PACKAGES allow` | 免去系统设置手动开「允许安装未知应用」，应用内自动更新直接可用 | 同上；个别 ROM 不认此 appop，需手动 |
| 4b | `appops set … SYSTEM_ALERT_WINDOW allow` | 悬浮窗预授（命令弹窗 OverlayDialog「盖在任意应用之上」需要），免手动到「显示在其他应用上层」开启 | 同上 |
| 5 | `pm grant …`（运行时权限批量预授） | 免首次启动逐个弹窗（定位/相机/蓝牙广播/媒体读取等，均为 Manifest 已声明权限） | 卸载重装失效；顺序约束：后台定位须在前台定位之后 |
| 6 | 验证段 | 确认 appops=allow、版本号正确、设备省电白名单 | — |

**电池优化白名单不在脚本里**：App 内已有「一键申请加入白名单」系统对话框
（保活设置页 & 蓝牙钥匙页，`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`），
在手机上点一下即可，无需 ADB。如想脚本代劳，可追加
`adb shell dumpsys deviceidle whitelist +my.bridge.com`（doze 白名单，与对话框二选一即可）。

## 四、ADB 做不了的手动项（清单执行完后在手机上点）

| 项 | 路径（ColorOS/一加） | 说明 |
|---|------|------|
| 厂商「自启动」 | 设置 → 应用 → Bridge → 自启动 | 厂商私有，adb 改不了 |
| 电池「完全允许后台」 | 设置 → 电池 → 应用耗电管理 → Bridge → 完全允许后台 | 同上（部分版本叫「允许完全后台行为」） |
| VNT VPN 首次授权 | 连接组网时弹的系统 VPN 对话框 | 系统强制用户确认，任何方式绕不过 |
| 无障碍首次绑定 | 若未做脚本第 2 条：设置 → 无障碍 → Bridge 辅助服务 | 做了第 2 条则 App 可程序内自开 |

## 五、常用诊断命令（非装机步骤，排障用）

```
adb shell dumpsys package my.bridge.com | grep version      # 版本核验（aapt 同源口径）
adb shell cmd appops get my.bridge.com                      # 全量 appops 现状
adb shell dumpsys deviceidle whitelist                       # doze 白名单
adb shell dumpsys bluetooth_manager                          # BLE 广播/连接状态
adb shell dumpsys accessibility                              # 无障碍绑定状态
adb shell run-as my.bridge.com cat files/logs/bridge.log     # 直读本地日志（debug 包）
adb shell am force-stop my.bridge.com                        # 崩溃循环止血
```

## 变更历史

- 2026-12-01 v0.3.015：首建。新增 appops 防杀放行（RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND），
  蓝牙钥匙页电池优化按钮升级为一键豁免对话框（保活设置页原本就有）、保活设置页新增
  「防杀加固」引导卡（一键复制两条命令，指向本文档）。
