package io.github.yomitsuapp.parsers.health

import io.github.yomitsuapp.parsers.DirectParsersAccess
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.registry.ConfigurableSourceRegistryLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.URLDecoder
import java.util.Base64
import java.util.concurrent.TimeUnit

public enum class SourceHealthStatus {
	FIRE,
	DARK_FIRE,
}

public data class SourceHealthRecord(
	public val sourceId: String,
	public val panel: String,
	public val status: SourceHealthStatus,
	public val verifiedAtEpochMs: Long,
	public val reason: String = "",
) {
	public fun toJson(): JSONObject = JSONObject()
		.put("sourceId", sourceId)
		.put("panel", panel)
		.put("status", status.name)
		.put("verifiedAtEpochMs", verifiedAtEpochMs)
		.apply { if (reason.isNotBlank()) put("reason", reason.take(120)) }
}

/**
 * 3-step deep health verifier across all 6 panels (`COMIC`, `NOVEL`, `ONE_NOVEL`, `ANIME`,
 * `DONGHUA`, `DRAMA`):
 *   1. Catalog (`getListPage`): `>= 1` valid series with non-empty title & URL.
 *   2. Chapters / Episodes (`getDetails`): `>= 1` visible chapter or episode.
 *   3. Playable / Readable (`getPages` / `getPageUrl`):
 *      - Video (`ANIME`, `DONGHUA`, `DRAMA`): `>= 1` non-ad http(s) stream/embed URL.
 *      - Comic (`COMIC`): `>= 1` valid page image URL.
 *      - Novel (`NOVEL`, `ONE_NOVEL`): readable text `>= 100` chars.
 */
public object SourceHealthCheckBot {

	public const val MIN_NOVEL_TEXT_CHARS: Int = 100

	public suspend fun verifySource(
		source: MangaParserSource,
		context: MangaLoaderContext,
		timeoutMs: Long = 22_000L,
		nowMs: Long = System.currentTimeMillis(),
	): SourceHealthRecord {
		val panel = panelLabelFor(source)
		return runCatching {
			withTimeoutOrNull(timeoutMs) {
				val parser = context.newParserInstance(source)
				// Stage 1: Catalog
				val order = parser.availableSortOrders.firstOrNull { it == SortOrder.UPDATED }
					?: parser.availableSortOrders.firstOrNull { it == SortOrder.POPULARITY }
					?: parser.availableSortOrders.firstOrNull()
					?: SortOrder.UPDATED
				val list = parser.getList(0, order, MangaListFilter.EMPTY)
					.ifEmpty {
						val alt = parser.availableSortOrders.firstOrNull { it != order } ?: SortOrder.POPULARITY
						parser.getList(0, alt, MangaListFilter.EMPTY)
					}
				val first = list.firstOrNull { it.title.isNotBlank() && it.url.isNotBlank() }
					?: return@withTimeoutOrNull SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "empty_catalog")

				// Stage 2: Chapters / Episodes
				val details = parser.getDetails(first)
				val chapters = details.chapters.orEmpty()
				val targetChapter = chapters.lastOrNull { it.url.isNotBlank() }
					?: chapters.firstOrNull { it.url.isNotBlank() }
					?: return@withTimeoutOrNull SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "empty_chapters")

				// Stage 3: Playable / Readable
				val pages = parser.getPages(targetChapter)
				if (pages.isEmpty()) {
					return@withTimeoutOrNull SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "empty_pages")
				}
				val ok = when (source.mediaDomain) {
					MediaDomain.ANIME, MediaDomain.DONGHUA, MediaDomain.DRAMA -> {
						pages.any { p ->
							p.url.startsWith("http", ignoreCase = true) && !StreamExtractor.isAdOrTrackerUrl(p.url)
						}
					}
					MediaDomain.NOVEL -> {
						val pageUrl = parser.getPageUrl(pages.first())
						val decoded = decodeHtmlDataUrl(pageUrl) ?: pageUrl
						val plainLen = Jsoup.parseBodyFragment(decoded).text().trim().length
						plainLen >= MIN_NOVEL_TEXT_CHARS
					}
					MediaDomain.COMIC -> {
						pages.any { p ->
							val u = p.url.substringBefore('#')
							u.startsWith("http", ignoreCase = true) || u.startsWith("//")
						}
					}
				}
				if (ok) {
					SourceHealthRecord(source.name, panel, SourceHealthStatus.FIRE, nowMs, "verified_3step")
				} else {
					SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "stage3_failed")
				}
			} ?: SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "timeout")
		}.getOrElse { err ->
			SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, err.javaClass.simpleName)
		}
	}

	public fun panelLabelFor(source: MangaParserSource): String = when {
		source.name.equals("QIDIAN", ignoreCase = true) -> "ONE_NOVEL"
		source.contentType == ContentType.NOVEL || source.mediaDomain == MediaDomain.NOVEL -> "NOVEL"
		source.mediaDomain == MediaDomain.ANIME -> "ANIME"
		source.mediaDomain == MediaDomain.DONGHUA -> "DONGHUA"
		source.mediaDomain == MediaDomain.DRAMA -> "DRAMA"
		else -> "COMIC"
	}

	public fun decodeHtmlDataUrl(url: String): String? {
		if (!url.startsWith("data:", ignoreCase = true)) return null
		val comma = url.indexOf(',')
		if (comma <= 0) return null
		val meta = url.substring(5, comma).lowercase()
		val data = url.substring(comma + 1)
		return runCatching {
			if (meta.contains(";base64")) {
				String(Base64.getDecoder().decode(data), Charsets.UTF_8)
			} else {
				URLDecoder.decode(data, "UTF-8")
			}
		}.getOrNull()
	}

	public fun buildManifestJson(records: List<SourceHealthRecord>, generatedAtMs: Long = System.currentTimeMillis()): JSONObject {
		val arr = JSONArray()
		records.sortedBy { it.sourceId }.forEach { arr.put(it.toJson()) }
		return JSONObject()
			.put("version", 1)
			.put("generatedAtEpochMs", generatedAtMs)
			.put("totalCount", records.size)
			.put("fireCount", records.count { it.status == SourceHealthStatus.FIRE })
			.put("darkFireCount", records.count { it.status == SourceHealthStatus.DARK_FIRE })
			.put("sources", arr)
	}

	/**
	 * Pure-JVM headless context suitable for CI health verification without Android WebView.
	 */
	@OptIn(DirectParsersAccess::class)
	public class HeadlessLoaderContext(
		override val cookieJar: CookieJar = CookieJar.NO_COOKIES,
		override val httpClient: OkHttpClient = defaultClient(),
		override val parsers: io.github.yomitsuapp.parsers.ParsersBundle = ConfigurableSourceRegistryLoader.createCompositeBundle(ParsersBundleImpl),
	) : MangaLoaderContext() {
		override fun encodeBase64(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
		override fun decodeBase64(data: String): ByteArray = Base64.getDecoder().decode(data)
		override fun getPreferredLocales(): List<java.util.Locale> = listOf(java.util.Locale.ENGLISH)
		override suspend fun evaluateJs(script: String): String? = null
		override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? = null
		override fun getDefaultUserAgent(): String =
			"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
		override fun getConfig(source: io.github.yomitsuapp.parsers.model.MangaSource): io.github.yomitsuapp.parsers.config.MangaSourceConfig =
			DefaultSourceConfig
		override fun requestBrowserAction(
			parser: io.github.yomitsuapp.parsers.MangaParser,
			url: String,
		): Nothing = throw IllegalStateException("Browser action unavailable in headless CI runner")
		override fun redrawImageResponse(
			response: okhttp3.Response,
			redraw: (io.github.yomitsuapp.parsers.bitmap.Bitmap) -> io.github.yomitsuapp.parsers.bitmap.Bitmap,
		): okhttp3.Response = response
		override fun createBitmap(width: Int, height: Int): io.github.yomitsuapp.parsers.bitmap.Bitmap =
			throw UnsupportedOperationException("Bitmap unavailable in headless CI runner")

		private object DefaultSourceConfig : io.github.yomitsuapp.parsers.config.MangaSourceConfig {
			override fun <T> get(key: io.github.yomitsuapp.parsers.config.ConfigKey<T>): T = key.defaultValue
		}

		public companion object {
			public fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
				.connectTimeout(8, TimeUnit.SECONDS)
				.readTimeout(12, TimeUnit.SECONDS)
				.followRedirects(true)
				.build()
		}
	}

	/**
	 * CLI entrypoint invoked by `.github/workflows/source-health-bot.yml`:
	 * `args[0]` = output path (default `registry/source_health.json`)
	 * `args[1]` = max sources to live-probe (default `60`, prioritising non-broken sources across all 6 panels)
	 */
	@OptIn(DirectParsersAccess::class)
	@JvmStatic
	public fun main(args: Array<String>) {
		val outPath = args.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "registry/source_health.json"
		val maxLive = args.getOrNull(1)?.toIntOrNull() ?: 60
		val now = System.currentTimeMillis()
		val bundle = ConfigurableSourceRegistryLoader.createCompositeBundle(ParsersBundleImpl)
		val all = bundle.sources
		val priorityNames = setOf(
			"MANGADEX", "MANHUARM", "QIDIAN", "WUXIACLICK", "ROYALROAD", "NOVELFIRE",
			"NOVELFULL", "ANIMEXIN", "DONGHUASTREAM", "ANIZONE", "HIANIME", "ASIAFLIX",
			"MYASIANTV", "DRAMACOOL", "MANGABAT", "MANGAPLUS", "ASURACOMIC", "COMICK",
		)
		val toProbe = (all.filter { it.name.uppercase() in priorityNames } +
			all.filter { !it.isBroken && it.mediaDomain != MediaDomain.COMIC }.take(24) +
			all.filter { !it.isBroken && it.mediaDomain == MediaDomain.COMIC }.take(24))
			.distinctBy { it.name }
			.take(maxLive)

		val ctx = HeadlessLoaderContext()
		val sem = Semaphore(6)
		val probedRecords = runBlocking(Dispatchers.IO) {
			toProbe.map { src ->
				async {
					sem.withPermit {
						val rec = if (src is MangaParserSource) {
							verifySource(src, ctx, timeoutMs = 15_000L, nowMs = now)
						} else {
							SourceHealthRecord(src.name, "COMIC", SourceHealthStatus.DARK_FIRE, now, "unsupported_type")
						}
						rec
					}
				}
			}.awaitAll()
		}
		val byId = LinkedHashMap<String, SourceHealthRecord>()
		probedRecords.forEach { byId[it.sourceId] = it }
		for (src in all) {
			if (byId.containsKey(src.name)) continue
			if (src is MangaParserSource && src.isBroken) {
				byId[src.name] = SourceHealthRecord(src.name, panelLabelFor(src), SourceHealthStatus.DARK_FIRE, now, "marked_broken")
			}
		}
		val manifest = buildManifestJson(byId.values.toList(), now)
		val file = File(outPath)
		file.parentFile?.mkdirs()
		file.writeText(manifest.toString(2), Charsets.UTF_8)
		println("Wrote ${byId.size} source health records (FIRE=${manifest.getInt("fireCount")}, DARK_FIRE=${manifest.getInt("darkFireCount")}) to ${file.absolutePath}")
	}
}
