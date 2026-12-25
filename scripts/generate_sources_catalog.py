#!/usr/bin/env python3
"""
Generates SOURCES.md and refreshes README.md inside `YoMitsuApp/yomitsu-parsers`
from `sources_bundle.json` and `health_report.json`.
"""

from __future__ import annotations

import json
import pathlib
from collections import Counter, defaultdict

WORLD_ORDER = [
    ("novel", "Novel World"),
    ("comic_general", "Comic World — General"),
    ("comic_18plus", "Comic World — 18+"),
    ("anime", "Anime World"),
    ("donghua", "Donghua World"),
    ("drama", "Drama World"),
    ("anime_18plus", "Anime / Stream — 18+"),
    ("video", "Video & Creator Feeds"),
]


def status_badge(src: dict) -> str:
    tel = src.get("telemetry", {})
    st = tel.get("status", "unknown")
    note = tel.get("repair_note", "")
    if note.startswith("Repaired via"):
        return "MIRROR"
    if st == "live":
        return "LIVE"
    if st == "slow":
        return "AUDITED"
    if st == "challenge":
        return "VERIFY"
    return "OFFLINE"


def features_for(src: dict) -> str:
    feats = ["Popular", "Latest"]
    if src.get("search_url_template"):
        feats.append("Search")
    if src.get("engine") == "qidian_ssr":
        feats.append("Auto-EN")
    if src.get("is_adult"):
        feats.append("18+")
    return ", ".join(feats)


def language_for(src: dict) -> str:
    sid = src.get("id", "")
    if sid in ("qidian", "baozimanhua", "godacomic", "bilibili"):
        return "ZH / EN"
    if sid in ("indowebnovel", "sakuranovel", "meionovels", "kiryuu"):
        return "ID"
    return "EN / Multi"


def main() -> None:
    root = pathlib.Path(__file__).resolve().parent.parent
    bundle = json.loads((root / "sources_bundle.json").read_text(encoding="utf-8"))
    sources = bundle["sources"]
    summary = bundle["summary"]

    by_world: dict[str, list[dict]] = defaultdict(list)
    for s in sources:
        by_world[s["world"]].append(s)

    # 1. Generate SOURCES.md
    lines = [
        "# YoMiTsu Live & Bundled Sources Directory",
        "",
        f"Complete searchable directory of all **{len(sources)}** source definitions bundled in [`sources_bundle.json`](sources_bundle.json) for **YoMiTsu v3.0.0**.",
        "",
        f"- **Bundle Version:** `{bundle['bundle_version']}`",
        f"- **Audited At:** `{bundle['generated_at']}`",
        f"- **Summary:** **{summary['live']}** Live • **{summary['slow']}** Slow/Audited • **{summary['challenge']}** Verify • **{summary['offline']}** Offline • **{summary.get('repaired_via_mirror', 0)}** Repaired via Mirror",
        "",
        "> **YoMiTsu One Novel** pulls curated creator originals directly from [`YoMitsuApp/yomitsu-originals`](https://github.com/YoMitsuApp/yomitsu-originals).",
        "",
        "## Quick Jump",
        "",
    ]
    for key, title in WORLD_ORDER:
        if key in by_world:
            anchor = title.lower().replace(" — ", "--").replace(" / ", "-").replace(" ", "-").replace("+", "")
            lines.append(f"- [{title} ({len(by_world[key])})](#{anchor})")

    for key, title in WORLD_ORDER:
        items = sorted(by_world.get(key, []), key=lambda x: x["name"].lower())
        if not items:
            continue
        lines += [
            "",
            f"## {title}",
            "",
            "| Source Name | ID | Language | Base URL / Mirrors | Features | Live Status |",
            "| :--- | :--- | :--- | :--- | :--- | :---: |",
        ]
        for s in items:
            url = s.get("browse_url", "").replace("{p}", "1").replace("{p0}", "0")
            mirror_count = max(len(s.get("mirrors", [])) - 1, 0)
            mirror_note = f" (+{mirror_count} mirror{'s' if mirror_count != 1 else ''})" if mirror_count else ""
            lines.append(
                f"| **{s['name']}** | `{s['id']}` | {language_for(s)} | `{url}`{mirror_note} | {features_for(s)} | `{status_badge(s)}` |"
            )

    (root / "SOURCES.md").write_text("\n".join(lines) + "\n", encoding="utf-8")

    # 2. Refresh README.md
    readme = [
        "# yomitsu-parsers",
        "",
        "Decoupled OTA hot-updatable source definitions (`sources_bundle.json`) and live health telemetry for **YoMiTsu v3.0.0**.",
        "",
        f"## 📖 Full Directory: [**SOURCES.md ({len(sources)} Sources)**](SOURCES.md)",
        "",
        f"- **Bundle Version:** `{bundle['bundle_version']}` (`{bundle['generated_at']}`)",
        f"- **Live:** {summary['live']} | **Slow/Audited:** {summary['slow']} | **Verify (Challenge):** {summary['challenge']} | **Offline:** {summary['offline']}",
        f"- **Content Visible:** {summary['content_visible']}/{len(sources)}",
        f"- **Repaired via Mirror Failover:** {summary.get('repaired_via_mirror', 0)}",
        "",
        "## Breakdown by Media World",
        "",
        "| World | Count | Live | Slow | Verify | Offline |",
        "| :--- | ---: | ---: | ---: | ---: | ---: |",
    ]
    for key, title in WORLD_ORDER:
        ws = by_world.get(key, [])
        if not ws:
            continue
        sc = Counter(x["telemetry"]["status"] for x in ws)
        readme.append(f"| {title} | {len(ws)} | {sc['live']} | {sc['slow']} | {sc['challenge']} | {sc['offline']} |")

    readme += [
        "",
        "## OTA Manifest Schema",
        "",
        "Each entry in `sources_bundle.json` carries:",
        "- `id`, `name`, `world`, `media_type`, `is_adult`, `engine`",
        "- Ordered `mirrors` failover list (`browse_url`, `latest_url`, `search_url_template`)",
        "- `headers` (`Referer`, `Origin`, `Accept-Language`)",
        "- `schema` (semantic infobox, accordion/AJAX TOC, reader/video selectors)",
        "- `telemetry` (`status`, `http_status`, `latency_ms`, `total_titles`, `content_visible`, `repair_note`)",
        "",
        "## Regenerating & Auditing",
        "",
        "```bash",
        "python3 scripts/audit_sources.py",
        "python3 scripts/generate_sources_catalog.py",
        "```",
        "",
        "## DMCA & Source Takedown Requests",
        "",
        "Email `yomitsu.app@gmail.com` with the source ID to disable or remove an entry.",
    ]
    (root / "README.md").write_text("\n".join(readme) + "\n", encoding="utf-8")
    print(f"Generated SOURCES.md ({len(sources)} sources) and refreshed README.md")


if __name__ == "__main__":
    main()
