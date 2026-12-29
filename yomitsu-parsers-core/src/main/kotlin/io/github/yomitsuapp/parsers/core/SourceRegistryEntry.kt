package io.github.yomitsuapp.parsers.core

public enum class SourceLiveStatus {
	ACTIVE,
	CF_GATED,
	DEAD,
	COMPROMISED,
	PENDING,
}

public data class SourceRegistryEntry(
	val id: String,
	val name: String,
	val panelWorld: PanelWorld,
	val primaryUrl: String,
	val mirrors: List<String> = emptyList(),
	val kotlinParserName: String? = null,
	val isAdult: Boolean = false,
	val liveStatus: SourceLiveStatus = SourceLiveStatus.PENDING,
	val notes: String = "",
)
