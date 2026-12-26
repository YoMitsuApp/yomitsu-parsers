package io.github.yomitsuapp.parsers.site.madara.fr

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.exception.AuthRequiredException
import io.github.yomitsuapp.parsers.exception.ParseException
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.*

@MangaSourceParser("MANGA_SCANTRAD", "MangaScantrad", "fr")
internal class MangaScantrad(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANGA_SCANTRAD, "manga-scantrad.com") {
	override val datePattern = "d MMMM yyyy"

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val fullUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(fullUrl).parseHtml()
		if (doc.getElementById("chapter-protector-data") != null) {
			return super.getPages(chapter)
		}
		if (doc.selectFirst(selectRequiredLogin) != null) {
			throw AuthRequiredException(source)
		}
		val root = doc.body().selectFirst(selectBodyPage) ?: throw ParseException(
			"No image found, try to log in",
			fullUrl,
		)
		return root.select(selectPage).flatMap { div ->
			div.selectOrThrow("img").map { img ->
				val url = (img.attrAsAbsoluteUrlOrNull("data-mst-reader-src") ?: img.requireSrc())
					.toRelativeUrl(domain)
				MangaPage(
					id = generateUid(url),
					url = url,
					preview = null,
					source = source,
				)
			}
		}
	}
}
