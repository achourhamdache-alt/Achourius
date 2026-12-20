package com.example.ui.components.history

import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadStatus
import com.example.model.HistoryLayoutBlock
import com.example.model.HistoryViewMode

/**
 * Pure adaptive layout builder for the History screen.
 *
 * Guarantees:
 * - Every input record appears exactly once, in exact input order.
 * - Zero mutations to Room records.
 * - Smartphone (< 600.dp): Publications 1 col, Gallery 2 cols (1 col if < 340.dp),
 *   Hybrid alternates 2 Publications → 4 Gallery (2x2) → 1 Publication → 4 Gallery…
 * - Tablet (600..839.dp): Publications 2 cols, Gallery 3 cols,
 *   Hybrid alternates 2 Publications (paired row) → 3-col Gallery row…
 * - Large/landscape (>= 840.dp): Publications 2 cols, Gallery 4 cols,
 *   Hybrid alternates 2 Publications (paired row) → 4-col Gallery row…
 */
object HistoryHybridLayoutBuilder {

  const val COMPACT_SINGLE_COLUMN_THRESHOLD_DP = 340
  const val TABLET_MEDIUM_THRESHOLD_DP = 600
  const val TABLET_EXPANDED_THRESHOLD_DP = 840

  fun galleryColumnsForWidth(maxWidthDp: Int): Int =
    when {
      maxWidthDp < COMPACT_SINGLE_COLUMN_THRESHOLD_DP -> 1
      maxWidthDp < TABLET_MEDIUM_THRESHOLD_DP -> 2
      maxWidthDp < TABLET_EXPANDED_THRESHOLD_DP -> 3
      else -> 4
    }

  fun feedColumnsForWidth(maxWidthDp: Int): Int =
    when {
      maxWidthDp < TABLET_MEDIUM_THRESHOLD_DP -> 1
      else -> 2
    }

  fun buildBlocks(
    records: List<DownloadRecordEntity>,
    viewMode: HistoryViewMode,
    maxWidthDp: Int,
    forceLinearList: Boolean = false,
  ): List<HistoryLayoutBlock> {
    if (records.isEmpty()) return emptyList()

    if (forceLinearList) {
      return records.mapIndexed { idx, record ->
        HistoryLayoutBlock.FeedPostBlock(record = record, displayIndex = idx)
      }
    }

    val galleryCols = galleryColumnsForWidth(maxWidthDp)
    val feedCols = feedColumnsForWidth(maxWidthDp)

    return when (viewMode) {
      HistoryViewMode.FEED -> buildFeedBlocks(records, feedCols)
      HistoryViewMode.GALLERY -> buildGalleryBlocks(records, galleryCols)
      HistoryViewMode.HYBRID -> buildHybridBlocks(records, feedCols, galleryCols)
    }
  }

  private fun buildFeedBlocks(
    records: List<DownloadRecordEntity>,
    feedCols: Int,
  ): List<HistoryLayoutBlock> {
    if (feedCols <= 1) {
      return records.mapIndexed { idx, record ->
        HistoryLayoutBlock.FeedPostBlock(record = record, displayIndex = idx)
      }
    }
    return records.chunked(feedCols).mapIndexed { rowIdx, chunk ->
      if (chunk.size == 1) {
        HistoryLayoutBlock.FeedPostBlock(record = chunk.first(), displayIndex = rowIdx * feedCols)
      } else {
        HistoryLayoutBlock.FeedRowBlock(records = chunk, columns = feedCols, rowIndex = rowIdx)
      }
    }
  }

  private fun buildGalleryBlocks(
    records: List<DownloadRecordEntity>,
    galleryCols: Int,
  ): List<HistoryLayoutBlock> =
    records.chunked(galleryCols).mapIndexed { rowIdx, chunk ->
      HistoryLayoutBlock.GalleryRowBlock(
        records = chunk,
        columns = galleryCols,
        rowIndex = rowIdx,
      )
    }

  /**
   * Builds the alternating social Hybrid cadence while preserving record order strictly:
   * - Active downloads (DOWNLOADING / ANALYZING) prefer rich Publication display so progress
   *   and Pause/Resume actions stay immediately readable.
   * - Smartphone (< 600.dp): opening 2 Publications, then 4 Gallery items (2x2), then 1 Publication,
   *   then 4 Gallery items, etc.
   * - Tablet (>= 600.dp): paired Publications row (2 items), then full Gallery row (3 or 4 items),
   *   then paired Publications row, etc.
   */
  private fun buildHybridBlocks(
    records: List<DownloadRecordEntity>,
    feedCols: Int,
    galleryCols: Int,
  ): List<HistoryLayoutBlock> {
    if (galleryCols <= 1) {
      // Ultra-narrow screen (< 340.dp): single-column readable Publications.
      return buildFeedBlocks(records, 1)
    }

    val blocks = mutableListOf<HistoryLayoutBlock>()
    var cursor = 0
    var rowCounter = 0
    var isFirstCycle = true

    while (cursor < records.size) {
      val feedQuota =
        when {
          feedCols >= 2 -> 2
          isFirstCycle -> 2
          else -> 1
        }
      val galleryQuota =
        when {
          feedCols >= 2 -> galleryCols
          else -> galleryCols * 2 // 4 items (2x2) on smartphone
        }

      // 1) Publication segment
      val feedChunk = records.subList(cursor, (cursor + feedQuota).coerceAtMost(records.size))
      if (feedCols >= 2 && feedChunk.size >= 2) {
        blocks.add(
          HistoryLayoutBlock.FeedRowBlock(
            records = feedChunk,
            columns = feedCols,
            rowIndex = rowCounter++,
          )
        )
      } else {
        feedChunk.forEachIndexed { offset, rec ->
          blocks.add(
            HistoryLayoutBlock.FeedPostBlock(
              record = rec,
              displayIndex = cursor + offset,
            )
          )
        }
      }
      cursor += feedChunk.size
      isFirstCycle = false

      if (cursor >= records.size) break

      // 2) Gallery segment (emit active downloads as publications if they appear at the front)
      var takenGallery = 0
      while (cursor < records.size && takenGallery < galleryQuota) {
        val next = records[cursor]
        if (isPriorityActiveDownload(next) && takenGallery == 0) {
          blocks.add(HistoryLayoutBlock.FeedPostBlock(record = next, displayIndex = cursor))
          cursor += 1
          continue
        }
        val remainingGallery = galleryQuota - takenGallery
        val rowLimit = minOf(galleryCols, remainingGallery, records.size - cursor)
        val galleryRow = mutableListOf<DownloadRecordEntity>()
        for (i in 0 until rowLimit) {
          val candidate = records[cursor + i]
          if (i > 0 && isPriorityActiveDownload(candidate)) break
          galleryRow.add(candidate)
        }
        if (galleryRow.isEmpty()) break
        // Avoid leaving a lonely 1-item gallery row unless it's the only option:
        // render a lone trailing item as a full-width Publication for better visual balance.
        if (galleryRow.size == 1 && cursor + 1 == records.size) {
          blocks.add(
            HistoryLayoutBlock.FeedPostBlock(
              record = galleryRow.first(),
              displayIndex = cursor,
            )
          )
        } else {
          blocks.add(
            HistoryLayoutBlock.GalleryRowBlock(
              records = galleryRow,
              columns = galleryCols,
              rowIndex = rowCounter++,
            )
          )
        }
        cursor += galleryRow.size
        takenGallery += galleryRow.size
      }
    }

    return blocks
  }

  private fun isPriorityActiveDownload(record: DownloadRecordEntity): Boolean =
    record.status == DownloadStatus.DOWNLOADING.name ||
      record.status == DownloadStatus.ANALYZING.name
}
