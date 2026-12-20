package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.browser.AchouriusObservableWebView
import com.example.browser.BrowserDetectedStream
import com.example.browser.BrowserNavigationPolicy
import com.example.browser.BrowserQuickScrollControls
import com.example.browser.BrowserScrollMetrics
import com.example.browser.BrowserStreamDetectionReport
import com.example.browser.BrowserStreamDetector
import com.example.browser.BrowserViewportMath
import com.example.browser.DetectedStreamsBottomSheet
import com.example.browser.HorizontalScrollIndicatorBar
import com.example.browser.InteractiveVerticalScrollbar
import com.example.browser.NavigationDecision
import com.example.browser.WebViewBridgeCallbacks
import com.example.browser.configureModernWebView
import com.example.model.UserAgentMode
import com.example.ui.screens.BrowserScreen
import com.example.ui.theme.AchouriusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntegratedBrowserTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `scroll math handles long pages interactive scrollbar seeking horizontal overflow and pinch zoom`() {
    // 1. Short page -> no overflow, fraction 0
    assertEquals(0f, BrowserViewportMath.computeVerticalScrollFraction(0, 600, 800), 0.001f)
    assertFalse(BrowserViewportMath.computeHorizontalOverflow(360, 360))

    // 2. Long page (content 4000px, viewport 800px -> maxScroll 3200px)
    val midMetrics =
      BrowserScrollMetrics(
        scrollY = 1600,
        contentHeightPx = 4000,
        viewportHeightPx = 800,
        scrollX = 200,
        contentWidthPx = 1160,
        viewportWidthPx = 360,
        scale = 1.45f,
      )
    assertEquals(0.5f, midMetrics.verticalProgress, 0.01f)
    assertTrue(midMetrics.hasVerticalOverflow)
    assertTrue(midMetrics.canScrollUp)
    assertTrue(midMetrics.canScrollDown)
    assertTrue(midMetrics.hasHorizontalOverflow)
    assertEquals(0.25f, midMetrics.horizontalProgress, 0.01f)
    assertEquals(145, midMetrics.zoomPercent)

    // 3. Interactive scrollbar seek maps fraction cleanly to [0..maxScroll]
    assertEquals(0, BrowserViewportMath.computeTargetScrollYForFraction(-0.2f, 4000, 800))
    assertEquals(2400, BrowserViewportMath.computeTargetScrollYForFraction(0.75f, 4000, 800))
    assertEquals(3200, BrowserViewportMath.computeTargetScrollYForFraction(1.4f, 4000, 800))

    // 4. Up/Down stepping clamps accurately
    assertEquals(1024, BrowserViewportMath.clampScrollStep(1600, -576, 3200))
    assertEquals(0, BrowserViewportMath.clampScrollStep(200, -576, 3200))
    assertEquals(3200, BrowserViewportMath.clampScrollStep(2900, 576, 3200))
  }

  @Test
  fun `navigation policy handles modern redirects intent fallbacks and blocks unsafe schemes`() {
    assertEquals(
      NavigationDecision.AllowInWebView,
      BrowserNavigationPolicy.evaluateUrlNavigation("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
    )

    val fbLinkshim =
      BrowserNavigationPolicy.evaluateUrlNavigation(
        "https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.org%2Fvideo.mp4&h=abc"
      )
    assertTrue(fbLinkshim is NavigationDecision.RedirectInWebView)
    assertEquals(
      "https://example.org/video.mp4",
      (fbLinkshim as NavigationDecision.RedirectInWebView).safeHttpUrl,
    )

    val intentWithFallback =
      BrowserNavigationPolicy.evaluateUrlNavigation(
        "intent://watch?v=123#Intent;scheme=vnd.youtube;S.browser_fallback_url=https%3A%2F%2Fm.youtube.com%2Fwatch%3Fv%3D123;end"
      )
    assertTrue(intentWithFallback is NavigationDecision.RedirectInWebView)
    assertEquals(
      "https://m.youtube.com/watch?v=123",
      (intentWithFallback as NavigationDecision.RedirectInWebView).safeHttpUrl,
    )

    assertTrue(
      BrowserNavigationPolicy.evaluateUrlNavigation("javascript:alert(1)") is
        NavigationDecision.BlockUnsafeScheme
    )
    assertTrue(
      BrowserNavigationPolicy.evaluateUrlNavigation("intent://custom/action#Intent;end") is
        NavigationDecision.BlockUnsafeScheme
    )

    assertTrue(
      BrowserNavigationPolicy.isSameDocumentHashChange(
        "https://example.com/article#intro",
        "https://example.com/article#comments",
      )
    )
  }

  @Test
  fun `stream detector finds accessible media streams filters ads and respects DRM boundaries`() {
    // 1. Accessible MP4, M4A, HLS streams are detected
    val mp4Stream =
      BrowserStreamDetector.inspectNetworkRequestUrl("https://cdn.example.com/media/clip_1080p.mp4")
    assertNotNull(mp4Stream)
    assertEquals("mp4", mp4Stream!!.extension)
    assertEquals("1080p", mp4Stream.quality)

    val hlsStream =
      BrowserStreamDetector.inspectNetworkRequestUrl("https://cdn.example.com/live/master.m3u8")
    assertNotNull(hlsStream)
    assertTrue(hlsStream!!.isAdaptiveManifest)

    val audioStream =
      BrowserStreamDetector.inspectNetworkRequestUrl("https://cdn.example.com/audio/podcast.m4a")
    assertNotNull(audioStream)
    assertTrue(audioStream!!.isAudioOnly)

    // 2. Ads, segments, and DRM URLs are rejected cleanly
    assertNull(
      BrowserStreamDetector.inspectNetworkRequestUrl("https://googleads.g.doubleclick.net/ad.mp4")
    )
    assertNull(
      BrowserStreamDetector.inspectNetworkRequestUrl("https://cdn.example.com/live/seg-12.ts")
    )
    assertNull(
      BrowserStreamDetector.inspectNetworkRequestUrl("https://cdn.example.com/drm/widevine/video.mp4")
    )

    // 3. DOM capture merges & deduplicates without bypassing DRM
    val domJson =
      """
      {
        "urls": ["https://cdn.example.com/media/clip_720p.mp4", "https://cdn.example.com/drm/playready/stream.mp4"],
        "audioUrls": ["https://cdn.example.com/audio/track.mp3"],
        "sawBlob": false,
        "hasDrm": true
      }
      """.trimIndent()
    val report =
      BrowserStreamDetector.parseDomCaptureJson(
        rawJsResult = domJson,
        pageUrl = "https://example.com/watch",
        pageTitle = "Exemple Vidéo",
        observedNetworkStreams = listOf(mp4Stream),
      )
    assertTrue(report.drmProtectedDetected)
    assertEquals(3, report.streams.size)
    assertFalse(report.streams.any { it.url.contains("playready") })
  }

  @Test
  fun `webview configures pinch zoom horizontal scroll modern web features and user agent modes`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val webView = AchouriusObservableWebView(context)
    var latestMetrics = BrowserScrollMetrics()

    configureModernWebView(
      webView = webView,
      userAgentMode = UserAgentMode.DESKTOP,
      useSoftwareLayerFallback = false,
      callbacks =
        WebViewBridgeCallbacks(
          onProgress = {},
          onTitle = {},
          onUrlUpdated = { _, _ -> },
          onHistoryChanged = { _, _ -> },
          onMainFrameError = {},
          onStreamObserved = {},
          onMetricsChanged = { latestMetrics = it },
          onRenderProcessCrashed = {},
          onMessage = {},
        ),
    )

    assertTrue(webView.settings.javaScriptEnabled)
    assertTrue(webView.settings.domStorageEnabled)
    assertTrue(webView.settings.useWideViewPort)
    assertTrue(webView.settings.loadWithOverviewMode)
    assertTrue(webView.settings.builtInZoomControls)
    assertFalse(webView.settings.displayZoomControls)
    assertTrue(webView.settings.supportZoom())
    assertTrue(webView.settings.supportMultipleWindows())
    assertFalse(webView.settings.allowFileAccess)
    assertTrue(webView.isHorizontalScrollBarEnabled)
    assertFalse(webView.isVerticalScrollBarEnabled)
    assertTrue(webView.settings.userAgentString.contains("Windows NT"))

    webView.updateScaleFactor(1.6f)
    assertEquals(160, latestMetrics.zoomPercent)
  }

  @Test
  fun `browser screen compact layout displays navigation and capture controls cleanly on small screen`() {
    composeRule.setContent {
      AchouriusTheme(darkTheme = true) {
        Box(modifier = Modifier.size(width = 320.dp, height = 540.dp)) {
          BrowserScreen(
            targetUrl = "https://example.org",
            onUrlChanged = {},
            onCaptureLinkWithSession = {},
            onCapturedDomMedia = { _, _, _ -> },
            onShowMessage = {},
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("browser_back_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_forward_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_address_input").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_reload_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_menu_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_scroll_up_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_scroll_down_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_sniff_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_capture_button").assertIsDisplayed()
  }

  @Test
  fun `browser overlay controls scrollbar horizontal overflow and detected streams sheet work seamlessly`() {
    var upClicks = 0
    var downClicks = 0
    var resetZoomClicks = 0
    var selectedStream: BrowserDetectedStream? = null
    var showSheet = true

    val sampleMetrics =
      BrowserScrollMetrics(
        scrollY = 900,
        contentHeightPx = 3600,
        viewportHeightPx = 600,
        scrollX = 120,
        contentWidthPx = 900,
        viewportWidthPx = 320,
        scale = 1.35f,
      )
    val sampleReport =
      BrowserStreamDetectionReport(
        pageUrl = "https://example.org/watch/1",
        pageTitle = "Documentaire Public",
        streams =
          listOf(
            BrowserDetectedStream(
              id = "s1",
              url = "https://cdn.example.org/doc_720p.mp4",
              label = "Vidéo HTML5 #1 (mp4)",
              mimeType = "video/mp4",
              extension = "mp4",
              quality = "720p",
            )
          ),
        drmProtectedDetected = true,
      )

    composeRule.setContent {
      AchouriusTheme(darkTheme = true) {
        Box(modifier = Modifier.size(width = 320.dp, height = 540.dp)) {
          InteractiveVerticalScrollbar(
            metrics = sampleMetrics,
            onSeekFraction = {},
          )
          HorizontalScrollIndicatorBar(metrics = sampleMetrics)
          BrowserQuickScrollControls(
            metrics = sampleMetrics,
            onScrollUp = { upClicks++ },
            onScrollDown = { downClicks++ },
            onJumpTop = {},
            onJumpBottom = {},
            onResetZoom = { resetZoomClicks++ },
          )
          if (showSheet) {
            DetectedStreamsBottomSheet(
              report = sampleReport,
              onSelectStream = {
                selectedStream = it
                showSheet = false
              },
              onCaptureFullPage = {},
              onRescanDom = {},
              onDismiss = { showSheet = false },
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("browser_vertical_scrollbar").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_horizontal_scroll_indicator").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_scroll_up_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("browser_scroll_down_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("browser_zoom_reset_button").assertIsDisplayed().performClick()

    composeRule.onNodeWithTag("browser_streams_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_drm_notice").assertIsDisplayed()
    composeRule.onNodeWithText("Choisir").performClick()

    composeRule.waitForIdle()
    assertEquals(1, upClicks)
    assertEquals(1, downClicks)
    assertEquals(1, resetZoomClicks)
    assertEquals("s1", selectedStream?.id)
  }

  @Test
  fun `webview onRenderProcessGone detaches safely avoids double destroy and returns true`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val container = android.widget.FrameLayout(context)
    val webView = AchouriusObservableWebView(context)
    container.addView(webView)
    var crashCallbacks = 0

    configureModernWebView(
      webView = webView,
      userAgentMode = UserAgentMode.MOBILE,
      useSoftwareLayerFallback = true,
      callbacks =
        WebViewBridgeCallbacks(
          onProgress = {},
          onTitle = {},
          onUrlUpdated = { _, _ -> },
          onHistoryChanged = { _, _ -> },
          onMainFrameError = {},
          onStreamObserved = {},
          onMetricsChanged = {},
          onRenderProcessCrashed = { crashCallbacks++ },
          onMessage = {},
        ),
    )

    assertFalse(webView.isDestroyedSafely)
    val handled = webView.webViewClient.onRenderProcessGone(webView, null)

    assertTrue(handled)
    assertTrue(webView.isDestroyedSafely)
    assertEquals(0, container.childCount)
    assertEquals(1, crashCallbacks)

    // Subsequent destroySafely call must be an idempotent no-op
    webView.destroySafely()
    assertTrue(webView.isDestroyedSafely)
  }
}
