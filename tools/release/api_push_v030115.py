# -*- coding: utf-8 -*-
"""推送车控助手原生三页集成到远程 main（v0.3.114 → v0.3.115）

包含：carcontrol 原生 Compose 五文件、工具页入口与主界面挂载、23 个矢量图标与 3 张
图片资源、原型 HTML 定档稿、版本号与更新通道清单、CHANGELOG 条目及本发布脚本。
只推送 main，不建标签，不触发仓库打包。

用法：cd 项目根目录后  python tools/release/api_push_v030115.py
依赖：仅标准库；令牌从项目根 gh_token.txt 读取。
"""
import os
import json
import time
import base64
import urllib.error
import urllib.request

API = "https://api.github.com"
REPO = "qwe159357890/bridge"
BRANCH = "main"
TOKEN_FILE = "gh_token.txt"

OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))

FILES = [
    # 车控助手原生 Compose 实现
    "app/src/main/java/my/bridge/com/carcontrol/CarControlCommon.kt",
    "app/src/main/java/my/bridge/com/carcontrol/CarControlHome.kt",
    "app/src/main/java/my/bridge/com/carcontrol/CarControlPage.kt",
    "app/src/main/java/my/bridge/com/carcontrol/CarControlSettings.kt",
    "app/src/main/java/my/bridge/com/carcontrol/CarControlVehicle.kt",
    # 工具页入口与主界面挂载
    "app/src/main/java/my/bridge/com/ui/ToolsPage.kt",
    "app/src/main/java/my/bridge/com/ui/MainScreen.kt",
    # 图片资源
    "app/src/main/res/drawable-nodpi/cc_car.png",
    "app/src/main/res/drawable-nodpi/cc_mascot.png",
    "app/src/main/res/drawable-nodpi/cc_car_top.png",
    # 版本号与更新通道清单
    "app/build.gradle.kts",
    "server/data/updates/update.json",
    # 原型定档稿
    "assets/design/车辆控制原型/车控助手原型.html",
    # 文档
    "docs/CHANGELOG.md",
    # 本发布脚本
    "tools/release/api_push_v030115.py",
]

# 自动补齐全部 cc_ic_* 矢量图标
_drawable_dir = "app/src/main/res/drawable"
for _name in sorted(os.listdir(_drawable_dir)):
    if _name.startswith("cc_ic_") and _name.endswith(".xml"):
        FILES.append(f"{_drawable_dir}/{_name}")

MESSAGE = "工具页新增车控助手：纯原生 Compose 复刻首页、车辆状态、设置三页（解锁动画、旋转轮毂、空调滑块、快捷按钮、主题色板等，v0.3.115）"


# 调用 GitHub API（统一无代理，瞬时握手超时自动重试 3 次）
def request(token, method, path, body=None, timeout=180):
    """发送 GitHub API 请求并返回 (状态码, JSON 字典)"""
    data = json.dumps(body).encode("utf-8") if body is not None else None
    last_err = None
    for attempt in range(3):
        req = urllib.request.Request(API + path, data=data, method=method)
        req.add_header("Authorization", "Bearer " + token)
        req.add_header("Accept", "application/vnd.github+json")
        req.add_header("User-Agent", "gh-api-tool")
        if data is not None:
            req.add_header("Content-Type", "application/json")
        try:
            with OPENER.open(req, timeout=timeout) as resp:
                text = resp.read().decode("utf-8", "ignore")
                return resp.status, (json.loads(text) if text.strip() else {})
        except urllib.error.HTTPError as e:
            text = e.read().decode("utf-8", "ignore")
            try:
                return e.code, json.loads(text)
            except Exception:
                return e.code, {"_raw": text}
        except Exception as e:
            last_err = e
            time.sleep(2 + attempt * 2)
    raise last_err


# 文本统一换行符为 LF
def to_lf(b):
    """把 CRLF/CR 统一为 LF"""
    return b.replace(b"\r\n", b"\n").replace(b"\r", b"\n")


# 主流程：读取远程 main → 建 blob/tree/commit → 更新 main 引用
def main():
    with open(TOKEN_FILE, "r", encoding="utf-8") as f:
        token = f.read().strip()

    code, ref = request(token, "GET", f"/repos/{REPO}/git/ref/heads/{BRANCH}")
    assert code == 200, f"取分支失败 {code} {ref}"
    parent = ref["object"]["sha"]
    code, commit = request(token, "GET", f"/repos/{REPO}/git/commits/{parent}")
    assert code == 200, f"取父提交失败 {code} {commit}"
    base_tree = commit["tree"]["sha"]
    print(f"父提交 {parent} / 基础树 {base_tree[:8]}", flush=True)

    entries = []
    for repo_path in FILES:
        if not os.path.exists(repo_path):
            print(f"跳过缺失文件 {repo_path}", flush=True)
            continue
        with open(repo_path, "rb") as f:
            raw = f.read()
        content = raw if repo_path.endswith((".db", ".bin", ".png", ".jpg", ".keystore", ".json")) else to_lf(raw)
        b64 = base64.b64encode(content).decode("ascii")
        code, resp = request(token, "POST", f"/repos/{REPO}/git/blobs",
                             {"content": b64, "encoding": "base64"})
        assert code in (200, 201), f"建 blob 失败 {repo_path}: {code} {resp}"
        entries.append({"path": repo_path, "mode": "100644",
                        "type": "blob", "sha": resp["sha"]})
        print(f"  blob {repo_path} ({len(content)}B) -> {resp['sha'][:8]}", flush=True)

    assert len(entries) == len(FILES), "有文件缺失，停止推送"
    code, resp = request(token, "POST", f"/repos/{REPO}/git/trees",
                         {"base_tree": base_tree, "tree": entries})
    assert code in (200, 201), f"建 tree 失败 {code} {resp}"
    tree = resp["sha"]
    print(f"新树 {tree[:8]}", flush=True)

    code, resp = request(token, "POST", f"/repos/{REPO}/git/commits",
                         {"message": MESSAGE, "tree": tree, "parents": [parent]})
    assert code in (200, 201), f"建 commit 失败 {code} {resp}"
    new_sha = resp["sha"]
    print(f"新提交 {new_sha}", flush=True)

    code, resp = request(token, "PATCH", f"/repos/{REPO}/git/refs/heads/{BRANCH}",
                         {"sha": new_sha, "force": True})
    assert code in (200, 201), f"更新分支失败 {code} {resp}"
    print(f"分支 {BRANCH} 已更新 -> {new_sha}", flush=True)


if __name__ == "__main__":
    main()
