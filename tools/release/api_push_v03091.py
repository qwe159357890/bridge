# -*- coding: utf-8 -*-
"""推送 v0.3.091（工具页新增实时公交：车来了直连 + 高德 SDK/Web 一体化）到远程 main

包含：新增 bus 全部源码与城市快照、Gradle/Manifest/ToolsPage/MainScreen/MainActivity、
update.json、CHANGELOG、实时公交设计/评估文档与 INDEX、本发布脚本。
不建 tag，避免重复触发 CI 打包（沿用 v0.3.086~090 做法）。

用法：cd 项目根目录后  python tools/release/api_push_v03091.py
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
    "app/src/main/AndroidManifest.xml",
    "app/src/main/assets/bus/chelaile_cities.json",
    "app/src/main/java/my/bridge/com/MainActivity.kt",
    "app/src/main/java/my/bridge/com/ui/ToolsPage.kt",
    "app/src/main/java/my/bridge/com/ui/MainScreen.kt",
    "app/src/main/java/my/bridge/com/bus/BusGeo.kt",
    "app/src/main/java/my/bridge/com/bus/BusModels.kt",
    "app/src/main/java/my/bridge/com/bus/BusPrefs.kt",
    "app/src/main/java/my/bridge/com/bus/BusReminder.kt",
    "app/src/main/java/my/bridge/com/bus/BusRepository.kt",
    "app/src/main/java/my/bridge/com/bus/BusUiState.kt",
    "app/src/main/java/my/bridge/com/bus/amap/AmapRouteGateway.kt",
    "app/src/main/java/my/bridge/com/bus/amap/AmapSdkService.kt",
    "app/src/main/java/my/bridge/com/bus/amap/AmapWebClient.kt",
    "app/src/main/java/my/bridge/com/bus/amap/BusAmapConfig.kt",
    "app/src/main/java/my/bridge/com/bus/amap/BusAmapManager.kt",
    "app/src/main/java/my/bridge/com/bus/provider/BusProvider.kt",
    "app/src/main/java/my/bridge/com/bus/provider/ChelaileClient.kt",
    "app/src/main/java/my/bridge/com/bus/provider/ChelaileConfig.kt",
    "app/src/main/java/my/bridge/com/bus/provider/ChelaileCrypto.kt",
    "app/src/main/java/my/bridge/com/bus/provider/ChelaileProvider.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusCityPickerPage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusComponents.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusFavoritesEditPage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusHomePage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusLinePage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusMePage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusPage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusRouteMap.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusRoutePage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusSearchPage.kt",
    "app/src/main/java/my/bridge/com/bus/ui/BusStopPage.kt",
    "server/data/updates/update.json",
    "docs/CHANGELOG.md",
    "docs/INDEX.md",
    "docs/research/实时公交工具集成设计.md",
    "docs/research/实时公交工具集成评估报告.md",
    "tools/release/api_push_v03091.py",
]

MESSAGE = "工具页新增实时公交：车来了直连数据源与高德 SDK 地图算路一体化 v0.3.091"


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
        if repo_path == "Gradle 占位":
            continue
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
