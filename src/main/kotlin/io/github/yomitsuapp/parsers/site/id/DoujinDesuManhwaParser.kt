package io.github.yomitsuapp.parsers.site.id

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaParserSource
import java.util.*

@MangaSourceParser("DOUJINDESU_MANHWA", "DoujinDesu Manhwa", "id")
internal class DoujinDesuManhwaParser(context: MangaLoaderContext) :
	BaseDoujinDesuParser(context, MangaParserSource.DOUJINDESU_MANHWA) {

	override val defaultTypes: String = "manhwa"

	override val availableContentTypes: Set<ContentType> = EnumSet.of(ContentType.MANHWA)
}
