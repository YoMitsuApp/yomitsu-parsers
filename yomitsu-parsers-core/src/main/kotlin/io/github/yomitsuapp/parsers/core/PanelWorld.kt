package io.github.yomitsuapp.parsers.core

/**
 * Canonical panel/world classification shared by modular source repositories,
 * Android, Desktop, and iOS shells.
 */
public enum class PanelWorld(
	public val id: String,
	public val displayTitle: String,
	public val relatedHeading: String,
	public val mediaDomainName: String?,
) {
	MAIN(
		id = "main",
		displayTitle = "YoMiTsu",
		relatedHeading = "Related Titles",
		mediaDomainName = null,
	),
	ONE_NOVEL(
		id = "one_novel",
		displayTitle = "YoMiTsu One Novel",
		relatedHeading = "Related Novel",
		mediaDomainName = "NOVEL",
	),
	NOVEL(
		id = "novel",
		displayTitle = "YoMiTsu Novel",
		relatedHeading = "Related Novel",
		mediaDomainName = "NOVEL",
	),
	COMIC(
		id = "comic",
		displayTitle = "YoMiTsu Comic",
		relatedHeading = "Related Comic",
		mediaDomainName = "COMIC",
	),
	ANIME(
		id = "anime",
		displayTitle = "YoMiTsu Anime",
		relatedHeading = "Related Anime",
		mediaDomainName = "ANIME",
	),
	DONGHUA(
		id = "donghua",
		displayTitle = "YoMiTsu Donghua",
		relatedHeading = "Related Donghua",
		mediaDomainName = "DONGHUA",
	),
	DRAMA(
		id = "drama",
		displayTitle = "YoMiTsu Drama",
		relatedHeading = "Related Drama",
		mediaDomainName = "DRAMA",
	),
	TRACKER(
		id = "tracker",
		displayTitle = "YoMiTsu Tracker",
		relatedHeading = "Related Titles",
		mediaDomainName = null,
	),
	;

	public companion object {

		public fun fromId(id: String?): PanelWorld =
			entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MAIN

		public fun fromMediaDomainName(domainName: String?): PanelWorld = when (domainName?.uppercase()) {
			"NOVEL" -> NOVEL
			"ANIME" -> ANIME
			"DONGHUA" -> DONGHUA
			"DRAMA" -> DRAMA
			"COMIC" -> COMIC
			else -> COMIC
		}

		public fun fromContentTypeName(contentTypeName: String?): PanelWorld = when (contentTypeName?.uppercase()) {
			"NOVEL", "BOOK" -> NOVEL
			"ANIME" -> ANIME
			"DONGHUA" -> DONGHUA
			"DRAMA" -> DRAMA
			else -> COMIC
		}

		public fun relatedHeadingForDomain(domainName: String?): String =
			fromMediaDomainName(domainName).relatedHeading
	}
}
