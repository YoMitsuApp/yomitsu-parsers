package io.github.yomitsuapp.parsers.registry

import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.ParserMangaSource
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Supported site-agnostic streaming engine templates driven by [ConfigurableStreamingSiteConfig].
 */
public enum class StreamingEngineType {
	WORDPRESS_AJAX,
	HTML_TEMPLATE,
	JSON_API,
	MANGAYOMI_JS,
	;

	public companion object {
		public fun fromName(raw: String?): StreamingEngineType = when (raw?.trim()?.uppercase()) {
			"WORDPRESS_AJAX", "WORDPRESS", "DOOPLAY", "TOROPLAY", "TUBEACE", "WP_AJAX" -> WORDPRESS_AJAX
			"JSON_API", "JSON", "API", "SPA", "NEXTJS" -> JSON_API
			"MANGAYOMI_JS", "JS", "JAVASCRIPT", "QUICKJS" -> MANGAYOMI_JS
			else -> HTML_TEMPLATE
		}
	}
}

/**
 * Declarative, site-agnostic configuration describing a single streaming source loaded from a
 * [RemoteRegistryManifest] JSON payload.
 */
public data class ConfigurableStreamingSiteConfig(
	public val id: String,
	public val displayName: String,
	public val baseUrl: String,
	public val iconUrl: String? = null,
	public val locale: String = "en",
	public val mediaDomain: MediaDomain = MediaDomain.ANIME,
	public val isNsfw: Boolean = false,
	public val contentRating: ContentRating = if (isNsfw) ContentRating.ADULT else ContentRating.SAFE,
	public val engineType: StreamingEngineType = StreamingEngineType.HTML_TEMPLATE,
	public val catalogPathTemplate: String = "/page/{page}/",
	public val searchPathTemplate: String = "/?s={query}&page={page}",
	public val cardSelector: String = "article, .item, .film_list-wrap .flw-item",
	public val cardTitleSelector: String = "h2, h3, .title, .tt, .name",
	public val cardUrlSelector: String = "a[href]",
	public val cardCoverSelector: String = "img",
	public val descriptionSelector: String = ".entry-content p, .wp-content p, .desc, .synopsis, [itemprop=description]",
	public val tagsSelector: String = ".genres a, .sgeneros a, .genxed a, .tags a",
	public val episodeContainerSelector: String = ".eplister, ul.episodios, .episodelist, .episode-list, .episodes, .se-a",
	public val episodeItemSelector: String = "li, .episode-item, a[href]",
	public val episodeTitleSelector: String = ".epl-title, .episodiotitle, .epl-num, a, span",
	public val episodeUrlSelector: String = "a[href]",
	public val serverTabSelector: String = ".dooplay_player_option, .server-item, .server-list button, .server-list a, ul.list-server li, .linkserver, [data-post][data-nume]",
	public val iframeSelector: String = "iframe[src], iframe[data-src]",
	public val videoSourceSelector: String = "video source[src], source[src], video[src]",
	public val ajaxEndpoint: String? = null,
	public val ajaxAction: String? = null,
	public val postIdAttribute: String = "data-post",
	public val jsonItemsPath: String = "items",
	public val jsonTitleField: String = "title",
	public val jsonUrlField: String = "url",
	public val jsonCoverField: String = "cover",
	public val jsonDescriptionField: String = "description",
	public val jsonEpisodesPath: String = "episodes",
	public val jsonEpisodeTitleField: String = "title",
	public val jsonEpisodeUrlField: String = "url",
	public val jsonStreamsPath: String = "streams",
	public val jsonStreamUrlField: String = "url",
	public val jsonStreamLabelField: String = "label",
	public val jsonStreamQualityField: String = "quality",
	public val jsonStreamTypeField: String = "type",
	public val jsonTagsField: String = "tags",
	public val requestMethod: String = "GET",
	public val requestBodyTemplate: String? = null,
	public val searchRequestMethod: String? = null,
	public val searchRequestBodyTemplate: String? = null,
	public val detailsPathTemplate: String? = null,
	public val detailsRequestMethod: String? = null,
	public val detailsRequestBodyTemplate: String? = null,
	public val pagesPathTemplate: String? = null,
	public val pagesRequestMethod: String? = null,
	public val pagesRequestBodyTemplate: String? = null,
	public val defaultHeaders: Map<String, String> = emptyMap(),
	public val jsSource: String? = null,
	public val pageSize: Int = 24,
	public val headers: Map<String, String> = emptyMap(),
) {
	public val mergedHeaders: Map<String, String>
		get() = LinkedHashMap<String, String>(defaultHeaders.size + headers.size).apply {
			putAll(defaultHeaders)
			putAll(headers)
		}
	public val normalizedId: String
		get() = id.trim()
			.uppercase()
			.replace(Regex("[^A-Z0-9_]+"), "_")
			.trim('_')

	public val host: String
		get() = URI(baseUrl.trim()).host.orEmpty().lowercase()

	public val effectiveIsNsfw: Boolean
		get() = isNsfw || contentRating == ContentRating.ADULT

	public val effectiveContentRating: ContentRating
		get() = if (effectiveIsNsfw) ContentRating.ADULT else contentRating

	public fun validate(): List<String> {
		val errors = mutableListOf<String>()
		if (normalizedId.isEmpty() || normalizedId.length > 64) {
			errors += "id must be 1..64 alphanumeric/underscore characters"
		}
		if (displayName.isBlank()) {
			errors += "displayName must not be blank"
		}
		val uri = runCatching { URI(baseUrl.trim()) }.getOrNull()
		val scheme = uri?.scheme?.lowercase()
		if (uri == null || (scheme != "https" && scheme != "http") || uri.host.isNullOrBlank()) {
			errors += "baseUrl must be a valid http(s) URL: $baseUrl"
		}
		if (catalogPathTemplate.isBlank() && engineType != StreamingEngineType.MANGAYOMI_JS) {
			errors += "catalogPathTemplate must not be blank"
		}
		if (cardSelector.isBlank() && engineType != StreamingEngineType.JSON_API && engineType != StreamingEngineType.MANGAYOMI_JS) {
			errors += "cardSelector must not be blank for HTML/WordPress engines"
		}
		if (engineType == StreamingEngineType.MANGAYOMI_JS && jsSource.isNullOrBlank()) {
			errors += "jsSource must not be blank for MANGAYOMI_JS engine"
		}
		if (pageSize <= 0 || pageSize > 200) {
			errors += "pageSize must be between 1 and 200"
		}
		return errors
	}

	public fun toJson(): JSONObject = JSONObject().apply {
		put("id", normalizedId)
		put("displayName", displayName)
		put("baseUrl", baseUrl.trimEnd('/'))
		if (!iconUrl.isNullOrBlank()) put("iconUrl", iconUrl)
		put("locale", locale)
		put("mediaDomain", mediaDomain.name)
		put("isNsfw", effectiveIsNsfw)
		put("contentRating", effectiveContentRating.name)
		put("engineType", engineType.name)
		put("catalogPathTemplate", catalogPathTemplate)
		put("searchPathTemplate", searchPathTemplate)
		put("cardSelector", cardSelector)
		put("cardTitleSelector", cardTitleSelector)
		put("cardUrlSelector", cardUrlSelector)
		put("cardCoverSelector", cardCoverSelector)
		put("descriptionSelector", descriptionSelector)
		put("tagsSelector", tagsSelector)
		put("episodeContainerSelector", episodeContainerSelector)
		put("episodeItemSelector", episodeItemSelector)
		put("episodeTitleSelector", episodeTitleSelector)
		put("episodeUrlSelector", episodeUrlSelector)
		put("serverTabSelector", serverTabSelector)
		put("iframeSelector", iframeSelector)
		put("videoSourceSelector", videoSourceSelector)
		if (!ajaxEndpoint.isNullOrBlank()) put("ajaxEndpoint", ajaxEndpoint)
		if (!ajaxAction.isNullOrBlank()) put("ajaxAction", ajaxAction)
		put("postIdAttribute", postIdAttribute)
		put("jsonItemsPath", jsonItemsPath)
		put("jsonTitleField", jsonTitleField)
		put("jsonUrlField", jsonUrlField)
		put("jsonCoverField", jsonCoverField)
		put("jsonDescriptionField", jsonDescriptionField)
		put("jsonEpisodesPath", jsonEpisodesPath)
		put("jsonEpisodeTitleField", jsonEpisodeTitleField)
		put("jsonEpisodeUrlField", jsonEpisodeUrlField)
		put("jsonStreamsPath", jsonStreamsPath)
		put("jsonStreamUrlField", jsonStreamUrlField)
		put("jsonStreamLabelField", jsonStreamLabelField)
		put("jsonStreamQualityField", jsonStreamQualityField)
		put("jsonStreamTypeField", jsonStreamTypeField)
		put("jsonTagsField", jsonTagsField)
		put("requestMethod", requestMethod)
		if (!requestBodyTemplate.isNullOrBlank()) put("requestBodyTemplate", requestBodyTemplate)
		if (!searchRequestMethod.isNullOrBlank()) put("searchRequestMethod", searchRequestMethod)
		if (!searchRequestBodyTemplate.isNullOrBlank()) put("searchRequestBodyTemplate", searchRequestBodyTemplate)
		if (!detailsPathTemplate.isNullOrBlank()) put("detailsPathTemplate", detailsPathTemplate)
		if (!detailsRequestMethod.isNullOrBlank()) put("detailsRequestMethod", detailsRequestMethod)
		if (!detailsRequestBodyTemplate.isNullOrBlank()) put("detailsRequestBodyTemplate", detailsRequestBodyTemplate)
		if (!pagesPathTemplate.isNullOrBlank()) put("pagesPathTemplate", pagesPathTemplate)
		if (!pagesRequestMethod.isNullOrBlank()) put("pagesRequestMethod", pagesRequestMethod)
		if (!pagesRequestBodyTemplate.isNullOrBlank()) put("pagesRequestBodyTemplate", pagesRequestBodyTemplate)
		if (defaultHeaders.isNotEmpty()) {
			val dh = JSONObject()
			defaultHeaders.forEach { (k, v) -> dh.put(k, v) }
			put("defaultHeaders", dh)
		}
		if (!jsSource.isNullOrBlank()) put("jsSource", jsSource)
		put("pageSize", pageSize)
		if (headers.isNotEmpty()) {
			val hdr = JSONObject()
			headers.forEach { (k, v) -> hdr.put(k, v) }
			put("headers", hdr)
		}
	}

	public companion object {
		public fun fromJson(obj: JSONObject): ConfigurableStreamingSiteConfig {
			val isNsfwFlag = obj.optBoolean("isNsfw", false)
			val ratingRaw = obj.optString("contentRating").trim().uppercase()
			val rating = when (ratingRaw) {
				"ADULT", "NSFW", "18+" -> ContentRating.ADULT
				"SUGGESTIVE", "16+" -> ContentRating.SUGGESTIVE
				"SAFE" -> if (isNsfwFlag) ContentRating.ADULT else ContentRating.SAFE
				else -> if (isNsfwFlag) ContentRating.ADULT else ContentRating.SAFE
			}
			val domainRaw = obj.optString("mediaDomain", "ANIME").trim().uppercase()
			val mediaDomain = MediaDomain.entries.firstOrNull { it.name == domainRaw } ?: MediaDomain.ANIME
			val headersMap = linkedMapOf<String, String>()
			obj.optJSONObject("headers")?.let { h ->
				val keys = h.keys()
				while (keys.hasNext()) {
					val k = keys.next()
					val v = h.optString(k).trim()
					if (k.isNotBlank() && v.isNotBlank()) headersMap[k] = v
				}
			}
			val defaultHeadersMap = linkedMapOf<String, String>()
			obj.optJSONObject("defaultHeaders")?.let { h ->
				val keys = h.keys()
				while (keys.hasNext()) {
					val k = keys.next()
					val v = h.optString(k).trim()
					if (k.isNotBlank() && v.isNotBlank()) defaultHeadersMap[k] = v
				}
			}
			fun str(key: String, default: String): String =
				obj.optString(key).takeIf { it.isNotBlank() } ?: default

			fun optStr(key: String): String? =
				if (obj.isNull(key)) null else obj.optString(key).trim().takeIf { it.isNotEmpty() }

			return ConfigurableStreamingSiteConfig(
				id = obj.optString("id").trim(),
				displayName = obj.optString("displayName").trim(),
				baseUrl = obj.optString("baseUrl").trim().trimEnd('/'),
				iconUrl = optStr("iconUrl"),
				locale = str("locale", "en"),
				mediaDomain = mediaDomain,
				isNsfw = isNsfwFlag || rating == ContentRating.ADULT,
				contentRating = rating,
				engineType = StreamingEngineType.fromName(obj.optString("engineType")),
				catalogPathTemplate = str("catalogPathTemplate", "/page/{page}/"),
				searchPathTemplate = str("searchPathTemplate", "/?s={query}&page={page}"),
				cardSelector = str("cardSelector", "article, .item, .film_list-wrap .flw-item"),
				cardTitleSelector = str("cardTitleSelector", "h2, h3, .title, .tt, .name"),
				cardUrlSelector = str("cardUrlSelector", "a[href]"),
				cardCoverSelector = str("cardCoverSelector", "img"),
				descriptionSelector = str("descriptionSelector", ".entry-content p, .wp-content p, .desc, .synopsis, [itemprop=description]"),
				tagsSelector = str("tagsSelector", ".genres a, .sgeneros a, .genxed a, .tags a"),
				episodeContainerSelector = str("episodeContainerSelector", ".eplister, ul.episodios, .episodelist, .episode-list, .episodes, .se-a"),
				episodeItemSelector = str("episodeItemSelector", "li, .episode-item, a[href]"),
				episodeTitleSelector = str("episodeTitleSelector", ".epl-title, .episodiotitle, .epl-num, a, span"),
				episodeUrlSelector = str("episodeUrlSelector", "a[href]"),
				serverTabSelector = str(
					"serverTabSelector",
					".dooplay_player_option, .server-item, .server-list button, .server-list a, ul.list-server li, .linkserver, [data-post][data-nume]",
				),
				iframeSelector = str("iframeSelector", "iframe[src], iframe[data-src]"),
				videoSourceSelector = str("videoSourceSelector", "video source[src], source[src], video[src]"),
				ajaxEndpoint = optStr("ajaxEndpoint"),
				ajaxAction = optStr("ajaxAction"),
				postIdAttribute = str("postIdAttribute", "data-post"),
				jsonItemsPath = str("jsonItemsPath", "items"),
				jsonTitleField = str("jsonTitleField", "title"),
				jsonUrlField = str("jsonUrlField", "url"),
				jsonCoverField = str("jsonCoverField", "cover"),
				jsonDescriptionField = str("jsonDescriptionField", "description"),
				jsonEpisodesPath = str("jsonEpisodesPath", "episodes"),
				jsonEpisodeTitleField = str("jsonEpisodeTitleField", "title"),
				jsonEpisodeUrlField = str("jsonEpisodeUrlField", "url"),
				jsonStreamsPath = str("jsonStreamsPath", "streams"),
				jsonStreamUrlField = str("jsonStreamUrlField", "url"),
				jsonStreamLabelField = str("jsonStreamLabelField", "label"),
				jsonStreamQualityField = str("jsonStreamQualityField", "quality"),
				jsonStreamTypeField = str("jsonStreamTypeField", "type"),
				jsonTagsField = str("jsonTagsField", "tags"),
				requestMethod = str("requestMethod", "GET").uppercase(),
				requestBodyTemplate = optStr("requestBodyTemplate"),
				searchRequestMethod = optStr("searchRequestMethod")?.uppercase(),
				searchRequestBodyTemplate = optStr("searchRequestBodyTemplate"),
				detailsPathTemplate = optStr("detailsPathTemplate"),
				detailsRequestMethod = optStr("detailsRequestMethod")?.uppercase(),
				detailsRequestBodyTemplate = optStr("detailsRequestBodyTemplate"),
				pagesPathTemplate = optStr("pagesPathTemplate"),
				pagesRequestMethod = optStr("pagesRequestMethod")?.uppercase(),
				pagesRequestBodyTemplate = optStr("pagesRequestBodyTemplate"),
				defaultHeaders = defaultHeadersMap,
				jsSource = optStr("jsSource"),
				pageSize = obj.optInt("pageSize", 24).coerceIn(1, 200),
				headers = headersMap,
			)
		}
	}
}

/**
 * Top-level over-the-air JSON manifest returned by a remote source registry API endpoint.
 */
public data class RemoteRegistryManifest(
	public val version: Int = 1,
	public val updatedAt: String = "",
	public val sources: List<ConfigurableStreamingSiteConfig> = emptyList(),
) {
	public fun toJson(): String {
		val arr = JSONArray()
		sources.forEach { arr.put(it.toJson()) }
		return JSONObject()
			.put("version", version)
			.put("updatedAt", updatedAt)
			.put("sources", arr)
			.toString(2)
	}

	public companion object {
		public fun fromJson(rawJson: String): RemoteRegistryManifest {
			val root = JSONObject(rawJson)
			val version = root.optInt("version", 1)
			val updatedAt = root.optString("updatedAt").trim()
			val arr = root.optJSONArray("sources") ?: JSONArray()
			val list = ArrayList<ConfigurableStreamingSiteConfig>(arr.length())
			for (i in 0 until arr.length()) {
				val obj = arr.optJSONObject(i) ?: continue
				list += ConfigurableStreamingSiteConfig.fromJson(obj)
			}
			return RemoteRegistryManifest(
				version = version,
				updatedAt = updatedAt,
				sources = list,
			)
		}
	}
}

/**
 * Dynamic [ParserMangaSource] backed by a [ConfigurableStreamingSiteConfig].
 * Preserves [MediaDomain.ANIME] (or configured media domain) while carrying explicit
 * [isNsfw] and [contentRating] flags for strict content gating.
 */
public class ConfigurableParserMangaSource(
	public val config: ConfigurableStreamingSiteConfig,
) : ParserMangaSource(
	name = config.normalizedId,
	title = config.displayName,
	locale = config.locale,
	contentType = contentTypeFor(config.mediaDomain),
	isBroken = false,
) {
	public val isNsfw: Boolean
		get() = config.effectiveIsNsfw

	public val contentRating: ContentRating
		get() = config.effectiveContentRating

	public val iconUrl: String?
		get() = config.iconUrl

	public companion object {
		private fun contentTypeFor(domain: MediaDomain): ContentType = when (domain) {
			MediaDomain.ANIME -> ContentType.ANIME
			MediaDomain.DONGHUA -> ContentType.DONGHUA
			MediaDomain.DRAMA -> ContentType.DRAMA
			MediaDomain.NOVEL -> ContentType.NOVEL
			MediaDomain.COMIC -> ContentType.MANGA
		}
	}
}
