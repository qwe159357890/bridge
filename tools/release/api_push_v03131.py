"""推送白噪音混音台阶段成果与同步既有工具改动到远程 main（v0.3.115 → v0.3.131）

包含：白噪音混音台全部原生代码与资源（实时合成引擎、声场页面、控制器、Media3 媒体通知服务、溪流采样）、
收音机与游戏中心完整代码及既有未同步的发布脚本、文档、更新清单；只推送 main，不建标签，不触发仓库打包。

用法：cd 项目根目录后  python tools/release/api_push_v03131.py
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
    "app/proguard-rules.pro",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/assets/huangli_activities.json",
    "app/src/main/assets/radio/stations.json",
    "app/src/main/assets/whitenoise/stream.wav",
    "app/src/main/java/my/bridge/com/CrashReporter.kt",
    "app/src/main/java/my/bridge/com/MainActivity.kt",
    "app/src/main/java/my/bridge/com/aggmonitor/AggLivePlayer.kt",
    "app/src/main/java/my/bridge/com/di/CommandModule.kt",
    "app/src/main/java/my/bridge/com/game/GameHubPage.kt",
    "app/src/main/java/my/bridge/com/game/GameUiState.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuAiEngine.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuBoard.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuBoardView.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuComponents.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuController.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuEvaluator.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuModels.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuOpeningBook.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuPage.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuPatternTable.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuPrefs.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuSearch.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuSound.kt",
    "app/src/main/java/my/bridge/com/game/gomoku/GomokuThreatSearch.kt",
    "app/src/main/java/my/bridge/com/media/BluetoothMediaButtonListener.kt",
    "app/src/main/java/my/bridge/com/radio/RadioAudioTap.kt",
    "app/src/main/java/my/bridge/com/radio/RadioCatalog.kt",
    "app/src/main/java/my/bridge/com/radio/RadioCatalogUpdater.kt",
    "app/src/main/java/my/bridge/com/radio/RadioComponents.kt",
    "app/src/main/java/my/bridge/com/radio/RadioCustomStations.kt",
    "app/src/main/java/my/bridge/com/radio/RadioListComponents.kt",
    "app/src/main/java/my/bridge/com/radio/RadioLoudnessProcessor.kt",
    "app/src/main/java/my/bridge/com/radio/RadioManageSheet.kt",
    "app/src/main/java/my/bridge/com/radio/RadioModels.kt",
    "app/src/main/java/my/bridge/com/radio/RadioNetworkMonitor.kt",
    "app/src/main/java/my/bridge/com/radio/RadioPage.kt",
    "app/src/main/java/my/bridge/com/radio/RadioPlayback.kt",
    "app/src/main/java/my/bridge/com/radio/RadioPlaybackService.kt",
    "app/src/main/java/my/bridge/com/radio/RadioPlaylistIo.kt",
    "app/src/main/java/my/bridge/com/radio/RadioPrefs.kt",
    "app/src/main/java/my/bridge/com/radio/RadioSourceHealthStore.kt",
    "app/src/main/java/my/bridge/com/radio/RadioUiState.kt",
    "app/src/main/java/my/bridge/com/scanner/ScanUploadClient.kt",
    "app/src/main/java/my/bridge/com/ui/MainScreen.kt",
    "app/src/main/java/my/bridge/com/ui/ScanPages.kt",
    "app/src/main/java/my/bridge/com/ui/TabOrderPrefs.kt",
    "app/src/main/java/my/bridge/com/ui/ToolsPage.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseAudio.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseComponents.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseController.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseDsp.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseFieldView.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseModels.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoisePage.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoisePrefs.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseService.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseSynths.kt",
    "app/src/main/java/my/bridge/com/whitenoise/WhiteNoiseUiState.kt",
    "app/src/main/res/drawable/ic_radio_back.xml",
    "app/src/main/res/drawable/ic_radio_clock.xml",
    "app/src/main/res/drawable/ic_radio_close.xml",
    "app/src/main/res/drawable/ic_radio_manage.xml",
    "app/src/main/res/drawable/ic_radio_next.xml",
    "app/src/main/res/drawable/ic_radio_pause.xml",
    "app/src/main/res/drawable/ic_radio_play.xml",
    "app/src/main/res/drawable/ic_radio_prev.xml",
    "app/src/main/res/drawable/ic_radio_radio.xml",
    "app/src/main/res/drawable/ic_radio_search.xml",
    "app/src/main/res/drawable/ic_radio_shuffle.xml",
    "app/src/main/res/drawable/ic_radio_source.xml",
    "app/src/main/res/drawable/ic_radio_star.xml",
    "app/src/main/res/drawable/ic_radio_star_fill.xml",
    "app/src/main/res/drawable/ic_radio_stop.xml",
    "app/src/main/res/drawable/ic_radio_timer.xml",
    "app/src/main/res/drawable/ic_radio_tune.xml",
    "app/src/main/res/drawable/ic_whitenoise.xml",
    "app/src/main/res/raw/gomoku_click.wav",
    "app/src/main/res/raw/gomoku_draw.wav",
    "app/src/main/res/raw/gomoku_lose.wav",
    "app/src/main/res/raw/gomoku_move.wav",
    "app/src/main/res/raw/gomoku_resign.wav",
    "app/src/main/res/raw/gomoku_win.wav",
    "app/src/main/res/values/strings.xml",
    "assets/design/收音机原型/收音机原型.html",
    "assets/design/车辆控制原型/car.png",
    "assets/design/车辆控制原型/mascot.png",
    "core/core-network/src/main/java/my/bridge/com/core/network/ws/Command.kt",
    "docs/CHANGELOG.md",
    "docs/INDEX.md",
    "docs/dev/snapshots/paperang-v0.3.111/Command.kt",
    "docs/dev/snapshots/paperang-v0.3.111/CommandModule.kt",
    "docs/dev/snapshots/paperang-v0.3.111/command_catalog.py",
    "docs/guides/收音机.md",
    "docs/guides/游戏.md",
    "docs/guides/白噪音.md",
    "docs/research/收音机工具全量优化实施设计.md",
    "docs/research/收音机工具集成评估报告.md",
    "docs/research/游戏中心与五子棋原生实现设计.md",
    "docs/research/白噪音混音台工具集成设计.md",
    "docs/research/聚合监控消息告警页面设计.md",
    "docs/research/聚合监控集成设计.md",
    "docs/聚合监控功能进度表.md",
    "gradle/libs.versions.toml",
    "gradlew",
    "gradlew.bat",
    "server/app/api/router.py",
    "server/app/api/v1/radio.py",
    "server/app/core/command_catalog.py",
    "server/data/updates/update.json",
    "tools/radio/build_radio_catalog.py",
    "tools/release/api_push_v03131.py",
]

MESSAGE = "工具页新增白噪音混音台：十六种声音原生实时合成、声场光球、场景定时与媒体通知播放暂停停止；同步收音机、游戏中心与白噪音完整代码、文档及更新清单（v0.3.131）"

# 判断文件是否按二进制处理（避免换行符转换破坏音频/动态库/图片）
def is_binary(path):
    return path.endswith((".db", ".bin", ".png", ".jpg", ".jpeg", ".webp", ".keystore", ".json", ".wav", ".so", ".ogg", ".mp3", ".cer", ".ttf", ".woff", ".zip", ".apk"))

# 调用 GitHub API（统一无代理，瞬时握手超时自动重试 3 次）
def request(token, method, path, body=None, timeout=300):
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
    """按清单上传全部文件并一次性提交到远程 main"""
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
        content = raw if is_binary(repo_path) else to_lf(raw)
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
