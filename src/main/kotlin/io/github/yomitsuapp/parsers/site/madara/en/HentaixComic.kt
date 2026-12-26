package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.*

@MangaSourceParser("HENTAIXCOMIC", "Hentai x Comic", "en", ContentType.HENTAI)
internal class HentaixComic(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.HENTAIXCOMIC, "hentaixcomic.com", 16) {

	override suspend fun fetchAvailableTags(): Set<MangaTag> {
		val doc = webClient.httpGet("https://$domain/?s=&post_type=wp-manga").parseHtml()
		val set = mutableSetOf<MangaTag>()
		val titles = mutableSetOf<String>()
		doc.select("div.checkbox-group input[type=checkbox]").forEach { input ->
			val key = input.attr("value")
			val title = input.nextElementSibling()?.text()?.toTitleCase()
			if (key.isNotEmpty() && !title.isNullOrEmpty() && titles.add(title.lowercase())) {
				set.add(MangaTag(key = key, title = title, source = source))
			}
		}
		return set
	}
}
