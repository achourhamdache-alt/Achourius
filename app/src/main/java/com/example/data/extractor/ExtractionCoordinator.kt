package com.example.data.extractor

import com.example.data.extractor.impl.DirectAndWebExtractor
import com.example.data.extractor.impl.FacebookExtractor
import com.example.data.extractor.impl.InstagramExtractor
import com.example.data.extractor.impl.PinterestExtractor
import com.example.data.extractor.impl.ThreadsExtractor
import com.example.data.extractor.impl.XTwitterExtractor
import com.example.data.extractor.impl.YouTubeExtractor
import com.example.model.ExtractionResult
import com.example.model.PlatformType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExtractionCoordinator(
  private val httpProvider: HttpClientProvider = HttpClientProvider(),
) {
  private val redirectResolver = RedirectAndShortLinkResolver(httpProvider)

  private val extractors: List<PlatformExtractor> =
    listOf(
      YouTubeExtractor(httpProvider),
      FacebookExtractor(httpProvider),
      InstagramExtractor(httpProvider),
      ThreadsExtractor(httpProvider),
      XTwitterExtractor(httpProvider),
      PinterestExtractor(httpProvider),
      DirectAndWebExtractor(httpProvider),
    )

  suspend fun extract(request: ExtractionRequest): ExtractionResult =
    withContext(Dispatchers.IO) {
      val extractedUrl = UrlClassifier.extractFirstUrl(request.rawUrl)
      if (extractedUrl == null) {
        return@withContext ExtractionResult.TechnicalError(
          originalUrl = request.rawUrl,
          canonicalUrl = request.rawUrl,
          platform = PlatformType.GENERIC_WEB,
          title = null,
          thumbnailUrl = null,
          detail =
            "Aucun lien HTTP/HTTPS valide détecté. Le texte original est conservé si vous souhaitez le corriger ou l'ouvrir.",
        )
      }

      val originalUrl = UrlClassifier.normalizeUrl(extractedUrl)
      val initialPlatform = UrlClassifier.detectPlatform(originalUrl)

      // 1. Resolve short links, linkshims, and HTTP/meta/JS redirects before platform routing
      val redirectResult = redirectResolver.resolve(originalUrl, request)
      if (redirectResult.isNetworkError) {
        return@withContext ExtractionResult.NetworkError(
          originalUrl = originalUrl,
          platform = initialPlatform,
          detail = redirectResult.errorMessage ?: "Impossible de résoudre le lien raccourci.",
        )
      }

      val resolvedUrl = redirectResult.resolvedUrl
      val detectedPlatform = UrlClassifier.detectPlatform(resolvedUrl)

      val extractor =
        extractors.firstOrNull { it.supports(detectedPlatform) }
          ?: extractors.last()

      extractor.extract(
        originalUrl = originalUrl,
        resolvedUrl = resolvedUrl,
        detectedPlatform = detectedPlatform,
        request = request,
      )
    }
}
