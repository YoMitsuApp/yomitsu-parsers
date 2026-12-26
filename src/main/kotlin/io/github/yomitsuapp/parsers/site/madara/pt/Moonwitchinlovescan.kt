package io.github.yomitsuapp.parsers.site.madara.pt

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser


@MangaSourceParser("MOONWITCHINLOVESCAN", "MoonWitchinScan", "pt")
internal class Moonwitchinlovescan(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MOONWITCHINLOVESCAN, "moonwitchscan.com.br", 10) {
	override val datePattern: String = "dd 'de' MMMMM 'de' yyyy"
}
