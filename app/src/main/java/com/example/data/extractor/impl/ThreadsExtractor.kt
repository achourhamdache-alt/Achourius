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

class ThreadsExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.THREADS

  override suspend fun extract(
    originalUrl: String,
    resolvedUrl: String,
    detectedPlatform: PlatformType,
    request: ExtractionRequest,
  ): ExtractionResult {
    val cookieHeader = ExtractorSupport.resolveCookieHeader(httpProvider, resolvedUrl, request)
    val fetch =
      httpProvider.fetchText(
        url = resolvedUrl,
        userAgentMode = request.userAgentMode,
        cookieHeader = cookieHeader,
      )
    if (fetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = platform,
        detail = fetch.errorMessage ?: "Erreur réseau Threads.",
      )
    }

    val html = fetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val title =
      MetadataSanitizer.cleanTitle(
        meta.title?.takeIf { !it.equals("Threads", ignoreCase = true) }
      ) ?: "Publication Threads"

    val jsonCaption =
      Regex(""""caption"\s*:\s*\{\s*"text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanDescription(it) }
    val description = listOfNotNull(jsonCaption, meta.description).maxByOrNull { it.length }

    val jsonTakenAt =
      Regex(""""taken_at"\s*:\s*(\d{10,13})""").find(html)?.groupValues?.getOrNull(1)
    val publishedAt = meta.publishedAt ?: MetadataSanitizer.cleanPublishedDate(jsonTakenAt)
    val author = meta.author
    val thumb = meta.ogImageUrls.firstOrNull()

    val rawVariants = mutableListOf<MediaVariant>()
    val embeddedVideoRegex =
      Regex(""""video_versions"\s*:\s*\[\s*\{[^}]*"url"\s*:\s*"(https?:[^"]+)"""")
    val embeddedVideos =
      embeddedVideoRegex.findAll(html).take(2).map {
        HtmlMetadataParser.unescapeJsonUrl(it.groupValues[1])
      }

    (meta.ogVideoUrls + meta.jsonLdVideoUrls + meta.html5VideoUrls + embeddedVideos)
      .distinct()
      .forEachIndexed { idx, url ->
        rawVariants.add(
          MediaVariant(
            id = "th_vid_$idx",
            label = "Vidéo Threads (MP4)",
            quality = "720p HD",
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "OpenGraph / JSON-LD",
          )
        )
      }

    if (rawVariants.isEmpty()) {
      (meta.jsonLdImageUrls + meta.ogImageUrls).distinct().forEachIndexed { idx, url ->
        rawVariants.add(
          MediaVariant(
            id = "th_img_$idx",
            label = "Image Threads",
            quality = "Originale",
            mimeType = "image/jpeg",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "image/jpeg"),
            url = url,
            sourceMethod = "OpenGraph",
          )
        )
      }
    }

    val rankedVariants = MediaCandidateScorer.filterAndRankVariants(rawVariants)
    if (rankedVariants.isNotEmpty()) {
      return ExtractionResult.Success(
        ExtractedMedia(
          originalUrl = originalUrl,
          canonicalUrl = meta.canonicalUrl ?: fetch.finalUrl,
          platform = platform,
          title = title,
          description = description,
          author = author,
          publishedAt = publishedAt,
          thumbnailUrl = thumb,
          variants = rankedVariants,
        )
      )
    }

    if (fetch.finalUrl.contains("/login", ignoreCase = true) ||
      fetch.finalUrl.contains("accounts/login", ignoreCase = true)
    ) {
      return ExtractionResult.RequiresAuthorization(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = platform,
        title = title,
        thumbnailUrl = thumb,
        detail =
          "Threads demande une session connectée pour afficher cette publication. Ouvrez-la dans le navigateur intégré.",
        description = description,
        author = author,
        publishedAt = publishedAt,
      )
    }

    if (fetch.statusCode >= 400) {
      return ExtractorSupport.classifyHttpFailure(
        originalUrl = originalUrl,
        fetch = fetch,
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
      canonicalUrl = fetch.finalUrl,
      platform = platform,
      title = title,
      thumbnailUrl = thumb,
      detail =
        "Threads n'a pas exposé de média direct en HTML statique. Ouvrez le lien dans le navigateur intégré pour capturer le flux.",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }
}
