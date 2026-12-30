package io.github.yomitsuapp.parsers.registry

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.config.MangaSourceConfig
import io.github.yomitsuapp.parsers.core.ParsersBundleImpl
import io.github.yomitsuapp.parsers.core.StreamExtractor
import io.github.yomitsuapp.parsers.model.ContentRating
import io.github.yomitsuapp.parsers.model.MangaListFilter
import io.github.yomitsuapp.parsers.model.MediaDomain
import io.github.yomitsuapp.parsers.model.SortOrder
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import java.util.Base64

/**
 * Offline unit tests using purely synthetic local HTML/JSON fixtures (zero external network calls).
 */
@Execution(ExecutionMode.SAME_THREAD)
class ConfigurableStreamingParserTest {

	@AfterEach
	fun cleanup() {
		ConfigurableSourceRegistryLoader.clear()
	}

	private fun fakeContext(handler: (url: String, method: String, body: String) -> Pair<String, String>): MangaLoaderContext {
		val client = OkHttpClient.Builder()
			.addInterceptor(
				Interceptor { chain ->
					val req = chain.request()
					val buf = okio.Buffer()
					req.body?.writeTo(buf)
					val (mime, payload) = handler(req.url.toString(), req.method, buf.readUtf8())
					Response.Builder()
						.request(req)
						.protocol(Protocol.HTTP_1_1)
						.code(200)
						.message("OK")
						.body(payload.toResponseBody(mime.toMediaType()))
						.build()
				},
			)
			.build()

		return object : MangaLoaderContext() {
			override val cookieJar: CookieJar = CookieJar.NO_COOKIES
			override val httpClient: OkHttpClient = client
			override val parsers: io.github.yomitsuapp.parsers.ParsersBundle = ParsersBundleImpl
			override fun getConfig(source: io.github.yomitsuapp.parsers.model.MangaSource): MangaSourceConfig =
				object : MangaSourceConfig {
					override fun <T> get(key: ConfigKey<T>): T = key.defaultValue
				}
			override fun getDefaultUserAgent(): String = "YoMiTsu-Test/1.0"
			override fun requestBrowserAction(
				parser: io.github.yomitsuapp.parsers.MangaParser,
				url: String,
			): Nothing = error("unused")
			override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? = null
			override fun encodeBase64(data: ByteArray): String = java.util.Base64.getEncoder().encodeToString(data)
			override fun decodeBase64(data: String): ByteArray = java.util.Base64.getDecoder().decode(data)
			override fun getPreferredLocales(): List<java.util.Locale> = listOf(java.util.Locale.ENGLISH)
			override suspend fun evaluateJs(script: String): String? = null
			override fun redrawImageResponse(
				response: Response,
				redraw: (io.github.yomitsuapp.parsers.bitmap.Bitmap) -> io.github.yomitsuapp.parsers.bitmap.Bitmap,
			): Response = response
			override fun createBitmap(width: Int, height: Int): io.github.yomitsuapp.parsers.bitmap.Bitmap =
				error("unused")
		}
	}

	@Test
	fun wordpressAjaxEngineParsesCatalogSearchScopedEpisodesAndAjaxPlayer() = runTest {
		val manifestJson = """
			{
			  "version": 1,
			  "updatedAt": "2026-12-30T15:00:00Z",
			  "sources": [
			    {
			      "id": "SYNTH_WP",
			      "displayName": "Synthetic WP Portal",
			      "baseUrl": "https://wp.example.test",
			      "mediaDomain": "ANIME",
			      "isNsfw": true,
			      "contentRating": "ADULT",
			      "engineType": "WORDPRESS_AJAX",
			      "catalogPathTemplate": "/series/page/{page}/",
			      "searchPathTemplate": "/?s={query}&page={page}",
			      "cardSelector": "article.item",
			      "cardTitleSelector": "h3 a",
			      "cardUrlSelector": "a[href]",
			      "cardCoverSelector": "img",
			      "episodeContainerSelector": "ul.episodios",
			      "episodeItemSelector": "li",
			      "episodeTitleSelector": "a",
			      "episodeUrlSelector": "a[href]",
			      "serverTabSelector": ".dooplay_player_option",
			      "ajaxEndpoint": "/wp-admin/admin-ajax.php",
			      "ajaxAction": "doo_player_ajax",
			      "postIdAttribute": "data-post"
			    }
			  ]
			}
		""".trimIndent()

		val result = ConfigurableSourceRegistryLoader.registerRepositoryManifestJson("repo-a", manifestJson)
		assertEquals(1, result.registered.size)
		assertTrue(result.rejected.isEmpty())

		val src = result.registered.single()
		assertEquals(MediaDomain.ANIME, src.mediaDomain)
		assertTrue(src.isNsfw)
		assertEquals(ContentRating.ADULT, src.contentRating)
		assertTrue(ConfigurableSourceRegistryLoader.isNsfw("SYNTH_WP"))

		val ctx = fakeContext { url, method, body ->
			when {
				url.contains("/series/page/2/") -> "text/html" to """
					<html><body>
					  <article class="item">
					    <a href="/series/alpha-show/"><img data-src="https://cdn.example.test/alpha.jpg"/></a>
					    <h3><a href="/series/alpha-show/">Alpha Show</a></h3>
					  </article>
					</body></html>
				""".trimIndent()
				url.contains("?s=alpha") -> "text/html" to """
					<html><body>
					  <article class="item">
					    <h3><a href="/series/alpha-show/">Alpha Show Search Result</a></h3>
					  </article>
					</body></html>
				""".trimIndent()
				url.endsWith("/series/alpha-show/") -> "text/html" to """
					<html><body>
					  <h1>Alpha Show</h1>
					  <div class="wp-content"><p>Synthetic sci-fi adventure.</p></div>
					  <div class="genres"><a href="/genre/action">Action</a></div>
					  <ul class="episodios">
					    <li><a href="/episode/alpha-show-ep-1/">Episode 1</a></li>
					    <li><a href="/episode/alpha-show-ep-2/">Episode 2</a></li>
					  </ul>
					  <aside id="sidebar">
					    <ul class="episodios">
					      <li><a href="/episode/unrelated-sidebar-ep-99/">Wrong Sidebar Ep</a></li>
					    </ul>
					  </aside>
					</body></html>
				""".trimIndent()
				url.endsWith("/episode/alpha-show-ep-1/") -> "text/html" to """
					<html><body>
					  <div class="dooplay_player_option" data-post="42" data-nume="1" data-type="tv" data-server-name="AlphaCDN"></div>
					  <div class="dooplay_player_option" data-post="42" data-nume="2" data-type="tv" data-server-name="BetaMirror"></div>
					</body></html>
				""".trimIndent()
				method == "POST" && url.endsWith("/wp-admin/admin-ajax.php") -> {
					if (body.contains("nume=1")) {
						"application/json" to """{"embed_url":"https://stream.example.test/hls/master.m3u8"}"""
					} else {
						"text/html" to """<iframe src="https://embed.example.test/player/42"></iframe>"""
					}
				}
				else -> "text/html" to "<html></html>"
			}
		}

		val parser = ConfigurableSourceRegistryLoader.newParser(src, ctx)
		val list = parser.getList(offset = 24, order = SortOrder.UPDATED, filter = MangaListFilter())
		assertEquals(1, list.size)
		assertEquals("Alpha Show", list[0].title)
		assertEquals(ContentRating.ADULT, list[0].contentRating)

		val search = parser.getList(offset = 0, order = SortOrder.UPDATED, filter = MangaListFilter(query = "alpha"))
		assertEquals(1, search.size)
		assertEquals("Alpha Show Search Result", search[0].title)

		val details = parser.getDetails(list[0])
		assertEquals("Synthetic sci-fi adventure.", details.description)
		assertEquals(2, details.chapters?.size)
		assertFalse(details.chapters!!.any { it.title!!.contains("Sidebar") })

		val pages = parser.getPages(details.chapters!!.first())
		assertTrue(pages.any { it.url == "https://stream.example.test/hls/master.m3u8" && it.preview == "AlphaCDN" })
		assertTrue(pages.any { it.url == "https://embed.example.test/player/42" && it.preview == "BetaMirror" })
	}

	@Test
	fun htmlTemplateAndJsonApiEnginesAndCompositeBundleWorkOffline() = runTest {
		val manifest = RemoteRegistryManifest(
			version = 2,
			updatedAt = "2026-12-30T15:05:00Z",
			sources = listOf(
				ConfigurableStreamingSiteConfig(
					id = "SYNTH_HTML",
					displayName = "Synthetic HTML",
					baseUrl = "https://html.example.test",
					isNsfw = false,
					engineType = StreamingEngineType.HTML_TEMPLATE,
					cardSelector = ".card",
					cardTitleSelector = ".t",
					episodeContainerSelector = ".eps",
					episodeItemSelector = "a",
					episodeTitleSelector = "a",
					episodeUrlSelector = "a",
					videoSourceSelector = "video source[src]",
				),
				ConfigurableStreamingSiteConfig(
					id = "SYNTH_JSON",
					displayName = "Synthetic JSON",
					baseUrl = "https://api.example.test",
					isNsfw = true,
					engineType = StreamingEngineType.JSON_API,
					catalogPathTemplate = "/v1/shows?page={page}",
					jsonItemsPath = "data.items",
					jsonEpisodesPath = "data.episodes",
					jsonStreamsPath = "data.streams",
				),
				ConfigurableStreamingSiteConfig(
					id = "BAD_ENTRY",
					displayName = "Broken",
					baseUrl = "javascript:alert(1)",
				),
			),
		)
		val loaded = ConfigurableSourceRegistryLoader.registerRepositoryManifest("repo-b", manifest)
		assertEquals(2, loaded.registered.size)
		assertEquals(1, loaded.rejected.size)

		val composite = ConfigurableSourceRegistryLoader.createCompositeBundle(ParsersBundleImpl)
		assertNotNull(composite.findSource("SYNTH_HTML"))
		assertNotNull(composite.findSource("SYNTH_JSON"))
		assertNull(composite.findSource("BAD_ENTRY"))
		assertFalse(ConfigurableSourceRegistryLoader.isNsfw("SYNTH_HTML"))
		assertTrue(ConfigurableSourceRegistryLoader.isNsfw("SYNTH_JSON"))

		val ctx = fakeContext { url, _, _ ->
			when {
				url.startsWith("https://html.example.test/page/1/") -> "text/html" to
					"""<div class="card"><a href="/show/one/"><span class="t">Show One</span></a></div>"""
				url == "https://html.example.test/show/one/" -> "text/html" to
					"""<h1>Show One</h1><div class="eps"><a href="/watch/one-1/">Ep 1</a></div><div class="related"><a href="/watch/wrong/">Wrong</a></div>"""
				url == "https://html.example.test/watch/one-1/" -> "text/html" to
					"""<video><source src="https://cdn.example.test/one.mp4" label="1080p"/></video>"""
				url.startsWith("https://api.example.test/v1/shows") -> "application/json" to
					"""{"data":{"items":[{"title":"JSON Show","url":"/v1/show/1","cover":"https://cdn.example.test/j.png"}]}}"""
				url == "https://api.example.test/v1/show/1" -> "application/json" to
					"""{"data":{"description":"JSON desc","episodes":[{"title":"Ep 1","url":"/v1/ep/1"}]}}"""
				url == "https://api.example.test/v1/ep/1" -> "application/json" to
					"""{"data":{"streams":[{"url":"https://cdn.example.test/ep1.m3u8","label":"4K Direct"}]}}"""
				else -> "text/html" to ""
			}
		}

		val htmlParser = composite.newParser(composite.findSource("SYNTH_HTML")!!, ctx)
		val htmlList = htmlParser.getList(0, SortOrder.UPDATED, MangaListFilter())
		assertEquals("Show One", htmlList.single().title)
		val htmlEp = htmlParser.getDetails(htmlList.single()).chapters!!.single()
		assertEquals("Ep 1", htmlEp.title)
		assertEquals("https://cdn.example.test/one.mp4", htmlParser.getPages(htmlEp).first().url)

		val jsonParser = composite.newParser(composite.findSource("SYNTH_JSON")!!, ctx)
		val jsonList = jsonParser.getList(0, SortOrder.UPDATED, MangaListFilter())
		assertEquals("JSON Show", jsonList.single().title)
		val jsonEp = jsonParser.getDetails(jsonList.single()).chapters!!.single()
		assertEquals("https://cdn.example.test/ep1.m3u8", jsonParser.getPages(jsonEp).single().url)
		assertEquals("4K Direct", jsonParser.getPages(jsonEp).single().preview)

		ConfigurableSourceRegistryLoader.removeRepository("repo-b")
		assertNull(ConfigurableSourceRegistryLoader.findSource("SYNTH_HTML"))
	}

	@Test
	fun jsonApiSupportsBracketIndicesFallbackPathsPostBodyAndDefaultHeaders() = runTest {
		val manifestJson = """
			{
			  "version": 1,
			  "updatedAt": "2026-12-30T17:20:00Z",
			  "sources": [
			    {
			      "id": "SYNTH_POST_API",
			      "displayName": "Synthetic POST API",
			      "baseUrl": "https://post-api.example.test",
			      "mediaDomain": "ANIME",
			      "isNsfw": false,
			      "engineType": "JSON_API",
			      "catalogPathTemplate": "/api/v1/search",
			      "searchPathTemplate": "/api/v1/search",
			      "requestMethod": "POST",
			      "requestBodyTemplate": "{\"query\":\"{query}\",\"page\":{page},\"limit\":{limit}}",
			      "defaultHeaders": {
			        "Origin": "https://post-api.example.test",
			        "X-Requested-With": "XMLHttpRequest"
			      },
			      "jsonItemsPath": "missing.path|results.items",
			      "jsonTitleField": "name|title",
			      "jsonUrlField": "endpoint|url",
			      "jsonCoverField": "poster",
			      "jsonTagsField": "genres",
			      "jsonEpisodesPath": "data.episodes",
			      "jsonStreamsPath": "videos_manifest.servers[0].streams",
			      "jsonStreamUrlField": "url",
			      "jsonStreamLabelField": "server",
			      "jsonStreamQualityField": "height"
			    }
			  ]
			}
		""".trimIndent()
		val res = ConfigurableSourceRegistryLoader.registerRepositoryManifestJson("repo-post", manifestJson)
		assertEquals(1, res.registered.size)

		var sawPostHeader = false
		var sawPostBody = ""
		val ctx = fakeContext { url, method, body ->
			when {
				url.endsWith("/api/v1/search") && method == "POST" -> {
					sawPostBody = body
					"application/json" to """
						{
						  "results": {
						    "items": [
						      {"name": "Starlight Odysseia", "endpoint": "/api/v1/show/9", "poster": "https://cdn.example.test/s.jpg", "genres": ["Action", "Sci-Fi"]}
						    ]
						  }
						}
					""".trimIndent()
				}
				url.endsWith("/api/v1/show/9") -> "application/json" to """
					{"description":"Space epic","data":{"episodes":[{"title":"Episode 1","url":"/api/v1/ep/91"}]}}
				""".trimIndent()
				url.endsWith("/api/v1/ep/91") -> "application/json" to """
					{
					  "videos_manifest": {
					    "servers": [
					      {
					        "streams": [
					          {"url":"https://cdn.example.test/91/1080p.m3u8","server":"Primary","height":"1080p"}
					        ]
					      }
					    ]
					  }
					}
				""".trimIndent()
				else -> "application/json" to "{}"
			}
		}
		val src = res.registered.single()
		val parser = ConfigurableSourceRegistryLoader.newParser(src, ctx)
		val hdr = parser.getRequestHeaders()
		sawPostHeader = hdr["X-Requested-With"] == "XMLHttpRequest" && hdr["Origin"] == "https://post-api.example.test"
		assertTrue(sawPostHeader)

		val list = parser.getList(0, SortOrder.UPDATED, MangaListFilter(query = "starlight"))
		assertTrue(sawPostBody.contains("\"query\":\"starlight\""))
		assertEquals("Starlight Odysseia", list.single().title)
		assertEquals(setOf("Action", "Sci-Fi"), list.single().tags.map { it.title }.toSet())

		val details = parser.getDetails(list.single())
		val pages = parser.getPages(details.chapters!!.single())
		assertEquals("https://cdn.example.test/91/1080p.m3u8", pages.single().url)
		assertEquals("Primary (1080p)", pages.single().preview)
	}

	@Test
	fun htmlTailwindEscapingWordPressBase64AndStreamExtractorWork() = runTest {
		val iframeB64 = Base64.getEncoder().encodeToString("""<iframe src="https://megacloud.example.test/e/77"></iframe>""".toByteArray())
		val wpManifest = RemoteRegistryManifest(
			version = 1,
			sources = listOf(
				ConfigurableStreamingSiteConfig(
					id = "SYNTH_WP_B64",
					displayName = "WP Escaped",
					baseUrl = "https://wp-b64.example.test",
					engineType = StreamingEngineType.WORDPRESS_AJAX,
					cardSelector = "div.missing || article.w-[200px]",
					cardTitleSelector = "h2.sm:text-lg || h3",
					episodeContainerSelector = "div.eps",
					episodeItemSelector = "a",
					serverTabSelector = ".srv",
					ajaxEndpoint = "/wp-admin/admin-ajax.php",
					ajaxAction = "doo_player_ajax",
				),
			),
		)
		val src = ConfigurableSourceRegistryLoader.registerRepositoryManifest("repo-wp2", wpManifest).registered.single()
		val ctx = fakeContext { url, method, _ ->
			when {
				url.endsWith("/page/1/") -> "text/html" to
					"""<article class="w-[200px]"><a href="/show/tw/"><h2 class="sm:text-lg">Tailwind Show</h2></a></article>"""
				url.endsWith("/show/tw/") -> "text/html" to
					"""<h1>Tailwind Show</h1><div class="eps"><a href="/ep/tw-1/">Ep 1</a></div>"""
				url.endsWith("/ep/tw-1/") -> "text/html" to
					"""<div class="srv" data-post="5" data-nume="1" data-action="custom_player" data-server-name="B64Srv"></div>"""
				method == "POST" && url.endsWith("/wp-admin/admin-ajax.php") -> "application/json" to
					"""{"embed_url":"$iframeB64"}"""
				else -> "text/html" to ""
			}
		}
		val parser = ConfigurableSourceRegistryLoader.newParser(src, ctx)
		val list = parser.getList(0, SortOrder.UPDATED, MangaListFilter())
		assertEquals("Tailwind Show", list.single().title)
		val ep = parser.getDetails(list.single()).chapters!!.single()
		val pages = parser.getPages(ep)
		assertTrue(pages.any { it.url == "https://megacloud.example.test/e/77" && it.preview == "B64Srv" })

		// StreamExtractor: quality-labeled JWPlayer objects, Unicode-escaped iframe, and atob()
		val atobM3u8 = Base64.getEncoder().encodeToString("https://cdn.example.test/atob/master.m3u8".toByteArray())
		val html = """
			<html><body>
			  <script>
			    var cfg = { sources: [ { "file": "https:\/\/cdn.example.test\/v\/1080.mp4", "label": "1080p" } ] };
			    var esc = "\u003ciframe src=\"https://kwik.example.test/e/123\"\u003e\u003c/iframe\u003e";
			    var b = atob("$atobM3u8");
			  </script>
			</body></html>
		""".trimIndent()
		val streams = StreamExtractor.extractStreams(Jsoup.parse(html), "https://site.example.test/ep/1")
		assertTrue(streams.any { it.url == "https://cdn.example.test/v/1080.mp4" && it.label == "1080p" })
		assertTrue(streams.any { it.url == "https://cdn.example.test/atob/master.m3u8" })
		assertEquals("MegaCloud", StreamExtractor.formatHostLabel("https://megacloud.tv/embed-2/e-1/abc"))
		assertEquals("Kwik", StreamExtractor.formatHostLabel("https://kwik.si/e/abc"))
	}

	@Test
	fun mangayomiJsEngineExecutesSelfContainedProviderWithClientBridge() = runTest {
		val jsCode = """
			function getList(args, client) {
				var r = client.get(args.baseUrl + '/js-list?p=' + args.page);
				var data = JSON.parse(r.body);
				return data.items;
			}
			function getDetails(args, client) {
				var r = client.get(args.baseUrl + args.url);
				return JSON.parse(r.body);
			}
			function getPages(args, client) {
				var r = client.get(args.baseUrl + args.url);
				return JSON.parse(r.body).streams;
			}
		""".trimIndent()
		val cfg = ConfigurableStreamingSiteConfig(
			id = "SYNTH_JS",
			displayName = "Synthetic JS",
			baseUrl = "https://js.example.test",
			engineType = StreamingEngineType.MANGAYOMI_JS,
			jsSource = jsCode,
		)
		val src = ConfigurableSourceRegistryLoader.registerRepositoryManifest(
			"repo-js",
			RemoteRegistryManifest(version = 1, sources = listOf(cfg)),
		).registered.single()

		val httpClient = OkHttpClient.Builder()
			.addInterceptor(
				Interceptor { chain ->
					val req = chain.request()
					val payload = when {
						req.url.toString().contains("/js-list") ->
							"""{"items":[{"title":"JS Anime","url":"/show/1","cover":"https://cdn.example.test/js.png"}]}"""
						req.url.toString().endsWith("/show/1") ->
							"""{"title":"JS Anime","description":"From QuickJS","episodes":[{"title":"Ep 1","url":"/ep/1"}]}"""
						req.url.toString().endsWith("/ep/1") ->
							"""{"streams":[{"url":"https://cdn.example.test/js/ep1.m3u8","label":"1080p HLS"}]}"""
						else -> "{}"
					}
					Response.Builder()
						.request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
						.body(payload.toResponseBody("application/json".toMediaType()))
						.build()
				},
			)
			.build()

		val jsCtx = object : MangaLoaderContext() {
			override val cookieJar: CookieJar = CookieJar.NO_COOKIES
			override val httpClient: OkHttpClient = httpClient
			override val parsers: io.github.yomitsuapp.parsers.ParsersBundle = ParsersBundleImpl
			override fun getConfig(source: io.github.yomitsuapp.parsers.model.MangaSource): MangaSourceConfig =
				object : MangaSourceConfig { override fun <T> get(key: ConfigKey<T>): T = key.defaultValue }
			override fun getDefaultUserAgent(): String = "YoMiTsu-Test/1.0"
			override fun requestBrowserAction(parser: io.github.yomitsuapp.parsers.MangaParser, url: String): Nothing = error("unused")
			override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? =
				com.koushikdutta.quack.QuackContext.create().use { qjs -> qjs.evaluate(script)?.toString() }
			override suspend fun evaluateJs(script: String): String? =
				com.koushikdutta.quack.QuackContext.create().use { qjs -> qjs.evaluate(script)?.toString() }
			override fun encodeBase64(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
			override fun decodeBase64(data: String): ByteArray = Base64.getDecoder().decode(data)
			override fun getPreferredLocales(): List<java.util.Locale> = listOf(java.util.Locale.ENGLISH)
			override fun redrawImageResponse(response: Response, redraw: (io.github.yomitsuapp.parsers.bitmap.Bitmap) -> io.github.yomitsuapp.parsers.bitmap.Bitmap): Response = response
			override fun createBitmap(width: Int, height: Int): io.github.yomitsuapp.parsers.bitmap.Bitmap = error("unused")
		}

		val parser = ConfigurableSourceRegistryLoader.newParser(src, jsCtx)
		val list = parser.getList(0, SortOrder.UPDATED, MangaListFilter())
		assertEquals("JS Anime", list.single().title)
		val details = parser.getDetails(list.single())
		assertEquals("From QuickJS", details.description)
		val pages = parser.getPages(details.chapters!!.single())
		assertEquals("https://cdn.example.test/js/ep1.m3u8", pages.single().url)
		assertEquals("1080p HLS", pages.single().preview)
	}

	@Test
	fun bundledClasspathRegistryLoadsAutomaticallyAndOtaOverridesWithoutClearing() {
		ConfigurableSourceRegistryLoader.reloadBundled()
		val bundledIds = ConfigurableSourceRegistryLoader.sources.map { it.name }.toSet()
		assertTrue(bundledIds.contains("TWODHIVE"), "Expected TWODHIVE in bundled registry")
		assertTrue(bundledIds.contains("KUROKO"), "Expected KUROKO in bundled registry")
		assertFalse(ConfigurableSourceRegistryLoader.isNsfw("TWODHIVE"))
		assertFalse(ConfigurableSourceRegistryLoader.isNsfw("KUROKO"))

		// OTA repository can override a bundled entry and reverting removes only the OTA override.
		val override = RemoteRegistryManifest(
			version = 2,
			sources = listOf(
				ConfigurableStreamingSiteConfig(
					id = "TWODHIVE",
					displayName = "2DHive OTA",
					baseUrl = "https://2dhive.com",
					isNsfw = false,
				),
			),
		)
		ConfigurableSourceRegistryLoader.registerRepositoryManifest("ota-repo", override)
		assertEquals("2DHive OTA", ConfigurableSourceRegistryLoader.findSource("TWODHIVE")?.title)

		ConfigurableSourceRegistryLoader.removeRepository(ConfigurableSourceRegistryLoader.BUNDLED_REPO_KEY)
		assertNotNull(ConfigurableSourceRegistryLoader.findSource("KUROKO"))

		ConfigurableSourceRegistryLoader.removeRepository("ota-repo")
		assertEquals("2DHive", ConfigurableSourceRegistryLoader.findSource("TWODHIVE")?.title)
	}

	@Test
	@EnabledIfSystemProperty(named = "yomitsu.liveRegistry", matches = "true")
	fun liveVerifyBundledGeneralAnimeSources() = runTest {
		ConfigurableSourceRegistryLoader.reloadBundled()
		val http = OkHttpClient.Builder().followRedirects(true).build()
		val liveCtx = object : MangaLoaderContext() {
			override val cookieJar: CookieJar = CookieJar.NO_COOKIES
			override val httpClient: OkHttpClient = http
			override val parsers: io.github.yomitsuapp.parsers.ParsersBundle = ParsersBundleImpl
			override fun getConfig(source: io.github.yomitsuapp.parsers.model.MangaSource): MangaSourceConfig =
				object : MangaSourceConfig { override fun <T> get(key: ConfigKey<T>): T = key.defaultValue }
			override fun getDefaultUserAgent(): String =
				"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
			override fun requestBrowserAction(parser: io.github.yomitsuapp.parsers.MangaParser, url: String): Nothing = error("unused")
			override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? = null
			override suspend fun evaluateJs(script: String): String? = null
			override fun encodeBase64(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
			override fun decodeBase64(data: String): ByteArray = Base64.getDecoder().decode(data)
			override fun getPreferredLocales(): List<java.util.Locale> = listOf(java.util.Locale.ENGLISH)
			override fun redrawImageResponse(response: Response, redraw: (io.github.yomitsuapp.parsers.bitmap.Bitmap) -> io.github.yomitsuapp.parsers.bitmap.Bitmap): Response = response
			override fun createBitmap(width: Int, height: Int): io.github.yomitsuapp.parsers.bitmap.Bitmap = error("unused")
		}
		for (id in listOf("TWODHIVE", "KUROKO")) {
			val src = ConfigurableSourceRegistryLoader.findSource(id)!!
			val parser = ConfigurableSourceRegistryLoader.newParser(src, liveCtx)
			val list = parser.getList(0, SortOrder.UPDATED, MangaListFilter())
			val search = parser.getList(0, SortOrder.UPDATED, MangaListFilter(query = "naruto"))
			val details = parser.getDetails(list.first())
			val firstEp = details.chapters?.firstOrNull()
			val pages = firstEp?.let { parser.getPages(it) }.orEmpty()
			println("LIVE $id list=${list.size} search=${search.size} eps=${details.chapters?.size ?: 0} pages=${pages.size} firstPage=${pages.firstOrNull()?.url}")
			assertTrue(list.isNotEmpty(), "$id catalog empty")
			assertTrue(search.isNotEmpty(), "$id search empty")
			assertTrue(!details.chapters.isNullOrEmpty(), "$id episodes empty")
			assertTrue(pages.isNotEmpty(), "$id pages empty")
		}
	}
}
