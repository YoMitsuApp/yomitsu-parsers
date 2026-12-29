package io.github.yomitsuapp.parsers.core

import org.jsoup.nodes.Document
import java.net.URI

public data class ExtractedDownloadLink(
	val url: String,
	val label: String,
	val quality: String? = null,
	val host: String? = null,
)

/**
 * Extracts direct episode/chapter download mirrors for the Watch Screen Download Pill.
 */
public object DownloadLinkExtractor {

	private const val DOWNLOAD_SELECTOR =
		".soraurlx a[href], .soraddlx a[href], .dlbox a[href], .download a[href], .mctnx a[href], " +
			".downloads a[href], .entry-content table a[href], " +
			"a[href*=\"download\"], a[href*=\"mediafire\"], a[href*=\"mega.nz\"], " +
			"a[href*=\"pixeldrain\"], a[href*=\"gofile\"], a[href*=\"drive.google\"], " +
			"a[href*=\"terabox\"], a[href*=\"krakenfiles\"], a[href*=\"1fichier\"], " +
			"a[href*=\"buzzheavier\"], a[href*=\"send.now\"]"

	private val QUALITY_REGEX = Regex("""\b(2160p|4K|1080p|720p|480p|360p)\b""", RegexOption.IGNORE_CASE)
	private val SKIP_HOSTS = listOf(
		"facebook.com", "twitter.com", "x.com", "whatsapp", "t.me/share",
		"pinterest", "instagram.com", "youtube.com/share", "discord.gg", "wp-login",
	)

	public fun extractDownloads(
		doc: Document,
		baseUrl: String,
		maxLinks: Int = 20,
	): List<ExtractedDownloadLink> {
		val found = linkedMapOf<String, ExtractedDownloadLink>()
		for (a in doc.select(DOWNLOAD_SELECTOR)) {
			val rawHref = a.attr("href").trim()
			if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) continue
			val abs = when {
				rawHref.startsWith("http://") || rawHref.startsWith("https://") -> rawHref
				rawHref.startsWith("//") -> "https:$rawHref"
				else -> runCatching { URI(baseUrl).resolve(rawHref).toString() }.getOrNull() ?: continue
			}
			val lower = abs.lowercase()
			if (SKIP_HOSTS.any { lower.contains(it) }) continue
			if (found.containsKey(abs)) continue

			val linkText = a.text().replace(Regex("\\s+"), " ").trim()
			val contextText = listOfNotNull(
				linkText,
				a.parent()?.ownText(),
				a.parent()?.selectFirst("strong, b, .res")?.text(),
			).joinToString(" ")
			val quality = QUALITY_REGEX.find(contextText)?.groupValues?.getOrNull(1)?.uppercase()
			val host = detectHost(abs)
			val label = buildString {
				append(linkText.ifBlank { host })
				if (quality != null && !linkText.contains(quality, ignoreCase = true)) {
					append(" • ").append(quality)
				}
			}
			found[abs] = ExtractedDownloadLink(
				url = abs,
				label = label,
				quality = quality,
				host = host,
			)
			if (found.size >= maxLinks) break
		}
		return found.values.toList()
	}

	private fun detectHost(url: String): String {
		val lower = url.lowercase()
		return when {
			lower.contains("mediafire") -> "MediaFire"
			lower.contains("mega.nz") -> "MEGA"
			lower.contains("pixeldrain") -> "Pixeldrain"
			lower.contains("gofile") -> "GoFile"
			lower.contains("drive.google") -> "Google Drive"
			lower.contains("terabox") -> "TeraBox"
			lower.contains("krakenfiles") -> "KrakenFiles"
			lower.contains("1fichier") -> "1Fichier"
			lower.contains("buzzheavier") -> "Buzzheavier"
			lower.contains("send.now") -> "Send.now"
			else -> runCatching {
				URI(url).host?.removePrefix("www.")?.substringBefore('.')
					?.replaceFirstChar { it.uppercase() }
			}.getOrNull().orEmpty().ifBlank { "Download" }
		}
	}
}
