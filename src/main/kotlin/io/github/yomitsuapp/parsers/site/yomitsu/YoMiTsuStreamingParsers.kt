package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.core.PagedMangaParser
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaListFilterOptions
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaState
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.model.ParserMangaSource
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.util.attrAsAbsoluteUrlOrNull
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.json.getStringOrNull
import io.github.yomitsuapp.parsers.util.mapChapters
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.parseJson
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.util.EnumSet

/**
 * Shared base parser for YoMiTsu Anime, Donghua, and Drama streaming portals.
 * Episode pages return direct `.m3u8`/`.mp4` or embed iframe URLs inside `MangaPage.url`.
 */
internal abstract class YoMiTsuStreamingParserBase(
	context: MangaLoaderContext,
	source: MangaParserSource,
	pageSize: Int = 24,
) : PagedMangaParser(context, source, pageSize) {

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.POPULARITY,
		SortOrder.UPDATED,
		SortOrder.NEWEST,
	)

	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	protected open val cardSelector: String = "article.bs, .listupd article, .film_list-wrap .flw-item, .switch-block li, .item"
	protected open val episodeSelector: String = ".eplister ul li a, .episodelist li a, .all-episode a, ul.list-episode li a"
	protected open val studioSelector: String = ".spe span:contains(Studio) a, .info-content .studio a, [itemprop=productionCompany]"
	protected open val stateSelector: String = ".spe span:contains(Status), .status"
	protected open val tagSelector: String = ".genxed a, .genre-info a, .genres a, .tags a"
	protected open val descSelector: String = ".entry-content p, .desc, .synopsis, [itemprop=description]"

	protected abstract fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED, MangaState.UPCOMING),
	)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val doc = webClient.httpGet(buildListUrl(page, order, filter)).parseHtml()
		val seen = hashSetOf<String>()
		return doc.select(cardSelector).mapNotNull { card ->
			val link = card.selectFirst("a[href]") ?: return@mapNotNull null
			val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (!seen.add(relUrl)) return@mapNotNull null
			val title = (
				card.selectFirst(".tt, h2, h3, .film-name a, .title")?.text()
					?: link.attr("title").nullIfEmpty()
					?: link.text()
				).trim().nullIfEmpty() ?: return@mapNotNull null
			val img = card.selectFirst("img")
			val cover = img?.src() ?: img?.attrAsAbsoluteUrlOrNull("data-src")
				?: img?.attrAsAbsoluteUrlOrNull("data-lazy-src")
			Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = relUrl.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet(manga.url.toAbsoluteUrl(domain)).parseHtml()
		val studios = doc.select(studioSelector).mapNotNull { it.text().trim().nullIfEmpty() }.toSet()
		val statusRaw = doc.select(stateSelector).text().lowercase()
		val state = when {
			statusRaw.contains("complet") || statusRaw.contains("finish") -> MangaState.FINISHED
			statusRaw.contains("upcoming") || statusRaw.contains("not yet") -> MangaState.UPCOMING
			statusRaw.contains("ongoing") || statusRaw.contains("airing") -> MangaState.ONGOING
			else -> manga.state
		}
		val tags = doc.select(tagSelector).mapNotNullTo(linkedSetOf()) { el ->
			val label = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
			MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
		}
		val ratingRaw = doc.selectFirst(".rating strong, .numscore, [itemprop=ratingValue]")
			?.text()?.let { Regex("(\\d+(?:\\.\\d+)?)").find(it)?.groupValues?.getOrNull(1)?.toFloatOrNull() }
		val rating = when {
			ratingRaw == null -> manga.rating
			ratingRaw > 5f -> (ratingRaw / 10f).coerceIn(0f, 1f)
			ratingRaw > 1f -> (ratingRaw / 5f).coerceIn(0f, 1f)
			else -> ratingRaw.coerceIn(0f, 1f)
		}
		val desc = doc.selectFirst(descSelector)?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val cover = doc.selectFirst(".thumb img, .poster img, meta[property=og:image]")?.let { el ->
			if (el.tagName() == "meta") el.attr("content").nullIfEmpty()
			else el.src() ?: el.attrAsAbsoluteUrlOrNull("data-src")
		} ?: manga.coverUrl
		val episodes = parseEpisodes(doc)
		return manga.copy(
			title = doc.selectFirst("h1.entry-title, h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title,
			authors = if (studios.isNotEmpty()) studios else manga.authors,
			state = state,
			rating = rating,
			tags = if (tags.isNotEmpty()) tags else manga.tags,
			description = desc,
			coverUrl = cover,
			chapters = episodes,
		)
	}

	protected open fun parseEpisodes(doc: Document): List<MangaChapter> {
		val seen = hashSetOf<String>()
		val raw = doc.select(episodeSelector).mapNotNull { a ->
			val href = a.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (href.startsWith("#") || href.startsWith("javascript:") || !seen.add(href)) {
				return@mapNotNull null
			}
			val lower = href.lowercase()
			// Filter out social share links scraped accidentally on some WordPress themes.
			if (listOf("facebook.com", "twitter.com", "x.com", "whatsapp", "t.me/share", "pinterest").any { lower.contains(it) }) {
				return@mapNotNull null
			}
			val text = (a.selectFirst(".epl-num, .epl-title")?.text() ?: a.text()).trim()
				.nullIfEmpty() ?: return@mapNotNull null
			href to text
		}.reversed()
		return raw.mapChapters { i, (href, text) ->
			val num = Regex("(\\d+(?:\\.\\d+)?)").find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (i + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = text,
				number = num,
				volume = 0,
				url = href,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl).parseHtml()
		val streams = linkedSetOf<String>()
		doc.select("iframe[src], iframe[data-src]").forEach { frame ->
			val src = frame.attrAsAbsoluteUrlOrNull("src")
				?: frame.attrAsAbsoluteUrlOrNull("data-src")
			if (src != null && src.startsWith("http")) streams.add(src)
		}
		Regex("https?://[^\"'\\s<>]+\\.(?:m3u8|mp4)(?:\\?[^\"'\\s<>]*)?", RegexOption.IGNORE_CASE)
			.findAll(doc.outerHtml())
			.forEach { streams.add(it.value) }
		if (streams.isEmpty()) streams.add(absUrl)
		return streams.map { streamUrl ->
			MangaPage(
				id = generateUid(streamUrl),
				url = streamUrl,
				preview = null,
				source = source,
			)
		}
	}

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

@MangaSourceParser("ANIMEXIN", "AnimeXin", "en", ContentType.DONGHUA)
internal class AnimeXinParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEXIN, pageSize = 30) {
	override val configKeyDomain = ConfigKey.Domain("animexin.dev")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		val ord = when (order) {
			SortOrder.UPDATED -> "update"
			SortOrder.NEWEST -> "latest_added"
			else -> "popular"
		}
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("DONGHUASTREAM", "DonghuaStream", "en", ContentType.DONGHUA)
internal class DonghuaStreamParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DONGHUASTREAM) {
	override val configKeyDomain = ConfigKey.Domain("donghuastream.org")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("DONGHUAWORLD", "DonghuaWorld", "en", ContentType.DONGHUA)
internal class DonghuaWorldParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.DONGHUAWORLD, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("donghuaworld.com")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY, SortOrder.UPDATED)
	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/api/search?q=${q.replace(' ', '+')}"
		} else {
			"https://$domain/api/series/popular?tab=weekly&limit=$pageSize&page=$page"
		}
		val json = webClient.httpGet(url).parseJson()
		val arr = json.optJSONArray("data") ?: json.optJSONArray("series") ?: return emptyList()
		return (0 until arr.length()).mapNotNull { i ->
			val o = arr.optJSONObject(i) ?: return@mapNotNull null
			val slug = o.getStringOrNull("slug") ?: o.getStringOrNull("id") ?: return@mapNotNull null
			val title = o.getStringOrNull("title") ?: slug
			val path = "/series/$slug"
			Manga(
				id = generateUid(path),
				title = title,
				altTitles = emptySet(),
				url = path,
				publicUrl = path.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = o.getStringOrNull("cover") ?: o.getStringOrNull("poster"),
				tags = emptySet(),
				state = MangaState.ONGOING,
				authors = emptySet(),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val slug = manga.url.substringAfterLast('/')
		val json = webClient.httpGet("https://$domain/api/series/$slug").parseJson()
		val data = json.optJSONObject("data") ?: json
		val epArr = data.optJSONArray("episodes")
		val chapters = if (epArr != null) {
			(0 until epArr.length()).mapNotNull { i ->
				val ep = epArr.optJSONObject(i) ?: return@mapNotNull null
				val epUrl = ep.getStringOrNull("url") ?: "/watch/$slug/${ep.optInt("number", i + 1)}"
				MangaChapter(
					id = generateUid(epUrl),
					title = ep.getStringOrNull("title") ?: "Episode ${ep.optInt("number", i + 1)}",
					number = ep.optDouble("number", (i + 1).toDouble()).toFloat(),
					volume = 0,
					url = epUrl,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		} else {
			emptyList()
		}
		return manga.copy(
			description = data.getStringOrNull("synopsis") ?: data.getStringOrNull("description") ?: manga.description,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> =
		listOf(MangaPage(id = generateUid(chapter.url), url = chapter.url.toAbsoluteUrl(domain), preview = null, source = source))

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

@MangaSourceParser("LUCIFERDONGHUA", "LuciferDonghua", "en", ContentType.DONGHUA)
internal class LuciferDonghuaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.LUCIFERDONGHUA) {
	override val configKeyDomain = ConfigKey.Domain("luciferdonghua.org")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("ANILISTANIME", "AniList Anime", "en", ContentType.ANIME)
internal class AniListAnimeParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.ANILISTANIME, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("graphql.anilist.co")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY, SortOrder.UPDATED, SortOrder.RATING)
	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED, MangaState.UPCOMING),
	)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val sort = when (order) {
			SortOrder.UPDATED -> "UPDATED_AT_DESC"
			SortOrder.RATING -> "SCORE_DESC"
			else -> "POPULARITY_DESC"
		}
		val searchClause = if (!filter.query.isNullOrBlank()) ", search: \"${filter.query!!.replace("\"", "")}\"" else ""
		val query = """
			query {
			  Page(page: $page, perPage: $pageSize) {
			    media(type: ANIME, sort: $sort$searchClause) {
			      id title { english romaji } coverImage { large } status averageScore description(asHtml: false)
			      episodes genres studios(isMain: true) { nodes { name } }
			    }
			  }
			}
		""".trimIndent()
		val payload = JSONObject().put("query", query)
		val resp = webClient.httpPost("https://$domain", payload).parseJson()
		val media = resp.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
		return (0 until media.length()).mapNotNull { i ->
			val m = media.optJSONObject(i) ?: return@mapNotNull null
			val id = m.optInt("id", 0)
			if (id <= 0) return@mapNotNull null
			val titleObj = m.optJSONObject("title")
			val title = titleObj?.getStringOrNull("english") ?: titleObj?.getStringOrNull("romaji") ?: "Anime #$id"
			val status = when (m.getStringOrNull("status")) {
				"FINISHED" -> MangaState.FINISHED
				"NOT_YET_RELEASED" -> MangaState.UPCOMING
				else -> MangaState.ONGOING
			}
			val studios = m.optJSONObject("studios")?.optJSONArray("nodes")?.let { arr ->
				(0 until arr.length()).mapNotNull { idx -> arr.optJSONObject(idx)?.getStringOrNull("name") }.toSet()
			} ?: emptySet()
			val tags = m.optJSONArray("genres")?.let { arr ->
				(0 until arr.length()).mapNotNullTo(linkedSetOf()) { idx ->
					val g = arr.optString(idx).nullIfEmpty() ?: return@mapNotNullTo null
					MangaTag(title = g, key = g.lowercase(), source = source)
				}
			} ?: emptySet()
			val score = m.optInt("averageScore", 0)
			Manga(
				id = generateUid("/anime/$id"),
				title = title,
				altTitles = emptySet(),
				url = "/anime/$id",
				publicUrl = "https://anilist.co/anime/$id",
				rating = if (score > 0) (score / 100f).coerceIn(0f, 1f) else RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = m.optJSONObject("coverImage")?.getStringOrNull("large"),
				tags = tags,
				state = status,
				authors = studios,
				description = m.getStringOrNull("description"),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val id = manga.url.substringAfterLast('/').toIntOrNull() ?: return manga
		val query = "query { Media(id: $id, type: ANIME) { episodes nextAiringEpisode { episode } description(asHtml: false) } }"
		val resp = webClient.httpPost("https://$domain", JSONObject().put("query", query)).parseJson()
		val media = resp.optJSONObject("data")?.optJSONObject("Media") ?: return manga
		val totalEps = media.optInt("episodes", 0).takeIf { it > 0 }
			?: (media.optJSONObject("nextAiringEpisode")?.optInt("episode", 1)?.minus(1) ?: 0)
		val chapters = (1..totalEps.coerceAtLeast(0)).map { ep ->
			val epUrl = "/anime/$id/ep/$ep"
			MangaChapter(
				id = generateUid(epUrl),
				title = "Episode $ep",
				number = ep.toFloat(),
				volume = 0,
				url = epUrl,
				scanlator = "AniList",
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
		return manga.copy(
			description = media.getStringOrNull("description") ?: manga.description,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> =
		listOf(MangaPage(id = generateUid(chapter.url), url = "https://anilist.co${chapter.url}", preview = null, source = source))

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

@MangaSourceParser("HIANIME", "HiAnime", "en", ContentType.ANIME)
internal class HiAnimeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.HIANIME) {
	override val configKeyDomain = ConfigKey.Domain("hianime.to", "hianimez.to")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${q.replace(' ', '+')}&page=$page"
		return "https://$domain/${if (order == SortOrder.UPDATED) "recently-updated" else "most-popular"}?page=$page"
	}
}

@MangaSourceParser("DRAMACOOL", "DramaCool", "en", ContentType.DRAMA)
internal class DramaCoolParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMACOOL) {
	override val configKeyDomain = ConfigKey.Domain("wxx.dramacool.com.tr", "dramacool.com.tr")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		return "https://$domain/drama-list/page/$page/"
	}
}

@MangaSourceParser("KISSKH", "KissKH", "en", ContentType.DRAMA)
internal class KissKhParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KISSKH) {
	override val configKeyDomain = ConfigKey.Domain("kisskh.is", "kisskh.co", "kisskh.org")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${q.replace(' ', '+')}"
		return "https://$domain/page/$page/"
	}
}

@MangaSourceParser("ASIANC", "AsianC", "en", ContentType.DRAMA)
internal class AsianCParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ASIANC) {
	override val configKeyDomain = ConfigKey.Domain("asianc.id")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		return "https://$domain/page/$page/"
	}
}

@MangaSourceParser("MYASIANTV", "MyAsianTV", "en", ContentType.DRAMA)
internal class MyAsianTvParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.MYASIANTV) {
	override val configKeyDomain = ConfigKey.Domain("myasiantv.here", "myasiantv.ac")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${q.replace(' ', '+')}"
		return "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DRAMAHQ", "DramaHQ", "en", ContentType.DRAMA)
internal class DramaHqParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMAHQ) {
	override val configKeyDomain = ConfigKey.Domain("dramahq.tv")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${q.replace(' ', '+')}&page=$page"
		return "https://$domain/?page=$page"
	}
}
