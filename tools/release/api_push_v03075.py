# -*- coding: utf-8 -*-
"""推送 v0.3.075（千里眼对讲回执兼容 + Wosee 平台改名 + 设备名称/型号显示修复）到远程 main

包含：aggmonitor 全部源码（修改 QlyTalk/WoseeAdapter/AggPlatform/AggMessagePage/
AggMonitorPage/AggPrefs 及相关日志与改名）、build.gradle、update.json、
CHANGELOG、INDEX、聚合监控功能进度表、聚合监控集成设计、聚合监控消息告警页面设计、
三个交互演示 HTML 原型、发布脚本。
不建 tag，避免重复触发 CI 打包。

用法：cd 项目根目录后  python tools/release/api_push_v03075.py
依赖：仅标准库；令牌从项目根 gh_token.txt 读取。
"""
import base64
import json
import os
import time
import urllib.error
import urllib.request

API = "https://api.github.com"
REPO = "qwe159357890/bridge"
BRANCH = "main"
TOKEN_FILE = "gh_token.txt"

OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))

AGG_DIR = "app/src/main/java/my/bridge/com/aggmonitor"

BINARY_EXT = (".so", ".apk", ".jar", ".png", ".jpg", ".jpeg", ".webp", ".bin", ".cer")

FILES = [
    "app/build.gradle.kts",
    "server/data/updates/update.json",
    "docs/CHANGELOG.md",
    "docs/INDEX.md",
    "docs/聚合监控功能进度表.md",
    "docs/research/聚合监控集成设计.md",
    "docs/research/聚合监控消息告警页面设计.md",
    "assets/design/聚合监控/聚合监控设备页网格列表模式交互演示.html",
    "assets/design/聚合监控/聚合监控云对讲交互演示.html",
    "assets/design/聚合监控/聚合监控设置页交互演示.html",
    "tools/release/api_push_v03075.py",
] + [
    f"{AGG_DIR}/{name}"
    for name in sorted(os.listdir(AGG_DIR))
    if name.endswith(".kt")
]

MESSAGE = "修复：千里眼对讲回执超时与 Wosee 平台改名及设备名称型号显示 v0.3.075"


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
                payload = resp.read()
                text = payload.decode("utf-8", "ignore")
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
    """执行一次 API 推送（不创建 tag，不触发 CI）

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
        local_path = repo_path
        if not os.path.exists(local_path):
            print(f"跳过缺失文件 {local_path}", flush=True)
            continue
        with open(local_path, "rb") as f:
            raw = f.read()
        content = raw if local_path.lower().endswith(BINARY_EXT) else to_lf(raw)
        b64 = base64.b64encode(content).decode("ascii")
        code, resp = request(token, "POST", f"/repos/{REPO}/git/blobs",
                             {"content": b64, "encoding": "base64"})
        assert code in (200, 201), f"建 blob 失败 {repo_path}: {code} {resp}"
        entries.append({"path": repo_path, "mode": "100644",
                        "type": "blob", "sha": resp["sha"]})
        print(f"  blob {repo_path} ({len(content)}B) -> {resp['sha'][:8]}", flush=True)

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
                         {"sha": resp['sha'], "force": True})
    assert code in (200, 201), f"更新分支失败 {code} {resp}"
    print(f"分支 {BRANCH} 已更新", flush=True)


if __name__ == "__main__":
    main()
