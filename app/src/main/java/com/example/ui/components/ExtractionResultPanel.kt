package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DownloadPriority
import com.example.model.ExtractionResult
import com.example.model.FailureCategory
import com.example.ui.screens.isVirtualEmulatorEnvironment
import com.example.ui.theme.LocalSunsetGlassPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtractionResultPanel(
  result: ExtractionResult,
  selectedVariantId: String?,
  selectedPriority: DownloadPriority,
  onSelectVariant: (String) -> Unit,
  onSelectPriority: (DownloadPriority) -> Unit,
  onRequestNotificationPermission: () -> Unit,
  onDownloadSelected: (Uri?) -> Unit,
  onOpenSafPicker: (suggestedFileName: String) -> Unit,
  onAnalyze: (String, Boolean) -> Unit,
  onOpenInBrowser: (String) -> Unit,
  onCopyDescription: (String) -> Unit,
) {
  val context = LocalContext.current
  val palette = LocalSunsetGlassPalette.current

  when (result) {
    is ExtractionResult.Success -> {
      val media = result.media
      val selectedVariant =
        media.variants.firstOrNull { it.id == selectedVariantId } ?: media.variants.firstOrNull()
      var descriptionExpanded by remember(media.originalUrl, media.description) {
        mutableStateOf(false)
      }

      AutumnGlassCard(
        modifier = Modifier.fillMaxWidth().testTag("extraction_success_card"),
        elevated = true,
        accentBorderTint = palette.accentAmber,
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
          ) {
            if (!media.thumbnailUrl.isNullOrBlank()) {
              val allowHardware = remember { !isVirtualEmulatorEnvironment() }
              AsyncImage(
                model =
                  remember(media.thumbnailUrl, allowHardware) {
                    ImageRequest.Builder(context)
                      .data(media.thumbnailUrl)
                      .allowHardware(allowHardware)
                      .crossfade(true)
                      .build()
                  },
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier =
                  Modifier.size(width = 112.dp, height = 78.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
              )
            }
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                PlatformBadge(platform = media.platform)
                if (!media.publishedAt.isNullOrBlank()) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Icon(
                      Icons.Rounded.CalendarToday,
                      contentDescription = null,
                      modifier = Modifier.size(13.dp),
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text = media.publishedAt,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
              Text(
                text = media.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
              )
              if (!media.author.isNullOrBlank()) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text(
                    text = media.author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }

          Text(
            text = "Lien original : ${media.originalUrl}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          if (!media.description.isNullOrBlank()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = media.description,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("extracted_description_text"),
                )
                if (media.description.length > 160 || media.description.count { it == '\n' } >= 3) {
                  TextButton(
                    onClick = { descriptionExpanded = !descriptionExpanded },
                    modifier = Modifier.align(Alignment.End),
                  ) {
                    Text(if (descriptionExpanded) "Réduire" else "Description complète")
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (!media.description.isNullOrBlank()) {
              OutlinedButton(
                onClick = { onCopyDescription(media.description) },
                modifier = Modifier.weight(1f).testTag("copy_description_button"),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copier description", maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
            OutlinedButton(
              onClick = { onOpenInBrowser(media.originalUrl) },
              modifier = Modifier.weight(1f).testTag("open_original_browser_button"),
            ) {
              Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(17.dp))
              Spacer(Modifier.width(6.dp))
              Text("Ouvrir l'original", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }

          Text(
            text = "Formats disponibles (${media.variants.size})",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            media.variants.forEach { variant ->
              val isSelected = variant.id == selectedVariant?.id
              FilterChip(
                selected = isSelected,
                onClick = { onSelectVariant(variant.id) },
                label = {
                  val sizeLabel =
                    if (variant.estimatedBytes > 0) " • ${formatBytes(variant.estimatedBytes)}"
                    else ""
                  Text("${variant.label}$sizeLabel")
                },
              )
            }
          }

          Text(
            text = "Priorité de file",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            DownloadPriority.entries.forEach { priority ->
              FilterChip(
                selected = selectedPriority == priority,
                onClick = { onSelectPriority(priority) },
                label = { Text(priority.label) },
                modifier = Modifier.testTag("select_priority_${priority.name.lowercase()}"),
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = {
                onRequestNotificationPermission()
                onDownloadSelected(null)
              },
              modifier = Modifier.weight(1.3f).testTag("download_now_button"),
            ) {
              Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Télécharger")
            }

            OutlinedButton(
              onClick = {
                val ext = selectedVariant?.extension ?: "mp4"
                val suggested =
                  media.title
                    .replace(Regex("""[^a-zA-Z0-9À-ÿ _-]"""), "_")
                    .take(40)
                    .ifBlank { "achourius" } + ".$ext"
                onOpenSafPicker(suggested)
              },
              modifier = Modifier.weight(1f).testTag("save_as_button"),
            ) {
              Icon(Icons.Rounded.SaveAs, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Sous…")
            }
          }
        }
      }
    }

    is ExtractionResult.RequiresAuthorization -> {
      DiagnosticNoticeCard(
        platform = result.platform,
        category = FailureCategory.ACCESS_RESTRICTED,
        title = result.title,
        detail = result.detail,
        originalUrl = result.originalUrl,
        showSessionRetry = true,
        onRetry = { onAnalyze(result.originalUrl, false) },
        onRetryWithSession = { onAnalyze(result.originalUrl, true) },
        onOpenInBrowser = { onOpenInBrowser(result.originalUrl) },
        description = result.description,
        author = result.author,
        publishedAt = result.publishedAt,
        onCopyDescription = onCopyDescription,
      )
    }

    is ExtractionResult.DrmProtected -> {
      DiagnosticNoticeCard(
        platform = result.platform,
        category = FailureCategory.DRM_PROTECTED,
        title = result.title,
        detail = result.detail,
        originalUrl = result.originalUrl,
        showSessionRetry = false,
        onRetry = { onAnalyze(result.originalUrl, false) },
        onRetryWithSession = {},
        onOpenInBrowser = { onOpenInBrowser(result.originalUrl) },
        description = result.description,
        author = result.author,
        publishedAt = result.publishedAt,
        onCopyDescription = onCopyDescription,
      )
    }

    is ExtractionResult.PrivateOrUnavailable -> {
      DiagnosticNoticeCard(
        platform = result.platform,
        category = FailureCategory.PRIVATE_CONTENT,
        title = null,
        detail = result.detail,
        originalUrl = result.originalUrl,
        showSessionRetry = true,
        onRetry = { onAnalyze(result.originalUrl, false) },
        onRetryWithSession = { onAnalyze(result.originalUrl, true) },
        onOpenInBrowser = { onOpenInBrowser(result.originalUrl) },
      )
    }

    is ExtractionResult.NetworkError -> {
      DiagnosticNoticeCard(
        platform = result.platform,
        category = FailureCategory.NETWORK,
        title = null,
        detail = result.detail,
        originalUrl = result.originalUrl,
        showSessionRetry = false,
        onRetry = { onAnalyze(result.originalUrl, false) },
        onRetryWithSession = {},
        onOpenInBrowser = { onOpenInBrowser(result.originalUrl) },
      )
    }

    is ExtractionResult.TechnicalError -> {
      DiagnosticNoticeCard(
        platform = result.platform,
        category = FailureCategory.TECHNICAL,
        title = result.title,
        detail = result.detail,
        originalUrl = result.originalUrl,
        showSessionRetry = true,
        onRetry = { onAnalyze(result.originalUrl, false) },
        onRetryWithSession = { onAnalyze(result.originalUrl, true) },
        onOpenInBrowser = { onOpenInBrowser(result.originalUrl) },
        description = result.description,
        author = result.author,
        publishedAt = result.publishedAt,
        onCopyDescription = onCopyDescription,
      )
    }
  }
}
