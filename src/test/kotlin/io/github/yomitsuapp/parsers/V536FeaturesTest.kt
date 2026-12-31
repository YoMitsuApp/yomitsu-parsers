package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.health.SourceHealthCheckBot
import io.github.yomitsuapp.parsers.health.SourceHealthStatus
import io.github.yomitsuapp.parsers.site.madara.en.ManhuarmOverlayParser
import io.github.yomitsuapp.parsers.site.yomitsu.QidianChapterExtractor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class V536FeaturesTest {

	@Test
	fun `ManhuarmOverlayParser captures inline style attributes for Original Style rendering`() {
		val html = """
			<html><body>
				<div class="manga-ocr-button-overlay" data-page="001.webp" data-kind="sign"
					data-weight="bold" data-style="italic" data-transform="uppercase" data-font-scale="1.35"
					style="left: 20%; top: 15%; width: 40%; height: 10%; color: #cc0000; background-color: #ffeeee; font-weight: bold;"
					data-text="BOOM!!"></div>
			</body></html>
		""".trimIndent()
		val map = ManhuarmOverlayParser.parseChapterOcrMap(html)
		val box = ManhuarmOverlayParser.resolveBoxesForPage(map, "001.webp").single()
		assertEquals("BOOM!!", box.text)
		assertEquals("bold", box.fontWeight)
		assertEquals("italic", box.fontStyle)
		assertEquals("uppercase", box.textTransform)
		assertEquals(1.35f, box.fontScale, 0.001f)
		assertEquals("#cc0000", box.fillColor)
		assertEquals("#ffeeee", box.bgColor)
		assertTrue(box.isSign)
	}

	@Test
	fun `QidianChapterExtractor preserves all visible free preview paragraphs on VIP paywalled chapters`() {
		val vipWithPreviewHtml = """
			<html><body>
				<div class="vip-limit-wrap"><button class="j_subscribeBtn">Subscribe</button></div>
				<script id="vite-plugin-ssr_pageContext" type="application/json">
					{
						"pageContext": {
							"pageProps": {
								"pageData": {
									"chapterInfo": {
										"chapterName": "Chapter 88 Thunder",
										"vipStatus": 1,
										"isBuy": 0,
										"previewContent": "<p>First visible free preview paragraph above the VIP paywall.</p><p>Second visible free preview paragraph preserved completely.</p>"
									}
								}
							}
						}
					}
				</script>
			</body></html>
		""".trimIndent()
		val parsed = QidianChapterExtractor.extractFromHtml(vipWithPreviewHtml, "https://www.qidian.com/chapter/1/88/")
		assertTrue(parsed.isVipLocked)
		assertEquals(2, parsed.paragraphs.size)
		assertTrue(parsed.html.contains("First visible free preview paragraph"))
		assertTrue(parsed.html.contains("Second visible free preview paragraph"))
		assertTrue(parsed.html.contains(QidianChapterExtractor.VIP_NOTICE_MARKER))
		assertTrue(parsed.html.contains("<hr/>"))
	}

	@Test
	fun `SourceHealthCheckBot decodes HTML data URLs and builds manifest JSON cleanly`() {
		val html = "<html><body><p>Sample readable novel chapter text with sufficient length.</p></body></html>"
		val b64 = Base64.getEncoder().encodeToString(html.toByteArray(Charsets.UTF_8))
		val decoded = SourceHealthCheckBot.decodeHtmlDataUrl("data:text/html;charset=utf-8;base64,$b64")
		assertNotNull(decoded)
		assertTrue(decoded!!.contains("Sample readable novel chapter text"))

		val manifest = SourceHealthCheckBot.buildManifestJson(
			listOf(
				io.github.yomitsuapp.parsers.health.SourceHealthRecord("MANHUARM", "COMIC", SourceHealthStatus.FIRE, 1234L, "verified_3step"),
				io.github.yomitsuapp.parsers.health.SourceHealthRecord("DEADSRC", "ANIME", SourceHealthStatus.DARK_FIRE, 1234L, "empty_catalog"),
			),
			generatedAtMs = 5678L,
		)
		assertEquals(2, manifest.getInt("totalCount"))
		assertEquals(1, manifest.getInt("fireCount"))
		assertEquals(1, manifest.getInt("darkFireCount"))
		assertEquals("FIRE", manifest.getJSONArray("sources").getJSONObject(1).getString("status"))
		assertEquals("DARK_FIRE", manifest.getJSONArray("sources").getJSONObject(0).getString("status"))
	}
}
