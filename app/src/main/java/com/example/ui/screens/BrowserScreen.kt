package com.example.ui.screens

import android.os.Build
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.browser.AchouriusObservableWebView
import com.example.browser.BrowserDetectedStream
import com.example.browser.BrowserNavigationPolicy
import com.example.browser.BrowserQuickScrollControls
import com.example.browser.BrowserScrollMetrics
import com.example.browser.BrowserStreamDetectionReport
import com.example.browser.BrowserStreamDetector
import com.example.browser.DetectedStreamsBottomSheet
import com.example.browser.HorizontalScrollIndicatorBar
import com.example.browser.InteractiveVerticalScrollbar
import com.example.browser.WebViewBridgeCallbacks
import com.example.browser.configureModernWebView
import com.example.data.extractor.HttpClientProvider
import com.example.data.extractor.UrlClassifier
import com.example.model.MediaVariant
import com.example.model.UserAgentMode

@Composable
fun BrowserScreen(
  targetUrl: String,
  onUrlChanged: (String) -> Unit,
  onCaptureLinkWithSession: (String) -> Unit,
  onCapturedDomMedia: (String, String?, List<MediaVariant>) -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
  userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
  onUserAgentModeChange: ((UserAgentMode) -> Unit)? = null,
) {
  val keyboardController = LocalSoftwareKeyboardController.current
  val lifecycleOwner = LocalLifecycleOwner.current

  var addressInput by remember(targetUrl) { mutableStateOf(targetUrl) }
  var activePageUrl by remember(targetUrl) { mutableStateOf(targetUrl) }
  var pageTitle by remember { mutableStateOf<String?>(null) }
  var progress by remember { mutableIntStateOf(100) }
  var webViewRef by remember { mutableStateOf<AchouriusObservableWebView?>(null) }
  var canGoBack by remember { mutableStateOf(false) }
  var canGoForward by remember { mutableStateOf(false) }
  var pageErrorMessage by remember { mutableStateOf<String?>(null) }
  var webViewInitError by remember { mutableStateOf<String?>(null) }
  var webViewGeneration by remember { mutableIntStateOf(0) }
  var renderCrashCount by remember { mutableIntStateOf(0) }
  var lastLoadedTargetUrl by remember { mutableStateOf<String?>(null) }
  var useSoftwareLayerFallback by remember { mutableStateOf(isVirtualEmulatorEnvironment()) }

  var scrollMetrics by remember { mutableStateOf(BrowserScrollMetrics()) }
  var activeUserAgentMode by remember(userAgentMode) { mutableStateOf(userAgentMode) }
  var showBookmarksBar by remember { mutableStateOf(true) }
  var showOverflowMenu by remember { mutableStateOf(false) }

  val observedNetworkStreams = remember { mutableStateListOf<BrowserDetectedStream>() }
  var latestStreamReport by remember { mutableStateOf<BrowserStreamDetectionReport?>(null) }
  var showStreamsSheet by remember { mutableStateOf(false) }

  val animatedProgress by
    animateFloatAsState(
      targetValue = (progress.coerceIn(0, 100) / 100f),
      label = "browser_load_progress",
    )
  val isLoading = progress in 1..99

  BackHandler(enabled = canGoBack && webViewRef != null) {
    webViewRef?.takeUnless { it.isDestroyedSafely }?.goBack()
  }

  DisposableEffect(lifecycleOwner, webViewRef) {
    val observer = LifecycleEventObserver { _, event ->
      val current = webViewRef?.takeUnless { it.isDestroyedSafely } ?: return@LifecycleEventObserver
      when (event) {
        Lifecycle.Event.ON_RESUME -> runCatching { current.onResume() }
        Lifecycle.Event.ON_PAUSE -> {
          runCatching { CookieManager.getInstance().flush() }
          runCatching { current.onPause() }
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(targetUrl) {
    val webView = webViewRef?.takeUnless { it.isDestroyedSafely } ?: return@LaunchedEffect
    if (
      targetUrl.startsWith("http") &&
        targetUrl != lastLoadedTargetUrl &&
        webView.url != targetUrl
    ) {
      pageErrorMessage = null
      renderCrashCount = 0
      observedNetworkStreams.clear()
      lastLoadedTargetUrl = targetUrl
      webView.loadUrl(targetUrl)
    }
  }

  LaunchedEffect(activeUserAgentMode) {
    val webView = webViewRef?.takeUnless { it.isDestroyedSafely } ?: return@LaunchedEffect
    val expectedUa = HttpClientProvider().userAgentFor(activeUserAgentMode)
    if (webView.settings.userAgentString != expectedUa) {
      webView.settings.userAgentString = expectedUa
      webView.reload()
    }
  }

  val bookmarks =
    remember {
      listOf(
        "YouTube" to "https://www.youtube.com",
        "Facebook" to "https://www.facebook.com",
        "Instagram" to "https://www.instagram.com",
        "Threads" to "https://www.threads.net",
        "X" to "https://x.com",
        "Pinterest" to "https://www.pinterest.com",
      )
    }

  fun launchAddressNavigation(rawInput: String) {
    keyboardController?.hide()
    val normalized = UrlClassifier.normalizeUrl(rawInput)
    addressInput = normalized
    activePageUrl = normalized
    pageErrorMessage = null
    observedNetworkStreams.clear()
    lastLoadedTargetUrl = normalized
    onUrlChanged(normalized)
    if (webViewInitError != null) {
      webViewInitError = null
      renderCrashCount = 0
      useSoftwareLayerFallback = true
      webViewGeneration++
    } else {
      webViewRef?.takeUnless { it.isDestroyedSafely }?.loadUrl(normalized)
    }
  }

  fun runDomAndStreamScan() {
    val webView = webViewRef?.takeUnless { it.isDestroyedSafely }
    val currentUrl = runCatching { webView?.url }.getOrNull() ?: addressInput
    if (webView == null) {
      val fallbackReport =
        BrowserStreamDetector.parseDomCaptureJson(
          rawJsResult = null,
          pageUrl = currentUrl,
          pageTitle = pageTitle,
          observedNetworkStreams = observedNetworkStreams.toList(),
        )
      latestStreamReport = fallbackReport
      showStreamsSheet = true
      return
    }
    runCatching {
      webView.evaluateJavascript(BrowserStreamDetector.domScanJavascript) { rawResult ->
        val report =
          BrowserStreamDetector.parseDomCaptureJson(
            rawJsResult = rawResult,
            pageUrl = currentUrl,
            pageTitle = pageTitle,
            observedNetworkStreams = observedNetworkStreams.toList(),
          )
        latestStreamReport = report
        showStreamsSheet = true
      }
    }.onFailure {
      val fallbackReport =
        BrowserStreamDetector.parseDomCaptureJson(
          rawJsResult = null,
          pageUrl = currentUrl,
          pageTitle = pageTitle,
          observedNetworkStreams = observedNetworkStreams.toList(),
        )
      latestStreamReport = fallbackReport
      showStreamsSheet = true
    }
  }

  Column(modifier = modifier.fillMaxSize()) {
    // Compact responsive address & navigation header
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          IconButton(
            onClick = { webViewRef?.goBack() },
            enabled = canGoBack,
            modifier = Modifier.testTag("browser_back_button"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Page précédente")
          }
          IconButton(
            onClick = { webViewRef?.goForward() },
            enabled = canGoForward,
            modifier = Modifier.testTag("browser_forward_button"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Page suivante")
          }
          OutlinedTextField(
            value = addressInput,
            onValueChange = { addressInput = it },
            modifier = Modifier.weight(1f).testTag("browser_address_input"),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            leadingIcon = {
              Icon(
                imageVector =
                  if (activePageUrl.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Public,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint =
                  if (activePageUrl.startsWith("https://")) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
              )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { launchAddressNavigation(addressInput) }),
          )
          IconButton(
            onClick = {
              pageErrorMessage = null
              when {
                webViewInitError != null -> {
                  webViewInitError = null
                  renderCrashCount = 0
                  useSoftwareLayerFallback = true
                  webViewGeneration++
                }
                isLoading -> {
                  webViewRef?.takeUnless { it.isDestroyedSafely }?.stopLoading()
                  progress = 100
                }
                else -> webViewRef?.takeUnless { it.isDestroyedSafely }?.reload()
              }
            },
            modifier = Modifier.testTag("browser_reload_button"),
          ) {
            Icon(
              imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
              contentDescription = if (isLoading) "Arrêter le chargement" else "Recharger",
            )
          }
          Box {
            IconButton(
              onClick = { showOverflowMenu = true },
              modifier = Modifier.testTag("browser_menu_button"),
            ) {
              Icon(Icons.Rounded.MoreVert, contentDescription = "Options du navigateur")
            }
            DropdownMenu(
              expanded = showOverflowMenu,
              onDismissRequest = { showOverflowMenu = false },
            ) {
              DropdownMenuItem(
                text = {
                  Text(if (showBookmarksBar) "Masquer les favoris" else "Afficher les favoris")
                },
                leadingIcon = { Icon(Icons.Rounded.Bookmarks, contentDescription = null) },
                onClick = {
                  showBookmarksBar = !showBookmarksBar
                  showOverflowMenu = false
                },
              )
              DropdownMenuItem(
                text = {
                  Text(
                    if (activeUserAgentMode == UserAgentMode.DESKTOP) {
                      "Passer en mode Mobile"
                    } else {
                      "Passer en mode Bureau"
                    }
                  )
                },
                leadingIcon = {
                  Icon(
                    imageVector =
                      if (activeUserAgentMode == UserAgentMode.DESKTOP) {
                        Icons.Rounded.PhoneAndroid
                      } else {
                        Icons.Rounded.DesktopWindows
                      },
                    contentDescription = null,
                  )
                },
                onClick = {
                  val nextMode =
                    if (activeUserAgentMode == UserAgentMode.DESKTOP) {
                      UserAgentMode.MOBILE
                    } else {
                      UserAgentMode.DESKTOP
                    }
                  activeUserAgentMode = nextMode
                  onUserAgentModeChange?.invoke(nextMode)
                  showOverflowMenu = false
                },
              )
              HorizontalDivider()
              DropdownMenuItem(
                text = { Text("Zoom +") },
                leadingIcon = { Icon(Icons.Rounded.ZoomIn, contentDescription = null) },
                onClick = {
                  webViewRef?.zoomIn()
                  showOverflowMenu = false
                },
              )
              DropdownMenuItem(
                text = { Text("Zoom -") },
                leadingIcon = { Icon(Icons.Rounded.ZoomOut, contentDescription = null) },
                onClick = {
                  webViewRef?.zoomOut()
                  showOverflowMenu = false
                },
              )
              DropdownMenuItem(
                text = { Text("Haut de page") },
                leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, contentDescription = null) },
                onClick = {
                  webViewRef?.smoothScrollToTop()
                  showOverflowMenu = false
                },
              )
              DropdownMenuItem(
                text = { Text("Bas de page") },
                leadingIcon = {
                  Icon(Icons.Rounded.VerticalAlignBottom, contentDescription = null)
                },
                onClick = {
                  webViewRef?.smoothScrollToBottom()
                  showOverflowMenu = false
                },
              )
            }
          }
        }

        // Bookmarks strip auto-collapses when scrolling long pages so small screens stay roomy
        AnimatedVisibility(visible = showBookmarksBar && scrollMetrics.scrollY < 64) {
          LazyRow(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(bookmarks) { (label, url) ->
              AssistChip(
                onClick = { launchAddressNavigation(url) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
              )
            }
          }
        }

        if (isLoading) {
          LinearProgressIndicator(
            progress = { animatedProgress },
            modifier =
              Modifier.fillMaxWidth()
                .padding(top = 4.dp)
                .height(3.dp)
                .testTag("browser_progress_bar"),
          )
        }
      }
    }

    if (pageErrorMessage != null) {
      Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().testTag("browser_error_banner"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
          )
          Text(
            text = pageErrorMessage.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
          TextButton(
            onClick = {
              pageErrorMessage = null
              webViewRef?.reload()
            }
          ) {
            Text("Réessayer")
          }
        }
      }
    }

    // Embedded WebView with native pinch-zoom, horizontal scroll, interactive scrollbar & up/down controls
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      if (webViewInitError != null) {
        Card(
          modifier = Modifier.align(Alignment.Center).padding(20.dp).fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(
              Icons.Rounded.WarningAmber,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(36.dp),
            )
            Text(
              text = "Le moteur WebView est momentanément indisponible",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = webViewInitError.orEmpty(),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = {
                webViewInitError = null
                renderCrashCount = 0
                useSoftwareLayerFallback = true
                webViewGeneration++
              }
            ) {
              Text("Relancer en mode compatible")
            }
          }
        }
      } else {
        key(webViewGeneration) {
          AndroidView(
            modifier = Modifier.fillMaxSize().testTag("browser_webview_host"),
            factory = { ctx ->
              try {
                AchouriusObservableWebView(ctx).apply {
                  configureModernWebView(
                    webView = this,
                    userAgentMode = activeUserAgentMode,
                    useSoftwareLayerFallback = useSoftwareLayerFallback,
                    callbacks =
                      WebViewBridgeCallbacks(
                        onProgress = { newProgress -> progress = newProgress },
                        onTitle = { title -> pageTitle = title },
                        onUrlUpdated = { updatedUrl, isStart ->
                          if (
                            isStart &&
                              !BrowserNavigationPolicy.isSameDocumentHashChange(
                                activePageUrl,
                                updatedUrl,
                              )
                          ) {
                            observedNetworkStreams.clear()
                          }
                          activePageUrl = updatedUrl
                          addressInput = updatedUrl
                          onUrlChanged(updatedUrl)
                        },
                        onHistoryChanged = { back, forward ->
                          canGoBack = back
                          canGoForward = forward
                        },
                        onMainFrameError = { msg -> pageErrorMessage = msg },
                        onStreamObserved = { stream ->
                          if (observedNetworkStreams.none { it.url == stream.url }) {
                            observedNetworkStreams.add(stream)
                          }
                        },
                        onMetricsChanged = { updatedMetrics -> scrollMetrics = updatedMetrics },
                        onRenderProcessCrashed = {
                          webViewRef = null
                          progress = 100
                          val nextCrashCount = renderCrashCount + 1
                          renderCrashCount = nextCrashCount
                          if (!useSoftwareLayerFallback && nextCrashCount <= 1) {
                            useSoftwareLayerFallback = true
                            webViewGeneration++
                            onShowMessage("Moteur Web relancé automatiquement en mode compatible.")
                          } else {
                            useSoftwareLayerFallback = true
                            webViewInitError =
                              "Le processus de rendu Web s'est arrêté (ressources graphiques insuffisantes ou émulateur sans GPU). Vous pouvez relancer le navigateur ou capturer directement le lien ci-dessous."
                          }
                        },
                        onMessage = onShowMessage,
                      ),
                  )
                  val initialUrl = activePageUrl.ifBlank { targetUrl }
                  lastLoadedTargetUrl = initialUrl
                  if (initialUrl.startsWith("http")) {
                    loadUrl(initialUrl)
                  }
                  webViewRef = this
                }
              } catch (t: Throwable) {
                webViewInitError = t.localizedMessage ?: "Composant WebView indisponible."
                View(ctx)
              }
            },
            onRelease = { view ->
              if (view is AchouriusObservableWebView) {
                view.destroySafely()
                if (webViewRef === view) {
                  webViewRef = null
                }
              } else if (view is WebView) {
                runCatching {
                  view.stopLoading()
                  view.onPause()
                  view.removeAllViews()
                  view.destroy()
                }
              }
            },
          )
        }
      }

      // Interactive right-edge vertical scrollbar
      InteractiveVerticalScrollbar(
        metrics = scrollMetrics,
        onSeekFraction = { fraction -> webViewRef?.seekVerticalFraction(fraction) },
        modifier = Modifier.align(Alignment.CenterEnd),
      )

      // Floating up/down arrows, jump top/bottom, and zoom % reset badge
      BrowserQuickScrollControls(
        metrics = scrollMetrics,
        onScrollUp = { webViewRef?.smoothScrollStep(directionDown = false) },
        onScrollDown = { webViewRef?.smoothScrollStep(directionDown = true) },
        onJumpTop = { webViewRef?.smoothScrollToTop() },
        onJumpBottom = { webViewRef?.smoothScrollToBottom() },
        onResetZoom = { webViewRef?.resetPinchZoom() },
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 34.dp, bottom = 14.dp),
      )

      // Horizontal scroll overflow indicator bar
      HorizontalScrollIndicatorBar(
        metrics = scrollMetrics,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
      )
    }

    // Bottom capture & stream detection bar
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = { runDomAndStreamScan() },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          modifier = Modifier.weight(1f).height(48.dp).testTag("browser_sniff_button"),
        ) {
          Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(
            text =
              if (observedNetworkStreams.isNotEmpty()) "Flux détectés" else "Détecter médias",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (observedNetworkStreams.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Badge { Text(observedNetworkStreams.size.toString()) }
          }
        }

        Button(
          onClick = {
            runCatching { CookieManager.getInstance().flush() }
            val currentUrl = webViewRef?.url ?: addressInput
            onCaptureLinkWithSession(currentUrl)
          },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          modifier = Modifier.weight(1f).height(48.dp).testTag("browser_capture_button"),
        ) {
          Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Capturer ce lien", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }

  val report = latestStreamReport
  if (showStreamsSheet && report != null) {
    DetectedStreamsBottomSheet(
      report = report,
      onSelectStream = { selected ->
        showStreamsSheet = false
        val orderedVariants =
          listOf(selected.toMediaVariant()) +
            report.streams.filter { it.url != selected.url }.map { it.toMediaVariant() }
        onCapturedDomMedia(report.pageUrl, report.pageTitle, orderedVariants)
      },
      onCaptureFullPage = {
        runCatching { CookieManager.getInstance().flush() }
        onCaptureLinkWithSession(report.pageUrl)
      },
      onRescanDom = { runDomAndStreamScan() },
      onDismiss = { showStreamsSheet = false },
    )
  }
}

internal fun isVirtualEmulatorEnvironment(): Boolean {
  val hardware = Build.HARDWARE.lowercase()
  val fingerprint = Build.FINGERPRINT.lowercase()
  val model = Build.MODEL.lowercase()
  val product = Build.PRODUCT.lowercase()
  val device = Build.DEVICE.lowercase()
  val board = Build.BOARD.lowercase()
  val manufacturer = Build.MANUFACTURER.lowercase()
  return hardware.contains("ranchu") ||
    hardware.contains("goldfish") ||
    hardware.contains("cutf") ||
    hardware.contains("vsoc") ||
    hardware.contains("gce") ||
    hardware.contains("qemu") ||
    hardware.contains("swiftshader") ||
    hardware.contains("vbox") ||
    fingerprint.startsWith("generic") ||
    fingerprint.contains("emulator") ||
    fingerprint.contains("aosp_cf") ||
    model.contains("sdk_gphone") ||
    model.contains("android sdk built for") ||
    model.contains("emulator") ||
    model.contains("cuttlefish") ||
    product.contains("sdk_") ||
    product.contains("emulator") ||
    product.contains("cf_") ||
    product.contains("vbox") ||
    device.contains("vsoc") ||
    device.contains("generic") ||
    device.contains("emulator") ||
    board.contains("cutf") ||
    board.contains("goldfish") ||
    board.contains("unknown") ||
    manufacturer.contains("genymotion")
}
