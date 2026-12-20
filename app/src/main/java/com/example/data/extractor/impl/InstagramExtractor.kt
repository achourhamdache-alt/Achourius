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

class InstagramExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.INSTAGRAM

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
        detail = fetch.errorMessage ?: "Erreur réseau Instagram.",
      )
    }

    val html = fetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val title =
      MetadataSanitizer.cleanTitle(
        meta.title?.takeIf { !it.equals("Instagram", ignoreCase = true) }
      ) ?: "Publication Instagram"

    val jsonCaption =
      Regex(""""caption"\s*:\s*\{\s*"text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanDescription(it) }
    val description =
      listOfNotNull(jsonCaption, meta.description)
        .maxByOrNull { it.length }

    val jsonAuthor =
      Regex(""""owner"\s*:\s*\{[^}]*"username"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanText(it) }
        ?.let { if (it.startsWith("@")) it else "@$it" }
    val author = meta.author ?: jsonAuthor

    val jsonTakenAt =
      Regex(""""(?:taken_at|taken_at_timestamp)"\s*:\s*(\d{10,13})""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
    val publishedAt = meta.publishedAt ?: MetadataSanitizer.cleanPublishedDate(jsonTakenAt)

    val thumb = meta.ogImageUrls.firstOrNull() ?: meta.jsonLdImageUrls.firstOrNull()

    val rawVariants = mutableListOf<MediaVariant>()

    val embeddedVideoRegex = Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""")
    val embeddedVideos =
      embeddedVideoRegex.findAll(html).take(3).map {
        HtmlMetadataParser.unescapeJsonUrl(it.groupValues[1])
      }

    (meta.ogVideoUrls + meta.jsonLdVideoUrls + meta.html5VideoUrls + embeddedVideos)
      .distinct()
      .forEachIndexed { idx, url ->
        rawVariants.add(
          MediaVariant(
            id = "ig_vid_$idx",
            label = if (idx == 0) "Vidéo / Reel Instagram (MP4)" else "Flux vidéo #${idx + 1}",
            quality = "720p HD",
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "OpenGraph / JSON-LD",
          )
        )
      }

    if (rawVariants.isEmpty()) {
      (meta.jsonLdImageUrls + meta.ogImageUrls).distinct().forEachIndexed { idx, imgUrl ->
        rawVariants.add(
          MediaVariant(
            id = "ig_img_$idx",
            label = "Image Instagram",
            quality = "Originale",
            mimeType = "image/jpeg",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(imgUrl, "image/jpeg"),
            url = imgUrl,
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

    if (html.contains("Sorry, this page isn't available", ignoreCase = true) ||
      html.contains("Cette page n’est malheureusement pas disponible", ignoreCase = true)
    ) {
      return ExtractionResult.PrivateOrUnavailable(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = platform,
        detail = "Cette publication Instagram est privée, supprimée ou introuvable.",
      )
    }

    if (fetch.finalUrl.contains("/accounts/login", ignoreCase = true) ||
      (html.contains("accounts/login", ignoreCase = true) && meta.ogVideoUrls.isEmpty())
    ) {
      return ExtractionResult.RequiresAuthorization(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = platform,
        title = title,
        thumbnailUrl = thumb,
        detail =
          "Instagram restreint l'accès sans session connectée. Ouvrez ce lien dans le navigateur intégré pour vous connecter puis réessayez.",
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
        "Aucun média public direct exposé par Instagram. Ouvrez le lien dans le navigateur intégré pour détecter le flux.",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }
}
