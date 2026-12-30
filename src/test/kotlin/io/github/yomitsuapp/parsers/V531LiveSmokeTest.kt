package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.SortOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

internal class V531LiveSmokeTest {

	@Test
	fun `live smoke test added and fixed v531 sources`() {
		assumeTrue(System.getProperty("v531.live") == "true")
		val allNames = listOf(
			// Comic fixes
			"RAWKUMA", "KOMIKU", "VORATOON", "MANGA_SCANTRAD", "DESUME", "MANHUARM",
			// Donghua
			"ANIMEXIN", "DONGHUASTREAM", "ANILISTDONGHUA", "DONGHUA4K", "ANIMEKHOR",
			"LMANIME", "CHIKIANIMATION", "ANIME4I", "MYDONGHUA", "NARULDONGHUA",
			"WOWTOPIX", "DONGHUAWORLD", "LUCIFERDONGHUA", "ANIMEKILL", "DONGHUANATION",
			// Anime
			"ANILISTANIME", "ANIMECUBE", "ANISTREAM",
			"ANIMOTVSLASH", "NINEANIMESTV", "ANIWATCHTV", "ZANIX", "WATCHANIMEWORLD",
			"ANIMEGG", "ANIMIXPLAY", "ANIWAVE", "KOTOTV", "ANIHQ", "ANIWORLD",
			"ANIMEFOX", "REANIME", "ANIV", "ANIDREAM", "ANIKAGE", "ANIMEKAI", "ITASHA",
			// Drama
			"KISSKH", "KISSKH_ORG", "KISSASIA", "KISSASIAN", "KISSBAE", "KSHOW123",
			"DRAMANICE", "DRAMAHOOD", "ZOKAJ", "MYASIANTV",
			"ONLYKDRAMA", "MKVDRAMA", "ONETOUCHTV", "DRAMADEX",
			// Novel
			"QIDIAN", "WUXIACLICK", "NOVELFULL", "ALLNOVEL", "READNOVELFULL",
			"FREEWEBNOVEL", "LIBREAD", "FANMTL", "WUXIABOX", "NOVELNICE",
			"MTLNOVELME", "MTLBOOKS", "LNMTL", "NOVELPIA", "PAWREAD",
			"READONLINEFREEBOOK", "HIRAETH", "NOBADNOVEL", "SONICMTL", "WTRLAB", "NOVELBUDDY",
			"KNOXT", "RANOVEL", "NOVELFULLNET", "MVLEMPYR", "RANOBES", "LNORI", "NOVELHI", "NINEKAFE",
			"CHIKARI_NOVELS", "GOBLINSHELF", "WETRIEDTLS",
		)
		val onlyFilter = System.getProperty("v531.only")
			?.split(',')?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }?.toSet()
		val names = if (!onlyFilter.isNullOrEmpty()) allNames.filter { it in onlyFilter } else allNames

		val results = mutableListOf<String>()
		runBlocking {
			for (name in names) {
				val src = ParsersBundleImpl.findSource(name)
				if (src == null) {
					results += "MISSING $name"
					continue
				}
				val parser = ParsersBundleImpl.newParser(src, MangaLoaderContextMock)
				val order = if (SortOrder.POPULARITY in parser.availableSortOrders) SortOrder.POPULARITY
				else parser.availableSortOrders.first()
				val line = try {
					withTimeout(22_000L) {
						val list = parser.getList(0, order, MangaListFilter.EMPTY)
						if (list.isEmpty()) {
							"EMPTY_LIST $name (${src.mediaDomain})"
						} else {
							val first = list.first()
							val detail = runCatching { parser.getDetails(first) }.getOrNull()
							val chCount = detail?.chapters?.size ?: -1
							val firstCh = detail?.chapters?.firstOrNull()
							val pageInfo = if (firstCh != null) {
								runCatching {
									val pages = parser.getPages(firstCh)
									val extra = if (src.mediaDomain == MediaDomain.NOVEL && pages.isNotEmpty()) {
										val body = parser.getPageUrl(pages.first())
										"len=${body.length}"
									} else {
										"pages=${pages.size}"
									}
									extra
								}.getOrElse { "pagesErr=${it.javaClass.simpleName}" }
							} else {
								"noCh"
							}
							"PASS $name (${src.mediaDomain}) list=${list.size} ch=$chCount $pageInfo title=${first.title.take(30)}"
						}
					}
				} catch (t: Throwable) {
					"FAIL $name (${src.mediaDomain}) ${t.javaClass.simpleName}: ${t.message?.take(80)}"
				}
				println(line)
				results += line
			}
		}
		val out = java.io.File("/tmp/v531_live_smoke.txt")
		out.writeText(results.joinToString("\n") + "\n")
		println("Wrote ${results.size} results to ${out.absolutePath}")
	}
}
