package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.core.NovelChapterCleaner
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
import io.github.yomitsuapp.parsers.util.htmlPageUrl
import io.github.yomitsuapp.parsers.util.json.getStringOrNull
import io.github.yomitsuapp.parsers.util.mapChapters
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.parseJson
import io.github.yomitsuapp.parsers.util.plainTextToHtml
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.textPages
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import io.github.yomitsuapp.parsers.util.toChapterHtml
import org.jsoup.nodes.Document
import java.util.EnumSet

/**
 * Shared base parser for YoMiTsu HTML novel portals (`MediaDomain.NOVEL`).
 * Delivers chapters as base64 UTF-8 HTML data URLs using the built-in `TextChapters` contract.
 */
internal abstract class YoMiTsuNovelParserBase(
	context: MangaLoaderContext,
	source: MangaParserSource,
	pageSize: Int = 20,
) : PagedMangaParser(context, source, pageSize) {

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.POPULARITY,
		SortOrder.UPDATED,
		SortOrder.NEWEST,
	)

	override val filterCapabilities = MangaListFilterCapabilities(
		isSearchSupported = true,
	)

	protected open val cardSelector: String = ".page-item-detail, .novel-item, .book-item, article.bs, .section-item"
	protected open val chapterSelector: String = ".wp-manga-chapter a, .chapter-list a, ul.chapters li a, .list-chapter a"
	protected open val contentSelector: String = ".reading-content, .chapter-content, #chapter-content, .cha-content, article"
	protected open val authorSelector: String = ".author-content a, [itemprop=author], .author a, .book-author"
	protected open val stateSelector: String = ".post-status .summary-content, .status, .info-meta"
	protected open val tagSelector: String = ".genres-content a, .genre a, .tags a, .categories a"
	protected open val descSelector: String = ".description-summary .summary__content, .summary__content, .synopsis, [itemprop=description]"

	protected abstract fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED, MangaState.PAUSED),
	)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val doc = webClient.httpGet(buildListUrl(page, order, filter)).parseHtml()
		return parseCatalog(doc)
	}

	protected open fun parseCatalog(doc: Document): List<Manga> {
		val seen = hashSetOf<String>()
		return doc.select(cardSelector).mapNotNull { card ->
			val link = card.selectFirst("a[href]") ?: return@mapNotNull null
			val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (!seen.add(relUrl)) return@mapNotNull null
			val title = (
				card.selectFirst("h3, h2, h4, .post-title, .title")?.text()
					?: link.attr("title").nullIfEmpty()
					?: link.text()
				).trim().nullIfEmpty() ?: return@mapNotNull null
			val img = card.selectFirst("img")
			val cover = listOfNotNull(
				img?.attrAsAbsoluteUrlOrNull("data-src"),
				img?.attrAsAbsoluteUrlOrNull("data-lazy-src"),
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

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet(manga.url.toAbsoluteUrl(domain)).parseHtml()
		val authors = doc.select(authorSelector)
			.mapNotNull { it.text().trim().nullIfEmpty() }
			.toSet()
		val stateText = doc.select(stateSelector).text().lowercase()
		val state = when {
			stateText.contains("complet") || stateText.contains("finish") -> MangaState.FINISHED
			stateText.contains("hiatus") || stateText.contains("paused") -> MangaState.PAUSED
			stateText.contains("ongoing") || stateText.contains("updat") -> MangaState.ONGOING
			else -> manga.state
		}
		val ratingRaw = doc.selectFirst(".score, .rating-prc, [itemprop=ratingValue]")
			?.text()?.let { Regex("(\\d+(?:\\.\\d+)?)").find(it)?.groupValues?.getOrNull(1)?.toFloatOrNull() }
		val rating = when {
			ratingRaw == null -> manga.rating
			ratingRaw > 5f -> (ratingRaw / 10f).coerceIn(0f, 1f)
			ratingRaw > 1f -> (ratingRaw / 5f).coerceIn(0f, 1f)
			else -> ratingRaw.coerceIn(0f, 1f)
		}
		val tags = doc.select(tagSelector).mapNotNullTo(linkedSetOf()) { el ->
			val label = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
			MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
		}
		val desc = doc.selectFirst(descSelector)?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val cover = doc.selectFirst(".summary_image img, .book-cover img, meta[property=og:image]")?.let { el ->
			if (el.tagName() == "meta") el.attr("content").nullIfEmpty()
			else el.src() ?: el.attrAsAbsoluteUrlOrNull("data-src")
		} ?: manga.coverUrl
		val chapters = parseChapters(doc)
		return manga.copy(
			title = doc.selectFirst("h1, .post-title h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title,
			authors = if (authors.isNotEmpty()) authors else manga.authors,
			state = state,
			rating = rating,
			tags = if (tags.isNotEmpty()) tags else manga.tags,
			description = desc,
			coverUrl = cover,
			chapters = chapters,
		)
	}

	protected open fun parseChapters(doc: Document): List<MangaChapter> {
		val seen = hashSetOf<String>()
		val raw = doc.select(chapterSelector).mapNotNull { a ->
			val href = a.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (href.startsWith("javascript:") || href.startsWith("#") || !seen.add(href)) {
				return@mapNotNull null
			}
			val title = a.text().trim().nullIfEmpty() ?: return@mapNotNull null
			href to title
		}.reversed()
		return raw.mapChapters { i, (href, title) ->
			val num = Regex("(\\d+(?:\\.\\d+)?)").find(title)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (i + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = title,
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

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> = textPages(chapter, source)

	override suspend fun getPageUrl(page: MangaPage): String {
		val absUrl = page.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl).parseHtml()
		val bodyEl = doc.selectFirst(contentSelector)
		val html = bodyEl?.let { NovelChapterCleaner.cleanElementToHtml(it, absUrl) }?.nullIfEmpty()
			?: NovelChapterCleaner.plainTextToHtml(doc.body().text())
		return context.htmlPageUrl(html)
	}
}

@MangaSourceParser("SONICMTL", "SonicMTL", "en", ContentType.NOVEL)
internal class SonicMtlParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.SONICMTL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("www.sonicmtl.com", "sonicmtl.com")
	override val cardSelector = ".m-card, .page-item-detail, article.wp-manga"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/page/$page/?s=${q.replace(' ', '+')}&post_type=wp-manga"
		}
		val sort = when (order) {
			SortOrder.UPDATED -> "latest"
			SortOrder.NEWEST -> "new-manga"
			else -> "views"
		}
		return "https://$domain/novel/page/$page/?m_orderby=$sort"
	}
}

@MangaSourceParser("NOVELBUDDY", "NovelBuddy", "en", ContentType.NOVEL)
internal class NovelBuddyParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.NOVELBUDDY, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("novelbuddy.me", "novelbuddy.com")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.POPULARITY, SortOrder.UPDATED)
	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED),
	)

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		if (page > 1) return emptyList()
		val q = filter.query?.trim()
		val apiUrl = if (!q.isNullOrEmpty()) {
			"https://api.$domain/titles/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&limit=$pageSize"
		} else {
			"https://api.$domain/titles/search?top_views=day&limit=$pageSize"
		}
		val root = webClient.httpGet(apiUrl).parseJson()
		val items = root.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
		return (0 until items.length()).mapNotNull { i ->
			val o = items.optJSONObject(i) ?: return@mapNotNull null
			val urlPath = o.getStringOrNull("url")?.nullIfEmpty() ?: return@mapNotNull null
			val title = o.getStringOrNull("name")?.nullIfEmpty() ?: return@mapNotNull null
			val isAdult = o.optBoolean("is_adult", false) || o.optBoolean("isAdult", false)
			val ratingRaw = o.optDouble("rating", 0.0)
			val statusRaw = o.getStringOrNull("status")?.lowercase().orEmpty()
			Manga(
				id = generateUid(urlPath),
				title = title,
				altTitles = setOfNotNull(o.getStringOrNull("alt_name")),
				url = urlPath,
				publicUrl = "https://$domain$urlPath",
				rating = if (ratingRaw > 0.0) (ratingRaw / 5.0).toFloat().coerceIn(0f, 1f) else RATING_UNKNOWN,
				contentRating = if (isAdult) ContentRating.ADULT else ContentRating.SAFE,
				coverUrl = o.getStringOrNull("cover"),
				tags = emptySet(),
				state = when {
					statusRaw.contains("complet") -> MangaState.FINISHED
					statusRaw.contains("ongoing") -> MangaState.ONGOING
					else -> null
				},
				authors = emptySet(),
				description = o.getStringOrNull("summary")?.let { NovelChapterCleaner.plainTextToHtml(it) },
				source = source,
			)
		}
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val titleId = manga.url.removePrefix("/titles/").substringBefore('-').substringBefore('/')
		val root = webClient.httpGet("https://api.$domain/titles/$titleId/chapters").parseJson()
		val chArr = root.optJSONObject("data")?.optJSONArray("chapters") ?: return manga
		val chapters = (0 until chArr.length()).mapNotNull { i ->
			val c = chArr.optJSONObject(i) ?: return@mapNotNull null
			val chUrl = c.getStringOrNull("url")?.nullIfEmpty() ?: return@mapNotNull null
			val num = c.optDouble("number", (i + 1).toDouble()).toFloat()
			MangaChapter(
				id = generateUid(chUrl),
				title = c.getStringOrNull("name") ?: "Chapter $num",
				number = num,
				volume = 0,
				url = chUrl,
				scanlator = "NovelBuddy",
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}.sortedBy { it.number }
		return manga.copy(chapters = chapters)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> = textPages(chapter, source)

	override suspend fun getPageUrl(page: MangaPage): String {
		val absUrl = page.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl).parseHtml()
		val bodyEl = doc.selectFirst("#chapter__content, .chapter__content, .content-inner, main article, article")
		val html = bodyEl?.let { NovelChapterCleaner.cleanElementToHtml(it, absUrl) }?.nullIfEmpty()
			?: NovelChapterCleaner.plainTextToHtml(doc.select("p").joinToString("\n\n") { it.text() })
		return context.htmlPageUrl(html)
	}
}

@MangaSourceParser("WTRLAB", "WTR-Lab", "en", ContentType.NOVEL)
internal class WtrLabParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.WTRLAB, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("wtr-lab.com")
	override val cardSelector = ".series-item, .serie-card, a[href*='/en/serie-']"
	override val chapterSelector = "a[href*='/chapter-']"
	override val contentSelector = ".chapter-body, main article, #chapter-body"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/en/novel-finder?text=${q.replace(' ', '+')}&page=$page"
		}
		val sort = when (order) {
			SortOrder.UPDATED -> "update"
			SortOrder.NEWEST -> "date"
			else -> "view"
		}
		return "https://$domain/en/novel-list?orderBy=$sort&page=$page"
	}
}

@MangaSourceParser("NOVELHALL", "NovelHall", "en", ContentType.NOVEL)
internal class NovelHallParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELHALL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("www.novelhall.com", "novelhall.com")
	override val cardSelector = ".section3 ul li, .book-info, .container tr"
	override val chapterSelector = "#morelist a, .book-catalog a"
	override val contentSelector = "#htmlContent, .entry-content"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/index.php?s=so&module=book&keyword=${q.replace(' ', '+')}"
		}
		return "https://$domain/all2022-$page.html"
	}
}

@MangaSourceParser("NOVGO", "Novgo", "en", ContentType.NOVEL)
internal class NovgoParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVGO, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novgo.co", "novgo.net")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/search?keyword=${q.replace(' ', '+')}&page=$page"
		}
		return "https://$domain/novel-list?page=$page"
	}
}

/**
 * Official YoMiTsu One Novel catalog backed by `YoMitsuApp/yomitsu-originals`.
 */
@MangaSourceParser("ONENOVEL", "ONE NOVEL", "en", ContentType.NOVEL)
internal class OneNovelParser(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.ONENOVEL, pageSize = 50) {

	override val configKeyDomain = ConfigKey.Domain("raw.githubusercontent.com")

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.UPDATED, SortOrder.POPULARITY)

	override val filterCapabilities = MangaListFilterCapabilities(isSearchSupported = true)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		if (page > 1) return emptyList()
		val raw = webClient.httpGet("https://$domain/YoMitsuApp/yomitsu-originals/main/catalog.json").parseJson()
		val arr = raw.optJSONArray("novels") ?: raw.optJSONArray("series") ?: return emptyList()
		val query = filter.query?.trim()?.lowercase().orEmpty()
		val out = ArrayList<Manga>(arr.length())
		for (i in 0 until arr.length()) {
			val obj = arr.optJSONObject(i) ?: continue
			val idStr = obj.getStringOrNull("id") ?: obj.getStringOrNull("slug") ?: continue
			val title = obj.getStringOrNull("title") ?: idStr
			if (query.isNotEmpty() && !title.lowercase().contains(query)) continue
			val cover = obj.getStringOrNull("coverUrl") ?: obj.getStringOrNull("cover")
			val author = obj.getStringOrNull("author")
			val desc = obj.getStringOrNull("description") ?: obj.getStringOrNull("synopsis")
			val stateStr = obj.getStringOrNull("status")?.lowercase().orEmpty()
			val url = "/YoMitsuApp/yomitsu-originals/main/catalog.json#$idStr"
			out.add(
				Manga(
					id = generateUid(url),
					title = title,
					altTitles = emptySet(),
					url = url,
					publicUrl = "https://github.com/YoMitsuApp/yomitsu-originals",
					rating = 0.92f,
					contentRating = ContentRating.SAFE,
					coverUrl = cover,
					tags = emptySet(),
					state = if (stateStr.contains("complet")) MangaState.FINISHED else MangaState.ONGOING,
					authors = setOfNotNull(author),
					description = desc,
					source = source,
				),
			)
		}
		return out
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val targetId = manga.url.substringAfter('#', "")
		val raw = webClient.httpGet("https://$domain/YoMitsuApp/yomitsu-originals/main/catalog.json").parseJson()
		val arr = raw.optJSONArray("novels") ?: raw.optJSONArray("series") ?: return manga
		for (i in 0 until arr.length()) {
			val obj = arr.optJSONObject(i) ?: continue
			val idStr = obj.getStringOrNull("id") ?: obj.getStringOrNull("slug") ?: continue
			if (idStr != targetId) continue
			val chArr = obj.optJSONArray("chapters")
			val chapters = if (chArr != null) {
				(0 until chArr.length()).mapNotNull { idx ->
					val ch = chArr.optJSONObject(idx) ?: return@mapNotNull null
					val chTitle = ch.getStringOrNull("title") ?: "Chapter ${idx + 1}"
					val chUrl = ch.getStringOrNull("url")
						?: ch.getStringOrNull("contentUrl")
						?: "/YoMitsuApp/yomitsu-originals/main/chapters/$idStr/${idx + 1}.md"
					MangaChapter(
						id = generateUid(chUrl),
						title = chTitle,
						number = (idx + 1).toFloat(),
						volume = 0,
						url = chUrl,
						scanlator = "YoMiTsu One",
						uploadDate = 0L,
						branch = null,
						source = source,
					)
				}
			} else {
				emptyList()
			}
			return manga.copy(chapters = chapters)
		}
		return manga
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> = textPages(chapter, source)

	override suspend fun getPageUrl(page: MangaPage): String {
		val absUrl = if (page.url.startsWith("http")) page.url else page.url.toAbsoluteUrl(domain)
		val text = webClient.httpGet(absUrl).body.string()
		return context.htmlPageUrl(plainTextToHtml(text))
	}
}

// ---------------------------------------------------------------------------
// Live-Verified v5.3.1 Recovered Novel Parsers (NovelChapterCleaner-backed)
// ---------------------------------------------------------------------------

/**
 * Qidian dual SSR/Desktop parser (`m.qidian.com` & `www.qidian.com`).
 *
 * Reads `vite-plugin-ssr_pageContext` JSON on mobile SSR pages (`rank/`, `category/catid{N}/`,
 * `search`, `/book/<id>/`, `/book/<id>/catalog/`, `/chapter/<bid>/<cid>/`) and seamlessly falls
 * back to live-verified desktop `www.qidian.com` HTML selectors (`ul.book-img-text li`,
 * `#result-list li`, `.volume-wrap .volume`, and `main.content p > span.content-text` excluding
 * paragraph comment counters).
 */
@MangaSourceParser("QIDIAN", "Qidian", "zh", ContentType.NOVEL)
internal class QidianParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.QIDIAN, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("m.qidian.com", "www.qidian.com")
	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.POPULARITY,
		SortOrder.RATING,
		SortOrder.UPDATED,
		SortOrder.NEWEST,
	)
	override val filterCapabilities = MangaListFilterCapabilities(
		isSearchSupported = true,
		isMultipleTagsSupported = false,
	)
	override val cardSelector = "ul.book-img-text li, #result-list li, .book-li, .rank-list li, a[href*='/book/']"
	override val chapterSelector = ".volume-wrap .volume ul.cf li h2.book_name a, a[href*='/chapter/']"
	override val contentSelector = "main.content, main, .read-content, .chapter-content, article"

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getFilterOptions(): MangaListFilterOptions {
		val categories = linkedSetOf(
			MangaTag("玄幻 (Xuanhuan)", "21", source),
			MangaTag("奇幻 (Fantasy)", "1", source),
			MangaTag("武侠 (Wuxia)", "2", source),
			MangaTag("仙侠 (Xianxia)", "22", source),
			MangaTag("都市 (Urban)", "4", source),
			MangaTag("现实 (Reality)", "15", source),
			MangaTag("军事 (Military)", "6", source),
			MangaTag("历史 (History)", "5", source),
			MangaTag("游戏 (Games)", "7", source),
			MangaTag("科幻 (Sci-Fi)", "9", source),
			MangaTag("悬疑 (Mystery)", "10", source),
			MangaTag("轻小说 (Light Novel)", "12", source),
		)
		return MangaListFilterOptions(
			availableTags = categories,
			availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED),
		)
	}

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			val enc = java.net.URLEncoder.encode(q, "UTF-8")
			return if (domain.startsWith("www.")) {
				if (page <= 1) "https://$domain/so/$enc.html" else "https://$domain/so/$enc.html?page=$page"
			} else {
				"https://$domain/search?kw=$enc&pageNum=$page"
			}
		}
		val catId = filter.tags.firstOrNull()?.key?.trim()?.takeIf { it.all(Char::isDigit) }
		if (catId != null) {
			return if (domain.startsWith("www.")) {
				val pSeg = if (page > 1) "page$page/" else ""
				"https://$domain/all/chanId$catId/$pSeg"
			} else {
				val base = "https://$domain/category/catid$catId/"
				if (page <= 1) base else "$base?pageNum=$page"
			}
		}
		val rankPath = when (order) {
			SortOrder.RATING -> "readindex"
			SortOrder.NEWEST -> "newfans"
			SortOrder.UPDATED -> "update"
			else -> "hotsales"
		}
		return if (domain.startsWith("www.")) {
			val safeRank = if (rankPath == "update") "hotsales" else rankPath
			if (page <= 1) "https://$domain/rank/$safeRank/" else "https://$domain/rank/$safeRank/?page=$page"
		} else {
			if (page <= 1) "https://$domain/rank/$rankPath/" else "https://$domain/rank/$rankPath/?pageNum=$page"
		}
	}

	private fun parseSsrJson(doc: Document): org.json.JSONObject? {
		val ssr = doc.selectFirst("script#vite-plugin-ssr_pageContext")?.data()
		if (ssr.isNullOrBlank()) return null
		return runCatching {
			org.json.JSONObject(ssr)
				.optJSONObject("pageContext")
				?.optJSONObject("pageProps")
				?.optJSONObject("pageData")
		}.getOrNull()
	}

	private fun parseSsrRecords(data: org.json.JSONObject): List<Manga> {
		val records = data.optJSONArray("records")
			?: data.optJSONObject("list")?.optJSONArray("records")
			?: data.optJSONObject("bookInfo")?.optJSONArray("records")
			?: return emptyList()
		val out = ArrayList<Manga>(records.length())
		for (i in 0 until records.length()) {
			val rec = records.optJSONObject(i) ?: continue
			val bid = rec.opt("bid")?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: continue
			val title = rec.getStringOrNull("bName") ?: rec.getStringOrNull("bookName") ?: continue
			val author = rec.getStringOrNull("bAuth") ?: rec.getStringOrNull("authorName")
			val desc = rec.getStringOrNull("desc")
			val stateRaw = rec.getStringOrNull("state").orEmpty()
			val relUrl = "/book/$bid/"
			out += Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = "https://$domain$relUrl",
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = "https://bookcover.yuewen.com/qdbimg/349573/$bid/300",
				tags = emptySet(),
				state = if (stateRaw.contains("完")) MangaState.FINISHED else MangaState.ONGOING,
				authors = setOfNotNull(author),
				description = desc,
				source = source,
			)
		}
		return out
	}

	private fun parseDesktopCards(doc: Document): List<Manga> {
		val items = doc.select("ul.book-img-text li, #result-list li")
		if (items.isEmpty()) return emptyList()
		val seen = hashSetOf<String>()
		return items.mapNotNull { li ->
			val titleLink = li.selectFirst(".book-mid-info h2 a, h3.book-info-title a, a[href*='/book/']") ?: return@mapNotNull null
			val href = titleLink.attr("href")
			val bid = parseBookId(href) ?: li.selectFirst("a[data-bid]")?.attr("data-bid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
			val relUrl = "/book/$bid/"
			if (!seen.add(relUrl)) return@mapNotNull null
			val title = titleLink.text().trim().nullIfEmpty() ?: return@mapNotNull null
			val author = li.selectFirst("p.author a.name")?.text()?.trim()?.nullIfEmpty()
			val desc = li.selectFirst("p.intro")?.text()?.trim()?.nullIfEmpty()
			val img = li.selectFirst(".book-img-box img, img")
			val cover = img?.attrAsAbsoluteUrlOrNull("src")?.let { if (it.startsWith("//")) "https:$it" else it }
				?: "https://bookcover.yuewen.com/qdbimg/349573/$bid/300"
			Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = "https://www.qidian.com$relUrl",
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = MangaState.ONGOING,
				authors = setOfNotNull(author),
				description = desc,
				source = source,
			)
		}
	}

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildListUrl(page, order, filter)
		val doc = webClient.httpGet(url).parseHtml()
		val data = parseSsrJson(doc)
		if (data != null) {
			val ssrBooks = parseSsrRecords(data)
			if (ssrBooks.isNotEmpty()) return ssrBooks
		}
		val desktopBooks = parseDesktopCards(doc)
		if (desktopBooks.isNotEmpty()) return desktopBooks
		// Fallback to Qidian desktop category/rank if mobile SSR returned a JS stub (e.g. HTTP 202)
		if (!domain.startsWith("www.") && filter.query.isNullOrBlank()) {
			val catId = filter.tags.firstOrNull()?.key?.trim()?.takeIf { it.all(Char::isDigit) } ?: "21"
			val pSeg = if (page > 1) "page$page/" else ""
			val fallbackDoc = runCatching {
				webClient.httpGet("https://www.qidian.com/all/chanId$catId/$pSeg").parseHtml()
			}.getOrNull()
			if (fallbackDoc != null) {
				val fb = parseDesktopCards(fallbackDoc)
				if (fb.isNotEmpty()) return fb
			}
		}
		return parseCatalog(doc)
	}

	private fun parseBookId(url: String): String? {
		return Regex("/book/(\\d+)").find(url)?.groupValues?.getOrNull(1)
			?: Regex("^(\\d+)$").find(url.trim())?.groupValues?.getOrNull(1)
	}

	private fun parseQidianDate(raw: String?): Long {
		if (raw.isNullOrBlank()) return 0L
		return runCatching {
			java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).parse(raw.trim())?.time ?: 0L
		}.getOrNull() ?: runCatching {
			java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(raw.trim())?.time ?: 0L
		}.getOrDefault(0L)
	}

	private fun parseCatalogVolumes(catalogData: org.json.JSONObject?, bookId: String): List<MangaChapter> {
		val volumes = catalogData?.optJSONArray("vs") ?: return emptyList()
		val chapters = ArrayList<MangaChapter>(256)
		var runningNumber = 0
		for (vIdx in 0 until volumes.length()) {
			val vol = volumes.optJSONObject(vIdx) ?: continue
			val volName = vol.getStringOrNull("vN")?.trim()
			val cs = vol.optJSONArray("cs") ?: continue
			for (cIdx in 0 until cs.length()) {
				val ch = cs.optJSONObject(cIdx) ?: continue
				val cid = ch.opt("id")?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "0" } ?: continue
				val rawTitle = ch.getStringOrNull("cN")?.trim()?.nullIfEmpty() ?: "Chapter ${runningNumber + 1}"
				val isVip = ch.optInt("sS", 1) == 0
				val href = "/chapter/$bookId/$cid/"
				runningNumber += 1
				val parsedNum = Regex("第(\\d+)章").find(rawTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
					?: runningNumber.toFloat()
				chapters += MangaChapter(
					id = generateUid(href),
					title = if (isVip) "$rawTitle [VIP]" else rawTitle,
					number = parsedNum,
					volume = vIdx + 1,
					url = href,
					scanlator = volName?.nullIfEmpty() ?: source.title,
					uploadDate = parseQidianDate(ch.getStringOrNull("uT")),
					branch = null,
					source = source,
				)
			}
		}
		return chapters
	}

	private fun parseDesktopCatalogVolumes(catDoc: Document, bookId: String): List<MangaChapter> {
		val volumeEls = catDoc.select(".volume-wrap .volume")
		if (volumeEls.isEmpty()) return emptyList()
		val chapters = ArrayList<MangaChapter>(512)
		var runningNumber = 0
		for ((vIdx, volEl) in volumeEls.withIndex()) {
			val volName = volEl.selectFirst("h3")?.ownText()?.trim()?.nullIfEmpty() ?: source.title
			val isVolVip = volEl.selectFirst("h3 span.vip, h3 em.vip") != null
			for (li in volEl.select("ul.cf li[data-rid], ul.cf li")) {
				val a = li.selectFirst("h2.book_name a[href*='/chapter/'], a[href*='/chapter/']") ?: continue
				val href = a.attr("href").trim()
				val cid = Regex("/chapter/\\d+/(\\d+)").find(href)?.groupValues?.getOrNull(1) ?: continue
				val rawTitle = a.text().trim().nullIfEmpty() ?: "Chapter ${runningNumber + 1}"
				runningNumber += 1
				val parsedNum = Regex("第(\\d+)章").find(rawTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
					?: runningNumber.toFloat()
				chapters += MangaChapter(
					id = generateUid("/chapter/$bookId/$cid/"),
					title = if (isVolVip) "$rawTitle [VIP]" else rawTitle,
					number = parsedNum,
					volume = vIdx + 1,
					url = "/chapter/$bookId/$cid/",
					scanlator = volName,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		}
		return chapters
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val bookId = parseBookId(manga.url)
		val detailUrl = if (bookId != null) "https://$domain/book/$bookId/" else manga.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(detailUrl).parseHtml()
		val data = parseSsrJson(doc)
		val catalogChapters = if (bookId != null) {
			runCatching {
				val catDoc = webClient.httpGet("https://$domain/book/$bookId/catalog/").parseHtml()
				parseCatalogVolumes(parseSsrJson(catDoc), bookId).ifEmpty {
					parseDesktopCatalogVolumes(catDoc, bookId)
				}
			}.getOrNull().orEmpty().ifEmpty {
				runCatching {
					val deskCat = webClient.httpGet("https://www.qidian.com/book/$bookId/catalog/").parseHtml()
					parseDesktopCatalogVolumes(deskCat, bookId)
				}.getOrNull().orEmpty()
			}
		} else {
			emptyList()
		}
		if (data != null) {
			val book = data.optJSONObject("bookInfo")
			if (book != null) {
				val title = book.getStringOrNull("bookName") ?: manga.title
				val author = book.getStringOrNull("authorName")
				val desc = book.getStringOrNull("desc") ?: manga.description
				val cover = book.getStringOrNull("bookCover")?.let {
					if (it.startsWith("//")) "https:$it" else it
				} ?: manga.coverUrl
				val statusStr = (book.getStringOrNull("bookStatus") ?: data.getStringOrNull("bookStatus")).orEmpty()
				val state = when {
					statusStr.contains("完本") || statusStr.contains("完结") -> MangaState.FINISHED
					statusStr.contains("连载") -> MangaState.ONGOING
					else -> manga.state
				}
				val finalChapters = catalogChapters.ifEmpty { parseChapters(doc) }
				return manga.copy(
					title = title,
					authors = setOfNotNull(author).ifEmpty { manga.authors },
					description = desc,
					coverUrl = cover,
					state = state,
					chapters = finalChapters,
				)
			}
		}
		val deskTitle = doc.selectFirst("h1#bookName")?.text()?.trim()?.nullIfEmpty()
		val deskAuthor = doc.selectFirst(".book-meta span.author")?.text()?.trim()?.nullIfEmpty()
		val deskDesc = doc.selectFirst(".book-intro, .book-info-top p.intro")?.text()?.trim()?.nullIfEmpty()
		val deskCover = doc.selectFirst("#bookImg img")?.attrAsAbsoluteUrlOrNull("src")
			?.let { if (it.startsWith("//")) "https:$it" else it }
		val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.nullIfEmpty()
		val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.nullIfEmpty()
		val ogDesc = doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.nullIfEmpty()
		return manga.copy(
			title = deskTitle ?: ogTitle ?: manga.title,
			authors = setOfNotNull(deskAuthor).ifEmpty { manga.authors },
			coverUrl = deskCover ?: ogImage ?: manga.coverUrl,
			description = deskDesc ?: ogDesc ?: manga.description,
			chapters = catalogChapters.ifEmpty { parseChapters(doc) },
		)
	}

	override suspend fun getPageUrl(page: MangaPage): String {
		val absUrl = page.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl).parseHtml()
		val data = parseSsrJson(doc)
		val chapterInfo = data?.optJSONObject("chapterInfo")
		val ssrContent = chapterInfo?.getStringOrNull("content")?.trim()
		if (!ssrContent.isNullOrEmpty()) {
			val chTitle = chapterInfo.getStringOrNull("chapterName")?.trim()
			val isVipLocked = chapterInfo.optInt("vipStatus", 0) == 1 && chapterInfo.optInt("isBuy", 0) == 0
			val parsedBody = org.jsoup.Jsoup.parseBodyFragment(ssrContent).body()
			val paragraphs = parsedBody.select("p")
				.map { it.text().replace('\u3000', ' ').trim() }
				.filter { it.isNotEmpty() }
			val bodyText = if (paragraphs.isNotEmpty()) {
				paragraphs.joinToString("\n\n")
			} else {
				parsedBody.text().replace('\u3000', ' ').trim()
			}
			val html = buildString {
				if (!chTitle.isNullOrEmpty()) {
					append("<h2>").append(org.jsoup.nodes.Entities.escape(chTitle)).append("</h2>\n")
				}
				append(NovelChapterCleaner.plainTextToHtml(bodyText))
				if (isVipLocked) {
					append("\n<p><em>[VIP chapter on Qidian — preview only. Sign in or subscribe on qidian.com to unlock the full chapter.]</em></p>")
				}
				val authorSay = chapterInfo.getStringOrNull("authorSay")?.trim()
				if (!authorSay.isNullOrEmpty()) {
					append("\n<hr/>\n<p><strong>Author Note:</strong> ")
					append(org.jsoup.nodes.Entities.escape(authorSay))
					append("</p>")
				}
			}
			return context.htmlPageUrl(html)
		}
		// Desktop www.qidian.com SSR fallback: exclude sibling `.review-count` spans via `span.content-text`
		val desktopSpans = doc.select("main.content p > span.content-text")
		if (desktopSpans.isNotEmpty()) {
			val chTitle = doc.selectFirst("h1.title")?.text()?.trim()
			val bodyText = desktopSpans
				.map { it.text().replace('\u3000', ' ').trim() }
				.filter { it.isNotEmpty() }
				.joinToString("\n\n")
			val html = buildString {
				if (!chTitle.isNullOrEmpty()) {
					append("<h2>").append(org.jsoup.nodes.Entities.escape(chTitle)).append("</h2>\n")
				}
				append(NovelChapterCleaner.plainTextToHtml(bodyText))
			}
			return context.htmlPageUrl(html)
		}
		return super.getPageUrl(page)
	}
}

@MangaSourceParser("WUXIACLICK", "Wuxia.click", "en", ContentType.NOVEL)
internal class WuxiaClickParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.WUXIACLICK, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("wuxia.click")
	override val cardSelector = "a.group.flex.flex-col[href^='/novel/'], a[href^='/novel/']"
	override val chapterSelector = "a[href^='/chapter/']"
	override val contentSelector = ".reader-frame, main article, article"
	override val authorSelector = "main a[href^='/author/'], a[href^='/author/']"
	override val stateSelector = "span.rounded-full, .status"
	override val tagSelector = "a[href^='/category/'], .genres a"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		return "https://$domain/?page=$page"
	}
}

@MangaSourceParser("NOVELFULL", "NovelFull", "en", ContentType.NOVEL)
internal class NovelFullParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELFULL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelfull.com")
	override val cardSelector = ".list.list-truyen .row"
	override val chapterSelector = "#list-chapter ul.list-chapter li a"
	override val contentSelector = "#chapter-content"
	override val authorSelector = ".col-truyen-main .info a[href^='/author/']"
	override val stateSelector = ".col-truyen-main .info a[href^='/status/']"
	override val tagSelector = ".col-truyen-main .info a[href^='/genre/']"
	override val descSelector = ".col-truyen-main .desc .desc-text"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		val path = if (order == SortOrder.UPDATED) "latest-release-novel" else "hot-novel"
		return "https://$domain/$path?page=$page"
	}
}

@MangaSourceParser("ALLNOVEL", "AllNovel", "en", ContentType.NOVEL)
internal class AllNovelParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.ALLNOVEL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelfull.com", "allnovel.org")
	override val cardSelector = ".list.list-truyen .row"
	override val chapterSelector = "#list-chapter ul.list-chapter li a"
	override val contentSelector = "#chapter-content"
	override val authorSelector = ".col-truyen-main .info a[href^='/author/']"
	override val stateSelector = ".col-truyen-main .info a[href^='/status/']"
	override val tagSelector = ".col-truyen-main .info a[href^='/genre/']"
	override val descSelector = ".col-truyen-main .desc .desc-text"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		return "https://$domain/hot-novel?page=$page"
	}
}

@MangaSourceParser("READNOVELFULL", "ReadNovelFull", "en", ContentType.NOVEL)
internal class ReadNovelFullParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.READNOVELFULL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("readnovelfull.com")
	override val cardSelector = ".list.list-novel .row, .list.list-truyen .row"
	override val chapterSelector = "#list-chapter ul.list-chapter li a"
	override val contentSelector = "#chr-content, #chapter-content"
	override val authorSelector = ".info a[href*='/author/'], .info-meta a[href*='/author/']"
	override val stateSelector = ".info a[href*='/status/'], .status"
	override val tagSelector = ".info a[href*='/genre/'], .genres a"
	override val descSelector = ".desc-text"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/novel-list/search?keyword=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		val path = if (order == SortOrder.UPDATED) "latest-release-novel" else "hot-novel"
		return "https://$domain/novel-list/$path?page=$page"
	}
}

@MangaSourceParser("FREEWEBNOVEL", "FreeWebNovel", "en", ContentType.NOVEL)
internal class FreeWebNovelParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.FREEWEBNOVEL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("freewebnovel.com")
	override val cardSelector = ".col-content .li-row, .li-row"
	override val chapterSelector = "#idData li a, .ul-list5 li a"
	override val contentSelector = "#article"
	override val authorSelector = ".m-book1 .txt a[href^='/author/'], a[href^='/author/']"
	override val tagSelector = ".m-book1 .txt a[href^='/genre/'], a[href^='/genre/']"
	override val descSelector = ".m-desc .inner, .inner"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search/?searchkey=${java.net.URLEncoder.encode(q, "UTF-8")}"
		val sortPath = if (order == SortOrder.UPDATED) "latest-release-novel" else "most-popular"
		return if (page <= 1) "https://$domain/sort/$sortPath" else "https://$domain/sort/$sortPath/$page"
	}
}

@MangaSourceParser("LIBREAD", "LibRead", "en", ContentType.NOVEL)
internal class LibReadParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.LIBREAD, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("libread.com")
	override val cardSelector = ".ul-list1 .li-row, .col-content .li-row, .li-row"
	override val chapterSelector = "#idData li a, .ul-list5 li a"
	override val contentSelector = "#article"
	override val authorSelector = "a[href*='/author/']"
	override val tagSelector = "a[href*='/genre/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?searchkey=${java.net.URLEncoder.encode(q, "UTF-8")}"
		val sortPath = if (order == SortOrder.UPDATED) "latest-release" else "most-popular"
		return if (page <= 1) "https://$domain/sort/$sortPath" else "https://$domain/sort/$sortPath/$page"
	}
}

@MangaSourceParser("FANMTL", "FanMTL", "en", ContentType.NOVEL)
internal class FanMtlParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.FANMTL, pageSize = 30) {
	override val configKeyDomain = ConfigKey.Domain("www.fanmtl.com", "fanmtl.com")
	override val cardSelector = "ul.novel-list li.novel-item"
	override val chapterSelector = "#chpagedlist a[href^='/novel/'], ul.chapter-list li a"
	override val contentSelector = "section.page-in .chapter-content, .chapter-content"
	override val authorSelector = "article#novel .author span[itemprop=author], [itemprop=author]"
	override val stateSelector = ".header-stats span strong"
	override val tagSelector = ".categories ul li a.property-item"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val zeroPage = (page - 1).coerceAtLeast(0)
		val sort = when (order) {
			SortOrder.UPDATED -> "lastdotime"
			SortOrder.NEWEST -> "newstime"
			else -> "onclick"
		}
		return "https://$domain/list/all/all-$sort-$zeroPage.html"
	}
}

@MangaSourceParser("WUXIABOX", "WuxiaBox", "en", ContentType.NOVEL)
internal class WuxiaBoxParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.WUXIABOX, pageSize = 30) {
	override val configKeyDomain = ConfigKey.Domain("www.wuxiabox.com", "wuxiabox.com")
	override val cardSelector = "ul.novel-list li.novel-item"
	override val chapterSelector = "#chpagedlist a[href^='/novel/'], ul.chapter-list li a"
	override val contentSelector = "section.page-in .chapter-content, .chapter-content"
	override val authorSelector = "article#novel .author span[itemprop=author], [itemprop=author]"
	override val stateSelector = ".header-stats span strong"
	override val tagSelector = ".categories ul li a.property-item"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val zeroPage = (page - 1).coerceAtLeast(0)
		val sort = when (order) {
			SortOrder.UPDATED -> "lastdotime"
			SortOrder.NEWEST -> "newstime"
			else -> "onclick"
		}
		return "https://$domain/list/all/all-$sort-$zeroPage.html"
	}
}

@MangaSourceParser("NOVELNICE", "NovelNice", "en", ContentType.NOVEL)
internal class NovelNiceParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELNICE, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelnice.com")
	override val cardSelector = "a[href^='/read/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		val sort = if (order == SortOrder.UPDATED) "latest" else "views"
		return "https://$domain/novels?sort=$sort&page=$page"
	}
}

@MangaSourceParser("MTLNOVELME", "MTLNovel.me", "en", ContentType.NOVEL)
internal class MtlNovelMeParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.MTLNOVELME, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("mtlnovel.me")
	override val cardSelector = ".novel-box, .novel-item"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		return "https://$domain/list/?page=$page"
	}
}

@MangaSourceParser("MTLBOOKS", "MTLBooks", "en", ContentType.NOVEL)
internal class MtlBooksParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.MTLBOOKS, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("mtlbooks.com")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("LNMTL", "LNMTL", "en", ContentType.NOVEL)
internal class LnMtlParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.LNMTL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("lnmtl.com")
	override val cardSelector = ".media, .novel-item, a[href*='/novel/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		return "https://$domain/novel?page=$page"
	}
}

@MangaSourceParser("NOVELPIA", "Novelpia", "en", ContentType.NOVEL)
internal class NovelpiaParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELPIA, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("fucknovelpia.com")
	override val cardSelector = ".feed-item, a[href^='/novel/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("PAWREAD", "PawRead", "en", ContentType.NOVEL)
internal class PawReadParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.PAWREAD, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("pawread.com")
	override val cardSelector = ".list-comic, a[href*='/novel/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		return if (page <= 1) "https://$domain/" else "https://$domain/list/?page=$page"
	}
}

@MangaSourceParser("READONLINEFREEBOOK", "ReadOnlineFreeBook", "en", ContentType.NOVEL)
internal class ReadOnlineFreeBookParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.READONLINEFREEBOOK, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("readonlinefreebook.com")
	override val cardSelector = ".list-item, .item"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&page=$page"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("HIRAETH", "Hiraeth Translation", "en", ContentType.NOVEL)
internal class HiraethParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.HIRAETH, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("hiraethtranslation.com")

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/page/$page/?s=${q.replace(' ', '+')}&post_type=wp-manga"
		}
		val sort = when (order) {
			SortOrder.UPDATED -> "latest"
			SortOrder.NEWEST -> "new-manga"
			else -> "views"
		}
		return "https://$domain/novel/page/$page/?m_orderby=$sort"
	}
}

@MangaSourceParser("NOBADNOVEL", "NoBadNovel", "en", ContentType.NOVEL)
internal class NoBadNovelParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOBADNOVEL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("www.nobadnovel.com", "nobadnovel.com")
	override val cardSelector = "h4 a[href^='/series/'], a[href^='/series/']"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		return "https://$domain/series/page/$page"
	}
}
