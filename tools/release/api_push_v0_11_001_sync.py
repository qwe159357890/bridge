"""仓库全量同步 v0.3.132→v0.11.001（GitHub Git Data API，blob→tree→commit→PATCH main）。

基线：远程 main 8add6e6c9d149f3afa099d8411ac757f97bf6a8f（v0.3.131 锚点提交）
目标：v0.11.001 工作区全量补齐（新增 + 实质修改 + 落盘文档/锚点/本脚本）
依据：docs/dev/仓库同步差异总结_v0.3.131至v0.11.001.md
只推 main，不建标签、不触发 Actions；文本统一 LF，二进制保持原始字节。
"""
import os
import sys
import json
import time
import base64
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
os.chdir(ROOT)
API = "https://api.github.com"
REPO = "qwe159357890/bridge"
BRANCH = "main"
TOKEN_FILE = "gh_token.txt"

FILES = [
    "app/build.gradle.kts",
    "app/proguard-rules.pro",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/java/my/bridge/com/calculator/CalculatorEngine.kt",
    "app/src/main/java/my/bridge/com/calculator/CalculatorInput.kt",
    "app/src/main/java/my/bridge/com/calculator/CalculatorModels.kt",
    "app/src/main/java/my/bridge/com/calculator/CalculatorPage.kt",
    "app/src/main/java/my/bridge/com/calculator/CalculatorPrefs.kt",
    "app/src/main/java/my/bridge/com/calculator/CalculatorUiState.kt",
    "app/src/main/java/my/bridge/com/compass/CompassPage.kt",
    "app/src/main/java/my/bridge/com/compass/CompassUiState.kt",
    "app/src/main/java/my/bridge/com/game/GameHubPage.kt",
    "app/src/main/java/my/bridge/com/game/GameUiState.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuAi.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuComponents.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuController.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuModels.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuPage.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuPrefs.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuRules.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuSound.kt",
    "app/src/main/java/my/bridge/com/game/doudizhu/DoudizhuSoundRes.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigBleLockSchema.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigDoorSchema.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigModels.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigPage.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigPageState.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigProfile.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigPullLog.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigSchema.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigServer.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigServerController.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigServerService.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigStore.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigTricycleSchema.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigUiState.kt",
    "app/src/main/java/my/bridge/com/lockconfig/LockConfigWebClient.kt",
    "app/src/main/java/my/bridge/com/ruler/RulerPage.kt",
    "app/src/main/java/my/bridge/com/ruler/RulerPrefs.kt",
    "app/src/main/java/my/bridge/com/ruler/RulerUiState.kt",
    "app/src/main/java/my/bridge/com/stopwatch/StopwatchModels.kt",
    "app/src/main/java/my/bridge/com/stopwatch/StopwatchPage.kt",
    "app/src/main/java/my/bridge/com/stopwatch/StopwatchPrefs.kt",
    "app/src/main/java/my/bridge/com/stopwatch/StopwatchUiState.kt",
    "app/src/main/java/my/bridge/com/ui/MainScreen.kt",
    "app/src/main/java/my/bridge/com/ui/ToolsPage.kt",
    "app/src/main/res/drawable-nodpi/ic_calculator.png",
    "app/src/main/res/drawable-nodpi/ic_doudizhu.png",
    "app/src/main/res/drawable-nodpi/ic_stopwatch.png",
    "app/src/main/res/drawable/ic_compass.xml",
    "app/src/main/res/drawable/ic_ruler.xml",
    "app/src/main/res/raw/ddz_airplane.mp3",
    "app/src/main/res/raw/ddz_beat_dead.mp3",
    "app/src/main/res/raw/ddz_bgm.mp3",
    "app/src/main/res/raw/ddz_bomb.mp3",
    "app/src/main/res/raw/ddz_bomb_boom.mp3",
    "app/src/main/res/raw/ddz_call_landlord.mp3",
    "app/src/main/res/raw/ddz_cc0_card_slide_01.mp3",
    "app/src/main/res/raw/ddz_cc0_card_slide_04.mp3",
    "app/src/main/res/raw/ddz_double.mp3",
    "app/src/main/res/raw/ddz_four_two.mp3",
    "app/src/main/res/raw/ddz_four_two_pairs.mp3",
    "app/src/main/res/raw/ddz_lose.mp3",
    "app/src/main/res/raw/ddz_no_call.mp3",
    "app/src/main/res/raw/ddz_no_double.mp3",
    "app/src/main/res/raw/ddz_no_rob.mp3",
    "app/src/main/res/raw/ddz_pair.mp3",
    "app/src/main/res/raw/ddz_pair_straight.mp3",
    "app/src/main/res/raw/ddz_pass.mp3",
    "app/src/main/res/raw/ddz_pass_buyao.mp3",
    "app/src/main/res/raw/ddz_pass_guo.mp3",
    "app/src/main/res/raw/ddz_pass_yaobuqi.mp3",
    "app/src/main/res/raw/ddz_plane.mp3",
    "app/src/main/res/raw/ddz_plane_wing.mp3",
    "app/src/main/res/raw/ddz_rank_pair_10.mp3",
    "app/src/main/res/raw/ddz_rank_pair_11.mp3",
    "app/src/main/res/raw/ddz_rank_pair_12.mp3",
    "app/src/main/res/raw/ddz_rank_pair_13.mp3",
    "app/src/main/res/raw/ddz_rank_pair_14.mp3",
    "app/src/main/res/raw/ddz_rank_pair_15.mp3",
    "app/src/main/res/raw/ddz_rank_pair_3.mp3",
    "app/src/main/res/raw/ddz_rank_pair_4.mp3",
    "app/src/main/res/raw/ddz_rank_pair_5.mp3",
    "app/src/main/res/raw/ddz_rank_pair_6.mp3",
    "app/src/main/res/raw/ddz_rank_pair_7.mp3",
    "app/src/main/res/raw/ddz_rank_pair_8.mp3",
    "app/src/main/res/raw/ddz_rank_pair_9.mp3",
    "app/src/main/res/raw/ddz_rank_single_10.mp3",
    "app/src/main/res/raw/ddz_rank_single_11.mp3",
    "app/src/main/res/raw/ddz_rank_single_12.mp3",
    "app/src/main/res/raw/ddz_rank_single_13.mp3",
    "app/src/main/res/raw/ddz_rank_single_14.mp3",
    "app/src/main/res/raw/ddz_rank_single_15.mp3",
    "app/src/main/res/raw/ddz_rank_single_16.mp3",
    "app/src/main/res/raw/ddz_rank_single_17.mp3",
    "app/src/main/res/raw/ddz_rank_single_3.mp3",
    "app/src/main/res/raw/ddz_rank_single_4.mp3",
    "app/src/main/res/raw/ddz_rank_single_5.mp3",
    "app/src/main/res/raw/ddz_rank_single_6.mp3",
    "app/src/main/res/raw/ddz_rank_single_7.mp3",
    "app/src/main/res/raw/ddz_rank_single_8.mp3",
    "app/src/main/res/raw/ddz_rank_single_9.mp3",
    "app/src/main/res/raw/ddz_rank_triple_10.mp3",
    "app/src/main/res/raw/ddz_rank_triple_11.mp3",
    "app/src/main/res/raw/ddz_rank_triple_12.mp3",
    "app/src/main/res/raw/ddz_rank_triple_13.mp3",
    "app/src/main/res/raw/ddz_rank_triple_14.mp3",
    "app/src/main/res/raw/ddz_rank_triple_15.mp3",
    "app/src/main/res/raw/ddz_rank_triple_3.mp3",
    "app/src/main/res/raw/ddz_rank_triple_4.mp3",
    "app/src/main/res/raw/ddz_rank_triple_5.mp3",
    "app/src/main/res/raw/ddz_rank_triple_6.mp3",
    "app/src/main/res/raw/ddz_rank_triple_7.mp3",
    "app/src/main/res/raw/ddz_rank_triple_8.mp3",
    "app/src/main/res/raw/ddz_rank_triple_9.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_10.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_11.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_12.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_13.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_14.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_15.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_3.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_4.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_5.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_6.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_7.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_8.mp3",
    "app/src/main/res/raw/ddz_rank_triple_pair_9.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_10.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_11.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_12.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_13.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_14.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_15.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_3.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_4.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_5.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_6.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_7.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_8.mp3",
    "app/src/main/res/raw/ddz_rank_triple_single_9.mp3",
    "app/src/main/res/raw/ddz_rob_landlord.mp3",
    "app/src/main/res/raw/ddz_rocket.mp3",
    "app/src/main/res/raw/ddz_single.mp3",
    "app/src/main/res/raw/ddz_spring.mp3",
    "app/src/main/res/raw/ddz_straight.mp3",
    "app/src/main/res/raw/ddz_triple.mp3",
    "app/src/main/res/raw/ddz_triple_pair.mp3",
    "app/src/main/res/raw/ddz_triple_single.mp3",
    "app/src/main/res/raw/ddz_v1_01_dont_quarrel.mp3",
    "app/src/main/res/raw/ddz_v1_02_dont_go.mp3",
    "app/src/main/res/raw/ddz_v1_03_hello.mp3",
    "app/src/main/res/raw/ddz_v1_04_sorry_leave.mp3",
    "app/src/main/res/raw/ddz_v1_05_cooperate.mp3",
    "app/src/main/res/raw/ddz_v1_06_hurry.mp3",
    "app/src/main/res/raw/ddz_v1_07_good_cards.mp3",
    "app/src/main/res/raw/ddz_v1_08_mm_or_gg.mp3",
    "app/src/main/res/raw/ddz_v1_09_make_friends.mp3",
    "app/src/main/res/raw/ddz_v1_10_contact.mp3",
    "app/src/main/res/raw/ddz_v1_11_play_again.mp3",
    "app/src/main/res/raw/ddz_v1_12_leave.mp3",
    "app/src/main/res/raw/ddz_v1_13_goodbye.mp3",
    "app/src/main/res/raw/ddz_v1_14_disconnect.mp3",
    "app/src/main/res/raw/ddz_v1_15_quarrel2.mp3",
    "app/src/main/res/raw/ddz_v1_16_dont_go2.mp3",
    "app/src/main/res/raw/ddz_v2_01_hello.mp3",
    "app/src/main/res/raw/ddz_v2_02_sorry_leave.mp3",
    "app/src/main/res/raw/ddz_v2_03_cooperate.mp3",
    "app/src/main/res/raw/ddz_v2_04_hurry.mp3",
    "app/src/main/res/raw/ddz_v2_05_good_cards.mp3",
    "app/src/main/res/raw/ddz_v2_06_mm_or_gg.mp3",
    "app/src/main/res/raw/ddz_v2_07_make_friends.mp3",
    "app/src/main/res/raw/ddz_v2_08_contact.mp3",
    "app/src/main/res/raw/ddz_v2_09_play_again.mp3",
    "app/src/main/res/raw/ddz_v2_10_leave.mp3",
    "app/src/main/res/raw/ddz_v2_11_goodbye.mp3",
    "app/src/main/res/raw/ddz_v2_12_disconnect.mp3",
    "app/src/main/res/raw/ddz_warn_one.mp3",
    "app/src/main/res/raw/ddz_warn_two.mp3",
    "app/src/main/res/raw/ddz_win.mp3",
    "assets/design/ui-mockup-doudizhu.html",
    "docs/CHANGELOG.md",
    "docs/INDEX.md",
    "docs/dev/crash-ledger.md",
    "docs/dev/release-pipeline.md",
    "docs/dev/仓库同步差异总结_v0.3.131至v0.11.001.md",
    "docs/guides/尺子.md",
    "docs/guides/指南针.md",
    "docs/guides/斗地主.md",
    "docs/guides/游戏.md",
    "docs/guides/秒表.md",
    "docs/guides/计算器.md",
    "docs/guides/配置从服务器.md",
    "docs/research/斗地主游戏集成可行性报告.md",
    "server/data/radio/stations.json",
    "server/data/updates/update.json",
    "tools/release/release.py",
    "tools/release/api_push_v0_11_001_sync.py",
]

MESSAGE = "仓库全量同步至 v0.11.001：补推计算器/秒表/指南针/尺子/斗地主/配置从服务器三方案全部代码与文档（v0.3.132～v0.11.001），并落盘仓库同步差异总结与中文锚点"

BIN_EXT = (".db",".bin",".png",".jpg",".jpeg",".webp",".keystore",".json",".wav",".so",".ogg",".mp3",".cer",".ttf",".woff",".zip",".apk",".aac",".flac",".m4a",".gif",".ico",".jar",".aar",".dex")

def is_binary(path):
    return path.lower().endswith(BIN_EXT)

def to_lf(b):
    return b.replace(b"\r\n", b"\n").replace(b"\r", b"\n")

def read_token():
    for line in open(TOKEN_FILE, encoding="utf-8"):
        s = line.strip()
        if s and not s.startswith("#"):
            return s
    raise RuntimeError("gh_token.txt 为空")

OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))

def request(token, method, path, body=None, timeout=300):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    last = None
    for attempt in range(4):
        req = urllib.request.Request(API + path, data=data, method=method)
        req.add_header("Authorization", "Bearer " + token)
        req.add_header("Accept", "application/vnd.github+json")
        req.add_header("User-Agent", "bridge-sync-tool")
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
            last = e
            time.sleep(3 + attempt * 3)
    raise last

def main():
    token = read_token()
    missing = [f for f in FILES if not os.path.exists(f)]
    assert not missing, "以下文件不存在：" + ", ".join(missing)
    code, ref = request(token, "GET", f"/repos/{REPO}/git/ref/heads/{BRANCH}")
    assert code == 200, f"取分支失败 {code} {ref}"
    parent = ref["object"]["sha"]
    code, commit = request(token, "GET", f"/repos/{REPO}/git/commits/{parent}")
    assert code == 200, f"取父提交失败 {code} {commit}"
    base_tree = commit["tree"]["sha"]
    print(f"父提交 {parent}", flush=True)
    entries = []
    for i, repo_path in enumerate(FILES, 1):
        raw = open(repo_path, "rb").read()
        content = raw if is_binary(repo_path) else to_lf(raw)
        b64 = base64.b64encode(content).decode("ascii")
        code, resp = request(token, "POST", f"/repos/{REPO}/git/blobs", {"content": b64, "encoding": "base64"})
        assert code in (200, 201), f"建 blob 失败 {repo_path}: {code} {resp}"
        entries.append({"path": repo_path, "mode": "100644", "type": "blob", "sha": resp["sha"]})
        if i % 20 == 0 or i == len(FILES):
            print(f"  blob {i}/{len(FILES)} 最新：{repo_path}", flush=True)
    code, resp = request(token, "POST", f"/repos/{REPO}/git/trees", {"base_tree": base_tree, "tree": entries})
    assert code in (200, 201), f"建 tree 失败 {code} {resp}"
    tree_sha = resp["sha"]
    print(f"新树 {tree_sha}", flush=True)
    code, resp = request(token, "POST", f"/repos/{REPO}/git/commits", {"message": MESSAGE, "tree": tree_sha, "parents": [parent]})
    assert code in (200, 201), f"建 commit 失败 {code} {resp}"
    new_sha = resp["sha"]
    print(f"新提交 {new_sha}", flush=True)
    code, resp = request(token, "PATCH", f"/repos/{REPO}/git/refs/heads/{BRANCH}", {"sha": new_sha, "force": True})
    assert code in (200, 201), f"更新分支失败 {code} {resp}"
    print(f"分支 {BRANCH} 已更新 -> {new_sha}", flush=True)

if __name__ == "__main__":
    main()
