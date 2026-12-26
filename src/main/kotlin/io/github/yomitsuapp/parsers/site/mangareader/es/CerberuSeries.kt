package io.github.yomitsuapp.parsers.site.mangareader.es

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser
import io.github.yomitsuapp.parsers.util.*

@MangaSourceParser("LEGIONSCANS", "CerberusSeries", "es")
internal class CerberuSeries(context: MangaLoaderContext) :
	MangaReaderParser(context, MangaParserSource.LEGIONSCANS, "legionscans.com", pageSize = 20, searchPageSize = 10) {

	// Site is Themesia under the /wp WordPress path (no longer HeanCms).
	override val listUrl = "/wp/manga"

	override val filterCapabilities: MangaListFilterCapabilities
		get() = super.filterCapabilities.copy(
			isTagsExclusionSupported = false,
		)

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		if (!filter.query.isNullOrEmpty()) {
			val url = buildString {
				append("https://")
				append(domain)
				append("/wp/page/")
				append(page)
				append("/?s=")
				append(filter.query.urlEncoded())
			}
			return parseMangaList(webClient.httpGet(url).parseHtml())
		}
		return super.getListPage(page, order, filter)
	}
}
