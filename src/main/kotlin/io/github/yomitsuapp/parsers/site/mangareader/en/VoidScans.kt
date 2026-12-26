package io.github.yomitsuapp.parsers.site.mangareader.en

import io.github.yomitsuapp.parsers.Broken
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser

@Broken("Redirect to HiveComic")
@MangaSourceParser("VOIDSCANS", "HiveToon", "en")
internal class VoidScans(context: MangaLoaderContext) :
	MangaReaderParser(context, MangaParserSource.VOIDSCANS, "hivetoon.com", pageSize = 15, searchPageSize = 10)
