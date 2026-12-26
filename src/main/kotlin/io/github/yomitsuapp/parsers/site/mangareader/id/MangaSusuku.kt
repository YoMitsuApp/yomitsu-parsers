package io.github.yomitsuapp.parsers.site.mangareader.id

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.internal.closeQuietly
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.ContentType
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.mangareader.MangaReaderParser
import io.github.yomitsuapp.parsers.util.*
import java.util.*

@MangaSourceParser("MANGASUSUKU", "MangaSusuku", "id", ContentType.HENTAI)
internal class MangaSusuku(context: MangaLoaderContext) :
	MangaReaderParser(context, MangaParserSource.MANGASUSUKU, "mangasusuku.com", pageSize = 20, searchPageSize = 20) {
	override val listUrl = "/komik"
	override val datePattern = "MMM d, yyyy"
	override val sourceLocale: Locale = Locale.ENGLISH

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val response = chain.proceed(request)
		val isSucuriChallenge = response.code == 307 ||
			(response.header("x-sucuri-cache").isNullOrEmpty() &&
				(response.header("x-sucuri-id") != null ||
					response.header("Server")?.contains("Sucuri", ignoreCase = true) == true))
		if (!isSucuriChallenge || request.url.host != domain) {
			return response
		}
		if (response.mimeType?.endsWith("/html") == false) {
			return response
		}
		val script = response.copy().parseHtml().select("script").firstNotNullOfOrNull { s ->
			s.data().takeIf { it.contains("sucuri_cloudproxy_js") }
		} ?: return response

		val cookie = runBlocking {
			mutex.withLock {
				val wrappedScript = """
					(function() {
						var __cookie = "";
						var __doc = {
							set cookie(v) { __cookie = v; },
							get cookie() { return __cookie; }
						};
						var __loc = { reload: function() {} };
						var __e = function(code) {
							return (new Function("document", "location", code))(__doc, __loc);
						};
						${script.replace("e=eval", "e=__e")}
						return __cookie;
					})();
				""".trimIndent()
				val cookieStr = context.evaluateJs("https://$domain/", wrappedScript, 10000L)
					?.takeIf { it.isNotBlank() }
				cookieStr?.let { Cookie.parse(request.url, it) }
			}
		} ?: return response

		context.cookieJar.insertCookie(domain, cookie)
		response.closeQuietly()
		return chain.proceed(request.newBuilder().build())
	}
}
