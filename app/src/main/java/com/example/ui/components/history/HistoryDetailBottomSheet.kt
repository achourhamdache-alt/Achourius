package com.example.ui.components.history

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.components.PlatformBadge
import com.example.ui.components.PriorityBadgeChip
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.CoralError
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

/**
 * Rich contextual detail & action bottom sheet opened when tapping a Gallery tile,
 * a Publication body, or its overflow menu. Exposes every existing action cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HistoryDetailBottomSheet(
  record: DownloadRecordEntity,
  onDismiss: () -> Unit,
  onToggleFavorite: () -> Unit,
  onPlay: () -> Unit,
  onPause: () -> Unit,
  onRetry: () -> Unit,
  onOpenInBrowser: () -> Unit,
  onOpenPlaylistPicker: () -> Unit,
  onPickPriority: () -> Unit,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  onDeleteLocalFileKeepLink: () -> Unit,
  onDeleteRecord: () -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val platform = remember(record.platform) { PlatformType.fromName(record.platform) }
  val status = remember(record.status) { DownloadStatus.fromName(record.status) }
  val priority = remember(record.priority) { DownloadPriority.fromLevel(record.priority) }
  val durationOrQuality = remember(record.lastDurationMs, record.qualityLabel) {
    formatCompactDurationOrQuality(record)
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.testTag("history_detail_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      HistoryThumbnail(
        record = record,
        shape = RoundedCornerShape(20.dp),
        showCenterPlayWhenReady = canPlayRecord(record),
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
      ) {
        if (durationOrQuality != null) {
          TranslucentOverlayPill(
            text = durationOrQuality,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
          )
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        PlatformBadge(platform = platform)
        StatusPill(status = status)
        PriorityBadgeChip(
          priority = priority,
          onClick = {
            onDismiss()
            onPickPriority()
          },
        )
      }

      Text(
        text = record.title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.Bold,
      )

      val metaLines =
        buildList {
          if (!record.author.isNullOrBlank()) add("Auteur : ${record.author}")
          add("Ajouté le ${formatTimestamp(record.createdAt)}")
          if (!record.publishedAt.isNullOrBlank()) add("Publié : ${record.publishedAt}")
          if (record.totalBytes > 0L) add("Taille : ${formatBytes(record.totalBytes)}")
          if (!record.localFileName.isNullOrBlank()) add("Fichier : ${record.localFileName}")
        }
      Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        metaLines.forEach { line ->
          Text(
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (!record.description.isNullOrBlank()) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = record.description,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(
              onClick = {
                clipboard.setText(AnnotatedString(record.description))
                onShowMessage("Description copiée.")
              },
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              modifier = Modifier.testTag("sheet_copy_description_${record.id}"),
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Copier la description")
            }
          }
        }
      }

      if (!record.failureMessage.isNullOrBlank()) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = CoralError.copy(alpha = 0.12f),
          border = BorderStroke(0.75.dp, CoralError.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = record.failureMessage,
            style = MaterialTheme.typography.bodySmall,
            color = CoralError,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      // Primary CTA row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when {
          canPlayRecord(record) -> {
            Button(
              onClick = {
                onDismiss()
                onPlay()
              },
              colors = ButtonDefaults.buttonColors(containerColor = MintSuccess, contentColor = Color(0xFF042218)),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(6.dp))
              Text("Lire")
            }
          }
          canPauseRecord(record) -> {
            Button(
              onClick = {
                onDismiss()
                onPause()
              },
              colors = ButtonDefaults.buttonColors(containerColor = SunsetAmberOrange, contentColor = Color(0xFF2B1400)),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(6.dp))
              Text("Pause")
            }
          }
          else -> {
            Button(
              onClick = {
                onDismiss()
                onRetry()
              },
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
              Spacer(Modifier.width(6.dp))
              Text(if (status == DownloadStatus.PAUSED) "Reprendre" else "Relancer")
            }
          }
        }

        FilledTonalButton(
          onClick = onToggleFavorite,
          modifier = Modifier.weight(1f).testTag("sheet_favorite_button_${record.id}"),
        ) {
          Icon(
            imageVector = if (record.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            contentDescription = null,
            tint = if (record.isFavorite) SunsetAmberOrange else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text(if (record.isFavorite) "Favori" else "Ajouter favori", maxLines = 1)
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

      // Secondary action grid
      SheetActionButton(
        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
        label = "Ajouter à une collection ou playlist",
        tint = SunsetSoftViolet,
        onClick = {
          onDismiss()
          onOpenPlaylistPicker()
        },
      )
      SheetActionButton(
        icon = Icons.Rounded.OpenInBrowser,
        label = "Ouvrir le lien original dans le navigateur",
        onClick = {
          onDismiss()
          onOpenInBrowser()
        },
      )
      SheetActionButton(
        icon = Icons.Rounded.ContentCopy,
        label = "Copier le lien original",
        onClick = {
          clipboard.setText(AnnotatedString(record.originalUrl))
          onShowMessage("Lien copié.")
        },
      )
      SheetActionButton(
        icon = Icons.Rounded.Share,
        label = "Partager ce lien",
        onClick = {
          runCatching {
            val shareIntent =
              Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, record.title)
                putExtra(Intent.EXTRA_TEXT, "${record.title}\n${record.originalUrl}")
              }
            context.startActivity(Intent.createChooser(shareIntent, "Partager via…"))
          }.onFailure {
            onShowMessage("Impossible d'ouvrir le partage.")
          }
        },
      )
      SheetActionButton(
        icon = Icons.Rounded.Flag,
        label = "Changer la priorité (${priority.label})",
        onClick = {
          onDismiss()
          onPickPriority()
        },
      )

      if (canMoveUp || canMoveDown) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = {
              onMoveUp()
              onDismiss()
            },
            enabled = canMoveUp,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Monter")
          }
          OutlinedButton(
            onClick = {
              onMoveDown()
              onDismiss()
            },
            enabled = canMoveDown,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Descendre")
          }
        }
      }

      if (status == DownloadStatus.COMPLETED && !record.localFileDeleted && !record.localContentUri.isNullOrBlank()) {
        SheetActionButton(
          icon = Icons.Rounded.CleaningServices,
          label = "Supprimer le fichier local (garder le lien)",
          tint = SunsetAmberOrange,
          onClick = {
            onDismiss()
            onDeleteLocalFileKeepLink()
          },
        )
      }

      SheetActionButton(
        icon = Icons.Rounded.DeleteOutline,
        label = "Retirer de l'historique",
        tint = CoralError,
        onClick = {
          onDismiss()
          onDeleteRecord()
        },
      )

      // Original URL display
      Text(
        text = record.originalUrl,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SheetActionButton(
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
  tint: Color = MaterialTheme.colorScheme.onSurface,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        color = tint,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
