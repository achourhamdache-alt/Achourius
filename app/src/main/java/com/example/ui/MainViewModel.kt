package com.example.ui

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.diagnostics.MaintenanceDiagnosticsEngine
import com.example.data.diagnostics.SystemDiagnosticReport
import com.example.data.download.DownloadEngine
import com.example.data.extractor.ExtractionCoordinator
import com.example.data.extractor.ExtractionRequest
import com.example.data.extractor.MetadataSanitizer
import com.example.data.extractor.UrlClassifier
import com.example.data.local.AchouriusDatabase
import com.example.data.local.AndroidApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.ApkVerificationReport
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.PlaylistWithCount
import com.example.data.local.SnapshotSaveOutcome
import com.example.data.local.TemporaryPreviewContent
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.data.local.VaultIntegrityReport
import com.example.data.local.VaultSnapshotInfo
import com.example.data.update.AndroidApkInstaller
import com.example.data.update.ApkInstallAction
import com.example.data.update.OtaStage
import com.example.data.update.OtaUpdateManager
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.data.update.RemoteUpdateOrchestrator
import com.example.data.update.RemoteUpdateSessionState
import com.example.data.update.RemoteUpdateStage
import java.io.File
import kotlinx.coroutines.Job
import com.example.data.analytics.SmartLibraryAnalytics
import com.example.model.AppThemeMode
import com.example.model.BackupInspectionSummary
import com.example.model.BackupScheduleFrequency
import com.example.model.CollectionKind
import com.example.model.DataCapStatus
import com.example.model.DetailedStatisticsReport
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.DuplicateCandidate
import com.example.model.DuplicateCluster
import com.example.model.ExtractedMedia
import com.example.model.ExtractionResult
import com.example.model.FailureCategory
import com.example.model.HistoryDateFilter
import com.example.model.HistoryViewMode
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.PreferredQuality
import com.example.model.SelectiveBackupOptions
import com.example.model.UsageEventType
import com.example.model.UserAgentMode
import com.example.player.AudioEqualizerConfig
import com.example.player.EqualizerPreset
import com.example.player.ManualRotationMode
import com.example.player.PlaybackControllerClient
import com.example.player.PlaybackLaunchRequest
import com.example.player.PlaybackStateBridge
import com.example.player.PlaybackUiSnapshot
import com.example.player.SleepTimerOption
import com.example.player.SubtitleTrackOption
import com.example.player.VideoAspectPreset
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HistoryFilter(val label: String) {
  ALL("Tout"),
  ANALYZED("Analysés"),
  WAITING("En attente"),
  ACTIVE("Actifs"),
  COMPLETED("Terminés"),
  FAILED_PRESERVED("Échoués"),
}

data class MainUiState(
  val urlInput: String = "",
  val isAnalyzing: Boolean = false,
  val extractionResult: ExtractionResult? = null,
  val selectedVariantId: String? = null,
  val selectedPriority: DownloadPriority = DownloadPriority.NORMAL,
  val currentAnalyzedRecordId: Long? = null,
  val pendingDuplicateCandidate: DuplicateCandidate? = null,
  val historyFilter: HistoryFilter = HistoryFilter.ALL,
  val historySearch: String = "",
  val historyPlatformFilter: PlatformType? = null,
  val historyDateFilter: HistoryDateFilter = HistoryDateFilter.ALL,
  val historyFavoritesOnly: Boolean = false,
  val historyDuplicatesOnly: Boolean = false,
  val selectedPlaylistId: Long? = null,
  val browserCurrentUrl: String = "https://www.youtube.com",
  val browserDetectedVariants: List<MediaVariant> = emptyList(),
  val snackbarMessage: String? = null,
  val recoveredInterruptedCount: Int = 0,
  val integrityReport: VaultIntegrityReport = VaultIntegrityReport(),
  val vaultSnapshots: List<VaultSnapshotInfo> = emptyList(),
  val inspectedBackupSummary: BackupInspectionSummary? = null,
  val inspectedBackupError: String? = null,
  val isRunningScheduledBackup: Boolean = false,
  val installedIdentity: InstalledAppIdentity? = null,
  val isVerifyingApk: Boolean = false,
  val apkVerificationReport: ApkVerificationReport? = null,
  val apkVerificationError: String? = null,
  val remoteBuildConfig: RemoteBuildConfig = RemoteBuildConfig(),
  val hasRemoteGitHubToken: Boolean = false,
  val remoteTokenHint: String = "",
  val isTestingRemoteConnection: Boolean = false,
  val remoteConnectionStatus: String? = null,
  val remoteUpdateState: RemoteUpdateSessionState = RemoteUpdateSessionState(),
  val otaUpdateState: OtaUpdateState = OtaUpdateState(),
  val diagnosticReport: SystemDiagnosticReport? = null,
  val isRunningDiagnostics: Boolean = false,
  val isCleaningCache: Boolean = false,
  val isVerifyingBackups: Boolean = false,
  val isRepairingIndexes: Boolean = false,
  val lastCacheCleanupMessage: String? = null,
  val lastIndexRepairMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val vaultManager = DataVaultManager(application)
  private val apkInspector = AndroidApkArchiveInspector(application)
  private val preferencesRepository = UserPreferencesRepository(application)
  private val database = AchouriusDatabase.getInstance(application)
  val repository =
    DownloadRepository(
      dao = database.downloadRecordDao(),
      playlistDao = database.playlistDao(),
      database = database,
      vaultManager = vaultManager,
      preferencesRepository = preferencesRepository,
      usageStatsDao = database.usageStatsDao(),
    )
  private val extractionCoordinator = ExtractionCoordinator()
  private val downloadEngine =
    DownloadEngine(
      context = application,
      repository = repository,
      preferencesRepository = preferencesRepository,
    )
  private val playbackController = PlaybackControllerClient(application)
  internal var remoteUpdateOrchestrator =
    RemoteUpdateOrchestrator(
      context = application,
      repository = repository,
      apkInspector = apkInspector,
    )
  internal var otaUpdateManager =
    OtaUpdateManager(
      context = application,
      repository = repository,
      apkInspector = apkInspector,
    )
  private val diagnosticsEngine =
    MaintenanceDiagnosticsEngine(
      context = application,
      database = database,
      repository = repository,
      vaultManager = vaultManager,
      downloadEngine = downloadEngine,
      apkInspector = apkInspector,
    )
  private var activeRemoteBuildJob: Job? = null
  private var activeOtaJob: Job? = null

  val playbackSnapshot: StateFlow<PlaybackUiSnapshot> = PlaybackStateBridge.snapshot
  val activeCues: StateFlow<List<String>> = PlaybackStateBridge.activeCues
  val playerController: StateFlow<MediaController?> = playbackController.controller

  private val _uiState = MutableStateFlow(MainUiState())
  val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

  val allRecords: StateFlow<List<DownloadRecordEntity>> =
    repository.allRecords.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val playlists: StateFlow<List<PlaylistWithCount>> =
    repository.playlistsWithCounts.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val selectedPlaylistRecordIds: StateFlow<Set<Long>> =
    _uiState
      .map { it.selectedPlaylistId }
      .distinctUntilChanged()
      .flatMapLatest { playlistId ->
        if (playlistId == null) flowOf(emptySet())
        else repository.observeRecordIdsForPlaylist(playlistId).map { it.toSet() }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptySet(),
      )

  val totalCount: StateFlow<Int> =
    repository.totalCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

  val completedCount: StateFlow<Int> =
    repository.completedCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

  val preservedFailedCount: StateFlow<Int> =
    repository.preservedFailedCount.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      0,
    )

  val userSettings: StateFlow<UserSettings> =
    preferencesRepository.settingsFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = UserSettings(),
    )

  val duplicateClusters: StateFlow<List<DuplicateCluster>> =
    allRecords
      .map { records -> SmartLibraryAnalytics.findLibraryDuplicates(records) }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
      )

  private val previewDataset by lazy { TemporaryPreviewContent.build(application) }
  private val _previewDismissed = MutableStateFlow(false)
  private val _previewRemovedRecordIds = MutableStateFlow<Set<Long>>(emptySet())
  private val _previewRemovedPlaylistIds = MutableStateFlow<Set<Long>>(emptySet())
  private val _previewFavoriteOverrides = MutableStateFlow<Map<Long, Boolean>>(emptyMap())

  val isPreviewModeActive: StateFlow<Boolean> =
    combine(allRecords, playlists, _previewDismissed) { realRecords, realPlaylists, dismissed ->
      realRecords.isEmpty() && realPlaylists.isEmpty() && !dismissed
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = true,
    )

  val canRestoreTemporaryPreview: StateFlow<Boolean> =
    combine(allRecords, playlists, _previewDismissed) { realRecords, realPlaylists, dismissed ->
      realRecords.isEmpty() && realPlaylists.isEmpty() && dismissed
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = false,
    )

  val displayRecords: StateFlow<List<DownloadRecordEntity>> =
    combine(
      allRecords,
      isPreviewModeActive,
      _previewRemovedRecordIds,
      _previewFavoriteOverrides,
    ) { realRecords, previewActive, removedIds, favOverrides ->
      if (previewActive) {
        previewDataset.records
          .filter { it.id !in removedIds }
          .map { rec ->
            val overrideFav = favOverrides[rec.id]
            if (overrideFav != null) rec.copy(isFavorite = overrideFav) else rec
          }
      } else {
        realRecords
      }
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = previewDataset.records,
    )

  val displayPlaylists: StateFlow<List<PlaylistWithCount>> =
    combine(
      playlists,
      isPreviewModeActive,
      _previewRemovedPlaylistIds,
      _previewRemovedRecordIds,
    ) { realPlaylists, previewActive, removedPlaylistIds, removedRecordIds ->
      if (previewActive) {
        previewDataset.playlists
          .filter { it.id !in removedPlaylistIds }
          .map { pl ->
            val count =
              previewDataset.playlistRecordIds[pl.id]
                ?.count { it !in removedRecordIds } ?: 0
            pl.copy(itemCount = count)
          }
      } else {
        realPlaylists
      }
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = previewDataset.playlists,
    )

  val displaySelectedPlaylistRecordIds: StateFlow<Set<Long>> =
    combine(
      _uiState.map { it.selectedPlaylistId }.distinctUntilChanged(),
      selectedPlaylistRecordIds,
      isPreviewModeActive,
      _previewRemovedRecordIds,
    ) { playlistId, realIds, previewActive, removedRecordIds ->
      when {
        playlistId == null -> emptySet()
        previewActive && TemporaryPreviewContent.isPreviewId(playlistId) ->
          previewDataset.playlistRecordIds[playlistId]
            ?.filter { it !in removedRecordIds }
            ?.toSet()
            .orEmpty()
        else -> realIds
      }
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptySet(),
    )

  val displayTotalCount: StateFlow<Int> =
    displayRecords
      .map { it.size }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), previewDataset.records.size)

  val displayCompletedCount: StateFlow<Int> =
    displayRecords
      .map { list -> list.count { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED } }
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        previewDataset.records.count { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED },
      )

  val displayPreservedFailedCount: StateFlow<Int> =
    displayRecords
      .map { list -> list.count { DownloadStatus.fromName(it.status).isTerminalFailureOrBlocked } }
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        previewDataset.records.count { DownloadStatus.fromName(it.status).isTerminalFailureOrBlocked },
      )

  val displayFavoriteCount: StateFlow<Int> =
    displayRecords
      .map { list -> list.count { it.isFavorite } }
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        previewDataset.records.count { it.isFavorite },
      )

  val detailedStatisticsReport: StateFlow<DetailedStatisticsReport?> =
    combine(
      displayRecords,
      displayPlaylists,
      repository.recentUsageEvents,
      userSettings,
    ) { records, collectionList, events, settings ->
      withContext(Dispatchers.IO) {
        val monthStart = SmartLibraryAnalytics.computeMonthStartMillis()
        val usedThisMonth =
          events.filter { it.timestampMs >= monthStart && it.bytesTransferred > 0L }.sumOf { it.bytesTransferred }
        val storage = diagnosticsEngine.collectStorageInfo()
        SmartLibraryAnalytics.buildDetailedStatisticsReport(
          records = records,
          collections = collectionList,
          usageEvents = events,
          settings = settings,
          usedBytesThisMonth = usedThisMonth,
          cacheBytes = storage.cacheBytes,
          vaultBackupBytes = storage.vaultBytes,
          deviceAvailableBytes = storage.availableBytes,
          deviceTotalBytes = storage.totalBytes,
        )
      }
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = null,
    )

  init {
    viewModelScope.launch {
      val initialSettings = preferencesRepository.getCurrentSettingsSnapshot()
      PlaybackStateBridge.update { it.copy(equalizerConfig = initialSettings.equalizerConfig) }
      val identity =
        withContext(Dispatchers.IO) {
          apkInspector.readInstalledIdentity().getOrNull()
        }
      val recovered = repository.recoverInterruptedOperations()
      repository.verifyLocalFilesAvailability(getApplication<Application>().contentResolver)
      val remoteConfig = remoteUpdateOrchestrator.loadConfig()
      val hasToken = remoteUpdateOrchestrator.hasToken()
      val tokenHint = remoteUpdateOrchestrator.maskedTokenHint()
      _uiState.update {
        it.copy(
          recoveredInterruptedCount = recovered,
          installedIdentity = identity,
          remoteBuildConfig = remoteConfig,
          hasRemoteGitHubToken = hasToken,
          remoteTokenHint = tokenHint,
        )
      }
      downloadEngine.startConnectivityMonitor {
        autoResumeEligibleDownloads(manualTrigger = false)
      }
      repository.runScheduledBackupIfDue(force = false)
      refreshIntegrityAndVaultState(silent = true)
      runDiagnosticsSnapshot(silent = true)
      if (recovered > 0) {
        postMessage(
          "$recovered opération(s) interrompue(s) récupérée(s) automatiquement sans perte."
        )
      }
    }
  }

  fun updateUrlInput(newUrl: String) {
    _uiState.update { it.copy(urlInput = newUrl) }
  }

  fun clearUrlAndResult() {
    _uiState.update {
      it.copy(
        urlInput = "",
        extractionResult = null,
        selectedVariantId = null,
        currentAnalyzedRecordId = null,
      )
    }
  }

  fun selectVariant(variantId: String) {
    _uiState.update { it.copy(selectedVariantId = variantId) }
  }

  fun selectDownloadPriority(priority: DownloadPriority) {
    _uiState.update { it.copy(selectedPriority = priority) }
  }

  fun setHistoryFilter(filter: HistoryFilter) {
    _uiState.update { it.copy(historyFilter = filter) }
  }

  fun setHistorySearch(query: String) {
    _uiState.update { it.copy(historySearch = query) }
  }

  fun setHistoryPlatformFilter(platform: PlatformType?) {
    _uiState.update { it.copy(historyPlatformFilter = platform) }
  }

  fun setHistoryDateFilter(dateFilter: HistoryDateFilter) {
    _uiState.update { it.copy(historyDateFilter = dateFilter) }
  }

  fun setHistoryFavoritesOnly(enabled: Boolean) {
    _uiState.update { it.copy(historyFavoritesOnly = enabled) }
  }

  fun setHistoryDuplicatesOnly(enabled: Boolean) {
    _uiState.update { it.copy(historyDuplicatesOnly = enabled) }
  }

  fun resetHistoryFilters() {
    _uiState.update {
      it.copy(
        historyFilter = HistoryFilter.ALL,
        historySearch = "",
        historyPlatformFilter = null,
        historyDateFilter = HistoryDateFilter.ALL,
        historyFavoritesOnly = false,
        historyDuplicatesOnly = false,
        selectedPlaylistId = null,
      )
    }
  }

  fun setHistoryViewMode(mode: HistoryViewMode) {
    viewModelScope.launch {
      preferencesRepository.setHistoryViewMode(mode)
    }
  }

  fun toggleFavorite(record: DownloadRecordEntity) {
    val nextValue = !record.isFavorite
    if (TemporaryPreviewContent.isPreviewId(record.id)) {
      _previewFavoriteOverrides.update { it + (record.id to nextValue) }
      postMessage(
        if (nextValue) "Ajouté aux favoris (aperçu temporaire)."
        else "Retiré des favoris (aperçu temporaire)."
      )
      return
    }
    viewModelScope.launch {
      repository.setFavorite(record.id, nextValue)
      postMessage(
        if (nextValue) "Ajouté aux favoris."
        else "Retiré des favoris."
      )
    }
  }

  fun selectPlaylistFilter(playlistId: Long?) {
    _uiState.update { it.copy(selectedPlaylistId = playlistId) }
  }

  fun updateBrowserUrl(url: String) {
    _uiState.update { it.copy(browserCurrentUrl = url, browserDetectedVariants = emptyList()) }
  }

  fun setBrowserDetectedVariants(variants: List<MediaVariant>) {
    _uiState.update { it.copy(browserDetectedVariants = variants) }
  }

  fun consumeSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun postMessage(message: String) {
    _uiState.update { it.copy(snackbarMessage = message) }
  }

  fun dismissTemporaryPreview() {
    _previewDismissed.value = true
    _uiState.update { state ->
      if (state.selectedPlaylistId != null && TemporaryPreviewContent.isPreviewId(state.selectedPlaylistId)) {
        state.copy(selectedPlaylistId = null)
      } else {
        state
      }
    }
    postMessage("Contenu d'essai temporaire masqué. Votre base Room reste intacte.")
  }

  fun restoreTemporaryPreview() {
    _previewRemovedRecordIds.value = emptySet()
    _previewRemovedPlaylistIds.value = emptySet()
    _previewFavoriteOverrides.value = emptyMap()
    _previewDismissed.value = false
    postMessage("Contenu d'essai temporaire affiché (aucune donnée enregistrée).")
  }

  fun analyzeUrl(
    rawInput: String = _uiState.value.urlInput,
    useBrowserSession: Boolean = false,
    bypassDuplicateCheck: Boolean = false,
  ) {
    val cleaned = rawInput.trim()
    if (cleaned.isEmpty()) {
      postMessage("Veuillez saisir ou coller un lien multimédia.")
      return
    }
    if (!bypassDuplicateCheck) {
      val dup = SmartLibraryAnalytics.findDuplicateForUrl(cleaned, allRecords.value)
      if (dup != null) {
        _uiState.update {
          it.copy(urlInput = cleaned, pendingDuplicateCandidate = dup)
        }
        return
      }
    }
    _uiState.update {
      it.copy(
        urlInput = cleaned,
        isAnalyzing = true,
        pendingDuplicateCandidate = null,
        extractionResult = null,
        selectedVariantId = null,
        currentAnalyzedRecordId = null,
      )
    }

    viewModelScope.launch {
      val settings = userSettings.value
      val result =
        extractionCoordinator.extract(
          ExtractionRequest(
            rawUrl = cleaned,
            useBrowserSession = useBrowserSession,
            userAgentMode = settings.userAgentMode,
          )
        )

      val defaultVariant =
        if (result is ExtractionResult.Success) {
          pickPreferredVariant(result.media.variants, settings.preferredQuality)
        } else {
          null
        }

      val analyzedId =
        if (result is ExtractionResult.Success) {
          repository.logUsageEvent(
            type = UsageEventType.LINK_ANALYZED,
            platform = result.media.platform,
            title = result.media.title,
          )
          repository.saveAnalyzedMedia(result.media, defaultVariant)
        } else {
          null
        }

      _uiState.update {
        it.copy(
          isAnalyzing = false,
          extractionResult = result,
          selectedVariantId = defaultVariant?.id,
          currentAnalyzedRecordId = analyzedId,
        )
      }

      // Preserve every non-downloadable or failed outcome in Room so links are never lost!
      when (result) {
        is ExtractionResult.RequiresAuthorization -> {
          repository.savePreservedOutcome(
            originalUrl = result.originalUrl,
            canonicalUrl = result.canonicalUrl,
            platform = result.platform,
            title = result.title ?: "Contenu nécessitant connexion",
            thumbnailUrl = result.thumbnailUrl,
            description = result.description,
            author = result.author,
            publishedAt = result.publishedAt,
            status = DownloadStatus.AUTH_REQUIRED,
            category = FailureCategory.ACCESS_RESTRICTED,
            message = result.detail,
          )
        }
        is ExtractionResult.DrmProtected -> {
          repository.savePreservedOutcome(
            originalUrl = result.originalUrl,
            canonicalUrl = result.canonicalUrl,
            platform = result.platform,
            title = result.title ?: "Contenu protégé DRM",
            thumbnailUrl = result.thumbnailUrl,
            description = result.description,
            author = result.author,
            publishedAt = result.publishedAt,
            status = DownloadStatus.DRM_BLOCKED,
            category = FailureCategory.DRM_PROTECTED,
            message = result.detail,
          )
        }
        is ExtractionResult.PrivateOrUnavailable -> {
          repository.savePreservedOutcome(
            originalUrl = result.originalUrl,
            canonicalUrl = result.canonicalUrl,
            platform = result.platform,
            title = "Contenu indisponible (${result.platform.displayName})",
            status = DownloadStatus.PRIVATE_UNAVAILABLE,
            category = FailureCategory.PRIVATE_CONTENT,
            message = result.detail,
          )
        }
        is ExtractionResult.NetworkError -> {
          repository.savePreservedOutcome(
            originalUrl = result.originalUrl,
            canonicalUrl = null,
            platform = result.platform,
            title = "Lien en attente (${result.platform.displayName})",
            status = DownloadStatus.NETWORK_ERROR,
            category = FailureCategory.NETWORK,
            message = result.detail,
          )
        }
        is ExtractionResult.TechnicalError -> {
          repository.savePreservedOutcome(
            originalUrl = result.originalUrl,
            canonicalUrl = result.canonicalUrl,
            platform = result.platform,
            title = result.title ?: "Lien conservé (${result.platform.displayName})",
            thumbnailUrl = result.thumbnailUrl,
            description = result.description,
            author = result.author,
            publishedAt = result.publishedAt,
            status = DownloadStatus.FAILED,
            category = FailureCategory.TECHNICAL,
            message = result.detail,
          )
        }
        is ExtractionResult.Success -> Unit
      }
      refreshIntegrityAndVaultState(silent = true)
    }
  }

  fun startSelectedDownload(safDestinationUri: Uri? = null) {
    val state = _uiState.value
    val result = state.extractionResult as? ExtractionResult.Success ?: return
    val variant =
      result.media.variants.firstOrNull { it.id == state.selectedVariantId }
        ?: result.media.variants.firstOrNull()
        ?: return

    val settings = userSettings.value
    downloadEngine.startDownload(
      media = result.media,
      variant = variant,
      wifiOnly = settings.wifiOnly,
      userAgentMode = settings.userAgentMode,
      existingRecordId = state.currentAnalyzedRecordId,
      safDestinationUri = safDestinationUri,
      priority = state.selectedPriority,
    )
    postMessage("Téléchargement lancé (${state.selectedPriority.label}) : ${result.media.title}")
  }

  fun startBrowserCapturedMedia(
    pageUrl: String,
    pageTitle: String?,
    variants: List<MediaVariant>,
  ) {
    val platform = UrlClassifier.detectPlatform(pageUrl)
    val cleanTitle = MetadataSanitizer.cleanTitle(pageTitle)
    val media =
      ExtractedMedia(
        originalUrl = pageUrl,
        canonicalUrl = pageUrl,
        platform = platform,
        title = cleanTitle ?: "Média capturé (${platform.displayName})",
        variants = variants,
      )
    viewModelScope.launch {
      val defaultVariant = variants.firstOrNull()
      val analyzedId = repository.saveAnalyzedMedia(media, defaultVariant)
      _uiState.update {
        it.copy(
          urlInput = pageUrl,
          extractionResult = ExtractionResult.Success(media),
          selectedVariantId = defaultVariant?.id,
          currentAnalyzedRecordId = analyzedId,
        )
      }
    }
  }

  fun retryRecord(record: DownloadRecordEntity, useBrowserSession: Boolean = false) {
    if (TemporaryPreviewContent.isPreviewId(record.id)) {
      postMessage("Élément d'essai temporaire — ajoutez un vrai lien pour télécharger.")
      return
    }
    val status = DownloadStatus.fromName(record.status)
    val canDirectDownload =
      !record.mediaUrl.isNullOrBlank() &&
        (status == DownloadStatus.PAUSED ||
          status == DownloadStatus.ANALYZED ||
          status == DownloadStatus.QUEUED ||
          status == DownloadStatus.NETWORK_ERROR ||
          status == DownloadStatus.FAILED ||
          (status == DownloadStatus.COMPLETED && record.localFileDeleted))

    if (canDirectDownload) {
      val settings = userSettings.value
      downloadEngine.retryRecord(record, settings.wifiOnly, settings.userAgentMode)
      val verb =
        when (status) {
          DownloadStatus.PAUSED -> "Reprise"
          DownloadStatus.ANALYZED -> "Lancement"
          DownloadStatus.COMPLETED -> "Re-téléchargement"
          else -> "Relance"
        }
      postMessage("$verb : ${record.title}")
    } else {
      analyzeUrl(record.originalUrl, useBrowserSession = useBrowserSession)
    }
  }

  fun pauseDownload(recordId: Long) {
    if (TemporaryPreviewContent.isPreviewId(recordId)) {
      postMessage("Action ignorée sur le contenu d'essai temporaire.")
      return
    }
    downloadEngine.pauseDownload(recordId)
    postMessage("Téléchargement mis en pause.")
  }

  fun pauseRecordsBulk(recordIds: List<Long>) {
    val realIds = recordIds.filterNot(TemporaryPreviewContent::isPreviewId)
    if (realIds.isEmpty()) {
      postMessage("Action ignorée sur le contenu d'essai temporaire.")
      return
    }
    downloadEngine.pauseDownloads(realIds)
    postMessage("${realIds.size} élément(s) mis en pause.")
  }

  fun resumeOrRetryRecordsBulk(recordIds: List<Long>, useBrowserSession: Boolean = false) {
    val realIds = recordIds.filterNot(TemporaryPreviewContent::isPreviewId)
    if (realIds.isEmpty()) {
      postMessage("Action ignorée sur le contenu d'essai temporaire.")
      return
    }
    viewModelScope.launch {
      val records = repository.getByIds(realIds)
      if (records.isEmpty()) return@launch
      val settings = userSettings.value

      val directIds = mutableListOf<Long>()
      val needsReExtract = mutableListOf<DownloadRecordEntity>()

      for (rec in records) {
        val status = DownloadStatus.fromName(rec.status)
        if (status == DownloadStatus.COMPLETED && !rec.localFileDeleted) continue
        if (!rec.mediaUrl.isNullOrBlank() &&
          status != DownloadStatus.AUTH_REQUIRED &&
          status != DownloadStatus.DRM_BLOCKED &&
          status != DownloadStatus.PRIVATE_UNAVAILABLE
        ) {
          directIds.add(rec.id)
        } else {
          needsReExtract.add(rec)
        }
      }

      if (directIds.isNotEmpty()) {
        downloadEngine.enqueueRecords(directIds, settings.wifiOnly, settings.userAgentMode)
      }

      if (needsReExtract.isNotEmpty()) {
        withContext(Dispatchers.IO) {
          for (rec in needsReExtract) {
            when (
              val res =
                extractionCoordinator.extract(
                  ExtractionRequest(
                    rawUrl = rec.originalUrl,
                    useBrowserSession = useBrowserSession,
                    userAgentMode = settings.userAgentMode,
                  )
                )
            ) {
              is ExtractionResult.Success -> {
                val variant = pickPreferredVariant(res.media.variants, settings.preferredQuality)
                if (variant != null) {
                  downloadEngine.startDownload(
                    media = res.media,
                    variant = variant,
                    wifiOnly = settings.wifiOnly,
                    userAgentMode = settings.userAgentMode,
                    existingRecordId = rec.id,
                    priority = DownloadPriority.fromLevel(rec.priority),
                  )
                }
              }
              is ExtractionResult.RequiresAuthorization -> {
                repository.savePreservedOutcome(
                  existingId = rec.id,
                  originalUrl = res.originalUrl,
                  canonicalUrl = res.canonicalUrl,
                  platform = res.platform,
                  title = res.title ?: rec.title,
                  status = DownloadStatus.AUTH_REQUIRED,
                  category = FailureCategory.ACCESS_RESTRICTED,
                  message = res.detail,
                )
              }
              is ExtractionResult.DrmProtected -> {
                repository.savePreservedOutcome(
                  existingId = rec.id,
                  originalUrl = res.originalUrl,
                  canonicalUrl = res.canonicalUrl,
                  platform = res.platform,
                  title = res.title ?: rec.title,
                  status = DownloadStatus.DRM_BLOCKED,
                  category = FailureCategory.DRM_PROTECTED,
                  message = res.detail,
                )
              }
              is ExtractionResult.PrivateOrUnavailable -> {
                repository.savePreservedOutcome(
                  existingId = rec.id,
                  originalUrl = res.originalUrl,
                  canonicalUrl = res.canonicalUrl,
                  platform = res.platform,
                  title = rec.title,
                  status = DownloadStatus.PRIVATE_UNAVAILABLE,
                  category = FailureCategory.PRIVATE_CONTENT,
                  message = res.detail,
                )
              }
              is ExtractionResult.NetworkError -> {
                repository.savePreservedOutcome(
                  existingId = rec.id,
                  originalUrl = res.originalUrl,
                  canonicalUrl = rec.canonicalUrl,
                  platform = res.platform,
                  title = rec.title,
                  status = DownloadStatus.NETWORK_ERROR,
                  category = FailureCategory.NETWORK,
                  message = res.detail,
                )
              }
              is ExtractionResult.TechnicalError -> {
                repository.savePreservedOutcome(
                  existingId = rec.id,
                  originalUrl = res.originalUrl,
                  canonicalUrl = res.canonicalUrl,
                  platform = res.platform,
                  title = res.title ?: rec.title,
                  status = DownloadStatus.FAILED,
                  category = FailureCategory.TECHNICAL,
                  message = res.detail,
                )
              }
            }
          }
        }
      }

      val totalRelanced = directIds.size + needsReExtract.size
      if (totalRelanced > 0) {
        postMessage("$totalRelanced élément(s) relancé(s) ou repris dans la file.")
      } else {
        postMessage("Aucun élément en attente ou échoué à relancer dans la sélection.")
      }
    }
  }

  fun changeRecordPriority(recordId: Long, priority: DownloadPriority) {
    if (TemporaryPreviewContent.isPreviewId(recordId)) {
      postMessage("Priorité non modifiable sur un élément d'essai temporaire.")
      return
    }
    viewModelScope.launch {
      repository.updatePriority(recordId, priority)
      downloadEngine.notifyPriorityOrOrderChanged()
      postMessage("Priorité définie sur : ${priority.label}")
    }
  }

  fun changePriorityBulk(recordIds: List<Long>, priority: DownloadPriority) {
    val realIds = recordIds.filterNot(TemporaryPreviewContent::isPreviewId)
    if (realIds.isEmpty()) {
      postMessage("Priorité non modifiable sur le contenu d'essai temporaire.")
      return
    }
    viewModelScope.launch {
      repository.updatePriorityBulk(realIds, priority)
      downloadEngine.notifyPriorityOrOrderChanged()
      postMessage("Priorité « ${priority.label} » appliquée à ${realIds.size} élément(s).")
    }
  }

  fun moveRecordStep(recordId: Long, direction: Int, visibleIds: List<Long>) {
    if (TemporaryPreviewContent.isPreviewId(recordId)) return
    viewModelScope.launch {
      val moved = repository.moveRecordStep(recordId, direction, visibleIds)
      if (moved) {
        downloadEngine.notifyPriorityOrOrderChanged()
      }
    }
  }

  fun persistCustomOrder(orderedVisibleIds: List<Long>) {
    val realIds = orderedVisibleIds.filterNot(TemporaryPreviewContent::isPreviewId)
    if (realIds.isEmpty()) return
    viewModelScope.launch {
      repository.persistCustomOrder(realIds)
      downloadEngine.notifyPriorityOrOrderChanged()
    }
  }

  fun deleteLocalFileKeepingLink(recordId: Long) {
    if (TemporaryPreviewContent.isPreviewId(recordId)) {
      postMessage("Aucun fichier local réel n'est associé à cet élément d'essai.")
      return
    }
    viewModelScope.launch {
      val resolver = getApplication<Application>().contentResolver
      repository.deleteLocalFileKeepRecord(resolver, recordId).fold(
        onSuccess = {
          refreshIntegrityAndVaultState(silent = true)
          postMessage("Fichier local supprimé. Le lien original et ses métadonnées restent conservés.")
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible de supprimer le fichier local.")
        },
      )
    }
  }

  fun verifyLocalFilesAvailability() {
    viewModelScope.launch {
      val resolver = getApplication<Application>().contentResolver
      val count = repository.verifyLocalFilesAvailability(resolver)
      if (count > 0) {
        postMessage("$count fichier(s) local(aux) absent(s) détecté(s) — liens originaux conservés.")
      }
    }
  }

  fun deleteRecordConfirmed(recordId: Long) {
    if (TemporaryPreviewContent.isPreviewId(recordId)) {
      _previewRemovedRecordIds.update { it + recordId }
      postMessage("Élément d'essai retiré (base Room intacte).")
      return
    }
    viewModelScope.launch {
      repository.deleteRecordWithUserConfirmation(recordId)
      refreshIntegrityAndVaultState(silent = true)
      postMessage("Entrée retirée de l'historique.")
    }
  }

  fun deleteRecordsConfirmedBulk(recordIds: List<Long>) {
    if (recordIds.isEmpty()) return
    val (previewIds, realIds) = recordIds.partition(TemporaryPreviewContent::isPreviewId)
    if (previewIds.isNotEmpty()) {
      _previewRemovedRecordIds.update { it + previewIds }
    }
    if (realIds.isEmpty()) {
      postMessage("${previewIds.size} élément(s) d'essai retiré(s) (base Room intacte).")
      return
    }
    viewModelScope.launch {
      repository.deleteRecordsWithUserConfirmation(realIds)
      refreshIntegrityAndVaultState(silent = true)
      postMessage("${realIds.size} entrée(s) retirée(s) de l'historique.")
    }
  }

  fun createPlaylist(
    name: String,
    initialRecordIds: List<Long> = emptyList(),
    kind: CollectionKind = CollectionKind.PLAYLIST,
    parentFolderId: Long? = null,
    categoryTag: String? = null,
    colorHex: Long = 0xFFFF9E43L,
  ) {
    viewModelScope.launch {
      repository.createPlaylist(
        name = name,
        kind = kind,
        parentFolderId = parentFolderId,
        categoryTag = categoryTag,
        colorHex = colorHex,
      ).fold(
        onSuccess = { playlistId ->
          if (initialRecordIds.isNotEmpty()) {
            repository.addRecordsToPlaylist(playlistId, initialRecordIds)
          }
          repository.createProtectedSnapshot("collection")
          refreshIntegrityAndVaultState(silent = true)
          postMessage("${kind.label} « ${name.trim()} » enregistrée et protégée.")
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible de créer la collection.")
        },
      )
    }
  }

  fun updateCollectionMetadata(
    playlistId: Long,
    name: String,
    description: String?,
    kind: CollectionKind,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
  ) {
    if (TemporaryPreviewContent.isPreviewId(playlistId)) {
      postMessage("Collection d'essai temporaire non modifiable.")
      return
    }
    viewModelScope.launch {
      repository.updateCollectionMetadata(
        playlistId = playlistId,
        name = name,
        description = description,
        kind = kind,
        parentFolderId = parentFolderId,
        categoryTag = categoryTag,
        colorHex = colorHex,
      ).fold(
        onSuccess = {
          refreshIntegrityAndVaultState(silent = true)
          postMessage("${kind.label} « ${name.trim()} » mise à jour.")
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible de modifier cette collection.")
        },
      )
    }
  }

  fun moveCollectionToFolder(playlistId: Long, targetFolderId: Long?) {
    if (TemporaryPreviewContent.isPreviewId(playlistId)) return
    viewModelScope.launch {
      repository.moveCollectionToFolder(playlistId, targetFolderId)
      postMessage("Organisation des dossiers mise à jour.")
    }
  }

  fun addRecordsToPlaylistBulk(playlistId: Long, recordIds: List<Long>) {
    val realIds = recordIds.filterNot(TemporaryPreviewContent::isPreviewId)
    if (TemporaryPreviewContent.isPreviewId(playlistId) || realIds.isEmpty()) {
      postMessage("Utilisez des liens réels pour les enregistrer dans une collection.")
      return
    }
    viewModelScope.launch {
      repository.addRecordsToPlaylist(playlistId, realIds).fold(
        onSuccess = { count ->
          refreshIntegrityAndVaultState(silent = true)
          postMessage("$count élément(s) ajouté(s) à la collection.")
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible d'ajouter à la collection.")
        },
      )
    }
  }

  fun addRecordToPlaylist(playlistId: Long, recordId: Long) {
    if (TemporaryPreviewContent.isPreviewId(playlistId) || TemporaryPreviewContent.isPreviewId(recordId)) {
      postMessage("Utilisez des liens réels pour les enregistrer dans une collection.")
      return
    }
    viewModelScope.launch {
      repository.addRecordToPlaylist(playlistId, recordId).fold(
        onSuccess = {
          refreshIntegrityAndVaultState(silent = true)
          postMessage("Élément ajouté à la collection.")
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible d'ajouter à la collection.")
        },
      )
    }
  }

  fun removeRecordFromPlaylist(playlistId: Long, recordId: Long) {
    if (TemporaryPreviewContent.isPreviewId(playlistId) || TemporaryPreviewContent.isPreviewId(recordId)) {
      postMessage("Action ignorée sur le contenu d'essai temporaire.")
      return
    }
    viewModelScope.launch {
      repository.removeRecordFromPlaylist(playlistId, recordId)
      refreshIntegrityAndVaultState(silent = true)
      postMessage("Élément retiré de la collection.")
    }
  }

  fun deletePlaylistConfirmed(playlistId: Long) {
    if (TemporaryPreviewContent.isPreviewId(playlistId)) {
      _previewRemovedPlaylistIds.update { it + playlistId }
      if (_uiState.value.selectedPlaylistId == playlistId) {
        _uiState.update { it.copy(selectedPlaylistId = null) }
      }
      postMessage("Collection d'essai retirée (base Room intacte).")
      return
    }
    viewModelScope.launch {
      if (_uiState.value.selectedPlaylistId == playlistId) {
        _uiState.update { it.copy(selectedPlaylistId = null) }
      }
      repository.deletePlaylistWithUserConfirmation(playlistId)
      refreshIntegrityAndVaultState(silent = true)
      postMessage("Collection supprimée (les téléchargements restent conservés dans l'historique).")
    }
  }

  fun suggestBackupFileName(selective: Boolean = false): String =
    repository.suggestBackupFileName(selective = selective)

  fun exportBackup(contentResolver: ContentResolver, uri: Uri) {
    exportSelectiveBackup(contentResolver, uri, SelectiveBackupOptions())
  }

  fun exportSelectiveBackup(
    contentResolver: ContentResolver,
    uri: Uri,
    options: SelectiveBackupOptions,
  ) {
    viewModelScope.launch {
      val result = repository.exportSelectiveBackupToUri(contentResolver, uri, options)
      result.fold(
        onSuccess = { count ->
          refreshIntegrityAndVaultState(silent = true)
          postMessage("Sauvegarde sélective vérifiée (SHA-256) : $count lien(s) exportés.")
        },
        onFailure = { err ->
          postMessage("Échec de l'export : ${err.localizedMessage ?: "erreur inconnue"}")
        },
      )
    }
  }

  fun inspectBackupFile(contentResolver: ContentResolver, uri: Uri, displayName: String) {
    viewModelScope.launch {
      repository.inspectBackupFromUri(contentResolver, uri, displayName).fold(
        onSuccess = { summary ->
          _uiState.update {
            it.copy(inspectedBackupSummary = summary, inspectedBackupError = null)
          }
          postMessage(
            if (summary.checksumValid) "Sauvegarde intègre (SHA-256 vérifié) : ${summary.recordCount} liens."
            else "Sauvegarde v1 sans somme SHA-256 : ${summary.recordCount} liens."
          )
        },
        onFailure = { err ->
          val msg = err.localizedMessage ?: "Fichier de sauvegarde invalide ou corrompu."
          _uiState.update {
            it.copy(inspectedBackupSummary = null, inspectedBackupError = msg)
          }
          postMessage("Vérification échouée : $msg")
        },
      )
    }
  }

  fun clearBackupInspection() {
    _uiState.update { it.copy(inspectedBackupSummary = null, inspectedBackupError = null) }
  }

  fun importBackup(contentResolver: ContentResolver, uri: Uri) {
    viewModelScope.launch {
      val result = repository.importBackupNonDestructive(contentResolver, uri)
      result.fold(
        onSuccess = { summary ->
          refreshIntegrityAndVaultState(silent = true)
          val integrityBadge = if (summary.checksumVerified) "SHA-256 vérifié" else "format v1"
          postMessage(
            "Restauration réussie ($integrityBadge) : ${summary.importedCount} lien(s), ${summary.importedPlaylists} collection(s), ${summary.skippedDuplicates} doublon(s) ignoré(s)."
          )
        },
        onFailure = { err ->
          postMessage("Restauration refusée : ${err.localizedMessage ?: "fichier invalide ou corrompu"}")
        },
      )
    }
  }

  fun createProtectedSnapshot() {
    viewModelScope.launch {
      val outcome = repository.createProtectedSnapshot(reasonTag = "manual")
      refreshIntegrityAndVaultState(silent = true)
      when (outcome) {
        is SnapshotSaveOutcome.Saved ->
          postMessage(
            "Instantané protégé enregistré (${outcome.info.recordCount} liens, ${outcome.info.playlistCount} playlists, SHA-256 ok)."
          )
        is SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup -> postMessage(outcome.reason)
        is SnapshotSaveOutcome.FailedPreservingExisting -> postMessage(outcome.reason)
      }
    }
  }

  fun restoreFromLatestVaultSnapshot() {
    viewModelScope.launch {
      repository.restoreFromLatestVaultSnapshot().fold(
        onSuccess = { summary ->
          refreshIntegrityAndVaultState(silent = true)
          postMessage(
            "Restauration depuis le coffre-fort réussie : ${summary.importedCount} lien(s), ${summary.importedPlaylists} playlist(s) restaurés."
          )
        },
        onFailure = { err ->
          postMessage(err.localizedMessage ?: "Impossible de restaurer l'instantané.")
        },
      )
    }
  }

  fun runIntegrityAudit() {
    viewModelScope.launch {
      refreshIntegrityAndVaultState(silent = false)
    }
  }

  fun verifyApkUpdate(
    uri: Uri,
    displayFileName: String,
    expectedSha256: String?,
  ) {
    _uiState.update {
      it.copy(isVerifyingApk = true, apkVerificationReport = null, apkVerificationError = null)
    }
    viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
      runCatching {
        val installed =
          apkInspector.readInstalledIdentity().getOrThrow()
        val candidate =
          apkInspector.inspectCandidateApk(uri, displayFileName).getOrThrow()
        val report = ApkUpdateVerifier.verify(installed, candidate, expectedSha256)
        if (report.allowed) {
          repository.createProtectedSnapshot("pre_apk_update")
        }
        installed to report
      }.fold(
        onSuccess = { (installed, report) ->
          _uiState.update {
            it.copy(
              installedIdentity = installed,
              isVerifyingApk = false,
              apkVerificationReport = report,
              apkVerificationError = null,
            )
          }
          refreshIntegrityAndVaultState(silent = true)
          postMessage(
            if (report.allowed) {
              "APK vérifié et conforme (signature, version et SHA-256 validés)."
            } else {
              "Mise à jour APK refusée : signature ou critères incompatibles."
            }
          )
        },
        onFailure = { err ->
          val msg = err.localizedMessage ?: "Impossible d'analyser ce fichier APK."
          _uiState.update {
            it.copy(
              isVerifyingApk = false,
              apkVerificationReport = null,
              apkVerificationError = msg,
            )
          }
          postMessage("Vérification APK refusée : $msg")
        },
      )
    }
  }

  fun saveRemoteBuildConfig(config: RemoteBuildConfig, newTokenOrNull: String?) {
    val tokenSaved = remoteUpdateOrchestrator.saveConfig(config, newTokenOrNull)
    val saved = remoteUpdateOrchestrator.loadConfig()
    _uiState.update {
      it.copy(
        remoteBuildConfig = saved,
        hasRemoteGitHubToken = remoteUpdateOrchestrator.hasToken(),
        remoteTokenHint = remoteUpdateOrchestrator.maskedTokenHint(),
      )
    }
    if (tokenSaved) {
      postMessage("Configuration GitHub Actions enregistrée (jeton chiffré via AndroidKeyStore).")
    } else {
      postMessage("Impossible de chiffrer le jeton via AndroidKeyStore : aucun jeton enregistré en clair.")
    }
  }

  fun clearRemoteGitHubToken() {
    remoteUpdateOrchestrator.clearToken()
    _uiState.update {
      it.copy(
        hasRemoteGitHubToken = false,
        remoteTokenHint = "",
        remoteConnectionStatus = null,
      )
    }
    postMessage("Jeton GitHub supprimé de l'appareil.")
  }

  fun testRemoteGitHubConnection(draftConfig: RemoteBuildConfig, draftToken: String?) {
    val tokenSaved = remoteUpdateOrchestrator.saveConfig(draftConfig, draftToken)
    val cleanConfig = remoteUpdateOrchestrator.loadConfig()
    if (!tokenSaved) {
      val msg = "Chiffrement AndroidKeyStore indisponible : jeton refusé (aucun stockage en clair)."
      _uiState.update {
        it.copy(
          remoteBuildConfig = cleanConfig,
          hasRemoteGitHubToken = remoteUpdateOrchestrator.hasToken(),
          remoteTokenHint = remoteUpdateOrchestrator.maskedTokenHint(),
          isTestingRemoteConnection = false,
          remoteConnectionStatus = msg,
        )
      }
      postMessage(msg)
      return
    }
    _uiState.update {
      it.copy(
        remoteBuildConfig = cleanConfig,
        hasRemoteGitHubToken = remoteUpdateOrchestrator.hasToken(),
        remoteTokenHint = remoteUpdateOrchestrator.maskedTokenHint(),
        isTestingRemoteConnection = true,
        remoteConnectionStatus = "Test de connexion GitHub…",
      )
    }
    viewModelScope.launch {
      remoteUpdateOrchestrator.testConnection(cleanConfig).fold(
        onSuccess = { repoSummary ->
          val msg = "Connexion GitHub vérifiée : $repoSummary"
          _uiState.update {
            it.copy(isTestingRemoteConnection = false, remoteConnectionStatus = msg)
          }
          postMessage(msg)
        },
        onFailure = { err ->
          val msg = err.localizedMessage ?: "Connexion GitHub refusée."
          _uiState.update {
            it.copy(isTestingRemoteConnection = false, remoteConnectionStatus = msg)
          }
          postMessage(msg)
        },
      )
    }
  }

  fun inspectProjectZipForRemoteUpdate(uri: Uri, displayFileName: String) {
    _uiState.update {
      it.copy(
        remoteUpdateState =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.INSPECTING_ZIP,
            statusMessage = "Vérification de l'archive $displayFileName…",
          )
      )
    }
    viewModelScope.launch {
      val resultState = remoteUpdateOrchestrator.inspectSelectedZip(uri, displayFileName)
      _uiState.update { it.copy(remoteUpdateState = resultState) }
      postMessage(resultState.statusMessage)
    }
  }

  fun startRemoteBuildAndVerify(draftConfig: RemoteBuildConfig, draftToken: String?) {
    if (_uiState.value.remoteUpdateState.stage.isBusy) return
    val tokenSaved = remoteUpdateOrchestrator.saveConfig(draftConfig, draftToken)
    val cleanConfig = remoteUpdateOrchestrator.loadConfig()
    _uiState.update {
      it.copy(
        remoteBuildConfig = cleanConfig,
        hasRemoteGitHubToken = remoteUpdateOrchestrator.hasToken(),
        remoteTokenHint = remoteUpdateOrchestrator.maskedTokenHint(),
      )
    }
    if (!tokenSaved) {
      postMessage("Chiffrement AndroidKeyStore indisponible : impossible de sauvegarder le jeton GitHub en sécurité.")
      return
    }
    activeRemoteBuildJob =
      viewModelScope.launch {
        val finalState =
          remoteUpdateOrchestrator.executeRemoteBuildAndVerify(cleanConfig) { progress ->
            _uiState.update { it.copy(remoteUpdateState = progress) }
          }
        _uiState.update { it.copy(remoteUpdateState = finalState) }
        refreshIntegrityAndVaultState(silent = true)
        postMessage(finalState.statusMessage)
      }
  }

  fun cancelRemoteBuild() {
    activeRemoteBuildJob?.cancel()
    activeRemoteBuildJob = null
    _uiState.update { state ->
      state.copy(
        remoteUpdateState =
          state.remoteUpdateState.copy(
            stage = RemoteUpdateStage.FAILED_PRESERVED,
            statusMessage = "Compilation distante annulée.",
            errorMessage =
              "L'ancienne version installée et toutes vos données restent intactes.",
          )
      )
    }
    postMessage("Compilation distante annulée — version actuelle conservée.")
  }

  fun installVerifiedRemoteApk(context: Context) {
    val state = _uiState.value.remoteUpdateState
    val report = state.verificationReport
    launchVerifiedApkInstaller(
      context = context,
      path = state.verifiedApkPath,
      allowed = report?.allowed == true,
      expectedFileSha256 = report?.candidateFileSha256,
      expectedCertSha256 = report?.candidateCertSha256,
    )
  }

  fun checkOtaUpdate() {
    if (_uiState.value.otaUpdateState.stage.isBusy) return
    val currentConfig = _uiState.value.remoteBuildConfig
    _uiState.update {
      it.copy(
        otaUpdateState =
          it.otaUpdateState.copy(
            stage = OtaStage.CHECKING_MANIFEST,
            statusMessage = "Consultation du manifeste JSON OTA…",
            errorMessage = null,
          )
      )
    }
    activeOtaJob =
      viewModelScope.launch {
        val resultState = otaUpdateManager.checkForUpdates(currentConfig)
        _uiState.update { it.copy(otaUpdateState = resultState) }
        runDiagnosticsSnapshot(silent = true)
        postMessage(resultState.statusMessage)
      }
  }

  fun downloadAndVerifyOtaUpdate() {
    val state = _uiState.value.otaUpdateState
    val manifest = state.manifest ?: return
    if (state.stage.isBusy) return
    val currentConfig = _uiState.value.remoteBuildConfig

    activeOtaJob =
      viewModelScope.launch {
        val finalState =
          otaUpdateManager.downloadAndVerifyOtaApk(currentConfig, manifest) { progress ->
            _uiState.update { it.copy(otaUpdateState = progress) }
          }
        _uiState.update { it.copy(otaUpdateState = finalState) }
        refreshIntegrityAndVaultState(silent = true)
        postMessage(finalState.statusMessage)
      }
  }

  fun cancelOtaUpdate() {
    activeOtaJob?.cancel()
    activeOtaJob = null
    _uiState.update { state ->
      state.copy(
        otaUpdateState =
          state.otaUpdateState.copy(
            stage = OtaStage.FAILED_PRESERVED,
            statusMessage = "Vérification OTA annulée.",
            errorMessage = "Version actuelle et données conservées.",
          )
      )
    }
  }

  fun installVerifiedOtaApk(context: Context) {
    val state = _uiState.value.otaUpdateState
    val report = state.verificationReport
    launchVerifiedApkInstaller(
      context = context,
      path = state.verifiedApkPath,
      allowed = report?.allowed == true,
      expectedFileSha256 = report?.candidateFileSha256,
      expectedCertSha256 = report?.candidateCertSha256,
    )
  }

  private fun launchVerifiedApkInstaller(
    context: Context,
    path: String?,
    allowed: Boolean,
    expectedFileSha256: String?,
    expectedCertSha256: String?,
  ) {
    if (path.isNullOrBlank() || !allowed || expectedFileSha256.isNullOrBlank()) {
      postMessage("Aucun APK vérifié disponible pour l'installation.")
      return
    }
    AndroidApkInstaller.prepareInstallAction(
      context = context,
      apkFile = File(path),
      apkInspector = apkInspector,
      expectedFileSha256 = expectedFileSha256,
      expectedCertSha256 = expectedCertSha256,
    ).fold(
      onSuccess = { action ->
        when (action) {
          is ApkInstallAction.NeedsUnknownSourcesPermission -> {
            runCatching { context.startActivity(action.settingsIntent) }
            postMessage(action.message)
          }
          is ApkInstallAction.ReadyToLaunchInstaller -> {
            runCatching { context.startActivity(action.installIntent) }
              .onSuccess {
                postMessage("Installateur Android lancé (données existantes conservées).")
              }
              .onFailure { err ->
                postMessage(
                  "Impossible d'ouvrir l'installateur Android : ${err.localizedMessage ?: "erreur système"}"
                )
              }
          }
        }
      },
      onFailure = { err ->
        postMessage(err.localizedMessage ?: "Fichier APK vérifié introuvable.")
      },
    )
  }

  private suspend fun refreshIntegrityAndVaultState(silent: Boolean) {
    val report =
      repository.runIntegrityAudit(
        contentResolver = getApplication<Application>().contentResolver,
        recoveredInterruptedCount = _uiState.value.recoveredInterruptedCount,
      )
    val snapshots = repository.listVaultSnapshots()
    _uiState.update { it.copy(integrityReport = report, vaultSnapshots = snapshots) }
    if (!silent) {
      val statusText =
        if (report.sqliteIntegrityOk) {
          "Contrôle d'intégrité réussi : SQLite OK (${report.totalRecords} liens, ${report.playlistCount} playlists, ${report.validSnapshotCount} instantané(s) valides)."
        } else {
          "Alerte intégrité SQLite : ${report.sqliteIntegrityDetail}."
        }
      postMessage(statusText)
    }
  }

  fun runFullDiagnostics(silent: Boolean = false) {
    if (_uiState.value.isRunningDiagnostics) return
    _uiState.update { it.copy(isRunningDiagnostics = true) }
    viewModelScope.launch {
      runDiagnosticsSnapshot(silent = silent)
    }
  }

  private suspend fun runDiagnosticsSnapshot(silent: Boolean) {
    runCatching {
      val state = _uiState.value
      val settings = userSettings.value
      val report =
        diagnosticsEngine.runFullDiagnostics(
          settings = settings,
          remoteConfig = state.remoteBuildConfig,
          hasGitHubToken = state.hasRemoteGitHubToken,
          otaState = state.otaUpdateState,
          playbackSnapshot = playbackSnapshot.value,
          recoveredInterruptedCount = state.recoveredInterruptedCount,
          lastCacheCleanupMessage = state.lastCacheCleanupMessage,
          lastIndexRepairMessage = state.lastIndexRepairMessage,
        )
      val snapshots = repository.listVaultSnapshots()
      report to snapshots
    }.fold(
      onSuccess = { (report, snapshots) ->
        _uiState.update {
          it.copy(
            diagnosticReport = report,
            vaultSnapshots = snapshots,
            isRunningDiagnostics = false,
          )
        }
        if (!silent) {
          postMessage(
            "Vérification complète terminée : ${report.overallStatus.label} (${report.downloadStats.totalLinks} liens)."
          )
        }
      },
      onFailure = { err ->
        _uiState.update { it.copy(isRunningDiagnostics = false) }
        if (!silent) {
          postMessage(err.localizedMessage ?: "Impossible de finaliser le diagnostic système.")
        }
      },
    )
  }

  fun runSafeCacheCleanup() {
    if (_uiState.value.isCleaningCache) return
    _uiState.update { it.copy(isCleaningCache = true) }
    viewModelScope.launch {
      val state = _uiState.value
      val protectedPaths =
        setOfNotNull(
          state.remoteUpdateState.verifiedApkPath,
          state.otaUpdateState.verifiedApkPath,
        )
      val outcome = vaultManager.safeCleanCaches(protectedPaths)
      _uiState.update {
        it.copy(
          isCleaningCache = false,
          lastCacheCleanupMessage = outcome.message,
        )
      }
      runDiagnosticsSnapshot(silent = true)
      postMessage(outcome.message)
    }
  }

  fun verifyBackupsMaintenance() {
    if (_uiState.value.isVerifyingBackups) return
    _uiState.update { it.copy(isVerifyingBackups = true) }
    viewModelScope.launch {
      val totalRecords = database.downloadRecordDao().getAllRecordsSnapshot().size
      val totalPlaylists = database.playlistDao().getAllPlaylistsSnapshot().size
      val summary = vaultManager.verifyAllBackups(totalRecords, totalPlaylists)
      _uiState.update { it.copy(isVerifyingBackups = false) }
      runDiagnosticsSnapshot(silent = true)
      postMessage("Sauvegardes (${summary.status.label}) : ${summary.detail}")
    }
  }

  fun repairIndexesWithoutDataLoss() {
    if (_uiState.value.isRepairingIndexes) return
    _uiState.update { it.copy(isRepairingIndexes = true) }
    viewModelScope.launch {
      repository.repairIndexesWithoutDataLoss().fold(
        onSuccess = { outcome ->
          _uiState.update {
            it.copy(
              isRepairingIndexes = false,
              lastIndexRepairMessage = outcome.message,
            )
          }
          refreshIntegrityAndVaultState(silent = true)
          runDiagnosticsSnapshot(silent = true)
          postMessage(outcome.message)
        },
        onFailure = { err ->
          val msg =
            "Réparation annulée sans perte de données : ${err.localizedMessage ?: "erreur SQLite"}"
          _uiState.update {
            it.copy(
              isRepairingIndexes = false,
              lastIndexRepairMessage = msg,
            )
          }
          postMessage(msg)
        },
      )
    }
  }

  fun suggestDiagnosticReportFileName(): String = diagnosticsEngine.suggestDiagnosticFileName()

  fun buildDiagnosticReportJsonOrNull(): String? {
    val report = _uiState.value.diagnosticReport ?: return null
    return diagnosticsEngine.exportReportToJson(report)
  }

  fun exportDiagnosticReport(contentResolver: ContentResolver, uri: Uri) {
    viewModelScope.launch {
      val currentReport =
        _uiState.value.diagnosticReport
          ?: run {
            runDiagnosticsSnapshot(silent = true)
            _uiState.value.diagnosticReport
          }
      if (currentReport == null) {
        postMessage("Impossible de générer le rapport de diagnostic.")
        return@launch
      }
      diagnosticsEngine.exportReportToUri(contentResolver, uri, currentReport).fold(
        onSuccess = { bytesLen ->
          postMessage(
            "Rapport de diagnostic exporté sans données sensibles ($bytesLen caractères JSON)."
          )
        },
        onFailure = { err ->
          postMessage(
            "Échec de l'export du rapport : ${err.localizedMessage ?: "erreur d'écriture"}"
          )
        },
      )
    }
  }

  fun setPreferredQuality(quality: PreferredQuality) {
    viewModelScope.launch { preferencesRepository.setPreferredQuality(quality) }
  }

  fun setWifiOnly(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setWifiOnly(enabled) }
  }

  fun setAutoClipboardDetect(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAutoClipboardDetect(enabled) }
  }

  fun setUserAgentMode(mode: UserAgentMode) {
    viewModelScope.launch { preferencesRepository.setUserAgentMode(mode) }
  }

  fun setDarkTheme(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setDarkTheme(enabled) }
  }

  fun setThemeMode(mode: AppThemeMode) {
    viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
  }

  fun cycleThemeMode() {
    val next = userSettings.value.themeMode.nextCycled()
    viewModelScope.launch { preferencesRepository.setThemeMode(next) }
  }

  fun confirmAnalyzeDuplicateAnyway() {
    val url = _uiState.value.urlInput
    _uiState.update { it.copy(pendingDuplicateCandidate = null) }
    analyzeUrl(rawInput = url, useBrowserSession = false, bypassDuplicateCheck = true)
  }

  fun dismissDuplicatePrompt() {
    _uiState.update { it.copy(pendingDuplicateCandidate = null) }
  }

  fun setAutoResumeOnReconnect(enabled: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setAutoResumeOnReconnect(enabled)
      if (enabled) {
        autoResumeEligibleDownloads(manualTrigger = false)
      }
    }
  }

  fun setMinFreeStorageMb(mb: Int) {
    viewModelScope.launch { preferencesRepository.setMinFreeStorageMb(mb) }
  }

  fun setDataSaverEnabled(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setDataSaverEnabled(enabled) }
  }

  fun setMonthlyDataLimitMb(mb: Int) {
    viewModelScope.launch { preferencesRepository.setMonthlyDataLimitMb(mb) }
  }

  fun autoResumeEligibleDownloads(manualTrigger: Boolean = true) {
    viewModelScope.launch {
      val settings = preferencesRepository.getCurrentSettingsSnapshot()
      if (!manualTrigger && !settings.autoResumeOnReconnect) return@launch
      val status = downloadEngine.getRuntimeStatus(settings.wifiOnly)
      if (!status.isNetworkAvailable) {
        if (manualTrigger) postMessage("Aucun réseau actif pour la reprise automatique.")
        return@launch
      }
      if (settings.wifiOnly && !status.isOnWifi) {
        if (manualTrigger) postMessage("Reprise différée : Wi-Fi uniquement activé.")
        return@launch
      }
      val resumable = repository.getResumableInterruptedOrPausedRecords()
      if (resumable.isEmpty()) {
        if (manualTrigger) postMessage("Aucun téléchargement en pause ou interrompu à reprendre.")
        return@launch
      }
      downloadEngine.enqueueRecords(resumable.map { it.id }, settings.wifiOnly, settings.userAgentMode)
      postMessage("Reprise automatique lancée pour ${resumable.size} téléchargement(s).")
    }
  }

  fun setScheduledBackupFrequency(frequency: BackupScheduleFrequency) {
    viewModelScope.launch {
      preferencesRepository.setScheduledBackupFrequency(frequency)
      postMessage("Sauvegarde programmée : ${frequency.label}")
    }
  }

  fun runScheduledBackupNow() {
    if (_uiState.value.isRunningScheduledBackup) return
    _uiState.update { it.copy(isRunningScheduledBackup = true) }
    viewModelScope.launch {
      val outcome = repository.runScheduledBackupIfDue(force = true)
      _uiState.update { it.copy(isRunningScheduledBackup = false) }
      refreshIntegrityAndVaultState(silent = true)
      runDiagnosticsSnapshot(silent = true)
      when (outcome) {
        is SnapshotSaveOutcome.Saved ->
          postMessage("Sauvegarde programmée exécutée (${outcome.info.recordCount} liens, SHA-256 vérifié).")
        is SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup -> postMessage(outcome.reason)
        is SnapshotSaveOutcome.FailedPreservingExisting -> postMessage(outcome.reason)
        null -> postMessage("Sauvegarde programmée indisponible.")
      }
    }
  }

  fun updateEqualizerConfig(config: AudioEqualizerConfig) {
    val clean = config.normalized()
    playbackController.setEqualizerConfig(clean)
    viewModelScope.launch { preferencesRepository.setEqualizerConfig(clean) }
  }

  fun selectEqualizerPreset(preset: EqualizerPreset) {
    val updated = userSettings.value.equalizerConfig.withPreset(preset)
    updateEqualizerConfig(updated)
  }

  fun resetEqualizer() {
    updateEqualizerConfig(AudioEqualizerConfig())
    postMessage("Égaliseur réinitialisé (neutre).")
  }

  fun playRecord(record: DownloadRecordEntity): Boolean {
    if (TemporaryPreviewContent.isPreviewId(record.id)) {
      postMessage("Aperçu d'essai temporaire — téléchargez un vrai média pour lancer le lecteur.")
      return false
    }
    val settings = userSettings.value
    val request =
      PlaybackLaunchRequest.fromRecord(
        record = record,
        fallbackSpeed = settings.defaultPlaybackSpeed,
      )
    if (request == null) {
      postMessage("Aucun fichier local ou flux lisible disponible pour cet élément.")
      return false
    }
    PlaybackStateBridge.update {
      it.copy(
        keepScreenOn = settings.keepScreenOnDuringVideo,
        equalizerConfig = settings.equalizerConfig,
      )
    }
    playbackController.playRequest(
      request = request,
      subtitlesEnabled = settings.subtitlesEnabled,
    )
    playbackController.setEqualizerConfig(settings.equalizerConfig)
    viewModelScope.launch {
      repository.logUsageEvent(
        type = UsageEventType.PLAYBACK_SESSION,
        platform = PlatformType.fromName(record.platform),
        title = record.title,
        durationMs = record.lastDurationMs.coerceAtLeast(0L),
      )
    }
    return true
  }

  fun togglePlayPause() = playbackController.togglePlayPause()

  fun seekPlaybackTo(positionMs: Long) = playbackController.seekTo(positionMs)

  fun seekPlaybackBy(deltaMs: Long) = playbackController.seekBy(deltaMs)

  fun restartPlaybackFromBeginning() = playbackController.restartFromBeginning()

  fun stopPlayback() {
    playbackController.stopPlayback()
    postMessage("Lecture arrêtée.")
  }

  fun setPlaybackSpeed(speed: Float) {
    playbackController.setPlaybackSpeed(speed)
    viewModelScope.launch { preferencesRepository.setDefaultPlaybackSpeed(speed) }
  }

  fun setSleepTimer(option: SleepTimerOption) {
    playbackController.setSleepTimer(option)
    val msg =
      if (option == SleepTimerOption.OFF) "Minuteur désactivé."
      else "Minuteur réglé sur : ${option.label}"
    postMessage(msg)
  }

  fun toggleKeepScreenOn() {
    val next = !playbackSnapshot.value.keepScreenOn
    PlaybackStateBridge.update { it.copy(keepScreenOn = next) }
    viewModelScope.launch { preferencesRepository.setKeepScreenOnDuringVideo(next) }
  }

  fun setSubtitlesEnabled(enabled: Boolean) {
    playbackController.setSubtitlesEnabled(enabled)
    viewModelScope.launch { preferencesRepository.setSubtitlesEnabled(enabled) }
  }

  fun selectSubtitleTrack(option: SubtitleTrackOption?) {
    playbackController.selectSubtitleTrack(option)
    viewModelScope.launch { preferencesRepository.setSubtitlesEnabled(option != null) }
  }

  fun attachExternalSubtitle(subtitleUri: Uri) {
    val snap = playbackSnapshot.value
    val activeId = snap.activeRecordId ?: return
    val uriStr = subtitleUri.toString()
    viewModelScope.launch {
      runCatching {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
          subtitleUri,
          android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
      }
      repository.updateExternalSubtitleUri(activeId, uriStr)
      val rec = repository.getById(activeId)
      val req =
        rec?.let { PlaybackLaunchRequest.fromRecord(it, snap.playbackSpeed) }
          ?: PlaybackLaunchRequest(
            recordId = activeId,
            mediaUri = snap.mediaUri ?: return@launch,
            title = snap.title,
            author = snap.author,
            artworkUri = snap.artworkUri,
            resumePositionMs = snap.positionMs,
            durationMs = snap.durationMs,
            speed = snap.playbackSpeed,
            externalSubtitleUri = uriStr,
          )
      playbackController.attachExternalSubtitle(req, uriStr)
      postMessage("Sous-titres externes chargés.")
    }
  }

  fun cycleVideoAspectPreset() {
    val all = VideoAspectPreset.entries
    val current = playbackSnapshot.value.aspectPreset
    val next = all[(all.indexOf(current) + 1) % all.size]
    PlaybackStateBridge.update { it.copy(aspectPreset = next) }
  }

  fun cycleManualRotationMode() {
    val all = ManualRotationMode.entries
    val current = playbackSnapshot.value.rotationMode
    val next = all[(all.indexOf(current) + 1) % all.size]
    PlaybackStateBridge.update { it.copy(rotationMode = next) }
  }

  override fun onCleared() {
    downloadEngine.stopConnectivityMonitor()
    playbackController.release()
    super.onCleared()
  }

  private fun pickPreferredVariant(
    variants: List<MediaVariant>,
    preferredQuality: PreferredQuality,
  ): MediaVariant? {
    if (variants.isEmpty()) return null
    return when (preferredQuality) {
      PreferredQuality.AUDIO_ONLY ->
        variants.firstOrNull { it.isAudioOnly } ?: variants.first()
      PreferredQuality.BALANCED_720P ->
        variants.firstOrNull { it.quality.contains("720") }
          ?: variants.firstOrNull { !it.isAudioOnly }
          ?: variants.first()
      PreferredQuality.HIGHEST ->
        variants.firstOrNull { !it.isAudioOnly } ?: variants.first()
    }
  }
}
