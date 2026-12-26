package io.github.yomitsuapp.parsers.site.en

import org.jsoup.nodes.Document
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.core.SinglePageMangaParser
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MangaListFilterCapabilities
import io.github.yomitsuapp.parsers.model.MangaListFilterOptions
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaState
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.model.RATING_UNKNOWN
import io.github.yomitsuapp.parsers.model.SortOrder
import io.github.yomitsuapp.parsers.util.attrAsRelativeUrl
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.ownTextOrNull
import io.github.yomitsuapp.parsers.util.parseFailed
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.requireSrc
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import java.util.EnumSet

@MangaSourceParser("TWOKINDS", "Twokinds", "en", ContentType.COMICS)
internal class Twokinds(context: MangaLoaderContext) :
	SinglePageMangaParser(context, MangaParserSource.TWOKINDS) {

	override val configKeyDomain = ConfigKey.Domain("twokinds.keenspot.com")

	override val availableSortOrders: Set<SortOrder> = EnumSet.of(SortOrder.NEWEST)

	override val filterCapabilities: MangaListFilterCapabilities
		get() = MangaListFilterCapabilities(
			isSearchSupported = true,
		)

	override suspend fun getFilterOptions(): MangaListFilterOptions = MangaListFilterOptions(
		availableTags = defaultTags(),
	)

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		super.onCreateConfig(keys)
		keys.add(userAgentKey)
	}

	override suspend fun getList(order: SortOrder, filter: MangaListFilter): List<Manga> {
		val q = filter.query?.trim()
		if (!q.isNullOrEmpty() && !COMIC_TITLE.contains(q, ignoreCase = true) && !AUTHOR_NAME.contains(q, ignoreCase = true)) {
			return emptyList()
		}
		val doc = webClient.httpGet("https://$domain$ARCHIVE_PATH").parseHtml()
		return listOf(buildManga(doc, includeChapters = false))
	}

	override suspend fun getDetails(manga: Manga): Manga {
		val doc = webClient.httpGet("https://$domain$ARCHIVE_PATH").parseHtml()
		return buildManga(doc, includeChapters = true)
	}

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val encodedPages = chapter.url.substringAfter("pages=", "")
		val slugs = encodedPages.split(',').filter { it.isNotBlank() }
		if (slugs.isEmpty()) {
			val chId = chapter.url.substringAfter("ch=", "").substringBefore('&')
			val doc = webClient.httpGet("https://$domain$ARCHIVE_PATH").parseHtml()
			val section = doc.selectFirst("section.chapter[data-ch-id=$chId]")
				?: throw IllegalStateException("Chapter section not found: $chId")
			return section.select("aside.chapter-links > a").map { a ->
				val rel = a.attrAsRelativeUrl("href")
				MangaPage(
					id = generateUid(rel),
					url = rel,
					preview = a.selectFirst("img")?.src(),
					source = source,
				)
			}
		}
		return slugs.map { slug ->
			val rel = "/comic/$slug/"
			MangaPage(
				id = generateUid(rel),
				url = rel,
				preview = null,
				source = source,
			)
		}
	}

	override suspend fun getPageUrl(page: MangaPage): String {
		if (page.url.startsWith("http://") || page.url.startsWith("https://")) {
			return page.url
		}
		val doc = webClient.httpGet(page.url.toAbsoluteUrl(domain)).parseHtml()
		val img = doc.selectFirst("#content article img, article.comic img, main article img")
			?: doc.parseFailed("Comic image not found")
		return img.requireSrc().toAbsoluteUrl(domain)
	}

	override suspend fun getRelatedManga(seed: Manga): List<Manga> = emptyList()

	private fun buildManga(doc: Document, includeChapters: Boolean): Manga {
		val sections = doc.select("section.chapter")
		val coverUrl = sections.lastOrNull()
			?.select("aside.chapter-links > a img")
			?.lastOrNull()
			?.src()
			?.toAbsoluteUrl(domain)

		val chapters = if (includeChapters) {
			sections.mapIndexedNotNull { index, section ->
				val links = section.select("aside.chapter-links > a")
				if (links.isEmpty()) return@mapIndexedNotNull null
				val chId = section.attr("data-ch-id").ifBlank { (index + 1).toString() }
				val title = section.selectFirst("h2")?.ownTextOrNull()?.trim()?.nullIfEmpty()
					?: "Chapter ${index + 1}"
				val slugs = links.mapNotNull { a ->
					a.attr("href").trim('/').substringAfter("comic/", "").nullIfEmpty()
				}
				if (slugs.isEmpty()) return@mapIndexedNotNull null
				val chUrl = "$ARCHIVE_PATH?ch=$chId&pages=${slugs.joinToString(",")}"
				MangaChapter(
					id = generateUid("$ARCHIVE_PATH#ch-$chId"),
					title = title,
					number = index + 1f,
					volume = 0,
					url = chUrl,
					scanlator = null,
					uploadDate = 0L,
					branch = null,
					source = source,
				)
			}
		} else {
			null
		}

		val descMeta = doc.selectFirst("meta[name=description]")?.attr("content")?.trim()?.nullIfEmpty()
		return Manga(
			id = generateUid(ARCHIVE_PATH),
			url = ARCHIVE_PATH,
			publicUrl = "https://$domain$ARCHIVE_PATH",
			coverUrl = coverUrl,
			title = COMIC_TITLE,
			altTitles = emptySet(),
			rating = RATING_UNKNOWN,
			contentRating = ContentRating.SUGGESTIVE,
			tags = defaultTags(),
			state = MangaState.ONGOING,
			authors = setOf(AUTHOR_NAME),
			description = descMeta ?: DEFAULT_DESCRIPTION,
			chapters = chapters,
			source = source,
		)
	}

	private fun defaultTags(): Set<MangaTag> = setOf(
		MangaTag(title = "Fantasy", key = "fantasy", source = source),
		MangaTag(title = "Adventure", key = "adventure", source = source),
		MangaTag(title = "Romance", key = "romance", source = source),
		MangaTag(title = "Webcomic", key = "webcomic", source = source),
	)

	private companion object {
		const val ARCHIVE_PATH = "/archive/"
		const val COMIC_TITLE = "Twokinds"
		const val AUTHOR_NAME = "Tom Fischbach"
		const val DEFAULT_DESCRIPTION =
			"Twokinds is a fantasy webcomic by Tom Fischbach following amnesiac mage Trace Legacy and the Keidran Flora across a divided world."
	}
}
