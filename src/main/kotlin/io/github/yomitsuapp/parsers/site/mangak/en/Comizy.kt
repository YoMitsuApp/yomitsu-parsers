package io.github.yomitsuapp.parsers.site.mangak.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangak.MangaKParser

@MangaSourceParser("COMIZYIO", "Comizy.io", "en", ContentType.MANGA)
internal class Comizy(context: MangaLoaderContext) :
	MangaKParser(context, MangaParserSource.COMIZYIO, "comizy.io")
