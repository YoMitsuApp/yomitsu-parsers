package io.github.yomitsuapp.parsers.core

import org.jsoup.nodes.Document
import java.net.URI
import java.util.Base64

public data class ExtractedStream(
	val url: String,
	val label: String,
	val isDirectMedia: Boolean,
	val headers: Map<String, String> = emptyMap(),
)

/**
 * Shared streaming server & direct media extractor for Anime, Donghua, and Drama parsers.
 *
 * Handles:
 * - Direct `iframe[src]`, `iframe[data-src]`, `[data-video]`, `[data-embed]`, `[data-play]`, `[data-url]`
 * - Base64-encoded `<option value="...">` mirror entries (standard and URL-safe, with/without padding)
 * - `<video source[src]>` and `<source src>` tags
 * - JWPlayer / ArtPlayer / Plyr inline JS configs (`file`, `url`, `src`, `sources: [...]`)
 * - Raw `.m3u8` / `.mp4` / `.webm` URLs inside scripts (unescaping `\/`)
 * - Automatic `Referer` / `Origin` propagation for players that require hotlink headers
 */
public object StreamExtractor {

	private val SRC_ATTR_REGEX = Regex("""src\s*=\s*["']((?:https?:)?//[^"']+)["']""", RegexOption.IGNORE_CASE)
	private val DIRECT_MEDIA_REGEX = Regex(
		"""https?:\\?/\\?/[^"'\s<>\\)]+\.(?:m3u8|mpd|mp4|mkv|webm|ts)(?:\?[^"'\s<>\\)]*)?""",
		RegexOption.IGNORE_CASE,
	)
	private val PLAYER_CONFIG_REGEX = Regex(
		"""(?:file|src|url|hls|dash|mp4|stream_url|videoUrl|video_url)\s*["']?\s*[:=]\s*["']((?:https?:)?\\?/\\?/[^"']+\.(?:m3u8|mpd|mp4|mkv|webm|ts)(?:\?[^"']*)?)["']""",
		RegexOption.IGNORE_CASE,
	)
	private val QUALITY_SOURCE_OBJECT_REGEX = Regex(
		"""\{[^{}]{0,400}?(?:["']?(?:file|src|url)["']?\s*:\s*["']((?:https?:)?\\?/\\?/[^"']+)["'][^{}]{0,260}?["']?(?:label|res|resolution|quality|size|height)["']?\s*:\s*["']?([^"',}\]]{1,24})["']?|["']?(?:label|res|resolution|quality|size|height)["']?\s*:\s*["']?([^"',}\]]{1,24})["']?[^{}]{0,260}?["']?(?:file|src|url)["']?\s*:\s*["']((?:https?:)?\\?/\\?/[^"']+)["'])[^{}]{0,120}?\}""",
		RegexOption.IGNORE_CASE,
	)
	private val ATOB_REGEX = Regex("""atob\s*\(\s*["']([A-Za-z0-9+/=_-]{16,})["']\s*\)""")
	private val UNICODE_ESCAPE_REGEX = Regex("""\\u([0-9a-fA-F]{4})""")
	private val EMBED_CONFIG_REGEX = Regex(
		"""(?:embed|iframe|player|video|server)(?:_?url)?\s*["']?\s*[:=]\s*["']((?:https?:)?\\?/\\?/[^"']+)["']""",
		RegexOption.IGNORE_CASE,
	)
	private val SKIP_AD_SUBSTRINGS = listOf(
		"doubleclick",
		"googlesyndication",
		"googletagmanager",
		"google-analytics",
		"popads",
		"popcash",
		"exoclick",
		"adsterra",
		"juicyads",
		"trafficjunky",
		"onclickalgo",
		"tsyndicate",
		"a-ads.com",
		"acceptable.a-ads",
		"a-ads",
		"popunder",
		"coinzilla",
		"hilltopads",
		"clickadu",
		"monetag",
		"propellerads",
		"adservice",
		"bet365",
		"1xbet",
		"/ads/",
		"banner",
		"favicon",
	)
	private val BASE64_PATTERN = Regex("""^[A-Za-z0-9+/=_-]{20,}$""")
	private val SERVER_PLACEHOLDER_REGEX = Regex("""^(?:server|mirror|player|embed|stream)\s*#?\d*$""")
	private val GENERIC_SERVER_LABELS = setOf(
		"player", "video", "video player", "embed", "stream", "iframe", "play", "watch", "default",
		"mirror", "server", "select video server", "select server", "choose server", "choose video server",
		"pick server", "-- select --",
	)
	private val PLACEHOLDER_OPTION_LABELS = setOf(
		"select video server", "select server", "choose server", "choose video server",
		"select player", "choose player", "select mirror", "pick server", "-- select --",
	)

	public fun isGenericOrPlaceholderLabel(label: String?): Boolean {
		val l = label?.replace(Regex("\\s+"), " ")?.trim()?.lowercase().orEmpty()
		return l.isEmpty() || SERVER_PLACEHOLDER_REGEX.matches(l) || l in GENERIC_SERVER_LABELS
	}

	public fun extractStreams(
		doc: Document,
		pageUrl: String,
		originReferer: String? = null,
	): List<ExtractedStream> {
		val referer = originReferer?.takeIf { it.isNotBlank() } ?: pageUrl
		val origin = extractOrigin(referer)
		val headers = buildMap {
			if (referer.isNotBlank()) put("Referer", referer)
			if (!origin.isNullOrBlank()) put("Origin", origin)
		}
		val streams = linkedMapOf<String, ExtractedStream>()
		val explicitLabelUrls = hashSetOf<String>()

		fun isGenericLabel(lbl: String?): Boolean {
			val l = lbl?.replace(Regex("\\s+"), " ")?.trim()?.lowercase().orEmpty()
			return l.isEmpty() ||
				SERVER_PLACEHOLDER_REGEX.matches(l) ||
				l in GENERIC_SERVER_LABELS
		}

		fun isPlaceholderOption(label: String?, rawValue: String): Boolean {
			val v = rawValue.trim()
			if (v.isEmpty() || v == "#" || v == "0" || v.equals("default", ignoreCase = true) || v.startsWith("javascript:")) {
				return true
			}
			val l = label?.replace(Regex("\\s+"), " ")?.trim()?.lowercase().orEmpty()
			return PLACEHOLDER_OPTION_LABELS.any { l == it || l.startsWith("select video") || l.startsWith("choose video") }
		}

		fun record(rawUrl: String, label: String?, explicit: Boolean = false) {
			val normalized = normalizeUrl(rawUrl, pageUrl) ?: return
			if (isAdOrTrackerUrl(normalized) || normalized.endsWith("video=")) return
			val isDirect = isDirectMediaUrl(normalized)
			val rawClean = label?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
			val isRealLabel = rawClean != null && !isGenericLabel(rawClean)
			val isExplicitEntry = isRealLabel && explicit
			val cleanedLabel = if (isRealLabel) rawClean!! else formatHostLabel(normalized)
			val existing = streams[normalized]
			val existingIsExplicit = normalized in explicitLabelUrls
			val shouldWrite = when {
				existing == null -> true
				isExplicitEntry && !existingIsExplicit -> true
				isRealLabel && !existingIsExplicit && isGenericLabel(existing.label) -> true
				else -> false
			}
			if (shouldWrite) {
				streams[normalized] = ExtractedStream(
					url = normalized,
					label = cleanedLabel,
					isDirectMedia = isDirect,
					headers = headers,
				)
				if (isExplicitEntry || (isRealLabel && existing == null && !isGenericLabel(cleanedLabel))) {
					if (isExplicitEntry) explicitLabelUrls += normalized
				}
			}
		}

		fun decodeOptionOrAttrPayload(rawVal: String): List<String> {
			val trimmed = rawVal.trim()
			if (trimmed.isEmpty()) return emptyList()
			val out = mutableListOf<String>()
			if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//")) {
				out += trimmed
				return out
			}
			val unescaped = unescapeScriptText(
				if (trimmed.contains("%3C", ignoreCase = true) || trimmed.contains("%3A%2F%2F", ignoreCase = true)) {
					runCatching { java.net.URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed)
				} else {
					trimmed
				},
			)
			if (unescaped.contains("<iframe", ignoreCase = true) || unescaped.contains("src=", ignoreCase = true)) {
				SRC_ATTR_REGEX.findAll(unescaped).forEach { m -> out += m.groupValues[1] }
				if (out.isNotEmpty()) return out
			}
			if (unescaped.startsWith("http://") || unescaped.startsWith("https://") || unescaped.startsWith("//")) {
				out += unescaped
				return out
			}
			decodeMaybeBase64(trimmed)?.let { decoded ->
				val decodedClean = unescapeScriptText(decoded)
				val matched = SRC_ATTR_REGEX.findAll(decodedClean).toList()
				if (matched.isNotEmpty()) {
					matched.forEach { m -> out += m.groupValues[1] }
				} else if (decodedClean.trim().startsWith("http") || decodedClean.trim().startsWith("//")) {
					out += decodedClean.trim()
				}
			}
			return out
		}

		// 1. Base64 or direct <select class="mirror"> <option value="..."> mirrors FIRST so exact
		//    website labels (e.g. "Hardsub English Dailymotion AX") always win over untitled iframes.
		doc.select("select.mirror option[value], select[name*=mirror i] option[value], select[id*=mirror i] option[value], select option[value]")
			.forEach { opt ->
				val rawVal = opt.attr("value").trim()
				val optLabel = opt.text().replace(Regex("\\s+"), " ").trim()
					.ifBlank { opt.attr("data-label").trim() }
					.ifBlank { opt.attr("title").trim() }
					.takeIf { it.isNotEmpty() }
				if (isPlaceholderOption(optLabel, rawVal)) return@forEach
				val urls = decodeOptionOrAttrPayload(rawVal)
				if (urls.isNotEmpty()) {
					urls.forEach { u -> record(u, optLabel, explicit = true) }
				} else if (rawVal.startsWith("http") || rawVal.startsWith("//")) {
					record(rawVal, optLabel, explicit = true)
				}
			}

		// 2. Server tabs, buttons & links carrying real human-readable server names (DooPlay / ToroPlay / custom)
		doc.select(
			".dooplay_player_option, .server-item, .server-list a, .server-list button, .servers-list a, .servers-list button, " +
				".mirror a, .mirror button, ul.list-server li a, ul.list-server li, ul.server li, .linkserver, " +
				"[data-player-name], [data-server-name], [data-label]",
		).forEach { el ->
			val label = el.attr("data-player-name")
				.ifBlank { el.attr("data-server-name") }
				.ifBlank { el.attr("data-label") }
				.ifBlank { el.attr("data-name") }
				.ifBlank { el.selectFirst(".title, .server, .name")?.text().orEmpty() }
				.ifBlank { el.attr("title") }
				.ifBlank { el.text().take(96) }
				.replace(Regex("\\s+"), " ")
				.trim()
				.takeIf { it.isNotEmpty() }
			listOf("data-video", "data-embed", "data-src", "data-play", "data-player", "data-url", "data-link", "href")
				.forEach { attr ->
					val v = el.attr(attr).trim()
					if (v.isEmpty() || v.startsWith("#") || v.startsWith("javascript:")) return@forEach
					val urls = decodeOptionOrAttrPayload(v)
					if (urls.isNotEmpty()) {
						urls.forEach { u -> record(u, label, explicit = true) }
					} else {
						record(v, label, explicit = true)
					}
				}
		}

		// 3. Direct iframe embeds & data attributes (only overwrite nothing explicit)
		doc.select("iframe[src], iframe[data-src], [data-video], [data-embed], [data-play], [data-player], [data-url]")
			.forEach { el ->
				val label = el.attr("data-player-name")
					.ifBlank { el.attr("data-server-name") }
					.ifBlank { el.attr("title") }
					.ifBlank { el.attr("data-name") }
					.ifBlank { el.attr("data-server") }
					.ifBlank { el.attr("aria-label") }
					.ifBlank { el.text().take(64) }
					.replace(Regex("\\s+"), " ")
					.trim()
					.takeIf { it.isNotEmpty() }
				val isExplicitAttr = label != null && (
					el.hasAttr("data-player-name") ||
						el.hasAttr("data-server-name") ||
						el.hasAttr("data-name") ||
						el.hasAttr("data-server")
					)
				listOf("src", "data-src", "data-video", "data-embed", "data-play", "data-player", "data-url").forEach { attr ->
					val v = el.attr(attr).trim()
					if (v.isNotEmpty()) {
						val urls = decodeOptionOrAttrPayload(v)
						if (urls.isNotEmpty()) {
							urls.forEach { u -> record(u, label, explicit = isExplicitAttr) }
						} else {
							record(v, label, explicit = isExplicitAttr)
						}
					}
				}
			}

		// 3. HTML5 <video> / <source> elements
		doc.select("video source[src], source[src], video[src]").forEach { srcEl ->
			val label = srcEl.attr("label")
				.ifBlank { srcEl.attr("data-res") }
				.ifBlank { srcEl.attr("size").takeIf { it.isNotBlank() }?.let { "${it}p" }.orEmpty() }
				.trim()
				.takeIf { it.isNotEmpty() }
			val src = srcEl.attr("src").trim()
			if (src.isNotEmpty()) record(src, label)
		}

		// 4. Inline JS configs (JWPlayer / ArtPlayer / Plyr / Video.js / Clappr), escaped iframes & raw direct media URLs
		val scriptsText = buildString {
			doc.select("script").forEach { script ->
				val data = script.data()
				if (data.isNotBlank()) {
					append(unescapeScriptText(data))
					append('\n')
				}
			}
		}
		if (scriptsText.isNotEmpty()) {
			extractQualitySourceObjects(scriptsText).forEach { (url, qualityLabel) ->
				record(url, qualityLabel)
			}
			PLAYER_CONFIG_REGEX.findAll(scriptsText).forEach { m -> record(m.groupValues[1], null) }
			ATOB_REGEX.findAll(scriptsText).forEach { m ->
				decodeMaybeBase64(m.groupValues[1])?.let { decoded ->
					val matched = SRC_ATTR_REGEX.findAll(decoded).toList()
					if (matched.isNotEmpty()) {
						matched.forEach { sm -> record(sm.groupValues[1], null) }
					} else {
						DIRECT_MEDIA_REGEX.findAll(decoded).forEach { dm -> record(dm.value, null) }
						if (decoded.trimStart().startsWith("http") || decoded.trimStart().startsWith("//")) {
							record(decoded.trim(), null)
						}
					}
				}
			}
			EMBED_CONFIG_REGEX.findAll(scriptsText).forEach { m ->
				val candidate = m.groupValues[1]
				if (isLikelyEmbedHost(candidate) || isDirectMediaUrl(candidate)) {
					record(candidate, null)
				}
			}
			DIRECT_MEDIA_REGEX.findAll(scriptsText).forEach { m -> record(m.value, null) }
		}

		// Prioritize direct playable media (.m3u8/.mp4/.webm) before embed iframes
		return streams.values.sortedByDescending { it.isDirectMedia }
	}

	public fun unwrapEmbedHtml(
		html: String,
		embedUrl: String,
		parentLabel: String? = null,
		parentReferer: String? = null,
	): List<ExtractedStream> {
		val referer = parentReferer?.takeIf { it.isNotBlank() } ?: embedUrl
		val origin = extractOrigin(referer)
		val headers = buildMap {
			if (referer.isNotBlank()) put("Referer", referer)
			if (!origin.isNullOrBlank()) put("Origin", origin)
		}
		val decodedHtml = unescapeScriptText(html)
		val out = linkedMapOf<String, ExtractedStream>()
		val cleanParent = parentLabel?.replace(Regex("\\s+"), " ")?.trim()
			?.takeIf { !isGenericOrPlaceholderLabel(it) }
		val qualitySources = extractQualitySourceObjects(decodedHtml)
			.mapNotNull { (url, qual) ->
				val norm = normalizeUrl(url, embedUrl) ?: return@mapNotNull null
				if (isAdOrTrackerUrl(norm)) null else Triple(norm, qual, isDirectMediaUrl(norm))
			}
			.distinctBy { it.first }
		val multipleQualities = qualitySources.size > 1
		qualitySources.forEach { (normalized, qualityLabel, isDirect) ->
			val lbl = when {
				cleanParent != null && multipleQualities && !cleanParent.contains(qualityLabel, ignoreCase = true) ->
					"$cleanParent • $qualityLabel"
				cleanParent != null -> cleanParent
				else -> qualityLabel
			}
			out.putIfAbsent(normalized, ExtractedStream(normalized, lbl, isDirect, headers))
		}
		val fallbackLabel = cleanParent ?: formatHostLabel(embedUrl)
		PLAYER_CONFIG_REGEX.findAll(decodedHtml).forEach { m ->
			val normalized = normalizeUrl(m.groupValues[1], embedUrl) ?: return@forEach
			if (!isAdOrTrackerUrl(normalized)) {
				out.putIfAbsent(
					normalized,
					ExtractedStream(normalized, cleanParent ?: formatHostLabel(normalized), true, headers),
				)
			}
		}
		ATOB_REGEX.findAll(decodedHtml).forEach { m ->
			decodeMaybeBase64(m.groupValues[1])?.let { inner ->
				DIRECT_MEDIA_REGEX.findAll(inner).forEach { dm ->
					val normalized = normalizeUrl(dm.value, embedUrl) ?: return@forEach
					if (!isAdOrTrackerUrl(normalized)) {
						out.putIfAbsent(
							normalized,
							ExtractedStream(normalized, cleanParent ?: formatHostLabel(normalized), true, headers),
						)
					}
				}
			}
		}
		SRC_ATTR_REGEX.findAll(decodedHtml).forEach { m ->
			val normalized = normalizeUrl(m.groupValues[1], embedUrl) ?: return@forEach
			if (!isAdOrTrackerUrl(normalized) && (isDirectMediaUrl(normalized) || isLikelyEmbedHost(normalized))) {
				out.putIfAbsent(
					normalized,
					ExtractedStream(normalized, cleanParent ?: formatHostLabel(normalized), isDirectMediaUrl(normalized), headers),
				)
			}
		}
		DIRECT_MEDIA_REGEX.findAll(decodedHtml).forEach { m ->
			val normalized = normalizeUrl(m.value, embedUrl) ?: return@forEach
			if (!isAdOrTrackerUrl(normalized)) {
				out.putIfAbsent(
					normalized,
					ExtractedStream(normalized, fallbackLabel.takeIf { cleanParent != null } ?: formatHostLabel(normalized), true, headers),
				)
			}
		}
		return out.values.toList()
	}

	/**
	 * Decodes common inline JS/JSON string escapes (`\/`, `\u003c`, `\u003e`, `\u0026`, `&amp;`, etc.)
	 * without corrupting normal URLs.
	 */
	public fun unescapeScriptText(raw: String): String {
		if (!raw.contains('\\') && !raw.contains("&lt;") && !raw.contains("&amp;") && !raw.contains("&quot;")) {
			return raw
		}
		val step1 = raw
			.replace("\\/", "/")
			.replace("\\\"", "\"")
			.replace("\\'", "'")
			.replace("&lt;", "<")
			.replace("&gt;", ">")
			.replace("&quot;", "\"")
			.replace("&#039;", "'")
			.replace("&amp;", "&")
		return if (step1.contains("\\u")) {
			UNICODE_ESCAPE_REGEX.replace(step1) { match ->
				match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
			}
		} else {
			step1
		}
	}

	private fun extractQualitySourceObjects(text: String): List<Pair<String, String>> {
		val out = mutableListOf<Pair<String, String>>()
		QUALITY_SOURCE_OBJECT_REGEX.findAll(text).forEach { m ->
			val rawUrl = m.groupValues[1].ifBlank { m.groupValues[4] }.trim()
			val rawQual = m.groupValues[2].ifBlank { m.groupValues[3] }.trim()
			if (rawUrl.isNotEmpty() && isDirectMediaUrl(rawUrl)) {
				val label = when {
					rawQual.matches(Regex("""^\d{3,4}$""")) -> "${rawQual}p"
					rawQual.isNotBlank() -> rawQual
					else -> formatHostLabel(rawUrl)
				}
				out += rawUrl to label
			}
		}
		return out
	}

	public fun decodeMaybeBase64(raw: String): String? {
		val trimmed = raw.trim().replace("\\s+".toRegex(), "")
		if (trimmed.startsWith("http") || trimmed.startsWith("//") || !BASE64_PATTERN.matches(trimmed)) {
			return null
		}
		val normalized = trimmed.replace('-', '+').replace('_', '/')
		val padded = when (normalized.length % 4) {
			2 -> "$normalized=="
			3 -> "$normalized="
			else -> normalized
		}
		return runCatching {
			val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
			decoded.takeIf { d ->
				d.contains("<iframe", ignoreCase = true) ||
					d.contains("src=", ignoreCase = true) ||
					d.trimStart().startsWith("http") ||
					d.trimStart().startsWith("//")
			}
		}.getOrNull()
	}

	public fun isDirectMediaUrl(url: String): Boolean {
		val lower = url.lowercase().substringBefore('?').substringBefore('#')
		return lower.endsWith(".m3u8") || lower.endsWith(".mpd") || lower.endsWith(".mp4") ||
			lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".ts")
	}

	public fun isAdOrTrackerUrl(url: String): Boolean {
		val lower = url.lowercase()
		return SKIP_AD_SUBSTRINGS.any { lower.contains(it) }
	}

	private fun isLikelyEmbedHost(url: String): Boolean {
		val lower = url.lowercase()
		return listOf(
			"embed", "player", "dailymotion", "ok.ru", "odysee", "rumble", "dood",
			"streamtape", "vidhide", "mixdrop", "mp4upload", "streamwish", "voe.",
			"filemoon", "luluvdo", "vidmoly", "sibnet", "mega.nz", "megacloud",
			"vidcloud", "rabbitstream", "kwik", "sendvid", "yourupload",
			"vk.com/video", "drive.google.com", "vidstreaming", "streamlare",
		).any { lower.contains(it) }
	}

	private fun normalizeUrl(raw: String, baseUrl: String): String? {
		val cleaned = raw.trim()
			.replace("\\/", "/")
			.replace("&amp;", "&")
		if (cleaned.isEmpty() || cleaned.startsWith("javascript:") || cleaned.startsWith("data:") || cleaned.startsWith("#")) {
			return null
		}
		return when {
			cleaned.startsWith("http://") || cleaned.startsWith("https://") -> cleaned
			cleaned.startsWith("//") -> "https:$cleaned"
			else -> runCatching { URI(baseUrl).resolve(cleaned).toString() }.getOrNull()
		}
	}

	private fun extractOrigin(url: String): String? = runCatching {
		val uri = URI(url)
		if (uri.scheme != null && uri.host != null) "${uri.scheme}://${uri.host}" else null
	}.getOrNull()

	public fun formatHostLabel(url: String): String {
		val lower = url.lowercase()
		val host = when {
			lower.contains("dailymotion") -> "Dailymotion"
			lower.contains("ok.ru") || lower.contains("odnoklassniki") -> "Ok.ru"
			lower.contains("odysee") -> "Odysee"
			lower.contains("dtube") || lower.contains("d.tube") -> "Dtube"
			lower.contains("rumble") -> "Rumble"
			lower.contains("mega.nz") -> "Mega"
			lower.contains("dood") || lower.contains("my3cloud") -> "DoodStream"
			lower.contains("streamtape") -> "StreamTape"
			lower.contains("vidhide") -> "VidHide"
			lower.contains("mixdrop") -> "MixDrop"
			lower.contains("mp4upload") -> "MP4Upload"
			lower.contains("streamwish") -> "StreamWish"
			lower.contains("filemoon") -> "FileMoon"
			lower.contains("vidmoly") -> "VidMoly"
			lower.contains("sibnet") -> "Sibnet"
			lower.contains("voe.") -> "VOE"
			lower.contains("megacloud") -> "MegaCloud"
			lower.contains("vidcloud") -> "VidCloud"
			lower.contains("rabbitstream") -> "RabbitStream"
			lower.contains("kwik") -> "Kwik"
			lower.contains("sendvid") -> "SendVid"
			lower.contains("yourupload") -> "YourUpload"
			lower.contains("vk.com/video") -> "VK Video"
			lower.contains("drive.google.com") -> "Google Drive"
			lower.contains("streamlare") -> "Streamlare"
			lower.contains("vidstreaming") -> "VidStreaming"
			else -> runCatching {
				URI(url).host?.removePrefix("www.")?.substringBefore('.')
					?.replaceFirstChar { it.uppercase() }
			}.getOrNull().orEmpty().ifBlank { "Stream" }
		}
		val lang = when {
			lower.contains("eng") -> "English"
			lower.contains("indo") -> "Indonesia"
			lower.contains("dub") -> "Dub"
			lower.contains("sub") -> "Sub"
			else -> null
		}
		return if (lang != null) "$host ($lang)" else host
	}
}
