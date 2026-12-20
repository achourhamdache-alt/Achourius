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
import org.json.JSONObject

class XTwitterExtractor(
  private val httpProvider: HttpClientProvider,
) : PlatformExtractor {
  override val platform: PlatformType = PlatformType.X_TWITTER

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
        detail = fetch.errorMessage ?: "Erreur réseau X (Twitter).",
      )
    }

    val effectiveUrl = fetch.finalUrl
    val oembedFetch =
      httpProvider.fetchText(
        url = "https://publish.twitter.com/oembed?url=${ExtractorSupport.encodeUrlParam(effectiveUrl)}",
        userAgentMode = UserAgentMode.DESKTOP,
      )
    var oembedAuthor: String? = null
    var oembedTweetText: String? = null
    var oembedDate: String? = null
    if (oembedFetch.statusCode == 200 && !oembedFetch.bodyText.isNullOrBlank()) {
      runCatching {
        val json = JSONObject(oembedFetch.bodyText)
        oembedAuthor = MetadataSanitizer.cleanText(json.optString("author_name"))
        val oembedHtml = json.optString("html")
        if (oembedHtml.isNotBlank()) {
          val pText =
            Regex("""<p[^>]*>(.*?)</p>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
              .find(oembedHtml)
              ?.groupValues
              ?.getOrNull(1)
              ?.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
              ?.replace(Regex("""<[^>]+>"""), "")
          oembedTweetText = MetadataSanitizer.cleanDescription(pText)

          val dateRaw =
            Regex("""<a[^>]*>([^<]+)</a>\s*</blockquote>""", RegexOption.IGNORE_CASE)
              .find(oembedHtml)
              ?.groupValues
              ?.getOrNull(1)
          oembedDate = MetadataSanitizer.cleanPublishedDate(dateRaw)
        }
      }
    }

    val html = fetch.bodyText.orEmpty()
    val meta = HtmlMetadataParser.parse(html)
    val title =
      MetadataSanitizer.cleanTitle(meta.title?.takeIf { !it.equals("X", ignoreCase = true) })
        ?: "Post X (Twitter)"
    val author = oembedAuthor ?: meta.author
    val description =
      listOfNotNull(oembedTweetText, meta.description)
        .maxByOrNull { it.length }
    val publishedAt = meta.publishedAt ?: oembedDate
    val thumb = meta.ogImageUrls.firstOrNull()

    val rawVariants = mutableListOf<MediaVariant>()
    (meta.ogVideoUrls + meta.jsonLdVideoUrls + meta.html5VideoUrls)
      .distinct()
      .forEachIndexed { idx, url ->
        rawVariants.add(
          MediaVariant(
            id = "x_vid_$idx",
            label = "Vidéo X (MP4)",
            quality = extractResolutionQuality(url, "720p"),
            mimeType = "video/mp4",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "video/mp4"),
            url = url,
            sourceMethod = "OpenGraph / JSON-LD",
          )
        )
      }

    // Direct video.twimg.com MP4 references in public metadata
    val twimgMp4Regex = Regex("""https://video\.twimg\.com/[^"'\s\\]+\.mp4[^"'\s\\]*""")
    twimgMp4Regex.findAll(html).take(6).forEachIndexed { idx, match ->
      val url = HtmlMetadataParser.unescapeJsonUrl(match.value)
      val quality = extractResolutionQuality(url, "MP4")
      rawVariants.add(
        MediaVariant(
          id = "x_twimg_$idx",
          label = "Vidéo Twimg ($quality)",
          quality = quality,
          mimeType = "video/mp4",
          extension = "mp4",
          url = url,
          sourceMethod = "Métadonnées publiques X",
        )
      )
    }

    if (rawVariants.isEmpty()) {
      val twimgPhotoRegex = Regex("""https://pbs\.twimg\.com/media/[^"'\s\\]+""")
      twimgPhotoRegex.findAll(html).take(3).forEachIndexed { idx, match ->
        val url = HtmlMetadataParser.unescapeJsonUrl(match.value)
        rawVariants.add(
          MediaVariant(
            id = "x_img_$idx",
            label = "Image X",
            quality = "Originale",
            mimeType = "image/jpeg",
            extension = UrlClassifier.guessExtensionFromUrlOrMime(url, "image/jpeg"),
            url = url,
            sourceMethod = "Métadonnées publiques X",
          )
        )
      }
    }

    val rankedVariants = MediaCandidateScorer.filterAndRankVariants(rawVariants)
    if (rankedVariants.isNotEmpty()) {
      return ExtractionResult.Success(
        ExtractedMedia(
          originalUrl = originalUrl,
          canonicalUrl = meta.canonicalUrl ?: effectiveUrl,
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

    if (effectiveUrl.contains("/i/flow/login", ignoreCase = true) ||
      fetch.statusCode == 401 ||
      fetch.statusCode == 403
    ) {
      return ExtractionResult.RequiresAuthorization(
        originalUrl = originalUrl,
        canonicalUrl = effectiveUrl,
        platform = platform,
        title = title,
        thumbnailUrl = thumb,
        detail =
          "X demande une session connectée pour ce contenu. Ouvrez le lien dans le navigateur intégré puis réessayez.",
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
      canonicalUrl = effectiveUrl,
      platform = platform,
      title = title,
      thumbnailUrl = thumb,
      detail =
        "X charge ses flux multimédias dynamiquement via JavaScript. Ouvrez ce lien dans le navigateur intégré et utilisez « Détecter médias ».",
      description = description,
      author = author,
      publishedAt = publishedAt,
    )
  }

  private fun extractResolutionQuality(url: String, fallback: String): String {
    val dimMatch = Regex("""/(\d{3,4})x(\d{3,4})/""").find(url) ?: return fallback
    val width = dimMatch.groupValues[1].toIntOrNull() ?: return fallback
    val height = dimMatch.groupValues[2].toIntOrNull() ?: return fallback
    val p = minOf(width, height)
    return "${p}p"
  }
}
