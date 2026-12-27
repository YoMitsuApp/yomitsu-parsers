# yomitsu-parsers (`io.github.yomitsuapp.parsers`) — `v5.0.5`

Unified pure-Kotlin parser engine for **YoMiTsu v5.0.5** across Android, JVM, and upcoming **Kotlin Multiplatform (Windows, Linux, macOS, iOS/iPad)** builds. Combines upstream `kotatsu-parsers-redo` comic sources with custom `MediaDomain`-isolated **Novel, Anime, Donghua, and Drama** parsers.

<p align="left">
  <a href="https://github.com/YoMitsuApp/YoMiTsu/releases/download/v5.0.5/YoMiTsu-android-v5.0.5.apk"><img src="https://img.shields.io/badge/Download-YoMiTsu--android--v5.0.5.apk-22D3EE?style=for-the-badge&logo=android&logoColor=05060B" alt="Download APK" /></a>
  <a href="https://oneshadowak.github.io"><img src="https://img.shields.io/badge/Official%20Website-oneshadowak.github.io-8B5CF6?style=for-the-badge" alt="Website" /></a>
  <a href="https://github.com/YoMitsuApp/yomitsu-parsers/issues/new"><img src="https://img.shields.io/badge/Report%20Broken%20Source-Issues-F97316?style=for-the-badge" alt="Report Broken Source" /></a>
</p>

## Supported `MediaDomain` Channels
- **`MediaDomain.COMIC`:** 1,000+ upstream comic/manga/manhwa/manhua parsers (split into `General` & `18+`).
- **`MediaDomain.NOVEL`:** `SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy`.
- **`MediaDomain.DONGHUA`:** `AnimeXin`, `DonghuaStream`, `Donghua4K`, `AnimeKhor`, `LMAnime`, `ChikiAnimation`, `Anime4i`, `MyDonghua`, `NarulDonghua`, `WowTopix`, `DonghuaWorld`, `LuciferDonghua`, `DonghuaNation`.
- **`MediaDomain.ANIME`:** `AniList Anime`, `HiAnime`, `AnimeCube`, `AnimeKill`, `AnimeLoads`.
- **`MediaDomain.DRAMA`:** `KissKH`, `DramaCool`, `AsianC`, `AsianLoad`, `DramaNice`, `KissAsia`, `KissBae`, `KShow123`, `OneTouchTV`, `OnlyKDrama`, `DramaDex`, `DramaHQ`, `MKVDrama`, `DramaDay`.

## Features (`v5.0.5`)
- **Real Website `<option>` Server Labels:** Preserves exact embed mirror names (e.g., `Hardsub English Dailymotion AX`, `Hardsub Indonesia Odysee AX`, `Hardsub English Ok.ru AX`) via `MangaPage.preview`, inherited by unwrapped `.m3u8`/`.mp4` streams.
- **Protocol-Relative Embed Support:** Normalizes `//ok.ru/videoembed/...` and similar URLs to `https://`.
- **Hardened CI/CD:** `sync-upstream-parsers.yml` now enforces `timeout-minutes: 20`, `concurrency: cancel-in-progress: true`, `GIT_TERMINAL_PROMPT=0`, and conflict-safe rebase handling.

## Build & Local CI Verify
```bash
./scripts/verify_ci.sh
```

## Upstream Credits & License
Built with credit to **[Kotatsu](https://github.com/KotatsuApp/Kotatsu)**, **[Kotatsu-Redo](https://github.com/kotatsu-redo/Kotatsu-Redo)**, **[Mihon](https://github.com/mihonapp/mihon)**, **[Tachiyomi](https://github.com/tachiyomiorg/tachiyomi)**, **[Aniyomi](https://github.com/aniyomiorg/aniyomi)**, and **[CloudStream](https://github.com/recloudstream/cloudstream)**.

- **Developer:** **Amit Kushwaha** ([`oneshadowak.github.io`](https://oneshadowak.github.io))
- **App Repo:** [YoMitsuApp/YoMiTsu](https://github.com/YoMitsuApp/YoMiTsu)
- **License:** **GNU General Public License v3.0 (GPL-3.0)**
