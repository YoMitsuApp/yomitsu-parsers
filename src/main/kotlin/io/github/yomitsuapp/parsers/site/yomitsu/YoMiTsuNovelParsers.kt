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
		val html = bodyEl?.toChapterHtml(absUrl)?.nullIfEmpty()
			?: plainTextToHtml(doc.body().text())
		return context.htmlPageUrl(html)
	}
}

@MangaSourceParser("SONICMTL", "SonicMTL", "en", ContentType.NOVEL)
internal class SonicMtlParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.SONICMTL, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("www.sonicmtl.com", "sonicmtl.com")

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
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELBUDDY, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelbuddy.me", "novelbuddy.com")
	override val cardSelector = ".book-item, .manga-item, .section-item"
	override val chapterSelector = ".chapter-list li a, #chapter-list a"
	override val contentSelector = "#chapter__content, .chapter__content, .content-inner"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) {
			return "https://$domain/search?q=${q.replace(' ', '+')}&page=$page"
		}
		val sort = when (order) {
			SortOrder.UPDATED -> "latest"
			SortOrder.NEWEST -> "new"
			else -> "views"
		}
		return "https://$domain/az-list?sort=$sort&page=$page"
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
