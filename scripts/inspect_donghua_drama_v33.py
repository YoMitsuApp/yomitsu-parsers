#!/usr/bin/env python3
"""Live DOM & API inspector for YoMiTsu v3.3.0 Donghua, Drama, and Tracker sources."""
import asyncio
import json
import re
from pathlib import Path
from bs4 import BeautifulSoup
import httpx

UA = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
)
HEADERS = {"User-Agent": UA, "Accept-Language": "en-US,en;q=0.9"}

DONGHUA_TARGETS = {
    "chikianimation": ["https://chikianimation.online/", "https://chikianimation.online/anime/"],
    "donghua4k": ["https://donghua4k.net/", "https://donghua4k.net/anime/"],
    "lmanime": ["https://lmanime.com/", "https://lmanime.com/anime/"],
    "wowtopix": ["https://wowtopix.com/"],
    "mydonghua": ["https://mydonghua.com/", "https://mydonghua.com/anime/"],
    "donghuanation": ["https://donghuanation.com/", "https://donghuanation.com/anime/"],
    "donghuaworld": ["https://donghuaworld.com/", "https://donghuaworld.com/anime/"],
    "animekhor": ["https://animekhor.org/", "https://animekhor.org/anime/"],
}

DRAMA_TARGETS = {
    "kisskh": [
        "https://kisskh.co/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=10",
        "https://kisskh.do/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=10",
        "https://kisskh.is/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=10",
        "https://kisskh.ovh/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=10",
    ],
    "dramahq": ["https://dramahq.tv/", "https://dramahq.org/"],
    "kissasia": ["https://kissasia.cam/", "https://kissasian.lu/", "https://kissasian.pe/"],
    "kissbae": ["https://kissbae.com/", "https://kissbae.net/"],
    "asianc": ["https://asianc.id/", "https://asianc.sh/", "https://asianc.co/"],
    "kshow123": ["https://kshow123.tv/", "https://kshow123.tv/show/popular/"],
    "dramanice": ["https://dramanice.cl/", "https://dramanice.la/", "https://ww3.dramanice.video/"],
    "animeloads": ["https://www.anime-loads.org/asialive"],
    "myasiantv": ["https://myasiantv.here/", "https://myasiantv.rest/", "https://myasiantv.ac/"],
    "onlykdrama": ["https://onlykdrama.love/", "https://onlykdrama.com/"],
    "mkvdrama": ["https://mkvdrama.net/", "https://mkvdrama.org/"],
    "dramaday": ["https://dramaday.me/"],
    "onetouchtv": ["https://onetouchtv.xyz/", "https://api.onetouchtv.xyz/api/v1/series?page=1"],
    "dramadex": ["https://www.dramadex.com/", "https://dramadex.tv/"],
    "dramacool": ["https://dramacool.pa/", "https://dramacool.bg/", "https://dramacool.com.tr/", "https://dramacool.sr/"],
    "asianload": ["https://asianload.cc/", "https://asianload.org/", "https://asianload.to/"],
    "goplay": ["https://goplay.pw/", "https://goplay.su/", "https://goplay.ml/"],
}

def summarize_html(html: str, base_url: str) -> dict:
    soup = BeautifulSoup(html, "html.parser")
    title = soup.title.text.strip()[:80] if soup.title else ""
    low = html.lower()
    is_cf = any(k in low for k in ["just a moment...", "cf-turnstile", "checking your browser", "attention required"])
    # Check common anime/drama card selectors
    counts = {}
    for sel in [
        "article.bs", ".bsx", ".listupd article", ".post-item", ".film-item",
        ".movie-item", ".drama-item", ".entry", "li.video-block", ".box-item",
        "article", ".card", ".item", ".eplister ul li", ".episode-list a",
    ]:
        c = len(soup.select(sel))
        if c > 0:
            counts[sel] = c
    sample_links = []
    for a in soup.select("a[href]")[:120]:
        href = a.get("href", "")
        txt = re.sub(r"\s+", " ", a.get_text(" ", strip=True))[:60]
        if any(p in href for p in ["/anime/", "/drama/", "/show/", "/series/", "/detail/", "/watch/", "-episode-"]):
            sample_links.append({"href": href, "txt": txt})
            if len(sample_links) >= 5:
                break
    genres = [g.get_text(strip=True) for g in soup.select(".genxed a, .genre a, .filter-genre a, a[href*='/genre/'], a[href*='/genres/']")[:15]]
    genres = list(dict.fromkeys([g for g in genres if g and len(g) < 30]))
    return {
        "title": title,
        "len": len(html),
        "is_cf": is_cf,
        "selectors": counts,
        "sample_links": sample_links,
        "genres": genres[:10],
    }

async def probe_url(client: httpx.AsyncClient, url: str) -> dict:
    try:
        r = await client.get(url, headers=HEADERS, follow_redirects=True, timeout=10.0)
        ct = r.headers.get("content-type", "")
        if "json" in ct or r.text.strip().startswith(("{", "[")):
            try:
                j = r.json()
                keys = list(j.keys())[:8] if isinstance(j, dict) else f"list[{len(j)}]"
                sample = ""
                if isinstance(j, dict) and isinstance(j.get("items"), list) and j["items"]:
                    sample = str(list(j["items"][0].keys())[:8])
                return {"url": url, "final": str(r.url), "status": r.status_code, "json_keys": keys, "sample": sample}
            except Exception:
                pass
        info = summarize_html(r.text, str(r.url))
        info.update({"url": url, "final": str(r.url), "status": r.status_code})
        return info
    except Exception as e:
        return {"url": url, "error": f"{type(e).__name__}: {str(e)[:120]}"}

async def inspect_episode_sample(client: httpx.AsyncClient, series_url: str) -> dict:
    try:
        r = await client.get(series_url, headers=HEADERS, follow_redirects=True, timeout=10.0)
        soup = BeautifulSoup(r.text, "html.parser")
        ep_sels = {}
        for sel in [
            ".eplister ul li a", ".eplister a", ".episodelist a", ".list-episode a",
            ".episode-list a", ".server-list a", "ul.all-episode a", ".all-episode a",
            ".listing.items.lists a", ".video-info-left a", ".episodes a",
        ]:
            els = soup.select(sel)
            if els:
                ep_sels[sel] = [
                    {"href": el.get("href", ""), "txt": re.sub(r"\s+", " ", el.get_text(" ", strip=True))[:60]}
                    for el in els[:4]
                ]
        bad_social = len(soup.select(".eplister a[href*='facebook'], .eplister a[href*='twitter'], .social a, .share a"))
        related = len(soup.select(".listupd .bs, .related .bs, .bixbox .bs, .related-anime a"))
        return {"series_url": series_url, "status": r.status_code, "ep_sels": ep_sels, "social_links": bad_social, "related_count": related}
    except Exception as e:
        return {"series_url": series_url, "error": f"{type(e).__name__}: {str(e)[:100]}"}

async def main():
    results = {"donghua": {}, "drama": {}, "trackers": {}}
    async with httpx.AsyncClient(verify=False) as client:
        for name, urls in DONGHUA_TARGETS.items():
            probes = await asyncio.gather(*(probe_url(client, u) for u in urls))
            ep_info = None
            for pr in probes:
                if pr.get("status") == 200 and pr.get("sample_links"):
                    for sl in pr["sample_links"]:
                        h = sl["href"]
                        if "/anime/" in h and "episode" not in h and h.startswith("http"):
                            ep_info = await inspect_episode_sample(client, h)
                            break
                if ep_info:
                    break
            results["donghua"][name] = {"probes": probes, "ep_sample": ep_info}

        for name, urls in DRAMA_TARGETS.items():
            probes = await asyncio.gather(*(probe_url(client, u) for u in urls))
            results["drama"][name] = {"probes": probes}

        # Tracker APIs
        for tname, turl, method, body in [
            ("comick_top_v1", "https://api.comick.dev/top?type=trending&comic_types=manga,manhwa,manhua", "GET", None),
            ("comick_top_fun", "https://api.comick.fun/top?type=trending", "GET", None),
            ("comick_search", "https://api.comick.dev/v1.0/search?q=solo&limit=5", "GET", None),
            ("comick_search_notrail", "https://api.comick.dev/v1.0/search/?q=solo&limit=5", "GET", None),
            ("anilist_gql", "https://graphql.anilist.co", "POST", {"query": "{ Page(page:1,perPage:5){ media(sort:TRENDING_DESC){ id title{romaji english} } } }"}),
            ("jikan_top", "https://api.jikan.moe/v4/top/anime?limit=5", "GET", None),
            ("kitsu_top", "https://kitsu.io/api/edge/anime?page[limit]=5&sort=popularityRank", "GET", None),
            ("shikimori_top", "https://shikimori.one/api/animes?limit=5&order=popularity", "GET", None),
        ]:
            try:
                if method == "POST":
                    r = await client.post(turl, json=body, headers={**HEADERS, "Content-Type": "application/json", "Accept": "application/json"}, timeout=12.0)
                else:
                    r = await client.get(turl, headers={**HEADERS, "Accept": "application/json"}, timeout=12.0)
                results["trackers"][tname] = {"status": r.status_code, "len": len(r.text), "snippet": r.text[:220]}
            except Exception as e:
                results["trackers"][tname] = {"error": f"{type(e).__name__}: {str(e)[:120]}"}

    out = Path("/home/avanonex/Downloads/nm/yomitsu-parsers/v33_live_inspection.json")
    out.write_text(json.dumps(results, indent=2), encoding="utf-8")
    print(f"Wrote {out}")
    print("\n=== DONGHUA SUMMARY ===")
    for k, v in results["donghua"].items():
        p0 = v["probes"][0]
        print(f"  {k}: status={p0.get('status')} cf={p0.get('is_cf')} final={p0.get('final', p0.get('error'))} sels={p0.get('selectors')} ep_sels={list((v.get('ep_sample') or {}).get('ep_sels', {}).keys())}")
    print("\n=== DRAMA SUMMARY ===")
    for k, v in results["drama"].items():
        best = next((p for p in v["probes"] if p.get("status") == 200 and not p.get("is_cf")), v["probes"][0])
        print(f"  {k}: status={best.get('status')} cf={best.get('is_cf')} final={best.get('final', best.get('error'))} json={best.get('json_keys')} sels={best.get('selectors')}")
    print("\n=== TRACKER APIs ===")
    for k, v in results["trackers"].items():
        print(f"  {k}: status={v.get('status', v.get('error'))} len={v.get('len')} snip={str(v.get('snippet',''))[:90]}")

if __name__ == "__main__":
    asyncio.run(main())
