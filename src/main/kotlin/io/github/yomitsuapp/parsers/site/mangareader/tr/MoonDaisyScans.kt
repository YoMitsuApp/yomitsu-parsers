package io.github.yomitsuapp.parsers.site.mangareader.tr

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser

@MangaSourceParser("MOONDAISY_SCANS", "MoonDaisyScans", "tr", ContentType.HENTAI)
internal class MoonDaisyScans(context: MangaLoaderContext) :
	MangaReaderParser(
		context,
		MangaParserSource.MOONDAISY_SCANS,
		"moondaisyscans.biz",
		pageSize = 20,
		searchPageSize = 10,
	) {
	override val filterCapabilities: MangaListFilterCapabilities
		get() = super.filterCapabilities.copy(
			isTagsExclusionSupported = false,
		)
}
