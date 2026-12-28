package io.github.yomitsuapp.parsers.kmp

import com.fleeksoft.ksoup.Ksoup
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

public data class KmpPageImage(
	val index: Int,
	val url: String,
	val referer: String? = null,
)

public data class KmpStreamSource(
	val label: String,
	val url: String,
	val isHls: Boolean = false,
	val referer: String? = null,
)

public data class KmpSeriesDetails(
	val series: KmpSeries,
	val author: String? = null,
	val status: String? = null,
	val genres: List<String> = emptyList(),
	val chapters: List<KmpChapter> = emptyList(),
)

@Serializable
public data class KmpExtractorRule(
	val id: String,
	val name: String,
	val domain: String,
	val baseUrl: String,
	val searchUrlTemplate: String,
	val listItemSelector: String,
	val titleSelector: String,
	val urlSelector: String,
	val coverSelector: String = "img",
	val descriptionSelector: String = "meta[property=og:description]",
	val authorSelector: String = ".author-content a, .author, [itemprop=author]",
	val chapterItemSelector: String = ".wp-manga-chapter a, .chapter-list a, ul li a",
	val pageImageSelector: String = ".reading-content img, .chapter-content img, img",
	val videoSourceSelector: String = "video source, iframe[src]",
	val userAgent: String = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1",
)

public object KmpExtractorUrlUtil {
	public fun resolveUrl(baseUrl: String, raw: String?): String {
		val value = raw?.trim().orEmpty()
		if (value.isEmpty()) return ""
		return when {
			value.startsWith("http://") || value.startsWith("https://") -> value
			value.startsWith("//") -> "https:$value"
			value.startsWith("/") -> {
				val schemeEnd = baseUrl.indexOf("://")
				if (schemeEnd < 0) return value
				val hostEnd = baseUrl.indexOf('/', schemeEnd + 3)
				val origin = if (hostEnd < 0) baseUrl else baseUrl.substring(0, hostEnd)
				"$origin$value"
			}
			else -> {
				val trimmedBase = baseUrl.trimEnd('/')
				"$trimmedBase/$value"
			}
		}
	}

	public fun encodeQuery(raw: String): String = buildString {
		for (ch in raw.trim()) {
			when {
				ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~' -> append(ch)
				ch == ' ' -> append("%20")
				else -> ch.toString().encodeToByteArray().forEach { b ->
					val v = b.toInt() and 0xFF
					append('%')
					append("0123456789ABCDEF"[v ushr 4])
					append("0123456789ABCDEF"[v and 0x0F])
				}
			}
		}
	}
}

/**
 * Ksoup-backed rule-driven extractor engine covering HTML/JSON layouts across
 * Comic (Madara / MangaThemesia), Novel (NovelFull / Qidian), Anime, Donghua & Drama.
 */
public object RuleDrivenHtmlExtractor {
	public val MADARA_COMIC: KmpExtractorRule = KmpExtractorRule(
		id = "madara_wp",
		name = "Madara WordPress (Comics)",
		domain = "COMIC",
		baseUrl = "https://example.invalid",
		searchUrlTemplate = "{base}/?s={query}&post_type=wp-manga",
		listItemSelector = ".page-item-detail, .c-tabs-item__content",
		titleSelector = ".post-title a, .post-title h3 a, h3 a",
		urlSelector = ".post-title a, .item-thumb a, a",
		coverSelector = "img",
		descriptionSelector = ".summary__content, .description-summary p, meta[property=og:description]",
		chapterItemSelector = "li.wp-manga-chapter a, .listing-chapters_wrap a",
		pageImageSelector = ".reading-content img, .page-break img",
	)

	public val MANGATHEMESIA_COMIC: KmpExtractorRule = KmpExtractorRule(
		id = "mangathemesia",
		name = "MangaThemesia (Comics)",
		domain = "COMIC",
		baseUrl = "https://example.invalid",
		searchUrlTemplate = "{base}/?s={query}",
		listItemSelector = ".listupd .bs, .utao",
		titleSelector = ".tt, a[title], h2",
		urlSelector = "a",
		coverSelector = "img",
		descriptionSelector = ".entry-content, .wd-full p, meta[property=og:description]",
		chapterItemSelector = "#chapterlist li a, .eplister a",
		pageImageSelector = "#readerarea img, .rdminimal img",
	)

	public val NOVELFULL_NOVEL: KmpExtractorRule = KmpExtractorRule(
		id = "novelfull",
		name = "NovelFull / Web Novel HTML",
		domain = "NOVEL",
		baseUrl = "https://example.invalid",
		searchUrlTemplate = "{base}/search?keyword={query}",
		listItemSelector = ".list-novel .row, .archive .novel-item, .book-item",
		titleSelector = ".novel-title a, .title a, h3 a, h4 a",
		urlSelector = ".novel-title a, .title a, a",
		coverSelector = "img",
		descriptionSelector = ".desc-text, .summary, meta[property=og:description]",
		chapterItemSelector = ".list-chapter li a, #list-chapter a, .chapter-list a",
		pageImageSelector = "#chapter-content p, .chapter-c p",
	)

	public val DONGHUA_STREAM: KmpExtractorRule = KmpExtractorRule(
		id = "donghua_stream",
		name = "Donghua / Anime Stream (AnimeXin / DonghuaStream)",
		domain = "DONGHUA",
		baseUrl = "https://example.invalid",
		searchUrlTemplate = "{base}/?s={query}",
		listItemSelector = ".listupd .bs, article.bs, .film_list-wrap .flw-item",
		titleSelector = ".tt, .film-name a, h2 a, a[title]",
		urlSelector = "a",
		coverSelector = "img",
		descriptionSelector = ".entry-content, .ninfo .mindesc, meta[property=og:description]",
		chapterItemSelector = ".eplister li a, .episodelist a, .ep-item",
		videoSourceSelector = "video source, iframe[src], .player-embed iframe",
	)

	public val DRAMA_CATALOG: KmpExtractorRule = KmpExtractorRule(
		id = "drama_catalog",
		name = "Asian Drama Directory",
		domain = "DRAMA",
		baseUrl = "https://example.invalid",
		searchUrlTemplate = "{base}/search.html?keyword={query}",
		listItemSelector = "ul.list-episode-item li, .drama-item, .grid-item",
		titleSelector = "h3.title, .title, a[title]",
		urlSelector = "a",
		coverSelector = "img",
		descriptionSelector = ".info p, .synopsis, meta[property=og:description]",
		chapterItemSelector = "ul.all-episode li a, .episode-list a",
		videoSourceSelector = "video source, iframe[src]",
	)

	public val BUILT_IN_RULES: Map<String, KmpExtractorRule> = listOf(
		MADARA_COMIC,
		MANGATHEMESIA_COMIC,
		NOVELFULL_NOVEL,
		DONGHUA_STREAM,
		DRAMA_CATALOG,
	).associateBy { it.id }

	public fun ruleForDomain(domain: KmpMediaDomain, sourceName: String = ""): KmpExtractorRule {
		val u = sourceName.uppercase()
		return when (domain) {
			KmpMediaDomain.COMIC -> if ("ASURA" in u || "MANGAFIRE" in u || "FLAME" in u || "THEMESIA" in u) MANGATHEMESIA_COMIC else MADARA_COMIC
			KmpMediaDomain.NOVEL -> NOVELFULL_NOVEL
			KmpMediaDomain.ANIME, KmpMediaDomain.DONGHUA -> DONGHUA_STREAM
			KmpMediaDomain.DRAMA -> DRAMA_CATALOG
		}
	}

	public fun parseSeriesList(
		html: String,
		rule: KmpExtractorRule,
		sourceName: String,
		mediaDomain: KmpMediaDomain = KmpMediaDomain.valueOf(rule.domain),
		baseUrlOverride: String = rule.baseUrl,
	): List<KmpSeries> {
		val doc = Ksoup.parse(html)
		val seen = LinkedHashSet<String>()
		val results = mutableListOf<KmpSeries>()
		for (el in doc.select(rule.listItemSelector)) {
			val linkEl = el.selectFirst(rule.urlSelector) ?: continue
			val href = KmpExtractorUrlUtil.resolveUrl(baseUrlOverride, linkEl.attr("href"))
			if (href.isBlank() || !seen.add(href)) continue
			val titleEl = el.selectFirst(rule.titleSelector)
			val title = titleEl?.text()?.trim()?.ifBlank { titleEl.attr("title").trim() }
				?: linkEl.attr("title").trim().ifBlank { linkEl.text().trim() }
			if (title.isBlank()) continue
			val imgEl = el.selectFirst(rule.coverSelector)
			val rawCover = imgEl?.attr("data-src")?.ifBlank { null }
				?: imgEl?.attr("data-lazy-src")?.ifBlank { null }
				?: imgEl?.attr("data-original")?.ifBlank { null }
				?: imgEl?.attr("src")
			val cover = KmpExtractorUrlUtil.resolveUrl(baseUrlOverride, rawCover).ifBlank { null }
			results += KmpSeries(
				id = href,
				title = title,
				sourceName = sourceName,
				url = href,
				coverUrl = cover,
				mediaDomain = mediaDomain,
			)
		}
		return results
	}

	public fun parseSeriesDetails(
		html: String,
		rule: KmpExtractorRule,
		baseSeries: KmpSeries,
		baseUrlOverride: String = rule.baseUrl,
	): KmpSeriesDetails {
		val doc = Ksoup.parse(html)
		val desc = doc.selectFirst(rule.descriptionSelector)?.let { el ->
			if (el.tagName().equals("meta", ignoreCase = true)) el.attr("content") else el.text()
		}?.trim()?.ifBlank { null }
		val author = doc.selectFirst(rule.authorSelector)?.text()?.trim()?.ifBlank { null }
		val seen = LinkedHashSet<String>()
		val chapters = mutableListOf<KmpChapter>()
		for (a in doc.select(rule.chapterItemSelector)) {
			val href = KmpExtractorUrlUtil.resolveUrl(baseUrlOverride, a.attr("href"))
			if (href.isBlank() || !seen.add(href)) continue
			val label = a.text().trim().ifBlank { a.attr("title").trim() }.ifBlank { "Chapter ${chapters.size + 1}" }
			chapters += KmpChapter(id = href, title = label, number = (chapters.size + 1).toString(), url = href)
		}
		return KmpSeriesDetails(
			series = baseSeries.copy(description = desc ?: baseSeries.description),
			author = author,
			chapters = chapters,
		)
	}

	public fun parseChapterPages(
		html: String,
		rule: KmpExtractorRule,
		baseUrlOverride: String = rule.baseUrl,
	): List<KmpPageImage> {
		val doc = Ksoup.parse(html)
		val pages = mutableListOf<KmpPageImage>()
		for (img in doc.select(rule.pageImageSelector)) {
			val raw = img.attr("data-src").ifBlank { null }
				?: img.attr("data-lazy-src").ifBlank { null }
				?: img.attr("data-original").ifBlank { null }
				?: img.attr("src")
			val url = KmpExtractorUrlUtil.resolveUrl(baseUrlOverride, raw)
			if (url.isBlank() || url.startsWith("data:")) continue
			pages += KmpPageImage(index = pages.size, url = url, referer = baseUrlOverride)
		}
		return pages
	}

	public fun parseVideoStreams(
		html: String,
		rule: KmpExtractorRule,
		baseUrlOverride: String = rule.baseUrl,
	): List<KmpStreamSource> {
		val doc = Ksoup.parse(html)
		val seen = LinkedHashSet<String>()
		val out = mutableListOf<KmpStreamSource>()
		for (el in doc.select(rule.videoSourceSelector)) {
			val raw = el.attr("src").ifBlank { el.attr("data-src") }
			val url = KmpExtractorUrlUtil.resolveUrl(baseUrlOverride, raw)
			if (url.isBlank() || !seen.add(url)) continue
			val isHls = ".m3u8" in url.lowercase()
			val label = when {
				el.tagName().equals("source", ignoreCase = true) -> el.attr("label").ifBlank { if (isHls) "HLS Stream" else "Direct MP4" }
				else -> "Embed Server ${out.size + 1}"
			}
			out += KmpStreamSource(label = label, url = url, isHls = isHls, referer = baseUrlOverride)
		}
		return out
	}

	public fun parseNovelParagraphs(html: String, selector: String = "#chapter-content p, .chapter-c p, article p"): List<String> =
		Ksoup.parse(html).select(selector).mapNotNull { it.text().trim().ifBlank { null } }

	public suspend fun fetchSearch(rule: KmpExtractorRule, query: String, sourceName: String): List<KmpSeries> {
		val url = rule.searchUrlTemplate
			.replace("{base}", rule.baseUrl.trimEnd('/'))
			.replace("{query}", KmpExtractorUrlUtil.encodeQuery(query))
		val html = KmpHttpBridge.get(url, mapOf("User-Agent" to rule.userAgent, "Referer" to rule.baseUrl))
		return parseSeriesList(html, rule, sourceName)
	}
}

/**
 * Native KMP extractor for Qidian mobile pages (`m.qidian.com/book/<id>/`) using Ksoup + SSR JSON.
 */
public object QidianKmpExtractor {
	private val json = Json { ignoreUnknownKeys = true; isLenient = true }

	public fun parseBookHtml(html: String, bookId: String): KmpSeriesDetails? {
		val doc = Ksoup.parse(html)
		var title: String? = null
		var author: String? = null
		var cover: String? = null
		var desc: String? = null
		var latestChapter: String? = null
		var latestChapterUrl: String? = null

		val ssr = doc.selectFirst("script#vite-plugin-ssr_pageContext")?.data()
		if (!ssr.isNullOrBlank()) {
			runCatching {
				val root = json.parseToJsonElement(ssr).jsonObject
				val bookInfo = root["pageContext"]?.jsonObject
					?.get("pageProps")?.jsonObject
					?.get("pageData")?.jsonObject
					?.get("bookInfo")?.jsonObject
				if (bookInfo != null) {
					title = bookInfo["bookName"]?.jsonPrimitive?.contentOrNull
					author = bookInfo["authorName"]?.jsonPrimitive?.contentOrNull
					desc = bookInfo["desc"]?.jsonPrimitive?.contentOrNull
					val coverRaw = bookInfo["bookCover"]?.jsonPrimitive?.contentOrNull
					if (!coverRaw.isNullOrBlank()) {
						cover = KmpExtractorUrlUtil.resolveUrl("https://m.qidian.com", coverRaw)
					}
					latestChapter = bookInfo["updChapterName"]?.jsonPrimitive?.contentOrNull
					val cid = bookInfo["updChapterId"]?.jsonPrimitive?.contentOrNull
					if (!cid.isNullOrBlank()) {
						latestChapterUrl = "https://m.qidian.com/chapter/$bookId/$cid/"
					}
				}
			}
		}

		if (title.isNullOrBlank()) {
			title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()?.ifBlank { null }
				?: doc.title().trim().ifBlank { null }
		}
		if (cover.isNullOrBlank()) {
			cover = doc.selectFirst("meta[property=og:image]")?.attr("content")?.let {
				KmpExtractorUrlUtil.resolveUrl("https://m.qidian.com", it)
			}?.ifBlank { null }
		}
		if (desc.isNullOrBlank()) {
			desc = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()?.ifBlank { null }
				?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()?.ifBlank { null }
		}
		val resolvedTitle = title ?: return null
		val chapters = if (!latestChapter.isNullOrBlank()) {
			listOf(
				KmpChapter(
					id = latestChapterUrl ?: "qidian-$bookId-latest",
					title = latestChapter!!,
					url = latestChapterUrl ?: "https://m.qidian.com/book/$bookId/",
				),
			)
		} else {
			emptyList()
		}
		return KmpSeriesDetails(
			series = KmpSeries(
				id = bookId,
				title = resolvedTitle,
				sourceName = "QIDIAN",
				url = "https://m.qidian.com/book/$bookId/",
				coverUrl = cover,
				description = desc,
				mediaDomain = KmpMediaDomain.NOVEL,
			),
			author = author,
			chapters = chapters,
		)
	}
}

/**
 * Native KMP MangaDex page image resolver + Jikan v4 fallback client.
 */
public object MangaDexKmpExtractor {
	private val json = Json { ignoreUnknownKeys = true; isLenient = true }

	public fun parseAtHomePages(rawJson: String, useDataSaver: Boolean = false): List<KmpPageImage> {
		val root = json.parseToJsonElement(rawJson).jsonObject
		val baseUrl = root["baseUrl"]?.jsonPrimitive?.contentOrNull?.trimEnd('/') ?: return emptyList()
		val chapterObj = root["chapter"]?.jsonObject ?: return emptyList()
		val hash = chapterObj["hash"]?.jsonPrimitive?.contentOrNull ?: return emptyList()
		val bucket = if (useDataSaver) "data-saver" else "data"
		val files = (chapterObj[bucket] as? JsonArray) ?: (chapterObj["data"] as? JsonArray) ?: return emptyList()
		return files.mapIndexedNotNull { idx, el ->
			val name = el.jsonPrimitive.contentOrNull ?: return@mapIndexedNotNull null
			KmpPageImage(
				index = idx,
				url = "$baseUrl/$bucket/$hash/$name",
				referer = "https://mangadex.org/",
			)
		}
	}

	public suspend fun fetchChapterPages(chapterId: String, useDataSaver: Boolean = false): List<KmpPageImage> {
		val raw = KmpHttpBridge.get(
			"https://api.mangadex.org/at-home/server/$chapterId",
			mapOf("Accept" to "application/json", "User-Agent" to "YoMiTsu-KMP/5.3.0"),
		)
		return parseAtHomePages(raw, useDataSaver)
	}
}

public object JikanMalKmpExtractor {
	private val json = Json { ignoreUnknownKeys = true; isLenient = true }

	public suspend fun search(domain: KmpMediaDomain, query: String = "", limit: Int = 20): List<KmpSeries> {
		val path = when (domain) {
			KmpMediaDomain.COMIC, KmpMediaDomain.NOVEL -> "manga"
			else -> "anime"
		}
		val q = if (query.isBlank()) "order_by=popularity" else "q=${KmpExtractorUrlUtil.encodeQuery(query)}"
		val raw = KmpHttpBridge.get(
			"https://api.jikan.moe/v4/$path?$q&limit=$limit",
			mapOf("Accept" to "application/json", "User-Agent" to "YoMiTsu-KMP/5.3.0"),
		)
		val data = json.parseToJsonElement(raw).jsonObject["data"] as? JsonArray ?: return emptyList()
		return data.mapNotNull { el ->
			val obj = el.jsonObject
			val id = obj["mal_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
			val title = obj["title_english"]?.jsonPrimitive?.contentOrNull
				?: obj["title"]?.jsonPrimitive?.contentOrNull
				?: return@mapNotNull null
			val cover = obj["images"]?.jsonObject?.get("jpg")?.jsonObject?.get("image_url")?.jsonPrimitive?.contentOrNull
			val desc = obj["synopsis"]?.jsonPrimitive?.contentOrNull
			val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: "https://myanimelist.net/$path/$id"
			KmpSeries(id = id, title = title, sourceName = "JIKAN_${domain.name}", url = url, coverUrl = cover, description = desc, mediaDomain = domain)
		}
	}
}

public data class ResolvedKmpExtractor(
	val source: KmpSource,
	val engineId: String,
	val rule: KmpExtractorRule? = null,
)

public object KmpMultiSourceEngine {
	public fun resolveExtractorForSource(source: KmpSource): ResolvedKmpExtractor {
		val u = source.name.uppercase()
		return when {
			u == "MANGADEX" -> ResolvedKmpExtractor(source, "mangadex_api")
			"QIDIAN" in u -> ResolvedKmpExtractor(source, "qidian_ssr")
			source.mediaDomain == KmpMediaDomain.ANIME || source.mediaDomain == KmpMediaDomain.DONGHUA ->
				ResolvedKmpExtractor(source, "anilist_or_donghua_stream", RuleDrivenHtmlExtractor.DONGHUA_STREAM)
			source.mediaDomain == KmpMediaDomain.DRAMA ->
				ResolvedKmpExtractor(source, "drama_catalog", RuleDrivenHtmlExtractor.DRAMA_CATALOG)
			source.mediaDomain == KmpMediaDomain.NOVEL ->
				ResolvedKmpExtractor(source, "novelfull_or_anilist", RuleDrivenHtmlExtractor.NOVELFULL_NOVEL)
			else -> ResolvedKmpExtractor(source, "html_rule", RuleDrivenHtmlExtractor.ruleForDomain(source.mediaDomain, source.name))
		}
	}
}
