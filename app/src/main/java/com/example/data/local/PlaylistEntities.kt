package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.CollectionKind
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
@Entity(
  tableName = "playlists",
  indices = [Index(value = ["name"], unique = true)],
)
data class PlaylistEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val name: String,
  val description: String? = null,
  val kind: String = CollectionKind.PLAYLIST.name,
  val parentFolderId: Long? = null,
  val categoryTag: String? = null,
  val colorHex: Long = 0xFFFF9E43L,
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
@Entity(
  tableName = "playlist_items",
  foreignKeys = [
    ForeignKey(
      entity = PlaylistEntity::class,
      parentColumns = ["id"],
      childColumns = ["playlistId"],
      onDelete = ForeignKey.CASCADE,
    ),
    ForeignKey(
      entity = DownloadRecordEntity::class,
      parentColumns = ["id"],
      childColumns = ["recordId"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [
    Index(value = ["playlistId", "recordId"], unique = true),
    Index(value = ["recordId"]),
  ],
)
data class PlaylistItemEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val playlistId: Long,
  val recordId: Long,
  val position: Int = 0,
  val addedAt: Long = System.currentTimeMillis(),
)
