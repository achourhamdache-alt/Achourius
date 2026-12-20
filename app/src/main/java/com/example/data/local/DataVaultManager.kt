package com.example.data.local

import android.content.ContentResolver
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.net.toUri
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.BuildConfig
import com.example.data.diagnostics.BackupVerificationSummary
import com.example.data.diagnostics.MaintenanceStatus
import com.example.data.diagnostics.SafeCacheCleanupOutcome
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PreflightCheckResult(
  val migrationSafeToProceed: Boolean,
  val preUpdateBackupCreated: Boolean,
  val migrationCopyTested: Boolean,
  val preUpdateBackupPath: String? = null,
  val message: String? = null,
)

data class MigrationCopyTestResult(
  val passed: Boolean,
  val sourceVersion: Int,
  val targetVersion: Int,
  val rowsBefore: Int,
  val rowsAfter: Int,
  val sqliteIntegrityOk: Boolean,
  val errorMessage: String? = null,
)

data class VaultSnapshotInfo(
  val fileName: String,
  val createdAt: Long,
  val schemaVersion: Int,
  val appVersionCode: Int,
  val recordCount: Int,
  val playlistCount: Int,
  val checksumSha256: String?,
  val checksumValid: Boolean,
  val file: File,
)

sealed class SnapshotSaveOutcome {
  data class Saved(val info: VaultSnapshotInfo) : SnapshotSaveOutcome()

  data class SkippedEmptyPreservingValidBackup(val reason: String) : SnapshotSaveOutcome()

  data class FailedPreservingExisting(val reason: String) : SnapshotSaveOutcome()
}

data class VaultIntegrityReport(
  val checkedAt: Long = System.currentTimeMillis(),
  val sqliteIntegrityOk: Boolean = true,
  val sqliteIntegrityDetail: String = "ok",
  val schemaVersion: Int = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
  val appVersionName: String = BuildConfig.VERSION_NAME,
  val appVersionCode: Int = BuildConfig.VERSION_CODE,
  val totalRecords: Int = 0,
  val completedRecords: Int = 0,
  val missingExternalFiles: Int = 0,
  val preservedFailedRecords: Int = 0,
  val playlistCount: Int = 0,
  val playlistItemCount: Int = 0,
  val validSnapshotCount: Int = 0,
  val corruptedSnapshotCount: Int = 0,
  val preUpdateBackupCount: Int = 0,
  val lastMigrationCopyTestPassed: Boolean = true,
  val lastMigrationCopyTestNote: String = "Aucune migration en attente",
  val recoveredInterruptedCount: Int = 0,
)

class DataVaultManager(
  private val context: Context,
  private val backupManager: BackupManager = BackupManager(),
) {
  private val prefs by lazy {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  private val vaultRootDir: File
    get() = File(context.filesDir, VAULT_DIR_NAME).apply { mkdirs() }

  private val snapshotsDir: File
    get() = File(vaultRootDir, SNAPSHOTS_DIR_NAME).apply { mkdirs() }

  private val preUpdateDir: File
    get() = File(vaultRootDir, PRE_UPDATE_DIR_NAME).apply { mkdirs() }

  companion object {
    private const val PREFS_NAME = "achourius_vault_meta"
    private const val KEY_LAST_SCHEMA = "last_schema_version"
    private const val KEY_LAST_VERSION_CODE = "last_app_version_code"
    private const val KEY_LAST_MIGRATION_OK = "last_migration_copy_ok"
    private const val KEY_LAST_MIGRATION_NOTE = "last_migration_copy_note"
    private const val KEY_LAST_PRE_UPDATE_BACKUP = "last_pre_update_backup"

    private const val VAULT_DIR_NAME = "achourius_vault"
    private const val SNAPSHOTS_DIR_NAME = "snapshots"
    private const val PRE_UPDATE_DIR_NAME = "pre_update"
    private const val MAX_JSON_SNAPSHOTS = 5
    private const val MAX_PRE_UPDATE_BACKUPS = 5
  }

  /**
   * Executes BEFORE Room opens the live database:
   * 1. Cleans abandoned .tmp files from interrupted writes.
   * 2. If an app/schema upgrade is detected and the DB exists, creates an automatic pre-update
   *    SQLite backup.
   * 3. Tests all required migrations on an isolated copy in cacheDir before touching real data.
   */
  fun prepareAndVerifyBeforeDatabaseOpen(): PreflightCheckResult {
    cleanupAbandonedTempFiles()

    val dbFile = context.getDatabasePath(AchouriusDatabase.DB_NAME)
    if (!dbFile.exists() || dbFile.length() == 0L) {
      prefs.edit()
        .putInt(KEY_LAST_SCHEMA, AchouriusDatabase.CURRENT_SCHEMA_VERSION)
        .putInt(KEY_LAST_VERSION_CODE, BuildConfig.VERSION_CODE)
        .putBoolean(KEY_LAST_MIGRATION_OK, true)
        .putString(KEY_LAST_MIGRATION_NOTE, "Base initialisée directement en v${AchouriusDatabase.CURRENT_SCHEMA_VERSION}")
        .apply()
      return PreflightCheckResult(
        migrationSafeToProceed = true,
        preUpdateBackupCreated = false,
        migrationCopyTested = false,
      )
    }

    val actualDbVersion = readSqliteUserVersion(dbFile)
    val storedSchema = prefs.getInt(KEY_LAST_SCHEMA, actualDbVersion.coerceAtLeast(1))
    val storedVersionCode = prefs.getInt(KEY_LAST_VERSION_CODE, 0)
    val needsSchemaMigration = actualDbVersion in 1 until AchouriusDatabase.CURRENT_SCHEMA_VERSION
    val appUpdated = storedVersionCode != 0 && storedVersionCode < BuildConfig.VERSION_CODE

    if (!needsSchemaMigration && !appUpdated && storedSchema >= AchouriusDatabase.CURRENT_SCHEMA_VERSION) {
      return PreflightCheckResult(
        migrationSafeToProceed = true,
        preUpdateBackupCreated = false,
        migrationCopyTested = false,
      )
    }

    // 1. Automatic pre-update backup of the live SQLite database before any update/migration
    val backupFile =
      createPreUpdateSqliteBackup(
        sourceDbFile = dbFile,
        oldVersionCode = storedVersionCode,
        oldSchemaVersion = actualDbVersion.coerceAtLeast(storedSchema),
      )

    // 2. Test migration on an isolated copy before touching the real database
    val copyTest =
      testMigrationOnCopy(
        sourceDbFile = dbFile,
        migrations = AchouriusDatabase.ALL_MIGRATIONS,
        targetVersion = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
      )

    val note =
      if (copyTest.passed) {
        "Migration v${copyTest.sourceVersion} -> v${copyTest.targetVersion} vérifiée sur copie (${copyTest.rowsBefore} -> ${copyTest.rowsAfter} liens intacts)."
      } else {
        "Échec test migration sur copie : ${copyTest.errorMessage ?: "erreur inconnue"}"
      }

    prefs.edit()
      .putBoolean(KEY_LAST_MIGRATION_OK, copyTest.passed)
      .putString(KEY_LAST_MIGRATION_NOTE, note)
      .apply()

    if (copyTest.passed) {
      prefs.edit()
        .putInt(KEY_LAST_SCHEMA, AchouriusDatabase.CURRENT_SCHEMA_VERSION)
        .putInt(KEY_LAST_VERSION_CODE, BuildConfig.VERSION_CODE)
        .apply()
    }

    return PreflightCheckResult(
      migrationSafeToProceed = copyTest.passed,
      preUpdateBackupCreated = backupFile != null,
      migrationCopyTested = true,
      preUpdateBackupPath = backupFile?.absolutePath,
      message = note,
    )
  }

  /**
   * Copies sourceDbFile (+ WAL/SHM) to a temporary sandbox directory, checks integrity, runs Room
   * migrations on the copy, verifies post-migration PRAGMA integrity_check and zero row loss, and
   * deletes only the temporary sandbox copy.
   */
  fun testMigrationOnCopy(
    sourceDbFile: File,
    migrations: Array<Migration>,
    targetVersion: Int,
  ): MigrationCopyTestResult {
    val sandboxDir = File(context.cacheDir, "migration_sandbox_${System.nanoTime()}").apply { mkdirs() }
    val copyDb = File(sandboxDir, sourceDbFile.name)
    var helper: SupportSQLiteOpenHelper? = null
    return try {
      copyDatabaseFilesWithWal(sourceDbFile, copyDb)
      val sourceVersion = readSqliteUserVersion(copyDb)
      val rowsBefore = countTableRowsSafely(copyDb, "download_records")

      if (sourceVersion == 0) {
        return MigrationCopyTestResult(
          passed = true,
          sourceVersion = 0,
          targetVersion = targetVersion,
          rowsBefore = rowsBefore,
          rowsAfter = rowsBefore,
          sqliteIntegrityOk = true,
        )
      }

      var migrationFailure: Throwable? = null
      val callback =
        object : SupportSQLiteOpenHelper.Callback(targetVersion) {
          override fun onCreate(db: SupportSQLiteDatabase) {
            // Copy already exists; onCreate should not wipe anything.
          }

          override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
            try {
              var current = oldVersion
              val ordered = migrations.sortedBy { it.startVersion }
              while (current < newVersion) {
                val step = ordered.firstOrNull { it.startVersion == current }
                  ?: throw IllegalStateException("Migration manquante depuis la version $current vers $newVersion.")
                db.beginTransaction()
                try {
                  step.migrate(db)
                  db.setTransactionSuccessful()
                } finally {
                  db.endTransaction()
                }
                current = step.endVersion
              }
            } catch (t: Throwable) {
              migrationFailure = t
              throw t
            }
          }

          override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
            throw IllegalStateException("Rétrogradation destructive refusée ($oldVersion -> $newVersion).")
          }
        }

      val config =
        SupportSQLiteOpenHelper.Configuration.builder(context)
          .name(copyDb.absolutePath)
          .callback(callback)
          .build()
      helper = FrameworkSQLiteOpenHelperFactory().create(config)
      val migratedDb = helper.writableDatabase
      migrationFailure?.let { throw it }

      val integrityDetail =
        migratedDb.query("PRAGMA integrity_check").use { cursor ->
          if (cursor.moveToFirst()) cursor.getString(0) else "unknown"
        }
      val integrityOk = integrityDetail.equals("ok", ignoreCase = true)
      val rowsAfter =
        migratedDb.query("SELECT COUNT(*) FROM download_records").use { cursor ->
          if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
      // Verify playlists & usage_events tables exist after respective migrations
      val playlistsTableExists =
        migratedDb
          .query("SELECT name FROM sqlite_master WHERE type='table' AND name='playlists'")
          .use { it.moveToFirst() }
      val usageEventsTableExists =
        migratedDb
          .query("SELECT name FROM sqlite_master WHERE type='table' AND name='usage_events'")
          .use { it.moveToFirst() }

      val passed =
        integrityOk &&
          rowsAfter >= rowsBefore &&
          (targetVersion < 2 || playlistsTableExists) &&
          (targetVersion < 6 || usageEventsTableExists)
      MigrationCopyTestResult(
        passed = passed,
        sourceVersion = sourceVersion,
        targetVersion = targetVersion,
        rowsBefore = rowsBefore,
        rowsAfter = rowsAfter,
        sqliteIntegrityOk = integrityOk,
        errorMessage =
          when {
            !integrityOk -> "PRAGMA integrity_check = $integrityDetail"
            rowsAfter < rowsBefore -> "Perte détectée ($rowsBefore -> $rowsAfter)"
            targetVersion >= 2 && !playlistsTableExists -> "Table playlists absente après migration"
            targetVersion >= 6 && !usageEventsTableExists -> "Table usage_events absente après migration"
            else -> null
          },
      )
    } catch (t: Throwable) {
      MigrationCopyTestResult(
        passed = false,
        sourceVersion = readSqliteUserVersion(sourceDbFile),
        targetVersion = targetVersion,
        rowsBefore = countTableRowsSafely(sourceDbFile, "download_records"),
        rowsAfter = -1,
        sqliteIntegrityOk = false,
        errorMessage = t.localizedMessage ?: t.javaClass.simpleName,
      )
    } finally {
      runCatching { helper?.close() }
      runCatching { sandboxDir.deleteRecursively() }
    }
  }

  /**
   * Saves an atomic, checksum-verified JSON snapshot into the internal vault.
   * NEVER overwrites or rotates out existing valid backups if the new payload is empty or invalid.
   */
  fun saveProtectedJsonSnapshot(
    records: List<DownloadRecordEntity>,
    playlists: List<PlaylistEntity>,
    playlistItems: List<PlaylistItemEntity>,
    settings: UserSettings,
    reasonTag: String = "manual",
    usageEvents: List<UsageEventEntity> = emptyList(),
  ): SnapshotSaveOutcome {
    val payload =
      backupManager.buildSignedPayload(
        records = records,
        playlists = playlists,
        playlistItems = playlistItems,
        usageEvents = usageEvents,
        settings = BackupUserSettings.from(settings),
      )

    val existingValidNonEmpty =
      listSnapshots().count { it.checksumValid && (it.recordCount > 0 || it.playlistCount > 0) }
    if (!backupManager.isSubstantialPayload(payload) && existingValidNonEmpty > 0) {
      return SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup(
        "Sauvegarde ignorée : la base actuelle est vide ; les sauvegardes valides existantes ont été préservées."
      )
    }
    if (!backupManager.isSubstantialPayload(payload) && existingValidNonEmpty == 0) {
      return SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup(
        "Aucune donnée à sauvegarder pour le moment (historique et playlists vides)."
      )
    }

    val fmt = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
    val stamp = fmt.format(Date(payload.exportedAt))
    val cleanTag = reasonTag.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val targetFile =
      File(
        snapshotsDir,
        "snapshot_v${payload.schemaVersion}_code${payload.appVersionCode}_${cleanTag}_$stamp.json",
      )
    val tempFile = File(snapshotsDir, "${targetFile.name}.tmp")

    return try {
      val json =
        backupManager.serializeBackup(
          records = records,
          playlists = playlists,
          playlistItems = playlistItems,
          usageEvents = usageEvents,
          settings = payload.settings,
          appVersion = payload.appVersion,
          appVersionCode = payload.appVersionCode,
          exportedAt = payload.exportedAt,
        )

      tempFile.bufferedWriter(Charsets.UTF_8).use { writer ->
        writer.write(json)
        writer.flush()
      }

      // Read back and verify integrity before promoting the temp file
      val verified =
        tempFile.inputStream().use { stream ->
          backupManager.parseBackupVerifiedFromStream(stream).getOrThrow()
        }
      require(verified.checksumVerified) { "Échec de vérification SHA-256 post-écriture." }

      if (targetFile.exists()) {
        targetFile.delete()
      }
      if (!tempFile.renameTo(targetFile)) {
        tempFile.copyTo(targetFile, overwrite = true)
        tempFile.delete()
      }

      rotateOldSnapshotsSafely()

      SnapshotSaveOutcome.Saved(
        VaultSnapshotInfo(
          fileName = targetFile.name,
          createdAt = verified.payload.exportedAt,
          schemaVersion = verified.payload.schemaVersion,
          appVersionCode = verified.payload.appVersionCode,
          recordCount = verified.payload.records.size,
          playlistCount = verified.payload.playlists.size,
          checksumSha256 = verified.payload.checksumSha256,
          checksumValid = verified.checksumVerified,
          file = targetFile,
        )
      )
    } catch (t: Throwable) {
      runCatching { tempFile.delete() }
      SnapshotSaveOutcome.FailedPreservingExisting(
        t.localizedMessage ?: "Erreur d'écriture atomique de la sauvegarde."
      )
    }
  }

  fun listSnapshots(): List<VaultSnapshotInfo> {
    val files =
      snapshotsDir
        .listFiles { f -> f.isFile && f.name.endsWith(".json") }
        ?.sortedByDescending { it.lastModified() }
        ?: return emptyList()

    return files.map { file ->
      val parsed =
        runCatching {
          file.inputStream().use { backupManager.parseBackupVerifiedFromStream(it).getOrThrow() }
        }.getOrNull()

      if (parsed != null) {
        VaultSnapshotInfo(
          fileName = file.name,
          createdAt = parsed.payload.exportedAt,
          schemaVersion = parsed.payload.schemaVersion,
          appVersionCode = parsed.payload.appVersionCode,
          recordCount = parsed.payload.records.size,
          playlistCount = parsed.payload.playlists.size,
          checksumSha256 = parsed.payload.checksumSha256,
          checksumValid = parsed.checksumVerified,
          file = file,
        )
      } else {
        VaultSnapshotInfo(
          fileName = file.name,
          createdAt = file.lastModified(),
          schemaVersion = 0,
          appVersionCode = 0,
          recordCount = 0,
          playlistCount = 0,
          checksumSha256 = null,
          checksumValid = false,
          file = file,
        )
      }
    }
  }

  fun loadLatestValidSnapshot(): Result<VerifiedBackupParse> {
    val validInfo =
      listSnapshots().firstOrNull {
        it.checksumValid && (it.recordCount > 0 || it.playlistCount > 0)
      }
        ?: return Result.failure(
          IllegalStateException("Aucune sauvegarde automatique valide trouvée dans le coffre-fort.")
        )
    return validInfo.file.inputStream().use { backupManager.parseBackupVerifiedFromStream(it) }
  }

  fun listPreUpdateBackups(): List<File> {
    return preUpdateDir
      .listFiles { f -> f.isFile && f.name.endsWith(".db") }
      ?.sortedByDescending { it.lastModified() }
      ?: emptyList()
  }

  fun runIntegrityAudit(
    database: AchouriusDatabase,
    contentResolver: ContentResolver,
    records: List<DownloadRecordEntity>,
    playlists: List<PlaylistEntity>,
    playlistItems: List<PlaylistItemEntity>,
    recoveredInterruptedCount: Int,
  ): VaultIntegrityReport {
    val sqliteDetail =
      runCatching {
        database.openHelper.writableDatabase.query("PRAGMA integrity_check").use { cursor ->
          if (cursor.moveToFirst()) cursor.getString(0) else "unknown"
        }
      }.getOrElse { it.localizedMessage ?: "error" }

    val completed = records.filter { it.status == "COMPLETED" }
    var missingExternal = 0
    for (item in completed) {
      val uriStr = item.localContentUri
      if (uriStr.isNullOrBlank()) {
        missingExternal++
      } else {
        val accessible =
          runCatching {
            contentResolver.openAssetFileDescriptor(uriStr.toUri(), "r")?.use { true } ?: false
          }.getOrDefault(false)
        if (!accessible) missingExternal++
      }
    }

    val failedCount =
      records.count {
        it.status in
          setOf("FAILED", "AUTH_REQUIRED", "DRM_BLOCKED", "PRIVATE_UNAVAILABLE", "NETWORK_ERROR")
      }

    val snapshots = listSnapshots()
    val validSnaps = snapshots.count { it.checksumValid }
    val corruptSnaps = snapshots.count { !it.checksumValid }

    return VaultIntegrityReport(
      checkedAt = System.currentTimeMillis(),
      sqliteIntegrityOk = sqliteDetail.equals("ok", ignoreCase = true),
      sqliteIntegrityDetail = sqliteDetail,
      schemaVersion = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
      appVersionName = BuildConfig.VERSION_NAME,
      appVersionCode = BuildConfig.VERSION_CODE,
      totalRecords = records.size,
      completedRecords = completed.size,
      missingExternalFiles = missingExternal,
      preservedFailedRecords = failedCount,
      playlistCount = playlists.size,
      playlistItemCount = playlistItems.size,
      validSnapshotCount = validSnaps,
      corruptedSnapshotCount = corruptSnaps,
      preUpdateBackupCount = listPreUpdateBackups().size,
      lastMigrationCopyTestPassed = prefs.getBoolean(KEY_LAST_MIGRATION_OK, true),
      lastMigrationCopyTestNote =
        prefs.getString(KEY_LAST_MIGRATION_NOTE, "Base v${AchouriusDatabase.CURRENT_SCHEMA_VERSION} vérifiée")
          ?: "Vérifiée",
      recoveredInterruptedCount = recoveredInterruptedCount,
    )
  }

  fun verifyAllBackups(
    currentTotalRecords: Int,
    currentPlaylistsCount: Int,
  ): BackupVerificationSummary {
    val snapshots = listSnapshots()
    val validSnaps = snapshots.filter { it.checksumValid }
    val corruptSnaps = snapshots.count { !it.checksumValid }

    val preUpdates = listPreUpdateBackups()
    var validPreDb = 0
    var corruptPreDb = 0
    for (dbFile in preUpdates) {
      val integrityOk =
        runCatching {
          SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
              cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
            }
          }
        }.getOrDefault(false)
      val sidecarFile = File(dbFile.parentFile, "${dbFile.name}.sha256")
      val shaOk =
        if (sidecarFile.exists()) {
          val expected = sidecarFile.readText(Charsets.UTF_8).trim().lowercase()
          val actual = sha256File(dbFile).lowercase()
          MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8))
        } else {
          true
        }
      if (integrityOk && shaOk) validPreDb++ else corruptPreDb++
    }

    val status =
      when {
        corruptSnaps > 0 || corruptPreDb > 0 -> MaintenanceStatus.ISSUE_DETECTED
        validSnaps.isEmpty() && validPreDb == 0 && (currentTotalRecords > 0 || currentPlaylistsCount > 0) ->
          MaintenanceStatus.WARNING
        else -> MaintenanceStatus.OPERATIONAL
      }

    val detail =
      buildString {
        append("${validSnaps.size} instantané(s) JSON SHA-256 valide(s)")
        if (corruptSnaps > 0) append(", $corruptSnaps corrompu(s)")
        append(" • $validPreDb sauvegarde(s) SQLite pré-mise à jour OK")
        if (corruptPreDb > 0) append(", $corruptPreDb altérée(s)")
        if (status == MaintenanceStatus.WARNING) {
          append(" • Créez un instantané pour sécuriser vos données actuelles.")
        }
      }

    return BackupVerificationSummary(
      status = status,
      validJsonSnapshots = validSnaps.size,
      corruptedJsonSnapshots = corruptSnaps,
      validPreUpdateDbBackups = validPreDb,
      corruptedPreUpdateDbBackups = corruptPreDb,
      latestValidSnapshotTimestamp = validSnaps.firstOrNull()?.createdAt,
      detail = detail,
    )
  }

  fun safeCleanCaches(protectedPaths: Set<String> = emptySet()): SafeCacheCleanupOutcome {
    var deletedFiles = 0
    var freedBytes = 0L

    fun cleanDirSafely(target: File) {
      if (!target.exists()) return
      val children = target.listFiles() ?: return
      for (child in children) {
        val canonical = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
        if (canonical in protectedPaths || child.absolutePath in protectedPaths) continue
        // Never touch database or vault directories if ever co-located
        if (child.name == VAULT_DIR_NAME || child.name == "AchouriusDownloader" || child.name.endsWith(".db")) {
          continue
        }
        if (child.isDirectory) {
          cleanDirSafely(child)
          if (child.listFiles().isNullOrEmpty()) {
            runCatching { child.delete() }
          }
        } else if (child.isFile) {
          val size = child.length()
          if (runCatching { child.delete() }.getOrDefault(false)) {
            deletedFiles++
            freedBytes += size
          }
        }
      }
    }

    cleanDirSafely(context.cacheDir)
    context.externalCacheDir?.let { cleanDirSafely(it) }

    val kbOrMb =
      when {
        freedBytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f Mo", freedBytes / (1024.0 * 1024.0))
        freedBytes >= 1024L -> "${freedBytes / 1024L} Ko"
        else -> "$freedBytes octets"
      }

    return SafeCacheCleanupOutcome(
      filesDeleted = deletedFiles,
      bytesFreed = freedBytes,
      preservedVaultAndHistory = true,
      message =
        if (deletedFiles == 0) {
          "Cache déjà propre (0 fichier temporaire supprimé ; historique, téléchargements et sauvegardes intacts)."
        } else {
          "Nettoyage sécurisé terminé : $deletedFiles fichier(s) temporaire(s) supprimé(s) ($kbOrMb libérés). Historique, fichiers téléchargés et sauvegardes préservés."
        },
    )
  }

  fun computeCacheBytes(): Long {
    val internal = computeDirSize(context.cacheDir)
    val external = context.externalCacheDir?.let { computeDirSize(it) } ?: 0L
    return internal + external
  }

  fun computeVaultBytes(): Long = computeDirSize(vaultRootDir)

  private fun computeDirSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var sum = 0L
    val children = dir.listFiles() ?: return 0L
    for (child in children) {
      sum += if (child.isDirectory) computeDirSize(child) else child.length()
    }
    return sum
  }

  private fun createPreUpdateSqliteBackup(
    sourceDbFile: File,
    oldVersionCode: Int,
    oldSchemaVersion: Int,
  ): File? {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val targetDb =
      File(
        preUpdateDir,
        "pre_update_code${oldVersionCode}_schema${oldSchemaVersion}_$stamp.db",
      )
    val tempDb = File(preUpdateDir, "${targetDb.name}.tmp")
    return try {
      copyDatabaseFilesWithWal(sourceDbFile, tempDb)
      if (!tempDb.renameTo(targetDb)) {
        tempDb.copyTo(targetDb, overwrite = true)
        tempDb.delete()
      }
      // Write SHA-256 verification sidecar for the SQLite backup file
      val digest = sha256File(targetDb)
      File(preUpdateDir, "${targetDb.name}.sha256").writeText(digest, Charsets.UTF_8)
      prefs.edit().putString(KEY_LAST_PRE_UPDATE_BACKUP, targetDb.absolutePath).apply()
      rotateOldPreUpdateBackups()
      targetDb
    } catch (_: Throwable) {
      runCatching { tempDb.delete() }
      null
    }
  }

  private fun copyDatabaseFilesWithWal(sourceDb: File, destDb: File) {
    sourceDb.copyTo(destDb, overwrite = true)
    val sourceWal = File("${sourceDb.absolutePath}-wal")
    val sourceShm = File("${sourceDb.absolutePath}-shm")
    if (sourceWal.exists()) {
      sourceWal.copyTo(File("${destDb.absolutePath}-wal"), overwrite = true)
    }
    if (sourceShm.exists()) {
      sourceShm.copyTo(File("${destDb.absolutePath}-shm"), overwrite = true)
    }
  }

  private fun readSqliteUserVersion(dbFile: File): Int {
    return runCatching {
      SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("PRAGMA user_version", null).use { cursor ->
          if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
      }
    }.getOrDefault(0)
  }

  private fun countTableRowsSafely(dbFile: File, tableName: String): Int {
    return runCatching {
      SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
          if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
      }
    }.getOrDefault(0)
  }

  private fun rotateOldSnapshotsSafely() {
    val allValid =
      listSnapshots()
        .filter { it.checksumValid && (it.recordCount > 0 || it.playlistCount > 0) }
        .sortedByDescending { it.createdAt }
    if (allValid.size > MAX_JSON_SNAPSHOTS) {
      allValid.drop(MAX_JSON_SNAPSHOTS).forEach { runCatching { it.file.delete() } }
    }
  }

  private fun rotateOldPreUpdateBackups() {
    val backups = listPreUpdateBackups()
    if (backups.size > MAX_PRE_UPDATE_BACKUPS) {
      backups.drop(MAX_PRE_UPDATE_BACKUPS).forEach { file ->
        runCatching { file.delete() }
        runCatching { File("${file.absolutePath}-wal").delete() }
        runCatching { File("${file.absolutePath}-shm").delete() }
        runCatching { File(file.parentFile, "${file.name}.sha256").delete() }
      }
    }
  }

  private fun cleanupAbandonedTempFiles() {
    runCatching {
      snapshotsDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { it.delete() }
      preUpdateDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { it.delete() }
    }
  }

  private fun sha256File(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(16 * 1024)
      while (true) {
        val read = input.read(buf)
        if (read == -1) break
        md.update(buf, 0, read)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }
}
