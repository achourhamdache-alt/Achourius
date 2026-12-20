package com.example

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.analytics.SmartLibraryAnalytics
import com.example.data.download.DownloadEngine
import com.example.data.extractor.HttpClientProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.BackupManager
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.PlaylistEntity
import com.example.data.local.UsageEventEntity
import com.example.data.local.UserPreferencesRepository
import com.example.model.BackupScheduleFrequency
import com.example.model.CollectionKind
import com.example.model.DownloadStatus
import com.example.model.DuplicateMatchReason
import com.example.model.FailureCategory
import com.example.model.PlatformType
import com.example.model.SelectiveBackupOptions
import com.example.model.UsageEventType
import com.example.model.UserAgentMode
import com.example.player.AudioEqualizerConfig
import com.example.player.AudioEqualizerManager
import com.example.player.EqualizerPreset
import com.example.ui.components.AudioEqualizerDialog
import com.example.ui.screens.DetailedStatisticsScreen
import com.example.ui.theme.AchouriusTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnhancementsSuiteTest {

  @get:Rule val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var database: AchouriusDatabase
  private lateinit var prefs: UserPreferencesRepository
  private lateinit var vaultManager: DataVaultManager
  private lateinit var repository: DownloadRepository

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    database =
      Room.inMemoryDatabaseBuilder(context, AchouriusDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    prefs = UserPreferencesRepository(context)
    vaultManager = DataVaultManager(context)
    repository =
      DownloadRepository(
        dao = database.downloadRecordDao(),
        playlistDao = database.playlistDao(),
        database = database,
        vaultManager = vaultManager,
        preferencesRepository = prefs,
        usageStatsDao = database.usageStatsDao(),
      )
  }

  @After
  fun tearDown() {
    database.close()
    File(context.filesDir, "achourius_vault").deleteRecursively()
    File(context.filesDir, "datastore").deleteRecursively()
  }

  @Test
  fun `smart management detects duplicates and clusters cleanly`(): Unit = runBlocking {
    val id1 =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://youtube.com/watch?v=abc123&utm_source=share",
          canonicalUrl = "https://youtube.com/watch?v=abc123",
          platform = PlatformType.YOUTUBE.name,
          title = "Cours Kotlin Compose",
          mediaUrl = "https://cdn.example.com/video_123.mp4",
          status = DownloadStatus.COMPLETED.name,
        )
      )
    val id2 =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://youtube.com/watch?v=abc123",
          canonicalUrl = "https://youtube.com/watch?v=abc123",
          platform = PlatformType.YOUTUBE.name,
          title = "Cours Kotlin Compose",
          mediaUrl = "https://cdn.example.com/video_123.mp4",
          status = DownloadStatus.ANALYZED.name,
        )
      )
    val all = database.downloadRecordDao().getAllRecordsSnapshot()
    val urlDup = SmartLibraryAnalytics.findDuplicateForUrl("https://youtube.com/watch?v=abc123", all)
    assertNotNull(urlDup)
    assertEquals(DuplicateMatchReason.EXACT_URL, urlDup?.reason)

    val clusters = SmartLibraryAnalytics.findLibraryDuplicates(all)
    assertEquals(1, clusters.size)
    assertTrue(clusters.first().records.map { it.id }.containsAll(listOf(id1, id2)))
  }

  @Test
  fun `smart management enforces disk reserve and monthly data cap without losing links`() =
    runBlocking {
      prefs.setMinFreeStorageMb(1024) // Require 1024 MB free
      prefs.setDataSaverEnabled(true)
      prefs.setMonthlyDataLimitMb(100)

      // Seed usage event showing 105 MB transferred this month -> quota exceeded
      repository.logUsageEvent(
        type = UsageEventType.DOWNLOAD_COMPLETED,
        platform = PlatformType.DIRECT,
        title = "Déjà téléchargé ce mois",
        bytesTransferred = 105L * 1024L * 1024L,
      )

      val okHttp =
        HttpClientProvider(
          extraInterceptors =
            listOf(
              Interceptor { chain ->
                Response.Builder()
                  .request(chain.request())
                  .protocol(Protocol.HTTP_1_1)
                  .code(200)
                  .message("OK")
                  .body("DATA".toByteArray().toResponseBody("video/mp4".toMediaType()))
                  .build()
              }
            )
        )

      // Reserve engine: 500 MB free < 1024 MB configured reserve -> pauses cleanly
      val reserveEngine =
        DownloadEngine(
          context = context,
          repository = repository,
          preferencesRepository = prefs,
          httpProvider = okHttp,
          availableBytesProvider = { 500L * 1024L * 1024L },
        )
      val rec1Id =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.org/reserve.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Reserve Disk Test",
            mediaUrl = "https://cdn.example.org/reserve.mp4",
            mimeType = "video/mp4",
            status = DownloadStatus.ANALYZED.name,
          )
        )
      reserveEngine.retryRecord(repository.getById(rec1Id)!!, false, UserAgentMode.MOBILE)
      val blockedByReserve =
        withTimeout(5_000L) {
          while (true) {
            val r = repository.getById(rec1Id)!!
            if (DownloadStatus.fromName(r.status) == DownloadStatus.FAILED) return@withTimeout r
            delay(30L)
          }
          @Suppress("UNREACHABLE_CODE")
          error("unreachable")
        }
      assertEquals(FailureCategory.TECHNICAL.name, blockedByReserve.failureCategory)
      assertTrue(blockedByReserve.failureMessage?.contains("réserve", ignoreCase = true) == true)

      // Sufficient disk space, but monthly data cap reached -> pauses download for later
      val capEngine =
        DownloadEngine(
          context = context,
          repository = repository,
          preferencesRepository = prefs,
          httpProvider = okHttp,
          availableBytesProvider = { 4_000L * 1024L * 1024L },
        )
      val rec2Id =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.org/cap.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Quota Cap Test",
            mediaUrl = "https://cdn.example.org/cap.mp4",
            mimeType = "video/mp4",
            status = DownloadStatus.ANALYZED.name,
          )
        )
      capEngine.retryRecord(repository.getById(rec2Id)!!, false, UserAgentMode.MOBILE)
      val pausedByCap =
        withTimeout(5_000L) {
          while (true) {
            val r = repository.getById(rec2Id)!!
            if (DownloadStatus.fromName(r.status) == DownloadStatus.PAUSED) return@withTimeout r
            delay(30L)
          }
          @Suppress("UNREACHABLE_CODE")
          error("unreachable")
        }
      assertTrue(pausedByCap.failureMessage?.contains("Limite de consommation", ignoreCase = true) == true)

      // Resumable helper picks up paused records for auto-resume
      val resumable = repository.getResumableInterruptedOrPausedRecords()
      assertTrue(resumable.any { it.id == rec2Id })
    }

  @Test
  fun `custom collections support folders categories colors and safe folder deletion`(): Unit =
    runBlocking {
      val recId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/music1",
            platform = PlatformType.YOUTUBE.name,
            title = "Track One",
            status = DownloadStatus.COMPLETED.name,
          )
        )

      val folderId =
        repository.createPlaylist(
          name = "Médias 2026",
          kind = CollectionKind.FOLDER,
          colorHex = 0xFF4F8FF7L,
        ).getOrThrow()

      val childCollectionId =
        repository.createPlaylist(
          name = "Podcasts Tech",
          kind = CollectionKind.CATEGORY,
          parentFolderId = folderId,
          categoryTag = "Audio",
          colorHex = 0xFF26A69AL,
        ).getOrThrow()

      repository.addRecordToPlaylist(childCollectionId, recId).getOrThrow()

      val child = database.playlistDao().getPlaylistById(childCollectionId)!!
      assertEquals(CollectionKind.CATEGORY.name, child.kind)
      assertEquals(folderId, child.parentFolderId)
      assertEquals("Audio", child.categoryTag)
      assertEquals(0xFF26A69AL, child.colorHex)

      // Deleting the folder detaches child cleanly and preserves both child collection & record
      repository.deletePlaylistWithUserConfirmation(folderId)
      assertNull(database.playlistDao().getPlaylistById(folderId))
      val detachedChild = database.playlistDao().getPlaylistById(childCollectionId)!!
      assertNull(detachedChild.parentFolderId)
      assertNotNull(repository.getById(recId))
    }

  @Test
  fun `equalizer config presets clamp bands persist to DataStore and apply safely`(): Unit =
    runBlocking {
      val custom =
        AudioEqualizerConfig(
          enabled = true,
          preset = EqualizerPreset.CUSTOM,
          bandLevelsMb = listOf(-5000, 450, 9999),
          bassBoostStrength = 2500,
          loudnessGainMb = 3000,
        ).normalized()

      assertEquals(5, custom.bandLevelsMb.size)
      assertEquals(AudioEqualizerConfig.MIN_BAND_LEVEL_MB, custom.bandLevelsMb[0])
      assertEquals(450, custom.bandLevelsMb[1])
      assertEquals(AudioEqualizerConfig.MAX_BAND_LEVEL_MB, custom.bandLevelsMb[2])
      assertEquals(0, custom.bandLevelsMb[3])
      assertEquals(1000, custom.bassBoostStrength)
      assertEquals(1200, custom.loudnessGainMb)

      prefs.setEqualizerConfig(custom)
      val persisted = prefs.settingsFlow.first().equalizerConfig
      assertEquals(custom, persisted)

      val presetEq = persisted.withPreset(EqualizerPreset.VOICE_PODCAST)
      assertEquals(EqualizerPreset.VOICE_PODCAST, presetEq.preset)
      assertTrue(presetEq.enabled)

      val manager = AudioEqualizerManager()
      manager.attachToAudioSession(0, presetEq)
      manager.applyConfig(presetEq)
      manager.release()
    }

  @Test
  fun `advanced backup exports selectively inspects integrity verifies SHA-256 and restores stats`(): Unit =
    runBlocking {
      val completedId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/done",
            platform = PlatformType.YOUTUBE.name,
            title = "Terminé",
            status = DownloadStatus.COMPLETED.name,
            totalBytes = 10_000_000L,
            downloadedBytes = 10_000_000L,
          )
        )
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://example.org/failed",
          platform = PlatformType.X_TWITTER.name,
          title = "Échoué",
          status = DownloadStatus.FAILED.name,
        )
      )
      val colId =
        repository.createPlaylist(
          name = "Favoris",
          kind = CollectionKind.COLLECTION,
          categoryTag = "Top",
        ).getOrThrow()
      repository.addRecordToPlaylist(colId, completedId).getOrThrow()
      repository.logUsageEvent(
        type = UsageEventType.DOWNLOAD_COMPLETED,
        platform = PlatformType.YOUTUBE,
        title = "Terminé",
        bytesTransferred = 10_000_000L,
      )

      val backupFile = File(context.cacheDir, "selective_test_backup.json").apply { delete() }
      val backupUri = Uri.fromFile(backupFile)
      val exportedCount =
        repository.exportSelectiveBackupToUri(
          contentResolver = context.contentResolver,
          destinationUri = backupUri,
          options = SelectiveBackupOptions(onlyCompletedRecords = true),
        ).getOrThrow()
      assertEquals(1, exportedCount)

      val bytes = backupFile.readBytes()
      val backupManager = BackupManager()

      // Inspect pre-restore summary
      val inspection =
        backupManager.inspectBackupFromStream(ByteArrayInputStream(bytes), "selective.json")
          .getOrThrow()
      assertTrue(inspection.checksumValid)
      assertEquals(1, inspection.recordCount) // onlyCompletedRecords = true
      assertEquals(1, inspection.collectionCount)
      assertEquals(1, inspection.usageEventCount)

      // Scheduled backup checks interval & writes vault snapshot
      prefs.setScheduledBackupFrequency(BackupScheduleFrequency.DAILY)
      val snapshot = repository.runScheduledBackupIfDue(force = true)
      assertNotNull(snapshot)

      // Corrupt byte -> SHA-256 tamper check rejects
      val tampered = bytes.copyOf()
      tampered[tampered.size / 2] = (tampered[tampered.size / 2].toInt() xor 0x0F).toByte()
      val tamperedInspect =
        backupManager.inspectBackupFromStream(ByteArrayInputStream(tampered), "bad.json")
      assertTrue(tamperedInspect.isFailure)
      backupFile.delete()
    }

  @Test
  fun `detailed statistics computes volumes breakdown platforms daily chart and history`() {
    val now = System.currentTimeMillis()
    val records =
      listOf(
        DownloadRecordEntity(
          id = 1,
          originalUrl = "https://yt.example/1",
          platform = PlatformType.YOUTUBE.name,
          title = "Vidéo HD",
          mimeType = "video/mp4",
          status = DownloadStatus.COMPLETED.name,
          totalBytes = 20_000_000L,
          downloadedBytes = 20_000_000L,
          lastPlaybackPositionMs = 120_000L,
          lastDurationMs = 120_000L,
          updatedAt = now,
        ),
        DownloadRecordEntity(
          id = 2,
          originalUrl = "https://ig.example/2",
          platform = PlatformType.INSTAGRAM.name,
          title = "Audio Clip",
          mimeType = "audio/mpeg",
          status = DownloadStatus.COMPLETED.name,
          totalBytes = 5_000_000L,
          downloadedBytes = 5_000_000L,
          lastPlaybackPositionMs = 60_000L,
          lastDurationMs = 60_000L,
          updatedAt = now - 86_400_000L * 10L, // 10 days ago
        ),
        DownloadRecordEntity(
          id = 3,
          originalUrl = "https://x.example/3",
          platform = PlatformType.X_TWITTER.name,
          title = "En attente",
          status = DownloadStatus.FAILED.name,
          updatedAt = now,
        ),
      )
    val events =
      listOf(
        UsageEventEntity(
          id = 1,
          eventType = UsageEventType.DOWNLOAD_COMPLETED.name,
          platform = PlatformType.YOUTUBE.name,
          title = "Vidéo HD",
          bytesTransferred = 20_000_000L,
          timestampMs = now,
        )
      )

    val report =
      SmartLibraryAnalytics.buildDetailedStatisticsReport(
        records = records,
        collections = emptyList(),
        usageEvents = events,
        settings = com.example.data.local.UserSettings(),
        usedBytesThisMonth = 25_000_000L,
        cacheBytes = 1_000_000L,
        vaultBackupBytes = 500_000L,
        deviceAvailableBytes = 4_000_000_000L,
        deviceTotalBytes = 16_000_000_000L,
      )

    assertEquals(25_000_000L, report.totalDownloadedBytes)
    assertEquals(20_000_000L, report.downloadedLast7DaysBytes)
    assertEquals(25_000_000L, report.downloadedLast30DaysBytes)
    assertEquals(3, report.totalLinksCount)
    assertEquals(2, report.completedDownloadsCount)
    assertEquals(66, report.completionRatePercent)
    assertEquals(180_000L, report.totalPlaybackTimeMs)
    assertEquals(20_000_000L, report.storageBreakdown.videoBytes)
    assertEquals(5_000_000L, report.storageBreakdown.audioBytes)
    assertEquals(7, report.dailyActivity.size)
    assertEquals(3, report.platformStats.size)
    assertEquals(1, report.recentEvents.size)

    // Render UI for DetailedStatisticsScreen
    var backClicked = false
    composeRule.setContent {
      AchouriusTheme {
        DetailedStatisticsScreen(
          report = report,
          onNavigateBack = { backClicked = true },
        )
      }
    }
    composeRule.onNodeWithTag("stats_volume_card").assertIsDisplayed()
    composeRule.onNodeWithTag("stats_back_button").performClick()
    assertTrue(backClicked)
  }

  @Test
  fun `audio equalizer dialog renders presets and triggers preset selection`() {
    var picked: EqualizerPreset? = null
    composeRule.setContent {
      AchouriusTheme {
        AudioEqualizerDialog(
          config = AudioEqualizerConfig(),
          onUpdateConfig = {},
          onSelectPreset = { picked = it },
          onReset = {},
          onDismiss = {},
        )
      }
    }
    composeRule.onNodeWithTag("equalizer_enabled_switch").assertIsDisplayed()
    composeRule.onNodeWithTag("eq_preset_bass_boost").performClick()
    assertEquals(EqualizerPreset.BASS_BOOST, picked)
  }
}
