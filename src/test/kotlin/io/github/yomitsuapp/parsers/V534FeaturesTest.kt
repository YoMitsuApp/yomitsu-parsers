package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.site.madara.en.ManhuarmOverlayParser
import io.github.yomitsuapp.parsers.site.yomitsu.QidianChapterExtractor
import io.github.yomitsuapp.parsers.universal.ProfileStage
import io.github.yomitsuapp.parsers.universal.UniversalMediaParser
import io.github.yomitsuapp.parsers.universal.UniversalSiteProfiler
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class V534FeaturesTest {

	@Test
	fun `StreamExtractor preserves exact mirror dropdown labels over untitled iframe host fallback`() {
		fun b64Iframe(src: String): String =
			Base64.getEncoder().encodeToString("""<iframe src="$src" allowfullscreen></iframe>""".toByteArray(Charsets.UTF_8))

		val dmUrl = "https://geo.dailymotion.com/player.html?video=x9abc12"
		val odyseeUrl = "https://odysee.com/\$/embed/ep6/12345"
		val rumbleUrl = "https://rumble.com/embed/v5xyz/"

		val html = """
			<html><body>
				<div class="player-embed">
					<iframe src="$dmUrl"></iframe>
				</div>
				<select class="mirror">
					<option value="">Select Video Server</option>
					<option value="${b64Iframe(dmUrl)}">Hardsub English Dailymotion AX</option>
					<option value="${b64Iframe(odyseeUrl)}">Hardsub Indonesia Odysee AX</option>
					<option value="${b64Iframe(rumbleUrl)}">All Sub Player Rumble AX</option>
				</select>
			</body></html>
		""".trimIndent()

		val doc = Jsoup.parse(html, "https://animexin.dev/warriors-ep-6/")
		val streams = StreamExtractor.extractStreams(doc, "https://animexin.dev/warriors-ep-6/", "https://animexin.dev/")
		val byUrl = streams.associateBy { it.url }

		assertEquals("Hardsub English Dailymotion AX", byUrl[dmUrl]?.label)
		assertEquals("Hardsub Indonesia Odysee AX", byUrl[odyseeUrl]?.label)
		assertEquals("All Sub Player Rumble AX", byUrl[rumbleUrl]?.label)
		assertTrue(streams.none { it.label.equals("Select Video Server", ignoreCase = true) })
		assertTrue(StreamExtractor.isGenericOrPlaceholderLabel("Select Video Server"))
		assertTrue(StreamExtractor.isGenericOrPlaceholderLabel("Server 1"))
		assertFalse(StreamExtractor.isGenericOrPlaceholderLabel("Hardsub English Dailymotion AX"))
	}

	@Test
	fun `ManhuarmOverlayParser handles px, normalized percent, overlay nodes, script JSON, and fragment params`() {
		val params = ManhuarmOverlayParser.parseFragmentParams(
			"ym_ocr_ch=https%3A%2F%2Fmanhuarm.com%2Fseries%2Fch-1%2F&ym_ocr_p=001.webp",
		)
		assertEquals("https://manhuarm.com/series/ch-1/", params["ym_ocr_ch"])
		assertEquals("001.webp", params["ym_ocr_p"])

		val pxAndPctHtml = """
			<html><body>
				<div class="manga-ocr-button-overlay" data-page="001.webp" data-page-width="940"
					style="left: 420px; top: 180px; width: 220px; height: 90px;"
					data-text="Wait for me!"></div>
				<div class="ocr-overlay">
					<span data-page="002.webp" data-ocr-text="Percent bubble!"
						style="left: 25%; top: 40%; width: 30%; height: 12%;"></span>
				</div>
			</body></html>
		""".trimIndent()
		val parsed = ManhuarmOverlayParser.parseChapterOcrMap(pxAndPctHtml)
		val p1 = ManhuarmOverlayParser.resolveBoxesForPage(parsed, "001.webp")
		val p2 = ManhuarmOverlayParser.resolveBoxesForPage(parsed, "002.webp")
		assertEquals(1, p1.size)
		assertEquals("Wait for me!", p1[0].text)
		assertFalse(p1[0].normalized)
		assertEquals(1, p2.size)
		assertEquals("Percent bubble!", p2[0].text)
		assertTrue(p2[0].normalized)
		assertEquals(0.25f, p2[0].left, 0.001f)

		val scriptJsonHtml = """
			<html><body><script>
				window.ocrData = {
					"003.webp": [
						{"x": 10, "y": 20, "w": 180, "h": 80, "pageWidth": 900, "text": "Script JSON dialogue"}
					]
				};
			</script></body></html>
		""".trimIndent()
		val fromScript = ManhuarmOverlayParser.parseChapterOcrMap(scriptJsonHtml)
		assertEquals("Script JSON dialogue", ManhuarmOverlayParser.resolveBoxesForPage(fromScript, "003.webp").single().text)
	}

	@Test
	fun `QidianChapterExtractor parses SSR, g_data, desktop span DOM, VIP marker, and truncation flag`() {
		val ssrHtml = """
			<html><body>
				<script id="vite-plugin-ssr_pageContext" type="application/json">
					{
						"pageContext": {
							"pageProps": {
								"pageData": {
									"chapterInfo": {
										"chapterName": "Chapter 1 Awakening",
										"vipStatus": 0,
										"isBuy": 0,
										"content": "<p>First paragraph with plenty of story context to satisfy full chapter length checks across the vast ancient cultivation continent and distant starry realms.</p><p>Second paragraph continuing the cultivation journey across the starry sky realm as Lin Feng tempered his sword intent beneath the thunder tribulation clouds.</p><p>Third paragraph describing the ancient sect elders gathering around the jade pavilion while the spirit veins beneath the mountain erupted with shimmering qi.</p><p>Fourth paragraph completing the full chapter text so the static SSR extractor exceeds both four paragraphs and six hundred characters without needing WebView hydration.</p>",
										"authorSay": "Thanks for reading!"
									}
								}
							}
						}
					}
				</script>
			</body></html>
		""".trimIndent()
		val ssrParsed = QidianChapterExtractor.extractFromHtml(ssrHtml, "https://m.qidian.com/chapter/1/2/")
		assertEquals("Chapter 1 Awakening", ssrParsed.title)
		assertEquals(4, ssrParsed.paragraphs.size)
		assertFalse(ssrParsed.isVipLocked)
		assertFalse(ssrParsed.needsWebViewHydration)
		assertEquals("Thanks for reading!", ssrParsed.authorNote)

		val gDataVipHtml = """
			<html><body>
				<script>
					var g_data = {"chapterInfo":{"chapterName":"Chapter 99 VIP","vipStatus":1,"isBuy":0,"contents":[{"c":"Preview paragraph only."}]}};
				</script>
			</body></html>
		""".trimIndent()
		val vipParsed = QidianChapterExtractor.extractFromHtml(gDataVipHtml, "https://www.qidian.com/chapter/1/99/")
		assertTrue(vipParsed.isVipLocked)
		assertTrue(vipParsed.html.contains(QidianChapterExtractor.VIP_NOTICE_MARKER))

		val desktopDomHtml = """
			<html><body>
				<div id="j_chapterBox">
					<h1 class="j_chapterName">Desktop Chapter</h1>
					<p><span class="content-text">This is a desktop hydrated paragraph that is rendered inside span content-text cleanly with abundant narrative detail across the chapter opening scene.</span></p>
					<p><span class="content-text">And here is a second desktop hydrated paragraph confirming extraction works post-captcha when the reader DOM mounts all span elements inside the main box.</span></p>
					<p><span class="content-text">A third hydrated paragraph follows as the protagonist activates the primordial formation array, casting luminous runes across the vaulted cavern ceiling above.</span></p>
					<p><span class="content-text">Finally a fourth hydrated paragraph pushes the chapter well past six hundred characters, confirming QidianChapterExtractor marks complete chapters ready.</span></p>
				</div>
			</body></html>
		""".trimIndent()
		val domParsed = QidianChapterExtractor.extractFromHtml(desktopDomHtml, "https://www.qidian.com/chapter/1/10/")
		assertEquals("Desktop Chapter", domParsed.title)
		assertEquals(4, domParsed.paragraphs.size)
		assertFalse(domParsed.needsWebViewHydration)

		val truncatedHtml = """
			<html><body>
				<div id="j_chapterBox"><p>Short stub.</p></div>
			</body></html>
		""".trimIndent()
		val truncParsed = QidianChapterExtractor.extractFromHtml(truncatedHtml, "https://www.qidian.com/chapter/1/11/")
		assertFalse(truncParsed.isVipLocked)
		assertTrue(truncParsed.needsWebViewHydration)
	}

	@Test
	fun `UniversalSiteProfiler enforces 4KB DOM skeleton, detects challenges, and profiles mock catalog + TOC`() = runBlocking {
		val hugeHtml = "<html><body>" + (1..200).joinToString("") {
			"<article class='card-item'><h3>Series $it</h3><a href='/series/$it'>Read</a><img src='/img/$it.jpg'/></article>"
		} + "<script>var junk='".padEnd(5000, 'x') + "';</script></body></html>"

		val skeleton = UniversalSiteProfiler.buildCompactDomSkeleton(hugeHtml, UniversalSiteProfiler.MAX_SKELETON_BYTES)
		assertTrue(skeleton.toByteArray(Charsets.UTF_8).size <= UniversalSiteProfiler.MAX_SKELETON_BYTES)
		assertFalse(skeleton.contains("<script"))

		assertTrue(UniversalSiteProfiler.looksLikeChallenge("<html><title>Just a moment...</title><div class='cf-turnstile'></div></html>"))
		assertFalse(UniversalSiteProfiler.looksLikeChallenge("<html><body><h1>Catalog</h1></body></html>"))

		val homeHtml = """
			<html><body>
				${(1..12).joinToString("") { "<article class='bs'><a href='https://mocksite.test/series/$it'><img src='https://mocksite.test/c$it.jpg'/><h2 class='tt'>Novel $it</h2></a></article>" }}
			</body></html>
		""".trimIndent()
		val detailHtml = """
			<html><body>
				<h1>Novel 1</h1>
				<div class="synopsis">An awesome cultivation story across infinite worlds and star domains.</div>
				<ul class="chapters">
					<li><a href="/series/1/ch-1">Chapter 1</a></li>
					<li><a href="/series/1/ch-2">Chapter 2</a></li>
					<li><a href="/series/1/ch-3">Chapter 3</a></li>
				</ul>
			</body></html>
		""".trimIndent()

		val mockClient = OkHttpClient.Builder()
			.addInterceptor(Interceptor { chain ->
				val url = chain.request().url.toString()
				val body = when {
					url.contains("/series/") -> detailHtml
					url.contains("page=2") || url.contains("/page/2/") -> homeHtml
					else -> homeHtml
				}
				Response.Builder()
					.request(chain.request())
					.protocol(Protocol.HTTP_1_1)
					.code(200)
					.message("OK")
					.body(body.toResponseBody("text/html; charset=utf-8".toMediaType()))
					.build()
			})
			.build()

		val profiler = UniversalSiteProfiler(httpClient = mockClient)
		val result = profiler.profile("mocksite.test", MediaDomain.NOVEL, displayName = "Mock Novels")
		assertEquals(ProfileStage.READY, result.stage)
		assertNotNull(result.rule)
		assertEquals(12, result.sampleCount)
		assertEquals(3, result.episodeCount)
	}

	@Test
	fun `UniversalMediaParser extracts Readability4J novel HTML and filters comic page noise`() {
		val novelHtml = """
			<html><head><title>Chapter 42 — Starfall</title></head><body>
				<nav><a href="/">Home</a><a href="/login">Login</a></nav>
				<article>
					<h1>Chapter 42 — Starfall</h1>
					<p>The silver moon hung silently over the mist-veiled peaks as Lin Feng drew his jade sword and stepped onto the spirit bridge.</p>
					<p>Across the valley, three ancient bells tolled in unison, echoing far beyond the cloud sea where the sect elders waited in stillness.</p>
					<p>He breathed deeply, sensing the pure qi swirling around his meridians as the long-awaited breakthrough began.</p>
				</article>
				<footer>Copyright Example</footer>
			</body></html>
		""".trimIndent()
		val extracted = UniversalMediaParser.extractReadableNovelHtml(novelHtml, "https://example.test/ch-42")
		assertTrue(extracted.contains("silver moon hung silently"))
		assertFalse(extracted.contains("Copyright Example"))

		val comicHtml = """
			<html><body>
				<div class="reading-content">
					<img src="/images/site-logo.png" width="240" height="80"/>
					<img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"/>
					<img data-src="https://cdn.example.test/p001.webp" width="900" height="1400"/>
					<img srcset="https://cdn.example.test/p002-low.webp 400w, https://cdn.example.test/p002-hd.webp 1200w" width="900" height="1400"/>
					<img src="https://cdn.example.test/avatar_small.jpg" width="60" height="60"/>
				</div>
			</body></html>
		""".trimIndent()
		val pages = UniversalMediaParser.extractComicPages(
			Jsoup.parse(comicHtml, "https://comic.example.test/ch-1"),
			"https://comic.example.test/ch-1",
		)
		assertEquals(
			listOf("https://cdn.example.test/p001.webp", "https://cdn.example.test/p002-hd.webp"),
			pages,
		)
	}
}
