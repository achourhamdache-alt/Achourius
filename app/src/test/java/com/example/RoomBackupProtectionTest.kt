package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusDatabase
import com.example.data.local.BackupManager
import com.example.data.local.BackupUserSettings
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.DownloadRepository
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistItemEntity
import com.example.data.local.SnapshotSaveOutcome
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.model.DownloadStatus
import com.example.model.FailureCategory
import com.example.model.PlatformType
import com.example.model.PreferredQuality
import com.example.model.UserAgentMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomBackupProtectionTest {

  private lateinit var context: Context
  private lateinit var db: AchouriusDatabase
  private lateinit var repository: DownloadRepository
  private lateinit var prefsRepo: UserPreferencesRepository
  private lateinit var vaultManager: DataVaultManager
  private val backupManager = BackupManager()

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    vaultManager = DataVaultManager(context, backupManager)
    prefsRepo = UserPreferencesRepository(context)
    db =
      Room.inMemoryDatabaseBuilder(context, AchouriusDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    repository =
      DownloadRepository(
        dao = db.downloadRecordDao(),
        backupManager = backupManager,
        playlistDao = db.playlistDao(),
        database = db,
        vaultManager = vaultManager,
        preferencesRepository = prefsRepo,
      )
  }

  @After
  fun teardown() {
    db.close()
  }

  @Test
  fun `preserves failed links playlists and settings during verified restore`() = runTest {
    val failedId =
      repository.savePreservedOutcome(
        originalUrl = "https://www.instagram.com/reel/priv123/",
        canonicalUrl = "https://www.instagram.com/accounts/login/",
        platform = PlatformType.INSTAGRAM,
        title = "Reel privé",
        status = DownloadStatus.AUTH_REQUIRED,
        category = FailureCategory.ACCESS_RESTRICTED,
        message = "Connexion requise",
      )
    assertTrue(failedId > 0)

    val completedId =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://cdn.example.com/video.mp4",
          platform = PlatformType.DIRECT.name,
          title = "Vidéo terminée",
          status = DownloadStatus.COMPLETED.name,
          localFileName = "video.mp4",
          totalBytes = 2048L,
          createdAt = 1000L,
          updatedAt = 1000L,
        )
      )
    assertTrue(completedId > 0)

    val playlistId = repository.createPlaylist("Favoris HD").getOrThrow()
    repository.addRecordToPlaylist(playlistId, completedId).getOrThrow()

    val customSettings =
      UserSettings(
        preferredQuality = PreferredQuality.BALANCED_720P,
        wifiOnly = true,
        autoClipboardDetect = false,
        userAgentMode = UserAgentMode.DESKTOP,
        darkTheme = false,
      )

    val out = ByteArrayOutputStream()
    backupManager.writeBackupToStream(
      outputStream = out,
      records = db.downloadRecordDao().getAllRecordsSnapshot(),
      playlists = db.playlistDao().getAllPlaylistsSnapshot(),
      playlistItems = db.playlistDao().getAllPlaylistItemsSnapshot(),
      settings = BackupUserSettings.from(customSettings),
    )

    val parsed =
      backupManager.parseBackupVerifiedFromStream(ByteArrayInputStream(out.toByteArray())).getOrThrow()
    assertTrue(parsed.checksumVerified)
    assertEquals(2, parsed.payload.records.size)
    assertEquals(1, parsed.payload.playlists.size)
    assertEquals(1, parsed.payload.playlistItems.size)
    assertEquals(AchouriusDatabase.CURRENT_SCHEMA_VERSION, parsed.payload.schemaVersion)

    // Add a new local item before restoring — restore must NOT wipe it!
    repository.insertOrCreateRecord(
      DownloadRecordEntity(
        originalUrl = "https://x.com/user/status/999",
        platform = PlatformType.X_TWITTER.name,
        title = "Post récent local",
        status = DownloadStatus.NETWORK_ERROR.name,
        failureCategory = FailureCategory.NETWORK.name,
        createdAt = 2000L,
        updatedAt = 2000L,
      )
    )

    val summary = repository.applyVerifiedBackup(parsed)
    assertEquals(0, summary.importedCount) // Existing records kept without duplicates
    assertEquals(2, summary.skippedDuplicates)
    assertTrue(summary.checksumVerified)
    assertTrue(summary.settingsRestored)

    val restoredSettings = prefsRepo.getCurrentSettingsSnapshot()
    assertEquals(PreferredQuality.BALANCED_720P, restoredSettings.preferredQuality)
    assertTrue(restoredSettings.wifiOnly)
    assertEquals(UserAgentMode.DESKTOP, restoredSettings.userAgentMode)

    val allAfter = repository.allRecords.first()
    assertEquals(3, allAfter.size)
  }

  @Test
  fun `rejects tampered backup checksum and refuses overwriting valid snapshot with empty data`() =
    runTest {
      val records =
        listOf(
          DownloadRecordEntity(
            id = 1L,
            originalUrl = "https://youtu.be/abc12345678",
            platform = PlatformType.YOUTUBE.name,
            title = "Clip protégé",
            status = DownloadStatus.COMPLETED.name,
            createdAt = 500L,
            updatedAt = 500L,
          )
        )
      val playlists = listOf(PlaylistEntity(id = 1L, name = "Sauvegarde Critique"))
      val items = listOf(PlaylistItemEntity(id = 1L, playlistId = 1L, recordId = 1L, position = 0))

      val json =
        backupManager.serializeBackup(
          records = records,
          playlists = playlists,
          playlistItems = items,
          settings = BackupUserSettings(),
        )
      assertTrue(backupManager.parseBackupVerified(json).isSuccess)

      // Tamper with content -> SHA-256 verification MUST fail
      val tampered = json.replace("Clip protégé", "Clip altéré")
      assertTrue(backupManager.parseBackupVerified(tampered).isFailure)

      // Save valid snapshot in vault
      val savedOutcome =
        vaultManager.saveProtectedJsonSnapshot(
          records = records,
          playlists = playlists,
          playlistItems = items,
          settings = UserSettings(),
          reasonTag = "test_valid",
        )
      assertTrue(savedOutcome is SnapshotSaveOutcome.Saved)

      // Attempt empty save -> MUST refuse and preserve existing valid snapshot
      val emptyOutcome =
        vaultManager.saveProtectedJsonSnapshot(
          records = emptyList(),
          playlists = emptyList(),
          playlistItems = emptyList(),
          settings = UserSettings(),
          reasonTag = "test_empty",
        )
      assertTrue(emptyOutcome is SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup)
      val latestValid = vaultManager.loadLatestValidSnapshot().getOrThrow()
      assertEquals(1, latestValid.payload.records.size)
      assertEquals(1, latestValid.payload.playlists.size)
    }

  @Test
  fun `tests v1 to v2 migration on copy creates pre-update backup and preserves all records`() =
    runTest {
      val dbFile = context.getDatabasePath(AchouriusDatabase.DB_NAME)
      dbFile.parentFile?.mkdirs()
      if (dbFile.exists()) dbFile.delete()
      File("${dbFile.absolutePath}-wal").delete()
      File("${dbFile.absolutePath}-shm").delete()

      // Build an authentic v1 database on disk matching schema v1 exactly
      val v1Callback =
        object : SupportSQLiteOpenHelper.Callback(1) {
          override fun onCreate(db: SupportSQLiteDatabase) {
            db.execSQL(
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
                `progressPercent` INTEGER NOT NULL,
                `downloadedBytes` INTEGER NOT NULL,
                `totalBytes` INTEGER NOT NULL,
                `localContentUri` TEXT,
                `localFileName` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
              )
              """.trimIndent()
            )
            db.execSQL(
              "CREATE INDEX IF NOT EXISTS `index_download_records_originalUrl` ON `download_records` (`originalUrl`)"
            )
            db.execSQL(
              "CREATE INDEX IF NOT EXISTS `index_download_records_status` ON `download_records` (`status`)"
            )
            db.execSQL(
              "CREATE INDEX IF NOT EXISTS `index_download_records_updatedAt` ON `download_records` (`updatedAt`)"
            )
          }

          override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
      val v1Helper =
        FrameworkSQLiteOpenHelperFactory()
          .create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
              .name(dbFile.absolutePath)
              .callback(v1Callback)
              .build()
          )
      v1Helper.writableDatabase.apply {
        execSQL(
          """
          INSERT INTO download_records
          (originalUrl, platform, title, status, progressPercent, downloadedBytes, totalBytes, createdAt, updatedAt)
          VALUES
          ('https://youtu.be/legacy1', 'YOUTUBE', 'Vidéo v1', 'COMPLETED', 100, 1024, 1024, 100, 100),
          ('https://instagram.com/p/fail1', 'INSTAGRAM', 'Lien échoué v1', 'AUTH_REQUIRED', 0, 0, -1, 200, 200)
          """.trimIndent()
        )
      }
      v1Helper.close()

      // Simulate version metadata from v1 before update
      context
        .getSharedPreferences("achourius_vault_meta", Context.MODE_PRIVATE)
        .edit()
        .putInt("last_schema_version", 1)
        .putInt("last_app_version_code", 0)
        .commit()

      // Run preflight: must create pre-update SQLite backup AND verify MIGRATION_1_2 on a copy
      val preflight = vaultManager.prepareAndVerifyBeforeDatabaseOpen()
      assertTrue(preflight.migrationSafeToProceed)
      assertTrue(preflight.preUpdateBackupCreated)
      assertTrue(preflight.migrationCopyTested)
      assertTrue(vaultManager.listPreUpdateBackups().isNotEmpty())

      // Now open Room v2 on the real database using controlled MIGRATION_1_2
      val migratedDb =
        Room.databaseBuilder(context, AchouriusDatabase::class.java, AchouriusDatabase.DB_NAME)
          .addMigrations(*AchouriusDatabase.ALL_MIGRATIONS)
          .allowMainThreadQueries()
          .build()

      try {
        val recordsAfterMigration = migratedDb.downloadRecordDao().getAllRecordsSnapshot()
        assertEquals(2, recordsAfterMigration.size)
        assertTrue(recordsAfterMigration.any { it.originalUrl == "https://youtu.be/legacy1" })
        assertTrue(recordsAfterMigration.any { it.originalUrl == "https://instagram.com/p/fail1" })

        val newPlaylistId =
          migratedDb.playlistDao().insertPlaylist(PlaylistEntity(name = "Migrée v2"))
        assertTrue(newPlaylistId > 0)

        val audit =
          vaultManager.runIntegrityAudit(
            database = migratedDb,
            contentResolver = context.contentResolver,
            records = recordsAfterMigration,
            playlists = migratedDb.playlistDao().getAllPlaylistsSnapshot(),
            playlistItems = migratedDb.playlistDao().getAllPlaylistItemsSnapshot(),
            recoveredInterruptedCount = 0,
          )
        assertTrue(audit.sqliteIntegrityOk)
        assertTrue(audit.lastMigrationCopyTestPassed)
      } finally {
        migratedDb.close()
        dbFile.delete()
      }
    }

  @Test
  fun `recovers interrupted downloading queued and analyzing jobs on startup`() = runTest {
    val dlId =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://youtu.be/interrupted1",
          platform = PlatformType.YOUTUBE.name,
          title = "Vidéo interrompue",
          mediaUrl = "https://cdn.example.com/stream.mp4",
          status = DownloadStatus.DOWNLOADING.name,
          progressPercent = 58,
          downloadedBytes = 5800L,
          totalBytes = 10000L,
        )
      )
    val qId =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://x.com/interrupted2",
          platform = PlatformType.X_TWITTER.name,
          title = "En file interrompue",
          mediaUrl = "https://video.twimg.com/clip.mp4",
          status = DownloadStatus.QUEUED.name,
        )
      )
    val anId =
      repository.insertOrCreateRecord(
        DownloadRecordEntity(
          originalUrl = "https://www.threads.net/@user/post/3",
          platform = PlatformType.THREADS.name,
          title = "Analyse interrompue",
          mediaUrl = null,
          status = DownloadStatus.ANALYZING.name,
        )
      )

    val recoveredCount = repository.recoverInterruptedOperations()
    assertEquals(3, recoveredCount)

    val r1 = repository.getById(dlId)!!
    assertEquals(DownloadStatus.PAUSED.name, r1.status)
    assertEquals(58, r1.progressPercent)
    assertEquals(5800L, r1.downloadedBytes)

    val r2 = repository.getById(qId)!!
    assertEquals(DownloadStatus.PAUSED.name, r2.status)

    val r3 = repository.getById(anId)!!
    assertEquals(DownloadStatus.NETWORK_ERROR.name, r3.status)
    assertEquals("https://www.threads.net/@user/post/3", r3.originalUrl)
    assertFalse(r3.failureMessage.isNullOrBlank())
  }

  @Test
  fun `restores nested folders and child playlists even when child appears before parent in JSON`() =
    runTest {
      val rootFolder =
        PlaylistEntity(
          id = 50L,
          name = "Cinéma",
          kind = com.example.model.CollectionKind.FOLDER.name,
          parentFolderId = null,
          updatedAt = 100L,
        )
      val subFolder =
        PlaylistEntity(
          id = 60L,
          name = "Documentaires",
          kind = com.example.model.CollectionKind.FOLDER.name,
          parentFolderId = 50L,
          updatedAt = 200L,
        )
      val childPlaylist =
        PlaylistEntity(
          id = 70L,
          name = "À voir soir",
          kind = com.example.model.CollectionKind.PLAYLIST.name,
          parentFolderId = 60L,
          updatedAt = 300L,
        )
      val record =
        DownloadRecordEntity(
          id = 99L,
          originalUrl = "https://youtu.be/nested_doc",
          platform = PlatformType.YOUTUBE.name,
          title = "Documentaire Alpes",
          status = DownloadStatus.COMPLETED.name,
          createdAt = 1000L,
          updatedAt = 1000L,
        )
      val item = PlaylistItemEntity(id = 12L, playlistId = 70L, recordId = 99L, position = 0)

      // Intentionally child-first order (matches ORDER BY updatedAt DESC)
      val json =
        backupManager.serializeBackup(
          records = listOf(record),
          playlists = listOf(childPlaylist, subFolder, rootFolder),
          playlistItems = listOf(item),
        )
      val parsed = backupManager.parseBackupVerified(json).getOrThrow()
      val summary = repository.applyVerifiedBackup(parsed)
      assertEquals(1, summary.importedCount)
      assertEquals(3, summary.importedPlaylists)
      assertEquals(1, summary.importedPlaylistItems)

      val allPlaylists = db.playlistDao().getAllPlaylistsSnapshot().associateBy { it.name }
      val restoredRoot = allPlaylists.getValue("Cinéma")
      val restoredSub = allPlaylists.getValue("Documentaires")
      val restoredChild = allPlaylists.getValue("À voir soir")

      assertEquals(null, restoredRoot.parentFolderId)
      assertEquals(restoredRoot.id, restoredSub.parentFolderId)
      assertEquals(restoredSub.id, restoredChild.parentFolderId)

      val linkedIds = db.playlistDao().observeRecordIdsForPlaylist(restoredChild.id).first()
      assertEquals(1, linkedIds.size)
      assertEquals("Documentaire Alpes", repository.getById(linkedIds.first())?.title)
    }

  @Test
  fun `selective restore without parent clears dangling parentFolderId and preserves existing parent`() =
    runTest {
      // Pre-existing hierarchy in DB
      val existingParentId =
        db.playlistDao()
          .insertPlaylist(
            PlaylistEntity(
              name = "Dossier Existant",
              kind = com.example.model.CollectionKind.FOLDER.name,
            )
          )
      val existingChildId =
        db.playlistDao()
          .insertPlaylist(
            PlaylistEntity(
              name = "Playlist Déjà Rangée",
              kind = com.example.model.CollectionKind.PLAYLIST.name,
              parentFolderId = existingParentId,
            )
          )

      // Backup contains a new child whose parent 999 is missing AND an existing child with missing parent 888
      val orphanNew =
        PlaylistEntity(
          id = 41L,
          name = "Playlist Export Sélectif",
          kind = com.example.model.CollectionKind.PLAYLIST.name,
          parentFolderId = 999L,
        )
      val existingFromBackup =
        PlaylistEntity(
          id = 42L,
          name = "playlist déjà rangée",
          kind = com.example.model.CollectionKind.PLAYLIST.name,
          parentFolderId = 888L,
        )

      val json =
        backupManager.serializeBackup(
          records = emptyList(),
          playlists = listOf(orphanNew, existingFromBackup),
        )
      val parsed = backupManager.parseBackupVerified(json).getOrThrow()
      repository.applyVerifiedBackup(parsed)

      val byName = db.playlistDao().getAllPlaylistsSnapshot().associateBy { it.name }
      assertEquals(null, byName.getValue("Playlist Export Sélectif").parentFolderId)
      assertEquals(existingParentId, db.playlistDao().getPlaylistById(existingChildId)?.parentFolderId)
    }

  @Test
  fun `restore rejects self-parenting non-folder parent and cycles`() = runTest {
    val selfFolder =
      PlaylistEntity(
        id = 10L,
        name = "Auto Parent",
        kind = com.example.model.CollectionKind.FOLDER.name,
        parentFolderId = 10L,
      )
    val notAFolder =
      PlaylistEntity(
        id = 20L,
        name = "Simple Playlist",
        kind = com.example.model.CollectionKind.PLAYLIST.name,
      )
    val childOfPlaylist =
      PlaylistEntity(
        id = 21L,
        name = "Enfant Invalide",
        kind = com.example.model.CollectionKind.PLAYLIST.name,
        parentFolderId = 20L,
      )
    val cycleA =
      PlaylistEntity(
        id = 30L,
        name = "Cycle A",
        kind = com.example.model.CollectionKind.FOLDER.name,
        parentFolderId = 31L,
      )
    val cycleB =
      PlaylistEntity(
        id = 31L,
        name = "Cycle B",
        kind = com.example.model.CollectionKind.FOLDER.name,
        parentFolderId = 30L,
      )

    val json =
      backupManager.serializeBackup(
        records = emptyList(),
        playlists = listOf(selfFolder, notAFolder, childOfPlaylist, cycleA, cycleB),
      )
    val parsed = backupManager.parseBackupVerified(json).getOrThrow()
    repository.applyVerifiedBackup(parsed)

    val byName = db.playlistDao().getAllPlaylistsSnapshot().associateBy { it.name }
    assertEquals(null, byName.getValue("Auto Parent").parentFolderId)
    assertEquals(null, byName.getValue("Enfant Invalide").parentFolderId)
    assertEquals(null, byName.getValue("Cycle A").parentFolderId)
    assertEquals(null, byName.getValue("Cycle B").parentFolderId)
  }
}
