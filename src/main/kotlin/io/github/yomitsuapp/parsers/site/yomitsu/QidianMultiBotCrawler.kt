package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaState
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.network.WebClient
import io.github.yomitsuapp.parsers.util.attrAsAbsoluteUrlOrNull
import io.github.yomitsuapp.parsers.util.json.getStringOrNull
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Parallel multi-bot crawler for Qidian (`m.qidian.com` & `www.qidian.com`).
 *
 * Queries unlocked public ranking, category, free/completed, SSR JSON, and AJAX endpoints
 * concurrently (`Semaphore(4)` + strict per-probe timeout) using clean browser headers and
 * optional synced session cookies. Never bypasses CAPTCHAs or paid VIP paywalls — challenged
 * endpoints are skipped gracefully while unlocked public feeds aggregate cleanly.
 */
public object QidianMultiBotCrawler {

	public const val DEFAULT_TIMEOUT_MS: Long = 4_000L
	private const val MAX_CONCURRENT_BOTS: Int = 4

	private val MALE_CATEGORY_IDS = listOf(
		"21", "1", "2", "22", "4", "15", "6", "5", "7", "8", "9", "10", "12",
	)

	public fun buildFeedUrls(
		page: Int,
		catId: String?,
		query: String?,
		preferredDomain: String = "m.qidian.com",
	): List<String> {
		val p = page.coerceAtLeast(1)
		if (!query.isNullOrBlank()) {
			val enc = URLEncoder.encode(query.trim(), "UTF-8")
			return listOf(
				"https://m.qidian.com/search?kw=$enc&pageNum=$p",
				if (p <= 1) "https://www.qidian.com/so/$enc.html" else "https://www.qidian.com/so/$enc.html?page=$p",
			)
		}
		if (!catId.isNullOrBlank() && catId.all(Char::isDigit)) {
			val pSeg = if (p > 1) "page$p/" else ""
			val mSuffix = if (p <= 1) "" else "?pageNum=$p"
			return listOf(
				"https://m.qidian.com/category/catid$catId/$mSuffix",
				"https://m.qidian.com/majax/category/list?gender=male&catId=$catId&pageNum=$p",
				"https://www.qidian.com/all/chanId$catId/$pSeg",
				"https://www.qidian.com/all/page$p/",
				"https://www.qidian.com/ajax/book/category?chanId=$catId&pageNum=$p",
				"https://m.qidian.com/free/$mSuffix",
				"https://m.qidian.com/finish/$mSuffix",
				"https://www.qidian.com/free/all/$pSeg",
			).distinct()
		}
		val mRankSuffix = if (p <= 1) "" else "?pageNum=$p"
		val wRankSuffix = if (p <= 1) "" else "?page=$p"
		val pSeg = if (p > 1) "page$p/" else ""
		// Rotate across all 13 public Qidian categories as the user scrolls so page 2, 3, 4...
		// always yield fresh, distinct series instead of repeating page 1's 20 SSR books.
		val startIdx = ((p - 1) * 2) % MALE_CATEGORY_IDS.size
		val catA = MALE_CATEGORY_IDS[startIdx]
		val catB = MALE_CATEGORY_IDS[(startIdx + 1) % MALE_CATEGORY_IDS.size]
		val urls = mutableListOf<String>()
		if (p == 1) {
			urls += "https://$preferredDomain/rank/hotsales/"
			urls += "https://m.qidian.com/rank/readindex/"
			urls += "https://m.qidian.com/rank/newfans/"
			urls += "https://m.qidian.com/rank/update/"
			urls += "https://m.qidian.com/category/catid$catA/"
			urls += "https://m.qidian.com/category/catid$catB/"
			urls += "https://m.qidian.com/free/"
			urls += "https://m.qidian.com/finish/"
			urls += "https://www.qidian.com/all/chanId21/"
		} else {
			urls += "https://m.qidian.com/category/catid$catA/"
			urls += "https://m.qidian.com/category/catid$catB/"
			urls += "https://m.qidian.com/category/catid$catA/$mRankSuffix"
			urls += "https://m.qidian.com/majax/category/list?gender=male&catId=$catA&pageNum=$p"
			urls += "https://$preferredDomain/rank/hotsales/$mRankSuffix"
			urls += "https://m.qidian.com/rank/readindex/$mRankSuffix"
			urls += "https://m.qidian.com/rank/newfans/$mRankSuffix"
			urls += "https://m.qidian.com/free/$mRankSuffix"
			urls += "https://m.qidian.com/finish/$mRankSuffix"
			urls += "https://www.qidian.com/all/page$p/"
			urls += "https://www.qidian.com/all/chanId21/$pSeg"
			urls += "https://www.qidian.com/all/chanId$catA/$pSeg"
			urls += "https://www.qidian.com/ajax/book/category?chanId=21&pageNum=$p"
			urls += "https://www.qidian.com/rank/hotsales/$wRankSuffix"
		}
		return urls.distinct()
	}

	public suspend fun fetchCatalogParallel(
		webClient: WebClient,
		urls: List<String>,
		source: MangaParserSource,
		timeoutMs: Long = DEFAULT_TIMEOUT_MS,
	): List<Manga> = coroutineScope {
		val semaphore = Semaphore(MAX_CONCURRENT_BOTS)
		val batches = urls.distinct().map { url ->
			async(Dispatchers.IO) {
				semaphore.withPermit {
					withTimeoutOrNull(timeoutMs) {
						runCatching {
							val body = webClient.httpGet(url).use { resp ->
								if (!resp.isSuccessful || resp.code == 202 || resp.code == 403 || resp.code == 429) {
									return@use ""
								}
								resp.body.string()
							}
							if (body.isBlank() || looksChallenged(body)) return@runCatching emptyList()
							parseCatalogPayload(body, url, source)
						}.getOrDefault(emptyList())
					}.orEmpty()
				}
			}
		}.awaitAll()

		val seen = LinkedHashMap<String, Manga>()
		for (list in batches) {
			for (m in list) {
				val key = extractBookId(m.url) ?: m.url
				seen.putIfAbsent(key, m)
			}
		}
		seen.values.toList()
	}

	public suspend fun fetchTocParallel(
		webClient: WebClient,
		bookId: String,
		preferredDomain: String,
		source: MangaParserSource,
		timeoutMs: Long = DEFAULT_TIMEOUT_MS,
	): List<MangaChapter> = coroutineScope {
		val semaphore = Semaphore(MAX_CONCURRENT_BOTS)
		val endpoints = listOf(
			"https://www.qidian.com/ajax/book/category?bookId=$bookId",
			"https://m.qidian.com/majax/book/category?bookId=$bookId",
			"https://$preferredDomain/book/$bookId/catalog/",
			"https://www.qidian.com/book/$bookId/catalog/",
		).distinct()

		val results = endpoints.map { url ->
			async(Dispatchers.IO) {
				semaphore.withPermit {
					withTimeoutOrNull(timeoutMs) {
						runCatching {
							val body = webClient.httpGet(url).use { resp ->
								if (!resp.isSuccessful || resp.code == 202 || resp.code == 403 || resp.code == 429) {
									return@use ""
								}
								resp.body.string()
							}
							if (body.isBlank() || looksChallenged(body)) return@runCatching emptyList()
							parseTocPayload(body, bookId, source)
						}.getOrDefault(emptyList())
					}.orEmpty()
				}
			}
		}.awaitAll()

		results.maxByOrNull { it.size }.orEmpty()
	}

	public fun looksChallenged(body: String): Boolean {
		val head = body.take(2_500).lowercase()
		return head.contains("cf-challenge") ||
			head.contains("just a moment") ||
			head.contains("tcaptcha") ||
			head.contains("captcha-verify") ||
			head.contains("__challenge")
	}

	public fun parseCatalogPayload(
		rawBody: String,
		pageUrl: String,
		source: MangaParserSource,
	): List<Manga> {
		val trimmed = rawBody.trim()
		if (trimmed.startsWith("{")) {
			return runCatching { parseAjaxBookList(JSONObject(trimmed), source) }.getOrDefault(emptyList())
		}
		val doc = Jsoup.parse(rawBody, pageUrl)
		val ssr = parseSsrJson(doc)
		if (ssr != null) {
			val fromSsr = parseSsrRecords(ssr, source)
			if (fromSsr.isNotEmpty()) return fromSsr
		}
		val fromDesktop = parseDesktopCards(doc, source)
		if (fromDesktop.isNotEmpty()) return fromDesktop
		return emptyList()
	}

	public fun parseTocPayload(
		rawBody: String,
		bookId: String,
		source: MangaParserSource,
	): List<MangaChapter> {
		val trimmed = rawBody.trim()
		if (trimmed.startsWith("{")) {
			val root = runCatching { JSONObject(trimmed) }.getOrNull()
			val dataObj = root?.optJSONObject("data") ?: root
			return parseCatalogVolumes(dataObj, bookId, source)
		}
		val doc = Jsoup.parse(rawBody)
		return parseCatalogVolumes(parseSsrJson(doc), bookId, source)
			.ifEmpty { parseDesktopCatalogVolumes(doc, bookId, source) }
	}

	public fun parseAjaxBookList(root: JSONObject, source: MangaParserSource): List<Manga> {
		val data = root.optJSONObject("data") ?: root
		val arr: JSONArray = data.optJSONArray("records")
			?: data.optJSONArray("bookList")
			?: data.optJSONArray("list")
			?: data.optJSONObject("list")?.optJSONArray("records")
			?: return emptyList()
		return parseRecordsArray(arr, source)
	}

	public fun parseSsrJson(doc: Document): JSONObject? {
		val ssr = doc.selectFirst("script#vite-plugin-ssr_pageContext")?.data() ?: return null
		return runCatching {
			JSONObject(ssr)
				.optJSONObject("pageContext")
				?.optJSONObject("pageProps")
				?.optJSONObject("pageData")
		}.getOrNull()
	}

	public fun parseSsrRecords(data: JSONObject, source: MangaParserSource): List<Manga> {
		val records = data.optJSONArray("records")
			?: data.optJSONObject("list")?.optJSONArray("records")
			?: data.optJSONObject("bookInfo")?.optJSONArray("records")
			?: return emptyList()
		return parseRecordsArray(records, source)
	}

	private fun computeUid(source: MangaParserSource, url: String): Long {
		var h = 1125899906842597L
		source.name.forEach { c -> h = 31 * h + c.code }
		url.forEach { c -> h = 31 * h + c.code }
		return h
	}

	private fun parseRecordsArray(records: JSONArray, source: MangaParserSource): List<Manga> {
		val out = ArrayList<Manga>(records.length())
		for (i in 0 until records.length()) {
			val rec = records.optJSONObject(i) ?: continue
			val bid = (rec.opt("bid") ?: rec.opt("bookId"))?.toString()?.trim()
				?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: continue
			val title = rec.getStringOrNull("bName")
				?: rec.getStringOrNull("bookName")
				?: rec.getStringOrNull("title")
				?: continue
			val author = rec.getStringOrNull("bAuth") ?: rec.getStringOrNull("authorName")
			val desc = rec.getStringOrNull("desc")
			val stateRaw = rec.getStringOrNull("state").orEmpty()
			val relUrl = "/book/$bid/"
			out += Manga(
				id = computeUid(source, relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = "https://www.qidian.com$relUrl",
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = "https://bookcover.yuewen.com/qdbimg/349573/$bid/300",
				tags = emptySet(),
				state = if (stateRaw.contains("完")) MangaState.FINISHED else MangaState.ONGOING,
				authors = setOfNotNull(author),
				description = desc,
				source = source,
			)
		}
		return out
	}

	public fun parseDesktopCards(doc: Document, source: MangaParserSource): List<Manga> {
		val items = doc.select("ul.book-img-text li, #result-list li")
		if (items.isEmpty()) return emptyList()
		val seen = hashSetOf<String>()
		return items.mapNotNull { li ->
			val titleLink = li.selectFirst(".book-mid-info h2 a, h3.book-info-title a, a[href*='/book/']") ?: return@mapNotNull null
			val bid = extractBookId(titleLink.attr("href"))
				?: li.selectFirst("a[data-bid]")?.attr("data-bid")?.takeIf { it.isNotBlank() }
				?: return@mapNotNull null
			val relUrl = "/book/$bid/"
			if (!seen.add(relUrl)) return@mapNotNull null
			val title = titleLink.text().trim().nullIfEmpty() ?: return@mapNotNull null
			val author = li.selectFirst("p.author a.name")?.text()?.trim()?.nullIfEmpty()
			val desc = li.selectFirst("p.intro")?.text()?.trim()?.nullIfEmpty()
			val img = li.selectFirst(".book-img-box img, img")
			val cover = img?.attrAsAbsoluteUrlOrNull("src")?.let { if (it.startsWith("//")) "https:$it" else it }
				?: "https://bookcover.yuewen.com/qdbimg/349573/$bid/300"
			Manga(
				id = computeUid(source, relUrl),
				title = title,
				altTitles = emptySet(),
				url = relUrl,
				publicUrl = "https://www.qidian.com$relUrl",
				rating = RATING_UNKNOWN,
				contentRating = ContentRating.SAFE,
				coverUrl = cover,
				tags = emptySet(),
				state = MangaState.ONGOING,
				authors = setOfNotNull(author),
				description = desc,
				source = source,
			)
		}
	}

	public fun parseCatalogVolumes(
		catalogData: JSONObject?,
		bookId: String,
		source: MangaParserSource,
	): List<MangaChapter> {
		val volumes = catalogData?.optJSONArray("vs") ?: return emptyList()
		val chapters = ArrayList<MangaChapter>(256)
		var runningNumber = 0
		for (vIdx in 0 until volumes.length()) {
			val vol = volumes.optJSONObject(vIdx) ?: continue
			val volName = vol.getStringOrNull("vN")?.trim()
			val cs = vol.optJSONArray("cs") ?: continue
			for (cIdx in 0 until cs.length()) {
				val ch = cs.optJSONObject(cIdx) ?: continue
				val cid = (ch.opt("id") ?: ch.opt("cid") ?: ch.opt("chapterId"))
					?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "0" } ?: continue
				val rawTitle = (ch.getStringOrNull("cN")
					?: ch.getStringOrNull("chapterName")
					?: ch.getStringOrNull("title"))?.trim()?.nullIfEmpty() ?: "Chapter ${runningNumber + 1}"
				val isVip = ch.optInt("sS", 1) == 0 || ch.optBoolean("isVip", false)
				val href = "/chapter/$bookId/$cid/"
				runningNumber += 1
				val parsedNum = Regex("第(\\d+)章").find(rawTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
					?: runningNumber.toFloat()
				chapters += MangaChapter(
					id = computeUid(source, href),
					title = if (isVip) "$rawTitle [VIP]" else rawTitle,
					number = parsedNum,
					volume = vIdx + 1,
					url = href,
					scanlator = volName?.nullIfEmpty() ?: source.title,
					uploadDate = parseDate(ch.getStringOrNull("uT")),
					branch = null,
					source = source,
				)
			}
		}
		return chapters
	}

	public fun parseDesktopCatalogVolumes(
		catDoc: Document,
		bookId: String,
		source: MangaParserSource,
	): List<MangaChapter> {
		val volumeEls = catDoc.select(".volume-wrap .volume")
		if (volumeEls.isEmpty()) return emptyList()
		val chapters = ArrayList<MangaChapter>(512)
		var runningNumber = 0
		for ((vIdx, volEl) in volumeEls.withIndex()) {
			val volName = volEl.selectFirst("h3")?.ownText()?.trim()?.nullIfEmpty() ?: source.title
			val isVolVip = volEl.selectFirst("h3 span.vip, h3 em.vip") != null
			for (li in volEl.select("ul.cf li[data-rid], ul.cf li")) {
				val a = li.selectFirst("h2.book_name a[href*='/chapter/'], a[href*='/chapter/']") ?: continue
				val href = a.attr("href").trim()
				val cid = Regex("/chapter/\\d+/(\\d+)").find(href)?.groupValues?.getOrNull(1) ?: continue
				val rawTitle = a.text().trim().nullIfEmpty() ?: "Chapter ${runningNumber + 1}"
				runningNumber += 1
				val parsedNum = Regex("第(\\d+)章").find(rawTitle)?.groupValues?.getOrNull(1)?.toFloatOrNull()
					?: runningNumber.toFloat()
				chapters += MangaChapter(
					id = computeUid(source, "/chapter/$bookId/$cid/"),
					title = if (isVolVip) "$rawTitle [VIP]" else rawTitle,
					number = parsedNum,
					volume = vIdx + 1,
					url = "/chapter/$bookId/$cid/",
					scanlator = volName,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		}
		return chapters
	}

	public fun extractBookId(url: String): String? =
		Regex("/book/(\\d+)").find(url)?.groupValues?.getOrNull(1)
			?: Regex("^(\\d+)$").find(url.trim())?.groupValues?.getOrNull(1)

	private fun parseDate(raw: String?): Long {
		if (raw.isNullOrBlank()) return 0L
		return runCatching {
			SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).parse(raw.trim())?.time ?: 0L
		}.getOrNull() ?: runCatching {
			SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(raw.trim())?.time ?: 0L
		}.getOrDefault(0L)
	}
}
