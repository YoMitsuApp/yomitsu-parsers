package io.github.yomitsuapp.parsers.site.mangareader.es

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser

@MangaSourceParser("UCHUUJINMANGAS", "Uchuujin Mangas", "es")
internal class UchuujinMangas(context: MangaLoaderContext) :
	MangaReaderParser(context, MangaParserSource.UCHUUJINMANGAS, "uchuujinmangas.com", pageSize = 20, searchPageSize = 10) {
	override val datePattern = "d 'de' MMMM 'de' yyyy"
}
