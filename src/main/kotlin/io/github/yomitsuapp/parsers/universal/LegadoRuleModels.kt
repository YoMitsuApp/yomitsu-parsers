package io.github.yomitsuapp.parsers.universal

import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.registry.ConfigurableStreamingSiteConfig
import io.github.yomitsuapp.parsers.registry.StreamingEngineType
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Compact declarative rule schema inspired by `Legado` / `book-source-creator-skill` and
 * `Kototoro`'s `LegadoSourceDescriptor`, unified across Comics, Novels, Anime, Donghua, and Drama.
 */
public data class LegadoSearchRule(
	public val itemList: String,
	public val name: String = "h2, h3, .title, .tt, a",
	public val itemUrl: String = "a[href]",
	public val coverUrl: String = "img",
) {
	public fun toJson(): JSONObject = JSONObject()
		.put("bookList", itemList)
		.put("name", name)
		.put("bookUrl", itemUrl)
		.put("coverUrl", coverUrl)

	public companion object {
		public fun fromJson(obj: JSONObject): LegadoSearchRule = LegadoSearchRule(
			itemList = obj.optString("bookList").ifBlank { obj.optString("itemList") }.ifBlank { "article, .item" },
			name = obj.optString("name").ifBlank { "h2, h3, .title, .tt, a" },
			itemUrl = obj.optString("bookUrl").ifBlank { obj.optString("itemUrl") }.ifBlank { "a[href]" },
			coverUrl = obj.optString("coverUrl").ifBlank { "img" },
		)
	}
}

public data class LegadoInfoRule(
	public val name: String = "h1",
	public val author: String = ".author, [itemprop=author]",
	public val coverUrl: String = "meta[property=og:image], .summary_image img, .thumb img, img",
	public val intro: String = ".description, .synopsis, .summary__content, [itemprop=description]",
	public val tags: String = ".genres a, .tags a, .genxed a, .sgeneros a",
) {
	public fun toJson(): JSONObject = JSONObject()
		.put("name", name)
		.put("author", author)
		.put("coverUrl", coverUrl)
		.put("intro", intro)
		.put("tags", tags)

	public companion object {
		public fun fromJson(obj: JSONObject): LegadoInfoRule = LegadoInfoRule(
			name = obj.optString("name").ifBlank { "h1" },
			author = obj.optString("author").ifBlank { ".author, [itemprop=author]" },
			coverUrl = obj.optString("coverUrl").ifBlank { "meta[property=og:image], .summary_image img, .thumb img, img" },
			intro = obj.optString("intro").ifBlank { ".description, .synopsis, .summary__content, [itemprop=description]" },
			tags = obj.optString("tags").ifBlank { ".genres a, .tags a, .genxed a, .sgeneros a" },
		)
	}
}

public data class LegadoTocRule(
	public val container: String = ".eplister, ul.episodios, .listing-chapters_wrap, .chapter-list, #list-chapter, ul.chapters",
	public val chapterList: String = "li, .wp-manga-chapter, .episode-item, a[href]",
	public val chapterName: String = ".epl-title, .episodiotitle, .epl-num, a, span",
	public val chapterUrl: String = "a[href]",
) {
	public fun toJson(): JSONObject = JSONObject()
		.put("container", container)
		.put("chapterList", chapterList)
		.put("chapterName", chapterName)
		.put("chapterUrl", chapterUrl)

	public companion object {
		public fun fromJson(obj: JSONObject): LegadoTocRule = LegadoTocRule(
			container = obj.optString("container").ifBlank { ".eplister, ul.episodios, .listing-chapters_wrap, .chapter-list, #list-chapter, ul.chapters" },
			chapterList = obj.optString("chapterList").ifBlank { "li, .wp-manga-chapter, .episode-item, a[href]" },
			chapterName = obj.optString("chapterName").ifBlank { ".epl-title, .episodiotitle, .epl-num, a, span" },
			chapterUrl = obj.optString("chapterUrl").ifBlank { "a[href]" },
		)
	}
}

public data class LegadoContentRule(
	public val content: String = ".reading-content, #chapter-content, #chr-content, .chapter-content, article, main",
	public val imageSelector: String = ".reading-content img, .page-break img, #readerarea img, .chapter-content img, img",
	public val serverTabSelector: String = "select.mirror option[value], .dooplay_player_option, .server-item, .server-list button, .server-list a, .linkserver",
	public val iframeSelector: String = "iframe[src], iframe[data-src]",
	public val videoSourceSelector: String = "video source[src], source[src], video[src]",
) {
	public fun toJson(): JSONObject = JSONObject()
		.put("content", content)
		.put("imageSelector", imageSelector)
		.put("serverTabSelector", serverTabSelector)
		.put("iframeSelector", iframeSelector)
		.put("videoSourceSelector", videoSourceSelector)

	public companion object {
		public fun fromJson(obj: JSONObject): LegadoContentRule = LegadoContentRule(
			content = obj.optString("content").ifBlank { ".reading-content, #chapter-content, #chr-content, .chapter-content, article, main" },
			imageSelector = obj.optString("imageSelector").ifBlank { ".reading-content img, .page-break img, #readerarea img, .chapter-content img, img" },
			serverTabSelector = obj.optString("serverTabSelector").ifBlank { "select.mirror option[value], .dooplay_player_option, .server-item, .server-list button, .server-list a, .linkserver" },
			iframeSelector = obj.optString("iframeSelector").ifBlank { "iframe[src], iframe[data-src]" },
			videoSourceSelector = obj.optString("videoSourceSelector").ifBlank { "video source[src], source[src], video[src]" },
		)
	}
}

public data class LegadoSourceRule(
	public val id: String,
	public val bookSourceUrl: String,
	public val bookSourceName: String,
	public val mediaDomain: MediaDomain,
	public val isNsfw: Boolean = false,
	public val locale: String = "en",
	public val catalogUrl: String = "/page/{page}/",
	public val searchUrl: String = "/?s={query}&page={page}",
	public val ruleSearch: LegadoSearchRule = LegadoSearchRule("article, .item"),
	public val ruleBookInfo: LegadoInfoRule = LegadoInfoRule(),
	public val ruleToc: LegadoTocRule = LegadoTocRule(),
	public val ruleContent: LegadoContentRule = LegadoContentRule(),
	public val confidence: Float = 0.7f,
	public val engineHint: StreamingEngineType = StreamingEngineType.HTML_TEMPLATE,
	public val pageSize: Int = 24,
) {
	public val normalizedId: String
		get() = id.trim().uppercase().replace(Regex("[^A-Z0-9_]+"), "_").trim('_').ifEmpty {
			val host = runCatching { URI(bookSourceUrl).host.orEmpty() }.getOrDefault("custom")
			"CUSTOM_" + host.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(48)
		}

	public fun toJson(): JSONObject = JSONObject()
		.put("id", normalizedId)
		.put("bookSourceUrl", bookSourceUrl.trimEnd('/'))
		.put("bookSourceName", bookSourceName)
		.put("mediaDomain", mediaDomain.name)
		.put("isNsfw", isNsfw)
		.put("locale", locale)
		.put("catalogUrl", catalogUrl)
		.put("searchUrl", searchUrl)
		.put("ruleSearch", ruleSearch.toJson())
		.put("ruleBookInfo", ruleBookInfo.toJson())
		.put("ruleToc", ruleToc.toJson())
		.put("ruleContent", ruleContent.toJson())
		.put("confidence", confidence.toDouble())
		.put("engineHint", engineHint.name)
		.put("pageSize", pageSize)

	public fun toSiteConfig(): ConfigurableStreamingSiteConfig {
		val base = bookSourceUrl.trim().trimEnd('/')
		val host = runCatching { URI(base).host.orEmpty() }.getOrDefault("")
		return ConfigurableStreamingSiteConfig(
			id = normalizedId,
			displayName = bookSourceName.ifBlank { host.removePrefix("www.") },
			baseUrl = base,
			iconUrl = if (host.isNotBlank()) "$base/favicon.ico" else null,
			locale = locale,
			mediaDomain = mediaDomain,
			isNsfw = isNsfw,
			contentRating = if (isNsfw) ContentRating.ADULT else ContentRating.SAFE,
			engineType = engineHint,
			catalogPathTemplate = catalogUrl,
			searchPathTemplate = searchUrl,
			cardSelector = ruleSearch.itemList,
			cardTitleSelector = ruleSearch.name,
			cardUrlSelector = ruleSearch.itemUrl,
			cardCoverSelector = ruleSearch.coverUrl,
			descriptionSelector = ruleBookInfo.intro,
			tagsSelector = ruleBookInfo.tags,
			episodeContainerSelector = ruleToc.container,
			episodeItemSelector = ruleToc.chapterList,
			episodeTitleSelector = ruleToc.chapterName,
			episodeUrlSelector = ruleToc.chapterUrl,
			serverTabSelector = ruleContent.serverTabSelector,
			iframeSelector = ruleContent.iframeSelector,
			videoSourceSelector = ruleContent.videoSourceSelector,
			pageSize = pageSize.coerceIn(1, 200),
		)
	}

	public companion object {
		public fun fromJson(
			obj: JSONObject,
			fallbackUrl: String = "",
			fallbackName: String = "",
			fallbackDomain: MediaDomain = MediaDomain.COMIC,
			isNsfw: Boolean = false,
		): LegadoSourceRule {
			val base = obj.optString("bookSourceUrl").ifBlank { fallbackUrl }.trim().trimEnd('/')
			val host = runCatching { URI(base).host.orEmpty() }.getOrDefault("custom")
			val name = obj.optString("bookSourceName").ifBlank { fallbackName }.ifBlank {
				host.removePrefix("www.").substringBefore('.').replaceFirstChar { it.uppercase() }
			}
			val domainStr = obj.optString("mediaDomain").trim().uppercase()
			val domain = MediaDomain.entries.firstOrNull { it.name == domainStr } ?: fallbackDomain
			val id = obj.optString("id").ifBlank {
				"CUSTOM_" + host.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(48)
			}
			return LegadoSourceRule(
				id = id,
				bookSourceUrl = base,
				bookSourceName = name,
				mediaDomain = domain,
				isNsfw = obj.optBoolean("isNsfw", isNsfw),
				locale = obj.optString("locale").ifBlank { "en" },
				catalogUrl = obj.optString("catalogUrl").ifBlank { "/" },
				searchUrl = obj.optString("searchUrl").ifBlank { "/?s={query}&page={page}" },
				ruleSearch = obj.optJSONObject("ruleSearch")?.let(LegadoSearchRule::fromJson) ?: LegadoSearchRule("article, .item"),
				ruleBookInfo = obj.optJSONObject("ruleBookInfo")?.let(LegadoInfoRule::fromJson) ?: LegadoInfoRule(),
				ruleToc = obj.optJSONObject("ruleToc")?.let(LegadoTocRule::fromJson) ?: LegadoTocRule(),
				ruleContent = obj.optJSONObject("ruleContent")?.let(LegadoContentRule::fromJson) ?: LegadoContentRule(),
				confidence = obj.optDouble("confidence", 0.6).toFloat().coerceIn(0f, 1f),
				engineHint = StreamingEngineType.fromName(obj.optString("engineHint")),
				pageSize = obj.optInt("pageSize", 24).coerceIn(1, 200),
			)
		}
	}
}

/**
 * Thread-safe in-memory store holding [LegadoSourceRule] definitions for user-added universal custom
 * websites so `ConfigurableSourceRegistryLoader.newParser(...)` routes them to [UniversalMediaParser]
 * without altering `src/contract/` or leaking internal headers over the wire.
 */
public object UniversalRuleStore {
	private val rules = ConcurrentHashMap<String, LegadoSourceRule>()

	public fun put(rule: LegadoSourceRule) {
		rules[rule.normalizedId] = rule
	}

	public fun find(sourceName: String): LegadoSourceRule? = rules[sourceName.uppercase()]

	public fun remove(sourceName: String) {
		rules.remove(sourceName.uppercase())
	}

	public fun all(): List<LegadoSourceRule> = rules.values.sortedBy { it.bookSourceName.lowercase() }

	public fun clear() {
		rules.clear()
	}
}
