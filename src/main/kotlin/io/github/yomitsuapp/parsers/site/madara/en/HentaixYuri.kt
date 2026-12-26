package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.selectFirstOrThrow
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import io.github.yomitsuapp.parsers.util.toTitleCase
import io.github.yomitsuapp.parsers.util.urlEncoded

@MangaSourceParser("HENTAIXYURI", "HentaiXYuri", "en", ContentType.HENTAI)
internal class HentaixYuri(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.HENTAIXYURI, "hentaixyuri.com", 16) {

	override val withoutAjax: Boolean
		get() = true

	override val filterCapabilities: MangaListFilterCapabilities
		get() = super.filterCapabilities.copy(
			isSearchWithFiltersSupported = false,
		)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		if (filter.query.isNullOrEmpty()) {
			return super.getListPage(page, order, filter)
		}
		val url = buildString {
			append("https://")
			append(domain)
			if (page > 0) {
				append("/page/")
				append(page + 1)
			}
			append("/?s=")
			append(filter.query.urlEncoded())
		}
		val doc = webClient.httpGet(url).parseHtml()
		return doc.select("div.type-wp-manga div.c-blog_item").map { div ->
			val a = div.selectFirstOrThrow("h4 a")
			val href = a.attrAsRelativeUrl("href")
			Manga(
				id = generateUid(href),
				url = href,
				publicUrl = href.toAbsoluteUrl(domain),
				coverUrl = div.selectFirst("img")?.src(),
				title = a.text(),
				altTitles = emptySet(),
				rating = RATING_UNKNOWN,
				tags = emptySet(),
				authors = emptySet(),
				state = null,
				source = source,
				contentRating = ContentRating.ADULT,
			)
		}
	}

	override suspend fun fetchAvailableTags(): Set<MangaTag> {
		val doc = webClient.httpGet("https://$domain/?s=&post_type=wp-manga").parseHtml()
		val set = mutableSetOf<MangaTag>()
		val titles = mutableSetOf<String>()
		doc.select("div.checkbox-group input[type=checkbox]").forEach { input ->
			val key = input.attr("value")
			val title = input.nextElementSibling()?.text()?.toTitleCase(sourceLocale)
			if (key.isNotEmpty() && !title.isNullOrEmpty() && titles.add(title.lowercase())) {
				set.add(MangaTag(key = key, title = title, source = source))
			}
		}
		return set
	}
}
