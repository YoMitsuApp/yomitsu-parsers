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

		fun isGenericLabel(lbl: String?): Boolean {
			val l = lbl?.trim()?.lowercase().orEmpty()
			return l.isEmpty() || l.endsWith("mirror") ||
				l in setOf("player", "video", "video player", "embed", "stream", "iframe", "play", "watch", "default")
		}

		fun record(rawUrl: String, label: String?) {
			val normalized = normalizeUrl(rawUrl, pageUrl) ?: return
			if (isAdOrTrackerUrl(normalized) || normalized.endsWith("video=")) return
			val isDirect = isDirectMediaUrl(normalized)
			val rawClean = label?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
			val cleanedLabel = if (isGenericLabel(rawClean)) formatHostLabel(normalized) else rawClean!!
			val existing = streams[normalized]
			if (existing == null || (!isGenericLabel(rawClean) && isGenericLabel(existing.label))) {
				streams[normalized] = ExtractedStream(
					url = normalized,
					label = cleanedLabel,
					isDirectMedia = isDirect,
					headers = headers,
				)
			}
		}

		// 1. Server tabs, buttons & links carrying real human-readable server names FIRST
		doc.select(
			".server-item, .server-list a, .server-list button, .servers-list a, .servers-list button, " +
				".mirror a, .mirror button, ul.list-server li a, ul.server li, .linkserver, " +
				"[data-player-name], [data-server-name], [data-label]",
		).forEach { el ->
			val label = el.attr("data-player-name")
				.ifBlank { el.attr("data-server-name") }
				.ifBlank { el.attr("data-label") }
				.ifBlank { el.attr("data-name") }
				.ifBlank { el.attr("title") }
				.ifBlank { el.text().take(48) }
				.trim()
				.takeIf { it.isNotEmpty() }
			listOf("data-video", "data-embed", "data-src", "data-play", "data-player", "data-url", "data-link", "href")
				.forEach { attr ->
					val v = el.attr(attr).trim()
					if (v.isEmpty() || v.startsWith("#") || v.startsWith("javascript:")) return@forEach
					decodeMaybeBase64(v)?.let { decoded ->
						val matched = SRC_ATTR_REGEX.findAll(decoded).toList()
						if (matched.isNotEmpty()) {
							matched.forEach { m -> record(m.groupValues[1], label) }
						} else if (decoded.trim().startsWith("http") || decoded.trim().startsWith("//")) {
							record(decoded.trim(), label)
						}
					} ?: record(v, label)
				}
		}

		// 2. Direct iframe embeds & data attributes
		doc.select("iframe[src], iframe[data-src], [data-video], [data-embed], [data-play], [data-player], [data-url]")
			.forEach { el ->
				val label = el.attr("data-player-name")
					.ifBlank { el.attr("data-server-name") }
					.ifBlank { el.attr("title") }
					.ifBlank { el.attr("data-name") }
					.ifBlank { el.attr("data-server") }
					.ifBlank { el.attr("aria-label") }
					.ifBlank { el.text().take(36) }
					.trim()
					.takeIf { it.isNotEmpty() }
				listOf("src", "data-src", "data-video", "data-embed", "data-play", "data-player", "data-url").forEach { attr ->
					val v = el.attr(attr).trim()
					if (v.isNotEmpty()) {
						decodeMaybeBase64(v)?.let { decoded ->
							val matched = SRC_ATTR_REGEX.findAll(decoded).toList()
							if (matched.isNotEmpty()) {
								matched.forEach { m -> record(m.groupValues[1], label) }
							} else if (decoded.startsWith("http") || decoded.startsWith("//")) {
								record(decoded, label)
							}
						} ?: record(v, label)
					}
				}
			}

		// 2. Base64 or direct <option value="..."> mirrors (AnimeShinobi / Donghua / WP themes)
		doc.select("select.mirror option[value], select option[value]").forEach { opt ->
			val rawVal = opt.attr("value").trim()
			if (rawVal.isEmpty()) return@forEach
			val optLabel = opt.text().replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }
			if (rawVal.startsWith("http") || rawVal.startsWith("//")) {
				record(rawVal, optLabel)
			} else {
				val decoded = decodeMaybeBase64(rawVal)
				if (!decoded.isNullOrBlank()) {
					var foundAny = false
					SRC_ATTR_REGEX.findAll(decoded).forEach { m ->
						foundAny = true
						record(m.groupValues[1], optLabel)
					}
					if (!foundAny && (decoded.trim().startsWith("http") || decoded.trim().startsWith("//"))) {
						record(decoded.trim(), optLabel)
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

		// 4. Inline JS configs (JWPlayer / ArtPlayer / Plyr) & raw direct media URLs
		val scriptsText = buildString {
			doc.select("script").forEach { script ->
				val data = script.data()
				if (data.isNotBlank()) {
					append(data)
					append('\n')
				}
			}
		}
		if (scriptsText.isNotEmpty()) {
			PLAYER_CONFIG_REGEX.findAll(scriptsText).forEach { m -> record(m.groupValues[1], null) }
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
		val out = linkedMapOf<String, ExtractedStream>()
		PLAYER_CONFIG_REGEX.findAll(html).forEach { m ->
			val normalized = normalizeUrl(m.groupValues[1], embedUrl) ?: return@forEach
			if (!isAdOrTrackerUrl(normalized)) {
				out.putIfAbsent(
					normalized,
					ExtractedStream(normalized, parentLabel ?: formatHostLabel(normalized), true, headers),
				)
			}
		}
		DIRECT_MEDIA_REGEX.findAll(html).forEach { m ->
			val normalized = normalizeUrl(m.value, embedUrl) ?: return@forEach
			if (!isAdOrTrackerUrl(normalized)) {
				out.putIfAbsent(
					normalized,
					ExtractedStream(normalized, parentLabel ?: formatHostLabel(normalized), true, headers),
				)
			}
		}
		return out.values.toList()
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
			"filemoon", "luluvdo", "vidmoly", "sibnet", "mega.nz",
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
