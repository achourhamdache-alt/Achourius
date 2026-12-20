package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.player.PlaybackUiSnapshot
import com.example.player.SleepTimerOption
import com.example.ui.screens.formatPlayerMillis

@Composable
fun MiniPlayerBar(
  snapshot: PlaybackUiSnapshot,
  onOpenPlayer: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onStopPlayback: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)
        .clickable(onClick = onOpenPlayer)
        .testTag("mini_player_bar"),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    tonalElevation = 4.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
  ) {
    Column {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector =
            if (snapshot.isAudioOnlyMedia) Icons.Rounded.Headphones else Icons.Rounded.SmartDisplay,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = snapshot.title.ifBlank { "Lecture en cours" },
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val statusParts = buildList {
            add(if (snapshot.isPlaying) "En lecture" else "En pause")
            if (snapshot.durationMs > 0L) {
              add("${formatPlayerMillis(snapshot.positionMs)} / ${formatPlayerMillis(snapshot.durationMs)}")
            }
            if (snapshot.sleepTimerOption != SleepTimerOption.OFF) {
              add("⏱ ${snapshot.sleepTimerOption.label}")
            }
          }
          Text(
            text = statusParts.joinToString(" • "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier.testTag("mini_player_play_pause"),
        ) {
          Icon(
            imageVector = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (snapshot.isPlaying) "Pause" else "Reprendre",
          )
        }
        IconButton(
          onClick = onStopPlayback,
          modifier = Modifier.testTag("mini_player_stop"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Stop,
            contentDescription = "Arrêter la lecture",
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
      if (snapshot.durationMs > 0L) {
        LinearProgressIndicator(
          progress = { (snapshot.positionMs.toFloat() / snapshot.durationMs.toFloat()).coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}
