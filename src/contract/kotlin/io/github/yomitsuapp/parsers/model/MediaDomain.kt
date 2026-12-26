package io.github.yomitsuapp.parsers.model

/**
 * First-class media panel classification used across YoMiTsu's 5 panels.
 * All existing upstream comic sources default to [COMIC] automatically.
 */
public enum class MediaDomain(public val title: String) {
	COMIC("Comics"),
	NOVEL("Novels"),
	ANIME("Anime"),
	DONGHUA("Donghua"),
	DRAMA("Dramas"),
}

public val ContentType.mediaDomain: MediaDomain
	get() = when (this) {
		ContentType.NOVEL, ContentType.BOOK -> MediaDomain.NOVEL
		ContentType.ANIME -> MediaDomain.ANIME
		ContentType.DONGHUA -> MediaDomain.DONGHUA
		ContentType.DRAMA -> MediaDomain.DRAMA
		else -> MediaDomain.COMIC
	}
