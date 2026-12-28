package io.github.yomitsuapp.parsers.kmp

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

public const val YOMITSU_PORTABLE_BACKUP_SCHEMA_VERSION: Int = 1

@Serializable
public data class PortableFavorite(
	val id: String,
	val sourceName: String,
	val title: String,
	val url: String,
	val publicUrl: String = url,
	val coverUrl: String? = null,
	val worldId: String = "comic",
	val categoryId: String = "default",
	val updatedAtMs: Long = 0L,
)

@Serializable
public data class PortableHistoryItem(
	val id: String,
	val sourceName: String,
	val title: String,
	val url: String,
	val publicUrl: String = url,
	val coverUrl: String? = null,
	val worldId: String = "comic",
	val lastChapterTitle: String? = null,
	val lastChapterUrl: String? = null,
	val progress: Float = 0f,
	val updatedAtMs: Long = 0L,
)

@Serializable
public data class PortableCategory(
	val id: String,
	val title: String,
	val worldId: String = "main",
	val sortOrder: Int = 0,
	val updatedAtMs: Long = 0L,
)

@Serializable
public data class PortableReaderPrefs(
	val splashPresetId: String = "book_to_phone",
	val reduceMotion: Boolean = false,
	val themeId: String = "midnight_neko",
	val readerMode: String = "webtoon",
	val fontScale: Float = 1.0f,
	val updatedAtMs: Long = 0L,
)

@Serializable
public data class PortableBackupPayload(
	val schemaVersion: Int = YOMITSU_PORTABLE_BACKUP_SCHEMA_VERSION,
	val appVersion: String = "5.3.0",
	val exportedAtEpochMs: Long = 0L,
	val devicePlatform: String = "kmp",
	val favorites: List<PortableFavorite> = emptyList(),
	val history: List<PortableHistoryItem> = emptyList(),
	val categories: List<PortableCategory> = emptyList(),
	val readerPrefs: PortableReaderPrefs = PortableReaderPrefs(),
)

public object PortableBackupJson {
	private val json = Json {
		ignoreUnknownKeys = true
		prettyPrint = true
		encodeDefaults = true
	}

	public fun encode(payload: PortableBackupPayload): String = json.encodeToString(payload)

	public fun decode(rawJson: String): PortableBackupPayload = json.decodeFromString(rawJson)

	/**
	 * Deterministic latest-timestamp-wins merge across Android, Desktop, and iOS/iPadOS backups.
	 */
	public fun merge(local: PortableBackupPayload, remote: PortableBackupPayload): PortableBackupPayload {
		val favs = LinkedHashMap<String, PortableFavorite>()
		(local.favorites + remote.favorites).forEach { item ->
			val key = "${item.sourceName.uppercase()}::${item.url}"
			val existing = favs[key]
			if (existing == null || item.updatedAtMs >= existing.updatedAtMs) {
				favs[key] = item
			}
		}

		val hist = LinkedHashMap<String, PortableHistoryItem>()
		(local.history + remote.history).forEach { item ->
			val key = "${item.sourceName.uppercase()}::${item.url}"
			val existing = hist[key]
			if (existing == null || item.updatedAtMs >= existing.updatedAtMs) {
				hist[key] = item
			}
		}

		val cats = LinkedHashMap<String, PortableCategory>()
		(local.categories + remote.categories).forEach { item ->
			val existing = cats[item.id]
			if (existing == null || item.updatedAtMs >= existing.updatedAtMs) {
				cats[item.id] = item
			}
		}

		val prefs = if (remote.readerPrefs.updatedAtMs > local.readerPrefs.updatedAtMs) {
			remote.readerPrefs
		} else {
			local.readerPrefs
		}

		return PortableBackupPayload(
			schemaVersion = maxOf(local.schemaVersion, remote.schemaVersion, YOMITSU_PORTABLE_BACKUP_SCHEMA_VERSION),
			appVersion = if (remote.exportedAtEpochMs > local.exportedAtEpochMs) remote.appVersion else local.appVersion,
			exportedAtEpochMs = maxOf(local.exportedAtEpochMs, remote.exportedAtEpochMs),
			devicePlatform = local.devicePlatform,
			favorites = favs.values.sortedByDescending { it.updatedAtMs },
			history = hist.values.sortedByDescending { it.updatedAtMs },
			categories = cats.values.sortedBy { it.sortOrder },
			readerPrefs = prefs,
		)
	}
}

public data class WebDavSyncConfig(
	val endpointUrl: String,
	val username: String = "",
	val password: String = "",
	val remoteFileName: String = "yomitsu_portable_backup.json",
) {
	public fun targetUrl(): String {
		val base = endpointUrl.trim().trimEnd('/')
		return if (base.endsWith(".json")) base else "$base/$remoteFileName"
	}

	public fun authHeaders(): Map<String, String> {
		if (username.isBlank() && password.isBlank()) return emptyMap()
		val token = KmpBase64.encode("$username:$password".encodeToByteArray())
		return mapOf("Authorization" to "Basic $token")
	}
}

public object KmpBase64 {
	private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

	public fun encode(bytes: ByteArray): String {
		if (bytes.isEmpty()) return ""
		val out = StringBuilder(((bytes.size + 2) / 3) * 4)
		var i = 0
		while (i < bytes.size) {
			val b0 = bytes[i].toInt() and 0xFF
			val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
			val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
			val triplet = (b0 shl 16) or (b1 shl 8) or b2
			out.append(ALPHABET[(triplet ushr 18) and 0x3F])
			out.append(ALPHABET[(triplet ushr 12) and 0x3F])
			out.append(if (i + 1 < bytes.size) ALPHABET[(triplet ushr 6) and 0x3F] else '=')
			out.append(if (i + 2 < bytes.size) ALPHABET[triplet and 0x3F] else '=')
			i += 3
		}
		return out.toString()
	}
}

public object KmpWebDavClient {
	public suspend fun uploadBackup(config: WebDavSyncConfig, payload: PortableBackupPayload): Int {
		val jsonText = PortableBackupJson.encode(payload)
		return KmpHttpBridge.putText(
			url = config.targetUrl(),
			body = jsonText,
			contentType = "application/json; charset=utf-8",
			headers = config.authHeaders(),
		)
	}

	public suspend fun downloadBackup(config: WebDavSyncConfig): PortableBackupPayload {
		val raw = KmpHttpBridge.get(
			url = config.targetUrl(),
			headers = config.authHeaders() + mapOf("Accept" to "application/json"),
		)
		return PortableBackupJson.decode(raw)
	}

	public suspend fun syncMerge(config: WebDavSyncConfig, local: PortableBackupPayload): PortableBackupPayload {
		val remote = runCatching { downloadBackup(config) }.getOrNull()
		val merged = if (remote != null) PortableBackupJson.merge(local, remote) else local
		uploadBackup(config, merged)
		return merged
	}
}
