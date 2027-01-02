package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.core.DownloadLinkExtractor
import io.github.yomitsuapp.parsers.core.PagedMangaParser
import io.github.yomitsuapp.parsers.core.StreamExtractor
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URLEncoder
import java.util.Base64
import java.util.EnumSet

/**
 * Shared modular parser base for YoMiTsu Anime, Donghua, and Drama streaming portals.
 *
 * Extracts:
 * - Full series metadata (title, cover, synopsis, studios, genres, status, rating)
 * - Deeply nested episode lists (`.eplister`, `.episodelist`, season tabs, `-episode-` anchors)
 * - Unwrapped streaming servers (`iframe[src]`, `iframe[data-src]`, base64 `<option value="PGlmcmFtZ...">`
 *   mirrors used by AnimeShinobi/Donghua WordPress themes, `<source src>`, JS `.m3u8`/`.mp4` streams)
 * - Extracted download mirrors prefixed with `"dl:"` for the Watch screen Download Pill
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

	protected open val cardSelector: String =
		"article.bs, .listupd article, .bs, .film_list-wrap .flw-item, .switch-block li, .slider-item, .slide-item, .item"
	protected open val episodeSelector: String =
		".eplister ul li a, .episodelist li a, .all-episode a, ul.list-episode li a, .episode-list a, .episodes a, .epcheck a"
	protected open val fallbackEpisodeSelector: String =
		"a[href*=\"-episode-\"], a[href*=\"/episode/\"], a[href*=\"/watch/\"]"
	protected open val studioSelector: String =
		".spe span:contains(Studio) a, .info-content .studio a, [itemprop=productionCompany]"
	protected open val stateSelector: String = ".spe span:contains(Status), .status"
	protected open val tagSelector: String = ".genxed a, .genre-info a, .genres a, .tags a"
	protected open val descSelector: String = ".entry-content p, .desc, .synopsis, [itemprop=description]"

	protected abstract fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED, MangaState.UPCOMING),
	)

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("User-Agent", MOBILE_CHROME_UA)
		.set("Accept-Language", "en-US,en;q=0.9")
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildListUrl(page, order, filter)
		val doc = fetchWithMirrorFallback(url)
		val seen = hashSetOf<String>()
		return doc.select(cardSelector).mapNotNull { card ->
			val link = card.selectFirst("a[href]") ?: return@mapNotNull null
			val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (relUrl == "/" || relUrl.startsWith("#") || !seen.add(relUrl)) return@mapNotNull null
			val title = (
				card.selectFirst(".tt, h2, h3, .film-name a, .title, .name")?.text()
					?: link.attr("title").nullIfEmpty()
					?: link.text()
				).trim().nullIfEmpty() ?: return@mapNotNull null
			val img = card.selectFirst("img")
			val cover = listOfNotNull(
				img?.attrAsAbsoluteUrlOrNull("data-src"),
				img?.attrAsAbsoluteUrlOrNull("data-lazy-src"),
				img?.attrAsAbsoluteUrlOrNull("data-original"),
				img?.src(),
			).firstOrNull { !it.startsWith("data:", ignoreCase = true) }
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

	protected suspend fun fetchWithMirrorFallback(primaryUrl: String): Document {
		val candidates = linkedSetOf(primaryUrl)
		val path = primaryUrl.removePrefix("https://$domain").removePrefix("http://$domain")
		for (alt in configKeyDomain.presetValues) {
			candidates.add("https://$alt$path")
		}
		var lastErr: Throwable? = null
		for (u in candidates) {
			try {
				return webClient.httpGet(u).parseHtml()
			} catch (t: Throwable) {
				lastErr = t
			}
		}
		throw lastErr ?: IllegalStateException("All mirrors unreachable for $source")
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = fetchWithMirrorFallback(manga.url.toAbsoluteUrl(domain))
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
			else listOfNotNull(
				el.attrAsAbsoluteUrlOrNull("data-src"),
				el.attrAsAbsoluteUrlOrNull("data-lazy-src"),
				el.src(),
			).firstOrNull { !it.startsWith("data:", ignoreCase = true) }
		} ?: manga.coverUrl
		val episodes = parseEpisodes(doc, manga.url)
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

	protected open fun parseEpisodes(doc: Document): List<MangaChapter> = parseEpisodes(doc, null)

	protected open fun parseEpisodes(doc: Document, seriesUrl: String?): List<MangaChapter> {
		val cleanDoc = doc.clone()
		cleanDoc.select(NOISE_EPISODE_CONTAINERS).remove()

		val seen = hashSetOf<String>()
		fun collect(elements: org.jsoup.select.Elements, requireSlugMatch: String?): List<Pair<String, String>> {
			val collected = mutableListOf<Pair<String, String>>()
			for (a in elements) {
				val href = a.attrAsRelativeUrl("href").nullIfEmpty() ?: continue
				if (href.startsWith("#") || href.startsWith("javascript:")) continue
				val lower = href.lowercase()
				if (SKIP_LINK_SUBSTRINGS.any { lower.contains(it) }) continue
				if (requireSlugMatch != null && !lower.contains(requireSlugMatch)) continue
				if (!seen.add(href)) continue
				val text = (a.selectFirst(".epl-num, .epl-title")?.text() ?: a.text()).trim()
					.replace(Regex("\\s+"), " ")
					.nullIfEmpty() ?: continue
				collected += href to text
			}
			return collected
		}

		val scopedSelectors = episodeSelector.split(',')
			.map { it.trim() }
			.filter { it.isNotEmpty() && !it.startsWith("a[href*=") }
		val greedySelectors = (
			episodeSelector.split(',').map { it.trim() }.filter { it.startsWith("a[href*=") } +
				fallbackEpisodeSelector.split(',').map { it.trim() }.filter { it.isNotEmpty() }
			).distinct()

		// 1. Try strict series-scoped containers sequentially and stop at the first non-empty match
		var raw: List<Pair<String, String>> = emptyList()
		for (sel in scopedSelectors) {
			val matched = runCatching { collect(cleanDoc.select(sel), null) }.getOrDefault(emptyList())
			if (matched.isNotEmpty()) {
				raw = matched
				break
			}
		}
		if (raw.isEmpty()) {
			for (sel in DEFAULT_SCOPED_EPISODE_SELECTORS) {
				val matched = runCatching { collect(cleanDoc.select(sel), null) }.getOrDefault(emptyList())
				if (matched.isNotEmpty()) {
					raw = matched
					break
				}
			}
		}

		// 2. Fallback to greedy link selectors only on the noise-stripped DOM, strictly scoped by series slug
		if (raw.isEmpty() && greedySelectors.isNotEmpty()) {
			val slug = extractSeriesSlug(seriesUrl)
			val combinedGreedy = greedySelectors.joinToString(", ")
			val greedyEls = runCatching { cleanDoc.select(combinedGreedy) }.getOrDefault(org.jsoup.select.Elements())
			if (slug != null) {
				seen.clear()
				raw = collect(greedyEls, slug)
			}
			if (raw.isEmpty()) {
				seen.clear()
				raw = collect(greedyEls, null)
			}
		}

		val ordered = raw.reversed()
		return ordered.mapChapters { i, (href, text) ->
			val num = Regex("(\\d+(?:\\.\\d+)?)").find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (i + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = text.take(80),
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

	private fun extractSeriesSlug(seriesUrl: String?): String? {
		if (seriesUrl.isNullOrBlank()) return null
		val path = seriesUrl.substringBefore('?').substringBefore('#').trimEnd('/')
		val segments = path.split('/').filter { it.isNotBlank() }
		val candidate = segments.lastOrNull()?.lowercase() ?: return null
		if (candidate.length < 4 || candidate in setOf("anime", "series", "drama", "watch", "title", "detail", "info")) {
			return null
		}
		return candidate.removeSuffix(".html").takeIf { it.length >= 4 }
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = fetchWithMirrorFallback(absUrl)
		val streams = linkedMapOf<String, String>() // URL -> exact website server label
		val extracted = StreamExtractor.extractStreams(doc, absUrl, originReferer = "https://$domain/")
		extracted.forEach { s ->
			streams.putIfAbsent(s.url, s.label)
		}

		// Download section mirrors (surfaced via "dl:" prefix to Watch Screen Download Pill)
		val downloads = linkedMapOf<String, String>()
		DownloadLinkExtractor.extractDownloads(doc, absUrl, maxLinks = 16).forEach { dl ->
			downloads.putIfAbsent(dl.url, dl.label)
		}

		if (streams.isEmpty()) streams[absUrl] = StreamExtractor.formatHostLabel(absUrl)
		// Concurrently unwrap direct .m3u8/.mp4 streams from up to 8 embed iframes (Semaphore(4))
		// so the fastest playable direct stream connects immediately without sequential stalling.
		val directStreams = linkedMapOf<String, String>()
		val candidates = streams.entries.take(8)
		val probed = coroutineScope {
			val sem = Semaphore(4)
			candidates.map { (candidate, label) ->
				async(Dispatchers.IO) {
					if (StreamExtractor.isDirectMediaUrl(candidate)) {
						candidate to label
					} else {
						sem.withPermit {
							withTimeoutOrNull(4_500L) {
								runCatching {
									val embedHtml = webClient.httpGet(candidate).use { it.body.string() }
									StreamExtractor.unwrapEmbedHtml(
										html = embedHtml,
										embedUrl = candidate,
										parentLabel = label,
										parentReferer = absUrl,
									).firstOrNull()?.let { unwrapped ->
										unwrapped.url to unwrapped.label
									}
								}.getOrNull()
							}
						}
					}
				}
			}.awaitAll().filterNotNull()
		}
		probed.forEach { (url, label) -> directStreams.putIfAbsent(url, label) }
		val out = mutableListOf<MangaPage>()
		directStreams.forEach { (s, label) ->
			out += MangaPage(id = generateUid(s), url = s, preview = label, source = source)
		}
		streams.entries.filterNot { it.key in directStreams }.forEach { (s, label) ->
			out += MangaPage(id = generateUid(s), url = s, preview = label, source = source)
		}
		downloads.entries.take(16).forEach { (d, label) ->
			out += MangaPage(id = generateUid("dl:$d"), url = "dl:$d", preview = label, source = source)
		}
		return out
	}

	private fun formatHostServerFallback(url: String): String {
		val lower = url.lowercase()
		val host = when {
			lower.contains("dailymotion") -> "Dailymotion"
			lower.contains("ok.ru") || lower.contains("odnoklassniki") -> "Ok.ru"
			lower.contains("odysee") -> "Odysee"
			lower.contains("dtube") || lower.contains("d.tube") -> "Dtube"
			lower.contains("rumble") -> "Rumble"
			lower.contains("mega.nz") -> "Mega"
			lower.contains("dood") || lower.contains("my3cloud") -> "DoodStream"
			lower.contains("streamtape") -> "StreamTape"
			lower.contains("vidhide") -> "VidHide"
			lower.contains("mixdrop") -> "MixDrop"
			lower.contains("mp4upload") -> "MP4Upload"
			lower.contains("streamwish") -> "StreamWish"
			lower.contains("voe.") -> "VOE"
			else -> url.removePrefix("https://").removePrefix("http://").substringBefore("/").removePrefix("www.")
				.substringBefore('.').replaceFirstChar { it.uppercase() }.ifBlank { "Stream" }
		}
		val lang = when {
			lower.contains("eng") -> "English"
			lower.contains("indo") -> "Indonesia"
			lower.contains("sub") -> "Sub"
			else -> null
		}
		return if (lang != null) "$host • $lang" else "$host Mirror"
	}

	override suspend fun getPageUrl(page: MangaPage): String = page.url

	private companion object {
		const val NOISE_EPISODE_CONTAINERS =
			"aside, #sidebar, .sidebar, .sidebar-wrapper, .widget, .widgets, .related, .related-series, " +
				".recommended, .popular, .bixbox.hothome, .latest-episodes, .mini-list, .film_list-wrap, footer, header, nav"
		val DEFAULT_SCOPED_EPISODE_SELECTORS = listOf(
			".eplister ul li a",
			".episodelist li a",
			".ssl-item.ep-item",
			"ul.episodios li a",
			".all-episode a",
			"ul.list-episode li a",
			".episode-list a",
			".episodes a",
			".epcheck a",
			".newmanga li a",
		)
		val SKIP_LINK_SUBSTRINGS = listOf(
			"facebook.com", "twitter.com", "x.com", "whatsapp", "t.me/share",
			"pinterest", "instagram.com", "youtube.com/share", "/wp-login",
		)
	}
}

private fun encodeQuery(q: String): String = URLEncoder.encode(q.trim(), "UTF-8")

// ---------------------------------------------------------------------------
// DONGHUA (Live-Verified 200 OK Modular Parsers)
// ---------------------------------------------------------------------------

@MangaSourceParser("ANIMEXIN", "AnimeXin", "en", ContentType.DONGHUA)
internal class AnimeXinParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEXIN, pageSize = 30) {
	override val configKeyDomain = ConfigKey.Domain("animexin.dev")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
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
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("DONGHUA4K", "Donghua4K", "en", ContentType.DONGHUA)
internal class Donghua4KParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DONGHUA4K) {
	override val configKeyDomain = ConfigKey.Domain("donghua4k.net")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("ANIMEKHOR", "AnimeKhor", "en", ContentType.DONGHUA)
internal class AnimeKhorParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEKHOR) {
	override val configKeyDomain = ConfigKey.Domain("animekhor.org")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("LMANIME", "LMAnime", "en", ContentType.DONGHUA)
internal class LmAnimeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.LMANIME) {
	override val configKeyDomain = ConfigKey.Domain("lmanime.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("CHIKIANIMATION", "ChikiAnimation", "en", ContentType.DONGHUA)
internal class ChikiAnimationParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.CHIKIANIMATION) {
	override val configKeyDomain = ConfigKey.Domain("chikianimation.online")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("ANIME4I", "Anime4i", "en", ContentType.DONGHUA)
internal class Anime4iParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIME4I) {
	override val configKeyDomain = ConfigKey.Domain("anime4i.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("MYDONGHUA", "MyDonghua", "en", ContentType.DONGHUA)
internal class MyDonghuaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.MYDONGHUA) {
	override val configKeyDomain = ConfigKey.Domain("mydonghua.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("NARULDONGHUA", "NarulDonghua", "en", ContentType.DONGHUA)
internal class NarulDonghuaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.NARULDONGHUA) {
	override val configKeyDomain = ConfigKey.Domain("naruldonghua.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/anime/?page=$page&order=$ord"
	}
}

@MangaSourceParser("WOWTOPIX", "WowTopix", "en", ContentType.DONGHUA)
internal class WowTopixParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.WOWTOPIX) {
	override val configKeyDomain = ConfigKey.Domain("wowtopix.com")
	override val cardSelector = "article.entry, article.post, article.type-post"
	override val episodeSelector = "article.entry h2 a[href], article.entry .entry-title a[href], h2.entry-title a[href], h3.entry-title a[href]"
	override val fallbackEpisodeSelector = "a[href*=\"-episode-\"]"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val doc = fetchWithMirrorFallback(buildListUrl(page, order, filter))
		val seen = hashSetOf<String>()
		return doc.select(cardSelector).mapNotNull { card ->
			val link = card.selectFirst("h2 a[href], h3 a[href], a[href*='-episode-'], a[href]") ?: return@mapNotNull null
			val epHref = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			val catClass = card.classNames().firstOrNull { it.startsWith("category-") && it != "category-uncategorized" }
			val seriesUrl = if (catClass != null) {
				"/category/${catClass.removePrefix("category-")}/"
			} else {
				epHref
			}
			if (!seen.add(seriesUrl)) return@mapNotNull null
			val rawTitle = (card.selectFirst("h2, h3, .entry-title")?.text() ?: link.text()).trim()
			val cleanTitle = if (catClass != null) {
				rawTitle.replace(Regex("""\s+Episode\s+\d+.*$""", RegexOption.IGNORE_CASE), "").trim()
					.ifEmpty { rawTitle }
			} else {
				rawTitle
			}
			if (cleanTitle.isEmpty()) return@mapNotNull null
			val img = card.selectFirst("img")
			val cover = img?.attrAsAbsoluteUrlOrNull("data-src") ?: img?.src()
			Manga(
				id = generateUid(seriesUrl),
				title = cleanTitle,
				altTitles = emptySet(),
				url = seriesUrl,
				publicUrl = seriesUrl.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = MangaState.ONGOING,
				authors = emptySet(),
				source = source,
			)
		}
	}
}

@MangaSourceParser("LUCIFERDONGHUA", "LuciferDonghua", "en", ContentType.DONGHUA)
internal class LuciferDonghuaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.LUCIFERDONGHUA) {
	override val configKeyDomain = ConfigKey.Domain("luciferdonghua.org")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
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

	private fun absMedia(raw: String?): String? {
		val trimmed = raw?.trim()?.nullIfEmpty() ?: return null
		return when {
			trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
			trimmed.startsWith("//") -> "https:$trimmed"
			trimmed.startsWith("/") -> "https://$domain$trimmed"
			else -> "https://$domain/$trimmed"
		}
	}

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/api/search?q=${encodeQuery(q)}"
		} else if (order == SortOrder.UPDATED) {
			"https://$domain/api/series/latest-updates?page=$page&limit=$pageSize"
		} else {
			"https://$domain/api/series/popular?tab=weekly&limit=$pageSize&page=$page"
		}
		val raw = webClient.httpGet(url).use { it.body.string() }.trimStart()
		val arr = if (raw.startsWith("[")) {
			JSONArray(raw)
		} else {
			val json = JSONObject(raw)
			json.optJSONArray("data") ?: json.optJSONArray("series") ?: return emptyList()
		}
		val seen = hashSetOf<String>()
		return (0 until arr.length()).mapNotNull { i ->
			val o = arr.optJSONObject(i) ?: return@mapNotNull null
			val slug = o.getStringOrNull("slug") ?: o.getStringOrNull("series_slug")
				?: o.getStringOrNull("id") ?: return@mapNotNull null
			val path = "/series/$slug"
			if (!seen.add(path)) return@mapNotNull null
			val title = o.getStringOrNull("title") ?: o.getStringOrNull("series_title") ?: slug
			val cover = absMedia(
				o.getStringOrNull("poster_url")
					?: o.getStringOrNull("cover_url")
					?: o.getStringOrNull("series_poster")
					?: o.getStringOrNull("series_cover")
					?: o.getStringOrNull("cover")
					?: o.getStringOrNull("poster"),
			)
			val statusStr = o.getStringOrNull("release_status")?.lowercase().orEmpty()
			val state = when {
				statusStr.contains("complet") -> MangaState.FINISHED
				statusStr.contains("ongoing") -> MangaState.ONGOING
				else -> MangaState.ONGOING
			}
			Manga(
				id = generateUid(path),
				title = title,
				altTitles = emptySet(),
				url = path,
				publicUrl = path.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = state,
				authors = emptySet(),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val slug = manga.url.trimEnd('/').substringAfterLast('/')
		val data = webClient.httpGet("https://$domain/api/series/$slug").parseJson().let { it.optJSONObject("data") ?: it }
		val collectedEps = mutableListOf<JSONObject>()
		var rangeStart = 1
		while (rangeStart <= 2500) {
			val rangeEnd = rangeStart + 499
			val batch = runCatching {
				val epJson = webClient.httpGet("https://$domain/api/series/$slug/episodes?sort=asc&rangeStart=$rangeStart&rangeEnd=$rangeEnd").parseJson()
				epJson.optJSONArray("episodes") ?: epJson.optJSONArray("data")
			}.getOrNull() ?: break
			if (batch.length() == 0) break
			for (i in 0 until batch.length()) {
				batch.optJSONObject(i)?.let(collectedEps::add)
			}
			if (batch.length() < 500) break
			rangeStart += 500
		}
		val epArr = if (collectedEps.isNotEmpty()) {
			JSONArray().also { arr -> collectedEps.forEach(arr::put) }
		} else {
			data.optJSONArray("episodes")
		}
		val chapters = if (epArr != null) {
			(0 until epArr.length()).mapNotNull { i ->
				val ep = epArr.optJSONObject(i) ?: return@mapNotNull null
				val epNum = ep.optDouble("episode_number", ep.optDouble("number", (i + 1).toDouble()))
				val numInt = if (epNum == epNum.toInt().toDouble()) epNum.toInt().toString() else epNum.toString()
				val epUrl = "/api/series/$slug/episode/$numInt"
				MangaChapter(
					id = generateUid(epUrl),
					title = ep.getStringOrNull("title") ?: "Episode $numInt",
					number = epNum.toFloat(),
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
		val tags = data.optJSONArray("genres")?.let { arr ->
			(0 until arr.length()).mapNotNullTo(linkedSetOf()) { i ->
				val g = arr.optJSONObject(i) ?: return@mapNotNullTo null
				val name = g.getStringOrNull("name")?.trim()?.nullIfEmpty() ?: return@mapNotNullTo null
				val key = g.getStringOrNull("slug")?.trim()?.nullIfEmpty() ?: name.lowercase().replace(' ', '-')
				MangaTag(title = name, key = key, source = source)
			}
		}.orEmpty()
		val statusStr = data.getStringOrNull("release_status")?.lowercase().orEmpty()
		return manga.copy(
			title = data.getStringOrNull("title") ?: manga.title,
			coverUrl = absMedia(data.getStringOrNull("poster_url") ?: data.getStringOrNull("cover_url")) ?: manga.coverUrl,
			description = data.getStringOrNull("synopsis") ?: data.getStringOrNull("description") ?: manga.description,
			authors = setOfNotNull(data.getStringOrNull("studio")?.nullIfEmpty()).ifEmpty { manga.authors },
			tags = tags.ifEmpty { manga.tags },
			state = if (statusStr.contains("complet")) MangaState.FINISHED else MangaState.ONGOING,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val epApiUrl = if (chapter.url.startsWith("http")) chapter.url else "https://$domain${chapter.url}"
		val json = runCatching { webClient.httpGet(epApiUrl).parseJson() }.getOrNull()
		val servers = json?.optJSONArray("servers")
		if (servers != null && servers.length() > 0) {
			val srcRegex = Regex("""src\s*=\s*["']((?:https?:)?//[^"']+)["']""", RegexOption.IGNORE_CASE)
			val out = ArrayList<MangaPage>(servers.length())
			for (i in 0 until servers.length()) {
				val s = servers.optJSONObject(i) ?: continue
				val rawEmbed = s.getStringOrNull("embed_url")?.trim() ?: continue
				val streamUrl = (srcRegex.find(rawEmbed)?.groupValues?.getOrNull(1) ?: rawEmbed).let {
					if (it.startsWith("//")) "https:$it" else it
				}
				if (!streamUrl.startsWith("http")) continue
				val label = s.getStringOrNull("server_name")?.trim()?.nullIfEmpty()
					?: s.getStringOrNull("server_label")?.trim()?.nullIfEmpty()
					?: "Server ${i + 1}"
				out += MangaPage(
					id = generateUid("$epApiUrl#$i:$streamUrl"),
					url = streamUrl,
					preview = label,
					source = source,
				)
			}
			if (out.isNotEmpty()) return out
		}
		return listOf(MangaPage(id = generateUid(epApiUrl), url = epApiUrl, preview = null, source = source))
	}

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

// ---------------------------------------------------------------------------
// ANIME (Live-Verified Modular Parsers)
// ---------------------------------------------------------------------------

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
		val resp = webClient.httpPost("https://$domain", JSONObject().put("query", query)).parseJson()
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
	override val configKeyDomain = ConfigKey.Domain("hianime.to", "aniwatchtv.ro", "hianimez.to", "hianime.sx", "hianime.bz")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${encodeQuery(q)}&page=$page"
		return "https://$domain/${if (order == SortOrder.UPDATED) "recently-updated" else "most-popular"}?page=$page"
	}
}

@MangaSourceParser("ANIMECUBE", "AnimeCube", "en", ContentType.ANIME)
internal class AnimeCubeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMECUBE) {
	override val configKeyDomain = ConfigKey.Domain("animecube.live")
	override val cardSelector = "article.group, article.recently-updated-release, a[href^='/watch/']"
	override val episodeSelector = "a.episode-pill[href^='/watch/'], .episode-pill-grid a[href^='/watch/']"
	override val fallbackEpisodeSelector = "a[href^='/watch/']"
	override val descSelector = ".anime-info_description__s_yVO p, .watch-page-info-card p, [itemprop=description]"
	override val tagSelector = ".watch-page-classification-tag, button.watch-page-classification-tag"
	override val stateSelector = ".anime-info_status__Yrfc5, span.poster-label[data-tone]"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/catalog?q=${encodeQuery(q)}&page=$page"
		val sort = if (order == SortOrder.UPDATED) "latest" else "popular"
		return if (page <= 1) "https://$domain/catalog?sort=$sort" else "https://$domain/catalog?sort=$sort&page=$page"
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val base = super.getDetails(manga)
		if (!base.chapters.isNullOrEmpty()) return base
		val rawHtml = runCatching { webClient.httpGet(manga.url.toAbsoluteUrl(domain)).use { it.body.string() } }.getOrNull().orEmpty()
		val normalized = rawHtml.replace("\\\"", "\"")
		val codeRegex = Regex(""""episodeCode"\s*:\s*"([a-z0-9]{4,16})"""")
		val seen = linkedSetOf<String>()
		codeRegex.findAll(normalized).forEach { m -> seen.add(m.groupValues[1]) }
		if (seen.isEmpty()) return base
		val chapters = seen.mapIndexed { idx, code ->
			val epUrl = "/watch/$code"
			MangaChapter(
				id = generateUid(epUrl),
				title = "Episode ${idx + 1}",
				number = (idx + 1).toFloat(),
				volume = 0,
				url = epUrl,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
		return base.copy(chapters = chapters)
	}
}

@MangaSourceParser("ANIMEKILL", "AnimeKill", "en", ContentType.DONGHUA)
internal class AnimeKillParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.ANIMEKILL, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("animekill.com")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY, SortOrder.UPDATED)
	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED),
	)

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("User-Agent", MOBILE_CHROME_UA)
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		if (page > 1) return emptyList()
		val q = filter.query?.trim()
		val items: JSONArray = if (!q.isNullOrEmpty()) {
			val root = webClient.httpGet("https://$domain/api/data/search?q=${encodeQuery(q)}&limit=24").parseJson()
			root.optJSONObject("data")?.optJSONArray("results") ?: JSONArray()
		} else {
			val root = webClient.httpGet("https://$domain/api/data/home").parseJson()
			when (order) {
				SortOrder.UPDATED -> root.optJSONArray("recentUpdate3D") ?: root.optJSONArray("recentUpdate2D")
				else -> root.optJSONArray("popularAnime") ?: root.optJSONArray("topBannerAnime")
			} ?: JSONArray()
		}
		return (0 until items.length()).mapNotNull { idx ->
			val o = items.optJSONObject(idx) ?: return@mapNotNull null
			val slug = o.getStringOrNull("slug") ?: o.getStringOrNull("anime_id") ?: return@mapNotNull null
			val title = o.getStringOrNull("name") ?: o.getStringOrNull("title") ?: slug
			val poster = (o.getStringOrNull("small_poster") ?: o.getStringOrNull("image") ?: o.getStringOrNull("large_poster"))
				?.let { if (it.startsWith("http")) it else "https://$domain$it" }
			val rel = "/anime/$slug"
			val statusRaw = o.getStringOrNull("status")?.lowercase().orEmpty()
			val state = when {
				statusRaw.contains("complet") -> MangaState.FINISHED
				statusRaw.contains("ongoing") || statusRaw.contains("air") -> MangaState.ONGOING
				else -> null
			}
			val genres = o.optJSONArray("genres")?.let { arr ->
				(0 until arr.length()).mapNotNullTo(linkedSetOf()) { gi ->
					arr.optString(gi).trim().nullIfEmpty()?.let { g ->
						MangaTag(title = g, key = g.lowercase().replace(' ', '-'), source = source)
					}
				}
			}.orEmpty()
			Manga(
				id = generateUid(rel),
				title = title,
				altTitles = setOfNotNull(o.getStringOrNull("synonyms")),
				url = rel,
				publicUrl = "https://$domain$rel",
				rating = o.optDouble("score", 0.0).takeIf { it > 0.0 }?.div(10.0)?.toFloat()?.coerceIn(0f, 1f) ?: RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = poster,
				tags = genres,
				state = state,
				authors = emptySet(),
				description = o.getStringOrNull("description"),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val slug = manga.url.substringAfterLast('/').trim('/')
		val root = webClient.httpGet("https://$domain/api/data/anime/$slug").parseJson()
		val anime = root.optJSONObject("anime")
		val epArr = root.optJSONArray("episodeNumbers")
		val chapters = if (epArr != null && epArr.length() > 0) {
			(0 until epArr.length()).mapNotNull { i ->
				val epStr = epArr.opt(i)?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
				val epNum = epStr.toFloatOrNull() ?: (i + 1).toFloat()
				val epUrl = "/api/data/parser/$slug/$epStr"
				MangaChapter(
					id = generateUid(epUrl),
					title = "Episode $epStr",
					number = epNum,
					volume = 0,
					url = epUrl,
					scanlator = "AnimeKill",
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}.sortedBy { it.number }
		} else {
			val total = root.optInt("totalEpisodes", root.optInt("maxEpisode", 0))
			(1..total.coerceAtLeast(0)).map { ep ->
				val epUrl = "/api/data/parser/$slug/$ep"
				MangaChapter(
					id = generateUid(epUrl),
					title = "Episode $ep",
					number = ep.toFloat(),
					volume = 0,
					url = epUrl,
					scanlator = "AnimeKill",
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		}
		return manga.copy(
			title = anime?.getStringOrNull("name") ?: manga.title,
			description = anime?.getStringOrNull("description") ?: manga.description,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val root = webClient.httpGet(absUrl).parseJson()
		val arr = root.optJSONArray("data") ?: return emptyList()
		val out = mutableListOf<MangaPage>()
		val seen = hashSetOf<String>()
		for (i in 0 until arr.length()) {
			val o = arr.optJSONObject(i) ?: continue
			val streamUrl = o.getStringOrNull("decodeUrl")?.trim()?.takeIf { it.startsWith("http") } ?: continue
			if (!seen.add(streamUrl)) continue
			val label = o.getStringOrNull("serverName")?.trim()?.takeIf { it.isNotEmpty() }
				?: StreamExtractor.formatHostLabel(streamUrl)
			out += MangaPage(id = generateUid(streamUrl), url = streamUrl, preview = label, source = source)
		}
		return out
	}

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

// ---------------------------------------------------------------------------
// DRAMA (Native KissKH JSON API + Live-Verified 200 OK Modular Parsers)
// ---------------------------------------------------------------------------

@MangaSourceParser("KISSKH", "KissKH", "en", ContentType.DRAMA)
internal class KissKhParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.KISSKH, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("kisskh.is", "kisskh.co", "kisskh.org")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY, SortOrder.UPDATED)
	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/api/DramaList/Search?q=${encodeQuery(q)}&type=0"
		} else {
			val ord = if (order == SortOrder.UPDATED) 2 else 1
			"https://$domain/api/DramaList/List?page=$page&type=0&sub=0&country=0&status=0&order=$ord&pageSize=$pageSize"
		}
		val rawText = webClient.httpGet(url).use { it.body.string() }
		val arr: JSONArray = if (rawText.trimStart().startsWith("[")) {
			JSONArray(rawText)
		} else {
			JSONObject(rawText).optJSONArray("data") ?: return emptyList()
		}
		return (0 until arr.length()).mapNotNull { i ->
			val o = arr.optJSONObject(i) ?: return@mapNotNull null
			val id = o.optInt("id", 0)
			if (id <= 0) return@mapNotNull null
			val title = o.getStringOrNull("title") ?: "Drama #$id"
			val rel = "/Drama/$id"
			Manga(
				id = generateUid(rel),
				title = title,
				altTitles = emptySet(),
				url = rel,
				publicUrl = "https://$domain/Drama/$id",
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = o.getStringOrNull("thumbnail"),
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val id = manga.url.substringAfterLast('/').toIntOrNull() ?: return manga
		val json = webClient.httpGet("https://$domain/api/DramaList/Drama/$id").parseJson()
		val statusRaw = json.getStringOrNull("status")?.lowercase().orEmpty()
		val state = when {
			statusRaw.contains("complet") -> MangaState.FINISHED
			statusRaw.contains("upcoming") -> MangaState.UPCOMING
			else -> MangaState.ONGOING
		}
		val epArr = json.optJSONArray("episodes") ?: JSONArray()
		val chapters = (0 until epArr.length()).mapNotNull { i ->
			val ep = epArr.optJSONObject(i) ?: return@mapNotNull null
			val eid = ep.optInt("id", 0)
			val num = ep.optDouble("number", (i + 1).toDouble()).toFloat()
			val epUrl = "/Drama/$id/Episode-$num?id=$id&ep=$eid"
			MangaChapter(
				id = generateUid(epUrl),
				title = "Episode ${if (num % 1f == 0f) num.toInt() else num}",
				number = num,
				volume = 0,
				url = epUrl,
				scanlator = "KissKH",
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}.reversed()
		return manga.copy(
			title = json.getStringOrNull("title") ?: manga.title,
			description = json.getStringOrNull("description") ?: manga.description,
			coverUrl = json.getStringOrNull("thumbnail") ?: manga.coverUrl,
			state = state,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> =
		listOf(MangaPage(id = generateUid(chapter.url), url = chapter.url.toAbsoluteUrl(domain), preview = null, source = source))

	override suspend fun getPageUrl(page: MangaPage): String = page.url
}

@MangaSourceParser("DRAMACOOL", "DramaCool", "en", ContentType.DRAMA)
internal class DramaCoolParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMACOOL) {
	override val configKeyDomain = ConfigKey.Domain("dramacool.com.tr", "wxx.dramacool.com.tr")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		return "https://$domain/drama-list/page/$page/"
	}
}

@MangaSourceParser("ASIANC", "AsianC", "en", ContentType.DRAMA)
internal class AsianCParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ASIANC) {
	override val configKeyDomain = ConfigKey.Domain("asianc.id")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encodeQuery(q)}"
		return "https://$domain/page/$page/"
	}
}

@MangaSourceParser("ASIANLOAD", "AsianLoad", "en", ContentType.DRAMA)
internal class AsianLoadParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ASIANLOAD) {
	override val configKeyDomain = ConfigKey.Domain("asianload.org")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DRAMANICE", "DramaNice", "en", ContentType.DRAMA)
internal class DramaNiceParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMANICE) {
	override val configKeyDomain = ConfigKey.Domain("dramanice.cl", "dramanice.cyou")
	override val cardSelector = "article.bs, .listupd article, .item, a[href*='/drama/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("KISSASIA", "KissAsia", "en", ContentType.DRAMA)
internal class KissAsiaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KISSASIA) {
	override val configKeyDomain = ConfigKey.Domain("kissasia.cam")
	override val cardSelector = "article.item.tvshows, article.item"
	override val descSelector = "#info .wp-content .dp-synopsis-body p, .wp-content p, [itemprop=description]"
	override val tagSelector = ".sheader .sgeneros a, .genres a"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override fun parseEpisodes(doc: Document): List<MangaChapter> {
		val base = super.parseEpisodes(doc)
		if (base.isNotEmpty()) return base
		val buttons = doc.select(".episode-list[data-sbvp-list] button.episode-item")
		val canonical = doc.selectFirst("link[rel=canonical]")?.attr("href")
			?.substringAfter(domain)?.ifBlank { null } ?: ""
		return buttons.mapChapters { idx, btn ->
			val epNum = btn.attr("data-ep").toFloatOrNull() ?: (idx + 1).toFloat()
			val epLabel = btn.text().replace(Regex("\\s+"), " ").trim().ifBlank { "Episode ${idx + 1}" }
			val epUrl = if (canonical.isNotEmpty()) "$canonical?ep=${epNum.toInt()}" else "?ep=${epNum.toInt()}"
			MangaChapter(
				id = generateUid(epUrl),
				title = epLabel,
				number = epNum,
				volume = 0,
				url = epUrl,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
	}
}

@MangaSourceParser("KISSBAE", "KissBae", "en", ContentType.DRAMA)
internal class KissBaeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KISSBAE) {
	override val configKeyDomain = ConfigKey.Domain("kissbae.com")
	override val cardSelector = ".cards-grid-wrapper .sw-item, .sw-item"
	override val descSelector = ".detail-more .description, .description, [itemprop=description]"
	override val tagSelector = ".hl-tags a.tag-topic, a[href^='/genre/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/browse?q=${encodeQuery(q)}&page=$page"
		return if (page <= 1) "https://$domain/browse" else "https://$domain/browse?page=$page"
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = fetchWithMirrorFallback(manga.url.toAbsoluteUrl(domain))
		val title = doc.selectFirst("h1.heading-md.media-name, h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title
		val desc = doc.selectFirst(descSelector)?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val cover = doc.selectFirst(".ds-info .v-thumbnail img[src]")?.attrAsAbsoluteUrlOrNull("src") ?: manga.coverUrl
		val tags = doc.select(tagSelector).mapNotNullTo(linkedSetOf()) { el ->
			val label = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
			MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
		}
		val watchPath = manga.url.replaceFirst("/movie/", "/watch/")
		val epButtons = doc.select("button.item[title^='Episode'], button.item .ep-name")
		val epNums = epButtons.mapNotNull { el ->
			val label = el.attr("title").ifBlank { el.text() }
			Regex("""(\d+)""").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull()
		}.distinct().sorted()
		val chapters = if (epNums.isNotEmpty()) {
			epNums.map { n ->
				val url = "$watchPath?ep=$n"
				MangaChapter(
					id = generateUid(url),
					title = "Episode $n",
					number = n.toFloat(),
					volume = 0,
					url = url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		} else {
			listOf(
				MangaChapter(
					id = generateUid(watchPath),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = watchPath,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			)
		}
		return manga.copy(
			title = title,
			coverUrl = cover,
			description = desc,
			tags = tags.ifEmpty { manga.tags },
			chapters = chapters,
		)
	}
}

@MangaSourceParser("KSHOW123", "KShow123", "en", ContentType.DRAMA)
internal class KShow123Parser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KSHOW123) {
	override val configKeyDomain = ConfigKey.Domain("kshow123.tv")
	override val cardSelector = "a[href^='/show/']:not([href='/show/latest/']):not([href='/show/popular/']):not([href='/show/rated/']):not([href*='/episode-'])"
	override val episodeSelector = "a[href*='/episode-']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search/${encodeQuery(q)}/"
		return "https://$domain/show/${if (order == SortOrder.UPDATED) "latest" else "popular"}/?page=$page"
	}
}

@MangaSourceParser("ONETOUCHTV", "OneTouchTV", "en", ContentType.DRAMA)
internal class OneTouchTvParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ONETOUCHTV) {
	override val configKeyDomain = ConfigKey.Domain("onetouchtv.xyz")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encodeQuery(q)}"
		return "https://$domain/"
	}
}

@MangaSourceParser("ONLYKDRAMA", "OnlyKDrama", "en", ContentType.DRAMA)
internal class OnlyKDramaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ONLYKDRAMA) {
	override val configKeyDomain = ConfigKey.Domain("onlykdrama.love", "onlykdrama.top")
	override val cardSelector = "article.bs, article.item, .item, a[href*='/drama/']"
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DRAMADEX", "DramaDex", "en", ContentType.DRAMA)
internal class DramaDexParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMADEX) {
	override val configKeyDomain = ConfigKey.Domain("www.dramadex.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DRAMAHQ", "DramaHQ", "en", ContentType.DRAMA)
internal class DramaHqParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMAHQ) {
	override val configKeyDomain = ConfigKey.Domain("dramahq.tv", "dramahq.net", "dramahq.org")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encodeQuery(q)}&page=$page"
		return "https://$domain/?page=$page"
	}
}

@MangaSourceParser("MKVDRAMA", "MKVDrama", "en", ContentType.DRAMA)
internal class MkvDramaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.MKVDRAMA) {
	override val configKeyDomain = ConfigKey.Domain("mkvdrama.net", "mkvdrama.org", "mkvdrama.me")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DRAMADAY", "DramaDay", "en", ContentType.DRAMA)
internal class DramaDayParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DRAMADAY) {
	override val configKeyDomain = ConfigKey.Domain("dramaday.me", "dramaday.net")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("ANIMELOADS", "AnimeLoads", "en", ContentType.ANIME)
internal class AnimeLoadsParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMELOADS) {
	override val configKeyDomain = ConfigKey.Domain("www.animeloads.org", "animeloads.org")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("DONGHUANATION", "DonghuaNation", "en", ContentType.DONGHUA)
internal class DonghuaNationParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.DONGHUANATION) {
	override val configKeyDomain = ConfigKey.Domain("donghuanation.com", "donghuanation.net", "donghuanation.org")
	override val cardSelector = "a[href^='/anime/'], article.bs, .listupd article"
	override val episodeSelector = "a[href^='/watch/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val epUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = fetchWithMirrorFallback(epUrl)
		val configNodes = doc.select("[data-player-config-url]")
		if (configNodes.isNotEmpty()) {
			val seen = hashSetOf<String>()
			val out = ArrayList<MangaPage>()
			for (el in configNodes) {
				val relCfg = el.attr("data-player-config-url").replace("&amp;", "&").trim()
				if (relCfg.isEmpty() || !seen.add(relCfg)) continue
				val cfgUrl = relCfg.toAbsoluteUrl(domain)
				val label = el.text().replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() && it.length <= 40 }
				val json = runCatching { webClient.httpGet(cfgUrl).parseJson() }.getOrNull() ?: continue
				val provider = json.getStringOrNull("provider")?.lowercase().orEmpty()
				val videoId = json.getStringOrNull("video_id")?.trim()
				val streamUrl = when {
					provider == "dailymotion" && !videoId.isNullOrEmpty() -> {
						val pid = json.getStringOrNull("player_id")?.trim().orEmpty().ifEmpty { "x1j18a" }
						"https://geo.dailymotion.com/player/$pid.html?video=$videoId"
					}
					else -> {
						val embedRaw = json.getStringOrNull("embed_url")?.trim() ?: continue
						decodeEmbedPayloadUrl(embedRaw) ?: embedRaw.toAbsoluteUrl(domain)
					}
				}
				val serverLabel = label ?: when {
					provider == "dailymotion" -> "Dailymotion"
					provider == "rumble" -> "Rumble"
					else -> provider.replaceFirstChar { it.uppercaseChar() }.ifEmpty { "Server ${out.size + 1}" }
				}
				out += MangaPage(
					id = generateUid("$epUrl#$streamUrl"),
					url = streamUrl,
					preview = serverLabel,
					source = source,
				)
			}
			if (out.isNotEmpty()) return out
		}
		return super.getPages(chapter)
	}

	private fun decodeEmbedPayloadUrl(embedPath: String): String? {
		val token = embedPath.substringAfter("/stream/embed/", "").substringBefore('?').trim()
		if (token.length < 12) return null
		val padded = token + "=".repeat((4 - token.length % 4) % 4)
		return runCatching {
			val raw = Base64.getUrlDecoder().decode(padded).decodeToString()
			JSONObject(raw).getStringOrNull("u")?.replace("\\/", "/")?.takeIf { it.startsWith("http") }
		}.getOrNull()
	}
}

@MangaSourceParser("ANILISTDONGHUA", "AniList Donghua", "zh", ContentType.DONGHUA)
internal class AniListDonghuaParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.ANILISTDONGHUA, pageSize = 24) {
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
			    media(type: ANIME, countryOfOrigin: CN, sort: $sort$searchClause) {
			      id title { english romaji } coverImage { large } status averageScore description(asHtml: false)
			      episodes genres studios(isMain: true) { nodes { name } }
			    }
			  }
			}
		""".trimIndent()
		val resp = webClient.httpPost("https://$domain", JSONObject().put("query", query)).parseJson()
		val media = resp.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
		return (0 until media.length()).mapNotNull { i ->
			val m = media.optJSONObject(i) ?: return@mapNotNull null
			val id = m.optInt("id", 0)
			if (id <= 0) return@mapNotNull null
			val titleObj = m.optJSONObject("title")
			val title = titleObj?.getStringOrNull("english") ?: titleObj?.getStringOrNull("romaji") ?: "Donghua #$id"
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
				id = generateUid("/donghua/$id"),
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
				scanlator = "AniList Donghua",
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

@MangaSourceParser("MYASIANTV", "MyAsianTV", "en", ContentType.DRAMA)
internal class MyAsianTvParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.MYASIANTV) {
	override val configKeyDomain = ConfigKey.Domain("myasiantv.here", "myasiantv.ac")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

private const val MOBILE_CHROME_UA =
	"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
