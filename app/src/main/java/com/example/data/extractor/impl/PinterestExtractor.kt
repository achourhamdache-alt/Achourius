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

class PinterestExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.PINTEREST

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
        detail = fetch.errorMessage ?: "Erreur réseau Pinterest.",
      )
    }

    val html = fetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val title = MetadataSanitizer.cleanTitle(meta.title) ?: "Épingle Pinterest"
    val jsonAuthor =
      Regex(""""pinner"\s*:\s*\{[^}]*"full_name"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        .find(html)
        ?.groupValues
        ?.getOrNull(1)
        ?.let { MetadataSanitizer.cleanText(it) }
    val author = meta.author ?: jsonAuthor
    val jsonDate =
      Regex(""""created_at"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
    val publishedAt = meta.publishedAt ?: MetadataSanitizer.cleanPublishedDate(jsonDate)
    val description = meta.description
    val thumb = meta.ogImageUrls.firstOrNull()

    val rawVariants = mutableListOf<MediaVariant>()

    // 1. Direct MP4 pins from v.pinimg.com
    val pinMp4Regex = Regex("""https://v\d*\.pinimg\.com/videos/[^"'\s\\]+\.mp4""")
    pinMp4Regex.findAll(html).take(4).forEachIndexed { idx, match ->
      val url = HtmlMetadataParser.unescapeJsonUrl(match.value)
      val quality =
        when {
          url.contains("1080p") -> "1080p"
          url.contains("720p") -> "720p"
          url.contains("480p") -> "480p"
          else -> "MP4"
        }
      rawVariants.add(
        MediaVariant(
          id = "pin_mp4_$idx",
          label = "Vidéo Pinterest $quality (MP4)",
          quality = quality,
          mimeType = "video/mp4",
          extension = "mp4",
          url = url,
          sourceMethod = "Métadonnées publiques Pinterest",
        )
      )
    }

    // 2. OpenGraph / JSON-LD video
    (meta.ogVideoUrls + meta.jsonLdVideoUrls).distinct().forEachIndexed { idx, url ->
      rawVariants.add(
        MediaVariant(
          id = "pin_og_vid_$idx",
          label = "Vidéo Pinterest",
          quality = "Standard",
          mimeType = "video/mp4",
          extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
          url = url,
          sourceMethod = "OpenGraph / JSON-LD",
        )
      )
    }

    // 3. High-res image pins (originals / 736x)
    val pinImgRegex =
      Regex("""https://i\.pinimg\.com/(?:originals|736x)/[^"'\s\\]+\.(?:jpg|jpeg|png|webp)""")
    pinImgRegex.findAll(html).take(4).forEachIndexed { idx, match ->
      val url = HtmlMetadataParser.unescapeJsonUrl(match.value)
      val isOriginal = url.contains("/originals/")
      rawVariants.add(
        MediaVariant(
          id = "pin_img_$idx",
          label = if (isOriginal) "Image Haute Définition (Originale)" else "Image Pinterest (736px)",
          quality = if (isOriginal) "Originale" else "736p",
          mimeType = "image/jpeg",
          extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "image/jpeg"),
          url = url,
          sourceMethod = "Pinterest CDN",
        )
      )
    }

    if (rawVariants.isEmpty()) {
      meta.ogImageUrls.forEachIndexed { idx, url ->
        rawVariants.add(
          MediaVariant(
            id = "pin_og_img_$idx",
            label = "Image Pinterest",
            quality = "Standard",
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
          thumbnailUrl = thumb ?: rankedVariants.firstOrNull { it.mimeType.startsWith("image/") }?.url,
          variants = rankedVariants,
        )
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
        "Aucun média détecté sur cette épingle. Ouvrez le lien dans le navigateur intégré pour l'inspecter.",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }
}
