package io.github.yomitsuapp.parsers.site.hotcomics.de

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.hotcomics.HotComicsParser

@MangaSourceParser("TOOMICSDE", "TooMicsDe", "de")
internal class TooMicsDe(context: MangaLoaderContext) :
	HotComicsParser(context, MangaParserSource.TOOMICSDE, "toomics.com/de") {
	override val isSearchSupported = false
	override val mangasUrl = "/webtoon/ranking/genre"
	override val selectMangas = "li > div.visual"
	override val selectMangaChapters = "li.normal_ep:has(.coin-type1)"
	override val selectTagsList = "div.genre_list li:not(.on) a"
	override val selectPages = "div[id^=load_image_] img"
	override val onePage = true
}
