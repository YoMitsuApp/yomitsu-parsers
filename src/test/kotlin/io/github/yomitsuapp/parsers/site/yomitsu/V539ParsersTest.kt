package io.github.yomitsuapp.parsers.site.yomitsu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V539ParsersTest {

	@Test
	fun qidianFeedUrlsRotateAcrossCategoriesPerPage() {
		val p1 = QidianMultiBotCrawler.buildFeedUrls(page = 1, catId = null, query = null)
		val p2 = QidianMultiBotCrawler.buildFeedUrls(page = 2, catId = null, query = null)
		val p3 = QidianMultiBotCrawler.buildFeedUrls(page = 3, catId = null, query = null)

		assertTrue(p1.isNotEmpty() && p2.isNotEmpty() && p3.isNotEmpty())
		assertTrue(p2.any { it.contains("catid") })
		assertTrue(p2.any { it.contains("majax/category/list") })
		assertTrue(p2.any { it.contains("page2/") })
		assertNotEquals(p1.toSet(), p2.toSet())
		assertNotEquals(p2.toSet(), p3.toSet())
		assertEquals(p2.distinct().size, p2.size)
	}

	@Test
	fun qidianCategoryPaginationIncludesDynamicPageNum() {
		val urls = QidianMultiBotCrawler.buildFeedUrls(page = 4, catId = "21", query = null)
		assertTrue(urls.any { it.contains("pageNum=4") })
		assertTrue(urls.any { it.contains("page4/") })
	}
}
