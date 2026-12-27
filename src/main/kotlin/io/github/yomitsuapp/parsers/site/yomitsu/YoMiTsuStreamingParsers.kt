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
		".eplister ul li a, .episodelist li a, .all-episode a, ul.list-episode li a, .episode-list a, .episodes a, .epcheck a, a[href*=\"-episode-\"], a[href*=\"/watch/\"]"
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

	private suspend fun fetchWithMirrorFallback(primaryUrl: String): Document {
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
			if (SKIP_LINK_SUBSTRINGS.any { lower.contains(it) }) {
				return@mapNotNull null
			}
			val text = (a.selectFirst(".epl-num, .epl-title")?.text() ?: a.text()).trim()
				.replace(Regex("\\s+"), " ")
				.nullIfEmpty() ?: return@mapNotNull null
			href to text
		}.reversed()
		return raw.mapChapters { i, (href, text) ->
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

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = fetchWithMirrorFallback(absUrl)
		val streams = linkedMapOf<String, String>() // URL -> exact website server label
		val downloads = linkedMapOf<String, String>() // URL -> exact download link label

		fun addStream(url: String, label: String?) {
			if (!url.startsWith("http") || url.contains("ads", true) || url.endsWith("video=")) return
			val cleanLabel = label?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
				?: formatHostServerFallback(url)
			// Prefer a real website label over an auto-generated fallback if already seen
			val existing = streams[url]
			if (existing == null || (label != null && existing.endsWith("Mirror"))) {
				streams[url] = cleanLabel
			}
		}

		// 1. Direct iframe embed players
		doc.select("iframe[src], iframe[data-src], [data-video], [data-embed]").forEach { el ->
			val label = el.attr("title").ifBlank { el.attr("data-name") }.ifBlank { el.attr("aria-label") }.nullIfEmpty()
			val candidates = listOf(
				el.attrAsAbsoluteUrlOrNull("src"),
				el.attrAsAbsoluteUrlOrNull("data-src"),
				el.attrAsAbsoluteUrlOrNull("data-video"),
				el.attrAsAbsoluteUrlOrNull("data-embed"),
			)
			candidates.forEach { src ->
				if (!src.isNullOrBlank()) addStream(src, label)
			}
		}

		// 2. Decode base64 <option value="PGlmcmFtZ..."> mirror servers (AnimeXin / Donghua WordPress) preserving exact <option> text!
		// Supports both https:// and protocol-relative //ok.ru/... URLs
		val srcAttrRegex = Regex("""src\s*=\s*["']((?:https?:)?//[^"']+)["']""", RegexOption.IGNORE_CASE)
		doc.select("select.mirror option[value], option[value]").forEach { opt ->
			val rawVal = opt.attr("value").trim()
			val optLabel = opt.text().replace(Regex("\\s+"), " ").trim().nullIfEmpty()
			if (rawVal.length >= 24 && !rawVal.startsWith("http")) {
				val decoded = runCatching {
					String(Base64.getDecoder().decode(rawVal), Charsets.UTF_8)
				}.getOrNull()
				if (!decoded.isNullOrBlank()) {
					srcAttrRegex.findAll(decoded).forEach { m ->
						val rawUrl = m.groupValues[1]
						val normalized = if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
						addStream(normalized, optLabel)
					}
				}
			} else if (rawVal.startsWith("http") || rawVal.startsWith("//")) {
				val normalized = if (rawVal.startsWith("//")) "https:$rawVal" else rawVal
				addStream(normalized, optLabel)
			}
		}

		// 3. Direct <source src> and JS .m3u8 / .mp4 streams
		doc.select("video source[src], source[src]").forEach { srcEl ->
			val label = srcEl.attr("label").ifBlank { srcEl.attr("data-res") }.nullIfEmpty()
			srcEl.attrAsAbsoluteUrlOrNull("src")?.let { addStream(it, label) }
		}
		Regex("""https?://[^"'\s<>\\]+\.(?:m3u8|mp4)(?:\?[^"'\s<>\\]*)?""", RegexOption.IGNORE_CASE)
			.findAll(doc.outerHtml())
			.forEach { addStream(it.value, null) }

		// 4. Download section mirrors (surfaced via "dl:" prefix to Watch Screen Download Pill)
		doc.select(".soraurlx a[href], .dlbox a[href], .download a[href], .mctnx a[href], a[href*=\"download\"], a[href*=\"mediafire\"], a[href*=\"mega.nz\"], a[href*=\"pixeldrain\"], a[href*=\"gofile\"], a[href*=\"drive.google\"], a[href*=\"terabox\"]")
			.forEach { a ->
				val href = a.attrAsAbsoluteUrlOrNull("href")
				if (!href.isNullOrBlank() && href.startsWith("http")) {
					val dlLabel = a.text().replace(Regex("\\s+"), " ").trim().nullIfEmpty()
						?: formatHostServerFallback(href)
					downloads.putIfAbsent(href, dlLabel)
				}
			}

		if (streams.isEmpty()) streams[absUrl] = formatHostServerFallback(absUrl)
		// Unwrap direct .m3u8/.mp4 streams from up to 3 top embed iframes for native Media3 playback,
		// inheriting the parent website's exact <option> label!
		val directStreams = linkedMapOf<String, String>()
		val embedRegex = Regex("""https?://[^"'\s<>\\]+\.(?:m3u8|mp4)(?:\?[^"'\s<>\\]*)?""", RegexOption.IGNORE_CASE)
		for ((candidate, label) in streams.entries.take(3)) {
			val lower = candidate.lowercase()
			if (lower.contains(".m3u8") || lower.contains(".mp4") || lower.contains(".webm")) {
				directStreams[candidate] = label
				continue
			}
			runCatching {
				val embedHtml = webClient.httpGet(candidate).use { it.body.string() }
				embedRegex.find(embedHtml)?.value?.replace("\\/", "/")?.let { unwrapped ->
					directStreams.putIfAbsent(unwrapped, label)
				}
			}
		}
		val out = mutableListOf<MangaPage>()
		directStreams.forEach { (s, label) ->
			out += MangaPage(id = generateUid(s), url = s, preview = label, source = source)
		}
		streams.entries.filterNot { it.key in directStreams }.forEach { (s, label) ->
			out += MangaPage(id = generateUid(s), url = s, preview = label, source = source)
		}
		downloads.entries.take(12).forEach { (d, label) ->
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
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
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

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/api/search?q=${encodeQuery(q)}"
		} else if (order == SortOrder.UPDATED) {
			"https://$domain/api/series/latest-updates?page=$page&limit=$pageSize"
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
	override val configKeyDomain = ConfigKey.Domain("hianime.to", "hianimez.to", "hianime.sx", "hianime.bz")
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
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("ANIMEKILL", "AnimeKill", "en", ContentType.ANIME)
internal class AnimeKillParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.ANIMEKILL) {
	override val configKeyDomain = ConfigKey.Domain("animekill.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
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
	override val configKeyDomain = ConfigKey.Domain("wxx.dramacool.com.tr", "dramacool.com.tr")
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
	override val configKeyDomain = ConfigKey.Domain("dramanice.cyou")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return "https://$domain/popular-dramas/"
	}
}

@MangaSourceParser("KISSASIA", "KissAsia", "en", ContentType.DRAMA)
internal class KissAsiaParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KISSASIA) {
	override val configKeyDomain = ConfigKey.Domain("kissasia.cam")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("KISSBAE", "KissBae", "en", ContentType.DRAMA)
internal class KissBaeParser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KISSBAE) {
	override val configKeyDomain = ConfigKey.Domain("kissbae.com")
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("KSHOW123", "KShow123", "en", ContentType.DRAMA)
internal class KShow123Parser(context: MangaLoaderContext) :
	YoMiTsuStreamingParserBase(context, MangaParserSource.KSHOW123) {
	override val configKeyDomain = ConfigKey.Domain("kshow123.tv")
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
	override val configKeyDomain = ConfigKey.Domain("onlykdrama.love")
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
	override val configKeyDomain = ConfigKey.Domain("mkvdrama.org", "mkvdrama.me", "mkvdrama.net")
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
	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encodeQuery(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

private const val MOBILE_CHROME_UA =
	"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
