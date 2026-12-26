package io.github.yomitsuapp.parsers.site.madara.vi

import io.github.yomitsuapp.parsers.Broken
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

@Broken
@MangaSourceParser("MANGAZODIAC", "MangaZodiac", "vi")
internal class MangaZodiac(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANGAZODIAC, "mangazodiac.com")
