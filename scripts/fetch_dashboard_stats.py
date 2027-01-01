#!/usr/bin/env python3
"""生成小U 数据看板 docs/dashboard/data.json（GitHub Pages 静态看板的数据源）。

数据来源：
1. 小U 自建统计：GET {OPS_API_BASE}/api/ops/stats?days=30（Header X-Admin-Key）
   → 累计设备、日活、新增、次日留存、版本分布、功能使用、崩溃
2. GitHub 公开 API：仓库信息 + Releases（APK 各版本下载量）
3. GitHub 流量 API：近 14 天仓库访问 / 克隆（需要带 push 权限的 PAT；失败时沿用上次 data.json 里保存的值）

环境变量：
- OPS_ADMIN_KEY：自建统计后台密钥（Actions 用 secrets.OPS_ADMIN_KEY）
- GH_TOKEN：GitHub Token（Actions 用 secrets.DASHBOARD_TOKEN；为空时 Releases 走匿名接口，traffic 沿用旧值）
- OPS_API_BASE：默认 https://api.aijiayouzhan.com
- DASHBOARD_REPO：默认 yangzhisheng594-ux/xiaou
"""
import datetime
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

BASE = os.environ.get("OPS_API_BASE", "https://api.aijiayouzhan.com").rstrip("/")
REPO = os.environ.get("DASHBOARD_REPO", "yangzhisheng594-ux/xiaou")
DAYS = 30
GH_API = "https://api.github.com"
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs" / "dashboard" / "data.json"


def get_json(url, headers=None):
    req = urllib.request.Request(url, headers={"User-Agent": "xiaou-dashboard", **(headers or {})})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def fetch_ops(key):
    raw = get_json(f"{BASE}/api/ops/stats?days={DAYS}", {"X-Admin-Key": key})
    if not raw.get("ok"):
        raise RuntimeError(f"ops stats not ok: {raw}")
    return raw


def fetch_github(token):
    headers = {"Accept": "application/vnd.github+json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    repo = get_json(f"{GH_API}/repos/{REPO}", headers)
    rels_raw = get_json(f"{GH_API}/repos/{REPO}/releases?per_page=100", headers)
    releases = []
    for r in rels_raw:
        apks = [a for a in r.get("assets", []) if str(a.get("name", "")).lower().endswith(".apk")]
        releases.append({
            "tag": r.get("tag_name", ""),
            "name": r.get("name") or "",
            "pub": r.get("published_at") or "",
            "dl": sum(int(a.get("download_count", 0)) for a in apks),
            "size": max([int(a.get("size", 0)) for a in apks], default=0),
        })
    releases.sort(key=lambda x: x["pub"], reverse=True)

    traffic = {"views": None, "clones": None}
    try:
        v = get_json(f"{GH_API}/repos/{REPO}/traffic/views", headers)
        traffic["views"] = {"count": v.get("count", 0), "uniques": v.get("uniques", 0), "daily": v.get("views", [])}
    except Exception as exc:
        print("traffic/views skipped:", exc)
    try:
        c = get_json(f"{GH_API}/repos/{REPO}/traffic/clones", headers)
        traffic["clones"] = {"count": c.get("count", 0), "uniques": c.get("uniques", 0), "daily": c.get("clones", [])}
    except Exception as exc:
        print("traffic/clones skipped:", exc)

    return {
        "repo": REPO,
        "stars": repo.get("stargazers_count", 0),
        "forks": repo.get("forks_count", 0),
        "apkDownloads": sum(r["dl"] for r in releases),
        "releases": releases,
    }, traffic


def main():
    key = os.environ.get("OPS_ADMIN_KEY", "").strip()
    if not key:
        print("OPS_ADMIN_KEY is empty", file=sys.stderr)
        sys.exit(1)
    token = (os.environ.get("GH_TOKEN") or "").strip()

    prev = {}
    if OUT.exists():
        try:
            prev = json.loads(OUT.read_text(encoding="utf-8"))
        except Exception:
            prev = {}

    ops = fetch_ops(key)
    github, traffic = fetch_github(token)

    # traffic 读不到时沿用上次成功抓到的数据
    prev_traffic = prev.get("traffic") or {}
    if traffic["views"] is None and prev_traffic.get("views"):
        traffic["views"] = prev_traffic["views"]
    if traffic["clones"] is None and prev_traffic.get("clones"):
        traffic["clones"] = prev_traffic["clones"]

    now = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8)))
    data = {
        "generated": now.strftime("%Y-%m-%d %H:%M"),
        "range": ops.get("range", {"days": DAYS}),
        "usage": {
            "totalDevices": ops.get("totalDevices", 0),
            "crashes": ops.get("crashes", 0),
            "daily": ops.get("daily", []),
            "retention": ops.get("retention", []),
            "versions": ops.get("versions", []),
            "features": ops.get("features", []),
            "dailyCrashes": ops.get("dailyCrashes", []),
        },
        "github": github,
        "traffic": traffic,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
    print(
        f"wrote {OUT}: devices={data['usage']['totalDevices']} "
        f"daily={len(data['usage']['daily'])} apkDownloads={github['apkDownloads']} "
        f"releases={len(github['releases'])} "
        f"views={'ok' if traffic['views'] else 'none'} clones={'ok' if traffic['clones'] else 'none'}"
    )


if __name__ == "__main__":
    main()
