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

class DirectAndWebExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.DIRECT

  override fun supports(detectedPlatform: PlatformType): Boolean =
    detectedPlatform == PlatformType.DIRECT || detectedPlatform == PlatformType.GENERIC_WEB

  override suspend fun extract(
    originalUrl: String,
    resolvedUrl: String,
    detectedPlatform: PlatformType,
    request: ExtractionRequest,
  ): ExtractionResult {
    val cookieHeader = ExtractorSupport.resolveCookieHeader(httpProvider, resolvedUrl, request)
    val head = httpProvider.probeMediaHeaders(resolvedUrl, request.userAgentMode, cookieHeader)
    if (head.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = detectedPlatform,
        detail = head.errorMessage ?: "Erreur réseau.",
      )
    }

    val headMime = head.contentType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
    val isManifestUrl =
      head.finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
        head.finalUrl.substringBefore('?').endsWith(".mpd", ignoreCase = true) ||
        headMime.contains("mpegurl") ||
        headMime.contains("dash+xml")

    if (!isManifestUrl &&
      head.statusCode in 200..299 &&
      (headMime.startsWith("video/") ||
        headMime.startsWith("audio/") ||
        headMime.startsWith("image/") ||
        UrlClassifier.hasDirectMediaExtension(head.finalUrl))
    ) {
      val ext = UrlClassifier.guessExtensionFromUrlOrMime(head.finalUrl, headMime)
      val fileNameTitle =
        MetadataSanitizer.cleanTitle(
          head.finalUrl.substringBefore('?').substringAfterLast('/')
        ) ?: "Média direct.$ext"
      return ExtractionResult.Success(
        ExtractedMedia(
          originalUrl = originalUrl,
          canonicalUrl = head.finalUrl,
          platform = PlatformType.DIRECT,
          title = fileNameTitle,
          thumbnailUrl = if (headMime.startsWith("image/")) head.finalUrl else null,
          variants =
            listOf(
              MediaVariant(
                id = "direct_0",
                label = "Fichier direct ($ext)",
                quality = "Originale",
                mimeType = headMime.ifBlank { "video/mp4" },
                extension = ext,
                url = head.finalUrl,
                estimatedBytes = head.contentLength,
                isAudioOnly = headMime.startsWith("audio/"),
                sourceMethod = "Lien direct HTTP",
              )
            ),
        )
      )
    }

    val fetch = httpProvider.fetchText(resolvedUrl, request.userAgentMode, cookieHeader)
    if (fetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = detectedPlatform,
        detail = fetch.errorMessage ?: "Erreur réseau.",
      )
    }
    if (fetch.statusCode >= 400) {
      return ExtractorSupport.classifyHttpFailure(originalUrl, fetch, detectedPlatform)
    }

    val fetchMime = fetch.contentType?.lowercase()?.substringBefore(';')?.trim().orEmpty()
    val bodyText = fetch.bodyText.orEmpty()

    val isFetchManifest =
      fetch.finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
        fetch.finalUrl.substringBefore('?').endsWith(".mpd", ignoreCase = true) ||
        fetchMime.contains("mpegurl") ||
        fetchMime.contains("dash+xml")

    if (isFetchManifest) {
      if (MediaCandidateScorer.containsDrmIndicator(bodyText) ||
        (bodyText.contains("#EXT-X-KEY", ignoreCase = true) &&
          !bodyText.contains("METHOD=NONE", ignoreCase = true))
      ) {
        return ExtractionResult.DrmProtected(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = detectedPlatform,
          title = fetch.finalUrl.substringBefore('?').substringAfterLast('/'),
          thumbnailUrl = null,
          detail =
            "Ce flux adaptatif (HLS/DASH) est chiffré ou protégé par DRM. Achourius Downloader respecte les DRM et conserve votre lien pour le navigateur intégré.",
        )
      }
    }

    if (!isFetchManifest &&
      (fetchMime.startsWith("video/") ||
        fetchMime.startsWith("audio/") ||
        fetchMime.startsWith("image/"))
    ) {
      val ext = UrlClassifier.guessExtensionFromUrlOrMime(fetch.finalUrl, fetchMime)
      return ExtractionResult.Success(
        ExtractedMedia(
          originalUrl = originalUrl,
          canonicalUrl = fetch.finalUrl,
          platform = PlatformType.DIRECT,
          title = fetch.finalUrl.substringBefore('?').substringAfterLast('/').ifBlank { "Média direct" },
          thumbnailUrl = if (fetchMime.startsWith("image/")) fetch.finalUrl else null,
          variants =
            listOf(
              MediaVariant(
                id = "direct_get",
                label = "Fichier direct ($ext)",
                quality = "Originale",
                mimeType = fetchMime,
                extension = ext,
                url = fetch.finalUrl,
                estimatedBytes = fetch.contentLength,
                isAudioOnly = fetchMime.startsWith("audio/"),
                sourceMethod = "Lien direct HTTP",
              )
            ),
        )
      )
    }

    val meta = HtmlMetadataParser.parse(bodyText)
    val rawVariants = mutableListOf<MediaVariant>()
    (meta.html5VideoUrls + meta.ogVideoUrls + meta.jsonLdVideoUrls)
      .distinct()
      .forEachIndexed { idx, url ->
        val ext = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4")
        rawVariants.add(
          MediaVariant(
            id = "web_vid_$idx",
            label = "Vidéo HTML5 / OpenGraph ($ext)",
            quality = "Standard",
            mimeType = "video/mp4",
            extension = ext,
            url = url,
            sourceMethod = "Page Web",
          )
        )
      }

    val rankedVariants = MediaCandidateScorer.filterAndRankVariants(rawVariants)
    if (rankedVariants.isNotEmpty()) {
      return ExtractionResult.Success(
        ExtractedMedia(
          originalUrl = originalUrl,
          canonicalUrl = meta.canonicalUrl ?: fetch.finalUrl,
          platform = detectedPlatform,
          title = meta.title ?: "Média Web",
          description = meta.description,
          author = meta.author,
          publishedAt = meta.publishedAt,
          thumbnailUrl = meta.ogImageUrls.firstOrNull(),
          variants = rankedVariants,
        )
      )
    }

    if (MediaCandidateScorer.containsDrmIndicator(bodyText)) {
      return ExtractionResult.DrmProtected(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = detectedPlatform,
        title = meta.title,
        thumbnailUrl = meta.ogImageUrls.firstOrNull(),
        detail =
          "Cette page utilise un lecteur protégé par DRM. Le lien original est conservé pour lecture dans le navigateur intégré.",
        description = meta.description,
        author = meta.author,
        publishedAt = meta.publishedAt,
      )
    }

    return ExtractionResult.TechnicalError(
      originalUrl = originalUrl,
      canonicalUrl = fetch.finalUrl,
      platform = detectedPlatform,
      title = meta.title,
      thumbnailUrl = meta.ogImageUrls.firstOrNull(),
      detail =
        "Aucun flux vidéo ou audio direct trouvé sur cette page. Ouvrez le lien dans le navigateur intégré pour détecter les médias chargés.",
      description = meta.description,
      author = meta.author,
      publishedAt = meta.publishedAt,
    )
  }
}
