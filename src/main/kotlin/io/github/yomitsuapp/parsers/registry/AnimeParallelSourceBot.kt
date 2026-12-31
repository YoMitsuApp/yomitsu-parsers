package io.github.yomitsuapp.parsers.registry

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Parallel multi-bot runner over dynamic Anime sources registered via [ConfigurableSourceRegistryLoader].
 *
 * Uses bounded concurrency (`Semaphore(4)`) and strict per-source timeouts (`4_000ms`) so
 * catalog/search/stream resolution stays fast and never blocks the UI thread. All resolved video
 * links are filtered through [StreamExtractor.isAdOrTrackerUrl].
 */
public object AnimeParallelSourceBot {

	public const val DEFAULT_MAX_CONCURRENCY: Int = 4
	public const val DEFAULT_TIMEOUT_MS: Long = 4_000L

	public val ADULT_ANIME_SOURCE_IDS: Set<String> = linkedSetOf(
		"UNCENSOREDHENTAI",
		"HANIME_GG",
		"HENTAICITY",
		"HENTAIMAMA",
		"HENTAIMOON",
		"HENTAIPLAY",
		"WATCHHENTAI",
		"HENTAIBROS",
		"RULE34VIDEO",
		"HANIME_TV",
		"HENTAIHAVEN_CO",
		"HENTAIHAVEN_XXX",
		"HENTAI_TV",
		"HENTAIOCEAN",
		"HENTAIFOX_TV",
	)

	public fun registeredAnimeSources(includeNsfw: Boolean): List<ConfigurableParserMangaSource> =
		ConfigurableSourceRegistryLoader.sources.filter { src ->
			src.config.mediaDomain == MediaDomain.ANIME && (includeNsfw || !src.isNsfw)
		}

	public suspend fun fetchCatalogParallel(
		context: MangaLoaderContext,
		includeNsfw: Boolean,
		query: String? = null,
		offset: Int = 0,
		timeoutMs: Long = DEFAULT_TIMEOUT_MS,
		maxConcurrency: Int = DEFAULT_MAX_CONCURRENCY,
	): List<Manga> = coroutineScope {
		val sources = registeredAnimeSources(includeNsfw)
		if (sources.isEmpty()) return@coroutineScope emptyList()
		val sem = Semaphore(maxConcurrency.coerceIn(1, 6))
		val filter = if (query.isNullOrBlank()) MangaListFilter.EMPTY else MangaListFilter(query = query.trim())
		sources.map { src ->
			async(Dispatchers.IO) {
				sem.withPermit {
					withTimeoutOrNull(timeoutMs) {
						runCatching {
							val parser = ConfigurableSourceRegistryLoader.newParser(src, context)
							val order = parser.availableSortOrders.firstOrNull { it == SortOrder.UPDATED }
								?: parser.availableSortOrders.firstOrNull()
								?: SortOrder.POPULARITY
							parser.getList(offset, order, filter)
						}.getOrDefault(emptyList())
					}.orEmpty()
				}
			}
		}.awaitAll().flatten()
	}

	public suspend fun resolveCleanStreams(
		source: ConfigurableParserMangaSource,
		chapter: MangaChapter,
		context: MangaLoaderContext,
		timeoutMs: Long = DEFAULT_TIMEOUT_MS,
	): List<MangaPage> = withTimeoutOrNull(timeoutMs) {
		runCatching {
			val parser = ConfigurableSourceRegistryLoader.newParser(source, context)
			filterAdPages(parser.getPages(chapter))
		}.getOrDefault(emptyList())
	}.orEmpty()

	public fun filterAdPages(pages: List<MangaPage>): List<MangaPage> =
		pages.filter { p ->
			val raw = p.url.trim()
			raw.startsWith("http", ignoreCase = true) && !StreamExtractor.isAdOrTrackerUrl(raw)
		}
}
