package io.github.yomitsuapp.parsers.site.natsu.ja

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.core.PagedMangaParser
import io.github.yomitsuapp.parsers.model.ContentRating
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
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.mapChapters
import io.github.yomitsuapp.parsers.util.mapNotNullToSet
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import io.github.yomitsuapp.parsers.util.urlEncoded
import java.util.EnumSet

/**
 * Live-verified parser for the redesigned `rawkuma.net` Nuxt SPA (`/series/<slug>`).
 * Fixes Kotatsu-Redo/kotatsu-parsers-redo#371.
 */
@MangaSourceParser("RAWKUMA", "Rawkuma", "ja")
internal class Rawkuma(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.RAWKUMA, pageSize = 24) {

	override val configKeyDomain = ConfigKey.Domain("rawkuma.net")

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.UPDATED,
		SortOrder.POPULARITY,
		SortOrder.NEWEST,
	)

	override val filterCapabilities = MangaListFilterCapabilities(
		isSearchSupported = true,
	)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions()

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/search?q=${q.urlEncoded()}&page=$page"
		} else {
			when (order) {
				SortOrder.POPULARITY -> if (page <= 1) "https://$domain/" else "https://$domain/search?sort=popular&page=$page"
				SortOrder.NEWEST -> "https://$domain/search?sort=newest&page=$page"
				else -> if (page <= 1) "https://$domain/" else "https://$domain/search?page=$page"
			}
		}
		val doc = webClient.httpGet(url).parseHtml()
		val seen = hashSetOf<String>()
		val results = mutableListOf<Manga>()

		fun push(hrefRaw: String?, titleRaw: String?, coverRaw: String?) {
			val rel = hrefRaw?.trim()?.takeIf { it.contains("/series/") && !it.contains("/chapter/") }
				?.let { if (it.startsWith("http")) it.substringAfter(domain).ifBlank { return } else it }
				?.let { if (it.startsWith("/")) it else "/$it" }
				?: return
			if (!seen.add(rel)) return
			val title = titleRaw?.trim()?.nullIfEmpty() ?: return
			val cover = coverRaw?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("data:") }
			results += Manga(
				id = generateUid(rel),
				title = title,
				altTitles = emptySet(),
				url = rel,
				publicUrl = rel.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				source = source,
			)
		}

		doc.select("article.updateItem").forEach { item ->
			val link = item.selectFirst("a.uTitle.mangaLink, a.thumb.mangaLink, a[href*='/series/']")
			val img = item.selectFirst("a.thumb img, img")
			push(
				link?.attr("href"),
				item.selectFirst("a.uTitle.mangaLink")?.text() ?: link?.attr("title") ?: img?.attr("alt"),
				img?.attr("src")?.ifBlank { img.attr("data-src") },
			)
		}
		doc.select("a.card[href*='/series/'], a.mangaLink[href*='/series/']").forEach { a ->
			val img = a.selectFirst("div.cover img, img")
			push(
				a.attr("href"),
				a.selectFirst("h3, h2, .title")?.text() ?: a.attr("title") ?: img?.attr("alt") ?: a.text(),
				img?.attr("src")?.ifBlank { img.attr("data-src") },
			)
		}
		return results
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val normalizedUrl = manga.url.replace("/manga/", "/series/")
		val doc = webClient.httpGet(normalizedUrl.toAbsoluteUrl(domain)).parseHtml()
		val title = doc.selectFirst(".mangaDetailIdentity h1, h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title
		val desc = doc.selectFirst("p.mangaSynopsis, .synopsis")?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val cover = doc.selectFirst(".mangaDetailCover img, img[src*='cdn.rawkuma.com/cover/'], meta[property=og:image]")?.let { el ->
			if (el.tagName() == "meta") el.attr("content").nullIfEmpty()
			else el.attr("src").ifBlank { el.attr("data-src") }.nullIfEmpty()
		} ?: manga.coverUrl
		val statusText = doc.select(".mangaStatusRow .mangaStatusPill, .metaCompact .metaCompactRow").text().lowercase()
		val state = when {
			statusText.contains("completed") || statusText.contains("finished") -> MangaState.FINISHED
			statusText.contains("hiatus") || statusText.contains("paused") -> MangaState.PAUSED
			statusText.contains("ongoing") || statusText.contains("publishing") -> MangaState.ONGOING
			else -> manga.state
		}
		val tags = doc.select(".mangaGenreRow a.mangaGenreBtn, a[href*='genre=']").mapNotNullToSet { a ->
			val label = a.text().trim().nullIfEmpty() ?: return@mapNotNullToSet null
			MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
		}
		val seenCh = hashSetOf<String>()
		val rawChapters = doc.select("#v11ChapterList .chapterRowV11 a.chapterMainLink, a[href*='/chapter/']").mapNotNull { a ->
			val href = a.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (!href.contains("/chapter/") || !seenCh.add(href)) return@mapNotNull null
			val chTitle = a.text().replace(Regex("\\s+"), " ").trim().nullIfEmpty() ?: return@mapNotNull null
			href to chTitle
		}.reversed()
		val chapters = rawChapters.mapChapters { index, (href, chTitle) ->
			val num = Regex("""chapter[-/\s]*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
				.find(href)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: Regex("""(\d+(?:\.\d+)?)""").find(chTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (index + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = chTitle,
				number = num,
				volume = 0,
				url = href,
				scanlator = null,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
		return manga.copy(
			url = normalizedUrl,
			publicUrl = normalizedUrl.toAbsoluteUrl(domain),
			title = title,
			description = desc,
			coverUrl = cover,
			state = state,
			tags = if (tags.isNotEmpty()) tags else manga.tags,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val url = chapter.url.replace("/manga/", "/series/").toAbsoluteUrl(domain)
		val doc = webClient.httpGet(url).parseHtml()
		return doc.select("#readerContent .readerPageBox img.readerPage, img.fitWidth.readerPage, img[src*='cdn.rawkuma.com/w/']")
			.mapNotNull { img ->
				val src = img.attr("src").ifBlank { img.attr("data-src") }.trim()
				if (src.isEmpty() || src.startsWith("data:")) return@mapNotNull null
				MangaPage(
					id = generateUid(src),
					url = src,
					preview = null,
					source = source,
				)
			}
	}
}
