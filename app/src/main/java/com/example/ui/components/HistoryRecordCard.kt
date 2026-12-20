package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.FailureCategory
import com.example.model.PlatformType
import com.example.ui.screens.isVirtualEmulatorEnvironment
import com.example.ui.theme.WarmAmber

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryRecordCard(
  record: DownloadRecordEntity,
  positionIndex: Int,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  selectionMode: Boolean,
  isSelected: Boolean,
  isDragging: Boolean,
  dragController: DragReorderController,
  selectedPlaylistId: Long?,
  onToggleSelected: () -> Unit,
  onLongPressSelect: () -> Unit,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
  onPickPriority: () -> Unit,
  onPlayRecord: () -> Unit = {},
  onRetryRecord: () -> Unit,
  onPauseDownload: () -> Unit,
  onOpenInBrowser: () -> Unit,
  onPlaylistAction: () -> Unit,
  onDeleteLocalFileRequest: () -> Unit,
  onDeleteRecordRequest: () -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val platform = PlatformType.fromName(record.platform)
  val status = DownloadStatus.fromName(record.status)
  val priority = DownloadPriority.fromLevel(record.priority)
  val category = FailureCategory.fromName(record.failureCategory)
  var descExpanded by remember(record.id, record.description) { mutableStateOf(false) }

  val borderStroke =
    when {
      isDragging -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
      isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
      status.isTerminalFailureOrBlocked -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      status == DownloadStatus.COMPLETED && record.localFileDeleted ->
        BorderStroke(1.dp, WarmAmber.copy(alpha = 0.6f))
      else -> null
    }

  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .combinedClickable(
          onClick = { if (selectionMode) onToggleSelected() },
          onLongClick = onLongPressSelect,
        )
        .testTag("history_item_${record.id}"),
    shape = MaterialTheme.shapes.large,
    elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 10.dp else 1.dp),
    colors =
      CardDefaults.cardColors(
        containerColor =
          if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
          else MaterialTheme.colorScheme.surface
      ),
    border = borderStroke,
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      // Top control & status header row: multi-select checkbox, drag handle, up/down, badges
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f),
        ) {
          if (selectionMode) {
            Checkbox(
              checked = isSelected,
              onCheckedChange = { onToggleSelected() },
              modifier = Modifier.testTag("select_record_${record.id}"),
            )
          } else {
            Box(
              modifier =
                Modifier.size(36.dp)
                  .dragHandleReorder(itemId = record.id, controller = dragController)
                  .testTag("drag_handle_${record.id}"),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = "Glisser pour réordonner",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
              )
            }
          }
          Text(
            text = "#${positionIndex + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
          )
          PlatformBadge(platform = platform)
          PriorityBadgeChip(
            priority = priority,
            onClick = onPickPriority,
            modifier = Modifier.testTag("priority_chip_${record.id}"),
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onMoveUp,
            enabled = canMoveUp,
            modifier = Modifier.size(36.dp).testTag("move_up_${record.id}"),
          ) {
            Icon(
              Icons.Rounded.ArrowUpward,
              contentDescription = "Monter",
              modifier = Modifier.size(18.dp),
            )
          }
          IconButton(
            onClick = onMoveDown,
            enabled = canMoveDown,
            modifier = Modifier.size(36.dp).testTag("move_down_${record.id}"),
          ) {
            Icon(
              Icons.Rounded.ArrowDownward,
              contentDescription = "Descendre",
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatusPill(status = status)
        if (!record.qualityLabel.isNullOrBlank()) {
          Text(
            text = record.qualityLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      // Thumbnail + Title + Author/Date
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
      ) {
        if (!record.thumbnailUrl.isNullOrBlank()) {
          val allowHardware = remember { !isVirtualEmulatorEnvironment() }
          AsyncImage(
            model =
              remember(record.thumbnailUrl, allowHardware) {
                ImageRequest.Builder(context)
                  .data(record.thumbnailUrl)
                  .allowHardware(allowHardware)
                  .crossfade(true)
                  .build()
              },
            contentDescription = record.title,
            contentScale = ContentScale.Crop,
            modifier =
              Modifier.size(width = 76.dp, height = 56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
          )
        }
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = record.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          if (!record.author.isNullOrBlank() || !record.publishedAt.isNullOrBlank()) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (!record.author.isNullOrBlank()) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(3.dp),
                  modifier = Modifier.weight(1f, fill = false),
                ) {
                  Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = record.author,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              if (!record.publishedAt.isNullOrBlank()) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                  Icon(
                    Icons.Rounded.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = record.publishedAt,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                  )
                }
              }
            }
          }
        }
      }

      Text(
        text = record.originalUrl,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      if (status.isActiveNow || status == DownloadStatus.PAUSED) {
        val progressFraction =
          if (record.totalBytes > 0L) (record.progressPercent / 100f).coerceIn(0f, 1f) else null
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
      }

      if (status == DownloadStatus.COMPLETED && record.localFileDeleted) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = WarmAmber.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth().testTag("local_deleted_badge_${record.id}"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Rounded.FolderDelete,
              contentDescription = null,
              tint = WarmAmber,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Fichier local supprimé — lien original et métadonnées conservés",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      if (!record.description.isNullOrBlank()) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = record.description,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = if (descExpanded) Int.MAX_VALUE else 2,
              overflow = TextOverflow.Ellipsis,
            )
            if (record.description.length > 100 || record.description.contains('\n')) {
              TextButton(
                onClick = { descExpanded = !descExpanded },
                modifier = Modifier.align(Alignment.End),
              ) {
                Text(if (descExpanded) "Réduire" else "Description complète")
              }
            }
          }
        }
      }

      if (!record.failureMessage.isNullOrBlank() && status != DownloadStatus.COMPLETED) {
        val prefix = if (category != FailureCategory.NONE) "${category.label} : " else ""
        Text(
          text = "$prefix${record.failureMessage}",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val sizeText = if (record.totalBytes > 0L) "${formatBytes(record.totalBytes)} • " else ""
        val resumeText =
          if (status == DownloadStatus.COMPLETED && !record.localFileDeleted && record.lastPlaybackPositionMs >= 2_000L) {
            " • Reprise ${com.example.ui.screens.formatPlayerMillis(record.lastPlaybackPositionMs)}"
          } else {
            ""
          }
        Text(
          text = "$sizeText${formatTimestamp(record.updatedAt)}$resumeText",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onPlaylistAction,
            modifier = Modifier.testTag("playlist_action_button_${record.id}"),
          ) {
            Icon(
              Icons.AutoMirrored.Rounded.PlaylistAdd,
              contentDescription =
                if (selectedPlaylistId != null) "Retirer de cette playlist"
                else "Ajouter à une playlist",
              tint = MaterialTheme.colorScheme.primary,
            )
          }

          if (status == DownloadStatus.COMPLETED && !record.localFileDeleted && !record.localContentUri.isNullOrBlank()) {
            IconButton(
              onClick = onDeleteLocalFileRequest,
              modifier = Modifier.testTag("delete_local_file_button_${record.id}"),
            ) {
              Icon(
                Icons.Rounded.DeleteForever,
                contentDescription = "Supprimer le fichier local (conserver le lien)",
                tint = WarmAmber,
              )
            }
          }

          IconButton(
            onClick = onDeleteRecordRequest,
            modifier = Modifier.testTag("delete_record_button_${record.id}"),
          ) {
            Icon(
              Icons.Rounded.DeleteOutline,
              contentDescription = "Retirer de l'historique",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      // Primary actions row adapted cleanly per state
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        when {
          status == DownloadStatus.COMPLETED && !record.localFileDeleted && !record.localContentUri.isNullOrBlank() -> {
            Button(
              onClick = onPlayRecord,
              modifier = Modifier.weight(1f).testTag("play_record_button_${record.id}"),
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Lire")
            }
            OutlinedButton(
              onClick = {
                runCatching {
                  val shareIntent =
                    Intent(Intent.ACTION_SEND).apply {
                      type = record.mimeType ?: "*/*"
                      putExtra(Intent.EXTRA_STREAM, record.localContentUri.toUri())
                      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                  context.startActivity(Intent.createChooser(shareIntent, "Partager le média"))
                }.onFailure {
                  onShowMessage("Impossible de partager ce fichier.")
                }
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Partager")
            }
            IconButton(
              onClick = {
                runCatching {
                  val intent =
                    Intent(Intent.ACTION_VIEW).apply {
                      setDataAndType(record.localContentUri.toUri(), record.mimeType ?: "*/*")
                      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                  context.startActivity(intent)
                }.onFailure {
                  onShowMessage("Aucune application externe compatible trouvée.")
                }
              },
            ) {
              Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = "Ouvrir avec une autre application",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            IconButton(
              onClick = onOpenInBrowser,
              modifier = Modifier.testTag("open_original_history_${record.id}"),
            ) {
              Icon(
                Icons.Rounded.Public,
                contentDescription = "Ouvrir le lien original dans le navigateur",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }

          status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED || status == DownloadStatus.ANALYZING -> {
            OutlinedButton(
              onClick = onPauseDownload,
              modifier = Modifier.weight(1f).testTag("pause_record_button_${record.id}"),
            ) {
              Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Pause")
            }
            OutlinedButton(
              onClick = onOpenInBrowser,
              modifier = Modifier.weight(1f).testTag("open_original_history_${record.id}"),
            ) {
              Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Navigateur")
            }
          }

          else -> {
            val (btnLabel, btnIcon) =
              when {
                status == DownloadStatus.PAUSED -> "Reprendre" to Icons.Rounded.PlayArrow
                status == DownloadStatus.ANALYZED -> "Télécharger" to Icons.Rounded.Download
                status == DownloadStatus.COMPLETED && record.localFileDeleted ->
                  "Re-télécharger" to Icons.Rounded.Download
                else -> "Relancer" to Icons.Rounded.Refresh
              }
            Button(
              onClick = onRetryRecord,
              modifier = Modifier.weight(1f).testTag("retry_record_button_${record.id}"),
            ) {
              Icon(btnIcon, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text(btnLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
              onClick = onOpenInBrowser,
              modifier = Modifier.weight(1f).testTag("open_original_history_${record.id}"),
            ) {
              Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Navigateur")
            }
            IconButton(
              onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Lien Achourius", record.originalUrl))
                onShowMessage("Lien copié dans le presse-papier.")
              }
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = "Copier le lien")
            }
          }
        }
      }

      if (!record.description.isNullOrBlank()) {
        OutlinedButton(
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Description Achourius", record.description))
            onShowMessage("Description copiée dans le presse-papier.")
          },
          modifier = Modifier.fillMaxWidth().testTag("copy_history_description_${record.id}"),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Copier la description")
        }
      }
    }
  }
}
