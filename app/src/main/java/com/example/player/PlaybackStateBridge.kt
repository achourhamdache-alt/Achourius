package com.example.player

import com.example.data.local.DownloadRecordEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlaybackUiSnapshot(
  val activeRecordId: Long? = null,
  val title: String = "",
  val author: String? = null,
  val mediaUri: String? = null,
  val artworkUri: String? = null,
  val externalSubtitleUri: String? = null,
  val isAudioOnlyMedia: Boolean = false,
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val hasActiveMedia: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val bufferedPositionMs: Long = 0L,
  val playbackSpeed: Float = 1.0f,
  val videoGeometry: VideoGeometry = VideoGeometry(),
  val aspectPreset: VideoAspectPreset = VideoAspectPreset.ADAPTIVE_FIT,
  val rotationMode: ManualRotationMode = ManualRotationMode.AUTO,
  val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
  val sleepTimerRemainingMs: Long? = null,
  val subtitleTracks: List<SubtitleTrackOption> = emptyList(),
  val subtitlesEnabled: Boolean = true,
  val keepScreenOn: Boolean = true,
  val equalizerConfig: AudioEqualizerConfig = AudioEqualizerConfig(),
  val resumedFromMs: Long? = null,
  val interruptionNote: String? = null,
  val errorMessage: String? = null,
)

data class PlaybackLaunchRequest(
  val recordId: Long,
  val mediaUri: String,
  val title: String,
  val author: String? = null,
  val artworkUri: String? = null,
  val mimeType: String? = null,
  val resumePositionMs: Long = 0L,
  val durationMs: Long = 0L,
  val speed: Float = 1.0f,
  val externalSubtitleUri: String? = null,
) {
  companion object {
    fun fromRecord(record: DownloadRecordEntity, fallbackSpeed: Float = 1.0f): PlaybackLaunchRequest? {
      val playableUri =
        record.localContentUri?.takeIf { !record.localFileDeleted && it.isNotBlank() }
          ?: record.mediaUrl?.takeIf { it.isNotBlank() }
          ?: return null
      val speed =
        if (record.lastPlaybackSpeed in 0.5f..2.0f) record.lastPlaybackSpeed else fallbackSpeed
      val resumeMs =
        PlaybackGeometryCalculator.computeResumeSeekPosition(
          savedPositionMs = record.lastPlaybackPositionMs,
          durationMs = record.lastDurationMs,
        )
      return PlaybackLaunchRequest(
        recordId = record.id,
        mediaUri = playableUri,
        title = record.title,
        author = record.author,
        artworkUri = record.thumbnailUrl,
        mimeType = record.mimeType,
        resumePositionMs = resumeMs,
        durationMs = record.lastDurationMs,
        speed = speed,
        externalSubtitleUri = record.externalSubtitleUri,
      )
    }
  }
}

object PlaybackStateBridge {
  private val _snapshot = MutableStateFlow(PlaybackUiSnapshot())
  val snapshot: StateFlow<PlaybackUiSnapshot> = _snapshot.asStateFlow()

  private val _activeCues = MutableStateFlow<List<String>>(emptyList())
  val activeCues: StateFlow<List<String>> = _activeCues.asStateFlow()

  fun update(transform: (PlaybackUiSnapshot) -> PlaybackUiSnapshot) {
    _snapshot.update(transform)
  }

  fun updateCues(lines: List<String>) {
    _activeCues.value = lines
  }

  fun reset() {
    _snapshot.value = PlaybackUiSnapshot()
    _activeCues.value = emptyList()
  }
}
