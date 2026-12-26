package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.Broken
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

@Broken
@MangaSourceParser("MANGAYY", "MangaYY", "en")
internal class MangaYY(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANGAYY, "mangayy.org") {

	override val datePattern = "dd MMMM, yyyy"
}
