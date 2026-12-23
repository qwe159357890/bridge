# -*- coding: utf-8 -*-
"""推送喵喵机打印功能到远程 main（v0.3.096 → v0.3.107，编辑器重新设计）

包含：喵喵机目录全部源码与测试、工具页入口、依赖、版本号、更新通道清单、
喵喵机相关文档（使用文档、设计、台账、原型、改前快照）、文档索引、CHANGELOG、本发布脚本。
只推送 main，不建标签，不触发仓库打包（沿用 v0.3.086 到 v0.3.095 的做法）。

用法：cd 项目根目录后  python tools/release/api_push_v030107.py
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
    "app/build.gradle.kts",
    "gradle/libs.versions.toml",
    "app/src/main/java/my/bridge/com/ui/ToolsPage.kt",
    "app/src/main/java/my/bridge/com/ui/MainScreen.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangDoc.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangEditor.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangMemory.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangPage.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangProtocol.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangSession.kt",
    "app/src/main/java/my/bridge/com/paperang/PaperangUi.kt",
    "app/src/test/java/my/bridge/com/paperang/PaperangEditorTest.kt",
    "app/src/test/java/my/bridge/com/paperang/PaperangProtocolTest.kt",
    "server/data/updates/update.json",
    "docs/CHANGELOG.md",
    "docs/INDEX.md",
    "docs/guides/喵喵机打印.md",
    "docs/dev/paperang-change-ledger.md",
    "docs/dev/paperang-editor-v4-design.md",
    "docs/dev/paperang-ui-prototype.html",
    "docs/dev/paperang-editor-v4-prototype.html",
    "docs/dev/paperang-edit-interaction-note.html",
    "docs/dev/paperang-snapshots/prototype-v1/paperang-ui-prototype.html",
    "docs/dev/paperang-snapshots/prototype-v2/paperang-ui-prototype.html",
    "docs/dev/paperang-snapshots/v0.3.099/PaperangPage.kt",
    "docs/dev/paperang-snapshots/v0.3.099/PaperangProtocol.kt",
    "docs/dev/paperang-snapshots/v0.3.099/PaperangSession.kt",
    "docs/dev/snapshots/paperang-v0.3.104/PaperangDoc.kt",
    "docs/dev/snapshots/paperang-v0.3.104/PaperangMemory.kt",
    "docs/dev/snapshots/paperang-v0.3.104/PaperangPage.kt",
    "docs/dev/snapshots/paperang-v0.3.105/PaperangDoc.kt",
    "docs/dev/snapshots/paperang-v0.3.105/PaperangEditor.kt",
    "docs/dev/snapshots/paperang-v0.3.105/PaperangEditorTest.kt",
    "docs/dev/snapshots/paperang-v0.3.105/PaperangMemory.kt",
    "docs/dev/snapshots/paperang-v0.3.105/PaperangPage.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangDoc.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangEditor.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangEditorTest.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangMemory.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangPage.kt",
    "docs/dev/snapshots/paperang-v0.3.106/PaperangUi.kt",
    "tools/release/api_push_v030107.py",
]

MESSAGE = "喵喵机打印功能入库：编辑器重新设计，所有文字可分别设置样式，标题与内容的样式按钮分开（v0.3.096→v0.3.107）"

MESSAGE = "路线规划当前位置改为高德逆地理具体地址展示，不再固定显示我的位置 v0.3.095"


# 调用 GitHub API（统一无代理，瞬时握手超时自动重试 3 次）
def request(token, method, path, body=None, timeout=180):
    """发送 GitHub API 请求并返回 (状态码, JSON 字典)

    :param token: GitHub 访问令牌
    :param method: HTTP 方法
    :param path: API 路径
    :param body: 请求体字典或 None
    :param timeout: 单次超时秒数
    :return: (状态码, 响应字典)
    """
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
    """把 CRLF/CR 统一为 LF

    :param b: 原始字节
    :return: LF 归一化后的字节
    """
    return b.replace(b"\r\n", b"\n").replace(b"\r", b"\n")


# 主流程：读取远程 main → 建 blob/tree/commit → 更新 main 引用
def main():
    """执行一次 API 推送（只更新 main，不创建标签，不触发仓库打包）

    :return: 无
    """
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
