package io.github.yomitsuapp.parsers.site.all

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

/**
 * MangaPark revived on mangapark.tv (Madara). Older mangapark.* / mpark.to hosts are dead;
 * asurascans.us redirects here as well.
 */
@MangaSourceParser("MANGAPARK", "MangaPark", type = ContentType.HENTAI)
internal class MangaPark(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANGAPARK, "mangapark.tv") {
	override val listUrl = "manhwa/"
	override val tagPrefix = "manhwa-genre/"
}
