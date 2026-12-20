package com.example.model

/**
 * Presentation modes available in the redesigned History section.
 * [HYBRID] is the default mode combining immersive publications and visual gallery blocks.
 */
enum class HistoryViewMode(val label: String, val shortLabel: String) {
  HYBRID("Vue hybride", "Hybride"),
  FEED("Publications", "Publications"),
  GALLERY("Galerie", "Galerie");

  companion object {
    fun fromName(name: String?): HistoryViewMode =
      entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: HYBRID
  }
}

/**
 * Combinable date filter for the History section.
 */
enum class HistoryDateFilter(val label: String) {
  ALL("Toutes dates"),
  TODAY("Aujourd'hui"),
  LAST_7_DAYS("7 derniers jours"),
  LAST_30_DAYS("30 derniers jours"),
  OLDER("Plus ancien");

  fun matches(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (this == ALL) return true
    val ageMs = (nowMs - timestampMs).coerceAtLeast(0L)
    val dayMs = 86_400_000L
    return when (this) {
      ALL -> true
      TODAY -> ageMs < dayMs
      LAST_7_DAYS -> ageMs < 7L * dayMs
      LAST_30_DAYS -> ageMs < 30L * dayMs
      OLDER -> ageMs >= 30L * dayMs
    }
  }
}

/**
 * Renderable block inside the History LazyColumn. Every DownloadRecordEntity appears in
 * exactly one block, preserving exact sort order and enabling stable Compose keys.
 */
sealed interface HistoryLayoutBlock {
  val stableKey: String
  val contentType: String
  val recordIds: List<Long>

  data class FeedPostBlock(
    val record: com.example.data.local.DownloadRecordEntity,
    val displayIndex: Int,
  ) : HistoryLayoutBlock {
    override val stableKey: String = "feed_${record.id}"
    override val contentType: String = "feed_post"
    override val recordIds: List<Long> = listOf(record.id)
  }

  data class FeedRowBlock(
    val records: List<com.example.data.local.DownloadRecordEntity>,
    val columns: Int,
    val rowIndex: Int,
  ) : HistoryLayoutBlock {
    override val stableKey: String = "feed_row_${records.joinToString("_") { it.id.toString() }}"
    override val contentType: String = "feed_row"
    override val recordIds: List<Long> = records.map { it.id }
  }

  data class GalleryRowBlock(
    val records: List<com.example.data.local.DownloadRecordEntity>,
    val columns: Int,
    val rowIndex: Int,
  ) : HistoryLayoutBlock {
    override val stableKey: String = "gallery_row_${records.joinToString("_") { it.id.toString() }}"
    override val contentType: String = "gallery_row"
    override val recordIds: List<Long> = records.map { it.id }
  }
}
