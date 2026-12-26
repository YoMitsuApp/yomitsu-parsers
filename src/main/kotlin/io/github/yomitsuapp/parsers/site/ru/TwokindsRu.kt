package io.github.yomitsuapp.parsers.site.ru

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
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.nullIfEmpty
import io.github.yomitsuapp.parsers.util.ownTextOrNull
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.src
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl
import java.util.EnumSet

@MangaSourceParser("TWOKINDS_RU", "Twokinds на русском", "ru", ContentType.COMICS)
internal class TwokindsRu(context: MangaLoaderContext) :
	SinglePageMangaParser(context, MangaParserSource.TWOKINDS_RU) {

	override val configKeyDomain = ConfigKey.Domain("twokinds.ru")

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
		if (!q.isNullOrEmpty() &&
			!COMIC_TITLE.contains(q, ignoreCase = true) &&
			!"twokinds".contains(q, ignoreCase = true) &&
			!AUTHOR_NAME.contains(q, ignoreCase = true)
		) {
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
			val section = doc.selectFirst("section.Chapter[data-ch-id=$chId]")
				?: throw IllegalStateException("Chapter section not found: $chId")
			return section.select("aside.ChapterLinks > a").mapNotNull { a ->
				val slug = a.attr("href").trim('/').substringAfter("comic/", "").nullIfEmpty()
					?: return@mapNotNull null
				val imgPath = "/comic/$slug/page"
				MangaPage(
					id = generateUid(imgPath),
					url = imgPath,
					preview = "https://$domain/comic/$slug/thumbnail",
					source = source,
				)
			}
		}
		return slugs.map { slug ->
			val imgPath = "/comic/$slug/page"
			MangaPage(
				id = generateUid(imgPath),
				url = imgPath,
				preview = "https://$domain/comic/$slug/thumbnail",
				source = source,
			)
		}
	}

	override suspend fun getRelatedManga(seed: Manga): List<Manga> = emptyList()

	private fun buildManga(doc: Document, includeChapters: Boolean): Manga {
		val sections = doc.select("section.Chapter")
		val coverUrl = sections.lastOrNull()
			?.select("aside.ChapterLinks > a img")
			?.lastOrNull()
			?.src()
			?.toAbsoluteUrl(domain)

		val chapters = if (includeChapters) {
			sections.mapIndexedNotNull { index, section ->
				val links = section.select("aside.ChapterLinks > a")
				if (links.isEmpty()) return@mapIndexedNotNull null
				val chId = section.attr("data-ch-id").ifBlank { index.toString() }
				val title = section.selectFirst("h2")?.ownTextOrNull()?.trim()?.nullIfEmpty()
					?: "Глава $index"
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
			altTitles = setOf("Twokinds"),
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
		MangaTag(title = "Фэнтези", key = "fantasy", source = source),
		MangaTag(title = "Приключения", key = "adventure", source = source),
		MangaTag(title = "Романтика", key = "romance", source = source),
		MangaTag(title = "Веб-комикс", key = "webcomic", source = source),
	)

	private companion object {
		const val ARCHIVE_PATH = "/archive/"
		const val COMIC_TITLE = "Twokinds на русском"
		const val AUTHOR_NAME = "Tom Fischbach"
		const val DEFAULT_DESCRIPTION =
			"Русский перевод веб-комикса Twokinds о потерявшем память маге Трейсе и кейдран Флоре."
	}
}
