package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.Broken
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

@Broken
@MangaSourceParser("MANGA1001", "Manga1001", "en")
internal class Manga1001(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANGA1001, "manga-1001.com", 10)
