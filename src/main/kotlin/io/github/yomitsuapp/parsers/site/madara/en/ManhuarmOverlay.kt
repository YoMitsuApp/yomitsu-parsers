package io.github.yomitsuapp.parsers.site.madara.en

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLDecoder
import kotlin.math.max

/**
 * Pure-JVM speech-bubble overlay descriptor extracted from post-captcha hydrated `manhuarm.com` /
 * `manhuarmmtl.com` chapter pages (supporting both absolute `px` and normalized `0..1` `%` boxes).
 */
public data class BubbleOverlayBox(
	public val left: Float,
	public val top: Float,
	public val width: Float,
	public val height: Float,
	public val pageWidth: Float,
	public val pageHeight: Float,
	public val text: String,
	public val normalized: Boolean,
	public val centerAligned: Boolean,
	public val fillColor: String? = null,
	public val outlineColor: String? = null,
	public val fontSize: Float? = null,
	public val isSign: Boolean = false,
)

/**
 * Shared parser for `manhuarm.com` / `manhuarmmtl.com` blank speech-bubble text overlays.
 * Used identically by Android (`ManhuarmBubbleCompositor`) and Desktop (`DesktopManhuarmCompositor`).
 */
public object ManhuarmOverlayParser {

	public const val MANHUARM_SOURCE: String = "MANHUARM"

	private val PAGE_FILE_KEY_REGEX = Regex("""(\d{1,5}[._](?:webp|png|jpe?g|avif))""", RegexOption.IGNORE_CASE)
	private val JSON_ASSIGN_REGEX = Regex(
		"""(?:var|let|const|window\.)?\s*([A-Za-z0-9_]*ocr[A-Za-z0-9_]*)\s*=\s*(\{[\s\S]*?\}|\[[\s\S]*?\])\s*;""",
		RegexOption.IGNORE_CASE,
	)
	private val CSS_PX_REGEX = Regex("""(-?\d+(?:\.\d+)?)\s*px""", RegexOption.IGNORE_CASE)
	private val CSS_PCT_REGEX = Regex("""(-?\d+(?:\.\d+)?)\s*%""")

	public fun isManhuarmUrlOrSource(sourceName: String?, pageUrl: String): Boolean {
		if (sourceName.equals(MANHUARM_SOURCE, ignoreCase = true)) return true
		val lower = pageUrl.lowercase()
		return lower.contains("ym_ocr_ch=") ||
			lower.contains("manhuarm.com") ||
			lower.contains("manhuarmmtl.com") ||
			lower.contains("cdn.manhuarmtl.com")
	}

	public fun parseFragmentParams(fragment: String): Map<String, String> {
		if (fragment.isBlank()) return emptyMap()
		val out = LinkedHashMap<String, String>()
		for (part in fragment.split('&')) {
			val eq = part.indexOf('=')
			if (eq <= 0) continue
			val k = part.substring(0, eq)
			val v = runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }
				.getOrDefault(part.substring(eq + 1))
			out[k] = v
		}
		return out
	}

	public fun resolveBoxesForPage(
		overlayMap: Map<String, List<BubbleOverlayBox>>,
		fileName: String,
	): List<BubbleOverlayBox> {
		if (overlayMap.isEmpty() || fileName.isBlank()) return emptyList()
		val normalizedKey = fileName.lowercase()
		val underscoreKey = normalizedKey.replace('.', '_')
		val stemKey = normalizedKey.substringBeforeLast('.')
		return overlayMap[normalizedKey]
			?: overlayMap[underscoreKey]
			?: overlayMap[stemKey]
			?: overlayMap.entries.firstOrNull { (k, _) ->
				val lk = k.lowercase()
				lk.endsWith("/$normalizedKey") || lk == stemKey.trimStart('0').ifEmpty { "0" }
			}?.value
			.orEmpty()
	}

	/**
	 * Extracts per-page speech-bubble text overlays from a hydrated Manhuarm chapter HTML document.
	 * Handles:
	 * 1. `.manga-ocr-button-overlay` DOM nodes
	 * 2. Generic positioned HTML/CSS overlay `<div>`/`<span>` elements (`top`, `left`, `width`, `height` in `px` or `%`)
	 * 3. Embedded `<script>` JSON payloads mapping page filenames to bubble box lists
	 */
	public fun parseChapterOcrMap(html: String): Map<String, List<BubbleOverlayBox>> {
		val result = LinkedHashMap<String, MutableList<BubbleOverlayBox>>()
		if (html.isBlank()) return emptyMap()

		val doc = Jsoup.parse(html)

		// 1. Pre-hydrated `.manga-ocr-button-overlay` and generic positioned overlay nodes
		val overlayEls = doc.select(
			".manga-ocr-button-overlay, #ocr-global-overlay-container [data-text], " +
				"#ocr-global-overlay-container div[style*='top'], #ocr-global-overlay-container span[style*='top'], " +
				".ocr-overlay [style*='top'], .bubble-overlay [style*='top'], [data-ocr-text], [data-bubble-text]",
		)
		for (el in overlayEls) {
			val rawKeySource = buildString {
				append(el.id()).append(' ')
				append(el.attr("data-page")).append(' ')
				append(el.attr("data-image")).append(' ')
				append(el.parent()?.attr("data-page").orEmpty()).append(' ')
				append(el.parent()?.selectFirst("img")?.attr("src").orEmpty())
			}
			val fileKey = PAGE_FILE_KEY_REGEX.find(rawKeySource)?.groupValues?.getOrNull(1)?.lowercase()
				?: el.attr("data-page").trim().substringAfterLast('/').substringBefore('?').lowercase().takeIf { it.isNotEmpty() }
				?: continue
			val text = el.attr("data-text")
				.ifBlank { el.attr("data-ocr-text") }
				.ifBlank { el.attr("data-bubble-text") }
				.ifBlank { el.text() }
				.trim()
			if (text.isEmpty()) continue
			val style = el.attr("style")

			val pctLeft = extractStylePercent(style, "left")
			val pctTop = extractStylePercent(style, "top")
			val pctW = extractStylePercent(style, "width")
			val pctH = extractStylePercent(style, "height")

			val isPercent = pctLeft != null && pctTop != null
			val left = if (isPercent) pctLeft!! / 100f else extractStylePx(style, "left") ?: continue
			val top = if (isPercent) pctTop!! / 100f else extractStylePx(style, "top") ?: continue
			val width = when {
				isPercent && pctW != null -> pctW / 100f
				isPercent -> 0.22f
				else -> el.attr("data-box-width").toFloatOrNull() ?: extractStylePx(style, "width") ?: continue
			}
			val height = when {
				isPercent && pctH != null -> pctH / 100f
				isPercent -> 0.10f
				else -> el.attr("data-box-height").toFloatOrNull() ?: extractStylePx(style, "height") ?: continue
			}
			if (width <= 0f || height <= 0f) continue

			val pw = el.attr("data-page-width").toFloatOrNull() ?: 940f
			val fs = el.attr("data-base-font-size").toFloatOrNull()
				?: extractStylePx(style, "font-size")
			val isCenterAligned = el.hasClass("manga-ocr-button-overlay") || style.contains("translateX(-50%)", ignoreCase = true)
			result.getOrPut(fileKey) { ArrayList() }.add(
				BubbleOverlayBox(
					left = left,
					top = top,
					width = width,
					height = height,
					pageWidth = pw,
					pageHeight = 0f,
					text = text,
					normalized = isPercent,
					centerAligned = isCenterAligned,
					fillColor = el.attr("data-fill").ifBlank { null },
					outlineColor = el.attr("data-outline").ifBlank { null },
					fontSize = fs,
					isSign = el.attr("data-kind").equals("sign", ignoreCase = true),
				),
			)
		}
		if (result.isNotEmpty()) return result

		// 2. Embedded `<script>` JSON payloads
		for (script in doc.select("script")) {
			val data = script.data()
			if (data.length < 20) continue
			if (!data.contains("ocr", ignoreCase = true) && !data.contains(".webp", ignoreCase = true) && !data.contains("bubbles", ignoreCase = true)) {
				continue
			}
			for (m in JSON_ASSIGN_REGEX.findAll(data)) {
				parseJsonCandidate(m.groupValues[2], result)
			}
			if (result.isEmpty() && script.attr("type").contains("json", ignoreCase = true)) {
				parseJsonCandidate(data.trim(), result)
			}
		}
		return result
	}

	private fun parseJsonCandidate(
		rawJson: String,
		out: MutableMap<String, MutableList<BubbleOverlayBox>>,
	) {
		val trimmed = rawJson.trim()
		if (trimmed.startsWith("{")) {
			val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return
			extractFromJsonObject(obj, out)
		} else if (trimmed.startsWith("[")) {
			val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return
			extractFromJsonArray(arr, out)
		}
	}

	private fun extractFromJsonObject(
		obj: JSONObject,
		out: MutableMap<String, MutableList<BubbleOverlayBox>>,
	) {
		val keys = obj.keys()
		while (keys.hasNext()) {
			val key = keys.next()
			val value = obj.opt(key) ?: continue
			val cleanKey = PAGE_FILE_KEY_REGEX.find(key)?.groupValues?.getOrNull(1)?.lowercase()
				?: key.substringAfterLast('/').substringBefore('?').lowercase()
			if (value is JSONArray && PAGE_FILE_KEY_REGEX.containsMatchIn(key)) {
				for (i in 0 until value.length()) {
					val boxObj = value.optJSONObject(i) ?: continue
					parseBoxObject(boxObj)?.let { out.getOrPut(cleanKey) { ArrayList() }.add(it) }
				}
			} else if (value is JSONObject) {
				val boxesArr = value.optJSONArray("boxes")
					?: value.optJSONArray("items")
					?: value.optJSONArray("overlays")
					?: value.optJSONArray("bubbles")
				if (boxesArr != null && PAGE_FILE_KEY_REGEX.containsMatchIn(key)) {
					val pw = value.optDouble("width", value.optDouble("pageWidth", 0.0)).toFloat()
					val ph = value.optDouble("height", value.optDouble("pageHeight", 0.0)).toFloat()
					for (i in 0 until boxesArr.length()) {
						val boxObj = boxesArr.optJSONObject(i) ?: continue
						parseBoxObject(boxObj, pw, ph)?.let { out.getOrPut(cleanKey) { ArrayList() }.add(it) }
					}
				} else {
					extractFromJsonObject(value, out)
				}
			} else if (value is JSONArray && key.equals("pages", ignoreCase = true)) {
				extractFromJsonArray(value, out)
			}
		}
	}

	private fun extractFromJsonArray(
		arr: JSONArray,
		out: MutableMap<String, MutableList<BubbleOverlayBox>>,
	) {
		for (i in 0 until arr.length()) {
			val item = arr.optJSONObject(i) ?: continue
			val pageKey = item.optString("page").ifBlank { item.optString("image") }
				.ifBlank { item.optString("file") }
				.let { PAGE_FILE_KEY_REGEX.find(it)?.groupValues?.getOrNull(1)?.lowercase() ?: "$i" }
			val boxes = item.optJSONArray("boxes") ?: item.optJSONArray("bubbles") ?: item.optJSONArray("items")
			if (boxes != null) {
				val pw = item.optDouble("width", item.optDouble("pageWidth", 0.0)).toFloat()
				val ph = item.optDouble("height", item.optDouble("pageHeight", 0.0)).toFloat()
				for (j in 0 until boxes.length()) {
					val b = boxes.optJSONObject(j) ?: continue
					parseBoxObject(b, pw, ph)?.let { out.getOrPut(pageKey) { ArrayList() }.add(it) }
				}
			}
		}
	}

	private fun parseBoxObject(
		b: JSONObject,
		fallbackPageWidth: Float = 0f,
		fallbackPageHeight: Float = 0f,
	): BubbleOverlayBox? {
		val text = b.optString("text").ifBlank { b.optString("translated") }
			.ifBlank { b.optString("data-text") }.trim()
		if (text.isEmpty()) return null

		val bbox = b.optJSONArray("bbox") ?: b.optJSONArray("box")
		val left: Float
		val top: Float
		val width: Float
		val height: Float
		if (bbox != null && bbox.length() >= 4) {
			val a = bbox.optDouble(0).toFloat()
			val c = bbox.optDouble(1).toFloat()
			val d = bbox.optDouble(2).toFloat()
			val e = bbox.optDouble(3).toFloat()
			left = a
			top = c
			width = if (d > a && b.optBoolean("xyxy", true)) d - a else d
			height = if (e > c && b.optBoolean("xyxy", true)) e - c else e
		} else {
			left = (b.optDouble("x", b.optDouble("left", Double.NaN))).toFloat()
			top = (b.optDouble("y", b.optDouble("top", Double.NaN))).toFloat()
			width = (b.optDouble("w", b.optDouble("width", b.optDouble("boxWidth", Double.NaN)))).toFloat()
			height = (b.optDouble("h", b.optDouble("height", b.optDouble("boxHeight", Double.NaN)))).toFloat()
		}
		if (left.isNaN() || top.isNaN() || width.isNaN() || height.isNaN() || width <= 0f || height <= 0f) {
			return null
		}
		val pw = b.optDouble("pageWidth", b.optDouble("page_width", fallbackPageWidth.toDouble())).toFloat()
		val ph = b.optDouble("pageHeight", b.optDouble("page_height", fallbackPageHeight.toDouble())).toFloat()
		val normalized = max(left + width, top + height) <= 1.5f && pw <= 0f && ph <= 0f
		val fs = b.optDouble("fontSize", b.optDouble("baseFontSize", b.optDouble("font_size", Double.NaN))).toFloat()
			.takeIf { !it.isNaN() && it > 0f }
		return BubbleOverlayBox(
			left = left,
			top = top,
			width = width,
			height = height,
			pageWidth = if (pw > 0f) pw else 940f,
			pageHeight = ph,
			text = text,
			normalized = normalized,
			centerAligned = b.has("centerX") || b.optBoolean("centered", false),
			fillColor = b.optString("fill").ifBlank { null },
			outlineColor = b.optString("outline").ifBlank { null },
			fontSize = fs,
			isSign = b.optString("kind").equals("sign", ignoreCase = true),
		)
	}

	private fun extractStylePx(style: String, prop: String): Float? {
		val match = Regex("""(?:^|;)\s*${Regex.escape(prop)}\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
			.find(style) ?: return null
		return CSS_PX_REGEX.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.toFloatOrNull()
	}

	private fun extractStylePercent(style: String, prop: String): Float? {
		val match = Regex("""(?:^|;)\s*${Regex.escape(prop)}\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
			.find(style) ?: return null
		return CSS_PCT_REGEX.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.toFloatOrNull()
	}
}
