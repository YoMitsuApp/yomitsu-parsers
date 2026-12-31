<div align="center">
  <img src="https://raw.githubusercontent.com/YoMitsuApp/.github/main/assets/yomitsu-app-logo.png" width="112" height="112" alt="YoMiTsu Digital Neko App Logo" />
  <h1>yomitsu-parsers — <code>v5.3.7</code></h1>
  <h3><code>io.github.yomitsuapp.parsers</code></h3>
  <p>Unified pure-Kotlin parser engine powering <b>YoMiTsu v5.3.7</b> (<b>1,513 sources</b>) across Android, JVM &amp; <b>Kotlin Multiplatform</b> builds. By <b>Amit Kushwaha</b>.</p>

  <p>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/download/v5.3.7/YoMiTsu-android-v5.3.7.apk"><img src="https://img.shields.io/badge/download-YoMiTsu--android--v5.3.7.apk-6e56cf?style=flat&logo=android&logoColor=white&labelColor=555555" alt="Download v5.3.7 APK" /></a>
    <a href="https://yomitsuapp.github.io/"><img src="https://img.shields.io/badge/website-yomitsuapp.github.io-6e56cf?style=flat&logo=googlechrome&logoColor=white&labelColor=555555" alt="Website" /></a>
    <a href="https://github.com/sponsors/OneShadowAK"><img src="https://img.shields.io/badge/sponsor-OneShadowAK-b85d8e?style=flat&logo=githubsponsors&logoColor=white&labelColor=555555" alt="Sponsor on GitHub" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases"><img src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/YoMitsuApp/.github/main/stats/live-installs.json&style=flat" alt="Live Device Installs" /></a>
  </p>
  <p>
    <a href="https://github.com/YoMitsuApp/YoMiTsu"><img src="https://img.shields.io/badge/app repo-YoMiTsu-6e56cf?style=flat&logo=kotlin&logoColor=white&labelColor=555555" alt="YoMiTsu Repo" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/issues/new"><img src="https://img.shields.io/badge/report source-new%20issue-d97706?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Report Broken Source" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/issues/new"><img src="https://img.shields.io/badge/report bug-YoMiTsu-c96a2b?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Report App Bug" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/tag/v5.3.7"><img src="https://img.shields.io/badge/releases-v5.3.7-3fb950?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Releases" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/blob/main/SOURCES_V5_3_7.md"><img src="https://img.shields.io/badge/sources-1%2C498%20indexed-2563eb?style=flat&labelColor=555555" alt="Complete Source Index" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/blob/main/LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-3fb950?style=flat&labelColor=555555" alt="GPL-3.0" /></a>
  </p>
</div>

---

## About

<b>yomitsu-parsers</b> delivers <b>1,513</b> isolated pure-Kotlin parsers (plus unlimited user-added `CUSTOM_*` websites via `UniversalSiteProfiler` + `UniversalMediaParser`) across strict `MediaDomain` channels (`COMIC`, `NOVEL`, `ONE_NOVEL`, `ANIME`, `DONGHUA`, `DRAMA`) with a 3-step `SourceHealthCheckBot` (`FIRE` / `DARK_FIRE`), real website `<option>` server labels, `ManhuarmOverlay` inline style extraction, and `Qidian` `/ajax/book/category` + free VIP preview preservation. See the full directory in [`SOURCES_V5_3_7.md`](./SOURCES_V5_3_7.md).

<p>
  <a href="https://github.com/topics/android"><img src="https://img.shields.io/badge/android-3b6ea5?style=flat" alt="android" /></a>
  <a href="https://github.com/topics/kotlin"><img src="https://img.shields.io/badge/kotlin-3b6ea5?style=flat" alt="kotlin" /></a>
  <a href="https://github.com/topics/kotlin-multiplatform"><img src="https://img.shields.io/badge/kotlin--multiplatform-3b6ea5?style=flat&labelColor=555555" alt="kotlin-multiplatform" /></a>
  <a href="https://github.com/topics/manga-reader"><img src="https://img.shields.io/badge/manga--reader-3b6ea5?style=flat&labelColor=555555" alt="manga-reader" /></a>
  <a href="https://github.com/topics/novel-reader"><img src="https://img.shields.io/badge/novel--reader-3b6ea5?style=flat&labelColor=555555" alt="novel-reader" /></a>
  <a href="https://github.com/topics/anime-streaming"><img src="https://img.shields.io/badge/anime--streaming-3b6ea5?style=flat&labelColor=555555" alt="anime-streaming" /></a>
  <a href="https://github.com/topics/donghua"><img src="https://img.shields.io/badge/donghua-3b6ea5?style=flat" alt="donghua" /></a>
  <a href="https://github.com/topics/yomitsu"><img src="https://img.shields.io/badge/yomitsu-3b6ea5?style=flat" alt="yomitsu" /></a>
</p>

---

## Supported `MediaDomain` Channels

| Domain | Active Sources |
| :--- | :--- |
| **`MediaDomain.COMIC`** | **1,389** comic/manga/manhwa/manhua parsers (including `MangaDex`, `Manhuarm`, `AsuraComic`, `ComicK`, `MangaPlus`, `MangaBat`, etc. — full list in [`SOURCES_V5_3_7.md`](./SOURCES_V5_3_7.md)). |
| **`ONE_NOVEL`** | **1** (`Qidian` — `/ajax/book/category` full TOC, SSR + DOM + free VIP preview text preservation). |
| **`MediaDomain.NOVEL`** | **51** web novel parsers (including `Wuxia.click`, `RoyalRoad`, `NovelFire`, `NovelFull`, `SonicMTL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy`, etc.). |
| **`MediaDomain.DONGHUA`** | **8** donghua parsers (`AnimeXin`, `DonghuaStream`, `Donghua4K`, `AnimeKhor`, `LMAnime`, `MyDonghua`, `LuciferDonghua`, `DonghuaNation`, etc.). |
| **`MediaDomain.ANIME`** | **29** anime parsers (including `AniZone`, `HiAnime`, `AniList Anime`, `2DHive`, `Kuroko`, etc.). |
| **`MediaDomain.DRAMA`** | **20** drama parsers (`AsiaFlix`, `KissKH`, `DramaCool`, `MyAsianTV`, `OneTouchTV`, `DramaDay`, `MKVDrama`, etc.). |

---

## Features &amp; Local CI

```bash
./scripts/verify_ci.sh
```

| Feature | Details |
| :--- | :--- |
| **In-App Broken-Source Routing** | Receives structured diagnostic reports &amp; masked auto-screenshots directly from YoMiTsu's `ReportIssueBottomSheet` and mirrors alerts to Telegram `#broken-sources`. |
| **Real Website `<option>` Server Labels** | Preserves exact embed mirror names via `MangaPage.preview`, inherited by unwrapped `.m3u8`/`.mp4` streams. |
| **Protocol-Relative Embed Normalization** | Automatically normalizes `//ok.ru/videoembed/...` and similar URLs to `https://`. |
| **Hardened CI/CD &amp; Upstream Sync** | `sync-upstream-parsers.yml` enforces `timeout-minutes: 20`, `concurrency: cancel-in-progress: true`, `GIT_TERMINAL_PROMPT=0`, conflict-safe rebase handling &amp; local verification. |

---

## Upstream Credits &amp; Community

<p>
  <a href="https://github.com/KotatsuApp/Kotatsu"><img src="https://img.shields.io/badge/kotatsu-GitHub-475569?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Kotatsu" /></a>
  <a href="https://github.com/kotatsu-redo/Kotatsu-Redo"><img src="https://img.shields.io/badge/kotatsu--redo-GitHub-6e56cf?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Kotatsu-Redo" /></a>
  <a href="https://github.com/mihonapp/mihon"><img src="https://img.shields.io/badge/mihon-GitHub-3b6ea5?style=flat&logo=github&logoColor=white&labelColor=555555" alt="Mihon" /></a>
  <a href="https://github.com/recloudstream/cloudstream"><img src="https://img.shields.io/badge/cloudstream-GitHub-7c6bb8?style=flat&logo=github&logoColor=white&labelColor=555555" alt="CloudStream" /></a>
  <a href="https://t.me/+ZmskPRQo9RFmMTI1"><img src="https://img.shields.io/badge/telegram-community-3b82b6?style=flat&logo=telegram&logoColor=white&labelColor=555555" alt="Telegram Community" /></a>
  <a href="https://github.com/sponsors/OneShadowAK"><img src="https://img.shields.io/badge/sponsor-OneShadowAK-b85d8e?style=flat&logo=githubsponsors&logoColor=white&labelColor=555555" alt="Sponsor" /></a>
</p>
