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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.components.AutumnGlassCard
import com.example.ui.components.platformAccentColor
import com.example.ui.theme.SunsetAmberOrange

/**
 * Large visual Gallery tile used inside Gallery rows and Hybrid alternating grid blocks.
 * Tapping opens the rich contextual actions sheet (or toggles multiselect when active).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryGalleryTileCard(
  record: DownloadRecordEntity,
  onClick: () -> Unit,
  onLongPressSelect: () -> Unit,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
  selectionMode: Boolean = false,
  isSelected: Boolean = false,
  thumbnailAspectRatio: Float = 4f / 5f,
) {
  val platform = remember(record.platform) { PlatformType.fromName(record.platform) }
  val status = remember(record.status) { DownloadStatus.fromName(record.status) }
  val accent = platformAccentColor(platform)
  val (statusLabel, statusColor, statusIcon) = statusShortLabelAndStyle(status)
  val durationOrQuality = remember(record.lastDurationMs, record.qualityLabel) {
    formatCompactDurationOrQuality(record)
  }
  val relativeDate = remember(record.updatedAt) { formatRelativeDateFr(record.updatedAt) }

  val starScale by animateFloatAsState(
    targetValue = if (record.isFavorite) 1.15f else 1f,
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
    label = "tile_fav_scale",
  )
  val starTint by animateColorAsState(
    targetValue = if (record.isFavorite) SunsetAmberOrange else Color.White.copy(alpha = 0.90f),
    label = "tile_fav_tint",
  )

  val borderTint: Color? =
    when {
      isSelected -> SunsetAmberOrange
      record.isFavorite -> SunsetAmberOrange.copy(alpha = 0.55f)
      else -> null
    }

  AutumnGlassCard(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("history_item_${record.id}")
        .combinedClickable(
          onClick = onClick,
          onLongClick = onLongPressSelect,
        ),
    elevated = isSelected,
    shape = RoundedCornerShape(20.dp),
    accentBorderTint = borderTint,
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      HistoryThumbnail(
        record = record,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 12.dp, bottomEnd = 12.dp),
        modifier = Modifier.fillMaxWidth().aspectRatio(thumbnailAspectRatio),
      ) {
        // Top-left platform badge or selection indicator
        if (selectionMode) {
          Surface(
            shape = CircleShape,
            color = if (isSelected) SunsetAmberOrange else Color.Black.copy(alpha = 0.55f),
            border = BorderStroke(1.5.dp, if (isSelected) Color.White else Color.White.copy(alpha = 0.7f)),
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp),
          ) {
            if (isSelected) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.CheckCircle,
                  contentDescription = "Sélectionné",
                  tint = Color(0xFF2B1400),
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        } else {
          TranslucentOverlayPill(
            text = platform.displayName,
            tint = accent,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 6.dp, end = 50.dp),
          )
        }

        // Bottom overlay bar: constrained Row guarantees status & duration pills NEVER overlap
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .align(Alignment.BottomCenter)
              .padding(horizontal = 6.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TranslucentOverlayPill(
            text =
              if (status == DownloadStatus.DOWNLOADING) "${record.progressPercent}%"
              else statusLabel,
            icon = statusIcon,
            tint = statusColor,
            modifier = Modifier.weight(1f, fill = false).testTag("gallery_status_pill_${record.id}"),
          )

          if (durationOrQuality != null) {
            Spacer(modifier = Modifier.width(4.dp))
            TranslucentOverlayPill(
              text = durationOrQuality,
              modifier = Modifier.weight(1f, fill = false).testTag("gallery_meta_pill_${record.id}"),
            )
          }
        }
      }

      // Top-right 48.dp touch target favorite toggle
      IconButton(
        onClick = onToggleFavorite,
        modifier = Modifier.align(Alignment.TopEnd).size(48.dp).testTag("favorite_button_${record.id}"),
      ) {
        Surface(
          shape = CircleShape,
          color = Color.Black.copy(alpha = 0.44f),
          border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.25f)),
          modifier = Modifier.size(32.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = if (record.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
              contentDescription = if (record.isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
              tint = starTint,
              modifier = Modifier.size(18.dp).scale(starScale),
            )
          }
        }
      }
    }

    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(
        text = record.title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = record.author?.takeIf { it.isNotBlank() } ?: platform.displayName,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        if (relativeDate.isNotBlank()) {
          Text(
            text = relativeDate,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            maxLines = 1,
            modifier = Modifier.padding(start = 6.dp),
          )
        }
      }
    }
  }
}
