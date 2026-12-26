package io.github.yomitsuapp.parsers.site.tr

import io.github.yomitsuapp.parsers.Broken
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.uzaymanga.UzayMangaParser

@Broken
@MangaSourceParser("UZAYMANGA", "Uzay Manga", "tr")
internal class UzayManga(context: MangaLoaderContext) :
	UzayMangaParser(
		context = context,
		source = MangaParserSource.UZAYMANGA,
		domain = "uzaymanga.com",
		cdnUrl = "https://uzaymangacdn3.efsaneler.can.re",
	)
