# -*- coding: utf-8 -*-
"""更正喵喵机 v0.3.107 两次推送的提交说明

前两次推送（发布提交、锚点回填提交）的提交说明误用了旧模板的文字
（「路线规划当前位置改为高德逆地理具体地址展示……v0.3.095」），与提交内容不符。
本脚本把 main 最末尾的这两个提交按原文件内容重做一遍，换成正确的说明：
  ① 重做发布提交（文件内容不变，只更新发布脚本里多出来的一行旧说明）
  ② 把新的发布提交编号写回 CHANGELOG 和台账，重做锚点回填提交
  ③ 把 main 指向新的锚点回填提交
只有当 main 的最末尾两个提交正是那两个出错提交时才执行，否则停止。

用法：cd 项目根目录后  python tools/release/api_push_v030107_fixmsg.py
依赖：仅标准库；令牌从项目根 gh_token.txt 读取。
"""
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

BAD_TIP = "7854384ca1ae12fa0c0a0d2dd870b8a184a7cbff"       # 说明有误的锚点回填提交
BAD_MAIN = "bf71f75cb197f6ecf4b83a146df4c406b9947133"      # 说明有误的发布提交
OLD_MAIN_SHA = BAD_MAIN

MESSAGE_MAIN = "喵喵机打印功能入库：编辑器重新设计，所有文字可分别设置样式，标题与内容的样式按钮分开（v0.3.096→v0.3.107）"
MESSAGE_ANCHOR = "回填喵喵机编辑器 v0.3.107 仓库同步锚点：补上 main 同步提交编号（并更正前两次推送的提交说明）"


def request(token, method, path, body=None, timeout=180):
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


def to_lf(b):
    return b.replace(b"\r\n", b"\n").replace(b"\r", b"\n")


def put_blob(token, path):
    with open(path, "rb") as f:
        content = to_lf(f.read())
    code, resp = request(token, "POST", f"/repos/{REPO}/git/blobs", {"content": base64.b64encode(content).decode("ascii"), "encoding": "base64"})
    assert code in (200, 201), f"建 blob 失败 {path}: {code} {resp}"
    print(f"  blob {path} -> {resp['sha'][:8]}", flush=True)
    return {"path": path, "mode": "100644", "type": "blob", "sha": resp["sha"]}


def put_tree(token, base, entries):
    code, resp = request(token, "POST", f"/repos/{REPO}/git/trees", {"base_tree": base, "tree": entries})
    assert code in (200, 201), f"建 tree 失败 {code} {resp}"
    return resp["sha"]


def put_commit(token, message, tree, parents):
    code, resp = request(token, "POST", f"/repos/{REPO}/git/commits", {"message": message, "tree": tree, "parents": parents})
    assert code in (200, 201), f"建 commit 失败 {code} {resp}"
    print(f"  新提交 {resp['sha']}", flush=True)
    return resp["sha"]


def main():
    with open(TOKEN_FILE, "r", encoding="utf-8") as f:
        token = f.read().strip()

    code, ref = request(token, "GET", f"/repos/{REPO}/git/ref/heads/{BRANCH}")
    assert code == 200, f"取分支失败 {code} {ref}"
    tip = ref["object"]["sha"]
    assert tip == BAD_TIP, f"main 的最末尾提交不是出错的那一个（{tip[:12]}），已有人推送过新内容，停止"
    code, tip_commit = request(token, "GET", f"/repos/{REPO}/git/commits/{tip}")
    assert tip_commit["parents"][0]["sha"] == BAD_MAIN, "最末尾两个提交不是出错的那两个，停止"
    code, main_commit = request(token, "GET", f"/repos/{REPO}/git/commits/{BAD_MAIN}")
    base = main_commit["parents"][0]["sha"]

    # ① 重做发布提交：文件内容沿用原发布提交，只换上修正后的发布脚本
    tree_main = put_tree(token, main_commit["tree"]["sha"], [put_blob(token, "tools/release/api_push_v030107.py")])
    new_main = put_commit(token, MESSAGE_MAIN, tree_main, [base])

    # ② 把新的发布提交编号写回文档，再重做锚点回填提交
    for path in ("docs/CHANGELOG.md", "docs/dev/paperang-change-ledger.md"):
        with open(path, "rb") as f:
            text = f.read().decode("utf-8")
        assert OLD_MAIN_SHA in text, f"{path} 里没有找到旧的提交编号"
        with open(path, "wb") as f:
            f.write(text.replace(OLD_MAIN_SHA, new_main).encode("utf-8"))
    entries = [put_blob(token, p) for p in ("docs/CHANGELOG.md", "docs/dev/paperang-change-ledger.md",
                                             "tools/release/api_push_v030107_anchor.py", "tools/release/api_push_v030107_fixmsg.py")]
    tree_anchor = put_tree(token, tip_commit["tree"]["sha"], entries)
    new_tip = put_commit(token, MESSAGE_ANCHOR, tree_anchor, [new_main])

    # ③ main 指向新的锚点回填提交
    code, resp = request(token, "PATCH", f"/repos/{REPO}/git/refs/heads/{BRANCH}", {"sha": new_tip, "force": True})
    assert code in (200, 201), f"更新分支失败 {code} {resp}"
    print(f"分支 {BRANCH} 已指向 {new_tip}", flush=True)


if __name__ == "__main__":
    main()
