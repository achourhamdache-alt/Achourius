package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.PlaylistWithCount
import com.example.model.CollectionKind
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.DuplicateCluster
import com.example.model.HistoryDateFilter
import com.example.model.HistoryLayoutBlock
import com.example.model.HistoryViewMode
import com.example.model.PlatformType
import com.example.ui.HistoryFilter
import com.example.ui.components.AutumnGlassCard
import com.example.ui.components.AutumnSunsetBackdrop
import com.example.ui.components.CollectionFormDialog
import com.example.ui.components.DuplicateClustersBannerCard
import com.example.ui.components.PriorityPickerDialog
import com.example.ui.components.RestorePreviewContentButton
import com.example.ui.components.TemporaryPreviewBanner
import com.example.ui.components.collectionAccentColor
import com.example.ui.components.collectionKindIcon
import com.example.ui.components.history.HistoryDetailBottomSheet
import com.example.ui.components.history.HistoryFeedPostCard
import com.example.ui.components.history.HistoryFiltersSheet
import com.example.ui.components.history.HistoryGalleryTileCard
import com.example.ui.components.history.HistoryHeaderBar
import com.example.ui.components.history.HistoryHybridLayoutBuilder
import com.example.ui.components.rememberDragReorderController
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet
import kotlinx.coroutines.flow.distinctUntilChanged

private const val HISTORY_PAGE_SIZE = 24

private data class HistoryScrollAnchor(
  val recordId: Long?,
  val fallbackIndex: Int,
  val offsetPx: Int,
  val resetToTopIfMissing: Boolean = false,
)

@Composable
fun HistoryScreen(
  records: List<DownloadRecordEntity>,
  playlists: List<PlaylistWithCount>,
  selectedPlaylistId: Long?,
  selectedPlaylistRecordIds: Set<Long>,
  filter: HistoryFilter,
  searchQuery: String,
  onFilterChanged: (HistoryFilter) -> Unit,
  onSearchChanged: (String) -> Unit,
  onSelectPlaylist: (Long?) -> Unit,
  onCreatePlaylist: (String, List<Long>) -> Unit,
  onAddRecordToPlaylist: (Long, Long) -> Unit,
  onAddRecordsToPlaylistBulk: (Long, List<Long>) -> Unit = { _, _ -> },
  onRemoveRecordFromPlaylist: (Long, Long) -> Unit,
  onDeletePlaylistConfirmed: (Long) -> Unit,
  onPlayRecord: (DownloadRecordEntity) -> Unit = {},
  onRetryRecord: (DownloadRecordEntity) -> Unit,
  onPauseDownload: (Long) -> Unit = {},
  onPauseRecordsBulk: (List<Long>) -> Unit = {},
  onResumeOrRetryRecordsBulk: (List<Long>) -> Unit = {},
  onChangeRecordPriority: (Long, DownloadPriority) -> Unit = { _, _ -> },
  onChangePriorityBulk: (List<Long>, DownloadPriority) -> Unit = { _, _ -> },
  onMoveRecordStep: (Long, Int, List<Long>) -> Unit = { _, _, _ -> },
  onPersistCustomOrder: (List<Long>) -> Unit = {},
  onOpenInBrowser: (String) -> Unit,
  onDeleteLocalFileKeepLink: (Long) -> Unit = {},
  onDeleteConfirmed: (Long) -> Unit,
  onDeleteRecordsConfirmedBulk: (List<Long>) -> Unit = {},
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
  duplicateClusters: List<DuplicateCluster> = emptyList(),
  onCreateCollection: (
    name: String,
    initialIds: List<Long>,
    kind: CollectionKind,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
  ) -> Unit = { name, ids, _, _, _, _ -> onCreatePlaylist(name, ids) },
  onUpdateCollectionMetadata: (
    playlistId: Long,
    name: String,
    description: String?,
    kind: CollectionKind,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
  ) -> Unit = { _, _, _, _, _, _, _ -> },
  isPreviewModeActive: Boolean = false,
  canRestorePreview: Boolean = false,
  onDismissPreview: () -> Unit = {},
  onRestorePreview: () -> Unit = {},
  viewMode: HistoryViewMode = HistoryViewMode.HYBRID,
  onViewModeChanged: (HistoryViewMode) -> Unit = {},
  platformFilter: PlatformType? = null,
  onPlatformFilterChanged: (PlatformType?) -> Unit = {},
  dateFilter: HistoryDateFilter = HistoryDateFilter.ALL,
  onDateFilterChanged: (HistoryDateFilter) -> Unit = {},
  favoritesOnly: Boolean = false,
  onFavoritesOnlyChanged: (Boolean) -> Unit = {},
  duplicatesOnly: Boolean = false,
  onDuplicatesOnlyChanged: (Boolean) -> Unit = {},
  onResetAllFilters: () -> Unit = {
    onFilterChanged(HistoryFilter.ALL)
    onSearchChanged("")
    onSelectPlaylist(null)
    onPlatformFilterChanged(null)
    onDateFilterChanged(HistoryDateFilter.ALL)
    onFavoritesOnlyChanged(false)
    onDuplicatesOnlyChanged(false)
  },
  onToggleFavorite: (DownloadRecordEntity) -> Unit = {},
) {
  var pendingDeleteRecord by remember { mutableStateOf<DownloadRecordEntity?>(null) }
  var pendingDeleteLocalFileRecord by remember { mutableStateOf<DownloadRecordEntity?>(null) }
  var pendingBulkDeleteIds by remember { mutableStateOf<List<Long>?>(null) }
  var pendingDeletePlaylist by remember { mutableStateOf<PlaylistWithCount?>(null) }
  var showCreatePlaylistDialog by remember { mutableStateOf(false) }
  var editingCollection by remember { mutableStateOf<PlaylistWithCount?>(null) }
  var selectedKindFilter by remember { mutableStateOf<CollectionKind?>(null) }
  var recordIdsForPlaylistPicker by remember { mutableStateOf<List<Long>?>(null) }

  var priorityDialogRecord by remember { mutableStateOf<DownloadRecordEntity?>(null) }
  var showBulkPriorityDialog by remember { mutableStateOf(false) }
  var detailSheetRecordId by remember { mutableStateOf<Long?>(null) }
  var showFiltersSheet by remember { mutableStateOf(false) }

  var selectionMode by remember { mutableStateOf(false) }
  var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
  var reorderMode by remember { mutableStateOf(false) }

  // Progressive UI slicing (never alters Room data)
  var visibleLimit by rememberSaveable { mutableIntStateOf(HISTORY_PAGE_SIZE) }

  // Scroll anchor (recordId + exact pixel offset) preserved across mode switches, filters & refreshes
  var pendingScrollAnchor by remember { mutableStateOf<HistoryScrollAnchor?>(null) }
  var lastCapturedContentAnchor by remember { mutableStateOf<HistoryScrollAnchor?>(null) }
  val savedAnchorByMode = remember { mutableMapOf<HistoryViewMode, HistoryScrollAnchor>() }
  var lastFilterSignature by remember { mutableStateOf<Any?>(null) }
  var lastLeadingRecordId by remember { mutableStateOf<Long?>(null) }
  var lastAppliedViewMode by remember { mutableStateOf(viewMode) }
  var localViewModeOverride by remember { mutableStateOf<HistoryViewMode?>(null) }
  val activeViewMode = localViewModeOverride ?: viewMode
  LaunchedEffect(viewMode) {
    if (viewMode != lastAppliedViewMode) {
      if (pendingScrollAnchor == null && lastCapturedContentAnchor != null) {
        val prevAnchor = lastCapturedContentAnchor!!
        savedAnchorByMode[lastAppliedViewMode] = prevAnchor
        val savedForNext = savedAnchorByMode[viewMode]
        pendingScrollAnchor =
          if (savedForNext != null && savedForNext.recordId == prevAnchor.recordId) {
            savedForNext
          } else {
            prevAnchor
          }
      }
      lastAppliedViewMode = viewMode
    }
    localViewModeOverride = null
  }

  val duplicateRecordIds =
    remember(duplicateClusters) {
      duplicateClusters.flatMap { cluster -> cluster.records.map { it.id } }.toSet()
    }

  val folderNameById =
    remember(playlists) {
      playlists.filter { it.collectionKind == CollectionKind.FOLDER }.associate { it.id to it.name }
    }

  val availableFolders =
    remember(playlists) {
      playlists.filter { it.collectionKind == CollectionKind.FOLDER }
    }

  val visibleCollections =
    remember(playlists, selectedKindFilter) {
      if (selectedKindFilter == null) playlists
      else playlists.filter { it.collectionKind == selectedKindFilter }
    }

  val nowMs = remember(records.size) { System.currentTimeMillis() }

  val filteredRecords =
    remember(
      records,
      filter,
      searchQuery,
      selectedPlaylistId,
      selectedPlaylistRecordIds,
      platformFilter,
      dateFilter,
      favoritesOnly,
      duplicatesOnly,
      duplicateRecordIds,
      nowMs,
    ) {
      records.filter { item ->
        val status = DownloadStatus.fromName(item.status)
        val matchesFilter =
          when (filter) {
            HistoryFilter.ALL -> true
            HistoryFilter.ANALYZED -> status == DownloadStatus.ANALYZED
            HistoryFilter.WAITING -> status.isWaiting
            HistoryFilter.ACTIVE -> status.isActiveNow
            HistoryFilter.COMPLETED -> status == DownloadStatus.COMPLETED
            HistoryFilter.FAILED_PRESERVED -> status.isTerminalFailureOrBlocked
          }
        val matchesPlaylist =
          selectedPlaylistId == null || selectedPlaylistRecordIds.contains(item.id)
        val matchesPlatform =
          platformFilter == null || PlatformType.fromName(item.platform) == platformFilter
        val matchesDate = dateFilter.matches(item.createdAt, nowMs)
        val matchesFavorite = !favoritesOnly || item.isFavorite
        val matchesDup = !duplicatesOnly || duplicateRecordIds.contains(item.id)
        val q = searchQuery.trim()
        val matchesSearch =
          q.isEmpty() ||
            item.title.contains(q, ignoreCase = true) ||
            (item.description?.contains(q, ignoreCase = true) == true) ||
            (item.author?.contains(q, ignoreCase = true) == true) ||
            item.originalUrl.contains(q, ignoreCase = true) ||
            item.platform.contains(q, ignoreCase = true)
        matchesFilter &&
          matchesPlaylist &&
          matchesPlatform &&
          matchesDate &&
          matchesFavorite &&
          matchesDup &&
          matchesSearch
      }
    }

  val filterCounts =
    remember(records) {
      mapOf(
        HistoryFilter.ALL to records.size,
        HistoryFilter.ANALYZED to records.count { DownloadStatus.fromName(it.status) == DownloadStatus.ANALYZED },
        HistoryFilter.WAITING to records.count { DownloadStatus.fromName(it.status).isWaiting },
        HistoryFilter.ACTIVE to records.count { DownloadStatus.fromName(it.status).isActiveNow },
        HistoryFilter.COMPLETED to records.count { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED },
        HistoryFilter.FAILED_PRESERVED to records.count { DownloadStatus.fromName(it.status).isTerminalFailureOrBlocked },
      )
    }

  val platformCounts =
    remember(records) {
      records.groupingBy { PlatformType.fromName(it.platform) }.eachCount()
    }

  val favoriteCount = remember(records) { records.count { it.isFavorite } }
  val completedCount = remember(records) {
    records.count { DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED }
  }
  val extraActiveFiltersCount =
    remember(platformFilter, dateFilter, duplicatesOnly) {
      var c = 0
      if (platformFilter != null) c++
      if (dateFilter != HistoryDateFilter.ALL) c++
      if (duplicatesOnly) c++
      c
    }

  val lazyListState = rememberLazyListState()
  var orderedRecords by remember(filteredRecords) { mutableStateOf(filteredRecords) }

  val dragController =
    rememberDragReorderController(
      lazyListState = lazyListState,
      getItemIds = { orderedRecords.map { it.id } },
      onSwapIds = { fromId, toId ->
        val fromIdx = orderedRecords.indexOfFirst { it.id == fromId }
        val toIdx = orderedRecords.indexOfFirst { it.id == toId }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
          val mutable = orderedRecords.toMutableList()
          val moved = mutable.removeAt(fromIdx)
          mutable.add(toIdx, moved)
          orderedRecords = mutable
        }
      },
      onDragFinished = { ids -> onPersistCustomOrder(ids) },
    )

  LaunchedEffect(filteredRecords, dragController.draggedItemId) {
    if (dragController.draggedItemId == null) {
      orderedRecords = filteredRecords
    }
    val validIds = filteredRecords.map { it.id }.toSet()
    selectedIds = selectedIds.intersect(validIds)
  }

  val displayedRecords =
    remember(orderedRecords, visibleLimit) {
      if (orderedRecords.size <= visibleLimit) orderedRecords
      else orderedRecords.take(visibleLimit)
    }
  val hasMoreRecords = displayedRecords.size < orderedRecords.size
  val visibleIds = remember(orderedRecords) { orderedRecords.map { it.id } }

  // Progressive automatic loading when user scrolls near the bottom
  LaunchedEffect(lazyListState, hasMoreRecords, orderedRecords.size) {
    if (!hasMoreRecords) return@LaunchedEffect
    snapshotFlow {
      val layout = lazyListState.layoutInfo
      val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
      lastVisible >= (layout.totalItemsCount - 3).coerceAtLeast(0)
    }
      .distinctUntilChanged()
      .collect { nearBottom ->
        if (nearBottom && visibleLimit < orderedRecords.size) {
          visibleLimit += HISTORY_PAGE_SIZE
        }
      }
  }

  // Detail sheet tracks live record updates (like favorite toggle)
  val activeDetailRecord =
    remember(detailSheetRecordId, records) {
      detailSheetRecordId?.let { id -> records.firstOrNull { it.id == id } }
    }

  val handlePlaylistAction: (DownloadRecordEntity) -> Unit = { record ->
    if (selectedPlaylistId != null) {
      onRemoveRecordFromPlaylist(selectedPlaylistId, record.id)
    } else {
      recordIdsForPlaylistPicker = listOf(record.id)
    }
  }

  AutumnSunsetBackdrop(modifier = modifier.fillMaxSize()) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      val containerWidthDp = maxWidth.value.toInt().coerceAtMost(1200)
      val effectiveContentWidthDp = (containerWidthDp - 32).coerceAtLeast(240)

      val layoutBlocks by
        remember(displayedRecords, activeViewMode, effectiveContentWidthDp, reorderMode) {
          derivedStateOf {
            HistoryHybridLayoutBuilder.buildBlocks(
              records = displayedRecords,
              viewMode = activeViewMode,
              maxWidthDp = effectiveContentWidthDp,
              forceLinearList = reorderMode,
            )
          }
        }

      // Note: header items count before the layoutBlocks inside LazyColumn
      val showPreviewBannerItem = isPreviewModeActive
      val showDuplicateBannerItem = duplicateClusters.isNotEmpty()
      val showCollectionsRowItem = playlists.isNotEmpty() || selectedKindFilter != null
      val showReorderNoticeItem = reorderMode
      val headerItemCount =
        1 + // HistoryHeaderBar
          (if (showPreviewBannerItem) 1 else 0) +
          (if (showDuplicateBannerItem) 1 else 0) +
          (if (showCollectionsRowItem) 1 else 0) +
          (if (showReorderNoticeItem) 1 else 0)

      val captureCurrentAnchor: (Boolean) -> HistoryScrollAnchor = { resetIfMissing ->
        val firstVisibleIdx = lazyListState.firstVisibleItemIndex
        val offsetPx = lazyListState.firstVisibleItemScrollOffset
        val blockIdx = firstVisibleIdx - headerItemCount
        if (blockIdx in layoutBlocks.indices) {
          HistoryScrollAnchor(
            recordId = layoutBlocks[blockIdx].recordIds.firstOrNull(),
            fallbackIndex = firstVisibleIdx,
            offsetPx = offsetPx,
            resetToTopIfMissing = resetIfMissing,
          )
        } else {
          HistoryScrollAnchor(
            recordId = null,
            fallbackIndex = firstVisibleIdx.coerceAtLeast(0),
            offsetPx = offsetPx.coerceAtLeast(0),
            resetToTopIfMissing = resetIfMissing,
          )
        }
      }

      // Continuously record the latest content anchor while scrolling so live updates never lose position
      LaunchedEffect(lazyListState, layoutBlocks, headerItemCount) {
        snapshotFlow {
          val idx = lazyListState.firstVisibleItemIndex
          val offset = lazyListState.firstVisibleItemScrollOffset
          idx to offset
        }
          .distinctUntilChanged()
          .collect { (idx, offset) ->
            val blockIdx = idx - headerItemCount
            if (blockIdx in layoutBlocks.indices) {
              lastCapturedContentAnchor =
                HistoryScrollAnchor(
                  recordId = layoutBlocks[blockIdx].recordIds.firstOrNull(),
                  fallbackIndex = idx,
                  offsetPx = offset,
                )
            } else {
              lastCapturedContentAnchor = null
            }
          }
      }

      // Preserve anchor on filter / search / collection changes (only resets to top if item filtered out)
      val currentFilterSignature =
        remember(
          filter,
          searchQuery,
          selectedPlaylistId,
          platformFilter,
          dateFilter,
          favoritesOnly,
          duplicatesOnly,
        ) {
          listOf(
            filter,
            searchQuery,
            selectedPlaylistId,
            platformFilter,
            dateFilter,
            favoritesOnly,
            duplicatesOnly,
          )
        }
      LaunchedEffect(currentFilterSignature) {
        val previous = lastFilterSignature
        lastFilterSignature = currentFilterSignature
        if (previous != null && previous != currentFilterSignature) {
          val anchor = lastCapturedContentAnchor ?: captureCurrentAnchor(true)
          if (anchor.recordId != null) {
            pendingScrollAnchor = anchor.copy(resetToTopIfMissing = true)
          }
        }
      }

      // Preserve exact anchor when new items are prepended by live Room refreshes while scrolled down
      val currentLeadingRecordId = records.firstOrNull()?.id
      LaunchedEffect(currentLeadingRecordId) {
        val prevLead = lastLeadingRecordId
        lastLeadingRecordId = currentLeadingRecordId
        if (prevLead != null && prevLead != currentLeadingRecordId) {
          val anchor = lastCapturedContentAnchor
          if (anchor?.recordId != null && lazyListState.firstVisibleItemIndex >= headerItemCount) {
            pendingScrollAnchor = anchor.copy(resetToTopIfMissing = false)
          }
        }
      }

      val requestViewModeSwitch: (HistoryViewMode) -> Unit = { nextMode ->
        if (nextMode != activeViewMode) {
          val currentAnchor = captureCurrentAnchor(false)
          if (currentAnchor.recordId != null) {
            savedAnchorByMode[activeViewMode] = currentAnchor
          }
          // Restore the exact previously saved pixel offset when returning to a mode on the same item
          val savedForTarget = savedAnchorByMode[nextMode]
          pendingScrollAnchor =
            if (
              savedForTarget != null &&
                savedForTarget.recordId != null &&
                savedForTarget.recordId == currentAnchor.recordId
            ) {
              savedForTarget
            } else {
              currentAnchor
            }
          localViewModeOverride = nextMode
          onViewModeChanged(nextMode)
        }
      }

      // Restore exact item & scroll offset after mode switch, filter change, or data refresh
      LaunchedEffect(activeViewMode, layoutBlocks, pendingScrollAnchor, headerItemCount) {
        val anchor = pendingScrollAnchor ?: return@LaunchedEffect
        val anchorId = anchor.recordId
        if (anchorId != null) {
          val targetBlockIndex = layoutBlocks.indexOfFirst { anchorId in it.recordIds }
          if (targetBlockIndex >= 0) {
            val absoluteIndex = headerItemCount + targetBlockIndex
            lazyListState.scrollToItem(absoluteIndex, anchor.offsetPx.coerceAtLeast(0))
          } else if (anchor.resetToTopIfMissing) {
            lazyListState.scrollToItem(0, 0)
          }
        } else {
          lazyListState.scrollToItem(
            anchor.fallbackIndex.coerceAtLeast(0),
            anchor.offsetPx.coerceAtLeast(0),
          )
        }
        pendingScrollAnchor = null
      }

      Column(modifier = Modifier.widthIn(max = 1200.dp).fillMaxSize()) {
        // Persistent bulk multi-select bar at top when selectionMode is active
        AnimatedVisibility(visible = selectionMode) {
          AutumnGlassCard(
            elevated = true,
            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
            accentBorderTint = SunsetAmberOrange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "${selectedIds.size} sélectionné(s)",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  TextButton(
                    onClick = {
                      selectedIds = orderedRecords.map { it.id }.toSet()
                    },
                    modifier = Modifier.testTag("bulk_select_all_button"),
                  ) {
                    Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tout")
                  }
                  TextButton(
                    onClick = {
                      selectionMode = false
                      selectedIds = emptySet()
                    },
                  ) {
                    Text("Fermer")
                  }
                }
              }

              LazyRow(
                modifier = Modifier.fillMaxWidth().testTag("bulk_actions_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                item {
                  AssistChip(
                    onClick = { if (selectedIds.isNotEmpty()) showBulkPriorityDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Priorité") },
                    modifier = Modifier.testTag("bulk_priority_button"),
                  )
                }
                item {
                  AssistChip(
                    onClick = {
                      if (selectedIds.isNotEmpty()) {
                        onResumeOrRetryRecordsBulk(selectedIds.toList())
                      }
                    },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Lancer / Reprendre") },
                    modifier = Modifier.testTag("bulk_retry_resume_button"),
                  )
                }
                item {
                  AssistChip(
                    onClick = {
                      if (selectedIds.isNotEmpty()) onPauseRecordsBulk(selectedIds.toList())
                    },
                    leadingIcon = { Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Pause") },
                    modifier = Modifier.testTag("bulk_pause_button"),
                  )
                }
                item {
                  AssistChip(
                    onClick = {
                      if (selectedIds.isNotEmpty()) {
                        recordIdsForPlaylistPicker = selectedIds.toList()
                      }
                    },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Collection") },
                    modifier = Modifier.testTag("bulk_playlist_button"),
                  )
                }
                item {
                  AssistChip(
                    onClick = {
                      if (selectedIds.isNotEmpty()) pendingBulkDeleteIds = selectedIds.toList()
                    },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Retirer") },
                    modifier = Modifier.testTag("bulk_delete_button"),
                  )
                }
              }
            }
          }
        }

        LazyColumn(
          state = lazyListState,
          modifier = Modifier.fillMaxSize().testTag("history_list"),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          item(key = "history_header", contentType = "header") {
            HistoryHeaderBar(
              totalCount = records.size,
              completedCount = completedCount,
              favoriteCount = favoriteCount,
              viewMode = activeViewMode,
              onViewModeChanged = requestViewModeSwitch,
              searchQuery = searchQuery,
              onSearchChanged = onSearchChanged,
              activeFilter = filter,
              filterCounts = filterCounts,
              onFilterChanged = onFilterChanged,
              favoritesOnly = favoritesOnly,
              onToggleFavoritesOnly = { onFavoritesOnlyChanged(!favoritesOnly) },
              extraActiveFiltersCount = extraActiveFiltersCount,
              onOpenFiltersSheet = { showFiltersSheet = true },
              selectionMode = selectionMode,
              onToggleSelectionMode = {
                selectionMode = !selectionMode
                if (!selectionMode) selectedIds = emptySet()
                if (selectionMode) reorderMode = false
              },
              reorderMode = reorderMode,
              onToggleReorderMode = {
                reorderMode = !reorderMode
                if (reorderMode) selectionMode = false
              },
              onNewCollection = {
                recordIdsForPlaylistPicker = null
                showCreatePlaylistDialog = true
              },
            )
          }

          if (showPreviewBannerItem) {
            item(key = "preview_banner", contentType = "banner") {
              TemporaryPreviewBanner(onDismiss = onDismissPreview)
            }
          }

          if (showDuplicateBannerItem) {
            item(key = "duplicates_banner", contentType = "banner") {
              DuplicateClustersBannerCard(
                clustersCount = duplicateClusters.size,
                totalDuplicateRecords = duplicateRecordIds.size,
                showDuplicatesOnly = duplicatesOnly,
                onToggleDuplicatesOnly = { onDuplicatesOnlyChanged(!duplicatesOnly) },
              )
            }
          }

          if (showCollectionsRowItem) {
            item(key = "collections_strip", contentType = "collections") {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  item(key = "kind_all") {
                    FilterChip(
                      selected = selectedKindFilter == null,
                      onClick = { selectedKindFilter = null },
                      label = { Text("Toutes collections") },
                    )
                  }
                  items(CollectionKind.entries, key = { "kind_${it.name}" }) { kind ->
                    FilterChip(
                      selected = selectedKindFilter == kind,
                      onClick = {
                        selectedKindFilter = if (selectedKindFilter == kind) null else kind
                      },
                      leadingIcon = {
                        Icon(collectionKindIcon(kind), contentDescription = null, modifier = Modifier.size(16.dp))
                      },
                      label = { Text(kind.label) },
                    )
                  }
                }
                if (visibleCollections.isNotEmpty()) {
                  LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "playlist_all") {
                      FilterChip(
                        selected = selectedPlaylistId == null,
                        onClick = { onSelectPlaylist(null) },
                        leadingIcon = {
                          Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Tout l'historique") },
                      )
                    }
                    items(visibleCollections, key = { "pl_${it.id}" }) { pl ->
                      val accent = collectionAccentColor(pl.colorHex)
                      val folderName = pl.parentFolderId?.let { folderNameById[it] }
                      val selected = selectedPlaylistId == pl.id
                      Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f),
                        border = BorderStroke(if (selected) 1.dp else 0.5.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                      ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                          TextButton(
                            onClick = { onSelectPlaylist(if (selected) null else pl.id) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                          ) {
                            Icon(
                              imageVector = collectionKindIcon(pl.collectionKind),
                              contentDescription = null,
                              tint = accent,
                              modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                              text = buildString {
                                append(pl.name)
                                if (folderName != null) append(" · $folderName")
                                append(" (${pl.itemCount})")
                              },
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                            )
                          }
                          if (selected) {
                            IconButton(
                              onClick = { editingCollection = pl },
                              modifier = Modifier.size(48.dp),
                            ) {
                              Icon(Icons.Rounded.Edit, contentDescription = "Modifier la collection", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                              onClick = { pendingDeletePlaylist = pl },
                              modifier = Modifier.size(48.dp),
                            ) {
                              Icon(Icons.Rounded.Close, contentDescription = "Supprimer la collection", modifier = Modifier.size(18.dp))
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          if (showReorderNoticeItem) {
            item(key = "reorder_notice", contentType = "banner") {
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = SunsetAmberOrange.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, SunsetAmberOrange.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = SunsetAmberOrange)
                    Text(
                      text = "Mode réorganisation actif — glissez la poignée ou utilisez les flèches.",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                  TextButton(onClick = { reorderMode = false }) {
                    Text("Terminé")
                  }
                }
              }
            }
          }

          if (layoutBlocks.isEmpty()) {
            item(key = "empty_state", contentType = "empty") {
              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                shape = RoundedCornerShape(24.dp),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = SunsetSoftViolet,
                    modifier = Modifier.size(52.dp),
                  )
                  Text(
                    text = "Aucun élément dans cette vue",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                  )
                  Text(
                    text = "Vos liens analysés, terminés, hors ligne et favoris restent toujours préservés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                  )
                  if (filter != HistoryFilter.ALL || searchQuery.isNotBlank() || favoritesOnly || platformFilter != null || dateFilter != HistoryDateFilter.ALL || duplicatesOnly || selectedPlaylistId != null) {
                    OutlinedButton(onClick = onResetAllFilters) {
                      Text("Réinitialiser les filtres")
                    }
                  }
                  if (canRestorePreview) {
                    RestorePreviewContentButton(onRestore = onRestorePreview)
                  }
                }
              }
            }
          } else {
            items(
              items = layoutBlocks,
              key = { block -> block.stableKey },
              contentType = { block -> block.contentType },
            ) { block ->
              when (block) {
                is HistoryLayoutBlock.FeedPostBlock -> {
                  val rec = block.record
                  val idx = visibleIds.indexOf(rec.id).coerceAtLeast(0)
                  val isDragging = reorderMode && dragController.draggedItemId == rec.id
                  HistoryFeedPostCard(
                    record = rec,
                    onOpenDetails = { detailSheetRecordId = rec.id },
                    onToggleFavorite = { onToggleFavorite(rec) },
                    onPlay = { onPlayRecord(rec) },
                    onPause = { onPauseDownload(rec.id) },
                    onRetry = { onRetryRecord(rec) },
                    onOpenInBrowser = { onOpenInBrowser(rec.originalUrl) },
                    onOpenPlaylistPicker = { handlePlaylistAction(rec) },
                    onDeleteLocalFileKeepLink = { pendingDeleteLocalFileRecord = rec },
                    onDeleteRecord = { pendingDeleteRecord = rec },
                    onShowMessage = onShowMessage,
                    selectionMode = selectionMode,
                    isSelected = rec.id in selectedIds,
                    onToggleSelected = {
                      selectedIds =
                        if (rec.id in selectedIds) selectedIds - rec.id else selectedIds + rec.id
                    },
                    onLongPressSelect = {
                      selectionMode = true
                      selectedIds = selectedIds + rec.id
                    },
                    reorderMode = reorderMode,
                    positionIndex = idx,
                    canMoveUp = idx > 0,
                    canMoveDown = idx < visibleIds.lastIndex,
                    dragController = if (reorderMode) dragController else null,
                    onPickPriority = { priorityDialogRecord = rec },
                    onMoveUp = { onMoveRecordStep(rec.id, -1, visibleIds) },
                    onMoveDown = { onMoveRecordStep(rec.id, +1, visibleIds) },
                    isDuplicate = rec.id in duplicateRecordIds,
                    modifier =
                      if (isDragging) {
                        Modifier.zIndex(1f).graphicsLayer {
                          translationY = dragController.draggedOffsetY
                        }
                      } else {
                        Modifier.animateItem()
                      },
                  )
                }

                is HistoryLayoutBlock.FeedRowBlock -> {
                  Row(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                  ) {
                    block.records.forEach { rec ->
                      HistoryFeedPostCard(
                        record = rec,
                        onOpenDetails = { detailSheetRecordId = rec.id },
                        onToggleFavorite = { onToggleFavorite(rec) },
                        onPlay = { onPlayRecord(rec) },
                        onPause = { onPauseDownload(rec.id) },
                        onRetry = { onRetryRecord(rec) },
                        onOpenInBrowser = { onOpenInBrowser(rec.originalUrl) },
                        onOpenPlaylistPicker = { handlePlaylistAction(rec) },
                        onDeleteLocalFileKeepLink = { pendingDeleteLocalFileRecord = rec },
                        onDeleteRecord = { pendingDeleteRecord = rec },
                        onShowMessage = onShowMessage,
                        selectionMode = selectionMode,
                        isSelected = rec.id in selectedIds,
                        onToggleSelected = {
                          selectedIds =
                            if (rec.id in selectedIds) selectedIds - rec.id else selectedIds + rec.id
                        },
                        onLongPressSelect = {
                          selectionMode = true
                          selectedIds = selectedIds + rec.id
                        },
                        isDuplicate = rec.id in duplicateRecordIds,
                        modifier = Modifier.weight(1f),
                      )
                    }
                    repeat((block.columns - block.records.size).coerceAtLeast(0)) {
                      Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }

                is HistoryLayoutBlock.GalleryRowBlock -> {
                  val tileAspect = if (block.columns >= 3) 1f else 4f / 5f
                  Row(
                    modifier = Modifier.fillMaxWidth().animateItem(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                  ) {
                    block.records.forEach { rec ->
                      HistoryGalleryTileCard(
                        record = rec,
                        onClick = {
                          if (selectionMode) {
                            selectedIds =
                              if (rec.id in selectedIds) selectedIds - rec.id else selectedIds + rec.id
                          } else {
                            detailSheetRecordId = rec.id
                          }
                        },
                        onLongPressSelect = {
                          selectionMode = true
                          selectedIds = selectedIds + rec.id
                        },
                        onToggleFavorite = { onToggleFavorite(rec) },
                        selectionMode = selectionMode,
                        isSelected = rec.id in selectedIds,
                        thumbnailAspectRatio = tileAspect,
                        modifier = Modifier.weight(1f),
                      )
                    }
                    repeat((block.columns - block.records.size).coerceAtLeast(0)) {
                      Spacer(modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
            }

            if (hasMoreRecords) {
              item(key = "load_more_footer", contentType = "footer") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                  OutlinedButton(
                    onClick = { visibleLimit += HISTORY_PAGE_SIZE },
                    modifier = Modifier.testTag("history_load_more_button"),
                  ) {
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Afficher plus (${orderedRecords.size - displayedRecords.size} restants)")
                  }
                }
              }
            }

            if (canRestorePreview && !isPreviewModeActive) {
              item(key = "restore_preview_footer", contentType = "footer") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                  RestorePreviewContentButton(onRestore = onRestorePreview)
                }
              }
            }
          }
        }
      }
    }
  }

  // Detail & contextual actions sheet
  activeDetailRecord?.let { target ->
    val idx = visibleIds.indexOf(target.id)
    HistoryDetailBottomSheet(
      record = target,
      onDismiss = { detailSheetRecordId = null },
      onToggleFavorite = { onToggleFavorite(target) },
      onPlay = { onPlayRecord(target) },
      onPause = { onPauseDownload(target.id) },
      onRetry = { onRetryRecord(target) },
      onOpenInBrowser = { onOpenInBrowser(target.originalUrl) },
      onOpenPlaylistPicker = { handlePlaylistAction(target) },
      onPickPriority = { priorityDialogRecord = target },
      onMoveUp = { onMoveRecordStep(target.id, -1, visibleIds) },
      onMoveDown = { onMoveRecordStep(target.id, +1, visibleIds) },
      canMoveUp = idx > 0,
      canMoveDown = idx in 0 until visibleIds.lastIndex,
      onDeleteLocalFileKeepLink = { pendingDeleteLocalFileRecord = target },
      onDeleteRecord = { pendingDeleteRecord = target },
      onShowMessage = onShowMessage,
    )
  }

  // Combinable filters bottom sheet
  if (showFiltersSheet) {
    HistoryFiltersSheet(
      activeStatusFilter = filter,
      statusCounts = filterCounts,
      activePlatformFilter = platformFilter,
      platformCounts = platformCounts,
      activeDateFilter = dateFilter,
      favoritesOnly = favoritesOnly,
      favoriteCount = favoriteCount,
      duplicatesOnly = duplicatesOnly,
      duplicateRecordCount = duplicateRecordIds.size,
      onSelectStatus = onFilterChanged,
      onSelectPlatform = onPlatformFilterChanged,
      onSelectDate = onDateFilterChanged,
      onToggleFavoritesOnly = onFavoritesOnlyChanged,
      onToggleDuplicatesOnly = onDuplicatesOnlyChanged,
      onResetAll = {
        onResetAllFilters()
        showFiltersSheet = false
      },
      onDismiss = { showFiltersSheet = false },
    )
  }

  // Existing dialogs preserved intact
  priorityDialogRecord?.let { target ->
    PriorityPickerDialog(
      title = "Modifier la priorité",
      currentPriority = DownloadPriority.fromLevel(target.priority),
      onSelect = { selectedPriority ->
        onChangeRecordPriority(target.id, selectedPriority)
        priorityDialogRecord = null
      },
      onDismiss = { priorityDialogRecord = null },
    )
  }

  if (showBulkPriorityDialog) {
    PriorityPickerDialog(
      title = "Priorité pour ${selectedIds.size} élément(s)",
      currentPriority = DownloadPriority.NORMAL,
      onSelect = { selectedPriority ->
        onChangePriorityBulk(selectedIds.toList(), selectedPriority)
        showBulkPriorityDialog = false
      },
      onDismiss = { showBulkPriorityDialog = false },
    )
  }

  if (showCreatePlaylistDialog) {
    CollectionFormDialog(
      title = "Nouvelle collection / playlist",
      confirmLabel = "Créer",
      availableFolders = availableFolders,
      onConfirm = { name, _, kind, parentFolderId, categoryTag, colorHex ->
        onCreateCollection(
          name,
          recordIdsForPlaylistPicker.orEmpty(),
          kind,
          parentFolderId,
          categoryTag,
          colorHex,
        )
        showCreatePlaylistDialog = false
        recordIdsForPlaylistPicker = null
      },
      onDismiss = { showCreatePlaylistDialog = false },
    )
  }

  editingCollection?.let { current ->
    CollectionFormDialog(
      title = "Modifier « ${current.name} »",
      confirmLabel = "Enregistrer",
      initialName = current.name,
      initialDescription = current.description.orEmpty(),
      initialKind = current.collectionKind,
      initialParentFolderId = current.parentFolderId,
      initialCategoryTag = current.categoryTag.orEmpty(),
      initialColorHex = current.colorHex,
      availableFolders = availableFolders,
      editingId = current.id,
      onConfirm = { name, description, kind, parentFolderId, categoryTag, colorHex ->
        onUpdateCollectionMetadata(
          current.id,
          name,
          description,
          kind,
          parentFolderId,
          categoryTag,
          colorHex,
        )
        editingCollection = null
      },
      onDismiss = { editingCollection = null },
    )
  }

  recordIdsForPlaylistPicker?.let { targetIds ->
    if (!showCreatePlaylistDialog) {
      AlertDialog(
        onDismissRequest = { recordIdsForPlaylistPicker = null },
        title = {
          Text(
            if (targetIds.size > 1) "Ajouter ${targetIds.size} éléments à une collection"
            else "Ajouter à une collection"
          )
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (playlists.isEmpty()) {
              Text("Aucune collection pour le moment. Créez-en une nouvelle ci-dessous.")
            } else {
              playlists.forEach { pl ->
                val accent = collectionAccentColor(pl.colorHex)
                OutlinedButton(
                  onClick = {
                    if (targetIds.size == 1) {
                      onAddRecordToPlaylist(pl.id, targetIds.first())
                    } else {
                      onAddRecordsToPlaylistBulk(pl.id, targetIds)
                    }
                    recordIdsForPlaylistPicker = null
                  },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Icon(
                    collectionKindIcon(pl.collectionKind),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(8.dp))
                  Text("${pl.name} (${pl.itemCount})")
                }
              }
            }
          }
        },
        confirmButton = {
          Button(onClick = { showCreatePlaylistDialog = true }) {
            Text("Nouvelle collection")
          }
        },
        dismissButton = {
          TextButton(onClick = { recordIdsForPlaylistPicker = null }) { Text("Fermer") }
        },
      )
    }
  }

  pendingDeletePlaylist?.let { pl ->
    AlertDialog(
      onDismissRequest = { pendingDeletePlaylist = null },
      title = { Text("Supprimer cette playlist ?") },
      text = {
        Text(
          "La playlist « ${pl.name} » sera supprimée, mais tous ses liens et téléchargements resteront intacts dans votre historique."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeletePlaylistConfirmed(pl.id)
            pendingDeletePlaylist = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text("Supprimer")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeletePlaylist = null }) { Text("Conserver") }
      },
    )
  }

  pendingDeleteLocalFileRecord?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDeleteLocalFileRecord = null },
      title = { Text("Supprimer le fichier local ?") },
      text = {
        Text(
          "Le fichier enregistré sur votre appareil pour « ${target.title} » sera supprimé pour libérer de l'espace, mais le lien original et toutes ses métadonnées resteront conservés dans l'historique."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteLocalFileKeepLink(target.id)
            pendingDeleteLocalFileRecord = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("confirm_delete_local_file_button"),
        ) {
          Text("Supprimer le fichier")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteLocalFileRecord = null }) { Text("Annuler") }
      },
    )
  }

  pendingDeleteRecord?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDeleteRecord = null },
      title = { Text("Retirer cette entrée ?") },
      text = {
        Text(
          "Voulez-vous vraiment retirer « ${target.title} » de l'historique ? Cette action ne supprime pas les fichiers déjà enregistrés sur votre appareil."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteConfirmed(target.id)
            pendingDeleteRecord = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text("Retirer")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteRecord = null }) { Text("Conserver") }
      },
    )
  }

  pendingBulkDeleteIds?.let { ids ->
    AlertDialog(
      onDismissRequest = { pendingBulkDeleteIds = null },
      title = { Text("Retirer ${ids.size} entrée(s) ?") },
      text = {
        Text(
          "Ces ${ids.size} éléments seront retirés de l'historique (les fichiers locaux déjà enregistrés sur l'appareil ne seront pas supprimés)."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteRecordsConfirmedBulk(ids)
            selectedIds = emptySet()
            selectionMode = false
            pendingBulkDeleteIds = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("confirm_bulk_delete_button"),
        ) {
          Text("Retirer la sélection")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingBulkDeleteIds = null }) { Text("Annuler") }
      },
    )
  }
}
