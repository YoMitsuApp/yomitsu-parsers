package io.github.yomitsuapp.parsers.registry

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaParser
import io.github.yomitsuapp.parsers.MangaParserAuthProvider
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.config.MangaSourceConfig
import io.github.yomitsuapp.parsers.core.DownloadLinkExtractor
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.Favicons
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaListFilterOptions
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaState
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.model.ParserMangaSource
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.model.search.MangaSearchQuery
import io.github.yomitsuapp.parsers.model.search.MangaSearchQueryCapabilities
import io.github.yomitsuapp.parsers.network.OkHttpWebClient
import io.github.yomitsuapp.parsers.network.WebClient
import io.github.yomitsuapp.parsers.util.FaviconParser
import io.github.yomitsuapp.parsers.util.Paginator
import io.github.yomitsuapp.parsers.util.RelatedMangaFinder
import io.github.yomitsuapp.parsers.util.attrAsAbsoluteUrlOrNull
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.convertToMangaListFilter
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.mapChapters
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import io.github.yomitsuapp.parsers.util.toMangaSearchQueryCapabilities
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import java.util.EnumSet

/**
 * Shared site-agnostic base parser for remotely configured or bundled streaming engines.
 */
@Suppress("OVERRIDE_DEPRECATION")
public abstract class ConfigurableStreamingParserBase(
	protected val context: MangaLoaderContext,
	public val siteSource: ConfigurableParserMangaSource,
	public val siteConfig: ConfigurableStreamingSiteConfig = siteSource.config,
) : MangaParser {

	override val source: ParserMangaSource
		get() = siteSource

	override val configKeyDomain: ConfigKey.Domain = ConfigKey.Domain(siteConfig.host)

	override val config: MangaSourceConfig by lazy { context.getConfig(siteSource) }

	override val authorizationProvider: MangaParserAuthProvider?
		get() = null

	override val domain: String
		get() = config[configKeyDomain]

	@JvmField
	protected val webClient: WebClient = OkHttpWebClient(context.httpClient, siteSource)

	@JvmField
	protected val paginator: Paginator = Paginator(siteConfig.pageSize)

	@JvmField
	protected val searchPaginator: Paginator = Paginator(siteConfig.pageSize)

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(
		SortOrder.POPULARITY,
		SortOrder.UPDATED,
		SortOrder.NEWEST,
	)

	override val filterCapabilities: MangaListFilterCapabilities =
		MangaListFilterCapabilities(isSearchSupported = true)

	override val searchQueryCapabilities: MangaSearchQueryCapabilities
		get() = filterCapabilities.toMangaSearchQueryCapabilities()

	override suspend fun getList(query: MangaSearchQuery): List<Manga> = getList(
		offset = query.offset,
		order = query.order ?: SortOrder.UPDATED,
		filter = convertToMangaListFilter(query),
	)

	override suspend fun getList(offset: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val activePaginator = if (filter.query.isNullOrEmpty()) paginator else searchPaginator
		val page = activePaginator.getPage(offset)
		val list = getListPage(page, order, filter)
		activePaginator.onListReceived(offset, page, list.size)
		return list
	}

	public abstract suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga>

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableStates = EnumSet.of(MangaState.ONGOING, MangaState.FINISHED, MangaState.UPCOMING),
	)

	override suspend fun getFavicons(): Favicons = FaviconParser(webClient, domain).parseFavicons()

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		keys.add(configKeyDomain)
	}

	override suspend fun getRelatedManga(seed: Manga): List<Manga> = RelatedMangaFinder(listOf(this)).invoke(seed)

	override fun getRequestHeaders(): Headers {
		val builder = Headers.Builder()
			.set("User-Agent", context.getDefaultUserAgent().ifBlank { DEFAULT_UA })
			.set("Accept-Language", "en-US,en;q=0.9")
			.set("Referer", "${siteConfig.baseUrl}/")
		siteConfig.mergedHeaders.forEach { (k, v) -> builder.set(k, v) }
		return builder.build()
	}

	override fun intercept(chain: Interceptor.Chain): Response {
		val original = chain.request()
		val builder = original.newBuilder()
		val defaults = getRequestHeaders()
		for (i in 0 until defaults.size) {
			val name = defaults.name(i)
			if (original.header(name) == null) {
				builder.header(name, defaults.value(i))
			}
		}
		return chain.proceed(builder.build())
	}

	protected fun buildUrlFromTemplate(
		template: String,
		page: Int,
		query: String? = null,
		id: String? = null,
		rawUrl: String? = null,
	): String {
		val safePage = page.coerceAtLeast(1)
		val safeQuery = URLEncoder.encode(query?.trim().orEmpty(), "UTF-8")
		val offset = (safePage - 1) * siteConfig.pageSize
		val resolvedPath = template
			.replace("{page}", safePage.toString())
			.replace("{offset}", offset.toString())
			.replace("{limit}", siteConfig.pageSize.toString())
			.replace("{query}", safeQuery)
			.replace("{id}", URLEncoder.encode(id.orEmpty(), "UTF-8"))
			.replace("{url}", rawUrl.orEmpty())
		return when {
			resolvedPath.startsWith("http://") || resolvedPath.startsWith("https://") -> resolvedPath
			resolvedPath.startsWith("/") -> "${siteConfig.baseUrl}$resolvedPath"
			else -> "${siteConfig.baseUrl}/$resolvedPath"
		}
	}

	protected fun buildListUrl(page: Int, filter: MangaListFilter): String {
		val query = filter.query?.trim()
		return if (!query.isNullOrEmpty()) {
			buildUrlFromTemplate(siteConfig.searchPathTemplate, page, query = query)
		} else {
			buildUrlFromTemplate(siteConfig.catalogPathTemplate, page)
		}
	}

	protected fun renderBodyTemplate(
		template: String,
		page: Int = 1,
		query: String? = null,
		id: String? = null,
		rawUrl: String? = null,
	): String {
		val safePage = page.coerceAtLeast(1)
		val offset = (safePage - 1) * siteConfig.pageSize
		val escapedQuery = JSONObject.quote(query?.trim().orEmpty()).removeSurrounding("\"")
		val escapedId = JSONObject.quote(id.orEmpty()).removeSurrounding("\"")
		val escapedUrl = JSONObject.quote(rawUrl.orEmpty()).removeSurrounding("\"")
		return template
			.replace("{page}", safePage.toString())
			.replace("{offset}", offset.toString())
			.replace("{limit}", siteConfig.pageSize.toString())
			.replace("{query}", escapedQuery)
			.replace("{id}", escapedId)
			.replace("{url}", escapedUrl)
	}

	protected suspend fun executeRequest(
		url: String,
		method: String = "GET",
		bodyTemplate: String? = null,
		page: Int = 1,
		query: String? = null,
		id: String? = null,
		rawUrl: String? = null,
		extraHeaders: Headers? = null,
	): String {
		val headers = mergeHeaders(extraHeaders)
		val upperMethod = method.trim().uppercase()
		if (upperMethod == "POST") {
			val renderedBody = bodyTemplate?.let { renderBodyTemplate(it, page, query, id, rawUrl) }.orEmpty().trim()
			return if (renderedBody.startsWith("{")) {
				val jsonObj = JSONObject(renderedBody)
				webClient.httpPost(url.toHttpUrl(), jsonObj, headers).use { it.body.string() }
			} else {
				webClient.httpPost(url.toHttpUrl(), renderedBody, headers).use { it.body.string() }
			}
		}
		return webClient.httpGet(url, headers).use { it.body.string() }
	}

	protected fun mergeHeaders(extra: Headers?): Headers {
		val builder = getRequestHeaders().newBuilder()
		if (extra != null) {
			for (i in 0 until extra.size) {
				builder.set(extra.name(i), extra.value(i))
			}
		}
		return builder.build()
	}

	/**
	 * Safe CSS selector runner supporting `||` fallback chains and automatic escaping for
	 * Tailwind bracket/colon classes (e.g. `.w-[200px]`, `.sm:grid-cols-2`, `.bg-[#111]`).
	 */
	protected fun selectSafe(root: Element, rawSelector: String): Elements {
		if (rawSelector.isBlank()) return Elements()
		val groups = rawSelector.split("||").map { it.trim() }.filter { it.isNotEmpty() }
		for (group in groups) {
			val direct = runCatching { root.select(group) }.getOrNull()
			if (direct != null && direct.isNotEmpty()) return direct
			val escaped = escapeTailwindClasses(group)
			if (escaped != group) {
				val retry = runCatching { root.select(escaped) }.getOrNull()
				if (retry != null && retry.isNotEmpty()) return retry
			}
			// Fall back to trying comma-separated branches independently so one bad selector never breaks others.
			if (group.contains(',')) {
				val combined = Elements()
				for (part in splitSelectorCommas(group)) {
					val branch = runCatching { root.select(part) }.getOrNull()
						?: runCatching { root.select(escapeTailwindClasses(part)) }.getOrNull()
					if (branch != null) combined.addAll(branch)
				}
				if (combined.isNotEmpty()) return combined
			}
		}
		return Elements()
	}

	protected fun selectFirstSafe(root: Element, rawSelector: String): Element? =
		selectSafe(root, rawSelector).firstOrNull()

	protected fun decodeEscapedPayload(raw: String): String {
		val trimmed = raw.trim()
		if (trimmed.isEmpty()) return ""
		StreamExtractor.decodeMaybeBase64(trimmed)?.let { return StreamExtractor.unescapeScriptText(it) }
		val unescaped = StreamExtractor.unescapeScriptText(trimmed)
		val atobMatch = ATOB_INLINE_REGEX.find(unescaped)
		if (atobMatch != null) {
			StreamExtractor.decodeMaybeBase64(atobMatch.groupValues[1])?.let { return StreamExtractor.unescapeScriptText(it) }
		}
		return unescaped
	}

	protected fun parseCardsFromHtml(doc: Document): List<Manga> {
		val cards = selectSafe(doc, siteConfig.cardSelector)
		val seen = hashSetOf<String>()
		return cards.mapNotNull { card ->
			val link = selectFirstSafe(card, siteConfig.cardUrlSelector)
				?: card.takeIf { it.tagName() == "a" && it.hasAttr("href") }
				?: return@mapNotNull null
			val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
			if (relUrl == "/" || relUrl.startsWith("#") || relUrl.startsWith("javascript:")) return@mapNotNull null
			if (!seen.add(relUrl)) return@mapNotNull null

			val img = selectFirstSafe(card, siteConfig.cardCoverSelector)
			val titleEl = selectFirstSafe(card, siteConfig.cardTitleSelector)
			val title = (
				titleEl?.text()?.trim()?.nullIfEmpty()
					?: link.attr("title").trim().nullIfEmpty()
					?: img?.attr("alt")?.trim()?.nullIfEmpty()
					?: link.attr("aria-label").removePrefix("Watch ").trim().nullIfEmpty()
					?: link.text().trim().nullIfEmpty()
				) ?: return@mapNotNull null

			val cover = listOfNotNull(
				img?.attrAsAbsoluteUrlOrNull("data-src"),
				img?.attrAsAbsoluteUrlOrNull("data-lazy-src"),
				img?.attrAsAbsoluteUrlOrNull("data-original"),
				img?.src(),
			).firstOrNull { !it.startsWith("data:", ignoreCase = true) }

			Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = relUrl.toAbsoluteUrl(domain),
				rating = RATING_UNKNOWN,
				contentRating = siteConfig.effectiveContentRating,
				coverUrl = cover,
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				source = source,
			)
		}
	}

	/**
	 * Strips sidebar, widget, related, recommendation, comment, footer, and nav containers BEFORE
	 * extracting episodes so episodes never leak across unrelated series.
	 */
	protected fun parseScopedEpisodes(doc: Document): List<MangaChapter> {
		val cleanDoc = doc.clone()
		cleanDoc.select(NOISE_CONTAINERS).remove()

		val seen = hashSetOf<String>()
		val raw = mutableListOf<Pair<String, String>>()
		val containers = selectSafe(cleanDoc, siteConfig.episodeContainerSelector)
		if (containers.isNotEmpty()) {
			for (container in containers) {
				val items = selectSafe(container, siteConfig.episodeItemSelector)
				for (item in items) {
					val link = item.takeIf { it.tagName() == "a" && it.hasAttr("href") }
						?: selectFirstSafe(item, siteConfig.episodeUrlSelector)
						?: continue
					val href = link.attrAsRelativeUrl("href").nullIfEmpty() ?: continue
					if (href.startsWith("#") || href.startsWith("javascript:")) continue
					if (!seen.add(href)) continue
					val label = selectFirstSafe(item, siteConfig.episodeTitleSelector)?.text()?.trim()?.nullIfEmpty()
						?: link.attr("title").trim().nullIfEmpty()
						?: link.text().trim().nullIfEmpty()
						?: continue
					raw += href to label
				}
				if (raw.isNotEmpty()) break
			}
		}
		return raw.mapChapters { index, (href, label) ->
			val number = Regex("""(\d+(?:\.\d+)?)""").find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (index + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = label.take(100),
				number = number,
				volume = 0,
				url = href,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
	}

	protected fun emitPages(
		streams: Map<String, String>,
		downloads: Map<String, String>,
		fallbackUrl: String,
	): List<MangaPage> {
		val out = mutableListOf<MangaPage>()
		if (streams.isEmpty()) {
			out += MangaPage(
				id = generateUid(fallbackUrl),
				url = fallbackUrl,
				preview = StreamExtractor.formatHostLabel(fallbackUrl),
				source = source,
			)
		} else {
			streams.forEach { (url, label) ->
				out += MangaPage(id = generateUid(url), url = url, preview = label, source = source)
			}
		}
		downloads.entries.take(16).forEach { (url, label) ->
			out += MangaPage(id = generateUid("dl:$url"), url = "dl:$url", preview = label, source = source)
		}
		return out
	}

	protected fun extractDirectDomMedia(
		doc: Document,
		pageUrl: String,
		out: MutableMap<String, String>,
	) {
		// Run StreamExtractor FIRST so <select class="mirror"> <option> & named server tabs always
		// take priority over untitled iframe[src] host-fallback labels.
		StreamExtractor.extractStreams(doc, pageUrl, originReferer = "${siteConfig.baseUrl}/").forEach { s ->
			val existing = out[s.url]
			if (existing == null || (StreamExtractor.isGenericOrPlaceholderLabel(existing) && !StreamExtractor.isGenericOrPlaceholderLabel(s.label))) {
				out[s.url] = s.label
			}
		}
		selectSafe(doc, siteConfig.videoSourceSelector).forEach { el ->
			val raw = el.attr("src").ifBlank { el.attr("data-src") }.trim()
			val abs = normalizeStreamUrl(raw, pageUrl) ?: return@forEach
			if (!StreamExtractor.isAdOrTrackerUrl(abs)) {
				val label = el.attr("label").ifBlank { el.attr("data-label") }
					.ifBlank { el.attr("data-res") }
					.ifBlank { el.attr("size").takeIf { it.isNotBlank() }?.let { "${it}p" }.orEmpty() }
					.ifBlank { el.attr("title") }
					.replace(Regex("\\s+"), " ")
					.trim()
					.ifBlank { StreamExtractor.formatHostLabel(abs) }
				out.putIfAbsent(abs, label)
			}
		}
		selectSafe(doc, siteConfig.iframeSelector).forEach { el ->
			val raw = el.attr("src").ifBlank { el.attr("data-src") }.trim()
			val decoded = decodeEscapedPayload(raw)
			if (decoded.contains("<iframe", ignoreCase = true)) {
				val frag = Jsoup.parse(decoded)
				StreamExtractor.extractStreams(frag, pageUrl, originReferer = "${siteConfig.baseUrl}/")
					.forEach { s -> out.putIfAbsent(s.url, s.label) }
				return@forEach
			}
			val abs = normalizeStreamUrl(decoded, pageUrl) ?: return@forEach
			if (!StreamExtractor.isAdOrTrackerUrl(abs)) {
				val explicit = el.attr("data-server-name")
					.ifBlank { el.attr("data-player-name") }
					.replace(Regex("\\s+"), " ")
					.trim()
				val label = explicit.ifBlank { el.attr("title").trim() }.ifBlank { StreamExtractor.formatHostLabel(abs) }
				if (explicit.isNotEmpty() && !StreamExtractor.isGenericOrPlaceholderLabel(explicit)) {
					val existing = out[abs]
					if (existing == null || StreamExtractor.isGenericOrPlaceholderLabel(existing)) {
						out[abs] = explicit
					}
				} else {
					out.putIfAbsent(abs, label)
				}
			}
		}
	}

	protected fun normalizeStreamUrl(raw: String, pageUrl: String): String? {
		val t = StreamExtractor.unescapeScriptText(raw).trim()
		if (t.isEmpty() || t.startsWith("#") || t.startsWith("javascript:") || t.startsWith("data:")) return null
		return when {
			t.startsWith("https://") || t.startsWith("http://") -> t
			t.startsWith("//") -> "https:$t"
			t.startsWith("/") -> "${siteConfig.baseUrl}$t"
			else -> runCatching { URI(pageUrl).resolve(t).toString() }.getOrNull()
		}
	}

	override suspend fun getPageUrl(page: MangaPage): String = page.url

	protected companion object {
		public const val DEFAULT_UA: String =
			"Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

		public const val NOISE_CONTAINERS: String =
			"aside, #sidebar, .sidebar, .widget, .widgets, .related, .related-series, .related-posts, " +
				".recommended, .recommendations, .bixbox.related, .comments, #comments, footer, header nav"

		private val ATOB_INLINE_REGEX = Regex("""atob\s*\(\s*["']([A-Za-z0-9+/=_-]{16,})["']\s*\)""")
		private val TAILWIND_CLASS_REGEX = Regex("""\.([a-zA-Z0-9_-]*[:\[\]/#%()]+(?:[a-zA-Z0-9_:\[\]/#%()-]*))""")

		internal fun escapeTailwindClasses(selector: String): String =
			TAILWIND_CLASS_REGEX.replace(selector) { m ->
				val escaped = m.groupValues[1]
					.replace("\\", "\\\\")
					.replace("[", "\\[")
					.replace("]", "\\]")
					.replace(":", "\\:")
					.replace("/", "\\/")
					.replace("%", "\\%")
					.replace("(", "\\(")
					.replace(")", "\\)")
				".$escaped"
			}

		private fun splitSelectorCommas(selector: String): List<String> {
			val out = mutableListOf<String>()
			val buf = StringBuilder()
			var depth = 0
			for (ch in selector) {
				when (ch) {
					'[', '(' -> {
						depth++
						buf.append(ch)
					}
					']', ')' -> {
						depth = (depth - 1).coerceAtLeast(0)
						buf.append(ch)
					}
					',' -> if (depth == 0) {
						buf.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
						buf.clear()
					} else {
						buf.append(ch)
					}
					else -> buf.append(ch)
				}
			}
			buf.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
			return out
		}
	}
}

/**
 * Reusable parser engine for WordPress video themes (DooPlay, ToroPlay, TubeAce, custom WP grids)
 * supporting series-scoped episodes, multi-server tabs, and `admin-ajax.php` (`doo_player_ajax` /
 * ToroPlay / custom `action`) POST player resolution with base64 and escaped-iframe decoding.
 */
public class WordPressAjaxStreamingParser(
	context: MangaLoaderContext,
	source: ConfigurableParserMangaSource,
	config: ConfigurableStreamingSiteConfig = source.config,
) : ConfigurableStreamingParserBase(context, source, config) {

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildListUrl(page, filter)
		val doc = webClient.httpGet(url, getRequestHeaders()).parseHtml()
		return parseCardsFromHtml(doc)
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet(manga.url.toAbsoluteUrl(domain), getRequestHeaders()).parseHtml()
		val desc = selectFirstSafe(doc, siteConfig.descriptionSelector)?.text()?.trim()?.nullIfEmpty()
			?: manga.description
		val tags = selectSafe(doc, siteConfig.tagsSelector)
			.mapNotNullTo(linkedSetOf()) { el ->
				val label = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
				MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
			}
		val episodes = parseScopedEpisodes(doc).ifEmpty {
			listOf(
				MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			)
		}
		return manga.copy(
			title = doc.selectFirst("h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title,
			description = desc,
			tags = tags.ifEmpty { manga.tags },
			contentRating = siteConfig.effectiveContentRating,
			chapters = episodes,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl, getRequestHeaders()).parseHtml()
		val streams = linkedMapOf<String, String>()

		val ajaxUrl = (siteConfig.ajaxEndpoint?.trim()?.takeIf { it.isNotEmpty() } ?: "/wp-admin/admin-ajax.php")
			.let { if (it.startsWith("http")) it else "${siteConfig.baseUrl}${if (it.startsWith("/")) it else "/$it"}" }
		val defaultAction = siteConfig.ajaxAction?.trim()?.takeIf { it.isNotEmpty() } ?: "doo_player_ajax"

		val ajaxHeaders = getRequestHeaders().newBuilder()
			.set("X-Requested-With", "XMLHttpRequest")
			.set("Referer", absUrl)
			.set("Origin", siteConfig.baseUrl)
			.build()

		val serverTabs = selectSafe(doc, siteConfig.serverTabSelector)
		for ((idx, tab) in serverTabs.withIndex()) {
			val label = tab.attr("data-server-name")
				.ifBlank { tab.attr("data-player-name") }
				.ifBlank { tab.selectFirst(".title, .server")?.text().orEmpty() }
				.ifBlank { tab.text().replace(Regex("\\s+"), " ").trim() }
				.ifBlank { "Server ${idx + 1}" }
				.take(96)

			// 1. Direct or base64-encoded attributes on the server tab
			val directAttr = listOf("data-video", "data-embed", "data-src", "data-play", "data-url")
				.firstNotNullOfOrNull { attr -> tab.attr(attr).trim().takeIf { it.isNotEmpty() } }
			if (directAttr != null) {
				extractAjaxPlayerStreams(directAttr, absUrl, label, streams)
				continue
			}

			// 2. WordPress admin-ajax.php player POST resolution (DooPlay / ToroPlay / custom action)
			val postId = tab.attr(siteConfig.postIdAttribute)
				.ifBlank { tab.attr("data-id") }
				.ifBlank { tab.attr("data-postid") }
				.trim()
			if (postId.isNotEmpty()) {
				val tabAction = tab.attr("data-action").trim().ifBlank { defaultAction }
				val form = linkedMapOf(
					"action" to tabAction,
					"post" to postId,
				)
				tab.attr("data-nume").trim().takeIf { it.isNotEmpty() }?.let { form["nume"] = it }
				tab.attr("data-type").trim().takeIf { it.isNotEmpty() }?.let { form["type"] = it }
				tab.attr("data-nonce").trim().takeIf { it.isNotEmpty() }?.let { form["nonce"] = it }
				runCatching {
					val rawBody = webClient.httpPost(ajaxUrl.toHttpUrl(), form, ajaxHeaders).use { it.body.string() }
					extractAjaxPlayerStreams(rawBody, absUrl, label, streams)
				}
			}
		}

		// 3. Direct iframes / video sources / StreamExtractor scan on episode page
		extractDirectDomMedia(doc, absUrl, streams)

		val downloads = linkedMapOf<String, String>()
		DownloadLinkExtractor.extractDownloads(doc, absUrl, maxLinks = 16).forEach { dl ->
			downloads.putIfAbsent(dl.url, dl.label)
		}
		return emitPages(streams, downloads, absUrl)
	}

	private fun extractAjaxPlayerStreams(
		rawBody: String,
		pageUrl: String,
		serverLabel: String,
		out: MutableMap<String, String>,
	) {
		val decodedTop = decodeEscapedPayload(rawBody)
		if (decodedTop.isEmpty()) return
		if (decodedTop.startsWith("{")) {
			val obj = runCatching { JSONObject(decodedTop) }.getOrNull() ?: return
			val candidate = listOf("embed_url", "url", "iframe", "src", "html", "data.embed_url", "data.url", "data.iframe")
				.firstNotNullOfOrNull { path ->
					ConfigurableJsonApiStreamingParser.resolveJsonStringStatic(obj, path)
				}
				?.let { decodeEscapedPayload(it) }
				.orEmpty()
			if (candidate.isEmpty()) return
			recordFragmentOrUrl(candidate, pageUrl, serverLabel, out)
		} else {
			recordFragmentOrUrl(decodedTop, pageUrl, serverLabel, out)
		}
	}

	private fun recordFragmentOrUrl(
		payload: String,
		pageUrl: String,
		serverLabel: String,
		out: MutableMap<String, String>,
	) {
		if (payload.contains("<iframe", ignoreCase = true) || payload.contains("<video", ignoreCase = true) || payload.contains("<source", ignoreCase = true) || payload.contains("<script", ignoreCase = true)) {
			val frag = Jsoup.parse(payload)
			val extracted = StreamExtractor.extractStreams(frag, pageUrl, originReferer = "${siteConfig.baseUrl}/")
			extracted.forEach { s -> out.putIfAbsent(s.url, serverLabel) }
			StreamExtractor.unwrapEmbedHtml(payload, pageUrl, parentLabel = serverLabel, parentReferer = "${siteConfig.baseUrl}/")
				.forEach { s -> out.putIfAbsent(s.url, s.label) }
		} else {
			normalizeStreamUrl(payload, pageUrl)?.let { u ->
				if (!StreamExtractor.isAdOrTrackerUrl(u)) out.putIfAbsent(u, serverLabel)
			}
		}
	}
}

/**
 * Pure CSS-selector driven streaming parser engine for generic HTML portals, supporting Tailwind
 * bracket-class escaping, `||` multi-selector fallback chains, and base64/escaped embeds.
 */
public class ConfigurableHtmlStreamingParser(
	context: MangaLoaderContext,
	source: ConfigurableParserMangaSource,
	config: ConfigurableStreamingSiteConfig = source.config,
) : ConfigurableStreamingParserBase(context, source, config) {

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildListUrl(page, filter)
		val doc = webClient.httpGet(url, getRequestHeaders()).parseHtml()
		return parseCardsFromHtml(doc)
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet(manga.url.toAbsoluteUrl(domain), getRequestHeaders()).parseHtml()
		val desc = selectFirstSafe(doc, siteConfig.descriptionSelector)?.text()?.trim()?.nullIfEmpty()
			?: manga.description
		val tags = selectSafe(doc, siteConfig.tagsSelector)
			.mapNotNullTo(linkedSetOf()) { el ->
				val label = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
				MangaTag(title = label, key = label.lowercase().replace(' ', '-'), source = source)
			}
		val episodes = parseScopedEpisodes(doc).ifEmpty {
			listOf(
				MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			)
		}
		return manga.copy(
			title = doc.selectFirst("h1")?.text()?.trim()?.nullIfEmpty() ?: manga.title,
			description = desc,
			tags = tags.ifEmpty { manga.tags },
			contentRating = siteConfig.effectiveContentRating,
			chapters = episodes,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl, getRequestHeaders()).parseHtml()
		val streams = linkedMapOf<String, String>()

		selectSafe(doc, siteConfig.serverTabSelector).forEachIndexed { idx, el ->
			val label = el.attr("data-server-name")
				.ifBlank { el.attr("data-player-name") }
				.ifBlank { el.text().replace(Regex("\\s+"), " ").trim() }
				.ifBlank { "Server ${idx + 1}" }
				.take(96)
			listOf("data-video", "data-embed", "data-src", "data-play", "data-url", "href").forEach { attr ->
				val raw = el.attr(attr).trim()
				if (raw.isEmpty() || raw.startsWith("#") || raw.startsWith("javascript:")) return@forEach
				val decoded = decodeEscapedPayload(raw)
				if (decoded.contains("<iframe", ignoreCase = true) || decoded.contains("<video", ignoreCase = true)) {
					val frag = Jsoup.parse(decoded)
					StreamExtractor.extractStreams(frag, absUrl, originReferer = "${siteConfig.baseUrl}/")
						.forEach { s -> streams.putIfAbsent(s.url, label) }
				} else {
					normalizeStreamUrl(decoded, absUrl)?.let { u ->
						if (!StreamExtractor.isAdOrTrackerUrl(u)) streams.putIfAbsent(u, label)
					}
				}
			}
		}

		extractDirectDomMedia(doc, absUrl, streams)

		val downloads = linkedMapOf<String, String>()
		DownloadLinkExtractor.extractDownloads(doc, absUrl, maxLinks = 16).forEach { dl ->
			downloads.putIfAbsent(dl.url, dl.label)
		}
		return emitPages(streams, downloads, absUrl)
	}
}

/**
 * Configurable JSON API / SPA / Next.js streaming parser engine supporting nested dot-path and
 * bracket array-index traversal (`data.items`, `sources.0.url`, `servers[0].streams`), fallback
 * paths separated by `|`, `defaultHeaders`, and optional POST JSON `requestBodyTemplate`.
 */
public class ConfigurableJsonApiStreamingParser(
	context: MangaLoaderContext,
	source: ConfigurableParserMangaSource,
	config: ConfigurableStreamingSiteConfig = source.config,
) : ConfigurableStreamingParserBase(context, source, config) {

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val query = filter.query?.trim().orEmpty()
		val isSearch = query.isNotEmpty()
		val url = buildListUrl(page, filter)
		val method = if (isSearch) siteConfig.searchRequestMethod ?: siteConfig.requestMethod else siteConfig.requestMethod
		val bodyTemplate = if (isSearch) siteConfig.searchRequestBodyTemplate ?: siteConfig.requestBodyTemplate else siteConfig.requestBodyTemplate
		val raw = executeRequest(url = url, method = method, bodyTemplate = bodyTemplate, page = page, query = query)
		val arr = resolveJsonArray(raw, siteConfig.jsonItemsPath) ?: return emptyList()
		val seen = hashSetOf<String>()
		val out = ArrayList<Manga>(arr.length())
		for (i in 0 until arr.length()) {
			val item = arr.optJSONObject(i) ?: continue
			val title = resolveJsonString(item, siteConfig.jsonTitleField)?.nullIfEmpty() ?: continue
			val rawUrl = resolveJsonString(item, siteConfig.jsonUrlField)?.nullIfEmpty() ?: continue
			if (!seen.add(rawUrl)) continue
			val cover = resolveJsonString(item, siteConfig.jsonCoverField)?.let { normalizeStreamUrl(it, siteConfig.baseUrl) }
			val desc = resolveJsonString(item, siteConfig.jsonDescriptionField)?.nullIfEmpty()
			val absUrl = normalizeStreamUrl(rawUrl, siteConfig.baseUrl) ?: rawUrl
			val tags = resolveJsonTags(item, siteConfig.jsonTagsField)
			out += Manga(
				id = generateUid(rawUrl),
				title = title,
				altTitles = emptySet(),
				url = rawUrl,
				publicUrl = absUrl,
				rating = RATING_UNKNOWN,
				contentRating = siteConfig.effectiveContentRating,
				coverUrl = cover,
				tags = tags,
				state = null,
				authors = emptySet(),
				description = desc,
				source = source,
			)
		}
		return out
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val detailTemplate = siteConfig.detailsPathTemplate
		val absUrl = if (!detailTemplate.isNullOrBlank()) {
			buildUrlFromTemplate(detailTemplate, page = 1, id = manga.url, rawUrl = manga.url)
		} else {
			normalizeStreamUrl(manga.url, siteConfig.baseUrl) ?: manga.url.toAbsoluteUrl(domain)
		}
		val raw = executeRequest(
			url = absUrl,
			method = siteConfig.detailsRequestMethod ?: "GET",
			bodyTemplate = siteConfig.detailsRequestBodyTemplate,
			id = manga.url,
			rawUrl = manga.url,
		)
		val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return manga
		val desc = resolveJsonString(obj, siteConfig.jsonDescriptionField)?.nullIfEmpty() ?: manga.description
		val tags = resolveJsonTags(obj, siteConfig.jsonTagsField).ifEmpty { manga.tags }
		val epArr = resolveJsonArray(raw, siteConfig.jsonEpisodesPath)
		val episodes = if (epArr != null && epArr.length() > 0) {
			(0 until epArr.length()).mapNotNull { i ->
				val ep = epArr.optJSONObject(i) ?: return@mapNotNull null
				val epTitle = resolveJsonString(ep, siteConfig.jsonEpisodeTitleField)?.nullIfEmpty() ?: "Episode ${i + 1}"
				val epUrl = resolveJsonString(ep, siteConfig.jsonEpisodeUrlField)?.nullIfEmpty() ?: return@mapNotNull null
				val num = Regex("""(\d+(?:\.\d+)?)""").find(epTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
					?: (i + 1).toFloat()
				MangaChapter(
					id = generateUid(epUrl),
					title = epTitle.take(100),
					number = num,
					volume = 0,
					url = epUrl,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		} else {
			listOf(
				MangaChapter(
					id = generateUid(manga.url),
					title = "Watch",
					number = 1f,
					volume = 0,
					url = manga.url,
					scanlator = source.title,
					uploadDate = 0L,
					branch = null,
					source = source,
				),
			)
		}
		return manga.copy(
			description = desc,
			tags = tags,
			contentRating = siteConfig.effectiveContentRating,
			chapters = episodes,
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val pagesTemplate = siteConfig.pagesPathTemplate
		val absUrl = if (!pagesTemplate.isNullOrBlank()) {
			buildUrlFromTemplate(pagesTemplate, page = 1, id = chapter.url, rawUrl = chapter.url)
		} else {
			normalizeStreamUrl(chapter.url, siteConfig.baseUrl) ?: chapter.url.toAbsoluteUrl(domain)
		}
		val raw = executeRequest(
			url = absUrl,
			method = siteConfig.pagesRequestMethod ?: "GET",
			bodyTemplate = siteConfig.pagesRequestBodyTemplate,
			id = chapter.url,
			rawUrl = chapter.url,
		)
		val streams = linkedMapOf<String, String>()
		val arr = resolveJsonArray(raw, siteConfig.jsonStreamsPath)
		if (arr != null) {
			val rawItems = mutableListOf<Triple<String, String?, String?>>()
			val labelCounts = hashMapOf<String, Int>()
			for (i in 0 until arr.length()) {
				val s = arr.optJSONObject(i) ?: continue
				val u = resolveJsonString(s, siteConfig.jsonStreamUrlField)
					?.let { normalizeStreamUrl(it, absUrl) } ?: continue
				if (StreamExtractor.isAdOrTrackerUrl(u)) continue
				val baseLabel = resolveJsonString(s, siteConfig.jsonStreamLabelField)?.replace(Regex("\\s+"), " ")?.trim()?.nullIfEmpty()
				val quality = resolveJsonString(s, siteConfig.jsonStreamQualityField)?.trim()?.nullIfEmpty()
				if (baseLabel != null) {
					labelCounts[baseLabel.lowercase()] = (labelCounts[baseLabel.lowercase()] ?: 0) + 1
				}
				rawItems += Triple(u, baseLabel, quality)
			}
			for ((u, baseLabel, quality) in rawItems) {
				val resolvedBase = baseLabel ?: StreamExtractor.formatHostLabel(u)
				val label = when {
					quality != null && !resolvedBase.contains(quality, ignoreCase = true) -> "$resolvedBase ($quality)"
					else -> resolvedBase
				}
				streams.putIfAbsent(u, label)
			}
		}
		if (streams.isEmpty()) {
			val doc = Jsoup.parse(raw)
			extractDirectDomMedia(doc, absUrl, streams)
		}
		return emitPages(streams, emptyMap(), absUrl)
	}

	private fun resolveJsonTags(obj: JSONObject, path: String): Set<MangaTag> {
		val node = resolvePathWithFallback(obj, path) ?: return emptySet()
		val arr = node as? JSONArray ?: return emptySet()
		val tags = linkedSetOf<MangaTag>()
		for (i in 0 until arr.length()) {
			val rawLabel = when (val item = arr.opt(i)) {
				is String -> item.trim()
				is JSONObject -> item.optString("name").ifBlank { item.optString("title") }.ifBlank { item.optString("text") }.trim()
				else -> ""
			}
			if (rawLabel.isNotEmpty()) {
				tags += MangaTag(title = rawLabel, key = rawLabel.lowercase().replace(' ', '-'), source = source)
			}
		}
		return tags
	}

	private fun resolveJsonArray(rawJson: String, path: String): JSONArray? {
		val trimmed = rawJson.trim()
		if (trimmed.startsWith("[")) {
			return runCatching { JSONArray(trimmed) }.getOrNull()
		}
		val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
		val node = resolvePathWithFallback(root, path)
		return node as? JSONArray
	}

	private fun resolveJsonString(obj: JSONObject, path: String): String? =
		resolveJsonStringStatic(obj, path)

	public companion object {
		private val SEGMENT_SPLIT_REGEX = Regex("""\.|\[|\]""")

		/**
		 * Traverses nested JSON dot-paths and bracket array indices (e.g. `data.items`,
		 * `sources.0.url`, `videos_manifest.servers[0].streams`), supporting `|` fallback paths.
		 */
		public fun resolvePathWithFallback(root: JSONObject, pathExpr: String): Any? {
			if (pathExpr.isBlank()) return root
			for (candidate in pathExpr.split('|')) {
				val trimmed = candidate.trim()
				if (trimmed.isEmpty()) continue
				val found = resolveSinglePath(root, trimmed)
				if (found != null && found !== JSONObject.NULL) return found
			}
			return null
		}

		public fun resolveJsonStringStatic(root: JSONObject, pathExpr: String): String? {
			val node = resolvePathWithFallback(root, pathExpr) ?: return null
			if (node === JSONObject.NULL) return null
			return node.toString().trim().takeIf { it.isNotEmpty() }
		}

		private fun resolveSinglePath(root: JSONObject, path: String): Any? {
			var current: Any? = root
			val segments = path.split(SEGMENT_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
			for (segment in segments) {
				current = when (current) {
					is JSONObject -> current.opt(segment)
					is JSONArray -> segment.toIntOrNull()?.let { idx ->
						if (idx in 0 until current.length()) current.opt(idx) else null
					}
					else -> return null
				}
				if (current == null || current === JSONObject.NULL) return null
			}
			return current
		}
	}
}

/**
 * Zero-server JavaScript streaming extension engine backed by [MangaLoaderContext.evaluateJs] and
 * [OkHttpWebClient]. Exposes a lightweight `Client` HTTP/JSON helper shim so self-contained
 * `mangayomi-extensions`-style scripts execute directly on-device via a multi-round JSON RPC loop.
 */
public class MangayomiJsStreamingParser(
	context: MangaLoaderContext,
	source: ConfigurableParserMangaSource,
	config: ConfigurableStreamingSiteConfig = source.config,
) : ConfigurableStreamingParserBase(context, source, config) {

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val args = JSONObject()
			.put("page", page.coerceAtLeast(1))
			.put("query", filter.query?.trim().orEmpty())
			.put("order", order.name)
			.put("baseUrl", siteConfig.baseUrl)
		val raw = runJsAction("getList", args) ?: return emptyList()
		val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
		val out = ArrayList<Manga>(arr.length())
		for (i in 0 until arr.length()) {
			val item = arr.optJSONObject(i) ?: continue
			val title = item.optString("title").ifBlank { item.optString("name") }.trim()
			val relUrl = item.optString("url").ifBlank { item.optString("link") }.trim()
			if (title.isEmpty() || relUrl.isEmpty()) continue
			val cover = item.optString("cover").ifBlank { item.optString("imageUrl") }.trim().takeIf { it.isNotEmpty() }
				?.let { normalizeStreamUrl(it, siteConfig.baseUrl) }
			val absUrl = normalizeStreamUrl(relUrl, siteConfig.baseUrl) ?: relUrl
			out += Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = absUrl,
				rating = RATING_UNKNOWN,
				contentRating = siteConfig.effectiveContentRating,
				coverUrl = cover,
				tags = emptySet(),
				state = null,
				authors = emptySet(),
				description = item.optString("description").trim().takeIf { it.isNotEmpty() },
				source = source,
			)
		}
		return out
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val args = JSONObject()
			.put("url", manga.url)
			.put("title", manga.title)
			.put("baseUrl", siteConfig.baseUrl)
		val raw = runJsAction("getDetails", args) ?: return manga
		val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return manga
		val epArr = obj.optJSONArray("chapters") ?: obj.optJSONArray("episodes") ?: JSONArray()
		val episodes = (0 until epArr.length()).mapNotNull { i ->
			val ep = epArr.optJSONObject(i) ?: return@mapNotNull null
			val epTitle = ep.optString("title").ifBlank { ep.optString("name") }.trim().ifBlank { "Episode ${i + 1}" }
			val epUrl = ep.optString("url").ifBlank { ep.optString("link") }.trim()
			if (epUrl.isEmpty()) return@mapNotNull null
			val num = Regex("""(\d+(?:\.\d+)?)""").find(epTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (i + 1).toFloat()
			MangaChapter(
				id = generateUid(epUrl),
				title = epTitle.take(100),
				number = num,
				volume = 0,
				url = epUrl,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
		val tags = linkedSetOf<MangaTag>()
		obj.optJSONArray("tags")?.let { ta ->
			for (i in 0 until ta.length()) {
				val label = ta.optString(i).trim()
				if (label.isNotEmpty()) tags += MangaTag(label, label.lowercase().replace(' ', '-'), source)
			}
		}
		return manga.copy(
			title = obj.optString("title").trim().ifBlank { manga.title },
			description = obj.optString("description").trim().ifBlank { manga.description.orEmpty() }.takeIf { it.isNotEmpty() },
			coverUrl = obj.optString("cover").trim().takeIf { it.isNotEmpty() }?.let { normalizeStreamUrl(it, siteConfig.baseUrl) } ?: manga.coverUrl,
			tags = tags.ifEmpty { manga.tags },
			chapters = episodes.ifEmpty { manga.chapters },
		)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val args = JSONObject()
			.put("url", chapter.url)
			.put("title", chapter.title.orEmpty())
			.put("baseUrl", siteConfig.baseUrl)
		val raw = runJsAction("getPages", args) ?: return emitPages(emptyMap(), emptyMap(), chapter.url.toAbsoluteUrl(domain))
		val streams = linkedMapOf<String, String>()
		val arr = runCatching { JSONArray(raw) }.getOrNull()
		if (arr != null) {
			for (i in 0 until arr.length()) {
				val item = arr.optJSONObject(i) ?: continue
				val u = item.optString("url").trim().let { normalizeStreamUrl(it, siteConfig.baseUrl) } ?: continue
				if (StreamExtractor.isAdOrTrackerUrl(u)) continue
				val label = item.optString("label").ifBlank { item.optString("quality") }.trim()
					.ifBlank { StreamExtractor.formatHostLabel(u) }
				streams.putIfAbsent(u, label)
			}
		}
		return emitPages(streams, emptyMap(), chapter.url.toAbsoluteUrl(domain))
	}

	/**
	 * Executes the configured JS provider via `context.evaluateJs(...)` with up to 6 client HTTP
	 * round-trips. JS code invokes `Client.fetch(method, url, headers, body)` which resolves from
	 * the supplied `__yomitsu_responses__` map or yields a `{ "__yomitsu_fetch__": { ... } }` envelope.
	 */
	private suspend fun runJsAction(action: String, args: JSONObject): String? {
		val jsBody = siteConfig.jsSource?.takeIf { it.isNotBlank() } ?: return null
		val responses = JSONObject()
		repeat(MAX_RPC_ROUNDS) {
			val wrapper = buildString {
				append("(function() {\n")
				append("  var __resp = ").append(responses.toString()).append(";\n")
				append("  var __pending = null;\n")
				append("  var Client = {\n")
				append("    get: function(url, headers) { return this.fetch('GET', url, headers || {}, ''); },\n")
				append("    post: function(url, headers, body) { return this.fetch('POST', url, headers || {}, body || ''); },\n")
				append("    fetch: function(method, url, headers, body) {\n")
				append("      var key = method.toUpperCase() + ' ' + url;\n")
				append("      if (Object.prototype.hasOwnProperty.call(__resp, key)) { return { body: __resp[key], statusCode: 200 }; }\n")
				append("      __pending = { method: method.toUpperCase(), url: url, headers: headers || {}, body: body || '' };\n")
				append("      throw '__YOMITSU_YIELD__';\n")
				append("    }\n")
				append("  };\n")
				append("  try {\n")
				append(jsBody).append("\n")
				append("    var __fn = (typeof ").append(action).append(" === 'function') ? ").append(action).append(" : null;\n")
				append("    if (!__fn) return JSON.stringify(null);\n")
				append("    var __out = __fn(").append(args.toString()).append(", Client);\n")
				append("    return JSON.stringify(__out === undefined ? null : __out);\n")
				append("  } catch (e) {\n")
				append("    if (e === '__YOMITSU_YIELD__' && __pending) {\n")
				append("      return JSON.stringify({ __yomitsu_fetch__: __pending });\n")
				append("    }\n")
				append("    return JSON.stringify({ __yomitsu_error__: String(e) });\n")
				append("  }\n")
				append("})();")
			}
			val evalOut = context.evaluateJs(siteConfig.baseUrl, wrapper, JS_TIMEOUT_MS) ?: return null
			val trimmed = evalOut.trim().let {
				if (it.startsWith("\"") && it.endsWith("\"")) {
					runCatching { JSONArray("[$it]").optString(0) }.getOrDefault(it)
				} else {
					it
				}
			}
			val obj = runCatching { JSONObject(trimmed) }.getOrNull()
			val fetchReq = obj?.optJSONObject("__yomitsu_fetch__")
			if (fetchReq != null) {
				val reqMethod = fetchReq.optString("method", "GET").uppercase()
				val reqUrl = fetchReq.optString("url").trim()
				val absUrl = normalizeStreamUrl(reqUrl, siteConfig.baseUrl) ?: return null
				val reqBody = fetchReq.optString("body")
				val hBuilder = getRequestHeaders().newBuilder()
				fetchReq.optJSONObject("headers")?.let { h ->
					val keys = h.keys()
					while (keys.hasNext()) {
						val k = keys.next()
						h.optString(k).takeIf { it.isNotBlank() }?.let { hBuilder.set(k, it) }
					}
				}
				val key = "$reqMethod $reqUrl"
				val fetched = runCatching {
					executeRequest(
						url = absUrl,
						method = reqMethod,
						bodyTemplate = reqBody.takeIf { it.isNotEmpty() },
						extraHeaders = hBuilder.build(),
					)
				}.getOrDefault("")
				responses.put(key, fetched)
				return@repeat
			}
			if (obj != null && obj.has("__yomitsu_error__")) {
				return null
			}
			return trimmed
		}
		return null
	}

	private companion object {
		const val MAX_RPC_ROUNDS = 6
		const val JS_TIMEOUT_MS = 15_000L
	}
}
