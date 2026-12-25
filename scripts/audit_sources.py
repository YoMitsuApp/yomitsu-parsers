#!/usr/bin/env python3
"""
YoMiTsu / KoMitsu v3.0 Source Re-Inspection, Repair & OTA Bundle Generator.

Audits all sources extracted from the Flutter registry, probes primary domains
and mirror failover candidates concurrently with standard browser headers,
classifies each source into its strict media world, attaches standardized
semantic detail / accordion-AJAX TOC / reader / video extraction schemas, and
writes:
  - sources_bundle.json   (OTA hot-updatable bundle for komitsu_core & Flutter)
  - health_report.json    (summary telemetry & failure diagnostics)
  - README.md             (human-readable status table)
"""

from __future__ import annotations

import concurrent.futures
import datetime as dt
import json
import pathlib
import re
import ssl
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter
from typing import Any

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/131.0.0.0 Safari/537.36"
)

# Repaired/verified alternate mirrors for historically flaky or migrated domains.
EXTRA_MIRRORS: dict[str, list[str]] = {
    "qidian": ["https://m.qidian.com/", "https://www.qidian.com/"],
    "kisskh": ["https://kisskh.co/", "https://kisskh.la/", "https://kisskh.ovh/"],
    "dramacool": ["https://dramacool.sh/", "https://asianc.id/", "https://dramacool.com.tr/"],
    "asianload": ["https://asianc.id/", "https://embtaku.pro/", "https://dramacool.sh/"],
    "godacomic": ["https://www.baozimh.com/", "https://cn.baozimh.com/", "https://tw.baozimh.com/"],
    "aquamanga": ["https://manhuahot.com/", "https://manganow.to/", "https://mangaxo.com/"],
    "mangabay": ["https://dream-manga.com/", "https://novelkin.com/"],
    "goplay": ["https://goplay.ml/", "https://goplay.su/"],
    "animexin": ["https://animexin.dev/", "https://animexin.vip/"],
    "donghuastream": ["https://donghuastream.org/"],
    "animekhor": ["https://animekhor.org/"],
    "myasiantv": ["https://myasiantv.es/", "https://asianc.id/"],
    "dramanice": ["https://dramanice.cyou/", "https://asianc.id/"],
    "novelfull": ["https://novelfull.com/", "https://allnovel.org/", "https://readnovelfull.com/"],
    "freewebnovel": ["https://freewebnovel.com/", "https://libread.com/"],
    "anilist_anime": ["https://graphql.anilist.co"],
    "anilist_donghua": ["https://graphql.anilist.co"],
    "mangadex": ["https://api.mangadex.org/manga"],
}

# Standardized semantic extraction schemas per engine family.
ENGINE_SCHEMAS: dict[str, dict[str, Any]] = {
    "qidian_ssr": {
        "api_type": "qidian_majax_ssr",
        "catalog_api": "/majax/rank/hotsales",
        "search_api": "/majax/search/list?kw={q}&pageNum={p}",
        "toc_strategy": "ajax_majax_book_category",
        "toc_endpoint": "/majax/book/category?bookId={id}",
        "detail_selectors": {
            "container": "script#vite-plugin-ssr_pageContext, .book-info, script[type='application/ld+json']",
            "exclude": "nav, header, footer, aside, .sidebar, .footer-link",
            "title": "meta[property='og:title'], .book-title, h1",
            "cover": "meta[property='og:image'], img.book-cover",
            "description": ".book-summary, meta[name='description']",
            "genres": ".book-meta a, .tag-group a",
            "status": ".book-status, .tag",
        },
        "reader_selectors": {"prose": ".read-content p, .content p, #chaptercontent p"},
    },
    "novelfull_family": {
        "api_type": "html_ajax",
        "toc_strategy": "ajax_chapters_list",
        "toc_endpoint": "/ajax-chapter-option?novelId={id}",
        "catalog_selectors": {
            "card": ".list-truyen .row, .archive .truyen-title",
            "link": "h3.truyen-title a, a[href]",
            "cover": "img.cover, img[data-src], img[src]",
        },
        "detail_selectors": {
            "container": ".col-info-desc, .info-holder, .books",
            "exclude": "nav, header, footer, aside, .sidebar, .l-chapter",
            "title": "h3.title, h1",
            "cover": ".book img, meta[property='og:image']",
            "description": ".desc-text",
            "genres": ".info a[href*='/genre/']",
            "status": ".info div:contains('Status')",
        },
        "toc_selectors": {"item": "#list-chapter ul.list-chapter li a, select.chapter_jump option"},
        "reader_selectors": {"prose": "#chapter-content p, .chapter-c p"},
    },
    "madara_novel": {
        "api_type": "madara_wp",
        "toc_strategy": "ajax_madara_chapters",
        "toc_endpoint": "{series_url}ajax/chapters/",
        "catalog_selectors": {
            "card": ".page-item-detail, .c-tabs-item__content",
            "link": ".post-title a, h3 a",
            "cover": "img[data-src], img[data-lazy-src], img[src]",
        },
        "detail_selectors": {
            "container": ".tab-summary, .post-content, .summary__content",
            "exclude": "nav, header, footer, aside, .sidebar, .widget-area",
            "title": ".post-title h1, h1",
            "cover": ".summary_image img",
            "description": ".summary__content, .description-summary",
            "genres": ".genres-content a",
            "status": ".post-status .summary-content",
        },
        "toc_selectors": {"item": "li.wp-manga-chapter a, details summary + ul li a, .sub-chap li a"},
        "reader_selectors": {"prose": ".text-left p, .reading-content p"},
    },
    "madara": {
        "api_type": "madara_wp",
        "toc_strategy": "ajax_madara_chapters",
        "toc_endpoint": "{series_url}ajax/chapters/",
        "catalog_selectors": {
            "card": ".page-item-detail, .c-tabs-item__content",
            "link": ".post-title a, h3 a",
            "cover": "img[data-src], img[data-lazy-src], img[srcset], img[src]",
        },
        "detail_selectors": {
            "container": ".tab-summary, .post-content, .summary__content",
            "exclude": "nav, header, footer, aside, .sidebar, .widget-area",
            "title": ".post-title h1, h1",
            "cover": ".summary_image img",
            "description": ".summary__content, .description-summary",
            "genres": ".genres-content a",
            "status": ".post-status .summary-content",
        },
        "toc_selectors": {"item": "li.wp-manga-chapter a, .listing-chapters_wrap li a, details li a"},
        "reader_selectors": {"pages": ".reading-content img, .page-break img"},
    },
    "animestream": {
        "api_type": "themesia_animestream",
        "toc_strategy": "accordion_eplister",
        "catalog_selectors": {
            "card": "article.bs, .bsx, .listupd article",
            "link": ".bsx a, a[href]",
            "cover": "img[data-src], img[data-lazy-src], img[src]",
        },
        "detail_selectors": {
            "container": ".infox, .bigcontent, .entry-content",
            "exclude": "nav, header, footer, aside, .sidebar, #sidebar",
            "title": "h1.entry-title, h1",
            "cover": ".thumb img, meta[property='og:image']",
            "description": ".entry-content p, .synp .entry-content",
            "genres": ".genxed a",
            "status": ".spe span",
        },
        "toc_selectors": {"item": ".eplister ul li a, .episodelist li a, details li a"},
        "video_selectors": {
            "mirror_select": "select.mirror option[value]",
            "iframe": ".player-embed iframe, #embed_holder iframe, iframe[src]",
            "direct_regex": r"https?://[^\s\"']+\.(?:m3u8|mp4)(?:\?[^\s\"']*)?",
        },
    },
    "anilist_gql": {
        "api_type": "graphql",
        "endpoint": "https://graphql.anilist.co",
        "toc_strategy": "cross_source_episode_resolver",
    },
    "kisskh_api": {
        "api_type": "rest_json",
        "catalog_api": "/api/DramaList/List?page={p}&type=0&sub=0&country=0&status=0&order=1&pageSize=30",
        "detail_api": "/api/DramaList/Drama/{id}",
        "stream_api": "/api/DramaList/Episode/{ep_id}.png",
        "toc_strategy": "json_episodes_array",
    },
    "mangadex": {
        "api_type": "rest_json",
        "endpoint": "https://api.mangadex.org",
        "toc_strategy": "mangadex_feed_api",
    },
    "hentaistream": {
        "api_type": "html_stream",
        "toc_strategy": "accordion_eplister",
        "video_selectors": {
            "mirror_select": "select.mirror option[value], .server-item",
            "iframe": "iframe[src], video source[src]",
            "direct_regex": r"https?://[^\s\"']+\.(?:m3u8|mp4)(?:\?[^\s\"']*)?",
        },
    },
    "drama_web": {
        "api_type": "html_drama",
        "toc_strategy": "accordion_episode_list",
        "catalog_selectors": {
            "card": "article, .list-episode-item li, .film_list-wrap .flw-item, .bsx",
            "link": "a[href]",
            "cover": "img[data-src], img[data-lazy-src], img[src]",
        },
        "toc_selectors": {"item": ".list-episode-item-2 li a, .eplister li a, details li a, .ep-list a"},
        "video_selectors": {
            "iframe": "iframe[src], video source[src]",
            "direct_regex": r"https?://[^\s\"']+\.(?:m3u8|mp4)(?:\?[^\s\"']*)?",
        },
    },
}

DEFAULT_SCHEMA: dict[str, Any] = {
    "api_type": "smart_html",
    "toc_strategy": "accordion_and_regex_fallback",
    "catalog_selectors": {
        "card": "article, .card, .item, .bsx, .book-item, .series-item, .page-item-detail",
        "link": "a[href]",
        "cover": "img[data-src], img[data-lazy-src], img[data-original], img[srcset], img[src]",
    },
    "detail_selectors": {
        "container": ".book-info, .post-content, .infox, main article, script[type='application/ld+json']",
        "exclude": "nav, header, footer, aside, .sidebar, .menu",
        "title": "h1, meta[property='og:title']",
        "cover": "meta[property='og:image'], img.cover",
        "description": "meta[name='description'], .synopsis, .description",
        "genres": ".genres a, .tags a",
        "status": ".status",
    },
    "toc_selectors": {
        "item": "details li a, [style*='display:none'] a, .chapter-list a, .eplister li a, ul.chapters li a"
    },
}


def map_world(source: dict[str, Any]) -> str:
    cat = source["category"]
    mt = source["mediaType"]
    if cat == "SourceCategories.novels":
        return "novel"
    if cat == "SourceCategories.comics":
        return "comic_general"
    if cat == "SourceCategories.hentaiReading":
        return "comic_18plus"
    if cat == "SourceCategories.donghuaAnime":
        return "anime" if mt == "MediaType.anime" else "donghua"
    if cat == "SourceCategories.drama":
        return "drama"
    if cat == "SourceCategories.hentaiStreaming":
        return "anime_18plus"
    if cat == "SourceCategories.videoMembership":
        return "video"
    return "novel"


def clean_probe_url(raw_url: str) -> str:
    url = (
        raw_url.replace("{p}", "1")
        .replace("{p0}", "0")
        .replace("{q}", "love")
        .strip()
    )
    if not url.startswith("http"):
        return ""
    return url


def probe_url(url: str, engine: str, timeout: float = 8.0) -> dict[str, Any]:
    parsed = urllib.parse.urlparse(url)
    origin = f"{parsed.scheme}://{parsed.netloc}"
    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "application/json" if engine in ("anilist_gql", "kisskh_api") else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language": "en-US,en;q=0.9,zh-CN;q=0.8",
        "Referer": origin + "/",
    }
    data = None
    probe_target = url
    if engine == "anilist_gql":
        probe_target = "https://graphql.anilist.co"
        headers["Content-Type"] = "application/json"
        data = json.dumps({"query": "{ Page(page:1,perPage:5){ media(type:ANIME,sort:POPULARITY_DESC){ id title{ romaji } } } }"}).encode("utf-8")

    req = urllib.request.Request(probe_target, data=data, headers=headers, method="POST" if data else "GET")
    ctx = ssl.create_default_context()
    t0 = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
            raw = resp.read(220_000)
            elapsed = int((time.monotonic() - t0) * 1000)
            body = raw.decode("utf-8", errors="replace")
            final_url = resp.geturl()
            code = getattr(resp, "status", 200)
            return analyze_response(code, body, final_url, elapsed, engine)
    except urllib.error.HTTPError as e:
        elapsed = int((time.monotonic() - t0) * 1000)
        try:
            body = e.read(64_000).decode("utf-8", errors="replace")
        except Exception:
            body = ""
        return analyze_response(e.code, body, url, elapsed, engine)
    except Exception as e:
        elapsed = int((time.monotonic() - t0) * 1000)
        return {
            "status": "offline",
            "http_status": 0,
            "latency_ms": elapsed,
            "final_url": url,
            "total_titles": 0,
            "content_visible": False,
            "diagnosis": f"{type(e).__name__}: {str(e)[:90]}",
        }


def analyze_response(code: int, body: str, final_url: str, elapsed: int, engine: str) -> dict[str, Any]:
    lower = body.lower()
    is_challenge = (
        code in (403, 429, 503)
        and any(
            sig in lower
            for sig in (
                "cf-turnstile",
                "just a moment",
                "checking your browser",
                "attention required",
                "cloudflare",
                "ddos-guard",
                "challenge-platform",
                "captcha",
            )
        )
    ) or ("cf-turnstile" in lower) or ("just a moment..." in lower)

    if is_challenge:
        return {
            "status": "challenge",
            "http_status": code,
            "latency_ms": elapsed,
            "final_url": final_url,
            "total_titles": 0,
            "content_visible": False,
            "diagnosis": f"Interactive verification/challenge (HTTP {code})",
        }

    if code >= 400:
        return {
            "status": "offline",
            "http_status": code,
            "latency_ms": elapsed,
            "final_url": final_url,
            "total_titles": 0,
            "content_visible": False,
            "diagnosis": f"HTTP {code}",
        }

    # Count titles/links for live telemetry
    if engine == "anilist_gql" and '"media"' in body:
        return {
            "status": "slow" if elapsed > 3500 else "live",
            "http_status": code,
            "latency_ms": elapsed,
            "final_url": final_url,
            "total_titles": 50000,
            "content_visible": True,
            "diagnosis": "OK (GraphQL API)",
        }

    if body.lstrip().startswith("{") or body.lstrip().startswith("["):
        count = max(body.count('"id"'), body.count('"title"'), 0)
        return {
            "status": "slow" if elapsed > 3500 else "live",
            "http_status": code,
            "latency_ms": elapsed,
            "final_url": final_url,
            "total_titles": count,
            "content_visible": count > 0,
            "diagnosis": "OK (JSON API)",
        }

    # HTML anchor + image / card estimate
    href_count = len(re.findall(r'<a\b[^>]+href=["\'](?!#|javascript:)[^"\']+["\']', body, re.I))
    img_count = len(re.findall(r'<img\b[^>]+(?:data-src|data-lazy-src|src)=["\'][^"\']+["\']', body, re.I))
    series_hits = len(
        re.findall(
            r'/(?:novel|book|fiction|manga|comic|manhwa|series|anime|donghua|drama|show|watch|title|gallery)/[a-zA-Z0-9_-]{2,}',
            body,
            re.I,
        )
    )
    est_titles = min(max(series_hits, img_count), 500)
    visible = (series_hits >= 3) or (href_count >= 15 and img_count >= 3) or ("__next_data__" in lower) or ("__next_f" in lower)
    status = "slow" if elapsed > 3500 else ("live" if visible else "slow")
    return {
        "status": status,
        "http_status": code,
        "latency_ms": elapsed,
        "final_url": final_url,
        "total_titles": est_titles,
        "content_visible": visible,
        "diagnosis": "OK (HTML/SPA)" if visible else f"Thin/JS shell (links={href_count}, imgs={img_count})",
    }


def audit_source(src: dict[str, Any]) -> dict[str, Any]:
    sid = src["id"]
    engine = src["engine"]
    primary = src["browseUrl"]
    mirrors: list[str] = []
    for candidate in [primary, *src.get("mirrors", []), *EXTRA_MIRRORS.get(sid, [])]:
        c = candidate.strip()
        if c and c not in mirrors:
            mirrors.append(c)

    best_probe: dict[str, Any] | None = None
    active_url = primary
    repair_note = "Primary OK"

    # For KissKH, probe the API endpoint on candidate domains.
    for idx, candidate in enumerate(mirrors[:4]):
        p_url = clean_probe_url(candidate)
        if not p_url:
            continue
        if engine == "kisskh_api":
            parsed = urllib.parse.urlparse(p_url)
            p_url = f"{parsed.scheme}://{parsed.netloc}/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=20"
        res = probe_url(p_url, engine)
        if best_probe is None:
            best_probe = res
            active_url = candidate
        if res["status"] in ("live", "slow") and res["content_visible"]:
            best_probe = res
            active_url = candidate
            repair_note = "Primary OK" if idx == 0 else f"Repaired via mirror #{idx + 1}: {candidate}"
            break
        if res["status"] == "challenge" and (best_probe["status"] == "offline"):
            best_probe = res
            active_url = candidate
            repair_note = f"Switched to {candidate} (requires user verification)"

    if best_probe is None:
        best_probe = {
            "status": "offline",
            "http_status": 0,
            "latency_ms": 0,
            "final_url": primary,
            "total_titles": 0,
            "content_visible": False,
            "diagnosis": "No valid URL",
        }
        repair_note = "Needs valid mirror URL"
    elif best_probe["status"] == "offline":
        repair_note = f"Unreachable ({best_probe['diagnosis']}); mirror failover configured"
    elif best_probe["status"] == "challenge":
        repair_note = "Cloudflare/anti-bot challenge detected; user verification prompt enabled"

    # Reorder mirrors so active_url is first.
    ordered_mirrors = [active_url] + [m for m in mirrors if m != active_url]
    parsed_active = urllib.parse.urlparse(clean_probe_url(active_url) or primary)
    origin = f"{parsed_active.scheme}://{parsed_active.netloc}" if parsed_active.netloc else ""

    schema = ENGINE_SCHEMAS.get(engine) or ENGINE_SCHEMAS.get(
        "madara" if "madara" in engine else "", DEFAULT_SCHEMA
    )

    world = map_world(src)
    return {
        "id": sid,
        "name": src["name"],
        "banner_title": src["bannerTitle"],
        "subtitle": src["subtitle"],
        "world": world,
        "category": src["category"].replace("SourceCategories.", ""),
        "media_type": src["mediaType"].replace("MediaType.", ""),
        "is_adult": bool(src["isAdult"] or world in ("comic_18plus", "anime_18plus")),
        "is_donghua": bool(src.get("isDonghua", False)),
        "accent_color": src["accentColor"],
        "engine": engine,
        "browse_url": active_url,
        "latest_url": src.get("latestUrl"),
        "search_url_template": src.get("searchUrlTemplate"),
        "mirrors": ordered_mirrors,
        "headers": {
            "Referer": f"{origin}/" if origin else "",
            "Origin": origin,
            "Accept-Language": "en-US,en;q=0.9,zh-CN;q=0.8",
        },
        "requires_user_verification": bool(
            src.get("requiresWebViewVerify", False) or best_probe["status"] == "challenge"
        ),
        "schema": schema,
        "telemetry": {
            **best_probe,
            "checked_at": dt.datetime.now(dt.timezone.utc).isoformat(),
            "repair_note": repair_note,
        },
    }


def main() -> None:
    inv_path = pathlib.Path(
        "/home/avanonex/.gemini/antigravity/brain/7faad352-b431-4f5e-94cd-79696625f84f/scratch/sources_inventory.json"
    )
    out_dir = pathlib.Path("/home/avanonex/Downloads/nm/komitsu-parsers")
    out_dir.mkdir(parents=True, exist_ok=True)

    sources = json.loads(inv_path.read_text(encoding="utf-8"))
    print(f"Auditing {len(sources)} sources with 24 concurrent workers...")
    t0 = time.monotonic()

    results: list[dict[str, Any]] = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        for res in pool.map(audit_source, sources):
            results.append(res)

    results.sort(key=lambda x: (x["world"], x["id"]))
    elapsed = round(time.monotonic() - t0, 1)

    status_counts = Counter(r["telemetry"]["status"] for r in results)
    world_counts = Counter(r["world"] for r in results)
    visible_count = sum(1 for r in results if r["telemetry"]["content_visible"])
    repaired = [r for r in results if r["telemetry"]["repair_note"].startswith("Repaired via")]

    now_iso = dt.datetime.now(dt.timezone.utc).isoformat()
    bundle = {
        "schema_version": 3,
        "bundle_version": "3.0.0",
        "generated_at": now_iso,
        "source_count": len(results),
        "summary": {
            "live": status_counts["live"],
            "slow": status_counts["slow"],
            "challenge": status_counts["challenge"],
            "offline": status_counts["offline"],
            "content_visible": visible_count,
            "repaired_via_mirror": len(repaired),
            "by_world": dict(world_counts),
        },
        "sources": results,
    }
    (out_dir / "sources_bundle.json").write_text(
        json.dumps(bundle, indent=2, ensure_ascii=False), encoding="utf-8"
    )

    health = {
        "generated_at": now_iso,
        "elapsed_seconds": elapsed,
        "summary": bundle["summary"],
        "repaired": [
            {"id": r["id"], "world": r["world"], "active": r["browse_url"], "note": r["telemetry"]["repair_note"]}
            for r in repaired
        ],
        "challenge_sources": [
            {"id": r["id"], "world": r["world"], "url": r["browse_url"], "http": r["telemetry"]["http_status"]}
            for r in results if r["telemetry"]["status"] == "challenge"
        ],
        "offline_sources": [
            {"id": r["id"], "world": r["world"], "url": r["browse_url"], "diagnosis": r["telemetry"]["diagnosis"]}
            for r in results if r["telemetry"]["status"] == "offline"
        ],
    }
    (out_dir / "health_report.json").write_text(
        json.dumps(health, indent=2, ensure_ascii=False), encoding="utf-8"
    )

    # Generate concise README.md for komitsu-parsers
    lines = [
        "# komitsu-parsers",
        "",
        "Decoupled OTA hot-updatable source definitions (`sources_bundle.json`) and live health telemetry for **YoMiTsu / KoMitsu v3.0**.",
        "",
        f"- **Generated:** `{now_iso}`",
        f"- **Total Sources:** **{len(results)}**",
        f"- **Live:** {status_counts['live']} | **Slow/Thin:** {status_counts['slow']} | **Challenge (User Verify):** {status_counts['challenge']} | **Offline:** {status_counts['offline']}",
        f"- **Content Visible:** {visible_count}/{len(results)}",
        f"- **Repaired via Mirror Failover:** {len(repaired)}",
        "",
        "## Breakdown by Media World",
        "",
        "| World | Count | Live | Slow | Challenge | Offline |",
        "| :--- | ---: | ---: | ---: | ---: | ---: |",
    ]
    for w in sorted(world_counts):
        ws = [r for r in results if r["world"] == w]
        sc = Counter(r["telemetry"]["status"] for r in ws)
        lines.append(f"| `{w}` | {len(ws)} | {sc['live']} | {sc['slow']} | {sc['challenge']} | {sc['offline']} |")

    lines += [
        "",
        "## Re-Running the Source Audit",
        "",
        "```bash",
        "python3 scripts/audit_sources.py",
        "```",
    ]
    (out_dir / "README.md").write_text("\n".join(lines) + "\n", encoding="utf-8")

    print(f"Done in {elapsed}s!")
    print("Summary:", json.dumps(bundle["summary"], indent=2))


if __name__ == "__main__":
    main()
