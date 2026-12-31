package io.github.yomitsuapp.parsers.universal

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.core.DownloadLinkExtractor
import io.github.yomitsuapp.parsers.core.ExtractedStream
import io.github.yomitsuapp.parsers.core.NovelChapterCleaner
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.registry.ConfigurableParserMangaSource
import io.github.yomitsuapp.parsers.registry.ConfigurableStreamingParserBase
import io.github.yomitsuapp.parsers.util.attrAsAbsoluteUrlOrNull
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.htmlPageUrl
import io.github.yomitsuapp.parsers.util.mapChapters
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.textPages
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * **Bot 2 (`UniversalMediaParser`) + Bot 3 (Media & Stream Harvester)** — live [MangaParser]
 * supporting all 5 `MediaDomain`s from compact [LegadoSourceRule] configs:
 *
 * - `COMIC`: full-resolution image extraction (`data-src`, `data-lazy-src`, `data-original`, highest `srcset`, `src`)
 *   filtering out thumbnails, icons, logos, avatars, ads, and tiny placeholders.
 * - `NOVEL`: clean article prose extracted natively via Mozilla **`Readability4J`** with
 *   [NovelChapterCleaner] fallback.
 * - `ANIME` / `DONGHUA` / `DRAMA`: [StreamExtractor] (exact website server labels preserved) +
 *   [DownloadLinkExtractor] + optional host-provided headless WebView `.m3u8`/`.mpd`/`.mp4` sniffer hook.
 */
public class UniversalMediaParser(
	context: MangaLoaderContext,
	source: ConfigurableParserMangaSource,
	public val rule: LegadoSourceRule = UniversalRuleStore.find(source.name)
		?: LegadoSourceRule(
			id = source.name,
			bookSourceUrl = source.config.baseUrl,
			bookSourceName = source.title,
			mediaDomain = source.config.mediaDomain,
			isNsfw = source.isNsfw,
		),
) : ConfigurableStreamingParserBase(context, source, source.config) {

	private val detailsCache = ConcurrentHashMap<String, Manga>()

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val url = buildListUrl(page, filter)
		val doc = webClient.httpGet(url, getRequestHeaders()).parseHtml()
		return parseCards(doc, rule)
	}

	override suspend fun getDetails(manga: Manga): Manga {
		detailsCache[manga.url]?.let { return it }
		val absUrl = manga.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl, getRequestHeaders()).parseHtml()
		val title = selectFirstSafe(doc, rule.ruleBookInfo.name)?.text()?.trim()?.nullIfEmpty() ?: manga.title
		val authors = selectSafe(doc, rule.ruleBookInfo.author)
			.mapNotNull { it.text().trim().nullIfEmpty() }
			.toSet()
			.ifEmpty { manga.authors }
		val desc = selectFirstSafe(doc, rule.ruleBookInfo.intro)?.text()?.trim()?.nullIfEmpty() ?: manga.description
		val cover = selectFirstSafe(doc, rule.ruleBookInfo.coverUrl)?.let { el ->
			if (el.tagName() == "meta") el.attr("content").trim().nullIfEmpty()?.let { resolveAbsUrl(absUrl, it) }
			else extractBestImageUrl(el, absUrl)
		} ?: manga.coverUrl
		val tags = selectSafe(doc, rule.ruleBookInfo.tags).mapNotNullTo(linkedSetOf()) { el ->
			val lbl = el.text().trim().nullIfEmpty() ?: return@mapNotNullTo null
			MangaTag(lbl, lbl.lowercase().replace(' ', '-'), source)
		}.ifEmpty { manga.tags }

		val chapters = parseChapters(doc, rule).ifEmpty {
			if (rule.mediaDomain in VIDEO_DOMAINS) {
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
			} else {
				emptyList()
			}
		}

		return manga.copy(
			title = title,
			authors = authors,
			description = desc,
			coverUrl = cover,
			tags = tags,
			contentRating = siteConfig.effectiveContentRating,
			chapters = chapters,
		).also { detailsCache[manga.url] = it }
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		if (rule.mediaDomain == MediaDomain.NOVEL) {
			return textPages(chapter, source)
		}
		val absUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(absUrl, getRequestHeaders()).parseHtml()
		return if (rule.mediaDomain == MediaDomain.COMIC) {
			extractComicPages(doc, absUrl, rule.ruleContent.imageSelector).map { imgUrl ->
				MangaPage(id = generateUid(imgUrl), url = imgUrl, preview = null, source = source)
			}
		} else {
			val streams = linkedMapOf<String, String>()
			StreamExtractor.extractStreams(doc, absUrl, originReferer = "${siteConfig.baseUrl}/").forEach { s ->
				streams.putIfAbsent(s.url, s.label)
			}
			UniversalStreamSnifferHolder.sniffer?.let { sniffer ->
				runCatching { sniffer(absUrl) }.getOrNull().orEmpty().forEach { s ->
					if (!StreamExtractor.isAdOrTrackerUrl(s.url)) {
						streams.putIfAbsent(s.url, s.label)
					}
				}
			}
			val downloads = linkedMapOf<String, String>()
			DownloadLinkExtractor.extractDownloads(doc, absUrl, maxLinks = 16).forEach { dl ->
				downloads.putIfAbsent(dl.url, dl.label)
			}
			emitPages(streams, downloads, absUrl)
		}
	}

	override suspend fun getPageUrl(page: MangaPage): String {
		if (rule.mediaDomain != MediaDomain.NOVEL) return page.url
		val absUrl = page.url.toAbsoluteUrl(domain)
		val rawHtml = webClient.httpGet(absUrl, getRequestHeaders()).use { it.body.string() }
		val cleanHtml = extractReadableNovelHtml(rawHtml, absUrl, rule.ruleContent.content)
		return context.htmlPageUrl(cleanHtml)
	}

	private fun parseCards(doc: Document, rule: LegadoSourceRule): List<Manga> {
		val pageUrl = doc.location().ifBlank { "https://$domain/" }
		val cards = selectSafe(doc, rule.ruleSearch.itemList)
		val seen = hashSetOf<String>()
		return cards.mapNotNull { card ->
			val link = card.takeIf { it.tagName() == "a" && it.hasAttr("href") }
				?: selectFirstSafe(card, rule.ruleSearch.itemUrl)
				?: return@mapNotNull null
			val rawHref = link.attr("href").trim().nullIfEmpty() ?: return@mapNotNull null
			if (rawHref == "/" || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) {
				return@mapNotNull null
			}
			val absHref = resolveAbsUrl(pageUrl, rawHref) ?: return@mapNotNull null
			val relUrl = runCatching {
				val uri = URI(absHref)
				val baseHost = domain.removePrefix("www.").lowercase()
				val linkHost = uri.host?.removePrefix("www.")?.lowercase().orEmpty()
				if (linkHost == baseHost) {
					val pq = buildString {
						append(uri.rawPath?.ifEmpty { "/" } ?: "/")
						if (!uri.rawQuery.isNullOrEmpty()) append('?').append(uri.rawQuery)
					}
					pq
				} else {
					absHref
				}
			}.getOrDefault(link.attrAsRelativeUrl("href").ifBlank { absHref })
			if (!seen.add(relUrl)) return@mapNotNull null
			val img = selectFirstSafe(card, rule.ruleSearch.coverUrl)
			val title = (
				selectFirstSafe(card, rule.ruleSearch.name)?.text()?.trim()?.nullIfEmpty()
					?: link.attr("title").trim().nullIfEmpty()
					?: img?.attr("alt")?.trim()?.nullIfEmpty()
					?: link.text().trim().nullIfEmpty()
				) ?: return@mapNotNull null
			val cover = img?.let { extractBestImageUrl(it, pageUrl) }
			Manga(
				id = generateUid(relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = absHref,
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

	private fun parseChapters(doc: Document, rule: LegadoSourceRule): List<MangaChapter> {
		val cleanDoc = doc.clone()
		cleanDoc.select(NOISE_CONTAINERS).remove()
		val seen = hashSetOf<String>()
		val raw = mutableListOf<Pair<String, String>>()
		val containers = selectSafe(cleanDoc, rule.ruleToc.container)
		for (container in containers) {
			val items = selectSafe(container, rule.ruleToc.chapterList)
			for (item in items) {
				val link = item.takeIf { it.tagName() == "a" && it.hasAttr("href") }
					?: selectFirstSafe(item, rule.ruleToc.chapterUrl)
					?: continue
				val href = link.attrAsRelativeUrl("href").nullIfEmpty() ?: continue
				if (href.startsWith("#") || href.startsWith("javascript:") || !seen.add(href)) continue
				val label = selectFirstSafe(item, rule.ruleToc.chapterName)?.text()?.trim()?.nullIfEmpty()
					?: link.attr("title").trim().nullIfEmpty()
					?: link.text().trim().nullIfEmpty()
					?: continue
				raw += href to label
			}
			if (raw.isNotEmpty()) break
		}
		return raw.reversed().mapChapters { idx, (href, label) ->
			val num = Regex("""(\d+(?:\.\d+)?)""").find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
				?: (idx + 1).toFloat()
			MangaChapter(
				id = generateUid(href),
				title = label.take(100),
				number = num,
				volume = 0,
				url = href,
				scanlator = source.title,
				uploadDate = 0L,
				branch = null,
				source = source,
			)
		}
	}

	public companion object {
		private val VIDEO_DOMAINS = setOf(MediaDomain.ANIME, MediaDomain.DONGHUA, MediaDomain.DRAMA)
		private val NOISE_IMAGE_KEYWORDS = listOf(
			"logo", "icon", "favicon", "avatar", "banner", "sprite", "emoji", "badge",
			"ads/", "/ad/", "pixel", "placeholder", "loading", "spinner", "discord", "patreon", "kofi",
		)

		/**
		 * Bot 3 — Novel prose extractor delegating to host-provided **Readability4J** via
		 * [UniversalNovelExtractorHolder] when attached (keeping `yomitsu-parsers` 100% compatible with
		 * the frozen `parsers-api-v3.txt` DEX bundle contract), with a pure-Jsoup readability density
		 * scorer + [NovelChapterCleaner] fallback for standalone JVM/bundle contexts.
		 */
		public fun extractReadableNovelHtml(
			rawHtml: String,
			pageUrl: String,
			fallbackSelector: String = ".reading-content, #chapter-content, article, main",
		): String {
			if (rawHtml.isBlank()) return ""
			val hostExtracted = UniversalNovelExtractorHolder.extractor?.let { fn ->
				runCatching { fn(rawHtml, pageUrl) }.getOrNull()?.trim()
			}
			if (!hostExtracted.isNullOrBlank()) return hostExtracted

			val doc = Jsoup.parse(rawHtml, pageUrl)
			val cleanedDoc = doc.clone()
			cleanedDoc.select("script, style, noscript, iframe, nav, footer, header, aside, form, .ads, .sidebar, #comments").remove()
			val title = doc.selectFirst("h1, title")?.text()?.trim().orEmpty()
			val bodyEl = cleanedDoc.selectFirst(fallbackSelector)
				?: cleanedDoc.select("article, main, [role=main], section, div")
					.filter { el -> el.select("p").isNotEmpty() }
					.maxByOrNull { el ->
						val pChars = el.select("p").sumOf { it.text().trim().length }
						val linkChars = el.select("a").sumOf { it.text().trim().length }
						pChars - (linkChars * 2) - (el.childrenSize() * 12)
					}
			val content = bodyEl?.let { NovelChapterCleaner.cleanElementToHtml(it, pageUrl) }?.takeIf { it.isNotBlank() }
				?: NovelChapterCleaner.plainTextToHtml(cleanedDoc.select("p").joinToString("\n\n") { it.text() })
			return if (title.isNotEmpty() && !content.contains("<h1", ignoreCase = true) && !content.contains("<h2", ignoreCase = true)) {
				"<h2>${org.jsoup.nodes.Entities.escape(title)}</h2>\n$content"
			} else {
				content
			}
		}

		/**
		 * Bot 3 — Full-resolution comic page extractor filtering thumbnails, icons, avatars, logos,
		 * ads, and data URIs while picking the highest-resolution candidate from `srcset` / lazy attrs.
		 */
		public fun extractComicPages(
			doc: Document,
			pageUrl: String,
			imageSelector: String = ".reading-content img, .page-break img, #readerarea img, .chapter-content img, img",
		): List<String> {
			val baseUri = runCatching { URI(pageUrl) }.getOrNull()
			val seen = linkedSetOf<String>()
			val imgs = runCatching { doc.select(imageSelector) }.getOrNull().orEmpty()
			for (img in imgs) {
				val candidate = listOfNotNull(
					img.attr("data-src").trim().takeIf { it.isNotEmpty() },
					img.attr("data-lazy-src").trim().takeIf { it.isNotEmpty() },
					img.attr("data-original").trim().takeIf { it.isNotEmpty() },
					pickHighestSrcSet(img.attr("srcset")),
					img.attr("src").trim().takeIf { it.isNotEmpty() },
				).firstOrNull { !it.startsWith("data:", ignoreCase = true) } ?: continue

				val abs = when {
					candidate.startsWith("http://") || candidate.startsWith("https://") -> candidate
					candidate.startsWith("//") -> "https:$candidate"
					baseUri != null -> runCatching { baseUri.resolve(candidate).toString() }.getOrNull() ?: continue
					else -> continue
				}
				val lower = abs.lowercase()
				if (NOISE_IMAGE_KEYWORDS.any { lower.contains(it) }) continue
				val w = img.attr("width").toIntOrNull()
				val h = img.attr("height").toIntOrNull()
				if ((w != null && w in 1..119) || (h != null && h in 1..119)) continue
				if (lower.endsWith(".svg") || lower.endsWith(".ico") || lower.contains("1x1")) continue
				seen += abs
			}
			return seen.toList()
		}

		private fun resolveAbsUrl(pageUrl: String, candidate: String): String? {
			val trimmed = candidate.trim()
			if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true)) return null
			return when {
				trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
				trimmed.startsWith("//") -> "https:$trimmed"
				else -> runCatching { URI(pageUrl).resolve(trimmed).toString() }.getOrNull()
			}
		}

		private fun extractBestImageUrl(img: org.jsoup.nodes.Element, pageUrl: String): String? {
			val candidates = listOfNotNull(
				img.attr("data-src").trim().takeIf { it.isNotEmpty() },
				img.attr("data-lazy-src").trim().takeIf { it.isNotEmpty() },
				img.attr("data-original").trim().takeIf { it.isNotEmpty() },
				img.attr("data-cfsrc").trim().takeIf { it.isNotEmpty() },
				pickHighestSrcSet(img.attr("srcset")),
				img.attr("src").trim().takeIf { it.isNotEmpty() },
				img.src(),
			)
			for (cand in candidates) {
				if (cand.startsWith("data:", ignoreCase = true)) continue
				resolveAbsUrl(pageUrl, cand)?.let { return it }
			}
			return null
		}

		private fun pickHighestSrcSet(srcset: String): String? {
			if (srcset.isBlank()) return null
			return srcset.split(',')
				.mapNotNull { entry ->
					val parts = entry.trim().split(Regex("\\s+"))
					val url = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
					val weight = parts.getOrNull(1)?.removeSuffix("w")?.removeSuffix("x")?.toFloatOrNull() ?: 0f
					url to weight
				}
				.maxByOrNull { it.second }
				?.first
		}
	}
}

/**
 * Optional host hook allowing Android to attach a pooled offscreen headless WebView
 * `shouldInterceptRequest` `.m3u8`/`.mpd`/`.mp4` stream sniffer for Bot 3.
 */
public object UniversalStreamSnifferHolder {
	@Volatile
	public var sniffer: (suspend (episodeUrl: String) -> List<ExtractedStream>)? = null
}

/**
 * Optional host hook allowing Android and Desktop apps to attach Mozilla **Readability4J** for
 * Bot 3 novel extraction without adding an external dependency to the `parsers-api-v3` DEX bundle.
 */
public object UniversalNovelExtractorHolder {
	@Volatile
	public var extractor: ((rawHtml: String, pageUrl: String) -> String?)? = null
}
