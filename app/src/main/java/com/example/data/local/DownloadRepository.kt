package com.example.data.local

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.data.analytics.SmartLibraryAnalytics
import com.example.data.diagnostics.IndexRepairOutcome
import com.example.data.diagnostics.MaintenanceStatus
import com.example.model.BackupInspectionSummary
import com.example.model.BackupScheduleFrequency
import com.example.model.CollectionKind
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.ExtractedMedia
import com.example.model.FailureCategory
import com.example.model.MediaVariant
import com.example.model.PlatformType
import com.example.model.SelectiveBackupOptions
import com.example.model.UsageEventType
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

class DownloadRepository(
  private val dao: DownloadRecordDao,
  private val backupManager: BackupManager = BackupManager(),
  private val playlistDao: PlaylistDao? = null,
  private val database: AchouriusDatabase? = null,
  private val vaultManager: DataVaultManager? = null,
  private val preferencesRepository: UserPreferencesRepository? = null,
  private val usageStatsDao: UsageStatsDao? = null,
) {
  val allRecords: Flow<List<DownloadRecordEntity>> = dao.observeAllRecords()
  val totalCount: Flow<Int> = dao.observeTotalCount()
  val completedCount: Flow<Int> = dao.observeCompletedCount()
  val preservedFailedCount: Flow<Int> = dao.observePreservedFailedCount()
  val playlistsWithCounts: Flow<List<PlaylistWithCount>> =
    playlistDao?.observePlaylistsWithCounts() ?: flowOf(emptyList())
  val recentUsageEvents: Flow<List<UsageEventEntity>> =
    usageStatsDao?.observeAllEvents() ?: flowOf(emptyList())

  fun observeRecordIdsForPlaylist(playlistId: Long): Flow<List<Long>> {
    return playlistDao?.observeRecordIdsForPlaylist(playlistId) ?: flowOf(emptyList())
  }

  suspend fun getById(id: Long): DownloadRecordEntity? = dao.getById(id)

  suspend fun getByIds(ids: List<Long>): List<DownloadRecordEntity> =
    if (ids.isEmpty()) emptyList() else dao.getByIds(ids)

  suspend fun nextTopSortOrder(): Long = (dao.getMinSortOrder() ?: 0L) - 1L

  suspend fun insertOrCreateRecord(record: DownloadRecordEntity): Long {
    val prepared =
      if (record.sortOrder == 0L) {
        record.copy(sortOrder = nextTopSortOrder())
      } else {
        record
      }
    return dao.insertRecord(prepared)
  }

  suspend fun updateRecord(record: DownloadRecordEntity) = dao.updateRecord(record)

  suspend fun updateProgress(
    id: Long,
    status: DownloadStatus,
    progress: Int,
    downloadedBytes: Long,
    totalBytes: Long,
  ) {
    dao.updateProgress(
      id = id,
      status = status.name,
      progress = progress,
      downloaded = downloadedBytes,
      total = totalBytes,
    )
  }

  suspend fun markCompleted(
    id: Long,
    totalBytes: Long,
    contentUri: String,
    fileName: String,
  ) {
    dao.markCompleted(
      id = id,
      totalBytes = totalBytes,
      contentUri = contentUri,
      fileName = fileName,
    )
  }

  suspend fun saveAnalyzedMedia(
    media: ExtractedMedia,
    selectedVariant: MediaVariant?,
  ): Long =
    withContext(Dispatchers.IO) {
      val now = System.currentTimeMillis()
      val existing = dao.findLatestByOriginalUrl(media.originalUrl)
      if (existing != null &&
        existing.status != DownloadStatus.COMPLETED.name &&
        existing.status != DownloadStatus.DOWNLOADING.name &&
        existing.status != DownloadStatus.QUEUED.name
      ) {
        val updated =
          existing.copy(
            canonicalUrl = media.canonicalUrl,
            platform = media.platform.name,
            title = media.title,
            description = media.description ?: existing.description,
            author = media.author ?: existing.author,
            publishedAt = media.publishedAt ?: existing.publishedAt,
            thumbnailUrl = media.thumbnailUrl ?: existing.thumbnailUrl,
            mediaUrl = selectedVariant?.url ?: existing.mediaUrl,
            qualityLabel = selectedVariant?.label ?: existing.qualityLabel,
            mimeType = selectedVariant?.mimeType ?: existing.mimeType,
            totalBytes = selectedVariant?.estimatedBytes ?: existing.totalBytes,
            status = DownloadStatus.ANALYZED.name,
            failureCategory = null,
            failureMessage = null,
            updatedAt = now,
          )
        dao.updateRecord(updated)
        return@withContext existing.id
      }
      if (existing != null && existing.status == DownloadStatus.COMPLETED.name && !existing.localFileDeleted) {
        return@withContext existing.id
      }
      dao.insertRecord(
        DownloadRecordEntity(
          originalUrl = media.originalUrl,
          canonicalUrl = media.canonicalUrl,
          platform = media.platform.name,
          title = media.title,
          description = media.description,
          author = media.author,
          publishedAt = media.publishedAt,
          thumbnailUrl = media.thumbnailUrl,
          mediaUrl = selectedVariant?.url,
          qualityLabel = selectedVariant?.label,
          mimeType = selectedVariant?.mimeType,
          totalBytes = selectedVariant?.estimatedBytes ?: -1L,
          status = DownloadStatus.ANALYZED.name,
          sortOrder = nextTopSortOrder(),
          createdAt = now,
          updatedAt = now,
        )
      )
    }

  suspend fun savePreservedOutcome(
    existingId: Long? = null,
    originalUrl: String,
    canonicalUrl: String?,
    platform: PlatformType,
    title: String,
    thumbnailUrl: String? = null,
    description: String? = null,
    author: String? = null,
    publishedAt: String? = null,
    status: DownloadStatus,
    category: FailureCategory,
    message: String,
  ): Long {
    val now = System.currentTimeMillis()
    if (existingId != null && existingId > 0L) {
      dao.markFailurePreservingRecord(
        id = existingId,
        status = status.name,
        category = category.name,
        message = message,
        updatedAt = now,
      )
      return existingId
    }
    val existing = dao.findLatestByOriginalUrl(originalUrl)
    if (existing != null && existing.status != DownloadStatus.COMPLETED.name) {
      val updated =
        existing.copy(
          canonicalUrl = canonicalUrl ?: existing.canonicalUrl,
          platform = platform.name,
          title = title.ifBlank { existing.title },
          description = description?.takeIf { it.isNotBlank() } ?: existing.description,
          author = author?.takeIf { it.isNotBlank() } ?: existing.author,
          publishedAt = publishedAt?.takeIf { it.isNotBlank() } ?: existing.publishedAt,
          thumbnailUrl = thumbnailUrl ?: existing.thumbnailUrl,
          status = status.name,
          failureCategory = category.name,
          failureMessage = message,
          updatedAt = now,
        )
      dao.updateRecord(updated)
      return existing.id
    }
    return dao.insertRecord(
      DownloadRecordEntity(
        originalUrl = originalUrl,
        canonicalUrl = canonicalUrl,
        platform = platform.name,
        title = title,
        description = description?.takeIf { it.isNotBlank() },
        author = author?.takeIf { it.isNotBlank() },
        publishedAt = publishedAt?.takeIf { it.isNotBlank() },
        thumbnailUrl = thumbnailUrl,
        status = status.name,
        failureCategory = category.name,
        failureMessage = message,
        sortOrder = nextTopSortOrder(),
        createdAt = now,
        updatedAt = now,
      )
    )
  }

  /**
   * Persists a custom ordering over any visible list (global or filtered) by mapping the reordered
   * subset back onto its exact slots in the full database order, then normalizing sortOrder keys.
   */
  suspend fun persistCustomOrder(orderedVisibleIds: List<Long>) =
    withContext(Dispatchers.IO) {
      if (orderedVisibleIds.size < 2) return@withContext
      val work: suspend () -> Unit = {
        val currentFull = dao.getAllRecordsSnapshot()
        if (currentFull.isNotEmpty()) {
          val idSet = orderedVisibleIds.toSet()
          val currentIds = currentFull.map { it.id }.toMutableList()
          val slots = currentIds.indices.filter { currentIds[it] in idSet }
          val validOrdered = orderedVisibleIds.filter { id -> currentIds.contains(id) }
          if (slots.size == validOrdered.size) {
            slots.forEachIndexed { idx, slotIndex ->
              currentIds[slotIndex] = validOrdered[idx]
            }
            currentIds.forEachIndexed { position, id ->
              dao.updateSortOrder(id, position.toLong())
            }
          }
        }
      }
      if (database != null) {
        database.withTransaction { work() }
      } else {
        work()
      }
    }

  suspend fun moveRecordStep(
    recordId: Long,
    direction: Int,
    visibleIds: List<Long>,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val idx = visibleIds.indexOf(recordId)
      val targetIdx = idx + direction
      if (idx < 0 || targetIdx !in visibleIds.indices) return@withContext false
      val mutable = visibleIds.toMutableList()
      val moved = mutable.removeAt(idx)
      mutable.add(targetIdx, moved)
      persistCustomOrder(mutable)
      true
    }

  suspend fun updatePriority(recordId: Long, priority: DownloadPriority) {
    withContext(Dispatchers.IO) {
      dao.updatePriority(recordId, priority.level)
    }
  }

  suspend fun updatePriorityBulk(recordIds: List<Long>, priority: DownloadPriority) {
    withContext(Dispatchers.IO) {
      if (recordIds.isNotEmpty()) {
        dao.updatePriorityForIds(recordIds, priority.level)
      }
    }
  }

  suspend fun setFavorite(recordId: Long, isFavorite: Boolean) {
    withContext(Dispatchers.IO) {
      if (recordId > 0L) {
        dao.updateFavorite(id = recordId, isFavorite = isFavorite)
      }
    }
  }

  suspend fun updatePlaybackState(
    recordId: Long,
    positionMs: Long,
    durationMs: Long,
    speed: Float,
  ) {
    withContext(Dispatchers.IO) {
      if (recordId > 0L) {
        dao.updatePlaybackState(
          id = recordId,
          positionMs = positionMs.coerceAtLeast(0L),
          durationMs = durationMs.coerceAtLeast(0L),
          speed = speed.coerceIn(0.25f, 3.0f),
        )
      }
    }
  }

  suspend fun updateExternalSubtitleUri(recordId: Long, subtitleUri: String?) {
    withContext(Dispatchers.IO) {
      if (recordId > 0L) {
        dao.updateExternalSubtitleUri(id = recordId, subtitleUri = subtitleUri)
      }
    }
  }

  suspend fun getQueuedRecordsByPriorityAndOrder(): List<DownloadRecordEntity> =
    dao.getQueuedRecordsByPriorityAndOrder()

  suspend fun markQueuedForDownload(recordId: Long) {
    val current = dao.getById(recordId) ?: return
    dao.updateRecord(
      current.copy(
        status = DownloadStatus.QUEUED.name,
        failureCategory = null,
        failureMessage = null,
        localFileDeleted = false,
        updatedAt = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteLocalFileKeepRecord(
    contentResolver: ContentResolver,
    recordId: Long,
  ): Result<Boolean> =
    withContext(Dispatchers.IO) {
      runCatching {
        val record = dao.getById(recordId) ?: return@runCatching false
        val uriStr = record.localContentUri
        var deletedPhysical = false
        if (!uriStr.isNullOrBlank()) {
          val uri = uriStr.toUri()
          deletedPhysical =
            when (uri.scheme) {
              "file" -> uri.path?.let { File(it).delete() } ?: false
              "content" -> runCatching { contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
              else -> false
            }
        }
        dao.markLocalFileDeleted(id = recordId, deleted = true)
        deletedPhysical
      }
    }

  /**
   * Detects completed items whose physical file was removed externally from the device and marks
   * `localFileDeleted = true` while keeping the record, metadata, and originalUrl 100% intact.
   */
  suspend fun verifyLocalFilesAvailability(contentResolver: ContentResolver): Int =
    withContext(Dispatchers.IO) {
      var newlyMarkedMissing = 0
      val completed = dao.getCompletedRecordsSnapshot()
      for (record in completed) {
        if (record.localFileDeleted || record.localContentUri.isNullOrBlank()) continue
        val uri = runCatching { record.localContentUri.toUri() }.getOrNull() ?: continue
        val missing =
          when (uri.scheme) {
            "file" -> uri.path?.let { !File(it).exists() } ?: false
            "content" ->
              try {
                val existsByQuery =
                  contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> cursor.moveToFirst() }
                if (existsByQuery == false) {
                  true
                } else {
                  contentResolver.openAssetFileDescriptor(uri, "r")?.use { false } ?: true
                }
              } catch (_: FileNotFoundException) {
                true
              } catch (_: SecurityException) {
                false
              } catch (_: Throwable) {
                false
              }
            else -> false
          }
        if (missing) {
          dao.markLocalFileDeleted(record.id, true)
          newlyMarkedMissing++
        }
      }
      newlyMarkedMissing
    }

  suspend fun deleteRecordWithUserConfirmation(id: Long) {
    dao.deleteRecordByUserConfirmation(id)
  }

  suspend fun deleteRecordsWithUserConfirmation(ids: List<Long>) {
    withContext(Dispatchers.IO) {
      if (ids.isNotEmpty()) {
        dao.deleteRecordsByUserConfirmation(ids)
      }
    }
  }

  suspend fun createPlaylist(
    name: String,
    description: String? = null,
    kind: CollectionKind = CollectionKind.PLAYLIST,
    parentFolderId: Long? = null,
    categoryTag: String? = null,
    colorHex: Long = 0xFFFF9E43L,
  ): Result<Long> =
    withContext(Dispatchers.IO) {
      runCatching {
        val pDao = playlistDao ?: throw IllegalStateException("Gestionnaire de playlists indisponible.")
        val cleaned = name.trim()
        require(cleaned.isNotBlank()) { "Le nom de la collection ou playlist ne peut pas être vide." }
        val existing = pDao.findByNameIgnoreCase(cleaned)
        if (existing != null) {
          return@runCatching existing.id
        }
        val safeParent =
          parentFolderId?.takeIf { pid ->
            val parent = pDao.getPlaylistById(pid)
            parent != null && parent.kind == CollectionKind.FOLDER.name
          }
        val now = System.currentTimeMillis()
        pDao.insertPlaylist(
          PlaylistEntity(
            name = cleaned,
            description = description?.trim()?.takeIf { it.isNotBlank() },
            kind = kind.name,
            parentFolderId = if (kind == CollectionKind.FOLDER) null else safeParent,
            categoryTag = categoryTag?.trim()?.takeIf { it.isNotBlank() },
            colorHex = colorHex,
            createdAt = now,
            updatedAt = now,
          )
        )
      }
    }

  suspend fun updateCollectionMetadata(
    playlistId: Long,
    name: String,
    description: String?,
    kind: CollectionKind,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val pDao = playlistDao ?: throw IllegalStateException("Gestionnaire de collections indisponible.")
        val cleaned = name.trim()
        require(cleaned.isNotBlank()) { "Le nom ne peut pas être vide." }
        val conflict = pDao.findByNameIgnoreCase(cleaned)
        require(conflict == null || conflict.id == playlistId) {
          "Une autre collection ou playlist porte déjà ce nom."
        }
        val safeParent =
          if (kind == CollectionKind.FOLDER || parentFolderId == playlistId) null
          else parentFolderId
        pDao.updatePlaylistMetadata(
          playlistId = playlistId,
          name = cleaned,
          description = description?.trim()?.takeIf { it.isNotBlank() },
          kind = kind.name,
          parentFolderId = safeParent,
          categoryTag = categoryTag?.trim()?.takeIf { it.isNotBlank() },
          colorHex = colorHex,
        )
      }
    }

  suspend fun moveCollectionToFolder(playlistId: Long, targetFolderId: Long?) {
    withContext(Dispatchers.IO) {
      val pDao = playlistDao ?: return@withContext
      val current = pDao.getPlaylistById(playlistId) ?: return@withContext
      if (current.kind == CollectionKind.FOLDER.name || targetFolderId == playlistId) return@withContext
      pDao.movePlaylistToFolder(playlistId, targetFolderId)
    }
  }

  suspend fun addRecordToPlaylist(playlistId: Long, recordId: Long): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val pDao = playlistDao ?: throw IllegalStateException("Gestionnaire de playlists indisponible.")
        val pos = pDao.nextPositionForPlaylist(playlistId)
        pDao.insertPlaylistItem(
          PlaylistItemEntity(
            playlistId = playlistId,
            recordId = recordId,
            position = pos,
            addedAt = System.currentTimeMillis(),
          )
        )
        pDao.touchPlaylist(playlistId)
      }
    }

  suspend fun addRecordsToPlaylist(playlistId: Long, recordIds: List<Long>): Result<Int> =
    withContext(Dispatchers.IO) {
      runCatching {
        val pDao = playlistDao ?: throw IllegalStateException("Gestionnaire de playlists indisponible.")
        var added = 0
        for (recordId in recordIds) {
          val pos = pDao.nextPositionForPlaylist(playlistId)
          val inserted =
            pDao.insertPlaylistItem(
              PlaylistItemEntity(
                playlistId = playlistId,
                recordId = recordId,
                position = pos,
                addedAt = System.currentTimeMillis(),
              )
            )
          if (inserted > 0L) added++
        }
        if (added > 0) pDao.touchPlaylist(playlistId)
        added
      }
    }

  suspend fun removeRecordFromPlaylist(playlistId: Long, recordId: Long) {
    playlistDao?.removeItemFromPlaylist(playlistId, recordId)
  }

  suspend fun deletePlaylistWithUserConfirmation(playlistId: Long) {
    withContext(Dispatchers.IO) {
      playlistDao?.detachChildrenFromFolder(playlistId)
      playlistDao?.deletePlaylistByUserConfirmation(playlistId)
    }
  }

  suspend fun logUsageEvent(
    type: UsageEventType,
    platform: PlatformType,
    title: String,
    bytesTransferred: Long = 0L,
    durationMs: Long = 0L,
    wasWifi: Boolean = true,
  ) {
    withContext(Dispatchers.IO) {
      usageStatsDao?.insertEvent(
        UsageEventEntity(
          eventType = type.name,
          platform = platform.name,
          title = title.ifBlank { type.label }.take(120),
          bytesTransferred = bytesTransferred.coerceAtLeast(0L),
          durationMs = durationMs.coerceAtLeast(0L),
          wasWifi = wasWifi,
          timestampMs = System.currentTimeMillis(),
        )
      )
    }
  }

  suspend fun getCurrentMonthTransferredBytes(nowMillis: Long = System.currentTimeMillis()): Long =
    withContext(Dispatchers.IO) {
      val sinceMs = SmartLibraryAnalytics.computeMonthStartMillis(nowMillis)
      usageStatsDao?.sumBytesTransferredSince(sinceMs) ?: 0L
    }

  suspend fun getResumableInterruptedOrPausedRecords(): List<DownloadRecordEntity> =
    withContext(Dispatchers.IO) {
      dao.getAllRecordsSnapshot().filter { rec ->
        val status = DownloadStatus.fromName(rec.status)
        !rec.mediaUrl.isNullOrBlank() &&
          (status == DownloadStatus.PAUSED || status == DownloadStatus.NETWORK_ERROR)
      }
    }

  /**
   * Interruption recovery on app startup: transitions any active job left in DOWNLOADING, QUEUED,
   * or ANALYZING (after crash/kill/reboot) into PAUSED or NETWORK_ERROR while keeping all links,
   * metadata, and downloaded byte progress intact.
   */
  suspend fun recoverInterruptedOperations(): Int =
    withContext(Dispatchers.IO) {
      val interrupted = dao.getInterruptedRecordsSnapshot()
      if (interrupted.isEmpty()) return@withContext 0
      val now = System.currentTimeMillis()
      for (record in interrupted) {
        if (!record.mediaUrl.isNullOrBlank()) {
          dao.updateRecord(
            record.copy(
              status = DownloadStatus.PAUSED.name,
              failureCategory = FailureCategory.NETWORK.name,
              failureMessage =
                "Téléchargement interrompu lors de la session précédente — prêt à reprendre.",
              updatedAt = now,
            )
          )
        } else {
          dao.updateRecord(
            record.copy(
              status = DownloadStatus.NETWORK_ERROR.name,
              failureCategory = FailureCategory.NETWORK.name,
              failureMessage =
                "Analyse interrompue avant la fin — lien conservé pour réessayer.",
              updatedAt = now,
            )
          )
        }
      }
      interrupted.size
    }

  fun suggestBackupFileName(selective: Boolean = false): String =
    backupManager.suggestBackupFileName(selective = selective)

  suspend fun createProtectedSnapshot(reasonTag: String = "auto"): SnapshotSaveOutcome =
    withContext(Dispatchers.IO) {
      val vault =
        vaultManager
          ?: return@withContext SnapshotSaveOutcome.FailedPreservingExisting(
            "Coffre-fort local non initialisé."
          )
      val records = dao.getAllRecordsSnapshot()
      val playlists = playlistDao?.getAllPlaylistsSnapshot().orEmpty()
      val items = playlistDao?.getAllPlaylistItemsSnapshot().orEmpty()
      val events = usageStatsDao?.getAllEventsSnapshot().orEmpty()
      val settings = preferencesRepository?.getCurrentSettingsSnapshot() ?: UserSettings()
      vault.saveProtectedJsonSnapshot(
        records = records,
        playlists = playlists,
        playlistItems = items,
        settings = settings,
        reasonTag = reasonTag,
        usageEvents = events,
      )
    }

  suspend fun runScheduledBackupIfDue(force: Boolean = false, nowMillis: Long = System.currentTimeMillis()): SnapshotSaveOutcome? =
    withContext(Dispatchers.IO) {
      val prefs = preferencesRepository ?: return@withContext null
      val settings = prefs.getCurrentSettingsSnapshot()
      val freq = settings.scheduledBackupFrequency
      if (!force && freq == BackupScheduleFrequency.OFF) return@withContext null
      val due = force || settings.lastScheduledBackupAt <= 0L || (nowMillis - settings.lastScheduledBackupAt) >= freq.intervalMs
      if (!due) return@withContext null
      val outcome = createProtectedSnapshot(reasonTag = if (force) "scheduled_manual" else "scheduled")
      if (outcome is SnapshotSaveOutcome.Saved) {
        prefs.markScheduledBackupCompleted(nowMillis)
        logUsageEvent(
          type = UsageEventType.BACKUP_CREATED,
          platform = PlatformType.GENERIC_WEB,
          title = "Sauvegarde programmée (${freq.label})",
          bytesTransferred = outcome.info.file.length(),
        )
      }
      outcome
    }

  fun listVaultSnapshots(): List<VaultSnapshotInfo> = vaultManager?.listSnapshots().orEmpty()

  suspend fun exportBackupToUri(
    contentResolver: ContentResolver,
    destinationUri: Uri,
    appVersion: String = BuildConfig.VERSION_NAME,
  ): Result<Int> =
    exportSelectiveBackupToUri(
      contentResolver = contentResolver,
      destinationUri = destinationUri,
      options = SelectiveBackupOptions(),
      appVersion = appVersion,
    )

  suspend fun exportSelectiveBackupToUri(
    contentResolver: ContentResolver,
    destinationUri: Uri,
    options: SelectiveBackupOptions,
    appVersion: String = BuildConfig.VERSION_NAME,
  ): Result<Int> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(options.hasAnySelection) {
          "Sélectionnez au moins une catégorie de données à exporter."
        }
        val allRecords = dao.getAllRecordsSnapshot()
        val allPlaylists = playlistDao?.getAllPlaylistsSnapshot().orEmpty()
        val allItems = playlistDao?.getAllPlaylistItemsSnapshot().orEmpty()
        val allEvents = usageStatsDao?.getAllEventsSnapshot().orEmpty()

        val selectedPlaylists =
          if (!options.includeCollectionsAndPlaylists) {
            emptyList()
          } else if (options.restrictToPlaylistId != null) {
            allPlaylists.filter { it.id == options.restrictToPlaylistId }
          } else {
            allPlaylists
          }

        val allowedPlaylistIds = selectedPlaylists.map { it.id }.toSet()
        val selectedItems =
          if (!options.includeCollectionsAndPlaylists) emptyList()
          else allItems.filter { it.playlistId in allowedPlaylistIds }

        val restrictedRecordIds =
          if (options.restrictToPlaylistId != null) selectedItems.map { it.recordId }.toSet() else null

        val selectedRecords =
          if (!options.includeRecords) {
            emptyList()
          } else {
            allRecords.filter { rec ->
              val statusOk = !options.onlyCompletedRecords || rec.status == DownloadStatus.COMPLETED.name
              val playlistOk = restrictedRecordIds == null || rec.id in restrictedRecordIds
              statusOk && playlistOk
            }
          }

        val selectedEvents = if (options.includeUsageStatistics) allEvents else emptyList()
        val settings =
          if (options.includeSettingsAndEqualizer) {
            preferencesRepository?.getCurrentSettingsSnapshot()?.let { BackupUserSettings.from(it) }
          } else {
            null
          }

        if (selectedRecords.isEmpty() && selectedPlaylists.isEmpty() && selectedEvents.isEmpty() && settings == null) {
          throw IllegalStateException(
            "Aucune donnée correspondant à votre sélection (sauvegarde annulée pour éviter de créer un fichier vide)."
          )
        }

        val verifiedJson =
          backupManager.serializeBackup(
            records = selectedRecords,
            playlists = selectedPlaylists,
            playlistItems = selectedItems,
            usageEvents = selectedEvents,
            settings = settings,
            selectiveScope = options,
            appVersion = appVersion,
            appVersionCode = BuildConfig.VERSION_CODE,
          )
        backupManager.parseBackupVerified(verifiedJson).getOrThrow()

        contentResolver.openOutputStream(destinationUri, "wt")?.use { stream ->
          stream.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(verifiedJson)
            writer.flush()
          }
        }
          ?: contentResolver.openOutputStream(destinationUri)?.use { stream ->
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
              writer.write(verifiedJson)
              writer.flush()
            }
          }
          ?: throw IllegalStateException("Impossible d'ouvrir le fichier de destination.")

        if (options.includeRecords && options.restrictToPlaylistId == null && !options.onlyCompletedRecords) {
          vaultManager?.saveProtectedJsonSnapshot(
            records = allRecords,
            playlists = allPlaylists,
            playlistItems = allItems,
            settings = preferencesRepository?.getCurrentSettingsSnapshot() ?: UserSettings(),
            reasonTag = "export_copy",
            usageEvents = allEvents,
          )
        }

        selectedRecords.size
      }
    }

  suspend fun inspectBackupFromUri(
    contentResolver: ContentResolver,
    sourceUri: Uri,
    displayName: String = "sauvegarde.json",
  ): Result<BackupInspectionSummary> =
    withContext(Dispatchers.IO) {
      runCatching {
        contentResolver.openInputStream(sourceUri)?.use { stream ->
          backupManager.inspectBackupFromStream(stream, displayName).getOrThrow()
        } ?: throw IllegalStateException("Impossible de lire le fichier sélectionné.")
      }
    }

  suspend fun importBackupNonDestructive(
    contentResolver: ContentResolver,
    sourceUri: Uri,
  ): Result<BackupRestoreSummary> =
    withContext(Dispatchers.IO) {
      runCatching {
        val verified =
          contentResolver.openInputStream(sourceUri)?.use { stream ->
            backupManager.parseBackupVerifiedFromStream(stream).getOrThrow()
          } ?: throw IllegalStateException("Impossible de lire le fichier sélectionné.")

        applyVerifiedBackup(verified)
      }
    }

  suspend fun restoreFromLatestVaultSnapshot(): Result<BackupRestoreSummary> =
    withContext(Dispatchers.IO) {
      runCatching {
        val vault =
          vaultManager
            ?: throw IllegalStateException("Coffre-fort local non initialisé.")
        val verified = vault.loadLatestValidSnapshot().getOrThrow()
        applyVerifiedBackup(verified)
      }
    }

  internal suspend fun applyVerifiedBackup(verified: VerifiedBackupParse): BackupRestoreSummary {
    val payload = verified.payload
    require(
      payload.records.isNotEmpty() || payload.playlists.isNotEmpty() || payload.settings != null
    ) {
      "La sauvegarde est vide : restauration annulée pour protéger les données existantes."
    }

    // Create an automatic pre-restore safety snapshot before merging any external records
    val currentBefore = dao.getAllRecordsSnapshot()
    val currentPlaylistsBefore = playlistDao?.getAllPlaylistsSnapshot().orEmpty()
    if (currentBefore.isNotEmpty() || currentPlaylistsBefore.isNotEmpty()) {
      createProtectedSnapshot(reasonTag = "pre_restore")
    }

    val mergeWork: suspend () -> BackupRestoreSummary = {
      val currentRecords = dao.getAllRecordsSnapshot()
      val recordSigToId =
        currentRecords.associateBy(
          keySelector = {
            "${it.originalUrl}|${it.createdAt}|${it.status}|${it.localFileName.orEmpty()}"
          },
          valueTransform = { it.id },
        ).toMutableMap()

      val oldRecordIdToActualId = mutableMapOf<Long, Long>()
      var importedRecords = 0
      var skippedRecords = 0

      for (record in payload.records) {
        val sig =
          "${record.originalUrl}|${record.createdAt}|${record.status}|${record.localFileName.orEmpty()}"
        val existingId = recordSigToId[sig]
        if (existingId != null) {
          skippedRecords++
          if (record.id > 0L) oldRecordIdToActualId[record.id] = existingId
        } else {
          val newId = dao.insertRecord(record.copy(id = 0L))
          recordSigToId[sig] = newId
          if (record.id > 0L) oldRecordIdToActualId[record.id] = newId
          importedRecords++
        }
      }

      var importedPlaylists = 0
      var importedPlaylistItems = 0
      val pDao = playlistDao
      if (pDao != null) {
        val oldPlaylistIdToActualId = mutableMapOf<Long, Long>()
        data class RestoredPlaylistEntry(
          val source: PlaylistEntity,
          val actualId: Long,
          val wasInserted: Boolean,
        )
        val restoredEntries = mutableListOf<RestoredPlaylistEntry>()

        // Pass 1: insert or match every collection/folder with parentFolderId = null for new rows
        for (pl in payload.playlists) {
          val cleanedName = pl.name.trim()
          if (cleanedName.isBlank()) continue
          val existing = pDao.findByNameIgnoreCase(cleanedName)
          val actualPlaylistId: Long
          val wasInserted: Boolean
          if (existing != null) {
            actualPlaylistId = existing.id
            wasInserted = false
          } else {
            importedPlaylists++
            actualPlaylistId =
              pDao.insertPlaylist(
                pl.copy(
                  id = 0L,
                  name = cleanedName,
                  parentFolderId = null,
                )
              )
            wasInserted = true
          }
          if (pl.id > 0L) {
            oldPlaylistIdToActualId[pl.id] = actualPlaylistId
          }
          restoredEntries.add(
            RestoredPlaylistEntry(
              source = pl,
              actualId = actualPlaylistId,
              wasInserted = wasInserted,
            )
          )
        }

        // Pass 2: remap parentFolderId safely using full ID map, FOLDER validation & cycle checks
        val snapshotAfterPass1 = pDao.getAllPlaylistsSnapshot()
        val kindById =
          snapshotAfterPass1.associate {
            it.id to com.example.model.CollectionKind.fromName(it.kind)
          }
        val currentParentById =
          snapshotAfterPass1.associate { it.id to it.parentFolderId }.toMutableMap()

        val desiredParentByChild = mutableMapOf<Long, Long>()
        for (entry in restoredEntries) {
          val sourceParentId = entry.source.parentFolderId ?: continue
          val mappedParentId = oldPlaylistIdToActualId[sourceParentId] ?: continue
          if (mappedParentId == entry.actualId) continue
          if (kindById[mappedParentId] != com.example.model.CollectionKind.FOLDER) continue
          if (!entry.wasInserted && currentParentById[entry.actualId] != null) continue
          desiredParentByChild[entry.actualId] = mappedParentId
        }

        fun hasCycleWithCandidate(childId: Long, candidateParentId: Long): Boolean {
          val visited = mutableSetOf(childId)
          var cursor: Long? = candidateParentId
          while (cursor != null) {
            if (!visited.add(cursor)) return true
            cursor = desiredParentByChild[cursor] ?: currentParentById[cursor]
          }
          return false
        }

        for ((childId, parentId) in desiredParentByChild) {
          if (!hasCycleWithCandidate(childId, parentId)) {
            pDao.movePlaylistToFolder(childId, parentId)
            currentParentById[childId] = parentId
          }
        }

        for (item in payload.playlistItems) {
          val mappedPlaylistId = oldPlaylistIdToActualId[item.playlistId]
          val mappedRecordId = oldRecordIdToActualId[item.recordId]
          if (mappedPlaylistId != null && mappedRecordId != null) {
            val insertedId =
              pDao.insertPlaylistItem(
                item.copy(id = 0L, playlistId = mappedPlaylistId, recordId = mappedRecordId)
              )
            if (insertedId > 0L) {
              importedPlaylistItems++
            }
          }
        }
      }

      var importedUsageEvents = 0
      val uDao = usageStatsDao
      if (uDao != null && payload.usageEvents.isNotEmpty()) {
        val existingSigs =
          uDao.getAllEventsSnapshot()
            .map { "${it.eventType}|${it.timestampMs}|${it.platform}|${it.title}" }
            .toHashSet()
        for (ev in payload.usageEvents) {
          val sig = "${ev.eventType}|${ev.timestampMs}|${ev.platform}|${ev.title}"
          if (sig !in existingSigs) {
            uDao.insertEvent(ev.copy(id = 0L))
            existingSigs.add(sig)
            importedUsageEvents++
          }
        }
      }

      var settingsRestored = false
      if (payload.settings != null && preferencesRepository != null) {
        preferencesRepository.restoreSettings(payload.settings)
        settingsRestored = true
      }

      BackupRestoreSummary(
        importedCount = importedRecords,
        skippedDuplicates = skippedRecords,
        totalInFile = payload.records.size,
        importedPlaylists = importedPlaylists,
        importedPlaylistItems = importedPlaylistItems,
        importedUsageEvents = importedUsageEvents,
        settingsRestored = settingsRestored,
        checksumVerified = verified.checksumVerified,
      )
    }

    return if (database != null) {
      database.withTransaction { mergeWork() }
    } else {
      mergeWork()
    }
  }

  suspend fun runIntegrityAudit(
    contentResolver: ContentResolver,
    recoveredInterruptedCount: Int,
  ): VaultIntegrityReport =
    withContext(Dispatchers.IO) {
      val db =
        database
          ?: return@withContext VaultIntegrityReport(
            sqliteIntegrityOk = true,
            recoveredInterruptedCount = recoveredInterruptedCount,
          )
      val vault = vaultManager ?: throw IllegalStateException("Coffre-fort indisponible.")
      val records = dao.getAllRecordsSnapshot()
      val playlists = playlistDao?.getAllPlaylistsSnapshot().orEmpty()
      val items = playlistDao?.getAllPlaylistItemsSnapshot().orEmpty()
      vault.runIntegrityAudit(
        database = db,
        contentResolver = contentResolver,
        records = records,
        playlists = playlists,
        playlistItems = items,
        recoveredInterruptedCount = recoveredInterruptedCount,
      )
    }

  /**
   * Non-destructive index & order repair:
   * 1. Saves a pre-repair Vault snapshot before touching any index/order metadata.
   * 2. Normalizes sortOrder keys on download_records and position keys on playlist_items while
   *    preserving relative user order.
   * 3. Runs SQLite REINDEX & PRAGMA optimize + verifies PRAGMA integrity_check == ok and exact row
   *    preservation (zero deletions).
   */
  suspend fun repairIndexesWithoutDataLoss(): Result<IndexRepairOutcome> =
    withContext(Dispatchers.IO) {
      runCatching {
        val db = database ?: throw IllegalStateException("Base Room indisponible.")
        val recordsBefore = dao.getAllRecordsSnapshot()
        val playlistsBefore = playlistDao?.getAllPlaylistsSnapshot().orEmpty()
        val itemsBefore = playlistDao?.getAllPlaylistItemsSnapshot().orEmpty()

        val snapOutcome = createProtectedSnapshot(reasonTag = "pre_index_repair")
        val preSnapshotCreated = snapOutcome is SnapshotSaveOutcome.Saved

        var normalizedItemsCount = 0
        db.withTransaction {
          // 1. Re-index download_records sortOrder gaplessly (0..n-1) preserving existing visual order
          recordsBefore.forEachIndexed { index, record ->
            val targetOrder = index.toLong()
            if (record.sortOrder != targetOrder) {
              dao.updateSortOrder(record.id, targetOrder)
            }
          }

          // 2. Re-index playlist_items positions per playlist without altering membership
          val pDao = playlistDao
          if (pDao != null && itemsBefore.isNotEmpty()) {
            val grouped = itemsBefore.groupBy { it.playlistId }
            for ((_, groupItems) in grouped) {
              groupItems.forEachIndexed { pos, item ->
                if (item.position != pos) {
                  pDao.updateItemPosition(item.id, pos)
                  normalizedItemsCount++
                }
              }
            }
          }
        }

        // 3. Rebuild SQLite B-tree indexes cleanly & optimize planner statistics (zero row modification)
        var reindexOk = false
        var integrityOk = false
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL("REINDEX")
        sqlite.execSQL("PRAGMA optimize")
        reindexOk = true
        integrityOk =
          sqlite.query("PRAGMA integrity_check").use { cursor ->
            cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
          }

        val recordsAfterCount = dao.getAllRecordsSnapshot().size
        val playlistsAfterCount = playlistDao?.getAllPlaylistsSnapshot().orEmpty().size
        val zeroLoss =
          recordsAfterCount >= recordsBefore.size && playlistsAfterCount >= playlistsBefore.size

        val status =
          if (integrityOk && zeroLoss && reindexOk) MaintenanceStatus.OPERATIONAL
          else MaintenanceStatus.ISSUE_DETECTED

        val message =
          if (status == MaintenanceStatus.OPERATIONAL) {
            "Index SQLite & ordre personnalisé réparés sans perte : $recordsAfterCount lien(s), $playlistsAfterCount playlist(s) conservés (PRAGMA integrity_check = OK)."
          } else {
            "Alerte après réparation des index : intégrité SQLite = $integrityOk (${recordsBefore.size} -> $recordsAfterCount liens)."
          }

        IndexRepairOutcome(
          status = status,
          recordsBefore = recordsBefore.size,
          recordsAfter = recordsAfterCount,
          playlistsBefore = playlistsBefore.size,
          playlistsAfter = playlistsAfterCount,
          playlistItemsNormalized = normalizedItemsCount,
          reindexExecuted = reindexOk,
          integrityAfterOk = integrityOk,
          preRepairSnapshotCreated = preSnapshotCreated,
          message = message,
        )
      }
    }
}
