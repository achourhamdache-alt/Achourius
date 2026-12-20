package com.example.data.extractor.impl

import com.example.data.extractor.ExtractionRequest
import com.example.data.extractor.ExtractorSupport
import com.example.data.extractor.HtmlMetadataParser
import com.example.data.extractor.HttpClientProvider
import com.example.data.extractor.MediaCandidateScorer
import com.example.data.extractor.MetadataSanitizer
import com.example.data.extractor.PlatformExtractor
import com.example.data.extractor.UrlClassifier
import com.example.model.ExtractedMedia
import com.example.model.ExtractionResult
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.UserAgentMode
import org.json.JSONArray
import org.json.JSONObject

class YouTubeExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.YOUTUBE

  override suspend fun extract(
    originalUrl: String,
    resolvedUrl: String,
    detectedPlatform: PlatformType,
    request: ExtractionRequest,
  ): ExtractionResult {
    val requestedVideoId =
      UrlClassifier.extractYouTubeVideoId(resolvedUrl)
        ?: UrlClassifier.extractYouTubeVideoId(originalUrl)
    val canonicalUrl =
      if (requestedVideoId != null) "https://www.youtube.com/watch?v=$requestedVideoId" else resolvedUrl

    // 1. Official YouTube oEmbed metadata (reliable title, author, thumbnail)
    var oembedTitle: String? = null
    var oembedAuthor: String? = null
    var oembedThumb: String? = null
    val oembedFetch =
      httpProvider.fetchText(
        url = "https://www.youtube.com/oembed?url=${ExtractorSupport.encodeUrlParam(canonicalUrl)}&format=json",
        userAgentMode = UserAgentMode.DESKTOP,
      )
    if (oembedFetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = platform,
        detail = oembedFetch.errorMessage ?: "Erreur réseau lors de la connexion à YouTube.",
      )
    }
    if (oembedFetch.statusCode == 200 && !oembedFetch.bodyText.isNullOrBlank()) {
      runCatching {
        val json = JSONObject(oembedFetch.bodyText)
        oembedTitle = MetadataSanitizer.cleanTitle(json.optString("title"))
        oembedAuthor = MetadataSanitizer.cleanText(json.optString("author_name"))
        oembedThumb = json.optString("thumbnail_url").takeIf { it.startsWith("http") }
      }
    }

    // 2. Inspect watch page metadata cleanly (respecting DRM and access controls)
    val cookieHeader = ExtractorSupport.resolveCookieHeader(httpProvider, canonicalUrl, request)
    val pageFetch =
      httpProvider.fetchText(
        url = canonicalUrl,
        userAgentMode = request.userAgentMode,
        cookieHeader = cookieHeader,
      )
    if (pageFetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = platform,
        detail = pageFetch.errorMessage ?: "Erreur réseau lors de l'analyse YouTube.",
      )
    }

    val html = pageFetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val playerJson = extractPlayerResponseJson(html)
    val videoDetails = playerJson?.optJSONObject("videoDetails")
    val microformatRenderer =
      playerJson?.optJSONObject("microformat")?.optJSONObject("playerMicroformatRenderer")

    val playerTitle = MetadataSanitizer.cleanTitle(videoDetails?.optString("title"))
    val playerAuthor = MetadataSanitizer.cleanText(videoDetails?.optString("author"))
    val playerDescription =
      MetadataSanitizer.cleanDescription(videoDetails?.optString("shortDescription"))
        ?: MetadataSanitizer.cleanDescription(
          microformatRenderer?.optJSONObject("description")?.optString("simpleText")
        )
    val playerPublishedAt =
      MetadataSanitizer.cleanPublishedDate(
        microformatRenderer?.optString("publishDate")?.takeIf { it.isNotBlank() }
          ?: microformatRenderer?.optString("uploadDate")?.takeIf { it.isNotBlank() }
      )
    val playerThumb = extractHighestResThumbnail(videoDetails)

    val title = playerTitle ?: oembedTitle ?: meta.title ?: "Vidéo YouTube"
    val author = playerAuthor ?: oembedAuthor ?: meta.author
    val description =
      listOfNotNull(playerDescription, meta.description)
        .maxByOrNull { it.length }
    val publishedAt = playerPublishedAt ?: meta.publishedAt
    val thumb =
      playerThumb
        ?: oembedThumb
        ?: meta.ogImageUrls.firstOrNull()
        ?: requestedVideoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

    if (playerJson != null) {
      val playerVideoId = videoDetails?.optString("videoId")?.takeIf { it.isNotBlank() }
      // Strict target guard: never return a suggested/ad/unrelated video ID
      if (requestedVideoId != null &&
        playerVideoId != null &&
        !playerVideoId.equals(requestedVideoId, ignoreCase = true)
      ) {
        return ExtractionResult.TechnicalError(
          originalUrl = originalUrl,
          canonicalUrl = canonicalUrl,
          platform = platform,
          title = title,
          thumbnailUrl = thumb,
          detail =
            "La réponse reçue correspond à une autre vidéo ($playerVideoId au lieu de $requestedVideoId). Ouverture dans le navigateur intégré recommandée.",
          description = description,
          author = author,
          publishedAt = publishedAt,
        )
      }

      val playability = playerJson.optJSONObject("playabilityStatus")
      val status = playability?.optString("status").orEmpty()
      val reason = playability?.optString("reason").orEmpty()

      if (status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
        reason.contains("Sign in", ignoreCase = true) ||
        reason.contains("confirm your age", ignoreCase = true)
      ) {
        return ExtractionResult.RequiresAuthorization(
          originalUrl = originalUrl,
          canonicalUrl = canonicalUrl,
          platform = platform,
          title = title,
          thumbnailUrl = thumb,
          detail =
            "YouTube demande une connexion ou confirmation d'âge ($reason). Ouvrez le lien dans le navigateur intégré pour vous connecter.",
          description = description,
          author = author,
          publishedAt = publishedAt,
        )
      }

      if (status.equals("ERROR", ignoreCase = true) ||
        (status.equals("UNPLAYABLE", ignoreCase = true) &&
          (reason.contains("private", ignoreCase = true) ||
            reason.contains("unavailable", ignoreCase = true) ||
            reason.contains("removed", ignoreCase = true) ||
            reason.contains("copyright", ignoreCase = true)))
      ) {
        return ExtractionResult.PrivateOrUnavailable(
          originalUrl = originalUrl,
          canonicalUrl = canonicalUrl,
          platform = platform,
          detail = reason.ifBlank { "Vidéo privée, supprimée ou indisponible sur YouTube." },
        )
      }

      val streamingData = playerJson.optJSONObject("streamingData")
      val formats = streamingData?.optJSONArray("formats")
      val adaptiveFormats = streamingData?.optJSONArray("adaptiveFormats")

      var hasDrm = false
      val rawVariants = mutableListOf<MediaVariant>()

      fun inspectArray(arr: JSONArray?, isProgressive: Boolean) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
          val item = arr.optJSONObject(i) ?: continue
          if (item.has("drmFamilies")) {
            hasDrm = true
            continue
          }
          val directUrl = item.optString("url").takeIf { it.startsWith("http") } ?: continue
          if (!MediaCandidateScorer.isValidContentVariant(directUrl)) continue
          val mime = item.optString("mimeType").substringBefore(';').ifBlank { "video/mp4" }
          val qualityLabel =
            item.optString("qualityLabel").ifBlank {
              if (mime.startsWith("audio/")) "Audio" else item.optString("quality", "Standard")
            }
          val ext = UrlClassifier.guessExtensionFromUrlOrMime(directUrl, mime)
          val bytes = item.optString("contentLength").toLongOrNull() ?: -1L
          val isAudio = mime.startsWith("audio/")
          if (isProgressive || isAudio) {
            rawVariants.add(
              MediaVariant(
                id = "yt_${item.optInt("itag", i)}",
                label = if (isAudio) "Audio $ext ($qualityLabel)" else "Vidéo $qualityLabel ($ext)",
                quality = qualityLabel,
                mimeType = mime,
                extension = ext,
                url = directUrl,
                estimatedBytes = bytes,
                isAudioOnly = isAudio,
                isProgressive = isProgressive,
                sourceMethod = "YouTube public",
              )
            )
          }
        }
      }

      inspectArray(formats, isProgressive = true)
      inspectArray(adaptiveFormats, isProgressive = false)

      val rankedVariants = MediaCandidateScorer.filterAndRankVariants(rawVariants)

      if (hasDrm && rankedVariants.isEmpty()) {
        return ExtractionResult.DrmProtected(
          originalUrl = originalUrl,
          canonicalUrl = canonicalUrl,
          platform = platform,
          title = title,
          thumbnailUrl = thumb,
          detail =
            "Ce flux YouTube est protégé par DRM (Widevine/PlayReady). Achourius Downloader respecte les DRM et conserve le lien pour le navigateur intégré.",
          description = description,
          author = author,
          publishedAt = publishedAt,
        )
      }

      if (rankedVariants.isNotEmpty()) {
        val duration = videoDetails?.optString("lengthSeconds")?.toLongOrNull()
        return ExtractionResult.Success(
          ExtractedMedia(
            originalUrl = originalUrl,
            canonicalUrl = canonicalUrl,
            platform = platform,
            title = title,
            description = description,
            author = author,
            publishedAt = publishedAt,
            thumbnailUrl = thumb,
            durationSeconds = duration,
            variants = rankedVariants,
          )
        )
      }
    }

    if (pageFetch.statusCode >= 400) {
      return ExtractorSupport.classifyHttpFailure(
        originalUrl = originalUrl,
        fetch = pageFetch,
        platform = platform,
        parsedTitle = title,
        parsedThumb = thumb,
        parsedDescription = description,
        parsedAuthor = author,
        parsedPublishedAt = publishedAt,
      )
    }

    return ExtractionResult.TechnicalError(
      originalUrl = originalUrl,
      canonicalUrl = canonicalUrl,
      platform = platform,
      title = title,
      thumbnailUrl = thumb,
      detail =
        "Métadonnées YouTube récupérées, mais aucun flux progressif public non chiffré n'est exposé directement. Ouvrez le lien dans le navigateur intégré.",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }

  private fun extractHighestResThumbnail(videoDetails: JSONObject?): String? {
    val thumbs = videoDetails?.optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: return null
    var bestUrl: String? = null
    var bestWidth = -1
    for (i in 0 until thumbs.length()) {
      val item = thumbs.optJSONObject(i) ?: continue
      val url = item.optString("url").takeIf { it.startsWith("http") } ?: continue
      val width = item.optInt("width", 0)
      if (width >= bestWidth) {
        bestWidth = width
        bestUrl = url
      }
    }
    return bestUrl
  }

  private fun extractPlayerResponseJson(html: String): JSONObject? {
    val markers = listOf("var ytInitialPlayerResponse = ", "ytInitialPlayerResponse = ")
    for (marker in markers) {
      val idx = html.indexOf(marker)
      if (idx >= 0) {
        val start = html.indexOf('{', idx + marker.length)
        if (start >= 0) {
          val rawJson = extractBalancedJsonObject(html, start) ?: continue
          return runCatching { JSONObject(rawJson) }.getOrNull()
        }
      }
    }
    return null
  }

  private fun extractBalancedJsonObject(source: String, startIndex: Int): String? {
    var depth = 0
    var inString = false
    var escaped = false
    val limit = minOf(source.length, startIndex + 750_000)
    for (i in startIndex until limit) {
      val c = source[i]
      if (escaped) {
        escaped = false
        continue
      }
      if (c == '\\' && inString) {
        escaped = true
        continue
      }
      if (c == '"') {
        inString = !inString
        continue
      }
      if (!inString) {
        if (c == '{') depth++
        else if (c == '}') {
          depth--
          if (depth == 0) {
            return source.substring(startIndex, i + 1)
          }
        }
      }
    }
    return null
  }
}
