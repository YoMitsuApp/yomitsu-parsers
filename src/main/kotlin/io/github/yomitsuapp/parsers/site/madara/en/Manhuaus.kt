package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.attrOrNull
import io.github.yomitsuapp.parsers.util.mapNotNullToSet
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.toTitleCase

@MangaSourceParser("MANHUAUS", "ManhuaUs", "en")
internal class Manhuaus(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANHUAUS, "manhuaus.club") {

	override val withoutAjax: Boolean
		get() = true

	override suspend fun fetchAvailableTags(): Set<MangaTag> {
		val doc = webClient.httpGet("https://$domain/$listUrl").parseHtml()
		return doc.select("div#gchips a[href*=$tagPrefix]").mapNotNullToSet { a ->
			val href = a.attrOrNull("href")?.removeSuffix("/")?.substringAfterLast(tagPrefix, "")
				?.takeIf { it.isNotEmpty() } ?: return@mapNotNullToSet null
			MangaTag(
				key = href,
				title = a.ownText().toTitleCase(sourceLocale),
				source = source,
			)
		}
	}
}
