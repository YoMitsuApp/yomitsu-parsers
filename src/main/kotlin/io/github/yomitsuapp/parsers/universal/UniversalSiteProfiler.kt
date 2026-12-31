package io.github.yomitsuapp.parsers.universal

import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.registry.StreamingEngineType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

public enum class ProfileStage {
	PROFILING,
	AI_INFERRING,
	NEEDS_VERIFICATION,
	READY,
	FAILED,
}

public data class SiteProfileResult(
	public val stage: ProfileStage,
	public val rule: LegadoSourceRule? = null,
	public val message: String = "",
	public val sampleCount: Int = 0,
	public val episodeCount: Int = 0,
)

/**
 * **Bot 1 (`UniversalSiteProfiler`)** — lightweight background site analyzer inspired by `Tsuki`,
 * `Kototoro`, and `Legado` / `book-source-creator-skill`.
 *
 * - Runs bounded with [Semaphore]`(2)` on `Dispatchers.IO`.
 * - Probes homepage, pagination (`?page=2`, `/page/2/`), search, and one sample series page.
 * - Uses heuristic scoring first; if confidence is below [AI_CONFIDENCE_THRESHOLD] and an optional
 *   AI callback is configured, sends a compact stripped DOM skeleton (`<= 4 KB`, Crawl4AI-style)
 *   once to infer `Legado`-style JSON rules.
 * - Never attempts to solve, click, or bypass CAPTCHAs or anti-bot gates: if a challenge page is
 *   detected, returns [ProfileStage.NEEDS_VERIFICATION] so the user can open the site in the
 *   built-in browser manually.
 */
public class UniversalSiteProfiler(
	private val httpClient: OkHttpClient = defaultHttpClient,
	private val userAgent: String = DEFAULT_UA,
	private val pageFetcher: (suspend (String) -> String?)? = null,
	private val aiRuleInferencer: (suspend (baseUrl: String, domain: MediaDomain, domSkeleton: String) -> String?)? = null,
) {

	public suspend fun profile(
		rawUrl: String,
		mediaDomain: MediaDomain,
		displayName: String? = null,
		isNsfw: Boolean = false,
		onStage: (ProfileStage, String) -> Unit = { _, _ -> },
	): SiteProfileResult = withContext(Dispatchers.IO) {
		val normalizedUrl = normalizeBaseUrl(rawUrl)
			?: return@withContext SiteProfileResult(ProfileStage.FAILED, message = "Enter a valid http(s) website URL.")
		val host = runCatching { URI(normalizedUrl).host.orEmpty() }.getOrDefault("")
		val safeName = displayName?.trim()?.takeIf { it.isNotEmpty() }
			?: host.removePrefix("www.").substringBefore('.').replaceFirstChar { it.uppercase() }

		profileSemaphore.withPermit {
			onStage(ProfileStage.PROFILING, "Analyzing site structure...")
			val homeOutcome = fetchHtml(normalizedUrl)
			if (homeOutcome.isChallenge) {
				return@withPermit SiteProfileResult(
					stage = ProfileStage.NEEDS_VERIFICATION,
					message = "Verification required — open in Built-in Browser and tap Retry.",
				)
			}
			var homeHtml = homeOutcome.html
			if (homeHtml.isNullOrBlank()) {
				return@withPermit SiteProfileResult(
					stage = ProfileStage.FAILED,
					message = homeOutcome.error ?: "Could not reach $normalizedUrl.",
				)
			}

			var homeDoc = Jsoup.parse(homeHtml, normalizedUrl)
			var bestCard = pickBestCardRule(homeDoc)

			// If static HTML yields < 3 valid series cards (common for SPA/Next.js/client-hydrated sites),
			// invoke the optional offscreen WebView renderer to obtain the hydrated DOM before giving up.
			if (bestCard.count < 3 && pageFetcher != null && !homeOutcome.fromPageFetcher) {
				onStage(ProfileStage.PROFILING, "Rendering page scripts...")
				val renderedHtml = runCatching { pageFetcher.invoke(normalizedUrl) }.getOrNull()
				if (!renderedHtml.isNullOrBlank()) {
					if (looksLikeChallenge(renderedHtml)) {
						return@withPermit SiteProfileResult(
							stage = ProfileStage.NEEDS_VERIFICATION,
							message = "Verification required — open in Built-in Browser and tap Retry.",
						)
					}
					val renderedDoc = Jsoup.parse(renderedHtml, normalizedUrl)
					val renderedBest = pickBestCardRule(renderedDoc)
					if (renderedBest.count > bestCard.count) {
						homeHtml = renderedHtml
						homeDoc = renderedDoc
						bestCard = renderedBest
					}
				}
			}
			val catalogTemplate = detectPaginationTemplate(normalizedUrl, bestCard.selector)
			val searchTemplate = detectSearchTemplate(normalizedUrl)

			var sampleEpisodes = 0
			var infoRule = LegadoInfoRule()
			var tocRule = LegadoTocRule()
			var contentRule = LegadoContentRule()
			var sampleSeriesHtml: String? = null

			val sampleHref = bestCard.sampleSeriesUrl?.takeIf { it.startsWith("http") }
			if (sampleHref != null) {
				val detailOutcome = fetchHtml(sampleHref)
				if (!detailOutcome.isChallenge && !detailOutcome.html.isNullOrBlank()) {
					sampleSeriesHtml = detailOutcome.html
					val detailDoc = Jsoup.parse(detailOutcome.html, sampleHref)
					val detectedToc = pickBestTocRule(detailDoc, mediaDomain)
					tocRule = detectedToc.rule
					sampleEpisodes = detectedToc.count
					infoRule = pickBestInfoRule(detailDoc)
					contentRule = pickBestContentRule(detailDoc, mediaDomain)
				}
			}

			val heuristicConfidence = computeConfidence(bestCard.count, sampleEpisodes, mediaDomain)
			val id = "CUSTOM_" + host.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_').take(48)
			var rule = LegadoSourceRule(
				id = id,
				bookSourceUrl = normalizedUrl,
				bookSourceName = safeName,
				mediaDomain = mediaDomain,
				isNsfw = isNsfw,
				catalogUrl = catalogTemplate,
				searchUrl = searchTemplate,
				ruleSearch = LegadoSearchRule(
					itemList = bestCard.selector,
					name = bestCard.titleSelector,
					itemUrl = bestCard.urlSelector,
					coverUrl = bestCard.coverSelector,
				),
				ruleBookInfo = infoRule,
				ruleToc = tocRule,
				ruleContent = contentRule,
				confidence = heuristicConfidence,
				engineHint = if (homeHtml.contains("doo_player_ajax") || homeHtml.contains("dooplay")) {
					StreamingEngineType.WORDPRESS_AJAX
				} else {
					StreamingEngineType.HTML_TEMPLATE
				},
			)

			// Optional single AI selector inference step using <= 4 KB stripped DOM skeleton
			if (heuristicConfidence < AI_CONFIDENCE_THRESHOLD && aiRuleInferencer != null) {
				onStage(ProfileStage.AI_INFERRING, "Refining selectors with AI...")
				val skeleton = buildCompactDomSkeleton(
					html = buildString {
						append(homeHtml.take(24_000))
						if (!sampleSeriesHtml.isNullOrBlank()) {
							append("\n<!-- DETAIL -->\n")
							append(sampleSeriesHtml.take(16_000))
						}
					},
					maxBytes = MAX_SKELETON_BYTES,
				)
				val aiJsonRaw = runCatching { aiRuleInferencer.invoke(normalizedUrl, mediaDomain, skeleton) }.getOrNull()
				val aiRule = parseAiRuleJson(aiJsonRaw, normalizedUrl, safeName, mediaDomain, isNsfw)
				if (aiRule != null) {
					rule = aiRule.copy(id = id, bookSourceUrl = normalizedUrl, bookSourceName = safeName, mediaDomain = mediaDomain, isNsfw = isNsfw, confidence = maxOf(heuristicConfidence, 0.65f))
				}
			}

			val stage = if (bestCard.count > 0 || rule.confidence >= 0.45f) ProfileStage.READY else ProfileStage.NEEDS_VERIFICATION
			val msg = when {
				stage == ProfileStage.READY && sampleEpisodes > 0 ->
					"Ready • ${bestCard.count} items, $sampleEpisodes ch/ep detected"
				stage == ProfileStage.READY ->
					"Ready • ${bestCard.count} items detected"
				else ->
					"Low confidence — use Fix Selectors or Open in Browser"
			}
			onStage(stage, msg)
			SiteProfileResult(
				stage = stage,
				rule = rule,
				message = msg,
				sampleCount = bestCard.count,
				episodeCount = sampleEpisodes,
			)
		}
	}

	private data class FetchOutcome(
		val html: String? = null,
		val isChallenge: Boolean = false,
		val error: String? = null,
		val fromPageFetcher: Boolean = false,
	)

	private suspend fun fetchHtml(url: String): FetchOutcome {
		val req = Request.Builder()
			.url(url)
			.header("User-Agent", userAgent)
			.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
			.header("Accept-Language", "en-US,en;q=0.9")
			.build()
		val direct = runCatching {
			httpClient.newCall(req).execute().use { resp ->
				val body = resp.body.string()
				val cf = (resp.code in setOf(403, 503) && (looksLikeChallenge(body) || body.length < 4096)) ||
					looksLikeChallenge(body)
				if (cf) {
					FetchOutcome(isChallenge = true, error = "HTTP ${resp.code}")
				} else if (resp.isSuccessful && body.isNotBlank()) {
					FetchOutcome(html = body)
				} else {
					FetchOutcome(error = "HTTP ${resp.code}")
				}
			}
		}.getOrElse { FetchOutcome(error = it.message ?: "Network error") }

		if (direct.html != null && !direct.isChallenge) return direct

		// Optional host-provided passive WebView JS render fallback (no captcha solving/bypassing;
		// reuses already-cleared CookieManager session cookies and aborts immediately if challenged).
		val wvHtml = pageFetcher?.let { fetcher -> runCatching { fetcher(url) }.getOrNull() }
		if (!wvHtml.isNullOrBlank()) {
			return if (looksLikeChallenge(wvHtml)) {
				FetchOutcome(isChallenge = true, fromPageFetcher = true)
			} else {
				FetchOutcome(html = wvHtml, fromPageFetcher = true)
			}
		}
		return direct
	}

	private data class CardCandidate(
		val selector: String,
		val titleSelector: String,
		val urlSelector: String,
		val coverSelector: String,
		val count: Int,
		val sampleSeriesUrl: String?,
	)

	private fun pickBestCardRule(doc: Document): CardCandidate {
		val candidates = listOf(
			CardCandidate("ul.mrm-arch__grid > li.mrm-ac", "h3.mrm-ac__title", "a[href]", "img", 0, null),
			CardCandidate(".page-item-detail", ".post-title h3, h3, h2", "a[href]", "img", 0, null),
			CardCandidate("article.anime-card, article.lazy-card", "h2, h3, img[alt]", "a[href]", "img", 0, null),
			CardCandidate("article.bs, .listupd article", ".tt, h2, h3", "a[href]", "img", 0, null),
			CardCandidate(".film_list-wrap .flw-item", ".film-name a, h3", "a[href]", "img", 0, null),
			CardCandidate("article.item.tvshows, article.item.movies, article.item", "h3, h2, .data h3", "a[href]", "img", 0, null),
			CardCandidate(".list.list-truyen .row, .list.list-novel .row", "h3, h2, .truyen-title", "a[href]", "img", 0, null),
			CardCandidate(".li-row", "h3, .tit a, a", "a[href]", "img", 0, null),
			CardCandidate("article", "h2, h3, .title, a", "a[href]", "img", 0, null),
			CardCandidate(".card, .item, .book-item, .novel-item, .manga-item", "h2, h3, .title, a", "a[href]", "img", 0, null),
		)
		var best: CardCandidate? = null
		var bestScore = -1
		for (c in candidates) {
			val els = runCatching { doc.select(c.selector) }.getOrNull().orEmpty()
			val valid = els.filter { el ->
				val a = el.selectFirst("a[href]") ?: return@filter false
				val href = a.attr("href").trim()
				href.isNotEmpty() && href != "/" && !href.startsWith("#") && !href.startsWith("javascript:")
			}
			if (valid.isEmpty()) continue
			val withImg = valid.count { it.selectFirst("img") != null }
			val score = valid.size.coerceAtMost(40) + (withImg * 2).coerceAtMost(40)
			if (score > bestScore) {
				bestScore = score
				val firstLink = valid.firstOrNull()?.selectFirst("a[href]")?.absUrl("href")?.takeIf { it.startsWith("http") }
				best = c.copy(count = valid.size, sampleSeriesUrl = firstLink)
			}
		}
		val structural = if ((best?.count ?: 0) < 3) detectRepeatingCardRule(doc) else null
		val winner = when {
			structural != null && (best == null || structural.count > best.count) -> structural
			else -> best
		}
		return winner ?: CardCandidate("article, .item", "h2, h3, .title, a", "a[href]", "img", 0, null)
	}

	/**
	 * Generic structural fallback detecting repeating sibling cards containing `(<a> + <img> + title)`
	 * when common WordPress/Madara/MangaStream/DooPlay selectors yield fewer than 3 valid cards.
	 */
	private fun detectRepeatingCardRule(doc: Document): CardCandidate? {
		var bestParentScore = -1
		var bestCandidate: CardCandidate? = null
		val excludedAncestors = setOf("header", "nav", "footer")
		for (parent in doc.select("div, ul, section, main")) {
			if (parent.parents().any { it.tagName().lowercase() in excludedAncestors }) continue
			val children = parent.children()
			if (children.size < 3) continue
			val grouped = children.groupBy { child ->
				val primaryClass = child.classNames()
					.firstOrNull { it.isNotBlank() && it.matches(Regex("[A-Za-z_-][A-Za-z0-9_-]*")) }
				child.tagName().lowercase() to primaryClass
			}
			for ((key, group) in grouped) {
				if (group.size < 3) continue
				val valid = group.filter { el ->
					val a = el.takeIf { it.tagName() == "a" && it.hasAttr("href") }
						?: el.selectFirst("a[href]")
						?: return@filter false
					val href = a.attr("href").trim()
					if (href.isEmpty() || href == "/" || href.startsWith("#") || href.startsWith("javascript:")) {
						return@filter false
					}
					val hasImg = el.selectFirst("img") != null
					val label = el.selectFirst("h1, h2, h3, h4, .title, .name")?.text()?.trim()
						?: a.attr("title").trim().ifBlank { null }
						?: el.selectFirst("img")?.attr("alt")?.trim().orEmpty()
							.ifBlank { el.text().trim() }
					hasImg && label.length >= 2
				}
				if (valid.size < 3) continue
				val (childTag, childClass) = key
				val parentClass = parent.classNames()
					.firstOrNull { it.isNotBlank() && it.matches(Regex("[A-Za-z_-][A-Za-z0-9_-]*")) }
				val childSel = if (!childClass.isNullOrBlank()) "$childTag.$childClass" else childTag
				val selector = when {
					parent.id().isNotBlank() && parent.id().matches(Regex("[A-Za-z_-][A-Za-z0-9_-]*")) ->
						"#${parent.id()} > $childSel"
					!parentClass.isNullOrBlank() ->
						"${parent.tagName().lowercase()}.$parentClass > $childSel"
					else -> childSel
				}
				val matchedCount = runCatching { doc.select(selector).size }.getOrDefault(0)
				val specificityPenalty = if (selector.startsWith("#") || selector.contains(">")) 6 else 0
				val score = valid.size.coerceAtMost(40) + specificityPenalty - if (matchedCount > valid.size * 3) 10 else 0
				if (score > bestParentScore) {
					bestParentScore = score
					val firstA = valid.firstOrNull()?.let { el ->
						el.takeIf { it.tagName() == "a" && it.hasAttr("href") } ?: el.selectFirst("a[href]")
					}
					val firstLink = firstA?.absUrl("href")?.takeIf { it.startsWith("http") }
					bestCandidate = CardCandidate(
						selector = selector,
						titleSelector = "h2, h3, h4, .title, .name, a[title], img[alt], a",
						urlSelector = "a[href]",
						coverSelector = "img",
						count = valid.size,
						sampleSeriesUrl = firstLink,
					)
				}
			}
		}
		return bestCandidate
	}

	private suspend fun detectPaginationTemplate(baseUrl: String, cardSelector: String): String {
		val probeTemplates = listOf(
			"/page/{page}/",
			"/?page={page}",
			"/browse?p={page}",
		)
		for (tpl in probeTemplates) {
			val probeUrl = baseUrl + tpl.replace("{page}", "2")
			val outcome = fetchHtml(probeUrl)
			if (!outcome.isChallenge && !outcome.html.isNullOrBlank()) {
				val doc = Jsoup.parse(outcome.html, probeUrl)
				val hits = runCatching { doc.select(cardSelector).size }.getOrDefault(0)
				if (hits >= 3) return tpl
			}
		}
		return "/"
	}

	private fun detectSearchTemplate(baseUrl: String): String {
		return "/?s={query}&page={page}"
	}

	private data class TocCandidate(val rule: LegadoTocRule, val count: Int)

	private fun pickBestTocRule(doc: Document, mediaDomain: MediaDomain): TocCandidate {
		val patterns = when (mediaDomain) {
			MediaDomain.ANIME, MediaDomain.DONGHUA, MediaDomain.DRAMA -> listOf(
				".eplister" to "li",
				"ul.episodios" to "li",
				".episodelist" to "li",
				".epsw-grid" to "a[href]",
				".episode-list" to "a[href]",
				".episodes" to "a[href]",
				"div.grid:has(a[href*=\"episode\"])" to "a[href]",
			)
			MediaDomain.NOVEL -> listOf(
				"#list-chapter" to "li",
				".chapter-list" to "li, a[href]",
				"ul.chapters" to "li",
				"#idData" to "li",
				".listing-chapters_wrap" to "li.wp-manga-chapter",
				".volume-wrap" to "li a[href]",
			)
			MediaDomain.COMIC -> listOf(
				".listing-chapters_wrap" to "li.wp-manga-chapter",
				"#chapterlist" to "li",
				".eplister" to "li",
				".chapter-list" to "li, a[href]",
				"ul.main.version-chap" to "li",
			)
		}
		for ((container, item) in patterns) {
			val box = runCatching { doc.select(container) }.getOrNull().orEmpty()
			val links = box.flatMap { it.select("a[href]") }
			if (links.isNotEmpty()) {
				return TocCandidate(
					rule = LegadoTocRule(
						container = container,
						chapterList = item,
						chapterName = ".epl-title, .episodiotitle, .epl-num, a, span",
						chapterUrl = "a[href]",
					),
					count = links.size,
				)
			}
		}
		return TocCandidate(LegadoTocRule(), 0)
	}

	private fun pickBestInfoRule(doc: Document): LegadoInfoRule {
		val intro = listOf(
			".description-summary .summary__content",
			"#info .wp-content p",
			".entry-content p",
			".synopsis",
			".desc",
			"[itemprop=description]",
		).firstOrNull { sel -> runCatching { doc.selectFirst(sel)?.text().orEmpty().length >= 20 }.getOrDefault(false) }
			?: ".description, .synopsis, [itemprop=description]"
		return LegadoInfoRule(intro = intro)
	}

	private fun pickBestContentRule(doc: Document, mediaDomain: MediaDomain): LegadoContentRule {
		val proseSel = listOf(
			"#chapter-content",
			"#chr-content",
			".reading-content",
			".chapter-content",
			"#article",
			"main article",
		).firstOrNull { sel -> runCatching { doc.selectFirst(sel) != null }.getOrDefault(false) }
			?: ".reading-content, #chapter-content, article, main"
		val imgSel = when (mediaDomain) {
			MediaDomain.COMIC -> ".reading-content img, .page-break img, #readerarea img, .chapter-content img, img"
			else -> ".reading-content img, article img"
		}
		return LegadoContentRule(content = proseSel, imageSelector = imgSel)
	}

	private fun computeConfidence(cardCount: Int, episodeCount: Int, mediaDomain: MediaDomain): Float {
		var score = 0f
		if (cardCount >= 10) score += 0.50f else if (cardCount >= 3) score += 0.35f else if (cardCount >= 1) score += 0.15f
		if (episodeCount >= 3) score += 0.35f else if (episodeCount >= 1) score += 0.20f
		if (mediaDomain == MediaDomain.NOVEL) score += 0.10f // Readability4J handles arbitrary prose cleanly
		return score.coerceIn(0f, 1f)
	}

	private fun parseAiRuleJson(
		raw: String?,
		baseUrl: String,
		displayName: String,
		mediaDomain: MediaDomain,
		isNsfw: Boolean,
	): LegadoSourceRule? {
		if (raw.isNullOrBlank()) return null
		val cleaned = raw.trim()
			.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
		val start = cleaned.indexOf('{')
		val end = cleaned.lastIndexOf('}')
		if (start < 0 || end <= start) return null
		return runCatching {
			val obj = JSONObject(cleaned.substring(start, end + 1))
			LegadoSourceRule.fromJson(obj, fallbackUrl = baseUrl, fallbackName = displayName, fallbackDomain = mediaDomain, isNsfw = isNsfw)
		}.getOrNull()
	}

	public companion object {
		public const val MAX_SKELETON_BYTES: Int = 4096
		public const val AI_CONFIDENCE_THRESHOLD: Float = 0.55f
		public const val DEFAULT_UA: String =
			"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

		private val profileSemaphore = Semaphore(2)
		private val defaultHttpClient: OkHttpClient by lazy {
			OkHttpClient.Builder()
				.connectTimeout(10, TimeUnit.SECONDS)
				.readTimeout(15, TimeUnit.SECONDS)
				.followRedirects(true)
				.build()
		}

		public fun normalizeBaseUrl(rawUrl: String): String? {
			var trimmed = rawUrl.trim()
			if (trimmed.isEmpty()) return null
			if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
				trimmed = "https://$trimmed"
			}
			val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
			val scheme = uri.scheme?.lowercase() ?: return null
			if (scheme != "http" && scheme != "https") return null
			val host = uri.host?.takeIf { it.isNotBlank() && it.contains('.') } ?: return null
			return "$scheme://$host"
		}

		public fun looksLikeChallenge(html: String): Boolean {
			val lower = html.lowercase()
			return lower.contains("cf-challenge") ||
				lower.contains("cf-turnstile") ||
				lower.contains("just a moment") ||
				lower.contains("attention required! | cloudflare") ||
				lower.contains("checking your browser") ||
				lower.contains("enable javascript and cookies") ||
				(lower.contains("enable javascript") && lower.length < 16_000)
		}

		/**
		 * Produces a compact Crawl4AI-style stripped DOM skeleton (`<= maxBytes` UTF-8 bytes)
		 * keeping structural tags, `id`, `class`, link presence, and brief text hints while dropping
		 * `<script>`, `<style>`, `<svg>`, `<noscript>`, comments, and long attributes.
		 */
		public fun buildCompactDomSkeleton(html: String, maxBytes: Int = MAX_SKELETON_BYTES): String {
			if (html.isBlank()) return ""
			val doc = Jsoup.parse(html)
			doc.select("script, style, svg, noscript, iframe, link, meta, path, footer, .ads, [class*=banner]").remove()
			val out = StringBuilder(maxBytes.coerceAtMost(4096))
			fun appendElement(el: Element, depth: Int) {
				if (depth > 6 || out.length >= maxBytes - 32) return
				val tag = el.tagName().lowercase()
				if (tag in setOf("br", "hr", "input", "button", "option")) return
				val idAttr = el.id().take(24)
				val clsAttr = el.classNames().take(3).joinToString(" ").take(48)
				val indent = "  ".repeat(depth)
				out.append(indent).append('<').append(tag)
				if (idAttr.isNotEmpty()) out.append(" id=\"").append(idAttr).append('"')
				if (clsAttr.isNotEmpty()) out.append(" class=\"").append(clsAttr).append('"')
				if (tag == "a" && el.hasAttr("href")) out.append(" href=\"").append(el.attr("href").take(40)).append('"')
				if (tag == "img") out.append(" src=\"...\"")
				val ownText = el.ownText().trim().replace(Regex("\\s+"), " ").take(36)
				if (ownText.isNotEmpty()) out.append('>').append(ownText).append("</").append(tag).append(">\n")
				else out.append(">\n")
				for (child in el.children().take(6)) {
					if (out.length >= maxBytes - 32) break
					appendElement(child, depth + 1)
				}
			}
			val root = doc.body() ?: doc
			for (child in root.children().take(12)) {
				if (out.length >= maxBytes - 32) break
				appendElement(child, 0)
			}
			val result = out.toString()
			val bytes = result.toByteArray(Charsets.UTF_8)
			return if (bytes.size <= maxBytes) {
				result
			} else {
				String(bytes, 0, maxBytes, Charsets.UTF_8)
			}
		}
	}
}
