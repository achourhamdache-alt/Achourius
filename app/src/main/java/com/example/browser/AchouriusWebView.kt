package com.example.browser

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.extractor.HttpClientProvider
import com.example.model.UserAgentMode
import kotlin.math.roundToInt

/**
 * WebView subclass optimized for smooth long-page scrolling, pinch-to-zoom, horizontal overflow,
 * and instant scroll/viewport telemetry without main-thread polling.
 */
@SuppressLint("ViewConstructor")
class AchouriusObservableWebView(
  context: Context,
) : WebView(context) {

  var currentScaleFactor: Float = 1.0f
    private set

  var isDestroyedSafely: Boolean = false
    private set

  var onMetricsChanged: ((BrowserScrollMetrics) -> Unit)? = null
  private var activeScrollAnimator: ObjectAnimator? = null

  override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
    super.onScrollChanged(l, t, oldl, oldt)
    dispatchMetrics()
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    dispatchMetrics()
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    // Prevent parent Compose containers from intercepting pinch-to-zoom or horizontal panning
    val hasHorizontalScroll = computeHorizontalScrollRange() > computeHorizontalScrollExtent() + 8
    if (event.pointerCount >= 2 || hasHorizontalScroll) {
      parent?.requestDisallowInterceptTouchEvent(true)
    }
    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
      activeScrollAnimator?.cancel()
    }
    return super.onTouchEvent(event)
  }

  fun updateScaleFactor(newScale: Float) {
    if (newScale.isFinite() && newScale > 0f) {
      currentScaleFactor = newScale
      dispatchMetrics()
    }
  }

  fun currentMetrics(): BrowserScrollMetrics {
    val contentH = computeVerticalScrollRange().coerceAtLeast(height)
    val viewportH = computeVerticalScrollExtent().takeIf { it > 0 } ?: height
    val contentW = computeHorizontalScrollRange().coerceAtLeast(width)
    val viewportW = computeHorizontalScrollExtent().takeIf { it > 0 } ?: width
    return BrowserScrollMetrics(
      scrollY = scrollY.coerceAtLeast(0),
      contentHeightPx = contentH,
      viewportHeightPx = viewportH,
      scrollX = scrollX.coerceAtLeast(0),
      contentWidthPx = contentW,
      viewportWidthPx = viewportW,
      scale = currentScaleFactor,
    )
  }

  fun dispatchMetrics() {
    if (isDestroyedSafely) return
    onMetricsChanged?.invoke(currentMetrics())
  }

  fun seekVerticalFraction(fraction: Float) {
    if (isDestroyedSafely) return
    activeScrollAnimator?.cancel()
    val metrics = currentMetrics()
    val targetY =
      BrowserViewportMath.computeTargetScrollYForFraction(
        fraction = fraction,
        contentHeightPx = metrics.contentHeightPx,
        viewportHeightPx = metrics.viewportHeightPx,
      )
    scrollTo(scrollX, targetY)
    dispatchMetrics()
  }

  fun smoothScrollStep(directionDown: Boolean) {
    if (isDestroyedSafely) return
    val metrics = currentMetrics()
    val step = ((metrics.viewportHeightPx.takeIf { it > 0 } ?: 640) * 0.72f).roundToInt()
    val delta = if (directionDown) step else -step
    val targetY =
      BrowserViewportMath.clampScrollStep(
        current = scrollY,
        delta = delta,
        maxScroll = metrics.maxScrollY,
      )
    animateScrollToY(targetY)
  }

  fun smoothScrollToTop() {
    if (isDestroyedSafely) return
    animateScrollToY(0)
  }

  fun smoothScrollToBottom() {
    if (isDestroyedSafely) return
    val metrics = currentMetrics()
    animateScrollToY(metrics.maxScrollY)
  }

  fun resetPinchZoom() {
    if (isDestroyedSafely) return
    while (zoomOut()) {
      // Step out cleanly back to initial viewport scale
    }
    currentScaleFactor = 1.0f
    dispatchMetrics()
  }

  fun destroySafely() {
    if (isDestroyedSafely) return
    isDestroyedSafely = true
    onMetricsChanged = null
    activeScrollAnimator?.cancel()
    activeScrollAnimator = null
    runCatching { stopLoading() }
    runCatching { onPause() }
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    runCatching { removeAllViews() }
    runCatching { destroy() }
  }

  private fun animateScrollToY(targetY: Int) {
    activeScrollAnimator?.cancel()
    if (targetY == scrollY) {
      dispatchMetrics()
      return
    }
    activeScrollAnimator =
      ObjectAnimator.ofInt(this, "scrollY", scrollY, targetY).apply {
        duration = 240L
        interpolator = DecelerateInterpolator()
        start()
      }
  }
}

private fun destroyWebViewSafely(view: WebView?) {
  if (view == null) return
  if (view is AchouriusObservableWebView) {
    view.destroySafely()
  } else {
    runCatching { view.stopLoading() }
    runCatching { view.onPause() }
    runCatching { (view.parent as? ViewGroup)?.removeView(view) }
    runCatching { view.removeAllViews() }
    runCatching { view.destroy() }
  }
}

data class WebViewBridgeCallbacks(
  val onProgress: (Int) -> Unit,
  val onTitle: (String?) -> Unit,
  val onUrlUpdated: (String, isNewNavigation: Boolean) -> Unit,
  val onHistoryChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
  val onMainFrameError: (String?) -> Unit,
  val onStreamObserved: (BrowserDetectedStream) -> Unit,
  val onMetricsChanged: (BrowserScrollMetrics) -> Unit,
  val onRenderProcessCrashed: () -> Unit,
  val onMessage: (String) -> Unit,
)

@SuppressLint("SetJavaScriptEnabled")
fun configureModernWebView(
  webView: AchouriusObservableWebView,
  userAgentMode: UserAgentMode,
  useSoftwareLayerFallback: Boolean,
  callbacks: WebViewBridgeCallbacks,
) {
  val httpProvider = HttpClientProvider()

  if (useSoftwareLayerFallback) {
    webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
  }
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    runCatching {
      webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
    }
  }

  webView.isHorizontalScrollBarEnabled = true
  webView.isVerticalScrollBarEnabled = false
  webView.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
  webView.isNestedScrollingEnabled = true
  webView.onMetricsChanged = callbacks.onMetricsChanged

  runCatching {
    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)
    cookieManager.setAcceptThirdPartyCookies(webView, true)
  }

  webView.settings.apply {
    javaScriptEnabled = true
    domStorageEnabled = true
    mediaPlaybackRequiresUserGesture = true
    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    useWideViewPort = true
    loadWithOverviewMode = true
    setSupportZoom(true)
    builtInZoomControls = true
    displayZoomControls = false
    setSupportMultipleWindows(true)
    javaScriptCanOpenWindowsAutomatically = false
    allowFileAccess = false
    allowContentAccess = true
    loadsImagesAutomatically = true
    userAgentString = httpProvider.userAgentFor(userAgentMode)
    layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
  }

  webView.webChromeClient =
    object : WebChromeClient() {
      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        if (webView.isDestroyedSafely) return
        callbacks.onProgress(newProgress)
        if (newProgress >= 100) {
          webView.post { webView.dispatchMetrics() }
        }
      }

      override fun onReceivedTitle(view: WebView?, title: String?) {
        if (webView.isDestroyedSafely) return
        callbacks.onTitle(title)
      }

      override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
      ): Boolean {
        if (webView.isDestroyedSafely) return false
        val hitUrl = view?.hitTestResult?.extra
        if (!hitUrl.isNullOrBlank() && (hitUrl.startsWith("http://") || hitUrl.startsWith("https://"))) {
          view.loadUrl(hitUrl)
          return true
        }
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val tempWebView =
          runCatching { WebView(webView.context) }.getOrNull() ?: return false
        var tempCleanedUp = false
        val cleanupTemp: () -> Unit = {
          if (!tempCleanedUp) {
            tempCleanedUp = true
            destroyWebViewSafely(tempWebView)
          }
        }
        if (useSoftwareLayerFallback) {
          tempWebView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
        tempWebView.webViewClient =
          object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
              tempView: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val popupUrl = request?.url?.toString()
              if (!popupUrl.isNullOrBlank() && !webView.isDestroyedSafely) {
                when (val decision = BrowserNavigationPolicy.evaluateUrlNavigation(popupUrl)) {
                  NavigationDecision.AllowInWebView -> webView.loadUrl(popupUrl)
                  is NavigationDecision.RedirectInWebView -> webView.loadUrl(decision.safeHttpUrl)
                  is NavigationDecision.BlockUnsafeScheme -> callbacks.onMessage(decision.reason)
                }
              }
              cleanupTemp()
              return true
            }

            override fun onRenderProcessGone(
              tempView: WebView?,
              detail: RenderProcessGoneDetail?,
            ): Boolean {
              cleanupTemp()
              return true
            }
          }
        webView.postDelayed(cleanupTemp, 5_000L)
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
      }
    }

  webView.webViewClient =
    object : WebViewClient() {
      override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
      ): Boolean {
        val url = request?.url?.toString()
        return when (val decision = BrowserNavigationPolicy.evaluateUrlNavigation(url)) {
          NavigationDecision.AllowInWebView -> false
          is NavigationDecision.RedirectInWebView -> {
            view?.loadUrl(decision.safeHttpUrl)
            true
          }
          is NavigationDecision.BlockUnsafeScheme -> {
            if (request?.isForMainFrame == true) {
              callbacks.onMessage(decision.reason)
            }
            true
          }
        }
      }

      override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
      ): WebResourceResponse? {
        if (webView.isDestroyedSafely) return null
        // Strictly passive inspection for accessible media streams; never tampers with requests or DRM
        val url = request?.url?.toString()
        val acceptHint = request?.requestHeaders?.get("Accept")
        val detected = BrowserStreamDetector.inspectNetworkRequestUrl(url, acceptHint)
        if (detected != null) {
          webView.post {
            if (!webView.isDestroyedSafely) {
              callbacks.onStreamObserved(detected)
            }
          }
        }
        return null
      }

      override fun onScaleChanged(view: WebView?, oldScale: Float, newScale: Float) {
        super.onScaleChanged(view, oldScale, newScale)
        webView.updateScaleFactor(newScale)
      }

      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        if (webView.isDestroyedSafely) return
        callbacks.onMainFrameError(null)
        if (!url.isNullOrBlank()) {
          callbacks.onUrlUpdated(url, true)
        }
        callbacks.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
        webView.dispatchMetrics()
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        if (webView.isDestroyedSafely) return
        runCatching { CookieManager.getInstance().flush() }
        if (!url.isNullOrBlank()) {
          callbacks.onUrlUpdated(url, false)
        }
        callbacks.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
        webView.post { webView.dispatchMetrics() }
      }

      override fun doUpdateVisitedHistory(
        view: WebView?,
        url: String?,
        isReload: Boolean,
      ) {
        if (webView.isDestroyedSafely) return
        if (!url.isNullOrBlank()) {
          callbacks.onUrlUpdated(url, false)
        }
        callbacks.onHistoryChanged(view?.canGoBack() == true, view?.canGoForward() == true)
      }

      override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
      ) {
        if (webView.isDestroyedSafely) return
        if (request?.isForMainFrame == true) {
          val code = error?.errorCode ?: 0
          if (code != ERROR_UNSUPPORTED_SCHEME && code != -3) {
            callbacks.onMainFrameError(
              "Impossible de charger la page (${error?.description ?: "erreur réseau"})."
            )
          }
        }
      }

      override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
      ): Boolean {
        destroyWebViewSafely(view)
        callbacks.onRenderProcessCrashed()
        return true
      }
    }
}
