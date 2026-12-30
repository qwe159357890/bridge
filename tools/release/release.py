#!/usr/bin/env python3
"""
Bridge 一键发布脚本：自动建仓库 → push 代码 → 触发 GitHub Actions 打包 → 下载 APK 到本地 releases/。

用法：
    python tools/release/release.py [tag]

    tag  可选，不传则按「大版本.功能号两位.功能内流水三位」自动递增生成
         （如当前 0.04.001 → 下一个标签 v0.04.002）；传了则用指定 tag（如 v0.04.002）

依赖：
    - 项目根目录存在 github.env（从 github.env.example 复制并填写真实值）
    - 系统已设置代理（http_proxy/https_proxy），或可直连 GitHub

流程（你只需提供 token，其余全自动）：
    1. 读取 github.env 获取 GITHUB_USER / GITHUB_REPO / GITHUB_TOKEN
    2. 若仓库不存在，用 GitHub API 自动创建（无需手动建）
    3. 配置 git remote 并 push 代码到 main
    4. 打 tag 并 push（触发 GitHub Actions）
    5. 轮询等待 workflow 完成
    6. 从 GitHub Release / Artifact 下载 APK 到 releases/

★ 本地打包通道（不经 GitHub，2026-11-02 v0.2.36 实战总结，详见 docs/dev/release-pipeline.md）：
    GitHub Actions 只是发布渠道之一，**本机 Gradle 打出的 APK 与 CI 产物完全等效**
    （同一仓库内 debug keystore 签名、同一 versionName；check_update 升级链只认
    versionName，不区分产物来源）。完全离线打包装机流程：

        1) 改代码 → JAVA_HOME="D:/Tool/Java/jdk-17.0.20.1+1" ./gradlew :app:assembleDebug
           产物：app/build/outputs/apk/debug/app-debug.apk（debug 签名，可直接 adb install -r）
        2) 装机三通道任选（按可靠性排序）：
           a. USB / WiFi adb（局域网 192.168.31.x:5555，秒装）：adb install -r <apk>
           b. check_update 通道（手机仅移动数据也可）：APK 拷入 server/data/updates/
              （命名 bridge-v<版本号>.apk，如 bridge-v0.04.001.apk）
              + 改 server/data/updates/update.json（version+notes）
              ——central-server 实时读该目录，无需重启；手机 App 内点「检查更新」
           c. adb over VNT 虚拟网：仅应急，adb shell 握手在隧道上极不稳定
              （push 可能成功但 shell 恒失败 device offline），且大流量可能压崩
              App 进程连带 VNT 失效——**禁止 adb over VNT 传大文件**
        3) 本地打包 ≠ 正式发布：正式发布仍走本脚本（commit + tag + CI + Releases 挂档）

    常用命令：
        编译校验（不出包）：JAVA_HOME="D:/Tool/Java/jdk-17.0.20.1+1" ./gradlew :app:compileDebugKotlin
        打包：            JAVA_HOME="D:/Tool/Java/jdk-17.0.20.1+1" ./gradlew :app:assembleDebug
        装机：            tools/adb/platform-tools/adb.exe install -r app/build/outputs/apk/debug/app-debug.apk
        （PATH 上的 adb 是旧版，务必用项目自带 tools/adb/platform-tools/）

    git 不可用时的发布兜底（v0.2.35/0.2.36 实战）：git 直连被 reset、代理 502 时，
    用 GitHub Git Data API 重建提交（blob→tree→commit→PATCH main ref→POST tag），
    参考脚本 build/_api_push_v0235.py / _api_push_v0236.py。注意：**API 重建的
    commit hash 与本地不同（内容一致）**，本地 origin/main 引用会滞后——下次
    发布前必须先 GET /git/ref/heads/main 查远端真实 sha，不能信本地引用。
"""

import os
import shutil
import sys
import json
import re
import time
import subprocess
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
ENV_FILE = ROOT / "github.env"
RELEASE_DIR = ROOT / "releases"

GITHUB_API = "https://api.github.com"


VERSION_NAME_RE = re.compile(r"^(\d+)\.(\d{2})\.(\d{3})$")


def read_current_version():
    """从 app/build.gradle.kts 读取当前 versionName（如 "0.04.001"）。"""
    gradle_file = ROOT / "app" / "build.gradle.kts"
    try:
        text = gradle_file.read_text(encoding="utf-8")
        m = re.search(r'versionName\s*=\s*[^"]*"([^"]+)"', text)
        return m.group(1) if m else None
    except Exception:
        return None


def version_code_for(version_name):
    """按新规则计算 versionCode：大版本*100_000_000 + 功能号*1_000_000 + 流水号。"""
    m = VERSION_NAME_RE.match(version_name)
    if not m:
        raise ValueError(f"版本号格式必须为「大版本.功能号两位.功能内流水三位」，当前：{version_name}")
    major, feature, build = int(m.group(1)), int(m.group(2)), int(m.group(3))
    return major * 100_000_000 + feature * 1_000_000 + build


def bump_version(new_version):
    """把 versionName 与映射后的 versionCode 写回 app/build.gradle.kts，保持本地与 CI 一致。"""
    code = version_code_for(new_version)
    gradle_file = ROOT / "app" / "build.gradle.kts"
    text = gradle_file.read_text(encoding="utf-8")
    text = re.sub(r'(versionName\s*=\s*[^"]*")[^"]*(")', r'\g<1>' + new_version + r'\g<2>', text, count=1)
    text = re.sub(r'(versionCode\s*=\s*)\d+', r'\g<1>' + str(code), text, count=1)
    gradle_file.write_text(text, encoding="utf-8")


def next_version_name(cur):
    """按新规则生成下一个 versionName。

    - 同一功能内流水 +1：0.04.001 -> 0.04.002
    - 流水到 999 后进位到下一个功能号并从 001 开始：0.04.999 -> 0.05.001
    - 功能号到 99 后进位到大版本并回到 00.001：0.99.999 -> 1.00.001
    """
    m = VERSION_NAME_RE.match(cur or "")
    if not m:
        return None
    major, feature, build = int(m.group(1)), int(m.group(2)), int(m.group(3))
    build += 1
    if build > 999:
        build = 1
        feature += 1
        if feature > 99:
            feature = 0
            major += 1
    return f"{major}.{feature:02d}.{build:03d}"


def auto_next_tag():
    """读取当前 versionName，按新规则生成下一个 tag（返回 v 前缀字符串，不写文件）。"""
    cur = read_current_version()
    next_name = next_version_name(cur) if cur else None
    if not next_name:
        return None
    return "v" + next_name

# 内置 gh-proxy 加速代理列表（按优先级顺序，公开仓库时生效）。
# 私有仓库这些代理会 404，脚本会自动回退到 token 直连 API。
# 代理前缀 + 原始 GitHub URL 即完整加速地址。
BUILTIN_PROXIES = [
    "https://v4.gh-proxy.org",
    "https://v6.gh-proxy.org",
    "https://gh-proxy.org",
    "https://cdn.gh-proxy.org",
    "https://axisnow.gh-proxy.org",
]


def load_env() -> dict:
    """从 github.env 读取配置。"""
    if not ENV_FILE.exists():
        print(f"[错误] 未找到 {ENV_FILE}")
        print(f"       请先复制 github.env.example 为 github.env 并填写真实值。")
        sys.exit(1)
    env = {}
    for line in ENV_FILE.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        env[k.strip()] = v.strip().strip('"').strip("'")
    for key in ("GITHUB_USER", "GITHUB_REPO", "GITHUB_TOKEN"):
        if not env.get(key):
            print(f"[错误] github.env 缺少 {key}")
            sys.exit(1)
    return env


def ensure_repo(env):
    """确保 GitHub 仓库存在，不存在则用 API 自动创建。"""
    repo = f"{env['GITHUB_USER']}/{env['GITHUB_REPO']}"
    print(f"\n[0] 检查仓库 {repo} 是否存在 ...")
    status, data = api_request(env, f"/repos/{repo}", env["GITHUB_TOKEN"])
    if status == 200:
        print(f"  已存在，跳过创建。")
        return
    if status == 404:
        print(f"  不存在，自动创建（private={env.get('GITHUB_PRIVATE', 'true')}）...")
        body = json.dumps({
            "name": env["GITHUB_REPO"],
            "private": env.get("GITHUB_PRIVATE", "true").lower() == "true",
            "auto_init": False,
        }).encode()
        url = f"{GITHUB_API}/user/repos"
        req = urllib.request.Request(url, data=body, method="POST")
        req.add_header("Accept", "application/vnd.github+json")
        req.add_header("Authorization", f"Bearer {env['GITHUB_TOKEN']}")
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                print(f"  [成功] 仓库 {repo} 已创建")
        except urllib.error.HTTPError as e:
            print(f"  [失败] 创建仓库失败: {e.code} {e.read().decode()}")
            sys.exit(1)
        return
    print(f"  [失败] 查询仓库失败: {data.get('message')}")
    sys.exit(1)


def run(cmd: list, cwd=ROOT, check=True):
    print(f"  $ {' '.join(cmd)}")
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)
    if r.returncode != 0 and check:
        print(r.stderr)
        sys.exit(r.returncode)
    return r


def api_request(env, path, token=None):
    """调用 GitHub API，返回 (status, json)。"""
    url = f"{GITHUB_API}{path}"
    req = urllib.request.Request(url)
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode())


def wait_workflow(env, tag):
    """轮询等待 tag 触发的 workflow 完成。"""
    repo = f"{env['GITHUB_USER']}/{env['GITHUB_REPO']}"
    print(f"\n[3] 等待 GitHub Actions 打包完成（tag: {tag}）...")
    # 等几秒让 workflow 先被创建
    time.sleep(8)
    for _ in range(120):  # 最多等 20 分钟
        status, data = api_request(env, f"/repos/{repo}/actions/runs", env["GITHUB_TOKEN"])
        if status != 200:
            print(f"  [错误] 查询 workflow 失败: {data.get('message')}")
            return None
        # 只匹配「本次 tag 触发」的 run，按 head_branch 精确匹配；
        # 同名 tag 用 -f 强推会复用名字，故再按 created_at 取最新一条，避免命中历史旧 run。
        matched = [
            r for r in data.get("workflow_runs", [])
            if r.get("head_branch") == tag
        ]
        if matched:
            run = max(matched, key=lambda r: r.get("created_at", ""))
            status2 = run["status"]
            conclusion = run.get("conclusion")
            print(f"  workflow: {run['name']} status={status2} conclusion={conclusion}")
            if status2 == "completed":
                if conclusion == "success":
                    print("  [完成] 打包成功")
                    return run["id"]
                else:
                    print(f"  [失败] 打包结论为 {conclusion}")
                    return None
            # 尚未完成：继续等，不再匹配其它旧 run
            print(f"  [等待] 本次 tag {tag} 的 workflow 仍在运行中，继续等待...")
        time.sleep(15)
    print("  [超时] 等待打包超时")
    return None


def download_apk(env, tag, run_id):
    """下载 APK 到 releases/。优先 Release 资产，其次 Artifact。

    返回实际下载成功的 APK 文件路径（Path），失败返回 None。
    """
    repo = f"{env['GITHUB_USER']}/{env['GITHUB_REPO']}"
    RELEASE_DIR.mkdir(exist_ok=True)

    # 方式1：GitHub Release 资产
    status, release = api_request(env, f"/repos/{repo}/releases/tags/{tag}", env["GITHUB_TOKEN"])
    if status == 200:
        assets = release.get("assets", [])
        for a in assets:
            if a["name"].endswith(".apk"):
                print(f"\n[4] 从 Release 下载 {a['name']} ...")
                # 公开仓库：走 gh-proxy 代理加速；私有仓库：回退 token 直连 API
                raw_url = a["browser_download_url"]
                dest = RELEASE_DIR / a["name"]
                if _download_via_proxies(raw_url, dest, env):
                    return dest
                # 代理全部失败：不要回退 API 直连（大文件会 SIGTERM），明确报错让用户换代理/重试
                print(f"  [错误] 所有 gh-proxy 代理下载失败，请勿改用 API 直连（会超时）。")
                print(f"         可手动执行：curl -L -o {dest} \"https://v4.gh-proxy.org/{raw_url}\"")
                return None

    # 方式2：workflow artifact（按 run_id 精确过滤，避免下到旧 run 的产物）
    print("\n[4] Release 无 APK，改从 Artifact 下载 ...")
    status, artifacts = api_request(env, f"/repos/{repo}/actions/artifacts", env["GITHUB_TOKEN"])
    if status == 200:
        for art in artifacts.get("artifacts", []):
            # 只取本次 workflow run 的产物，且文件名是 .apk
            if art["name"].endswith(".apk") and art.get("workflow_run", {}).get("id") == run_id:
                # 下载 artifact 是 zip，需用 API
                url = f"/repos/{repo}/actions/artifacts/{art['id']}/zip"
                dest = RELEASE_DIR / f"{art['name']}.zip"
                print(f"  下载 artifact {art['name']} (zip)")
                if _download_artifact(env, url, dest):
                    return dest
                return None
    print("  [警告] 未找到可下载的 APK")
    return None


def _download_via_proxies(raw_url, dest, env):
    """按内置代理优先级逐个尝试下载公开资源；全部失败返回 False。"""
    for proxy in BUILTIN_PROXIES:
        proxy_url = f"{proxy}/{raw_url}"
        print(f"  尝试代理 {proxy} ...")
        if _download_simple(proxy_url, dest):
            return True
    print("  [提示] 所有代理失败，回退直连")
    return False


def _download_simple(url, dest):
    """简单下载（不带 token，用于代理/公开资源）。成功返回 True。"""
    try:
        req = urllib.request.Request(url)
        req.add_header("User-Agent", "Bridge-Release")
        with urllib.request.urlopen(req, timeout=60) as resp, open(dest, "wb") as f:
            data = resp.read()
            if len(data) > 1024:  # 大于 1KB 才算有效（排除 404 的 9 字节"Not Found"）
                f.write(data)
                print(f"  [成功] 通过代理下载完成，保存到 {dest}（{len(data)} 字节）")
                return True
        print(f"  [失败] 代理返回无效内容（{len(data)} 字节）")
        return False
    except Exception as e:
        print(f"  [失败] 代理 {url} 错误: {e}")
        return False


def _download(url, dest, env, is_api=False):
    """下载文件。is_api=True 时 url 是 api.github.com 的 asset URL，需加 Accept 头才能拿到二进制。"""
    req = urllib.request.Request(url)
    req.add_header("Authorization", f"Bearer {env['GITHUB_TOKEN']}")
    if is_api:
        req.add_header("Accept", "application/octet-stream")
    try:
        with urllib.request.urlopen(req, timeout=300) as resp, open(dest, "wb") as f:
            f.write(resp.read())
        print(f"  [成功] 已保存到 {dest}")
    except Exception as e:
        print(f"  [失败] 下载失败: {e}")


def _download_artifact(env, path, dest):
    url = f"{GITHUB_API}{path}"
    req = urllib.request.Request(url)
    req.add_header("Authorization", f"Bearer {env['GITHUB_TOKEN']}")
    try:
        with urllib.request.urlopen(req, timeout=300) as resp, open(dest, "wb") as f:
            f.write(resp.read())
        print(f"  [成功] 已保存到 {dest}（解压后是 APK）")
        return True
    except Exception as e:
        print(f"  [失败] 下载失败: {e}")
        return False


def main():
    env = load_env()
    tag = sys.argv[1] if len(sys.argv) > 1 else None

    repo = f"{env['GITHUB_USER']}/{env['GITHUB_REPO']}"
    remote_url = f"https://github.com/{repo}.git"

    # 0. 确保仓库存在（不存在则自动创建）
    ensure_repo(env)

    # 1. 配置 remote（若未配置）
    print(f"[1] 配置 git remote ...")
    r = run(["git", "remote", "get-url", "origin"], check=False)
    if r.returncode != 0:
        run(["git", "remote", "add", "origin", remote_url])
    else:
        if r.stdout.strip() != remote_url:
            run(["git", "remote", "set-url", "origin", remote_url])
    print(f"  remote -> {remote_url}")

    # 3. 打 tag 触发打包（先确定 tag 并写回版本号，再提交，保证版本号与 tag 一致）
    if not tag:
        tag = auto_next_tag()
    if not tag:
        print("[错误] 无法确定版本号，请在命令行指定 tag，如 v0.04.002")
        sys.exit(1)
    # 无论自动还是显式 tag，都按新规则同步写回 versionName 与 versionCode
    try:
        bump_version(tag.lstrip("v"))
    except ValueError as e:
        print(f"[错误] {e}")
        sys.exit(1)

    # 2. 提交并 push（包含上面写回的版本号改动）
    print(f"\n[2] 提交改动并 push ...")
    r = run(["git", "status", "--porcelain"], check=False)
    if r.stdout.strip():
        run(["git", "add", "-A"])
        run(["git", "commit", "-m", f"chore: release {tag}"])
    # 用 token 鉴权 push（避免交互式输入密码）
    auth_url = remote_url.replace("https://", f"https://{env['GITHUB_TOKEN']}@")
    run(["git", "push", auth_url, "main"])

    print(f"\n[3] 打 tag {tag} 并 push（触发打包）...")
    r = run(["git", "tag", "-f", tag], check=False)
    run(["git", "push", auth_url, tag, "-f"])

    # 4. 等待并下载
    run_id = wait_workflow(env, tag)
    if run_id:
        apk_path = download_apk(env, tag, run_id)
        copy_to_updates_dir(tag, apk_path)

    print("\n全部完成。APK 已下载到 releases/ 目录。")


def copy_to_updates_dir(tag, apk_path):
    """把刚下载的 APK 拷贝到服务端更新目录（check_update 服务器目录版）。

    目录 server/data/updates/ 里保留最新一个（同名覆盖），旧版本 APK 不自动
    删除（服务端按版本号取最高，多存几个也无妨）。

    参数 apk_path 为本次实际下载成功的 APK 路径；若为 None 则说明下载失败，
    直接跳过拷贝（避免把目录里残留的旧版本 APK 误拷成新版本名）。
    """
    if apk_path is None or not Path(apk_path).exists():
        print("[提示] 本次未成功下载 APK，跳过更新目录拷贝（避免误用旧文件）")
        return
    version = tag.lstrip("v")
    src = Path(apk_path)
    updates_dir = ROOT / "server/data/updates"
    updates_dir.mkdir(parents=True, exist_ok=True)
    dst = updates_dir / f"bridge-{tag}.apk"
    shutil.copy2(src, dst)
    print(f"[5] 已拷贝更新包：{src} -> {dst}（check_update 将提示新版本 {version}）")


if __name__ == "__main__":
    main()
