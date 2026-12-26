package io.github.yomitsuapp.parsers

import io.github.yomitsuapp.parsers.config.ConfigKey
import io.github.yomitsuapp.parsers.config.MangaSourceConfig

internal class SourceConfigMock : MangaSourceConfig {

	override fun <T> get(key: ConfigKey<T>): T = key.defaultValue
}