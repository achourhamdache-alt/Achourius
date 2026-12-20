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

class FacebookExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.FACEBOOK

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
        userAgentMode = UserAgentMode.DESKTOP,
        cookieHeader = cookieHeader,
      )
    if (fetch.isNetworkError) {
      return ExtractionResult.NetworkError(
        originalUrl = originalUrl,
        platform = platform,
        detail = fetch.errorMessage ?: "Erreur réseau Facebook.",
      )
    }

    val html = fetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val requestedId =
      UrlClassifier.extractPostShortcode(fetch.finalUrl, PlatformType.FACEBOOK)
        ?: UrlClassifier.extractPostShortcode(resolvedUrl, PlatformType.FACEBOOK)

    val searchSlice =
      if (requestedId != null) {
        val idx = html.indexOf(requestedId)
        if (idx >= 0) {
          html.substring(idx, minOf(html.length, idx + 8000))
        } else {
          html
        }
      } else {
        html
      }

    val rawTitle = meta.title?.takeIf { !it.equals("Facebook", ignoreCase = true) }
    val title = MetadataSanitizer.cleanTitle(rawTitle) ?: "Média Facebook"

    val jsonMessage =
      Regex(""""message"\s*:\s*\{\s*"text"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(searchSlice)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanDescription(it) }
    val description =
      listOfNotNull(jsonMessage, meta.description)
        .maxByOrNull { it.length }

    val jsonAuthor =
      Regex(""""actors"\s*:\s*\[\s*\{[^}]*"name"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(searchSlice)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanText(it) }
    val author = jsonAuthor ?: meta.author

    val jsonPublishedRaw =
      Regex(""""(?:publish_time|creation_time)"\s*:\s*(\d{10,13})""")
        .find(searchSlice)
        ?.groupValues
        ?.getOrNull(1)
    val publishedAt =
      MetadataSanitizer.cleanPublishedDate(jsonPublishedRaw) ?: meta.publishedAt

    val jsonThumb =
      Regex(""""preferred_thumbnail"\s*:\s*\{\s*"image"\s*:\s*\{\s*"uri"\s*:\s*"(https?:[^"]+)"""")
        .find(searchSlice)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { HtmlMetadataParser.unescapeJsonUrl(it) }
    val thumb = jsonThumb ?: meta.ogImageUrls.firstOrNull()

    val rawVariants = mutableListOf<MediaVariant>()

    // 1. Native HD / SD video fields (prioritize block starting at requestedId if present)
    val hdRegex =
      Regex(""""(?:browser_native_hd_url|playable_url_quality_hd|hd_src)"\s*:\s*"(https?:[^"]+)"""")
    val sdRegex =
      Regex(""""(?:browser_native_sd_url|playable_url|sd_src)"\s*:\s*"(https?:[^"]+)"""")

    hdRegex.findAll(searchSlice).take(6).forEachIndexed { idx, match ->
      val raw = match.groupValues.getOrNull(1) ?: return@forEachIndexed
      val url = HtmlMetadataParser.unescapeJsonUrl(raw)
      if (MediaCandidateScorer.isValidContentVariant(url)) {
        rawVariants.add(
          MediaVariant(
            id = "fb_hd_$idx",
            label = "Vidéo HD (MP4)",
            quality = "720p HD",
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "Métadonnées publiques Facebook",
          )
        )
      }
    }

    sdRegex.findAll(searchSlice).take(6).forEachIndexed { idx, match ->
      val raw = match.groupValues.getOrNull(1) ?: return@forEachIndexed
      val url = HtmlMetadataParser.unescapeJsonUrl(raw)
      if (MediaCandidateScorer.isValidContentVariant(url)) {
        rawVariants.add(
          MediaVariant(
            id = "fb_sd_$idx",
            label = "Vidéo SD (MP4)",
            quality = "360p SD",
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "Métadonnées publiques Facebook",
          )
        )
      }
    }

    // 2. Standard public OpenGraph, JSON-LD & HTML5 sources
    (meta.ogVideoUrls + meta.jsonLdVideoUrls + meta.html5VideoUrls)
      .distinct()
      .forEachIndexed { index, url ->
        rawVariants.add(
          MediaVariant(
            id = "fb_og_$index",
            label = if (index == 0) "Vidéo Facebook (Public)" else "Flux alternatif #${index + 1}",
            quality = "Standard",
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "OpenGraph / JSON-LD",
          )
        )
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

    if (MediaCandidateScorer.containsDrmIndicator(html)) {
      return ExtractionResult.DrmProtected(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = platform,
        title = title,
        thumbnailUrl = thumb,
        detail =
          "Ce média Facebook signale une protection DRM. Achourius Downloader conserve votre lien original pour le navigateur intégré.",
        description = description,
        author = author,
        publishedAt = publishedAt,
      )
    }

    if (fetch.finalUrl.contains("/login", ignoreCase = true) ||
      fetch.finalUrl.contains("checkpoint", ignoreCase = true) ||
      html.contains("You must log in", ignoreCase = true) ||
      html.contains("Vous devez vous connecter", ignoreCase = true)
    ) {
      return ExtractionResult.RequiresAuthorization(
        originalUrl = originalUrl,
        canonicalUrl = fetch.finalUrl,
        platform = platform,
        title = title,
        thumbnailUrl = thumb,
        detail =
          "Facebook exige une session authentifiée pour accéder à ce contenu. Ouvrez le lien dans le navigateur intégré puis réessayez.",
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
        "Aucun flux vidéo public direct détecté sur Facebook. Ouvrez le lien dans le navigateur intégré pour afficher et capturer le média.",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }
}
