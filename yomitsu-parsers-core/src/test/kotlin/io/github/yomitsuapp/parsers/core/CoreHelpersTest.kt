package io.github.yomitsuapp.parsers.core

import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

internal class CoreHelpersTest {

	@Test
	fun `panel world maps related headings accurately`() {
		assertEquals("Related Donghua", PanelWorld.relatedHeadingForDomain("DONGHUA"))
		assertEquals("Related Anime", PanelWorld.relatedHeadingForDomain("ANIME"))
		assertEquals("Related Novel", PanelWorld.relatedHeadingForDomain("NOVEL"))
		assertEquals("Related Drama", PanelWorld.relatedHeadingForDomain("DRAMA"))
		assertEquals("Related Comic", PanelWorld.relatedHeadingForDomain("COMIC"))
		assertEquals("Related Comic", PanelWorld.relatedHeadingForDomain(null))
	}

	@Test
	fun `stream extractor decodes base64 mirrors and inline player json`() {
		val iframe = """<iframe src="//ok.ru/videoembed/123456789" allowfullscreen></iframe>"""
		val b64 = Base64.getEncoder().encodeToString(iframe.toByteArray(Charsets.UTF_8)).trimEnd('=')
		val html = """
			<html><body>
			<select class="mirror">
				<option value="$b64">Ok.ru • Sub</option>
			</select>
			<script>
				var player = { file: "https:\/\/cdn.example.com\/ep1\/master.m3u8?token=abc" };
			</script>
			<div class="soraurlx"><strong>1080p</strong> <a href="https://www.mediafire.com/file/abc/ep1.mp4">MediaFire</a></div>
			</body></html>
		""".trimIndent()
		val doc = Jsoup.parse(html, "https://donghua.example/ep-1/")
		val streams = StreamExtractor.extractStreams(doc, "https://donghua.example/ep-1/")
		assertTrue(streams.isNotEmpty())
		assertTrue(streams.first().isDirectMedia)
		assertEquals("https://cdn.example.com/ep1/master.m3u8?token=abc", streams.first().url)
		assertEquals("https://donghua.example/ep-1/", streams.first().headers["Referer"])
		assertTrue(streams.any { it.url == "https://ok.ru/videoembed/123456789" && it.label == "Ok.ru • Sub" })

		val dls = DownloadLinkExtractor.extractDownloads(doc, "https://donghua.example/ep-1/")
		assertEquals(1, dls.size)
		assertEquals("1080P", dls.first().quality)
		assertEquals("MediaFire", dls.first().host)
	}

	@Test
	fun `novel chapter cleaner strips hidden decoys watermarks and zero width chars`() {
		val zwsp = "\u200B"
		val html = """
			<div id="content">
				<script>alert('ad')</script>
				<p style="display:none">Secret decoy text</p>
				<p>Visit pirate-site.example for extra chapters!</p>
				<p>The${zwsp} hero stepped forward.</p>
				<p>A golden sword appeared.</p>
			</div>
		""".trimIndent()
		val el = Jsoup.parse(html, "https://novel.example/ch1").selectFirst("#content")!!
		val cleaned = NovelChapterCleaner.cleanElementToHtml(el, "https://novel.example/ch1")
		assertFalse(cleaned.contains("alert("))
		assertFalse(cleaned.contains("Secret decoy"))
		assertFalse(cleaned.contains("pirate-site.example"))
		assertFalse(cleaned.contains("\u200B"))
		assertTrue(cleaned.contains("The hero stepped forward."))
		assertTrue(cleaned.contains("A golden sword appeared."))
	}

	@Test
	fun `cloudflare detector identifies challenge responses without bypassing`() {
		assertTrue(CloudflareDetector.isChallengeResponse(403, "challenge", ""))
		assertTrue(CloudflareDetector.isChallengeResponse(403, null, "<title>Just a moment...</title>"))
		assertTrue(CloudflareDetector.isChallengeResponse(503, null, "cf-browser-verification"))
		assertFalse(CloudflareDetector.isChallengeResponse(200, null, "<html><body>Normal page</body></html>"))
	}
}
