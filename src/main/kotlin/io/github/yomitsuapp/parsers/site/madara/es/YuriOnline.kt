package io.github.yomitsuapp.parsers.site.madara.es

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.MangaTag
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.attrOrNull
import io.github.yomitsuapp.parsers.util.mapNotNullToSet
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.selectFirstOrThrow
import io.github.yomitsuapp.parsers.util.textOrNull
import io.github.yomitsuapp.parsers.util.toTitleCase

@MangaSourceParser("YURIONLINE", "YuriOnline", "es")
internal class YuriOnline(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.YURIONLINE, "yuri-online.com", 42) {

	override suspend fun fetchAvailableTags(): Set<MangaTag> {
		val doc = webClient.httpGet("https://$domain/$listUrl").parseHtml()
		val root = doc.body().selectFirstOrThrow("div.form-group.checkbox-group")
		val list = root.select("div.checkbox")
		val keySet = HashSet<String>(list.size)
		return list.mapNotNullToSet { div ->
			val input = div.selectFirst("input[name='genre[]']") ?: return@mapNotNullToSet null
			val label = div.selectFirst("label") ?: return@mapNotNullToSet null
			val key = input.attrOrNull("value")?.trim() ?: return@mapNotNullToSet null
			if (key.isEmpty() || !keySet.add(key)) {
				return@mapNotNullToSet null
			}
			MangaTag(
				key = key,
				title = (label.textOrNull() ?: key).toTitleCase(sourceLocale),
				source = source,
			)
		}
	}
}
