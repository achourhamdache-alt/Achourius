package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.PlaylistWithCount
import com.example.model.AppThemeMode
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.theme.LocalAppThemeMode
import com.example.ui.theme.LocalSunsetGlassPalette
import com.example.ui.theme.MintSuccess

@Composable
fun DashboardHeroHeader(
  onCycleThemeMode: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val themeMode = LocalAppThemeMode.current
  val palette = LocalSunsetGlassPalette.current

  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("dashboard_hero_card"),
    elevated = true,
    accentBorderTint = palette.accentAmber,
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .background(
            Brush.horizontalGradient(
              colors =
                listOf(
                  palette.accentTwilight.copy(alpha = 0.14f),
                  palette.accentViolet.copy(alpha = 0.10f),
                  palette.accentAmber.copy(alpha = 0.14f),
                )
            )
          )
          .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(
          modifier = Modifier.weight(1f).padding(end = 10.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.VerifiedUser,
              contentDescription = null,
              tint = palette.accentAmber,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = "Achourius Downloader",
              style = MaterialTheme.typography.labelMedium,
              color = palette.accentAmber,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = "Tableau de bord",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Flux publics, bibliothèque hors ligne et protection des liens",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Surface(
          onClick = onCycleThemeMode,
          shape = RoundedCornerShape(16.dp),
          color = palette.cardElevatedFill,
          border = BorderStroke(0.9.dp, palette.accentViolet.copy(alpha = 0.35f)),
          modifier = Modifier.testTag("dashboard_theme_toggle"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector =
                when (themeMode) {
                  AppThemeMode.LIGHT -> Icons.Outlined.LightMode
                  AppThemeMode.DARK -> Icons.Outlined.DarkMode
                  AppThemeMode.AMOLED -> Icons.Outlined.Contrast
                },
              contentDescription = "Changer de thème (${themeMode.label})",
              tint = palette.accentAmber,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = themeMode.label,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}

@Composable
fun DashboardStatisticsSection(
  totalCount: Int,
  activeDownloadsCount: Int,
  completedCount: Int,
  preservedFailedCount: Int,
  onOpenHistory: () -> Unit,
  modifier: Modifier = Modifier,
  onOpenStatistics: () -> Unit = onOpenHistory,
) {
  val palette = LocalSunsetGlassPalette.current
  Column(
    modifier = modifier.fillMaxWidth().testTag("dashboard_stats_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    DashboardSectionHeader(
      icon = Icons.Outlined.Analytics,
      title = "Statistiques",
      accentColor = palette.accentAmber,
      actionLabel = "Détails",
      onAction = onOpenStatistics,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      StatGlassTile(
        label = "Liens",
        value = totalCount,
        icon = Icons.Outlined.Link,
        accentColor = palette.accentTwilight,
        modifier = Modifier.weight(1f),
        onClick = onOpenHistory,
      )
      StatGlassTile(
        label = "En cours",
        value = activeDownloadsCount,
        icon = Icons.Outlined.Downloading,
        accentColor = palette.accentAmber,
        modifier = Modifier.weight(1f),
        onClick = onOpenHistory,
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      StatGlassTile(
        label = "Terminés",
        value = completedCount,
        icon = Icons.Outlined.TaskAlt,
        accentColor = MintSuccess,
        modifier = Modifier.weight(1f),
        onClick = onOpenHistory,
      )
      StatGlassTile(
        label = "Conservés",
        value = preservedFailedCount,
        icon = Icons.Outlined.BookmarkAdded,
        accentColor = palette.accentViolet,
        modifier = Modifier.weight(1f),
        onClick = onOpenHistory,
      )
    }
  }
}

@Composable
fun DashboardQuickAccessSection(
  platformLinks: List<Pair<PlatformType, String>>,
  latestPlayableRecord: DownloadRecordEntity?,
  onOpenBrowser: (String) -> Unit,
  onOpenHistory: () -> Unit,
  onOpenProtection: () -> Unit,
  onPlayRecord: (DownloadRecordEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current

  Column(
    modifier = modifier.fillMaxWidth().testTag("dashboard_quick_actions_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    DashboardSectionHeader(
      icon = Icons.Outlined.Bolt,
      title = "Accès rapides",
      accentColor = palette.accentViolet,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      QuickAccessGlassTile(
        label = "Navigateur",
        subtitle = "WebView & flux",
        icon = Icons.Outlined.Public,
        accentColor = palette.accentTwilight,
        onClick = { onOpenBrowser("https://www.youtube.com") },
        modifier = Modifier.weight(1f).testTag("dashboard_quick_browser"),
      )
      QuickAccessGlassTile(
        label = "Historique",
        subtitle = "File & tri",
        icon = Icons.Outlined.History,
        accentColor = palette.accentAmber,
        onClick = onOpenHistory,
        modifier = Modifier.weight(1f).testTag("dashboard_quick_history"),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      QuickAccessGlassTile(
        label = "Protection",
        subtitle = "Coffre & SHA-256",
        icon = Icons.Outlined.Shield,
        accentColor = MintSuccess,
        onClick = onOpenProtection,
        modifier = Modifier.weight(1f).testTag("dashboard_quick_protection"),
      )
      QuickAccessGlassTile(
        label = if (latestPlayableRecord != null) "Lire dernier" else "Bibliothèque",
        subtitle = latestPlayableRecord?.title ?: "Médias locaux",
        icon = Icons.Outlined.PlayCircle,
        accentColor = palette.accentViolet,
        onClick = {
          if (latestPlayableRecord != null) onPlayRecord(latestPlayableRecord)
          else onOpenHistory()
        },
        modifier = Modifier.weight(1f).testTag("dashboard_quick_player"),
      )
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      items(platformLinks) { (platform, homeUrl) ->
        val accent = platformAccentColor(platform)
        Surface(
          onClick = { onOpenBrowser(homeUrl) },
          shape = RoundedCornerShape(14.dp),
          color = palette.cardFill,
          border = BorderStroke(0.85.dp, accent.copy(alpha = 0.42f)),
          modifier = Modifier.testTag("platform_chip_${platform.name.lowercase()}"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(accent))
            Text(
              text = platform.displayName,
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}

@Composable
fun DashboardRecentActivitySection(
  recentRecords: List<DownloadRecordEntity>,
  onPlayRecord: (DownloadRecordEntity) -> Unit,
  onResumeRecord: (DownloadRecordEntity) -> Unit,
  onOpenHistory: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current

  Column(
    modifier = modifier.fillMaxWidth().testTag("dashboard_recent_activity_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    DashboardSectionHeader(
      icon = Icons.Outlined.Schedule,
      title = "Activité récente",
      accentColor = palette.accentTwilight,
      actionLabel = if (recentRecords.isNotEmpty()) "Tout voir" else null,
      onAction = if (recentRecords.isNotEmpty()) onOpenHistory else null,
    )

    AutumnGlassCard(modifier = Modifier.fillMaxWidth()) {
      if (recentRecords.isEmpty()) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = "Aucune activité récente",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Analysez un lien ou explorez une plateforme via le navigateur intégré.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
          recentRecords.forEachIndexed { index, record ->
            val status = DownloadStatus.fromName(record.status)
            val platform = PlatformType.fromName(record.platform)
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              PlatformBadge(platform = platform)
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = record.title,
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${status.label} • ${formatTimestamp(record.updatedAt)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              if (
                status == DownloadStatus.COMPLETED &&
                  !record.localContentUri.isNullOrBlank() &&
                  !record.localFileDeleted
              ) {
                IconButton(
                  onClick = { onPlayRecord(record) },
                  modifier = Modifier.size(48.dp),
                ) {
                  Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "Lire ${record.title}",
                    tint = palette.accentAmber,
                  )
                }
              } else if (status == DownloadStatus.PAUSED || status.isTerminalFailureOrBlocked) {
                IconButton(
                  onClick = { onResumeRecord(record) },
                  modifier = Modifier.size(48.dp),
                ) {
                  Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Relancer ${record.title}",
                    tint = palette.accentViolet,
                  )
                }
              }
            }
            if (index < recentRecords.lastIndex) {
              HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardLibrarySection(
  completedMedia: List<DownloadRecordEntity>,
  playlists: List<PlaylistWithCount>,
  onPlayRecord: (DownloadRecordEntity) -> Unit,
  onSelectPlaylist: (Long) -> Unit,
  onOpenHistory: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current

  Column(
    modifier = modifier.fillMaxWidth().testTag("dashboard_library_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    DashboardSectionHeader(
      icon = Icons.Outlined.VideoLibrary,
      title = "Bibliothèque",
      accentColor = MintSuccess,
      actionLabel = "Explorer",
      onAction = onOpenHistory,
    )

    AutumnGlassCard(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (completedMedia.isEmpty() && playlists.isEmpty()) {
          Text(
            text =
              "Vos vidéos, audios téléchargés et playlists apparaîtront ici dès votre premier enregistrement.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          if (completedMedia.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              items(completedMedia, key = { it.id }) { item ->
                Surface(
                  onClick = { onPlayRecord(item) },
                  shape = RoundedCornerShape(16.dp),
                  color = palette.cardElevatedFill,
                  border = BorderStroke(0.8.dp, palette.borderHighlight),
                  modifier = Modifier.width(186.dp).testTag("library_media_${item.id}"),
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(
                        imageVector =
                          if (item.mimeType?.startsWith("audio") == true) Icons.Outlined.LibraryMusic
                          else Icons.Outlined.PlayCircle,
                        contentDescription = null,
                        tint = palette.accentAmber,
                        modifier = Modifier.size(18.dp),
                      )
                      Text(
                        text = item.qualityLabel.orEmpty().ifBlank { "Média" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                      )
                    }
                    Text(
                      text = item.title,
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (item.lastPlaybackPositionMs > 2_000L && item.lastDurationMs > 0L) {
                      val fraction =
                        (item.lastPlaybackPositionMs.toFloat() / item.lastDurationMs.toFloat())
                          .coerceIn(0f, 1f)
                      LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                      )
                    }
                  }
                }
              }
            }
          }

          if (playlists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  Icons.Outlined.FolderCopy,
                  contentDescription = null,
                  tint = palette.accentViolet,
                  modifier = Modifier.size(15.dp),
                )
                Text(
                  text = "Collections & Playlists (${playlists.size})",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                playlists.forEach { entry ->
                  val tint = collectionAccentColor(entry.colorHex)
                  Surface(
                    onClick = { onSelectPlaylist(entry.id) },
                    shape = RoundedCornerShape(14.dp),
                    color = tint.copy(alpha = 0.14f),
                    border = BorderStroke(0.8.dp, tint.copy(alpha = 0.42f)),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                      Icon(
                        imageVector = collectionKindIcon(entry.collectionKind),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(14.dp),
                      )
                      Text(
                        text = "${entry.name} (${entry.itemCount})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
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
