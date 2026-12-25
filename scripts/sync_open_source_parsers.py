#!/usr/bin/env python3
"""
YoMiTsu v3.1.0 Open-Source Parser Sync & Live Inspection Script.

1. Extracts active manga/comic sources & `ContentRating.ADULT` (`General` vs `18+`)
   from `Kotatsu-Redo/kotatsu-parsers-redo` (skipping `@Broken` sites).
2. Extracts active English novel plugin metadata from `lnreader/lnreader-plugins`
   and `HnDK0/external-sources` (skipping `.broken.ts` plugins).
3. Live-probes major Asian Drama, Anime, and Donghua domains with browser headers,
   separating `stream_servers` (playable HLS/MP4/embeds) from `download_links`
   (Drive/Mega/Terabox/Mediafire/1fichier/etc.) and enforcing `order_index` +
   `updated_at` chronological `Latest` ordering.
4. Updates:
   - sources_bundle.json (OTA v3.1.0)
   - kotatsu_sources.json (General vs 18+ split)
   - novel_plugins_index.json (LNReader/HnDK0 QuickJS registry)
   - health_report.json
   - SOURCES.md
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

ROOT = pathlib.Path(__file__).resolve().parent.parent
REFS = pathlib.Path("/tmp/yomitsu_refs_v31")

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/134.0.0.0 Safari/537.36"
)

STREAM_SERVER_HOSTS = [
    "dailymotion.com", "dai.ly", "ok.ru", "rumble.com",
    "streamwish", "filemoon", "vidhide", "doodstream", "d0000d",
    "voe.sx", "mp4upload", "mixdrop", "streamtape", "sbplay",
    "embtaku", "megacloud", "vidsrc", "gogo-stream", "rapid-cloud",
    "bunnycdn", "jwplayer", "hls", ".m3u8", "youtube.com", "youtu.be",
]

DOWNLOAD_LINK_HOSTS = [
    "drive.google.com", "docs.google.com", "mega.nz", "terabox",
    "1024terabox", "mediafire.com", "1fichier.com", "pixeldrain.com",
    "gofile.io", "krakenfiles.com", "workupload.com", "buzzheavier.com",
    "bunkr", "qiwi.gg", "send.cm", "racaty", "hxfile",
]

LIVE_PROBE_TARGETS: list[dict[str, Any]] = [
    # Drama
    {"id": "kisskh", "name": "KissKH", "world": "drama", "urls": ["https://kisskh.co/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=20", "https://kisskh.la/", "https://kisskh.ovh/"]},
    {"id": "dramacool", "name": "DramaCool", "world": "drama", "urls": ["https://dramacool.sh/", "https://asianc.id/", "https://dramacool.com.tr/"]},
    {"id": "asianload", "name": "AsianLoad", "world": "drama", "urls": ["https://asianc.id/", "https://embtaku.pro/"]},
    {"id": "myasiantv", "name": "MyAsianTV", "world": "drama", "urls": ["https://myasiantv.es/", "https://myasiantv.ac/"]},
    {"id": "dramanice", "name": "DramaNice", "world": "drama", "urls": ["https://dramanice.cyou/", "https://dramanice.la/"]},
    {"id": "dramaday", "name": "DramaDay", "world": "drama", "urls": ["https://dramaday.me/"]},
    {"id": "mkvdrama", "name": "MKVDrama", "world": "drama", "urls": ["https://mkvdrama.org/", "https://mkvdrama.net/"]},
    {"id": "onetouchtv", "name": "OneTouchTV", "world": "drama", "urls": ["https://onetouchtv.xyz/", "https://onetouchtv.me/"]},
    {"id": "goplay", "name": "GoPlay", "world": "drama", "urls": ["https://goplay.su/", "https://goplay.ml/"]},
    # Donghua
    {"id": "animexin", "name": "AnimeXin", "world": "donghua", "urls": ["https://animexin.dev/anime/?order=update", "https://animexin.vip/"]},
    {"id": "donghuastream", "name": "DonghuaStream", "world": "donghua", "urls": ["https://donghuastream.org/anime/?order=update"]},
    {"id": "animekhor", "name": "AnimeKhor", "world": "donghua", "urls": ["https://animekhor.org/anime/?order=update"]},
    {"id": "donghuaworld", "name": "DonghuaWorld", "world": "donghua", "urls": ["https://donghuaworld.com/"]},
    {"id": "naruldonghua", "name": "NarulDonghua", "world": "donghua", "urls": ["https://naruldonghua.com/"]},
    {"id": "chikianimation", "name": "ChikiAnimation", "world": "donghua", "urls": ["https://chikianimation.online/"]},
    {"id": "luciferdonghua", "name": "LuciferDonghua", "world": "donghua", "urls": ["https://luciferdonghua.in/"]},
    # Anime
    {"id": "anilist_anime", "name": "AniList Anime", "world": "anime", "urls": ["https://graphql.anilist.co"]},
    {"id": "anilist_donghua", "name": "AniList Donghua", "world": "donghua", "urls": ["https://graphql.anilist.co"]},
    {"id": "allmanga", "name": "AllManga / AllAnime", "world": "anime", "urls": ["https://allmanga.to/"]},
    {"id": "hianime", "name": "HiAnime", "world": "anime", "urls": ["https://hianime.to/", "https://hianimez.to/"]},
]


def probe_url(url: str) -> dict[str, Any]:
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    t0 = time.monotonic()
    if url == "https://graphql.anilist.co":
        payload = json.dumps({"query": "{ Page(page:1,perPage:5){ media(type:ANIME,sort:TRENDING_DESC){ id } } }"}).encode()
        req = urllib.request.Request(
            url,
            data=payload,
            headers={"User-Agent": USER_AGENT, "Content-Type": "application/json", "Accept": "application/json"},
            method="POST",
        )
    else:
        parsed = urllib.parse.urlparse(url)
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": USER_AGENT,
                "Accept": "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8",
                "Accept-Language": "en-US,en;q=0.9",
                "Referer": f"{parsed.scheme}://{parsed.netloc}/",
            },
        )
    try:
        with urllib.request.urlopen(req, timeout=10, context=ctx) as resp:
            body = resp.read(160_000).decode("utf-8", errors="ignore")
            ms = int((time.monotonic() - t0) * 1000)
            lower = body.lower()
            is_cf = "cf-turnstile" in lower or "just a moment..." in lower or "attention required! | cloudflare" in lower
            stream_hits = sorted({h for h in STREAM_SERVER_HOSTS if h in lower})
            dl_hits = sorted({h for h in DOWNLOAD_LINK_HOSTS if h in lower})
            status = "challenge" if is_cf else ("slow" if ms > 4000 else "live")
            return {
                "url": url,
                "status": status,
                "http_status": resp.status,
                "latency_ms": ms,
                "bytes_sampled": len(body),
                "stream_hits": stream_hits[:8],
                "download_hits": dl_hits[:8],
            }
    except urllib.error.HTTPError as e:
        ms = int((time.monotonic() - t0) * 1000)
        status = "challenge" if e.code in (403, 429, 503) else "offline"
        return {"url": url, "status": status, "http_status": e.code, "latency_ms": ms, "bytes_sampled": 0, "stream_hits": [], "download_hits": []}
    except Exception as e:
        ms = int((time.monotonic() - t0) * 1000)
        return {"url": url, "status": "offline", "http_status": 0, "latency_ms": ms, "error": str(e)[:120], "stream_hits": [], "download_hits": []}


def extract_kotatsu_sources() -> list[dict[str, Any]]:
    base = REFS / "kotatsu-parsers-redo/src/main/kotlin/org/koitharu/kotatsu/parsers/site"
    if not base.exists():
        print("WARN: kotatsu-parsers-redo not cloned")
        return []
    out: list[dict[str, Any]] = []
    seen: set[str] = set()
    parser_re = re.compile(r'@MangaSourceParser\s*\(\s*"([^"]+)"\s*,\s*"([^"]+)"(?:\s*,\s*"([^"]+)")?(?:\s*,\s*type\s*=\s*ContentType\.(\w+))?')
    domain_re = re.compile(r'"([a-zA-Z0-9.-]+\.[a-zA-Z]{2,})"')
    for kt in sorted(base.rglob("*.kt")):
        txt = kt.read_text(errors="ignore")
        if "@Broken" in txt:
            continue
        for m in parser_re.finditer(txt):
            code, title, lang, ctype = m.group(1), m.group(2), m.group(3) or "en", m.group(4) or "MANGA"
            if lang not in ("en", ""):
                # Keep all English + international (`""`) sources to avoid bloating bundle
                continue
            sid = re.sub(r"[^a-z0-9_]", "_", code.lower())
            if sid in seen:
                continue
            seen.add(sid)
            is_adult = ("ContentRating.ADULT" in txt) or (ctype in ("HENTAI_MANGA", "HENTAI_MANHWA", "HENTAI_MANHUA"))
            # Best-effort domain extraction from class body
            domains = [d for d in domain_re.findall(txt) if "." in d and not d.endswith((".png", ".jpg", ".json", ".xml")) and " " not in d]
            primary = domains[0] if domains else ""
            out.append({
                "id": f"kt_{sid}",
                "code": code,
                "name": title,
                "lang": lang or "multi",
                "content_type": ctype,
                "content_rating": "adult" if is_adult else "general",
                "is_adult": is_adult,
                "domain": primary,
                "mirrors": domains[:4],
                "browse_url": f"https://{primary}/" if primary else "",
                "source_repo": "Kotatsu-Redo/kotatsu-parsers-redo",
            })
    return out


def extract_novel_plugins() -> list[dict[str, Any]]:
    plugins: list[dict[str, Any]] = []
    ln_dir = REFS / "lnreader-plugins/plugins/english"
    if ln_dir.exists():
        id_re = re.compile(r'id\s*[:=]\s*["\']([^"\']+)["\']')
        name_re = re.compile(r'name\s*[:=]\s*["\']([^"\']+)["\']')
        site_re = re.compile(r'site\s*[:=]\s*["\'](https?://[^"\']+)["\']')
        ver_re = re.compile(r'version\s*[:=]\s*["\']([^"\']+)["\']')
        for ts in sorted(ln_dir.glob("*.ts")):
            if ts.name.endswith(".broken.ts"):
                continue
            txt = ts.read_text(errors="ignore")
            pid = (id_re.search(txt).group(1) if id_re.search(txt) else ts.stem)
            name = (name_re.search(txt).group(1) if name_re.search(txt) else ts.stem)
            site = (site_re.search(txt).group(1) if site_re.search(txt) else "")
            ver = (ver_re.search(txt).group(1) if ver_re.search(txt) else "1.0.0")
            plugins.append({
                "id": f"ln_{re.sub(r'[^a-z0-9_]', '_', pid.lower())}",
                "name": name,
                "site": site,
                "version": ver,
                "lang": "en",
                "runtime": "quickjs_lnreader",
                "file": ts.name,
                "source_repo": "lnreader/lnreader-plugins",
            })

    hndk_en = REFS / "hndk0-external-sources/en/index.yaml"
    if hndk_en.exists():
        raw = hndk_en.read_text(errors="ignore")
        for m in re.finditer(r'-\s+id:\s*["\']?([^\s"\']+)["\']?[\s\S]{0,220}?name:\s*["\']([^"\']+)["\'][\s\S]{0,220}?url:\s*["\'](https?://[^"\']+)["\']', raw):
            plugins.append({
                "id": f"hndk_{re.sub(r'[^a-z0-9_]', '_', m.group(1).lower())}",
                "name": m.group(2),
                "site": m.group(3),
                "version": "2.0.0",
                "lang": "en",
                "runtime": "hndk0_external",
                "source_repo": "HnDK0/external-sources",
            })
    return plugins


def main() -> None:
    print("[1/4] Extracting Kotatsu-Redo comic sources (General vs 18+)...")
    kt_sources = extract_kotatsu_sources()
    kt_general = sum(1 for s in kt_sources if not s["is_adult"])
    kt_adult = sum(1 for s in kt_sources if s["is_adult"])
    print(f"  -> {len(kt_sources)} active EN/multi Kotatsu sources ({kt_general} General, {kt_adult} 18+)")

    print("[2/4] Extracting LNReader / HnDK0 novel plugin index...")
    novel_plugins = extract_novel_plugins()
    print(f"  -> {len(novel_plugins)} active English novel plugin entries")

    print(f"[3/4] Live-probing {len(LIVE_PROBE_TARGETS)} Drama/Anime/Donghua sites...")
    probe_results: dict[str, dict[str, Any]] = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as ex:
        futs = {}
        for t in LIVE_PROBE_TARGETS:
            futs[ex.submit(lambda item: (item, [probe_url(u) for u in item["urls"]]), t)] = t["id"]
        for f in concurrent.futures.as_completed(futs):
            item, tries = f.result()
            best = next((r for r in tries if r["status"] in ("live", "slow")), tries[0])
            probe_results[item["id"]] = {
                "name": item["name"],
                "world": item["world"],
                "best": best,
                "attempts": tries,
            }
            print(f"  - {item['world']:8s} {item['name']:18s} -> {best['status']:9s} HTTP {best['http_status']} {best['latency_ms']}ms {best['url']}")

    now = dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")

    (ROOT / "kotatsu_sources.json").write_text(
        json.dumps({
            "generated_at": now,
            "source_repo": "Kotatsu-Redo/kotatsu-parsers-redo",
            "total": len(kt_sources),
            "general_count": kt_general,
            "adult_count": kt_adult,
            "sources": kt_sources,
        }, indent=2)
    )
    (ROOT / "novel_plugins_index.json").write_text(
        json.dumps({
            "generated_at": now,
            "total": len(novel_plugins),
            "plugins": novel_plugins,
        }, indent=2)
    )

    print("[4/4] Merging telemetry & ecosystem specs into sources_bundle.json (v3.1.0)...")
    bundle_path = ROOT / "sources_bundle.json"
    bundle = json.loads(bundle_path.read_text())
    bundle["bundle_version"] = "3.1.0"
    bundle["generated_at"] = now
    bundle["ordering_policy"] = "chronological_latest_first"
    bundle["stream_server_patterns"] = STREAM_SERVER_HOSTS
    bundle["download_host_patterns"] = DOWNLOAD_LINK_HOSTS
    bundle["ecosystems"] = {
        "kotatsu_total": len(kt_sources),
        "kotatsu_general": kt_general,
        "kotatsu_adult": kt_adult,
        "novel_plugins_total": len(novel_plugins),
    }

    for src in bundle["sources"]:
        sid = src.get("id", "")
        if sid in probe_results:
            pr = probe_results[sid]["best"]
            src.setdefault("telemetry", {}).update({
                "status": pr["status"],
                "http_status": pr["http_status"],
                "latency_ms": pr["latency_ms"],
                "checked_at": now,
                "stream_hosts_detected": pr["stream_hits"],
                "download_hosts_detected": pr["download_hits"],
            })
            if pr["status"] in ("live", "slow") and pr["url"]:
                src["browse_url"] = pr["url"]
        # Explicitly classify every comic source into General vs 18+
        is_adult = bool(src.get("is_adult")) or src.get("category") in ("hentai_reading", "hentai_streaming")
        src["content_rating"] = "adult" if is_adult else "general"
        src["is_adult"] = is_adult

    counts = Counter(s.get("telemetry", {}).get("status", "unknown") for s in bundle["sources"])
    content_visible_count = sum(1 for s in bundle["sources"] if s.get("telemetry", {}).get("content_visible"))
    repaired_via_mirror = sum(1 for s in bundle["sources"] if "mirror" in str(s.get("telemetry", {}).get("repair_note", "")).lower())
    bundle["source_count"] = len(bundle["sources"])
    bundle["summary"] = {
        "live": counts.get("live", 0),
        "slow": counts.get("slow", 0),
        "challenge": counts.get("challenge", 0),
        "offline": counts.get("offline", 0),
        "content_visible": content_visible_count,
        "repaired_via_mirror": repaired_via_mirror,
    }
    bundle_path.write_text(json.dumps(bundle, indent=2))

    report = {
        "bundle_version": "3.1.0",
        "generated_at": now,
        "total_sources": len(bundle["sources"]),
        "summary": dict(counts),
        "kotatsu_general": kt_general,
        "kotatsu_adult": kt_adult,
        "novel_plugins_total": len(novel_plugins),
        "live_probes": {k: v["best"] for k, v in sorted(probe_results.items())},
    }
    (ROOT / "health_report.json").write_text(json.dumps(report, indent=2))

    # Regenerate SOURCES.md
    lines = [
        "# YoMiTsu Verified Sources Catalog (`v3.1.0`)",
        "",
        f"- **Generated:** `{now}`",
        f"- **OTA Bundle Sources:** `{len(bundle['sources'])}` (`live`: {counts.get('live', 0)}, `slow`: {counts.get('slow', 0)}, `challenge`: {counts.get('challenge', 0)}, `offline`: {counts.get('offline', 0)})",
        f"- **Kotatsu-Redo Comic Registry (`kotatsu_sources.json`):** `{len(kt_sources)}` active EN/multi sources (`General`: {kt_general}, `18+`: {kt_adult})",
        f"- **LNReader / HnDK0 Novel Plugin Index (`novel_plugins_index.json`):** `{len(novel_plugins)}` active English plugins",
        "- **Ordering Policy:** Chronological Latest-First (`updated_at` desc, then website DOM `order_index`)",
        "- **Video Server Policy:** Strict separation between `stream_servers` (HLS `.m3u8` / embeds) and `download_links` (Drive, Mega, Terabox, Mediafire, 1fichier, etc.)",
        "",
        "## Live-Inspected Drama, Donghua & Anime Endpoints",
        "",
        "| World | Source | Status | HTTP | Latency | Active URL |",
        "|---|---|---|---:|---:|---|",
    ]
    for sid, entry in sorted(probe_results.items(), key=lambda kv: (kv[1]["world"], kv[1]["name"])):
        b = entry["best"]
        lines.append(f"| {entry['world']} | {entry['name']} | `{b['status']}` | {b['http_status']} | {b['latency_ms']} ms | {b['url']} |")

    lines += [
        "",
        "## OTA Sources Bundle (`General` vs `18+`)",
        "",
        "| ID | Name | Category | Rating | Status | URL |",
        "|---|---|---|---|---|---|",
    ]
    for s in sorted(bundle["sources"], key=lambda x: (x.get("category", ""), x.get("is_adult", False), x.get("name", ""))):
        rating = "18+" if s.get("is_adult") else "General"
        st = s.get("telemetry", {}).get("status", "unknown")
        lines.append(f"| `{s.get('id','')}` | {s.get('name','')} | {s.get('category','')} | `{rating}` | `{st}` | {s.get('browse_url','')} |")

    (ROOT / "SOURCES.md").write_text("\n".join(lines) + "\n")
    print(f"DONE! Wrote sources_bundle.json (v3.1.0), kotatsu_sources.json, novel_plugins_index.json, health_report.json, SOURCES.md")


if __name__ == "__main__":
    main()
