package io.github.yomitsuapp.parsers.kmp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

public actual object KmpHttpBridge {
	public actual suspend fun get(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
		val conn = (URL(url).openConnection() as HttpURLConnection).apply {
			requestMethod = "GET"
			connectTimeout = 15_000
			readTimeout = 20_000
			headers.forEach { (k, v) -> setRequestProperty(k, v) }
		}
		try {
			val code = conn.responseCode
			if (code !in 200..299) error("HTTP $code")
			conn.inputStream.bufferedReader().use { it.readText() }
		} finally {
			conn.disconnect()
		}
	}

	public actual suspend fun postJson(url: String, jsonBody: String, headers: Map<String, String>): String =
		withContext(Dispatchers.IO) {
			val conn = (URL(url).openConnection() as HttpURLConnection).apply {
				requestMethod = "POST"
				doOutput = true
				connectTimeout = 15_000
				readTimeout = 20_000
				setRequestProperty("Content-Type", "application/json")
				setRequestProperty("Accept", "application/json")
				headers.forEach { (k, v) -> setRequestProperty(k, v) }
			}
			try {
				conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
				val code = conn.responseCode
				if (code !in 200..299) error("HTTP $code")
				conn.inputStream.bufferedReader().use { it.readText() }
			} finally {
				conn.disconnect()
			}
		}

	public actual suspend fun putText(
		url: String,
		body: String,
		contentType: String,
		headers: Map<String, String>,
	): Int = withContext(Dispatchers.IO) {
		val conn = (URL(url).openConnection() as HttpURLConnection).apply {
			requestMethod = "PUT"
			doOutput = true
			connectTimeout = 15_000
			readTimeout = 25_000
			setRequestProperty("Content-Type", contentType)
			headers.forEach { (k, v) -> setRequestProperty(k, v) }
		}
		try {
			conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
			val code = conn.responseCode
			if (code !in 200..299) error("HTTP $code")
			code
		} finally {
			conn.disconnect()
		}
	}

	public actual suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? =
		withContext(Dispatchers.IO) {
			runCatching {
				val conn = (URL(url).openConnection() as HttpURLConnection).apply {
					requestMethod = "GET"
					connectTimeout = 15_000
					readTimeout = 20_000
					headers.forEach { (k, v) -> setRequestProperty(k, v) }
				}
				try {
					if (conn.responseCode !in 200..299) null else conn.inputStream.use { it.readBytes() }
				} finally {
					conn.disconnect()
				}
			}.getOrNull()
		}
}
