package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.yomitsu.QidianMultiBotCrawler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V538FeaturesTest {

	@Test
	fun qidianFeedUrlsPaginateAcrossRankingCategoryFreeFinishAndSearch() {
		val rankPage3 = QidianMultiBotCrawler.buildFeedUrls(page = 3, catId = null, query = null)
		assertTrue(rankPage3.any { it.contains("rank/hotsales/?pageNum=3") })
		assertTrue(rankPage3.any { it.contains("rank/readindex/?pageNum=3") })
		assertTrue(rankPage3.any { it.contains("free/?pageNum=3") })
		assertTrue(rankPage3.any { it.contains("finish/?pageNum=3") })
		assertTrue(rankPage3.any { it.contains("chanId=21&pageNum=3") })
		assertTrue(rankPage3.any { it.contains("all/chanId21/page3/") })

		val catPage2 = QidianMultiBotCrawler.buildFeedUrls(page = 2, catId = "22", query = null)
		assertTrue(catPage2.any { it.contains("catid22/?pageNum=2") })
		assertTrue(catPage2.any { it.contains("all/chanId22/page2/") })
		assertTrue(catPage2.any { it.contains("ajax/book/category?chanId=22&pageNum=2") })
		assertTrue(catPage2.any { it.contains("free/?pageNum=2") })
		assertTrue(catPage2.any { it.contains("finish/?pageNum=2") })

		val searchPage4 = QidianMultiBotCrawler.buildFeedUrls(page = 4, catId = null, query = "primordial")
		assertTrue(searchPage4.any { it.contains("pageNum=4") })
		assertTrue(searchPage4.any { it.contains("page=4") })
	}

	@Test
	fun qidianParsesMajaxMultiVolumeTocWithFallbackFields() {
		val majaxPayload = """
			{
				"code": 0,
				"data": {
					"vs": [
						{
							"vN": "Volume 1",
							"cs": [
								{"cid": 101, "chapterName": "第1章 Dawn", "sS": 1, "uT": "2026-12-01 08:00:00"},
								{"id": 102, "cN": "第2章 Dusk", "sS": 1, "uT": "2026-12-02 08:00:00"}
							]
						},
						{
							"vN": "Volume 2 VIP",
							"cs": [
								{"chapterId": 201, "title": "第3章 Midnight", "isVip": true, "uT": "2026-12-03 08:00:00"}
							]
						}
					]
				}
			}
		""".trimIndent()
		val chapters = QidianMultiBotCrawler.parseTocPayload(
			rawBody = majaxPayload,
			bookId = "1042108416",
			source = MangaParserSource.QIDIAN,
		)
		assertEquals(3, chapters.size)
		assertEquals("/chapter/1042108416/101/", chapters[0].url)
		assertEquals(1, chapters[0].volume)
		assertEquals("Volume 1", chapters[0].scanlator)
		assertEquals(2, chapters[2].volume)
		assertTrue(chapters[2].title!!.contains("[VIP]"))
	}
}
