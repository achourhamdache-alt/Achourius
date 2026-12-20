package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalSunsetGlassPalette

@Composable
fun TemporaryPreviewBanner(
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current
  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("temporary_preview_banner"),
    shape = MaterialTheme.shapes.medium,
    accentBorderTint = palette.accentViolet,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.AutoAwesome,
        contentDescription = null,
        tint = palette.accentAmber,
        modifier = Modifier.size(20.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "Contenu d'essai temporaire",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "Aperçu visuel uniquement — rien n'est écrit dans la base Room.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("dismiss_preview_content_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Text("Retirer")
      }
    }
  }
}

@Composable
fun RestorePreviewContentButton(
  onRestore: () -> Unit,
  modifier: Modifier = Modifier,
) {
  OutlinedButton(
    onClick = onRestore,
    modifier = modifier.testTag("restore_preview_content_button"),
  ) {
    Icon(
      imageVector = Icons.Rounded.Visibility,
      contentDescription = null,
      modifier = Modifier.size(18.dp),
    )
    Text("  Afficher un aperçu d'essai")
  }
}
