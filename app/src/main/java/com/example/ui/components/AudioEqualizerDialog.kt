package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.player.AudioEqualizerConfig
import com.example.player.EqualizerPreset
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioEqualizerDialog(
  config: AudioEqualizerConfig,
  onUpdateConfig: (AudioEqualizerConfig) -> Unit,
  onSelectPreset: (EqualizerPreset) -> Unit,
  onReset: () -> Unit,
  onDismiss: () -> Unit,
) {
  val normalized = config.normalized()
  val bandLabels = AudioEqualizerConfig.BAND_LABELS

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.GraphicEq,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Text("Égaliseur & Amélioration audio")
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text("Activer l'égaliseur", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "Applique les 5 bandes, BassBoost et clarté vocale",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = normalized.enabled,
            onCheckedChange = { enabled ->
              onUpdateConfig(normalized.copy(enabled = enabled))
            },
            modifier = Modifier.testTag("equalizer_enabled_switch"),
          )
        }

        HorizontalDivider()

        Text(
          text = "Préréglages audio",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          EqualizerPreset.entries.forEach { preset ->
            FilterChip(
              selected = normalized.preset == preset && normalized.enabled,
              onClick = { onSelectPreset(preset) },
              label = { Text(preset.label) },
              modifier = Modifier.testTag("eq_preset_${preset.name.lowercase()}"),
            )
          }
        }

        HorizontalDivider()

        Text(
          text = "Bandes de fréquence (-12 dB à +12 dB)",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )

        bandLabels.forEachIndexed { idx, freqLabel ->
          val levelMb = normalized.bandLevelsMb.getOrElse(idx) { 0 }
          val dbValue = levelMb / 100f
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = freqLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = formatDbLabel(dbValue),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Slider(
              value = levelMb.toFloat(),
              onValueChange = { rawValue ->
                val mutable = normalized.bandLevelsMb.toMutableList()
                while (mutable.size <= idx) mutable.add(0)
                mutable[idx] = rawValue.roundToInt()
                onUpdateConfig(
                  normalized.copy(
                    enabled = true,
                    preset = EqualizerPreset.CUSTOM,
                    bandLevelsMb = mutable,
                  )
                )
              },
              valueRange =
                AudioEqualizerConfig.MIN_BAND_LEVEL_MB.toFloat()..
                  AudioEqualizerConfig.MAX_BAND_LEVEL_MB.toFloat(),
              modifier = Modifier.fillMaxWidth().testTag("eq_band_slider_$idx"),
            )
          }
        }

        HorizontalDivider()

        Text(
          text = "Amélioration de l'écoute",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          val bassPct = (normalized.bassBoostStrength / 10f).roundToInt()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Renforcement des basses (BassBoost)", style = MaterialTheme.typography.labelMedium)
            Text("$bassPct %", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          }
          Slider(
            value = normalized.bassBoostStrength.toFloat(),
            onValueChange = { raw ->
              onUpdateConfig(
                normalized.copy(
                  enabled = true,
                  preset = EqualizerPreset.CUSTOM,
                  bassBoostStrength = raw.roundToInt(),
                )
              )
            },
            valueRange = 0f..1000f,
            modifier = Modifier.fillMaxWidth().testTag("eq_bass_boost_slider"),
          )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          val gainDb = normalized.loudnessGainMb / 100f
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text("Normalisation & clarté sonore", style = MaterialTheme.typography.labelMedium)
            Text(
              "+${String.format(java.util.Locale.US, "%.1f", gainDb)} dB",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = normalized.loudnessGainMb.toFloat(),
            onValueChange = { raw ->
              onUpdateConfig(
                normalized.copy(
                  enabled = true,
                  preset = EqualizerPreset.CUSTOM,
                  loudnessGainMb = raw.roundToInt(),
                )
              )
            },
            valueRange = 0f..1200f,
            modifier = Modifier.fillMaxWidth().testTag("eq_loudness_slider"),
          )
        }
      }
    },
    dismissButton = {
      TextButton(
        onClick = onReset,
        modifier = Modifier.testTag("eq_reset_button"),
      ) {
        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Réinitialiser")
      }
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        modifier = Modifier.testTag("eq_close_button"),
      ) {
        Text("Fermer")
      }
    },
  )
}

private fun formatDbLabel(db: Float): String {
  val rounded = (db * 10f).roundToInt() / 10f
  return if (rounded > 0.05f) {
    "+${String.format(java.util.Locale.US, "%.1f", rounded)} dB"
  } else if (rounded < -0.05f) {
    "${String.format(java.util.Locale.US, "%.1f", rounded)} dB"
  } else {
    "0.0 dB"
  }
}
