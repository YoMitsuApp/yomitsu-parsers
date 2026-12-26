package io.github.yomitsuapp.parsers.site.madara.es

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.exception.ParseException
import io.github.yomitsuapp.parsers.model.MangaChapter
import io.github.yomitsuapp.parsers.model.MangaPage
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser
import io.github.yomitsuapp.parsers.util.generateUid
import io.github.yomitsuapp.parsers.util.parseHtml
import io.github.yomitsuapp.parsers.util.toAbsoluteUrl

@MangaSourceParser("MANHWAONLINE", "ManhwaOnline", "es")
internal class ManhwaOnline(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.MANHWAONLINE, "manhwa-online.com") {

	override val datePattern = "MMMM dd, yyyy"

	private val imageArrayRegex = Regex("""_d\s*=\s*\[(.*?)]\s*;""")
	private val xorKeyRegex = Regex("""return\(a\^(\d+)\)""")

	override suspend fun getPages(chapter: MangaChapter): List<MangaPage> {
		val fullUrl = chapter.url.toAbsoluteUrl(domain)
		val doc = webClient.httpGet(fullUrl).parseHtml()
		val scriptData = doc.getElementById("mowl-shield")
			?.data()
			?.takeIf { it.isNotBlank() }
			?: throw ParseException("Cannot find image decoder script", fullUrl)

		val xorKey = xorKeyRegex.find(scriptData)
			?.groupValues
			?.getOrNull(1)
			?.toIntOrNull()
			?: throw ParseException("Cannot extract xor key", fullUrl)

		val encodedArray = imageArrayRegex.find(scriptData)
			?.groupValues
			?.getOrNull(1)
			?: throw ParseException("Cannot extract encoded images array", fullUrl)

		val pages = encodedArray
			.split(',')
			.mapNotNull { token ->
				token.trim().removeSurrounding("\"").removeSurrounding("'").takeIf { it.isNotBlank() }
			}
			.mapIndexedNotNull { index, encoded ->
				val decodedUrl = runCatching {
					context.decodeBase64(encoded).map { byte ->
						((byte.toInt() and 0xFF) xor xorKey).toChar()
					}.joinToString("")
				}.getOrNull()?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null

				MangaPage(
					id = generateUid(decodedUrl),
					url = decodedUrl,
					preview = null,
					source = source,
				)
			}

		if (pages.isEmpty()) {
			throw ParseException("No pages extracted", fullUrl)
		}
		return pages
	}
}
