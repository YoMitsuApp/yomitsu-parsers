package io.github.yomitsuapp.parsers.site.keyoapp.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser

/**
 * Keep source registration separate from the parser implementation: the implementation refers to its generated source
 * identity, while KSP needs to register that identity before it can compile the implementation.
 */
@MangaSourceParser("SURYASCANS", "GenzToon", "en")
internal class SuryaScans(context: MangaLoaderContext) : GenzToons(context)
