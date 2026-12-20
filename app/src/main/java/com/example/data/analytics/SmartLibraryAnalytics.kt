package com.example.data.analytics

import com.example.data.local.DownloadRecordEntity
import com.example.data.local.PlaylistWithCount
import com.example.data.local.UsageEventEntity
import com.example.data.local.UserSettings
import com.example.model.DailyActivityPoint
import com.example.model.DataCapStatus
import com.example.model.DetailedStatisticsReport
import com.example.model.DownloadStatus
import com.example.model.DuplicateCandidate
import com.example.model.DuplicateCluster
import com.example.model.DuplicateMatchReason
import com.example.model.ExtractedMedia
import com.example.model.PlatformType
import com.example.model.PlatformUsageStat
import com.example.model.StorageBreakdown
import com.example.model.UsageEventType
import com.example.model.UsageHistoryEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object SmartLibraryAnalytics {
  private val trackingQueryKeys =
    setOf("utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "fbclid", "igshid", "si", "ref")

  fun normalizeUrlKey(rawUrl: String?): String {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isBlank()) return ""
    val withoutFragment = trimmed.substringBefore('#')
    val base = withoutFragment.substringBefore('?').trimEnd('/')
    val query = withoutFragment.substringAfter('?', "")
    if (query.isBlank()) return base.lowercase(Locale.US)
    val keptParams =
      query
        .split('&')
        .mapNotNull { part ->
          val key = part.substringBefore('=').lowercase(Locale.US)
          if (key.isBlank() || key in trackingQueryKeys) null else part
        }
        .sorted()
    return if (keptParams.isEmpty()) base.lowercase(Locale.US)
    else "${base.lowercase(Locale.US)}?${keptParams.joinToString("&")}"
  }

  fun findDuplicateForUrl(
    rawUrl: String,
    records: List<DownloadRecordEntity>,
    excludeRecordId: Long? = null,
  ): DuplicateCandidate? {
    val norm = normalizeUrlKey(rawUrl)
    if (norm.isBlank()) return null
    val candidates =
      records.filter { rec ->
        (excludeRecordId == null || rec.id != excludeRecordId) &&
          (!rec.localFileDeleted || DownloadStatus.fromName(rec.status).isActive)
      }

    candidates.firstOrNull { normalizeUrlKey(it.originalUrl) == norm }?.let { match ->
      return DuplicateCandidate(match, DuplicateMatchReason.EXACT_URL)
    }
    candidates.firstOrNull { normalizeUrlKey(it.canonicalUrl) == norm }?.let { match ->
      return DuplicateCandidate(match, DuplicateMatchReason.CANONICAL_URL)
    }
    candidates.firstOrNull { normalizeUrlKey(it.mediaUrl) == norm }?.let { match ->
      return DuplicateCandidate(match, DuplicateMatchReason.MEDIA_STREAM_URL)
    }
    return null
  }

  fun findDuplicateForMedia(
    media: ExtractedMedia,
    records: List<DownloadRecordEntity>,
    excludeRecordId: Long? = null,
  ): DuplicateCandidate? {
    findDuplicateForUrl(media.originalUrl, records, excludeRecordId)?.let { return it }
    findDuplicateForUrl(media.canonicalUrl, records, excludeRecordId)?.let { return it }
    val normTitle = normalizeTitleKey(media.title)
    if (normTitle.length >= 6) {
      records
        .firstOrNull { rec ->
          (excludeRecordId == null || rec.id != excludeRecordId) &&
            !rec.localFileDeleted &&
            rec.platform == media.platform.name &&
            normalizeTitleKey(rec.title) == normTitle &&
            DownloadStatus.fromName(rec.status) == DownloadStatus.COMPLETED
        }
        ?.let { match ->
          return DuplicateCandidate(match, DuplicateMatchReason.TITLE_AND_PLATFORM)
        }
    }
    return null
  }

  fun findLibraryDuplicates(records: List<DownloadRecordEntity>): List<DuplicateCluster> {
    if (records.size < 2) return emptyList()
    val grouped =
      records.groupBy { rec ->
        val canonical = normalizeUrlKey(rec.canonicalUrl)
        val original = normalizeUrlKey(rec.originalUrl)
        val media = normalizeUrlKey(rec.mediaUrl)
        when {
          canonical.isNotBlank() -> "url:$canonical"
          original.isNotBlank() -> "url:$original"
          media.isNotBlank() -> "url:$media"
          else -> "title:${rec.platform}:${normalizeTitleKey(rec.title)}"
        }
      }
    return grouped
      .filter { (_, list) -> list.size > 1 }
      .map { (key, list) ->
        DuplicateCluster(
          key = key,
          displayTitle = list.first().title.ifBlank { list.first().originalUrl },
          records = list.sortedByDescending { it.updatedAt },
        )
      }
      .sortedByDescending { it.records.size }
  }

  private fun normalizeTitleKey(title: String?): String =
    title
      ?.lowercase(Locale.US)
      ?.replace(Regex("""[^a-z0-9]"""), "")
      .orEmpty()

  fun computeMonthStartMillis(nowMillis: Long = System.currentTimeMillis()): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = nowMillis
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
  }

  fun computeDataCapStatus(
    settings: UserSettings,
    usedBytesThisMonth: Long,
  ): DataCapStatus {
    val limitBytes = settings.monthlyDataLimitMb.toLong().coerceAtLeast(100L) * 1024L * 1024L
    val safeUsed = usedBytesThisMonth.coerceAtLeast(0L)
    val remaining = (limitBytes - safeUsed).coerceAtLeast(0L)
    val fraction = (safeUsed.toDouble() / limitBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    val reached = settings.dataSaverEnabled && safeUsed >= limitBytes
    return DataCapStatus(
      enabled = settings.dataSaverEnabled,
      usedBytesThisMonth = safeUsed,
      limitBytesPerMonth = limitBytes,
      remainingBytes = remaining,
      isLimitReached = reached,
      usageFraction = fraction,
    )
  }

  fun buildDetailedStatisticsReport(
    records: List<DownloadRecordEntity>,
    collections: List<PlaylistWithCount>,
    usageEvents: List<UsageEventEntity>,
    settings: UserSettings,
    usedBytesThisMonth: Long,
    cacheBytes: Long,
    vaultBackupBytes: Long,
    deviceAvailableBytes: Long,
    deviceTotalBytes: Long,
    nowMillis: Long = System.currentTimeMillis(),
  ): DetailedStatisticsReport {
    val completed = records.filter { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED }
    val activeLocalCompleted = completed.filter { !it.localFileDeleted }

    val bytesFromRecords =
      completed.sumOf { rec ->
        when {
          rec.totalBytes > 0L -> rec.totalBytes
          rec.downloadedBytes > 0L -> rec.downloadedBytes
          else -> 0L
        }
      }
    val bytesFromEvents =
      usageEvents
        .filter { it.eventType == UsageEventType.DOWNLOAD_COMPLETED.name && it.bytesTransferred > 0L }
        .sumOf { it.bytesTransferred }
    val totalDownloadedBytes = maxOf(bytesFromRecords, bytesFromEvents)

    val sevenDaysAgo = nowMillis - 7L * 24L * 60L * 60L * 1000L
    val thirtyDaysAgo = nowMillis - 30L * 24L * 60L * 60L * 1000L

    val last7RecordBytes =
      completed.filter { it.updatedAt >= sevenDaysAgo }.sumOf { maxOf(0L, it.totalBytes, it.downloadedBytes) }
    val last7EventBytes =
      usageEvents.filter { it.timestampMs >= sevenDaysAgo && it.bytesTransferred > 0L }.sumOf { it.bytesTransferred }
    val downloadedLast7DaysBytes = maxOf(last7RecordBytes, last7EventBytes)

    val last30RecordBytes =
      completed.filter { it.updatedAt >= thirtyDaysAgo }.sumOf { maxOf(0L, it.totalBytes, it.downloadedBytes) }
    val last30EventBytes =
      usageEvents.filter { it.timestampMs >= thirtyDaysAgo && it.bytesTransferred > 0L }.sumOf { it.bytesTransferred }
    val downloadedLast30DaysBytes = maxOf(last30RecordBytes, last30EventBytes)

    val completionRate =
      if (records.isEmpty()) 0
      else ((completed.size * 100.0) / records.size.toDouble()).toInt().coerceIn(0, 100)

    val totalPlaybackMs =
      maxOf(
        records.sumOf { it.lastPlaybackPositionMs.coerceAtLeast(0L) },
        usageEvents.filter { it.eventType == UsageEventType.PLAYBACK_SESSION.name }.sumOf { it.durationMs.coerceAtLeast(0L) },
      )

    var videoBytes = 0L
    var audioBytes = 0L
    var imageBytes = 0L
    var otherBytes = 0L
    for (rec in activeLocalCompleted) {
      val sz = maxOf(0L, rec.totalBytes, rec.downloadedBytes)
      val mime = rec.mimeType?.lowercase(Locale.US).orEmpty()
      when {
        mime.startsWith("video/") -> videoBytes += sz
        mime.startsWith("audio/") -> audioBytes += sz
        mime.startsWith("image/") -> imageBytes += sz
        else -> otherBytes += sz
      }
    }

    val storageBreakdown =
      StorageBreakdown(
        videoBytes = videoBytes,
        audioBytes = audioBytes,
        imageBytes = imageBytes,
        otherMediaBytes = otherBytes,
        cacheBytes = cacheBytes.coerceAtLeast(0L),
        vaultBackupBytes = vaultBackupBytes.coerceAtLeast(0L),
        deviceAvailableBytes = deviceAvailableBytes.coerceAtLeast(0L),
        deviceTotalBytes = deviceTotalBytes.coerceAtLeast(0L),
        minFreeReserveBytes = settings.minFreeStorageMb.toLong() * 1024L * 1024L,
      )

    val totalLinkDenom = records.size.coerceAtLeast(1)
    val platformStats =
      PlatformType.entries
        .map { platform ->
          val platRecords = records.filter { it.platform == platform.name }
          val platCompleted = platRecords.filter { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED }
          val platBytes =
            platCompleted.sumOf { maxOf(0L, it.totalBytes, it.downloadedBytes) }
          PlatformUsageStat(
            platform = platform,
            totalLinks = platRecords.size,
            completedDownloads = platCompleted.size,
            downloadedBytes = platBytes,
            shareFraction = (platRecords.size.toFloat() / totalLinkDenom.toFloat()).coerceIn(0f, 1f),
          )
        }
        .filter { it.totalLinks > 0 }
        .sortedByDescending { it.totalLinks }

    val dayFmt = SimpleDateFormat("dd/MM", Locale.FRANCE)
    val cal = Calendar.getInstance()
    val dailyPoints =
      (6 downTo 0).map { daysBack ->
        cal.timeInMillis = nowMillis - daysBack * 24L * 60L * 60L * 1000L
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val dayStart = cal.timeInMillis
        val dayEnd = dayStart + 24L * 60L * 60L * 1000L
        val dayEvents = usageEvents.filter { it.timestampMs in dayStart until dayEnd }
        val dayRecords = completed.filter { it.updatedAt in dayStart until dayEnd }
        val dayBytes =
          maxOf(
            dayEvents.sumOf { it.bytesTransferred.coerceAtLeast(0L) },
            dayRecords.sumOf { maxOf(0L, it.totalBytes, it.downloadedBytes) },
          )
        val eventCount = maxOf(dayEvents.size, dayRecords.size)
        DailyActivityPoint(
          dayLabel = dayFmt.format(Date(dayStart)),
          downloadedBytes = dayBytes,
          eventsCount = eventCount,
        )
      }

    val recentHistory =
      if (usageEvents.isNotEmpty()) {
        usageEvents.take(25).map { ev ->
          UsageHistoryEntry(
            id = ev.id,
            eventType = UsageEventType.fromName(ev.eventType),
            platform = PlatformType.fromName(ev.platform),
            title = ev.title,
            bytesTransferred = ev.bytesTransferred,
            durationMs = ev.durationMs,
            timestampMs = ev.timestampMs,
          )
        }
      } else {
        records.sortedByDescending { it.updatedAt }.take(15).map { rec ->
          val type =
            when (DownloadStatus.fromName(rec.status)) {
              DownloadStatus.COMPLETED -> UsageEventType.DOWNLOAD_COMPLETED
              DownloadStatus.ANALYZED -> UsageEventType.LINK_ANALYZED
              else -> UsageEventType.DOWNLOAD_FAILED
            }
          UsageHistoryEntry(
            id = rec.id,
            eventType = type,
            platform = PlatformType.fromName(rec.platform),
            title = rec.title,
            bytesTransferred = maxOf(0L, rec.totalBytes, rec.downloadedBytes),
            durationMs = rec.lastPlaybackPositionMs,
            timestampMs = rec.updatedAt,
          )
        }
      }

    return DetailedStatisticsReport(
      generatedAt = nowMillis,
      totalDownloadedBytes = totalDownloadedBytes,
      downloadedLast7DaysBytes = downloadedLast7DaysBytes,
      downloadedLast30DaysBytes = downloadedLast30DaysBytes,
      totalLinksCount = records.size,
      completedDownloadsCount = completed.size,
      completionRatePercent = completionRate,
      totalPlaybackTimeMs = totalPlaybackMs,
      collectionsCount = collections.size,
      duplicateClustersCount = findLibraryDuplicates(records).size,
      storageBreakdown = storageBreakdown,
      platformStats = platformStats,
      dailyActivity = dailyPoints,
      recentEvents = recentHistory,
      dataCapStatus = computeDataCapStatus(settings, usedBytesThisMonth),
    )
  }
}
