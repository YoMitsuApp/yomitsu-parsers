package io.github.yomitsuapp.parsers.kmp

import kotlin.test.Test
import kotlin.test.assertTrue

class KmpParsersTest {
	@Test
	fun registryContainsAllDomains() {
		assertTrue(YoMiTsuKmpSources.all.size > 1400, "Expected > 1400 sources")
		for (domain in KmpMediaDomain.entries) {
			assertTrue(
				YoMiTsuKmpSources.all.any { it.mediaDomain == domain },
				"Expected at least one source for $domain",
			)
		}
	}
}
