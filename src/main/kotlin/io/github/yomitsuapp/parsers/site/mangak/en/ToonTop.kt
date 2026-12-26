package io.github.yomitsuapp.parsers.site.mangak.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.Demographic
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangak.MangaKParser

@MangaSourceParser("TOONTOPIO", "ToonTop.io", "en", ContentType.HENTAI)
internal class ToonTopIO(context: MangaLoaderContext) :
	MangaKParser(context, MangaParserSource.TOONTOPIO, "toontop.io") {

	// The site offers the filter, but no title carries a demographic, so every value lists nothing.
	override val supportedDemographics: Set<Demographic> = emptySet()
}
