package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MediaDomain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

internal class ModularRegistrySmokeTest {

	@Test
	fun `rawkuma and komiku parsers resolve to updated domains`() {
		val rawkuma = ParsersBundleImpl.newParser(MangaParserSource.RAWKUMA, MangaLoaderContextMock)
		assertEquals("rawkuma.net", rawkuma.domain)
		assertEquals(MediaDomain.COMIC, rawkuma.source.mediaDomain)

		val komiku = ParsersBundleImpl.newParser(MangaParserSource.KOMIKU, MangaLoaderContextMock)
		assertEquals("komiku.to", komiku.domain)
		assertEquals(MediaDomain.COMIC, komiku.source.mediaDomain)

		val qidian = ParsersBundleImpl.findSource("QIDIAN")
		assertNotNull(qidian)
		assertEquals(MediaDomain.NOVEL, qidian!!.mediaDomain)

		val anilistDonghua = ParsersBundleImpl.findSource("ANILISTDONGHUA")
		assertNotNull(anilistDonghua)
		assertEquals(MediaDomain.DONGHUA, anilistDonghua!!.mediaDomain)
	}
}
