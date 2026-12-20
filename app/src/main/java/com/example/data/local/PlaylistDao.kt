package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.model.CollectionKind
import kotlinx.coroutines.flow.Flow

data class PlaylistWithCount(
  val id: Long,
  val name: String,
  val description: String?,
  val kind: String = CollectionKind.PLAYLIST.name,
  val parentFolderId: Long? = null,
  val categoryTag: String? = null,
  val colorHex: Long = 0xFFFF9E43L,
  val createdAt: Long,
  val updatedAt: Long,
  val itemCount: Int,
) {
  val collectionKind: CollectionKind
    get() = CollectionKind.fromName(kind)
}

@Dao
interface PlaylistDao {
  @Query(
    """
    SELECT p.id, p.name, p.description, p.kind, p.parentFolderId, p.categoryTag, p.colorHex,
           p.createdAt, p.updatedAt, COUNT(pi.id) AS itemCount
    FROM playlists p
    LEFT JOIN playlist_items pi ON p.id = pi.playlistId
    GROUP BY p.id
    ORDER BY CASE WHEN p.kind = 'FOLDER' THEN 0 ELSE 1 END, p.updatedAt DESC
    """
  )
  fun observePlaylistsWithCounts(): Flow<List<PlaylistWithCount>>

  @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
  suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

  @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
  suspend fun getPlaylistById(playlistId: Long): PlaylistEntity?

  @Query("SELECT * FROM playlist_items ORDER BY playlistId ASC, position ASC, addedAt ASC")
  suspend fun getAllPlaylistItemsSnapshot(): List<PlaylistItemEntity>

  @Query("SELECT recordId FROM playlist_items WHERE playlistId = :playlistId ORDER BY position ASC, addedAt ASC")
  fun observeRecordIdsForPlaylist(playlistId: Long): Flow<List<Long>>

  @Query("SELECT * FROM playlists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
  suspend fun findByNameIgnoreCase(name: String): PlaylistEntity?

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertPlaylist(playlist: PlaylistEntity): Long

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertPlaylistItem(item: PlaylistItemEntity): Long

  @Query(
    "UPDATE playlists SET name = :name, description = :description, kind = :kind, parentFolderId = :parentFolderId, categoryTag = :categoryTag, colorHex = :colorHex, updatedAt = :updatedAt WHERE id = :playlistId"
  )
  suspend fun updatePlaylistMetadata(
    playlistId: Long,
    name: String,
    description: String?,
    kind: String,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("UPDATE playlists SET parentFolderId = :parentFolderId, updatedAt = :updatedAt WHERE id = :playlistId")
  suspend fun movePlaylistToFolder(
    playlistId: Long,
    parentFolderId: Long?,
    updatedAt: Long = System.currentTimeMillis(),
  )

  @Query("UPDATE playlists SET parentFolderId = NULL WHERE parentFolderId = :folderId")
  suspend fun detachChildrenFromFolder(folderId: Long)

  @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :playlistId")
  suspend fun nextPositionForPlaylist(playlistId: Long): Int

  @Query("UPDATE playlists SET updatedAt = :updatedAt WHERE id = :playlistId")
  suspend fun touchPlaylist(playlistId: Long, updatedAt: Long = System.currentTimeMillis())

  @Query("UPDATE playlist_items SET position = :position WHERE id = :itemId")
  suspend fun updateItemPosition(itemId: Long, position: Int)

  @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND recordId = :recordId")
  suspend fun removeItemFromPlaylist(playlistId: Long, recordId: Long)

  @Query("DELETE FROM playlists WHERE id = :playlistId")
  suspend fun deletePlaylistByUserConfirmation(playlistId: Long)
}
