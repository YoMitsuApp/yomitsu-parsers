package io.github.yomitsuapp.parsers.core

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

public class CloudflareChallengeException(
	public val url: String,
	public val statusCode: Int,
	message: String = "Cloudflare / anti-bot verification required for $url (HTTP $statusCode)",
) : IOException(message)

/**
 * Detection helper for Cloudflare / Turnstile / anti-bot interstitial pages.
 * Intentionally detect-only: never attempts to solve or bypass anti-bot challenges.
 */
public object CloudflareDetector {

	private val MARKERS = listOf(
		"just a moment...",
		"cf-browser-verification",
		"/cdn-cgi/challenge-platform",
		"cf-turnstile",
		"checking your browser before accessing",
		"attention required! | cloudflare",
		"ddos-guard",
	)

	public fun isChallengeResponse(
		code: Int,
		cfMitigatedHeader: String?,
		bodyPreview: String,
	): Boolean {
		if (cfMitigatedHeader.equals("challenge", ignoreCase = true)) return true
		val lower = bodyPreview.lowercase()
		if (code == 403 || code == 503 || code == 429) {
			if (MARKERS.any { lower.contains(it) }) return true
		}
		return lower.contains("<title>just a moment...</title>") ||
			lower.contains("cf-turnstile-response")
	}
}

/**
 * OkHttp interceptor that forwards user-provided session cookies/User-Agent headers and
 * detects Cloudflare/anti-bot challenge responses cleanly without bypassing them.
 */
public class CloudflareInterceptor(
	private val cookieProvider: ((host: String) -> String?)? = null,
	private val userAgentProvider: (() -> String)? = null,
	private val throwOnChallenge: Boolean = false,
) : Interceptor {

	override fun intercept(chain: Interceptor.Chain): Response {
		val orig = chain.request()
		val builder = orig.newBuilder()
		if (orig.header("User-Agent") == null) {
			userAgentProvider?.invoke()?.takeIf { it.isNotBlank() }?.let {
				builder.header("User-Agent", it)
			}
		}
		if (orig.header("Cookie") == null) {
			cookieProvider?.invoke(orig.url.host)?.takeIf { it.isNotBlank() }?.let {
				builder.header("Cookie", it)
			}
		}
		val response = chain.proceed(builder.build())
		if (throwOnChallenge) {
			val code = response.code
			val cfHeader = response.header("cf-mitigated")
			val preview = if (code == 403 || code == 503 || code == 429 || cfHeader != null) {
				runCatching { response.peekBody(4096L).string() }.getOrDefault("")
			} else {
				""
			}
			if (CloudflareDetector.isChallengeResponse(code, cfHeader, preview)) {
				val url = orig.url.toString()
				response.close()
				throw CloudflareChallengeException(url, code)
			}
		}
		return response
	}
}
