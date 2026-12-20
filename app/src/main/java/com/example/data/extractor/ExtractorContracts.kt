package com.example.data.extractor

import com.example.model.ExtractionResult
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.UserAgentMode
import java.net.URLEncoder

data class ExtractionRequest(
  val rawUrl: String,
  val useBrowserSession: Boolean = false,
  val userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
  val explicitCookieHeader: String? = null,
)

interface PlatformExtractor {
  val platform: PlatformType

  fun supports(detectedPlatform: PlatformType): Boolean = detectedPlatform == platform

  suspend fun extract(
    originalUrl: String,
    resolvedUrl: String,
    detectedPlatform: PlatformType,
    request: ExtractionRequest,
  ): ExtractionResult
}

internal object ExtractorSupport {
  fun resolveCookieHeader(
    httpProvider: HttpClientProvider,
    url: String,
    request: ExtractionRequest,
  ): String? {
    if (!request.explicitCookieHeader.isNullOrBlank()) return request.explicitCookieHeader
    if (!request.useBrowserSession) return null
    return httpProvider.getAuthorizedCookies(url)
  }

  fun encodeUrlParam(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name())

  fun classifyHttpFailure(
    originalUrl: String,
    fetch: HttpFetchResult,
    platform: PlatformType,
    parsedTitle: String? = null,
    parsedThumb: String? = null,
    parsedDescription: String? = null,
    parsedAuthor: String? = null,
    parsedPublishedAt: String? = null,
  ): ExtractionResult {
    if (fetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = platform,
        detail = fetch.errorMessage ?: "Erreur réseau temporaire.",
      )
    }
    return when (fetch.statusCode) {
      401, 403 ->
        ExtractionResult.RequiresAuthorization(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = platform,
          title = parsedTitle,
          thumbnailUrl = parsedThumb,
          detail =
            "Accès restreint (HTTP ${fetch.statusCode}). Connectez-vous à votre compte autorisé dans le navigateur intégré puis réessayez.",
          description = parsedDescription,
          author = parsedAuthor,
          publishedAt = parsedPublishedAt,
        )
      404, 410 ->
        ExtractionResult.PrivateOrUnavailable(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = platform,
          detail = "Contenu supprimé, privé ou introuvable (HTTP ${fetch.statusCode}).",
        )
      429 ->
        ExtractionResult.TechnicalError(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = platform,
          title = parsedTitle,
          thumbnailUrl = parsedThumb,
          detail =
            "La plateforme limite temporairement les requêtes automatiques (HTTP 429). Utilisez le navigateur intégré ou réessayez plus tard.",
          description = parsedDescription,
          author = parsedAuthor,
          publishedAt = parsedPublishedAt,
        )
      else ->
        ExtractionResult.TechnicalError(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = platform,
          title = parsedTitle,
          thumbnailUrl = parsedThumb,
          detail =
            fetch.errorMessage
              ?: "Réponse HTTP ${fetch.statusCode}. Ouverture recommandée dans le navigateur intégré.",
          description = parsedDescription,
          author = parsedAuthor,
          publishedAt = parsedPublishedAt,
        )
    }
  }
}

object MediaCandidateScorer {
  private val drmMarkers =
    listOf(
      "widevine",
      "playready",
      "fairplay",
      "clearkey",
      "drmfamilies",
      "sample-aes",
      "edef8ba9-79d6-4ace-a3c8-27dcd51d21ed",
    )

  private val irrelevantAssetMarkers =
    listOf(
      "s150x150",
      "p50x50",
      "s40x40",
      "static.cdninstagram.com/rsrc",
      "rsrc.php",
      "/avatar",
      "profile_images",
      "default_profile",
      "1x1.",
      "blank.mp4",
      "placeholder",
      "emoji",
      ".svg",
    )

  private val suggestedOrRecommendationMarkers =
    listOf(
      "related_video",
      "suggested_video",
      "upnext",
      "recommended_video",
      "ad_break",
      "adunit",
    )

  fun containsDrmIndicator(text: String): Boolean {
    val lower = text.lowercase()
    return drmMarkers.any { lower.contains(it) }
  }

  fun isValidContentVariant(url: String, mimeType: String? = null): Boolean {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return false
    if (UrlClassifier.isLikelyAdOrTrackerUrl(url)) return false
    val lower = url.lowercase()
    if (irrelevantAssetMarkers.any { lower.contains(it) }) return false
    if (suggestedOrRecommendationMarkers.any { lower.contains(it) }) return false
    if (containsDrmIndicator(lower)) return false
    if (mimeType != null && containsDrmIndicator(mimeType)) return false
    return true
  }

  fun filterAndRankVariants(variants: List<MediaVariant>): List<MediaVariant> {
    return variants
      .filter { isValidContentVariant(it.url, it.mimeType) }
      .distinctBy { it.url }
      .sortedWith(
        compareByDescending<MediaVariant> { !it.isAudioOnly }
          .thenByDescending { it.mimeType.startsWith("video/", ignoreCase = true) }
          .thenByDescending { it.isProgressive }
          .thenByDescending { qualityScore(it.quality) }
          .thenByDescending { it.estimatedBytes }
      )
  }

  private fun qualityScore(quality: String): Int {
    val q = quality.lowercase()
    return when {
      q.contains("2160") || q.contains("4k") -> 2160
      q.contains("1440") -> 1440
      q.contains("1080") -> 1080
      q.contains("720") || q.contains("hd") -> 720
      q.contains("480") -> 480
      q.contains("360") || q.contains("sd") -> 360
      q.contains("origin") -> 900
      else -> Regex("""(\d{3,4})p""").find(q)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 240
    }
  }
}
