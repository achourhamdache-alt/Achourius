package com.example.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages asynchronous connection to [AchouriusPlaybackService] via Media3 [MediaController]
 * without blocking the main thread.
 */
@OptIn(UnstableApi::class)
class PlaybackControllerClient(private val context: Context) {
  private val appContext = context.applicationContext
  private var controllerFuture: ListenableFuture<MediaController>? = null

  private val _controller = MutableStateFlow<MediaController?>(null)
  val controller: StateFlow<MediaController?> = _controller.asStateFlow()

  private var pendingAction: ((MediaController) -> Unit)? = null

  fun ensureConnected(onReady: ((MediaController) -> Unit)? = null) {
    val existing = _controller.value
    if (existing != null && existing.isConnected) {
      onReady?.invoke(existing)
      return
    }
    if (onReady != null) {
      pendingAction = onReady
    }
    if (controllerFuture != null) return

    val sessionToken =
      SessionToken(appContext, ComponentName(appContext, AchouriusPlaybackService::class.java))
    val future = MediaController.Builder(appContext, sessionToken).buildAsync()
    controllerFuture = future
    future.addListener(
      {
        val ctrl = runCatching { future.get() }.getOrNull()
        _controller.value = ctrl
        if (ctrl == null) {
          controllerFuture = null
          PlaybackStateBridge.update {
            it.copy(errorMessage = "Impossible de connecter le service de lecture multimédia.")
          }
        } else {
          val queued = pendingAction
          pendingAction = null
          queued?.invoke(ctrl)
        }
      },
      ContextCompat.getMainExecutor(appContext),
    )
  }

  fun playRequest(
    request: PlaybackLaunchRequest,
    subtitlesEnabled: Boolean,
  ) {
    PlaybackStateBridge.update {
      it.copy(
        activeRecordId = request.recordId,
        title = request.title,
        author = request.author,
        mediaUri = request.mediaUri,
        artworkUri = request.artworkUri,
        externalSubtitleUri = request.externalSubtitleUri,
        isAudioOnlyMedia = request.mimeType?.startsWith("audio/") == true,
        hasActiveMedia = true,
        playbackSpeed = request.speed,
        subtitlesEnabled = subtitlesEnabled,
        resumedFromMs = request.resumePositionMs.takeIf { pos -> pos > 0L },
        errorMessage = null,
        interruptionNote = null,
      )
    }

    ensureConnected { ctrl ->
      val mediaItem = AchouriusPlaybackService.buildMediaItem(request)
      ctrl.trackSelectionParameters =
        AchouriusPlaybackService.configureSubtitlePreferences(
          currentParams = ctrl.trackSelectionParameters,
          enabled = subtitlesEnabled,
        )
      ctrl.setMediaItem(mediaItem)
      if (request.resumePositionMs > 0L) {
        ctrl.seekTo(request.resumePositionMs)
      }
      ctrl.setPlaybackSpeed(request.speed.coerceIn(0.5f, 2.0f))
      ctrl.prepare()
      ctrl.play()
    }
  }

  fun togglePlayPause() {
    ensureConnected { ctrl ->
      if (ctrl.isPlaying) {
        ctrl.pause()
      } else {
        if (ctrl.playbackState == Player.STATE_ENDED) {
          ctrl.seekTo(0L)
        }
        ctrl.play()
      }
    }
  }

  fun pause() {
    _controller.value?.takeIf { it.isConnected }?.pause()
  }

  fun play() {
    _controller.value?.takeIf { it.isConnected }?.play()
  }

  fun seekTo(positionMs: Long) {
    ensureConnected { ctrl ->
      val duration = ctrl.duration.takeIf { it != C.TIME_UNSET && it > 0L }
      val target =
        if (duration != null) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
      ctrl.seekTo(target)
      PlaybackStateBridge.update { it.copy(positionMs = target) }
    }
  }

  fun seekBy(deltaMs: Long) {
    val current = _controller.value?.currentPosition ?: PlaybackStateBridge.snapshot.value.positionMs
    seekTo(current + deltaMs)
  }

  fun restartFromBeginning() {
    seekTo(0L)
    play()
    PlaybackStateBridge.update { it.copy(resumedFromMs = null) }
  }

  fun setPlaybackSpeed(speed: Float) {
    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
    ensureConnected { ctrl ->
      ctrl.setPlaybackSpeed(safeSpeed)
      PlaybackStateBridge.update { it.copy(playbackSpeed = safeSpeed) }
    }
  }

  fun setSleepTimer(option: SleepTimerOption) {
    ensureConnected { ctrl ->
      val args = Bundle().apply {
        putString(AchouriusPlaybackService.EXTRA_SLEEP_TIMER_OPTION, option.name)
      }
      ctrl.sendCustomCommand(
        SessionCommand(AchouriusPlaybackService.ACTION_SET_SLEEP_TIMER, Bundle.EMPTY),
        args,
      )
    }
  }

  fun setEqualizerConfig(config: AudioEqualizerConfig) {
    val clean = config.normalized()
    PlaybackStateBridge.update { it.copy(equalizerConfig = clean) }
    ensureConnected { ctrl ->
      val args = Bundle().apply {
        putBoolean(AchouriusPlaybackService.EXTRA_EQ_ENABLED, clean.enabled)
        putString(AchouriusPlaybackService.EXTRA_EQ_PRESET, clean.preset.name)
        putIntArray(AchouriusPlaybackService.EXTRA_EQ_BANDS, clean.bandLevelsMb.toIntArray())
        putInt(AchouriusPlaybackService.EXTRA_EQ_BASS_BOOST, clean.bassBoostStrength)
        putInt(AchouriusPlaybackService.EXTRA_EQ_LOUDNESS, clean.loudnessGainMb)
      }
      ctrl.sendCustomCommand(
        SessionCommand(AchouriusPlaybackService.ACTION_SET_EQUALIZER, Bundle.EMPTY),
        args,
      )
    }
  }

  fun setSubtitlesEnabled(enabled: Boolean) {
    PlaybackStateBridge.update { it.copy(subtitlesEnabled = enabled) }
    ensureConnected { ctrl ->
      ctrl.trackSelectionParameters =
        AchouriusPlaybackService.configureSubtitlePreferences(
          currentParams = ctrl.trackSelectionParameters,
          enabled = enabled,
        )
    }
  }

  fun selectSubtitleTrack(option: SubtitleTrackOption?) {
    val enabled = option != null
    PlaybackStateBridge.update { it.copy(subtitlesEnabled = enabled) }
    ensureConnected { ctrl ->
      ctrl.trackSelectionParameters =
        AchouriusPlaybackService.configureSubtitlePreferences(
          currentParams = ctrl.trackSelectionParameters,
          enabled = enabled,
          selectedTrack = option,
        )
    }
  }

  fun attachExternalSubtitle(
    request: PlaybackLaunchRequest,
    subtitleUri: String,
  ) {
    val ctrl = _controller.value
    val currentPos = ctrl?.currentPosition?.coerceAtLeast(0L) ?: request.resumePositionMs
    val currentSpeed = ctrl?.playbackParameters?.speed ?: request.speed
    playRequest(
      request =
        request.copy(
          resumePositionMs = currentPos,
          speed = currentSpeed,
          externalSubtitleUri = subtitleUri,
        ),
      subtitlesEnabled = true,
    )
  }

  fun stopPlayback() {
    val ctrl = _controller.value
    if (ctrl != null && ctrl.isConnected) {
      ctrl.sendCustomCommand(
        SessionCommand(AchouriusPlaybackService.ACTION_STOP_PLAYBACK, Bundle.EMPTY),
        Bundle.EMPTY,
      )
    } else {
      PlaybackStateBridge.reset()
    }
  }

  fun release() {
    val future = controllerFuture
    controllerFuture = null
    _controller.value = null
    if (future != null) {
      runCatching { MediaController.releaseFuture(future) }
    }
  }
}
