package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.exception.AuthRequiredException
import io.github.yomitsuapp.parsers.exception.ParseException
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaState
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.attrAsAbsoluteUrlOrNull
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.requireSrc
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import io.github.yomitsuapp.parsers.util.toRelativeUrl
import io.github.yomitsuapp.parsers.util.urlEncoded
import org.jsoup.nodes.Document
import java.net.URLEncoder

/**
 * Manhuarm (`manhuarm.com`) — Cloudflare-gated custom Madara source whose CDN images
 * (`cdn.manhuarmtl.com/.../NNN.webp`) contain OCR-cleaned blank white bubbles while translated
 * dialogue is overlaid client-side by `#ocr-global-overlay-container`.
 *
 * Emits page URLs carrying `#ym_ocr_ch=<b64>&ym_ocr_p=<filename>` fragments (stripped on the wire
 * by HTTP clients per RFC 3986) so the app's `ManhuarmBubbleCompositor` can parse inline OCR
 * overlays from the chapter HTML and composite readable dialogue onto the blank bubbles.
 */
@MangaSourceParser("MANHUARM", "Manhuarm", "en")
internal class Manhuarm(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANHUARM, "manhuarm.com", pageSize = 24) {

	override val configKeyDomain = ConfigKey.Domain("manhuarm.com", "manhuarmmtl.com")
	override val withoutAjax = true
	override val stylePage = ""
	override val selectTitle = "h1.mrm-hero__title, h1"
	override val selectDesc = ".description-summary .summary__content, div.summary_content div.post-content_item > h5 + div"
	override val selectGenre = ".genres-content a, .mrm-hero__genres a"
	override val selectState = ".mrm-hero__status .summary-content, div.post-content_item:contains(Status)"
	override val selectTestAsync = "div.listing-chapters_wrap"
	override val selectChapter = "div.listing-chapters_wrap > ul.main.version-chap li.wp-manga-chapter, li.wp-manga-chapter"
	override val selectBodyPage = "div.reading-content"

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		super.onCreateConfig(keys)
		keys.add(ConfigKey.InterceptCloudflare(defaultValue = true))
	}

	override suspend fun getListPage(page: Int, order: SortOrder, filter: MangaListFilter): List<Manga> {
		val pageNum = page + 1
		val query = filter.query?.trim()
		val url = if (!query.isNullOrEmpty()) {
			if (pageNum > 1) {
				"https://$domain/page/$pageNum/?s=${query.urlEncoded()}&post_type=wp-manga"
			} else {
				"https://$domain/?s=${query.urlEncoded()}&post_type=wp-manga"
			}
		} else {
			val sort = when (order) {
				SortOrder.POPULARITY -> "trending"
				SortOrder.NEWEST -> "new"
				SortOrder.ALPHABETICAL -> "az"
				SortOrder.ALPHABETICAL_DESC -> "za"
				SortOrder.RATING -> "rating"
				else -> "latest"
			}
			val base = if (pageNum > 1) "https://$domain/manga/page/$pageNum/" else "https://$domain/manga/"
			"$base?sort=$sort"
		}
		return parseMangaList(webClient.httpGet(url).parseHtml())
	}

	override fun parseMangaList(doc: Document): List<Manga> {
		val archiveCards = doc.select("ul.mrm-arch__grid > li.mrm-ac")
		if (archiveCards.isNotEmpty()) {
			val seen = hashSetOf<String>()
			return archiveCards.mapNotNull { li ->
				val link = li.selectFirst("h3.mrm-ac__title > a[href], a.mrm-ac__cover[href]") ?: return@mapNotNull null
				val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
				if (!seen.add(relUrl)) return@mapNotNull null
				val title = (li.selectFirst("h3.mrm-ac__title")?.text() ?: link.attr("title") ?: link.text())
					.trim().nullIfEmpty() ?: return@mapNotNull null
				val img = li.selectFirst("a.mrm-ac__cover > img, img")
				val cover = img?.attrAsAbsoluteUrlOrNull("src") ?: img?.src()
				val statusRaw = li.selectFirst(".mrm-ac__status, .status")?.text()?.lowercase().orEmpty()
				val state = when {
					statusRaw in ongoing -> MangaState.ONGOING
					statusRaw in finished -> MangaState.FINISHED
					statusRaw in abandoned -> MangaState.ABANDONED
					statusRaw in paused -> MangaState.PAUSED
					else -> null
				}
				Manga(
					id = generateUid(relUrl),
					title = title,
					altTitles = emptySet(),
					url = relUrl,
					publicUrl = relUrl.toAbsoluteUrl(domain),
					rating = RATING_UNKNOWN,
					contentRating = ContentRating.SAFE,
					coverUrl = cover,
					tags = emptySet(),
					state = state,
					authors = emptySet(),
					source = source,
				)
			}
		}
		val homeCards = doc.select("#loop-content .page-listing-item .manga-card, .manga-card")
		if (homeCards.isNotEmpty()) {
			val seen = hashSetOf<String>()
			return homeCards.mapNotNull { card ->
				val link = card.selectFirst("div.manga-title > a[href], a.manga-thumb[href], a[href]") ?: return@mapNotNull null
				val relUrl = link.attrAsRelativeUrl("href").nullIfEmpty() ?: return@mapNotNull null
				if (!seen.add(relUrl)) return@mapNotNull null
				val title = (card.selectFirst("div.manga-title > a")?.text() ?: link.attr("title") ?: link.text())
					.trim().nullIfEmpty() ?: return@mapNotNull null
				val img = card.selectFirst("a.manga-thumb > img, img")
				Manga(
					id = generateUid(relUrl),
					title = title,
					altTitles = emptySet(),
					url = relUrl,
					publicUrl = relUrl.toAbsoluteUrl(domain),
					rating = RATING_UNKNOWN,
					contentRating = ContentRating.SAFE,
					coverUrl = img?.attrAsAbsoluteUrlOrNull("src") ?: img?.src(),
					tags = emptySet(),
					state = null,
					authors = emptySet(),
					source = source,
				)
			}
		}
		return super.parseMangaList(doc)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val fullUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(fullUrl).parseHtml()
		if (doc.selectFirst(selectRequiredLogin) != null) {
			throw AuthRequiredException(source)
		}
		val root = doc.body().selectFirst(selectBodyPage) ?: throw ParseException(
			"No image found, try to log in",
			fullUrl,
		)
		val imgs = root.select("div.page-break img.wp-manga-chapter-img, div.page-break img, img.mrm-plain-page")
		if (imgs.isEmpty()) {
			return super.getPages(chapter)
		}
		val encodedChapter = URLEncoder.encode(fullUrl, "UTF-8")
		return imgs.mapIndexedNotNull { idx, img ->
			val rawSrc = runCatching { img.requireSrc() }.getOrNull()
				?: img.attrAsAbsoluteUrlOrNull("src")
				?: return@mapIndexedNotNull null
			val absImg = if (rawSrc.startsWith("http")) rawSrc else rawSrc.toAbsoluteUrl(domain)
			val fileName = absImg.substringBefore('?').substringBefore('#').substringAfterLast('/')
			val pageUrlWithMeta = if (fileName.isNotEmpty()) {
				val encFile = URLEncoder.encode(fileName, "UTF-8")
				"$absImg#ym_ocr_ch=$encodedChapter&ym_ocr_p=$encFile&ym_ocr_idx=$idx"
			} else {
				"$absImg#ym_ocr_ch=$encodedChapter&ym_ocr_idx=$idx"
			}
			MangaPage(
				id = generateUid(absImg.toRelativeUrl(domain)),
				url = pageUrlWithMeta,
				preview = null,
				source = source,
			)
		}
	}
}
