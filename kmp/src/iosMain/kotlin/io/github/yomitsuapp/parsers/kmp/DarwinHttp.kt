package io.github.yomitsuapp.parsers.kmp

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalForeignApi::class)
public actual object KmpHttpBridge {

	public actual suspend fun get(url: String, headers: Map<String, String>): String {
		val nsUrl = NSURL.URLWithString(url) ?: throw IllegalArgumentException("Invalid URL: $url")
		val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
			setHTTPMethod("GET")
			headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
		}
		return executeString(request)
	}

	public actual suspend fun postJson(url: String, jsonBody: String, headers: Map<String, String>): String {
		val nsUrl = NSURL.URLWithString(url) ?: throw IllegalArgumentException("Invalid URL: $url")
		val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
			setHTTPMethod("POST")
			setValue("application/json", forHTTPHeaderField = "Content-Type")
			setValue("application/json", forHTTPHeaderField = "Accept")
			headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
			val bodyData = NSString.create(string = jsonBody).dataUsingEncoding(NSUTF8StringEncoding)
			setHTTPBody(bodyData)
		}
		return executeString(request)
	}

	public actual suspend fun putText(
		url: String,
		body: String,
		contentType: String,
		headers: Map<String, String>,
	): Int = suspendCancellableCoroutine { cont ->
		val nsUrl = NSURL.URLWithString(url)
			?: run {
				cont.resumeWithException(IllegalArgumentException("Invalid URL: $url"))
				return@suspendCancellableCoroutine
			}
		val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
			setHTTPMethod("PUT")
			setValue(contentType, forHTTPHeaderField = "Content-Type")
			headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
			val bodyData = NSString.create(string = body).dataUsingEncoding(NSUTF8StringEncoding)
			setHTTPBody(bodyData)
		}
		val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { _, response, error ->
			if (error != null) {
				cont.resumeWithException(RuntimeException(error.localizedDescription))
				return@dataTaskWithRequest
			}
			val status = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 200
			if (status !in 200..299) {
				cont.resumeWithException(RuntimeException("HTTP $status"))
				return@dataTaskWithRequest
			}
			cont.resume(status)
		}
		cont.invokeOnCancellation { task.cancel() }
		task.resume()
	}

	public actual suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? {
		val nsUrl = NSURL.URLWithString(url) ?: return null
		val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
			setHTTPMethod("GET")
			headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
		}
		return executeBytes(request)
	}

	private suspend fun executeString(request: NSMutableURLRequest): String = suspendCancellableCoroutine { cont ->
		val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
			if (error != null) {
				cont.resumeWithException(RuntimeException(error.localizedDescription))
				return@dataTaskWithRequest
			}
			val status = (response as? NSHTTPURLResponse)?.statusCode ?: 200L
			if (status !in 200L..299L) {
				cont.resumeWithException(RuntimeException("HTTP $status"))
				return@dataTaskWithRequest
			}
			val text = if (data != null) NSString.create(data = data, encoding = NSUTF8StringEncoding) as String? ?: "" else ""
			cont.resume(text)
		}
		cont.invokeOnCancellation { task.cancel() }
		task.resume()
	}

	private suspend fun executeBytes(request: NSMutableURLRequest): ByteArray? = suspendCancellableCoroutine { cont ->
		val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
			if (error != null || data == null) {
				cont.resume(null)
				return@dataTaskWithRequest
			}
			val status = (response as? NSHTTPURLResponse)?.statusCode ?: 200L
			if (status !in 200L..299L) {
				cont.resume(null)
				return@dataTaskWithRequest
			}
			cont.resume(data.toByteArray())
		}
		cont.invokeOnCancellation { task.cancel() }
		task.resume()
	}

	private fun NSData.toByteArray(): ByteArray {
		val size = length.toInt()
		if (size <= 0) return ByteArray(0)
		val out = ByteArray(size)
		out.usePinned { pinned ->
			memcpy(pinned.addressOf(0), bytes, length)
		}
		return out
	}
}
