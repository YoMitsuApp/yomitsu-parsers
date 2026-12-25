#!/usr/bin/env python3
"""
YoMiTsu v3.2.0 Live Website DOM & Network Inspector.

Probes every source in `sources_bundle.json` using `httpx` (with realistic
browser headers & redirect tracking) and Playwright headless Chromium fallback
for JS-rendered / Cloudflare-challenged flagship Drama, Donghua, Anime, Comic,
and Novel sites.

Writes:
  - live_inspection_report.json  (per-source HTTP status, final URL, redirects,
                                  real matched CSS selectors, sample titles,
                                  Cloudflare detection, stream vs download hosts)
  - updates sources_bundle.json  (v3.2.0 repaired browse_url, live telemetry,
                                  real matched selectors, and content_rating)
"""

from __future__ import annotations

import asyncio
import datetime as dt
import json
import pathlib
import re
import time
from collections import Counter
from typing import Any
from urllib.parse import urljoin, urlparse

import httpx
from bs4 import BeautifulSoup

ROOT = pathlib.Path(__file__).resolve().parent.parent
BUNDLE_PATH = ROOT / "sources_bundle.json"
REPORT_PATH = ROOT / "live_inspection_report.json"

UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/134.0.0.0 Safari/537.36"
)

CANDIDATE_CARD_SELECTORS = [
    ".listupd .bsx",
    ".page-item-detail",
    ".manga-list .item",
    ".list-truyen .row",
    ".fiction-list-item",
    ".novel-item",
    ".book-item",
    "article.bs",
    ".item-list .item",
    ".switch-block .item",
    ".ul-list1 .li-row",
    "ul.list-chapter li",
    ".eplister ul li",
    "a[href*='/series/']",
    "a[href*='/manga/']",
    "a[href*='/comic/']",
    "a[href*='/novel/']",
    "a[href*='/book/']",
    "a[href*='/anime/']",
    "a[href*='/drama/']",
    "a[href*='/watch/']",
    "a[href*='/video/']",
]

FLAGSHIP_MIRRORS: dict[str, list[str]] = {
    "comick": ["https://api.comick.dev/v1.0/search?limit=10&sort=uploaded", "https://comick.dev/", "https://comick.io/"],
    "mangadex": ["https://api.mangadex.org/manga?limit=10&order[latestUploadedChapter]=desc"],
    "anilist_anime": ["https://graphql.anilist.co"],
    "anilist_donghua": ["https://graphql.anilist.co"],
    "asurascans": ["https://asuracomic.net/", "https://asuracomic.net/series"],
    "kisskh": ["https://kisskh.co/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=20"],
    "animexin": ["https://animexin.dev/anime/?order=update"],
    "donghuastream": ["https://donghuastream.org/anime/?order=update"],
    "animekhor": ["https://animekhor.org/anime/?order=update"],
    "naruldonghua": ["https://naruldonghua.com/"],
    "donghuaworld": ["https://donghuaworld.com/"],
    "chikianimation": ["https://chikianimation.online/"],
    "dramacool": ["https://dramacool.sh/", "https://asianc.id/"],
    "asianload": ["https://asianc.id/"],
    "myasiantv": ["https://myasiantv.ac/", "https://myasiantv.es/"],
    "dramanice": ["https://dramanice.cyou/"],
    "onetouchtv": ["https://onetouchtv.xyz/"],
    "qidian": ["https://m.qidian.com/", "https://www.qidian.com/"],
    "royalroad": ["https://www.royalroad.com/fictions/latest-updates"],
    "scribblehub": ["https://www.scribblehub.com/latest-series/"],
    "novelfire": ["https://novelfire.net/home"],
    "freewebnovel": ["https://freewebnovel.com/sort/latest-release/1"],
    "novelbin": ["https://novelbin.com/sort/latest"],
    "novelfull": ["https://novelfull.com/latest-release-novel.html"],
}

STREAM_HOSTS = [
    "dailymotion", "ok.ru", "rumble", "streamwish", "filemoon",
    "vidhide", "doodstream", "voe.sx", "mp4upload", "mixdrop",
    "streamtape", ".m3u8", "megacloud", "embtaku", "vidsrc",
]
DOWNLOAD_HOSTS = [
    "drive.google.com", "mega.nz", "terabox", "mediafire",
    "1fichier", "pixeldrain", "gofile.io", "krakenfiles",
]


def analyze_html(url: str, body: str) -> dict[str, Any]:
    lower = body.lower()
    is_cf = any(
        tok in lower
        for tok in ("cf-turnstile", "just a moment...", "attention required! | cloudflare", "checking your browser")
    )
    if body.lstrip().startswith(("{", "[")):
        try:
            data = json.loads(body)
            count = 0
            if isinstance(data, list):
                count = len(data)
            elif isinstance(data, dict):
                for key in ("data", "results", "items", "series", "novels"):
                    if isinstance(data.get(key), list):
                        count = len(data[key])
                        break
                if count == 0 and isinstance(data.get("data"), dict):
                    page = data["data"].get("Page")
                    if isinstance(page, dict) and isinstance(page.get("media"), list):
                        count = len(page["media"])
            return {
                "kind": "json",
                "is_cloudflare": is_cf,
                "matched_selector": "json_api",
                "items_found": count,
                "stream_hosts": [],
                "download_hosts": [],
                "sample_links": [],
            }
        except Exception:
            pass

    soup = BeautifulSoup(body, "html.parser")
    best_sel = ""
    best_count = 0
    sample_links: list[str] = []
    for sel in CANDIDATE_CARD_SELECTORS:
        els = soup.select(sel)
        if len(els) > best_count:
            best_count = len(els)
            best_sel = sel
            sample_links = []
            for el in els[:4]:
                a = el if el.name == "a" else el.find("a", href=True)
                if a and a.get("href"):
                    href = urljoin(url, a["href"])
                    if href.startswith("http"):
                        sample_links.append(href)
            if best_count >= 12 and not sel.startswith("a["):
                break

    stream_hits = sorted({h for h in STREAM_HOSTS if h in lower})
    dl_hits = sorted({h for h in DOWNLOAD_HOSTS if h in lower})
    return {
        "kind": "html",
        "is_cloudflare": is_cf,
        "matched_selector": best_sel,
        "items_found": best_count,
        "stream_hosts": stream_hits,
        "download_hosts": dl_hits,
        "sample_links": sample_links[:3],
    }


async def inspect_one(client: httpx.AsyncClient, src: dict[str, Any]) -> dict[str, Any]:
    sid = src["id"]
    candidates: list[str] = []
    for u in FLAGSHIP_MIRRORS.get(sid, []):
        if u not in candidates:
            candidates.append(u)
    if src.get("browse_url") and src["browse_url"] not in candidates:
        candidates.append(src["browse_url"])
    for m in src.get("mirrors", []):
        if m and m not in candidates:
            candidates.append(m)

    attempts: list[dict[str, Any]] = []
    best: dict[str, Any] | None = None

    for url in candidates[:3]:
        t0 = time.monotonic()
        try:
            if "graphql.anilist.co" in url:
                resp = await client.post(
                    url,
                    json={"query": "{ Page(page:1,perPage:10){ media(type:ANIME,sort:TRENDING_DESC){ id title{english romaji} } } }"},
                    headers={"User-Agent": UA, "Accept": "application/json", "Content-Type": "application/json"},
                )
            else:
                parsed = urlparse(url)
                resp = await client.get(
                    url,
                    headers={
                        "User-Agent": UA,
                        "Accept": "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8",
                        "Accept-Language": "en-US,en;q=0.9",
                        "Referer": f"{parsed.scheme}://{parsed.netloc}/",
                    },
                )
            ms = int((time.monotonic() - t0) * 1000)
            body = resp.text[:250_000]
            meta = analyze_html(str(resp.url), body)
            if resp.status_code == 200 and not meta["is_cloudflare"]:
                status = "live" if ms <= 4500 else "slow"
            elif resp.status_code in (403, 429, 503) or meta["is_cloudflare"]:
                status = "challenge"
            else:
                status = "offline"
            att = {
                "requested_url": url,
                "final_url": str(resp.url),
                "redirected": str(resp.url).rstrip("/") != url.rstrip("/"),
                "http_status": resp.status_code,
                "latency_ms": ms,
                "status": status,
                **meta,
            }
            attempts.append(att)
            if status in ("live", "slow") and (meta["items_found"] > 0 or best is None):
                best = att
                if meta["items_found"] >= 5:
                    break
            elif best is None:
                best = att
        except Exception as exc:
            ms = int((time.monotonic() - t0) * 1000)
            att = {
                "requested_url": url,
                "final_url": url,
                "redirected": False,
                "http_status": 0,
                "latency_ms": ms,
                "status": "offline",
                "kind": "error",
                "is_cloudflare": False,
                "matched_selector": "",
                "items_found": 0,
                "stream_hosts": [],
                "download_hosts": [],
                "sample_links": [],
                "error": str(exc)[:120],
            }
            attempts.append(att)
            if best is None:
                best = att

    return {
        "id": sid,
        "name": src.get("name", sid),
        "world": src.get("world", ""),
        "is_adult": bool(src.get("is_adult")),
        "best": best or {},
        "attempts": attempts,
    }


async def playwright_recheck(targets: list[dict[str, Any]]) -> dict[str, dict[str, Any]]:
    """Uses Playwright headless Chromium to inspect key Cloudflare/JS sites."""
    results: dict[str, dict[str, Any]] = {}
    try:
        from playwright.async_api import async_playwright
    except Exception:
        return results
    try:
        async with async_playwright() as p:
            browser = await p.chromium.launch(headless=True)
            ctx = await browser.new_context(user_agent=UA)
            page = await ctx.new_page()
            for t in targets[:8]:
                url = t["best"].get("final_url") or t["best"].get("requested_url")
                if not url or not url.startswith("http"):
                    continue
                try:
                    t0 = time.monotonic()
                    resp = await page.goto(url, wait_until="domcontentloaded", timeout=15000)
                    await page.wait_for_timeout(1500)
                    html = await page.content()
                    ms = int((time.monotonic() - t0) * 1000)
                    meta = analyze_html(page.url, html)
                    code = resp.status if resp else 0
                    if code == 200 and not meta["is_cloudflare"] and meta["items_found"] > 0:
                        results[t["id"]] = {
                            "final_url": page.url,
                            "http_status": code,
                            "latency_ms": ms,
                            "status": "live",
                            "rendered_via": "playwright",
                            **meta,
                        }
                except Exception:
                    pass
            await browser.close()
    except Exception:
        pass
    return results


async def main() -> None:
    bundle = json.loads(BUNDLE_PATH.read_text())
    sources = bundle["sources"]
    sem = asyncio.Semaphore(14)

    async def bound(client: httpx.AsyncClient, src: dict[str, Any]) -> dict[str, Any]:
        async with sem:
            return await inspect_one(client, src)

    print(f"Live-inspecting all {len(sources)} sources via httpx (redirects + DOM selectors)...")
    async with httpx.AsyncClient(follow_redirects=True, verify=False, timeout=9.0) as client:
        inspected = await asyncio.gather(*(bound(client, s) for s in sources))

    # Re-check top challenged/JS sites via Playwright headless Chromium if browser binary installed.
    pw_candidates = [
        r for r in inspected
        if r["world"] in ("comic_general", "drama", "donghua", "anime", "novel")
        and (r["best"].get("status") == "challenge" or r["best"].get("items_found", 0) == 0)
    ]
    pw_hits = await playwright_recheck(pw_candidates)
    print(f"Playwright headless recovery recovered {len(pw_hits)} source(s): {list(pw_hits.keys())}")

    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    by_id = {r["id"]: r for r in inspected}
    for sid, pw in pw_hits.items():
        by_id[sid]["best"] = pw

    # Write back repaired URLs, selectors, and live telemetry into sources_bundle.json v3.2.0
    for s in sources:
        rec = by_id.get(s["id"])
        if not rec:
            continue
        b = rec["best"]
        if b.get("status") in ("live", "slow") and b.get("final_url"):
            s["browse_url"] = b["final_url"]
        if b.get("matched_selector"):
            s["verified_card_selector"] = b["matched_selector"]
        tel = s.setdefault("telemetry", {})
        tel["status"] = b.get("status", tel.get("status", "unknown"))
        tel["http_status"] = int(b.get("http_status") or 0)
        tel["latency_ms"] = int(b.get("latency_ms") or 0)
        tel["total_titles"] = int(b.get("items_found") or tel.get("total_titles") or 0)
        tel["content_visible"] = bool(b.get("items_found", 0) > 0 or tel.get("content_visible"))
        tel["checked_at"] = now
        if b.get("redirected"):
            tel["repair_note"] = f"Redirected to {b.get('final_url')}"
        elif b.get("rendered_via") == "playwright":
            tel["repair_note"] = "Verified via headless Chromium DOM"

    counts = Counter(s.get("telemetry", {}).get("status", "unknown") for s in sources)
    content_vis = sum(1 for s in sources if s.get("telemetry", {}).get("content_visible"))
    repaired = sum(1 for s in sources if s.get("telemetry", {}).get("repair_note"))
    bundle["bundle_version"] = "3.2.0"
    bundle["generated_at"] = now
    bundle["source_count"] = len(sources)
    bundle["summary"] = {
        "live": counts.get("live", 0),
        "slow": counts.get("slow", 0),
        "challenge": counts.get("challenge", 0),
        "offline": counts.get("offline", 0),
        "content_visible": content_vis,
        "repaired_via_mirror": repaired,
    }
    BUNDLE_PATH.write_text(json.dumps(bundle, indent=2))
    REPORT_PATH.write_text(json.dumps({
        "generated_at": now,
        "bundle_version": "3.2.0",
        "summary": bundle["summary"],
        "playwright_recovered": list(pw_hits.keys()),
        "sources": inspected,
    }, indent=2))
    print("SUMMARY v3.2.0:", bundle["summary"])


if __name__ == "__main__":
    asyncio.run(main())
