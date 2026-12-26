package io.github.yomitsuapp.parsers.site.natsu.ja

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.natsu.NatsuParser

@MangaSourceParser("RAWKUMA", "Rawkuma", "ja")
internal class Rawkuma(context: MangaLoaderContext) :
	NatsuParser(context, MangaParserSource.RAWKUMA, pageSize = 24) {

	override val configKeyDomain = ConfigKey.Domain("rawkuma.net")
}
