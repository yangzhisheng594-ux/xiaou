#!/usr/bin/env python3
"""拉取小U 自建统计（api.aijiayouzhan.com 运营埋点），生成 docs/dashboard/data.json 供 GitHub Pages 看板读取。

数据来源：GET {OPS_API_BASE}/api/ops/stats?days=30（Header X-Admin-Key）
只统计已同意匿名统计的小U 设备上报的 first_open / launch / feature 事件，不含学号姓名等个人信息。

环境变量：
- OPS_ADMIN_KEY：后台密钥（GitHub Actions 用 secrets.OPS_ADMIN_KEY）
- OPS_API_BASE：后端地址，默认 https://api.aijiayouzhan.com
- OPS_DAYS：统计窗口天数，默认 30
"""
import datetime
import json
import os
import sys
import urllib.request
from pathlib import Path

BASE = os.environ.get("OPS_API_BASE", "https://api.aijiayouzhan.com").rstrip("/")
DAYS = int(os.environ.get("OPS_DAYS", "30"))
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs" / "dashboard" / "data.json"


def main():
    key = os.environ.get("OPS_ADMIN_KEY", "").strip()
    if not key:
        print("OPS_ADMIN_KEY is empty", file=sys.stderr)
        sys.exit(1)

    req = urllib.request.Request(
        f"{BASE}/api/ops/stats?days={DAYS}",
        headers={"X-Admin-Key": key, "User-Agent": "xiaou-dashboard"},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        raw = json.load(resp)
    if not raw.get("ok"):
        print(f"ops stats not ok: {raw}", file=sys.stderr)
        sys.exit(1)

    now = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8)))
    data = {
        "generated": now.strftime("%Y-%m-%d %H:%M"),
        "range": raw.get("range", {"days": DAYS}),
        "totalDevices": raw.get("totalDevices", 0),
        "crashes": raw.get("crashes", 0),
        "daily": raw.get("daily", []),
        "retention": raw.get("retention", []),
        "versions": raw.get("versions", []),
        "features": raw.get("features", []),
        "snapshots": raw.get("snapshots", []),
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
    print(
        f"wrote {OUT}: devices={data['totalDevices']} daily={len(data['daily'])} "
        f"versions={len(data['versions'])} features={len(data['features'])}"
    )


if __name__ == "__main__":
    main()
