package io.github.yomitsuapp.parsers.site.mangareader.id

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
 * Live-verified parser for the migrated `komiku.to` SvelteKit platform (`/manga/<slug>`, `/<slug>-chapter-<n>`).
 * Fixes Kotatsu-Redo/kotatsu-parsers-redo#370 (empty chapter list after migration from `komiku.org`).
 */
@MangaSourceParser("KOMIKU", "Komiku", "id")
internal class Komiku(context: MangaLoaderContext) :
	PagedMangaParser(context, MangaParserSource.KOMIKU, pageSize = 24) {

	override val configKeyDomain = ConfigKey.Domain("komiku.to", "komiku.org")

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.UPDATED,
		SortOrder.POPULARITY,
		SortOrder.NEWEST,
	)

	override val filterCapabilities = MangaListFilterCapabilities(
		isSearchSupported = true,
	)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED),
	)

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("Referer", "https://$domain/")
		.build()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		val url = if (!q.isNullOrEmpty()) {
			"https://$domain/search?q=${q.urlEncoded()}&page=$page"
		} else {
			if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
		}
		val doc = webClient.httpGet(url).parseHtml()
		val seen = hashSetOf<String>()
		val candidates = doc.select("a.group[href^='/manga/'], a[href^='/manga/']")
		return candidates.mapNotNull { a ->
			val href = a.attr("href").trim().substringBefore('?').substringBefore('#')
			if (href == "/manga/" || href.contains("-chapter-") || !seen.add(href)) return@mapNotNull null
			val img = a.selectFirst("img")
			val title = (
				a.selectFirst("h3, h2, h4, .title, span.font-semibold")?.text()
					?: img?.attr("alt")
					?: a.attr("title")
					?: a.text()
				).replace(Regex("\\s+"), " ").trim().nullIfEmpty() ?: return@mapNotNull null
			val cover = img?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
				?: img?.attr("srcset")?.substringBefore(" ")?.takeIf { it.isNotBlank() }
			Manga(
				id = generateUid(href),
				title = title,
				altTitles = emptySet(),
				url = href,
				publicUrl = href.toAbsoluteUrl(domain),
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
		val title = doc.selectFirst("h1#comic-title, h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title
		val desc = doc.selectFirst("section[data-comic-summary] p[data-summary-text], p[data-comic-intro], #Sinopsis > p")
			?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val statusText = doc.select("dl[data-summary-details] a[href^='/status/']").text().lowercase()
		val state = when {
			statusText.contains("tamat") || statusText.contains("complet") || statusText.contains("end") -> MangaState.FINISHED
			statusText.contains("ongoing") || statusText.contains("berjalan") -> MangaState.ONGOING
			else -> manga.state
		}
		val tags = doc.select("dl[data-summary-details] a[href^='/genre/']").mapNotNullToSet { a ->
			val label = a.text().trim().nullIfEmpty() ?: return@mapNotNullToSet null
			val key = a.attr("href").removeSuffix("/").substringAfterLast('/')
			MangaTag(title = label, key = key.ifBlank { label.lowercase() }, source = source)
		}
		val cover = doc.selectFirst("img[src*='image.komiku.to'], meta[property=og:image]")?.let { el ->
			if (el.tagName() == "meta") el.attr("content").nullIfEmpty()
			else el.attr("src").nullIfEmpty()
		} ?: manga.coverUrl
		val seenCh = hashSetOf<String>()
		val rawChapters = doc.select(
			"section[aria-labelledby='chapters-title'] a[href*='-chapter-'], " +
				"[role='listitem'] a[href*='-chapter-'], " +
				"#Daftar_Chapter tr td.judulseries a",
		).mapNotNull { a ->
			val href = a.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (!seenCh.add(href)) return@mapNotNull null
			val chTitle = a.text().replace(Regex("\\s+"), " ").trim().nullIfEmpty() ?: return@mapNotNull null
			href to chTitle
		}.reversed()
		val chapters = rawChapters.mapChapters { index, (href, chTitle) ->
			val num = Regex("""chapter[-/\s]*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
				.find(href)?.groupValues?.getOrNull(1)?.toFloatOrNull()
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
			title = title,
			description = desc,
			state = state,
			tags = if (tags.isNotEmpty()) tags else manga.tags,
			coverUrl = cover,
			chapters = chapters,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val doc = webClient.httpGet(chapter.url.toAbsoluteUrl(domain)).parseHtml()
		val imgs = doc.select(".relative.w-full.bg-muted picture img, img[src*='img.mangaku.top'], #Baca_Komik img")
		val seen = hashSetOf<String>()
		return imgs.mapNotNull { img ->
			val src = img.attr("src").ifBlank { img.attr("data-src") }.trim()
			if (src.isEmpty() || src.startsWith("data:") || !seen.add(src)) return@mapNotNull null
			MangaPage(
				id = generateUid(src),
				url = src,
				preview = null,
				source = source,
			)
		}
	}
}
