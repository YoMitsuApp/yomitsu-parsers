<div align="center">
  <img src="https://raw.githubusercontent.com/YoMitsuApp/.github/main/assets/yomitsu_logo.png" width="112" height="112" alt="YoMiTsu Logo" />
  <h1>yomitsu-parsers — <code>v5.0.7</code></h1>
  <h3><code>io.github.yomitsuapp.parsers</code></h3>
  <p>Unified pure-Kotlin parser engine powering <b>YoMiTsu v5.0.7</b> across Android, JVM &amp; upcoming <b>Kotlin Multiplatform</b> builds. By <b>Amit Kushwaha</b>.</p>

  <p>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/download/v5.0.7/YoMiTsu-android-v5.0.7.apk"><img src="https://img.shields.io/badge/DOWNLOAD-YoMiTsu--android--v5.0.7.apk-8B5CF6?style=for-the-badge&logo=android&logoColor=white" alt="Download v5.0.7 APK" /></a>
    <a href="https://oneshadowak.github.io"><img src="https://img.shields.io/badge/WEBSITE-oneshadowak.github.io-6D28D9?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Website" /></a>
    <a href="https://github.com/sponsors/OneShadowAK"><img src="https://img.shields.io/badge/SPONSOR_ON_GITHUB-OneShadowAK-EC4899?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="Sponsor on GitHub" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases"><img src="https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/YoMitsuApp/.github/main/stats/live-installs.json&style=for-the-badge" alt="Live Device Installs" /></a>
  </p>
  <p>
    <a href="https://github.com/YoMitsuApp/YoMiTsu"><img src="https://img.shields.io/badge/APP_REPO-YoMiTsu-7C3AED?style=for-the-badge&logo=kotlin&logoColor=white" alt="YoMiTsu Repo" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/issues/new"><img src="https://img.shields.io/badge/REPORT_SOURCE-NEW_ISSUE-F5C542?style=for-the-badge&logo=github&logoColor=07060E" alt="Report Broken Source" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/issues/new"><img src="https://img.shields.io/badge/REPORT_BUG-YoMiTsu-EF4444?style=for-the-badge&logo=github&logoColor=white" alt="Report App Bug" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/tag/v5.0.7"><img src="https://img.shields.io/badge/RELEASES-v5.0.7-10B981?style=for-the-badge&logo=github&logoColor=white" alt="Releases" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/blob/main/LICENSE"><img src="https://img.shields.io/badge/LICENSE-GPL--3.0-10B981?style=for-the-badge" alt="GPL-3.0" /></a>
  </p>
</div>

---

## About

<b>yomitsu-parsers</b> delivers 1,200+ isolated pure-Kotlin parsers across five strict `MediaDomain` channels (`COMIC`, `NOVEL`, `ANIME`, `DONGHUA`, `DRAMA`) with real website `<option>` server labels, protocol-relative embed normalization, hardened CI/CD, and automatic routing of broken-source reports from YoMiTsu's in-app reporter.

<p>
  <a href="https://github.com/topics/android"><img src="https://img.shields.io/badge/android-2563EB?style=for-the-badge" alt="android" /></a>
  <a href="https://github.com/topics/kotlin"><img src="https://img.shields.io/badge/kotlin-2563EB?style=for-the-badge" alt="kotlin" /></a>
  <a href="https://github.com/topics/kotlin-multiplatform"><img src="https://img.shields.io/badge/kotlin--multiplatform-2563EB?style=for-the-badge" alt="kotlin-multiplatform" /></a>
  <a href="https://github.com/topics/manga-reader"><img src="https://img.shields.io/badge/manga--reader-2563EB?style=for-the-badge" alt="manga-reader" /></a>
  <a href="https://github.com/topics/novel-reader"><img src="https://img.shields.io/badge/novel--reader-2563EB?style=for-the-badge" alt="novel-reader" /></a>
  <a href="https://github.com/topics/anime-streaming"><img src="https://img.shields.io/badge/anime--streaming-2563EB?style=for-the-badge" alt="anime-streaming" /></a>
  <a href="https://github.com/topics/donghua"><img src="https://img.shields.io/badge/donghua-2563EB?style=for-the-badge" alt="donghua" /></a>
  <a href="https://github.com/topics/yomitsu"><img src="https://img.shields.io/badge/yomitsu-2563EB?style=for-the-badge" alt="yomitsu" /></a>
</p>

---

## Supported `MediaDomain` Channels

| Domain | Active Sources |
| :--- | :--- |
| **`MediaDomain.COMIC`** | 1,000+ upstream comic/manga/manhwa/manhua parsers (split into `General` &amp; `18+`). |
| **`MediaDomain.NOVEL`** | `SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy` |
| **`MediaDomain.DONGHUA`** | `AnimeXin`, `DonghuaStream`, `Donghua4K`, `AnimeKhor`, `LMAnime`, `ChikiAnimation`, `Anime4i`, `MyDonghua`, `NarulDonghua`, `WowTopix`, `DonghuaWorld`, `LuciferDonghua`, `DonghuaNation` |
| **`MediaDomain.ANIME`** | `AniList Anime`, `HiAnime`, `AnimeCube`, `AnimeKill`, `AnimeLoads` |
| **`MediaDomain.DRAMA`** | `KissKH`, `DramaCool`, `AsianC`, `AsianLoad`, `DramaNice`, `KissAsia`, `KissBae`, `KShow123`, `OneTouchTV`, `OnlyKDrama`, `DramaDex`, `DramaHQ`, `MKVDrama`, `DramaDay` |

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
  <a href="https://github.com/KotatsuApp/Kotatsu"><img src="https://img.shields.io/badge/KOTATSU-GITHUB-181717?style=for-the-badge&logo=github&logoColor=white" alt="Kotatsu" /></a>
  <a href="https://github.com/kotatsu-redo/Kotatsu-Redo"><img src="https://img.shields.io/badge/KOTATSU--REDO-GITHUB-6D28D9?style=for-the-badge&logo=github&logoColor=white" alt="Kotatsu-Redo" /></a>
  <a href="https://github.com/mihonapp/mihon"><img src="https://img.shields.io/badge/MIHON-GITHUB-2563EB?style=for-the-badge&logo=github&logoColor=white" alt="Mihon" /></a>
  <a href="https://github.com/recloudstream/cloudstream"><img src="https://img.shields.io/badge/CLOUDSTREAM-GITHUB-9333EA?style=for-the-badge&logo=github&logoColor=white" alt="CloudStream" /></a>
  <a href="https://t.me/+QL-ESawMITQ0M2I1"><img src="https://img.shields.io/badge/TELEGRAM-COMMUNITY-2AABEE?style=for-the-badge&logo=telegram&logoColor=white" alt="Telegram Community" /></a>
  <a href="https://github.com/sponsors/OneShadowAK"><img src="https://img.shields.io/badge/SPONSOR-OneShadowAK-EC4899?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="Sponsor" /></a>
</p>
