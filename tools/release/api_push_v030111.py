# -*- coding: utf-8 -*-
"""推送喵喵机对接 PC 端常驻会话升级到远程 main（v0.3.110 → v0.3.111）

包含：命令目录（删 paperang_connect、加 open/status/close、改 print）、Command 常量、
新建 PaperangSessionManager（常驻会话 + 保活）、命令执行器四方法改造、CommandModule 注册、
版本号与更新通道清单、命令文档（README/paperang.md）、台账 §十一、CHANGELOG、改前快照、本发布脚本。
只推送 main，不建标签，不触发仓库打包（沿用惯例）。

用法：cd 项目根目录后  python tools/release/api_push_v030111.py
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
    # 服务端命令目录 + 客户端常量 + 注册
    "server/app/core/command_catalog.py",
    "core/core-network/src/main/java/my/bridge/com/core/network/ws/Command.kt",
    "app/src/main/java/my/bridge/com/di/CommandModule.kt",
    # 常驻会话管理器（新建）与命令执行器（四方法）
    "app/src/main/java/my/bridge/com/paperang/PaperangSessionManager.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangCommandExecutors.kt",
    # 版本号与更新通道清单
    "app/build.gradle.kts",
    "server/data/updates/update.json",
    # 命令文档
    "docs/api/commands/README.md",
    "docs/api/commands/paperang.md",
    # 台账与 CHANGELOG
    "docs/dev/paperang-change-ledger.md",
    "docs/CHANGELOG.md",
    # 改前快照（v0.3.111）
    "docs/dev/snapshots/paperang-v0.3.111/Command.kt",
    "docs/dev/snapshots/paperang-v0.3.111/CommandModule.kt",
    "docs/dev/snapshots/paperang-v0.3.111/PaperangCommandExecutors.kt",
    "docs/dev/snapshots/paperang-v0.3.111/command_catalog.py",
    "docs/dev/snapshots/paperang-v0.3.111/paperang.md",
    "docs/dev/snapshots/paperang-v0.3.111/README.md",
    # 本发布脚本
    "tools/release/api_push_v030111.py",
]

MESSAGE = "喵喵机对接 PC 端常驻会话：paperang_connect/print 改为 paperang_open/status/print/close 四条命令，新增 PaperangSessionManager 跨命令常驻会话与每 10 秒保活、断连复位（v0.3.111）"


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
    print(f"新提交 {resp['sha']}", flush=True)

    code, resp = request(token, "PATCH", f"/repos/{REPO}/git/refs/heads/{BRANCH}",
                         {"sha": resp["sha"], "force": True})
    assert code in (200, 201), f"更新分支失败 {code} {resp}"
    print(f"分支 {BRANCH} 已更新", flush=True)


if __name__ == "__main__":
    main()
