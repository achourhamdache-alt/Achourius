package com.example.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stream
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Interactive right-edge vertical scrollbar with drag & tap seek plus percentage tooltip.
 */
@Composable
fun InteractiveVerticalScrollbar(
  metrics: BrowserScrollMetrics,
  onSeekFraction: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (!metrics.hasVerticalOverflow) return

  var isDragging by remember { mutableStateOf(false) }
  var dragFraction by remember { mutableFloatStateOf(metrics.verticalProgress) }
  val activeFraction = if (isDragging) dragFraction else metrics.verticalProgress
  val density = LocalDensity.current

  BoxWithConstraints(
    modifier =
      modifier
        .width(28.dp)
        .fillMaxHeight()
        .padding(vertical = 8.dp)
        .testTag("browser_vertical_scrollbar")
        .semantics {
          contentDescription = "Barre de défilement verticale (${(activeFraction * 100).roundToInt()}%)"
        }
  ) {
    val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
    val thumbHeightDp =
      remember(metrics.viewportHeightPx, metrics.contentHeightPx, maxHeight) {
        if (metrics.contentHeightPx <= 0 || metrics.viewportHeightPx <= 0) {
          52.dp
        } else {
          val ratio = (metrics.viewportHeightPx.toFloat() / metrics.contentHeightPx.toFloat()).coerceIn(0.08f, 0.65f)
          (maxHeight * ratio).coerceAtLeast(48.dp)
        }
      }
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
    val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetPx = (activeFraction * usableTrackPx).roundToInt()

    Box(
      modifier =
        Modifier
          .matchParentSize()
          .pointerInput(usableTrackPx, thumbHeightPx) {
            detectTapGestures { offset ->
              val f = ((offset.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
              onSeekFraction(f)
            }
          }
          .pointerInput(usableTrackPx, thumbHeightPx) {
            detectVerticalDragGestures(
              onDragStart = { startOffset ->
                isDragging = true
                val f = ((startOffset.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
                dragFraction = f
                onSeekFraction(f)
              },
              onDragEnd = { isDragging = false },
              onDragCancel = { isDragging = false },
              onVerticalDrag = { change, _ ->
                change.consume()
                val f = ((change.position.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
                dragFraction = f
                onSeekFraction(f)
              },
            )
          }
    ) {
      // Subtle track background
      Box(
        modifier =
          Modifier
            .align(Alignment.CenterEnd)
            .padding(end = 3.dp)
            .width(if (isDragging) 8.dp else 4.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(4.dp))
            .background(
              MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDragging) 0.16f else 0.08f)
            )
      )

      // Draggable thumb
      Box(
        modifier =
          Modifier
            .align(Alignment.TopEnd)
            .offset { IntOffset(0, thumbOffsetPx) }
            .padding(end = 2.dp)
            .width(if (isDragging) 10.dp else 6.dp)
            .height(thumbHeightDp)
            .clip(RoundedCornerShape(6.dp))
            .background(
              if (isDragging) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
              }
            )
      )
    }

    // Percentage pill shown while dragging
    if (isDragging) {
      Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 4.dp,
        modifier =
          Modifier
            .align(Alignment.TopEnd)
            .offset { IntOffset(with(density) { (-34).dp.roundToPx() }, thumbOffsetPx) }
      ) {
        Text(
          text = "${(activeFraction * 100).roundToInt()}%",
          style = MaterialTheme.typography.labelSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
      }
    }
  }
}

/**
 * Displays horizontal overflow indicator at the bottom of the WebView when wide/zoomed pages scroll horizontally.
 */
@Composable
fun HorizontalScrollIndicatorBar(
  metrics: BrowserScrollMetrics,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = metrics.hasHorizontalOverflow,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier,
  ) {
    BoxWithConstraints(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(5.dp)
          .padding(horizontal = 12.dp)
          .clip(RoundedCornerShape(3.dp))
          .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
          .testTag("browser_horizontal_scroll_indicator")
    ) {
      val density = LocalDensity.current
      val totalPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
      val thumbRatio =
        if (metrics.contentWidthPx > 0 && metrics.viewportWidthPx > 0) {
          (metrics.viewportWidthPx.toFloat() / metrics.contentWidthPx.toFloat()).coerceIn(0.12f, 0.85f)
        } else {
          0.35f
        }
      val thumbWidthPx = totalPx * thumbRatio
      val maxOffsetPx = (totalPx - thumbWidthPx).coerceAtLeast(0f)
      val offsetPx = (metrics.horizontalProgress * maxOffsetPx).roundToInt()

      Box(
        modifier =
          Modifier
            .offset { IntOffset(offsetPx, 0) }
            .width(with(density) { thumbWidthPx.toDp() })
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f))
      )
    }
  }
}

/**
 * Compact floating up/down navigation arrows and zoom badge that stay ergonomic on small screens.
 */
@Composable
fun BrowserQuickScrollControls(
  metrics: BrowserScrollMetrics,
  onScrollUp: () -> Unit,
  onScrollDown: () -> Unit,
  onJumpTop: () -> Unit,
  onJumpBottom: () -> Unit,
  onResetZoom: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(6.dp),
    horizontalAlignment = Alignment.End,
  ) {
    if (metrics.zoomPercent != 100) {
      Surface(
        onClick = onResetZoom,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        modifier = Modifier.testTag("browser_zoom_reset_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            Icons.Rounded.ZoomIn,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
          )
          Text(
            text = "${metrics.zoomPercent}%",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }
      }
    }

    if (metrics.verticalProgress > 0.15f && metrics.canScrollUp) {
      FilledTonalIconButton(
        onClick = onJumpTop,
        modifier = Modifier.size(48.dp).testTag("browser_jump_top_button"),
        shape = CircleShape,
        colors =
          IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
          ),
      ) {
        Icon(
          Icons.Rounded.VerticalAlignTop,
          contentDescription = "Aller tout en haut de la page",
          modifier = Modifier.size(20.dp),
        )
      }
    }

    FilledTonalIconButton(
      onClick = onScrollUp,
      enabled = metrics.canScrollUp,
      modifier = Modifier.size(48.dp).testTag("browser_scroll_up_button"),
      shape = CircleShape,
      colors =
        IconButtonDefaults.filledTonalIconButtonColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        ),
    ) {
      Icon(
        Icons.Rounded.KeyboardArrowUp,
        contentDescription = "Défiler vers le haut",
      )
    }

    FilledTonalIconButton(
      onClick = onScrollDown,
      enabled = metrics.canScrollDown || !metrics.hasVerticalOverflow,
      modifier = Modifier.size(48.dp).testTag("browser_scroll_down_button"),
      shape = CircleShape,
      colors =
        IconButtonDefaults.filledTonalIconButtonColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        ),
    ) {
      Icon(
        Icons.Rounded.KeyboardArrowDown,
        contentDescription = "Défiler vers le bas",
      )
    }

    if (metrics.canScrollDown && metrics.verticalProgress < 0.85f) {
      FilledTonalIconButton(
        onClick = onJumpBottom,
        modifier = Modifier.size(48.dp).testTag("browser_jump_bottom_button"),
        shape = CircleShape,
        colors =
          IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
          ),
      ) {
        Icon(
          Icons.Rounded.VerticalAlignBottom,
          contentDescription = "Aller tout en bas de la page",
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedStreamsBottomSheet(
  report: BrowserStreamDetectionReport,
  onSelectStream: (BrowserDetectedStream) -> Unit,
  onCaptureFullPage: () -> Unit,
  onRescanDom: () -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    modifier = Modifier.testTag("browser_streams_sheet"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Flux multimédias accessibles (${report.streams.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = report.pageTitle?.takeIf { it.isNotBlank() } ?: report.pageUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        TextButton(onClick = onRescanDom) {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Actualiser")
        }
      }

      if (report.drmProtectedDetected) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth().testTag("browser_drm_notice"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              Icons.Rounded.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
              text =
                "Protection DRM détectée sur ce lecteur. Achourius Downloader respecte les protections des plateformes et ne contourne aucun DRM.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
          }
        }
      } else if (report.mseBlobOnlyDetected) {
        Surface(
          color = MaterialTheme.colorScheme.secondaryContainer,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth().testTag("browser_mse_notice"),
        ) {
          Text(
            text =
              "Flux segmenté (blob/MSE) sans lien direct public. Vous pouvez lancer l'analyse avec votre session navigateur si le média est accessible publiquement.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      if (report.streams.isEmpty()) {
        Text(
          text =
            "Aucun flux direct non protégé n'a encore été détecté sur cette page. Lancez la lecture de la vidéo dans la page puis réessayez, ou capturez l'URL.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
          onClick = {
            onDismiss()
            onCaptureFullPage()
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Analyser ce lien avec la session")
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().height((report.streams.size * 84).coerceAtMost(280).dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(report.streams, key = { it.url }) { stream ->
            Card(
              colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
              modifier = Modifier.fillMaxWidth().testTag("detected_stream_${stream.id}"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector =
                    when {
                      stream.isAudioOnly -> Icons.Rounded.AudioFile
                      stream.isAdaptiveManifest -> Icons.Rounded.Stream
                      else -> Icons.Rounded.Movie
                    },
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = stream.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "${stream.quality} • ${stream.sourceTag}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                OutlinedButton(onClick = { onSelectStream(stream) }) {
                  Text("Choisir")
                }
              }
            }
          }
        }
      }
    }
  }
}
