package io.github.yomitsuapp.parsers.site.madara.en

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

@MangaSourceParser("DRAGONTEA", "DragonTea", "en")
internal class DragonTea(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.DRAGONTEA, "dragontea.ink") {

	override val datePattern = "MM/dd/yyyy"

	// The site's Cloudflare blocks the Android WebView outright (its "; wv" user agent), while a regular Chrome only
	// gets a challenge the app can solve: the same browser, without the WebView's markers
	override val userAgentKey = ConfigKey.UserAgent(
		context.getDefaultUserAgent().replace("; wv)", ")").replace(" Version/4.0", ""),
	)

	// DragonTea's Madara archive uses /novel/ rather than the default /manga/ path.
	override val listUrl = "novel/"

	// Match Keiyoushi Madara's filterNonMangaItems=true: omit novel/text-only entries.
	override val mangaChaptersOnly = true

	override fun onCreateConfig(keys: MutableCollection<ConfigKey<*>>) {
		super.onCreateConfig(keys)
		// Lets Kotatsu use its header-filtering Cloudflare WebView resolver for this source.
		keys.add(ConfigKey.InterceptCloudflare(defaultValue = true))
	}
}
