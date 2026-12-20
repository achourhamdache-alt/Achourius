package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.local.BackupUserSettings
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.PlaylistWithCount
import com.example.model.AppThemeMode
import com.example.model.DownloadStatus
import com.example.model.PlatformType
import com.example.ui.MainUiState
import com.example.ui.screens.DownloaderScreen
import com.example.ui.theme.AchouriusTheme
import com.example.ui.theme.LocalAppThemeMode
import com.example.ui.theme.LocalSunsetGlassPalette
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SunsetDashboardTest {

  @get:Rule val composeRule = createComposeRule()

  private fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = foreground.luminance()
    val l2 = background.luminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
  }

  @Test
  fun `theme modes support light dark twilight and true AMOLED with strong text legibility`() {
    assertEquals(AppThemeMode.DARK, AppThemeMode.LIGHT.nextCycled())
    assertEquals(AppThemeMode.AMOLED, AppThemeMode.DARK.nextCycled())
    assertEquals(AppThemeMode.LIGHT, AppThemeMode.AMOLED.nextCycled())

    // Legacy backup without themeMode falls back safely from darkTheme boolean
    val legacyLight = BackupUserSettings(darkTheme = false, themeMode = null).toUserSettings()
    assertEquals(AppThemeMode.LIGHT, legacyLight.themeMode)
    val amoledRestored = BackupUserSettings(darkTheme = true, themeMode = "AMOLED").toUserSettings()
    assertEquals(AppThemeMode.AMOLED, amoledRestored.themeMode)

    var lightContrast = 0f
    var darkContrast = 0f
    var amoledContrast = 0f
    var amoledBaseColor: Color? = null
    var resolvedModeInAmoled: AppThemeMode? = null

    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.LIGHT) {
        val p = LocalSunsetGlassPalette.current
        val lightSurfaceOpaque = Color(p.cardElevatedFill.red, p.cardElevatedFill.green, p.cardElevatedFill.blue)
        lightContrast = contrastRatio(MaterialTheme.colorScheme.onSurface, lightSurfaceOpaque)
      }
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        val p = LocalSunsetGlassPalette.current
        val darkSurfaceOpaque = Color(p.cardElevatedFill.red, p.cardElevatedFill.green, p.cardElevatedFill.blue)
        darkContrast = contrastRatio(MaterialTheme.colorScheme.onSurface, darkSurfaceOpaque)
      }
      AchouriusTheme(themeMode = AppThemeMode.AMOLED) {
        val p = LocalSunsetGlassPalette.current
        resolvedModeInAmoled = LocalAppThemeMode.current
        amoledBaseColor = p.baseBackground
        val amoledSurfaceOpaque = Color(p.cardElevatedFill.red, p.cardElevatedFill.green, p.cardElevatedFill.blue)
        amoledContrast = contrastRatio(MaterialTheme.colorScheme.onSurface, amoledSurfaceOpaque)
      }
    }

    composeRule.waitForIdle()
    assertEquals(AppThemeMode.AMOLED, resolvedModeInAmoled)
    assertEquals(Color.Black, amoledBaseColor)
    assertTrue("Light contrast $lightContrast should exceed 7.0", lightContrast >= 7.0f)
    assertTrue("Dark contrast $darkContrast should exceed 7.0", darkContrast >= 7.0f)
    assertTrue("AMOLED contrast $amoledContrast should exceed 10.0", amoledContrast >= 10.0f)
  }

  @Test
  fun `redesigned dashboard organizes stats active downloads recent activity library and quick access`() {
    val activeRecord =
      DownloadRecordEntity(
        id = 10L,
        originalUrl = "https://youtu.be/active10",
        platform = PlatformType.YOUTUBE.name,
        title = "Coucher de soleil 4K",
        status = DownloadStatus.DOWNLOADING.name,
        progressPercent = 45,
        downloadedBytes = 4_500_000L,
        totalBytes = 10_000_000L,
        updatedAt = 2_000L,
      )
    val completedRecord =
      DownloadRecordEntity(
        id = 20L,
        originalUrl = "https://www.instagram.com/reel/abc/",
        platform = PlatformType.INSTAGRAM.name,
        title = "Ambiance Automne Reel",
        status = DownloadStatus.COMPLETED.name,
        localContentUri = "file:///storage/emulated/0/Download/autumn.mp4",
        mimeType = "video/mp4",
        qualityLabel = "1080p",
        lastPlaybackPositionMs = 15_000L,
        lastDurationMs = 60_000L,
        updatedAt = 3_000L,
      )
    val playlists =
      listOf(
        PlaylistWithCount(
          id = 7L,
          name = "Favoris Automne",
          description = null,
          createdAt = 1_000L,
          updatedAt = 3_000L,
          itemCount = 3,
        )
      )

    var themeCycled = 0
    var playedRecordId: Long? = null
    var selectedPlaylistId: Long? = null
    var openedHistory = 0
    var openedProtection = 0
    var openedBrowserUrl: String? = null

    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.AMOLED) {
        DownloaderScreen(
          uiState = MainUiState(),
          activeRecords = listOf(activeRecord),
          autoClipboardDetect = false,
          onUrlChanged = {},
          onClearUrl = {},
          onAnalyze = { _, _ -> },
          onSelectVariant = {},
          onDownloadSelected = {},
          onPauseDownload = {},
          onResumeDownload = {},
          onOpenInBrowser = { openedBrowserUrl = it },
          onRequestNotificationPermission = {},
          allRecords = listOf(activeRecord, completedRecord),
          playlists = playlists,
          totalCount = 5,
          completedCount = 3,
          preservedFailedCount = 1,
          onCycleThemeMode = { themeCycled++ },
          onPlayRecord = { playedRecordId = it.id },
          onOpenHistory = { openedHistory++ },
          onOpenProtection = { openedProtection++ },
          onSelectPlaylistInHistory = { selectedPlaylistId = it },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dashboard_hero_card").assertIsDisplayed()
    composeRule.onNodeWithTag("dashboard_theme_toggle").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("url_input").assertIsDisplayed()

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("dashboard_stats_section"))
    composeRule.onNodeWithTag("dashboard_stats_section").assertIsDisplayed()

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("queue_item_10"))
    composeRule.onNodeWithTag("queue_item_10").assertIsDisplayed()

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("dashboard_quick_actions_section"))
    composeRule.onNodeWithTag("dashboard_quick_browser").performClick()
    composeRule.onNodeWithTag("dashboard_quick_history").performClick()
    composeRule.onNodeWithTag("dashboard_quick_protection").performClick()

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("dashboard_recent_activity_section"))
    composeRule.onNodeWithTag("dashboard_recent_activity_section").assertIsDisplayed()

    composeRule.onNodeWithTag("downloader_list").performScrollToNode(hasTestTag("dashboard_library_section"))
    composeRule.onNodeWithTag("library_media_20").assertIsDisplayed().performClick()
    composeRule.onNodeWithText("Favoris Automne (3)").assertIsDisplayed().performClick()

    composeRule.waitForIdle()
    assertEquals(1, themeCycled)
    assertEquals("https://www.youtube.com", openedBrowserUrl)
    assertEquals(1, openedHistory)
    assertEquals(1, openedProtection)
    assertEquals(20L, playedRecordId)
    assertEquals(7L, selectedPlaylistId)
  }
}
