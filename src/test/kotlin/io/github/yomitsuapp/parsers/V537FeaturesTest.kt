package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.health.SourceHealthCheckBot
import io.github.yomitsuapp.parsers.health.SourceHealthStatus
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.registry.AnimeParallelSourceBot
import io.github.yomitsuapp.parsers.registry.ConfigurableSourceRegistryLoader
import io.github.yomitsuapp.parsers.site.yomitsu.QidianMultiBotCrawler
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class V537FeaturesTest {

	@Test
	fun allFifteenAdultAnimeSourcesLoadFromBundledRegistry() {
		ConfigurableSourceRegistryLoader.reloadBundled()
		val allAnime = AnimeParallelSourceBot.registeredAnimeSources(includeNsfw = true)
		val safeAnime = AnimeParallelSourceBot.registeredAnimeSources(includeNsfw = false)
		assertTrue(safeAnime.any { it.name == "TWODHIVE" })
		assertTrue(safeAnime.any { it.name == "KUROKO" })
		assertFalse(safeAnime.any { it.isNsfw })

		val ids = allAnime.map { it.name }.toSet()
		for (expectedId in AnimeParallelSourceBot.ADULT_ANIME_SOURCE_IDS) {
			assertTrue(expectedId in ids, "Missing bundled adult anime source: $expectedId")
			val src = allAnime.first { it.name == expectedId }
			assertTrue(src.isNsfw, "$expectedId must be isNsfw = true")
			assertEquals(ContentRating.ADULT, src.contentRating, "$expectedId must be ADULT")
			assertEquals(MediaDomain.ANIME, src.config.mediaDomain, "$expectedId must be ANIME")
			assertTrue(src.config.validate().isEmpty(), "$expectedId config invalid: ${src.config.validate()}")
		}
		assertEquals(15, AnimeParallelSourceBot.ADULT_ANIME_SOURCE_IDS.size)
	}

	@Test
	fun qidianMultiBotCrawlerBuildsPublicFeedsAndParsesAjaxAndToc() {
		val urls = QidianMultiBotCrawler.buildFeedUrls(page = 1, catId = null, query = null)
		assertTrue(urls.any { it.contains("hotsales") })
		assertTrue(urls.any { it.contains("readindex") })
		assertTrue(urls.any { it.contains("newfans") })
		assertTrue(urls.any { it.contains("chanId21") })

		val ajaxJson = JSONObject("""
			{"data":{"records":[
				{"bid":1042108416,"bName":"The Primordial Law","bAuth":"AuthorA","state":"连载"},
				{"bid":1040765595,"bName":"Night Without Borders","bAuth":"AuthorB","state":"完本"}
			]}}
		""".trimIndent())
		val books = QidianMultiBotCrawler.parseAjaxBookList(ajaxJson, MangaParserSource.QIDIAN)
		assertEquals(2, books.size)
		assertEquals("/book/1042108416/", books[0].url)

		val tocJson = """
			{"data":{"vs":[
				{"vN":"Vol 1","cs":[
					{"id":1001,"cN":"第1章 Start","sS":1,"uT":"2026-12-01 10:00:00"},
					{"id":1002,"cN":"第2章 VIP","sS":0,"uT":"2026-12-02 10:00:00"}
				]}
			]}}
		""".trimIndent()
		val chapters = QidianMultiBotCrawler.parseTocPayload(tocJson, "1042108416", MangaParserSource.QIDIAN)
		assertEquals(2, chapters.size)
		assertTrue(chapters[1].title!!.contains("[VIP]"))
	}

	@Test
	fun healthBotDoesNotFalselyMarkRateLimitedOrChallengedAsDarkFire() {
		assertEquals(SourceHealthStatus.FIRE, SourceHealthCheckBot.classifyHttpStatus(200))
		assertNull(SourceHealthCheckBot.classifyHttpStatus(429))
		assertNull(SourceHealthCheckBot.classifyHttpStatus(403))
		assertNull(SourceHealthCheckBot.classifyHttpStatus(503))
		assertEquals(SourceHealthStatus.DARK_FIRE, SourceHealthCheckBot.classifyHttpStatus(404))
		assertEquals(SourceHealthStatus.DARK_FIRE, SourceHealthCheckBot.classifyHttpStatus(500))

		assertTrue(SourceHealthCheckBot.isNeutralError(SocketTimeoutException("Read timed out")))
		assertTrue(SourceHealthCheckBot.isNeutralError(RuntimeException("HTTP 429 Too Many Requests")))
		assertFalse(SourceHealthCheckBot.isConfirmedDeadError(SocketTimeoutException("timeout")))
		assertTrue(SourceHealthCheckBot.isConfirmedDeadError(UnknownHostException("nxdomain")))
		assertTrue(SourceHealthCheckBot.isConfirmedDeadError(ConnectException("Connection refused")))
		assertFalse(
			SourceHealthCheckBot.isConfirmedDeadError(
				RuntimeException("CloudFlare challenge: Just a moment"),
			),
		)
	}

	@Test
	fun animeParallelBotFiltersAdUrls() {
		val src = MangaParserSource.ANIMEXIN
		val pages = listOf(
			MangaPage(1L, "https://cdn.example.com/master.m3u8", null, src),
			MangaPage(2L, "https://doubleclick.net/ad.mp4", null, src),
			MangaPage(3L, "javascript:void(0)", null, src),
		)
		val clean = AnimeParallelSourceBot.filterAdPages(pages)
		assertEquals(1, clean.size)
		assertTrue(clean[0].url.endsWith("master.m3u8"))
	}
}
