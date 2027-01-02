package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.parseJson
import io.github.yomitsuapp.parsers.util.runCatchingCancellable
import java.net.URLEncoder

private fun encQ(q: String): String = URLEncoder.encode(q.trim(), "UTF-8")

/**
 * Reusable base for Zoro/HiAnime-derived anime streaming sites (`.flw-item`, `.film-poster img[data-src]`).
 */
internal abstract class ZoroAnimeParserBase(
	context: MangaLoaderContext,
	source: MangaParserSource,
	pageSize: Int = 24,
) : YoMiTsuStreamingParserBase(context, source, pageSize) {
	override val cardSelector: String = ".film_list-wrap .flw-item, .flw-item"
	override val episodeSelector: String = ".ssl-item.ep-item, .ep-item, .episodes a"
	override val fallbackEpisodeSelector: String = "a[href*=\"/watch/\"], a[href*=\"-episode-\"]"
	override val descSelector: String = ".film-description .text, .anisc-info .text, .desc, [itemprop=description]"
	override val tagSelector: String = ".item-list a[href*=\"/genre/\"], .genres a"
	override val stateSelector: String = ".item-title:contains(Status), .status"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${encQ(q)}&page=$page"
		val path = when (order) {
			SortOrder.UPDATED -> "recently-updated"
			SortOrder.NEWEST -> "recently-added"
			else -> "most-popular"
		}
		return "https://$domain/$path?page=$page"
	}
}

/**
 * Reusable base for DooPlay WordPress streaming portals (`article.item.tvshows, article.item`).
 */
internal abstract class WpDooPlayStreamingParserBase(
	context: MangaLoaderContext,
	source: MangaParserSource,
	pageSize: Int = 24,
) : YoMiTsuStreamingParserBase(context, source, pageSize) {
	override val cardSelector: String = "article.item.tvshows, article.item.movies, article.item, .items .item"
	override val episodeSelector: String = "ul.episodios li a, .episodios a, .se-a a"
	override val fallbackEpisodeSelector: String = "a[href*=\"/episode/\"], a[href*=\"-episode-\"]"
	override val descSelector: String = "#info .wp-content p, .wp-content p, [itemprop=description]"
	override val tagSelector: String = ".sheader .sgeneros a, .genres a"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override suspend fun getDetails(manga: io.github.yomitsuapp.parsers.model.Manga): io.github.yomitsuapp.parsers.model.Manga {
		val base = super.getDetails(manga)
		if (!base.chapters.isNullOrEmpty()) return base
		return base.copy(
			chapters = listOf(
				io.github.yomitsuapp.parsers.model.MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			),
		)
	}
}

/**
 * Reusable base for WordPress `/series/` + `/episode/` streaming portals.
 */
internal abstract class WpWordPressSeriesParserBase(
	context: MangaLoaderContext,
	source: MangaParserSource,
	pageSize: Int = 24,
) : YoMiTsuStreamingParserBase(context, source, pageSize) {
	override val cardSelector: String = "article.post, article.bs, article.item, .post, .item, a[href*='/series/']"
	override val episodeSelector: String = ".eplister ul li a, .episode-list a, .episodes a"
	override val fallbackEpisodeSelector: String = "a[href*=\"/episode/\"], a[href*=\"-episode-\"]"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

// ---------------------------------------------------------------------------
// Harvested ANIME Parsers (everythingmoe.com/section/anime — Live HTTP 200)
// ---------------------------------------------------------------------------

@MangaSourceParser("ANIMOTVSLASH", "AnimoTVSlash", "en", ContentType.ANIME)
internal class AnimoTvSlashParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMOTVSLASH) {
	override val configKeyDomain = ConfigKey.Domain("animotvslash.org", "aniwatchtv.ro")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encQ(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("NINEANIMESTV", "9AnimeSTV", "en", ContentType.ANIME)
internal class NineAnimeStvParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.NINEANIMESTV) {
	override val configKeyDomain = ConfigKey.Domain("9animstv.to")
	override val cardSelector = "article.bs, .listupd article, a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override suspend fun getDetails(manga: io.github.yomitsuapp.parsers.model.Manga): io.github.yomitsuapp.parsers.model.Manga {
		val base = super.getDetails(manga)
		if (!base.chapters.isNullOrEmpty()) return base
		return base.copy(
			chapters = listOf(
				io.github.yomitsuapp.parsers.model.MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			),
		)
	}
}

@MangaSourceParser("ANIWATCHTV", "AniWatchTV", "en", ContentType.ANIME)
internal class AniWatchTvParser(context: MangaLoaderContext) :
	ZoroAnimeParserBase(context, MangaParserSource.ANIWATCHTV) {
	override val configKeyDomain = ConfigKey.Domain("aniwatchtv.ro")
}

@MangaSourceParser("ZANIX", "Zanix", "en", ContentType.ANIME)
internal class ZanixParser(context: MangaLoaderContext) :
	ZoroAnimeParserBase(context, MangaParserSource.ZANIX) {
	override val configKeyDomain = ConfigKey.Domain("zanix.tr")
}

@MangaSourceParser("WATCHANIMEWORLD", "WatchAnimeWorld", "en", ContentType.ANIME)
internal class WatchAnimeWorldParser(context: MangaLoaderContext) :
	WpWordPressSeriesParserBase(context, MangaParserSource.WATCHANIMEWORLD) {
	override val configKeyDomain = ConfigKey.Domain("watchanimeworld.one")
}

@MangaSourceParser("ANIMEGG", "AnimeGG", "en", ContentType.ANIME)
internal class AnimeGgParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEGG) {
	override val configKeyDomain = ConfigKey.Domain("www.animegg.org", "animegg.org")
	override val cardSelector = ".moose.page a, a[href*='/series/']"
	override val episodeSelector = ".newmanga li a"
	override val fallbackEpisodeSelector = "a[href*='-episode-']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search/?q=${encQ(q)}"
		return if (order == SortOrder.UPDATED) "https://$domain/releases" else "https://$domain/popular-series"
	}
}

@MangaSourceParser("ANIMIXPLAY", "AniMixPlay", "en", ContentType.ANIME)
internal class AniMixPlayParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMIXPLAY) {
	override val configKeyDomain = ConfigKey.Domain("animixplay.pw")
	override val cardSelector = "a[href*='/watch/'], a[href*='/anime/']"
	override val episodeSelector = ".episode-list a, .episodes a, .ep-list a"
	override val fallbackEpisodeSelector = "a[href*='/watch/'], a[href*='-episode-']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("ANIWAVE", "AniWave", "en", ContentType.ANIME)
internal class AniWaveParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIWAVE) {
	override val configKeyDomain = ConfigKey.Domain("aniwave.gr")
	override val cardSelector = ".item, a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${encQ(q)}&page=$page"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("KOTOTV", "KotoTV", "en", ContentType.ANIME)
internal class KotoTvParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KOTOTV) {
	override val configKeyDomain = ConfigKey.Domain("kototv.to")
	override val cardSelector = ".item, a[href*='/anime/'], a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("ANIHQ", "AniHQ", "en", ContentType.ANIME)
internal class AniHqParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIHQ) {
	override val configKeyDomain = ConfigKey.Domain("anihq.cc")
	override val cardSelector = "article.bs, article.post, .item, a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encQ(q)}"
		return if (page <= 1) "https://$domain/home/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("ANIWORLD", "AniWorld", "de", ContentType.ANIME)
internal class AniWorldParser(context: MangaLoaderContext) :
	WpDooPlayStreamingParserBase(context, MangaParserSource.ANIWORLD) {
	override val configKeyDomain = ConfigKey.Domain("aniworld.to")
	override val cardSelector = ".seriesListContainer a[href*='/anime/'], a[href*='/anime/']"
	override val episodeSelector = ".episodesList a, .seasonEpisodeTitle a"
	override val fallbackEpisodeSelector = "a[href*='/staffel-'][href*='/episode-'], a[href*='/episode-']"
}

@MangaSourceParser("ANIMEFOX", "AnimeFox", "en", ContentType.ANIME)
internal class AnimeFoxParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEFOX) {
	override val configKeyDomain = ConfigKey.Domain("animefox.to")
	override val cardSelector = ".item, a[href*='/anime/'], a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${encQ(q)}&page=$page"
		return if (page <= 1) "https://$domain/home" else "https://$domain/home?page=$page"
	}
}

@MangaSourceParser("REANIME", "ReAnime", "en", ContentType.ANIME)
internal class ReAnimeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.REANIME) {
	override val configKeyDomain = ConfigKey.Domain("reanime.cz")
	override val cardSelector = "article.item, .post, a[href*='/anime/'], a[href*='/watch/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/home" else "https://$domain/home?page=$page"
	}
}

@MangaSourceParser("ANIV", "Aniv", "en", ContentType.ANIME)
internal class AnivParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIV) {
	override val configKeyDomain = ConfigKey.Domain("aniv.tv")
	override val cardSelector = "div.item, a[href*='/watch/'], a[href*='/title/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("ANIDREAM", "AniDream", "en", ContentType.ANIME)
internal class AniDreamParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIDREAM) {
	override val configKeyDomain = ConfigKey.Domain("anidream.to")
	override val cardSelector = ".item, a[href*='/anime/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("ANIKAGE", "AniKage", "en", ContentType.ANIME)
internal class AniKageParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIKAGE) {
	override val configKeyDomain = ConfigKey.Domain("anikage.cc")
	override val cardSelector = ".item, a[href*='/anime/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("ANIMEKAI", "AnimeKai", "en", ContentType.ANIME)
internal class AnimeKaiParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEKAI) {
	override val configKeyDomain = ConfigKey.Domain("animekai.ro")
	override val cardSelector = ".aitem, .item, a[href*='/watch/'], a[href*='/anime/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/browser?keyword=${encQ(q)}&page=$page"
		return if (page <= 1) "https://$domain/" else "https://$domain/updates?page=$page"
	}
}

@MangaSourceParser("ITASHA", "Itasha", "en", ContentType.ANIME)
internal class ItashaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ITASHA) {
	override val configKeyDomain = ConfigKey.Domain("itasha.live")
	override val cardSelector = ".item, a[href*='/anime/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

// ---------------------------------------------------------------------------
// Harvested DRAMA Parsers (everythingmoe.com/section/drama — Live HTTP 200)
// ---------------------------------------------------------------------------

@MangaSourceParser("KISSASIAN", "KissAsian", "en", ContentType.DRAMA)
internal class KissAsianParser(context: MangaLoaderContext) :
	WpWordPressSeriesParserBase(context, MangaParserSource.KISSASIAN) {
	override val configKeyDomain = ConfigKey.Domain("kissasian.com.ci")
	override val cardSelector = "a.ls-link, article.bs, article.item, a[href*='/series/']"
	override val episodeSelector = ".eplister ul li a, .episode-list a"
	override val fallbackEpisodeSelector = "a[href*=\"-episode-\"]"
}

@MangaSourceParser("DRAMAHOOD", "DramaHood", "en", ContentType.DRAMA)
internal class DramaHoodParser(context: MangaLoaderContext) :
	WpWordPressSeriesParserBase(context, MangaParserSource.DRAMAHOOD) {
	override val configKeyDomain = ConfigKey.Domain("dramahood.mom")
	override val cardSelector = "article.bs, article.item, .item, a[href*='/series/']"
}

@MangaSourceParser("ZOKAJ", "Zokaj (Tokusatsu)", "en", ContentType.DRAMA)
internal class ZokajParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ZOKAJ) {
	override val configKeyDomain = ConfigKey.Domain("zokaj.com")
	override val cardSelector = "article.zokaj-video-card, article.post, article"
	override val episodeSelector = ".eplister ul li a, .episode-list a"
	override val fallbackEpisodeSelector = "a[href*=\"-episode-\"], a[href*='/episode/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override suspend fun getDetails(manga: io.github.yomitsuapp.parsers.model.Manga): io.github.yomitsuapp.parsers.model.Manga {
		val base = super.getDetails(manga)
		if (!base.chapters.isNullOrEmpty()) return base
		return base.copy(
			chapters = listOf(
				io.github.yomitsuapp.parsers.model.MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			),
		)
	}
}

@MangaSourceParser("KISSKH_ORG", "KissKH.org", "en", ContentType.DRAMA)
internal class KissKhOrgParser(context: MangaLoaderContext) :
	WpDooPlayStreamingParserBase(context, MangaParserSource.KISSKH_ORG) {
	override val configKeyDomain = ConfigKey.Domain("kisskh.org")
}

@MangaSourceParser("ANISTREAM", "AniStream", "en", ContentType.ANIME)
internal class AniStreamParser(context: MangaLoaderContext) :
	io.github.yomitsuapp.parsers.core.PagedMangaParser(context, MangaParserSource.ANISTREAM, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("anistream.one")
	override val availableSortOrders: Set<SortOrder> = java.util.EnumSet.of(SortOrder.UPDATED, SortOrder.POPULARITY)
	override val filterCapabilities = io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions() = io.github.yomitsuapp.parsers.model.MangaListFilterOptions()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<io.github.yomitsuapp.parsers.model.Manga> {
		val url = "https://graphql.animex.one/api/recent?page=$page"
		val root = runCatchingCancellable {
			webClient.httpGet(url).parseJson()
		}.getOrNull() ?: return emptyList()
		val results = root.optJSONArray("results") ?: return emptyList()
		val q = filter.query?.trim()?.lowercase().orEmpty()
		return (0 until results.length()).mapNotNull { i ->
			val o = results.optJSONObject(i) ?: return@mapNotNull null
			val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
			val titleObj = o.optJSONObject("title")
			val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() }
				?: titleObj?.optString("romaji")?.takeIf { it.isNotBlank() }
				?: o.optString("name").takeIf { it.isNotBlank() }
				?: id.replace('-', ' ')
			if (q.isNotEmpty() && !title.lowercase().contains(q)) return@mapNotNull null
			val cover = o.optJSONObject("coverImage")?.let { c ->
				c.optString("extraLarge").takeIf { it.isNotBlank() } ?: c.optString("large").takeIf { it.isNotBlank() }
			}
			val rel = "/anime/$id"
			io.github.yomitsuapp.parsers.model.Manga(
				id = generateUid(rel),
				title = title,
				altTitles = emptySet(),
				url = rel,
				publicUrl = "https://$domain$rel",
				rating = io.github.yomitsuapp.parsers.model.RATING_UNKNOWN,
				contentRating = if (o.optBoolean("isAdult", false)) {
					io.github.yomitsuapp.parsers.model.ContentRating.ADULT
				} else {
					io.github.yomitsuapp.parsers.model.ContentRating.SAFE
				},
				coverUrl = cover,
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: io.github.yomitsuapp.parsers.model.Manga): io.github.yomitsuapp.parsers.model.Manga {
		val id = manga.url.substringAfterLast('/').trim('/')
		val raw = webClient.httpGet("https://api.$domain/rest/api/episodes?id=$id").use { it.body.string() }.trimStart()
		val arr = if (raw.startsWith("[")) org.json.JSONArray(raw) else org.json.JSONObject(raw).optJSONArray("episodes") ?: return manga
		val chapters = (0 until arr.length()).mapNotNull { i ->
			val ep = arr.optJSONObject(i) ?: return@mapNotNull null
			val num = ep.optDouble("number", (i + 1).toDouble()).toFloat()
			val epTitle = ep.optJSONObject("titles")?.optString("en")?.takeIf { it.isNotBlank() }
				?: "Episode ${if (num % 1f == 0f) num.toInt() else num}"
			val epUrl = "/watch/$id-episode-${if (num % 1f == 0f) num.toInt() else num}"
			io.github.yomitsuapp.parsers.model.MangaChapter(
				id = generateUid(epUrl),
				title = epTitle,
				number = num,
				volume = 0,
				url = epUrl,
				scanlator = "AniStream",
				uploadDate = ep.optLong("updatedAt", 0L),
				branch = null,
				source = source,
			)
		}
		return manga.copy(chapters = chapters)
	}

	override suspend fun getPages(chapter: io.github.yomitsuapp.parsers.model.MangaChapter): List<io.github.yomitsuapp.parsers.model.MangaPage> =
		listOf(
			io.github.yomitsuapp.parsers.model.MangaPage(
				id = generateUid(chapter.url),
				url = "https://$domain${chapter.url}",
				preview = "AniStream Player",
				source = source,
			),
		)

	override suspend fun getPageUrl(page: io.github.yomitsuapp.parsers.model.MangaPage): String = page.url
}
