<div align="center">
  <h1>yomitsu-parsers — <code>v5.0.6</code></h1>
  <h3><code>io.github.yomitsuapp.parsers</code></h3>
  <p>Unified pure-Kotlin parser engine powering <b>YoMiTsu v5.0.6</b> across Android, JVM, and upcoming <b>Kotlin Multiplatform</b> desktop &amp; iOS builds. By <b>Amit Kushwaha</b>.</p>
  <p>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/download/v5.0.6/YoMiTsu-android-v5.0.6.apk"><img src="https://img.shields.io/badge/Download-YoMiTsu--android--v5.0.6.apk-8B5CF6?style=for-the-badge&logo=android&logoColor=white" alt="Download YoMiTsu-android-v5.0.6.apk" /></a>
    <a href="https://oneshadowak.github.io"><img src="https://img.shields.io/badge/Official%20Website-oneshadowak.github.io-6D28D9?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Official Website" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu"><img src="https://img.shields.io/badge/YoMiTsu%20App%20Repo-Kotlin-7C3AED?style=for-the-badge&logo=kotlin&logoColor=white" alt="YoMiTsu App Repo" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers"><img src="https://img.shields.io/badge/YoMiTsu%20Parsers%20Repo-Source-A855F7?style=for-the-badge&logo=github&logoColor=white" alt="YoMiTsu Parsers Repo" /></a>
    <a href="https://github.com/YoMitsuApp/yomitsu-parsers/issues/new"><img src="https://img.shields.io/badge/Report%20Broken%20Source-New%20Issue-F5C542?style=for-the-badge&logo=github&logoColor=07060E" alt="Report Broken Source" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/issues/new"><img src="https://img.shields.io/badge/Report%20App%20Bug-YoMiTsu-EF4444?style=for-the-badge&logo=github&logoColor=white" alt="Report App Bug" /></a>
    <a href="https://github.com/YoMitsuApp/YoMiTsu/releases"><img src="https://img.shields.io/badge/Releases%20%26%20Changelog-v5.0.6-10B981?style=for-the-badge&logo=github&logoColor=white" alt="Releases & Changelog" /></a>
  </p>
</div>

---

## Supported `MediaDomain` Channels

| Domain | Active Sources |
| :--- | :--- |
| **`MediaDomain.COMIC`** | 1,000+ upstream comic/manga/manhwa/manhua parsers (split into `General` & `18+`). |
| **`MediaDomain.NOVEL`** | `SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy` |
| **`MediaDomain.DONGHUA`** | `AnimeXin`, `DonghuaStream`, `Donghua4K`, `AnimeKhor`, `LMAnime`, `ChikiAnimation`, `Anime4i`, `MyDonghua`, `NarulDonghua`, `WowTopix`, `DonghuaWorld`, `LuciferDonghua`, `DonghuaNation` |
| **`MediaDomain.ANIME`** | `AniList Anime`, `HiAnime`, `AnimeCube`, `AnimeKill`, `AnimeLoads` |
| **`MediaDomain.DRAMA`** | `KissKH`, `DramaCool`, `AsianC`, `AsianLoad`, `DramaNice`, `KissAsia`, `KissBae`, `KShow123`, `OneTouchTV`, `OnlyKDrama`, `DramaDex`, `DramaHQ`, `MKVDrama`, `DramaDay` |

---

## Features & CI (`v5.0.6`)

| Feature | Details |
| :--- | :--- |
| **In-App Broken-Source Routing** | Receives structured diagnostic reports and masked auto-screenshots directly from YoMiTsu's in-place `ReportIssueBottomSheet`. |
| **Real Website `<option>` Server Labels** | Preserves exact embed mirror names (e.g., `Hardsub English Dailymotion AX`, `Hardsub English Ok.ru AX`) via `MangaPage.preview`, inherited by unwrapped `.m3u8`/`.mp4` streams. |
| **Protocol-Relative Embed Normalization** | Automatically normalizes `//ok.ru/videoembed/...` and similar URLs to `https://`. |
| **Hardened CI/CD & Upstream Sync** | `sync-upstream-parsers.yml` enforces `timeout-minutes: 20`, `concurrency: cancel-in-progress: true`, `GIT_TERMINAL_PROMPT=0`, conflict-safe rebase handling, and local `./scripts/verify_ci.sh`. |

```bash
./scripts/verify_ci.sh
```

---

## Upstream Credits & Attribution

| Repository | Role & Inspiration |
| :--- | :--- |
| <a href="https://github.com/KotatsuApp/Kotatsu"><img src="https://img.shields.io/badge/Kotatsu-GitHub-181717?style=for-the-badge&logo=github&logoColor=white" alt="Kotatsu" /></a> | Core Kotlin parser contract and comic architecture. |
| <a href="https://github.com/kotatsu-redo/Kotatsu-Redo"><img src="https://img.shields.io/badge/Kotatsu--Redo-GitHub-6D28D9?style=for-the-badge&logo=github&logoColor=white" alt="Kotatsu-Redo" /></a> | Maintained upstream comic parsers and API conventions. |
| <a href="https://github.com/mihonapp/mihon"><img src="https://img.shields.io/badge/Mihon-GitHub-2563EB?style=for-the-badge&logo=github&logoColor=white" alt="Mihon" /></a> | Modular source catalog paradigm. |
| <a href="https://github.com/tachiyomiorg/tachiyomi"><img src="https://img.shields.io/badge/Tachiyomi-GitHub-1E293B?style=for-the-badge&logo=github&logoColor=white" alt="Tachiyomi" /></a> | Foundational open-source extension ecosystem heritage. |
| <a href="https://github.com/aniyomiorg/aniyomi"><img src="https://img.shields.io/badge/Aniyomi-GitHub-7C3AED?style=for-the-badge&logo=github&logoColor=white" alt="Aniyomi" /></a> | Multi-media anime & video source concepts. |
| <a href="https://github.com/recloudstream/cloudstream"><img src="https://img.shields.io/badge/CloudStream-GitHub-9333EA?style=for-the-badge&logo=github&logoColor=white" alt="CloudStream" /></a> | Video server extractor concepts and mirror labels. |
| <a href="https://github.com/androidx/media"><img src="https://img.shields.io/badge/AndroidX%20Media3-GitHub-3DDC84?style=for-the-badge&logo=android&logoColor=07060E" alt="AndroidX Media3" /></a> | Native stream playback integration target. |
| <a href="https://gitlab.com/trixnity/trixnity"><img src="https://img.shields.io/badge/Trixnity-GitLab-FC6D26?style=for-the-badge&logo=gitlab&logoColor=white" alt="Trixnity" /></a> | Kotlin-native Matrix ecosystem inspiration in YoMiTsu. |

---

<p>
  <a href="https://oneshadowak.github.io"><img src="https://img.shields.io/badge/Developer-Amit%20Kushwaha-8B5CF6?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Amit Kushwaha" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-10B981?style=for-the-badge" alt="GPL-3.0" /></a>
</p>
