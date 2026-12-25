# yomitsu-parsers

Decoupled OTA hot-updatable source definitions (`sources_bundle.json`) and live health telemetry for **YoMiTsu v3.0.0**.

## 📖 Full Directory: [**SOURCES.md (243 Sources)**](SOURCES.md)

- **Bundle Version:** `3.0.0` (`2026-12-25T13:31:54.893847+00:00`)
- **Live:** 148 | **Slow/Audited:** 40 | **Verify (Challenge):** 32 | **Offline:** 23
- **Content Visible:** 153/243
- **Repaired via Mirror Failover:** 11

## Breakdown by Media World

| World | Count | Live | Slow | Verify | Offline |
| :--- | ---: | ---: | ---: | ---: | ---: |
| Novel World | 29 | 19 | 5 | 4 | 1 |
| Comic World — General | 87 | 46 | 19 | 12 | 10 |
| Comic World — 18+ | 36 | 21 | 4 | 7 | 4 |
| Anime World | 3 | 3 | 0 | 0 | 0 |
| Donghua World | 14 | 10 | 1 | 0 | 3 |
| Drama World | 17 | 11 | 2 | 4 | 0 |
| Anime / Stream — 18+ | 51 | 35 | 7 | 4 | 5 |
| Video & Creator Feeds | 6 | 3 | 2 | 1 | 0 |

## OTA Manifest Schema

Each entry in `sources_bundle.json` carries:
- `id`, `name`, `world`, `media_type`, `is_adult`, `engine`
- Ordered `mirrors` failover list (`browse_url`, `latest_url`, `search_url_template`)
- `headers` (`Referer`, `Origin`, `Accept-Language`)
- `schema` (semantic infobox, accordion/AJAX TOC, reader/video selectors)
- `telemetry` (`status`, `http_status`, `latency_ms`, `total_titles`, `content_visible`, `repair_note`)

## Regenerating & Auditing

```bash
python3 scripts/audit_sources.py
python3 scripts/generate_sources_catalog.py
```

## DMCA & Source Takedown Requests

Email `yomitsu.app@gmail.com` with the source ID to disable or remove an entry.
