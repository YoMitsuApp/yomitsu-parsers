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
			"QIDIAN" to MediaDomain.NOVEL,
			"WUXIACLICK" to MediaDomain.NOVEL,
			"NOVELFULL" to MediaDomain.NOVEL,
			"ALLNOVEL" to MediaDomain.NOVEL,
			"READNOVELFULL" to MediaDomain.NOVEL,
			"FREEWEBNOVEL" to MediaDomain.NOVEL,
			"LIBREAD" to MediaDomain.NOVEL,
			"FANMTL" to MediaDomain.NOVEL,
			"WUXIABOX" to MediaDomain.NOVEL,
			"NOVELNICE" to MediaDomain.NOVEL,
			"MTLNOVELME" to MediaDomain.NOVEL,
			"MTLBOOKS" to MediaDomain.NOVEL,
			"LNMTL" to MediaDomain.NOVEL,
			"NOVELPIA" to MediaDomain.NOVEL,
			"PAWREAD" to MediaDomain.NOVEL,
			"READONLINEFREEBOOK" to MediaDomain.NOVEL,
			"HIRAETH" to MediaDomain.NOVEL,
			"NOBADNOVEL" to MediaDomain.NOVEL,
			"ANIMEXIN" to MediaDomain.DONGHUA,
			"ANILISTDONGHUA" to MediaDomain.DONGHUA,
			"DONGHUASTREAM" to MediaDomain.DONGHUA,
			"DONGHUA4K" to MediaDomain.DONGHUA,
			"ANIMEKHOR" to MediaDomain.DONGHUA,
			"LMANIME" to MediaDomain.DONGHUA,
			"CHIKIANIMATION" to MediaDomain.DONGHUA,
			"ANIME4I" to MediaDomain.DONGHUA,
			"MYDONGHUA" to MediaDomain.DONGHUA,
			"NARULDONGHUA" to MediaDomain.DONGHUA,
			"WOWTOPIX" to MediaDomain.DONGHUA,
			"DONGHUAWORLD" to MediaDomain.DONGHUA,
			"LUCIFERDONGHUA" to MediaDomain.DONGHUA,
			"ANIMEKILL" to MediaDomain.DONGHUA,
			"DONGHUANATION" to MediaDomain.DONGHUA,
			"ANILISTANIME" to MediaDomain.ANIME,
			"HIANIME" to MediaDomain.ANIME,
			"ANIMECUBE" to MediaDomain.ANIME,
			"ANIMELOADS" to MediaDomain.ANIME,
			"DRAMACOOL" to MediaDomain.DRAMA,
			"KISSKH" to MediaDomain.DRAMA,
			"ASIANC" to MediaDomain.DRAMA,
			"ASIANLOAD" to MediaDomain.DRAMA,
			"DRAMANICE" to MediaDomain.DRAMA,
			"KISSASIA" to MediaDomain.DRAMA,
			"KISSBAE" to MediaDomain.DRAMA,
			"KSHOW123" to MediaDomain.DRAMA,
			"ONETOUCHTV" to MediaDomain.DRAMA,
			"ONLYKDRAMA" to MediaDomain.DRAMA,
			"DRAMADEX" to MediaDomain.DRAMA,
			"DRAMAHQ" to MediaDomain.DRAMA,
			"MKVDRAMA" to MediaDomain.DRAMA,
			"DRAMADAY" to MediaDomain.DRAMA,
			"MYASIANTV" to MediaDomain.DRAMA,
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
