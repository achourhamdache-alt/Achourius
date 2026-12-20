package com.example.player

import android.util.Rational
import kotlin.math.abs
import kotlin.math.roundToInt

enum class VideoOrientationCategory(val label: String) {
  VERTICAL_9_16("9:16 Vertical"),
  PORTRAIT_4_5("4:5 Portrait"),
  HORIZONTAL_16_9("16:9 Horizontal"),
  SQUARE_OR_OTHER("Format libre"),
}

enum class VideoAspectPreset(val label: String, val fixedRatio: Float? = null) {
  ADAPTIVE_FIT("Adaptatif", null),
  CROP_FILL("Remplir", null),
  RATIO_9_16("9:16", 9f / 16f),
  RATIO_16_9("16:9", 16f / 9f),
  RATIO_4_5("4:5", 4f / 5f),
}

enum class ManualRotationMode(val label: String) {
  AUTO("Auto (Vidéo)"),
  PORTRAIT("Portrait"),
  LANDSCAPE("Paysage"),
}

enum class SleepTimerOption(val label: String, val durationMs: Long) {
  OFF("Désactivé", 0L),
  MIN_5("5 min", 5 * 60_000L),
  MIN_15("15 min", 15 * 60_000L),
  MIN_30("30 min", 30 * 60_000L),
  MIN_45("45 min", 45 * 60_000L),
  MIN_60("60 min", 60 * 60_000L),
  END_OF_MEDIA("Fin du média", -1L),
}

data class SubtitleTrackOption(
  val groupIndex: Int,
  val trackIndex: Int,
  val id: String,
  val label: String,
  val language: String?,
  val isSelected: Boolean,
  val isSupported: Boolean,
)

data class VideoGeometry(
  val width: Int = 0,
  val height: Int = 0,
  val unappliedRotationDegrees: Int = 0,
  val pixelWidthHeightRatio: Float = 1f,
  val effectiveRatio: Float = 16f / 9f,
  val category: VideoOrientationCategory = VideoOrientationCategory.HORIZONTAL_16_9,
  val badgeLabel: String = "16:9 Horizontal",
) {
  val isNaturallyPortrait: Boolean
    get() = effectiveRatio < 0.95f
}

object PlaybackGeometryCalculator {
  private const val MIN_PIP_RATIO = 0.42f
  private const val MAX_PIP_RATIO = 2.38f

  fun computeVideoGeometry(
    width: Int,
    height: Int,
    unappliedRotationDegrees: Int = 0,
    pixelWidthHeightRatio: Float = 1f,
  ): VideoGeometry {
    if (width <= 0 || height <= 0) {
      return VideoGeometry()
    }
    val normalizedRotation = ((unappliedRotationDegrees % 360) + 360) % 360
    val safePar = if (pixelWidthHeightRatio > 0f && pixelWidthHeightRatio.isFinite()) pixelWidthHeightRatio else 1f
    val rawWidth = width * safePar
    val rawHeight = height.toFloat()

    val (displayW, displayH) =
      if (normalizedRotation == 90 || normalizedRotation == 270) {
        rawHeight to rawWidth
      } else {
        rawWidth to rawHeight
      }

    val effectiveRatio = (displayW / displayH).coerceIn(0.25f, 4.0f)

    val category =
      when {
        abs(effectiveRatio - (9f / 16f)) <= 0.13f -> VideoOrientationCategory.VERTICAL_9_16
        effectiveRatio < 0.92f -> VideoOrientationCategory.PORTRAIT_4_5
        effectiveRatio > 1.15f -> VideoOrientationCategory.HORIZONTAL_16_9
        else -> VideoOrientationCategory.SQUARE_OR_OTHER
      }

    val rotationSuffix = if (normalizedRotation != 0) " • Rot. ${normalizedRotation}°" else ""
    return VideoGeometry(
      width = displayW.roundToInt().coerceAtLeast(1),
      height = displayH.roundToInt().coerceAtLeast(1),
      unappliedRotationDegrees = normalizedRotation,
      pixelWidthHeightRatio = safePar,
      effectiveRatio = effectiveRatio,
      category = category,
      badgeLabel = "${category.label}$rotationSuffix",
    )
  }

  /**
   * Clamps any vertical/horizontal/ultra-wide ratio inside Android's strict PiP bounds
   * [0.418410, 2.390000] so enterPictureInPictureMode never throws IllegalArgumentException.
   */
  fun computeSafePipAspectRatio(effectiveRatio: Float): Rational {
    val safe =
      if (effectiveRatio.isFinite() && effectiveRatio > 0f) {
        effectiveRatio.coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)
      } else {
        16f / 9f
      }
    val numerator = (safe * 1000f).roundToInt().coerceAtLeast(420)
    return Rational(numerator, 1000)
  }

  fun computeResumeSeekPosition(savedPositionMs: Long, durationMs: Long): Long {
    if (savedPositionMs < 2_000L) return 0L
    if (durationMs > 0L && savedPositionMs >= (durationMs - 3_000L).coerceAtLeast(2_000L)) {
      return 0L
    }
    return savedPositionMs
  }
}

enum class AudioInterruptionEvent {
  TRANSIENT_LOSS,
  TRANSIENT_LOSS_DUCK,
  PERMANENT_LOSS,
  AUDIO_BECOMING_NOISY,
  PHONE_CALL_STARTED,
  PHONE_CALL_ENDED,
  FOCUS_GAINED,
}

data class AudioInterruptionState(
  val isPausedByInterruption: Boolean = false,
  val shouldResumeWhenFocusReturns: Boolean = false,
  val isDucked: Boolean = false,
  val targetVolumeScale: Float = 1.0f,
  val statusNote: String? = null,
)

object AudioInterruptionPolicy {
  fun reduce(
    current: AudioInterruptionState,
    event: AudioInterruptionEvent,
    wasActivelyPlaying: Boolean,
  ): AudioInterruptionState =
    when (event) {
      AudioInterruptionEvent.PHONE_CALL_STARTED ->
        AudioInterruptionState(
          isPausedByInterruption = true,
          shouldResumeWhenFocusReturns = wasActivelyPlaying || current.shouldResumeWhenFocusReturns,
          isDucked = false,
          targetVolumeScale = 1.0f,
          statusNote = "Lecture en pause pendant l'appel téléphonique.",
        )

      AudioInterruptionEvent.TRANSIENT_LOSS ->
        AudioInterruptionState(
          isPausedByInterruption = true,
          shouldResumeWhenFocusReturns = wasActivelyPlaying || current.shouldResumeWhenFocusReturns,
          isDucked = false,
          targetVolumeScale = 1.0f,
          statusNote = "Lecture en pause temporaire (interruption audio).",
        )

      AudioInterruptionEvent.TRANSIENT_LOSS_DUCK ->
        current.copy(
          isDucked = true,
          targetVolumeScale = 0.25f,
          statusNote = "Volume atténué temporairement.",
        )

      AudioInterruptionEvent.PERMANENT_LOSS ->
        AudioInterruptionState(
          isPausedByInterruption = true,
          shouldResumeWhenFocusReturns = false,
          isDucked = false,
          targetVolumeScale = 1.0f,
          statusNote = "Lecture mise en pause (une autre application lit un média).",
        )

      AudioInterruptionEvent.AUDIO_BECOMING_NOISY ->
        AudioInterruptionState(
          isPausedByInterruption = true,
          shouldResumeWhenFocusReturns = false,
          isDucked = false,
          targetVolumeScale = 1.0f,
          statusNote = "Lecture en pause (sortie audio débranchée).",
        )

      AudioInterruptionEvent.PHONE_CALL_ENDED,
      AudioInterruptionEvent.FOCUS_GAINED ->
        AudioInterruptionState(
          isPausedByInterruption = false,
          shouldResumeWhenFocusReturns = false,
          isDucked = false,
          targetVolumeScale = 1.0f,
          statusNote =
            if (current.shouldResumeWhenFocusReturns) "Reprise automatique après interruption."
            else null,
        )
    }
}
