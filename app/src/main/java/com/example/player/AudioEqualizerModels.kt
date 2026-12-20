package com.example.player

import com.squareup.moshi.JsonClass

enum class EqualizerPreset(
  val label: String,
  val bandLevelsMb: List<Int>,
  val bassBoostStrength: Int,
  val loudnessGainMb: Int,
) {
  FLAT(
    label = "Neutre",
    bandLevelsMb = listOf(0, 0, 0, 0, 0),
    bassBoostStrength = 0,
    loudnessGainMb = 0,
  ),
  BASS_BOOST(
    label = "Basses+",
    bandLevelsMb = listOf(600, 400, 0, 100, 200),
    bassBoostStrength = 650,
    loudnessGainMb = 250,
  ),
  VOICE_PODCAST(
    label = "Voix / Podcast",
    bandLevelsMb = listOf(-250, 150, 500, 450, 100),
    bassBoostStrength = 0,
    loudnessGainMb = 450,
  ),
  ROCK_ENERGY(
    label = "Dynamique",
    bandLevelsMb = listOf(450, 200, -150, 300, 500),
    bassBoostStrength = 350,
    loudnessGainMb = 300,
  ),
  ACOUSTIC_WARM(
    label = "Chaleur",
    bandLevelsMb = listOf(300, 350, 150, 250, 150),
    bassBoostStrength = 250,
    loudnessGainMb = 200,
  ),
  CINEMA_SURROUND(
    label = "Cinéma",
    bandLevelsMb = listOf(500, 150, -100, 350, 450),
    bassBoostStrength = 500,
    loudnessGainMb = 400,
  ),
  CUSTOM(
    label = "Personnalisé",
    bandLevelsMb = listOf(0, 0, 0, 0, 0),
    bassBoostStrength = 0,
    loudnessGainMb = 0,
  );

  companion object {
    fun fromName(value: String?): EqualizerPreset =
      entries.firstOrNull { it.name == value } ?: FLAT
  }
}

@JsonClass(generateAdapter = true)
data class AudioEqualizerConfig(
  val enabled: Boolean = false,
  val preset: EqualizerPreset = EqualizerPreset.FLAT,
  val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
  val bassBoostStrength: Int = 0,
  val loudnessGainMb: Int = 0,
) {
  fun normalized(): AudioEqualizerConfig {
    val padded =
      List(STANDARD_BAND_COUNT) { idx ->
        (bandLevelsMb.getOrNull(idx) ?: 0).coerceIn(MIN_BAND_LEVEL_MB, MAX_BAND_LEVEL_MB)
      }
    return copy(
      bandLevelsMb = padded,
      bassBoostStrength = bassBoostStrength.coerceIn(0, 1000),
      loudnessGainMb = loudnessGainMb.coerceIn(0, 1200),
    )
  }

  fun withPreset(targetPreset: EqualizerPreset): AudioEqualizerConfig =
    if (targetPreset == EqualizerPreset.CUSTOM) {
      copy(enabled = true, preset = targetPreset).normalized()
    } else {
      AudioEqualizerConfig(
        enabled = true,
        preset = targetPreset,
        bandLevelsMb = targetPreset.bandLevelsMb,
        bassBoostStrength = targetPreset.bassBoostStrength,
        loudnessGainMb = targetPreset.loudnessGainMb,
      ).normalized()
    }

  companion object {
    const val STANDARD_BAND_COUNT = 5
    const val MIN_BAND_LEVEL_MB = -1200
    const val MAX_BAND_LEVEL_MB = 1200

    val BAND_LABELS = listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
  }
}
