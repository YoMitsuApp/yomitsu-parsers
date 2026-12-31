package io.github.yomitsuapp.parsers.registry

import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaParser
import io.github.yomitsuapp.parsers.ParsersBundle
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.ParserMangaSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Result of validating and registering a [RemoteRegistryManifest].
 */
public data class RegistryLoadResult(
	public val registered: List<ConfigurableParserMangaSource>,
	public val rejected: List<Pair<String, List<String>>>,
)

/**
 * Parses, validates, and dynamically registers remote JSON source manifests into an in-memory
 * overlay that integrates cleanly with [ParsersBundle] (`ActiveParsers` / `DesktopParserBridge`)
 * without modifying `src/contract/` or rebuilding the app.
 */
public object ConfigurableSourceRegistryLoader {

	public const val BUNDLED_REPO_KEY: String = "__bundled__"
	public const val BUNDLED_RESOURCE_PATH: String = "/bundled_anime_registry.json"

	private val byRepo = ConcurrentHashMap<String, List<ConfigurableParserMangaSource>>()
	private val byName = ConcurrentHashMap<String, ConfigurableParserMangaSource>()
	private val versionCounter = AtomicLong(0L)
	private val _versionFlow = MutableStateFlow(0L)

	/** Reactive stream emitting monotonic version updates whenever dynamic sources change. */
	public val versionFlow: StateFlow<Long> = _versionFlow.asStateFlow()

	private fun bumpVersion() {
		_versionFlow.value = versionCounter.incrementAndGet()
	}

	init {
		reloadBundled()
	}

	/**
	 * Loads the built-in zero-config registry manifest from classpath resources if present.
	 * Safe to call repeatedly; OTA repositories registered under other keys override matching IDs.
	 */
	public fun reloadBundled(): Int = runCatching {
		val stream = ConfigurableSourceRegistryLoader::class.java.getResourceAsStream(BUNDLED_RESOURCE_PATH)
			?: return@runCatching 0
		val rawJson = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
		if (rawJson.isBlank()) return@runCatching 0
		val res = registerRepositoryManifestJson(BUNDLED_REPO_KEY, rawJson)
		res.registered.size
	}.getOrDefault(0)

	/** Monotonic version incremented whenever repositories are registered, removed, or cleared. */
	public val version: Long
		get() = versionCounter.get()

	/** All currently registered dynamic sources across every loaded repository. */
	public val sources: List<ConfigurableParserMangaSource>
		get() = byName.values.sortedBy { it.title.lowercase() }

	public fun parseAndValidate(rawJson: String): RemoteRegistryManifest {
		val manifest = RemoteRegistryManifest.fromJson(rawJson)
		val valid = manifest.sources.filter { it.validate().isEmpty() }
		return manifest.copy(sources = valid)
	}

	/**
	 * Parses [rawJson], validates every entry, registers all valid entries under [repoKey], and
	 * returns both accepted sources and validation errors for any rejected entries.
	 */
	public fun registerRepositoryManifestJson(repoKey: String, rawJson: String): RegistryLoadResult {
		val manifest = RemoteRegistryManifest.fromJson(rawJson)
		return registerRepositoryManifest(repoKey, manifest)
	}

	public fun registerRepositoryManifest(repoKey: String, manifest: RemoteRegistryManifest): RegistryLoadResult {
		val accepted = mutableListOf<ConfigurableParserMangaSource>()
		val rejected = mutableListOf<Pair<String, List<String>>>()
		val seenIds = hashSetOf<String>()
		for (cfg in manifest.sources) {
			val errors = cfg.validate()
			if (errors.isNotEmpty()) {
				rejected += (cfg.id.ifBlank { "<unnamed>" }) to errors
				continue
			}
			if (!seenIds.add(cfg.normalizedId)) {
				rejected += cfg.normalizedId to listOf("duplicate id in manifest")
				continue
			}
			accepted += ConfigurableParserMangaSource(cfg)
		}
		byRepo[repoKey] = accepted
		rebuildIndex()
		bumpVersion()
		return RegistryLoadResult(registered = accepted, rejected = rejected)
	}

	public fun removeRepository(repoKey: String, removeBundled: Boolean = false) {
		if (repoKey == BUNDLED_REPO_KEY && !removeBundled) return
		if (byRepo.remove(repoKey) != null) {
			rebuildIndex()
			bumpVersion()
		}
	}

	/**
	 * Clears dynamic/OTA repositories while preserving the built-in bundled classpath registry.
	 * Pass [clearAll] when tests need a completely empty registry.
	 */
	public fun clear() {
		val bundled = byRepo[BUNDLED_REPO_KEY]
		byRepo.clear()
		if (bundled != null) {
			byRepo[BUNDLED_REPO_KEY] = bundled
		}
		rebuildIndex()
		bumpVersion()
	}

	public fun clearAll() {
		byRepo.clear()
		byName.clear()
		bumpVersion()
	}

	public fun findSource(name: String): ConfigurableParserMangaSource? = byName[name.uppercase()]

	public fun isNsfw(name: String): Boolean = findSource(name)?.isNsfw == true

	public fun newParser(source: ConfigurableParserMangaSource, context: MangaLoaderContext): MangaParser {
		val universalRule = io.github.yomitsuapp.parsers.universal.UniversalRuleStore.find(source.name)
		if (universalRule != null || source.config.mediaDomain == io.github.yomitsuapp.parsers.model.MediaDomain.COMIC || source.config.mediaDomain == io.github.yomitsuapp.parsers.model.MediaDomain.NOVEL) {
			return io.github.yomitsuapp.parsers.universal.UniversalMediaParser(context, source)
		}
		return when (source.config.engineType) {
			StreamingEngineType.WORDPRESS_AJAX -> WordPressAjaxStreamingParser(context, source)
			StreamingEngineType.JSON_API -> ConfigurableJsonApiStreamingParser(context, source)
			StreamingEngineType.MANGAYOMI_JS -> MangayomiJsStreamingParser(context, source)
			StreamingEngineType.HTML_TEMPLATE -> ConfigurableHtmlStreamingParser(context, source)
		}
	}

	/**
	 * Wraps any base [ParsersBundle] so callers see built-in parsers plus every dynamic source
	 * currently registered in [ConfigurableSourceRegistryLoader].
	 */
	public fun createCompositeBundle(base: ParsersBundle): ParsersBundle = object : ParsersBundle {
		override val apiVersion: Int
			get() = base.apiVersion

		override val version: Long
			get() = base.version

		override val revision: String
			get() = "${base.revision}+reg${versionCounter.get()}"

		override val sources: List<ParserMangaSource>
			get() {
				val dynamic = byName.values.toList()
				if (dynamic.isEmpty()) return base.sources
				val out = ArrayList<ParserMangaSource>(base.sources.size + dynamic.size)
				val seen = HashSet<String>(base.sources.size + dynamic.size)
				for (s in base.sources) {
					if (seen.add(s.name.uppercase())) out += s
				}
				for (d in dynamic) {
					if (seen.add(d.name.uppercase())) out += d
				}
				return out
			}

		override fun findSource(name: String): ParserMangaSource? =
			base.findSource(name) ?: byName[name.uppercase()]

		override fun newParser(source: ParserMangaSource, context: MangaLoaderContext): MangaParser {
			val dynamic = byName[source.name.uppercase()]
			return if (dynamic != null && base.findSource(source.name) == null) {
				ConfigurableSourceRegistryLoader.newParser(dynamic, context)
			} else {
				base.newParser(source, context)
			}
		}

		override suspend fun resolveLink(context: MangaLoaderContext, link: HttpUrl): Manga? =
			base.resolveLink(context, link)
	}

	private fun rebuildIndex() {
		val fresh = LinkedHashMap<String, ConfigurableParserMangaSource>()
		// Load bundled zero-config sources first so any OTA repo entry overrides matching IDs cleanly.
		byRepo[BUNDLED_REPO_KEY]?.forEach { src ->
			fresh[src.name.uppercase()] = src
		}
		for ((key, list) in byRepo) {
			if (key == BUNDLED_REPO_KEY) continue
			for (src in list) {
				fresh[src.name.uppercase()] = src
			}
		}
		byName.clear()
		byName.putAll(fresh)
	}
}
