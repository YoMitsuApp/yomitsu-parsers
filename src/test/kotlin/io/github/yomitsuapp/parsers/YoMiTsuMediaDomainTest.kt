package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MediaDomain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

internal class YoMiTsuMediaDomainTest {

	@Test
	fun `existing comic parsers default to MediaDomain COMIC`() {
		assertEquals(MediaDomain.COMIC, MangaParserSource.MANGADEX.mediaDomain)
	}

	@Test
	fun `all YoMiTsu novel anime donghua and drama sources map to their MediaDomain`() {
		val expected = mapOf(
			"SONICMTL" to MediaDomain.NOVEL,
			"ONENOVEL" to MediaDomain.NOVEL,
			"WTRLAB" to MediaDomain.NOVEL,
			"NOVELHALL" to MediaDomain.NOVEL,
			"NOVGO" to MediaDomain.NOVEL,
			"NOVELBUDDY" to MediaDomain.NOVEL,
			"ANIMEXIN" to MediaDomain.DONGHUA,
			"DONGHUASTREAM" to MediaDomain.DONGHUA,
			"DONGHUAWORLD" to MediaDomain.DONGHUA,
			"LUCIFERDONGHUA" to MediaDomain.DONGHUA,
			"ANILISTANIME" to MediaDomain.ANIME,
			"HIANIME" to MediaDomain.ANIME,
			"DRAMACOOL" to MediaDomain.DRAMA,
			"KISSKH" to MediaDomain.DRAMA,
			"ASIANC" to MediaDomain.DRAMA,
			"MYASIANTV" to MediaDomain.DRAMA,
			"DRAMAHQ" to MediaDomain.DRAMA,
		)
		for ((name, domain) in expected) {
			val source = ParsersBundleImpl.findSource(name)
			assertNotNull(source, "Missing source: $name")
			assertEquals(domain, source!!.mediaDomain, "Wrong domain for $name")
			val parser = ParsersBundleImpl.newParser(source, MangaLoaderContextMock)
			assertEquals(source, parser.source)
		}
	}
}
