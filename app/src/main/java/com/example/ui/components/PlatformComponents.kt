package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DownloadPriority
import com.example.model.DownloadStatus
import com.example.model.FailureCategory
import com.example.model.PlatformType
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.WarmAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun platformAccentColor(platform: PlatformType): Color =
  when (platform) {
    PlatformType.YOUTUBE -> Color(0xFFEF4444)
    PlatformType.FACEBOOK -> Color(0xFF3B82F6)
    PlatformType.INSTAGRAM -> Color(0xFFEC4899)
    PlatformType.THREADS -> Color(0xFF94A3B8)
    PlatformType.X_TWITTER -> Color(0xFF38BDF8)
    PlatformType.PINTEREST -> Color(0xFFE11D48)
    PlatformType.DIRECT -> Color(0xFF10B981)
    PlatformType.GENERIC_WEB -> Color(0xFF22D3EE)
  }

@Composable
fun PlatformBadge(platform: PlatformType, modifier: Modifier = Modifier) {
  val accent = platformAccentColor(platform)
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = accent.copy(alpha = 0.16f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
  ) {
    Text(
      text = platform.displayName,
      style = MaterialTheme.typography.labelSmall,
      color = accent,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun StatusPill(status: DownloadStatus, modifier: Modifier = Modifier) {
  val (bgColor, fgColor, icon) =
    when (status) {
      DownloadStatus.ANALYZED ->
        Triple(Color(0xFF06B6D4).copy(alpha = 0.16f), Color(0xFF0891B2), Icons.Rounded.AutoAwesome)
      DownloadStatus.COMPLETED ->
        Triple(MintSuccess.copy(alpha = 0.16f), MintSuccess, Icons.Rounded.CheckCircle)
      DownloadStatus.DOWNLOADING,
      DownloadStatus.ANALYZING ->
        Triple(
          MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
          MaterialTheme.colorScheme.primary,
          Icons.Rounded.Downloading,
        )
      DownloadStatus.QUEUED ->
        Triple(
          MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
          MaterialTheme.colorScheme.secondary,
          Icons.Rounded.Schedule,
        )
      DownloadStatus.PAUSED ->
        Triple(WarmAmber.copy(alpha = 0.16f), WarmAmber, Icons.Rounded.PauseCircle)
      DownloadStatus.AUTH_REQUIRED ->
        Triple(WarmAmber.copy(alpha = 0.18f), WarmAmber, Icons.Rounded.Lock)
      DownloadStatus.DRM_BLOCKED ->
        Triple(WarmAmber.copy(alpha = 0.2f), WarmAmber, Icons.Rounded.Shield)
      DownloadStatus.PRIVATE_UNAVAILABLE ->
        Triple(
          MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f),
          MaterialTheme.colorScheme.onSurfaceVariant,
          Icons.Rounded.VisibilityOff,
        )
      DownloadStatus.NETWORK_ERROR ->
        Triple(
          MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
          MaterialTheme.colorScheme.error,
          Icons.Rounded.CloudOff,
        )
      DownloadStatus.FAILED ->
        Triple(
          MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
          MaterialTheme.colorScheme.error,
          Icons.Rounded.ErrorOutline,
        )
    }

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = bgColor,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = status.label,
        tint = fgColor,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = status.label,
        style = MaterialTheme.typography.labelSmall,
        color = fgColor,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun PriorityBadgeChip(
  priority: DownloadPriority,
  onClick: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val (fgColor, icon) =
    when (priority) {
      DownloadPriority.URGENT -> Color(0xFFEF4444) to Icons.Rounded.KeyboardDoubleArrowUp
      DownloadPriority.HIGH -> WarmAmber to Icons.Rounded.ArrowUpward
      DownloadPriority.NORMAL -> MaterialTheme.colorScheme.primary to Icons.Rounded.Flag
      DownloadPriority.LOW -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.Rounded.ArrowDownward
    }
  Surface(
    modifier =
      if (onClick != null) {
        modifier.clickable(onClick = onClick)
      } else {
        modifier
      },
    shape = RoundedCornerShape(8.dp),
    color = fgColor.copy(alpha = 0.13f),
    border = BorderStroke(1.dp, fgColor.copy(alpha = 0.35f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(icon, contentDescription = "Priorité ${priority.label}", tint = fgColor, modifier = Modifier.size(13.dp))
      Text(
        text = priority.label,
        style = MaterialTheme.typography.labelSmall,
        color = fgColor,
        fontWeight = FontWeight.SemiBold,
      )
    }
  }
}

@Composable
fun PriorityPickerDialog(
  title: String,
  currentPriority: DownloadPriority,
  onSelect: (DownloadPriority) -> Unit,
  onDismiss: () -> Unit,
) {
  var selected by remember(currentPriority) { mutableStateOf(currentPriority) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DownloadPriority.entries.reversed().forEach { entry ->
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clickable { selected = entry }
                .padding(vertical = 6.dp)
                .testTag("priority_option_${entry.name.lowercase()}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            RadioButton(selected = selected == entry, onClick = { selected = entry })
            PriorityBadgeChip(priority = entry)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSelect(selected) },
        modifier = Modifier.testTag("confirm_priority_button"),
      ) {
        Text("Appliquer")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Annuler") }
    },
  )
}

@Composable
fun DiagnosticNoticeCard(
  platform: PlatformType,
  category: FailureCategory,
  title: String?,
  detail: String,
  originalUrl: String,
  showSessionRetry: Boolean,
  onRetry: () -> Unit,
  onRetryWithSession: () -> Unit,
  onOpenInBrowser: () -> Unit,
  description: String? = null,
  author: String? = null,
  publishedAt: String? = null,
  onCopyDescription: ((String) -> Unit)? = null,
) {
  var descriptionExpanded by remember(description) { mutableStateOf(false) }

  val (accent, icon) =
    when (category) {
      FailureCategory.NETWORK -> MaterialTheme.colorScheme.error to Icons.Rounded.CloudOff
      FailureCategory.DRM_PROTECTED -> WarmAmber to Icons.Rounded.Shield
      FailureCategory.ACCESS_RESTRICTED -> WarmAmber to Icons.Rounded.Lock
      FailureCategory.PRIVATE_CONTENT -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.Rounded.VisibilityOff
      else -> MaterialTheme.colorScheme.error to Icons.Rounded.ErrorOutline
    }

  Card(
    modifier = Modifier.fillMaxWidth().testTag("diagnostic_notice_card"),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
  ) {
    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        PlatformBadge(platform = platform)
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = accent.copy(alpha = 0.16f),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
            Text(
              text = category.label,
              style = MaterialTheme.typography.labelSmall,
              color = accent,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }

      if (!title.isNullOrBlank()) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (!author.isNullOrBlank() || !publishedAt.isNullOrBlank()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (!author.isNullOrBlank()) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              modifier = Modifier.weight(1f, fill = false),
            ) {
              Icon(
                Icons.Rounded.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = author,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          if (!publishedAt.isNullOrBlank()) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                Icons.Rounded.CalendarToday,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = publishedAt,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
              )
            }
          }
        }
      }

      if (!description.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = description,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
              overflow = TextOverflow.Ellipsis,
            )
            if (description.length > 140 || description.count { it == '\n' } >= 2) {
              TextButton(
                onClick = { descriptionExpanded = !descriptionExpanded },
                modifier = Modifier.align(Alignment.End),
              ) {
                Text(if (descriptionExpanded) "Réduire" else "Description complète")
              }
            }
          }
        }
      }

      Text(
        text = detail,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text(
        text = "Lien original conservé : $originalUrl",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      Spacer(modifier = Modifier.height(2.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onRetry,
          modifier = Modifier.weight(1f).testTag("diagnostic_retry_button"),
        ) {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Réessayer", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        if (showSessionRetry) {
          OutlinedButton(
            onClick = onRetryWithSession,
            modifier = Modifier.weight(1f).testTag("diagnostic_session_retry_button"),
          ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Via session", maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }

      if (!description.isNullOrBlank() && onCopyDescription != null) {
        OutlinedButton(
          onClick = { onCopyDescription(description) },
          modifier = Modifier.fillMaxWidth().testTag("diagnostic_copy_description_button"),
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Copier la description")
        }
      }

      Button(
        onClick = onOpenInBrowser,
        modifier = Modifier.fillMaxWidth().testTag("open_browser_fallback_button"),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          ),
      ) {
        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Ouvrir le lien original dans le navigateur")
      }
    }
  }
}

fun formatBytes(bytes: Long): String {
  if (bytes <= 0L) return "Taille inconnue"
  val kb = 1024.0
  val mb = kb * 1024.0
  val gb = mb * 1024.0
  return when {
    bytes >= gb -> String.format(Locale.US, "%.2f Go", bytes / gb)
    bytes >= mb -> String.format(Locale.US, "%.1f Mo", bytes / mb)
    bytes >= kb -> String.format(Locale.US, "%.0f Ko", bytes / kb)
    else -> "$bytes o"
  }
}

fun formatTimestamp(millis: Long): String {
  val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE)
  return fmt.format(Date(millis))
}
