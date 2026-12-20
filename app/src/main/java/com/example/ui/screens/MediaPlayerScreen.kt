package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.player.AudioEqualizerConfig
import com.example.player.EqualizerPreset
import com.example.player.ManualRotationMode
import com.example.player.PlaybackUiSnapshot
import com.example.player.SleepTimerOption
import com.example.player.SubtitleTrackOption
import com.example.player.VideoAspectPreset
import com.example.ui.components.AudioEqualizerDialog
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class GestureAxis {
  NONE,
  SEEK,
  BRIGHTNESS,
  VOLUME,
}

private data class GestureHudState(
  val icon: ImageVector,
  val label: String,
)

@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(
  snapshot: PlaybackUiSnapshot,
  activeCues: List<String>,
  player: Player?,
  isInPipMode: Boolean,
  isFullscreen: Boolean,
  onToggleFullscreen: () -> Unit,
  onCycleRotation: () -> Unit,
  onCycleAspectPreset: () -> Unit,
  onEnterPip: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onRestartFromBeginning: () -> Unit,
  onStopPlayback: () -> Unit,
  onSelectSpeed: (Float) -> Unit,
  onSelectSleepTimer: (SleepTimerOption) -> Unit,
  onToggleKeepScreenOn: () -> Unit,
  onToggleSubtitles: (Boolean) -> Unit,
  onSelectSubtitleTrack: (SubtitleTrackOption?) -> Unit,
  onAttachExternalSubtitle: (Uri) -> Unit,
  onClosePlayer: () -> Unit,
  modifier: Modifier = Modifier,
  onUpdateEqualizerConfig: (AudioEqualizerConfig) -> Unit = {},
  onSelectEqualizerPreset: (EqualizerPreset) -> Unit = {},
  onResetEqualizer: () -> Unit = {},
) {
  val context = LocalContext.current
  val view = LocalView.current
  val activity = remember(context) { context.findActivity() }
  val audioManager =
    remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

  var controlsVisible by remember { mutableStateOf(true) }
  var interactionCounter by remember { mutableIntStateOf(0) }
  var showSpeedDialog by remember { mutableStateOf(false) }
  var showSleepTimerDialog by remember { mutableStateOf(false) }
  var showSubtitleDialog by remember { mutableStateOf(false) }
  var showEqualizerDialog by remember { mutableStateOf(false) }

  var isScrubbing by remember { mutableStateOf(false) }
  var scrubPositionMs by remember { mutableLongStateOf(0L) }
  var gestureHud by remember { mutableStateOf<GestureHudState?>(null) }
  var surfaceSize by remember { mutableStateOf(IntSize(1, 1)) }

  var customBrightness by remember {
    val initial = activity?.window?.attributes?.screenBrightness ?: -1f
    mutableFloatStateOf(if (initial in 0.05f..1f) initial else 0.65f)
  }

  val subtitlePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        onAttachExternalSubtitle(uri)
      }
    }

  BackHandler {
    if (isFullscreen) {
      onToggleFullscreen()
    } else {
      onClosePlayer()
    }
  }

  // Keep screen awake safely ONLY when actively playing video in foreground UI.
  DisposableEffect(view, snapshot.isPlaying, snapshot.keepScreenOn, snapshot.isAudioOnlyMedia) {
    val shouldKeepOn = snapshot.isPlaying && snapshot.keepScreenOn && !snapshot.isAudioOnlyMedia
    view.keepScreenOn = shouldKeepOn
    onDispose {
      view.keepScreenOn = false
    }
  }

  // Adaptive fullscreen system bars management without Activity recreation.
  DisposableEffect(activity, isFullscreen, isInPipMode) {
    val window = activity?.window
    if (window != null) {
      val controller = WindowCompat.getInsetsController(window, view)
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      if (isFullscreen && !isInPipMode) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
      } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
      }
    }
    onDispose {
      val w = activity?.window ?: return@onDispose
      WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
    }
  }

  // Manual rotation override with guaranteed cleanup on exit.
  DisposableEffect(activity, snapshot.rotationMode) {
    if (activity != null) {
      activity.requestedOrientation =
        when (snapshot.rotationMode) {
          ManualRotationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
          ManualRotationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
          ManualRotationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    onDispose {
      if (activity != null) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
      }
    }
  }

  // Restore original window brightness override when leaving the player.
  DisposableEffect(activity) {
    onDispose {
      val w = activity?.window ?: return@onDispose
      val lp = w.attributes
      if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        w.attributes = lp
      }
    }
  }

  // Auto-hide controls after 3.5s while playing.
  LaunchedEffect(controlsVisible, snapshot.isPlaying, interactionCounter, isInPipMode) {
    if (controlsVisible && snapshot.isPlaying && !isInPipMode && !isScrubbing) {
      delay(3_500L)
      controlsVisible = false
    }
  }

  val targetContentScale =
    when (snapshot.aspectPreset) {
      VideoAspectPreset.CROP_FILL -> ContentScale.Crop
      else -> ContentScale.Fit
    }

  val containerAspectModifier =
    when (val presetRatio = snapshot.aspectPreset.fixedRatio) {
      null -> Modifier.fillMaxSize()
      else -> Modifier.fillMaxSize().aspectRatio(presetRatio, matchHeightConstraintsFirst = presetRatio < 1f)
    }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(Color.Black)
        .onSizeChanged { surfaceSize = it }
        .testTag("media_player_root"),
    contentAlignment = Alignment.Center,
  ) {
    if (!snapshot.hasActiveMedia && snapshot.mediaUri.isNullOrBlank()) {
      Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "Aucun média sélectionné",
          color = Color.White,
          style = MaterialTheme.typography.titleLarge,
        )
        Button(onClick = onClosePlayer, modifier = Modifier.testTag("close_empty_player_button")) {
          Text("Retour à l'historique")
        }
      }
      return@Box
    }

    // Video rendering surface (TextureView via Media3 ContentFrame -> avoids SurfaceSyncGroup locks)
    // or Audio artwork showcase when audio-only.
    Box(
      modifier =
        Modifier.fillMaxSize()
          .then(
            if (!isInPipMode) {
              Modifier.pointerInput(isInPipMode) {
                detectTapGestures(
                  onTap = {
                    controlsVisible = !controlsVisible
                    interactionCounter++
                  },
                  onDoubleTap = { offset ->
                    val width = surfaceSize.width.coerceAtLeast(1)
                    when {
                      offset.x < width * 0.35f -> {
                        onSeekBy(-10_000L)
                        gestureHud = GestureHudState(Icons.Rounded.Replay10, "-10 s")
                      }
                      offset.x > width * 0.65f -> {
                        onSeekBy(10_000L)
                        gestureHud = GestureHudState(Icons.Rounded.Forward10, "+10 s")
                      }
                      else -> {
                        onTogglePlayPause()
                        controlsVisible = true
                      }
                    }
                    interactionCounter++
                  },
                )
              }.pointerInput(snapshot.durationMs, isInPipMode) {
                awaitEachGesture {
                  val down = awaitFirstDown(requireUnconsumed = false)
                  var axis = GestureAxis.NONE
                  var totalDx = 0f
                  var totalDy = 0f
                  val startPosMs = snapshot.positionMs
                  var pendingSeekMs = startPosMs
                  val touchSlop = viewConfiguration.touchSlop
                  val width = surfaceSize.width.coerceAtLeast(1)
                  val height = surfaceSize.height.coerceAtLeast(1)

                  while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                      if (axis == GestureAxis.SEEK) {
                        onSeekTo(pendingSeekMs)
                      }
                      gestureHud = null
                      break
                    }
                    val delta = change.positionChange()
                    totalDx += delta.x
                    totalDy += delta.y

                    if (axis == GestureAxis.NONE &&
                      (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)
                    ) {
                      axis =
                        when {
                          abs(totalDx) > abs(totalDy) -> GestureAxis.SEEK
                          down.position.x < width * 0.45f -> GestureAxis.BRIGHTNESS
                          else -> GestureAxis.VOLUME
                        }
                    }

                    when (axis) {
                      GestureAxis.SEEK -> {
                        change.consume()
                        val seekSpanMs =
                          if (snapshot.durationMs > 0L) snapshot.durationMs.coerceAtMost(180_000L)
                          else 90_000L
                        val deltaMs = ((totalDx / width.toFloat()) * seekSpanMs).toLong()
                        val maxDur =
                          if (snapshot.durationMs > 0L) snapshot.durationMs else Long.MAX_VALUE
                        pendingSeekMs = (startPosMs + deltaMs).coerceIn(0L, maxDur)
                        val sign = if (deltaMs >= 0) "+" else "-"
                        gestureHud =
                          GestureHudState(
                            icon =
                              if (deltaMs >= 0) Icons.Rounded.FastForward
                              else Icons.Rounded.FastRewind,
                            label =
                              "$sign${abs(deltaMs) / 1000} s  •  ${formatPlayerMillis(pendingSeekMs)}",
                          )
                      }

                      GestureAxis.BRIGHTNESS -> {
                        change.consume()
                        val deltaRatio = (-delta.y / height.toFloat()) * 1.4f
                        customBrightness = (customBrightness + deltaRatio).coerceIn(0.05f, 1.0f)
                        activity?.window?.let { win ->
                          val lp = win.attributes
                          lp.screenBrightness = customBrightness
                          win.attributes = lp
                        }
                        val pct = (customBrightness * 100f).roundToInt()
                        gestureHud = GestureHudState(Icons.Rounded.BrightnessHigh, "Luminosité $pct%")
                      }

                      GestureAxis.VOLUME -> {
                        change.consume()
                        if (audioManager != null) {
                          val maxVol =
                            audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                          val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                          val stepThreshold = (height.toFloat() / maxVol.toFloat()).coerceAtLeast(18f)
                          val steps = (-totalDy / stepThreshold).toInt()
                          if (steps != 0) {
                            val nextVol = (currentVol + steps).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                            totalDy = 0f
                            val pct = ((nextVol.toFloat() / maxVol.toFloat()) * 100f).roundToInt()
                            gestureHud =
                              GestureHudState(Icons.AutoMirrored.Rounded.VolumeUp, "Volume $pct%")
                          }
                        }
                      }

                      GestureAxis.NONE -> Unit
                    }
                  }
                }
              }
            } else {
              Modifier
            }
          )
          .testTag("player_gesture_surface"),
      contentAlignment = Alignment.Center,
    ) {
      if (snapshot.isAudioOnlyMedia) {
        AudioOnlyShowcase(snapshot = snapshot)
      } else if (player != null) {
        Box(modifier = containerAspectModifier, contentAlignment = Alignment.Center) {
          ContentFrame(
            player = player,
            modifier = Modifier.fillMaxSize().testTag("media3_content_frame"),
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            contentScale = targetContentScale,
            keepContentOnReset = false,
          )
        }
      } else {
        CircularProgressIndicator(color = Color.White)
      }

      if (snapshot.isBuffering && !isInPipMode) {
        CircularProgressIndicator(
          color = Color.White,
          modifier = Modifier.size(44.dp),
        )
      }
    }

    // Subtitle overlay (visible above controls even in PiP when active)
    if (snapshot.subtitlesEnabled && activeCues.isNotEmpty()) {
      Box(
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .padding(
              start = 20.dp,
              end = 20.dp,
              bottom = if (controlsVisible && !isInPipMode) 148.dp else 20.dp,
            ),
      ) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = Color.Black.copy(alpha = 0.72f),
          modifier = Modifier.testTag("subtitle_overlay"),
        ) {
          Text(
            text = activeCues.joinToString("\n"),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
          )
        }
      }
    }

    // Gesture / double-tap HUD feedback
    gestureHud?.let { hud ->
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        modifier = Modifier.align(Alignment.Center).testTag("player_gesture_hud"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(hud.icon, contentDescription = null, tint = Color.White)
          Text(
            text = hud.label,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    // Overlay controls (automatically hidden inside Picture-in-Picture mode!)
    AnimatedVisibility(
      visible = (controlsVisible || !snapshot.isPlaying || snapshot.errorMessage != null) && !isInPipMode,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        // Top gradient + title + format badges + close
        Column(
          modifier =
            Modifier.align(Alignment.TopCenter)
              .fillMaxWidth()
              .background(
                Brush.verticalGradient(
                  listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                )
              )
              .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              IconButton(
                onClick = onClosePlayer,
                modifier = Modifier.testTag("player_back_button"),
              ) {
                Icon(
                  Icons.AutoMirrored.Rounded.ArrowBack,
                  contentDescription = "Réduire le lecteur (lecture en arrière-plan conservée)",
                  tint = Color.White,
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = snapshot.title.ifBlank { "Lecture en cours" },
                  color = Color.White,
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Row(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = snapshot.videoGeometry.badgeLabel,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.testTag("player_aspect_badge"),
                  )
                  if (snapshot.sleepTimerOption != SleepTimerOption.OFF) {
                    val timerText =
                      snapshot.sleepTimerRemainingMs?.let { formatPlayerMillis(it) }
                        ?: snapshot.sleepTimerOption.label
                    Text(
                      text = "⏱ $timerText",
                      color = Color(0xFFFFD54F),
                      style = MaterialTheme.typography.labelSmall,
                      modifier = Modifier.testTag("player_sleep_badge"),
                    )
                  }
                }
              }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              if (!snapshot.isAudioOnlyMedia) {
                IconButton(
                  onClick = onEnterPip,
                  modifier = Modifier.testTag("pip_button"),
                ) {
                  Icon(
                    Icons.Rounded.PictureInPictureAlt,
                    contentDescription = "Mode Picture-in-Picture (PiP)",
                    tint = Color.White,
                  )
                }
              }
              IconButton(
                onClick = onCycleRotation,
                modifier = Modifier.testTag("rotate_player_button"),
              ) {
                Icon(
                  Icons.Rounded.ScreenRotation,
                  contentDescription = "Rotation manuelle (${snapshot.rotationMode.label})",
                  tint =
                    if (snapshot.rotationMode != ManualRotationMode.AUTO) Color(0xFF80CBC4)
                    else Color.White,
                )
              }
              IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier.testTag("fullscreen_button"),
              ) {
                Icon(
                  if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                  contentDescription = if (isFullscreen) "Quitter plein écran" else "Plein écran adaptatif",
                  tint = Color.White,
                )
              }
            }
          }

          if (snapshot.resumedFromMs != null && snapshot.resumedFromMs > 0L) {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = Color.White.copy(alpha = 0.16f),
              modifier = Modifier.testTag("resume_banner"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(
                  text = "Reprise à ${formatPlayerMillis(snapshot.resumedFromMs)}",
                  color = Color.White,
                  style = MaterialTheme.typography.labelMedium,
                )
                Text(
                  text = "Depuis le début",
                  color = Color(0xFF80CBC4),
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  modifier =
                    Modifier.clickable { onRestartFromBeginning() }
                      .padding(horizontal = 4.dp, vertical = 2.dp)
                      .testTag("restart_from_beginning_button"),
                )
              }
            }
          }

          snapshot.interruptionNote?.let { note ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = Color(0xFFE65100).copy(alpha = 0.85f),
              modifier = Modifier.fillMaxWidth().testTag("player_interruption_banner"),
            ) {
              Text(
                text = note,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
              )
            }
          }

          snapshot.errorMessage?.let { err ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth().testTag("player_error_banner"),
            ) {
              Text(
                text = err,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }
        }

        // Center transport cluster (-10s, Play/Pause, Stop, +10s)
        Row(
          modifier = Modifier.align(Alignment.Center),
          horizontalArrangement = Arrangement.spacedBy(18.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = {
              onSeekBy(-10_000L)
              interactionCounter++
            },
            modifier =
              Modifier.size(52.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .testTag("seek_back_10s_button"),
          ) {
            Icon(
              Icons.Rounded.Replay10,
              contentDescription = "Reculer de 10 secondes",
              tint = Color.White,
              modifier = Modifier.size(30.dp),
            )
          }

          FilledIconButton(
            onClick = {
              onTogglePlayPause()
              interactionCounter++
            },
            colors =
              IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.size(64.dp).testTag("player_play_pause_button"),
          ) {
            Icon(
              imageVector = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (snapshot.isPlaying) "Pause" else "Lire",
              modifier = Modifier.size(36.dp),
            )
          }

          IconButton(
            onClick = {
              onSeekBy(10_000L)
              interactionCounter++
            },
            modifier =
              Modifier.size(52.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .testTag("seek_forward_10s_button"),
          ) {
            Icon(
              Icons.Rounded.Forward10,
              contentDescription = "Avancer de 10 secondes",
              tint = Color.White,
              modifier = Modifier.size(30.dp),
            )
          }
        }

        // Bottom timeline + feature buttons (Arrêter, Vitesse, Minuteur, Sous-titres, Ratio, Écran allumé)
        Column(
          modifier =
            Modifier.align(Alignment.BottomCenter)
              .fillMaxWidth()
              .background(
                Brush.verticalGradient(
                  listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                )
              )
              .padding(horizontal = 14.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val effectiveDur = snapshot.durationMs.coerceAtLeast(0L)
          val displayPos = if (isScrubbing) scrubPositionMs else snapshot.positionMs
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = formatPlayerMillis(displayPos),
              color = Color.White,
              style = MaterialTheme.typography.labelSmall,
            )
            Slider(
              value =
                if (effectiveDur > 0L) (displayPos.toFloat() / effectiveDur.toFloat()).coerceIn(0f, 1f)
                else 0f,
              onValueChange = { fraction ->
                isScrubbing = true
                scrubPositionMs = (fraction * effectiveDur.toFloat()).toLong()
                interactionCounter++
              },
              onValueChangeFinished = {
                isScrubbing = false
                onSeekTo(scrubPositionMs)
              },
              enabled = effectiveDur > 0L,
              colors =
                SliderDefaults.colors(
                  thumbColor = MaterialTheme.colorScheme.primary,
                  activeTrackColor = MaterialTheme.colorScheme.primary,
                  inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                ),
              modifier = Modifier.weight(1f).testTag("player_seek_slider"),
            )
            Text(
              text = if (effectiveDur > 0L) formatPlayerMillis(effectiveDur) else "--:--",
              color = Color.White.copy(alpha = 0.85f),
              style = MaterialTheme.typography.labelSmall,
            )
          }

          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            PlayerControlPill(
              icon = Icons.Rounded.Stop,
              label = "Arrêter",
              highlighted = false,
              containerColor = Color(0xFFC62828).copy(alpha = 0.82f),
              onClick = onStopPlayback,
              testTag = "stop_player_button",
            )
            PlayerControlPill(
              icon = Icons.Rounded.Speed,
              label = "${formatSpeed(snapshot.playbackSpeed)}x",
              highlighted = abs(snapshot.playbackSpeed - 1.0f) > 0.01f,
              onClick = { showSpeedDialog = true },
              testTag = "speed_button",
            )
            PlayerControlPill(
              icon = Icons.Rounded.Timer,
              label =
                if (snapshot.sleepTimerOption == SleepTimerOption.OFF) "Minuteur"
                else snapshot.sleepTimerOption.label,
              highlighted = snapshot.sleepTimerOption != SleepTimerOption.OFF,
              onClick = { showSleepTimerDialog = true },
              testTag = "sleep_timer_button",
            )
            PlayerControlPill(
              icon =
                if (snapshot.subtitlesEnabled) Icons.Rounded.ClosedCaption
                else Icons.Rounded.ClosedCaptionDisabled,
              label = "Sous-titres",
              highlighted = snapshot.subtitlesEnabled,
              onClick = { showSubtitleDialog = true },
              testTag = "subtitles_button",
            )
            PlayerControlPill(
              icon = Icons.Rounded.GraphicEq,
              label =
                if (snapshot.equalizerConfig.enabled) {
                  "EQ (${snapshot.equalizerConfig.preset.label})"
                } else {
                  "Égaliseur"
                },
              highlighted = snapshot.equalizerConfig.enabled,
              onClick = { showEqualizerDialog = true },
              testTag = "equalizer_button",
            )
            PlayerControlPill(
              icon = Icons.Rounded.AspectRatio,
              label = snapshot.aspectPreset.label,
              highlighted = snapshot.aspectPreset != VideoAspectPreset.ADAPTIVE_FIT,
              onClick = onCycleAspectPreset,
              testTag = "aspect_ratio_button",
            )
            PlayerControlPill(
              icon = Icons.Rounded.LightMode,
              label = if (snapshot.keepScreenOn) "Écran allumé" else "Veille auto",
              highlighted = snapshot.keepScreenOn,
              onClick = onToggleKeepScreenOn,
              testTag = "keep_screen_on_button",
            )
          }
        }
      }
    }
  }

  // Speed selector dialog
  if (showSpeedDialog) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    AlertDialog(
      onDismissRequest = { showSpeedDialog = false },
      title = { Text("Vitesse de lecture") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          speeds.forEach { spd ->
            val selected = abs(snapshot.playbackSpeed - spd) < 0.02f
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clickable {
                    onSelectSpeed(spd)
                    showSpeedDialog = false
                  }
                  .padding(vertical = 8.dp, horizontal = 4.dp)
                  .testTag("speed_option_${formatSpeed(spd)}"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              RadioButton(selected = selected, onClick = null)
              Text(
                text = if (abs(spd - 1.0f) < 0.02f) "1.0x (Normale)" else "${formatSpeed(spd)}x",
                style = MaterialTheme.typography.bodyLarge,
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSpeedDialog = false }) { Text("Fermer") }
      },
    )
  }

  // Sleep timer dialog
  if (showSleepTimerDialog) {
    AlertDialog(
      onDismissRequest = { showSleepTimerDialog = false },
      title = { Text("Minuteur de mise en veille") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          SleepTimerOption.entries.forEach { opt ->
            val selected = snapshot.sleepTimerOption == opt
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clickable {
                    onSelectSleepTimer(opt)
                    showSleepTimerDialog = false
                  }
                  .padding(vertical = 8.dp, horizontal = 4.dp)
                  .testTag("sleep_option_${opt.name.lowercase()}"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              RadioButton(selected = selected, onClick = null)
              Text(text = opt.label, style = MaterialTheme.typography.bodyLarge)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSleepTimerDialog = false }) { Text("Fermer") }
      },
    )
  }

  // Subtitles management dialog
  if (showSubtitleDialog) {
    AlertDialog(
      onDismissRequest = { showSubtitleDialog = false },
      title = { Text("Sous-titres & Pistes") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Afficher les sous-titres", style = MaterialTheme.typography.bodyLarge)
            Switch(
              checked = snapshot.subtitlesEnabled,
              onCheckedChange = { onToggleSubtitles(it) },
              modifier = Modifier.testTag("toggle_subtitles_switch"),
            )
          }

          if (snapshot.subtitleTracks.isNotEmpty()) {
            Text(
              "Pistes détectées :",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
            snapshot.subtitleTracks.forEach { track ->
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable(enabled = track.isSupported) {
                      onSelectSubtitleTrack(track)
                      showSubtitleDialog = false
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                RadioButton(
                  selected = track.isSelected && snapshot.subtitlesEnabled,
                  onClick = null,
                  enabled = track.isSupported,
                )
                Text(
                  text = track.label,
                  style = MaterialTheme.typography.bodyMedium,
                )
              }
            }
          } else {
            Text(
              text = "Aucune piste de sous-titres intégrée détectée dans ce fichier.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          OutlinedButton(
            onClick = {
              subtitlePickerLauncher.launch(
                arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*")
              )
            },
            modifier = Modifier.fillMaxWidth().testTag("load_external_subtitle_button"),
          ) {
            Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Charger un fichier .srt / .vtt")
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSubtitleDialog = false }) { Text("Fermer") }
      },
    )
  }

  if (showEqualizerDialog) {
    AudioEqualizerDialog(
      config = snapshot.equalizerConfig,
      onUpdateConfig = onUpdateEqualizerConfig,
      onSelectPreset = onSelectEqualizerPreset,
      onReset = onResetEqualizer,
      onDismiss = { showEqualizerDialog = false },
    )
  }
}

@Composable
private fun AudioOnlyShowcase(snapshot: PlaybackUiSnapshot) {
  val context = LocalContext.current
  Column(
    modifier = Modifier.widthIn(max = 360.dp).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
      border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
      modifier = Modifier.size(180.dp),
    ) {
      if (!snapshot.artworkUri.isNullOrBlank()) {
        val allowHardware = remember { !isVirtualEmulatorEnvironment() }
        AsyncImage(
          model =
            remember(snapshot.artworkUri, allowHardware) {
              ImageRequest.Builder(context)
                .data(snapshot.artworkUri)
                .allowHardware(allowHardware)
                .crossfade(true)
                .build()
            },
          contentDescription = snapshot.title,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Icon(
            Icons.Rounded.Headphones,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(72.dp),
          )
        }
      }
    }
    Text(
      text = snapshot.title.ifBlank { "Audio Achourius" },
      color = Color.White,
      style = MaterialTheme.typography.titleLarge,
      textAlign = TextAlign.Center,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
    snapshot.author?.takeIf { it.isNotBlank() }?.let { artist ->
      Text(
        text = artist,
        color = Color.White.copy(alpha = 0.78f),
        style = MaterialTheme.typography.bodyMedium,
      )
    }
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = Color.White.copy(alpha = 0.14f),
    ) {
      Text(
        text = "Lecture audio en arrière-plan & écran verrouillé active",
        color = Color(0xFF80CBC4),
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      )
    }
  }
}

@Composable
private fun PlayerControlPill(
  icon: ImageVector,
  label: String,
  highlighted: Boolean,
  onClick: () -> Unit,
  testTag: String,
  containerColor: Color? = null,
) {
  val bg =
    containerColor
      ?: if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
      else Color.White.copy(alpha = 0.16f)
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = bg,
    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
      Text(
        text = label,
        color = Color.White,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
      )
    }
  }
}

fun formatPlayerMillis(ms: Long): String {
  val totalSec = (ms.coerceAtLeast(0L) / 1000L)
  val hours = totalSec / 3600L
  val minutes = (totalSec % 3600L) / 60L
  val seconds = totalSec % 60L
  return if (hours > 0L) {
    String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
  } else {
    String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
  }
}

fun formatSpeed(speed: Float): String {
  val rounded = (speed * 100f).roundToInt()
  return if (rounded % 100 == 0) {
    "${rounded / 100}.0"
  } else if (rounded % 10 == 0) {
    "${rounded / 100}.${(rounded / 10) % 10}"
  } else {
    String.format(java.util.Locale.US, "%.2f", speed)
  }
}

tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
