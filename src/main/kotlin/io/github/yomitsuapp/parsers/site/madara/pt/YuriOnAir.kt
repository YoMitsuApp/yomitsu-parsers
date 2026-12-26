package io.github.yomitsuapp.parsers.site.madara.pt

import okhttp3.Interceptor
import okhttp3.Response
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaSourceParser
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.site.madara.MadaraParser

@MangaSourceParser("YURIONAIR", "Yuri On Air", "pt")
internal class YURIONAIR(context: MangaLoaderContext) :
	MadaraParser(context, MangaParserSource.YURIONAIR, "yurionair.top", 20) {

	override val withoutAjax = true
	override val datePattern = "dd/MM/yyyy"
	override val tagPrefix = "manga-genero/"

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val url = request.url
		if (!url.host.endsWith("staticflickr.com")) {
			return chain.proceed(request)
		}
		// Flickr serves "_o" downsized; "_6k" returns the largest version it holds
		val upgradedPath = url.encodedPath.replace(ORIGINAL_SIZE, "_6k.")
		val upgradedRequest = request.newBuilder()
			.url(url.newBuilder().host("live.staticflickr.com").encodedPath(upgradedPath).build())
			.header("Referer", "https://$domain/")
			.build()
		val response = chain.proceed(upgradedRequest)
		if (response.code != 404 || upgradedPath == url.encodedPath) {
			return response
		}
		response.close()
		val fallbackRequest = upgradedRequest.newBuilder()
			.url(upgradedRequest.url.newBuilder().encodedPath(url.encodedPath).build())
			.build()
		return chain.proceed(fallbackRequest)
	}

	private companion object {
		private val ORIGINAL_SIZE = Regex("_o\\.(?=[a-z]+$)")
	}
}
