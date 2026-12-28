package io.github.yomitsuapp.parsers.kmp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KmpParsersTest {
	@Test
	fun registryContainsAllDomainsAndResolvesExtractors() {
		assertTrue(YoMiTsuKmpSources.all.size > 1400, "Expected > 1400 sources")
		for (domain in KmpMediaDomain.entries) {
			val src = YoMiTsuKmpSources.all.firstOrNull { it.mediaDomain == domain }
			assertNotNull(src, "Expected at least one source for $domain")
			val resolved = KmpMultiSourceEngine.resolveExtractorForSource(src)
			assertTrue(resolved.engineId.isNotBlank())
		}
	}

	@Test
	fun mangaDexAtHomePagesParseCorrectly() {
		val json = """
			{
			  "baseUrl": "https://uploads.mangadex.org",
			  "chapter": {
			    "hash": "abc123",
			    "data": ["1-page.png", "2-page.png"],
			    "data-saver": ["1-saver.jpg"]
			  }
			}
		""".trimIndent()
		val hd = MangaDexKmpExtractor.parseAtHomePages(json, useDataSaver = false)
		assertEquals(2, hd.size)
		assertEquals("https://uploads.mangadex.org/data/abc123/1-page.png", hd[0].url)
		val saver = MangaDexKmpExtractor.parseAtHomePages(json, useDataSaver = true)
		assertEquals(1, saver.size)
		assertEquals("https://uploads.mangadex.org/data-saver/abc123/1-saver.jpg", saver[0].url)
	}

	@Test
	fun qidianSsrAndOpenGraphParseCleanly() {
		val ssrHtml = """
			<html><head>
			<script id="vite-plugin-ssr_pageContext">
			{"pageContext":{"pageProps":{"pageData":{"bookInfo":{
			  "bookName":"The Primordial Law",
			  "authorName":"ShadowAuthor",
			  "bookCover":"//bookcover.yuewen.com/qdbimg/1042108416.webp",
			  "desc":"Cultivation epic.",
			  "updChapterName":"Chapter 108",
			  "updChapterId":"99999"
			}}}}}
			</script></head><body></body></html>
		""".trimIndent()
		val parsed = QidianKmpExtractor.parseBookHtml(ssrHtml, "1042108416")
		assertNotNull(parsed)
		assertEquals("The Primordial Law", parsed.series.title)
		assertEquals("ShadowAuthor", parsed.author)
		assertEquals("https://bookcover.yuewen.com/qdbimg/1042108416.webp", parsed.series.coverUrl)
		assertEquals(1, parsed.chapters.size)
		assertEquals("https://m.qidian.com/chapter/1042108416/99999/", parsed.chapters[0].url)

		val ogHtml = """
			<html><head>
			<meta property="og:title" content="Night Without Borders" />
			<meta property="og:image" content="https://example.com/cover.jpg" />
			<meta property="og:description" content="Fallback synopsis." />
			</head><body></body></html>
		""".trimIndent()
		val ogParsed = QidianKmpExtractor.parseBookHtml(ogHtml, "1040765595")
		assertNotNull(ogParsed)
		assertEquals("Night Without Borders", ogParsed.series.title)
		assertEquals("Fallback synopsis.", ogParsed.series.description)
	}

	@Test
	fun ruleDrivenHtmlExtractorParsesComicNovelAndDonghua() {
		val comicHtml = """
			<div class="page-item-detail">
			  <div class="item-thumb"><a href="/manga/solo-test/"><img data-src="/img/solo.jpg"/></a></div>
			  <div class="post-title"><h3><a href="/manga/solo-test/">Solo Test</a></h3></div>
			</div>
			<ul class="main"><li class="wp-manga-chapter"><a href="/manga/solo-test/ch-1/">Chapter 1</a></li></ul>
			<div class="reading-content"><img data-lazy-src="https://cdn.example/p1.jpg"/><img src="https://cdn.example/p2.jpg"/></div>
		""".trimIndent()
		val comicRule = RuleDrivenHtmlExtractor.MADARA_COMIC.copy(baseUrl = "https://comic.example")
		val comics = RuleDrivenHtmlExtractor.parseSeriesList(comicHtml, comicRule, "TEST_COMIC")
		assertEquals(1, comics.size)
		assertEquals("Solo Test", comics[0].title)
		assertEquals("https://comic.example/img/solo.jpg", comics[0].coverUrl)
		val details = RuleDrivenHtmlExtractor.parseSeriesDetails(comicHtml, comicRule, comics[0])
		assertEquals(1, details.chapters.size)
		val pages = RuleDrivenHtmlExtractor.parseChapterPages(comicHtml, comicRule)
		assertEquals(2, pages.size)

		val novelHtml = """
			<div class="list-novel"><div class="row">
			  <h3 class="novel-title"><a href="/book/immortal/">Immortal Path</a></h3>
			  <img src="/covers/immortal.png" />
			</div></div>
			<ul class="list-chapter"><li><a href="/book/immortal/ch-1/">Ch 1 Awakening</a></li></ul>
			<div id="chapter-content"><p>Line one.</p><p>Line two.</p></div>
		""".trimIndent()
		val novelRule = RuleDrivenHtmlExtractor.NOVELFULL_NOVEL.copy(baseUrl = "https://novel.example")
		val novels = RuleDrivenHtmlExtractor.parseSeriesList(novelHtml, novelRule, "TEST_NOVEL", KmpMediaDomain.NOVEL)
		assertEquals(1, novels.size)
		assertEquals(2, RuleDrivenHtmlExtractor.parseNovelParagraphs(novelHtml).size)

		val donghuaHtml = """
			<div class="listupd"><div class="bs">
			  <a href="/donghua/jade/" title="Jade Dynasty"><img src="//cdn.example/jade.jpg"/><div class="tt">Jade Dynasty</div></a>
			</div></div>
			<div class="eplister"><li><a href="/jade-ep-1/">Ep 1</a></li></div>
			<div class="player-embed"><iframe src="https://player.example/embed/1"></iframe></div>
			<video><source src="https://cdn.example/ep1.m3u8" label="1080p"/></video>
		""".trimIndent()
		val dhRule = RuleDrivenHtmlExtractor.DONGHUA_STREAM.copy(baseUrl = "https://donghua.example")
		val streams = RuleDrivenHtmlExtractor.parseVideoStreams(donghuaHtml, dhRule)
		assertEquals(2, streams.size)
		assertTrue(streams.any { it.isHls && it.label == "1080p" })
	}

	@Test
	fun portableBackupRoundTripMergeAndWebDavAuthWork() {
		val local = PortableBackupPayload(
			appVersion = "5.3.0",
			exportedAtEpochMs = 1000L,
			devicePlatform = "android",
			favorites = listOf(
				PortableFavorite("1", "MANGADEX", "Series A", "https://mangadex.org/title/a", updatedAtMs = 500L),
				PortableFavorite("2", "MANGADEX", "Series B", "https://mangadex.org/title/b", updatedAtMs = 900L),
			),
			history = listOf(
				PortableHistoryItem("h1", "MANGADEX", "Series A", "https://mangadex.org/title/a", lastChapterTitle = "Ch. 10", updatedAtMs = 600L),
			),
			readerPrefs = PortableReaderPrefs(splashPresetId = "book_to_phone", fontScale = 1.1f, updatedAtMs = 400L),
		)
		val remote = PortableBackupPayload(
			appVersion = "5.3.0",
			exportedAtEpochMs = 2000L,
			devicePlatform = "desktop",
			favorites = listOf(
				PortableFavorite("1", "MANGADEX", "Series A Updated", "https://mangadex.org/title/a", updatedAtMs = 800L),
				PortableFavorite("3", "QIDIAN", "The Primordial Law", "https://m.qidian.com/book/1042108416/", worldId = "novel", updatedAtMs = 1200L),
			),
			history = listOf(
				PortableHistoryItem("h1", "MANGADEX", "Series A", "https://mangadex.org/title/a", lastChapterTitle = "Ch. 15", updatedAtMs = 1500L),
			),
			readerPrefs = PortableReaderPrefs(splashPresetId = "arcane_mage_cloak", fontScale = 1.25f, updatedAtMs = 1800L),
		)
		val encoded = PortableBackupJson.encode(local)
		assertEquals(local, PortableBackupJson.decode(encoded))

		val merged = PortableBackupJson.merge(local, remote)
		assertEquals(3, merged.favorites.size)
		assertEquals("Series A Updated", merged.favorites.first { it.url.endsWith("/a") }.title)
		assertEquals("Ch. 15", merged.history.first().lastChapterTitle)
		assertEquals("arcane_mage_cloak", merged.readerPrefs.splashPresetId)

		val cfg = WebDavSyncConfig("https://dav.example.com/yomitsu", "user", "pass")
		assertEquals("https://dav.example.com/yomitsu/yomitsu_portable_backup.json", cfg.targetUrl())
		assertEquals("Basic dXNlcjpwYXNz", cfg.authHeaders()["Authorization"])
	}
}
