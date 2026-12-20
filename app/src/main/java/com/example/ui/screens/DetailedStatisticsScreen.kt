package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DetailedStatisticsReport
import com.example.model.UsageEventType
import com.example.ui.components.AutumnGlassCard
import com.example.ui.components.AutumnSunsetBackdrop
import com.example.ui.components.PlatformBadge
import com.example.ui.components.formatBytes
import com.example.ui.components.formatTimestamp
import com.example.ui.components.platformAccentColor
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LocalSunsetGlassPalette
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailedStatisticsScreen(
  report: DetailedStatisticsReport?,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onNavigateBack)
  val palette = LocalSunsetGlassPalette.current

  AutumnSunsetBackdrop(modifier = modifier.fillMaxSize()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(modifier = Modifier.widthIn(max = 700.dp).fillMaxSize()) {
        // Top Header
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.size(48.dp).testTag("stats_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "Retour au tableau de bord",
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Statistiques détaillées",
              style = MaterialTheme.typography.headlineSmall,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "Volume, stockage, plateformes et historique d'utilisation",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (report == null) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("detailed_stats_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            // 1. Volume téléchargé & KPIs
            item {
              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("stats_volume_card"),
                elevated = true,
                accentBorderTint = palette.accentAmber,
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.Analytics, contentDescription = null, tint = palette.accentAmber)
                    Text("Volume téléchargé & activité", style = MaterialTheme.typography.titleMedium)
                  }

                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    MetricPillTile(
                      label = "Volume total",
                      value = formatBytes(report.totalDownloadedBytes),
                      accent = palette.accentAmber,
                    )
                    MetricPillTile(
                      label = "7 derniers jours",
                      value = formatBytes(report.downloadedLast7DaysBytes),
                      accent = palette.accentTwilight,
                    )
                    MetricPillTile(
                      label = "30 derniers jours",
                      value = formatBytes(report.downloadedLast30DaysBytes),
                      accent = palette.accentViolet,
                    )
                    MetricPillTile(
                      label = "Taux de réussite",
                      value = "${report.completionRatePercent} %",
                      accent = MintSuccess,
                    )
                    MetricPillTile(
                      label = "Liens / Terminés",
                      value = "${report.totalLinksCount} / ${report.completedDownloadsCount}",
                      accent = palette.accentTwilight,
                    )
                    MetricPillTile(
                      label = "Temps de lecture",
                      value = formatDurationSummary(report.totalPlaybackTimeMs),
                      accent = palette.accentViolet,
                    )
                    MetricPillTile(
                      label = "Collections",
                      value = report.collectionsCount.toString(),
                      accent = palette.accentAmber,
                    )
                    MetricPillTile(
                      label = "Groupes doublons",
                      value = report.duplicateClustersCount.toString(),
                      accent =
                        if (report.duplicateClustersCount > 0) SunsetAmberOrange else MintSuccess,
                    )
                  }

                  if (report.dataCapStatus.enabled) {
                    HorizontalDivider()
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      Text(
                        text = "Quota mensuel consommé",
                        style = MaterialTheme.typography.labelMedium,
                      )
                      Text(
                        text =
                          "${formatBytes(report.dataCapStatus.usedBytesThisMonth)} / ${formatBytes(report.dataCapStatus.limitBytesPerMonth)}",
                        style = MaterialTheme.typography.labelMedium,
                        color =
                          if (report.dataCapStatus.isLimitReached) MaterialTheme.colorScheme.error
                          else palette.accentAmber,
                      )
                    }
                    LinearProgressIndicator(
                      progress = { report.dataCapStatus.usageFraction.coerceIn(0f, 1f) },
                      modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                    )
                  }
                }
              }
            }

            // 2. Espace occupé (Storage Breakdown)
            item {
              val sb = report.storageBreakdown
              val totalAccounted =
                (sb.videoBytes +
                  sb.audioBytes +
                  sb.imageBytes +
                  sb.otherMediaBytes +
                  sb.cacheBytes +
                  sb.vaultBackupBytes)
                  .coerceAtLeast(1L)

              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("stats_storage_card"),
                accentBorderTint = palette.accentTwilight,
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.SdStorage, contentDescription = null, tint = palette.accentTwilight)
                    Text("Espace occupé & stockage", style = MaterialTheme.typography.titleMedium)
                  }

                  // Visual Segmented Bar
                  Row(
                    modifier =
                      Modifier.fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                  ) {
                    val segments =
                      listOf(
                        sb.videoBytes to SunsetAmberOrange,
                        sb.audioBytes to SunsetSoftViolet,
                        sb.imageBytes to ElectricCyan,
                        sb.otherMediaBytes to MintSuccess,
                        sb.cacheBytes to Color(0xFF90A4AE),
                        sb.vaultBackupBytes to Color(0xFF66BB6A),
                      )
                    segments.forEach { (bytes, color) ->
                      val weight = (bytes.toFloat() / totalAccounted.toFloat()).coerceAtLeast(0f)
                      if (weight > 0.01f) {
                        Box(
                          modifier = Modifier.weight(weight).fillMaxHeight().background(color)
                        )
                      }
                    }
                  }

                  StorageRow("Vidéos téléchargées", sb.videoBytes, SunsetAmberOrange)
                  StorageRow("Audios / Musiques", sb.audioBytes, SunsetSoftViolet)
                  StorageRow("Images & captures", sb.imageBytes, ElectricCyan)
                  StorageRow("Autres médias", sb.otherMediaBytes, MintSuccess)
                  StorageRow("Cache temporaire", sb.cacheBytes, Color(0xFF90A4AE))
                  StorageRow("Coffre-fort & sauvegardes", sb.vaultBackupBytes, Color(0xFF66BB6A))

                  HorizontalDivider()

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text("Espace libre sur l'appareil", style = MaterialTheme.typography.labelLarge)
                    Text(
                      text = formatBytes(sb.deviceAvailableBytes),
                      style = MaterialTheme.typography.labelLarge,
                      color = MintSuccess,
                    )
                  }
                  Text(
                    text =
                      "Réserve minimale protégée : ${formatBytes(sb.minFreeReserveBytes)} • Capacité totale : ${formatBytes(sb.deviceTotalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            // 3. Activité sur 7 jours
            item {
              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("stats_daily_chart_card"),
                accentBorderTint = palette.accentViolet,
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.BarChart, contentDescription = null, tint = palette.accentViolet)
                    Text("Activité des 7 derniers jours", style = MaterialTheme.typography.titleMedium)
                  }

                  val maxDayBytes =
                    report.dailyActivity.maxOfOrNull { it.downloadedBytes }?.coerceAtLeast(1L) ?: 1L
                  val maxDayEvents =
                    report.dailyActivity.maxOfOrNull { it.eventsCount }?.coerceAtLeast(1) ?: 1

                  Row(
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                  ) {
                    report.dailyActivity.forEach { day ->
                      val ratio =
                        if (day.downloadedBytes > 0L) {
                          (day.downloadedBytes.toFloat() / maxDayBytes.toFloat()).coerceIn(0.12f, 1f)
                        } else if (day.eventsCount > 0) {
                          ((day.eventsCount.toFloat() / maxDayEvents.toFloat()) * 0.4f).coerceIn(0.1f, 0.4f)
                        } else {
                          0.05f
                        }
                      Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                      ) {
                        Text(
                          text =
                            if (day.downloadedBytes > 0L) formatBytes(day.downloadedBytes)
                            else "${day.eventsCount}",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          maxLines = 1,
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                          modifier =
                            Modifier.fillMaxWidth(0.55f)
                              .fillMaxHeight(ratio * 0.72f)
                              .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                              .background(
                                if (day.downloadedBytes > 0L || day.eventsCount > 0) palette.accentAmber
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                              )
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                          text = day.dayLabel,
                          style = MaterialTheme.typography.labelSmall,
                          maxLines = 1,
                        )
                      }
                    }
                  }
                }
              }
            }

            // 4. Activité par plateforme
            item {
              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("stats_platforms_card"),
                accentBorderTint = palette.accentAmber,
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.Public, contentDescription = null, tint = palette.accentAmber)
                    Text("Activité par plateforme", style = MaterialTheme.typography.titleMedium)
                  }

                  if (report.platformStats.isEmpty()) {
                    Text(
                      text = "Aucune donnée de plateforme enregistrée pour le moment.",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  } else {
                    report.platformStats.forEach { stat ->
                      val accent = platformAccentColor(stat.platform)
                      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          PlatformBadge(platform = stat.platform)
                          Text(
                            text =
                              "${stat.totalLinks} lien(s) • ${stat.completedDownloads} terminé(s) • ${formatBytes(stat.downloadedBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                          )
                        }
                        LinearProgressIndicator(
                          progress = { stat.shareFraction.coerceIn(0.03f, 1f) },
                          color = accent,
                          modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                      }
                    }
                  }
                }
              }
            }

            // 5. Historique d'utilisation récent
            item {
              AutumnGlassCard(
                modifier = Modifier.fillMaxWidth().testTag("stats_usage_history_card"),
                accentBorderTint = MintSuccess,
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MintSuccess)
                    Text("Historique d'utilisation", style = MaterialTheme.typography.titleMedium)
                  }

                  if (report.recentEvents.isEmpty()) {
                    Text(
                      text = "Les analyses, téléchargements, sessions de lecture et sauvegardes apparaîtront ici.",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  } else {
                    report.recentEvents.take(25).forEachIndexed { index, event ->
                      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                          ) {
                            Icon(
                              Icons.Rounded.PieChart,
                              contentDescription = null,
                              tint =
                                when (event.eventType) {
                                  UsageEventType.DOWNLOAD_COMPLETED -> MintSuccess
                                  UsageEventType.DOWNLOAD_FAILED -> MaterialTheme.colorScheme.error
                                  UsageEventType.PLAYBACK_SESSION -> palette.accentViolet
                                  else -> palette.accentAmber
                                },
                              modifier = Modifier.size(15.dp),
                            )
                            Text(
                              text = "${event.eventType.label} • ${event.platform.displayName}",
                              style = MaterialTheme.typography.labelLarge,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                            )
                          }
                          Text(
                            text = formatTimestamp(event.timestampMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                          )
                        }
                        if (event.title.isNotBlank()) {
                          Text(
                            text = event.title,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                          )
                        }
                        if (event.bytesTransferred > 0L || event.durationMs > 0L) {
                          val detail =
                            buildString {
                              if (event.bytesTransferred > 0L) {
                                append(formatBytes(event.bytesTransferred))
                              }
                              if (event.durationMs > 0L) {
                                if (isNotEmpty()) append(" • ")
                                append(formatDurationSummary(event.durationMs))
                              }
                            }
                          Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                          )
                        }
                      }
                      if (index < report.recentEvents.take(25).lastIndex) {
                        HorizontalDivider(
                          color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MetricPillTile(
  label: String,
  value: String,
  accent: Color,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = accent.copy(alpha = 0.12f),
    border = BorderStroke(0.8.dp, accent.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun StorageRow(
  label: String,
  bytes: Long,
  dotColor: Color,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dotColor))
      Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
    Text(
      text = formatBytes(bytes),
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

private fun formatDurationSummary(ms: Long): String {
  val totalSec = (ms.coerceAtLeast(0L) / 1000L)
  val hours = totalSec / 3600L
  val minutes = (totalSec % 3600L) / 60L
  val seconds = totalSec % 60L
  return when {
    hours > 0L -> "${hours}h ${minutes}m"
    minutes > 0L -> "${minutes}m ${seconds}s"
    else -> "${seconds}s"
  }
}
