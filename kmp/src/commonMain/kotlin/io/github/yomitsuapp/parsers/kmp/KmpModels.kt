package io.github.yomitsuapp.parsers.kmp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

public enum class KmpMediaDomain(public val title: String) {
	COMIC("Comics"),
	NOVEL("Novels"),
	ANIME("Anime"),
	DONGHUA("Donghua"),
	DRAMA("Dramas"),
}

public data class KmpSource(
	val name: String,
	val title: String,
	val locale: String,
	val mediaDomain: KmpMediaDomain,
	val contentType: String,
	val isBroken: Boolean = false,
) {
	val isOneNovel: Boolean
		get() {
			val u = name.uppercase()
			return "ONENOVEL" in u || "MTLWORLD" in u || "SHADOWKNIGHT" in u
		}
}

public data class KmpSeries(
	val id: String,
	val title: String,
	val sourceName: String,
	val url: String,
	val coverUrl: String? = null,
	val description: String? = null,
	val mediaDomain: KmpMediaDomain = KmpMediaDomain.COMIC,
)

public data class KmpChapter(
	val id: String,
	val title: String,
	val number: String = "",
	val url: String,
)

public expect object KmpHttpBridge {
	public suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String
	public suspend fun postJson(url: String, jsonBody: String, headers: Map<String, String> = emptyMap()): String
	public suspend fun putText(
		url: String,
		body: String,
		contentType: String = "application/json",
		headers: Map<String, String> = emptyMap(),
	): Int
	public suspend fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray?
}

/**
 * Pure Kotlin Multiplatform live catalog helper backed by Darwin `NSURLSession` on iOS/iPadOS
 * and `HttpURLConnection` on JVM, querying public JSON/GraphQL APIs (MangaDex & AniList) plus
 * exposing the full 1,443-source YoMiTsu registry.
 */
public object KmpLiveCatalogClient {
	private val json = Json { ignoreUnknownKeys = true; isLenient = true }

	private fun encodeQuery(raw: String): String = buildString {
		for (ch in raw) {
			when {
				ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~' -> append(ch)
				ch == ' ' -> append("%20")
				else -> {
					val bytes = ch.toString().encodeToByteArray()
					for (b in bytes) {
						val v = b.toInt() and 0xFF
						append('%')
						append("0123456789ABCDEF"[v ushr 4])
						append("0123456789ABCDEF"[v and 0x0F])
					}
				}
			}
		}
	}

	public suspend fun fetchMangaDexPopularOrSearch(query: String = "", limit: Int = 24): List<KmpSeries> {
		val url = if (query.isBlank()) {
			"https://api.mangadex.org/manga?limit=$limit&order[followedCount]=desc&includes[]=cover_art"
		} else {
			"https://api.mangadex.org/manga?limit=$limit&title=${encodeQuery(query.trim())}&includes[]=cover_art"
		}
		val raw = KmpHttpBridge.get(url, mapOf("Accept" to "application/json", "User-Agent" to "YoMiTsu-KMP/5.3.0"))
		val root = json.parseToJsonElement(raw).jsonObject
		val data = root["data"] as? JsonArray ?: return emptyList()
		return data.mapNotNull { el ->
			val obj = el.jsonObject
			val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
			val attrs = obj["attributes"]?.jsonObject ?: return@mapNotNull null
			val titleObj = attrs["title"]?.jsonObject
			val title = titleObj?.get("en")?.jsonPrimitive?.contentOrNull
				?: titleObj?.values?.firstOrNull()?.jsonPrimitive?.contentOrNull
				?: "Untitled"
			val descObj = attrs["description"]?.jsonObject
			val desc = descObj?.get("en")?.jsonPrimitive?.contentOrNull
			val rels = obj["relationships"] as? JsonArray
			val coverFile = rels?.firstOrNull {
				it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "cover_art"
			}?.jsonObject?.get("attributes")?.jsonObject?.get("fileName")?.jsonPrimitive?.contentOrNull
			val coverUrl = coverFile?.let { "https://uploads.mangadex.org/covers/$id/$it.256.jpg" }
			KmpSeries(
				id = id,
				title = title,
				sourceName = "MANGADEX",
				url = "https://mangadex.org/title/$id",
				coverUrl = coverUrl,
				description = desc,
				mediaDomain = KmpMediaDomain.COMIC,
			)
		}
	}

	public suspend fun fetchMangaDexChapters(mangaId: String, limit: Int = 40): List<KmpChapter> {
		val url = "https://api.mangadex.org/manga/$mangaId/feed?limit=$limit&translatedLanguage[]=en&order[chapter]=desc"
		val raw = KmpHttpBridge.get(url, mapOf("Accept" to "application/json", "User-Agent" to "YoMiTsu-KMP/5.3.0"))
		val data = json.parseToJsonElement(raw).jsonObject["data"] as? JsonArray ?: return emptyList()
		return data.mapNotNull { el ->
			val obj = el.jsonObject
			val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
			val attrs = obj["attributes"]?.jsonObject ?: return@mapNotNull null
			val chNum = attrs["chapter"]?.jsonPrimitive?.contentOrNull.orEmpty()
			val title = attrs["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
			val display = buildString {
				if (chNum.isNotBlank()) append("Ch. $chNum")
				if (title.isNotBlank()) {
					if (isNotEmpty()) append(" — ")
					append(title)
				}
				if (isEmpty()) append("Chapter")
			}
			KmpChapter(id = id, title = display, number = chNum, url = "https://mangadex.org/chapter/$id")
		}
	}

	public suspend fun fetchAniListMedia(
		domain: KmpMediaDomain,
		query: String = "",
		limit: Int = 24,
	): List<KmpSeries> {
		val countryFilter = when (domain) {
			KmpMediaDomain.DONGHUA -> ", countryOfOrigin: \"CN\""
			else -> ", countryOfOrigin: \"JP\""
		}
		val type = if (domain == KmpMediaDomain.NOVEL) "MANGA" else "ANIME"
		val formatFilter = if (domain == KmpMediaDomain.NOVEL) ", format: NOVEL" else ""
		val safeSearch = query.trim().replace("\\", "\\\\").replace("\"", "\\\"")
		val searchArg = if (safeSearch.isBlank()) "" else ", search: \"$safeSearch\""
		val gql = """{"query":"query { Page(perPage: $limit) { media(type: $type, sort: POPULARITY_DESC$formatFilter$countryFilter$searchArg) { id title { english romaji } coverImage { large } description(asHtml: false) siteUrl } } }"}"""
		val raw = KmpHttpBridge.postJson("https://graphql.anilist.co", gql)
		val media = json.parseToJsonElement(raw).jsonObject["data"]
			?.jsonObject?.get("Page")
			?.jsonObject?.get("media") as? JsonArray ?: return emptyList()
		return media.mapNotNull { el ->
			val obj = el.jsonObject
			val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
			val tObj = obj["title"]?.jsonObject
			val title = tObj?.get("english")?.jsonPrimitive?.contentOrNull
				?: tObj?.get("romaji")?.jsonPrimitive?.contentOrNull
				?: "Untitled"
			val cover = obj["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull
			val desc = obj["description"]?.jsonPrimitive?.contentOrNull?.replace(Regex("<[^>]+>"), "")
			val siteUrl = obj["siteUrl"]?.jsonPrimitive?.contentOrNull ?: "https://anilist.co"
			KmpSeries(
				id = id,
				title = title,
				sourceName = "ANILIST_${domain.name}",
				url = siteUrl,
				coverUrl = cover,
				description = desc,
				mediaDomain = domain,
			)
		}
	}
}
