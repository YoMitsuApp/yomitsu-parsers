package io.github.yomitsuapp.parsers.site.yomitsu

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import java.net.URLEncoder

private fun encNovelQ(q: String): String = URLEncoder.encode(q.trim(), "UTF-8")

// ---------------------------------------------------------------------------
// Harvested NOVEL Parsers (everythingmoe.com/section/novel — Live HTTP 200)
// All inherit NovelChapterCleaner hygiene from YoMiTsuNovelParserBase.
// ---------------------------------------------------------------------------

/**
 * KnoxT (`knoxt.space`) — WP_THEMESIA LightNovel theme (`article.maindet`, `.eplister`, `.epcontent`).
 */
@MangaSourceParser("KNOXT", "KnoxT", "en", ContentType.NOVEL)
internal class KnoxtParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.KNOXT, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("knoxt.space")
	override val cardSelector = "article.maindet, article.bs, .utao"
	override val chapterSelector = ".eplister ul li a, .eplister a, a[href*='-chapter-']"
	override val contentSelector = ".epcontent.entry-content, .epcontent, .entry-content"
	override val authorSelector = ".spe span:contains(Author), .author"
	override val stateSelector = ".spe span:contains(Status), .status"
	override val tagSelector = ".genxed a, .tags a"
	override val descSelector = ".entry-content[itemprop=description], .synp, .entry-content"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encNovelQ(q)}"
		val ord = if (order == SortOrder.UPDATED) "update" else "popular"
		return "https://$domain/series/?page=$page&order=$ord"
	}
}

/**
 * Ranovel (`ranovel.com`) — WordPress Madara Novel (`POST /ajax/chapters/` verified: 164 chapters).
 */
@MangaSourceParser("RANOVEL", "Ranovel", "en", ContentType.NOVEL)
internal class RanovelParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.RANOVEL, pageSize = 10) {
	override val configKeyDomain = ConfigKey.Domain("ranovel.com")
	override val cardSelector = ".page-item-detail"
	override val chapterSelector = ".wp-manga-chapter a"
	override val contentSelector = ".reading-content, .text-left, .entry-content"

	override fun getRequestHeaders() = super.getRequestHeaders().newBuilder()
		.set("Referer", "https://$domain/")
		.set("Origin", "https://$domain")
		.build()

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/page/$page/?s=${encNovelQ(q)}&post_type=wp-manga"
		val sort = when (order) {
			SortOrder.UPDATED -> "latest"
			SortOrder.NEWEST -> "new-manga"
			else -> "views"
		}
		return "https://$domain/novel/page/$page/?m_orderby=$sort"
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val base = super.getDetails(manga)
		if (!base.chapters.isNullOrEmpty()) return base
		val ajaxUrl = manga.url.toAbsoluteUrl(domain).removeSuffix("/") + "/ajax/chapters/"
		val ajaxDoc = runCatching { webClient.httpPost(ajaxUrl, emptyMap()).parseHtml() }.getOrNull()
		val chapters = ajaxDoc?.let { parseChapters(it) }.orEmpty()
		return if (chapters.isNotEmpty()) base.copy(chapters = chapters) else base
	}
}

/**
 * NovelFull.net (`novelfull.net`) — classic NovelFull layout (`#chapter-content`).
 */
@MangaSourceParser("NOVELFULLNET", "NovelFull.net", "en", ContentType.NOVEL)
internal class NovelFullNetParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELFULLNET, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelfull.net")
	override val cardSelector = ".list.list-truyen .row, .col-truyen-main .row, .archive .row"
	override val chapterSelector = "#list-chapter ul.list-chapter li a, a[href*='/chapter-']"
	override val contentSelector = "#chapter-content, #chr-content"
	override val authorSelector = ".info a[href*='/author/'], [itemprop=author]"
	override val stateSelector = ".info a[href*='/status/'], .status"
	override val tagSelector = ".info a[href*='/genre/'], .genres a"
	override val descSelector = ".desc-text"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?keyword=${encNovelQ(q)}&page=$page"
		val path = when (order) {
			SortOrder.UPDATED -> "latest-release-novel"
			SortOrder.NEWEST -> "hot-novel"
			else -> "most-popular"
		}
		return "https://$domain/$path?page=$page"
	}
}

@MangaSourceParser("MVLEMPYR", "MVLEMPYR", "en", ContentType.NOVEL)
internal class MvlempyrParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.MVLEMPYR, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("www.mvlempyr.io", "mvlempyr.io")
	override val cardSelector = ".novel-item, .list-novel .item, a[href*='/novel/']"
	override val chapterSelector = ".chapter-list a, a[href*='/chapter/']"
	override val contentSelector = "#chapter, .chapter-content, article"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encNovelQ(q)}"
		return if (page <= 1) "https://$domain/novels" else "https://$domain/novels?page=$page"
	}
}

@MangaSourceParser("RANOBES", "Ranobes", "en", ContentType.NOVEL)
internal class RanobesParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.RANOBES, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("ranobes.com", "ranobes.top")
	override val cardSelector = "article.block.story, .short-cont, a[href*='/ranobe/']"
	override val chapterSelector = "a[href*='/chapters/'], .chapters-scroll-list a"
	override val contentSelector = "#arrticle, .text, article"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search/${encNovelQ(q)}/"
		return if (page <= 1) "https://$domain/ranobe/" else "https://$domain/ranobe/page/$page/"
	}
}

@MangaSourceParser("LNORI", "LNori", "en", ContentType.NOVEL)
internal class LnoriParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.LNORI, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("lnori.com")
	override val cardSelector = ".item, a[href*='/series/']"
	override val chapterSelector = "a[href*='/chapter/'], .chapter-list a"
	override val contentSelector = ".chapter-content, article, main"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encNovelQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("NOVELHI", "NovelHi", "en", ContentType.NOVEL)
internal class NovelHiParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NOVELHI, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("novelhi.com")
	override val cardSelector = ".book_list li, .item, a[href*='/s/']"
	override val chapterSelector = "#indexList a, .chapter-list a"
	override val contentSelector = "#showReading, .readBox, article"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/book/searchByPageInShelf?keyword=${encNovelQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/?page=$page"
	}
}

@MangaSourceParser("NINEKAFE", "9Kafe (DDL)", "en", ContentType.NOVEL)
internal class NineKafeParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.NINEKAFE, pageSize = 20) {
	override val configKeyDomain = ConfigKey.Domain("9kafe.com")
	override val cardSelector = ".book-item, .item, article"
	override val chapterSelector = "a[href*='.epub'], a[href*='.pdf'], a[href*='download']"
	override val contentSelector = ".book-description, .entry-content, article"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/?s=${encNovelQ(q)}"
		return if (page <= 1) "https://$domain/" else "https://$domain/page/$page/"
	}
}

@MangaSourceParser("GOBLINSHELF", "GoblinShelf", "en", ContentType.NOVEL)
internal class GoblinShelfParser(context: MangaLoaderContext) :
	YoMiTsuNovelParserBase(context, MangaParserSource.GOBLINSHELF, pageSize = 24) {
	override val configKeyDomain = ConfigKey.Domain("goblinshelf.com")
	override val cardSelector = "main a[href^='/novels/'], a[href^='/novels/']"
	override val chapterSelector = "a[href^='/novels/']"
	override val contentSelector = "article, main article"

	override fun buildListUrl(page: Int, order: SortOrder, filter: MangaListFilter): String {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty()) return "https://$domain/search?q=${encNovelQ(q)}"
		return if (page <= 1) "https://$domain/novels" else "https://$domain/novels?page=$page"
	}
}
