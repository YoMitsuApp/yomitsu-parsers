package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.registry.ConfigurableSourceRegistryLoader
import io.github.yomitsuapp.parsers.registry.ConfigurableStreamingSiteConfig
import io.github.yomitsuapp.parsers.registry.RemoteRegistryManifest
import io.github.yomitsuapp.parsers.site.madara.en.BubbleOverlayBox
import io.github.yomitsuapp.parsers.site.madara.en.ManhuarmOverlayCache
import io.github.yomitsuapp.parsers.site.madara.en.ManhuarmOverlayParser
import io.github.yomitsuapp.parsers.site.yomitsu.QidianChapterExtractor
import io.github.yomitsuapp.parsers.universal.ProfileStage
import io.github.yomitsuapp.parsers.universal.UniversalSiteProfiler
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V535FeaturesTest {

	@Test
	fun `ManhuarmOverlayCache resolves canonical CDN URL stripped of query and host plus pageIndex fallback`() {
		ManhuarmOverlayCache.clear()
		val chapterUrl = "https://manhuarm.com/manga/test-series/chapter-1/?style=list"
		val box = BubbleOverlayBox(
			left = 0.2f,
			top = 0.3f,
			width = 0.4f,
			height = 0.1f,
			pageWidth = 900f,
			pageHeight = 1400f,
			text = "Hello martial world!",
			normalized = true,
			centerAligned = true,
			fillColor = "#111111",
			bgColor = "#FFFFFF",
		)
		ManhuarmOverlayCache.putPage(
			chapterUrl = chapterUrl,
			imageUrl = "https://cdn1.manhuarmtl.com/uploads/test-series/ch1/001.webp?token=abc#frag",
			pageIndex = 0,
			boxes = listOf(box),
		)

		// Match across different CDN host + query string
		val byCanonical = ManhuarmOverlayCache.get(
			chapterUrl = "https://manhuarmmtl.com/manga/test-series/chapter-1/",
			imageUrl = "https://cdn2.manhuarmtl.com/uploads/test-series/ch1/001.webp?v=999",
			pageIndex = 9,
		)
		assertEquals(1, byCanonical.size)
		assertEquals("Hello martial world!", byCanonical[0].text)
		assertEquals("#FFFFFF", byCanonical[0].bgColor)

		// Match by (chapterUrl, pageIndex) when image URL path differs completely
		val byIndex = ManhuarmOverlayCache.get(
			chapterUrl = "https://manhuarm.com/manga/test-series/chapter-1",
			imageUrl = "https://other.cdn/completely-different/hash-99.webp",
			pageIndex = 0,
		)
		assertEquals(1, byIndex.size)
		assertEquals("Hello martial world!", byIndex[0].text)

		// Parse bgColor from DOM style attribute
		val html = """
			<html><body>
				<div class="manga-ocr-button-overlay" data-page="005.webp"
					style="left: 10%; top: 20%; width: 30%; height: 12%; background-color: #ffffff; color: #000000;"
					data-text="Styled bubble"></div>
			</body></html>
		""".trimIndent()
		val parsed = ManhuarmOverlayParser.parseChapterOcrMap(html)
		val box5 = ManhuarmOverlayParser.resolveBoxesForPage(parsed, "005.webp").single()
		assertEquals("#ffffff", box5.bgColor)
		assertEquals("#000000", box5.fillColor)
	}

	@Test
	fun `QidianChapterExtractor marks non-VIP preview under 4 paragraphs or 600 chars as needing hydration`() {
		val twoShortParas = """
			<html><body><div id="j_chapterBox">
				<p><span class="content-text">Short opening sentence with around eighty characters to emulate an unhydrated stub.</span></p>
				<p><span class="content-text">Second preview sentence bringing total chars around two hundred but still incomplete.</span></p>
			</div></body></html>
		""".trimIndent()
		val parsedShort = QidianChapterExtractor.extractFromHtml(twoShortParas, "https://www.qidian.com/chapter/1/2/")
		assertFalse(parsedShort.isVipLocked)
		assertTrue(parsedShort.needsWebViewHydration)

		val fourShortParasUnder600 = """
			<html><body><div id="j_chapterBox">
				<p>Short line one.</p>
				<p>Short line two.</p>
				<p>Short line three.</p>
				<p>Short line four.</p>
			</div></body></html>
		""".trimIndent()
		val parsedUnder600 = QidianChapterExtractor.extractFromHtml(fourShortParasUnder600, "https://www.qidian.com/chapter/1/3/")
		assertFalse(parsedUnder600.isVipLocked)
		assertTrue(parsedUnder600.needsWebViewHydration)

		val vipPreview = """
			<html><body>
				<div class="vip-limit-wrap"><button class="j_subscribeBtn">Subscribe</button></div>
				<div id="j_chapterBox"><p>VIP preview sentence.</p></div>
			</body></html>
		""".trimIndent()
		val parsedVip = QidianChapterExtractor.extractFromHtml(vipPreview, "https://www.qidian.com/chapter/1/4/")
		assertTrue(parsedVip.isVipLocked)
		assertFalse(parsedVip.needsWebViewHydration)
	}

	@Test
	fun `UniversalSiteProfiler triggers pageFetcher when static HTML yields fewer than 3 cards and matches generic repeating cards`() = runBlocking {
		val spaShellHtml = """<html><body><div id="root"></div><script src="/app.js"></script></body></html>"""
		val hydratedHtml = """
			<html><body>
				<div class="catalog-shell">
					<div class="tile-x"><a href="/show/1"><img src="/covers/1.webp"/><span>Show One</span></a></div>
					<div class="tile-x"><a href="/show/2"><img src="/covers/2.webp"/><span>Show Two</span></a></div>
					<div class="tile-x"><a href="/show/3"><img src="/covers/3.webp"/><span>Show Three</span></a></div>
					<div class="tile-x"><a href="/show/4"><img src="/covers/4.webp"/><span>Show Four</span></a></div>
				</div>
			</body></html>
		""".trimIndent()

		var fetcherCalls = 0
		val mockClient = OkHttpClient.Builder()
			.addInterceptor(Interceptor { chain ->
				Response.Builder()
					.request(chain.request())
					.protocol(Protocol.HTTP_1_1)
					.code(200)
					.message("OK")
					.body(spaShellHtml.toResponseBody("text/html; charset=utf-8".toMediaType()))
					.build()
			})
			.build()

		val profiler = UniversalSiteProfiler(
			httpClient = mockClient,
			pageFetcher = { url ->
				fetcherCalls++
				if (url == "https://spatest.example") hydratedHtml else null
			},
		)
		val result = profiler.profile("spatest.example", MediaDomain.ANIME, displayName = "SPA Test")
		assertTrue(fetcherCalls >= 1)
		assertEquals(ProfileStage.READY, result.stage)
		assertEquals(4, result.sampleCount)
		assertTrue(UniversalSiteProfiler.looksLikeChallenge("<html><body>Please enable JavaScript to continue.</body></html>"))
	}

	@Test
	fun `ConfigurableSourceRegistryLoader versionFlow increments reactively on register and remove`() {
		val repoKey = "test_v535_reactive"
		val before = ConfigurableSourceRegistryLoader.versionFlow.value
		val cfg = ConfigurableStreamingSiteConfig(
			id = "CUSTOM_V535_TEST",
			displayName = "Reactive Test",
			baseUrl = "https://reactive.example",
			mediaDomain = MediaDomain.COMIC,
		)
		ConfigurableSourceRegistryLoader.registerRepositoryManifest(
			repoKey,
			RemoteRegistryManifest(version = 1, updatedAt = "2026-12-31", sources = listOf(cfg)),
		)
		val afterAdd = ConfigurableSourceRegistryLoader.versionFlow.value
		assertTrue(afterAdd > before)
		ConfigurableSourceRegistryLoader.removeRepository(repoKey)
		assertTrue(ConfigurableSourceRegistryLoader.versionFlow.value > afterAdd)
	}
}
