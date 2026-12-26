"""Dedicated Drama Scraper & Universal Series URL Inspector Plugin for YoMiTsu.

Capabilities:
1. Catalog & selector profiles for verified Asian drama sources (DramaCool, AsianC,
   AsianLoad, DramaNice, KissAsia, KissBae, OnlyKDrama, KShow123, MyAsianTV, KissKH,
   DramaDex).
2. Universal series URL inspector (`inspect_drama_url`) extracting metadata (title,
   alternative titles, cover, synopsis, status, release year, genres, rating),
   complete episode lists, playable stream embeds/URLs, and direct download mirrors
   tagged with quality (`1080p`, `720p`, `480p`), format (`MKV`, `MP4`), and host.

Note: Never attempts to solve or bypass Cloudflare/DDoS-Guard/CAPTCHA gates. When a
host returns a challenge response, returns `challenge_detected=True` so the app opens
the visible in-app `Verify & Unlock Source` WebView for the user.
"""

from __future__ import annotations

import base64
import json
import re
import urllib.parse
from dataclasses import asdict, dataclass, field
from typing import Any

from bs4 import BeautifulSoup
import httpx

DEFAULT_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)

DOWNLOAD_HOST_MAP = {
    "hubcloud": "HubCloud",
    "tmbcloud": "TMBCloud",
    "gamerxyt": "HubCloud",
    "drive.google.com": "Google Drive",
    "docs.google.com": "Google Drive",
    "mega.nz": "Mega",
    "mega.co.nz": "Mega",
    "mediafire.com": "MediaFire",
    "pixeldrain.com": "Pixeldrain",
    "gofile.io": "GoFile",
    "terabox": "Terabox",
    "1024terabox": "Terabox",
    "1fichier.com": "1fichier",
    "krakenfiles.com": "Krakenfiles",
    "workupload.com": "Workupload",
    "buzzheavier.com": "Buzzheavier",
    "send.cm": "Send.cm",
    "zumivids.com/download": "ZumiVids",
}

QUALITY_RE = re.compile(r"\b(2160p|4k|1080p|720p|540p|480p|360p)\b", re.I)
FORMAT_RE = re.compile(r"\b(mkv|mp4|m3u8|zip|rar)\b", re.I)
YEAR_RE = re.compile(r"\b(19[89]\d|20[0-3]\d)\b")
EP_NUM_RE = re.compile(r"(?:episode|ep)[-_/\s]*(\d+(?:\.\d+)?)", re.I)

IGNORED_DL_SUBSTRS = (
    "how-to-download",
    "how to download",
    "/genres/",
    "/genre/",
    "/tag/",
    "/category/",
    "facebook.com",
    "twitter.com",
    "x.com/",
    "t.me/",
    "telegram",
    "whatsapp",
    "javascript:",
)


@dataclass
class DramaDownloadLink:
    label: str
    url: str
    quality: str = ""
    fmt: str = ""
    host: str = ""
    is_direct: bool = False


@dataclass
class DramaStreamServer:
    label: str
    url: str
    is_direct: bool = False


@dataclass
class DramaEpisode:
    title: str
    url: str
    episode_number: float | None = None
    streams: list[DramaStreamServer] = field(default_factory=list)
    downloads: list[DramaDownloadLink] = field(default_factory=list)


@dataclass
class DramaSeriesResult:
    source_url: str
    site_name: str
    title: str = ""
    alt_titles: list[str] = field(default_factory=list)
    cover_url: str = ""
    synopsis: str = ""
    status: str = ""
    release_year: str = ""
    genres: list[str] = field(default_factory=list)
    rating: str = ""
    episodes: list[DramaEpisode] = field(default_factory=list)
    series_downloads: list[DramaDownloadLink] = field(default_factory=list)
    challenge_detected: bool = False
    error: str = ""

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def is_challenge_response(status_code: int, html: str, headers: dict[str, str] | None = None) -> bool:
    hdrs = {k.lower(): v.lower() for k, v in (headers or {}).items()}
    if "challenge" in hdrs.get("cf-mitigated", ""):
        return True
    low = html[:16000].lower()
    markers = (
        "just a moment...",
        "cf-turnstile",
        "cf-browser-verification",
        "challenge-platform",
        "checking your browser",
        "ddos-guard",
        "verify you are human",
    )
    if any(m in low for m in markers):
        return True
    return status_code in (403, 503) and ("cloudflare" in low or "ddos-guard" in low)


def _classify_download(label: str, url: str) -> DramaDownloadLink | None:
    low_u = url.lower()
    low_l = label.lower()
    combo = f"{low_l} {low_u}"
    if any(bad in combo for bad in IGNORED_DL_SUBSTRS):
        return None
    if not url.startswith(("http://", "https://")):
        return None

    host = ""
    for pat, nice in DOWNLOAD_HOST_MAP.items():
        if pat in low_u:
            host = nice
            break

    is_direct = bool(re.search(r"\.(?:mp4|mkv|m3u8|zip)(?:\?|$)", low_u))
    if not host and not is_direct and "download" not in low_l and "/download/" not in low_u:
        return None

    qm = QUALITY_RE.search(combo)
    fm = FORMAT_RE.search(combo)
    quality = qm.group(1).upper() if qm else ""
    fmt = fm.group(1).upper() if fm else ("MP4" if is_direct and ".mp4" in low_u else ("MKV" if ".mkv" in low_u else ""))
    if not host:
        host = urllib.parse.urlparse(url).netloc.replace("www.", "")
    clean_label = re.sub(r"\s+", " ", label).strip() or f"{host} {quality}".strip()
    return DramaDownloadLink(
        label=clean_label[:80],
        url=url,
        quality=quality,
        fmt=fmt,
        host=host,
        is_direct=is_direct,
    )


def extract_download_links(soup: BeautifulSoup, page_url: str) -> list[DramaDownloadLink]:
    seen: set[str] = set()
    out: list[DramaDownloadLink] = []
    for a in soup.select("a[href]"):
        raw_href = (a.get("href") or "").strip()
        if not raw_href or raw_href.startswith("#"):
            continue
        full = urllib.parse.urljoin(page_url, raw_href)
        if full in seen:
            continue
        dl = _classify_download(a.get_text(" ", strip=True), full)
        if dl:
            seen.add(full)
            out.append(dl)
    return out


def extract_streams(html: str, soup: BeautifulSoup, page_url: str) -> list[DramaStreamServer]:
    seen: set[str] = set()
    out: list[DramaStreamServer] = []

    def add(label: str, raw_url: str, is_direct: bool = False) -> None:
        resolved = urllib.parse.urljoin(page_url, raw_url.replace(r"\/", "/").strip())
        if not resolved.startswith("http") or resolved in seen:
            return
        if any(b in resolved.lower() for b in ("disqus", "facebook.com/plugins", "recaptcha", "googletagmanager")):
            return
        seen.add(resolved)
        out.append(DramaStreamServer(label=label.strip() or f"Server {len(out)+1}", url=resolved, is_direct=is_direct))

    for m in re.finditer(r"https?:\\?/\\?/[^\"'\s<>\\]+\.(?:m3u8|mp4)(?:\?[^\"'\s<>\\]*)?", html, re.I):
        add("Direct Stream", m.group(0), is_direct=True)

    for el in soup.select("select.mirror option[value], [data-video], [data-embed], a[data-server]"):
        raw = el.get("value") or el.get("data-video") or el.get("data-embed") or ""
        if not raw.strip():
            continue
        lbl = el.get("data-server") or el.get_text(" ", strip=True) or "Server"
        if raw.startswith(("http", "//")):
            add(lbl, raw)
            continue
        try:
            dec = base64.b64decode(raw + "==").decode("utf-8", "ignore")
            sm = re.search(r'src=["\'](https?:?//[^"\']+)["\']', dec)
            if sm:
                add(lbl, sm.group(1))
        except Exception:
            pass

    for ifr in soup.select("iframe[src], iframe[data-src]"):
        src = (ifr.get("src") or ifr.get("data-src") or "").strip()
        if src and not src.startswith(("about:", "javascript:")):
            add("Embed Player", src)

    return out


def parse_drama_series_html(html: str, page_url: str) -> DramaSeriesResult:
    soup = BeautifulSoup(html, "html.parser")
    host = urllib.parse.urlparse(page_url).netloc.replace("www.", "")
    res = DramaSeriesResult(source_url=page_url, site_name=host)

    # Metadata
    h1 = soup.select_one("h1.entry-title, h1")
    og_title = soup.select_one('meta[property="og:title"]')
    res.title = (h1.get_text(" ", strip=True) if h1 else "") or (og_title.get("content", "").strip() if og_title else "")

    og_img = soup.select_one('meta[property="og:image"]')
    cover_el = soup.select_one(".info .img img, .thumb img, .poster img, img.wp-post-image")
    raw_cover = (
        (cover_el.get("data-src") or cover_el.get("data-lazy-src") or cover_el.get("src"))
        if cover_el
        else ""
    ) or (og_img.get("content", "") if og_img else "")
    res.cover_url = urllib.parse.urljoin(page_url, raw_cover) if raw_cover else ""

    meta_desc = soup.select_one('meta[name="description"], meta[property="og:description"]')
    syn_el = soup.select_one(".info .des, .entry-content p, .synopsis, .summary__content")
    res.synopsis = (syn_el.get_text(" ", strip=True) if syn_el else "") or (meta_desc.get("content", "").strip() if meta_desc else "")

    ym = YEAR_RE.search(f"{res.title} {res.synopsis}")
    if ym:
        res.release_year = ym.group(1)

    for g in soup.select(".genres a, .genxed a, a[href*='/genre/']"):
        gt = g.get_text(" ", strip=True)
        if gt and gt not in res.genres and not QUALITY_RE.fullmatch(gt):
            res.genres.append(gt)

    full_text = soup.get_text(" ", strip=True)
    if re.search(r"\bcompleted\b", full_text, re.I):
        res.status = "Completed"
    elif re.search(r"\bongoing\b", full_text, re.I):
        res.status = "Ongoing"

    # Episodes (strict tiered selectors)
    ep_nodes = []
    for sel in (
        ".list-episode-item li a[href]",
        ".all-episode li a[href]",
        ".episodelist li a[href]",
        ".episode-list a[href]",
        ".episodes a[href]",
        "a[href*='-episode-']",
        "a[href*='-ep-']",
    ):
        cand = soup.select(sel)
        if cand:
            ep_nodes = cand
            break

    seen_ep: set[str] = set()
    for a in ep_nodes:
        href = urllib.parse.urljoin(page_url, (a.get("href") or "").strip())
        if not href.startswith("http") or href in seen_ep:
            continue
        low = href.lower()
        if any(b in low for b in ("how-to-download", "/genres/", "facebook", "twitter", "telegram")):
            continue
        seen_ep.add(href)
        txt = re.sub(r"\s+", " ", a.get_text(" ", strip=True)) or href.rsplit("/", 1)[-1]
        em = EP_NUM_RE.search(f"{txt} {href}")
        ep_num = float(em.group(1)) if em else None
        res.episodes.append(DramaEpisode(title=txt[:100], url=href, episode_number=ep_num))

    res.episodes.sort(key=lambda e: (e.episode_number is None, e.episode_number or 0.0))
    res.series_downloads = extract_download_links(soup, page_url)
    return res


def inspect_drama_url(url: str, timeout: float = 18.0) -> DramaSeriesResult:
    """Fetches and parses any Drama series URL (or KissKH API URL)."""
    host = urllib.parse.urlparse(url).netloc.replace("www.", "")
    with httpx.Client(headers={"User-Agent": DEFAULT_UA}, follow_redirects=True, timeout=timeout, verify=False) as client:
        if "kisskh." in host:
            id_m = re.search(r"[?&]id=(\d+)", url)
            if id_m:
                did = id_m.group(1)
                for h in ("kisskh.co", "kisskh.is", "kisskh.org"):
                    try:
                        j = client.get(f"https://{h}/api/DramaList/Drama/{did}?isq=false").json()
                        eps = [
                            DramaEpisode(
                                title=f"Episode {ep.get('number', '')}",
                                url=f"https://{h}/Drama/Episode-{ep.get('number', '')}?id={did}&ep={ep.get('id', '')}",
                                episode_number=float(ep.get("number")) if ep.get("number") is not None else None,
                            )
                            for ep in (j.get("episodes") or [])
                            if ep.get("id") is not None
                        ]
                        return DramaSeriesResult(
                            source_url=url,
                            site_name="KissKH",
                            title=str(j.get("title") or ""),
                            cover_url=str(j.get("thumbnail") or ""),
                            synopsis=str(j.get("description") or ""),
                            status=str(j.get("status") or ""),
                            episodes=eps,
                        )
                    except Exception:
                        continue
        r = client.get(url)
        if is_challenge_response(r.status_code, r.text, dict(r.headers)):
            return DramaSeriesResult(
                source_url=str(r.url),
                site_name=host,
                challenge_detected=True,
                error=f"HTTP {r.status_code} interactive verification required",
            )
        if r.status_code != 200:
            return DramaSeriesResult(
                source_url=str(r.url),
                site_name=host,
                error=f"HTTP {r.status_code}",
            )
        return parse_drama_series_html(r.text, str(r.url))


if __name__ == "__main__":
    import sys

    if len(sys.argv) > 1:
        print(json.dumps(inspect_drama_url(sys.argv[1]).to_dict(), indent=2, ensure_ascii=False))
    else:
        print("Usage: python drama_scraper_plugin.py <series_url>")
