package io.github.yomitsuapp.parsers.site.mangareader.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser

@MangaSourceParser("ATHREASCANS", "AthreaScans", "en")
internal class AthreaScans(context: MangaLoaderContext) :
    MangaReaderParser(context, MangaParserSource.ATHREASCANS, "athreascans.com", pageSize = 20, searchPageSize = 10) {

    // The default "ts_reader" also matches an earlier inline script that uses ts_reader_control.
    override val selectTestScript = "script:containsData(ts_reader.run)"
}
