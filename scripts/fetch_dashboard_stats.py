#!/usr/bin/env python3
"""拉取 GitHub 仓库数据，生成 docs/dashboard/data.json，供 GitHub Pages 上的看板读取。

数据来源（全部 GitHub REST API）：
- GET /repos/{repo}                     stars / forks
- GET /repos/{repo}/releases           每个版本的 APK 大小、下载量
- GET /repos/{repo}/traffic/views      近 14 天访问量（GITHUB_TOKEN 无权限，需 PAT；失败时沿用 data.json 里上一次的值）
- GET /repos/{repo}/traffic/clones     近 14 天克隆量（同上）

环境变量：
- GH_TOKEN：GitHub Token（Actions 里优先 secrets.DASHBOARD_TOKEN，退回 secrets.GITHUB_TOKEN；本地用 gh auth token）
- DASHBOARD_REPO：仓库，默认 yangzhisheng594-ux/xiaou
"""
import datetime
import json
import os
import urllib.request
from pathlib import Path

REPO = os.environ.get("DASHBOARD_REPO", "yangzhisheng594-ux/xiaou")
API = "https://api.github.com"
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs" / "dashboard" / "data.json"


def get(path, token):
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "xiaou-dashboard",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(API + path, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def main():
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or ""

    repo = get(f"/repos/{REPO}", token)

    releases_raw = get(f"/repos/{REPO}/releases?per_page=100", token)
    releases = []
    for r in releases_raw:
        apk = [a for a in r.get("assets", []) if a["name"].endswith(".apk")]
        releases.append({
            "tag": r["tag_name"],
            "short": r["tag_name"].replace("v0.1.0-", ""),
            "name": r.get("name") or "",
            "pub": r.get("published_at") or "",
            "dl": sum(a.get("download_count", 0) for a in apk),
            "size": apk[0].get("size", 0) if apk else 0,
            "apk": apk[0]["name"] if apk else "",
        })
    releases.sort(key=lambda x: x["pub"], reverse=True)

    try:
        views = get(f"/repos/{REPO}/traffic/views", token)
    except Exception as exc:
        print("traffic/views failed:", exc)
        views = {}
    try:
        clones = get(f"/repos/{REPO}/traffic/clones", token)
    except Exception as exc:
        print("traffic/clones failed:", exc)
        clones = {}

    prev = {}
    if OUT.exists():
        try:
            prev = json.loads(OUT.read_text(encoding="utf-8"))
        except Exception:
            prev = {}

    now = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8)))
    data = {
        "repo": REPO,
        "generated": now.strftime("%Y-%m-%d %H:%M"),
        "stars": repo.get("stargazers_count", 0),
        "forks": repo.get("forks_count", 0),
        "releases": releases,
        "views": views.get("views", prev.get("views", [])),
        "clones": clones.get("clones", prev.get("clones", [])),
        "views_total": views.get("count", prev.get("views_total", 0)),
        "views_uniq": views.get("uniques", prev.get("views_uniq", 0)),
        "clones_total": clones.get("count", prev.get("clones_total", 0)),
        "clones_uniq": clones.get("uniques", prev.get("clones_uniq", 0)),
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
    print(
        f"wrote {OUT}: releases={len(releases)} downloads={sum(r['dl'] for r in releases)} "
        f"views={data['views_total']} clones={data['clones_total']}"
    )


if __name__ == "__main__":
    main()
