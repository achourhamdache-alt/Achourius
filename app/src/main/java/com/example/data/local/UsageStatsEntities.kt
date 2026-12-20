package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.flow.Flow

@JsonClass(generateAdapter = true)
@Entity(
  tableName = "usage_events",
  indices =
    [
      Index(value = ["timestampMs"]),
      Index(value = ["eventType"]),
      Index(value = ["platform"]),
    ],
)
data class UsageEventEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val eventType: String,
  val platform: String,
  val title: String,
  val bytesTransferred: Long = 0L,
  val durationMs: Long = 0L,
  val wasWifi: Boolean = true,
  val timestampMs: Long = System.currentTimeMillis(),
)

@Dao
interface UsageStatsDao {
  @Query("SELECT * FROM usage_events ORDER BY timestampMs DESC LIMIT :limit")
  fun observeRecentEvents(limit: Int = 100): Flow<List<UsageEventEntity>>

  @Query("SELECT * FROM usage_events ORDER BY timestampMs DESC")
  fun observeAllEvents(): Flow<List<UsageEventEntity>>

  @Query("SELECT * FROM usage_events ORDER BY timestampMs DESC")
  suspend fun getAllEventsSnapshot(): List<UsageEventEntity>

  @Query(
    "SELECT COALESCE(SUM(bytesTransferred), 0) FROM usage_events WHERE timestampMs >= :sinceMs AND bytesTransferred > 0"
  )
  suspend fun sumBytesTransferredSince(sinceMs: Long): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertEvent(event: UsageEventEntity): Long

  @Query("DELETE FROM usage_events WHERE timestampMs < :olderThanMs")
  suspend fun pruneOldEvents(olderThanMs: Long)
}
