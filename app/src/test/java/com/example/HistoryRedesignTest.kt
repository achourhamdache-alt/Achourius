package com.example

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AchouriusBackupPayload
import com.example.data.local.BackupManager
import com.example.data.local.DownloadRecordEntity
import com.example.data.local.TemporaryPreviewContent
import com.example.model.AppThemeMode
import com.example.model.DownloadStatus
import com.example.model.HistoryDateFilter
import com.example.model.HistoryLayoutBlock
import com.example.model.HistoryViewMode
import com.example.model.PlatformType
import com.example.ui.HistoryFilter
import com.example.ui.components.history.HistoryHybridLayoutBuilder
import com.example.ui.screens.HistoryScreen
import com.example.ui.theme.AchouriusTheme
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryRedesignTest {

  @get:Rule val composeRule = createComposeRule()

  private fun sampleRecords(count: Int, nowMs: Long = 1_766_000_000_000L): List<DownloadRecordEntity> =
    (1..count).map { i ->
      DownloadRecordEntity(
        id = i.toLong(),
        originalUrl = "https://example.com/item/$i",
        platform = PlatformType.entries[i % PlatformType.entries.size].name,
        title = "Publication Test #$i",
        description = "Description enrichie #$i",
        author = "Auteur $i",
        status =
          when (i % 4) {
            0 -> DownloadStatus.FAILED.name
            1 -> DownloadStatus.COMPLETED.name
            2 -> DownloadStatus.ANALYZED.name
            else -> DownloadStatus.QUEUED.name
          },
        isFavorite = i % 3 == 0,
        lastDurationMs = if (i % 2 == 0) 125_000L else 0L,
        qualityLabel = "1080p MP4",
        createdAt = nowMs - (i * 86_400_000L),
        updatedAt = nowMs - (i * 3_600_000L),
      )
    }

  @Test
  fun `layout builder preserves every record exactly once across all modes and screen widths`() {
    val records = sampleRecords(15)
    val widths = listOf(300, 360, 700, 1024)
    val expectedIds = records.map { it.id }

    for (width in widths) {
      for (mode in HistoryViewMode.entries) {
        val blocks = HistoryHybridLayoutBuilder.buildBlocks(records, mode, width)
        val flattenedIds = blocks.flatMap { it.recordIds }
        assertEquals("Mismatch for width=$width mode=$mode", expectedIds, flattenedIds)
      }
    }

    // Smartphone hybrid starts with 2 FeedPostBlocks then a 2-col GalleryRowBlock
    val phoneHybrid = HistoryHybridLayoutBuilder.buildBlocks(records, HistoryViewMode.HYBRID, 360)
    assertTrue(phoneHybrid[0] is HistoryLayoutBlock.FeedPostBlock)
    assertTrue(phoneHybrid[1] is HistoryLayoutBlock.FeedPostBlock)
    assertTrue(phoneHybrid[2] is HistoryLayoutBlock.GalleryRowBlock)
    assertEquals(2, (phoneHybrid[2] as HistoryLayoutBlock.GalleryRowBlock).columns)

    // Tablet hybrid pairs FeedRowBlock(2) then GalleryRowBlock(3 or 4)
    val tabletHybrid = HistoryHybridLayoutBuilder.buildBlocks(records, HistoryViewMode.HYBRID, 920)
    assertTrue(tabletHybrid[0] is HistoryLayoutBlock.FeedRowBlock)
    assertTrue(tabletHybrid[1] is HistoryLayoutBlock.GalleryRowBlock)
    assertEquals(4, (tabletHybrid[1] as HistoryLayoutBlock.GalleryRowBlock).columns)

    // Force linear mode for reorder returns only FeedPostBlocks
    val linear = HistoryHybridLayoutBuilder.buildBlocks(records, HistoryViewMode.GALLERY, 920, forceLinearList = true)
    assertTrue(linear.all { it is HistoryLayoutBlock.FeedPostBlock })
  }

  @Test
  fun `date filter matches expected age ranges`() {
    val now = 1_766_000_000_000L
    val hour = 3_600_000L
    val day = 86_400_000L

    assertTrue(HistoryDateFilter.TODAY.matches(now - 2 * hour, now))
    assertFalse(HistoryDateFilter.TODAY.matches(now - 2 * day, now))
    assertTrue(HistoryDateFilter.LAST_7_DAYS.matches(now - 5 * day, now))
    assertFalse(HistoryDateFilter.LAST_7_DAYS.matches(now - 10 * day, now))
    assertTrue(HistoryDateFilter.LAST_30_DAYS.matches(now - 20 * day, now))
    assertTrue(HistoryDateFilter.OLDER.matches(now - 45 * day, now))
    assertFalse(HistoryDateFilter.OLDER.matches(now - 10 * day, now))
  }

  @Test
  fun `legacy v1 and signed v6 JSON backups without isFavorite or historyViewMode restore cleanly`() {
    val manager = BackupManager()

    // Format v1 legacy JSON without checksum, isFavorite, or historyViewMode
    val legacyV1Json =
      """
      {
        "formatVersion": 1,
        "schemaVersion": 3,
        "exportedAt": 1700000000000,
        "appVersion": "1.0.0",
        "records": [
          {
            "id": 10,
            "originalUrl": "https://example.com/old-v1",
            "platform": "YOUTUBE",
            "title": "Ancienne Vidéo v1",
            "status": "COMPLETED",
            "createdAt": 1700000000000,
            "updatedAt": 1700000001000
          }
        ]
      }
      """.trimIndent()
    val v1Result = manager.parseBackupVerified(legacyV1Json).getOrThrow()
    assertFalse(v1Result.checksumVerified)
    assertEquals(1, v1Result.payload.records.size)
    assertFalse(v1Result.payload.records.first().isFavorite)

    // Authentic signed v6 JSON payload (computed BEFORE isFavorite existed)
    val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    val record =
      DownloadRecordEntity(
        id = 11L,
        originalUrl = "https://example.com/old-v6",
        platform = PlatformType.YOUTUBE.name,
        title = "Ancienne Vidéo v6",
        status = DownloadStatus.COMPLETED.name,
        isFavorite = false,
      )
    val unsigned =
      AchouriusBackupPayload(
        formatVersion = 3,
        schemaVersion = 6,
        exportedAt = 1_750_000_000_000L,
        appVersion = "1.5.0",
        appVersionCode = 15,
        records = listOf(record),
      )
    val canonicalV6Json =
      moshi
        .adapter(AchouriusBackupPayload::class.java)
        .toJson(unsigned)
        .replace("\"isFavorite\":false,", "")
        .replace(",\"isFavorite\":false", "")
    val legacySha =
      MessageDigest.getInstance("SHA-256")
        .digest(canonicalV6Json.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    val signedV6Json =
      canonicalV6Json.dropLast(1) + ",\"checksumSha256\":\"$legacySha\"}"

    val v6Result = manager.parseBackupVerified(signedV6Json).getOrThrow()
    assertTrue("Legacy v6 checksum must verify cleanly", v6Result.checksumVerified)
    assertEquals("Ancienne Vidéo v6", v6Result.payload.records.first().title)
    assertFalse(v6Result.payload.records.first().isFavorite)

    // Tampered legacy v6 backup MUST still be rejected
    val tampered = signedV6Json.replace("Ancienne Vidéo v6", "Altérée")
    assertTrue(manager.parseBackupVerified(tampered).isFailure)
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-xhdpi")
  fun `HistoryScreen defaults to HYBRID, switches modes, toggles favorite, and opens filters and detail sheets`() {
    val items = sampleRecords(6)
    var currentMode by mutableStateOf(HistoryViewMode.HYBRID)
    var favoritesOnly by mutableStateOf(false)
    var toggledFavoriteId: Long? = null
    var backDispatcher: OnBackPressedDispatcher? = null

    composeRule.setContent {
      backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
          viewMode = currentMode,
          onViewModeChanged = { currentMode = it },
          favoritesOnly = favoritesOnly,
          onFavoritesOnlyChanged = { favoritesOnly = it },
          onToggleFavorite = { toggledFavoriteId = it.id },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_view_hybrid").assertIsDisplayed()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()

    // Toggle favorite on first card
    composeRule.onNodeWithTag("favorite_button_1").performClick()
    assertEquals(1L, toggledFavoriteId)

    // Switch to Gallery mode
    composeRule.onNodeWithTag("history_view_gallery").performClick()
    composeRule.waitForIdle()
    assertEquals(HistoryViewMode.GALLERY, currentMode)
    composeRule.onNodeWithTag("history_item_1").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_detail_sheet").assertIsDisplayed()
    composeRule.onNodeWithText("Partager ce lien").assertIsDisplayed()
    composeRule.runOnIdle { backDispatcher?.onBackPressed() }
    composeRule.waitForIdle()

    // Switch to Feed mode
    composeRule.onNodeWithTag("history_view_feed").performClick()
    composeRule.waitForIdle()
    assertEquals(HistoryViewMode.FEED, currentMode)

    // Open combinable filters sheet
    composeRule.onNodeWithTag("history_filter_row").performScrollToNode(hasTestTag("open_history_filters_button"))
    composeRule.onNodeWithTag("open_history_filters_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_filters_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("sheet_filter_favorites_only").performClick()
    composeRule.waitForIdle()
    assertTrue(favoritesOnly)
  }

  @Test
  @Config(qualifiers = "w900dp-h1200dp-xhdpi")
  fun `HistoryScreen renders cleanly on tablet in Light theme`() {
    val items = sampleRecords(8)
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.LIGHT) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_list").assertIsDisplayed()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w900dp-h1200dp-xhdpi")
  fun `HistoryScreen renders cleanly on tablet in AMOLED theme`() {
    val items = sampleRecords(8)
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.AMOLED) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_list").assertIsDisplayed()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-xhdpi")
  fun `gallery pills never overlap on 360dp compact phone even with long labels`() {
    val longLabelRecords =
      listOf(
        DownloadRecordEntity(
          id = 101L,
          originalUrl = "https://example.com/a",
          platform = PlatformType.INSTAGRAM.name,
          title = "Audio hors ligne test très long",
          status = DownloadStatus.NETWORK_ERROR.name,
          qualityLabel = "MP3 320 kbps",
        ),
        DownloadRecordEntity(
          id = 102L,
          originalUrl = "https://example.com/b",
          platform = PlatformType.PINTEREST.name,
          title = "Vidéo haute définition test",
          status = DownloadStatus.COMPLETED.name,
          qualityLabel = "1080p MP4",
          lastDurationMs = 768_000L,
        ),
      )

    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        HistoryScreen(
          records = longLabelRecords,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
          viewMode = HistoryViewMode.GALLERY,
        )
      }
    }

    composeRule.waitForIdle()
    val statusBounds = composeRule.onNodeWithTag("gallery_status_pill_101", useUnmergedTree = true).getUnclippedBoundsInRoot()
    val metaBounds = composeRule.onNodeWithTag("gallery_meta_pill_101", useUnmergedTree = true).getUnclippedBoundsInRoot()
    assertTrue(
      "Gallery status pill ($statusBounds) must not overlap meta pill ($metaBounds) at 360dp",
      statusBounds.right.value <= metaBounds.left.value + 1f,
    )
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-xhdpi")
  fun `compact 360dp card with 1_4x font keeps Reprendre, Publications tab, and CleaningServices delete action accessible`() {
    var deletedLocalId: Long? = null
    val pausedAndLocalCompleted =
      listOf(
        DownloadRecordEntity(
          id = 201L,
          originalUrl = "https://example.com/paused",
          platform = PlatformType.YOUTUBE.name,
          title = "Vidéo en pause à reprendre",
          description = "Une longue description qui ne doit jamais comprimer le bouton Reprendre.",
          status = DownloadStatus.PAUSED.name,
          progressPercent = 42,
        ),
        DownloadRecordEntity(
          id = 202L,
          originalUrl = "https://example.com/completed",
          platform = PlatformType.YOUTUBE.name,
          title = "Fichier local terminé",
          description = "Conservation garantie du lien original lors du nettoyage local.",
          status = DownloadStatus.COMPLETED.name,
          localContentUri = "content://media/external/video/202",
          localFileDeleted = false,
        ),
      )

    composeRule.setContent {
      val baseDensity = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(baseDensity.density, fontScale = 1.4f)
      ) {
        AchouriusTheme(themeMode = AppThemeMode.DARK) {
          HistoryScreen(
            records = pausedAndLocalCompleted,
            playlists = emptyList(),
            selectedPlaylistId = null,
            selectedPlaylistRecordIds = emptySet(),
            filter = HistoryFilter.ALL,
            searchQuery = "",
            onFilterChanged = {},
            onSearchChanged = {},
            onSelectPlaylist = {},
            onCreatePlaylist = { _, _ -> },
            onAddRecordToPlaylist = { _, _ -> },
            onRemoveRecordFromPlaylist = { _, _ -> },
            onDeletePlaylistConfirmed = {},
            onRetryRecord = {},
            onOpenInBrowser = {},
            onDeleteLocalFileKeepLink = { deletedLocalId = it },
            onDeleteConfirmed = {},
            onShowMessage = {},
            viewMode = HistoryViewMode.FEED,
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_view_feed").assertIsDisplayed()
    composeRule.onNodeWithText("Publications", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("retry_record_button_201").assertIsDisplayed()
    composeRule.onNodeWithText("Reprendre", useUnmergedTree = true).assertIsDisplayed()

    composeRule.onNodeWithTag("history_list").performScrollToNode(hasTestTag("delete_local_file_button_202"))
    composeRule.onNodeWithTag("delete_local_file_button_202").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("confirm_delete_local_file_button").performClick()
    composeRule.waitForIdle()
    assertEquals(202L, deletedLocalId)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp-xhdpi")
  fun `HistoryScreen renders cleanly on 411dp standard smartphone`() {
    val items = sampleRecords(8)
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w800dp-h1280dp-xhdpi")
  fun `HistoryScreen renders cleanly on 800dp tablet`() {
    val items = sampleRecords(10)
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.LIGHT) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w1024dp-h768dp-xhdpi")
  fun `HistoryScreen renders cleanly on 1024dp landscape tablet`() {
    val items = sampleRecords(12)
    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.AMOLED) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_item_1").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w360dp-h800dp-xhdpi")
  fun `deep scroll position anchor is preserved across mode switches without jumping to top`() {
    val items = sampleRecords(24)
    var currentMode by mutableStateOf(HistoryViewMode.HYBRID)

    composeRule.setContent {
      AchouriusTheme(themeMode = AppThemeMode.DARK) {
        HistoryScreen(
          records = items,
          playlists = emptyList(),
          selectedPlaylistId = null,
          selectedPlaylistRecordIds = emptySet(),
          filter = HistoryFilter.ALL,
          searchQuery = "",
          onFilterChanged = {},
          onSearchChanged = {},
          onSelectPlaylist = {},
          onCreatePlaylist = { _, _ -> },
          onAddRecordToPlaylist = { _, _ -> },
          onRemoveRecordFromPlaylist = { _, _ -> },
          onDeletePlaylistConfirmed = {},
          onRetryRecord = {},
          onOpenInBrowser = {},
          onDeleteConfirmed = {},
          onShowMessage = {},
          viewMode = currentMode,
          onViewModeChanged = { currentMode = it },
        )
      }
    }

    composeRule.waitForIdle()
    // Deep scroll to item 16
    composeRule.onNodeWithTag("history_list").performScrollToNode(hasTestTag("history_item_16"))
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history_item_16").assertIsDisplayed()

    // Switch HYBRID -> GALLERY -> FEED -> HYBRID without manual re-scrolling:
    // header must NOT jump back to top and deep item anchor must remain preserved
    composeRule.runOnIdle { currentMode = HistoryViewMode.GALLERY }
    composeRule.waitForIdle()
    assertEquals(0, composeRule.onAllNodesWithTag("history_view_hybrid").fetchSemanticsNodes().size)
    composeRule.onNodeWithTag("history_item_16").assertIsDisplayed()

    composeRule.runOnIdle { currentMode = HistoryViewMode.FEED }
    composeRule.waitForIdle()
    assertEquals(0, composeRule.onAllNodesWithTag("history_view_hybrid").fetchSemanticsNodes().size)
    composeRule.onNodeWithTag("history_item_16").assertIsDisplayed()

    composeRule.runOnIdle { currentMode = HistoryViewMode.HYBRID }
    composeRule.waitForIdle()
    assertEquals(0, composeRule.onAllNodesWithTag("history_view_hybrid").fetchSemanticsNodes().size)
    composeRule.onNodeWithTag("history_item_16").assertIsDisplayed()
  }

  @Test
  fun `temporary preview dataset remains strictly isolated with negative IDs`() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val dataset = TemporaryPreviewContent.build(context)
    assertTrue("All preview records must have negative IDs", dataset.records.all { it.id < 0L })
    assertTrue("All preview playlists must have negative IDs", dataset.playlists.all { it.id < 0L })
    assertTrue(dataset.records.all { TemporaryPreviewContent.isPreviewId(it.id) })
  }
}
