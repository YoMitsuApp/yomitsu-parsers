package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.core.NovelChapterCleaner
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities

/**
 * Result of extracting a Qidian chapter across SSR (`vite-plugin-ssr_pageContext`), desktop hydrated
 * JSON (`g_data` / `__INITIAL_STATE__`), and rendered DOM selectors (`#j_chapterBox` /
 * `.main-text-wrap` / `main.content p > span.content-text`).
 */
public data class ParsedQidianChapter(
	public val title: String?,
	public val paragraphs: List<String>,
	public val html: String,
	public val isVipLocked: Boolean,
	public val authorNote: String? = null,
	public val needsWebViewHydration: Boolean = false,
)

/**
 * Pure-JVM extractor for Qidian chapter pages (`m.qidian.com` & `www.qidian.com`).
 *
 * Respects paid VIP paywalls strictly — marks chapters as VIP preview only when Qidian's server
 * enforces a paid paywall (`vipStatus == 1 && isBuy == 0`, `cES == 2`, or `.vip-limit-wrap`).
 */
public object QidianChapterExtractor {

	public const val VIP_NOTICE_MARKER: String =
		"[VIP Chapter: Showing all available free preview text. Log in or subscribe on Qidian to read the full chapter.]"

	private val G_DATA_REGEX = Regex("""(?:var|let|const|window\.)?\s*g_data\s*=\s*(\{[\s\S]*?\})\s*;""")
	private val INITIAL_STATE_REGEX = Regex("""window\.__INITIAL_STATE__\s*=\s*(\{[\s\S]*?\})\s*;""")

	public fun extractFromHtml(rawHtml: String, pageUrl: String = ""): ParsedQidianChapter {
		if (rawHtml.isBlank()) {
			return ParsedQidianChapter(
				title = null,
				paragraphs = emptyList(),
				html = "",
				isVipLocked = false,
				needsWebViewHydration = true,
			)
		}
		val doc = Jsoup.parse(rawHtml, pageUrl)
		val domVip = doc.selectFirst(".vip-limit-wrap, .j_subscribeBtn, #j_buyChapterBtn, .buy-chapter-btn") != null

		// 1. Mobile SSR `vite-plugin-ssr_pageContext` JSON payload
		parseSsrChapterJson(doc)?.let { chapterInfo ->
			extractFromChapterJson(chapterInfo, domVip)?.let { return it }
		}

		// 2. Desktop hydrated `g_data` / `window.__INITIAL_STATE__` JSON payload
		for (script in doc.select("script")) {
			val data = script.data()
			if (data.length < 40) continue
			if (data.contains("g_data")) {
				G_DATA_REGEX.find(data)?.groupValues?.getOrNull(1)?.let { jsonStr ->
					runCatching { JSONObject(jsonStr) }.getOrNull()?.let { root ->
						val chObj = findChapterInfoObject(root)
						if (chObj != null) {
							extractFromChapterJson(chObj, domVip)?.let { return it }
						}
					}
				}
			}
			if (data.contains("__INITIAL_STATE__")) {
				INITIAL_STATE_REGEX.find(data)?.groupValues?.getOrNull(1)?.let { jsonStr ->
					runCatching { JSONObject(jsonStr) }.getOrNull()?.let { root ->
						val chObj = findChapterInfoObject(root)
						if (chObj != null) {
							extractFromChapterJson(chObj, domVip)?.let { return it }
						}
					}
				}
			}
		}

		// 3. Desktop & post-captcha hydrated DOM (`#j_chapterBox`, `.main-text-wrap`, `main.content p > span.content-text`)
		val spanEls = doc.select("main.content p > span.content-text, #j_chapterBox p > span.content-text, .main-text-wrap p > span.content-text")
		val pEls = when {
			spanEls.isNotEmpty() -> spanEls
			else -> doc.select("#j_chapterBox .read-content p, .main-text-wrap .read-content p, #j_chapterBox p, .main-text-wrap p, main.content p, .read-content p, .chapter-content p")
		}
		val domParagraphs = pEls
			.map { el -> el.text().replace('\u3000', ' ').trim() }
			.filter { text ->
				text.isNotEmpty() &&
					!text.startsWith("本章未完") &&
					!text.equals("举报", ignoreCase = true)
			}
		if (domParagraphs.isNotEmpty()) {
			val title = doc.selectFirst("h1.title, h1.j_chapterName, .text-head h3, h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
			val html = buildChapterHtml(title, domParagraphs, domVip, authorNote = null)
			val totalChars = domParagraphs.sumOf { it.length }
			val looksTruncated = !domVip && (domParagraphs.size < 4 || totalChars < 600)
			return ParsedQidianChapter(
				title = title,
				paragraphs = domParagraphs,
				html = html,
				isVipLocked = domVip,
				needsWebViewHydration = looksTruncated,
			)
		}

		return ParsedQidianChapter(
			title = doc.selectFirst("h1.title, h1")?.text()?.trim()?.takeIf { it.isNotEmpty() },
			paragraphs = emptyList(),
			html = "",
			isVipLocked = domVip,
			needsWebViewHydration = !domVip,
		)
	}

	private fun parseSsrChapterJson(doc: Document): JSONObject? {
		val ssr = doc.selectFirst("script#vite-plugin-ssr_pageContext")?.data()
		if (ssr.isNullOrBlank()) return null
		val root = runCatching { JSONObject(ssr) }.getOrNull() ?: return null
		return findChapterInfoObject(root)
	}

	private fun findChapterInfoObject(root: JSONObject): JSONObject? {
		val candidates = listOfNotNull(
			root.optJSONObject("pageContext")?.optJSONObject("pageProps")?.optJSONObject("pageData")?.optJSONObject("chapterInfo"),
			root.optJSONObject("pageContext")?.optJSONObject("pageProps")?.optJSONObject("pageData")?.optJSONObject("chapterData"),
			root.optJSONObject("pageContext")?.optJSONObject("pageProps")?.optJSONObject("pageData")?.optJSONObject("chapter"),
			root.optJSONObject("pageData")?.optJSONObject("chapterInfo"),
			root.optJSONObject("chapterInfo"),
			root.optJSONObject("chapter"),
			root.optJSONObject("data")?.optJSONObject("chapterInfo"),
			root.optJSONObject("pageContext")?.optJSONObject("pageProps")?.optJSONObject("data")?.optJSONObject("chapterInfo"),
		)
		return candidates.firstOrNull { obj ->
			obj.has("content") || obj.has("contents") || obj.has("chapterName") || obj.has("cN")
		}
	}

	private fun extractFromChapterJson(chapterInfo: JSONObject, domVip: Boolean): ParsedQidianChapter? {
		val title = chapterInfo.optString("chapterName")
			.ifBlank { chapterInfo.optString("cN") }
			.ifBlank { chapterInfo.optString("title") }
			.trim()
			.takeIf { it.isNotEmpty() }

		val vipStatus = chapterInfo.optInt("vipStatus", if (chapterInfo.optBoolean("isVip", false)) 1 else 0)
		val isBuy = chapterInfo.optInt("isBuy", if (chapterInfo.optBoolean("bought", false)) 1 else 0)
		val limitFree = chapterInfo.optInt("limitFree", 0)
		val ces = chapterInfo.optInt("cES", 0)
		val isVipLocked = domVip || (vipStatus == 1 && isBuy == 0 && limitFree == 0) || (ces == 2 && isBuy == 0)

		val paragraphs = mutableListOf<String>()
		val rawContent = chapterInfo.optString("content").trim()
			.ifBlank { chapterInfo.optString("previewContent").trim() }
			.ifBlank { chapterInfo.optString("freeContent").trim() }
		if (rawContent.isNotEmpty() && rawContent != "null") {
			val body = Jsoup.parseBodyFragment(rawContent).body()
			val pList = body.select("p").map { it.text().replace('\u3000', ' ').trim() }.filter { it.isNotEmpty() }
			if (pList.isNotEmpty()) {
				paragraphs.addAll(pList)
			} else {
				rawContent.split(Regex("""\r?\n+|<br\s*/?>""", RegexOption.IGNORE_CASE))
					.map { Jsoup.parseBodyFragment(it).text().replace('\u3000', ' ').trim() }
					.filter { it.isNotEmpty() }
					.let(paragraphs::addAll)
			}
		}
		if (paragraphs.isEmpty()) {
			val contentsArr: JSONArray? = chapterInfo.optJSONArray("contents")
				?: chapterInfo.optJSONArray("paragraphs")
				?: chapterInfo.optJSONArray("previewParagraphs")
			if (contentsArr != null) {
				for (i in 0 until contentsArr.length()) {
					val item = contentsArr.opt(i)
					val line = when (item) {
						is String -> item
						is JSONObject -> item.optString("c").ifBlank { item.optString("content") }.ifBlank { item.optString("text") }
						else -> ""
					}.replace('\u3000', ' ').trim()
					if (line.isNotEmpty()) paragraphs += line
				}
			}
		}
		// Never discard visible preview paragraphs when a VIP chapter carries free text above the paywall.
		if (isVipLocked && paragraphs.isEmpty() && domVip) return null
		if (paragraphs.isEmpty()) return null

		val authorNote = chapterInfo.optString("authorSay").trim().takeIf { it.isNotEmpty() && it != "null" }
		val totalChars = paragraphs.sumOf { it.length }
		val looksTruncated = !isVipLocked && (paragraphs.size < 4 || totalChars < 600)
		return ParsedQidianChapter(
			title = title,
			paragraphs = paragraphs,
			html = buildChapterHtml(title, paragraphs, isVipLocked, authorNote),
			isVipLocked = isVipLocked,
			authorNote = authorNote,
			needsWebViewHydration = looksTruncated,
		)
	}

	private fun buildChapterHtml(
		title: String?,
		paragraphs: List<String>,
		isVipLocked: Boolean,
		authorNote: String?,
	): String = buildString {
		if (!title.isNullOrEmpty()) {
			append("<h2>").append(Entities.escape(title)).append("</h2>\n")
		}
		append(NovelChapterCleaner.plainTextToHtml(paragraphs.joinToString("\n\n")))
		if (isVipLocked) {
			append("\n\n<hr/>\n<p><em>").append(VIP_NOTICE_MARKER).append("</em></p>")
		}
		if (!authorNote.isNullOrEmpty()) {
			append("\n<hr/>\n<p><strong>Author Note:</strong> ")
			append(Entities.escape(authorNote))
			append("</p>")
		}
	}
}
