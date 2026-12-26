package io.github.yomitsuapp.parsers.site.onemanga.fr

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.onemanga.OneMangaParser

@MangaSourceParser("MYHEROACADEMIASCAN", "MyHeroacAdemiaScan", "fr")
internal class MyHeroacAdemiaScan(context: MangaLoaderContext) :
	OneMangaParser(context, MangaParserSource.MYHEROACADEMIASCAN, "myheroacademiascan.com")
