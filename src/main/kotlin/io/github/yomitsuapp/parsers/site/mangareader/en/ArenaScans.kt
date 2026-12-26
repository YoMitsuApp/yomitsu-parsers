package io.github.yomitsuapp.parsers.site.mangareader.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser

@MangaSourceParser("ARENASCANS", "Arenascans", "en")
internal class ArenaScans(context: MangaLoaderContext) :
	MangaReaderParser(context, MangaParserSource.ARENASCANS, "arenascan.com", pageSize = 20, searchPageSize = 10)
