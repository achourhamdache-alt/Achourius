package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.diagnostics.MaintenanceDiagnosticsEngine
import com.example.data.diagnostics.MaintenanceStatus
import com.example.data.download.DownloadEngine
import com.example.data.local.AchouriusDatabase
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.CandidateApkMetadata
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.PlaylistItemEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.data.update.OtaReleaseManifest
import com.example.data.update.OtaStage
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.model.DownloadStatus
import com.example.player.PlaybackUiSnapshot
import com.example.ui.components.MaintenanceDiagnosticsCard
import com.example.ui.theme.AchouriusTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MaintenanceDiagnosticsTest {

  @get:Rule val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var database: AchouriusDatabase
  private lateinit var vaultManager: DataVaultManager
  private lateinit var repository: DownloadRepository
  private lateinit var downloadEngine: DownloadEngine
  private lateinit var engine: MaintenanceDiagnosticsEngine

  private val fakeReleaseCert =
    "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    database =
      Room.inMemoryDatabaseBuilder(context, AchouriusDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    vaultManager = DataVaultManager(context)
    repository =
      DownloadRepository(
        dao = database.downloadRecordDao(),
        playlistDao = database.playlistDao(),
        database = database,
        vaultManager = vaultManager,
        preferencesRepository = UserPreferencesRepository(context),
      )
    downloadEngine = DownloadEngine(context, repository)
    val fakeInspector =
      object : ApkArchiveInspector {
        override fun readInstalledIdentity(): Result<InstalledAppIdentity> =
          Result.success(
            InstalledAppIdentity(
              packageName = context.packageName,
              versionCode = 1L,
              versionName = "1.0.0",
              androidSdkInt = 35,
              signingCertSha256List = listOf(fakeReleaseCert),
              pinnedKeySha256 = fakeReleaseCert,
            )
          )

        override fun inspectCandidateApk(
          sourceUri: Uri,
          displayFileName: String,
        ): Result<CandidateApkMetadata> = Result.failure(UnsupportedOperationException())
      }
    engine =
      MaintenanceDiagnosticsEngine(
        context = context,
        database = database,
        repository = repository,
        vaultManager = vaultManager,
        downloadEngine = downloadEngine,
        apkInspector = fakeInspector,
      )
  }

  @After
  fun tearDown() {
    database.close()
    File(context.filesDir, "achourius_vault").deleteRecursively()
  }

  @Test
  fun `full diagnostics populates all 11 subsystems with accurate statuses`() = runTest {
    val dao = database.downloadRecordDao()
    dao.insertRecord(
      DownloadRecordEntity(
        originalUrl = "https://example.com/v1",
        title = "Vidéo prête",
        platform = "YouTube",
        status = DownloadStatus.ANALYZED.name,
        sortOrder = 0L,
      )
    )
    dao.insertRecord(
      DownloadRecordEntity(
        originalUrl = "https://example.com/v2",
        title = "Vidéo échouée",
        platform = "Vimeo",
        status = DownloadStatus.FAILED.name,
        sortOrder = 1L,
      )
    )
    repository.createProtectedSnapshot("test_diag")

    val otaState =
      OtaUpdateState(
        stage = OtaStage.UP_TO_DATE,
        manifest =
          OtaReleaseManifest(
            version = "1.0.0",
            buildNumber = 1L,
            releaseDate = "2026-12-14T10:00:00Z",
            releaseNotes = "Version stable",
            downloadUrl = "https://github.com/achourius/app/releases/download/v1.0.0/app.apk",
            sha256 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
          ),
        statusMessage = "À jour",
      )

    val report =
      engine.runFullDiagnostics(
        settings = UserSettings(),
        remoteConfig = RemoteBuildConfig(owner = "achourius", repo = "downloader"),
        hasGitHubToken = true,
        otaState = otaState,
        playbackSnapshot = PlaybackUiSnapshot(title = "Audio test", playbackSpeed = 1.25f),
        recoveredInterruptedCount = 0,
      )

    assertEquals(MaintenanceStatus.OPERATIONAL, report.roomSection.status)
    assertEquals(2, report.downloadStats.totalLinks)
    assertEquals(1, report.downloadStats.analyzedCount)
    assertEquals(1, report.downloadStats.failedPreservedCount)
    assertEquals(MaintenanceStatus.WARNING, report.linksSection.status)
    assertEquals(MaintenanceStatus.OPERATIONAL, report.backupsSummary.status)
    assertTrue(report.backupsSummary.validJsonSnapshots >= 1)
    assertTrue(report.installedVersionSection.summary.contains("1.0.0"))
    assertTrue(report.latestVersionSection.summary.contains("1.0.0"))
    assertEquals(MaintenanceStatus.OPERATIONAL, report.otaSection.status)
    assertTrue(report.permissions.isNotEmpty())
  }

  @Test
  fun `safe cache cleanup removes only temporary cache and preserves vault backups and downloads`() =
    runTest {
      val dao = database.downloadRecordDao()
      dao.insertRecord(
        DownloadRecordEntity(
          originalUrl = "https://example.com/keep",
          title = "Lien conservé",
          platform = "YouTube",
          status = DownloadStatus.COMPLETED.name,
        )
      )
      repository.createProtectedSnapshot("keep_snapshot")

      // Disposable temporary files in cacheDir
      val tempDir = File(context.cacheDir, "temp_extracts").apply { mkdirs() }
      val disposableFile = File(tempDir, "chunk_123.tmp").apply { writeText("0123456789") }

      // Protected verified APK staged inside cacheDir
      val verifiedStagedDir = File(context.cacheDir, "verified_updates").apply { mkdirs() }
      val protectedStagedApk =
        File(verifiedStagedDir, "achourius-release.apk").apply { writeText("SIGNED_APK") }

      // Protected downloaded media directory under filesDir
      val downloadsDir = File(context.filesDir, "AchouriusDownloader").apply { mkdirs() }
      val downloadedVideo = File(downloadsDir, "video.mp4").apply { writeText("VIDEO_BYTES") }

      val outcome =
        vaultManager.safeCleanCaches(protectedPaths = setOf(protectedStagedApk.canonicalPath))

      assertFalse(disposableFile.exists())
      assertTrue(protectedStagedApk.exists())
      assertTrue(downloadedVideo.exists())
      assertTrue(outcome.preservedVaultAndHistory)
      assertTrue(outcome.filesDeleted >= 1)
      assertTrue(outcome.bytesFreed >= 10L)
      assertTrue(vaultManager.listSnapshots().isNotEmpty())
      assertEquals(1, dao.getAllRecordsSnapshot().size)

      protectedStagedApk.delete()
      downloadedVideo.delete()
    }

  @Test
  fun `verifyAllBackups detects corrupted snapshot as ISSUE_DETECTED without deleting any backup`() =
    runTest {
      val dao = database.downloadRecordDao()
      dao.insertRecord(
        DownloadRecordEntity(
          originalUrl = "https://example.com/safe",
          title = "Sauvegarde saine",
          platform = "YouTube",
          status = DownloadStatus.ANALYZED.name,
        )
      )
      repository.createProtectedSnapshot("healthy")

      // Add a tampered snapshot file inside achourius_vault/snapshots
      val snapshotsDir = File(File(context.filesDir, "achourius_vault"), "snapshots")
      val tamperedFile =
        File(snapshotsDir, "snapshot_tampered.json").apply {
          writeText("""{"formatVersion":2,"checksumSha256":"deadbeef","records":[]}""")
        }

      val summary = vaultManager.verifyAllBackups(currentTotalRecords = 1, currentPlaylistsCount = 0)
      assertEquals(MaintenanceStatus.ISSUE_DETECTED, summary.status)
      assertEquals(1, summary.validJsonSnapshots)
      assertEquals(1, summary.corruptedJsonSnapshots)
      // Must NEVER delete backup files during verification
      assertTrue(tamperedFile.exists())
      assertEquals(2, vaultManager.listSnapshots().size)
    }

  @Test
  fun `repairIndexesWithoutDataLoss normalizes fragmented order and preserves all records and playlists`() =
    runTest {
      val dao = database.downloadRecordDao()
      val pDao = database.playlistDao()

      val id1 =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.com/a",
            title = "Premier",
            platform = "YouTube",
            status = DownloadStatus.ANALYZED.name,
            sortOrder = 99L,
          )
        )
      val id2 =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.com/b",
            title = "Deuxième",
            platform = "YouTube",
            status = DownloadStatus.FAILED.name,
            sortOrder = 250L,
          )
        )
      val id3 =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.com/c",
            title = "Troisième",
            platform = "Vimeo",
            status = DownloadStatus.COMPLETED.name,
            sortOrder = 900L,
          )
        )

      val playlistId = repository.createPlaylist("Favoris").getOrThrow()
      pDao.insertPlaylistItem(
        PlaylistItemEntity(playlistId = playlistId, recordId = id1, position = 7)
      )
      pDao.insertPlaylistItem(
        PlaylistItemEntity(playlistId = playlistId, recordId = id3, position = 42)
      )

      val outcome = repository.repairIndexesWithoutDataLoss().getOrThrow()

      assertEquals(MaintenanceStatus.OPERATIONAL, outcome.status)
      assertEquals(3, outcome.recordsBefore)
      assertEquals(3, outcome.recordsAfter)
      assertEquals(1, outcome.playlistsBefore)
      assertEquals(1, outcome.playlistsAfter)
      assertTrue(outcome.reindexExecuted)
      assertTrue(outcome.integrityAfterOk)
      assertTrue(outcome.preRepairSnapshotCreated)
      assertEquals(2, outcome.playlistItemsNormalized)

      val repairedRecords = dao.observeAllRecords().first()
      assertEquals(listOf(id1, id2, id3), repairedRecords.map { it.id })
      assertEquals(listOf(0L, 1L, 2L), repairedRecords.map { it.sortOrder })

      val repairedItems = pDao.getAllPlaylistItemsSnapshot().sortedBy { it.position }
      assertEquals(listOf(0, 1), repairedItems.map { it.position })
      assertEquals(listOf(id1, id3), repairedItems.map { it.recordId })
    }

  @Test
  fun `export diagnostic report writes valid sanitized JSON without secrets`() = runTest {
    val report =
      engine.runFullDiagnostics(
        settings = UserSettings(),
        remoteConfig = RemoteBuildConfig(owner = "achourius", repo = "downloader"),
        hasGitHubToken = true,
        otaState = OtaUpdateState(),
        playbackSnapshot = PlaybackUiSnapshot(),
        recoveredInterruptedCount = 0,
      )

    val jsonText = engine.exportReportToJson(report)
    assertFalse(jsonText.contains("ghp_"))
    assertFalse(jsonText.contains("KEYSTORE_PASSWORD"))

    val parsed = JSONObject(jsonText)
    assertEquals("Achourius Downloader", parsed.getString("app"))
    assertTrue(parsed.has("overallStatus"))
    val sections = parsed.getJSONArray("sections")
    assertEquals(10, sections.length())

    val destFile = File(context.cacheDir, engine.suggestDiagnosticFileName())
    val destUri = Uri.fromFile(destFile)
    val bytesLen = engine.exportReportToUri(context.contentResolver, destUri, report).getOrThrow()
    assertTrue(bytesLen > 100)
    assertTrue(destFile.exists())
    destFile.delete()
  }

  @Test
  fun `MaintenanceDiagnosticsCard renders all statuses and triggers maintenance actions`() =
    runTest {
      val report =
        engine.runFullDiagnostics(
          settings = UserSettings(),
          remoteConfig = RemoteBuildConfig(owner = "achourius", repo = "downloader"),
          hasGitHubToken = false,
          otaState = OtaUpdateState(stage = OtaStage.UPDATE_AVAILABLE),
          playbackSnapshot = PlaybackUiSnapshot(),
          recoveredInterruptedCount = 0,
        )

      var checkClicks = 0
      var cleanClicks = 0
      var backupCheckClicks = 0
      var repairClicks = 0

      composeRule.setContent {
        AchouriusTheme {
          Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            MaintenanceDiagnosticsCard(
              report = report,
              isRunningDiagnostics = false,
              isCleaningCache = false,
              isVerifyingBackups = false,
              isRepairingIndexes = false,
              lastCacheCleanupMessage = null,
              lastIndexRepairMessage = null,
              suggestReportFileName = { "diag.json" },
              buildReportJsonOrNull = { "{}" },
              onRunFullCheck = { checkClicks++ },
              onRunSafeCacheCleanup = { cleanClicks++ },
              onVerifyBackups = { backupCheckClicks++ },
              onRepairIndexesWithoutDataLoss = { repairClicks++ },
              onExportReport = {},
              onShowMessage = {},
            )
          }
        }
      }

      composeRule.onNodeWithTag("maintenance_center_card").assertIsDisplayed()
      composeRule.onNodeWithTag("overall_diagnostic_status_badge").assertIsDisplayed()
      assertTrue(
        composeRule
          .onAllNodesWithText(MaintenanceStatus.OPERATIONAL.label, substring = true)
          .fetchSemanticsNodes()
          .isNotEmpty()
      )
      assertTrue(
        composeRule
          .onAllNodesWithText(MaintenanceStatus.WARNING.label, substring = true)
          .fetchSemanticsNodes()
          .isNotEmpty()
      )

      composeRule.onNodeWithTag("diag_row_room").assertExists()
      composeRule.onNodeWithTag("diag_row_links").assertExists()
      composeRule.onNodeWithTag("diag_row_backups").assertExists()
      composeRule.onNodeWithTag("diag_row_storage").assertExists()
      composeRule.onNodeWithTag("diag_row_installed_version").assertExists()
      composeRule.onNodeWithTag("diag_row_latest_version").assertExists()
      composeRule.onNodeWithTag("diag_row_ota").assertExists()
      composeRule.onNodeWithTag("diag_row_engine").assertExists()
      composeRule.onNodeWithTag("diag_row_player").assertExists()
      composeRule.onNodeWithTag("diag_row_permissions").assertExists()

      composeRule.onNodeWithTag("maintenance_full_check_button").performScrollTo().performClick()
      composeRule.onNodeWithTag("maintenance_clean_cache_button").performScrollTo().performClick()
      composeRule.onNodeWithTag("maintenance_verify_backups_button").performScrollTo().performClick()
      composeRule.onNodeWithTag("maintenance_repair_indexes_button").performScrollTo().performClick()
      composeRule.onNodeWithTag("maintenance_export_report_button").assertExists()
      composeRule.onNodeWithText("Garantie zéro perte", substring = true).assertExists()

      assertEquals(1, checkClicks)
      assertEquals(1, cleanClicks)
      assertEquals(1, backupCheckClicks)
      assertEquals(1, repairClicks)
    }
}
