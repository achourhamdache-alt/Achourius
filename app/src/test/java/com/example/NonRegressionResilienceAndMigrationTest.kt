package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MimeTypes
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.diagnostics.MaintenanceDiagnosticsEngine
import com.example.data.diagnostics.MaintenanceStatus
import com.example.data.diagnostics.StorageDiagnosticInfo
import com.example.data.download.DownloadEngine
import com.example.data.extractor.ExtractionCoordinator
import com.example.data.extractor.ExtractionRequest
import com.example.data.extractor.HttpClientProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.UserPreferencesRepository
import com.example.model.DownloadStatus
import com.example.model.ExtractedMedia
import com.example.model.ExtractionResult
import com.example.model.FailureCategory
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.UserAgentMode
import com.example.player.AchouriusPlaybackService
import com.example.player.PlaybackLaunchRequest
import com.example.player.PlaybackStateBridge
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NonRegressionResilienceAndMigrationTest {

  private lateinit var context: Context
  private lateinit var database: AchouriusDatabase
  private lateinit var vaultManager: DataVaultManager
  private lateinit var repository: DownloadRepository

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
  }

  @After
  fun tearDown() {
    database.close()
    File(context.filesDir, "achourius_vault").deleteRecursively()
    context.getDatabasePath(AchouriusDatabase.DB_NAME).delete()
    File("${context.getDatabasePath(AchouriusDatabase.DB_NAME).absolutePath}-wal").delete()
    File("${context.getDatabasePath(AchouriusDatabase.DB_NAME).absolutePath}-shm").delete()
    context.getSharedPreferences("achourius_vault_meta", Context.MODE_PRIVATE).edit().clear().commit()
    PlaybackStateBridge.reset()
  }

  private suspend fun awaitRecordStatus(
    recordId: Long,
    expected: DownloadStatus,
    timeoutMs: Long = 6_000L,
  ): DownloadRecordEntity {
    return withTimeout(timeoutMs) {
      while (true) {
        val current = repository.getById(recordId)
        if (current != null && DownloadStatus.fromName(current.status) == expected) {
          return@withTimeout current
        }
        delay(40L)
      }
      @Suppress("UNREACHABLE_CODE")
      error("Unreachable")
    }
  }

  @Test
  fun `network interruption during extraction and download preserves links and succeeds on retry`(): Unit =
    runBlocking {
      val failNetwork = AtomicBoolean(true)
      val payloadBytes = "VIDEO_PAYLOAD_NON_REGRESSION_OK".toByteArray()

      val switchingClient =
        HttpClientProvider(
          extraInterceptors =
            listOf(
              Interceptor { chain ->
                if (failNetwork.get()) {
                  throw SocketTimeoutException("Simulated network drop")
                }
                Response.Builder()
                  .request(chain.request())
                  .protocol(Protocol.HTTP_1_1)
                  .code(200)
                  .message("OK")
                  .body(payloadBytes.toResponseBody("video/mp4".toMediaType()))
                  .build()
              }
            )
        )

      // 1. Extraction failure due to network loss
      val coordinator = ExtractionCoordinator(httpProvider = switchingClient)
      val extractRes =
        coordinator.extract(ExtractionRequest("https://cdn.example.org/watch?v=99", false, UserAgentMode.MOBILE))
      // Direct stream or HTML fetch network error preserves originalUrl cleanly
      if (extractRes is ExtractionResult.NetworkError) {
        assertEquals("https://cdn.example.org/watch?v=99", extractRes.originalUrl)
      }

      // 2. DownloadEngine network interruption -> saves NETWORK_ERROR while keeping URL and metadata
      val engine = DownloadEngine(context = context, repository = repository, httpProvider = switchingClient)
      val outFile = File(context.cacheDir, "saf_network_retry_test.mp4").apply { createNewFile() }
      val safUri = Uri.fromFile(outFile)

      val existingId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.org/watch?v=99",
            canonicalUrl = "https://cdn.example.org/media/clip.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Test Interruption Réseau",
            mediaUrl = "https://cdn.example.org/media/clip.mp4",
            mimeType = "video/mp4",
            status = DownloadStatus.ANALYZED.name,
            localFileName = "clip.mp4",
          )
        )

      engine.startDownload(
        media =
          ExtractedMedia(
            originalUrl = "https://cdn.example.org/watch?v=99",
            canonicalUrl = "https://cdn.example.org/media/clip.mp4",
            platform = PlatformType.DIRECT,
            title = "Test Interruption Réseau",
            variants =
              listOf(
                MediaVariant(
                  id = "v1",
                  label = "1080p MP4",
                  quality = "1080p",
                  url = "https://cdn.example.org/media/clip.mp4",
                  mimeType = "video/mp4",
                  extension = "mp4",
                )
              ),
          ),
        variant =
          MediaVariant(
            id = "v1",
            label = "1080p MP4",
            quality = "1080p",
            url = "https://cdn.example.org/media/clip.mp4",
            mimeType = "video/mp4",
            extension = "mp4",
          ),
        wifiOnly = false,
        userAgentMode = UserAgentMode.MOBILE,
        existingRecordId = existingId,
        safDestinationUri = safUri,
      )

      val failedRecord = awaitRecordStatus(existingId, DownloadStatus.NETWORK_ERROR)
      assertEquals("https://cdn.example.org/watch?v=99", failedRecord.originalUrl)
      assertEquals(FailureCategory.NETWORK.name, failedRecord.failureCategory)
      assertTrue(failedRecord.failureMessage?.contains("réseau", ignoreCase = true) == true)

      // 3. Network recovers -> retry succeeds cleanly with full payload
      failNetwork.set(false)
      val app = ApplicationProvider.getApplicationContext<Application>()
      Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

      engine.startDownload(
        media =
          ExtractedMedia(
            originalUrl = "https://cdn.example.org/watch?v=99",
            canonicalUrl = "https://cdn.example.org/media/clip.mp4",
            platform = PlatformType.DIRECT,
            title = "Test Interruption Réseau",
            variants = emptyList(),
          ),
        variant =
          MediaVariant(
            id = "v1",
            label = "1080p MP4",
            quality = "1080p",
            url = "https://cdn.example.org/media/clip.mp4",
            mimeType = "video/mp4",
            extension = "mp4",
          ),
        wifiOnly = false,
        userAgentMode = UserAgentMode.MOBILE,
        existingRecordId = existingId,
        safDestinationUri = safUri,
      )

      val completed = awaitRecordStatus(existingId, DownloadStatus.COMPLETED)
      assertEquals(payloadBytes.size.toLong(), completed.totalBytes)
      assertEquals(payloadBytes.toList(), outFile.readBytes().toList())

      // 4. Completion notification posted cleanly when permission is granted
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val shadowNm = Shadows.shadowOf(nm)
      withTimeout(2_000L) {
        while (shadowNm.allNotifications.isEmpty()) {
          Shadows.shadowOf(Looper.getMainLooper()).idle()
          delay(25L)
        }
      }
      assertTrue(shadowNm.allNotifications.isNotEmpty())
      outFile.delete()
    }

  @Test
  fun `low storage and ENOSPC abort cleanly without corrupting history playlists or backups`(): Unit =
    runBlocking {
      // Seed protected data + snapshot
      val keepId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/keep_me",
            platform = PlatformType.YOUTUBE.name,
            title = "Historique Protégé",
            status = DownloadStatus.COMPLETED.name,
          )
        )
      val playlistId = repository.createPlaylist("À garder").getOrThrow()
      repository.addRecordToPlaylist(playlistId, keepId).getOrThrow()
      repository.createProtectedSnapshot("before_low_space")

      // Subcase A: Insufficient pre-write free space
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
                  .body(ByteArray(2048).toResponseBody("video/mp4".toMediaType()))
                  .build()
              }
            )
        )
      val lowSpaceEngine =
        DownloadEngine(
          context = context,
          repository = repository,
          httpProvider = okHttp,
          availableBytesProvider = { 64L * 1024L }, // Only 64 KB free -> fails pre-check (< 512 KB)
        )

      val lowSpaceRecordId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.org/huge.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Gros Fichier",
            mediaUrl = "https://cdn.example.org/huge.mp4",
            mimeType = "video/mp4",
            status = DownloadStatus.ANALYZED.name,
          )
        )
      lowSpaceEngine.retryRecord(repository.getById(lowSpaceRecordId)!!, false, UserAgentMode.MOBILE)

      val failedPrecheck = awaitRecordStatus(lowSpaceRecordId, DownloadStatus.FAILED)
      assertEquals(FailureCategory.TECHNICAL.name, failedPrecheck.failureCategory)
      assertTrue(failedPrecheck.failureMessage?.contains("Espace", ignoreCase = true) == true)

      // Subcase B: ENOSPC thrown mid-transfer -> categorized as storage failure, not network
      val enospcHttp =
        HttpClientProvider(
          extraInterceptors =
            listOf(
              Interceptor { _ ->
                throw IOException("write failed: ENOSPC (No space left on device)")
              }
            )
        )
      val enospcEngine =
        DownloadEngine(
          context = context,
          repository = repository,
          httpProvider = enospcHttp,
          availableBytesProvider = { 2L * 1024L * 1024L * 1024L },
        )
      val enospcId =
        repository.insertOrCreateRecord(
          DownloadRecordEntity(
            originalUrl = "https://cdn.example.org/enospc.mp4",
            platform = PlatformType.DIRECT.name,
            title = "Disque plein ENOSPC",
            mediaUrl = "https://cdn.example.org/enospc.mp4",
            mimeType = "video/mp4",
            status = DownloadStatus.ANALYZED.name,
          )
        )
      enospcEngine.retryRecord(repository.getById(enospcId)!!, false, UserAgentMode.MOBILE)

      val failedEnospc = awaitRecordStatus(enospcId, DownloadStatus.FAILED)
      assertTrue(failedEnospc.failureMessage?.contains("Espace de stockage insuffisant", ignoreCase = true) == true)

      // Subcase C: Diagnostics storage evaluator catches 0 bytes available properly
      assertEquals(
        MaintenanceStatus.ISSUE_DETECTED,
        MaintenanceDiagnosticsEngine.evaluateStorageStatus(
          StorageDiagnosticInfo(availableBytes = 0L, totalBytes = 1_000_000_000L, cacheBytes = 0L, vaultBytes = 0L, stagedUpdateBytes = 0L)
        ),
      )
      assertEquals(
        MaintenanceStatus.WARNING,
        MaintenanceDiagnosticsEngine.evaluateStorageStatus(
          StorageDiagnosticInfo(availableBytes = 250L * 1024L * 1024L, totalBytes = 1_000_000_000L, cacheBytes = 0L, vaultBytes = 0L, stagedUpdateBytes = 0L)
        ),
      )
      assertEquals(
        MaintenanceStatus.OPERATIONAL,
        MaintenanceDiagnosticsEngine.evaluateStorageStatus(
          StorageDiagnosticInfo(availableBytes = 2_000_000_000L, totalBytes = 4_000_000_000L, cacheBytes = 0L, vaultBytes = 0L, stagedUpdateBytes = 0L)
        ),
      )

      // Existing data, playlist, and snapshots remain 100% preserved
      assertNotNull(repository.getById(keepId))
      assertEquals(1, database.playlistDao().getAllPlaylistsSnapshot().size)
      assertTrue(vaultManager.listSnapshots().any { it.checksumValid })
    }

  @Test
  fun `brutal crash recovery restores interrupted tasks and purges temp files preserving backups`(): Unit =
    runBlocking {
      val dao = database.downloadRecordDao()
      val dlId =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/interrupted1",
            platform = PlatformType.YOUTUBE.name,
            title = "Crash en cours",
            mediaUrl = "https://cdn.example.org/stream1.mp4",
            status = DownloadStatus.DOWNLOADING.name,
            progressPercent = 47,
            downloadedBytes = 470_000L,
            totalBytes = 1_000_000L,
          )
        )
      val qId =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/interrupted2",
            platform = PlatformType.FACEBOOK.name,
            title = "Crash file d'attente",
            mediaUrl = "https://cdn.example.org/stream2.mp4",
            status = DownloadStatus.QUEUED.name,
          )
        )
      val analyzingId =
        dao.insertRecord(
          DownloadRecordEntity(
            originalUrl = "https://example.org/interrupted3",
            platform = PlatformType.X_TWITTER.name,
            title = "Crash analyse",
            mediaUrl = null,
            status = DownloadStatus.ANALYZING.name,
          )
        )

      repository.createProtectedSnapshot("valid_before_crash")

      // Simulate abandoned .tmp files left behind by brutal SIGKILL
      val vaultDir = File(context.filesDir, "achourius_vault")
      val tmpSnap =
        File(File(vaultDir, "snapshots").apply { mkdirs() }, "abandoned.json.tmp").apply {
          writeText("{partial")
        }
      val tmpPre =
        File(File(vaultDir, "pre_update").apply { mkdirs() }, "abandoned.db.tmp").apply {
          writeText("partial")
        }

      val preflight = vaultManager.prepareAndVerifyBeforeDatabaseOpen()
      assertTrue(preflight.migrationSafeToProceed)
      assertFalse(tmpSnap.exists())
      assertFalse(tmpPre.exists())
      assertTrue(vaultManager.listSnapshots().any { it.checksumValid })

      val recoveredCount = repository.recoverInterruptedOperations()
      assertEquals(3, recoveredCount)

      val dlAfter = repository.getById(dlId)!!
      assertEquals(DownloadStatus.PAUSED.name, dlAfter.status)
      assertEquals(47, dlAfter.progressPercent)
      assertEquals(470_000L, dlAfter.downloadedBytes)

      val qAfter = repository.getById(qId)!!
      assertEquals(DownloadStatus.PAUSED.name, qAfter.status)

      val analyzingAfter = repository.getById(analyzingId)!!
      assertEquals(DownloadStatus.NETWORK_ERROR.name, analyzingAfter.status)
      assertEquals("https://example.org/interrupted3", analyzingAfter.originalUrl)
    }

  @Test
  fun `migrates real legacy SQLite databases v1 to v6 into v7 with pre-update backup and zero loss`() {
    for (legacyVersion in 1..6) {
      val dbFile = context.getDatabasePath(AchouriusDatabase.DB_NAME)
      dbFile.parentFile?.mkdirs()
      dbFile.delete()
      File("${dbFile.absolutePath}-wal").delete()
      File("${dbFile.absolutePath}-shm").delete()
      File(context.filesDir, "achourius_vault").deleteRecursively()

      // Build authentic legacy SQLite database matching exact historical schema
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sql ->
        sql.execSQL(
          buildString {
            append(
              """
              CREATE TABLE IF NOT EXISTS `download_records` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `originalUrl` TEXT NOT NULL,
                `canonicalUrl` TEXT,
                `platform` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `author` TEXT,
                `thumbnailUrl` TEXT,
                `mediaUrl` TEXT,
                `qualityLabel` TEXT,
                `mimeType` TEXT,
                `status` TEXT NOT NULL,
                `failureCategory` TEXT,
                `failureMessage` TEXT,
                `localContentUri` TEXT,
                `localFileName` TEXT,
                `downloadedBytes` INTEGER NOT NULL DEFAULT 0,
                `totalBytes` INTEGER NOT NULL DEFAULT -1,
                `progressPercent` INTEGER NOT NULL DEFAULT 0,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
              """.trimIndent()
            )
            if (legacyVersion >= 3) {
              append(", `description` TEXT, `publishedAt` TEXT")
            }
            if (legacyVersion >= 4) {
              append(", `priority` INTEGER NOT NULL DEFAULT 1, `sortOrder` INTEGER NOT NULL DEFAULT 0, `localFileDeleted` INTEGER NOT NULL DEFAULT 0")
            }
            if (legacyVersion >= 5) {
              append(", `lastPlaybackPositionMs` INTEGER NOT NULL DEFAULT 0, `lastDurationMs` INTEGER NOT NULL DEFAULT 0, `lastPlaybackSpeed` REAL NOT NULL DEFAULT 1.0, `externalSubtitleUri` TEXT")
            }
            append(")")
          }
        )
        sql.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_download_records_originalUrl` ON `download_records` (`originalUrl`)"
        )
        sql.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_download_records_status` ON `download_records` (`status`)"
        )
        sql.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_download_records_updatedAt` ON `download_records` (`updatedAt`)"
        )
        if (legacyVersion >= 4) {
          sql.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_download_records_sortOrder` ON `download_records` (`sortOrder`)"
          )
        }
        sql.execSQL(
          "INSERT INTO download_records (originalUrl, platform, title, status, createdAt, updatedAt) VALUES ('https://legacy.example.com/v$legacyVersion', 'YOUTUBE', 'Legacy Item v$legacyVersion', 'COMPLETED', 1000, 2000)"
        )

        if (legacyVersion >= 2) {
          sql.execSQL(
            buildString {
              append(
                """
                CREATE TABLE IF NOT EXISTS `playlists` (
                  `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                  `name` TEXT NOT NULL,
                  `description` TEXT,
                  `createdAt` INTEGER NOT NULL,
                  `updatedAt` INTEGER NOT NULL
                """.trimIndent()
              )
              if (legacyVersion >= 6) {
                append(", `kind` TEXT NOT NULL DEFAULT 'PLAYLIST', `parentFolderId` INTEGER, `categoryTag` TEXT, `colorHex` INTEGER NOT NULL DEFAULT 4294942275")
              }
              append(")")
            }
          )
          sql.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_playlists_name` ON `playlists` (`name`)")
          sql.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `playlist_items` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `playlistId` INTEGER NOT NULL,
              `recordId` INTEGER NOT NULL,
              `position` INTEGER NOT NULL,
              `addedAt` INTEGER NOT NULL,
              FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
              FOREIGN KEY(`recordId`) REFERENCES `download_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
          )
          sql.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_playlist_items_playlistId_recordId` ON `playlist_items` (`playlistId`, `recordId`)"
          )
          sql.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_playlist_items_recordId` ON `playlist_items` (`recordId`)"
          )
          sql.execSQL(
            "INSERT INTO playlists (name, createdAt, updatedAt) VALUES ('Playlist Legacy v$legacyVersion', 1000, 2000)"
          )
          sql.execSQL(
            "INSERT INTO playlist_items (playlistId, recordId, position, addedAt) VALUES (1, 1, 0, 1500)"
          )
        }
        if (legacyVersion >= 6) {
          sql.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `usage_events` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `eventType` TEXT NOT NULL,
              `platform` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `bytesTransferred` INTEGER NOT NULL DEFAULT 0,
              `durationMs` INTEGER NOT NULL DEFAULT 0,
              `wasWifi` INTEGER NOT NULL DEFAULT 1,
              `timestampMs` INTEGER NOT NULL
            )
            """.trimIndent()
          )
          sql.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_events_timestampMs` ON `usage_events` (`timestampMs`)")
          sql.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_events_eventType` ON `usage_events` (`eventType`)")
          sql.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_events_platform` ON `usage_events` (`platform`)")
          sql.execSQL(
            "INSERT INTO usage_events (eventType, platform, title, bytesTransferred, durationMs, wasWifi, timestampMs) VALUES ('DOWNLOAD_COMPLETED', 'YOUTUBE', 'Legacy Event v6', 1024, 5000, 1, 2000)"
          )
        }
        sql.version = legacyVersion
      }

      // Trigger pre-update backup + sandbox copy test before Room opens
      context.getSharedPreferences("achourius_vault_meta", Context.MODE_PRIVATE)
        .edit()
        .putInt("last_schema_version", legacyVersion)
        .putInt("last_app_version_code", 0)
        .commit()

      val preflight = vaultManager.prepareAndVerifyBeforeDatabaseOpen()
      assertTrue("v$legacyVersion migration copy test failed: ${preflight.message}", preflight.migrationSafeToProceed)
      assertTrue("Expected pre-update backup for v$legacyVersion", preflight.preUpdateBackupCreated)
      assertTrue("Expected migration copy test run for v$legacyVersion", preflight.migrationCopyTested)

      // Open live Room database using production migrations
      val migratedDb =
        Room.databaseBuilder(context, AchouriusDatabase::class.java, AchouriusDatabase.DB_NAME)
          .addMigrations(*AchouriusDatabase.ALL_MIGRATIONS)
          .allowMainThreadQueries()
          .build()

      try {
        val records = runBlocking { migratedDb.downloadRecordDao().getAllRecordsSnapshot() }
        assertEquals(1, records.size)
        assertEquals("https://legacy.example.com/v$legacyVersion", records.first().originalUrl)
        assertEquals("Legacy Item v$legacyVersion", records.first().title)
        assertEquals(0L, records.first().lastPlaybackPositionMs)
        assertEquals(1.0f, records.first().lastPlaybackSpeed, 0.01f)
        assertFalse("Legacy record must default to isFavorite = false", records.first().isFavorite)

        val hasFavoriteIndex =
          migratedDb.openHelper.writableDatabase
            .query("PRAGMA index_list('download_records')")
            .use { cursor ->
              var found = false
              while (cursor.moveToNext()) {
                if (cursor.getString(1) == "index_download_records_isFavorite") {
                  found = true
                  break
                }
              }
              found
            }
        assertTrue("Expected index_download_records_isFavorite on v$legacyVersion -> v7", hasFavoriteIndex)

        val playlists = runBlocking { migratedDb.playlistDao().getAllPlaylistsSnapshot() }
        if (legacyVersion >= 2) {
          assertEquals(1, playlists.size)
          assertEquals("Playlist Legacy v$legacyVersion", playlists.first().name)
        } else {
          assertEquals(0, playlists.size)
        }

        if (legacyVersion >= 6) {
          val eventsCount =
            migratedDb.openHelper.writableDatabase
              .query("SELECT COUNT(*) FROM usage_events")
              .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
          assertEquals("v6 usage_events must survive migration to v7", 1, eventsCount)
        }

        val integrity =
          migratedDb.openHelper.writableDatabase.query("PRAGMA integrity_check").use { c ->
            c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
          }
        assertTrue(integrity)
      } finally {
        migratedDb.close()
      }
    }
  }

  @Test
  fun `background playback service creates notification channel and handles stop command safely`() {
    val stopIntent = Intent(context, AchouriusPlaybackService::class.java).apply {
      action = AchouriusPlaybackService.ACTION_STOP_PLAYBACK
    }
    val controller = Robolectric.buildService(AchouriusPlaybackService::class.java, stopIntent)
    controller.create()
    try {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel = nm.getNotificationChannel(AchouriusPlaybackService.NOTIFICATION_CHANNEL_ID)
      assertNotNull("Media playback notification channel must exist", channel)

      // Simulate active audio item then receiving ACTION_STOP_PLAYBACK (lock screen / notification stop)
      PlaybackStateBridge.update {
        it.copy(
          activeRecordId = 42L,
          title = "Audio Background",
          isAudioOnlyMedia = true,
          isPlaying = true,
          hasActiveMedia = true,
        )
      }
      controller.startCommand(0, 0)
      Shadows.shadowOf(Looper.getMainLooper()).idle()

      assertFalse(PlaybackStateBridge.snapshot.value.hasActiveMedia)
      assertFalse(PlaybackStateBridge.snapshot.value.isPlaying)
    } finally {
      controller.destroy()
    }
  }
}
