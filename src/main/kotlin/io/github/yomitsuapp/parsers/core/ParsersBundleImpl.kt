package io.github.yomitsuapp.parsers.core

import okhttp3.HttpUrl
import io.github.yomitsuapp.parsers.DirectParsersAccess
import io.github.yomitsuapp.parsers.MangaLoaderContext
import io.github.yomitsuapp.parsers.MangaParser
import io.github.yomitsuapp.parsers.ParsersApi
import io.github.yomitsuapp.parsers.ParsersBundle
import io.github.yomitsuapp.parsers.model.Manga
import io.github.yomitsuapp.parsers.model.MangaParserSource
import io.github.yomitsuapp.parsers.model.ParserMangaSource
import io.github.yomitsuapp.parsers.newParser
import io.github.yomitsuapp.parsers.util.LinkResolver

/**
 * The parsers of this very build of the library.
 *
 * An application uses the one it was compiled with to start from. In a bundle it has downloaded, this is the class it
 * looks for by name, [CLASS_NAME], to get to everything else: neither may change.
 */
@DirectParsersAccess
public object ParsersBundleImpl : ParsersBundle {

	public const val CLASS_NAME: String = "io.github.yomitsuapp.parsers.core.ParsersBundleImpl"

	override val apiVersion: Int
		get() = ParsersApi.VERSION

	override val version: Long
		get() = ParsersBuildInfo.VERSION

	override val revision: String
		get() = ParsersBuildInfo.REVISION

	override val sources: List<ParserMangaSource>
		get() = MangaParserSource.entries

	override fun findSource(name: String): ParserMangaSource? = MangaParserSource.find(name)

	override fun newParser(source: ParserMangaSource, context: MangaLoaderContext): MangaParser {
		// By its name: the source may well be an object of another bundle, the one this is taking over from
		val own = requireNotNull(MangaParserSource.find(source.name)) {
			"Manga source ${source.name} is not known to the parsers of $revision"
		}
		return own.newParser(context)
	}

	override suspend fun resolveLink(context: MangaLoaderContext, link: HttpUrl): Manga? {
		return LinkResolver(context, link).getManga()
	}
}
