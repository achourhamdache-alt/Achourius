package com.example

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.extractor.UrlClassifier
import com.example.model.DownloadStatus
import com.example.player.AchouriusPlaybackService
import com.example.player.PlaybackGeometryCalculator
import com.example.player.PlaybackStateBridge
import com.example.player.PlaybackUiSnapshot
import com.example.ui.MainViewModel
import com.example.ui.components.AchouriusBottomNavBar
import com.example.ui.components.BottomNavTab
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.DetailedStatisticsScreen
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.MediaPlayerScreen
import com.example.ui.screens.ProtectionSettingsScreen
import com.example.ui.theme.AchouriusTheme

const val ROUTE_DOWNLOADER = "downloader"
const val ROUTE_HISTORY = "history"
const val ROUTE_BROWSER = "browser"
const val ROUTE_PROTECTION = "protection"
const val ROUTE_PLAYER = "player"
const val ROUTE_STATS = "stats"

private const val ACTION_PIP_PLAY_PAUSE = "com.example.pip.ACTION_PLAY_PAUSE"
private const val ACTION_PIP_STOP = "com.example.pip.ACTION_STOP"

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()
  private var openPlayerSignal by mutableStateOf(false)
  private var isPlayerScreenVisible by mutableStateOf(false)

  private val pipActionReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
          ACTION_PIP_PLAY_PAUSE -> viewModel.togglePlayPause()
          ACTION_PIP_STOP -> viewModel.stopPlayback()
        }
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    registerPipReceiver()
    handleIncomingIntent(intent)

    setContent {
      val settings by viewModel.userSettings.collectAsStateWithLifecycle()
      AchouriusTheme(themeMode = settings.themeMode) {
        AchouriusApp(
          viewModel = viewModel,
          openPlayerSignal = openPlayerSignal,
          onConsumeOpenPlayerSignal = { openPlayerSignal = false },
          onPlayerRouteActiveChanged = { isPlayerScreenVisible = it },
          onEnterPipRequested = { snapshot -> enterPipModeSafe(snapshot) },
          onSyncPipParams = { snapshot, autoEnter -> syncPipParams(snapshot, autoEnter) },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O..Build.VERSION_CODES.R) {
      val snap = PlaybackStateBridge.snapshot.value
      val canPip =
        isPlayerScreenVisible &&
          snap.hasActiveMedia &&
          snap.isPlaying &&
          !snap.isAudioOnlyMedia
      if (canPip) {
        enterPipModeSafe(snap)
      }
    }
  }

  override fun onDestroy() {
    runCatching { unregisterReceiver(pipActionReceiver) }
    super.onDestroy()
  }

  private fun registerPipReceiver() {
    val filter =
      IntentFilter().apply {
        addAction(ACTION_PIP_PLAY_PAUSE)
        addAction(ACTION_PIP_STOP)
      }
    ContextCompat.registerReceiver(
      this,
      pipActionReceiver,
      filter,
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent?.getBooleanExtra(AchouriusPlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
      openPlayerSignal = true
    }
    if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
      val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
      val extracted = UrlClassifier.extractFirstUrl(sharedText) ?: return
      viewModel.analyzeUrl(extracted, useBrowserSession = false)
    }
  }

  private fun enterPipModeSafe(snapshot: PlaybackUiSnapshot) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
        runCatching {
          enterPictureInPictureMode(buildPipParams(snapshot, autoEnterEnabled = false))
        }
      }
    }
  }

  private fun syncPipParams(snapshot: PlaybackUiSnapshot, autoEnterEnabled: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
        runCatching {
          setPictureInPictureParams(buildPipParams(snapshot, autoEnterEnabled))
        }
      }
    }
  }

  @RequiresApi(Build.VERSION_CODES.O)
  private fun buildPipParams(
    snapshot: PlaybackUiSnapshot,
    autoEnterEnabled: Boolean,
  ): PictureInPictureParams {
    val ratio =
      PlaybackGeometryCalculator.computeSafePipAspectRatio(snapshot.videoGeometry.effectiveRatio)
    val playPauseIntent =
      PendingIntent.getBroadcast(
        this,
        5101,
        Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val playPauseAction =
      RemoteAction(
        AndroidIcon.createWithResource(
          this,
          if (snapshot.isPlaying) R.drawable.ic_pause_playback else R.drawable.ic_play_playback,
        ),
        getString(
          if (snapshot.isPlaying) R.string.playback_action_pause
          else R.string.playback_action_play
        ),
        getString(
          if (snapshot.isPlaying) R.string.playback_action_pause
          else R.string.playback_action_play
        ),
        playPauseIntent,
      )

    val stopIntent =
      PendingIntent.getBroadcast(
        this,
        5102,
        Intent(ACTION_PIP_STOP).setPackage(packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val stopAction =
      RemoteAction(
        AndroidIcon.createWithResource(this, R.drawable.ic_stop_playback),
        getString(R.string.playback_action_stop),
        getString(R.string.playback_action_stop),
        stopIntent,
      )

    val builder =
      PictureInPictureParams.Builder()
        .setAspectRatio(ratio)
        .setActions(listOf(playPauseAction, stopAction))

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      builder.setAutoEnterEnabled(autoEnterEnabled)
      builder.setSeamlessResizeEnabled(true)
    }
    return builder.build()
  }
}

@Composable
private fun rememberIsInPipMode(): Boolean {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
  val context = LocalContext.current
  val activity = remember(context) { context as? ComponentActivity } ?: return false
  var inPip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
  DisposableEffect(activity) {
    val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
      inPip = info.isInPictureInPictureMode
    }
    activity.addOnPictureInPictureModeChangedListener(listener)
    onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
  }
  return inPip
}

@Composable
fun AchouriusApp(
  viewModel: MainViewModel,
  openPlayerSignal: Boolean = false,
  onConsumeOpenPlayerSignal: () -> Unit = {},
  onPlayerRouteActiveChanged: (Boolean) -> Unit = {},
  onEnterPipRequested: (PlaybackUiSnapshot) -> Unit = {},
  onSyncPipParams: (PlaybackUiSnapshot, Boolean) -> Unit = { _, _ -> },
) {
  val context = LocalContext.current
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val allRecords by viewModel.displayRecords.collectAsStateWithLifecycle()
  val playlists by viewModel.displayPlaylists.collectAsStateWithLifecycle()
  val selectedPlaylistRecordIds by viewModel.displaySelectedPlaylistRecordIds.collectAsStateWithLifecycle()
  val totalCount by viewModel.displayTotalCount.collectAsStateWithLifecycle()
  val completedCount by viewModel.displayCompletedCount.collectAsStateWithLifecycle()
  val preservedFailedCount by viewModel.displayPreservedFailedCount.collectAsStateWithLifecycle()
  val isPreviewModeActive by viewModel.isPreviewModeActive.collectAsStateWithLifecycle()
  val canRestorePreview by viewModel.canRestoreTemporaryPreview.collectAsStateWithLifecycle()
  val settings by viewModel.userSettings.collectAsStateWithLifecycle()
  val duplicateClusters by viewModel.duplicateClusters.collectAsStateWithLifecycle()
  val detailedStatisticsReport by viewModel.detailedStatisticsReport.collectAsStateWithLifecycle()
  val playbackSnapshot by viewModel.playbackSnapshot.collectAsStateWithLifecycle()
  val activeCues by viewModel.activeCues.collectAsStateWithLifecycle()
  val playerController by viewModel.playerController.collectAsStateWithLifecycle()

  val isInPipMode = rememberIsInPipMode()
  var isFullscreenPlayer by remember { mutableStateOf(false) }

  val activeRecords =
    remember(allRecords) {
      allRecords.filter {
        val status = DownloadStatus.fromName(it.status)
        status.isActive || status == DownloadStatus.PAUSED
      }
    }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  fun requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.consumeSnackbar()
    }
  }

  val tabs =
    remember {
      listOf(
        BottomNavTab(
          route = ROUTE_DOWNLOADER,
          label = "Télécharger",
          selectedIcon = Icons.Rounded.Download,
          unselectedIcon = Icons.Outlined.Download,
          testTag = "nav_tab_downloader",
        ),
        BottomNavTab(
          route = ROUTE_HISTORY,
          label = "Historique",
          selectedIcon = Icons.Rounded.History,
          unselectedIcon = Icons.Outlined.History,
          testTag = "nav_tab_history",
        ),
        BottomNavTab(
          route = ROUTE_BROWSER,
          label = "Navigateur",
          selectedIcon = Icons.Rounded.Public,
          unselectedIcon = Icons.Outlined.Public,
          testTag = "nav_tab_browser",
        ),
        BottomNavTab(
          route = ROUTE_PROTECTION,
          label = "Protection",
          selectedIcon = Icons.Rounded.Security,
          unselectedIcon = Icons.Outlined.Security,
          testTag = "nav_tab_protection",
        ),
      )
    }

  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DOWNLOADER
  val isPlayerScreen = currentRoute == ROUTE_PLAYER

  fun navigateToTab(route: String) {
    if (route == ROUTE_PLAYER) {
      navController.navigate(ROUTE_PLAYER) {
        launchSingleTop = true
      }
    } else {
      navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
      }
    }
  }

  LaunchedEffect(openPlayerSignal) {
    if (openPlayerSignal) {
      navigateToTab(ROUTE_PLAYER)
      onConsumeOpenPlayerSignal()
    }
  }

  LaunchedEffect(isPlayerScreen) {
    onPlayerRouteActiveChanged(isPlayerScreen)
    if (!isPlayerScreen) {
      isFullscreenPlayer = false
    }
  }

  val autoEnterPip =
    isPlayerScreen &&
      playbackSnapshot.hasActiveMedia &&
      playbackSnapshot.isPlaying &&
      !playbackSnapshot.isAudioOnlyMedia

  LaunchedEffect(
    autoEnterPip,
    playbackSnapshot.isPlaying,
    playbackSnapshot.videoGeometry.effectiveRatio,
  ) {
    onSyncPipParams(playbackSnapshot, autoEnterPip)
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp
    val hideAppChrome = isPlayerScreen || isInPipMode

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets =
        if (isInPipMode || (isPlayerScreen && isFullscreenPlayer)) WindowInsets(0, 0, 0, 0)
        else WindowInsets.safeDrawing,
      snackbarHost = {
        if (!isInPipMode) {
          SnackbarHost(hostState = snackbarHostState)
        }
      },
      bottomBar = {
        if (!useNavigationRail && !hideAppChrome) {
          Column {
            if (playbackSnapshot.hasActiveMedia) {
              MiniPlayerBar(
                snapshot = playbackSnapshot,
                onOpenPlayer = { navigateToTab(ROUTE_PLAYER) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onStopPlayback = viewModel::stopPlayback,
              )
            }
            AchouriusBottomNavBar(
              tabs = tabs,
              currentRoute = currentRoute,
              onSelectRoute = ::navigateToTab,
            )
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useNavigationRail && !hideAppChrome) {
          NavigationRail {
            tabs.forEach { tab ->
              val selected = currentRoute == tab.route
              NavigationRailItem(
                selected = selected,
                onClick = { navigateToTab(tab.route) },
                modifier = Modifier.testTag(tab.testTag),
                icon = {
                  Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = tab.label,
                  )
                },
                label = {
                  Text(text = tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
              )
            }
          }
        }

        Column(modifier = Modifier.weight(1f).fillMaxSize()) {
          Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            NavHost(
              navController = navController,
              startDestination = ROUTE_DOWNLOADER,
              modifier = Modifier.fillMaxSize(),
            ) {
              composable(ROUTE_DOWNLOADER) {
                DownloaderScreen(
                  uiState = uiState,
                  activeRecords = activeRecords,
                  autoClipboardDetect = settings.autoClipboardDetect,
                  onUrlChanged = viewModel::updateUrlInput,
                  onClearUrl = viewModel::clearUrlAndResult,
                  onAnalyze = viewModel::analyzeUrl,
                  onSelectVariant = viewModel::selectVariant,
                  onSelectPriority = viewModel::selectDownloadPriority,
                  onDownloadSelected = viewModel::startSelectedDownload,
                  onPauseDownload = viewModel::pauseDownload,
                  onResumeDownload = { record ->
                    viewModel.retryRecord(record, useBrowserSession = false)
                  },
                  onChangeRecordPriority = viewModel::changeRecordPriority,
                  onMoveRecordStep = viewModel::moveRecordStep,
                  onPersistCustomOrder = viewModel::persistCustomOrder,
                  onOpenInBrowser = { targetUrl ->
                    viewModel.updateBrowserUrl(targetUrl)
                    navigateToTab(ROUTE_BROWSER)
                  },
                  onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                  onShowMessage = viewModel::postMessage,
                  allRecords = allRecords,
                  playlists = playlists,
                  totalCount = totalCount,
                  completedCount = completedCount,
                  preservedFailedCount = preservedFailedCount,
                  onCycleThemeMode = viewModel::cycleThemeMode,
                  onPlayRecord = { record ->
                    if (viewModel.playRecord(record)) {
                      requestNotificationPermissionIfNeeded()
                      navigateToTab(ROUTE_PLAYER)
                    }
                  },
                  onOpenHistory = { navigateToTab(ROUTE_HISTORY) },
                  onOpenProtection = { navigateToTab(ROUTE_PROTECTION) },
                  onOpenStatistics = {
                    navController.navigate(ROUTE_STATS) { launchSingleTop = true }
                  },
                  onSelectPlaylistInHistory = { playlistId ->
                    viewModel.selectPlaylistFilter(playlistId)
                    navigateToTab(ROUTE_HISTORY)
                  },
                  dataCapStatus = detailedStatisticsReport?.dataCapStatus,
                  onConfirmAnalyzeDuplicate = viewModel::confirmAnalyzeDuplicateAnyway,
                  onDismissDuplicatePrompt = viewModel::dismissDuplicatePrompt,
                  isPreviewModeActive = isPreviewModeActive,
                  onDismissPreview = viewModel::dismissTemporaryPreview,
                )
              }

              composable(ROUTE_HISTORY) {
                LaunchedEffect(Unit) { viewModel.verifyLocalFilesAvailability() }
                HistoryScreen(
                  records = allRecords,
                  playlists = playlists,
                  selectedPlaylistId = uiState.selectedPlaylistId,
                  selectedPlaylistRecordIds = selectedPlaylistRecordIds,
                  filter = uiState.historyFilter,
                  searchQuery = uiState.historySearch,
                  onFilterChanged = viewModel::setHistoryFilter,
                  onSearchChanged = viewModel::setHistorySearch,
                  onSelectPlaylist = viewModel::selectPlaylistFilter,
                  onCreatePlaylist = { name, ids -> viewModel.createPlaylist(name, ids) },
                  onAddRecordToPlaylist = viewModel::addRecordToPlaylist,
                  onAddRecordsToPlaylistBulk = viewModel::addRecordsToPlaylistBulk,
                  onRemoveRecordFromPlaylist = viewModel::removeRecordFromPlaylist,
                  onDeletePlaylistConfirmed = viewModel::deletePlaylistConfirmed,
                  onPlayRecord = { record ->
                    if (viewModel.playRecord(record)) {
                      requestNotificationPermissionIfNeeded()
                      navigateToTab(ROUTE_PLAYER)
                    }
                  },
                  onRetryRecord = { record ->
                    viewModel.retryRecord(record, useBrowserSession = false)
                    if (record.mediaUrl.isNullOrBlank()) {
                      navigateToTab(ROUTE_DOWNLOADER)
                    }
                  },
                  onPauseDownload = viewModel::pauseDownload,
                  onPauseRecordsBulk = viewModel::pauseRecordsBulk,
                  onResumeOrRetryRecordsBulk = { ids ->
                    viewModel.resumeOrRetryRecordsBulk(ids, useBrowserSession = false)
                  },
                  onChangeRecordPriority = viewModel::changeRecordPriority,
                  onChangePriorityBulk = viewModel::changePriorityBulk,
                  onMoveRecordStep = viewModel::moveRecordStep,
                  onPersistCustomOrder = viewModel::persistCustomOrder,
                  onOpenInBrowser = { targetUrl ->
                    viewModel.updateBrowserUrl(targetUrl)
                    navigateToTab(ROUTE_BROWSER)
                  },
                  onDeleteLocalFileKeepLink = viewModel::deleteLocalFileKeepingLink,
                  onDeleteConfirmed = viewModel::deleteRecordConfirmed,
                  onDeleteRecordsConfirmedBulk = viewModel::deleteRecordsConfirmedBulk,
                  onShowMessage = viewModel::postMessage,
                  duplicateClusters = duplicateClusters,
                  onCreateCollection = { name, ids, kind, parentId, categoryTag, colorHex ->
                    viewModel.createPlaylist(
                      name = name,
                      initialRecordIds = ids,
                      kind = kind,
                      parentFolderId = parentId,
                      categoryTag = categoryTag,
                      colorHex = colorHex,
                    )
                  },
                  onUpdateCollectionMetadata = viewModel::updateCollectionMetadata,
                  isPreviewModeActive = isPreviewModeActive,
                  canRestorePreview = canRestorePreview,
                  onDismissPreview = viewModel::dismissTemporaryPreview,
                  onRestorePreview = viewModel::restoreTemporaryPreview,
                  viewMode = settings.historyViewMode,
                  onViewModeChanged = viewModel::setHistoryViewMode,
                  platformFilter = uiState.historyPlatformFilter,
                  onPlatformFilterChanged = viewModel::setHistoryPlatformFilter,
                  dateFilter = uiState.historyDateFilter,
                  onDateFilterChanged = viewModel::setHistoryDateFilter,
                  favoritesOnly = uiState.historyFavoritesOnly,
                  onFavoritesOnlyChanged = viewModel::setHistoryFavoritesOnly,
                  duplicatesOnly = uiState.historyDuplicatesOnly,
                  onDuplicatesOnlyChanged = viewModel::setHistoryDuplicatesOnly,
                  onResetAllFilters = viewModel::resetHistoryFilters,
                  onToggleFavorite = viewModel::toggleFavorite,
                )
              }

              composable(ROUTE_BROWSER) {
                BrowserScreen(
                  targetUrl = uiState.browserCurrentUrl,
                  onUrlChanged = viewModel::updateBrowserUrl,
                  onCaptureLinkWithSession = { capturedUrl ->
                    viewModel.analyzeUrl(capturedUrl, useBrowserSession = true)
                    navigateToTab(ROUTE_DOWNLOADER)
                  },
                  onCapturedDomMedia = { pageUrl, pageTitle, variants ->
                    viewModel.startBrowserCapturedMedia(pageUrl, pageTitle, variants)
                    navigateToTab(ROUTE_DOWNLOADER)
                  },
                  onShowMessage = viewModel::postMessage,
                  userAgentMode = settings.userAgentMode,
                  onUserAgentModeChange = viewModel::setUserAgentMode,
                )
              }

              composable(ROUTE_PROTECTION) {
                ProtectionSettingsScreen(
                  totalCount = totalCount,
                  completedCount = completedCount,
                  preservedFailedCount = preservedFailedCount,
                  playlistCount = playlists.size,
                  integrityReport = uiState.integrityReport,
                  vaultSnapshots = uiState.vaultSnapshots,
                  installedIdentity = uiState.installedIdentity,
                  isVerifyingApk = uiState.isVerifyingApk,
                  apkVerificationReport = uiState.apkVerificationReport,
                  apkVerificationError = uiState.apkVerificationError,
                  settings = settings,
                  suggestBackupName = viewModel::suggestBackupFileName,
                  onExportBackup = { uri -> viewModel.exportBackup(context.contentResolver, uri) },
                  onImportBackup = { uri -> viewModel.importBackup(context.contentResolver, uri) },
                  onRunIntegrityAudit = viewModel::runIntegrityAudit,
                  onCreateVaultSnapshot = viewModel::createProtectedSnapshot,
                  onRestoreLatestVaultSnapshot = viewModel::restoreFromLatestVaultSnapshot,
                  onVerifyApkUpdate = viewModel::verifyApkUpdate,
                  onShowMessage = viewModel::postMessage,
                  onPreferredQualityChange = viewModel::setPreferredQuality,
                  onWifiOnlyChange = viewModel::setWifiOnly,
                  onAutoClipboardChange = viewModel::setAutoClipboardDetect,
                  onUserAgentModeChange = viewModel::setUserAgentMode,
                  onDarkThemeChange = viewModel::setDarkTheme,
                  onThemeModeChange = viewModel::setThemeMode,
                  remoteBuildConfig = uiState.remoteBuildConfig,
                  hasRemoteGitHubToken = uiState.hasRemoteGitHubToken,
                  remoteTokenHint = uiState.remoteTokenHint,
                  isTestingRemoteConnection = uiState.isTestingRemoteConnection,
                  remoteConnectionStatus = uiState.remoteConnectionStatus,
                  remoteUpdateState = uiState.remoteUpdateState,
                  onSaveRemoteConfig = viewModel::saveRemoteBuildConfig,
                  onClearRemoteToken = viewModel::clearRemoteGitHubToken,
                  onTestRemoteConnection = viewModel::testRemoteGitHubConnection,
                  onInspectProjectZip = viewModel::inspectProjectZipForRemoteUpdate,
                  onTriggerRemoteBuild = viewModel::startRemoteBuildAndVerify,
                  onCancelRemoteBuild = viewModel::cancelRemoteBuild,
                  onInstallVerifiedRemoteApk = { viewModel.installVerifiedRemoteApk(context) },
                  otaUpdateState = uiState.otaUpdateState,
                  onCheckOtaUpdate = viewModel::checkOtaUpdate,
                  onDownloadAndVerifyOta = viewModel::downloadAndVerifyOtaUpdate,
                  onCancelOta = viewModel::cancelOtaUpdate,
                  onInstallVerifiedOtaApk = { viewModel.installVerifiedOtaApk(context) },
                  diagnosticReport = uiState.diagnosticReport,
                  isRunningDiagnostics = uiState.isRunningDiagnostics,
                  isCleaningCache = uiState.isCleaningCache,
                  isVerifyingBackups = uiState.isVerifyingBackups,
                  isRepairingIndexes = uiState.isRepairingIndexes,
                  lastCacheCleanupMessage = uiState.lastCacheCleanupMessage,
                  lastIndexRepairMessage = uiState.lastIndexRepairMessage,
                  suggestDiagnosticReportFileName = viewModel::suggestDiagnosticReportFileName,
                  buildDiagnosticReportJsonOrNull = viewModel::buildDiagnosticReportJsonOrNull,
                  onRefreshDiagnosticsSilent = { viewModel.runFullDiagnostics(silent = true) },
                  onRunFullDiagnostics = { viewModel.runFullDiagnostics(silent = false) },
                  onRunSafeCacheCleanup = viewModel::runSafeCacheCleanup,
                  onVerifyBackupsMaintenance = viewModel::verifyBackupsMaintenance,
                  onRepairIndexesWithoutDataLoss = viewModel::repairIndexesWithoutDataLoss,
                  onExportDiagnosticReport = { uri ->
                    viewModel.exportDiagnosticReport(context.contentResolver, uri)
                  },
                  playlists = playlists,
                  duplicateClustersCount = duplicateClusters.size,
                  duplicateItemsCount = duplicateClusters.sumOf { it.records.size },
                  dataCapStatus = detailedStatisticsReport?.dataCapStatus,
                  onAutoResumeChange = viewModel::setAutoResumeOnReconnect,
                  onResumeEligibleNow = { viewModel.autoResumeEligibleDownloads(manualTrigger = true) },
                  onMinFreeStorageChange = viewModel::setMinFreeStorageMb,
                  onDataSaverChange = viewModel::setDataSaverEnabled,
                  onMonthlyDataLimitChange = viewModel::setMonthlyDataLimitMb,
                  onOpenDuplicatesInHistory = { navigateToTab(ROUTE_HISTORY) },
                  inspectedBackupSummary = uiState.inspectedBackupSummary,
                  inspectedBackupError = uiState.inspectedBackupError,
                  isRunningScheduledBackup = uiState.isRunningScheduledBackup,
                  suggestSelectiveBackupName = { viewModel.suggestBackupFileName(selective = true) },
                  onExportSelectiveBackup = { uri, options ->
                    viewModel.exportSelectiveBackup(context.contentResolver, uri, options)
                  },
                  onScheduledFrequencyChange = viewModel::setScheduledBackupFrequency,
                  onRunScheduledBackupNow = viewModel::runScheduledBackupNow,
                  onInspectBackupFile = { uri, fileName ->
                    viewModel.inspectBackupFile(context.contentResolver, uri, fileName)
                  },
                  onClearBackupInspection = viewModel::clearBackupInspection,
                )
              }

              composable(ROUTE_PLAYER) {
                MediaPlayerScreen(
                  snapshot = playbackSnapshot,
                  activeCues = activeCues,
                  player = playerController,
                  isInPipMode = isInPipMode,
                  isFullscreen = isFullscreenPlayer,
                  onToggleFullscreen = { isFullscreenPlayer = !isFullscreenPlayer },
                  onCycleRotation = viewModel::cycleManualRotationMode,
                  onCycleAspectPreset = viewModel::cycleVideoAspectPreset,
                  onEnterPip = { onEnterPipRequested(playbackSnapshot) },
                  onTogglePlayPause = viewModel::togglePlayPause,
                  onSeekTo = viewModel::seekPlaybackTo,
                  onSeekBy = viewModel::seekPlaybackBy,
                  onRestartFromBeginning = viewModel::restartPlaybackFromBeginning,
                  onStopPlayback = {
                    viewModel.stopPlayback()
                    isFullscreenPlayer = false
                    navController.popBackStack()
                  },
                  onSelectSpeed = viewModel::setPlaybackSpeed,
                  onSelectSleepTimer = viewModel::setSleepTimer,
                  onToggleKeepScreenOn = viewModel::toggleKeepScreenOn,
                  onToggleSubtitles = viewModel::setSubtitlesEnabled,
                  onSelectSubtitleTrack = viewModel::selectSubtitleTrack,
                  onAttachExternalSubtitle = viewModel::attachExternalSubtitle,
                  onClosePlayer = {
                    isFullscreenPlayer = false
                    navController.popBackStack()
                  },
                  onUpdateEqualizerConfig = viewModel::updateEqualizerConfig,
                  onSelectEqualizerPreset = viewModel::selectEqualizerPreset,
                  onResetEqualizer = viewModel::resetEqualizer,
                )
              }

              composable(ROUTE_STATS) {
                DetailedStatisticsScreen(
                  report = detailedStatisticsReport,
                  onNavigateBack = { navController.popBackStack() },
                )
              }
            }
          }

          if (useNavigationRail && !hideAppChrome && playbackSnapshot.hasActiveMedia) {
            MiniPlayerBar(
              snapshot = playbackSnapshot,
              onOpenPlayer = { navigateToTab(ROUTE_PLAYER) },
              onTogglePlayPause = viewModel::togglePlayPause,
              onStopPlayback = viewModel::stopPlayback,
            )
          }
        }
      }
    }
  }
}
