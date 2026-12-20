package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.DownloadPriority
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
@Entity(
  tableName = "download_records",
  indices =
    [
      Index(value = ["originalUrl"]),
      Index(value = ["status"]),
      Index(value = ["updatedAt"]),
      Index(value = ["sortOrder"]),
      Index(value = ["isFavorite"]),
    ],
)
data class DownloadRecordEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val originalUrl: String,
  val canonicalUrl: String? = null,
  val platform: String,
  val title: String,
  val description: String? = null,
  val author: String? = null,
  val publishedAt: String? = null,
  val thumbnailUrl: String? = null,
  val mediaUrl: String? = null,
  val qualityLabel: String? = null,
  val mimeType: String? = null,
  val status: String,
  val priority: Int = DownloadPriority.NORMAL.level,
  val sortOrder: Long = 0L,
  val isFavorite: Boolean = false,
  val failureCategory: String? = null,
  val failureMessage: String? = null,
  val progressPercent: Int = 0,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = -1L,
  val localContentUri: String? = null,
  val localFileName: String? = null,
  val localFileDeleted: Boolean = false,
  val lastPlaybackPositionMs: Long = 0L,
  val lastDurationMs: Long = 0L,
  val lastPlaybackSpeed: Float = 1.0f,
  val externalSubtitleUri: String? = null,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
)
