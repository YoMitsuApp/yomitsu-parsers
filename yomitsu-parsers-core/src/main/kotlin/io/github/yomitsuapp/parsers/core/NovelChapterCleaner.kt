package io.github.yomitsuapp.parsers.core

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Contract for panel novel chapter extractors that produce clean, ad-free chapter HTML.
 */
public interface NovelChapterParser {
	public fun extractCleanChapterHtml(doc: Document, baseUrl: String): String
}

/**
 * Cleans web novel chapter DOMs by removing scripts, ads, hidden decoy nodes,
 * navigation widgets, invisible zero-width watermarks, and aggregator copy-bait lines.
 */
public object NovelChapterCleaner {

	private const val REMOVE_SELECTORS =
		"script, style, iframe, ins, noscript, svg, form, button, audio, video, " +
			".ads, .adsbygoogle, .ad-container, .ad-slot, .advert, .chapter-nav, " +
			".nav-links, .sharedaddy, .jp-relatedposts, .code-block, .notice, " +
			"[aria-hidden=true], [hidden], .hidden, .sr-only, .screen-reader-text, " +
			"[data-cf-beacon], .author-note-promo, .support-banner, .donate-box"

	private val HIDDEN_STYLE_REGEX = Regex(
		"""(?:display\s*:\s*none|visibility\s*:\s*hidden|opacity\s*:\s*0(?:\.0+)?(?:\s*;|\s*$)|font-size\s*:\s*0(?:px|em|rem|%)?(?:\s*;|\s*$)|color\s*:\s*transparent|text-indent\s*:\s*-\d{3,}|left\s*:\s*-\d{3,})""",
		RegexOption.IGNORE_CASE,
	)
	private fun isInvisibleChar(c: Char): Boolean =
		c in '\u200B'..'\u200F' || c in '\u202A'..'\u202E' || c == '\u2060' || c == '\uFEFF'

	private fun stripInvisible(input: String): String {
		if (input.none(::isInvisibleChar)) return input
		return buildString(input.length) {
			for (c in input) {
				if (!isInvisibleChar(c)) append(c)
			}
		}
	}
	private val WATERMARK_LINE_REGEX = Regex(
		"""^(?:read (?:this )?(?:novel|chapter) (?:at|on)|visit \S+ for (?:extra|more|latest) chapters|if you find any errors.*report|this chapter is (?:hosted|stolen|updated) (?:on|at)|please (?:bookmark|support) us (?:at|on)|follow current novels on|new novel chapters are published on|the most up-to-date novels are published on|source:\s*https?://|translator\s*:\s*https?://)""",
		RegexOption.IGNORE_CASE,
	)

	public fun cleanElementToHtml(source: Element, baseUrl: String): String {
		val root = source.clone()
		root.select(REMOVE_SELECTORS).remove()

		// Strip hidden anti-scraper decoy elements via inline styles
		root.select("[style]").forEach { el ->
			if (HIDDEN_STYLE_REGEX.containsMatchIn(el.attr("style"))) {
				el.remove()
			}
		}

		// Strip watermark / copy-bait boilerplate paragraphs
		root.select("p, div, span, small").forEach { el ->
			if (el.children().isEmpty()) {
				val cleaned = stripInvisible(el.text()).trim()
				if (cleaned.isEmpty() && el.tagName() == "p") {
					el.remove()
				} else if (cleaned.length <= 240 && WATERMARK_LINE_REGEX.containsMatchIn(cleaned)) {
					el.remove()
				}
			}
		}

		// Strip zero-width characters from remaining text nodes
		for (el in root.getAllElements()) {
			for (node in el.textNodes()) {
				val text = node.wholeText
				val stripped = stripInvisible(text)
				if (stripped != text) node.text(stripped)
			}
		}

		// Resolve lazy image URLs & anchor links against chapter URL
		for (img in root.select("img")) {
			val lazy = img.attr("data-src").ifBlank { img.attr("data-lazy-src") }.trim()
			val src = img.attr("src").trim()
			val chosen = lazy.ifBlank { src }
			if (chosen.isNotEmpty()) {
				resolveUrl(chosen, baseUrl)?.let { img.attr("src", it) }
			}
			img.removeAttr("data-src")
			img.removeAttr("data-lazy-src")
		}
		for (a in root.select("a[href]")) {
			resolveUrl(a.attr("href").trim(), baseUrl)?.let { a.attr("href", it) }
		}

		val inner = stripInvisible(root.html()).trim()
		if (inner.contains("<p", ignoreCase = true) || inner.contains("<br", ignoreCase = true)) {
			return inner
		}
		return plainTextToHtml(root.text())
	}

	public fun plainTextToHtml(text: String): String {
		val normalized = stripInvisible(text)
			.replace("\r\n", "\n")
			.replace('\r', '\n')
			.trim()
		if (normalized.isEmpty()) return ""
		return normalized.split(Regex("\\n[ \\t]*\\n+"))
			.map { it.trim() }
			.filter { it.isNotEmpty() && !WATERMARK_LINE_REGEX.containsMatchIn(it) }
			.joinToString("\n") { p ->
				"<p>" + escapeHtml(p).replace("\n", "<br>") + "</p>"
			}
	}

	private fun resolveUrl(raw: String, baseUrl: String): String? {
		if (raw.isEmpty() || raw.startsWith("#") || raw.startsWith("data:") || raw.startsWith("javascript:")) {
			return null
		}
		return runCatching { URI(baseUrl).resolve(raw).toString() }.getOrNull()
	}

	private fun escapeHtml(text: String): String = buildString(text.length + 16) {
		for (c in text) {
			when (c) {
				'&' -> append("&amp;")
				'<' -> append("&lt;")
				'>' -> append("&gt;")
				'"' -> append("&quot;")
				'\'' -> append("&#39;")
				else -> append(c)
			}
		}
	}
}
