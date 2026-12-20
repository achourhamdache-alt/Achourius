package com.example.ui.components.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.local.DownloadRecordEntity
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.components.platformAccentColor
import com.example.ui.screens.formatPlayerMillis
import com.example.ui.screens.isVirtualEmulatorEnvironment
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet
import com.example.ui.theme.SunsetTwilightBlue
import com.example.ui.theme.SunsetTwilightDeep
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun isAudioRecord(record: DownloadRecordEntity): Boolean {
  val mime = record.mimeType.orEmpty().lowercase(Locale.ROOT)
  val quality = record.qualityLabel.orEmpty().lowercase(Locale.ROOT)
  val file = record.localFileName.orEmpty().lowercase(Locale.ROOT)
  return mime.startsWith("audio/") ||
    quality.contains("mp3") ||
    quality.contains("audio") ||
    quality.contains("m4a") ||
    file.endsWith(".mp3") ||
    file.endsWith(".m4a") ||
    file.endsWith(".aac") ||
    file.endsWith(".opus") ||
    file.endsWith(".flac")
}

internal fun isImageRecord(record: DownloadRecordEntity): Boolean {
  val mime = record.mimeType.orEmpty().lowercase(Locale.ROOT)
  val quality = record.qualityLabel.orEmpty().lowercase(Locale.ROOT)
  return mime.startsWith("image/") ||
    quality.contains("jpg") ||
    quality.contains("png") ||
    quality.contains("webp")
}

internal fun canPlayRecord(record: DownloadRecordEntity): Boolean {
  val status = DownloadStatus.fromName(record.status)
  return !record.localContentUri.isNullOrBlank() &&
    !record.localFileDeleted &&
    (status == DownloadStatus.COMPLETED || status == DownloadStatus.PAUSED)
}

internal fun canPauseRecord(record: DownloadRecordEntity): Boolean {
  val status = DownloadStatus.fromName(record.status)
  return status == DownloadStatus.DOWNLOADING || status == DownloadStatus.QUEUED
}

internal fun mediaTypeIcon(record: DownloadRecordEntity): ImageVector =
  when {
    isAudioRecord(record) -> Icons.Rounded.GraphicEq
    isImageRecord(record) -> Icons.Rounded.Image
    record.status == DownloadStatus.NETWORK_ERROR.name && record.mediaUrl.isNullOrBlank() ->
      Icons.Rounded.Link
    else -> Icons.Rounded.Videocam
  }

internal fun statusShortLabelAndStyle(status: DownloadStatus): Triple<String, Color, ImageVector> =
  when (status) {
    DownloadStatus.COMPLETED -> Triple("Terminé", MintSuccess, Icons.Rounded.CheckCircle)
    DownloadStatus.DOWNLOADING ->
      Triple("En cours", ElectricCyan, Icons.Rounded.Downloading)
    DownloadStatus.ANALYZING ->
      Triple("Analyse", SunsetSoftViolet, Icons.Rounded.AutoAwesome)
    DownloadStatus.ANALYZED ->
      Triple("Analysé", ElectricCyan, Icons.Rounded.AutoAwesome)
    DownloadStatus.QUEUED ->
      Triple("En file", SunsetSoftViolet, Icons.Rounded.Schedule)
    DownloadStatus.PAUSED ->
      Triple("En pause", SunsetAmberOrange, Icons.Rounded.PauseCircle)
    DownloadStatus.AUTH_REQUIRED ->
      Triple("Connexion", SunsetAmberOrange, Icons.Rounded.Lock)
    DownloadStatus.DRM_BLOCKED ->
      Triple("DRM", CoralError, Icons.Rounded.ErrorOutline)
    DownloadStatus.PRIVATE_UNAVAILABLE ->
      Triple("Privé", CoralError, Icons.Rounded.VisibilityOff)
    DownloadStatus.NETWORK_ERROR ->
      Triple("Hors ligne", SunsetAmberOrange, Icons.Rounded.CloudOff)
    DownloadStatus.FAILED ->
      Triple("Échoué", CoralError, Icons.Rounded.ErrorOutline)
  }

internal fun formatRelativeDateFr(
  timestampMs: Long,
  nowMs: Long = System.currentTimeMillis(),
): String {
  if (timestampMs <= 0L) return ""
  val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
  val minute = 60_000L
  val hour = 3_600_000L
  val day = 86_400_000L
  return when {
    diffMs < minute -> "À l'instant"
    diffMs < hour -> "Il y a ${diffMs / minute} min"
    diffMs < day -> "Il y a ${diffMs / hour} h"
    diffMs < 2L * day -> "Hier"
    diffMs < 7L * day -> "Il y a ${diffMs / day} j"
    else -> {
      val fmt = SimpleDateFormat("d MMM yyyy", Locale.FRENCH)
      fmt.format(Date(timestampMs))
    }
  }
}

internal fun formatCompactDurationOrQuality(record: DownloadRecordEntity): String? {
  if (record.lastDurationMs > 0L) {
    return formatPlayerMillis(record.lastDurationMs)
  }
  return record.qualityLabel?.takeIf { it.isNotBlank() }
}

/**
 * Immersive thumbnail container with progressive Coil loading, emulator-safe hardware bitmap
 * fallback, bespoke Autumn Sunset gradient placeholder when no thumbnail is available or load fails,
 * bottom scrim for legible overlays, optional center play glyph, and live download progress strip.
 */
@Composable
fun HistoryThumbnail(
  record: DownloadRecordEntity,
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(18.dp),
  showCenterPlayWhenReady: Boolean = false,
  showBottomProgressBar: Boolean = true,
  showMediaTypeWatermark: Boolean = true,
  overlays: @Composable BoxScope.() -> Unit = {},
) {
  val context = LocalContext.current
  val platform = remember(record.platform) { PlatformType.fromName(record.platform) }
  val status = remember(record.status) { DownloadStatus.fromName(record.status) }
  val accent = platformAccentColor(platform)
  val allowHardware = remember { !isVirtualEmulatorEnvironment() }
  var imageLoadFailed by remember(record.thumbnailUrl) { mutableStateOf(false) }

  val hasRemoteOrLocalThumb = !record.thumbnailUrl.isNullOrBlank() && !imageLoadFailed

  val fallbackBrush =
    remember(platform, accent) {
      Brush.linearGradient(
        colors =
          listOf(
            SunsetTwilightDeep,
            SunsetTwilightBlue,
            accent.copy(alpha = 0.55f),
            SunsetSoftViolet.copy(alpha = 0.42f),
          )
      )
    }

  Box(
    modifier = modifier.clip(shape).background(fallbackBrush),
    contentAlignment = Alignment.Center,
  ) {
    if (hasRemoteOrLocalThumb) {
      AsyncImage(
        model =
          remember(record.thumbnailUrl, allowHardware) {
            ImageRequest.Builder(context)
              .data(record.thumbnailUrl)
              .allowHardware(allowHardware)
              .crossfade(220)
              .build()
          },
        contentDescription = "Miniature de ${record.title}",
        contentScale = ContentScale.Crop,
        onError = { imageLoadFailed = true },
        modifier = Modifier.fillMaxSize(),
      )
    } else if (showMediaTypeWatermark) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(16.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = Color.Black.copy(alpha = 0.28f),
          border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
          modifier = Modifier.size(48.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = mediaTypeIcon(record),
              contentDescription = null,
              tint = Color.White.copy(alpha = 0.90f),
              modifier = Modifier.size(24.dp),
            )
          }
        }
        Text(
          text = platform.displayName,
          style = MaterialTheme.typography.labelSmall,
          color = Color.White.copy(alpha = 0.78f),
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    // Subtle twilight bottom scrim so overlaid badges stay crisp on bright photos
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(68.dp)
          .align(Alignment.BottomCenter)
          .background(
            Brush.verticalGradient(
              colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
            )
          )
    )

    if (showCenterPlayWhenReady && !isImageRecord(record) && status == DownloadStatus.COMPLETED) {
      Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.50f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
        modifier = Modifier.size(48.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = if (isAudioRecord(record)) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(26.dp),
          )
        }
      }
    }

    overlays()

    // Live download progress bar along the bottom edge of the thumbnail
    if (showBottomProgressBar && (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.PAUSED)) {
      val fraction = (record.progressPercent.coerceIn(0, 100)) / 100f
      LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter),
        color = if (status == DownloadStatus.PAUSED) SunsetAmberOrange else ElectricCyan,
        trackColor = Color.Black.copy(alpha = 0.45f),
      )
    }
  }
}

@Composable
internal fun TranslucentOverlayPill(
  text: String,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  tint: Color = Color.White,
  backgroundColor: Color = Color.Black.copy(alpha = 0.62f),
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = backgroundColor,
    border = BorderStroke(0.6.dp, tint.copy(alpha = 0.28f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = tint,
          modifier = Modifier.size(12.dp),
        )
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
