package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.extractor.UrlClassifier
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.PlaylistWithCount
import com.example.model.DataCapStatus
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.MainUiState
import com.example.ui.components.AutumnGlassCard
import com.example.ui.components.AutumnSunsetBackdrop
import com.example.ui.components.DashboardHeroHeader
import com.example.ui.components.DashboardLibrarySection
import com.example.ui.components.DashboardQuickAccessSection
import com.example.ui.components.DashboardRecentActivitySection
import com.example.ui.components.DashboardSectionHeader
import com.example.ui.components.DashboardStatisticsSection
import com.example.ui.components.ExtractionResultPanel
import com.example.ui.components.PriorityBadgeChip
import com.example.ui.components.PriorityPickerDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.TemporaryPreviewBanner
import com.example.ui.components.dragHandleReorder
import com.example.ui.components.formatBytes
import com.example.ui.components.rememberDragReorderController
import com.example.ui.theme.LocalSunsetGlassPalette

@Composable
fun DownloaderScreen(
  uiState: MainUiState,
  activeRecords: List<DownloadRecordEntity>,
  autoClipboardDetect: Boolean,
  onUrlChanged: (String) -> Unit,
  onClearUrl: () -> Unit,
  onAnalyze: (String, Boolean) -> Unit,
  onSelectVariant: (String) -> Unit,
  onSelectPriority: (DownloadPriority) -> Unit = {},
  onDownloadSelected: (Uri?) -> Unit,
  onPauseDownload: (Long) -> Unit,
  onResumeDownload: (DownloadRecordEntity) -> Unit,
  onChangeRecordPriority: (Long, DownloadPriority) -> Unit = { _, _ -> },
  onMoveRecordStep: (Long, Int, List<Long>) -> Unit = { _, _, _ -> },
  onPersistCustomOrder: (List<Long>) -> Unit = {},
  onOpenInBrowser: (String) -> Unit,
  onRequestNotificationPermission: () -> Unit,
  onShowMessage: (String) -> Unit = {},
  modifier: Modifier = Modifier,
  allRecords: List<DownloadRecordEntity> = emptyList(),
  playlists: List<PlaylistWithCount> = emptyList(),
  totalCount: Int = allRecords.size,
  completedCount: Int = 0,
  preservedFailedCount: Int = 0,
  onCycleThemeMode: () -> Unit = {},
  onPlayRecord: (DownloadRecordEntity) -> Unit = {},
  onOpenHistory: () -> Unit = {},
  onOpenProtection: () -> Unit = {},
  onOpenStatistics: () -> Unit = onOpenHistory,
  onSelectPlaylistInHistory: (Long) -> Unit = {},
  dataCapStatus: DataCapStatus? = null,
  onConfirmAnalyzeDuplicate: () -> Unit = {},
  onDismissDuplicatePrompt: () -> Unit = {},
  isPreviewModeActive: Boolean = false,
  onDismissPreview: () -> Unit = {},
) {
  val context = LocalContext.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val palette = LocalSunsetGlassPalette.current

  var clipboardCandidate by remember { mutableStateOf<String?>(null) }
  var queuePriorityDialogRecord by remember { mutableStateOf<DownloadRecordEntity?>(null) }

  val lazyListState = rememberLazyListState()
  var orderedQueue by remember(activeRecords) { mutableStateOf(activeRecords) }
  val dragController =
    rememberDragReorderController(
      lazyListState = lazyListState,
      getItemIds = { orderedQueue.map { it.id } },
      onSwapIds = { fromId, toId ->
        val fromIdx = orderedQueue.indexOfFirst { it.id == fromId }
        val toIdx = orderedQueue.indexOfFirst { it.id == toId }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
          val mutable = orderedQueue.toMutableList()
          val moved = mutable.removeAt(fromIdx)
          mutable.add(toIdx, moved)
          orderedQueue = mutable
        }
      },
      onDragFinished = { ids -> onPersistCustomOrder(ids) },
    )

  LaunchedEffect(activeRecords, dragController.draggedItemId) {
    if (dragController.draggedItemId == null) {
      orderedQueue = activeRecords
    }
  }

  val copyDescription: (String) -> Unit = { textToCopy ->
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("Description Achourius", textToCopy))
    onShowMessage("Description copiée dans le presse-papier.")
  }

  val safSaveLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
      if (uri != null) {
        onRequestNotificationPermission()
        onDownloadSelected(uri)
      }
    }

  LaunchedEffect(autoClipboardDetect) {
    if (autoClipboardDetect) {
      val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      val clipText = cm?.primaryClip?.getItemAt(0)?.text?.toString()
      val detected = clipText?.let { UrlClassifier.extractFirstUrl(it) }
      if (!detected.isNullOrBlank() && detected != uiState.urlInput) {
        clipboardCandidate = detected
      }
    }
  }

  val platformHomeLinks =
    remember {
      listOf(
        PlatformType.YOUTUBE to "https://www.youtube.com",
        PlatformType.FACEBOOK to "https://www.facebook.com",
        PlatformType.INSTAGRAM to "https://www.instagram.com",
        PlatformType.THREADS to "https://www.threads.net",
        PlatformType.X_TWITTER to "https://x.com",
        PlatformType.PINTEREST to "https://www.pinterest.com",
      )
    }

  val completedMedia =
    remember(allRecords) {
      allRecords
        .filter {
          DownloadStatus.fromName(it.status) == DownloadStatus.COMPLETED &&
            !it.localContentUri.isNullOrBlank() &&
            !it.localFileDeleted
        }
        .sortedByDescending { it.updatedAt }
        .take(6)
    }

  val recentActivity =
    remember(allRecords) {
      allRecords.sortedByDescending { it.updatedAt }.take(4)
    }

  AutumnSunsetBackdrop(modifier = modifier.fillMaxSize()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
        state = lazyListState,
        modifier = Modifier.widthIn(max = 680.dp).fillMaxSize().testTag("downloader_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // 1. Minimalist Autumn Sunset Hero Header
        item {
          DashboardHeroHeader(onCycleThemeMode = onCycleThemeMode)
        }

        if (isPreviewModeActive) {
          item {
            TemporaryPreviewBanner(onDismiss = onDismissPreview)
          }
        }

        // 2. Clipboard suggestion glass banner
        if (clipboardCandidate != null && clipboardCandidate != uiState.urlInput) {
          item {
            AutumnGlassCard(
              modifier = Modifier.fillMaxWidth().testTag("clipboard_banner"),
              shape = MaterialTheme.shapes.medium,
              accentBorderTint = palette.accentAmber,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  Icons.Rounded.AutoAwesome,
                  contentDescription = null,
                  tint = palette.accentAmber,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Lien détecté dans le presse-papier",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = clipboardCandidate.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Button(
                  onClick = {
                    val target = clipboardCandidate ?: return@Button
                    clipboardCandidate = null
                    onUrlChanged(target)
                    onAnalyze(target, false)
                  },
                  modifier = Modifier.testTag("clipboard_analyze_button"),
                ) {
                  Text("Analyser")
                }
              }
            }
          }
        }

        // 3. Streamlined Link Capture & Analysis Glass Card
        item {
          AutumnGlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              OutlinedTextField(
                value = uiState.urlInput,
                onValueChange = onUrlChanged,
                modifier = Modifier.fillMaxWidth().testTag("url_input"),
                label = { Text("Lien multimédia") },
                placeholder = {
                  Text("https://youtu.be/... ou facebook, instagram, threads, x, pinterest")
                },
                singleLine = true,
                keyboardOptions =
                  KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                keyboardActions =
                  KeyboardActions(
                    onSearch = {
                      keyboardController?.hide()
                      onAnalyze(uiState.urlInput, false)
                    }
                  ),
                trailingIcon = {
                  if (uiState.urlInput.isNotEmpty()) {
                    IconButton(
                      onClick = onClearUrl,
                      modifier = Modifier.testTag("clear_button"),
                    ) {
                      Icon(Icons.Rounded.Clear, contentDescription = "Effacer le lien")
                    }
                  }
                },
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = {
                    val cm =
                      context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val text = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    val extracted = UrlClassifier.extractFirstUrl(text) ?: text.trim()
                    if (extracted.isNotBlank()) {
                      onUrlChanged(extracted)
                    }
                  },
                  modifier = Modifier.weight(1f).testTag("paste_button"),
                ) {
                  Icon(
                    Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text("Coller")
                }

                Button(
                  onClick = {
                    keyboardController?.hide()
                    onAnalyze(uiState.urlInput, false)
                  },
                  enabled = !uiState.isAnalyzing && uiState.urlInput.isNotBlank(),
                  modifier = Modifier.weight(1.4f).testTag("analyze_button"),
                ) {
                  if (uiState.isAnalyzing) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(18.dp),
                      strokeWidth = 2.dp,
                      color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Analyse…")
                  } else {
                    Icon(
                      Icons.Rounded.Search,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Analyser")
                  }
                }
              }
            }
          }
        }

        // 4. Extraction Result Section (animated light reveal)
        item {
          AnimatedVisibility(
            visible = uiState.extractionResult != null,
            enter = fadeIn(),
            exit = fadeOut(),
          ) {
            uiState.extractionResult?.let { result ->
              ExtractionResultPanel(
                result = result,
                selectedVariantId = uiState.selectedVariantId,
                selectedPriority = uiState.selectedPriority,
                onSelectVariant = onSelectVariant,
                onSelectPriority = onSelectPriority,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onDownloadSelected = onDownloadSelected,
                onOpenSafPicker = { suggestedName -> safSaveLauncher.launch(suggestedName) },
                onAnalyze = onAnalyze,
                onOpenInBrowser = onOpenInBrowser,
                onCopyDescription = copyDescription,
              )
            }
          }
        }

        // 5. Statistics KPI Glass Grid
        item {
          DashboardStatisticsSection(
            totalCount = totalCount,
            activeDownloadsCount = orderedQueue.size,
            completedCount = completedCount,
            preservedFailedCount = preservedFailedCount,
            onOpenHistory = onOpenHistory,
            onOpenStatistics = onOpenStatistics,
          )
        }

        if (dataCapStatus != null && dataCapStatus.enabled) {
          item {
            AutumnGlassCard(
              modifier = Modifier.fillMaxWidth().testTag("dashboard_datacap_banner"),
              shape = MaterialTheme.shapes.medium,
              accentBorderTint =
                if (dataCapStatus.isLimitReached) MaterialTheme.colorScheme.error
                else palette.accentViolet,
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text =
                      if (dataCapStatus.isLimitReached) "Quota mensuel de données atteint"
                      else "Économiseur de données actif",
                    style = MaterialTheme.typography.labelLarge,
                    color =
                      if (dataCapStatus.isLimitReached) MaterialTheme.colorScheme.error
                      else MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text =
                      "${formatBytes(dataCapStatus.usedBytesThisMonth)} / ${formatBytes(dataCapStatus.limitBytesPerMonth)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                LinearProgressIndicator(
                  progress = { dataCapStatus.usageFraction.coerceIn(0f, 1f) },
                  modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
              }
            }
          }
        }

        // 6. Active & Queued Downloads Section
        item {
          DashboardSectionHeader(
            icon = Icons.Outlined.Downloading,
            title =
              if (orderedQueue.isNotEmpty()) "Téléchargements en cours (${orderedQueue.size})"
              else "Téléchargements en cours",
            accentColor = palette.accentAmber,
            actionLabel = if (orderedQueue.isNotEmpty()) "Gérer" else null,
            onAction = if (orderedQueue.isNotEmpty()) onOpenHistory else null,
            modifier = Modifier.testTag("dashboard_active_downloads_section"),
          )
        }

        if (orderedQueue.isEmpty()) {
          item {
            AutumnGlassCard(modifier = Modifier.fillMaxWidth()) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "Aucun téléchargement actif",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "Collez un lien ci-dessus ou parcourez une plateforme.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        } else {
          itemsIndexed(orderedQueue, key = { _, record -> record.id }) { index, record ->
            val status = DownloadStatus.fromName(record.status)
            val priority = DownloadPriority.fromLevel(record.priority)
            val isDragging = dragController.draggedItemId == record.id
            val visibleIds = orderedQueue.map { it.id }

            AutumnGlassCard(
              modifier =
                Modifier.fillMaxWidth()
                  .let {
                    if (isDragging) {
                      it.zIndex(1f).graphicsLayer { translationY = dragController.draggedOffsetY }
                    } else {
                      it.animateItem()
                    }
                  }
                  .testTag("queue_item_${record.id}"),
              elevated = isDragging,
              shape = MaterialTheme.shapes.medium,
              accentBorderTint = if (isDragging) MaterialTheme.colorScheme.primary else null,
            ) {
              Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                  ) {
                    Box(
                      modifier =
                        Modifier.size(32.dp)
                          .dragHandleReorder(itemId = record.id, controller = dragController)
                          .testTag("queue_drag_handle_${record.id}"),
                      contentAlignment = Alignment.Center,
                    ) {
                      Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = "Glisser pour réordonner",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                    PriorityBadgeChip(
                      priority = priority,
                      onClick = { queuePriorityDialogRecord = record },
                      modifier = Modifier.testTag("queue_priority_${record.id}"),
                    )
                    StatusPill(status = status)
                  }

                  Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                      onClick = { onMoveRecordStep(record.id, -1, visibleIds) },
                      enabled = index > 0,
                      modifier = Modifier.size(34.dp).testTag("queue_move_up_${record.id}"),
                    ) {
                      Icon(
                        Icons.Rounded.ArrowUpward,
                        contentDescription = "Monter",
                        modifier = Modifier.size(17.dp),
                      )
                    }
                    IconButton(
                      onClick = { onMoveRecordStep(record.id, +1, visibleIds) },
                      enabled = index < orderedQueue.lastIndex,
                      modifier = Modifier.size(34.dp).testTag("queue_move_down_${record.id}"),
                    ) {
                      Icon(
                        Icons.Rounded.ArrowDownward,
                        contentDescription = "Descendre",
                        modifier = Modifier.size(17.dp),
                      )
                    }
                  }
                }

                Text(
                  text = record.title,
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )

                val progressFraction =
                  if (record.totalBytes > 0L) (record.progressPercent / 100f).coerceIn(0f, 1f)
                  else null
                if (progressFraction != null) {
                  LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                  )
                } else if (status == DownloadStatus.DOWNLOADING) {
                  LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                  )
                }

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val statsText =
                    if (record.totalBytes > 0L) {
                      "${record.progressPercent}% • ${formatBytes(record.downloadedBytes)} / ${formatBytes(record.totalBytes)}"
                    } else {
                      "${formatBytes(record.downloadedBytes)} téléchargés"
                    }
                  Text(
                    text = statsText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )

                  if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED) {
                    OutlinedButton(
                      onClick = { onPauseDownload(record.id) },
                      modifier = Modifier.testTag("queue_pause_${record.id}"),
                    ) {
                      Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Pause")
                    }
                  } else if (status == DownloadStatus.PAUSED) {
                    Button(
                      onClick = { onResumeDownload(record) },
                      modifier = Modifier.testTag("queue_resume_${record.id}"),
                    ) {
                      Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Reprendre")
                    }
                  }
                }
              }
            }
          }
        }

        // 7. Quick Access & Platforms
        item {
          DashboardQuickAccessSection(
            platformLinks = platformHomeLinks,
            latestPlayableRecord = completedMedia.firstOrNull(),
            onOpenBrowser = onOpenInBrowser,
            onOpenHistory = onOpenHistory,
            onOpenProtection = onOpenProtection,
            onPlayRecord = onPlayRecord,
          )
        }

        // 8. Recent Activity
        item {
          DashboardRecentActivitySection(
            recentRecords = recentActivity,
            onPlayRecord = onPlayRecord,
            onResumeRecord = onResumeDownload,
            onOpenHistory = onOpenHistory,
          )
        }

        // 9. Library & Playlists
        item {
          DashboardLibrarySection(
            completedMedia = completedMedia,
            playlists = playlists,
            onPlayRecord = onPlayRecord,
            onSelectPlaylist = onSelectPlaylistInHistory,
            onOpenHistory = onOpenHistory,
          )
        }
      }
    }
  }

  queuePriorityDialogRecord?.let { target ->
    PriorityPickerDialog(
      title = "Priorité dans la file",
      currentPriority = DownloadPriority.fromLevel(target.priority),
      onSelect = { selectedPriority ->
        onChangeRecordPriority(target.id, selectedPriority)
        queuePriorityDialogRecord = null
      },
      onDismiss = { queuePriorityDialogRecord = null },
    )
  }

  uiState.pendingDuplicateCandidate?.let { dup ->
    AlertDialog(
      onDismissRequest = onDismissDuplicatePrompt,
      title = { Text("Doublon potentiel détecté") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "${dup.reason.label} :",
            style = MaterialTheme.typography.labelLarge,
            color = palette.accentAmber,
          )
          Text(
            text = dup.existingRecord.title,
            style = MaterialTheme.typography.titleSmall,
          )
          Text(
            text =
              "Statut actuel : ${DownloadStatus.fromName(dup.existingRecord.status).label}\n${dup.existingRecord.originalUrl}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = onConfirmAnalyzeDuplicate,
          modifier = Modifier.testTag("duplicate_confirm_anyway_button"),
        ) {
          Text("Analyser quand même")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TextButton(
            onClick = {
              onDismissDuplicatePrompt()
              onOpenHistory()
            },
            modifier = Modifier.testTag("duplicate_view_history_button"),
          ) {
            Text("Historique")
          }
          TextButton(onClick = onDismissDuplicatePrompt) {
            Text("Annuler")
          }
        }
      },
    )
  }
}
