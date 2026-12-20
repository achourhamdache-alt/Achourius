package com.example.data.extractor

import androidx.core.net.toUri
import com.example.model.PlatformType

object UrlClassifier {
  private val urlRegex = Regex("""https?://[^\s<>"'\)\]]+""", RegexOption.IGNORE_CASE)

  private val shortenerHosts =
    setOf(
      "t.co",
      "pin.it",
      "fb.watch",
      "instagr.am",
      "bit.ly",
      "tinyurl.com",
      "ow.ly",
      "is.gd",
      "buff.ly",
      "rebrand.ly",
      "shorturl.at",
      "rb.gy",
      "goo.gl",
    )

  private val directMediaExtensions =
    setOf(
      "mp4",
      "m4v",
      "webm",
      "mov",
      "mkv",
      "mp3",
      "m4a",
      "aac",
      "ogg",
      "wav",
      "jpg",
      "jpeg",
      "png",
      "webp",
      "gif",
    )

  private val adOrTrackerKeywords =
    listOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "adservice.google",
      "pagead2.",
      "imasdk.googleapis.com",
      "facebook.com/tr",
      "connect.facebook.net",
      "://analytics.",
      ".analytics.",
      "/analytics/",
      "google-analytics",
      "://telemetry.",
      ".telemetry.",
      "/telemetry/",
      "://pixel.",
      ".pixel.",
      "/pixel.",
      "/pixel/",
      "favicon",
      "sprite",
      "://ads.",
      ".ads.",
      "/ads.",
      "/ads/",
      "/ad/",
      "adserver",
      "adsystem",
      "taboola.com",
      "outbrain.com",
      "/vast",
      "vast.xml",
      "vast_",
      "/vmap",
      "vmap.xml",
      "preroll",
      "midroll",
      "postroll",
      "bumper",
      "promoted",
      "sponsored",
    )

  fun extractFirstUrl(rawInput: String): String? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val match = urlRegex.find(trimmed)
    if (match != null) {
      return match.value.trimEnd('.', ',', ';', '!', '?')
    }
    if (!trimmed.contains(" ") && trimmed.contains(".")) {
      return "https://$trimmed"
    }
    return null
  }

  fun normalizeUrl(rawUrl: String): String {
    val extracted = extractFirstUrl(rawUrl) ?: rawUrl.trim()
    val parsed = runCatching { extracted.toUri() }.getOrNull() ?: return extracted
    val scheme = parsed.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return extracted
    val host = parsed.host?.lowercase() ?: return extracted

    // Unwrap Facebook external linkshim (l.facebook.com/l.php?u=...)
    if (host.endsWith("facebook.com") && parsed.path == "/l.php") {
      parsed.getQueryParameter("u")?.takeIf { it.startsWith("http") }?.let { unwrapped ->
        return normalizeUrl(unwrapped)
      }
    }

    val platform = detectPlatform(extracted)
    val queryNames = runCatching { parsed.queryParameterNames }.getOrDefault(emptySet())
    if (queryNames.isEmpty()) return extracted

    val builder = parsed.buildUpon().clearQuery()
    for (name in queryNames) {
      val shouldStrip =
        when {
          name.startsWith("utm_", ignoreCase = true) -> true
          name == "fbclid" || name == "gclid" || name == "mc_cid" || name == "mc_eid" -> true
          name == "si" && platform == PlatformType.YOUTUBE -> true
          name == "igsh" || name == "igshid" -> true
          name == "s" && platform == PlatformType.X_TWITTER -> true
          name == "t" && platform == PlatformType.X_TWITTER -> true
          else -> false
        }
      if (!shouldStrip) {
        val values = parsed.getQueryParameters(name)
        for (value in values) {
          builder.appendQueryParameter(name, value)
        }
      }
    }
    val cleaned = builder.build().toString()
    return if (host.isNotBlank()) cleaned else extracted
  }

  fun isLikelyShortLink(url: String): Boolean {
    val parsed = runCatching { url.toUri() }.getOrNull() ?: return false
    val host = parsed.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return false
    val path = parsed.path?.lowercase().orEmpty()
    return host in shortenerHosts ||
      (host.endsWith("facebook.com") && (path.startsWith("/share/") || path == "/l.php"))
  }

  fun detectPlatform(url: String): PlatformType {
    val parsed = runCatching { url.toUri() }.getOrNull()
    val host = parsed?.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: ""
    val path = parsed?.path?.lowercase().orEmpty()

    if (hasDirectMediaExtension(path)) {
      return PlatformType.DIRECT
    }

    return when {
      host == "youtu.be" ||
        host.endsWith("youtube.com") ||
        host.endsWith("youtube-nocookie.com") -> PlatformType.YOUTUBE
      host == "fb.watch" ||
        host == "fb.com" ||
        host.endsWith("facebook.com") -> PlatformType.FACEBOOK
      host == "instagr.am" || host.endsWith("instagram.com") -> PlatformType.INSTAGRAM
      host.endsWith("threads.net") || host.endsWith("threads.com") -> PlatformType.THREADS
      host == "t.co" ||
        host == "x.com" ||
        host.endsWith(".x.com") ||
        host == "twitter.com" ||
        host.endsWith(".twitter.com") -> PlatformType.X_TWITTER
      host == "pin.it" || host.contains("pinterest.") -> PlatformType.PINTEREST
      else -> PlatformType.GENERIC_WEB
    }
  }

  fun hasDirectMediaExtension(path: String): Boolean {
    val cleanPath = path.substringBefore('?').substringBefore('#').lowercase()
    val ext = cleanPath.substringAfterLast('.', "")
    return ext in directMediaExtensions
  }

  fun guessExtensionFromUrlOrMime(url: String, mimeType: String?): String {
    val fromMime =
      when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "audio/mp4", "audio/aac" -> "m4a"
        "audio/mpeg" -> "mp3"
        "audio/ogg" -> "ogg"
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> null
      }
    if (fromMime != null) return fromMime
    val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
    return if (ext in directMediaExtensions) ext else "mp4"
  }

  fun isLikelyAdOrTrackerUrl(url: String): Boolean {
    val lower = url.lowercase()
    return adOrTrackerKeywords.any { lower.contains(it) }
  }

  fun extractYouTubeVideoId(url: String): String? {
    val parsed = runCatching { url.toUri() }.getOrNull() ?: return null
    val host = parsed.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
    val segments = parsed.pathSegments
    if (host == "youtu.be") {
      return segments.firstOrNull()?.takeIf { it.isNotBlank() }
    }
    if (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")) {
      parsed.getQueryParameter("v")?.takeIf { it.isNotBlank() }?.let { return it }
      if (segments.size >= 2 && segments[0] in setOf("shorts", "embed", "live", "v")) {
        return segments[1].takeIf { it.isNotBlank() }
      }
    }
    return null
  }

  fun extractPostShortcode(url: String, platform: PlatformType): String? {
    val parsed = runCatching { url.toUri() }.getOrNull() ?: return null
    val segments = parsed.pathSegments
    return when (platform) {
      PlatformType.INSTAGRAM -> {
        val idx = segments.indexOfFirst { it in setOf("p", "reel", "reels", "tv") }
        if (idx >= 0 && idx + 1 < segments.size) segments[idx + 1] else null
      }
      PlatformType.THREADS -> {
        val idx = segments.indexOf("post")
        if (idx >= 0 && idx + 1 < segments.size) segments[idx + 1] else null
      }
      PlatformType.X_TWITTER -> {
        val idx = segments.indexOf("status")
        if (idx >= 0 && idx + 1 < segments.size) segments[idx + 1] else null
      }
      PlatformType.PINTEREST -> {
        val idx = segments.indexOf("pin")
        if (idx >= 0 && idx + 1 < segments.size) segments[idx + 1] else null
      }
      PlatformType.FACEBOOK -> {
        parsed.getQueryParameter("v")?.takeIf { it.isNotBlank() }?.let { return it }
        val idx = segments.indexOfFirst { it in setOf("videos", "reel", "posts") }
        if (idx >= 0 && idx + 1 < segments.size) segments[idx + 1] else null
      }
      else -> null
    }
  }
}
