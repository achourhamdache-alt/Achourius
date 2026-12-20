package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import kotlin.math.roundToInt

/**
 * Safely manages native Android DSP audio effects ([Equalizer], [BassBoost], [LoudnessEnhancer])
 * bound to ExoPlayer's current audio session ID without crashing on devices or virtual
 * environments lacking hardware DSP support.
 */
class AudioEqualizerManager {
  private var equalizer: Equalizer? = null
  private var bassBoost: BassBoost? = null
  private var loudnessEnhancer: LoudnessEnhancer? = null
  private var boundSessionId: Int = 0
  private var lastConfig: AudioEqualizerConfig = AudioEqualizerConfig()

  val isHardwareEffectAttached: Boolean
    get() = equalizer != null

  fun attachToAudioSession(audioSessionId: Int, config: AudioEqualizerConfig) {
    lastConfig = config.normalized()
    if (audioSessionId <= 0) return
    if (boundSessionId == audioSessionId && equalizer != null) {
      applyConfig(lastConfig)
      return
    }
    release()
    boundSessionId = audioSessionId

    runCatching {
      Equalizer(0, audioSessionId).also { equalizer = it }
    }
    runCatching {
      BassBoost(0, audioSessionId).also { bassBoost = it }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
      runCatching {
        LoudnessEnhancer(audioSessionId).also { loudnessEnhancer = it }
      }
    }
    applyConfig(lastConfig)
  }

  fun applyConfig(config: AudioEqualizerConfig) {
    val clean = config.normalized()
    lastConfig = clean

    runCatching {
      val eq = equalizer
      if (eq != null) {
        eq.enabled = clean.enabled
        if (clean.enabled) {
          val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
          val range = eq.bandLevelRange
          val minMb = range.getOrNull(0)?.toInt() ?: AudioEqualizerConfig.MIN_BAND_LEVEL_MB
          val maxMb = range.getOrNull(1)?.toInt() ?: AudioEqualizerConfig.MAX_BAND_LEVEL_MB
          for (bandIdx in 0 until bands) {
            val mappedIdx =
              if (bands == AudioEqualizerConfig.STANDARD_BAND_COUNT) bandIdx
              else ((bandIdx.toFloat() / (bands - 1).coerceAtLeast(1)) * (AudioEqualizerConfig.STANDARD_BAND_COUNT - 1)).roundToInt()
            val targetMb =
              clean.bandLevelsMb.getOrElse(mappedIdx) { 0 }.coerceIn(minMb, maxMb).toShort()
            eq.setBandLevel(bandIdx.toShort(), targetMb)
          }
        }
      }
    }

    runCatching {
      val bb = bassBoost
      if (bb != null) {
        val active = clean.enabled && clean.bassBoostStrength > 0
        bb.enabled = active
        if (active && bb.strengthSupported) {
          bb.setStrength(clean.bassBoostStrength.coerceIn(0, 1000).toShort())
        }
      }
    }

    runCatching {
      val le = loudnessEnhancer
      if (le != null) {
        val active = clean.enabled && clean.loudnessGainMb > 0
        le.enabled = active
        if (active) {
          le.setTargetGain(clean.loudnessGainMb.coerceIn(0, 1200))
        }
      }
    }
  }

  fun release() {
    runCatching { equalizer?.release() }
    runCatching { bassBoost?.release() }
    runCatching { loudnessEnhancer?.release() }
    equalizer = null
    bassBoost = null
    loudnessEnhancer = null
    boundSessionId = 0
  }
}
