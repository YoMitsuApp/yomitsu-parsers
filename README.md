# yomitsu-parsers (`io.github.yomitsuapp.parsers`) — `v5.0.0`

Unified pure-Kotlin parser engine for **YoMiTsu v5.0.0 ("Midnight Neko")** across Android, Linux, and standalone JVM, combining 100% of upstream `kotatsu-parsers-redo` comic parsers with custom YoMiTsu **Novel, Anime, Donghua, and Drama** parsers strictly isolated via `MediaDomain`.

## Supported `MediaDomain` Channels
- **`MediaDomain.COMIC`:** 1,200+ upstream comic/manga/manhwa/manhua parsers (default, separated into `General` & `18+`).
- **`MediaDomain.NOVEL`:** `SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy` (strictly isolated to Novel Reader).
- **`MediaDomain.DONGHUA`:** `AnimeXin`, `DonghuaStream`, `DonghuaWorld`, `LuciferDonghua`.
- **`MediaDomain.ANIME`:** `AniList Anime`, `HiAnime`.
- **`MediaDomain.DRAMA`:** `DramaCool`, `KissKH`, `AsianC`, `MyAsianTV`, `DramaHQ`.

## Automated 6-Hour Upstream Parser Sync
[`.github/workflows/sync-upstream-parsers.yml`](.github/workflows/sync-upstream-parsers.yml) runs every 6 hours (and on manual `workflow_dispatch`):
1. Pulls updates from `Kotatsu-Redo/kotatsu-parsers-redo`.
2. Rewrites `org.koitharu.kotatsu.parsers` → `io.github.yomitsuapp.parsers`.
3. Strictly preserves all custom YoMiTsu parsers under `site/yomitsu/`.
4. Runs `./gradlew test checkParsersBundle jar` and publishes `yomitsu-parsers-bundle.jar` for in-app OTA auto-updates.

## Build & Verify
```bash
./gradlew checkParsersApi checkParsersBundle jar \
  test --tests "io.github.yomitsuapp.parsers.ParsersBundleTest" \
       --tests "io.github.yomitsuapp.parsers.YoMiTsuMediaDomainTest" \
  publishToMavenLocal
```

## Links & License
- **App:** [YoMitsuApp/YoMiTsu](https://github.com/YoMitsuApp/YoMiTsu)
- **Discussion:** [YoMitsuApp/yomitsu-discussion](https://github.com/YoMitsuApp/yomitsu-discussion)
- **Telegram Community:** [Join YoMiTsu Telegram](https://t.me/+QL-ESawMITQ0M2I1)
- **Creator:** [OneShadowAK](https://oneshadowak.github.io)
- Licensed under **GNU General Public License v3.0 (GPL-3.0)**.
