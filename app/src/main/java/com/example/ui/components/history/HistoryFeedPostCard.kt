package com.example.ui.components.history

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.components.AutumnGlassCard
import com.example.ui.components.DragReorderController
import com.example.ui.components.PriorityBadgeChip
import com.example.ui.components.dragHandleReorder
import com.example.ui.components.formatBytes
import com.example.ui.components.platformAccentColor
import com.example.ui.theme.CoralError
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

/**
 * Social-style immersive Publication card used in both HYBRID and FEED modes.
 * Features a large 16:9 thumbnail, crisp author/platform header, animated favorite star,
 * failure/offline notice banner preserving the original link, and streamlined actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryFeedPostCard(
  record: DownloadRecordEntity,
  onOpenDetails: () -> Unit,
  onToggleFavorite: () -> Unit,
  onPlay: () -> Unit,
  onPause: () -> Unit,
  onRetry: () -> Unit,
  onOpenInBrowser: () -> Unit,
  onOpenPlaylistPicker: () -> Unit,
  onDeleteLocalFileKeepLink: () -> Unit,
  onDeleteRecord: () -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
  selectionMode: Boolean = false,
  isSelected: Boolean = false,
  onToggleSelected: () -> Unit = {},
  onLongPressSelect: () -> Unit = {},
  reorderMode: Boolean = false,
  positionIndex: Int = 0,
  canMoveUp: Boolean = false,
  canMoveDown: Boolean = false,
  dragController: DragReorderController? = null,
  onPickPriority: () -> Unit = {},
  onMoveUp: () -> Unit = {},
  onMoveDown: () -> Unit = {},
  isDuplicate: Boolean = false,
) {
  val clipboard = LocalClipboardManager.current
  val platform = remember(record.platform) { PlatformType.fromName(record.platform) }
  val status = remember(record.status) { DownloadStatus.fromName(record.status) }
  val priority = remember(record.priority) { DownloadPriority.fromLevel(record.priority) }
  val accent = platformAccentColor(platform)
  val (statusLabel, statusColor, statusIcon) = statusShortLabelAndStyle(status)
  val relativeDate = remember(record.updatedAt) { formatRelativeDateFr(record.updatedAt) }
  val durationOrQuality = remember(record.lastDurationMs, record.qualityLabel) {
    formatCompactDurationOrQuality(record)
  }
  var descriptionExpanded by remember(record.id) { mutableStateOf(false) }

  val starScale by animateFloatAsState(
    targetValue = if (record.isFavorite) 1.15f else 1f,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
    label = "feed_fav_scale",
  )
  val starTint by animateColorAsState(
    targetValue = if (record.isFavorite) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
    label = "feed_fav_tint",
  )

  val borderTint: Color? =
    when {
      isSelected -> SunsetAmberOrange
      status == DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.primary
      record.isFavorite -> SunsetAmberOrange.copy(alpha = 0.65f)
      else -> null
    }

  AutumnGlassCard(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("history_item_${record.id}")
        .combinedClickable(
          onClick = { if (selectionMode) onToggleSelected() else onOpenDetails() },
          onLongClick = { if (!reorderMode) onLongPressSelect() },
        ),
    elevated = status.isActiveNow || isSelected,
    shape = RoundedCornerShape(24.dp),
    accentBorderTint = borderTint,
  ) {
    // 1) Publication header
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (selectionMode) {
        Checkbox(
          checked = isSelected,
          onCheckedChange = { onToggleSelected() },
          modifier = Modifier.testTag("select_record_${record.id}"),
        )
      } else if (reorderMode && dragController != null) {
        Box(
          modifier =
            Modifier.size(48.dp)
              .dragHandleReorder(itemId = record.id, controller = dragController)
              .testTag("drag_handle_${record.id}"),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.DragHandle,
            contentDescription = "Glisser pour réordonner",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
          )
        }
      } else {
        Surface(
          shape = CircleShape,
          color = accent.copy(alpha = 0.18f),
          border = BorderStroke(1.dp, accent.copy(alpha = 0.48f)),
          modifier = Modifier.size(34.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = platform.displayName.take(1).uppercase(),
              style = MaterialTheme.typography.labelLarge,
              color = accent,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = record.author?.takeIf { it.isNotBlank() } ?: platform.displayName,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (reorderMode) {
            Text(
              text = "#${positionIndex + 1}",
              style = MaterialTheme.typography.labelSmall,
              color = SunsetSoftViolet,
              fontWeight = FontWeight.Bold,
            )
          }
        }
        val subtitleParts =
          buildList {
            add(platform.displayName)
            if (relativeDate.isNotBlank()) add(relativeDate)
            if (isDuplicate) add("Doublon")
          }
        Text(
          text = subtitleParts.joinToString(" • "),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (reorderMode) {
        IconButton(
          onClick = onMoveUp,
          enabled = canMoveUp,
          modifier = Modifier.size(48.dp).testTag("move_up_${record.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.ArrowUpward,
            contentDescription = "Monter",
            modifier = Modifier.size(20.dp),
          )
        }
        IconButton(
          onClick = onMoveDown,
          enabled = canMoveDown,
          modifier = Modifier.size(48.dp).testTag("move_down_${record.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.ArrowDownward,
            contentDescription = "Descendre",
            modifier = Modifier.size(20.dp),
          )
        }
      } else {
        IconButton(
          onClick = onToggleFavorite,
          modifier = Modifier.size(48.dp).testTag("favorite_button_${record.id}"),
        ) {
          Icon(
            imageVector = if (record.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            contentDescription = if (record.isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
            tint = starTint,
            modifier = Modifier.size(22.dp).scale(starScale),
          )
        }
        IconButton(
          onClick = onOpenDetails,
          modifier = Modifier.size(48.dp).testTag("more_actions_button_${record.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "Toutes les actions",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }

    // 2) Full-width immersive thumbnail
    HistoryThumbnail(
      record = record,
      shape = RoundedCornerShape(18.dp),
      showCenterPlayWhenReady = canPlayRecord(record),
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).aspectRatio(16f / 9f),
    ) {
      TranslucentOverlayPill(
        text =
          if (status == DownloadStatus.DOWNLOADING) "${record.progressPercent}%"
          else statusLabel,
        icon = statusIcon,
        tint = statusColor,
        modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
      )

      if (durationOrQuality != null) {
        TranslucentOverlayPill(
          text = durationOrQuality,
          modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
        )
      }

      if (record.totalBytes > 0L) {
        val sizeText =
          if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PAUSED) {
            "${formatBytes(record.downloadedBytes)} / ${formatBytes(record.totalBytes)}"
          } else {
            formatBytes(record.totalBytes)
          }
        TranslucentOverlayPill(
          text = sizeText,
          modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
        )
      }
    }

    // 3) Title, description & status metadata
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = record.title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      if (!record.description.isNullOrBlank()) {
        Text(
          text = record.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = if (descriptionExpanded) 8 else 2,
          overflow = TextOverflow.Ellipsis,
          modifier =
            Modifier.combinedClickable(
              onClick = { descriptionExpanded = !descriptionExpanded },
              onLongClick = {
                clipboard.setText(AnnotatedString(record.description))
                onShowMessage("Description copiée.")
              },
            ),
        )
      }

      if (reorderMode) {
        PriorityBadgeChip(
          priority = priority,
          onClick = onPickPriority,
          modifier = Modifier.testTag("priority_chip_${record.id}"),
        )
      }

      // Notice banner for failed / offline / deleted local file records
      if (status.isTerminalFailureOrBlocked || record.localFileDeleted) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color =
            if (status.isTerminalFailureOrBlocked) CoralError.copy(alpha = 0.12f)
            else SunsetAmberOrange.copy(alpha = 0.12f),
          border =
            BorderStroke(
              0.75.dp,
              if (status.isTerminalFailureOrBlocked) CoralError.copy(alpha = 0.35f)
              else SunsetAmberOrange.copy(alpha = 0.35f),
            ),
          modifier =
            Modifier.fillMaxWidth().let { base ->
              if (record.localFileDeleted) base.testTag("local_deleted_badge_${record.id}")
              else base
            },
        ) {
          Text(
            text =
              when {
                record.localFileDeleted ->
                  "Fichier local retiré — le lien original et les métadonnées sont conservés."
                !record.failureMessage.isNullOrBlank() -> record.failureMessage
                else -> "Lien original et métadonnées conservés en sécurité."
              },
            style = MaterialTheme.typography.labelSmall,
            color =
              if (status.isTerminalFailureOrBlocked) CoralError
              else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
          )
        }
      }

      // 4) Adaptive action bar: guarantees Reprendre/Relancer stay legible on 360 dp and large fonts
      val fontScale = LocalDensity.current.fontScale
      val hasDescription = !record.description.isNullOrBlank()
      val isCompletedLocal =
        status == DownloadStatus.COMPLETED &&
          !record.localFileDeleted &&
          !record.localContentUri.isNullOrBlank()

      val primaryActionButton: @Composable (Modifier) -> Unit = { btnModifier ->
        when {
          canPlayRecord(record) -> {
            Button(
              onClick = onPlay,
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MintSuccess,
                  contentColor = Color(0xFF042218),
                ),
              modifier = btnModifier.heightIn(min = 48.dp).testTag("play_record_button_${record.id}"),
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("Lire", maxLines = 1, softWrap = false)
            }
          }
          canPauseRecord(record) -> {
            Button(
              onClick = onPause,
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = SunsetAmberOrange,
                  contentColor = Color(0xFF2B1400),
                ),
              modifier = btnModifier.heightIn(min = 48.dp).testTag("pause_record_button_${record.id}"),
            ) {
              Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("Pause", maxLines = 1, softWrap = false)
            }
          }
          else -> {
            Button(
              onClick = onRetry,
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              modifier = btnModifier.heightIn(min = 48.dp).testTag("retry_record_button_${record.id}"),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text(
                text = if (status == DownloadStatus.PAUSED) "Reprendre" else "Relancer",
                maxLines = 1,
                softWrap = false,
              )
            }
          }
        }
      }

      val copyDescriptionIconButton: @Composable () -> Unit = {
        if (hasDescription) {
          IconButton(
            onClick = {
              clipboard.setText(AnnotatedString(record.description.orEmpty()))
              onShowMessage("Description copiée.")
            },
            modifier = Modifier.size(48.dp).testTag("copy_history_description_${record.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.ContentCopy,
              contentDescription = "Copier la description",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(19.dp),
            )
          }
        }
      }

      val trailingActionIcons: @Composable () -> Unit = {
        IconButton(
          onClick = onOpenPlaylistPicker,
          modifier = Modifier.size(48.dp).testTag("playlist_action_button_${record.id}"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
            contentDescription = "Ajouter à une collection",
            tint = SunsetSoftViolet,
            modifier = Modifier.size(21.dp),
          )
        }
        IconButton(
          onClick = onOpenInBrowser,
          modifier = Modifier.size(48.dp).testTag("open_original_history_${record.id}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.OpenInBrowser,
            contentDescription = "Ouvrir le lien original",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
        if (isCompletedLocal) {
          IconButton(
            onClick = onDeleteLocalFileKeepLink,
            modifier = Modifier.size(48.dp).testTag("delete_local_file_button_${record.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.CleaningServices,
              contentDescription = "Supprimer le fichier local en gardant le lien",
              tint = SunsetAmberOrange,
              modifier = Modifier.size(19.dp),
            )
          }
        } else {
          IconButton(
            onClick = onDeleteRecord,
            modifier = Modifier.size(48.dp).testTag("delete_record_button_${record.id}"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = "Retirer de l'historique",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        val isNarrow = maxWidth < 340.dp
        val stackTwoRows = isNarrow && fontScale >= 1.25f

        if (stackTwoRows) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            primaryActionButton(Modifier.fillMaxWidth())
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              copyDescriptionIconButton()
              trailingActionIcons()
            }
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              modifier = Modifier.weight(1f, fill = false),
            ) {
              primaryActionButton(Modifier)
              // On compact phones (<340 dp), secondary "Copier la description" lives in long-press
              // and in the contextual detail sheet so Reprendre/Relancer always have full width.
              if (!isNarrow) {
                copyDescriptionIconButton()
              }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              trailingActionIcons()
            }
          }
        }
      }
    }
  }
}
