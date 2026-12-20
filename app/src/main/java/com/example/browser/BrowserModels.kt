package com.example.browser

import android.net.Uri
import com.example.data.extractor.MediaCandidateScorer
import com.example.data.extractor.UrlClassifier
import com.example.model.MediaVariant
import java.net.URLDecoder
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

data class BrowserScrollMetrics(
  val scrollY: Int = 0,
  val contentHeightPx: Int = 0,
  val viewportHeightPx: Int = 0,
  val scrollX: Int = 0,
  val contentWidthPx: Int = 0,
  val viewportWidthPx: Int = 0,
  val scale: Float = 1.0f,
) {
  val maxScrollY: Int
    get() = (contentHeightPx - viewportHeightPx).coerceAtLeast(0)

  val maxScrollX: Int
    get() = (contentWidthPx - viewportWidthPx).coerceAtLeast(0)

  val verticalProgress: Float
    get() = BrowserViewportMath.computeVerticalScrollFraction(scrollY, contentHeightPx, viewportHeightPx)

  val horizontalProgress: Float
    get() = BrowserViewportMath.computeHorizontalScrollFraction(scrollX, contentWidthPx, viewportWidthPx)

  val canScrollUp: Boolean
    get() = scrollY > 4

  val canScrollDown: Boolean
    get() = maxScrollY > 4 && scrollY < maxScrollY - 4

  val hasVerticalOverflow: Boolean
    get() = maxScrollY > 16

  val hasHorizontalOverflow: Boolean
    get() = BrowserViewportMath.computeHorizontalOverflow(contentWidthPx, viewportWidthPx)

  val canScrollLeft: Boolean
    get() = scrollX > 4

  val canScrollRight: Boolean
    get() = maxScrollX > 4 && scrollX < maxScrollX - 4

  val zoomPercent: Int
    get() = BrowserViewportMath.formatZoomPercent(scale)
}

object BrowserViewportMath {
  fun computeVerticalScrollFraction(
    scrollY: Int,
    contentHeightPx: Int,
    viewportHeightPx: Int,
  ): Float {
    val maxScroll = (contentHeightPx - viewportHeightPx).coerceAtLeast(0)
    if (maxScroll <= 0) return 0f
    return (scrollY.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
  }

  fun computeTargetScrollYForFraction(
    fraction: Float,
    contentHeightPx: Int,
    viewportHeightPx: Int,
  ): Int {
    val maxScroll = (contentHeightPx - viewportHeightPx).coerceAtLeast(0)
    if (maxScroll <= 0) return 0
    return (fraction.coerceIn(0f, 1f) * maxScroll).roundToInt().coerceIn(0, maxScroll)
  }

  fun computeHorizontalScrollFraction(
    scrollX: Int,
    contentWidthPx: Int,
    viewportWidthPx: Int,
  ): Float {
    val maxScroll = (contentWidthPx - viewportWidthPx).coerceAtLeast(0)
    if (maxScroll <= 0) return 0f
    return (scrollX.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
  }

  fun computeHorizontalOverflow(
    contentWidthPx: Int,
    viewportWidthPx: Int,
    tolerancePx: Int = 8,
  ): Boolean {
    return viewportWidthPx > 0 && contentWidthPx - viewportWidthPx > tolerancePx
  }

  fun clampScrollStep(current: Int, delta: Int, maxScroll: Int): Int {
    if (maxScroll <= 0) return 0
    return (current + delta).coerceIn(0, maxScroll)
  }

  fun formatZoomPercent(scale: Float): Int {
    if (!scale.isFinite() || scale <= 0f) return 100
    return (scale * 100f).roundToInt().coerceIn(25, 500)
  }
}

sealed class NavigationDecision {
  data object AllowInWebView : NavigationDecision()

  data class RedirectInWebView(val safeHttpUrl: String) : NavigationDecision()

  data class BlockUnsafeScheme(val reason: String) : NavigationDecision()
}

object BrowserNavigationPolicy {
  fun evaluateUrlNavigation(rawUrl: String?): NavigationDecision {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) {
      return NavigationDecision.BlockUnsafeScheme("Adresse vide.")
    }

    val lower = trimmed.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
      // Unwrap known safe linkshims (e.g. Facebook l.php) only if target is HTTPS/HTTP
      val unwrapped = unwrapKnownRedirectParam(trimmed)
      if (unwrapped != null && unwrapped != trimmed) {
        return NavigationDecision.RedirectInWebView(unwrapped)
      }
      return NavigationDecision.AllowInWebView
    }

    if (lower.startsWith("intent://")) {
      val fallback = extractIntentFallbackHttpUrl(trimmed)
      if (fallback != null) {
        return NavigationDecision.RedirectInWebView(fallback)
      }
      return NavigationDecision.BlockUnsafeScheme(
        "Redirection vers une application externe ignorée pour rester dans le navigateur."
      )
    }

    if (lower == "about:blank") {
      return NavigationDecision.AllowInWebView
    }

    return NavigationDecision.BlockUnsafeScheme(
      "Schéma non pris en charge dans le navigateur intégré."
    )
  }

  fun isSameDocumentHashChange(previousUrl: String?, nextUrl: String?): Boolean {
    if (previousUrl.isNullOrBlank() || nextUrl.isNullOrBlank()) return false
    return previousUrl.substringBefore('#') == nextUrl.substringBefore('#')
  }

  private fun unwrapKnownRedirectParam(url: String): String? {
    val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return null
    val host = parsed.host?.lowercase() ?: return null
    val path = parsed.path.orEmpty()
    if (host.endsWith("facebook.com") && path == "/l.php") {
      val target = parsed.getQueryParameter("u")
      if (!target.isNullOrBlank() && (target.startsWith("http://") || target.startsWith("https://"))) {
        return target
      }
    }
    if ((host == "www.google.com" || host.endsWith(".google.com")) && path == "/url") {
      val target = parsed.getQueryParameter("q") ?: parsed.getQueryParameter("url")
      if (!target.isNullOrBlank() && (target.startsWith("http://") || target.startsWith("https://"))) {
        return target
      }
    }
    return null
  }

  internal fun extractIntentFallbackHttpUrl(intentUrl: String): String? {
    val marker = "S.browser_fallback_url="
    val idx = intentUrl.indexOf(marker)
    if (idx < 0) return null
    val rawEncoded = intentUrl.substring(idx + marker.length).substringBefore(';')
    if (rawEncoded.isBlank()) return null
    val decoded = runCatching { URLDecoder.decode(rawEncoded, Charsets.UTF_8.name()) }.getOrNull()
      ?: return null
    return decoded.takeIf { it.startsWith("http://") || it.startsWith("https://") }
  }
}

data class BrowserDetectedStream(
  val id: String,
  val url: String,
  val label: String,
  val mimeType: String,
  val extension: String,
  val quality: String,
  val isAudioOnly: Boolean = false,
  val isAdaptiveManifest: Boolean = false,
  val sourceTag: String = "Session navigateur",
) {
  fun toMediaVariant(): MediaVariant {
    return MediaVariant(
      id = id,
      label = label,
      quality = quality,
      mimeType = mimeType,
      extension = extension,
      url = url,
      isAudioOnly = isAudioOnly,
      isProgressive = !isAdaptiveManifest && !isAudioOnly,
      sourceMethod = sourceTag,
    )
  }
}

data class BrowserStreamDetectionReport(
  val pageUrl: String,
  val pageTitle: String? = null,
  val streams: List<BrowserDetectedStream> = emptyList(),
  val drmProtectedDetected: Boolean = false,
  val mseBlobOnlyDetected: Boolean = false,
)

object BrowserStreamDetector {
  private val accessibleMediaExtensions =
    setOf("mp4", "m4v", "webm", "mov", "mp3", "m4a", "aac", "ogg", "opus", "wav", "m3u8", "mpd")

  private val blockedSegmentPatterns =
    listOf(
      ".ts?",
      ".m4s",
      "/seg-",
      "/chunk-",
      "range=",
      "sq=",
    )

  /**
   * Passively inspects an outgoing WebView request URL to detect accessible non-DRM media streams.
   * Never modifies requests or bypasses any platform protections.
   */
  fun inspectNetworkRequestUrl(
    requestUrl: String?,
    mimeHint: String? = null,
  ): BrowserDetectedStream? {
    val url = requestUrl?.trim() ?: return null
    if (!MediaCandidateScorer.isValidContentVariant(url, mimeHint)) return null

    val lower = url.lowercase()
    if (blockedSegmentPatterns.any { lower.contains(it) }) return null

    val cleanPath = lower.substringBefore('?').substringBefore('#')
    val ext = cleanPath.substringAfterLast('.', "")
    val mimeLower = mimeHint?.lowercase().orEmpty()

    val isHls = ext == "m3u8" || mimeLower.contains("mpegurl")
    val isDash = ext == "mpd" || mimeLower.contains("dash+xml")
    val isAudio =
      ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav") || mimeLower.startsWith("audio/")
    val isVideo =
      ext in setOf("mp4", "m4v", "webm", "mov") || mimeLower.startsWith("video/")
    val hasMimeMediaParam =
      lower.contains("mime=video") || lower.contains("mime=audio") || lower.contains(".mp4?") || lower.contains(".m3u8?")

    if (ext !in accessibleMediaExtensions && !isAudio && !isVideo && !isHls && !isDash && !hasMimeMediaParam) {
      return null
    }

    val resolvedExt =
      when {
        isHls -> "m3u8"
        isDash -> "mpd"
        ext in accessibleMediaExtensions -> ext
        isAudio -> "m4a"
        else -> "mp4"
      }

    val resolvedMime =
      when {
        isHls -> "application/x-mpegURL"
        isDash -> "application/dash+xml"
        isAudio -> if (resolvedExt == "mp3") "audio/mpeg" else "audio/mp4"
        else -> if (resolvedExt == "webm") "video/webm" else "video/mp4"
      }

    val quality =
      when {
        isHls -> "Flux adaptatif HLS"
        isDash -> "Flux adaptatif DASH"
        isAudio -> "Audio"
        lower.contains("1080") -> "1080p"
        lower.contains("720") -> "720p"
        lower.contains("480") -> "480p"
        lower.contains("360") -> "360p"
        else -> "Flux réseau"
      }

    val kindLabel =
      when {
        isHls -> "Flux HLS ($resolvedExt)"
        isDash -> "Flux DASH ($resolvedExt)"
        isAudio -> "Audio réseau ($resolvedExt)"
        else -> "Vidéo réseau ($resolvedExt)"
      }

    return BrowserDetectedStream(
      id = "net_${url.hashCode().toUInt()}",
      url = url,
      label = kindLabel,
      mimeType = resolvedMime,
      extension = resolvedExt,
      quality = quality,
      isAudioOnly = isAudio,
      isAdaptiveManifest = isHls || isDash,
      sourceTag = "Flux réseau accessible",
    )
  }

  fun parseDomCaptureJson(
    rawJsResult: String?,
    pageUrl: String,
    pageTitle: String?,
    observedNetworkStreams: List<BrowserDetectedStream> = emptyList(),
  ): BrowserStreamDetectionReport {
    var drmDetected = false
    var sawBlob = false
    val domStreams = mutableListOf<BrowserDetectedStream>()

    if (!rawJsResult.isNullOrBlank() && rawJsResult != "null") {
      runCatching {
        val unquoted =
          if (rawJsResult.startsWith("\"") && rawJsResult.endsWith("\"")) {
            org.json.JSONTokener(rawJsResult).nextValue() as String
          } else {
            rawJsResult
          }
        val json = JSONObject(unquoted)
        val videoArr = json.optJSONArray("urls") ?: JSONArray()
        val audioArr = json.optJSONArray("audioUrls") ?: JSONArray()
        sawBlob = json.optBoolean("sawBlob", false)
        drmDetected = json.optBoolean("hasDrm", false)

        for (i in 0 until videoArr.length()) {
          val mediaUrl = videoArr.optString(i)
          if (MediaCandidateScorer.containsDrmIndicator(mediaUrl)) {
            drmDetected = true
            continue
          }
          if (MediaCandidateScorer.isValidContentVariant(mediaUrl)) {
            val ext = UrlClassifier.guessExtensionFromUrlOrMime(mediaUrl, "video/mp4")
            val isHls = ext == "m3u8"
            domStreams.add(
              BrowserDetectedStream(
                id = "dom_v_${mediaUrl.hashCode().toUInt()}",
                url = mediaUrl,
                label = "Vidéo HTML5 #${i + 1} ($ext)",
                mimeType = if (isHls) "application/x-mpegURL" else "video/mp4",
                extension = ext,
                quality = if (isHls) "Flux HLS" else "Page active",
                isAudioOnly = false,
                isAdaptiveManifest = isHls,
                sourceTag = "DOM page active",
              )
            )
          }
        }

        for (i in 0 until audioArr.length()) {
          val audioUrl = audioArr.optString(i)
          if (MediaCandidateScorer.containsDrmIndicator(audioUrl)) {
            drmDetected = true
            continue
          }
          if (MediaCandidateScorer.isValidContentVariant(audioUrl)) {
            val ext = UrlClassifier.guessExtensionFromUrlOrMime(audioUrl, "audio/mp4")
            domStreams.add(
              BrowserDetectedStream(
                id = "dom_a_${audioUrl.hashCode().toUInt()}",
                url = audioUrl,
                label = "Audio HTML5 #${i + 1} ($ext)",
                mimeType = if (ext == "mp3") "audio/mpeg" else "audio/mp4",
                extension = ext,
                quality = "Audio",
                isAudioOnly = true,
                isAdaptiveManifest = false,
                sourceTag = "DOM page active",
              )
            )
          }
        }
      }
    }

    val merged = mergeAndRankStreams(domStreams + observedNetworkStreams)
    return BrowserStreamDetectionReport(
      pageUrl = pageUrl,
      pageTitle = pageTitle,
      streams = merged,
      drmProtectedDetected = drmDetected,
      mseBlobOnlyDetected = sawBlob && merged.isEmpty(),
    )
  }

  fun mergeAndRankStreams(streams: List<BrowserDetectedStream>): List<BrowserDetectedStream> {
    if (streams.isEmpty()) return emptyList()
    val byUrl = LinkedHashMap<String, BrowserDetectedStream>()
    for (stream in streams) {
      if (!MediaCandidateScorer.isValidContentVariant(stream.url, stream.mimeType)) continue
      byUrl.putIfAbsent(stream.url, stream)
    }
    val rankedVariants =
      MediaCandidateScorer.filterAndRankVariants(byUrl.values.map { it.toMediaVariant() })
    return rankedVariants.mapNotNull { variant -> byUrl[variant.url] }
  }

  val domScanJavascript: String =
    """
    (function() {
      var urls = [];
      var audioUrls = [];
      var sawBlob = false;
      var hasDrm = false;
      var adSelector = '.ad-showing, .ytp-ad-player-overlay, [class*="ad-container"], [id*="ad_"], [data-ad], [aria-label*="Sponsored"], [aria-label*="Sponsorisé"]';
      document.querySelectorAll('video, video source').forEach(function(el) {
        if (el.closest && el.closest(adSelector)) return;
        if (el.mediaKeys) hasDrm = true;
        var s = el.currentSrc || el.src;
        if (!s) return;
        if (s.startsWith('blob:')) { sawBlob = true; return; }
        if (s.startsWith('http')) urls.push(s);
      });
      document.querySelectorAll('audio, audio source').forEach(function(el) {
        if (el.closest && el.closest(adSelector)) return;
        if (el.mediaKeys) hasDrm = true;
        var s = el.currentSrc || el.src;
        if (s && s.startsWith('blob:')) { sawBlob = true; return; }
        if (s && s.startsWith('http')) audioUrls.push(s);
      });
      document.querySelectorAll('meta[property="og:video"], meta[property="og:video:secure_url"], meta[property="og:video:url"]').forEach(function(m) {
        if (m.content && m.content.startsWith('http')) urls.push(m.content);
      });
      document.querySelectorAll('meta[property="og:audio"], meta[property="og:audio:secure_url"]').forEach(function(m) {
        if (m.content && m.content.startsWith('http')) audioUrls.push(m.content);
      });
      return JSON.stringify({
        urls: Array.from(new Set(urls)),
        audioUrls: Array.from(new Set(audioUrls)),
        sawBlob: sawBlob,
        hasDrm: hasDrm
      });
    })();
    """.trimIndent()
}
