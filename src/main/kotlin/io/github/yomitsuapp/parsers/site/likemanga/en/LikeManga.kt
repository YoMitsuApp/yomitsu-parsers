package io.github.yomitsuapp.parsers.site.likemanga.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.likemanga.LikeMangaParser

@MangaSourceParser("LIKEMANGA", "MGRead (LikeManga)", "en")
internal class LikeManga(context: MangaLoaderContext) :
	LikeMangaParser(context, MangaParserSource.LIKEMANGA, "mgread.io")
