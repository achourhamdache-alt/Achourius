package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadRecordDao {
  @Query("SELECT * FROM download_records ORDER BY sortOrder ASC, updatedAt DESC, id DESC")
  fun observeAllRecords(): Flow<List<DownloadRecordEntity>>

  @Query("SELECT * FROM download_records ORDER BY sortOrder ASC, updatedAt DESC, id DESC")
  suspend fun getAllRecordsSnapshot(): List<DownloadRecordEntity>

  @Query("SELECT * FROM download_records WHERE id = :id LIMIT 1")
  suspend fun getById(id: Long): DownloadRecordEntity?

  @Query("SELECT * FROM download_records WHERE id IN (:ids)")
  suspend fun getByIds(ids: List<Long>): List<DownloadRecordEntity>

  @Query("SELECT * FROM download_records WHERE originalUrl = :url ORDER BY updatedAt DESC LIMIT 1")
  suspend fun findLatestByOriginalUrl(url: String): DownloadRecordEntity?

  @Query("SELECT MIN(sortOrder) FROM download_records")
  suspend fun getMinSortOrder(): Long?

  @Query("SELECT COUNT(*) FROM download_records")
  fun observeTotalCount(): Flow<Int>

  @Query("SELECT COUNT(*) FROM download_records WHERE status = 'COMPLETED'")
  fun observeCompletedCount(): Flow<Int>

  @Query("SELECT COUNT(*) FROM download_records WHERE isFavorite = 1")
  fun observeFavoriteCount(): Flow<Int>

  @Query(
    "SELECT COUNT(*) FROM download_records WHERE status IN ('FAILED', 'AUTH_REQUIRED', 'DRM_BLOCKED', 'PRIVATE_UNAVAILABLE', 'NETWORK_ERROR')"
  )
  fun observePreservedFailedCount(): Flow<Int>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertRecord(record: DownloadRecordEntity): Long

  @Update suspend fun updateRecord(record: DownloadRecordEntity)

  @Query("UPDATE download_records SET sortOrder = :sortOrder WHERE id = :id")
  suspend fun updateSortOrder(id: Long, sortOrder: Long)

  @Query("UPDATE download_records SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :id")
  suspend fun updateFavorite(
    id: Long,
    isFavorite: Boolean,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("UPDATE download_records SET priority = :priority, updatedAt = :updatedAt WHERE id = :id")
  suspend fun updatePriority(
    id: Long,
    priority: Int,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("UPDATE download_records SET priority = :priority, updatedAt = :updatedAt WHERE id IN (:ids)")
  suspend fun updatePriorityForIds(
    ids: List<Long>,
    priority: Int,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query(
    "UPDATE download_records SET localFileDeleted = :deleted, updatedAt = :updatedAt WHERE id = :id"
  )
  suspend fun markLocalFileDeleted(
    id: Long,
    deleted: Boolean,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query(
    "UPDATE download_records SET lastPlaybackPositionMs = :positionMs, lastDurationMs = :durationMs, lastPlaybackSpeed = :speed WHERE id = :id"
  )
  suspend fun updatePlaybackState(
    id: Long,
    positionMs: Long,
    durationMs: Long,
    speed: Float,
  )

  @Query("UPDATE download_records SET externalSubtitleUri = :subtitleUri WHERE id = :id")
  suspend fun updateExternalSubtitleUri(id: Long, subtitleUri: String?)

  @Query(
    "UPDATE download_records SET status = :status, progressPercent = :progress, downloadedBytes = :downloaded, totalBytes = :total, updatedAt = :updatedAt WHERE id = :id"
  )
  suspend fun updateProgress(
    id: Long,
    status: String,
    progress: Int,
    downloaded: Long,
    total: Long,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query(
    "UPDATE download_records SET status = 'COMPLETED', progressPercent = 100, downloadedBytes = :totalBytes, totalBytes = :totalBytes, localContentUri = :contentUri, localFileName = :fileName, localFileDeleted = 0, failureCategory = NULL, failureMessage = NULL, updatedAt = :updatedAt WHERE id = :id"
  )
  suspend fun markCompleted(
    id: Long,
    totalBytes: Long,
    contentUri: String,
    fileName: String,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query(
    "UPDATE download_records SET status = :status, failureCategory = :category, failureMessage = :message, updatedAt = :updatedAt WHERE id = :id"
  )
  suspend fun markFailurePreservingRecord(
    id: Long,
    status: String,
    category: String,
    message: String,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("SELECT * FROM download_records WHERE status IN ('DOWNLOADING', 'QUEUED', 'ANALYZING')")
  suspend fun getInterruptedRecordsSnapshot(): List<DownloadRecordEntity>

  @Query("SELECT * FROM download_records WHERE status = 'QUEUED' ORDER BY priority DESC, sortOrder ASC, updatedAt ASC")
  suspend fun getQueuedRecordsByPriorityAndOrder(): List<DownloadRecordEntity>

  @Query("SELECT * FROM download_records WHERE status = 'COMPLETED'")
  suspend fun getCompletedRecordsSnapshot(): List<DownloadRecordEntity>

  @Query("DELETE FROM download_records WHERE id = :id")
  suspend fun deleteRecordByUserConfirmation(id: Long)

  @Query("DELETE FROM download_records WHERE id IN (:ids)")
  suspend fun deleteRecordsByUserConfirmation(ids: List<Long>)
}
