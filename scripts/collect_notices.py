#!/usr/bin/env python3
"""小U 公告采集：抓华中农业大学本科生院「通知公告」列表页，合并写入仓库根 announcements.json（App 云端公告源）。

- 仅用标准库；只采信 hzau.edu.cn 域名下 /info/ 详情链接，不编造条目。
- 合并策略：保留已有条目（含手写公告 pinned），新条目按 id 去重追加，按日期倒序保留最近 MAX_ITEMS 条（pinned 永远保留）。
- 抓取或解析失败：打印原因、不改文件、退出码 0（不把定时任务刷红，App 端继续用旧文件兜底）。
- 用法：python3 scripts/collect_notices.py [--dry-run]
"""
from __future__ import annotations

import html
import json
import re
import sys
import urllib.request
from datetime import date
from pathlib import Path

LIST_URL = "https://bksy.hzau.edu.cn/jgsz/tzgg.htm"
OUT_FILE = Path(__file__).resolve().parent.parent / "announcements.json"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
MAX_ITEMS = 60

ITEM_RE = re.compile(r'<li[^>]*>\s*<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>\s*</li>', re.S)
DATE_RE = re.compile(r'<div class="date[^"]*">\s*<span[^>]*>(\d{1,2})</span>\s*<em>(\d{4})/(\d{1,2})</em>')
TITLE_RE = re.compile(r"<h4[^>]*>(.*?)</h4>", re.S)
DESC_RE = re.compile(r'<div class="desc[^"]*">(.*?)</div>', re.S)
TAG_RE = re.compile(r"<[^>]+>")


def clean(text: str) -> str:
    text = TAG_RE.sub(" ", text or "")
    text = html.unescape(text)
    return re.sub(r"\s+", " ", text).strip()


def fetch(url: str, timeout: int = 20) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "text/html,*/*"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read()
    for enc in ("utf-8", "gb18030"):
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", errors="ignore")


def parse_list(page: str, list_url: str) -> list[dict]:
    items: list[dict] = []
    seen: set[str] = set()
    for href, body in ITEM_RE.findall(page):
        if "/info/" not in href:
            continue
        url = urllib.request.urljoin(list_url, href).split("#")[0]
        if "hzau.edu.cn" not in url or url in seen:
            continue
        dm = DATE_RE.search(body)
        tm = TITLE_RE.search(body)
        if not dm or not tm:
            continue
        title = clean(tm.group(1))
        if len(title) < 4 or len(title) > 200:
            continue
        try:
            d = date(int(dm.group(2)), int(dm.group(3)), int(dm.group(1))).isoformat()
        except ValueError:
            continue
        desc = clean(DESC_RE.search(body).group(1)) if DESC_RE.search(body) else ""
        desc = desc.rstrip(".… ")
        content = f"来源：华中农业大学本科生院通知公告 · {d}"
        if desc:
            content += f"\n{desc}"
        items.append({
            "id": f"bksy:{url}",
            "title": title,
            "content": content[:600],
            "date": d,
            "linkUrl": url,
            "pinned": False,
        })
        seen.add(url)
    return items


def merge(existing: list[dict], incoming: list[dict]) -> tuple[list[dict], int]:
    kept = [a for a in existing if a.get("pinned") or a.get("id", "").startswith("xiaou-")]
    by_id = {a.get("id"): a for a in existing}
    added = 0
    for a in incoming:
        if a["id"] not in by_id:
            added += 1
        by_id[a["id"]] = {**by_id.get(a["id"], {}), **a}
    rest = [a for a in by_id.values() if a not in kept]
    rest.sort(key=lambda a: a.get("date", ""), reverse=True)
    return kept + rest[:MAX_ITEMS], added


def main() -> int:
    dry_run = "--dry-run" in sys.argv
    try:
        page = fetch(LIST_URL)
        incoming = parse_list(page, LIST_URL)
    except Exception as e:  # noqa: BLE001
        print(f"[collect_notices] 抓取失败：{type(e).__name__}: {e}")
        return 0
    if not incoming:
        print("[collect_notices] 页面未解析出通知（结构可能变化），保留原文件")
        return 0
    existing_doc = json.loads(OUT_FILE.read_text(encoding="utf-8")) if OUT_FILE.exists() else {"announcements": []}
    merged, added = merge(list(existing_doc.get("announcements", [])), incoming)
    out = dict(existing_doc)
    out["announcements"] = merged
    print(f"[collect_notices] 抓到 {len(incoming)} 条，新增 {added} 条，写入共 {len(merged)} 条（最新：{merged[0].get('date', '')} {merged[0].get('title', '')[:30]}）")
    if not dry_run:
        OUT_FILE.write_text(json.dumps(out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
