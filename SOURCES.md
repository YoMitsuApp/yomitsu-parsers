# YoMiTsu Verified Sources Catalog (`v3.1.0`)

- **Generated:** `2026-12-25T19:45:51Z`
- **OTA Bundle Sources:** `243` (`live`: 150, `slow`: 37, `challenge`: 32, `offline`: 24)
- **Kotatsu-Redo Comic Registry (`kotatsu_sources.json`):** `328` active EN/multi sources (`General`: 249, `18+`: 79)
- **LNReader / HnDK0 Novel Plugin Index (`novel_plugins_index.json`):** `177` active English plugins
- **Ordering Policy:** Chronological Latest-First (`updated_at` desc, then website DOM `order_index`)
- **Video Server Policy:** Strict separation between `stream_servers` (HLS `.m3u8` / embeds) and `download_links` (Drive, Mega, Terabox, Mediafire, 1fichier, etc.)

## Live-Inspected Drama, Donghua & Anime Endpoints

| World | Source | Status | HTTP | Latency | Active URL |
|---|---|---|---:|---:|---|
| anime | AllManga / AllAnime | `offline` | 0 | 10123 ms | https://allmanga.to/ |
| anime | AniList Anime | `live` | 200 | 371 ms | https://graphql.anilist.co |
| anime | HiAnime | `offline` | 0 | 10089 ms | https://hianime.to/ |
| donghua | AniList Donghua | `live` | 200 | 352 ms | https://graphql.anilist.co |
| donghua | AnimeKhor | `live` | 200 | 1856 ms | https://animekhor.org/anime/?order=update |
| donghua | AnimeXin | `live` | 200 | 1839 ms | https://animexin.dev/anime/?order=update |
| donghua | ChikiAnimation | `live` | 200 | 577 ms | https://chikianimation.online/ |
| donghua | DonghuaStream | `live` | 200 | 1104 ms | https://donghuastream.org/anime/?order=update |
| donghua | DonghuaWorld | `live` | 200 | 454 ms | https://donghuaworld.com/ |
| donghua | LuciferDonghua | `offline` | 500 | 528 ms | https://luciferdonghua.in/ |
| donghua | NarulDonghua | `live` | 200 | 344 ms | https://naruldonghua.com/ |
| drama | AsianLoad | `live` | 200 | 958 ms | https://asianc.id/ |
| drama | DramaCool | `live` | 200 | 1373 ms | https://dramacool.sh/ |
| drama | DramaDay | `challenge` | 403 | 125 ms | https://dramaday.me/ |
| drama | DramaNice | `live` | 200 | 887 ms | https://dramanice.cyou/ |
| drama | GoPlay | `offline` | 404 | 375 ms | https://goplay.su/ |
| drama | KissKH | `live` | 200 | 876 ms | https://kisskh.co/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=20 |
| drama | MKVDrama | `challenge` | 403 | 283 ms | https://mkvdrama.org/ |
| drama | MyAsianTV | `live` | 200 | 2799 ms | https://myasiantv.ac/ |
| drama | OneTouchTV | `live` | 200 | 309 ms | https://onetouchtv.xyz/ |

## OTA Sources Bundle (`General` vs `18+`)

| ID | Name | Category | Rating | Status | URL |
|---|---|---|---|---|---|
| `aquamanga` | Aqua Manga / Manhua Hot | comics | `General` | `live` | https://manhuahot.com/ |
| `arenascan` | ArenaScan | comics | `General` | `live` | https://arenascan.com/manga/?page={p}&order=popular |
| `asurascans` | AsuraScans | comics | `General` | `live` | https://asurascans.com/comics |
| `atsumaru` | Atsumaru | comics | `General` | `live` | https://atsu.moe/ |
| `baozimanhua` | Baozi Manhua (3 Mirrors) | comics | `General` | `live` | https://www.twmanga.com/ |
| `bookwalker` | BookWalker | comics | `General` | `live` | https://global.bookwalker.jp/categories/2/?page={p} |
| `comixhub` | Comix HUB | comics | `General` | `slow` | https://comix.to/home?page={p} |
| `coolmic` | Coolmic | comics | `General` | `slow` | https://coolmic.me/ |
| `cubari` | Cubari Proxy | comics | `General` | `slow` | https://cubari.moe/ |
| `danke` | Danke fürs Lesen | comics | `General` | `offline` | https://danke.moe/read/manga/ |
| `dynasty` | Dynasty Reader | comics | `General` | `slow` | https://dynasty-scans.com/chapters/added?page={p} |
| `flamecomics` | FlameComics | comics | `General` | `live` | https://flamecomics.xyz/browse |
| `godacomic` | GodaComic | comics | `General` | `offline` | https://godacomic.com/ |
| `hachiraw` | Hachiraw | comics | `General` | `challenge` | https://hachiraw.net/ |
| `hachirumi` | Hachirumi | comics | `General` | `offline` | https://hachirumi.com/read/manga/ |
| `inkr` | INKR Comics | comics | `General` | `live` | https://comics.inkr.com/ |
| `justmanga` | JustManga | comics | `General` | `slow` | https://justmanga.com/ |
| `kmanga` | K MANGA / Kodansha | comics | `General` | `live` | https://kmanga.kodansha.com/ |
| `kdtscans` | KDT Scans | comics | `General` | `offline` | https://kdtscans.com/ |
| `klz9` | KLZ9 / KT9 / Jestful | comics | `General` | `live` | https://jestful.net/ |
| `kiryuu` | Kiryuu | comics | `General` | `live` | https://v8.kiryuu.to/manga/?page={p}&order=popular |
| `komix` | Komix | comics | `General` | `slow` | https://komix.to/ |
| `likemanga` | LikeManga / mgread | comics | `General` | `challenge` | https://likemanga.ink/?act=search&sort=update&page={p} |
| `mangaplus` | MANGA Plus | comics | `General` | `slow` | https://mangaplus.shueisha.co.jp/updates |
| `mkissa` | MKissa Manga | comics | `General` | `slow` | https://mkissa.to/ |
| `mangademon` | Manga Demon | comics | `General` | `live` | https://demonicscans.org/lastupdates.php?list={p} |
| `mangabay` | MangaBay / Dream-Manga | comics | `General` | `challenge` | https://novelkin.com/ |
| `mangaberri` | MangaBerri / BerriPix | comics | `General` | `live` | https://mangalegend.com/ |
| `mangacloud` | MangaCloud | comics | `General` | `slow` | https://mangacloud.org/browse?page={p} |
| `mangade` | MangaDE | comics | `General` | `challenge` | https://mangade.com/ |
| `mangafire` | MangaFire | comics | `General` | `slow` | https://mangafire.to/updated?page={p} |
| `fanfox` | MangaFox / FanFox | comics | `General` | `live` | https://fanfox.net/releases/{p}.html |
| `mangafreak` | MangaFreak | comics | `General` | `live` | https://ww2.mangafreak.me/Latest_Releases/{p} |
| `mangageko` | MangaGeko / MangaMob | comics | `General` | `live` | https://www.mgeko.cc/jumbo/manga/?results={p} |
| `mangahere` | MangaHere | comics | `General` | `live` | https://www.mangahere.cc/directory/{p}.htm |
| `mangahub` | MangaHub (9 Mirrors) | comics | `General` | `live` | https://mangahub.io/updates/page/{p} |
| `mangak_buddy` | MangaK / MangaBuddy | comics | `General` | `live` | https://mangabuddy.com/latest?page={p} |
| `mangakatana` | MangaKatana | comics | `General` | `live` | https://mangakatana.com/manga/page/{p}?order=popular |
| `mangamikan` | MangaMikan / ReadManhwas | comics | `General` | `live` | https://readmanhwas.com/ |
| `mangapill` | MangaPill / OtakuOasis | comics | `General` | `live` | https://mangapill.com/chapters |
| `mangaplaza` | MangaPlaza | comics | `General` | `live` | https://mangaplaza.com/ |
| `mangaraw4u` | MangaRaw4u | comics | `General` | `live` | https://mangaraw4u.com/ |
| `mangaread` | MangaRead | comics | `General` | `challenge` | https://www.mangaread.org/manga/page/{p}/?m_orderby=views |
| `mangascroll` | MangaScroll | comics | `General` | `slow` | https://mangascroll.com/ |
| `mangataro` | MangaTaro / RoliaScan | comics | `General` | `slow` | https://mangataro.org/ |
| `mangatown` | MangaTown | comics | `General` | `live` | https://www.mangatown.com/latest/{p}.htm |
| `mangaball` | Mangaball | comics | `General` | `live` | https://mangaball.net/ |
| `mangadothub` | Mangadot HUB | comics | `General` | `challenge` | https://mangadot.net/ |
| `mangago` | Mangago | comics | `General` | `live` | https://www.mangago.me/list/latest/all/{p}/ |
| `mangakawaii` | Mangakawaii | comics | `General` | `offline` | https://www.mangakawaii.io/ |
| `mangalink` | Mangalink | comics | `General` | `slow` | https://mangalink.net/ |
| `manganato_hub` | Manganato / NeloManga | comics | `General` | `live` | https://www.nelomanga.net/ |
| `mangastash` | Mangastash | comics | `General` | `challenge` | https://mangastash.com/ |
| `mangasushi` | Mangasushi | comics | `General` | `live` | https://mangasushi.org/manga/page/{p}/?m_orderby=latest |
| `manhuabuddy` | ManhuaBuddy | comics | `General` | `live` | https://manhuabuddy.com/manga/page/{p}/?m_orderby=latest |
| `manhuaplus` | ManhuaPlus | comics | `General` | `live` | https://manhuaplus.com/manga/page/{p}/?m_orderby=latest |
| `manhwatop` | Manhwatop | comics | `General` | `live` | https://manhwatop.com/manga/page/{p}/?m_orderby=views |
| `nicomanga` | Nicomanga / RawInu / MangaGun | comics | `General` | `live` | https://nicomanga.com/manga-list.html?page={p} |
| `nihonkuni` | NihonKuni | comics | `General` | `live` | https://nihonkuni.com/ |
| `omoi` | Omoi | comics | `General` | `offline` | https://omoi.moe/ |
| `onisaga` | OniSaga | comics | `General` | `challenge` | https://onisaga.com/ |
| `oriyami` | OriYami | comics | `General` | `live` | https://oriyami.com/ |
| `pixivcomic` | Pixiv Comics | comics | `General` | `live` | https://comic.pixiv.net/ |
| `rakutenkobo` | Rakuten Kobo | comics | `General` | `offline` | https://www.kobo.com/us/en/ebooks/comics-graphic-novels |
| `rawotaku` | RawOtaku / JManga | comics | `General` | `live` | https://jmanga.org/ |
| `rawsakura` | RawSakura | comics | `General` | `offline` | https://rawsakura.com/ |
| `rawdevart` | Rawdevart / RawUwu | comics | `General` | `live` | https://rawdevart.art/?page={p} |
| `rawkuma` | Rawkuma | comics | `General` | `live` | https://rawkuma.com/manga/?page={p}&order=update |
| `readmanga` | ReadManga / Lilymanga | comics | `General` | `slow` | https://readm.today/latest-releases/{p} |
| `reimanga` | ReiManga | comics | `General` | `challenge` | https://reimanga.com/ |
| `senmanga` | SenManga | comics | `General` | `slow` | https://raw.senmanga.com/ |
| `spoilerplus` | SpoilerPlus | comics | `General` | `offline` | https://spoilerplus.net/ |
| `swarm_comic` | Swarm | comics | `General` | `slow` | https://swarm.to/ |
| `thunderscans` | ThunderScans | comics | `General` | `live` | https://en-thunderscans.com/comics/?page={p}&order=popular |
| `toonily` | Toonily | comics | `General` | `live` | https://toonily.com/page/{p}/?m_orderby=views |
| `toonkotsu` | Toonkotsu | comics | `General` | `challenge` | https://toonkotsu.com/ |
| `vymanga` | VyManga | comics | `General` | `challenge` | https://vymanga.net/search?page={p} |
| `webnex` | Webnex | comics | `General` | `offline` | https://webnex.to/ |
| `weebcentral` | Weeb Central | comics | `General` | `slow` | https://weebcentral.com/search/data?sort=Popularity&order=Descending&display=Full&limit=24&offset={off} |
| `xcomic` | XComic / Comik.to | comics | `General` | `live` | https://comik.to/ |
| `yaoiscan` | Yaoiscan | comics | `General` | `challenge` | https://yaoiscan.com/ |
| `zinmanga` | Zinmanga (9 Mirrors) | comics | `General` | `live` | https://zinmanga.net/manga/page/{p}/?m_orderby=latest |
| `chikarimoe` | chikari.moe | comics | `General` | `slow` | https://chikari.moe/ |
| `comicomoe` | comico.moe | comics | `General` | `live` | https://comico.moe/ |
| `raw1001` | raw1001 / MangaKoma | comics | `General` | `slow` | https://raw1001.net/ |
| `yaoime` | yaoi.me | comics | `General` | `live` | https://yaoi.me/ |
| `mangaraw_jp` | 漫画 Raw / Weloma | comics | `General` | `live` | https://weloma.art/manga-list.html?page={p} |
| `anilist_anime` | AniList Anime | donghuaAnime | `General` | `live` | https://graphql.anilist.co |
| `anilist_donghua` | AniList Donghua | donghuaAnime | `General` | `live` | https://graphql.anilist.co |
| `anime4i` | Anime4i | donghuaAnime | `General` | `live` | https://anime4i.com/anime/?page={p}&order=popular |
| `animecube` | AnimeCube | donghuaAnime | `General` | `live` | https://animecube.live/ |
| `animekhor` | AnimeKhor | donghuaAnime | `General` | `live` | https://animekhor.org/anime/?order=update |
| `animekill` | AnimeKill | donghuaAnime | `General` | `live` | https://animekill.com/ |
| `animexin` | AnimeXin | donghuaAnime | `General` | `live` | https://animexin.dev/anime/?order=update |
| `chikianimation` | ChikiAnimation | donghuaAnime | `General` | `live` | https://chikianimation.online/ |
| `donghua4k` | Donghua4K | donghuaAnime | `General` | `live` | https://donghua4k.net/anime/?page={p}&order=popular |
| `donghuanation` | DonghuaNation | donghuaAnime | `General` | `offline` | https://donghuanation.com/ |
| `donghuastream` | DonghuaStream | donghuaAnime | `General` | `live` | https://donghuastream.org/anime/?order=update |
| `donghuaworld` | DonghuaWorld | donghuaAnime | `General` | `live` | https://donghuaworld.com/ |
| `lmanime` | LMAnime | donghuaAnime | `General` | `offline` | https://lmanime.com/anime/?page={p}&order=popular |
| `luciferdonghua` | LuciferDonghua | donghuaAnime | `General` | `offline` | https://luciferdonghua.org/anime/?page={p}&order=popular |
| `mydonghua` | MyDonghua | donghuaAnime | `General` | `live` | https://mydonghua.com/ |
| `naruldonghua` | NarulDonghua | donghuaAnime | `General` | `live` | https://naruldonghua.com/ |
| `wowtopix` | WowTopix | donghuaAnime | `General` | `live` | https://wowtopix.com/ |
| `animeloads` | Anime-Loads AsiaLive | drama | `General` | `challenge` | https://www.anime-loads.org/asialive |
| `asianc` | AsianC | drama | `General` | `live` | https://asianc.id/ |
| `asianload` | AsianLoad | drama | `General` | `live` | https://asianc.id/ |
| `dramacool` | DramaCool | drama | `General` | `live` | https://dramacool.sh/ |
| `dramaday` | DramaDay | drama | `General` | `challenge` | https://dramaday.me/ |
| `dramadex` | DramaDex | drama | `General` | `live` | https://www.dramadex.com/ |
| `dramahq` | DramaHQ | drama | `General` | `challenge` | https://dramahq.tv/ |
| `dramanice` | DramaNice | drama | `General` | `live` | https://dramanice.cyou/ |
| `goplay` | GoPlay | drama | `General` | `offline` | https://goplay.ml/ |
| `kshow123` | KShow123 | drama | `General` | `live` | https://kshow123.tv/show/popular/ |
| `kissasia` | KissAsia | drama | `General` | `live` | https://kissasia.cam/ |
| `kissbae` | KissBae | drama | `General` | `live` | https://kissbae.com/ |
| `kisskh` | KissKH | drama | `General` | `live` | https://kisskh.co/api/DramaList/List?page=1&type=0&sub=0&country=0&status=0&order=1&pageSize=20 |
| `mkvdrama` | MKVDrama | drama | `General` | `challenge` | https://mkvdrama.net/page/{p}/ |
| `myasiantv` | MyAsianTV | drama | `General` | `live` | https://myasiantv.ac/ |
| `onetouchtv` | OneTouchTV | drama | `General` | `live` | https://onetouchtv.xyz/ |
| `onlykdrama` | OnlyKDrama | drama | `General` | `live` | https://onlykdrama.love/ |
| `18comic` | 18Comic | hentaiReading | `18+` | `challenge` | https://18comic.vip/albums?page={p} |
| `3hentai` | 3Hentai | hentaiReading | `18+` | `live` | https://3hentai.net/?page={p} |
| `9hentai` | 9Hentai | hentaiReading | `18+` | `offline` | https://9hentai.to/ |
| `akumamoe` | Akuma.moe | hentaiReading | `18+` | `challenge` | https://akuma.moe/?page={p} |
| `asmhentai` | AsmHentai | hentaiReading | `18+` | `live` | https://asmhentai.com/?page={p} |
| `caitlin` | Caitlin | hentaiReading | `18+` | `slow` | https://caitlin.top/ |
| `cinguru` | Cin.guru | hentaiReading | `18+` | `live` | https://cin.guru/ |
| `dehentai` | DeHentai | hentaiReading | `18+` | `live` | https://dehentai.com/ |
| `doujins` | Doujins | hentaiReading | `18+` | `live` | https://doujins.com/ |
| `doujiva` | Doujiva | hentaiReading | `18+` | `challenge` | https://doujiva.com/ |
| `ehentai` | E-Hentai | hentaiReading | `18+` | `live` | https://e-hentai.org/?page={p} |
| `eahentai` | EAHentai | hentaiReading | `18+` | `live` | https://eahentai.com/ |
| `hentainame` | Hentai.name | hentaiReading | `18+` | `challenge` | https://hentai.name/ |
| `hentai2read` | Hentai2Read | hentaiReading | `18+` | `live` | https://hentai2read.com/hentai-list/all/any/all/last-updated/{p}/ |
| `hentaidb_comics` | HentaiDB Comics | hentaiReading | `18+` | `offline` | https://hentaidb.com/ |
| `hentaiforce` | HentaiForce | hentaiReading | `18+` | `live` | https://hentaiforce.net/?page={p} |
| `hentaifox` | HentaiFox | hentaiReading | `18+` | `live` | https://hentaifox.com/pag/{p}/ |
| `hentaihand` | HentaiHand | hentaiReading | `18+` | `challenge` | https://hentaihand.com/en/comics?page={p} |
| `hentaihug` | HentaiHug | hentaiReading | `18+` | `challenge` | https://hentaihug.com/ |
| `hentailoop` | HentaiLoop | hentaiReading | `18+` | `live` | https://hentailoop.com/ |
| `hentainexus` | HentaiNexus | hentaiReading | `18+` | `live` | https://hentainexus.com/page/{p} |
| `hentaipaw` | HentaiPaw | hentaiReading | `18+` | `live` | https://hentaipaw.com/ |
| `hentairead` | HentaiRead | hentaiReading | `18+` | `live` | https://hentairead.org/ |
| `hentaizap` | HentaiZap | hentaiReading | `18+` | `live` | https://hentaizap.com/ |
| `hentalk` | Hentalk | hentaiReading | `18+` | `live` | https://hentalk.pw/ |
| `hitomi` | Hitomi.la | hentaiReading | `18+` | `slow` | https://hitomi.la/index-english.html |
| `imhentai` | IMHentai | hentaiReading | `18+` | `live` | https://imhentai.xxx/?page={p} |
| `koakuma` | Koakuma | hentaiReading | `18+` | `slow` | https://koakuma.moe/ |
| `myreadingmanga` | MyReadingManga | hentaiReading | `18+` | `challenge` | https://myreadingmanga.info/page/{p}/ |
| `naisho` | Naisho | hentaiReading | `18+` | `offline` | https://naisho.to/ |
| `pururin` | Pururin | hentaiReading | `18+` | `offline` | https://pururin.to/browse?page={p} |
| `simplyhentai` | Simply-Hentai | hentaiReading | `18+` | `live` | https://www.simply-hentai.com/ |
| `themanga_18` | TheManga | hentaiReading | `18+` | `live` | https://themanga.net/ |
| `yagahentai` | YagaHentai | hentaiReading | `18+` | `live` | https://yagahentai.com/ |
| `yaoimangaonline` | YaoiMangaOnline | hentaiReading | `18+` | `live` | https://yaoimangaonline.com/ |
| `nhentai` | nHentai | hentaiReading | `18+` | `slow` | https://nhentai.net/?page={p} |
| `akih` | Aki-H | hentaiStreaming | `18+` | `live` | https://aki-h.com/ |
| `eshentai` | EsHentai | hentaiStreaming | `18+` | `offline` | https://eshentai.com/ |
| `hmvmania` | HMVMania | hentaiStreaming | `18+` | `live` | https://hmvmania.com/ |
| `hstream` | HStream | hentaiStreaming | `18+` | `live` | https://hstream.moe/ |
| `hahomoe` | Haho.moe | hentaiStreaming | `18+` | `challenge` | https://haho.moe/anime?page={p} |
| `hanimetv` | Hanime.tv | hentaiStreaming | `18+` | `live` | https://hanime.tv/ |
| `hanime1` | Hanime1 | hentaiStreaming | `18+` | `challenge` | https://hanime1.me/search?page={p} |
| `hanimu` | Hanimu | hentaiStreaming | `18+` | `slow` | https://hanimu.tv/ |
| `henttv` | Hent-TV | hentaiStreaming | `18+` | `live` | https://hent-tv.com/ |
| `hentacc` | Henta.cc | hentaiStreaming | `18+` | `offline` | https://henta.cc/ |
| `hentaifor` | Hentai-For | hentaiStreaming | `18+` | `live` | https://hentai-for.net/ |
| `hentaimoon` | Hentai-Moon | hentaiStreaming | `18+` | `live` | https://hentai-moon.com/ |
| `hentaiht` | Hentai.ht | hentaiStreaming | `18+` | `live` | https://hentai.ht/ |
| `hentaish` | Hentai.sh | hentaiStreaming | `18+` | `live` | https://hentai.sh/ |
| `hentaitv` | Hentai.tv (11 Mirrors) | hentaiStreaming | `18+` | `live` | https://hentai.tv/trending/ |
| `hentai0` | Hentai0 | hentaiStreaming | `18+` | `live` | https://hentai0.com/ |
| `hentai2w` | Hentai2w | hentaiStreaming | `18+` | `slow` | https://hentai2w.com/ |
| `hentaibros` | HentaiBros | hentaiStreaming | `18+` | `live` | https://hentaibros.net/ |
| `hentaicab` | HentaiCab | hentaiStreaming | `18+` | `live` | https://hentaicab.com/ |
| `hentaicity` | HentaiCity | hentaiStreaming | `18+` | `live` | https://www.hentaicity.com/videos/straight/all-recent-{p}.html |
| `hentaicloud` | HentaiCloud | hentaiStreaming | `18+` | `slow` | https://hentaicloud.com/ |
| `hentaidb_stream` | HentaiDB Stream | hentaiStreaming | `18+` | `offline` | https://hentaidb.net/ |
| `hentaifoxtv` | HentaiFox.tv | hentaiStreaming | `18+` | `live` | https://hentaifox.tv/ |
| `hentaifreak` | HentaiFreak | hentaiStreaming | `18+` | `challenge` | https://hentaifreak.org/ |
| `hentaigasm` | HentaiGasm | hentaiStreaming | `18+` | `slow` | https://hentaigasm.com/ |
| `hentaihaven` | HentaiHaven | hentaiStreaming | `18+` | `live` | https://hentaihaven.red/ |
| `hentaila` | HentaiLA | hentaiStreaming | `18+` | `live` | https://hentaila.com/ |
| `hentaimama` | HentaiMama | hentaiStreaming | `18+` | `challenge` | https://hentaimama.io/episodes/page/{p}/ |
| `hentaiocean` | HentaiOcean | hentaiStreaming | `18+` | `live` | https://hentaiocean.com/ |
| `hentaiplay` | HentaiPlay | hentaiStreaming | `18+` | `live` | https://hentaiplay.net/ |
| `hentaisea` | HentaiSea | hentaiStreaming | `18+` | `live` | https://hentaisea.com/ |
| `hentaitubehd` | HentaiTubeHD | hentaiStreaming | `18+` | `live` | https://hentaitubehd.com/ |
| `hentaini` | Hentaini | hentaiStreaming | `18+` | `live` | https://hentaini.com/ |
| `hentaiser` | Hentaiser | hentaiStreaming | `18+` | `slow` | https://hentaiser.com/ |
| `hentaverse` | Hentaverse | hentaiStreaming | `18+` | `offline` | https://hentaverse.net/ |
| `hentiaxxx` | Hentia.xxx | hentaiStreaming | `18+` | `live` | https://hentia.xxx/ |
| `henvids` | Henvids | hentaiStreaming | `18+` | `live` | https://henvids.com/ |
| `iwara` | Iwara | hentaiStreaming | `18+` | `slow` | https://www.iwara.tv/videos |
| `kisshentaiz` | KissHentaiz | hentaiStreaming | `18+` | `live` | https://kisshentaiz.com/ |
| `muchohentai` | MuchoHentai | hentaiStreaming | `18+` | `live` | https://muchohentai.com/ |
| `myhentaimovie` | MyHentaiMovie | hentaiStreaming | `18+` | `live` | https://myhentaimovie.com/ |
| `oceanveil` | OceanVeil | hentaiStreaming | `18+` | `slow` | https://oceanveil.net/ |
| `onlyhentaistuff` | OnlyHentaiStuff | hentaiStreaming | `18+` | `live` | https://onlyhentaistuff.com/ |
| `oppaistream` | Oppai.stream | hentaiStreaming | `18+` | `live` | https://oppai.stream/ |
| `oppaira` | Oppaira | hentaiStreaming | `18+` | `offline` | https://oppaira.com/ |
| `tubehentaistream` | Tube.HentaiStream | hentaiStreaming | `18+` | `live` | https://tube.hentaistream.com/ |
| `underhentai` | UnderHentai | hentaiStreaming | `18+` | `live` | https://www.underhentai.net/ |
| `vidhentai` | VidHentai | hentaiStreaming | `18+` | `live` | https://vidhentai.com/ |
| `watchhentai` | WatchHentai / FKHentai | hentaiStreaming | `18+` | `live` | https://watchhentai.net/videos/page/{p}/ |
| `xanimeporn` | XAnimePorn | hentaiStreaming | `18+` | `live` | https://xanimeporn.com/ |
| `zhentube` | Zhentube | hentaiStreaming | `18+` | `live` | https://zhentube.com/ |
| `allnovel` | AllNovel | novels | `General` | `live` | https://allnovel.org/hot-novel?page={p} |
| `fanmtl` | FanMTL | novels | `General` | `slow` | https://www.fanmtl.com/list/all/all-onclick-{p0}.html |
| `fenrirealm` | Fenrir Realm | novels | `General` | `live` | https://fenrirealm.com/ |
| `freewebnovel` | FreeWebNovel | novels | `General` | `live` | https://freewebnovel.com/sort/most-popular/{p} |
| `hiraeth` | Hiraeth Translation | novels | `General` | `live` | https://hiraethtranslation.com/novel/page/{p}/?m_orderby=views |
| `indowebnovel` | IndoWebNovel | novels | `General` | `slow` | https://indowebnovel.id/page/{p}/ |
| `lnmtl` | LNMTL | novels | `General` | `live` | https://lnmtl.com/novel?page={p} |
| `libread` | LibRead | novels | `General` | `live` | https://libread.com/ |
| `lightnovelstranslations` | Light Novels Translations | novels | `General` | `live` | https://lightnovelstranslations.com/read/page/{p}?sortby=most-liked&status=all |
| `mtlbooks` | MTLBooks | novels | `General` | `slow` | https://mtlbooks.com/ |
| `mtlnovelme` | MTLNovel.me | novels | `General` | `live` | https://mtlnovel.me/list/?page={p} |
| `meionovels` | MeioNovels | novels | `General` | `challenge` | https://meionovels.com/novel/page/{p}/ |
| `nobadnovel` | NoBadNovel | novels | `General` | `live` | https://www.nobadnovel.com/series/page/{p} |
| `novelbuddy` | NovelBuddy | novels | `General` | `live` | https://novelbuddy.me/home |
| `novelfull` | NovelFull | novels | `General` | `live` | https://novelfull.com/hot-novel?page={p} |
| `novlove` | NovelNice | novels | `General` | `live` | https://novelnice.com/novels?sort=views&page={p} |
| `fucknovelpia` | Novelpia | novels | `General` | `live` | https://fucknovelpia.com/ |
| `pawread` | PawRead | novels | `General` | `live` | https://pawread.com/ |
| `qidian` | Qidian (起点中文网 • Auto-EN) | novels | `General` | `slow` | https://m.qidian.com/ |
| `readnovelfull` | ReadNovelFull | novels | `General` | `live` | https://readnovelfull.com/novel-list/hot-novel?page={p} |
| `readonlinefreebook` | ReadOnlineFreeBook | novels | `General` | `offline` | https://readonlinefreebook.com/ |
| `royalroad` | Royal Road | novels | `General` | `challenge` | https://www.royalroad.com/fictions/best-rated?page={p} |
| `sakuranovel` | SakuraNovel | novels | `General` | `challenge` | https://sakuranovel.id/ |
| `scribblehub` | ScribbleHub | novels | `General` | `challenge` | https://www.scribblehub.com/series-ranking/?pg={p} |
| `skynovels` | SkyNovels | novels | `General` | `slow` | https://www.skynovels.net/ |
| `sonicmtl` | SonicMTL | novels | `General` | `live` | https://www.sonicmtl.com/novel/page/{p}/?m_orderby=views |
| `wtrlab` | WTR-Lab | novels | `General` | `live` | https://wtr-lab.com/en/novel-list?page={p} |
| `wuxiaclick` | Wuxia.click | novels | `General` | `live` | https://wuxia.click/?page={p} |
| `wuxiabox` | WuxiaBox | novels | `General` | `live` | https://www.wuxiabox.com/list/all/all-onclick-{p0}.html |
| `bilibili` | Bilibili | videoMembership | `General` | `live` | https://www.bilibili.tv/en/anime |
| `buymeacoffee` | Buy Me a Coffee | videoMembership | `General` | `challenge` | https://buymeacoffee.com/explore |
| `dailymotion` | Dailymotion | videoMembership | `General` | `slow` | https://www.dailymotion.com/search |
| `kofi` | Ko-fi | videoMembership | `General` | `live` | https://ko-fi.com/explore |
| `patreon` | Patreon | videoMembership | `General` | `live` | https://www.patreon.com/explore |
| `youtube` | YouTube (Audiobooks & Channels) | videoMembership | `General` | `slow` | https://www.youtube.com/results?search_query=audiobook |
