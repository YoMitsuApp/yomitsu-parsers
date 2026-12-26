# yomitsu-parsers (`io.github.yomitsuapp.parsers`)

Unified pure-Kotlin parser library for **YoMiTsu** (Android, Linux & standalone JVM), combining 100% of upstream `kotatsu-parsers-redo` comic parsers with native YoMiTsu **Novel, Anime, Donghua, and Drama** parsers via `MediaDomain`.

## Supported Domains
- **`MediaDomain.COMIC`:** 1,200+ upstream comic/manga/manhwa/manhua parsers (default).
- **`MediaDomain.NOVEL`:** `SonicMTL`, `ONE NOVEL`, `WTR-Lab`, `NovelHall`, `Novgo`, `NovelBuddy`.
- **`MediaDomain.DONGHUA`:** `AnimeXin`, `DonghuaStream`, `DonghuaWorld`, `LuciferDonghua`.
- **`MediaDomain.ANIME`:** `AniList Anime`, `HiAnime`.
- **`MediaDomain.DRAMA`:** `DramaCool`, `KissKH`, `AsianC`, `MyAsianTV`, `DramaHQ`.

## Build, Verify & Standalone JVM JAR
```bash
ANDROID_HOME=/path/to/Android/Sdk ./gradlew checkParsersApi checkParsersBundle jar \
  test --tests "io.github.yomitsuapp.parsers.ParsersBundleTest" \
       --tests "io.github.yomitsuapp.parsers.YoMiTsuMediaDomainTest" \
  publishToMavenLocal
```

## Links & License
- App: [YoMitsuApp/YoMiTsu](https://github.com/YoMitsuApp/YoMiTsu)
- Creator: [OneShadowAK](https://oneshadowak.github.io)
- Community: [YoMiTsu Telegram](https://t.me/+QL-ESawMITQ0M2I1)
- Licensed under **GNU General Public License v3.0 (GPL-3.0)**.
