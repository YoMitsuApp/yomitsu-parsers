# YoMiTsu Parsers (`yomitsu-parsers`)

Unified native Kotlin parser library powering **YoMiTsu v4.0.0** across all 5 media panels (**Comics**, **Novels**, **Anime**, **Donghua**, and **Dramas**), based on GPL-3.0 upstream parsers with first-class `MediaDomain` classification.

- **Main App:** https://github.com/YoMitsuApp/YoMiTsu
- **Community Telegram:** https://t.me/+QL-ESawMITQ0M2I1
- **License:** GPL-3.0 (`LICENSE`)

## Media Domains (`MediaDomain`)
- **`COMIC`**: All 1,200+ upstream manga, manhwa, manhua, and comic sources default to `MediaDomain.COMIC`.
- **`NOVEL`**: Native `TextChapters` parsers (`SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy`, plus upstream `NovelPing`, `NovelArchive`, `We Tried TLS`).
- **`ANIME`**: `AniList Anime` (GraphQL), `HiAnime`.
- **`DONGHUA`**: `AnimeXin`, `DonghuaStream`, `DonghuaWorld` (JSON API), `LuciferDonghua`.
- **`DRAMA`**: `DramaCool`, `KissKH`, `AsianC`, `MyAsianTV`, `DramaHQ`.
