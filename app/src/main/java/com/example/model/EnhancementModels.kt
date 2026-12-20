package com.example.model

import com.example.data.local.DownloadRecordEntity
import com.squareup.moshi.JsonClass

enum class CollectionKind(val label: String) {
  COLLECTION("Collection"),
  FOLDER("Dossier"),
  CATEGORY("Catégorie"),
  PLAYLIST("Playlist");

  companion object {
    fun fromName(value: String?): CollectionKind =
      entries.firstOrNull { it.name == value } ?: PLAYLIST
  }
}

enum class BackupScheduleFrequency(val label: String, val intervalMs: Long) {
  OFF("Désactivée", 0L),
  ON_CHANGE("Automatique (après modifications)", 30 * 60_000L),
  DAILY("Quotidienne (24 h)", 24L * 60L * 60L * 1000L),
  WEEKLY("Hebdomadaire (7 jours)", 7L * 24L * 60L * 60L * 1000L);

  companion object {
    fun fromName(value: String?): BackupScheduleFrequency =
      entries.firstOrNull { it.name == value } ?: DAILY
  }
}

@JsonClass(generateAdapter = true)
data class SelectiveBackupOptions(
  val includeRecords: Boolean = true,
  val includeCollectionsAndPlaylists: Boolean = true,
  val includeUsageStatistics: Boolean = true,
  val includeSettingsAndEqualizer: Boolean = true,
  val onlyCompletedRecords: Boolean = false,
  val restrictToPlaylistId: Long? = null,
) {
  val hasAnySelection: Boolean
    get() =
      includeRecords ||
        includeCollectionsAndPlaylists ||
        includeUsageStatistics ||
        includeSettingsAndEqualizer
}

data class BackupInspectionSummary(
  val fileName: String,
  val formatVersion: Int,
  val schemaVersion: Int,
  val exportedAt: Long,
  val appVersion: String,
  val checksumValid: Boolean,
  val checksumSha256: String?,
  val recordCount: Int,
  val collectionCount: Int,
  val playlistItemCount: Int,
  val usageEventCount: Int,
  val hasSettings: Boolean,
)

enum class DuplicateMatchReason(val label: String) {
  EXACT_URL("Lien exact déjà présent"),
  CANONICAL_URL("Même URL canonique détectée"),
  MEDIA_STREAM_URL("Même flux multimédia"),
  TITLE_AND_PLATFORM("Titre similaire sur la même plateforme"),
}

data class DuplicateCandidate(
  val existingRecord: DownloadRecordEntity,
  val reason: DuplicateMatchReason,
)

data class DuplicateCluster(
  val key: String,
  val displayTitle: String,
  val records: List<DownloadRecordEntity>,
)

data class DataCapStatus(
  val enabled: Boolean,
  val usedBytesThisMonth: Long,
  val limitBytesPerMonth: Long,
  val remainingBytes: Long,
  val isLimitReached: Boolean,
  val usageFraction: Float,
)

enum class UsageEventType(val label: String) {
  LINK_ANALYZED("Lien analysé"),
  DOWNLOAD_COMPLETED("Téléchargement terminé"),
  DOWNLOAD_FAILED("Téléchargement interrompu"),
  PLAYBACK_SESSION("Session de lecture"),
  BROWSER_CAPTURE("Capture navigateur"),
  BACKUP_CREATED("Sauvegarde créée");

  companion object {
    fun fromName(value: String?): UsageEventType =
      entries.firstOrNull { it.name == value } ?: LINK_ANALYZED
  }
}

data class PlatformUsageStat(
  val platform: PlatformType,
  val totalLinks: Int,
  val completedDownloads: Int,
  val downloadedBytes: Long,
  val shareFraction: Float,
)

data class DailyActivityPoint(
  val dayLabel: String,
  val downloadedBytes: Long,
  val eventsCount: Int,
)

data class StorageBreakdown(
  val videoBytes: Long,
  val audioBytes: Long,
  val imageBytes: Long,
  val otherMediaBytes: Long,
  val cacheBytes: Long,
  val vaultBackupBytes: Long,
  val deviceAvailableBytes: Long,
  val deviceTotalBytes: Long,
  val minFreeReserveBytes: Long,
) {
  val totalTrackedMediaBytes: Long
    get() = videoBytes + audioBytes + imageBytes + otherMediaBytes
}

data class UsageHistoryEntry(
  val id: Long,
  val eventType: UsageEventType,
  val platform: PlatformType,
  val title: String,
  val bytesTransferred: Long,
  val durationMs: Long,
  val timestampMs: Long,
)

data class DetailedStatisticsReport(
  val generatedAt: Long,
  val totalDownloadedBytes: Long,
  val downloadedLast7DaysBytes: Long,
  val downloadedLast30DaysBytes: Long,
  val totalLinksCount: Int,
  val completedDownloadsCount: Int,
  val completionRatePercent: Int,
  val totalPlaybackTimeMs: Long,
  val collectionsCount: Int,
  val duplicateClustersCount: Int,
  val storageBreakdown: StorageBreakdown,
  val platformStats: List<PlatformUsageStat>,
  val dailyActivity: List<DailyActivityPoint>,
  val recentEvents: List<UsageHistoryEntry>,
  val dataCapStatus: DataCapStatus,
)
