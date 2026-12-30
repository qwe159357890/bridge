# 打包与发布流程（唯一权威）

> 2026-12-01 定版。本文件是 Bridge 打包发布的**唯一权威流程**；
> 旧口径（「本地打包/远程打包」三分话术、先推 GitHub 再部署）自本版废止。
>
> **核心三步，严格按序执行，不得跳步：**
>
> | 步 | 内容 | 产物 |
> |---|---|---|
> | ① | 本地编译测试，通过后本地打包 | `app-debug.apk`（aapt 验证版本号） |
> | ② | 本地打包成功后推送魔百盒服务器，远程部署 | mbh `updates/` 切新版本 |
> | ③ | 更改/优化全部总结归纳到文档、添加锚点、推送 GitHub、触发仓库打包 | Release + CI 产物复核 |

---

## 贯穿铁律（任一违反 = 发布失败）

1. **版本号编号规则与唯一来源（2026-12-26 起，自计算器 v0.04.001 启用，为全项目唯一现行规则）**：
   - `versionName` 格式：`大版本.功能号两位.功能内流水三位`，如计算器首版 `0.04.001`；同一功能修复/优化递增流水 `0.04.002`…`0.04.999`；下一个新功能切到下一个功能号并从头开始 `0.05.001`；功能号 99 用完后进大版本 `1.00.001`。
   - `versionCode` 必须严格递增，映射公式：`大版本 * 100_000_000 + 功能号 * 1_000_000 + 流水号`。例：`0.04.001 → 4,000,001`、`0.05.001 → 5,000,001`、`0.99.999 → 99,000,999`、`1.00.001 → 100,000,001`（均小于 Android 上限 2,100,000,000，且各功能块不重叠）。
   - 服务端按点号分段后的整数元组比较 `versionName`（`0.04.001 → (0,4,1)`），不存在 `0.09.999` 与 `0.10.001` 冲突（`9 < 10`）；**严禁把版本号无点号拼接或按数字和编码**；前导零仅用于展示。
   - **唯一来源**：`app/build.gradle.kts` 的 `versionCode` / `versionName`；APK 文件名（如 `bridge-v0.04.001.apk`）、`update.json` 的 `version`、`versionName` 三处数值必须一致，tag 与 versionName 一致；`versionCode` 不得回退或复用。发版前先查 `docs/CHANGELOG.md` 锚点表确认该版本号未被占用（占用即手机检查更新不触发，v0.2.179 教训）。
2. **产物验证只认 aapt**：`D:/Tool/androidsdk/build-tools/35.0.0/aapt.exe dump badging <apk> | head -2` 比对 versionCode/versionName；比对文件大小是假验证。
3. **APK 与 update.json 必须同步**：只拷 APK 漏改 update.json，手机端判「已是最新」，升级链全断。
4. **唯一留存**：发布完成后全项目只保留 `server/data/updates/bridge-v<版本号>.apk` 一份（如 `bridge-v0.04.001.apk`）；`app/build/...`、`releases/`、`updates/` 旧版本全部删除。
5. **GitHub 资源下载一律走代理前缀** `https://v4.gh-proxy.org/`（大文件 API 直连会超时中断）。
6. **token 磁盘直读**：项目根目录 `gh_token.txt`（已 .gitignore），绝不经对话/工具参数传递（会被掩码替换致 401）。
7. **全量同步排除集** = `gradlew`、`gradlew.bat`、`app/bridge-debug.keystore`（keystore 是签名命脉，必须留库）；`references/` 大文件 zip 不入 GitHub，仅本地存放。
8. **编译失败后必须 clean 再编**。

---

## 第一步：本地编译测试 → 本地打包

```powershell
# JDK 17（编译环境固定）
$env:JAVA_HOME = "D:\Tool\Java\jdk-17.0.20.1+1"

# 1. 递增版本号：按顶部「版本号编号规则」更新 app/build.gradle.kts → versionName 与 versionCode 映射
# 2. 编译打包（失败则 .\gradlew clean 后重编）
.\gradlew :app:assembleDebug

# 3. aapt 验证（不通过禁入第二步）
D:\Tool\androidsdk\build-tools\35.0.0\aapt.exe dump badging app\build\outputs\apk\debug\app-debug.apk | Select-Object -First 2
```

- 产物：`app/build/outputs/apk/debug/app-debug.apk`。
- 签名：内部测试用固定 debug 签名 `app/bridge-debug.keystore`（别名 `androiddebugkey` / 密码 `android`，已入库，本机与 CI 共用，覆盖安装不报签名冲突）。

---

## 第二步：推送魔百盒服务器，远程部署

目标机器 = **魔百盒（mbh）**，LAN `192.168.31.30`（SSH 别名 `mbh`，免密可用，Armbian aarch64）。不再泛指其它机器或流程。

```powershell
# ① 本地落地：拷贝 APK 到更新目录（命名 bridge-v<大版本>.<功能号两位>.<流水三位>.apk，如 bridge-v0.04.001.apk）
Copy-Item app\build\outputs\apk\debug\app-debug.apk server\data\updates\bridge-v0.04.001.apk

# ② 回填 update.json：version / notes / sha256 / size / released_at（打包后现算）
#    （sha256: Get-FileHash 算；size: (Get-Item).Length）

# ③ 唯一留存（本地）：删 app\build\...\app-debug.apk、releases\ 副本、updates\ 旧版本 APK

# ④ 远程部署（PowerShell 下逐条执行）
ssh mbh "cd /home/qwe159357/software/appClient/server/data/updates && mkdir -p .bak && mv bridge-v旧版本.apk .bak/ && cp update.json .bak/update.json.v旧版本"
scp server\data\updates\bridge-v0.04.001.apk server\data\updates\update.json mbh:/home/qwe159357/software/appClient/server/data/updates/
ssh mbh "sha256sum /home/qwe159357/software/appClient/server/data/updates/bridge-v0.04.001.apk"   # 与本地比对一致
ssh mbh "sudo supervisorctl restart appclient:appclient-server"

# ⑤ 验证（★ mbh 服务端 API 必须走 ssh 到本机 curl，从外部直连收不到响应）
ssh mbh "curl -s 127.0.0.1:15160/api/updates/latest"   # version 已切换为新版本
```

关键事实：
- 服务端 check_update = `GET /api/updates/latest`，扫描 updates 目录取**文件名版本最高**的 `.apk`（`.bak/` 子目录不会被扫）；旧 APK 必须移入 `.bak/`（不能原地改名留着）。
- 服务由 supervisor 托管 `appclient:appclient-server`：改 update.json / 换 APK 后必须 restart 重新加载。

---

## 第三步：总结归纳文档 → 添加锚点 → 推送 GitHub → 触发仓库打包

### 3.1 总结归纳 + 锚点

`docs/CHANGELOG.md` **顶部**插入本次里程碑条目，内含「**仓库同步锚点**」小节（格式见 v0.3.015 条目）：

| 锚点字段 | 含义 |
|---|---|
| main 同步提交 | API 推送产生的 commit sha（推送后回填核对） |
| 发布标签 | `v<版本号>`（如 `v0.04.001`）→ CI run 编号与结论 |
| 更新通道产物（mbh） | APK 文件名、sha256、字节数、aapt 验证值 |
| 真机装机 | 设备/版本实证（若有） |

### 3.2 推送 GitHub（API 通道，一次性发布脚本）

git 协议常不可用，走 GitHub Git Data API。脚本结构（模板：`build/_root_cleanup_20261118/push_182.py`）：

```
blob（逐文件 base64）→ tree（base_tree=远程 HEAD）→ commit → PATCH refs/heads/main
→ 创建 tag refs/tags/v<版本号>（如 refs/tags/v0.04.001；422 已存在则 PATCH 强制改指向）
→ POST actions/workflows/release.yml/dispatches（ref=标签名）
```

- **FILES 列表必须覆盖本次全部改动**：新增/修改源码 + `app/build.gradle.kts` + `docs/CHANGELOG.md` + `server/data/updates/update.json`。
- API push 基于「远程 HEAD」新造提交，不并入本地 git 历史，属正常；本地 git 仅作参考。
- 行尾符差异（本地 LF / API 上传 CRLF）会让 `git diff` 显示整文件重写，属假差异，用 `git diff --ignore-cr-at-eol --stat` 复核。

### 3.3 触发仓库打包 + 复核

```powershell
# 1. 轮询 CI run 至 completed / success
python <脚本>   # GET actions/runs?limit=1，或 gh_api.py runs --limit 1 --detail

# 2. gh-proxy 下载 Release APK 复核（CI 产物与已部署产物版本必须一致）
curl.exe -L -o releases\bridge-v0.04.001-ci.apk "https://v4.gh-proxy.org/https://github.com/qwe159357890/bridge/releases/download/v0.04.001/app-debug.apk"

# 3. aapt 复核 versionCode/versionName == 目标值；sha256 记入锚点
# 4. 复核通过后删除下载副本（遵守唯一留存铁律）
```

- **★ API 建 tag 的触发行为（v0.3.024 二次修正）**：POST `/git/refs` **新建** tag 会触发 `on:push:tags`，与 dispatch 形成**双 run**。两 run 同时构建，可能因网络瞬时抖动（实测 push run 撞上 KSP 插件 `2.0.21-1.0.28` 仓库解析失败）导致其中一个 **failure——并非无害，会浪费 CI + 产生红色失败记录**；但成功的 run 会正常产出 Release（softprops/action-gh-release 幂等更新不冲突）。建议 dispatch 前先取消 push 触发的 run，或只靠 push 触发不 dispatch。PATCH 更新已有 tag 可能不触发 push。dispatch 仍是必要兜底（ref=标签名）。
- `release.yml` 内 `softprops/action-gh-release@v2` 在 tag 上自动创建 Release 并上传 APK，**无需手动上传**。
- CI 环境：JDK 17 + Gradle 8.13，与本地严格匹配。
- **回溯补历史 Release**（仅此场景）才需手动建 Release + 上传本地 APK 资产；`uploads.github.com` 必须直连（`ProxyHandler({})`），否则 404。

---

## 附录A：环境参数速查

| 项 | 值 |
|---|---|
| 仓库 | `qwe159357890/bridge`，主分支 `main`，工作流 `release.yml` |
| JDK | `D:\Tool\Java\jdk-17.0.20.1+1` |
| aapt | `D:\Tool\androidsdk\build-tools\35.0.0\aapt.exe` |
| adb | `D:\Tool\androidsdk\platform-tools\adb.exe`（PATH 上的是旧版，必须用此路径） |
| mbh | SSH 别名 `mbh`（LAN 192.168.31.30）；部署路径 `/home/qwe159357/software/appClient/server/data/updates/` |
| 服务 | supervisor `appclient:appclient-server`，本机端口 `15160` |
| 下载代理 | `https://v4.gh-proxy.org/` 前缀 |
| token | 根目录 `gh_token.txt` 直读（repo + workflow 权限） |

## 附录B：真机装机三通道

| 通道 | 适用 | 要点 |
|---|---|---|
| ① USB / WiFi adb | 手机同网 | `adb connect <ip>:5555 && adb install -r <apk>`（用附录A 绝对路径的 adb；写操作前征得用户同意） |
| ② check_update | 手机仅移动数据 | 依赖第二/三步的 updates/ + update.json，手机「检查更新」自取 |
| ③ adb over VNT | 仅应急 | 极不稳定，禁止传大文件 |

## 附录C：踩坑备忘

1. API 通道连通性探测：`api.github.com` 返回 401（未带 token）即通；`github.com` 返回 000 = git 协议不可用，走 API。
2. 改 tag 指向新提交：先 `DELETE /repos/{repo}/git/refs/tags/vX`，再重建，再 dispatch。
3. 多文件（含二进制 keystore）提交必须一次 push 完成（blob→tree→commit→PATCH ref）。
4. 本地=远程核对：打包前确认远程 `main` 的 versionName 与本地一致，不一致先同步再走流程。
5. 打包范围 ≠ 提交范围：APK 只含 `app/`+`core/` Android 模块；`server/`（Python）与 `admin/`（Vue）不进 APK，但其改动照常随 FILES 提交入库。
6. 正式上架（未来）：换正式 keystore + GitHub Secrets `KEYSTORE_BASE64`，见 `references/aurelay-main`。

---

*本流程由 2026-12-01 v0.3.016 发布定版固化；2026-12-26 自计算器 v0.04.001 起切换为「大版本.功能号两位.功能内流水三位」版本号编号规则。*
