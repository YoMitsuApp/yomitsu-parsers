package io.github.yomitsuapp.parsers.health

import io.github.yomitsuapp.parsers.DirectParsersAccess
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.exception.AuthRequiredException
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
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException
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
 *   1. Catalog (`getList`): checks up to 2 sort orders / catalog pages before failing.
 *   2. Chapters / Episodes (`getDetails`): checks up to 2 series before failing.
 *   3. Playable / Readable (`getPages` / `getPageUrl`):
 *      - Video (`ANIME`, `DONGHUA`, `DRAMA`): `>= 1` non-ad http(s) stream/embed URL.
 *      - Comic (`COMIC`): `>= 1` valid page image URL.
 *      - Novel (`NOVEL`, `ONE_NOVEL`): readable text `>= 100` chars.
 *
 * Anti-false-negative policy (`verifySourceOrNull`):
 * - Uses realistic browser `User-Agent`, `Accept`, `Accept-Language`, and per-source `Referer`.
 * - Rate-limited (`429`), bot-challenged (`403` / `503` / Cloudflare), auth-gated, or ambiguous
 *   timeouts return `null` (neutral) instead of falsely marking working sites `DARK_FIRE`.
 */
public object SourceHealthCheckBot {

	public const val MIN_NOVEL_TEXT_CHARS: Int = 100
	public const val DEFAULT_PROBE_TIMEOUT_MS: Long = 4_000L

	/**
	 * Backwards-compatible wrapper returning `SourceHealthRecord` (maps neutral results cleanly).
	 */
	public suspend fun verifySource(
		source: MangaParserSource,
		context: MangaLoaderContext,
		timeoutMs: Long = 10_000L,
		nowMs: Long = System.currentTimeMillis(),
	): SourceHealthRecord {
		val panel = panelLabelFor(source)
		return verifySourceOrNull(source, context, timeoutMs, nowMs)
			?: SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "ambiguous_timeout")
	}

	/**
	 * Tri-state health probe: returns `FIRE`, `DARK_FIRE` (only when confirmed unreachable/empty/unplayable),
	 * or `null` when rate-limited (`429`), challenged (`403`/`503`/CF), auth-gated, or transiently ambiguous.
	 */
	public suspend fun verifySourceOrNull(
		source: MangaParserSource,
		context: MangaLoaderContext,
		timeoutMs: Long = 10_000L,
		nowMs: Long = System.currentTimeMillis(),
	): SourceHealthRecord? {
		val panel = panelLabelFor(source)
		if (source.isBroken) {
			return SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, "marked_broken")
		}
		return try {
			withTimeoutOrNull(timeoutMs) {
				val parser = context.newParserInstance(source)
				// Stage 1: try up to 2 catalog sort orders/pages
				val sortCandidates = buildList {
					parser.availableSortOrders.firstOrNull { it == SortOrder.UPDATED }?.let { add(it) }
					parser.availableSortOrders.firstOrNull { it == SortOrder.POPULARITY }?.let { add(it) }
					parser.availableSortOrders.forEach { if (it !in this) add(it) }
					if (isEmpty()) add(SortOrder.UPDATED)
				}.take(2)

				var catalog = emptyList<io.github.yomitsuapp.parsers.model.Manga>()
				var lastErr: Throwable? = null
				for (order in sortCandidates) {
					val attempt = runCatching {
						parser.getList(0, order, MangaListFilter.EMPTY)
					}
					val list = attempt.getOrNull().orEmpty().filter { it.title.isNotBlank() && it.url.isNotBlank() }
					if (list.isNotEmpty()) {
						catalog = list
						break
					}
					attempt.exceptionOrNull()?.let { err ->
						lastErr = err
						if (isNeutralError(err)) return@withTimeoutOrNull null
					}
				}
				if (catalog.isEmpty()) {
					if (lastErr != null && !isConfirmedDeadError(lastErr!!)) {
						return@withTimeoutOrNull null
					}
					return@withTimeoutOrNull SourceHealthRecord(
						source.name,
						panel,
						SourceHealthStatus.DARK_FIRE,
						nowMs,
						lastErr?.javaClass?.simpleName ?: "empty_catalog",
					)
				}

				// Stage 2 & 3: test up to 2 series before confirming unplayable
				var sawNeutral = false
				var sawChapters = false
				var lastStageErr: Throwable? = null
				for (candidate in catalog.take(2)) {
					val detailsAttempt = runCatching { parser.getDetails(candidate) }
					val details = detailsAttempt.getOrNull()
					if (details == null) {
						detailsAttempt.exceptionOrNull()?.let { err ->
							lastStageErr = err
							if (isNeutralError(err)) sawNeutral = true
						}
						continue
					}
					val chapters = details.chapters.orEmpty()
					val targetChapter = chapters.lastOrNull { it.url.isNotBlank() }
						?: chapters.firstOrNull { it.url.isNotBlank() }
					if (targetChapter == null) continue
					sawChapters = true

					val pagesAttempt = runCatching { parser.getPages(targetChapter) }
					val pages = pagesAttempt.getOrNull().orEmpty()
					if (pages.isEmpty()) {
						pagesAttempt.exceptionOrNull()?.let { err ->
							lastStageErr = err
							if (isNeutralError(err)) sawNeutral = true
						}
						continue
					}
					val ok = when (source.mediaDomain) {
						MediaDomain.ANIME, MediaDomain.DONGHUA, MediaDomain.DRAMA -> {
							pages.any { p ->
								p.url.startsWith("http", ignoreCase = true) && !StreamExtractor.isAdOrTrackerUrl(p.url)
							}
						}
						MediaDomain.NOVEL -> {
							val pageUrl = runCatching { parser.getPageUrl(pages.first()) }.getOrElse { err ->
								if (isNeutralError(err)) sawNeutral = true
								lastStageErr = err
								""
							}
							if (pageUrl.isBlank()) {
								false
							} else {
								val decoded = decodeHtmlDataUrl(pageUrl) ?: pageUrl
								Jsoup.parseBodyFragment(decoded).text().trim().length >= MIN_NOVEL_TEXT_CHARS
							}
						}
						MediaDomain.COMIC -> {
							pages.any { p ->
								val u = p.url.substringBefore('#')
								u.startsWith("http", ignoreCase = true) || u.startsWith("//")
							}
						}
					}
					if (ok) {
						return@withTimeoutOrNull SourceHealthRecord(source.name, panel, SourceHealthStatus.FIRE, nowMs, "verified_3step")
					}
				}
				if (sawNeutral) {
					return@withTimeoutOrNull null
				}
				if (lastStageErr != null && !isConfirmedDeadError(lastStageErr!!)) {
					return@withTimeoutOrNull null
				}
				val reason = if (!sawChapters) "empty_chapters" else "stage3_failed"
				SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, reason)
			} // Timeout returns null (ambiguous/slow -> neutral, NOT false DARK_FIRE)
		} catch (err: Throwable) {
			if (isConfirmedDeadError(err)) {
				SourceHealthRecord(source.name, panel, SourceHealthStatus.DARK_FIRE, nowMs, err.javaClass.simpleName)
			} else {
				null
			}
		}
	}

	public fun classifyHttpStatus(code: Int): SourceHealthStatus? = when (code) {
		in 200..299 -> SourceHealthStatus.FIRE
		404, 410, in 500..502, 504 -> SourceHealthStatus.DARK_FIRE
		403, 429, 503, 408 -> null // Rate-limited / CF-challenged / temporary -> neutral
		else -> null
	}

	public fun isNeutralError(err: Throwable): Boolean {
		if (err is AuthRequiredException || err is SocketTimeoutException) {
			return true
		}
		val msg = (err.message ?: "").lowercase()
		val name = err.javaClass.simpleName.lowercase()
		if (name.contains("cloudflare") || name.contains("captcha") || name.contains("timeout") || name.contains("protected")) return true
		return msg.contains("429") ||
			msg.contains("403") ||
			msg.contains("503") ||
			msg.contains("too many requests") ||
			msg.contains("cloudflare") ||
			msg.contains("just a moment") ||
			msg.contains("rate limit")
	}

	public fun isConfirmedDeadError(err: Throwable): Boolean {
		if (isNeutralError(err)) return false
		if (err is UnknownHostException || err is ConnectException) return true
		val msg = (err.message ?: "").lowercase()
		return msg.contains("404") ||
			msg.contains("410") ||
			msg.contains("500") ||
			msg.contains("502") ||
			msg.contains("dns") ||
			msg.contains("nxdomain") ||
			msg.contains("connection refused")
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
			"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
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
				.connectTimeout(4, TimeUnit.SECONDS)
				.readTimeout(4, TimeUnit.SECONDS)
				.callTimeout(8, TimeUnit.SECONDS)
				.followRedirects(true)
				.addInterceptor { chain ->
					val req = chain.request()
					val host = req.url.host
					val b = req.newBuilder()
					if (req.header("User-Agent").isNullOrBlank()) {
						b.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
					}
					if (req.header("Accept").isNullOrBlank()) {
						b.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
					}
					if (req.header("Accept-Language").isNullOrBlank()) {
						b.header("Accept-Language", "en-US,en;q=0.9")
					}
					if (req.header("Referer").isNullOrBlank() && host.isNotBlank()) {
						b.header("Referer", "https://$host/")
					}
					chain.proceed(b.build())
				}
				.build()
		}
	}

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
			all.filter { !it.isBroken && it.mediaDomain != MediaDomain.COMIC && !isNsfwSafeSkip(it) }.take(24) +
			all.filter { !it.isBroken && it.mediaDomain == MediaDomain.COMIC && !isNsfwSafeSkip(it) }.take(24))
			.distinctBy { it.name }
			.take(maxLive)

		val ctx = HeadlessLoaderContext()
		val sem = Semaphore(6)
		val probedRecords = runBlocking(Dispatchers.IO) {
			toProbe.map { src ->
				async {
					sem.withPermit {
						if (src is MangaParserSource) {
							verifySourceOrNull(src, ctx, timeoutMs = 10_000L, nowMs = now)
						} else {
							null
						}
					}
				}
			}.awaitAll().filterNotNull()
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

	private fun isNsfwSafeSkip(src: io.github.yomitsuapp.parsers.model.ParserMangaSource): Boolean =
		src is io.github.yomitsuapp.parsers.registry.ConfigurableParserMangaSource && src.isNsfw
}
