package com.example.data.extractor

import com.example.model.UserAgentMode

data class RedirectResolutionResult(
  val originalUrl: String,
  val resolvedUrl: String,
  val wasRedirected: Boolean,
  val isNetworkError: Boolean = false,
  val errorMessage: String? = null,
)

class RedirectAndShortLinkResolver(
  private val httpProvider: HttpClientProvider,
) {
  private val metaRefreshRegex =
    Regex(
      """<meta[^>]+http-equiv\s*=\s*["']?refresh["']?[^>]+content\s*=\s*["'][^"']*url=([^"'>\s]+)["']""",
      RegexOption.IGNORE_CASE,
    )
  private val jsRedirectRegex =
    Regex(
      """window\.location(?:\.replace|\.href)?\s*(?:=|\()\s*["'](https?://[^"']+)["']""",
      RegexOption.IGNORE_CASE,
    )

  /**
   * Unwraps linkshim parameters and follows HTTP + HTML meta/JS redirects for short links
   * (t.co, pin.it, fb.watch, bit.ly, instagr.am, share links, etc.) before platform routing.
   */
  fun resolve(
    normalizedUrl: String,
    request: ExtractionRequest,
  ): RedirectResolutionResult {
    // 1. If not a short link and already recognized as a direct file or canonical social URL, skip extra hop
    if (!UrlClassifier.isLikelyShortLink(normalizedUrl)) {
      return RedirectResolutionResult(
        originalUrl = normalizedUrl,
        resolvedUrl = normalizedUrl,
        wasRedirected = false,
      )
    }

    val cookieHeader = ExtractorSupport.resolveCookieHeader(httpProvider, normalizedUrl, request)
    val head = httpProvider.probeMediaHeaders(normalizedUrl, UserAgentMode.DESKTOP, cookieHeader)
    if (!head.isNetworkError && head.finalUrl.startsWith("http") && head.finalUrl != normalizedUrl) {
      val cleanFinal = UrlClassifier.normalizeUrl(head.finalUrl)
      return RedirectResolutionResult(
        originalUrl = normalizedUrl,
        resolvedUrl = cleanFinal,
        wasRedirected = cleanFinal != normalizedUrl,
      )
    }

    // 2. Some shorteners (like t.co / bit.ly) block HEAD or return an HTML meta/JS refresh page on GET
    val fetch = httpProvider.fetchText(normalizedUrl, UserAgentMode.DESKTOP, cookieHeader)
    if (fetch.isNetworkError) {
      return RedirectResolutionResult(
        originalUrl = normalizedUrl,
        resolvedUrl = normalizedUrl,
        wasRedirected = false,
        isNetworkError = true,
        errorMessage = fetch.errorMessage,
      )
    }

    var resolved = UrlClassifier.normalizeUrl(fetch.finalUrl)
    if (resolved == normalizedUrl && !fetch.bodyText.isNullOrBlank()) {
      val metaTarget = metaRefreshRegex.find(fetch.bodyText)?.groupValues?.getOrNull(1)
      val jsTarget = jsRedirectRegex.find(fetch.bodyText)?.groupValues?.getOrNull(1)
      val candidate = (metaTarget ?: jsTarget)?.let { HtmlMetadataParser.decodeHtmlEntities(it) }
      if (!candidate.isNullOrBlank() && candidate.startsWith("http")) {
        resolved = UrlClassifier.normalizeUrl(candidate)
      }
    }

    return RedirectResolutionResult(
      originalUrl = normalizedUrl,
      resolvedUrl = resolved,
      wasRedirected = resolved != normalizedUrl,
    )
  }
}
